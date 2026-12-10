# Axycord Development Plan

This document tracks architecture, compatibility decisions, feature status and
remaining work. [README.md](README.md) covers installation and building;
[AGENTS.md](AGENTS.md) contains the detailed development rules.

Update the relevant section when behavior or evidence changes. Do not append
session transcripts, tool output, repeated build summaries or agent journals.
Implementation history and older audit reports are available in Git history.

## Project Contract

| Area | Decision |
| --- | --- |
| Reference | Discord Android 126.21 Stable; use newer client/runtime evidence for intentional backports |
| Goal | Preserve the native Android experience and reconstruct complete feature behavior |
| Language and UI | Readable Kotlin, Android Views and XML, generated view bindings |
| Application ID | `mmaarij.axycord` |
| Namespace | `com.discord`; JNI-facing names remain exact |
| Current build | Minimum SDK 23, target SDK 36, compile SDK 37; see `app/build.gradle.kts` |
| State | Existing store/dispatcher/fragment architecture |
| Resources | Retain recovered assets, layouts and qualifiers |
| Dependencies | Install public libraries normally; versions live in `gradle/libs.versions.toml` |
| Native runtime | Preserve the packaged binaries' JNI contracts and documented WebRTC compatibility |
| Reference files | Read-only; never edit the decompiled reference to make the target build |

The original API 21 goal differs from the current API 23 minimum. API 21 support
must not be claimed without reconciling the build configuration and validating
that compatibility. This documentation cleanup does not change the SDK settings.

## Architecture

### Scroll bounce

The chat spring now also runs on eligible vertical settings, server, profile,
badges, Quests and shop pages. The themed inflater keeps both recovered
ScrollView binding types while supplying the spring to account, privacy, voice,
notifications, app access and legacy server settings layouts. Static pages animate only the motion left after nested
parents consume scrolling, without changing their scroll position or layout.
Shared scroll styles hide Android native overscroll without disabling the custom spring. Both server and channel sidebars keep their spring even though their styles opt out of the platform effect.
Short content, explicit XML opt-outs and horizontal rails do not get a custom
spring; the shared effect honors reduced motion. Device feel is still unverified.

### Microcord review and replacement 4.0 release

The maintainer canceled the server-management expansion. Commit `05e1ff14`
reverts that entire 23-commit batch; the Switch Accounts blue text/icon is retained.
The tree was verified against pre-batch `6e26bb51`, with only that color change.
Ten obsolete APK copies from the canceled build were deleted; its manifest and
verification records were invalidated. No APK from that run was installed or
copied to a device, and no ADB device is currently connected.

Review snapshot: Microcord `828e621a`, 7 December 2026, 08:10 Asia/Karachi.
The past 15 hours contain five upstream commits: hiding ignored messages,
thread/forum jump-to-top, Disable Tablet Mode, modern server settings and AutoMod.
Port the four approved changes independently, preserving Axycord-specific features.
Disable Tablet Mode was explicitly declined. The maintainer approved review
items 7, 8, 10, 11, 13, 17, 18, 19, 20, 21, 24, 25, 26, 28, 31 and 34 in
[the upstream inventory](docs/upstream-review-2026-12-07.md). Port those selected
changes independently; preserve existing Axycord equivalents and import only
required shared helpers from unselected commits. Other older changes remain
unapproved. Approved ports are implemented; the existing sparse Overview write
implementation is retained rather than replaced. Compilation, resource linking,
148 focused app JVM tests, four Plugin API ABI tests and app/SDK debug
compatibility lint pass. The protected Channels & Roles blob remains
`818a7bfc8fa3d66dba26a44ee99d0e4f53ba4831`; native libraries, Firebase
configuration and plugin API contracts are unchanged. Clean signed release
artifacts and public updater delivery are verified; see Release 4.0 below.

Adaptive picker grids replace fixed tile widths and update recovered XML classes,
column dimensions and GIF wrap-content measurements because the pane resize
behavior requires those geometry changes. Data Saver stays default-off, uses the
existing media/preferences pipeline, and bounds remembered explicit loads to
1,024 URLs. Item 25 uses only item 33's shared opaque-color helper; the unselected
jump-button redesign is not imported. All selected concerns have separate commits.
No BlueStacks testing is authorized.

### Axycord 4.1

The approved scope adds modern server management, installed-app details and
app-wide command access controls, synced Favorites, DM search scope/self
suggestions, correct verification state after reconnect, and silent restoration
of settings switches. Each concern has its own commit. The notification pipeline,
Switch Accounts blue, Axycord-only features, native binaries, Firebase setup,
plugin contracts and the existing Channels & Roles implementation are retained.
Disable Tablet Mode remains excluded. No BlueStacks/device testing is authorized.

Favorites use the existing preloaded-settings proto and writer, with a local
feature gate and a synced visibility preference. The channel sidebar preserves
Axycord's search-only DM entry and view-lifecycle guards. Its Favorites header
uses a weighted title and an adjacent 48dp add button so narrow screens retain
both actions. Modern/legacy settings use generated bindings and shared sparse
PATCH semantics; the earlier authenticated Overview transport regressions are
adapted to the current payload builder.

App integrations expose app-wide role/member/channel overrides, command listings,
bot role permissions, webhooks and confirmed removal. Per-command overrides and
command-list search are not implemented. Webhook editing reuses the existing
screen. Read/save failures surface through the existing transport; reopened views
reload their data. Favorites keep voice channels after text within a section;
stage speaker rows are not implemented. The new UI does not establish live
backend or device parity. Focused checks and clean release verification are in
progress; publication must wait for successful results.

### Axycord 4.3

Profile badges open the selected user's collection first, and collection items use
a shared themed detail sheet. Catalog-only and profile-only badges are supported;
server visibility still controls catalog entries. Progress and personal statistics
are shown only for the signed-in profile. The guild action sheet switches to four
themed shortcuts and retains the existing Invite and Settings permission gates.

Feature Flags add separate Friends Call and Chat shortcut controls, right-swipe
to reply, and configurable double-tap reactions. Right swipe does not change the
existing left-swipe preference. Double-tap reactions take precedence over Tap Tap
when both are enabled; a custom reaction requires genuine premium entitlement and
is rechecked before use. Existing customizable flags use their inline gears.
Android build, lint and device checks were intentionally deferred by the maintainer.

### Axycord 4.4

User Settings opens a themed Server Boosts screen. Badge details prefer official
achievement art over the small tier icon and retain a fallback for unavailable
assets. Badge details on other profiles preserve the target's visible stats,
progress and tier data and keep the viewer's subscription status separate.
The DM List, Channel Sidebar, Footer, Profile Popouts, and Profile Tabs
each have a feature switch plus an inline settings gear. Disabling customizations
keeps the saved layout. Orbs Shop and Quests use inline gears.

### Axycord 4.5

Left swipe to reply is enabled by default and respects the same switch in both
settings screens. Double Tap to React and Tap Tap cannot both run, and switching
over an active mode displays a notice. Existing New tags are unchanged.

