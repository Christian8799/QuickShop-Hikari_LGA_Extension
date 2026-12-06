package io.github.christian8799.lgamarket;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * Shows pending license notices (expired, renewed, grace period) shortly after a player joins.
 */
public final class LicenseListener implements Listener {

  private final LgaMarketPlugin plugin;

  public LicenseListener(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  @EventHandler
  public void onJoin(final PlayerJoinEvent event) {

    final Player player = event.getPlayer();
    Bukkit.getScheduler().runTaskLater(plugin, () -> {
      if(player.isOnline()) {
        plugin.licenses().onJoin(player);
      }
    }, 40L);
  }
}
