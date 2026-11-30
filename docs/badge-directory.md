# Badge directory contract

The native directory uses the shared Discord REST transport. Requests capture
the opening session's authorization header and cancel on account changes. Route
arguments contain an account ID and session fingerprint, never an auth token.
A restored screen cannot silently resolve a missing profile ID to the viewer.

Verified against the Discord web client's public assets:

- [Endpoint definitions, catalog/detail actions, numeric badge and rarity IDs](https://discord.com/assets/web.4d3b6015e03beace.js).
- [Profile editor's badge settings submission](https://discord.com/assets/3c3942fdf629c6bf.js).
- [Discord's badge management guide](https://support.discord.com/hc/en-us/articles/44393096706583-How-to-Manage-Your-Discord-Profile-Badges).

| Operation | Method and path | Shape |
| --- | --- | --- |
| Own earned collection | `GET /users/@me/badges` | Object containing `badges` |
| Another user's collection | `GET /users/{userId}/badges` | Publicly visible, owned badges |
| Details | `GET /users/{@me or userId}/badges/{badgeId}` | One badge object |
| Settings | `PATCH /users/@me/badges/settings` | Optional numeric `hidden_badges` and `display_order` arrays |

Badge endpoints and profile reads use the current public web-client context
(stable build 681709) through the existing ClientMetadataInterceptor. Live RN
context returned 404 for badges and omitted selected game badges from profiles;
web context returned the catalog and all five selected profile badges. The native
User-Agent is retained. Other endpoints keep their native metadata.

Details load independently of the collection. Original profile descriptions,
icons and available subscription/boost dates remain visible if additional
metadata cannot load. Tier names, dates, requirements and progress come from
the response; ownership, dates and progression are never fabricated. Unknown
positive directory IDs and unknown legacy profile assets remain renderable.
Rarity values are 1 (Common), 2 (Rare), 3 (Epic) and 5 (Mythic).

The collection shows earned badges only, including hidden badges for its owner.
Other profiles exclude hidden and unearned entries. Full-screen collections use
four columns; the customization sheet uses three. The Profile editor exposes
Badges after Pronouns and before Bio. Its preview follows visible badge order,
with Discord's six-slot profile limit. There is no standalone settings route.

Before saving, the editor rereads the catalog and merges the explicit action
into fresh account settings, retaining unrelated choices and unknown badges.
`display_order` contains visible, movable, earned IDs. Unhiding appends the badge
to that order. A failed save rolls back the optimistic preview and reports the
failure. A successful save refreshes the existing profile store. Restarting or
opening a fresh account-scoped model loads server settings again.

Discord requires Nitro for reordering; other accounts may hide/unhide eligible
badges. Earned Nitro stays visible but is movable. Discord currently fixes Staff
visibility and position; its information control explains this restriction.
There is no local-only synchronization fallback. Unsupported servers and request
failures are explicitly identified, with available read-only profile data kept.

Drag starts with icon movement beyond touch slop. A stationary long press opens
the visibility menu instead. The bottom sheet cannot steal a primed/active drag.
Writes are serialized, disable conflicting controls and prevent dismissal until
the server acknowledges or rejects the change. Account/session changes cancel
requests and clear private collection state.

The custom Axycord-user badge/opt-in registry remains separately deferred.

Fifty-three focused checks and NewApi lint passed. Dedicated BlueStacks tests
verified catalog/details, hide/unhide, Nitro visibility protection, generic
reordering and restart persistence; original badge preferences were restored.
Nitro-specific drag and a second live account were not confirmed. Further live
testing was stopped at the maintainer's request to publish 3.1. See PLAN.md for
the release artifact verification status.
