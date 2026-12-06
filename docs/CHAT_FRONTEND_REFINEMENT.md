# Chat and profile interface refinement

Extends the private group-chat candidate; this is not a published APK.

- Floating charcoal message menu, positioned above/below the selected bubble and constrained to the window. Icon grid adapts to narrow screens and larger fonts; outside tap and Back dismiss it. Less frequent tools and reactions live under More.
- Silent play opens video muted from the message menu. Normal video opening starts with sound. View-once content has no forwarding, saving, copying, open-in-viewer or export actions. Delete always asks which scope; only the author sees Delete for everyone.
- Photo/video bubbles use bounded intrinsic aspect ratios, rounded borders, and readable duration scrims. Photo review has a recipient panel, adaptive thumbnails and a caption label. Video review uses a rounded black preview canvas.
- Contact cards show clear identity, whether a number was shared, and explicit Save contact/Call actions. These open the native contact editor/dialer; they do not save contacts or place calls automatically. The sending confirmation keeps phone sharing off by default.
- Location cards have a shared-place heading, larger map, place details, coordinates and existing map/directions actions.
- Profile identity has clearer type, separate status and bio, copyable username, an actionable HTTP(S) website, larger avatar and cover, softer card borders and stronger action labels.
- Shared light/dark secondary text colors have stronger contrast. Context-menu text/error colors are tested on charcoal. Media overlays use the existing strong scrim. China Direct's product cards now use semantic surfaces instead of white backgrounds in dark mode.
- CI uses an explicit 4 GB Gradle heap: the earlier full-app build failed in D8 mergeExtDexDebug with Java heap exhaustion after compilation/tests passed. Private Crashlytics mapping upload remains disabled by default.

## Verification

New tests cover menu placement near window edges, small windows, message ownership/view-once restrictions, context-menu contrast and metadata contrast. CI runs core UI and chat unit tests alongside the existing candidate checks and a full debug assemble. A real-device visual review of long press, large text, light/dark themes, photo/video send, profile and contact/location cards remains required before release.
