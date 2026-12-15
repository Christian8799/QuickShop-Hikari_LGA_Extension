package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.QuickShop;
import com.ghostchu.quickshop.api.QuickShopAPI;
import com.ghostchu.quickshop.api.economy.EconomyProvider;
import com.ghostchu.quickshop.api.shop.Info;
import com.ghostchu.quickshop.api.shop.Shop;
import com.ghostchu.quickshop.api.shop.ShopAction;
import com.ghostchu.quickshop.api.shop.ShopManager;
import com.ghostchu.quickshop.api.shop.permission.BuiltInShopPermission;
import com.ghostchu.quickshop.api.shop.permission.BuiltInShopPermissionGroup;
import com.ghostchu.quickshop.obj.QUserImpl;
import com.ghostchu.quickshop.shop.SimpleInfo;
import com.ghostchu.quickshop.shop.inventory.BukkitInventoryWrapper;
import com.ghostchu.quickshop.util.ShopUtil;
import com.ghostchu.quickshop.util.Util;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;
import java.util.UUID;

/**
 * The dialog / Bedrock form pages of the shop experience: create a shop, buy and sell with a quantity, manage a shop.
 * The pages only collect input. Creating, trading and price changes are done by QuickShop itself (ShopUtil, the
 * ShopManager actions), so permissions, protection, limits, taxes, fees and events behave exactly as in QuickShop.
 */
@SuppressWarnings("rawtypes")
final class StudioPages {

  private static final int[] QUICK_AMOUNTS = {1, 4, 16, 64};

  private final LgaMarketPlugin plugin;

