"""Regression checks for the public GaGa marketing site's crawl metadata.

Run from repository root:
    python3 -m unittest discover -s hosting/tests -p 'test_seo.py'

These are source checks, NOT a claim that Firebase Hosting has been deployed,
Search Console ownership is verified, or Google has indexed the URLs.
"""
from __future__ import annotations

import json
import re
import unittest
import xml.etree.ElementTree as ET
from html.parser import HTMLParser
from pathlib import Path

BASE = Path(__file__).resolve().parents[1]
PUBLIC = BASE / "public"
SITE = "https://gagachat.app"
PUBLIC_PAGES = {
    "index.html": "/",
    "download.html": "/download",
    "privacy.html": "/privacy",
    "terms.html": "/terms",
    "delete-account.html": "/delete-account",
}
# Both Search Console properties are verified from the same head: the
# URL-prefix property uses the meta tag, and the older token is retained so the
# previously verified property is not lost during the domain migration.
VERIFICATION = "r1RIACY44uVA1SVD6Cy_-zyFQgcTpwwYgSn-6C9yI1Y"
LEGACY_VERIFICATION = "nmyW__zH-LC191JoeiIxM8EQbOOrcTYUL8A0nuay7l0"
VERIFICATION_HTML = "google5c5c7934b5445edd.html"


class HeadParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__()
        self.in_head = False
        self.meta: list[dict[str, str]] = []
        self.links: list[dict[str, str]] = []
        self.title: list[str] = []
        self.in_title = False
        self.json_ld = ""
        self.in_json_ld = False

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        a = dict(attrs)
        if tag == "head":
            self.in_head = True
        if not self.in_head:
            return
        if tag == "meta":
            self.meta.append({k: v or "" for k, v in a.items()})
        elif tag == "link":
            self.links.append({k: v or "" for k, v in a.items()})
        elif tag == "title":
            self.in_title = True
        elif tag == "script" and a.get("type") == "application/ld+json":
            self.in_json_ld = True

    def handle_endtag(self, tag: str) -> None:
        if tag == "title":
            self.in_title = False
        elif tag == "script":
            self.in_json_ld = False
        elif tag == "head":
            self.in_head = False

    def handle_data(self, data: str) -> None:
        if self.in_title:
            self.title.append(data)
        if self.in_json_ld:
            self.json_ld += data


def read_head(name: str) -> HeadParser:
    p = HeadParser()
    p.feed((PUBLIC / name).read_text(encoding="utf-8"))
    return p


def graph_nodes(head: HeadParser) -> list[dict]:
    """Return the JSON-LD nodes, whether the page uses a bare object or @graph."""
    document = json.loads(head.json_ld)
    return document.get("@graph", [document])


def app_node(head: HeadParser) -> dict:
    node = next(n for n in graph_nodes(head) if n.get("@type") == "SoftwareApplication")
    return node


