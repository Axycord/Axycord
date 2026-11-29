# Badge directory contract

The native directory uses the shared Discord REST transport. Requests capture
the signed-in account's authorization header, cancel on account changes and use
screen/view-model lifecycle ownership. No Discord token goes to another service.

Verified against the Discord web client's public assets:

- [Endpoint definitions, catalog/detail actions, numeric badge and rarity IDs](https://discord.com/assets/web.4d3b6015e03beace.js).
- [Profile editor's badge settings submission](https://discord.com/assets/3c3942fdf629c6bf.js).
- [Discord's badge management guide](https://support.discord.com/hc/en-us/articles/44393096706583-How-to-Manage-Your-Discord-Profile-Badges).

| Operation | Method and path | Shape |
| --- | --- | --- |
| Catalog | `GET /users/{userId}/badges` | Object containing `badges` |
| Details | `GET /users/{userId}/badges/{badgeId}` | One badge object |
| Visibility | `PATCH /users/@me/badges/settings` | `hidden_badges`: numeric badge IDs |

Settings also support optional `display_order`; visibility changes omit it so
they preserve the server's ordering. Before a change, the directory rereads the
catalog and merges one explicit hide/show action into the current hidden set.
Failed requests retain the previous setting. Successful requests invalidate and
refresh the existing profile store. Other users' directories are read-only.

Catalog IDs are integers, distinct from legacy profile badge string IDs. Unknown
positive IDs remain supported. Rarity values are 1 (Common), 2 (Rare), 3 (Epic) and
5 (Mythic), not enum ordinals. The UI shows server-provided static raster icons,
tier milestones, rarity and available progress. Owned and earnable badges appear
in the directory; the profile itself retains Discord's six-slot display policy.
Staff and Nitro visibility stays protected. Paid badge reordering is not added.

The custom Axycord-user badge/opt-in registry is a separate, deferred feature.
No live account changes are performed by the fixtures. Dedicated-device checks
remain necessary for profile refresh, account switching, screen restoration,
server eligibility and backend rejection behavior.
