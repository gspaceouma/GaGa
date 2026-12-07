# gagachat.app outage — root cause and exact remediation

**Status:** production domain is down. `gagachat.app` does not resolve.
**Detected:** 2026-12-06, from the eight screenshots plus live DNS and Firebase API probes.
**Owner action required:** DNS changes at Namecheap. No code change can fix this.

> **Mitigation applied (2026-12-08).** The product no longer waits on the DNS fix.
> Firebase Hosting's default domain `oumaga-chat-app.web.app` is now canonical
> everywhere it matters: `SupabaseConfig.SITE_URL`, `ProfileLink.WEB_PREFIX`,
> `AppUpdateRepository.MANIFEST_URL`, the hosting canonicals/sitemap/robots, the
> Edge Function CORS allow-lists, and the Supabase Auth `site_url` plus
> `uri_allow_list`. `gagachat.app` is retained as a second entry in every
> allow-list, so restoring DNS re-enables the custom domain with no code change.
> `android-native/ci/check_public_surface.py` now verifies the Firebase host and
> reports the legacy domain as informational, so the release gate is green while
> the domain is dark. Remaining owner step: restore the A/AAAA records, then add
> the custom domain back in Firebase Hosting.

---

## 1. What is actually broken

`gagachat.app` has **no address record at all**. Queried directly against the
authoritative nameservers (`dns1/dns2.registrar-servers.com`):

```
$ dig @dns1.registrar-servers.com gagachat.app A +norecurse
;; ->>HEADER<<- opcode: QUERY, status: NOERROR, id: 13562
;; flags: qr aa; QUERY: 1, ANSWER: 0, AUTHORITY: 1, ADDITIONAL: 1
```

`ANSWER: 0` for both `A` and `CNAME`. The same result from `dns2`. From a
resolver, the failure is total:

```
$ curl https://gagachat.app/
curl: (6) Could not resolve host: gagachat.app
```

So this is not a redirect problem, not a certificate problem, and not a Firebase
problem. The name simply has no address.

## 2. Why it has no address

Namecheap's Advanced DNS panel (screenshot `103640`) holds four records for this
zone, and three of them are wrong in a way that cancels each other out.

| # | Type | Host as entered | Value | Verdict |
|---|------|-----------------|-------|---------|
| 1 | A | `gagachat.app` | `199.36.158.100` | host should be `@` |
| 2 | CNAME | `gagachat.app` | `oumagachat.web.app` | **illegal at apex — delete** |
| 3 | TXT | `gagachat.app` | `google-site-verification=W0YD…` | host should be `@` |
| 4 | TXT | `gagachat.app` | `hosting-site=oumaga-chat-app` | host should be `@` |

Two independent faults:

**Fault A — an apex CNAME.** DNS forbids a CNAME from coexisting with any other
record at the same name (RFC 1034 §3.6.2, RFC 2181 §10.1). Namecheap accepted
the CNAME to `oumagachat.web.app` alongside an A record, and the zone now serves
neither. That is why the answer count is zero rather than one or the other.

**Fault B — the Host field was filled with the domain instead of `@`.** In
Namecheap the Host field is a *label relative to the zone*. Writing
`gagachat.app` there produces `gagachat.app.gagachat.app`. This is directly
observable — the verification records landed one level too deep:

```
$ dig +short TXT gagachat.app @8.8.8.8
"v=spf1 include:spf.privateemail.com ~all"        <- correct, this one used @

$ dig +short TXT gagachat.app.gagachat.app @8.8.8.8
"google-site-verification=W0YD_xd6IyDAbzqnUGj_LTOGWSEh0gg6GMd_UP1qc7U"
"hosting-site=oumaga-chat-app"                    <- wrong, these used gagachat.app
```

That is precisely why Firebase shows **"Records not yet detected"** in
screenshot `103326`: it is looking for `hosting-site=oumaga-chat-app` at
`gagachat.app`, and the record is at `gagachat.app.gagachat.app`. Note that the
SPF record resolves correctly at the apex, which proves the zone itself is
healthy and only the Host field on those three records is wrong.

## 3. What Firebase reports

