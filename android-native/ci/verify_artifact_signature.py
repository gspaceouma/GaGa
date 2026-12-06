#!/usr/bin/env python3
"""Verify an APK or AAB is signed by the pinned production certificate.

Why this exists
---------------
CI verifies signatures with `apksigner` and `jarsigner`, which is correct. But
those tools need a JDK, and the release owner sometimes needs to check an
artifact on a machine that has none — or before it is uploaded anywhere. This
script answers the same question with only Python and `openssl`:

  * APK  -> parses the APK Signing Block and verifies the v2 and/or v3 scheme
            signature over the chunked APK digest, then checks the signing
            certificate's SHA-256 against the pin.
  * AAB  -> verifies the JAR (v1) signature: PKCS#7 over the .SF file, the
            .SF's digest of MANIFEST.MF, and every per-entry digest in
            MANIFEST.MF.

It is a *verifier*, not a signer. It never writes to the artifact.

Usage:
    python3 verify_artifact_signature.py --artifact GaGa-2.9.1-release.apk \
        --pin-file ci/release-signing-public.json
    python3 verify_artifact_signature.py --artifact GaGa-2.9.1-release.aab \
        --pin-file ci/release-signing-public.json

Exit code 0 only when the artifact is signed and the certificate matches the
pin. Any other outcome prints the reason and exits 1.
"""

from __future__ import annotations

import argparse
import base64
import hashlib
import io
import json
import re
import struct
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, padding, rsa
from cryptography.hazmat.primitives.asymmetric.utils import encode_dss_signature

APK_SIG_BLOCK_MAGIC = b"APK Sig Block 42"
V2_BLOCK_ID = 0x7109871A
V3_BLOCK_ID = 0xF05368C0

# signature algorithm id -> (hash, kind)
SIG_ALGORITHMS = {
    0x0101: (hashes.SHA256(), "rsa-pss"),
    0x0102: (hashes.SHA512(), "rsa-pss"),
    0x0103: (hashes.SHA256(), "rsa-pkcs1"),
    0x0104: (hashes.SHA512(), "rsa-pkcs1"),
    0x0201: (hashes.SHA256(), "ecdsa"),
    0x0202: (hashes.SHA512(), "ecdsa"),
    0x0301: (hashes.SHA256(), "dsa"),
    0x0421: (hashes.SHA256(), "verity-rsa-pkcs1"),
    0x0423: (hashes.SHA256(), "verity-ecdsa"),
    0x0425: (hashes.SHA256(), "verity-dsa"),
}


class VerificationError(Exception):
    """Raised when an artifact fails a signature check."""


# ---------------------------------------------------------------------------
# Length-prefixed parsing (APK Signature Scheme v2/v3 wire format)
# ---------------------------------------------------------------------------


class Reader:
    def __init__(self, data: bytes):
        self.data = data
        self.pos = 0

    def u32(self) -> int:
        if self.pos + 4 > len(self.data):
            raise VerificationError("truncated u32")
        value = struct.unpack_from("<I", self.data, self.pos)[0]
        self.pos += 4
        return value

    def u64(self) -> int:
        if self.pos + 8 > len(self.data):
            raise VerificationError("truncated u64")
        value = struct.unpack_from("<Q", self.data, self.pos)[0]
        self.pos += 8
        return value

    def length_prefixed(self) -> bytes:
        length = self.u32()
        if self.pos + length > len(self.data):
            raise VerificationError("length-prefixed field overruns buffer")
        value = self.data[self.pos : self.pos + length]
        self.pos += length
        return value

    def at_end(self) -> bool:
        return self.pos == len(self.data)


def read_sequence(data: bytes) -> list[bytes]:
    """A length-prefixed sequence of length-prefixed items."""
    reader = Reader(data)
    items = []
    while not reader.at_end():
        items.append(reader.length_prefixed())
    return items


# ---------------------------------------------------------------------------
# APK Signing Block
# ---------------------------------------------------------------------------


