package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.QuickShopAPI;
import com.ghostchu.quickshop.api.shop.Shop;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;

/**
 * The marketplace as dialog / Bedrock form pages: a paged list of published shops, a detail page with teleport, and a
 * search form. Data comes from MarketMenu so all menu styles show the same shops.
 */
@SuppressWarnings("rawtypes")
final class MarketPages {

  private final LgaMarketPlugin plugin;

  MarketPages(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  void open(final Player player, final MarketMenu.Filter filter, final int requestedPage) {

    final List<Shop> shops = plugin.menu().collect(filter);
    final boolean unfiltered = filter.item() == null && filter.owner() == null;
    if(shops.isEmpty()) {
      plugin.send(player, unfiltered ? "market-empty" : "search-empty");
      return;
    }

    final int size = Math.max(3, Math.min(20, plugin.getConfig().getInt("gui.page-size", 8)));
    final int pages = Math.max(1, (shops.size() + size - 1) / size);
    final int page = Math.min(Math.max(1, requestedPage), pages);

    final UiPage ui = new UiPage(MiniMessage.miniMessage().deserialize(plugin.settings().guiTitle(),
                                                                       Placeholder.unparsed("page", String.valueOf(page)),
                                                                       Placeholder.unparsed("pages", String.valueOf(pages))));
    ui.line("<gray>" + shops.size() + (shops.size() == 1 ? " shop" : " shops") + filterText(filter));

    final int from = (page - 1) * size;
    for(int i = from; i < Math.min(shops.size(), from + size); i++) {
      final Shop shop = shops.get(i);
      final long shopId = shop.getShopId();
      ui.button(label(shop), tooltip(shop), () -> openDetail(player, shopId, filter, page));
    }
    if(page > 1) {
      ui.button("<yellow>« Previous page", null, () -> open(player, filter, page - 1));
    }
    if(page < pages) {
      ui.button("<yellow>Next page »", null, () -> open(player, filter, page + 1));
    }
    ui.button("<aqua>Search by item", "<gray>Type an item name, for example diamond", () -> openSearch(player));
    ui.button("<aqua>My published shops", null, () -> open(player, new MarketMenu.Filter(null, player.getUniqueId()), 1));
    if(!unfiltered) {
      ui.button("<aqua>Show all shops", null, () -> open(player, MarketMenu.Filter.NONE, 1));
    }
    plugin.ui().show(player, ui);
  }

  private String filterText(final MarketMenu.Filter filter) {

    if(filter.item() != null) {
      return " for <white>" + UiPage.esc(UiPage.pretty(filter.item()));
    }
    if(filter.owner() != null) {
      return " of one player";
    }
    return "";
  }

  private static String priceOf(final Shop shop) {

    final Location location = shop.bukkitLocation();
    final String world = location.getWorld() == null ? "world" : location.getWorld().getName();
    return FeeService.plain(shop.format(world, shop.getCurrency()));
  }

  private Component label(final Shop shop) {

    return UiPage.mini("<white>" + UiPage.esc(UiPage.pretty(shop.getItem().getType())) + " <dark_gray>|</dark_gray> <gold>"
                       + UiPage.esc(priceOf(shop)) + " <dark_gray>|</dark_gray> <gray>" + UiPage.esc(shop.getOwner().getDisplay()));
  }

  private Component tooltip(final Shop shop) {

    final boolean buying = shop.shopType().isBuying();
    return UiPage.mini((buying ? "<aqua>Buying" : "<green>Selling") + " <gray>| " + (buying ? "space " : "stock ") + "<white>"
                       + MarketMenu.stock(shop, buying));
  }

  private void openDetail(final Player player, final long shopId, final MarketMenu.Filter filter, final int page) {

    final Shop shop = QuickShopAPI.getInstance().getShopManager().getShop(shopId);
    if(shop == null || !plugin.storage().isPublished(shopId)) {
      plugin.send(player, "teleport-gone");
      open(player, filter, page);
      return;
    }
    final boolean buying = shop.shopType().isBuying();
    final Location location = shop.bukkitLocation();
    final String world = location.getWorld() == null ? "world" : location.getWorld().getName();

    final UiPage ui = new UiPage(UiPage.mini("<dark_green>" + UiPage.esc(UiPage.pretty(shop.getItem().getType()))));
    final ItemStack icon = shop.getItem().clone();
    icon.setAmount(Math.max(1, Math.min(icon.getAmount(), icon.getMaxStackSize())));
    ui.icon(icon);
    ui.line("<gray>Type: " + (buying ? "<aqua>Buying" : "<green>Selling"));
    ui.line("<gray>Price: <gold>" + UiPage.esc(priceOf(shop)));
    ui.line("<gray>" + (buying ? "Space" : "Stock") + ": <white>" + MarketMenu.stock(shop, buying));
    ui.line("<gray>Owner: <white>" + UiPage.esc(shop.getOwner().getDisplay()));
    ui.line("<gray>World: <white>" + UiPage.esc(world));
    if(plugin.settings().teleportEnabled()) {
      ui.button("<green>Teleport to the shop", "<gray>Takes you to a safe spot next to it", () -> plugin.menu().teleport(player, shopId));
    }
    ui.back("<yellow>Back to the list", () -> open(player, filter, page));
    plugin.ui().show(player, ui);
  }

  private void openSearch(final Player player) {

    final UiPage ui = new UiPage(UiPage.mini("<dark_green>Search by item"));
    ui.line("<gray>Type the name of an item, for example <white>diamond</white> or <white>oak planks</white>.");
    ui.text("item", UiPage.mini("<white>Item"), "", 64, false);
    ui.form("Search", values -> {
      final String raw = values.getOrDefault("item", "").trim();
      final Material material = Material.matchMaterial(raw.toLowerCase(Locale.ROOT).replace(' ', '_'));
      if(material == null || !material.isItem()) {
        plugin.send(player, "market-search-invalid", Placeholder.unparsed("value", raw));
        openSearch(player);
        return;
      }
      open(player, new MarketMenu.Filter(material, null), 1);
    });
    ui.back("<yellow>Cancel", () -> open(player, MarketMenu.Filter.NONE, 1));
    plugin.ui().show(player, ui);
  }
}
