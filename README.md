# QuickShop-Hikari LGA Extension (LGAMarket)

Zweistufiges Player-Shop-System für **Paper 1.21.x** mit zentralem öffentlichem Marktplatz, als Addon für
[QuickShop-Hikari](https://github.com/QuickShop-Community/QuickShop-Hikari).

## Idee

| | Private Shops | Öffentliche Shops |
|---|---|---|
| Kosten | kostenlos | Gebühr |
| Erstellen | ganz normal mit QuickShop (Kiste + Schild) | bestehenden Shop per `/markt veroeffentlichen` freigeben |
| Auffindbar | nur vor Ort in der Welt | im zentralen Marktplatz (`/markt`) |

Alles, was nicht veröffentlicht wurde, bleibt ein privater Shop. Der Marktplatz zeigt ausschließlich veröffentlichte Shops.

## Gebührenmodell (`config.yml` → `publish.fee-mode`)

- `ONE_TIME`: einmalige Gebühr beim Veröffentlichen (`one-time-fee`)
- `PERCENTAGE`: Prozent vom Erlös jedes Verkaufs über einen veröffentlichten Shop (`sale-percentage`)
- `BOTH`: beides

Die Gebühr wird dem Shop-Besitzer abgezogen und nicht gutgeschrieben (Geldsenke). Die Prozentgebühr fällt nur bei Verkäufen
des Shops an (Spieler kauft Ware), nicht bei Ankauf-Shops. Spieler mit `lgamarket.bypass-fee` sowie Admins, die fremde
Shops freigeben, sind komplett gebührenfrei.

## Befehle

| Befehl | Beschreibung |
|---|---|
| `/markt` | Marktplatz öffnen (Aliasse: `/market`, `/marktplatz`) |
| `/markt suche <Begriff>` | nach Item, Item-Name oder Besitzer suchen |
| `/markt meine` | eigene veröffentlichte Shops |
| `/markt veroeffentlichen` | Shop, auf den du schaust, veröffentlichen |
| `/markt entfernen` | Shop wieder aus dem Marktplatz nehmen (Shop bleibt bestehen) |
| `/markt info` | aktuelle Gebühren anzeigen |
| `/markt reload` | Config neu laden (Admin) |

Im Marktplatz teleportiert ein Klick auf einen Eintrag zum Shop (abschaltbar mit `market.teleport-enabled`).

## Berechtigungen

| Permission | Standard | Zweck |
|---|---|---|
| `lgamarket.use` | alle | Marktplatz öffnen |
| `lgamarket.publish` | alle | eigene Shops veröffentlichen/entfernen |
| `lgamarket.teleport` | alle | aus dem Marktplatz teleportieren |
| `lgamarket.bypass-fee` | niemand | keine Gebühren |
| `lgamarket.admin` | OP | fremde Shops verwalten, Reload |

## Zusammenspiel mit QSFindItemAddOn

Das Addon bringt ein eigenes Marktplatz-GUI mit und braucht QSFindItemAddOn **nicht**. QSFindItemAddOn listet standardmäßig
*alle* Shops des Servers (auch private) und seine Verstecken-Funktion ist interner Code ohne API. Wenn du es trotzdem
installiert lässt, nimm den Spielern `finditem.use` weg, sonst umgehen sie die Trennung zwischen privat und öffentlich.

## Voraussetzungen

- Paper 1.21.x, Java 21
- QuickShop-Hikari 6.3.x
- ein von QuickShop unterstütztes Wirtschaftssystem (Vault + Economy-Plugin)

## Bauen

```
mvn clean package
```

Das Jar liegt danach unter `target/LGAMarket-<version>.jar` und kommt in den `plugins`-Ordner. Die QuickShop-Version, gegen die
gebaut wird, steht in der `pom.xml` (`qs-hikari.version`).

## Status

Erste Version. Der Code wurde gegen die QuickShop-API-Quellen geschrieben, aber noch nicht gegen die echten Bibliotheken
kompiliert und nicht auf einem Server getestet. Erst auf einem Testserver ausprobieren.