  StudioPages(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  private static ShopManager manager() {

    return QuickShopAPI.getInstance().getShopManager();
  }

  private static ItemStack iconOf(final Shop shop) {

    final ItemStack icon = shop.getItem().clone();
    icon.setAmount(Math.max(1, Math.min(icon.getAmount(), icon.getMaxStackSize())));
    return icon;
  }

  private static String itemName(final Shop shop) {

    return UiPage.esc(UiPage.pretty(shop.getItem().getType()));
  }

  private static String unitPrice(final Shop shop) {

    final Location location = shop.bukkitLocation();
    final String world = location.getWorld() == null ? "world" : location.getWorld().getName();
    return FeeService.plain(shop.format(world, shop.getCurrency()));
  }

  private static String total(final Shop shop, final int amount) {

    return FeeService.plain(manager().format(shop.getPrice() * amount, shop));
  }

  // ---------------------------------------------------------------- create

  /** Asks for the price of a shop that QuickShop has just started to create (it is waiting for the price in chat). */
  void openCreate(final Player player) {

    final Info info = manager().getInteractiveManager().get(player.getUniqueId());
    if(info == null || !info.getAction().isCreating()) {
      return;
    }
    final UiPage ui = new UiPage(UiPage.mini("<dark_green>Create a shop"));
    final ItemStack item = info.getItem();
    if(item != null) {
      final ItemStack icon = item.clone();
      icon.setAmount(1);
      ui.icon(icon);
      ui.line("<gray>Item: <white>" + UiPage.esc(UiPage.pretty(item.getType())));
    }
    ui.line("<gray>Enter the price for one item. Everything else is checked by QuickShop when you create the shop.");
    ui.text("price", UiPage.mini("<white>Price"), "", 24, false);
    if(player.hasPermission("quickshop.create.buy") && player.hasPermission("quickshop.create.sell")) {
      ui.bool("buy", UiPage.mini("<white>Buy this item from players instead of selling it"), info.getAction() == ShopAction.CREATE_BUY);
    }
    ui.form("Create shop", values -> submitCreate(player, values));
    ui.back("<yellow>Cancel", () -> {
      manager().getInteractiveManager().remove(player.getUniqueId());
      plugin.send(player, "studio-create-cancelled");
    });
    plugin.ui().show(player, ui);
  }

  private void submitCreate(final Player player, final java.util.Map<String, String> values) {

    final Info info = manager().getInteractiveManager().get(player.getUniqueId());
    if(info == null || !info.getAction().isCreating()) {
      plugin.send(player, "studio-create-expired");
      return;
    }
    final String price = values.getOrDefault("price", "").trim().replace(',', '.');
    if(price.isEmpty()) {
      plugin.send(player, "form-invalid", Placeholder.unparsed("reason", "enter a price"));
      openCreate(player);
      return;
    }
    if(values.containsKey("buy")) {
      final boolean buy = "true".equals(values.get("buy"));
      if(buy && info.getAction() == ShopAction.CREATE_SELL && player.hasPermission("quickshop.create.buy")) {
        info.setAction(ShopAction.CREATE_BUY);
      } else if(!buy && info.getAction() == ShopAction.CREATE_BUY && player.hasPermission("quickshop.create.sell")) {
        info.setAction(ShopAction.CREATE_SELL);
      }
    }
    manager().actionCreate(player, info, price);
  }

  // ---------------------------------------------------------------- trade

  /** The trade dialog. stock is what QuickShop reports as remaining (items to buy, or space for a buying shop). */
  void openTrade(final Player player, final long shopId, final int stock) {

    final Shop shop = manager().getShop(shopId);
    if(shop == null || !shop.isValid()) {
      plugin.send(player, "teleport-gone");
      return;
    }
    final boolean sellsToPlayer = !shop.shopType().isBuying();
    final int max = maxAmount(player, shop, stock, sellsToPlayer);

    final UiPage ui = new UiPage(UiPage.mini("<dark_green>" + itemName(shop)));
    ui.icon(iconOf(shop));
    ui.line(sellsToPlayer ? "<green>This shop sells to you" : "<aqua>This shop buys from you");
    ui.line("<gray>Price: <gold>" + UiPage.esc(unitPrice(shop)) + "<gray> each"
            + (shop.getItem().getAmount() > 1 ? " <dark_gray>(" + shop.getItem().getAmount() + " items per unit)" : ""));
    ui.line("<gray>" + (sellsToPlayer ? "In stock" : "Space") + ": <white>" + (shop.isUnlimited() ? "unlimited" : String.valueOf(Math.max(0, stock))));
    ui.line("<gray>Owner: <white>" + UiPage.esc(shop.getOwner().getDisplay()));

    if(max <= 0) {
      ui.line(sellsToPlayer ? "<red>Nothing to buy right now." : "<red>You have nothing this shop wants, or it is full.");
    } else {
      for(final int amount : QUICK_AMOUNTS) {
        if(amount <= max) {
          ui.button((sellsToPlayer ? "<green>Buy " : "<aqua>Sell ") + amount + " <dark_gray>|</dark_gray> <gold>" + UiPage.esc(total(shop, amount)), null,
                    () -> trade(player, shopId, amount, sellsToPlayer));
        }
      }
      ui.button("<white>Other amount ...", "<gray>Choose how many", () -> openAmount(player, shopId, max, sellsToPlayer));
    }
    ui.back("<yellow>Close", () -> { });
    plugin.ui().show(player, ui);
  }

  private int maxAmount(final Player player, final Shop shop, final int stock, final boolean sellsToPlayer) {

    if(sellsToPlayer) {
      return shop.isUnlimited() ? 64 * 36 : Math.max(0, stock);
    }
    final int have = Util.countItems(new BukkitInventoryWrapper(player.getInventory()), shop);
    final int space = shop.isUnlimited() ? Integer.MAX_VALUE : Math.max(0, stock);
    return Math.min(have, space);
  }

  private void openAmount(final Player player, final long shopId, final int max, final boolean sellsToPlayer) {

    final Shop shop = manager().getShop(shopId);
    if(shop == null) {
      return;
    }
    final UiPage ui = new UiPage(UiPage.mini("<dark_green>" + (sellsToPlayer ? "Buy " : "Sell ") + itemName(shop)));
    ui.icon(iconOf(shop));
    ui.line("<gray>Price: <gold>" + UiPage.esc(unitPrice(shop)) + "<gray> each. You can " + (sellsToPlayer ? "buy" : "sell") + " up to <white>" + max + "<gray>.");
    ui.text("amount", UiPage.mini("<white>Amount"), "1", 9, false);
    ui.form(sellsToPlayer ? "Continue" : "Continue", values -> {
      final int amount;
      try {
        amount = Integer.parseInt(values.getOrDefault("amount", "").trim());
      } catch(final NumberFormatException ex) {
        plugin.send(player, "form-invalid", Placeholder.unparsed("reason", "amount must be a whole number"));
        openAmount(player, shopId, max, sellsToPlayer);
        return;
      }
      if(amount < 1 || amount > max) {
        plugin.send(player, "form-invalid", Placeholder.unparsed("reason", "amount must be between 1 and " + max));
        openAmount(player, shopId, max, sellsToPlayer);
        return;
      }
      openConfirm(player, shopId, amount, sellsToPlayer);
    });
    ui.back("<yellow>Back", () -> reopenTrade(player, shopId));
    plugin.ui().show(player, ui);
  }

  private void openConfirm(final Player player, final long shopId, final int amount, final boolean sellsToPlayer) {

    final Shop shop = manager().getShop(shopId);
    if(shop == null) {
      return;
    }
    final UiPage ui = new UiPage(UiPage.mini("<dark_green>Confirm"));
    ui.icon(iconOf(shop));
    ui.line("<white>" + (sellsToPlayer ? "Buy " : "Sell ") + amount + " x " + itemName(shop));
    ui.line("<gray>" + (sellsToPlayer ? "You pay" : "You receive") + ": <gold>" + UiPage.esc(total(shop, amount)));
    ui.button((sellsToPlayer ? "<green>Buy now" : "<aqua>Sell now"), null, () -> trade(player, shopId, amount, sellsToPlayer));
    ui.back("<yellow>Back", () -> reopenTrade(player, shopId));
    plugin.ui().show(player, ui);
  }

  private void reopenTrade(final Player player, final long shopId) {

    final Shop shop = manager().getShop(shopId);
    if(shop != null) {
      shop.shopType().remainingStockAsync(shop).thenAccept(stock -> org.bukkit.Bukkit.getScheduler().runTask(plugin, () -> openTrade(player, shopId, stock)));
    }
  }

  /** Runs the trade through QuickShop. QuickShop sends the result messages itself. */
  private void trade(final Player player, final long shopId, final int amount, final boolean sellsToPlayer) {

    final Shop shop = manager().getShop(shopId);
    if(shop == null || !shop.isValid()) {
      plugin.send(player, "teleport-gone");
      return;
    }
    if(sellsToPlayer == shop.shopType().isBuying()) {
      plugin.send(player, "studio-shop-changed");
      return;
    }
    if(sellsToPlayer) {
      ShopUtil.buyFromShop(player, shop, amount, true, false);
      return;
    }
    // The player sells to a buying shop: the same checks as ShopUtil.sellToShop, but with the chosen amount.
    if(!player.hasPermission("quickshop.use")
       || !(shop.playerAuthorize(player.getUniqueId(), BuiltInShopPermission.PURCHASE) || player.hasPermission("quickshop.other.use"))) {
      plugin.send(player, "no-permission");
      return;
    }
    final EconomyProvider economy = QuickShopAPI.getInstance().getEconomyManager().provider();
    if(economy == null) {
      plugin.send(player, "economy-unavailable");
      return;
    }
    final Info info = new SimpleInfo(shop.bukkitLocation(), ShopAction.PURCHASE_SELL, null, null, shop, false);
    manager().getInteractiveManager().put(player.getUniqueId(), info);
    manager().actionBuying(player, new BukkitInventoryWrapper(player.getInventory()), economy, info, shop, amount);
  }

  // ---------------------------------------------------------------- manage

  private static boolean canManage(final Player player, final Shop shop) {

    if(player.hasPermission("lgamarket.admin")) {
      return true;
    }
    final String group = shop.getPlayerGroup(player.getUniqueId());
    return group.equalsIgnoreCase(BuiltInShopPermissionGroup.STAFF.getNamespacedNode())
           || group.equalsIgnoreCase(BuiltInShopPermissionGroup.ADMINISTRATOR.getNamespacedNode());
  }

  void openControl(final Player player, final long shopId) {

    final Shop shop = manager().getShop(shopId);
    if(shop == null || !shop.isValid()) {
      plugin.send(player, "teleport-gone");
      return;
    }
    if(!canManage(player, shop)) {
      plugin.send(player, "studio-not-manager");
      return;
    }
    final boolean published = plugin.storage().isPublished(shopId);
    final UiPage ui = new UiPage(UiPage.mini("<dark_green>Manage shop"));
    ui.icon(iconOf(shop));
    ui.line("<white>" + itemName(shop));
    ui.line("<gray>" + (shop.shopType().isBuying() ? "Buying" : "Selling") + " at <gold>" + UiPage.esc(unitPrice(shop)) + "<gray> each"
            + (shop.isUnlimited() ? " <dark_gray>(unlimited)" : ""));
    ui.line("<gray>Owner: <white>" + UiPage.esc(shop.getOwner().getDisplay()));
    ui.line("<gray>Marketplace: " + (published ? "<green>published" : "<yellow>not published"));

    ui.button("<aqua>Change price", "<gray>Now " + UiPage.esc(unitPrice(shop)), () -> openPrice(player, shopId));
    if(published) {
      ui.button("<yellow>Remove from the marketplace", "<gray>The shop stays where it is", () -> withShop(player, shopId, s -> plugin.shopCommand().unpublish(player, s)));
    } else {
      ui.button("<green>Publish in the marketplace", "<gray>Lets everybody find it with /ah", () -> withShop(player, shopId, s -> plugin.shopCommand().publish(player, s)));
    }
    ui.button("<light_purple>Door, redstone and more", "<gray>What happens after a purchase", () -> plugin.ui().openActions(player, shopId));
    ui.back("<yellow>Close", () -> { });
    plugin.ui().show(player, ui);
  }

  private void withShop(final Player player, final long shopId, final java.util.function.Consumer<Shop> action) {

    final Shop shop = manager().getShop(shopId);
    if(shop == null || !shop.isValid()) {
      plugin.send(player, "teleport-gone");
      return;
    }
    if(!canManage(player, shop)) {
      plugin.send(player, "studio-not-manager");
      return;
    }
    action.accept(shop);
  }

  private void openPrice(final Player player, final long shopId) {

    final Shop shop = manager().getShop(shopId);
    if(shop == null || !canManage(player, shop)) {
      return;
    }
    final UiPage ui = new UiPage(UiPage.mini("<dark_green>Change price"));
    ui.icon(iconOf(shop));
    ui.line("<gray>Price for one " + itemName(shop) + ". QuickShop applies its price limits and fees.");
    ui.text("price", UiPage.mini("<white>New price"), PlanItems.number(shop.getPrice()), 24, false);
    ui.form("Save", values -> {
      final double price;
      try {
        price = Double.parseDouble(values.getOrDefault("price", "").trim().replace(',', '.'));
      } catch(final NumberFormatException ex) {
        plugin.send(player, "form-invalid", Placeholder.unparsed("reason", "price must be a number"));
        openPrice(player, shopId);
        return;
      }
      withShop(player, shopId, s -> {
        final UUID uuid = player.getUniqueId();
        if(!(s.playerAuthorize(uuid, BuiltInShopPermission.SET_PRICE) || player.hasPermission("lgamarket.admin"))) {
          plugin.send(player, "studio-not-manager");
          return;
        }
        ShopUtil.setPrice(QuickShop.getInstance(), QUserImpl.createFullFilled(player), price, s);
      });
    });
    ui.back("<yellow>Cancel", () -> openControl(player, shopId));
    plugin.ui().show(player, ui);
  }

  /** The text shown in lists, e.g. for debugging: item and price of a shop. */
  static String describe(final Shop shop) {

    return UiPage.pretty(shop.getItem().getType()).toLowerCase(Locale.ROOT) + " @ " + unitPrice(shop);
  }
}
