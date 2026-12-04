# QuickShop-Hikari LGA Extension (LGAMarket)

A two-tier player shop system for **Paper 1.21.x**, adding a central public marketplace to
[QuickShop-Hikari](https://github.com/QuickShop-Community/QuickShop-Hikari).

## Concept

| | Private shops | Public shops |
|---|---|---|
| Cost | Free | Fee-based |
| Creation | Create a normal QuickShop (chest + sign) | Publish an existing shop using `/ah publish` |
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
named group of shop chests owned by one player; this is the groundwork for a later shop/mall license system.

Rules (`config.yml` → `mall`):

- All chests of a mall are in the same world and at most `max-distance` blocks (default 50) apart: a new chest must be
  within that distance of **every** chest already in the mall.
- A mall holds at most `max-shops` chests (default 10) and a player owns at most `max-per-player` malls (default 1).
  `0` means unlimited. `enabled: false` turns malls off; shops then only count as single shops.
- Removing the last chest of a mall (or deleting the shop) dissolves the mall. Deleting a mall keeps its shops.
- Malls are stored in `malls.yml`.

`MallService` is the single place a license system hooks into: `maxShopsPerMall`, `maxMallsPerPlayer`, and
`maxDistance` currently return the config values for everyone, and `count` returns single shops, malls, and mall shops
per player.

## Commands

| Command | Description |
|---|---|
| `/ah` | Open the entire marketplace (aliases: `/market`, `/auctionhouse`) |
| `/ah <minecraft-item>` | Show only shops trading that exact item, e.g. `/ah dirt` or `/ah diamond` |
| `/ah mine` | View your published shops |
| `/ah publish` | Publish the shop you are looking at |
| `/ah unpublish` | Remove the shop from the marketplace (the shop itself remains) |
| `/ah info` | Show the current fees |
| `/ah shops` | Show your number of single shops, malls, and shops in malls |
| `/ah shops <player>` | Same for another player (admin) |
| `/ah mall create <name>` | Create a mall with the shop you are looking at as its first chest |
| `/ah mall add <name>` | Add the shop you are looking at to a mall |
| `/ah mall remove` | Remove the shop you are looking at from its mall (it becomes a single shop) |
| `/ah mall delete <name>` | Dissolve a mall (its shops stay as single shops) |
| `/ah mall info [name]` | Show a mall, by name or by looking at one of its shops |
| `/ah mall list` | List your malls |
| `/ah reload` | Reload the configuration (admin) |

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
| `lgamarket.bypass-fee` | nobody | Pay no fees |
| `lgamarket.admin` | OP | Manage other players' shops and malls, view their shop counts, and reload the config |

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
