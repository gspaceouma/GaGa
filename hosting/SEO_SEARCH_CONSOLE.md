# GaGa Chat website — SEO recovery and Search Console

## Scope of this branch

This branch improves the public website's brand identity and technical search metadata. It does not change Android application code, authentication, wallet services, payment processing, Firebase rules, release artifacts or Play Console publication.

The public positioning is **GaGa Chat — an Android messaging app for private conversations, group chats, voice and video calls, and media sharing**. The homepage does not promote the deferred GaGa Today experience. Wallet is described as in development and is not represented as an available payment service.

## Changes in this branch

- Branded homepage title and H1 explicitly identify GaGa Chat and Android messaging.
- Homepage description, Open Graph and X/Twitter descriptions focus on messaging, group conversations, calling and media sharing.
- Homepage copy removes deferred Today/daily-planning features and fictional wallet balances/transactions.
- Wallet wording clearly says the product is in development and not currently offered as a payment service through the website.
- Homepage and Android download page structured data use the version shown on the official download page: **2.9.2**.
- Download-page descriptions no longer advertise daily planning and include SoftwareApplication structured data.
- A stable in-page group-chat anchor supports navigation to the group chat feature.
- Existing Google Search Console HTML verification token remains unchanged in the homepage head.
- Existing canonical URLs, sitemap, robots.txt, clean URLs, account-deletion page and noindex app deep-link fallback are preserved.
- SEO regression tests cover brand positioning, release-version consistency and deferred-feature messaging.

## Public URLs in the sitemap

The sitemap intentionally contains only canonical public pages:

- https://oumaga-chat-app.web.app/
- https://oumaga-chat-app.web.app/download
- https://oumaga-chat-app.web.app/privacy
- https://oumaga-chat-app.web.app/terms
- https://oumaga-chat-app.web.app/delete-account

Do not add private chat, call, profile or app deep-link URLs to the sitemap. The app-link fallback at `/open` should remain noindex.

## Source validation

Run from the repository root:

```bash
python3 -m unittest discover -s hosting/tests -p 'test_seo.py'
```

These are source-level regression checks. Passing them does not prove that Firebase Hosting has been deployed, Google Search Console ownership is verified, Google has indexed the updated pages, or rankings have changed.

## Deployment — manual approval required

After reviewing and merging the pull request, deploy **Hosting only** using an authorized Firebase CLI session:

```bash
firebase deploy --only hosting --project oumaga-chat-app
```

Before deploying, confirm that the Firebase CLI configuration serves `hosting/public` for the intended Hosting site and that the production custom domain is attached to that site. The repository contains more than one Firebase Hosting configuration; do not run `firebase init` as part of this SEO change.

No deployment has been performed by this branch.

## Post-deployment checklist

1. Open https://oumaga-chat-app.web.app/ and verify HTTP 200, rendered content, the canonical URL and the Google verification meta tag in the page source.
2. Open https://oumaga-chat-app.web.app/download and verify the current download version, canonical URL, APK link and SHA-256 information.
3. Verify https://oumaga-chat-app.web.app/robots.txt and https://oumaga-chat-app.web.app/sitemap.xml return successfully; confirm the sitemap contains exactly the five public URLs above.
4. Test clean-URL redirects for `/download.html`, `/privacy.html`, `/terms.html` and `/delete-account.html`.
5. In the **URL-prefix** Search Console property `https://oumaga-chat-app.web.app/`, use the HTML-tag verification method and confirm ownership. A Domain property requires DNS TXT verification; the HTML tag alone does not verify it.
6. Submit `https://oumaga-chat-app.web.app/sitemap.xml` in Search Console and inspect the homepage and download page. Request indexing for canonical public pages only. Google controls indexing and ranking.
7. Check mobile rendering, accessibility, social-card image loading, HTTPS, Core Web Vitals and structured data with live tools.
8. Monitor branded searches for `GaGa Chat`, `GaGa Chat Android`, `GaGa messaging app` and relevant feature queries. Do not promise a ranking position or removal of unrelated apps from search results.

## Release and privacy safeguards

- Do not add a Google Play link until the exact public listing URL is confirmed.
- Do not claim that Wallet, deposits, withdrawals, coins or cross-border payments are available unless the production service is actually released and legally supported.
- Do not change `hosting/public/app-updates/android.json`, release redirects, APKs, signing keys, Firebase Admin credentials, Play Console settings, Firebase rules or backend schemas in this SEO branch.
- The Google verification HTML file `hosting/public/googlec61001ae56256580.html` remains untouched.