Badge details align the visible artwork for SVGs, bitmap assets and bundled
drawables without stretching small icons. User Settings removes the obsolete
Server Boosts subtitle. Guild Boost Status shows the live total and unlocked
level and routes its action to account boost settings with the guild preselected.
Transfer guards check slot identity and cooldown, reload on errors, and only
report success after the destination is confirmed. Transfer checks use mocked
responses; no live slot was transferred.

### Application and state

- `App` initializes the process; `AppActivity` hosts fragments and dedicated
  entry points provide call, share and Android task behavior.
- `StoreStream` owns the store graph. All `StoreV2` mutations run on its single
  registered dispatcher; `ObservationDeck` publishes post-dispatch snapshots.
- Stores include their complete semantic state: caches, indexes, persistence,
  loading/error state and update sources, not just fields required by one screen.
- Models preserve types, nullability, constructor order, JSON names, enum wire
  values and Kotlin value semantics. Secret-bearing string output is redacted.
- SharedPreferences and Kryo-backed `Persister` retain settings and store data.
  Account-specific state must not leak across logout or account switching.

### Networking and startup

- Discord REST endpoints use `RestAPI.api` and `ClientMetadataInterceptor`.
  Do not restore the former legacy/RN client split.
- The Gateway uses typed dispatch payloads, Gson streaming, `zstd-stream`,
  identify/resume, sequence tracking, heartbeats and reconnect/backoff.
- Fast Connect opens one early socket and buffers events until store listeners
  are ready. `CLIENT_STATE_V2` versions support full/partial READY hydration.
- Cached authenticated UI opens before READY; known required actions still take
  precedence. Network work must not block first-frame rendering.
- Captcha and MFA challenges use the shared transport/coordinator paths rather
  than separate implementations in every screen. Cancellation remains distinct
  from a transport failure.
- The public updater and Activity bearer-token authentication use separate
  transports where Discord account credentials must not be attached.

### UI and media

- Use existing Discord-themed components, generated bindings and lifecycle-aware
  subscriptions. Dynamic profile children consume the resolved profile palette.
- Preserve toolbar Up/Back behavior, touch targets, RTL, large fonts and recycled
  view state. Decorations should not alter existing geometry without a concrete
  requirement and recorded evidence.
- Images use the shared Vito/Fresco pipeline. APNG stickers use `ApngDrawable`,
  GIFs use the image pipeline, and Lottie stickers use the native renderer.
- Voice and streams share the owning media engine. Voice uses the `default`
  native context; streams use separate stream contexts to avoid replacing the
  voice/camera sender. Preserve exact JNI descriptors and callback lifetimes.
