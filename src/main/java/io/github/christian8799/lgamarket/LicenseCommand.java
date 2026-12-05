package io.github.christian8799.lgamarket;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * /ah license ... : opens the license shop, shows status, and gives admins the plan editor plus grant/revoke/info.
 */
public final class LicenseCommand {

  private static final List<String> SUBCOMMANDS = List.of("status", "admin", "grant", "revoke", "info");
  private static final List<String> ADMIN_SUBCOMMANDS = List.of("admin", "grant", "revoke", "info");

  private final LgaMarketPlugin plugin;

  public LicenseCommand(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  /** Handles /ah license ... (args[0] is "license" or "plans"). */
  public void handle(final CommandSender sender, final String[] args) {

    final String sub = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
    if(ADMIN_SUBCOMMANDS.contains(sub) && !sender.hasPermission("lgamarket.admin")) {
      plugin.send(sender, "no-permission");
      return;
    }
    switch(sub) {
      case "" -> openShop(sender);
      case "status" -> status(sender);
      case "admin" -> admin(sender);
      case "info" -> info(sender, args);
      case "grant" -> grant(sender, args);
      case "revoke" -> revoke(sender, args);
      default -> plugin.send(sender, "license-usage");
    }
  }

  private void openShop(final CommandSender sender) {

    if(!(sender instanceof final Player player)) {
      plugin.send(sender, "players-only");
      return;
    }
    if(!player.hasPermission("lgamarket.license")) {
      plugin.send(player, "no-permission");
      return;
    }
    plugin.licenseMenu().open(player, 1);
  }

  private void status(final CommandSender sender) {

    if(!(sender instanceof final Player player)) {
      plugin.send(sender, "players-only");
      return;
    }
    if(!plugin.licenses().enabled()) {
      plugin.send(player, "license-disabled");
      return;
    }
    printStatus(sender, player.getUniqueId(), player.getName());
  }

  private void admin(final CommandSender sender) {

    if(!(sender instanceof final Player player)) {
      plugin.send(sender, "players-only");
      return;
    }
    plugin.planEditor().openList(player, 1);
  }

  private void info(final CommandSender sender, final String[] args) {

    final OfflinePlayer target = target(sender, args);
    if(target == null) {
      return;
    }
    printStatus(sender, target.getUniqueId(), target.getName() == null ? args[2] : target.getName());
  }

  private void printStatus(final CommandSender sender, final UUID id, final String name) {

    plugin.send(sender, "status-header", Placeholder.unparsed("player", name));
    for(final net.kyori.adventure.text.Component line : PlanItems.statusLines(plugin, id)) {
      sender.sendMessage(line);
    }
  }

  private void grant(final CommandSender sender, final String[] args) {

    if(args.length < 4) {
      plugin.send(sender, "license-usage");
      return;
    }
    final OfflinePlayer target = target(sender, args);
    if(target == null) {
      return;
    }
    final Plan plan = plugin.plans().get(args[3].toLowerCase(Locale.ROOT));
    if(plan == null) {
      plugin.send(sender, "plan-not-found", Placeholder.unparsed("id", args[3]));
      return;
    }
    long duration = -1L;
    if(args.length >= 5) {
      try {
        duration = Durations.parse(args[4]);
      } catch(final IllegalArgumentException ex) {
        plugin.send(sender, "editor-invalid-value", Placeholder.unparsed("reason", String.valueOf(ex.getMessage())));
        return;
      }
    }
    final String name = target.getName() == null ? args[2] : target.getName();
    plugin.licenses().grant(target.getUniqueId(), name, plan, duration);
    plugin.send(sender, "license-granted", Placeholder.unparsed("player", name), Placeholder.parsed("plan", plan.name()));
  }

  private void revoke(final CommandSender sender, final String[] args) {

    if(args.length < 4) {
      plugin.send(sender, "license-usage");
      return;
    }
    final OfflinePlayer target = target(sender, args);
    if(target == null) {
      return;
    }
    final String planId = args[3].toLowerCase(Locale.ROOT);
    final String name = target.getName() == null ? args[2] : target.getName();
    if(plugin.licenses().revoke(target.getUniqueId(), planId)) {
      plugin.send(sender, "license-revoked", Placeholder.unparsed("player", name), Placeholder.unparsed("id", planId));
    } else {
      plugin.send(sender, "license-revoke-none", Placeholder.unparsed("player", name), Placeholder.unparsed("id", planId));
    }
  }

  private OfflinePlayer target(final CommandSender sender, final String[] args) {

    if(args.length < 3) {
      plugin.send(sender, "license-usage");
      return null;
    }
    final OfflinePlayer other = Bukkit.getOfflinePlayerIfCached(args[2]);
    if(other == null) {
      plugin.send(sender, "player-not-found");
    }
    return other;
  }

  public List<String> tabComplete(final CommandSender sender, final String[] args) {

    final List<String> result = new ArrayList<>();
    final String sub = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
    final String last = args[args.length - 1].toLowerCase(Locale.ROOT);
    if(args.length == 2) {
      for(final String entry : SUBCOMMANDS) {
        if(ADMIN_SUBCOMMANDS.contains(entry) && !sender.hasPermission("lgamarket.admin")) {
          continue;
        }
        if(entry.startsWith(last)) {
          result.add(entry);
        }
      }
    } else if(sender.hasPermission("lgamarket.admin") && (sub.equals("grant") || sub.equals("revoke") || sub.equals("info"))) {
      if(args.length == 3) {
        for(final Player online : Bukkit.getOnlinePlayers()) {
          if(online.getName().toLowerCase(Locale.ROOT).startsWith(last)) {
            result.add(online.getName());
          }
        }
      } else if(args.length == 4 && !sub.equals("info")) {
        for(final Plan plan : plugin.plans().all()) {
          if(plan.id().startsWith(last)) {
            result.add(plan.id());
          }
        }
      } else if(args.length == 5 && sub.equals("grant")) {
        for(final String example : List.of("permanent", "30d", "7d")) {
          if(example.startsWith(last)) {
            result.add(example);
          }
        }
      }
    }
    return result;
  }
}
