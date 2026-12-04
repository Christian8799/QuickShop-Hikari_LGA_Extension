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

## Commands

| Command | Description |
|---|---|
| `/ah` | Open the entire marketplace (aliases: `/market`, `/auctionhouse`) |
| `/ah <minecraft-item>` | Show only shops trading that exact item, e.g. `/ah dirt` or `/ah diamond` |
| `/ah mine` | View your published shops |
| `/ah publish` | Publish the shop you are looking at |
| `/ah unpublish` | Remove the shop from the marketplace (the shop itself remains) |
| `/ah info` | Show the current fees |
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
| `lgamarket.bypass-fee` | nobody | Pay no fees |
| `lgamarket.admin` | OP | Manage other players' shops and reload the config |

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