def find_signing_block(apk: bytes) -> tuple[dict[int, bytes], int, int, int]:
    """Return (pairs, block_start, central_dir_offset, eocd_offset)."""
    search_from = max(0, len(apk) - 0xFFFF - 22)
    eocd = apk.rfind(b"PK\x05\x06", search_from)
    if eocd < 0:
        raise VerificationError("EOCD not found (not a zip)")
    _cd_size, cd_offset = struct.unpack_from("<II", apk, eocd + 12)

    footer = apk[cd_offset - 24 : cd_offset]
    if len(footer) != 24:
        raise VerificationError("APK Signing Block footer missing")
    size_in_footer = struct.unpack_from("<Q", footer, 0)[0]
    if footer[8:] != APK_SIG_BLOCK_MAGIC:
        raise VerificationError("APK Signing Block magic missing (unsigned APK?)")

    block_start = cd_offset - size_in_footer - 8
    if block_start < 0:
        raise VerificationError("APK Signing Block size is impossible")
    header_size = struct.unpack_from("<Q", apk, block_start)[0]
    if header_size != size_in_footer:
        raise VerificationError("APK Signing Block size fields disagree")

    pairs: dict[int, bytes] = {}
    reader = Reader(apk[block_start + 8 : cd_offset - 24])
    while not reader.at_end():
        pair_length = reader.u64()
        if pair_length < 4:
            raise VerificationError("APK Signing Block pair too short")
        pair_id = reader.u32()
        value_length = pair_length - 4
        if reader.pos + value_length > len(reader.data):
            raise VerificationError("APK Signing Block pair overruns block")
        pairs[pair_id] = reader.data[reader.pos : reader.pos + value_length]
        reader.pos += value_length

    return pairs, block_start, cd_offset, eocd


def compute_chunked_digest(
    apk: bytes, block_start: int, cd_offset: int, eocd_offset: int, algorithm: str
) -> bytes:
    """The v2/v3 content digest over sections 1, 3 and 4.

    Per the APK Signature Scheme v2 spec, the protected sections are:

      1. ZIP entry contents, from offset 0 to the start of the signing block
      3. ZIP central directory, from the CD offset to the EOCD offset
      4. ZIP end of central directory, from the EOCD offset to end of file

    Each section is chunked independently into 1 MiB pieces (the last chunk may
    be short). Section 4 needs one fix-up: its "offset of central directory"
    field is rewritten to the signing-block offset, because that offset is what
    the field would contain if the signing block were not there. Without this
    the digest never matches for any signed APK — the field changes as soon as
    a signature is added.
    """
    chunk_size = 1024 * 1024
    chunks = []

    def feed(data: bytes):
        digest = hashlib.new(algorithm)
        digest.update(b"\xa5" + struct.pack("<I", len(data)) + data)
        chunks.append(digest.digest())

    def feed_section(data: bytes):
        for offset in range(0, len(data), chunk_size):
            feed(data[offset : offset + chunk_size])

    eocd = bytearray(apk[eocd_offset:])
    if len(eocd) < 20:
        raise VerificationError("EOCD record is too short to patch")
    struct.pack_into("<I", eocd, 16, block_start)

    feed_section(apk[:block_start])
    feed_section(apk[cd_offset:eocd_offset])
    feed_section(bytes(eocd))

    top = hashlib.new(algorithm)
    top.update(b"\x5a" + struct.pack("<I", len(chunks)) + b"".join(chunks))
    return top.digest()


def verify_apk(apk: bytes) -> dict:
    pairs, block_start, cd_offset, eocd_offset = find_signing_block(apk)

    # Verify every scheme present, not just the strongest one. `apksigner`
    # reports v2 and v3 separately, and a mismatch between them is exactly the
    # kind of thing a downgrade attack relies on, so both must be checked.
    present = [
        (scheme, block_id)
        for scheme, block_id in (("v3", V3_BLOCK_ID), ("v2", V2_BLOCK_ID))
        if block_id in pairs
    ]
    if not present:
        raise VerificationError("no v2 or v3 signature block present")

    results = []
    for scheme, block_id in present:
        results.extend(_verify_scheme_block(apk, pairs[block_id], scheme, block_start, cd_offset, eocd_offset))

    return {"kind": "apk", "signers": results}


