# GaGa Premium Frontend — Final Build Specification

**Target:** GaGa native Android, Kotlin + Jetpack Compose  
**Base:** `integration/2.8.26-final`  
**Visual direction:** Premium minimal  
**Theme:** Light + Dark + System  
**Release scope:** Chats, Groups, Calls, Wallet, Security & Privacy  
**Excluded from primary release navigation:** GaGa Today

## 1. Product and visual principles

1. Premium minimalism: clear hierarchy, calm surfaces, purposeful whitespace and restrained decoration.
2. Preserve GaGa brand identity and logo; redesign screen composition rather than imitating another product.
3. One design language across all five product areas. Shared components must use theme tokens, not screen-specific hex values.
4. Real data only. Loading, empty, offline, permission-denied, error and success states must be explicit.
5. Every primary action must have a real route or backend action. Do not ship placeholder buttons or simulated balances/security status.
6. Retain the existing native Kotlin/Compose architecture and current backend contracts. Do not rewrite working repositories or services for visual work.

## 2. Brand and design tokens

The first implementation reuses the established GaGa brand palette and the existing persisted `ThemeMode` preference. The default remains System; Light and Dark are user-selectable.

| Token | Light | Dark |
|---|---|---|
| Brand | `#087F4B` | `#6FDCAA` |
| App background | `#F8FCFA` | `#0B1511` |
| Main surface | `#FFFFFF` | `#101C16` |
| Elevated surface | `#F0F7F3` | `#192A22` |
| Main text | `#12241A` | `#E3EAE5` |
| Secondary text | `#3B4D43` | `#BCCCC2` |

- Use Material 3 color roles and `GagaTheme.accents` for semantic accents.
- Keep the existing typography scale and text scaling; use strong title/body/metadata hierarchy.
- Use the shared 4/8/12/16/24/32 dp spacing rhythm.
- Use 12 dp small, 16 dp medium, 24 dp large and 32 dp extra-large corner treatments according to component hierarchy.
- Standard controls and list rows must preserve at least 48 dp touch height; icon-only actions must have accessible descriptions.
- Avoid excessive gradients, glass effects, shadows, oversized hero cards and decorative animations.
- Motion should be brief and functional: navigation, selection, confirmation and state transitions only.

## 3. Primary navigation

The fixed bottom navigation contains exactly five destinations, in this order:

1. **Chats** — conversation inbox and new-chat/contact discovery.
2. **Groups** — group list, create group, group administration and communities.
3. **Calls** — call history, voice/video call entry and conference access.
4. **Wallet** — portfolio, assets, receive, send, exchange and transaction history.
5. **Security** — dedicated Security & Privacy hub.

People/contact discovery remains available from contextual actions such as New Chat and existing contact routes. The user's own profile remains reachable through the account/settings entry. The Today tab and Today-specific settings entries are not part of the initial-release navigation.

Navigation requirements:
- Five equal-width destinations; no tab is removed on small screens.
- Selected destination uses filled icon, brand-tinted indicator and clear label.
- Unread message and missed-call counts remain live badges; no fabricated counts.
- Keyboard visibility hides the bottom bar.
- Detail routes do not show the primary bar unless explicitly designed as a top-level destination.
- Navigation state is restored when switching between the five primary destinations.

## 4. Screen specifications

### Chats
- Compact branded inbox header with search, QR and create actions.
- Conversation rows show avatar, name, last-message preview, timestamp, unread count and muted/pinned state.
- New-chat action opens contact discovery, QR and GaGa ID/phone lookup.
- Chat room: identity header, voice/video actions, readable message bubbles, delivery states, attachment menu and composer.
- Media and file viewers use a focused full-screen layout with clear download/share/forward actions.
- Search and filter surfaces must distinguish local cached results from remote results.

### Groups
- Group inbox with avatar, title, last activity, unread state and role/announcement cues.
- Create-group flow: name, description, image, privacy, members and confirmation.
- Group detail: identity, members, role/permission controls, media/files, pinned content and admin actions.
- Destructive membership and moderation actions require confirmation.
- Announcements, polls, events and workspace tools appear only when their real backend capability is available.

### Calls
- Call history uses clear incoming, outgoing, missed and failed states.
- Incoming call uses a focused identity panel and prominent accept/decline actions.
- Active voice/video call prioritizes participant identity, connection quality and large mute/camera/end-call controls.
- Group calls use a responsive participant grid and a separate participant/host-control sheet.
- Permission denial, reconnecting, poor network and ended-call states must be explicit.

### Wallet
- Dashboard prioritizes total value, available balance, asset list and recent transactions.
- Asset cards show symbol, network where relevant, quantity and valuation with clear precision.
- Receive/send/exchange flows show asset, network, destination, fees, limits and confirmation before submission.
- Pending, confirmed, failed and cancelled transactions use distinct status labels and receipts.
- Do not display sample balances as real balances. Disable real-money actions unless provider, legal, custody, compliance and security gates are satisfied.

