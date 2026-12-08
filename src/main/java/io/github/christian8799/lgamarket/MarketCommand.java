package io.github.christian8799.lgamarket;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * /ah opens the public marketplace and optionally filters it by item: /ah, /ah diamond.
 * Everything else (publishing, malls, licenses, settings) is under /shop, see {@link ShopCommand}.
 */
public final class MarketCommand implements CommandExecutor, TabCompleter {

  /** Former /ah subcommands. Typing one of them gets a pointer to /shop instead of a confusing "unknown item". */
  private static final Set<String> MOVED = Set.of("mine", "publish", "unpublish", "info", "mall", "shops", "license", "plans", "settings", "reload");

  private final LgaMarketPlugin plugin;

  public MarketCommand(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  @Override
  public boolean onCommand(@NotNull final CommandSender sender, @NotNull final Command command, @NotNull final String label,
                           @NotNull final String[] args) {

    if(!(sender instanceof final Player player)) {
      plugin.send(sender, "players-only");
      return true;
    }
    if(!player.hasPermission("lgamarket.use")) {
      plugin.send(player, "no-permission");
      return true;
    }
    if(args.length == 0) {
      plugin.ui().openMarket(player, MarketMenu.Filter.NONE);
      return true;
    }

    final String first = args[0].toLowerCase(Locale.ROOT);
    if(args.length == 1 && MOVED.contains(first)) {
      plugin.send(player, "moved-to-shop", Placeholder.unparsed("command", first));
      return true;
    }
    final Material item = args.length == 1 ? Material.matchMaterial(args[0]) : null;
    if(item == null || !item.isItem()) {
      plugin.send(player, "usage");
      return true;
    }
    plugin.ui().openMarket(player, new MarketMenu.Filter(item, null));
    return true;
  }

  /** Only item names are suggested. */
  @Override
  public List<String> onTabComplete(@NotNull final CommandSender sender, @NotNull final Command command, @NotNull final String alias,
                                    @NotNull final String[] args) {

    if(args.length != 1) {
      return List.of();
    }
    final String prefix = args[0].toLowerCase(Locale.ROOT);
    final List<String> result = new ArrayList<>();
    for(final Material material : Material.values()) {
      if(material.isItem() && !material.isLegacy()) {
        final String itemName = material.name().toLowerCase(Locale.ROOT);
        if(itemName.startsWith(prefix)) {
          result.add(itemName);
        }
      }
    }
    return result;
  }
}