def _verify_scheme_block(
    apk: bytes, value: bytes, scheme: str, block_start: int, cd_offset: int, eocd_offset: int
) -> list[dict]:
    signers = read_sequence(Reader(value).length_prefixed())
    if not signers:
        raise VerificationError(f"{scheme} block has no signers")

    results = []
    for signer_bytes in signers:
        signer = Reader(signer_bytes)
        signed_data = signer.length_prefixed()
        if scheme == "v3":
            signer.u32()  # minSdk
            signer.u32()  # maxSdk
        signatures_blob = signer.length_prefixed()
        public_key_der = signer.length_prefixed()

        # ---- parse signed data ----
        signed_reader = Reader(signed_data)
        digests = {}
        for entry in read_sequence(signed_reader.length_prefixed()):
            item = Reader(entry)
            algorithm_id = item.u32()
            digests[algorithm_id] = item.length_prefixed()
        certificates = read_sequence(signed_reader.length_prefixed())
        if not certificates:
            raise VerificationError(f"{scheme} signer has no certificates")
        if scheme == "v3":
            # v3 signed data carries minSdk/maxSdk between the certificates and
            # the additional attributes. We do not enforce them here (the
            # versionCode pin in Play Integrity covers the release floor), but
            # they must be skipped so the structure stays aligned.
            signed_reader.u32()
            signed_reader.u32()
        certificate = x509.load_der_x509_certificate(certificates[0])

        # ---- verify the public key matches the certificate ----
        cert_public_der = certificate.public_key().public_bytes(
            serialization.Encoding.DER,
            serialization.PublicFormat.SubjectPublicKeyInfo,
        )
        if cert_public_der != public_key_der:
            raise VerificationError(f"{scheme} public key does not match certificate")

        # ---- verify a signature over signed_data ----
        signatures = {}
        for entry in read_sequence(signatures_blob):
            item = Reader(entry)
            algorithm_id = item.u32()
            signatures[algorithm_id] = item.length_prefixed()

        # The spec requires the digest algorithm list and the signature algorithm
        # list to be identical, which blocks signature stripping/addition.
        if list(digests.keys()) != list(signatures.keys()):
            raise VerificationError(
                f"{scheme} digest and signature algorithm lists differ "
                f"({[hex(a) for a in digests]} vs {[hex(a) for a in signatures]})"
            )

        verified = False
        for algorithm_id, signature in signatures.items():
            spec = SIG_ALGORITHMS.get(algorithm_id)
            if not spec:
                continue
            hash_alg, kind = spec
            public_key = certificate.public_key()

            if kind in ("rsa-pkcs1", "verity-rsa-pkcs1") and isinstance(public_key, rsa.RSAPublicKey):
                public_key.verify(signature, signed_data, padding.PKCS1v15(), hash_alg)
            elif kind == "rsa-pss" and isinstance(public_key, rsa.RSAPublicKey):
                public_key.verify(
                    signature,
                    signed_data,
                    padding.PSS(mgf=padding.MGF1(hash_alg), salt_length=hash_alg.digest_size),
                    hash_alg,
                )
            elif kind in ("ecdsa", "verity-ecdsa") and isinstance(public_key, ec.EllipticCurvePublicKey):
                size = (public_key.curve.key_size + 7) // 8
                if len(signature) == 2 * size:
                    r = int.from_bytes(signature[:size], "big")
                    s = int.from_bytes(signature[size:], "big")
                    signature = encode_dss_signature(r, s)
                public_key.verify(signature, signed_data, ec.ECDSA(hash_alg))
            else:
                continue
            verified = True
            break

        if not verified:
            raise VerificationError(f"{scheme} signature could not be verified with any known algorithm")

        # ---- verify the content digest ----
        digest_checked = False
        for algorithm_id, expected in digests.items():
            spec = SIG_ALGORITHMS.get(algorithm_id)
            if not spec:
                continue
            name = spec[0].name
            actual = compute_chunked_digest(apk, block_start, cd_offset, eocd_offset, name)
            if actual != expected:
                raise VerificationError(
                    f"{scheme} content digest mismatch for {name} "
                    f"(expected {expected.hex()}, computed {actual.hex()})"
                )
            digest_checked = True
            break
        if not digest_checked:
            raise VerificationError(f"{scheme} has no digest for a supported algorithm")

        results.append(
            {
                "scheme": scheme,
                "certificate_sha256": certificate.fingerprint(hashes.SHA256()).hex(),
                "certificate_subject": certificate.subject.rfc4514_string(),
                "certificate_not_before": certificate.not_valid_before_utc.isoformat(),
                "certificate_not_after": certificate.not_valid_after_utc.isoformat(),
            }
        )

    return results


