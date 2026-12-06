# Screenshot-inspired chat improvements

This branch extends the private 2.8.21 candidate. It is not a published release.

## Implemented in this change

- Group information is reachable from the conversation information screen, and group information can open the group conversation. A group no longer resolves an arbitrary member as its contact identity or exposes direct-contact actions for that member.
- Group member preview in a four-column grid, with an expandable complete list.
- Member search including Bangla and Chinese names, and a no-results state.
- Member details with role and joining date when the backend provides one.
- Searchable contacts when adding members; contacts already in the group are excluded.
- Explicit confirmation before removing a member or leaving the group. Existing owner and admin authorization guards remain in place.
- Pin and mute switches on both group and direct chat information screens, using the existing per-user backend settings RPC.
- A failed settings request keeps the cached setting unchanged and surfaces an error, including in the existing home/chat entry points.
- Video sound control in the media viewer and action sheet, with playback paused when the app goes into the background and released on close.
- Busy controls prevent overlapping settings mutations on the information screens.

## Already present in the candidate

Message reply, forwarding, private saves, multi-selection, reminders and other confirmed Action Messages; shared photos/videos gallery; contact block/report and private contact remarks; per-chat backgrounds. Their presence in source is not a substitute for device testing.

## Remaining implementation

- Separate group announcements with admin editing and system messages.
- Revocable/expiring QR invites and join approval.
- Group aliases, personal group remarks, saved groups and nickname display preferences.
- Mute durations and mentions-only notification delivery.
- Member role changes, ownership transfer and membership event history.
- Complete the group-call Android flow and backend token/invitation integration.
- Remaining media contextual navigation/actions from the references.

## Validation

The branch validation workflow compiles group and chat screens, runs model/call tests and the new ConversationSettingsTest, and builds the complete debug app. Device checks still required: a large group; English/Bangla/Chinese member names; role changes while a confirmation is open; offline pin/mute; relaunch and another-device synchronization; TalkBack and large text. Verify mute with real background push delivery.

Private Crashlytics mapping uploads remain disabled unless the owner explicitly opts in. No signing key, source archive or private mapping is published by this change.
