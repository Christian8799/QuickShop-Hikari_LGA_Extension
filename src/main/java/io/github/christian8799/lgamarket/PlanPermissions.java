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
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Hands the limits of a player's subscription (player warps, claim chunks) to the plugins that enforce them.
 * <p>
 * LandClaimPlugin and most warp plugins read such limits from permissions like landclaim.limit.3. For every limit this
 * class adds exactly that permission, as a session attachment, to online players whose plan grants it, and removes it
 * when the plan ends or changes. The format of the permission is configurable (warps.permission, claims.permission).
 * LuckPerms applies attachments by default (apply-bukkit-attachment-permissions). Existing warps and claims are never
 * touched here; a player whose plan ended just cannot create new ones.
 */
final class PlanPermissions implements Listener {

  enum Limit {
    WARPS("warps"),
    CLAIMS("claims");

    private final String key;

    Limit(final String key) {

      this.key = key;
    }
  }

  private final LgaMarketPlugin plugin;
  private final Map<UUID, Map<Limit, PermissionAttachment>> attachments = new HashMap<>();
  private final Map<UUID, Map<Limit, Integer>> applied = new HashMap<>();

  PlanPermissions(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  boolean enabled(final Limit limit) {

    return plugin.getConfig().getBoolean(limit.key + ".enabled", true);
  }

  private String node(final Limit limit, final int amount) {

    final String fallback = limit == Limit.WARPS ? "landclaim.warps.limit.%amount%" : "landclaim.limit.%amount%";
    return plugin.getConfig().getString(limit.key + ".permission", fallback).replace("%amount%", String.valueOf(amount));
  }

  /** Highest limit the enforcing plugin supports. Plans with more, or with -1 (unlimited), get this. */
  private int maxAmount(final Limit limit) {

    return Math.max(1, plugin.getConfig().getInt(limit.key + ".max-amount", limit == Limit.WARPS ? 100 : 64));
  }

  /** How much of this limit the player's current plan grants (0 = none). */
  int limitFor(final Player player, final Limit limit) {

    if(!enabled(limit) || !plugin.licenses().enabled()) {
      return 0;
    }
    final LicenseService.Entitlements entitlements = plugin.licenses().entitlements(player.getUniqueId());
    final int granted = limit == Limit.WARPS ? entitlements.warps() : entitlements.claims();
    if(granted < 0) {
      return maxAmount(limit);
    }
    return Math.min(granted, maxAmount(limit));
  }

  /** Brings the player's attachments in line with their plan. Does nothing for limits that did not change. */
  void refresh(final Player player) {

    for(final Limit limit : Limit.values()) {
      final int wanted = limitFor(player, limit);
      final int current = applied.getOrDefault(player.getUniqueId(), new EnumMap<>(Limit.class)).getOrDefault(limit, 0);
      if(wanted == current) {
        continue;
      }
      remove(player, limit);
      if(wanted > 0) {
        attachments.computeIfAbsent(player.getUniqueId(), id -> new EnumMap<>(Limit.class))
                   .put(limit, player.addAttachment(plugin, node(limit, wanted), true));
        applied.computeIfAbsent(player.getUniqueId(), id -> new EnumMap<>(Limit.class)).put(limit, wanted);
        if(limit == Limit.CLAIMS) {
          rememberClaimGrant(player);
        }
      }
    }
  }

  /** Remembers that this player got claims from a plan, so the claim rules only ever touch land that was granted this way. */
  private void rememberClaimGrant(final Player player) {

    final LicenseAccount account = plugin.licenseStorage().getOrCreate(player.getUniqueId(), player.getName());
    if(!account.claimsGranted()) {
      account.setClaimsGranted(true);
      plugin.licenseStorage().saveAsync();
    }
  }

  void refreshAll() {

    for(final Player player : Bukkit.getOnlinePlayers()) {
      refresh(player);
    }
  }

  /** Removes all attachments and applies them again, e.g. after a permission format changed in config.yml. */
  void reset() {

    clearAll();
    refreshAll();
  }

  void clearAll() {

    for(final Player player : Bukkit.getOnlinePlayers()) {
      for(final Limit limit : Limit.values()) {
        remove(player, limit);
      }
    }
    attachments.clear();
    applied.clear();
  }

  private void remove(final Player player, final Limit limit) {

    final Map<Limit, PermissionAttachment> own = attachments.get(player.getUniqueId());
    final PermissionAttachment attachment = own == null ? null : own.remove(limit);
    final Map<Limit, Integer> values = applied.get(player.getUniqueId());
    if(values != null) {
      values.remove(limit);
    }
    if(attachment != null) {
      try {
        player.removeAttachment(attachment);
      } catch(final IllegalArgumentException ignored) {
        // already gone
      }
    }
  }

  /** Warns at startup if the plugins that enforce the limits would still hand out land or warps without a plan. */
  void checkPlugins() {

    checkLandClaim();
    checkSPlayerWarps();
  }

  private void checkLandClaim() {

    final Plugin claims = plugin.getServer().getPluginManager().getPlugin(ClaimGuard.PLUGIN);
    if(claims == null) {
      if(plugin.getConfig().getBoolean("claims.enabled", true)) {
        plugin.getLogger().warning("LandClaimPlugin is not installed: claim rules for malls and plan claims are inactive.");
      }
      return;
    }
    final File file = new File(claims.getDataFolder(), "config.yml");
    if(!file.exists()) {
      return;
    }
    final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
    if(enabled(Limit.CLAIMS) && config.getInt("limits.chunkClaimLimit", 5) != 0) {
      plugin.getLogger().warning("LandClaimPlugin has limits.chunkClaimLimit: " + config.getInt("limits.chunkClaimLimit", 5)
                                 + ". Set it to 0 so claims only come from subscriptions (" + node(Limit.CLAIMS, 1) + " and higher).");
    }
    if(enabled(Limit.WARPS) && config.getInt("limits.maxWarps", 3) != 0) {
      plugin.getLogger().warning("LandClaimPlugin has limits.maxWarps: " + config.getInt("limits.maxWarps", 3)
                                 + ". Set it to 0 so claim warps only come from subscriptions (" + node(Limit.WARPS, 1) + " and higher).");
    }
  }

  private void checkSPlayerWarps() {

    if(!enabled(Limit.WARPS)) {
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
                                 + "without a subscription, and set warps.permission to s-playerwarps.limit.%amount% in config.yml.");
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
