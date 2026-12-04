package io.github.christian8799.lgamarket;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Merkt sich, welche Shops (per QuickShop-Shop-ID) im Marktplatz veröffentlicht sind.
 * Alles, was nicht hier steht, ist ein privater Shop und taucht nirgends im Marktplatz auf.
 */
public final class MarketStorage {

  /** Ein veröffentlichter Shop. feeExempt = beim Veröffentlichen von Gebühren befreit (Bypass-Recht oder Admin). */
  public record Entry(long shopId, UUID publishedBy, long publishedAt, boolean feeExempt) {}

  private final LgaMarketPlugin plugin;
  private final File file;
  private final Map<Long, Entry> entries = new ConcurrentHashMap<>();
  private final Object fileLock = new Object();

  public MarketStorage(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
    this.file = new File(plugin.getDataFolder(), "published.yml");
  }

  public void load() {

    entries.clear();
    if(!file.exists()) {
      return;
    }
    final YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
    final ConfigurationSection shops = yaml.getConfigurationSection("shops");
    if(shops == null) {
      return;
    }
    for(final String key : shops.getKeys(false)) {
      try {
        final long id = Long.parseLong(key);
        final ConfigurationSection section = shops.getConfigurationSection(key);
        if(section == null) {
          continue;
        }
        final String by = section.getString("published-by");
        entries.put(id, new Entry(id, by == null ? null : UUID.fromString(by), section.getLong("published-at"),
                                  section.getBoolean("fee-exempt", false)));
      } catch(final IllegalArgumentException ex) {
        plugin.getLogger().warning("Ungültiger Eintrag in published.yml übersprungen: " + key);
      }
    }
  }

  public boolean isPublished(final long shopId) {

    return entries.containsKey(shopId);
  }

  public Entry get(final long shopId) {

    return entries.get(shopId);
  }

  public Collection<Entry> all() {

    return List.copyOf(entries.values());
  }

  public void publish(final Entry entry) {

    entries.put(entry.shopId(), entry);
    saveAsync();
  }

  public boolean unpublish(final long shopId) {

    final boolean removed = entries.remove(shopId) != null;
    if(removed) {
      saveAsync();
    }
    return removed;
  }

  private YamlConfiguration snapshot() {

    final YamlConfiguration yaml = new YamlConfiguration();
    for(final Entry entry : entries.values()) {
      final String base = "shops." + entry.shopId();
      yaml.set(base + ".published-by", entry.publishedBy() == null ? null : entry.publishedBy().toString());
      yaml.set(base + ".published-at", entry.publishedAt());
      yaml.set(base + ".fee-exempt", entry.feeExempt());
    }
    return yaml;
  }

  private void saveAsync() {

    final YamlConfiguration yaml = snapshot();
    Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> write(yaml));
  }

  /** Synchron speichern, z. B. beim Abschalten des Plugins. */
  public void saveNow() {

    write(snapshot());
  }

  private void write(final YamlConfiguration yaml) {

    synchronized(fileLock) {
      try {
        plugin.getDataFolder().mkdirs();
        yaml.save(file);
      } catch(final IOException ex) {
        plugin.getLogger().log(Level.SEVERE, "published.yml konnte nicht gespeichert werden", ex);
      }
    }
  }
}
