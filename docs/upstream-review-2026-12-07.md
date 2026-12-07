# Microcord review — 7 December 2026

Snapshot: **08:10 Asia/Karachi (03:10 UTC)**. Fetched upstream `master` at
`828e621ac8878399defe28a92e687335ac9a71c2`. The review uses commit diffs.
The ten-day window, 27 November 03:10 UTC through 7 December 03:10 UTC,
contains **34 commits**. The final 15 hours start on 6 December at 12:10 UTC
and contain items **1–5**. Dates below are Asia/Karachi.

Items 1, 2, 4 and 5 are authorized ports, committed independently. Item 3 was
explicitly declined. The maintainer subsequently approved **7, 8, 10, 11, 13,
17, 18, 19, 20, 21, 24, 25, 26, 28, 31 and 34**. Their ports and regression
checks are complete; clean release artifact verification is in progress. Other items remain unapproved. Shared dependencies may
be adapted without importing unrelated behavior from unselected commits.

## Recent changes — 6 December

### 1. AutoMod settings

[828e621a](https://github.com/microcord/microcord/commit/828e621a) — 22:41.
Five rule families: member profile, mention spam, suspected spam, preset words
and custom keywords. Native creation, editing and deletion; response choices,
regexes, role/channel exemptions, timeout/custom block message and unsaved-change
confirmation. Shared transport tests cover list/create/update/delete. Rules reload
when the list resumes; Gateway rule changes are not cached. **Authorized port.**

### 2. Grouped server settings

[9ac7368f](https://github.com/microcord/microcord/commit/9ac7368f) — 21:08.
Native grouped cards for Settings, Expression, People, Moderation and Community,
clickable server icon and legacy-layout fallback. Existing permission-gated
destinations and Axycord Community eligibility remain intact. This does not
restore the canceled custom server-management expansion. **Authorized port.**

### 3. Disable Tablet Mode

[d0469ecb](https://github.com/microcord/microcord/commit/d0469ecb) — 20:59.
Optional flag bypassing the docked layout on screens at least 720dp wide. Uses
phone-style sliding panels instead of side-by-side panels, with an app restart
after changing the setting. It does not change resolution or FPS.
**Declined by the maintainer; not implemented.**

### 4. Jump to top in threads and forums

[a7eb79a4](https://github.com/microcord/microcord/commit/a7eb79a4) — 20:45.
Configurable thread-header jump action and a forum-list scroll-to-top action.
Forum posts jump to their starter; ordinary threads fall back to the oldest
message fetched around the channel ID. Includes header-preference and
message-history regression fixtures. **Authorized port.**

### 5. Hide ignored messages

[b805cfb4](https://github.com/microcord/microcord/commit/b805cfb4) — 20:45.
Separate, default-off ignored-message visibility flag. Removes ignored runs and
otherwise empty date dividers independently of blocked-message hiding. Includes
a chat-list regression fixture. **Authorized port.**

## Additional changes — approved numbers listed above

### 6. Install apps from bot profiles — 4 December

[3616873b](https://github.com/microcord/microcord/commit/3616873b).
Replaces the bot-profile Call action with Add App beside Message. Adds a
full-screen install-target chooser, user/server installation and independent
server selection. Honors advertised custom install links and OAuth grant
parameters. Upstream explicitly leaves live authorization unverified.

### 7. Keep reactions open beneath emoji details — 4 December

[8348bd40](https://github.com/microcord/microcord/commit/8348bd40).
Long-pressing a reaction tab opens Unicode/custom emoji information as a child
sheet. Closing details returns to the reactions sheet and its current selection.
The adapter also migrates to generated binding.

### 8. Deduplicate emoji search — 4 December

[77f23928](https://github.com/microcord/microcord/commit/77f23928).
Deduplicates recent/category results by emoji unique ID. Distinct same-named
uploads from different servers remain separate. The fixture includes Unicode 17
orca and custom uploads.

### 9. Translate forwarded messages — 4 December

[1a8f787f](https://github.com/microcord/microcord/commit/1a8f787f).
Exposes forwarded snapshot text to plugin message decorators using the
destination message/channel identity. Supports translation and restoration of
formatted forwarded cards without targeting the wrong message. Includes plugin
documentation and an instrumentation fixture. Needs Axycord plugin namespaces.

### 10. Video duration badges in attachment picker — 4 December

[f8f46b8b](https://github.com/microcord/microcord/commit/f8f46b8b).
Shows duration, or a localized Video fallback, on video thumbnails using a
bottom-end play badge. Tapping selects; long-press previews. Includes a
view-rebind instrumentation fixture.

### 11. Fit expression grids to chat width — 4 December

[ad39a90d](https://github.com/microcord/microcord/commit/ad39a90d).
Reflows emoji, sticker and GIF grids to the measured chat pane, including when
the tablet member panel opens or closes. Preserves GIF aspect ratios and adjusts
column spacing/loading tiles. Adds resize fixtures; upstream visual tablet
verification remains open.

### 12. Feature-flag subpages and settings gears — 3 December

[91a28a56](https://github.com/microcord/microcord/commit/91a28a56).
Groups related flags into pages and adds a gear beside features with further
configuration. The gear works only while the feature is enabled. **Axycord already
has its own grouped pages**, so this needs a selective comparison and must retain
its built-in features, separate status flags and backup controls.

### 13. Data Saver and tap-to-load media — 3 December

[064211fb](https://github.com/microcord/microcord/commit/064211fb).
Adds media data-saving controls and explicit/manual media loading. Suppresses
automatic GIF, emoji, sticker and avatar animations while active, integrates
with reduced-motion preferences and prevents premature media prewarming. Broad
media-path impact; should be checked against Axycord cosmetics and shop previews.

### 14. Participant mute/deafen and volume — 3 December

[7f14fc97](https://github.com/microcord/microcord/commit/7f14fc97).
Supplies the live media-settings store, prevents programmatic state application
from generating new toggle events and accepts slider changes only from the user.
**Axycord already has independent participant-control fixes**; compare rather than
blindly replacing those controls.

### 15. DM call exit crash — 3 December

[35a34f50](https://github.com/microcord/microcord/commit/35a34f50).
Makes the duration ticker hold its own view and remove callbacks safely instead
of resolving a destroyed fragment binding after leaving the call screen.

### 16. Tablet media stays inside chat — 3 December

[024edb78](https://github.com/microcord/microcord/commit/024edb78).
Sizes attachments/embeds against the measured chat column and current window,
subtracting side panels when needed. Handles member-panel changes and freeform
window resizing rather than treating the whole display as chat width.

### 17. Forwarded file icon spacing — 3 December

[73dcd043](https://github.com/microcord/microcord/commit/73dcd043).
Adds 12dp spacing between the file glyph and filename, keeps size on the second
line and vertically aligns the icon/text.

### 18. Remove stale keyboard gap — 3 December

[51dd37e4](https://github.com/microcord/microcord/commit/51dd37e4).
Requests fresh window insets when chat regains focus after a dialog/profile
sheet. Removes its focus listener with the view and avoids applying keyboard
height twice under adjustResize.

### 19. Server Overview saves accepted by API — 3 December

[a9d99a5e](https://github.com/microcord/microcord/commit/a9d99a5e).
Sends only changed settings. Explicit nullable wrappers remove images/channels;
unchanged CDN image URLs are not sent as uploaded image data. Avoids echoing
unknown feature removals and unrelated fields. **Axycord already has an
independent sparse Overview save fix before the canceled batch.**

### 20. Animated WebP/AVIF embeds — 3 December

[5a2c95cd](https://github.com/microcord/microcord/commit/5a2c95cd).
Reads media animation flags and preserves animation requests in proxy URLs for
image/thumbnail embeds. Still previews remove animation parameters; sizing
parameters remain compatible.

### 21. Readable Recent Mentions on transparent themes — 30 November

[9209ce17](https://github.com/microcord/microcord/commit/9209ce17).
Gives mentions a theme-wallpaper backdrop and non-fullscreen navigation an opaque
fallback, preventing underlying app content showing through transparent themes.
Any port must retain Axycord mention filters and navigation.

### 22. Call-to-voice-chat transition crash — 30 November

[89be95c0](https://github.com/microcord/microcord/commit/89be95c0).
Defers chat-input/emoji-tray fragment binding until the view lifecycle is started.
Avoids committing fragments after activity state is saved while a call transition
rebuilds the selected voice channel chat.

### 23. Full-height tablet profile sheet — 30 November

[eae62073](https://github.com/microcord/microcord/commit/eae62073).
Opens docked-tablet user profiles fully expanded instead of at an initial peek
that can show only the banner in landscape. Axycord badge and profile-theme
behavior must be preserved.

### 24. Dismiss reaction action sheets immediately — 30 November

[98bedcaa](https://github.com/microcord/microcord/commit/98bedcaa).
Uses optimistic reactions rather than waiting for HTTP before dismissing message
actions. Shares custom/Unicode emoji conversion, rolls back failed requests and
keeps add-only semantics for already-selected reactions.

### 25. Readable forum-post status bar — 29 November

[5c7a1e8a](https://github.com/microcord/microcord/commit/5c7a1e8a).
Applies an opaque theme-derived surface to the status bar floating over forum
messages, keeping it readable on transparent themes.

### 26. Reaction counts survive rapid events — 29 November

[a2309546](https://github.com/microcord/microcord/commit/a2309546).
Keeps live reaction counts when an older message-update snapshot arrives.
Optimistic callbacks modify the latest stored message and roll back only the
local reaction instead of replacing concurrent updates. Changes store/coordinator
contracts, so message editing and pinning also need regression checks.

### 27. Joined invite respects completed onboarding — 29 November

[26715245](https://github.com/microcord/microcord/commit/26715245).
Checks member COMPLETED_ONBOARDING flags and cached completion before repeating
onboarding after accepting an invite. Fresh joins still receive onboarding.
**Axycord already has its own onboarding-completion gate.**

### 28. Older-message loading recovers after timeout — 29 November

[339f405e](https://github.com/microcord/microcord/commit/339f405e).
Turns a slow store-lookup timeout into a handled error instead of silently
completing and leaving the channel permanently marked as loading. Adds timeout
and recovery history tests.

### 29. Stable receive-only voice joins — 29 November

[c463089c](https://github.com/microcord/microcord/commit/c463089c).
Deduplicates native audio-input state writes, rechecks microphone permission when
settings change, avoids repeated settings persistence during slider emissions and
shows a denial explanation. Review together with item 30, its prerequisite.

### 30. Join voice without microphone permission — 29 November

[b3ef47e2](https://github.com/microcord/microcord/commit/b3ef47e2).
Permits receive-only VC/DM calls while keeping raw self-mute latched and blocking
unpermitted microphone input. Updates call launchers, the voice foreground
service, store permission handling and unmute errors. Includes voice fixtures.

### 31. Sticker animation preference respected — 29 November

[46e0516a](https://github.com/microcord/microcord/commit/46e0516a).
Stops GIF/Lottie autoplay when animation is disabled. Resets recycled drawable
playback, explicitly requests still images and restores preference subscriptions
on view reattachment.

### 32. Video letterbox taps toggle controls — 29 November

[edf579fc](https://github.com/microcord/microcord/commit/edf579fc).
Routes actual taps on video black bars to the viewer click listener. Drags and
blocked gestures remain separate.

### 33. Clean jump-to-present button on transparent themes — 29 November

[86894867](https://github.com/microcord/microcord/commit/86894867).
Adds a theme-derived opaque floating surface and adjusts button background,
border and elevation so its own shadow does not show through as a second circle.
The shared theme helper can support items 21 and 25.

### 34. Correct reply mention pill width — 29 November

[50b174c3](https://github.com/microcord/microcord/commit/50b174c3).
Corrects leading-margin subtraction for wrapped mention backgrounds in reply
previews, stopping pills from stretching across the full reply header.

## Port results

| Review item | Axycord commit | Result |
| --- | --- | --- |
| 1 | `b76d6146` | AutoMod, with the mirror's missing styles and labels supplied |
| 2 | `8da72592` | Grouped settings, preserving Axycord Community eligibility |
| 3 | — | Declined; omitted |
| 4 | `9077d8c0` | Thread/forum jump actions; existing header listener retained |
| 5 | `68f87220` | Ignored-message visibility; separate status flags retained |
| 7 | `e2ab8929` | Emoji details as a child of reaction selection |
| 8 | `f628a2d3` | Unique-ID emoji search results |
| 10 | `37a6d597` | Video duration badges and required dimension |
| 11 | `6c05b183` | Adaptive grids, recovered XML wiring and aspect-ratio GIF tiles |
| 13 | `ae5fc63e` | Default-off Data Saver; capped reveal cache and Axycord media-page controls |
| 17 | `ee5557bb` | Forwarded attachment spacing |
| 18 | `8594dd03` | Focus/inset refresh |
| 19 | Existing `6e26bb51` baseline | Axycord already implements sparse saves and explicit removals; retain its stronger field/unknown-bit checks and rerun `ServerSettingsOverviewWriteTest` |
| 20 | `1d31ce43` | Animated WebP/AVIF |
| 21 | `51b84877` | Mentions backdrop; Axycord filters retained |
| 24 | `b8fc4153` | Optimistic sheet reactions |
| 25 | `ecd866b6` | Forum surface plus only the required opaque-color helper from item 33; no jump-button redesign |
| 26 | `14363cd7` | Concurrent reaction preservation |
| 28 | `931d9904` | Message-load timeout recovery |
| 31 | `b9430da9` | Sticker animation lifecycle |
| 34 | `38387bde` | Reply mention width |

All selected ports pass compilation, resource linking, 148 focused app JVM
checks, four Plugin API ABI tests and app/plugin API debug compatibility lint.
The Overview set includes 13 sparse-write checks. No device testing is claimed.

## Rollback and artifact cleanup

Rollback `05e1ff14` removes the full 23-commit server-management batch. Before any
ports, the tree was verified equal to `6e26bb51` except for retained Switch
Accounts text/icon color `#5865F2`. Git history was preserved without a force push.

Deleted ten APK copies from the canceled build: five in
`app/build/outputs/apk/release` and five in `.buildlock/release-4.0`. Its manifest,
checksums and artifact verification record were invalidated. No old candidate
was uploaded or published, installed, or copied to a phone during that run.
No ADB device was connected at cleanup; independently disconnected device files
cannot be inspected or removed.

The future 4.0 release requires a clean build after selections, checks of every
new APK signature/package/source/version/ABI, and fresh manifest/checksum files.
Live UI/backend behavior is not established by source review or JVM checks.