- Several Go Live streams can be watched at once, as on desktop and React Native
  (a deliberate divergence from 126.21's single stream). Stream state and RTC
  connections are keyed by stream key; single-stream callers read a primary
  stream (our broadcast, else the latest watch). Simultaneous playback of more
  than one stream has not been observed on a device yet.
- Native provenance and verification are documented under
  [third_party/webrtc-discord-333.5](third_party/webrtc-discord-333.5/README.md).
  The obsolete 126.21 bridge and extractor have been removed; their provenance
  remains in Git history.

### Voice participant controls (2.0)

The user sheet's volume/mute actions use the owning `StoreMediaSettings` by
default. Explicit peer mute updates are idempotent; rendering switches and slider
values does not write them back as user input, and store refreshes preserve an
active slider gesture. The peer slider supports its 0–200 perceptual range.
RTC peer defaults stay in store percentages (100 = unity); initial peer creation
and live volume changes convert to native gain consistently, including boosts.
JNI descriptors and native binaries are unchanged.

Move To opens the existing native channel picker and submits the selected guild
voice/stage channel through the existing member PATCH endpoint. Source/destination
permissions and current voice membership are rechecked before sending; current,
foreign-guild, text and inaccessible channels are excluded. Success dismisses the
sheet; failures retain it with feedback. This follows the existing store flow and
the [member move contract](https://docs.discord.com/developers/resources/guild#modify-guild-member).

Disconnect uses the existing null-serializing transport so the same member PATCH
sends `channel_id: null` instead of an empty object. It rechecks voice membership
and MOVE_MEMBERS permission, dismisses only on success and reports failures.
The user-sheet and real HTTP serialization suites cover these paths; a permitted
disconnect still needs verification in a live guild call on a dedicated device.

All 53 selected JVM tests, app/test Kotlin/Java compilation, resource linking and
app/SDK Android compatibility lint pass. Voice fixtures initialize the existing
test store graph and explicitly control main/ringing schedulers, so these tests
also run independently of other suites. Dedicated-device verification remains
open: `app/src/main/java/com/discord/widgets/user/usersheet/WidgetUserSheet.kt`
and `app/src/main/java/com/discord/rtcconnection/VoiceTransport.kt` need a live call
check for volume/mute, reconnect restoration and permitted/rejected moves,
against the existing UI/native flow. This slice is published in 2.0; release
artifact verification is recorded below.

### Persistent voice-message playback

Voice notes use one unexported media-playback foreground service. Chat/forwarded
rows subscribe to its session and release only their UI subscriptions on recycle
or pause. Switching notes releases the previous player; completion, decoding
failure, logout/account changes, task removal and two minutes paused release the
session. ExoPlayer handles media audio focus, unplugged headphones and wake mode.

A themed in-app mini player occupies a 48dp row above the header outside the
source chat. It slides in/out with the content and provides pause/resume, sender,
elapsed time, return-to-chat and stop. Inline notes retain seek and speed controls.
System-bar insets position the row. Android MediaSession/notification controls
address the same player. New background playback follows the
[Android media-service requirements](https://developer.android.com/media/implement/playback-app).
Four session regression tests and four existing player-configuration tests pass,
including UI detachment/rebinding, replacement cleanup, seek/speed boundaries,
completion and decoding failures.
App/test compilation, resource linking and Android compatibility lint pass.
Dedicated-device verification remains open for scroll/rebind, switching DMs,
locked-screen playback, audio routes/focus, account changes and popup positioning:
`player/VoiceMessagePlaybackService.kt`, `player/VoiceMessageMiniPlayer.kt` and
`widgets/chat/list/VoiceMessageView.kt` under `app/src/main/java/com/discord/`.

### Private-call participant avatars

DM/group calls resolve recipient IDs and connected user IDs through the observable
user store, retaining embedded recipients only as a fallback. Missing user objects
can hydrate later; name/avatar updates refresh the same call card without a
channel reload. Self is not duplicated. Call rows read the published participant
store directly, removing the silent empty-source seam, and use generated bindings.
The identified gap is in participant data, not Appearance theme settings.
The two new participant regressions and all 25 voice-store tests pass, along with
app/test compilation and resource linking.
Dedicated-device comparison of an active DM/group call remains open at
`stores/StoreVoiceParticipants.kt` and
`widgets/chat/list/adapter/WidgetChatListAdapterItemCallMessage.kt` under
`app/src/main/java/com/discord/`, against live CALL_CREATE/VOICE_STATE_UPDATE data.

### Chat header titles

The shared title/subtitle are constrained to their allocated toolbar width,
including space for trailing identity icons. Long names stay on one line and use
native marquee; reduced motion uses end truncation instead. App compilation and
resource linking pass. Unchanged text is not
reassigned on presence/store refreshes, so scrolling can complete. Verify long DM
and group names, large fonts, RTL and narrow windows on a dedicated device at
`app/src/main/java/com/discord/views/ToolbarTitleLayout.kt`, against the existing
`view_toolbar_title.xml` constraints and toolbar menu bounds.

Chat toolbar refreshes use the shared menu reset/inflate path already used by the
home header manager. Each refresh replaces old actions before applying visibility,
custom order and plugin contributions, removing the separate conditional inflation
and click-listener path. Repeated channel changes, search returns and header/plugin
customization still need a device check at `widgets/home/WidgetHome.kt`.
All five header regression tests, app/test compilation and resource linking pass.

### Loading indicators

The original themed ProgressBar controls are restored. The global skeleton inflater,
its drawable geometry, reflection keep rule and dedicated tests have been removed.
Programmatic dimmer and Quest buffering indicators also use ProgressBar.

### Screen capture lifecycle

Screen capture initializes its size/rate before WebRTC starts delivering frames.
Rotation resizing is coalesced onto the main handler, outside the texture
callback: the packaged WebRTC `stopCapture`/`changeCaptureFormat` methods hold
the capturer monitor while waiting on that texture thread. Frame delivery no
longer waits for the same monitor. Stop cancels queued resizing and keepalive;
quality changes retain their requested longest side for subsequent rotations.
Encoder dimensions preserve aspect ratio and stay positive multiples of 16;
failed resizes retain the old accepted size for retry. Optional playback audio
permission failures do not interrupt video initialization.
Capture-size regression and packaged native-symbol contract tests pass, along
with app/test compilation and resource linking.

Device checks remain open at `rtcconnection/mediaengine/ScreenCapturer.kt` under
`app/src/main/java/com/discord/`: rotate, split screen, quality change, stop/start
and remote late joins, against the packaged
`third_party/webrtc-discord-333.5/webrtc-discord-333.5.aar` implementation.

### Server Settings saves and audit

The landing screen's 22 registered destinations and editing/request paths are
covered by the [Server Settings audit](docs/server-settings-audit.md). Overview
now builds a sparse guild PATCH on the default metadata transport, with typed
explicit nulls only for deliberately cleared channels/images. Unchanged features,
image URLs/hashes, moderation/community values and unrelated nulls are omitted;
edited suppression bits merge with the latest guild snapshot. The old 20-field,
nine-null save reproduced HTTP 403 in the maintainer-approved test guild.
Official Message color saving/picker baselines, Community Administrator gating
and wizard draft retention across store updates are also repaired. Touched views
use generated bindings. All 115 selected tests in 29 suites (16 new checks),
debug assembly and app/SDK compatibility lint pass. Dedicated-emulator owner
tests verified HTTP 200 saves for timeout, channel assignment/explicit clearing,
system-message flags, notification/progress choices, name and empty description;
saved values survive reopening and original settings were restored. Available
read-only settings pages loaded. Diagnostics and the temporary test viewport
were restored. Unavailable feature-gated and destructive/paid flows were not
mutated live. The audit records the BlueStacks system-renderer abort observed
during swipe tests; no physical-device verification is claimed.

### Badge directory and visibility

Badge management is published in release 3.1. The shared REST
transport negotiates the verified web context for badge endpoints and profile
reads while retaining the native User-Agent. Live RN-context requests returned
404/code 0; web context returned 200/23 definitions. Native profile responses
omitted two selected game badges; web-context responses returned all five in the
correct order. Other endpoints retain native metadata.

Four-column collections and the three-column customization sheet use actual
owned/hidden badge data. Profile editing places Badges between Pronouns and Bio;
the standalone settings route is removed. Details have independent requests and
retain available original metadata on failure. Visibility/order writes merge
fresh server data and roll back rejection. Account/session identity scopes
models and restored routes. Reorder eligibility reads the genuine Me cache.
Nitro stays visible; Staff remains backend-fixed. Unknown IDs/assets retain
metadata or a neutral fallback. See [the API contract](docs/badge-directory.md).

Fifty-three focused state, transport, profile and Robolectric checks passed,
including five base themes; NewApi lint passed. Dedicated BlueStacks checks
verified catalog/icons, collections, descriptions/counts, hide/unhide, Nitro
protection, generic reordering, profile updates and persistence across an
in-place update/restart. Original visibility/order were restored. The final
sheet expansion, themed detail-row and tile-outline refinements are included
in the release build. Further live testing was stopped at the maintainer's
explicit request to publish 3.1. Nitro-specific drag and a second live account
were not confirmed; account-switch isolation is fixture-tested. Temporary
diagnostic components were removed. Emulator login/data remain intact.

Release artifacts and public updater delivery are verified; see Release 3.1 below.

Main settings retains one Axycord Support Server row, linked to
`https://discord.gg/hybgNPC4e5`; the duplicate generic Support row and its unused
click handler/URL are removed.

### Independent status indicators

Feature Flags exposes independent Chat Status Indicators and Header Status
Indicators. Chat avatars use the chat choice; live DM headers and the header
customization preview use the header choice. New installations default both off.
Each setting falls back to the saved legacy combined key until explicitly
changed. Backup capture exports the effective separate values; old backups
remain accepted and clear destination overrides during restore. The retired
combined key is compatibility metadata, not an active registered flag or row.
The shared message holder uses its three generated bindings for stable row
views; dynamic accessory traversal remains dynamic.
Visible chat rows reapply the current chat flag on resume and suspend their
presence subscriptions while paused, so returning from Settings updates existing
rows without requiring a scroll/rebind.
The 34 focused registry, backup/migration, settings-layout/navigation and
header/message customization tests pass, as do app/test compilation, resource
linking and Android lint.

Device verification remains open at `widgets/chat/list/adapter/WidgetChatListAdapterItemMessage.kt`,
`widgets/home/WidgetHome.kt` and `widgets/settings/WidgetSettingsFeatureFlags.kt`
under `app/src/main/java/com/discord/`, against each independent flag combination
and normal/compact/failed message layouts.
The custom Axycord badge/opt-in registry is deferred by maintainer request.

### Plugins

Bundled and installed-APK plugins use the typed host API, deterministic dependency
and priority handling, lifecycle-scoped contributions and host-rendered settings.
Asynchronous plugins do not gate first UI; explicitly blocking dependency chains
have bounded startup waits. The master loading switch gates discovery and loading.
External plugins execute in-process and are not sandboxed.

Browse Plugins reads only Axycord's `Axycord-Plugins` catalog. Message Logger,
ReviewDB, Translate and Last.fm now have separately maintained Axycord ports under
`mmaarij123`, replacing the previously removed inherited listings by explicit
maintainer request. Each has source, documentation, preserved licensing and a
signed 1.0.0 release. Their package/action/SDK identifiers use `mmaarij.axycord`.
An unpublished catalog (HTTP 404) displays the existing empty-list state.

Catalog entries can name a `variant` while retaining the same plugin ID, package,
version and signer. The browser distinguishes installed variants by APK size and
offers a same-version replacement for the other variant; it never offers a version
downgrade. Downloads allow up to 200 MiB and stream through a bounded buffer while
checking size and SHA-256. Partial or mismatched files are discarded. This supports
both Full and Compressed Emoji Replace listings. Release 1.0.1 includes this
support; v1.0 retains its old 50 MiB cap and requires a client update to show Full.
The catalog contains eight listings across seven source modules: the four new
ports, APlatformIndicators, Emoji Replace (Compressed and Full), and Permissions
Viewer. Existing release bytes/signers are preserved. Catalog CI verifies all
eight APKs and builds/lints/tests the source modules before publishing; the live
CDN index is verified. The four new ports fit published v1.0's size limit.
Six focused client JVM tests and app compatibility lint pass for variant selection
and bounded downloads. This source ships in 1.0.1; on-device variant installation
verification remains open.

Message Logger history and all ReviewDB text descendants explicitly resolve host
Discord normal/bold/semibold fonts, falling back to bundled Whitney faces rather
than system fonts. This includes dynamic rows and nested editors. ReviewDB vote
feedback is inline; Translate and Last.fm reuse native host text/settings/dialog
and presence views. Eight port regression tests and all four standalone source
CIs pass. History snapshots, translation subscriptions, ReviewDB executor shutdown
and Last.fm polling generations/text padding are hardened in the ports. Device
rendering, live account operations and third-party service behavior remain unverified.

See [docs/plugin-api.md](docs/plugin-api.md) for the current API, signer approval,
resource loading and contribution surfaces.

### Built-in Orbs Shop and Quests

Maarij's MIT-licensed Orbs Shop and Quests sources are integrated as native
features, independently of plugin discovery/loading. Separate registered Boolean
flags start disabled and participate in client settings backup. Enabled features
are accessible from Feature Flags and Billing Settings below User Settings.
Disabled feature rows are hidden immediately. Server Boosts remains an explicit
Coming soon destination. The settings toolbar contains Search only; Switch Account
sits below My Account, Debug ends Accessibility, and red Logout ends App Information.
Quest/Shop use native button styles, theme fonts and content balance labels.
Catalog thumbnails remain static. Clicking an avatar decoration, nameplate or
profile effect activates the native APNG renderer, with Pause/Replay controls;
previews do not equip items or depend on the separate equipped-cosmetic display
flags. This is an explicit animation opt-in confined to the shop preview, including
when reduced motion is enabled elsewhere. Focus loss, detach, variant changes and
closing the preview stop/cancel playback. Avatar and nameplate previews show only
their own surfaces; effects/frames use a full-width profile whose natural height
scrolls rather than shrinking the card to fit. Native effect layers now preserve
full-canvas bitmap proportions, positioned layer bounds and loop delays. The
plugin's separate animation renderer remains excluded.

Restorable native screens and session-bound calls gate both features on their
flags, Discord backend and original account credentials. Closing a screen,
disabling its flag or switching accounts cancels its pending feature calls;
detaching video releases playback. All REST endpoints extend `RestAPIInterface`
and use the default client transport. ExoPlayer's matching 2.19.1 HLS module is
added for quest videos. Catalog caches omit balances/purchases/credentials, and
redemption rechecks the current price, collection and balance after confirmation.
Quest progress records observed playback; desktop/console tasks remain tracked
on their supported platforms. Import revisions and licenses live in
[third_party/axycord-features](third_party/axycord-features/README.md).

Verification: 40 focused app JVM tests passed for settings section/menu order, Logout
icon/text tint, invite onboarding gates, catalog/prices, cache round trips,
effect layout, theme contrast, quest parsing/actions, saved video validation,
playback accounting, session gates and all 12 inherited endpoint request shapes.
Default-client metadata, flag registry, onboarding-store and invite-race tests
also passed. Full debug Kotlin/Java compilation and compatibility lint for both
the app and Plugin SDK passed. Missing recovered resources/assets/native libraries
were restored locally from the maintainer's November 24 checkout for the authorized
private debug build. Public source still omits those recovered inputs. The selected
shop-preview regression set passes 22 JVM tests covering catalog defaults, variant
assets, timing metadata, full-width effect geometry and nameplate rows. App
compatibility lint passed. The new native effect-loop/cleanup instrumentation
fixture compiles separately against the app classes; it has not run on a device.
The previous instrumentation compile reported outdated constructor/API calls in
EmbeddedActivityWebViewSmokeTest and NativeEngineLifecycleTest. Those fixtures now
match the current source signatures; their recompilation remains unverified.
No device or live redemption/quest verification was performed; runtime checks
remain open, including selected-preview animation and rendering on test hardware.

### Built-in Components V2 Fix and Active Now

Developer Options' Bot UI Kit renders native V2 examples for Text Display, Sections,
Thumbnail, Media Gallery, File, Separator and Container, including nested buttons.
Design System links to the same gallery. Chat V2 text supplies user/channel mention
navigation callbacks and native text selection. Buttons use generated binding,
36dp minimum height, 8dp corners and content-sized link widths.

Feature Flags now has separate pages for built-in features, chat, media, profiles/
channels, appearance/layout and cloud backup. Each page uses existing flag storage
and Axycord's existing feature catalogue.

Cloud Backup validates the saved quick-reaction emoji, role-color mode and proxy
preferences in their native formats. A restore that cannot prepare a rollback
snapshot exits without applying settings. Completed recovery consumes the staged
request before clearing the rollback journal; live account and device verification
remain open.

Pinned channel hoisting includes voice/stage rows and their participant/audience
children. Background lifecycle events publish idle only for an online preference,
then restore the saved status in the foreground. DND, manually idle and invisible
preferences stay authoritative. Recording views keep the screen awake until removed.

Send requests enforce nonce deduplication. Voice-note network failures leave a
failed local note for explicit retry instead of an indefinite network-backoff send.
Background workers also fail inactive pending voice notes older than five minutes
before attempting uploads. Concurrent recovery uses an atomic operation insertion.
Live playback, navigation, recording and presence checks remain open on a dedicated
device. The profile pronouns example now reads "e.g. he/him, she/her".
The focused message-send, channel-list, component, gallery, voice-session and
lifecycle suites have 137 passing tests and one existing Android-URI-dependent
skip. App/test compilation and app/Plugin API compatibility lint pass.

Maarij's MIT-licensed plugins are integrated behind separate Boolean flags, both
disabled by default and included in client settings backup. Source revisions and
original notices are recorded under `third_party/axycord-features/`.

Components V2 repairs project attachment metadata and incomplete Sections before
native component mapping for chat, search and forwarded snapshots. Stored messages
remain unchanged; wrapper and child order preserve interaction indices. Native
container views fit supported short text/single-media cards to content; other cards
retain their existing width. Visible thumbnail/gallery GIFs use the existing image
pipeline and GIF-autoplay preference. Spoilers, focus loss, hidden windows and detach
stop owned playback. Widths restore when the flag is off or a card is detached.
Changing this flag requires the offered app restart to refresh cached render models.

Active Now is a heading-free, swipeable carousel below the native DM header. Presence,
friend/ignored lists and permission-filtered voice states drive its carousel;
selecting a card opens the native user sheet. Non-bot profiles have a palette-aware
voice card with permission-rechecked joining through the existing microphone,
verification, spoiler, age, stage and capacity gates. View detachment disposes
subscriptions; turning the flag off disconnects voice/feed observation and hides
the feature. No plugin discovery, activity injector or extra network client is used.

The DM header uses the former bottom-tab search vector as one 48dp search action,
opening global search. The full search field and group-invite button are removed.
Bottom navigation and its customization list omit Search, including restored
visibility masks and old saved layout entries. Navigation enum ordinals remain
stable. The sidebar uses generated view binding and guards deferred scrolling
against view destruction. App compilation, resource linking and compatibility lint
pass. AAPT requires the named `noScroll` flag instead of literal `0` on the channel
header. On-device layout verification remains open.

Source checks pass: Kotlin syntax parsing for 23 changed/new files, XML parsing,
new string and binding references, flag registration/UI wiring, sidebar placement,
source-port comparison and original license/notice preservation. This is not type
checking or runtime verification. The maintainer subsequently authorized the 1.0
release build; current compiler and JVM evidence is recorded below.
Ported regression fixtures cover repair identity, attachment/snapshot boundaries,
interaction slots, compact width, owned animation cleanup, friend selection and
voice visibility/permissions. Their JVM suites pass, as do app compilation and
compatibility lint. Dedicated-device UI/voice checks remain open.

### Invite onboarding

Invite acceptance captures membership before the POST so subsequent guild
hydration cannot turn a fresh join into an apparent existing membership. Repeat
invites honor member completion flags and local completed state; established
members with missing member-cache data are not forced through onboarding again.
An explicitly started, unfinished flow can resume. Fresh joins, including rejoin
after leaving with stale local completion, still receive required onboarding.
Join-request verification retains priority over onboarding.

### Recent Mentions filters (2.0)

The bottom Mentions tab has no long-press search action. Its toolbar keeps
Bookmarks and adds the same themed filter icon used by global Search. A native
sheet provides independent Mentions you, Everyone and Roles checkboxes, initially
all selected; selections survive view/configuration restoration. Individual types
match the signed-in user's ID, the special-mention flag or that user's actual guild
role IDs. Selected types combine without duplicating messages. Selecting all three
preserves the endpoint's complete feed, including uncached historical role data.

Paging retains the unfiltered message cursor and fills short/empty filtered pages.
Repeated cursors stop further loading. Request generations reject queued responses
after a filter change or view destruction. Focused regression fixtures cover the
filter categories, pagination boundaries and existing message-navigation order.
All nine focused JVM tests, app/test compilation, resource linking and app Android
compatibility lint pass. This slice is published in 2.0;
device verification remains open.

## Feature Status

These are delivery statuses, not percentage-complete estimates. Structural
coverage and passing builds do not establish complete behavioral parity.

| Phase | Area | Status | Remaining verification/work |
| --- | --- | --- | --- |
| 0 | Build and XML shell | DONE | Maintain build and launch regressions |
| 1 | Resources, themes and custom views | IN PROGRESS | Qualifiers, accessibility, animations and full view behavior |
| 2 | Original native media spike | DONE | Historical x86_64 lifecycle evidence; not a blanket voice-parity claim |
| 3 | Core runtime and stores | IN PROGRESS | Reconcile remaining graph/init/reset seams and full semantic state |
| 4 | REST and Gateway | IN PROGRESS | Destination-store behavior, malformed payloads and live compatibility |
| 5 | Authentication and navigation | IN PROGRESS | Provider flows, required actions and full route/device matrix |
| 6 | Guilds and channels | IN PROGRESS | Reorder, permissions, lazy members, persistence and large-guild behavior |
| 7 | Messages and uploads | IN PROGRESS | Offline/reconnect reconciliation, retry, uploads and media regressions |
| 8 | Users and social features | IN PROGRESS | Profile/presence consistency and provider/device behavior |
| 9 | Notifications and background work | IN PROGRESS | Cold-process delivery, suppression and notification-action matrix |
| 10 | Settings and accounts | IN PROGRESS | Nullable updates, account/session flows and persistence regressions |
| 11 | Voice, calls and video | IN PROGRESS | Join/move/reconnect, audio routes, backgrounding, overlays and teardown |
| 12 | Extended features | IN PROGRESS | Activities, moderation, integrations and remaining behavioral parity |
| 13 | Billing and external integrations | IN PROGRESS | Project-owned products, OAuth/App Links and provider configuration |
| 14 | Release hardening | IN PROGRESS | Device/layout matrix, shrinking/keep rules and full regression boundary |
| 15 | Generated view bindings | IN PROGRESS | Remaining static view lookups and justified dynamic-lookup exceptions |

### Recorded evidence

- The source audit inventories a baseline of 3,133 tracked Kotlin files and parses all 475
  tracked XML files without XML errors. This is a static inventory, not a claim
  that every path has been exercised. The Kotlin parser has known grammar gaps;
  changed code is checked against the existing baseline rather than treated as
  compiler-verified by that parser. All 38 update-worker Node tests pass.
- Audit fixes include exact HTTPS-origin matching for embedded Activity navigation,
  request-generation-safe APNG cancellation and single-owner nameplate disposal,
  exact quest playback checkpoints with recovery after rejected jumps, and native
  display-name fallback for blank Active Now nicknames. Unreachable legacy OAuth
  serializers, duplicate send-update handling, an unused ack-work factory and HQ
  directory predicate, the obsolete bottom-search callback and plugin-era section
  disposal hook are removed. Persisted worker classes and public protocol/JNI
  contracts remain represented. Compact V2 cards retain one measurement cache per
  owned view instead of a map keyed by that same view. App compilation and
  compatibility lint pass; dedicated-device verification remains open.
- Instrumentation fixtures now use the current embedded-WebView constructor and
  media-engine parameters. The unused full-session WebView smoke fixture is removed;
  the test still checks hardened settings offline. This is a source correction,
  not a successful instrumentation compile or device run.
- The 1.0 release checks compile app Kotlin/Java, link resources, and pass app/SDK
  `NewApi` lint and all four SDK JVM tests. The full app run executes 2,443 tests:
  2,414 pass, 28 fail and one is skipped. Shop, Quest, Active Now, Components V2,
  invite onboarding, HTTPS-origin and updater suites pass. The registry fixture's
  old 34-flag count is updated to 38 for the four built-in features; the focused
  release set then passes all 85 JVM tests. The remaining
  full-suite failures need reconciliation; a successful release build does not
  establish a green full regression boundary. Instrumentation compilation remains
  blocked by stale `ProfileThemeLayoutTest` note bindings and theme signatures;
  no device tests are run. Firebase configuration was absent from the published
  1.0 APK, so its push transport is unavailable. Release builds display `Release 1.0` rather than
  the development label.

- Historical structural checkpoints recorded 1,228 retained layout variants,
  76/76 first-party custom-view classes and 83/83 typed reference Gateway events.
- The recorded REST ledger reached 264 effective historical routes; the modern
  generalized MFA route intentionally replaces the exact legacy TOTP template.
- Store, widget and DTO counts used different audit scopes and dates. No fresh
  whole-project behavioral coverage percentage is established here.

- A previous full verification boundary recorded 1,678 JVM tests and 59 connected
  tests, plus debug/release builds and lint. Those historical results are not a
  claim that the current worktree passes every check.
- Device observations have confirmed concurrent incoming/outgoing voice, camera,
  screen sharing and remote playback. The broader lifecycle/device matrix remains
  open, so Phase 11 remains in progress.
- The September 13 updater changes passed 21 focused JVM tests and 32 worker tests.
  The user confirmed an automatic update banner after an explicitly approved
  in-place downgrade to build 191 and resetting only `next_check`.
- Component link-preview embeds (`type: components`) reuse the Components V2 renderer for
  containers, markdown, separators, sections, media and read-only link buttons; a focused
  deserialization-to-row fixture passed before the in-place device install.
- Profile crops decode GIF and animated WebP through Fresco and encode animated GIF
  with `io.github.waynejo:androidndkgif:1.0.1` from Maven Central. Outputs use the
  existing `image_provider/` FileProvider root and retain `image/gif` upload MIME.
  Android runtime checks preserved all 96 distinct frames and 8,010 ms of the actual
  archived WebP avatar; GIF timing/transparency checks also passed. Crop chrome was
  visually checked, and archived-avatar downloads show the existing loading spinner.
  Debug build/in-place install passed; the user confirmed the corrected flow works.

### Notification hotfix 1.0.1

The approved Discord-compatible client configuration is restored from the local
Microcord checkout, with only its Android package selector changed to
`mmaarij.axycord`. Firebase project/app/sender identifiers remain unchanged;
provenance and the runtime verification checklist are in
`third_party/firebase-client/README.md`. Normal app builds require the Google
Services plugin: release resource-generation checks reject missing configuration
and a mismatched package. All 28 selected notification JVM tests and app/SDK
Android compatibility lint pass.

A narrow Firebase Installations probe using Axycord's actual package and release
certificate was accepted and received an installation authentication token; the
temporary installation was deleted without logging or saving credentials. The
maintainer subsequently confirmed notifications arriving on a friend's phone and
approved public release on November 26, 2026. Exact cold-process, suppression,
token-refresh and notification-action coverage remains unverified; Phase 9 stays
in progress.

[Public release v1.0.1](https://github.com/Axycord/Axycord/releases/tag/v1.0.1)
publishes the tested candidate from `0185f82a3298cf38e9d981d2433d84c6a1225789`,
version code `217852506`, with the same signing identity as v1.0. All five APKs
were verified for Firebase resources, notification components, package/version,
embedded source revision and v1/v2 signatures. The release includes its updater
manifest and checksums and is marked latest stable.

### Release 4.0

[Public release v4.0](https://github.com/Axycord/Axycord/releases/tag/v4.0), dated
7 December 2026, publishes source `892a09d039c854091d0abbb5349a1dff80ca2aa7`, version name `4.0`
and version code `218781055`. The canceled server-management
batch was reverted while preserving Switch Accounts blue. The approved recent
ports and 16 selected older improvements are recorded in the upstream inventory;
the existing Overview save fix is retained. Release notes also cover the earlier
client fixes preserved before the rollback boundary.

All 148 focused app JVM checks, four Plugin API ABI tests, app/SDK debug and
release compatibility lint, and the clean signed release build pass. All five
APKs pass v1/v2 signature, package/version/source/build-label, Firebase/service,
ZIP alignment and native ABI byte checks. Canceled expansion class descriptors
are absent. The universal APK is `169720949` bytes with SHA-256
`85903a9327731eff9b54e3e8857d218e0f4227bdd5a04cef8654c1bc709657a7`. The source tag, seven GitHub asset digests, public
manifest/checksum downloads and latest-stable selection are verified. No
BlueStacks/device/live-backend tests were performed in this pass.
The full Windows clean build used in-process Kotlin compilation with an 8 GiB
Gradle heap and one worker after the default compiler heap was exhausted. A
pre-existing reified span inference error was resolved with an explicit
`CharacterStyle` array and generated binding in the boost-price view.

### Release 3.1

[Public release v3.1](https://github.com/Axycord/Axycord/releases/tag/v3.1), dated
30 November 2026, publishes source `02067902dd6df2f0987fe43c0800d5ca4d8da467`,
version name `3.1` and version code `218211024`. It replaces the
badge directory with owner-scoped collections, details, profile customization,
server-persisted ordering/visibility and verified badge/profile request metadata.
The package and signing identity are unchanged. README links and notes use
30 November 2026. The signed release build, app/SDK release compatibility lint
and four SDK ABI tests pass, alongside the 53 focused badge/profile checks above.
All five APKs pass v1/v2 signature, package/version/source, release-label,
Firebase/service, native ABI and ZIP-alignment verification. The universal APK
is `169516152` bytes with SHA-256
`18e6b4da7428da8c6608d528331515ccf6e3613c26b806bee79bfeab0bb3f7fa`.
The source tag, seven server asset digests, public updater manifest/checksum
downloads and GitHub latest-stable selection are verified. Dedicated-emulator
coverage and remaining unconfirmed live interactions are recorded in the badge
section above; emulator login/data were preserved.

### Release 3.0

[Public release v3.0](https://github.com/Axycord/Axycord/releases/tag/v3.0), dated
30 November 2026, publishes source `d17adcbd1aea0fad798f0837d8d62b91f9994da6`,
version name `3.0` and version code `218150838`, with the unchanged
`mmaarij.axycord` package and existing v1/v2 signing identity. It includes the
post-2.0 voice-note player, call/avatar/header repairs, themed skeleton loaders,
badge directory/visibility controls, screen-capture lifecycle repairs, separate
chat/header status flags and one Axycord Support link. README release notes and
download links are dated 30 November 2026. The custom Axycord badge/registry is
deferred. The signed release build, app/SDK release compatibility lint, 16 focused
updater tests and four SDK ABI tests pass, in addition to the source checks above.
All five APKs pass signature, package/version/source, release-label, Firebase and
voice-playback-service, native ABI and ZIP-alignment verification. The universal
APK is `169467361` bytes with SHA-256
`6caf39aa70881b4d4f2345950fe296e29f8ff554260c9034078ec8fb6af65b13`.
The published tag, seven server asset digests, public manifest/checksum downloads
and GitHub latest-stable selection are verified. The existing device-verification
targets above remain open; no phone was used for release checks.

### Release 2.0

[Public release v2.0](https://github.com/Axycord/Axycord/releases/tag/v2.0)
publishes source `4f006deca802164ff598afe54761e8b8cea3294d`, version code
`217963788`, version name `2.0`, and the visible `Release 2.0` label. It includes
the VC participant-control fixes and Recent Mentions filters. The release keeps
the v1.0/v1.0.1 signing identity and package `mmaarij.axycord` for in-place updates.

All five APKs passed v1/v2 signature, package/version/source, release-label,
Firebase options/components, ZIP alignment and per-ABI native-byte verification.
The updater manifest binds the universal APK's size `169433734` and SHA-256
`306434f7d22ac88098e0b1a14aa9b4fbe17a06008a23337b3f24aac24c169300`.
Release preparation passes app/SDK release Android compatibility lint, 25 selected
updater/Mentions JVM tests and four SDK ABI tests, in addition to the 53 VC/source
tests recorded above. The tag, all seven server asset digests, public manifest
and checksum downloads were verified, and GitHub's public latest endpoint served
v2.0 at publication. Live-device volume/mute/move, reconnect and UI verification remain open;
Phase 11 remains in progress.

## Compatibility Decisions

| Area | Retained decision |
| --- | --- |
| Axycord branding | Maintained by `mmaarij`. Client text, source/resource names and theme exports use Axycord. Application ID is `mmaarij.axycord`, version name is `3.1`, and updates come from `Axycord/Axycord` GitHub Releases. Plugin API, Gradle IDs and codegen use `mmaarij.axycord`; plugins require a rebuild against the renamed SDK. Cloud backup and theme imports retain legacy format compatibility. Discord namespaces and JNI names preserve their binary contracts. |
| Modern features | Backport confirmed modern usernames, profile cosmetics, polls, forwarding, bot components, Apps/Activities and other explicitly requested features without replacing the native UI architecture |
| Display names | Use the shared guild nickname/global name/username resolution; do not invent precedence separately per screen |
| Gateway | Use zstd only, streaming Gson and CLIENT_STATE_V2; the Fastjson2 experiment and zlib fallback were removed |
| REST identity | One default Discord client-metadata transport; endpoint-specific parallel RN clients are retired |
| Captcha | Shared bounded challenge handling; hCaptcha is supported, unsupported challenge providers fail explicitly |
| Activity OAuth | Explicit user authorization; bearer authentication must not receive the Discord account token or cookies |
| Native binaries | Compiled bridge preservation was approved where public artifacts could not satisfy the exact JNI contract; keep provenance and lifecycle checks |
| Firebase | Reuse of Discord's client-side FCM configuration was explicitly approved on 2026-08-11; Admin/service-account credentials are excluded |
| Giphy | The embedded API key is a public client key, confirmed by the user; retain it |
| External services | Missing project-owned OAuth, products or signing relationships must degrade safely; Samsung OAuth is out of scope |
| Signing | Axycord builds use a stable maintainer-supplied `app/axycord-dev.keystore`. Local development defaults use the `axycord` alias/password. CI restores that identity from `AXYCORD_KEYSTORE_BASE64`; signing files are excluded from Git. |
| Releases | The manual Axycord Build workflow saves APKs and the update manifest as GitHub Actions artifacts. Stable app releases are published in `Axycord/Axycord`. |
| Vendored dependency | `com.github.mmin18:RealtimeBlurView:82df3520b4` (v1.2.1, Apache 2.0) is checked in as an AAR under `third_party/maven` and resolved from there: JitPack stopped serving that version (404), so a machine without a warm Gradle cache could not build. The older `f54dc3c34d` that JitPack still serves lacks v1.2.1's fallback blur implementation, so it was not substituted |
| CI runner | `.github/workflows/build.yml` builds the current Axycord checkout on Ubuntu with JDK 21. Recovered Android resources, native libraries and the signing identity must be supplied before APK builds can complete. The workflow has not been run end to end in this checkout. |
| Version identity | Source SHA and commit timestamp identify builds; versionCode is commit timestamp minus the 2020 epoch, not the CI build number |
| Bookmarks | Synced viewing, jumping and removal are retained; local bookmark creation was withdrawn by user request |
| Nearby friends | Removed by user request; the retired Google Nearby Messages backend has no supported transport |
| Diagnostics | Redact tokens, cookies, passwords, MFA/captcha values and message content, including exception text |
| Resource compatibility | Restore first-party attributes; let dependencies own their attributes. Retain decoded-layout compatibility repairs and the inherited lint baseline |
| Observer errors | Preserve the DEX-proven `ObservationDeck` exception/log-level behavior; do not remove it based on incomplete JADX output |
| Minimum API safety | `NewApi` lint is fatal for `:app` and `:plugin-api` (CI step before the debug build), because one call newer than minSdk 23 crashed Android 6 at launch. Desugaring does not rewrite `CompletableFuture`, so plugin startup uses the `streamsupport-cfuture` backport; `java.time` and streams are desugared and fine |
| Custom themes | Runtime `ResourcesLoader` overlay (API 30+, no hooks): a generated resource table replaces palette colors and a placeholder overlay style that every themed context applies. Format is Aliucord theme JSON plus `attrs`/`axycord`; Aliucord's by-value color swaps are replayed through a table generated from the reference. Icon tints, fonts and sounds are table entries served by the loader's `AssetsProvider`; the background image is baked once and shown per Themer's transparency modes. Android 6-10 keep the built-in themes. Discord's Nitro client themes (23 presets, and custom themes synced from other clients) are generated into the lowest layer; anyone can apply one, and it syncs only for Nitro; see [docs/theming.md](docs/theming.md) |
| Report flow | The modern report menu is parsed leniently: element types newer than 126.21 (free text, dropdowns, radio groups) are skipped, not rendered. The post-report Block button uses the standard fit button size instead of the reference's 32dp, by user request |
| Guild header | RN's guild actions row (search, invite, events) replaces the reference events row, and every community server gets RN's Browse Channels row (Channels & Roles once onboarding has prompts), by user request |
| Startup caches | The channels, guilds and roles Persister caches (the startup-critical, largest ones) bypass Kryo's reflective field serializer: `@CachedFormat` models get a field-by-field codec generated at compile time by the `:cache-codegen` KSP processor, approved by the user on 2026-11-13. Each file's header carries a generated layout hash, so a model change discards the cache and the gateway refills it at READY (the restore drops guild versions whose data was lost). Measured on a 10.5k-channel account: cache restore 175 ms → ~50 ms. kotlinx.serialization was prototyped and rejected, decoding channels about 2x slower than the hand-written equivalent |
| ConstraintLayout helpers | `DiscordViewInflater` swaps every inflated `<Barrier>`/`<Group>` for a subclass that resolves `constraint_referenced_ids` once per process; ConstraintLayout's own name lookup (reflection, then `getIdentifier`, repeated on every attach) cost ~30 ms of the first chat frame. Recovered layouts are unchanged |
| Network routing | By user request (2026-11-13): a proxy (`ClientProxy`, an app-wide `ProxySelector`; voice UDP, WebViews and DownloadManager are not covered) and alternative backends (`ClientBackend`: API, CDN, media, Gateway and web hosts, Spacebar discovery). The backend is fixed per process and can only be changed while signed out; each stored account records its backend, and switching to an account on another backend restarts onto it so a token never reaches another server. Endpoints must be https/wss |
| Tablet mode | By user request (2026-11-23): windows at least 720dp wide (tablets, WSA/desktop windows) dock the guild and channel list beside the chat like the desktop client, with a user panel (`HomeUserPanel`) at its foot in place of the bottom tab bar; Friends, Mentions and Settings open beside the list. The member list docks on the right, toggled by the members button and shown by default from 1100dp. Pushed screens, settings and mentions cap at 840dp and bottom sheets at 600dp, centred; chat media caps at 550dp and embed, file and app cards at 432dp, as on desktop. `OverlappingPanelsLayout.isDocked` gates it; narrower windows keep the reference's sliding panels. Checked on WSA |
| Mention search | `@name` autocomplete shows a loading row while its gateway member search is out, by user request; the reference shows nothing. The request's nonce is its guild id (126.21 and React Native send none), so only an autocomplete `GUILD_MEMBERS_CHUNK` clears the row; a 10 s timeout covers a lost reply |

Exact dependency versions belong in the version catalog, not in historical
installation logs. Reference-specific behavioral deviations remain documented
beside the implementation; investigate their evidence before changing them.

## Updater and Distribution

- Stable releases are published at https://github.com/Axycord/Axycord/releases.
- The app queries GitHub's public latest-release API, then reads the release's
  `update-manifest.json` and universal APK. Drafts and prereleases are excluded.
  No published release is treated as no available update.
- Each release must attach the same build's `app-universal-release.apk` (or
  `app-release.apk`) and generated manifest. The manifest binds source identity,
  package/version, universal APK size and SHA-256. GitHub asset digests cover
  optional per-architecture APKs and baseline profiles.
- Downloads are restricted to the configured repository and release. Downloaded
  bytes, APK package `mmaarij.axycord`, version and signing identity are verified
  before installation. Version name is currently `2.0`.
- Release descriptions provide notes. GitHub's compare API supplies commit history
  when available, with release notes retained if comparison is unavailable.
- Automatic checks run on foreground entry, at most once every six hours for the
  same source build. Checks and update notices reuse the existing settings and UI.
- Downloads and installation start through the user's actions. DownloadManager
  owns background downloads. Optional verified baseline profiles install beside
  their APK through PackageInstaller, falling back to the APK-only installer.
- Older persisted worker downloads remain readable. The worker under
  `tools/update-worker/` is optional legacy tooling configured for Axycord's
  GitHub repository. Its Cloudflare account and custom domain are maintainer-supplied.

Publishing requirements are documented in README.md under Publishing app updates.

## Open Work and Risks

1. **Runtime parity:** verify remaining store dependencies, screen actions and
   lifecycle behavior against the reference and controlled runtime observations.
   Do not carry obsolete missing-class lists forward as current facts.
2. **Messaging reliability:** exercise offline sends, reconnects, upload retries,
   optimistic replies, pagination and recycled media under poor connectivity.
3. **Voice and notifications:** complete background/cold-process, device-switch,
   reconnect and teardown checks on dedicated test hardware.
4. **Integrations:** project-owned OAuth/App Links and billing products remain
   separate from reconstructing the UI and transport. New Spotify account linking
   and unsupported captcha providers require their own confirmed integration work.
5. **UI coverage:** finish static view-binding migration and validate RTL, large
   fonts, tablet/landscape layouts, accessibility and dynamic profile palettes.
   Custom themes are checked on Android 16 only; icon tints, wallpapers, fonts
   and sounds still need a device pass, and Android 11-13 is unverified.
6. **Release checks:** reconcile the full-suite failures in Gateway, store fixtures,
   premium slots, missing compiled-theme XML fixtures, application directory/launcher,
   channel-list MFA separator, expression/voice payload contracts and Home UI delivery.
   Update `ProfileThemeLayoutTest` for current note bindings and theme signatures.
   The full regression boundary remains open.
7. **Minimum Android version:** resolve the historical API 21 contract against the
   current API 23 build; do not silently claim support for devices the APK excludes.
8. **Backend drift:** use sanitized runtime traffic to resolve uncertain HTTP and
   Gateway behavior. Source presence alone is not proof that a route still works.

## Reference Evidence

| Source | Use |
| --- | --- |
| Controlled runtime observations | Actual client, backend and device behavior |
| DEX/smali, `javap`, Vineflower output | Exact signatures, instructions, declaration order and missing JADX bodies |
| Manifest, resources and payloads | UI structure, platform contracts and serialization |
| Kotlin metadata and callers | Nullability, names and corroboration |
| Decompiled JADX Java | Navigation aid; verify incomplete or suspicious bodies against stronger evidence |

The local reference locations and detailed interpretation rules are in
[AGENTS.md](AGENTS.md). A broken decompile is an unresolved evidence gap, not
permission to invent behavior. Enum ordinals come from bytecode, and apparent
constructor defaults must be checked against synthetic constructor masks.

## Reconstruction Campaign

Work in complete vertical slices: dependencies and state first, then UI and
verification. When contributors work concurrently:

- Assign exclusive file ownership and agree on cross-package API names.
- Use `scripts/build.sh` for every Gradle invocation and wait for its lock.
- Coordinate Git operations; never stage or overwrite another contributor's work.
- Defer cross-package cleanup to its owner and leave files self-consistent.

### Definition of done

A slice needs reference/runtime evidence, complete state and UI behavior, a
meaningful regression check and the relevant successful build checks. Loading,
empty, error, lifecycle and accessibility behavior are part of the feature.
List anything unverified explicitly; placeholders do not count as parity.

Handoffs should name the changed paths, behavior, checks and unresolved issues.
For remaining work, give the target path, reference source and next action.
Keep durable conclusions in the relevant section of this plan, not a session log.

## Verification

Run from the repository root; use Git Bash on Windows:

```bash
bash scripts/build.sh :app:assembleDebug
bash scripts/build.sh :app:testDebugUnitTest --tests 'com.discord.utilities.updates.AppUpdateTest'
bash scripts/build.sh :app:lintDebug
bash scripts/build.sh :app:assembleRelease :app:generateReleaseUpdateManifest
node --test tools/update-worker/worker.test.mjs
```

Use `--offline` only when the required dependencies are cached. Broader tests
and release checks are required before closing their corresponding phases, not
after every small edit.

Preserve the user's installed app and login. Never uninstall, clear app data or
run connected/Orchestrator tests on the daily-use A065 (`188b1209`). Use a
dedicated emulator/device for instrumentation. Device updates are in-place;
an explicitly approved downgrade must also retain data. Stop on signing/version
conflicts rather than falling back to uninstalling.

## Axycord 4.2 release scope

- Reduce cold-start work across local caches and keep fast-connect state until cache restore completes.
- Defer nonessential startup work and hidden panels; avoid unnecessary loading fades, chat row work, and repeated placeholder decoding. Rebind media only when its available width changes.
- Remove Google Play purchases while retaining non-Play settings.