class SeoSourceChecks(unittest.TestCase):
    def test_search_console_verification_in_homepage_head_once(self) -> None:
        source = (PUBLIC / "index.html").read_text(encoding="utf-8")
        head = read_head("index.html")
        tokens = [m["content"] for m in head.meta
                  if m.get("name") == "google-site-verification"]
        self.assertEqual(tokens, [VERIFICATION, LEGACY_VERIFICATION])
        self.assertEqual(source.count("google-site-verification"), 2)
        self.assertEqual(len(set(tokens)), len(tokens), "duplicate verification token")

    def test_verification_html_file_is_served_for_url_prefix_property(self) -> None:
        path = PUBLIC / VERIFICATION_HTML
        self.assertTrue(path.exists(), f"{VERIFICATION_HTML} must exist for URL-prefix verification")
        body = path.read_text(encoding="utf-8").strip()
        self.assertEqual(body, "google-site-verification: " + VERIFICATION_HTML)

    def test_structured_data_graph_is_valid_and_cross_linked(self) -> None:
        head = read_head("index.html")
        nodes = graph_nodes(head)
        types = {n.get("@type") for n in nodes}
        self.assertEqual(types, {"Organization", "WebSite", "SoftwareApplication"})
        ids = {n["@id"] for n in nodes}
        self.assertEqual(len(ids), len(nodes), "every node needs a unique @id")
        website = next(n for n in nodes if n["@type"] == "WebSite")
        app = next(n for n in nodes if n["@type"] == "SoftwareApplication")
        self.assertIn(website["publisher"]["@id"], ids)
        self.assertIn(app["publisher"]["@id"], ids)
        # A rating without real reviews is invalid for the Software App rich
        # result and is what produced the Search Console "Review snippets"
        # error. It must stay absent until genuine reviews exist.
        for node in nodes:
            self.assertNotIn("aggregateRating", node)
            self.assertNotIn("review", node)

    def test_public_pages_have_matching_self_canonicals(self) -> None:
        for file, relative in PUBLIC_PAGES.items():
            with self.subTest(file=file):
                head = read_head(file)
                urls = [link.get("href") for link in head.links
                        if link.get("rel") == "canonical"]
                self.assertEqual(urls, [SITE + relative])
                self.assertTrue("".join(head.title).strip())
                self.assertEqual(
                    len([m for m in head.meta if m.get("name") == "description"]), 1,
                )

    def test_sitemap_contains_only_canonical_public_pages(self) -> None:
        tree = ET.parse(PUBLIC / "sitemap.xml")
        ns = "{http://www.sitemaps.org/schemas/sitemap/0.9}"
        urls = [node.text for node in tree.findall(f".//{ns}loc")]
        self.assertEqual(set(urls), {SITE + x for x in PUBLIC_PAGES.values()})
        self.assertEqual(len(urls), len(set(urls)))
        # A <lastmod> that never moves tells crawlers nothing changed.
        self.assertTrue(tree.findall(f".//{ns}lastmod"))

    def test_robots_and_clean_urls_match_sitemap(self) -> None:
        robots = (PUBLIC / "robots.txt").read_text(encoding="utf-8")
        self.assertIn("Sitemap: " + SITE + "/sitemap.xml", robots)
        for config in (BASE / "firebase.json", BASE.parent / "firebase.json"):
            document = json.loads(config.read_text(encoding="utf-8"))
            self.assertIs(document["hosting"]["cleanUrls"], True)

    def test_official_domain_and_firebase_projects_are_consistent(self) -> None:
        root_project = json.loads((BASE.parent / ".firebaserc").read_text())
        nested_project = json.loads((BASE / ".firebaserc").read_text())
        root_config = json.loads((BASE.parent / "firebase.json").read_text())
        nested_config = json.loads((BASE / "firebase.json").read_text())
        self.assertEqual(root_project["projects"]["default"], "oumaga-chat-app")
        self.assertEqual(nested_project["projects"]["default"], "oumaga-chat-app")
        self.assertEqual(root_config["hosting"]["site"], "oumaga-chat-app")
        self.assertEqual(nested_config["hosting"]["site"], "oumaga-chat-app")

    def test_update_registry_points_to_verified_production_release(self) -> None:
        manifest = json.loads((PUBLIC / "app-updates/android.json").read_text())
        self.assertEqual(manifest["packageName"], "gagachat.app")
        self.assertEqual(manifest["latestVersionName"], "2.11.0")
        self.assertEqual(manifest["latestVersionCode"], 91)
        apk = manifest["channels"]["apk"]
        self.assertEqual(apk["versionCode"], 91)
        self.assertIn("gspaceouma/GaGa-Chat/releases/download/android-2.11.0-build91/", apk["url"])
        self.assertEqual(apk["sha256"], "9b4bad4e36263efbd202a534a56d544468576b6bfd70bf836961837e7320758f")
        self.assertEqual(apk["signingCertSha256"], "c8c02d08fb92a228eabd06c7a08651a0119e696ed50d97a4f914a709f84a1d91")
        self.assertEqual(apk["sizeBytes"], 52539788)
        self.assertEqual(manifest["channels"]["play"]["versionCode"], 0)
        self.assertEqual(manifest["channels"]["play"]["url"], SITE + "/download")

    def test_retired_214_and_215_releases_are_not_advertised(self) -> None:
        for name in ("index.html", "download.html", "app-updates/android.json"):
            content = (PUBLIC / name).read_text(encoding="utf-8")
            self.assertNotIn("2.14.0", content)
            self.assertNotIn("2.15.0", content)

    def test_homepage_application_json_ld_has_no_fake_rating(self) -> None:
        head = read_head("index.html")
        app = app_node(head)
        self.assertEqual(app["@type"], "SoftwareApplication")
        self.assertTrue(app["operatingSystem"].startswith("Android"))
        self.assertEqual(app["url"], SITE + "/")
        self.assertNotIn("aggregateRating", app)

    def test_homepage_brand_positioning_matches_communications_scope(self) -> None:
        html = (PUBLIC / "index.html").read_text(encoding="utf-8")
        head = read_head("index.html")
        title = "".join(head.title)
        description = next(m["content"] for m in head.meta
                           if m.get("name") == "description")
        self.assertIn("GaGa Chat", title)
        self.assertIn("Android Messenger", title)
        self.assertIn("GaGa Chat for Android", html)
        self.assertGreaterEqual(len(description), 100)
        self.assertLessEqual(len(description), 170)
        self.assertNotIn("GaGa Today", html)
        self.assertNotIn("plan your day", html.lower())
        self.assertNotIn("daily planning", html.lower())
        self.assertNotIn("Wallet (planned)", html)
        self.assertNotIn("1,250 coins", html)
        self.assertIn('id="groups"', html)

    def test_homepage_and_download_versions_are_consistent(self) -> None:
        home = read_head("index.html")
        download = read_head("download.html")
        home_app = app_node(home)
        download_app = app_node(download)
        self.assertEqual(home_app["softwareVersion"], download_app["softwareVersion"])
        self.assertEqual(download_app["applicationCategory"], "CommunicationApplication")

    def test_download_metadata_uses_messaging_and_calling_positioning(self) -> None:
        html = (PUBLIC / "download.html").read_text(encoding="utf-8")
        self.assertIn("private messaging", html.lower())
        self.assertIn("group chats", html.lower())
        self.assertNotIn("daily planning", html.lower())
        self.assertIn(f'rel="canonical" href="{SITE}/download"', html)

    def test_download_explains_existing_email_sign_in(self) -> None:
        text = (PUBLIC / "download.html").read_text(encoding="utf-8").lower()
        self.assertIn("sign up or sign in with your email", text)
        self.assertNotIn("verify your phone number", text)

    def test_account_deletion_page_is_public_and_discoverable(self) -> None:
        html = (PUBLIC / "delete-account.html").read_text(encoding="utf-8")
        self.assertIn("<h1>Delete your GaGa Chat account</h1>", html)
        self.assertIn("gagachat.app", html)
        self.assertIn('href="/privacy"', html)
        self.assertIn("without reinstalling the app", html)
        self.assertIn("Option 1", html)
        self.assertIn("Option 2", html)
        self.assertIn("gspaceouma@gmail.com", html)
        self.assertIn("mailto:gspaceouma@gmail.com", html)
        self.assertNotIn("@gagachat.app", html)
        self.assertIn("not</strong> delete the account automatically", html)
        self.assertIn("We will need to verify", html)
        self.assertIn("Do not send a password", html)

    def test_account_deletion_link_from_home_and_privacy(self) -> None:
        for name in ("index.html", "privacy.html"):
            with self.subTest(page=name):
                html = (PUBLIC / name).read_text(encoding="utf-8")
                self.assertIn('href="/delete-account"', html)
        self.assertNotIn("/delete-account", (PUBLIC / "robots.txt").read_text())

    def test_app_deep_link_fallback_is_not_indexed(self) -> None:
        head = read_head("open.html")
        self.assertTrue(any(m.get("name") == "robots"
                            and "noindex" in m.get("content", "")
                            for m in head.meta))


if __name__ == "__main__":
    unittest.main()
