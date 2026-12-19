<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Axycord" width="112" height="112">
</p>

<h1 align="center">Axycord</h1>

<p align="center">
  A native Android Discord client with custom themes, plugins, and modern profile features.
</p>

<p align="center">
  <a href="https://github.com/Axycord/Axycord/releases/latest">Download</a> ·
  <a href="https://github.com/Axycord/Axycord-Plugins">Plugins</a> ·
  <a href="docs/plugin-api.md">Documentation</a> ·
  <a href="https://discord.gg/hybgNPC4e5">Community</a> ·
  <a href="LICENSE">License</a>
</p>

---

Axycord brings Discord's messaging, communities, and voice features to a native
Android interface, with additional controls for appearance, profiles, and
extensions. Built with Kotlin and Android Views, it is maintained by **Maarij**.

## Download

**Current release:** [Axycord 5.4](https://github.com/Axycord/Axycord/releases/tag/v5.4)
— released 19 December 2026. Requires **Android 6.0 or newer**.

| Build | Recommended for |
| --- | --- |
| [Universal APK](https://github.com/Axycord/Axycord/releases/download/v5.4/app-universal-release.apk) | Any supported device; choose this if you are unsure |
| [ARM64 APK](https://github.com/Axycord/Axycord/releases/download/v5.4/app-arm64-v8a-release.apk) | Most current Android phones |
| [ARMv7 APK](https://github.com/Axycord/Axycord/releases/download/v5.4/app-armeabi-v7a-release.apk) | Devices running 32-bit ARM Android |
| [x86-64 APK](https://github.com/Axycord/Axycord/releases/download/v5.4/app-x86_64-release.apk) | Devices and emulators running 64-bit x86 Android |
| [x86 APK](https://github.com/Axycord/Axycord/releases/download/v5.4/app-x86-release.apk) | Devices and emulators running 32-bit x86 Android |

Download an APK, open it on your device, and follow Android's installation
prompt. To update, install over your existing Axycord installation and restart
the app. Official updates keep the same package and signing identity so your
login and app data are retained.

Axycord checks GitHub for stable updates and provides manual checks through its
**Updates** screen. You control downloads and installation; the updater checks
APK integrity, package, version, and signing identity before installation.

[Release notes](https://github.com/Axycord/Axycord/releases/tag/v5.4) ·
[Checksums](https://github.com/Axycord/Axycord/releases/download/v5.4/SHA256SUMS.txt) ·
[Release history](https://github.com/Axycord/Axycord/releases)

## What's new in 5.4

- Keeps the voice overlay visible while switching voice channels and allows it to return on the next call after service teardown.
- Keeps profiles usable when a Profile Board widget is missing information or uses an unsupported type. Axycord's Badge Directory and customization remain available.

## What's new in 5.3

- **Settings → Updates** checks for a newer version of the installed official SuperPlugin alongside Axycord. Tap **Update SuperPlugin** and confirm in Android; it never installs silently.
- SuperPlugin update checks read the official GitHub publishing branch directly, so a stale plugin CDN response will not hide a published update.
- To ship a SuperPlugin update without rebuilding Axycord, publish the signed APK to SuperPlugin Releases and update its entry in the official catalog. Keep the same package and signer, bump its version code, and let the catalog publish to `builds`.

## What's new in 5.2

### Chat and media

- Fixed unread DM badges that could stay stuck after opening a conversation loaded late.
- Kept the chat composer aligned during Smooth Keyboard animations and fixed the Jump to Present button's shadow on transparent themes.
- Added **Tap to copy code** in Feature Flags for inline code and code blocks.
- Added **More Reactions** and larger emoji to message quick actions.
- Added direct image cropping from attachment previews.

### Apps and sharing

- Added an **Apps** tab to Discover and refreshed the Android share screen with recent destinations and emoji input.
- In native **Add to Server** authorization, review and uncheck individual requested bot permissions, including **Administrator** and **Send Messages**. Only selected permissions are requested for a new install; existing roles and slash-command settings are unchanged.

### Accounts and notifications

- Improved account switching across backends, including backend-specific avatars and push registration.
- Made the custom backend Web URL optional when it matches the API origin and highlighted the field with an invalid URL.
- Improved notification handling when Axycord is closed.

## Features

- **Messaging and communities.** Servers, channels, direct and group messages,
  threads, forums, replies, reactions, search, and shared media.
- **Voice and media.** Voice and video calls, screen sharing, and voice-message
  playback with an in-app mini player and background controls.
- **Server management.** Modern settings for roles, members, moderation,
  expressions, invites, and channel creation, plus AutoMod and app-wide command
  permissions for installed apps.
- **Favorites.** Keep channels, voice channels, threads, and conversations together
  in a synced Favorites section with categories, nicknames, and reordering.
- **Media controls.** Optional tap-to-load Data Saving Mode, video duration
  badges, and expression grids that adapt to the available chat width.
- **Personalization.** Custom themes, profile cosmetics, display styles, and
  separate controls for chat and header status indicators.
- **Profile badges.** Earned badge collections, individual badge details, and
  account-backed visibility and ordering where supported by Discord.
- **Plugins.** Extend the client with APK plugins built against the Axycord
  Plugin API, with individual settings and enable/disable controls.
- **Optional built-in features.** Quests, Orbs Shop, Active Now, and Components
  V2 Fix, each controlled through **Settings → Feature Flags**.

## Plugins

Browse the [Axycord Plugins repository](https://github.com/Axycord/Axycord-Plugins)
for available plugins and their installation instructions. To create your own,
start with the [Plugin Template](https://github.com/Axycord/Axycord-Plugin-Template)
and [Plugin API documentation](docs/plugin-api.md).

Axycord 5.3 uses **Plugin API level 3**. The API namespace is
`mmaarij.axycord.plugins.api`; the Gradle plugin ID is `mmaarij.axycord.plugin`.
Plugins built against the previous Microcord SDK must be rebuilt for Axycord.

Community plugins are maintained by their respective authors. Enabled plugins
execute inside Axycord's process, so install plugins only from sources you trust.

## Development

### Requirements

- JDK 21 and Bash, including Git Bash on Windows.
- Android SDK Platform 37 and Build Tools 36.0.0.
- `ANDROID_HOME` or `sdk.dir` configured for your SDK installation.
- The recovered Android resources, native libraries, and local signing keystore
  required by this project. These inputs are not all included in a fresh clone.

The application ID is `mmaarij.axycord`. The Android namespace and JNI-facing
packages retain their existing names for native compatibility. Firebase client
configuration and provenance are documented in
[third_party/firebase-client](third_party/firebase-client/README.md).

### Build from source

```bash
git clone https://github.com/Axycord/Axycord.git
cd Axycord
```

Restore the required resources and native libraries without replacing tracked
Axycord resources, then provide `app/axycord-dev.keystore` with the signing
configuration expected by `app/build.gradle.kts`.

Run builds through the coordinating script:

```bash
# Development APK
bash scripts/build.sh :app:assembleDebug

# Android API compatibility checks
bash scripts/build.sh :app:lintDebug :plugin-api:lintDebug

# Release APKs and updater manifest
bash scripts/build.sh :app:assembleRelease :app:generateReleaseUpdateManifest
```

| Output | Location |
| --- | --- |
| Development APK | `app/build/outputs/apk/debug/app-debug.apk` |
| Release APKs | `app/build/outputs/apk/release/` |
| Updater manifest | `app/build/outputs/update/release/update-manifest.json` |

Build identity and version codes come from the source commit. Keep the same
signing identity when building updates for an existing installation. The manual
**Axycord Build** workflow also requires the omitted resources and native
libraries, plus the `AXYCORD_KEYSTORE_BASE64` repository secret.

<details>
<summary>Release publishing requirements</summary>

Publish a stable GitHub release with a version tag such as `v5.3`. Attach
`app-universal-release.apk` and `update-manifest.json` from the same build,
followed by architecture-specific APKs and checksums. The updater also accepts
`app-release.apk` as the universal filename.

Updates require the same application ID and signing certificate, a newer source
commit timestamp, and a nondecreasing version code. The release description
provides the update notes. Drafts and prereleases are excluded from stable updates.

Optional baseline profiles use `app-release-api28.dm` or `app-release-api31.dm`
for the universal APK, and `app-<abi>-release-api28.dm` or
`app-<abi>-release-api31.dm` for architecture-specific APKs.

</details>

### Project structure

| Directory | Purpose |
| --- | --- |
| `app/` | Android application, screens, stores, resources, and tests |
| `plugin-api/` | Plugin contracts and host services |
| `plugin-gradle/` | Plugin packaging and manifest generation |
| `cache-codegen/` | Generated cache codecs |
| `baselineprofile/` | Startup profile generation |
| `scripts/` | Build and development tooling |
| `third_party/` | Component provenance and license notices |

## Support and contributions

Join the [Axycord community](https://discord.gg/hybgNPC4e5) for help, or
[open an issue](https://github.com/Axycord/Axycord/issues) with your Axycord
version, Android version, device model, and steps to reproduce the problem.
Remove account credentials and private information from logs and screenshots.

Axycord is actively developed. Implementation status and outstanding device
verification are recorded in [PLAN.md](PLAN.md). Before contributing, read
[AGENTS.md](AGENTS.md), the [theme guide](docs/theming.md), and the relevant
[Plugin API](docs/plugin-api.md) or [badge contract](docs/badge-directory.md).

## License and acknowledgements

Axycord is distributed under **AGPL-3.0-only**. See [LICENSE](LICENSE) for the
full terms. It is derived from [Microcord](https://github.com/microcord/microcord),
based on Discord Android 126.21 Stable; upstream authors retain ownership of
their contributions.

Recovered Discord assets and bundled components retain their respective terms.
Native runtime provenance is documented in
[third_party/webrtc-discord-333.5](third_party/webrtc-discord-333.5/README.md).
Vendored protocol definitions include provenance in `app/src/main/proto/`.

Acknowledgements include
[Discord Userdoccers](https://github.com/discord-userdoccers/discord-userdoccers),
[Aliucord](https://github.com/Aliucord/Aliucord/),
[zt64/aliucord-plugins](https://github.com/zt64/aliucord-plugins), and
[BetterChatBox](https://github.com/wingio/plugins/tree/main/BetterChatbox).

Axycord is independently maintained and is not affiliated with Discord Inc.

---

<p align="center">Maintained by Maarij · README updated 13 December 2026</p>
