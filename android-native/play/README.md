# Google Play Store assets

Everything the Play Console "Main store listing" needs for `gagachat.app`.
Copy lives in [`store-listing.md`](store-listing.md); graphics live here.

## Status

| Asset | Spec | File | Status |
| --- | --- | --- | --- |
| App icon | 512×512 PNG (32-bit, no alpha required) | `icon-512.png` | Generated from the official GaGa vector master |
| Feature graphic | 1024×500 PNG/JPEG | `feature-graphic-1024x500.png` | Existing asset; brand review still required |
| Phone screenshots | 2–8 images, 320–3840 px, aspect 16:9–9:16 | `screenshots/` | Capture from the release build |
| Short description | ≤ 80 chars | `store-listing.md` | Present |
| Full description | ≤ 4000 chars | `store-listing.md` | Present |
| Release notes | ≤ 500 chars | `store-listing.md` | Present |
| App name | ≤ 30 chars | `store-listing.md` | Present |

## Official GaGa icon

The source of truth is the scalable VectorDrawable:
`core/ui/src/main/res/drawable/ic_gaga_logo.xml`.

The Android adaptive launcher uses the matching white foreground vector,
solid `#00C300` background and monochrome mark. The Play icon is rendered from
the same master vector so its proportions, speech-bubble geometry and lettering
stay aligned with the installed app icon.

Regenerate the Play listing icon with:

```bash
python3 make_icon.py
```

Regenerate density-specific fallback icons with:

```bash
python3 ../tools/gen_icons.py
```

Google applies its own rounding mask to the 512×512 Play icon; keep the output
full-bleed and square.

## Feature graphic

`feature-graphic-1024x500.png` — verify that it uses the official GaGa logo,
green and white palette, and current approved tagline before publishing.
Keep text inside the central safe area; Play crops the edges on some surfaces.

## Screenshots

See [`screenshots/README.md`](screenshots/README.md). Screenshots must be real
captures of the release build — never mock-ups or placeholder art.

Capture helper: `../ci/capture_store_screenshots.sh`.
Framing helper: `frame_screenshots.py`.

## Play Console fields not stored here

These are entered directly in the console and are not files:

- App category: **Communication**
- Contact email / website / privacy policy (see `store-listing.md`)
- Content rating questionnaire
- Data safety form
- Target audience and ads declaration
