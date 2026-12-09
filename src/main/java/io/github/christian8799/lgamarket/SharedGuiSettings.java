package io.github.christian8799.lgamarket;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads the menu style (V1/V2) that a player chose in ThatsABan (/playersettings), so it does not have to be set up a
 * second time. ThatsABan stores it in its player-settings.yml as "<uuid>.gui-version". The file is only read, never
 * written: ThatsABan keeps its own copy in memory and would overwrite foreign changes.
 */
final class SharedGuiSettings {

  private static final String PLUGIN = "ThatsABan";
  /** Reload the file at least this often, in case a change did not alter the file's size or timestamp. */
  private static final long MAX_AGE_MILLIS = 5_000L;

  private final LgaMarketPlugin plugin;
  private YamlConfiguration cache;
  private long cachedModified = -1L;
  private long cachedLength = -1L;
  private long cachedAt;

  SharedGuiSettings(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  /** True if sharing is enabled (gui.share-with-thatsaban) and ThatsABan is installed and running. */
  boolean active() {

    return plugin.getConfig().getBoolean("gui.share-with-thatsaban", true) && plugin.getServer().getPluginManager().isPluginEnabled(PLUGIN);
  }

  /** The player's choice in ThatsABan, or empty if they never chose there. */
  Optional<GuiVersion> guiVersion(final UUID playerId) {

    final YamlConfiguration data = data();
    if(data == null) {
      return Optional.empty();
    }
    final String value = data.getString(playerId + ".gui-version");
    if(value == null) {
      return Optional.empty();
    }
    try {
      return Optional.of(GuiVersion.valueOf(value.trim().toUpperCase(Locale.ROOT)));
    } catch(final IllegalArgumentException ex) {
      return Optional.empty();
    }
  }

  /** Opens ThatsABan's own settings screen for the player. Returns false if that command is not available. */
  boolean openSettings(final org.bukkit.entity.Player player) {

    if(!active() || plugin.getServer().getPluginCommand("thatsaban:playersettings") == null) {
      return false;
    }
    return player.performCommand("thatsaban:playersettings");
  }

  private YamlConfiguration data() {

    final Plugin other = plugin.getServer().getPluginManager().getPlugin(PLUGIN);
    if(other == null) {
      return null;
    }
    final File file = new File(other.getDataFolder(), "player-settings.yml");
    if(!file.isFile()) {
      cache = null;
      return null;
    }
    final long now = System.currentTimeMillis();
    if(cache == null || file.lastModified() != cachedModified || file.length() != cachedLength || now - cachedAt > MAX_AGE_MILLIS) {
      cache = YamlConfiguration.loadConfiguration(file);
      cachedModified = file.lastModified();
      cachedLength = file.length();
      cachedAt = now;
    }
    return cache;
  }
}
