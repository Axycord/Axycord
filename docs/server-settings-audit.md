# Server Settings audit

Scope: the server-settings landing screen, its 22 registered destinations and
their editing flows. This is a source, request-contract and controlled-device
audit, not a claim that every backend-gated feature is available to every server.

## Repairs

- **Overview saves:** the old form submitted 20 properties, including nine
  unrelated nulls, when only an AFK timeout changed. This reproduced HTTP 403
  on the owner's approved test server. Guild PATCH parameters are optional;
  unchanged features, moderation/community settings, image URLs and hashes
  must not be echoed by Overview.
- **Explicit clearing:** AFK/system channels and icon/banner/splash use the
  existing `NullSerializable` contract. An untouched field is omitted; selecting
  no channel or removing an image emits JSON null through the default metadata
  transport. Unrelated null fields are omitted.
- **System messages:** only changed suppression bits are merged with the latest
  guild snapshot. Unedited and unknown flags are preserved.
- **Official Messages:** the picker and Save action read the current draft,
  rather than a color captured before editing. Rendering a picker result no
  longer overwrites its saved baseline. Zero/black remains a valid choice.
- **Community setup:** entry and the underlying wizard require Administrator
  or ownership, matching the server's feature-management requirement. Ordinary
  Manage Server permission still permits the appropriate existing Community
  settings. Store refreshes retain the wizard page, selected channels, consent
  and loading state; losing permission invalidates the wizard.
- The touched landing, Overview and Official Messages views use generated
  bindings and release them with their view lifecycle.

## Coverage map

| Area | Source/request checks |
| --- | --- |
| Landing/navigation | All 22 registered rows, guild ID handoff, section visibility, ownership and permission gates |
| Overview | Name/description, image upload/removal, AFK channel/timeouts, system channel/suppression flags, default notifications, boost progress bar, pending edits and sparse save |
| Moderation | Verification/content-filter enum payloads, Community minimums, age restriction and backend error handling |
| Security | Owner-only MFA controls and authenticated MFA route |
| Audit Log | View Audit Log permission, actor/action filters and pagination |
| Channels | Server-scoped ordering/category moves and explicit-null parent serialization |
| Roles | Create/update/delete/reorder routes, hierarchy/managed-role restrictions and numeric permission payloads |
| Members | Member list, role/nickname target IDs, self nickname route and ownership transfer gating |
| Invites | Guild/channel list routes, pagination, revoke confirmation and pause-invites feature update |
| Emojis/stickers | Creation versus management permission, upload/edit/delete endpoints and correct guild/item IDs |
| Integrations | Platform list, enable/disable/sync and save routes |
| Vanity URL | Feature gate, update route, loading state and inline rejection handling |
| Server tag | Feature gate, profile update endpoint, explicit clearing and rate-limit feedback |
| Official Messages | Verified-server gate, current selected color, sparse write and preview |
| Community | Administrator-only setup/disable, rules/updates channel and locale routes, wizard state retention |
| Monetization/subscriptions | Eligibility gates, setup/listing/tier/earnings routes and existing contract checks |
| Delete/transfer | Owner gates and confirmation/authentication paths; destructive operations excluded from live testing |

## Verification

All **115 selected tests across 29 suites** pass, including 16 new regression
checks. Debug APK assembly and app/SDK Android compatibility lint pass. New HTTP
fixtures cover isolated edits, explicit clears, token-free metadata assertions,
suppression masks, current color selection and unaffected guild-setting writes.
Permission and draft-retention fixtures cover the Community changes.

Live verification is restricted to the server explicitly chosen by the maintainer
in the dedicated BlueStacks emulator. The pre-fix 403 and its request structure
were captured with existing sanitized diagnostics. The fixed build returns HTTP
200 for AFK timeout changes, AFK channel assignment/removal, system channel
clearing/reassignment, welcome-message suppression, notification defaults and
the boost progress bar. Name and empty-description writes were validated without
changing their displayed content. Reopening the page confirmed saved values;
the original timeout, channels, message options and progress-bar choice were
restored. No account data was cleared, and in-place signing compatibility and
login preservation were checked.

Read-only device checks also loaded Moderation, Audit Log, Channels, Integrations,
Security, Emoji, Stickers, Members, Roles, Invites, Bans and the Community setup
entry. Community conversion was not submitted. Verified/vanity/tag/monetization
features unavailable to this guild, media uploads, destructive operations and
paid actions remain covered by source/fixtures rather than live mutations.

BlueStacks Android 9 twice aborted in the system renderer
(`libhwui` JankTracker: `Impossible totalDuration 0`) during swipe testing. This
is an emulator observation, not a repaired application failure; live checks
resumed and persisted settings were confirmed after restart. The temporary tall
test viewport was reset to the original 1600×900 display and REST diagnostics
were turned back off. Physical-device behavior was not tested in this audit.

Backend eligibility, MFA challenges and real server permissions remain enforced;
errors are not hidden or relabeled as successful saves.

## API references

- [Discord: Modify Guild](https://docs.discord.com/developers/resources/guild#modify-guild)
- [Discord: Guild permissions](https://docs.discord.com/developers/topics/permissions)

Current validation status is summarized in [PLAN.md](../PLAN.md).