### Security & Privacy
- Dedicated hub groups account protection, device management, privacy controls and anti-spam/trust.
- Link to the existing security, privacy, blocked-account, trust and device settings screens.
- Show only verified security status; do not infer encryption or protection from a toggle.
- Account/profile and full settings remain accessible from the hub.

## 5. Shared component standards

- App bars: consistent height, title baseline, navigation action and contextual actions.
- Cards: restrained elevation, consistent padding and clear grouping.
- Rows: consistent icon container, title/subtitle hierarchy, trailing status/action and touch target.
- Buttons: one primary action per surface; secondary actions use tonal or outlined treatments.
- Inputs: visible labels, validation text, disabled/loading states and keyboard-safe layout.
- Dialogs and bottom sheets: concise explanation, explicit cancel/confirm and safe-area handling.
- Avatars: stable fallback initials, image loading and presence only when sourced from live data.
- Status chips: use semantic colors consistently and always include text or accessible labels.

## 6. Accessibility, localization and responsive behavior

- Preserve English, Bengali and Chinese localization.
- Maintain readable contrast (minimum 4.5:1 for normal text).
- Support system font scaling and compact/comfortable layout settings.
- Test 320 dp, 360 dp, 393 dp and tablet widths.
- Avoid text clipping at 1.3x–2.0x font scale.
- Support TalkBack descriptions, focus order, large touch targets and reduced-motion preferences.

## 7. Required verification before release

- Unit tests for destination selection, badges, responsive navigation and theme mode.
- Compose/UI tests for Light and Dark modes, empty/loading/error states and major navigation flows.
- Build the native debug and release variants with the repository's pinned Gradle/JDK/Android SDK versions.
- Run lint and the existing module test suites.
- Verify on physical Android devices: small display, large text, gesture navigation, 3-button navigation, keyboard, camera/microphone permissions, offline/poor network and process recreation.
- Confirm no Today destination appears in primary navigation or initial settings entry list.
- Confirm all five tabs navigate to the correct existing feature graph and no backend/payment/security behavior was replaced with a mock.

## 8. Implementation status

### Integrated in this branch
- Five-destination navigation contract: Chats, Groups, Calls, Wallet, Security.
- Localized tab labels for English, Bengali and Chinese.
- Dedicated Security & Privacy hub linked to existing security, privacy, blocked-account, trust and device screens.
- Today removed from the primary navigation and Today-only entries removed from the initial settings entry list.
- Chats: clearer inbox content heading with a live conversation count; existing filters, search, unread badges and conversation actions retained.
- Chat Info: premium theme-aware identity card (avatar, name, bio, presence or group label, live message count) and a matching quick-action card replacing the bare header; profile tap target, actions, settings and shared-media galleries retained.
- Groups: premium overview surface with live group count and aggregate membership count; existing group list, group detail navigation and create action retained.
- Group detail: the identity card now also states the viewer's real role (Owner or Admin) derived from `GroupAccess`, and "Open group chat" is promoted from a text button to the surface's single primary action per §5; member search, add/remove, leave, delete, edit and all confirmations retained.
- Calls: compact live summary for total, missed and scheduled calls; existing search, filters, scheduling, history, detail, delete and call actions retained.
- Incoming call: focused identity panel with an explicit voice/video call-type pill and an encryption assurance shown only when the call layer actually reports it; decline stays a circular control while accept is a wide labelled pill; permission flow retained.
- Active call: hang-up is a wide labelled pill so the destructive primary action reads distinctly from the equal-weight mute/speaker/camera/share toggles; all existing controls, sheets, reactions and PiP behaviour retained.
- Wallet: quick actions now use adaptive Material 3 surface and primary-container colors for consistent Light/Dark rendering; existing wallet balance, ledger, receipt, receive and external-wallet availability states retained.
- Wallet transfer: the send-coins surface now shows the sender's real server-backed balance once the wallet record loads, warns (without blocking) when the amount exceeds that last known balance, projects the post-transfer balance in the confirmation dialog, and uses a proper empty state when there is no friend to send to. No balance is ever synthesised — the figure is hidden until the real record arrives, and the server remains authoritative for the transfer.
- Navigation regression tests and this specification.

### Still required before production
- Complete the on-device visual pass for the chat room message list/composer, group details/admin, active-call controls, wallet detail/transfer, and the remaining Security & Privacy screens. The code-level hierarchy pass for these surfaces is done; what remains is rendering them on a device or emulator in Light, Dark and System modes.
- Review and resolve Android build, unit-test and emulator UI results for the latest branch head.
- Test Light, Dark and System modes on physical Android devices, including small screens and large font scales.
- Verify real backend/provider behavior. The current wallet UI explicitly distinguishes GaGa Coins and USD account records from unconnected USDT/USDC external wallets; no unsupported deposit, withdrawal or exchange capability is represented as live.
- Produce and test a release APK/AAB only after the build and release checks pass.

This branch is an integrated frontend milestone, not a claim that every feature screen is fully redesigned or that a production APK has been built.
