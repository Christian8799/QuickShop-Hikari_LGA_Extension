package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.QuickShopAPI;
import com.ghostchu.quickshop.api.shop.Shop;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * /shop action ... : lets the owner of a shop decide what happens after a purchase. The text commands work for every
 * player; players on V2 or Bedrock menus get the same options as a dialog or form (see ActionPages).
 */
@SuppressWarnings("rawtypes")
final class ActionCommand {

  private static final List<String> SUBCOMMANDS = List.of("list", "add", "remove", "chance", "cooldown", "test", "cancel");
  private static final List<String> ADD_TYPES = List.of("door", "power", "dispense", "message", "command");

  private final LgaMarketPlugin plugin;

  ActionCommand(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  /** Handles /shop action ... (args[0] is "action"). */
  void handle(final Player player, final String[] args) {

    final ShopActionService service = plugin.actions();
    if(!service.enabled()) {
      plugin.send(player, "actions-disabled");
      return;
    }
    final String sub = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
    if(sub.equals("cancel")) {
      plugin.send(player, service.cancelSelection(player.getUniqueId()) ? "actions-select-cancelled" : "actions-nothing-to-cancel");
      return;
    }
    final Shop shop = lookedAtShop(player);
    if(shop == null) {
      plugin.send(player, "look-at-shop");
      return;
    }
    if(!service.canConfigure(player, shop)) {
      plugin.send(player, "actions-not-allowed");
      return;
    }
    final long shopId = shop.getShopId();
    final ShopActionConfig config = service.storage().getOrCreate(shopId);

    switch(sub) {
      case "" -> plugin.ui().openActions(player, shopId);
      case "list" -> plugin.actionPages().sendText(player, shopId);
      case "add" -> add(player, shopId, args);
      case "remove" -> {
        final int index = index(player, config, args, 2);
        if(index >= 0) {
          config.actions().remove(index);
          service.storage().saveAsync();
          plugin.send(player, "actions-removed");
        }
      }
      case "chance" -> {
        final Double value = number(args, 2);
        if(value == null || value < 0 || value > 100) {
          plugin.send(player, "actions-usage");
          return;
        }
        config.setChance(value);
        service.storage().saveAsync();
        plugin.send(player, "actions-chance-set", Placeholder.unparsed("value", PlanItems.number(config.chance())));
      }
      case "cooldown" -> {
        final Double value = number(args, 2);
        if(value == null || value < 0) {
          plugin.send(player, "actions-usage");
          return;
        }
        config.setCooldownSeconds(value.intValue());
        service.storage().saveAsync();
        plugin.send(player, "actions-cooldown-set", Placeholder.unparsed("value", String.valueOf(config.cooldownSeconds())));
      }
      case "test" -> {
        final int index = index(player, config, args, 2);
        if(index >= 0) {
          service.test(player, config.actions().get(index), shop);
          plugin.send(player, "actions-test-ran");
        }
      }
      default -> plugin.send(player, "actions-usage");
    }
  }

  private void add(final Player player, final long shopId, final String[] args) {

    final ShopActionService service = plugin.actions();
    if(args.length < 3) {
      plugin.send(player, "actions-usage");
      return;
    }
    final ShopAction.Type type;
    try {
      type = ShopAction.Type.valueOf(args[2].toUpperCase(Locale.ROOT));
    } catch(final IllegalArgumentException ex) {
      plugin.send(player, "actions-usage");
      return;
    }
    if(type.needsBlock()) {
      int seconds = service.defaultSeconds(type);
      if(args.length >= 4) {
        try {
          seconds = Integer.parseInt(args[3]);
        } catch(final NumberFormatException ex) {
          plugin.send(player, "actions-usage");
          return;
        }
      }
      service.startSelection(player, shopId, type, service.clampSeconds(seconds));
      plugin.send(player, "actions-select", Placeholder.unparsed("type", type.name().toLowerCase(Locale.ROOT)));
      return;
    }
    if(args.length < 4) {
      plugin.send(player, "actions-usage");
      return;
    }
    service.report(player, service.addText(player, shopId, type, String.join(" ", Arrays.copyOfRange(args, 3, args.length))), type);
  }

  private int index(final Player player, final ShopActionConfig config, final String[] args, final int position) {

    final Double value = number(args, position);
    final int index = value == null ? -1 : value.intValue() - 1;
    if(index < 0 || index >= config.actions().size()) {
      plugin.send(player, "actions-index-invalid");
      return -1;
    }
    return index;
  }

  private static Double number(final String[] args, final int position) {

    if(args.length <= position) {
      return null;
    }
    try {
      return Double.parseDouble(args[position].replace(',', '.'));
    } catch(final NumberFormatException ex) {
      return null;
    }
  }

  static Shop lookedAtShop(final Player player) {

    final Block target = player.getTargetBlockExact(6);
    return target == null ? null : QuickShopAPI.getInstance().getShopManager().getShopIncludeAttached(target.getLocation());
  }

  List<String> tabComplete(final org.bukkit.command.CommandSender sender, final String[] args) {

    final List<String> result = new ArrayList<>();
    final String last = args[args.length - 1].toLowerCase(Locale.ROOT);
    if(args.length == 2) {
      for(final String sub : SUBCOMMANDS) {
        if(sub.startsWith(last)) {
          result.add(sub);
        }
      }
    } else if(args.length == 3 && args[1].equalsIgnoreCase("add")) {
      for(final String type : ADD_TYPES) {
        if(type.equals("command") && !sender.hasPermission("lgamarket.admin")) {
          continue;
        }
        if(type.startsWith(last)) {
          result.add(type);
        }
      }
    }
    return result;
  }
}
