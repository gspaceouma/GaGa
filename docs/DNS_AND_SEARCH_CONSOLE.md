# DNS records and Google Search Console verification

This file records the DNS and search-engine verification configuration for the
GaGa Chat web properties. It exists so the setup can be reproduced and so the
distinction between *actionable* and *non-actionable* records is explicit.

## 1. Canonical host

| Property | Value |
|---|---|
| Canonical site | `https://oumaga-chat-app.web.app` |
| Firebase project | `oumaga-chat-app` (number `685284450078`) |
| Firebase Hosting site | `oumaga-chat-app` |
| Legacy custom domain | `https://gagachat.app` — **suspended**, kept as fallback in every host allow-list |

The custom domain is suspended because its registrar contact verification
lapsed, so it publishes no A/AAAA record. Firebase Hosting serves the same
`hosting/public` tree on the default `web.app` domain, which is why the app was
migrated to it. When the domain is restored, the primary constants flip back;
nothing else needs to change.

## 2. Google Search Console verification

Two verification methods are configured. Both are additive and harmless to keep.

### 2.1 HTML meta tag (URL-prefix property)

```
<meta name="google-site-verification" content="r1RIACY44uVA1SVD6Cy_-zyFQgcTpwwYgSn-6C9yI1Y">
```

Present on every indexable page: `index.html`, `download.html`, `privacy.html`,
`terms.html`, `delete-account.html`. The previous token
(`nmyW__zH-LC191JoeiIxM8EQbOOrcTYUL8A0nuay7l0`) is retained alongside it so an
older property does not lose verification.

### 2.2 HTML file upload

```
hosting/public/google5c5c7934b5445edd.html
```

Contents: `google-site-verification: google5c5c7934b5445edd.html`

The earlier file `googlec61001ae56256580.html` is retained for the same reason.

Both files are served from the site root. `firebase.json` only rewrites
`/chat/**`, `/call/**`, `/u/**`, `/profile/**` and `/app`, so root-level
verification files are served untouched.

### 2.3 DNS records supplied for domain verification

| Type | Host / Label | Value |
|---|---|---|
| CNAME | `hr7d5bawfy5q` | `gv-tgjdgxor5pzksl.dv.googlehosted.com` |
| TXT | `@` (apex) | `google-site-verification=EE6J868vrd6xaW0Kl5gbGrFhFRv2fIUdkafYbxJTr3w` |

**These two records cannot be applied to `web.app` or `firebaseapp.com`.**
Google owns those zones; no third party can add a CNAME or TXT record to them.
That is exactly what Search Console reports in the screenshot: *"Can't verify
via domain name provider? For more verification methods, try a URL prefix
property instead."*

They become actionable in one situation only: when a **custom domain** is
attached again. At that point, add them at the registrar:

- the TXT record at the apex verifies the **Domain** property (`gagachat.app`
  and all its subdomains), which is the broadest property type; and
- the CNAME verifies the Google Workspace / hosted-service binding for that
  domain.

Until then, use a **URL-prefix** property for `https://oumaga-chat-app.web.app/`
and verify it with the meta tag or the uploaded HTML file, both of which are
already in place.

## 3. Structured data

Every indexable page carries one `@graph` block describing `Organization`,
`WebSite` and `SoftwareApplication`, cross-linked by `@id`.

Deliberate omission: **no `aggregateRating` and no `review`**. Google's Software
App rich result requires a rating alongside `offers`, so supplying `offers`
without a real rating produces the "Review snippets: 1 invalid" and
"Unparseable structured data: 1 invalid" errors visible in Search Console.
Fabricating a rating would violate Google's structured-data policy and risks a
manual action, so the markup describes the app without claiming a rating. This
clears the errors at the cost of rich-result eligibility, which is the correct
trade until genuine user ratings exist.

## 4. Post-deploy checklist

1. Deploy `hosting/public` (`firebase deploy --only hosting`).
2. Confirm `https://oumaga-chat-app.web.app/google5c5c7934b5445edd.html` returns
   the verification line as `text/html`.
3. In Search Console, re-run verification for the URL-prefix property.
4. Submit `https://oumaga-chat-app.web.app/sitemap.xml`.
5. Use **URL Inspection → Request indexing** on `/` and `/download`.
6. Re-check the Enhancements panel after roughly a week; the two structured-data
   errors should clear once the new markup is crawled.
