# Server management implementation coverage

This expansion extends the existing native Kotlin/XML Server Settings, shared
`RestAPI.api` transport and StoreStream dispatcher. Baseline source is `6e26bb51`.
The requested desktop functionality is the reference for behavior. Existing
Axycord components and theme attributes remain the UI contract.

## Audit and implementation map

| Requested area | Existing implementation | Expansion status |
| --- | --- | --- |
| Settings hierarchy | `WidgetServerSettings` and permission-derived view model | Requested grouped hierarchy implemented; disabled Members/Soundboard/App Directory placeholders have no destination. Channels, official messages and existing subscription administration remain in the overflow menu |
| Server Profile | Overview name/icon/description and `GuildProfile` metadata | Native profile-only layout, five editable traits/emoji, official brand presets and sparse visibility writes implemented; verification deferred |
| Server Tag | Native badge catalogue, feature gates, preview and profile PATCH | Locked boost state, reset, expandable eligible badge catalogue, live name preview and sparse writes implemented; verification deferred |
| Engagement | Overview system suppression flags, notifications and AFK | Separate native page and AFK timeout gating implemented; explicit Activity Feed flags supported; Hub tab backend contract unavailable |
| Boost Perks | Overview banner/splash/progress, vanity editor | Separate native page, capability-based locks, banner/invite uploads, 16:9 preview/crop and vanity navigation implemented; actual count/tier channel-list summary now follows the progress-bar setting; detailed allocation progress lives in Boost management |
| Expressions | Emoji and Sticker editors | Preserve and relocate; Soundboard Coming Soon |
| People | Roles, member moderation elsewhere, invites | Preserve roles/invites; settings Members Coming Soon |
| Access | Member verification/join-request models and member-facing flows | Native screening/rule/question CRUD and reordering, supported join modes, age restriction, profile applications, real Discovery checks and paginated applicant review/decisions/interview messaging implemented. Manual approval stays locked without server eligibility. Verification pending |
| Apps | Integration list/platform/editor and channel integrations | Existing webhook/followed-channel and Twitch/YouTube management preserved; dynamic bots/apps metadata and confirmed removal added. Guild-switch fetch, stale response rejection and retry state fixed; verification pending. Application command permission editing remains outside this editor; App Directory Coming Soon |
| Safety Setup | Moderation verification/content filter and owner MFA page | Native four-group entry, actual configuration counts, activity alerts/channel, owner prune restriction, existing moderation/media/MFA editors and explicitly selected risky-permission removal implemented. Discord-managed CAPTCHA/DM/link states are identified as unavailable, never simulated; verification pending |
| AutoMod | Incident/moderation actions and message rendering | Dynamic five-trigger CRUD, actions, validation and searchable exemptions implemented; 7 focused contract/moderation/template tests passed before test deferral; live editor verification pending |
| Audit Log | Existing filters and paginated store | Preserve and relocate |
| Bans | Existing paginated/searchable list and gateway updates | Exact-count state and independent page cursor implemented; 18 focused tests passed; live verification deferred |
| Community | Enable wizard, rules/updates channels, locale, disable | Fresh string feature snapshots preserve unknown Community features; safety alerts channel selection/clearing, shared server description editing, and guild/account-scoped confirmation state implemented; verification deferred |
| Onboarding | Member-facing API/models/store | Separate administrative models/write API, categorized public-channel selection, question/answer CRUD/reordering, role/emoji selection and interactive preview implemented; Guide administration link implemented; verification deferred |
| Server Guide | No native administration/viewer | Typed transport, account-scoped completion store, native administration, member Guide, and composer-free resource viewer implemented; verification deferred |
| Templates | Template lookup/server creation only | Native management editor/transport implemented; create, edit, reset, unsaved Back, synchronize and cleanup verified on approved test guild |
| Delete Server | Owner-gated confirmation and MFA flow | Preserve and relocate to final row |
| Main server list | Existing events, onboarding, boost rendering and navigation | Guild feature controls member Guide visibility; owner/admin Members placeholder and Boost management navigation added. Existing events and Channels & Roles remain intact. Boost summary follows the actual server preference |
| Boost management | Existing boost slots, apply/transfer and subscription UI | Member-visible management page added with live listing catalogue, costs/dependencies, actual server allocation ledger, admin-confirmed level/perk allocation, existing personal-slot apply flow and available subscription activity. Unknown allocation metadata disables spending; game-hosting/additional setup stays read-only. Verification pending |
| Channel settings | Text/voice/forum/thread editor, permissions, categories, integrations | Existing text/announcement/category/forum/media/thread fields retained. Voice chat slowmode and sparse voice writes added; explicit automatic-region clearing, draft retention and submit-time access checks fixed. Final regression verification pending |
| Role settings | Role hierarchy, permissions, colors, display, member assignment | Sparse writes, latest-snapshot permission updates, managed/hierarchy/MFA guards, icon upload/removal, Unicode emoji and capability-gated gradient/holographic editing implemented; verification pending |

## Protected functionality

`widgets/guilds/onboarding/WidgetChannelsAndRoles.kt` must remain unchanged from
baseline blob `818a7bfc8fa3d66dba26a44ee99d0e4f53ba4831`. Existing Emoji, Stickers,
Invites and Audit Log implementations are preserved. Their navigation entries can
move. Channel management retains an administrative navigation path.

The final menu excludes Games, Game Search, Your Members Play, Server Widget,
Server Insights and Server Web Page. Coming Soon rows are disabled and have no
placeholder destination screens.

## Data and capability rules

Edits use sparse requests and preserve unrelated fields, features and permission
bits. Write access and relevant hierarchy/MFA gates are checked again at submit
time. Unknown metadata is never exposed as an arbitrary editable form. Operations
that consume boosts or alter permissions require a specific confirmation.

Unsupported capabilities are identified explicitly. A public API specification
or a verified official-client request contract is required before adding writes.
Live mutations remain limited to the maintainer-authorized test guild. Server
deletion, Community conversion, permission unlocks and paid operations are not
performed as incidental verification.

## Primary contract references

- [Guild settings and Onboarding](https://github.com/discord/discord-api-docs/blob/main/developers/resources/guild.mdx)
- [AutoMod](https://github.com/discord/discord-api-docs/blob/main/developers/resources/auto-moderation.mdx)
- [Guild templates](https://github.com/discord/discord-api-docs/blob/main/developers/resources/guild-template.mdx)
- [Channels](https://github.com/discord/discord-api-docs/blob/main/developers/resources/channel.mdx)
- [Permissions and roles](https://github.com/discord/discord-api-docs/blob/main/developers/topics/permissions.mdx)

Production Kotlin/Java compilation, resource linking, all 53 focused JVM checks
and app/plugin API debug compatibility lint pass on 7 December 2026. The checks
cover sparse updates and explicit removals, route metadata, account-scoped stores,
role permission rebasing, screening/application contracts, Guide operations,
onboarding, templates, AutoMod and boost accounting. Signed release artifact
verification is in progress. Live UI/backend interactions are unverified in this
pass; no BlueStacks testing was performed, as requested. Pending/deferred
verification in the coverage table refers to those live interactions. This matrix
records implementation coverage, not completed desktop parity.