# ---------------------------------------------------------------------------
# AAB (JAR / v1 signature)
# ---------------------------------------------------------------------------


def _openssl(args: list[str]) -> subprocess.CompletedProcess:
    return subprocess.run(
        ["openssl", *args],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        check=False,
    )


def verify_aab(aab: bytes) -> dict:
    archive = zipfile.ZipFile(io.BytesIO(aab))
    names = set(archive.namelist())

    sf_names = sorted(n for n in names if n.startswith("META-INF/") and n.upper().endswith(".SF"))
    block_names = sorted(
        n
        for n in names
        if n.startswith("META-INF/") and n.upper().endswith((".RSA", ".DSA", ".EC"))
    )
    if not sf_names or not block_names:
        raise VerificationError("AAB has no JAR signature (META-INF/*.SF + *.RSA)")

    manifest_bytes = archive.read("META-INF/MANIFEST.MF")
    signers = []

    with tempfile.TemporaryDirectory(prefix="gaga-aab-verify-") as tmp:
        tmp_dir = Path(tmp)
        for sf_name in sf_names:
            sf_bytes = archive.read(sf_name)
            stem = sf_name[:-3]
            block_name = next((b for b in block_names if b[:-4] == stem), None)
            if block_name is None:
                raise VerificationError(f"no signature block for {sf_name}")

            block_path = tmp_dir / "block.der"
            sf_path = tmp_dir / "sig.sf"
            block_path.write_bytes(archive.read(block_name))
            sf_path.write_bytes(sf_bytes)

            # 1. PKCS#7 signature over the .SF file, using the embedded
            #    certificate. `-noverify` skips chain building: we pin the leaf
            #    ourselves, and the JDK's own verifier does not build a chain for
            #    self-signed APK keys either.
            verify = _openssl(
                ["smime", "-verify", "-inform", "DER", "-in", str(block_path),
                 "-content", str(sf_path), "-noverify", "-binary", "-out", "/dev/null"]
            )
            if verify.returncode != 0:
                raise VerificationError(
                    f"PKCS#7 signature over {sf_name} failed: "
                    + verify.stderr.decode(errors="replace").strip()
                )

            # 2. The certificate that actually signed it, for pinning.
            certs = _openssl(["pkcs7", "-inform", "DER", "-in", str(block_path), "-print_certs"])
            if certs.returncode != 0:
                raise VerificationError("could not read certificates from signature block")
            # `-print_certs` prefixes each block with subject=/issuer= lines, so
            # pull out only the PEM armouring.
            pem_blocks = re.findall(
                rb"-----BEGIN CERTIFICATE-----.*?-----END CERTIFICATE-----",
                certs.stdout,
                re.DOTALL,
            )
            if not pem_blocks:
                raise VerificationError("signature block contains no certificate")
            certificate = x509.load_pem_x509_certificate(pem_blocks[0] + b"\n")

            # 3. The .SF must carry the digest of the whole MANIFEST.MF.
            sf_text = sf_bytes.decode("utf-8", errors="replace")
            manifest_digest = None
            for line in sf_text.splitlines():
                if line.lower().startswith("sha-256-digest-manifest:"):
                    manifest_digest = line.split(":", 1)[1].strip()
                    break
            if manifest_digest is None:
                raise VerificationError(f"{sf_name} has no SHA-256-Digest-Manifest")
            actual_manifest_digest = base64.b64encode(hashlib.sha256(manifest_bytes).digest()).decode()
            if manifest_digest != actual_manifest_digest:
                raise VerificationError("MANIFEST.MF digest in .SF does not match")

            # 4. Every entry digest in MANIFEST.MF must match the archive bytes.
            checked = _verify_manifest_entries(archive, manifest_bytes)

            signers.append(
                {
                    "scheme": "v1",
                    "sf": sf_name,
                    "block": block_name,
                    "entries_verified": checked,
                    "certificate_sha256": certificate.fingerprint(hashes.SHA256()).hex(),
                    "certificate_subject": certificate.subject.rfc4514_string(),
                    "certificate_not_before": certificate.not_valid_before_utc.isoformat(),
                    "certificate_not_after": certificate.not_valid_after_utc.isoformat(),
                }
            )

    return {"kind": "aab", "signers": signers}