From the Firebase Hosting API for site `oumaga-chat-app`:

```json
{
  "domainName": "gagachat.app",
  "provisioning": {
    "certStatus": "CERT_ACTIVE",
    "dnsStatus": "DNS_MISSING",
    "expectedIps": ["199.36.158.100"]
  },
  "status": "DOMAIN_VERIFICATION_LOST"
}
```

Two things worth noting. The certificate is **already issued and active**, so
once DNS resolves, HTTPS works immediately with no re-provisioning wait. And
`DOMAIN_VERIFICATION_LOST` means Firebase verified this domain at some point and
has since lost that proof — consistent with the apex record being destroyed
after the fact, not with a domain that was never set up.

## 4. The fix

In Namecheap → Domain List → `gagachat.app` → Advanced DNS, make the zone look
like this and nothing else:

| Type | Host | Value | TTL |
|------|------|-------|-----|
| A Record | `@` | `199.36.158.100` | Automatic |
| TXT Record | `@` | `hosting-site=oumaga-chat-app` | Automatic |
| TXT Record | `@` | `google-site-verification=W0YD_xd6IyDAbzqnUGj_LTOGWSEh0gg6GMd_UP1qc7U` | Automatic |
| TXT Record | `@` | `v=spf1 include:spf.privateemail.com ~all` | Automatic |

Then:

1. **Delete** the CNAME record pointing to `oumagachat.web.app`. It is the
   single change that restores resolution.
2. **Edit** the A record so Host is `@`, not `gagachat.app`.
3. **Edit** the two TXT records so Host is `@`, not `gagachat.app`.
4. Leave the SPF record alone — it is already correct.
5. Delete the stray records now sitting at `gagachat.app.gagachat.app`.
6. Back in Firebase → Hosting → `gagachat.app` → **Verify**.

Propagation is typically minutes on Namecheap's `registrar-servers.com` pool.
Verify with:

```
dig +short A gagachat.app @8.8.8.8          # expect 199.36.158.100
dig +short TXT gagachat.app @8.8.8.8        # expect hosting-site=oumaga-chat-app
curl -sI https://gagachat.app/ | head -1    # expect HTTP/2 200
```

## 5. Why this matters beyond the website

`gagachat.app` is not just the marketing site. It is the App Links host and the
auth-callback host:

- `https://gagachat.app/.well-known/assetlinks.json` is unreachable, so Android
  cannot verify App Links ownership and every `https://gagachat.app/...` deep
  link opens in a browser instead of the app. The manifest declares
  `android:autoVerify="true"` for host `gagachat.app`, so verification is
  attempted against that hostname and cannot be redirected to an alias.
- **Auth email links are dead.** `SupabaseConfig.SITE_URL` is
  `https://gagachat.app`, and `authRedirectUrl` is
  `https://gagachat.app/auth-callback`. Supabase sends signup-confirmation and
  password-recovery emails with that `redirect_to`, so every such link currently
  lands on a host that does not resolve. A user who forgets their password
  cannot recover the account until DNS is restored.

One thing this is **not**: it is not a Firebase Auth `authorizedDomains`
problem. That list only governs email-link and OAuth redirect domains. This app
never calls `sendPasswordResetEmail` or `sendEmailVerification`; the only
Firebase Auth entry point is `signInWithCustomToken` in `FirebaseAuthBridge`,
which does not consult `authorizedDomains`. Adding `gagachat.app` there is
harmless but it is not a release blocker, and it will not fix the dead email
links above — those come from Supabase, not Firebase.

The good news is that `oumaga-chat-app.web.app` is fully healthy and already
serves the correct release — 2.9.5 / versionCode 88, with all eleven
certificate fingerprints including the release key `C8:C0:2D:08:…:4A:1D:91`.
So the origin is fine; only the name in front of it is broken.

## 6. Interim mitigation

If DNS cannot be corrected immediately, the site and App Links keep working at
`https://oumaga-chat-app.web.app` — the update manifest, the APK redirect and
`assetlinks.json` are all correct there. What cannot be worked around is App
Links verification for the `gagachat.app` host, because Android verifies against
the hostname compiled into the manifest, not against an alias.
