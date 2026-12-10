package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.shop.Shop;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * /shop mall ... manages malls, /shop shops counts shops.
 * Every shop is either a single shop (counted on its own) or part of exactly one mall.
 * These counts and limits are the groundwork for a later shop/mall license system.
 */
@SuppressWarnings("rawtypes")
public final class MallCommand {

  private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{3,24}");
  private static final List<String> SUBCOMMANDS = List.of("create", "add", "remove", "delete", "info", "list");
  private static final Set<String> SUBCOMMANDS_WITH_MALL_NAME = Set.of("add", "delete", "info");
  private static final int INFO_MAX_SHOPS = 10;

  private final LgaMarketPlugin plugin;

  public MallCommand(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  /** Handles /shop mall ... (args[0] is "mall"). */
  public void mall(final Player player, final String[] args) {

    if(!plugin.settings().mall().enabled()) {
      plugin.send(player, "mall-disabled");
      return;
    }
    if(!player.hasPermission("lgamarket.mall")) {
      plugin.send(player, "no-permission");
      return;
    }
    final String sub = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
    switch(sub) {
      case "create" -> create(player, args);
      case "add" -> add(player, args);
      case "remove" -> remove(player);
      case "delete" -> delete(player, args);
      case "info" -> info(player, args);
      case "list" -> list(player);
      default -> plugin.send(player, "mall-usage");
    }
  }

  /** Handles /shop shops [player] (args[0] is "shops"): single shops, malls and shops inside malls. */
  public void shops(final CommandSender sender, final String[] args) {

    final UUID target;
    final String display;
    if(args.length >= 2) {
      if(!sender.hasPermission("lgamarket.admin")) {
        plugin.send(sender, "no-permission");
        return;
      }
      final OfflinePlayer other = Bukkit.getOfflinePlayerIfCached(args[1]);
      if(other == null) {
        plugin.send(sender, "player-not-found");
        return;
      }
      target = other.getUniqueId();
      display = other.getName() == null ? args[1] : other.getName();
    } else if(sender instanceof final Player player) {
      if(!player.hasPermission("lgamarket.mall")) {
        plugin.send(sender, "no-permission");
        return;
      }
      target = player.getUniqueId();
      display = player.getName();
    } else {
      plugin.send(sender, "players-only");
      return;
    }

    final MallService.Counts counts = plugin.mallService().count(target);
    plugin.send(sender, "shops-header", Placeholder.unparsed("player", display));
    plugin.send(sender, "shops-single", Placeholder.unparsed("count", String.valueOf(counts.singleShops())));
    if(plugin.settings().mall().enabled() || counts.malls() > 0) {
      plugin.send(sender, "shops-malls", Placeholder.unparsed("malls", String.valueOf(counts.malls())),
                  Placeholder.unparsed("count", String.valueOf(counts.mallShops())));
    }
    plugin.send(sender, "shops-total", Placeholder.unparsed("total", String.valueOf(counts.totalShops())));
  }

  private void create(final Player player, final String[] args) {

    if(args.length < 3 || !NAME.matcher(args[2]).matches()) {
      plugin.send(player, "mall-invalid-name");
      return;
    }
    final String name = args[2];
    if(plugin.malls().get(name) != null) {
      plugin.send(player, "mall-name-taken", Placeholder.unparsed("name", name));
      return;
    }
    final Shop shop = MarketCommand.lookedAtShop(player);
    if(shop == null) {
      plugin.send(player, "look-at-shop");
      return;
    }
    final UUID ownerId = shop.getOwner().isRealPlayer() ? shop.getOwner().getUniqueId() : null;
    if(ownerId == null) {
      plugin.send(player, "not-player-shop");
      return;
    }
    if(!player.getUniqueId().equals(ownerId) && !player.hasPermission("lgamarket.admin")) {
      plugin.send(player, "not-owner");
      return;
    }
    if(plugin.malls().mallOf(shop.getShopId()) != null) {
      plugin.send(player, "mall-shop-in-mall");
      return;
    }
    if(!plugin.claims().allowedInMall(shop, ownerId)) {
      plugin.send(player, "mall-not-in-claim");
      return;
    }
    if(!plugin.licenses().canCreateMall(ownerId)) {
      plugin.send(player, "mall-requires-subscription");
      return;
    }
    final int maxMalls = plugin.mallService().maxMallsPerPlayer(ownerId);
    if(maxMalls > 0 && plugin.malls().ownedBy(ownerId).size() >= maxMalls) {
      plugin.send(player, "mall-limit-reached", Placeholder.unparsed("max", String.valueOf(maxMalls)));
      return;
    }
    if(!plugin.malls().create(new Mall(name, ownerId, System.currentTimeMillis(), Set.of(shop.getShopId())))) {
      plugin.send(player, "mall-name-taken", Placeholder.unparsed("name", name));
      return;
    }
    plugin.send(player, "mall-created", Placeholder.unparsed("name", name), Placeholder.unparsed("count", "1"),
                Placeholder.unparsed("max", limit(plugin.mallService().maxShopsPerMall(ownerId))));
  }

  private void add(final Player player, final String[] args) {

    if(args.length < 3) {
      plugin.send(player, "mall-usage");
      return;
    }
    final Mall mall = plugin.malls().get(args[2]);
    if(mall == null) {
      plugin.send(player, "mall-not-found", Placeholder.unparsed("name", args[2]));
      return;
    }
    if(!canManage(player, mall)) {
      plugin.send(player, "mall-not-owner");
      return;
    }
    final Shop shop = MarketCommand.lookedAtShop(player);
    if(shop == null) {
      plugin.send(player, "look-at-shop");
      return;
    }
    final MallService service = plugin.mallService();
    switch(service.checkJoin(mall, shop)) {
      case WRONG_OWNER -> plugin.send(player, "mall-shop-wrong-owner");
      case ALREADY_IN_MALL -> plugin.send(player, "mall-shop-in-mall");
      case NOT_IN_CLAIM -> plugin.send(player, "mall-not-in-claim");
      case FULL -> plugin.send(player, "mall-full", Placeholder.unparsed("max", limit(service.maxShopsPerMall(mall.owner()))));
      case DIFFERENT_WORLD -> plugin.send(player, "mall-different-world");
      case TOO_FAR -> plugin.send(player, "mall-too-far", Placeholder.unparsed("distance", number(service.maxDistance(mall.owner()))));
      case OK -> {
        if(!plugin.malls().addShop(mall.name(), shop.getShopId())) {
          plugin.send(player, "mall-shop-in-mall");
          return;
        }
        final Mall updated = plugin.malls().get(mall.name());
        plugin.send(player, "mall-shop-added", Placeholder.unparsed("name", mall.name()),
                    Placeholder.unparsed("count", String.valueOf(updated == null ? 0 : service.members(updated).size())),
                    Placeholder.unparsed("max", limit(service.maxShopsPerMall(mall.owner()))));
      }
    }
  }

  private void remove(final Player player) {

    final Shop shop = MarketCommand.lookedAtShop(player);
    if(shop == null) {
      plugin.send(player, "look-at-shop");
      return;
    }
    final Mall mall = plugin.malls().mallOf(shop.getShopId());
    if(mall == null) {
      plugin.send(player, "mall-shop-not-in-mall");
      return;
    }
    if(!canManage(player, mall)) {
      plugin.send(player, "mall-not-owner");
      return;
    }
    plugin.malls().removeShop(shop.getShopId());
    final boolean dissolved = plugin.malls().get(mall.name()) == null;
    plugin.send(player, dissolved ? "mall-dissolved" : "mall-shop-removed", Placeholder.unparsed("name", mall.name()));
  }

  private void delete(final Player player, final String[] args) {

    if(args.length < 3) {
      plugin.send(player, "mall-usage");
      return;
    }
    final Mall mall = plugin.malls().get(args[2]);
    if(mall == null) {
      plugin.send(player, "mall-not-found", Placeholder.unparsed("name", args[2]));
      return;
    }
    if(!canManage(player, mall)) {
      plugin.send(player, "mall-not-owner");
      return;
    }
    plugin.malls().delete(mall.name());
    plugin.send(player, "mall-deleted", Placeholder.unparsed("name", mall.name()));
  }

  private void info(final Player player, final String[] args) {

    final Mall mall;
    if(args.length >= 3) {
      mall = plugin.malls().get(args[2]);
      if(mall == null) {
        plugin.send(player, "mall-not-found", Placeholder.unparsed("name", args[2]));
        return;
      }
    } else {
      final Shop shop = MarketCommand.lookedAtShop(player);
      if(shop == null) {
        plugin.send(player, "look-at-shop");
        return;
      }
      mall = plugin.malls().mallOf(shop.getShopId());
      if(mall == null) {
        plugin.send(player, "mall-shop-not-in-mall");
        return;
      }
    }
    if(!canManage(player, mall)) {
      plugin.send(player, "mall-not-owner");
      return;
    }

    final MallService service = plugin.mallService();
    final List<Shop> members = service.members(mall);
    plugin.send(player, "mall-info-header", Placeholder.unparsed("name", mall.name()));
    plugin.send(player, "mall-info-owner", Placeholder.unparsed("owner", ownerName(mall.owner())));
    plugin.send(player, "mall-info-shops", Placeholder.unparsed("count", String.valueOf(members.size())),
                Placeholder.unparsed("max", limit(service.maxShopsPerMall(mall.owner()))),
                Placeholder.unparsed("distance", number(service.maxDistance(mall.owner()))));
    for(int i = 0; i < Math.min(members.size(), INFO_MAX_SHOPS); i++) {
      final Shop shop = members.get(i);
      final Location location = shop.bukkitLocation();
      plugin.send(player, "mall-info-shop", Placeholder.unparsed("id", String.valueOf(shop.getShopId())),
                  Placeholder.unparsed("item", shop.getItem().getType().name().toLowerCase(Locale.ROOT)),
                  Placeholder.unparsed("x", String.valueOf(location.getBlockX())),
                  Placeholder.unparsed("y", String.valueOf(location.getBlockY())),
                  Placeholder.unparsed("z", String.valueOf(location.getBlockZ())));
    }
    if(members.size() > INFO_MAX_SHOPS) {
      plugin.send(player, "mall-info-more", Placeholder.unparsed("count", String.valueOf(members.size() - INFO_MAX_SHOPS)));
    }
  }

  private void list(final Player player) {

    final List<Mall> malls = plugin.malls().ownedBy(player.getUniqueId());
    if(malls.isEmpty()) {
      plugin.send(player, "mall-list-empty");
      return;
    }
    plugin.send(player, "mall-list-header");
    for(final Mall mall : malls) {
      plugin.send(player, "mall-list-entry", Placeholder.unparsed("name", mall.name()),
                  Placeholder.unparsed("count", String.valueOf(plugin.mallService().members(mall).size())),
                  Placeholder.unparsed("max", limit(plugin.mallService().maxShopsPerMall(mall.owner()))));
    }
  }

  public List<String> tabComplete(final CommandSender sender, final String[] args) {

    final String first = args[0].toLowerCase(Locale.ROOT);
    final String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
    final List<String> result = new ArrayList<>();

    if(first.equals("shops")) {
      if(args.length == 2 && sender.hasPermission("lgamarket.admin")) {
        for(final Player online : Bukkit.getOnlinePlayers()) {
          if(online.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
            result.add(online.getName());
          }
        }
      }
      return result;
    }
    if(!first.equals("mall") || !plugin.settings().mall().enabled()) {
      return result;
    }
    if(args.length == 2) {
      for(final String sub : SUBCOMMANDS) {
        if(sub.startsWith(prefix)) {
          result.add(sub);
        }
      }
    } else if(args.length == 3 && SUBCOMMANDS_WITH_MALL_NAME.contains(args[1].toLowerCase(Locale.ROOT))) {
      final boolean admin = sender.hasPermission("lgamarket.admin");
      for(final Mall mall : plugin.malls().all()) {
        final boolean own = sender instanceof final Player player && player.getUniqueId().equals(mall.owner());
        if((admin || own) && mall.name().toLowerCase(Locale.ROOT).startsWith(prefix)) {
          result.add(mall.name());
        }
      }
    }
    return result;
  }

  private static boolean canManage(final Player player, final Mall mall) {

    return player.getUniqueId().equals(mall.owner()) || player.hasPermission("lgamarket.admin");
  }

  private static String ownerName(final UUID owner) {

    final String name = Bukkit.getOfflinePlayer(owner).getName();
    return name == null ? owner.toString() : name;
  }

  /** 0 = unlimited. */
  private static String limit(final int value) {

    return value <= 0 ? "∞" : String.valueOf(value);
  }

  private static String number(final double value) {

    return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
  }
}
