package io.github.christian8799.lgamarket;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Gives players the warp limit of their subscription to a player-warps plugin.
 * <p>
 * Most warp plugins (for example S-PlayerWarps with maxWarpsPerPlayer: 0) take the limit from a permission such as
 * s-playerwarps.limit.1. This class adds exactly that permission, as a session attachment, to online players whose plan
 * grants warps, and removes it when the plan ends. Warps are only created by online players, so no persistent
 * permission is needed. LuckPerms applies attachments by default (apply-bukkit-attachment-permissions).
 * Existing warps are never touched; a player whose plan ended just cannot create new ones.
 */
final class WarpPermissions implements Listener {

  private final LgaMarketPlugin plugin;
  private final Map<UUID, PermissionAttachment> attachments = new HashMap<>();
  private final Map<UUID, Integer> applied = new HashMap<>();

  WarpPermissions(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  boolean enabled() {

    return plugin.getConfig().getBoolean("warps.enabled", true);
  }

  /** The permission for a warp limit, from warps.permission with %amount% replaced. */
  private String node(final int amount) {

    return plugin.getConfig().getString("warps.permission", "s-playerwarps.limit.%amount%").replace("%amount%", String.valueOf(amount));
  }

  /** Highest limit the warp plugin supports. Plans with more, or with -1 (unlimited), get this. */
  private int maxAmount() {

    return Math.max(1, plugin.getConfig().getInt("warps.max-amount", 100));
  }

  /** How many warps the player's current plan grants (0 = none). */
  int limitFor(final Player player) {

    if(!enabled() || !plugin.licenses().enabled()) {
      return 0;
    }
    final int granted = plugin.licenses().entitlements(player.getUniqueId()).warps();
    if(granted < 0) {
      return maxAmount();
    }
    return Math.min(granted, maxAmount());
  }

  /** Brings the player's attachment in line with their plan. Does nothing if nothing changed. */
  void refresh(final Player player) {

    final int wanted = limitFor(player);
    final int current = applied.getOrDefault(player.getUniqueId(), 0);
    if(wanted == current) {
      return;
    }
    remove(player);
    if(wanted > 0) {
      attachments.put(player.getUniqueId(), player.addAttachment(plugin, node(wanted), true));
      applied.put(player.getUniqueId(), wanted);
    }
  }

  void refreshAll() {

    for(final Player player : Bukkit.getOnlinePlayers()) {
      refresh(player);
    }
  }

  /** Removes all attachments and applies them again, e.g. after the permission format changed in config.yml. */
  void reset() {

    for(final Player player : Bukkit.getOnlinePlayers()) {
      remove(player);
    }
    attachments.clear();
    applied.clear();
    refreshAll();
  }

  void clearAll() {

    for(final Player player : Bukkit.getOnlinePlayers()) {
      remove(player);
    }
    attachments.clear();
    applied.clear();
  }

  private void remove(final Player player) {

    final PermissionAttachment attachment = attachments.remove(player.getUniqueId());
    applied.remove(player.getUniqueId());
    if(attachment != null) {
      try {
        player.removeAttachment(attachment);
      } catch(final IllegalArgumentException ignored) {
        // already gone
      }
    }
  }

  /** Warns at startup if S-PlayerWarps would still let everyone create warps without a plan. */
  void checkWarpPlugin() {

    if(!enabled()) {
      return;
    }
    final Plugin warps = plugin.getServer().getPluginManager().getPlugin("S-PlayerWarps");
    if(warps == null) {
      return;
    }
    final File file = new File(warps.getDataFolder(), "config.yml");
    if(!file.exists()) {
      return;
    }
    final int max = YamlConfiguration.loadConfiguration(file).getInt("playerwarps.maxWarpsPerPlayer", 5);
    if(max != 0) {
      plugin.getLogger().warning("S-PlayerWarps has playerwarps.maxWarpsPerPlayer: " + max + ". Set it to 0 so players have no warps "
                                 + "without a subscription (the limit then comes from the permission " + node(1) + " and higher).");
    } else {
      plugin.getLogger().info("S-PlayerWarps found: warp limits come from subscriptions (" + node(1) + ").");
    }
  }

  @EventHandler
  public void onJoin(final PlayerJoinEvent event) {

    final Player player = event.getPlayer();
    Bukkit.getScheduler().runTask(plugin, () -> {
      if(player.isOnline()) {
        refresh(player);
      }
    });
  }

  @EventHandler
  public void onQuit(final PlayerQuitEvent event) {

    attachments.remove(event.getPlayer().getUniqueId());
    applied.remove(event.getPlayer().getUniqueId());
  }
}
