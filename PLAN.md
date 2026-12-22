# Axycord Development Plan

Keep this file limited to the published baseline, unresolved work and constraints
future changes depend on. Implementation and release history live in Git and
[release notes](https://github.com/Axycord/Axycord/releases).
[README.md](README.md) covers setup and distribution; [AGENTS.md](AGENTS.md)
contains the detailed development rules.

## Current baseline

[Axycord v6.1](https://github.com/Axycord/Axycord/releases/tag/v6.1) adds
Solid, Rounded and Glass icon packs, native optional syntax highlighting,
and the server Bans header count. It also repairs manual typing indicator
emoji selection and Nitro display name style hydration, rendering and cache
persistence. The three new packs share 486 mapped UI resource names with
Minimal and Duotone; Glass uses shared gradients to avoid resource duplication.
The account presentation cache has a new version; authentication storage is
unchanged. Full phone coverage remains to be checked.

[Axycord v6.0](https://github.com/Axycord/Axycord/releases/tag/v6.0) adds
optional native LaTeX, customizable typing indicators, Minimal and Duotone
icon packs, a refreshed video-only Quests screen, and recycled Orbs Shop
catalog rows. See the release notes for the full changes and the priorities
below for remaining device and backend verification.

[Axycord v5.4](https://github.com/Axycord/Axycord/releases/tag/v5.4) keeps the
voice overlay alive across channel changes and prevents normal service teardown
from being treated as a dismissal. Incomplete Profile Board widgets are skipped
without hiding the rest of the profile. Axycord badge features stay enabled.


[Axycord v5.3](https://github.com/Axycord/Axycord/releases/tag/v5.3) adds a
SuperPlugin update section to Settings → Updates. It reads the official catalog
from GitHub rather than jsDelivr, checks the installed signer and version, and
asks Android to confirm a verified update. The plugin release and catalog entry
can be updated independently of the host app. Plugin API stays at level 3.

[Axycord v5.2](https://github.com/Axycord/Axycord/releases/tag/v5.2) adds
Discover Apps, Android share improvements, chat and attachment fixes, and
backend-aware account and notification fixes. In native Add to Server, each
requested permission can be removed from a new install before authorization.
Existing bot roles and slash-command settings are not changed. Apps requiring
external authorization still open the browser. Fixture checks do not establish
complete backend, device or feature parity.

## Open priorities and blockers

### Integrations and feature gaps

- Optional icon packs: default-off Feature Flags > Extra (Axycord Only),
  with an inline gear for Default, Minimal, Duotone, Solid, Rounded and Glass.
  All five alternatives cover 486 mapped UI drawable names; Default retains
  original art. Use the existing API 30+ theme resource loader and native
  cloud-backup registry. Unmapped, multicolored, decorative, brand and status
  assets keep their original drawables. Distinct settings, video and locked
  channel icons are included; Glass has 55 shared gradients instead of 982
  inline instances. Final resource linking and focused selector tests passed;
  full device-wide icon coverage remains unverified.
- Syntax Highlighting is default-off under Extra (Axycord Only) and uses
  Cloud Backup. The offline tokenizer preserves source text and leaves
  unfamiliar languages and ordinary code or LaTeX fallbacks intact. Recheck
  appearance on custom themes and large messages on a phone.
- Nitro display name styles preserve account and server font/effect/color through
  partial updates, explicit clears and account-cache restoration. The shared
  profile renderer gives the chosen font priority over the app's ordinary font;
  compact user-name rows use the appropriate font-only rendering. Profile and
  font tests passed; verify live account, guild and accessibility behavior.
- Server Bans header resolves the unfiltered count from paginated responses
  while visible; it displays a lower bound until the final page and updates
  with ban/unban events. Verify very large guilds and live moderation changes.

- Custom Typing Indicator uses the observed Discord account PATCH and TYPING_START
  event. Confirm save/reset, full Nitro eligibility, multi-typer fallback, emoji
  permissions, experimental words and account switching on a private test build.
  The editor includes live emoji previews, permitted server-emoji randomization,
  and power-of-two CDN sizing independent of viewer guild membership. Manual
  selection now follows the same eligible emoji policy as Surprise Me, with
  separate slot results instead of the reaction picker context. The
  maintainer approved the private build after feedback; 25 focused checks passed.
  Broader cross-account and permission combinations remain unverified.
- Native LaTeX renders supported math in chat code spans offline. It defaults off
  under Feature Flags → Extra (Axycord Only); its Boolean uses Cloud Backup.
  Native rendering no longer skips when an older SuperPlugin lacks LaTeX;
  completed spans display incrementally, startup tolerates slow initialization,
  and ordinary dollar-delimited math is also recognized. Eight focused LaTeX
  checks and four offline MathJax samples passed. Cloud restore remains to verify.

- Verify Astro's end-to-end installation on an authorized test account. Exercise
  native account/server installs, permissions, cancellation, failed grants and
  legitimate browser handoffs without assuming every app supports native consent.
- Installed-app management supports app-wide command overrides; per-command
  permission editors and command-list search remain unimplemented. Favorites
  does not show stage speaker rows; voice channels sort below text in each section.
- The report flow skips newer free-text, dropdown and radio-group elements;
  rendering those inputs remains unfinished.
- New Spotify linking, project-owned OAuth/App Links and billing products need
  confirmed provider configuration and separate implementation scope. Unsupported
  captcha providers must fail explicitly. Samsung OAuth remains out of scope.
- The custom Axycord badge/opt-in registry remains deferred. Disable Tablet Mode
  was declined. Do not revive either without approval, or reintroduce removed
  Nearby Friends, local bookmark creation or Google Play purchase flows.

### Runtime and messaging reliability

- Verify store dependency/init/reset seams, cached startup and READY hydration,
  permissions, lazy members, large guilds, persistence, profile/presence consistency,
  account/session transitions, required actions and navigation lifecycles.
- Exercise offline/reconnect sends, nonce deduplication, failed attachment and
  voice-note retry/recovery, optimistic replies, pagination, unread landing and
  recycled media under poor connectivity. Recheck repeat-invite onboarding and
  Recent Mentions filtering/paging on device.
- Resolve uncertain HTTP/Gateway behavior from sanitized runtime traffic and
  controlled reference observations. Recheck old findings against current source;
  do not carry obsolete missing-class lists forward as present defects.

### Voice, background work and notifications

- Live-check volume/mute, disconnect, permitted/rejected moves, reconnect, audio
  routes, device switching, backgrounding, overlays and teardown. Primary targets:
  `WidgetUserSheet.kt`, `VoiceTransport.kt` and their owning stores/RTC engine.
- Verify voice-note playback while scrolling, switching DMs and locking the screen;
  mini-player position, media controls, audio focus and account-change cleanup.
  Targets: `VoiceMessagePlaybackService.kt`, `VoiceMessageMiniPlayer.kt` and
  `VoiceMessageView.kt` under `app/src/main/java/com/discord/`.
- Verify screen-share rotation, split screen, quality changes, stop/start and late
  joins in `rtcconnection/mediaengine/ScreenCapturer.kt`, plus simultaneous stream
  playback. Locked recording wake behavior and automatic idle/online transitions
  still need dedicated-device checks.
- Complete cold/frozen-process notification delivery, suppression, token refresh,
  actions and teardown checks. Existing notification delivery evidence does not
  close this broader matrix.

### UI, account isolation and external services

- Finish remaining static view-binding migration and validate RTL, large fonts,
  accessibility, tablet/landscape layouts, dynamic profile palettes and scroll
  bounce/reduced motion. Recorded custom-theme device evidence is limited to
  Android 16; Android 11–13, icon tints, wallpapers, fonts and sounds need checks.
- Check header/search navigation across channel switches, long/RTL names and narrow
  windows; independent chat/header status flags; normal/compact/failed rows; and
  retained single-search DM navigation. Targets include `ToolbarTitleLayout.kt`,
  `WidgetHome.kt`, `WidgetSettingsFeatureFlags.kt` and message holders.
- Verify badge Nitro-specific dragging and isolation across two live accounts;
  cloud backup/rollback across accounts; plugin variant installs, rendering and
  third-party service behavior. Fixture coverage is not live-account evidence.
- Orbs Shop catalog rows now recycle in a bounded viewport. Show More appends rows;
  static artwork requests use tile dimensions and release on detach. Measure scrolling
  FPS and memory with expanded Effects and Frames on approved hardware.
- Quests shows mobile video tasks only in Current and Claimed, excluding quests
  requiring desktop or console tasks. Verify the refreshed cards, theme contrast
  and genuine mobile playback/claim flow on approved hardware.
- Verify Shop/Quest previews, animation cleanup, account/flag cancellation,
  redemption/playback progress and Server Boost transfers on approved hardware
  and accounts. Paid or destructive operations require explicit authorization.

### Regression and build coverage

- Establish a current full regression boundary. Earlier reports flagged Gateway/
  store fixtures, premium slots, compiled-theme XML fixtures, application directory/
  launcher behavior, channel-list MFA separators, expression/voice payloads and
  Home UI delivery. Recheck these rather than assume the old failures still apply.
- Reconcile `ProfileThemeLayoutTest` note bindings/theme signatures and confirm
  instrumentation compilation, including `EmbeddedActivityWebViewSmokeTest` and
  `NativeEngineLifecycleTest`; source corrections alone did not verify compilation.
- Verify the CI resource/signing-input setup end to end, release shrinking/keep
  rules when enabled, and the device/layout matrix. Historical test totals are
  not a current green suite. Android 5/API 21 support is not established; the
  current APK requires API 23.

## Key constraints

| Area | Contract |
| --- | --- |
| Platform | Kotlin, Android Views/XML and the existing store/dispatcher/fragment architecture; Discord 126.21 plus explicitly approved modern behavior |
| Identity | Application ID `mmaarij.axycord`; Android namespace `com.discord`; native/JNI names stay exact |
| Build | Minimum SDK 23, target 36, compile 37; JDK 21. API 21 remains a historical goal, not supported-device coverage |
| Plugins | Plugin API level 3 and `mmaarij.axycord` SDK/Gradle identifiers; preserve public contracts and signer/variant compatibility; see [Plugin API](docs/plugin-api.md) |
| Resources/native | Preserve recovered assets/layout variants, native binaries and JNI descriptors. Reference files are read-only; omitted local inputs are required for builds |
| Signing | Preserve the maintainer's installed-app signing identity; never commit keystores or credentials |

- All `StoreV2` mutations use the registered StoreStream dispatcher. Preserve typed
  wire models, null/default semantics and account-scoped state. Generated cache
  layout/hash changes must invalidate stale caches and allow Gateway hydration.
  Do not block first UI on nonessential setup or discard Fast Connect state early.
- Discord endpoints use `RestAPI.api` and client metadata; retain the documented,
  endpoint-scoped badge/profile context override. Guild edits send sparse PATCHes,
  explicit nulls only for deliberate clears, and preserve unknown suppression bits.
  See [server settings](docs/server-settings-audit.md) and [badges](docs/badge-directory.md).
- Keep Discord tokens/cookies out of external Activity/OAuth/update transports.
  Backend selection is process-bound; switch backends only while signed out and
  preserve per-account backend isolation. Never weaken TLS or log private content,
  tokens, passwords, MFA/captcha values or credentials. Firebase's approved client
  configuration does not authorize Admin/service-account credentials.
- Use first-party themed controls, Discord fonts, generated bindings and
  lifecycle-owned subscriptions. Profile children use the resolved profile palette.
  Preserve navigation, touch targets and reduced-motion behavior. Runtime custom
  themes use the existing overlay system (API 30+); see [theming](docs/theming.md).
- Voice and streams keep separate native contexts. Screen-share resizing must not
  block the frame-delivery thread. Voice notes retain one owned playback session;
  recycling chat rows must not stop it. Stop owned animation/media on teardown.
- Retain server-backed badge ownership/visibility/order, Nitro protection and
  genuine entitlement checks. Target-profile data must never fall back to the
  viewer's collection. Keep settings, cloud-backup and worker format compatibility;
  feature gates must protect behavior, not only hide menu rows. Double Tap to React
  and Tap Tap remain mutually exclusive.
- Preserve the single-search DM entry, fixed `#5865F2` Switch Accounts text/icon,
  separate status-indicator choices and the current server-divider behavior.
  Built-in features remain independent of plugin discovery; the plugin browser
  uses only Axycord's catalog. Plugins execute in-process and are not sandboxed.
- Updater releases come from `Axycord/Axycord`; stable checks exclude drafts and
  prereleases. Source SHA and commit timestamp identify builds; versionCode is
  commit time minus the 2020 epoch. APKs and the generated manifest must be from
  one build, with verified package, signer, version, size and SHA-256. Downloads/
  installs remain user-initiated. See README publishing requirements.

## Reconstruction Campaign

Work in complete vertical slices with reference/runtime evidence, complete state
and UI behavior, focused regression checks and explicit unverified limits. When
working concurrently, assign exclusive file ownership, agree shared APIs and
coordinate Git operations without overwriting others' work. Keep files complete;
record durable decisions here and actionable remaining paths in handoffs.

## Verification boundaries

Use `scripts/build.sh` for every Gradle invocation and respect its shared lock.
Run focused checks for the change and fatal `NewApi` lint for app/Plugin API;
broader regression and release checks follow the actual scope. Build commands and
setup belong in README. Passing compilation, fixtures or screen inflation alone
must not be described as full device/backend parity.

No BlueStacks/device testing is authorized until the maintainer reauthorizes it.
Never uninstall, clear app data, reset/logout an account or run connected/
Orchestrator tests on the daily-use A065 (`188b1209`). Authorized device updates
must retain data; stop on signing/version conflicts instead of uninstalling.
