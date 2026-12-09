# QuickShop-Hikari LGA Extension (LGAMarket)

A two-tier player shop system for **Paper 1.21.x**, adding a central public marketplace to
[QuickShop-Hikari](https://github.com/QuickShop-Community/QuickShop-Hikari).

## Concept

| | Private shops | Public shops |
|---|---|---|
| Cost | Free | Fee-based |
| Creation | Create a normal QuickShop (chest + sign) | Publish an existing shop using `/shop publish` |
| Visibility | Only accessible in the world | Listed in the central marketplace (`/ah`) |

Shops remain private unless their owner publishes them. The marketplace only displays published shops.

## Fee model (`config.yml` → `publish.fee-mode`)

- `ONE_TIME`: one-time fee when publishing (`one-time-fee`)
- `PERCENTAGE`: percentage of each sale made by a published shop (`sale-percentage`)
- `BOTH`: both fees

Fees are withdrawn from the shop owner and are not credited elsewhere (money sink). The percentage fee only applies
when a player buys an item from a published selling shop, not to buying shops. Players with
`lgamarket.bypass-fee` and admins publishing shops owned by someone else are exempt from all fees.

## Shop counting and malls

Every QuickShop shop is either a **single shop** (counted on its own) or part of exactly one **mall**. A mall is a
named group of shop chests owned by one player. Subscriptions (see below) raise these limits.

Rules (`config.yml` → `mall`):

- All chests of a mall are in the same world and at most `max-distance` blocks (default 50) apart: a new chest must be
  within that distance of **every** chest already in the mall.
- A mall holds at most `max-shops` chests (default 10) and a player owns at most `max-per-player` malls (default 1).
  `0` means unlimited. `enabled: false` turns malls off; shops then only count as single shops.
- Removing the last chest of a mall (or deleting the shop) dissolves the mall. Deleting a mall keeps its shops.
- Malls are stored in `malls.yml`.

`MallService` is the single place the limits come from: `maxShopsPerMall`, `maxMallsPerPlayer`, and `maxDistance`
return the config values, raised by the player's active subscription when licenses are enabled. `count` returns single
shops, malls, and mall shops per player.

## Menu styles (V1, V2, Bedrock)

Every menu exists in three styles. Players pick their own with `/shop settings`; nobody is migrated by force.

| Style | For whom | What it is |
|---|---|---|
| **V1** | Any Java client | The classic inventory (chest) menus |
| **V2** | Java clients on 1.21.6+ | Real Minecraft dialogs: buttons, scrolling text, and input fields instead of typing values in chat |
| **Bedrock** | Floodgate/Geyser players | Native Bedrock forms, selected automatically |

`gui.default-version` in `config.yml` is the style for players who never chose one (default `V2`). V2 is only used if the
client supports dialogs (with ViaVersion the real client protocol is checked); otherwise the player silently stays on
V1 and the stored preference is kept for later. Floodgate and Cumulus are accessed reflectively, so nothing extra is
bundled; if neither is installed, Bedrock players simply get V1 menus. `gui.bedrock-forms: false` turns the native
forms off.

**Shared with ThatsABan:** if [ThatsABan](https://github.com/Christian8799/that-is-a-ban) is installed, its `/playersettings`
choice is the menu style for both plugins, so nothing is set up twice. `/shop settings` then simply opens that screen
(`/shop settings v1|v2` does too, because the style lives in ThatsABan). LGAMarket only reads ThatsABan's
`player-settings.yml` and never writes to it. Players who never chose there get the style they chose in LGAMarket earlier,
or `gui.default-version`. ThatsABan treats "never chose" as V1, so set `gui.default-version: V1` if both plugins
should agree for those players. Turn the sharing off with `gui.share-with-thatsaban: false`.

Covered in all styles: the marketplace (paged list, shop details with teleport, search by item), the license and
subscription shop, and the plan editor. In V2 and on Bedrock the plan editor is one form with every field as an input
(name, description, icon, price, duration, slots, mall limits, ...). Saving validates all fields first and keeps what you
typed if something is invalid. V1 keeps its chat prompts for typed values.

Menu content is built once as renderer-independent pages (`UiPage`) by `MarketPages`, `LicensePages` and `EditorPages`;
`DialogUi` and `BedrockForms` only render them. Permission checks and purchase logic live in the controllers and services,
not in the renderers.

## Licenses and subscriptions

Off by default (`license.enabled: false`, nothing changes until you turn it on). When enabled, publishing a shop needs a
free **publish slot** instead of the `publish.max-per-player` limit.

| | Single license | Subscription |
|---|---|---|
| Idea | One publish slot, usually expensive | A recurring plan that grants several slots and bigger malls |
| Duration | Permanent or timed (`duration`) | One billing period (e.g. `30d`), renews automatically if the player wants |
| Stacking | Buy it again for another slot (`max-per-player` caps it) | One at a time; switching to a higher `priority` is an upgrade |
| Grants | `publish-slots` | `publish-slots`, `malls`, `shops-per-mall`, `mall-distance`, `warps`, optional own `sale-percentage` |

How the numbers combine:

- **Publish slots** = `license.base-publish-slots` + all active licenses + the active subscription. A published shop uses
  one slot; shops published by players with `lgamarket.bypass-fee` (or by an admin for someone else) use none.
- **Mall limits** = the `mall.*` value, raised to the subscription's value if that is higher. With
  `license.malls-require-subscription: true`, only subscribers whose plan grants malls can create malls.
- **Sale fee** = the subscription's `sale-percentage` if it has one, otherwise `publish.sale-percentage`.
- In plan files, `0` means "nothing granted / no change" and `-1` means unlimited.

When a license or subscription ends and a player has more published shops than slots, the excess stays listed for
`license.grace-period`, then the most recently published shops are unpublished. The player is told on login if they
were offline. Upgrading credits the unused part of the old subscription (`license.prorate-upgrades`). Subscription
renewals and purchases are withdrawn from the player's balance (a money sink, like fees).

**Item economies (e.g. ItemEconomy, where money is physical items):** they can only charge players who are online.
With `license.renew-only-when-online` (default) a subscription that is due keeps working for `license.renew-wait` and is
renewed as soon as its owner is online. The percentage sale fee is withdrawn from the shop owner, so it cannot be
collected while the owner is offline on such an economy; use `fee-mode: ONE_TIME` there.

**Before you enable this on a running server:** with `base-publish-slots: 0`, every already published shop is over the
limit and enters the grace period. Raise `base-publish-slots` first if you want to keep them.

### Player warps from subscriptions

A subscription can grant **player warps**: warps that players create themselves and that every player can teleport to.
LGAMarket does not contain a warp system; it hands out the warp limit of the player's plan to a warp plugin.
[S-PlayerWarps](https://modrinth.com/plugin/s-playerwarps) (MIT, Paper 1.21.8-1.21.11) fits: its limit is read from a
permission, everyone can use the menu and teleport by default, and creating a warp through the menu goes through the
same limited command.

Setup:

1. Install S-PlayerWarps and set `playerwarps.maxWarpsPerPlayer: 0` in its `config.yml` (0 = limit from permissions).
   Now every player has 0 warps. LGAMarket warns at startup if the value is different.
2. Give warps to a subscription with the `warps` field in `plans.yml` or in the plan editor (`0` = none, `-1` = the
   `warps.max-amount` limit). The included `tycoon-mall`, the highest plan, grants 1 warp; the others grant none.
3. LGAMarket adds the permission `s-playerwarps.limit.<n>` (`warps.permission` in `config.yml`) to online players while
   the plan is active and removes it when the plan ends, is changed, or the player has no subscription any more.

Notes: the permission is a session attachment, which is enough because only online players create warps. LuckPerms
applies attachments by default (`apply-bukkit-attachment-permissions: true`). Warps that already exist are not deleted
when a plan ends; the player just cannot create new ones until they have a plan with warps again. Other warp plugins
with permission-based limits work by changing `warps.permission` and `warps.max-amount`.

### Plans

Plans live in `plans.yml` (`single-shop`, `starter-mall`, `business-mall`, `tycoon-mall` are included as examples).
Edit the file and run `/shop reload`, or use the in-game editor. Prices, names, descriptions, icons, durations, slots,
mall limits, permissions, and the lore shown in the menus (`license.lore` in `config.yml`) are all configurable, and so
are all messages.

### In-game plan editor (`/shop license admin`)

- **List:** click a plan to edit it; create a new license or subscription (new plans start disabled); delete a plan.
- **Number fields:** left/right click = +/- step, shift = x10, **Q** = type an exact value in chat.
- **Text fields** (name, description, permission): click, then type in chat. `cancel` aborts.
- **Icon:** click the icon slot with an item on your cursor.
- Edits apply immediately, also to players who already hold the plan, and are saved to `plans.yml`. Saving through the
  editor rewrites the file, so keep comments you care about in a backup.

Players buy plans in `/shop license` (confirmation step, status book, auto-renew toggle).

## Commands

`/ah` only opens the marketplace, and its tab completion lists nothing but item names. Everything else is under
`/shop`: publishing, malls, shop counts, licenses, menu style, and reload. Typing a former `/ah` subcommand such as
`/ah publish` answers with a pointer to the new command.

| Command | Description |
|---|---|
| `/ah` | Open the entire marketplace (aliases: `/market`, `/auctionhouse`) |
| `/ah <minecraft-item>` | Show only shops trading that exact item, e.g. `/ah dirt` or `/ah diamond` |
| `/shop mine` | View your published shops |
| `/shop publish` | Publish the shop you are looking at |
| `/shop unpublish` | Remove the shop from the marketplace (the shop itself remains) |
| `/shop info` | Show the current fees |
| `/shop shops` | Show your number of single shops, malls, and shops in malls |
| `/shop shops <player>` | Same for another player (admin) |
| `/shop mall create <name>` | Create a mall with the shop you are looking at as its first chest |
| `/shop mall add <name>` | Add the shop you are looking at to a mall |
| `/shop mall remove` | Remove the shop you are looking at from its mall (it becomes a single shop) |
| `/shop mall delete <name>` | Dissolve a mall (its shops stay as single shops) |
| `/shop mall info [name]` | Show a mall, by name or by looking at one of its shops |
| `/shop mall list` | List your malls |
| `/shop settings [v1\|v2]` | Choose the menu style (without an argument: a screen to pick it) |
| `/shop license` | Open the license and subscription shop (alias: `/shop plans`) |
| `/shop license status` | Show your slots, subscription, and mall limits |
| `/shop license admin` | Open the plan editor (admin) |
| `/shop license grant <player> <plan> [duration]` | Give a plan without charging, e.g. `30d` or `permanent` (admin) |
| `/shop license revoke <player> <plan>` | Remove one unit of a license or the subscription (admin) |
| `/shop license info <player>` | Show another player's status (admin) |
| `/shop reload` | Reload `config.yml` and `plans.yml` (admin) |

Item names use Minecraft material IDs without the `minecraft:` prefix. Tab completion suggests valid item IDs.
Clicking a marketplace entry teleports the player to the shop (can be disabled with
`market.teleport-enabled`).

## Permissions

| Permission | Default | Description |
|---|---|---|
| `lgamarket.use` | everyone | Open the marketplace |
| `lgamarket.publish` | everyone | Publish or unpublish your own shops |
| `lgamarket.teleport` | everyone | Teleport from the marketplace to a shop |
| `lgamarket.mall` | everyone | Build and manage your own malls, view your shop counts |
| `lgamarket.license` | everyone | Buy and manage your own licenses and subscriptions |
| `lgamarket.bypass-fee` | nobody | Pay no fees and need no publish slot |
| `lgamarket.admin` | OP | Manage other players' shops and malls, view their shop counts, edit plans, grant/revoke licenses, and reload the config |

A plan can also require its own permission (`permission` in `plans.yml`) to be bought.

## Compatibility with QSFindItemAddOn

This addon includes its own marketplace GUI and does not require QSFindItemAddOn. QSFindItemAddOn lists all server shops
by default, including private shops, and its hide feature is internal code without an API. If you keep it installed,
remove `finditem.use` from regular players; otherwise, they can bypass the private/public separation.

## Requirements

- Paper 1.21.x, Java 21
- QuickShop-Hikari 6.3.x
- An economy provider supported by QuickShop (Vault + economy plugin)

## Build

```bash
mvn clean package
```

The JAR is generated at `target/LGAMarket-<version>.jar`. Place it in the server's `plugins` folder. The QuickShop
version used for compilation is configured in `pom.xml` (`qs-hikari.version`).

## Status

Initial release. The code was written against the QuickShop API sources but has not yet been compiled against the
actual dependencies or tested on a server. Test it on a staging server before using it in production.
