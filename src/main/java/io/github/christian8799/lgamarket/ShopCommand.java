package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.QuickShopAPI;
import com.ghostchu.quickshop.api.shop.Shop;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * /shop manages everything around shops: publishing, malls, shop counts, licenses, menu style and reload.
 * The marketplace itself is opened with /ah (see {@link MarketCommand}).
 */
@SuppressWarnings("rawtypes")
public final class ShopCommand implements CommandExecutor, TabCompleter {

  private static final List<String> SUBCOMMANDS = List.of("publish", "unpublish", "mine", "info", "shops", "mall", "action", "license", "settings", "setup", "update", "reload");

  private final LgaMarketPlugin plugin;
  private final MallCommand mallCommand;
  private final LicenseCommand licenseCommand;
  private final ActionCommand actionCommand;

  public ShopCommand(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
    this.mallCommand = new MallCommand(plugin);
    this.licenseCommand = new LicenseCommand(plugin);
    this.actionCommand = new ActionCommand(plugin);
  }

  @Override
  public boolean onCommand(@NotNull final CommandSender sender, @NotNull final Command command, @NotNull final String label,
                           @NotNull final String[] args) {

    final String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);

    if(sub.equals("reload")) {
      if(!sender.hasPermission("lgamarket.admin")) {
        plugin.send(sender, "no-permission");
        return true;
      }
      plugin.send(sender, plugin.reloadSettings() ? "reload-ok" : "reload-failed");
      return true;
    }
    if(sub.equals("update")) {
      update(sender, args);
      return true;
    }
    if(sub.equals("setup")) {
      plugin.studio().setup(sender, args);
      return true;
    }
    if(sub.equals("info")) {
      sendInfo(sender);
      return true;
    }
    if(sub.equals("shops")) {
      mallCommand.shops(sender, args);
      return true;
    }
    if(sub.equals("license") || sub.equals("plans")) {
      licenseCommand.handle(sender, args);
      return true;
    }
    if(sub.isEmpty()) {
      plugin.send(sender, "shop-usage");
      return true;
    }
    if(!(sender instanceof final Player player)) {
      plugin.send(sender, "players-only");
      return true;
    }

