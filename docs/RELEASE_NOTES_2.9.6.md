# GaGa 2.9.6

A design and workflow release. No database schema change: Room stays at v12, so
existing installs upgrade in place with no migration. Signed with the same
production key as 2.9.1 through 2.9.5, so updates install normally over the
current app.

## A shared Messenger design language

The visual work is no longer re-implemented screen by screen. `MessengerTokens`
holds the design constants as pure data and pure functions — card and pill radii,
quick-action sizes, five quick-action gradients, the light and dark chat canvas
colours, the status-caption vocabulary, wallet setup steps and the attachment
size formatter — so the language is unit-tested rather than copied. `MessengerKit`
renders it: a soft gradient chat canvas, circular gradient quick actions,
uppercase grey date chips, word status captions, floating white cards, progress
rings, reward cards and a floating pill navigation.

Profile actions became circular gradient buttons. Call history rows became
floating cards with the divider chrome removed. The wallet was restyled to the
reference layout: lavender-grey canvas, hero balance with an eye toggle, four
circular actions, an "Account Setup" progress ring, an invite-and-earn card,
recent transactions and a floating pill navigation.

## Document translation, on device

A PDF attached to a chat can now be read and translated without ever being
uploaded. The dialog renders up to 12 pages with `PdfRenderer`, recognises the
text with ML Kit, shows determinate per-page progress, lets you copy the
extracted text and hands it to the existing translation flow. Password-protected
PDFs and scans that yield no text are reported explicitly. Only `.pdf` is
accepted; other formats are refused with a clear message instead of failing
silently.

The attachment browser was rebuilt around the same kit: a document-scan entry
point, floating file rows with per-type icons, real empty states for "no files"
and "no search matches", a load-more spinner and a two-button footer.

## Failed loads no longer look like empty chats

The inbox, chat, contacts and profile screens used to show "no chats", "no
messages" or "no people" when the request had actually failed — telling you your
data was gone. Each now distinguishes offline from server failure, explains which
one it is, and offers Retry. An empty state is only shown when the data source
succeeded and genuinely returned nothing.

## Release infrastructure repairs

GitHub does not redirect release-asset downloads after a repository transfer, so
every checked-in URL still naming the old owner returned 404. That broke the
publish workflow on its `SHA256SUMS.txt` fallback and left the in-app updater
advertising a dead APK. All manifest, hosting-redirect and runbook URLs now name
the current repository. The release policy also listed the current repository
with a stray trailing dash, which would have rejected any correct future
manifest. Both are fixed, and the public-surface guard no longer hardcodes the
release version it checks.
