package io.github.christian8799.lgamarket;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Per-player preferences (player-settings.yml), independent from the server-wide config.
 * Main thread only; the file is written asynchronously from a snapshot.
 */
final class PlayerSettingsStore {

  private final LgaMarketPlugin plugin;
  private final File file;
  private final YamlConfiguration data;
  private final Object fileLock = new Object();

  PlayerSettingsStore(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
    this.file = new File(plugin.getDataFolder(), "player-settings.yml");
    this.data = YamlConfiguration.loadConfiguration(file);
  }

  /** The player's choice, or gui.default-version from config.yml if they never chose. */
  GuiVersion guiVersion(final UUID playerId) {

    final String stored = data.getString(playerId + ".gui-version");
    return parse(stored != null ? stored : plugin.getConfig().getString("gui.default-version", "V2"));
  }

  boolean hasChosen(final UUID playerId) {

    return data.getString(playerId + ".gui-version") != null;
  }

  void setGuiVersion(final UUID playerId, final GuiVersion version) {

    data.set(playerId + ".gui-version", version.name());
    final String snapshot = data.saveToString();
    Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> write(snapshot));
  }

  void saveNow() {

    write(data.saveToString());
  }

  private static GuiVersion parse(final String value) {

    try {
      return GuiVersion.valueOf(value.trim().toUpperCase(Locale.ROOT));
    } catch(final IllegalArgumentException ex) {
      return GuiVersion.V1;
    }
  }

  private void write(final String content) {

    synchronized(fileLock) {
      try {
        plugin.getDataFolder().mkdirs();
        Files.writeString(file.toPath(), content, StandardCharsets.UTF_8);
      } catch(final IOException ex) {
        plugin.getLogger().log(Level.SEVERE, "player-settings.yml could not be saved", ex);
      }
    }
  }
}