def _verify_manifest_entries(archive: zipfile.ZipFile, manifest_bytes: bytes) -> int:
    """Check each `Name:` section's SHA-256 digest against the archive bytes."""
    text = manifest_bytes.decode("utf-8", errors="replace")
    # Unfold continuation lines (they start with a single space).
    unfolded = text.replace("\r\n ", "").replace("\n ", "")
    separator = "\r\n\r\n" if "\r\n\r\n" in unfolded else "\n\n"
    sections = unfolded.split(separator)

    checked = 0
    for section in sections:
        name = None
        digest = None
        for line in section.splitlines():
            if line.startswith("Name: "):
                name = line[len("Name: "):].strip()
            elif line.lower().startswith("sha-256-digest:"):
                digest = line.split(":", 1)[1].strip()
        if not name or not digest:
            continue
        try:
            data = archive.read(name)
        except KeyError as error:
            raise VerificationError(f"MANIFEST.MF references missing entry {name}") from error
        actual = base64.b64encode(hashlib.sha256(data).digest()).decode()
        if actual != digest:
            raise VerificationError(f"digest mismatch for {name}")
        checked += 1
    return checked


# ---------------------------------------------------------------------------
# Entry point
# ---------------------------------------------------------------------------


def load_pin(pin_file: Path) -> set[str]:
    data = json.loads(pin_file.read_text())
    pin = data.get("sha256")
    if not isinstance(pin, str) or len(pin) != 64:
        raise VerificationError(f"{pin_file} has no valid sha256 pin")
    return {pin.lower()}


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--artifact", required=True, type=Path)
    parser.add_argument("--pin-file", required=True, type=Path)
    parser.add_argument("--json", action="store_true", help="emit machine-readable output")
    args = parser.parse_args(argv)

    try:
        pins = load_pin(args.pin_file)
        data = args.artifact.read_bytes()
        if args.artifact.suffix.lower() == ".apk":
            result = verify_apk(data)
        elif args.artifact.suffix.lower() == ".aab":
            result = verify_aab(data)
        else:
            raise VerificationError("artifact must be .apk or .aab")

        digests = {signer["certificate_sha256"].lower() for signer in result["signers"]}
        unmatched = digests - pins
        if unmatched:
            raise VerificationError(
                "signed by a certificate that is not pinned: "
                + ", ".join(sorted(unmatched))
                + " (expected one of "
                + ", ".join(sorted(pins))
                + ")"
            )

        result["artifact"] = args.artifact.name
        result["sha256"] = hashlib.sha256(data).hexdigest()
        result["size_bytes"] = len(data)
        result["pin"] = sorted(pins)
        result["verified"] = True

        if args.json:
            print(json.dumps(result, indent=2))
        else:
            print(f"{args.artifact.name}: OK")
            print(f"  size       : {len(data):,} bytes")
            print(f"  sha256     : {result['sha256']}")
            for signer in result["signers"]:
                print(f"  scheme     : {signer['scheme']}")
                print(f"  cert sha256: {signer['certificate_sha256']}")
                print(f"  subject    : {signer['certificate_subject']}")
                print(f"  validity   : {signer['certificate_not_before']} -> {signer['certificate_not_after']}")
                if "entries_verified" in signer:
                    print(f"  entries    : {signer['entries_verified']} verified")
            print(f"  pin match  : yes ({sorted(pins)[0]})")
        return 0
    except VerificationError as error:
        if args.json:
            print(json.dumps({"artifact": args.artifact.name, "verified": False, "error": str(error)}))
        else:
            print(f"{args.artifact.name}: FAILED")
            print(f"  {error}")
        return 1


if __name__ == "__main__":
    sys.exit(main())