    switch(sub) {
      case "mine" -> openMarket(player, new MarketMenu.Filter(null, player.getUniqueId()));
      case "publish" -> publish(player);
      case "unpublish" -> unpublish(player);
      case "mall" -> mallCommand.mall(player, args);
      case "action", "actions" -> actionCommand.handle(player, args);
      case "settings" -> settings(player, args);
      default -> plugin.send(player, "shop-usage");
    }
    return true;
  }

  /** /shop update [check|status]: admins can look at the updater and run a check right now. */
  private void update(final CommandSender sender, final String[] args) {

    if(!sender.hasPermission("lgamarket.admin")) {
      plugin.send(sender, "no-permission");
      return;
    }
    final AutoUpdater updater = plugin.updater();
    final String what = args.length < 2 ? "status" : args[1].toLowerCase(Locale.ROOT);
    if(what.equals("status")) {
      plugin.send(sender, "update-status", Placeholder.unparsed("installed", AutoUpdater.shortCommit(updater.installedCommit())),
                  Placeholder.unparsed("staged", updater.stagedCommit() == null ? "none" : AutoUpdater.shortCommit(updater.stagedCommit())),
                  Placeholder.unparsed("enabled", updater.enabled() ? "on" : "off"),
                  Placeholder.unparsed("last", updater.last().message()));
      return;
    }
    if(!what.equals("check")) {
      plugin.send(sender, "update-usage");
      return;
    }
    if(!updater.enabled()) {
      plugin.send(sender, "update-disabled");
      return;
    }
    plugin.send(sender, "update-checking");
    plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
      final AutoUpdater.Outcome outcome = updater.check();
      plugin.getServer().getScheduler().runTask(plugin, () -> plugin.send(sender, "update-result", Placeholder.unparsed("message", outcome.message())));
    });
  }

  private void settings(final Player player, final String[] args) {

    if(args.length >= 2) {
      final String choice = args[1].toUpperCase(Locale.ROOT);
      if(choice.equals("V1") || choice.equals("V2")) {
        plugin.ui().select(player, GuiVersion.valueOf(choice));
        return;
      }
      plugin.send(player, "shop-usage");
      return;
    }
    plugin.ui().openSettings(player);
  }

  private void openMarket(final Player player, final MarketMenu.Filter filter) {

    if(!player.hasPermission("lgamarket.use")) {
      plugin.send(player, "no-permission");
      return;
    }
    plugin.ui().openMarket(player, filter);
  }

  static Shop lookedAtShop(final Player player) {

    final Block target = player.getTargetBlockExact(6);
    if(target == null) {
      return null;
    }
    return QuickShopAPI.getInstance().getShopManager().getShopIncludeAttached(target.getLocation());
  }

  private void publish(final Player player) {

    if(!player.hasPermission("lgamarket.publish")) {
      plugin.send(player, "no-permission");
      return;
    }
    final Shop shop = lookedAtShop(player);
    if(shop == null) {
      plugin.send(player, "look-at-shop");
      return;
    }
    publish(player, shop);
  }

  /** Publishes the given shop for the player: ownership, slots, claims, fees. Used by /shop publish and the shop menu. */
  void publish(final Player player, final Shop shop) {

    if(!player.hasPermission("lgamarket.publish")) {
      plugin.send(player, "no-permission");
      return;
    }
    final UUID ownerId = shop.getOwner().isRealPlayer() ? shop.getOwner().getUniqueId() : null;
    if(ownerId == null) {
      plugin.send(player, "not-player-shop");
      return;
    }
    final boolean admin = player.hasPermission("lgamarket.admin");
    final boolean isOwner = player.getUniqueId().equals(ownerId);
    if(!isOwner && !admin) {
      plugin.send(player, "not-owner");
      return;
    }
    if(plugin.storage().isPublished(shop.getShopId())) {
      plugin.send(player, "already-published");
      return;
    }
    // Admins publishing shops owned by others and players with the bypass permission pay no fees and use no slot.
    final boolean exempt = player.hasPermission("lgamarket.bypass-fee") || !isOwner;
    if(plugin.licenses().enabled()) {
      if(!exempt && !plugin.licenses().hasFreeSlot(ownerId)) {
        final int slots = plugin.licenses().entitlements(ownerId).publishSlots();
        plugin.send(player, "no-license", Placeholder.unparsed("used", String.valueOf(plugin.licenses().usedSlots(ownerId))),
                    Placeholder.unparsed("slots", String.valueOf(slots)));
        return;
      }
    } else {
      final int max = plugin.settings().maxPublishedPerPlayer();
      if(max > 0 && !admin && plugin.countPublishedBy(ownerId) >= max) {
        plugin.send(player, "limit-reached", Placeholder.unparsed("max", String.valueOf(max)));
        return;
      }
    }
    if(!exempt && !plugin.claims().allowedPublished(shop, ownerId)) {
      plugin.send(player, "shop-not-in-claim");
      return;
    }
    final Settings settings = plugin.settings();
    boolean paid = false;
    if(!exempt && settings.feeMode().hasOneTime() && settings.oneTimeFee().signum() > 0) {
      final FeeService.Result result = plugin.fees().chargePublishFee(shop);
      final String fee = plugin.fees().format(settings.oneTimeFee(), shop);
      switch(result) {
        case INSUFFICIENT -> {
          plugin.send(player, "insufficient", Placeholder.unparsed("fee", fee));
          return;
        }
        case ECONOMY_UNAVAILABLE -> {
          plugin.send(player, "economy-unavailable");
          return;
        }
        case FAILED -> {
          plugin.send(player, "payment-failed");
          return;
        }
        case OK -> paid = true;
      }
    }

    plugin.storage().publish(new MarketStorage.Entry(shop.getShopId(), player.getUniqueId(), System.currentTimeMillis(), exempt));
    if(paid) {
      plugin.send(player, "published-paid", Placeholder.unparsed("fee", plugin.fees().format(settings.oneTimeFee(), shop)));
    } else {
      plugin.send(player, "published-free");
    }
    final java.math.BigDecimal percentage = plugin.licenses().salePercentage(ownerId);
    if(!exempt && settings.feeMode().hasPercentage() && percentage.signum() > 0) {
      plugin.send(player, "sale-fee-hint", Placeholder.unparsed("percent", percentage.stripTrailingZeros().toPlainString()));
    }
  }

  private void unpublish(final Player player) {

    if(!player.hasPermission("lgamarket.publish")) {
      plugin.send(player, "no-permission");
      return;
    }
    final Shop shop = lookedAtShop(player);
    if(shop == null) {
      plugin.send(player, "look-at-shop");
      return;
    }
    unpublish(player, shop);
  }

  /** Takes the given shop out of the marketplace (owner or admin). Used by /shop unpublish and the shop menu. */
  void unpublish(final Player player, final Shop shop) {

    if(!plugin.storage().isPublished(shop.getShopId())) {
      plugin.send(player, "not-published");
      return;
    }
    final boolean isOwner = player.getUniqueId().equals(shop.getOwner().getUniqueId());
    if(!isOwner && !player.hasPermission("lgamarket.admin")) {
      plugin.send(player, "not-owner");
      return;
    }
    plugin.storage().unpublish(shop.getShopId());
    plugin.send(player, "unpublished");
  }

  private void sendInfo(final CommandSender sender) {

    final Settings settings = plugin.settings();
    plugin.send(sender, "info-header");
    final boolean oneTime = settings.feeMode().hasOneTime() && settings.oneTimeFee().signum() > 0;
    final boolean percentage = settings.feeMode().hasPercentage() && settings.percentage().signum() > 0;
    if(plugin.licenses().enabled()) {
      plugin.send(sender, "info-license");
    }
    if(!oneTime && !percentage) {
      plugin.send(sender, "info-free");
      return;
    }
    if(oneTime) {
      plugin.send(sender, "info-one-time", Placeholder.unparsed("fee", plugin.fees().format(settings.oneTimeFee(), null)));
    }
    if(percentage) {
      plugin.send(sender, "info-percentage", Placeholder.unparsed("percent", settings.percentage().stripTrailingZeros().toPlainString()));
    }
  }

  @Override
  public List<String> onTabComplete(@NotNull final CommandSender sender, @NotNull final Command command, @NotNull final String alias,
                                    @NotNull final String[] args) {

    if(args.length >= 2) {
      final String first = args[0].toLowerCase(Locale.ROOT);
      if(first.equals("license") || first.equals("plans")) {
        return licenseCommand.tabComplete(sender, args);
      }
      if(first.equals("action") || first.equals("actions")) {
        return actionCommand.tabComplete(sender, args);
      }
      if(first.equals("setup")) {
        return args.length == 2 ? List.of("status", "studio", "menus", "chat").stream().filter(choice -> choice.startsWith(args[1].toLowerCase(Locale.ROOT))).toList() : List.of();
      }
      if(first.equals("update")) {
        return args.length == 2 ? List.of("check", "status").stream().filter(choice -> choice.startsWith(args[1].toLowerCase(Locale.ROOT))).toList() : List.of();
      }
      if(first.equals("settings")) {
        return args.length == 2 ? List.of("v1", "v2").stream().filter(choice -> choice.startsWith(args[1].toLowerCase(Locale.ROOT))).toList() : List.of();
      }
      return first.equals("mall") || first.equals("shops") ? mallCommand.tabComplete(sender, args) : List.of();
    }
    final String prefix = args[0].toLowerCase(Locale.ROOT);
    final List<String> result = new ArrayList<>();
    for(final String sub : SUBCOMMANDS) {
      if(sub.equals("reload") && !sender.hasPermission("lgamarket.admin")) {
        continue;
      }
      if(sub.startsWith(prefix)) {
        result.add(sub);
      }
    }
    return result;
  }
}
