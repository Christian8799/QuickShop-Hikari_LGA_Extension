package io.github.christian8799.lgamarket;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Persists malls in malls.yml. Every shop belongs to at most one mall; shops that are in no mall are
 * single shops. A mall that loses its last shop is dissolved automatically. All methods are thread-safe.
 */
public final class MallStorage {

  private final LgaMarketPlugin plugin;
  private final File file;
  private final Map<String, Mall> malls = new LinkedHashMap<>();
  private final Map<Long, String> shopIndex = new HashMap<>();
  private final Object fileLock = new Object();
  private long saveSequence;
  private long writtenSequence;

  public MallStorage(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
    this.file = new File(plugin.getDataFolder(), "malls.yml");
  }

  public synchronized void load() {

    malls.clear();
    shopIndex.clear();
    if(!file.exists()) {
      return;
    }
    final YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
    final ConfigurationSection section = yaml.getConfigurationSection("malls");
    if(section == null) {
      return;
    }
    for(final String key : section.getKeys(false)) {
      final ConfigurationSection entry = section.getConfigurationSection(key);
      if(entry == null) {
        continue;
      }
      try {
        final String name = entry.getString("name", key);
        final UUID owner = UUID.fromString(entry.getString("owner", ""));
        final Set<Long> shops = new LinkedHashSet<>();
        for(final long shopId : entry.getLongList("shops")) {
          if(shopIndex.containsKey(shopId)) {
            plugin.getLogger().warning("Shop " + shopId + " is listed in more than one mall in malls.yml, ignoring it in '" + name + "'");
            continue;
          }
          shops.add(shopId);
        }
        final Mall mall = new Mall(name, owner, entry.getLong("created-at"), shops);
        if(shops.isEmpty() || malls.containsKey(mall.key())) {
          plugin.getLogger().warning("Skipping empty or duplicate mall in malls.yml: " + key);
          continue;
        }
        malls.put(mall.key(), mall);
        for(final long shopId : shops) {
          shopIndex.put(shopId, mall.key());
        }
      } catch(final IllegalArgumentException ex) {
        plugin.getLogger().warning("Skipping invalid mall in malls.yml: " + key);
      }
    }
  }

  public synchronized Mall get(final String name) {

    return malls.get(Mall.key(name));
  }

  /** Returns the mall the shop belongs to, or null if it is a single shop. */
  public synchronized Mall mallOf(final long shopId) {

    final String key = shopIndex.get(shopId);
    return key == null ? null : malls.get(key);
  }

  public synchronized List<Mall> all() {

    return List.copyOf(malls.values());
  }

  public synchronized List<Mall> ownedBy(final UUID owner) {

    final List<Mall> result = new ArrayList<>();
    for(final Mall mall : malls.values()) {
      if(mall.owner().equals(owner)) {
        result.add(mall);
      }
    }
    return result;
  }

  /** Registers a new mall. Fails if the name is taken, the mall is empty, or one of its shops is already in a mall. */
  public synchronized boolean create(final Mall mall) {

    if(mall.shopIds().isEmpty() || malls.containsKey(mall.key())) {
      return false;
    }
    for(final long shopId : mall.shopIds()) {
      if(shopIndex.containsKey(shopId)) {
        return false;
      }
    }
    malls.put(mall.key(), mall);
    for(final long shopId : mall.shopIds()) {
      shopIndex.put(shopId, mall.key());
    }
    saveAsync();
    return true;
  }

  /** Adds a shop to a mall. Fails if the mall does not exist or the shop is already in a mall. */
  public synchronized boolean addShop(final String name, final long shopId) {

    final Mall mall = malls.get(Mall.key(name));
    if(mall == null || shopIndex.containsKey(shopId)) {
      return false;
    }
    malls.put(mall.key(), mall.with(shopId));
    shopIndex.put(shopId, mall.key());
    saveAsync();
    return true;
  }

  /**
   * Removes a shop from its mall. A mall left without shops is dissolved.
   *
   * @return the mall as it was before the removal, or null if the shop was in no mall
   */
  public synchronized Mall removeShop(final long shopId) {

    final String key = shopIndex.remove(shopId);
    if(key == null) {
      return null;
    }
    final Mall before = malls.get(key);
    final Mall after = before.without(shopId);
    if(after.shopIds().isEmpty()) {
      malls.remove(key);
    } else {
      malls.put(key, after);
    }
    saveAsync();
    return before;
  }

  /** Dissolves a mall. Its shops stay and become single shops. */
  public synchronized boolean delete(final String name) {

    final Mall mall = malls.remove(Mall.key(name));
    if(mall == null) {
      return false;
    }
    for(final long shopId : mall.shopIds()) {
      shopIndex.remove(shopId);
    }
    saveAsync();
    return true;
  }

  /** Must be called with the lock held. */
  private YamlConfiguration snapshot() {

    final YamlConfiguration yaml = new YamlConfiguration();
    for(final Mall mall : malls.values()) {
      final String base = "malls." + mall.key();
      yaml.set(base + ".name", mall.name());
      yaml.set(base + ".owner", mall.owner().toString());
      yaml.set(base + ".created-at", mall.createdAt());
      yaml.set(base + ".shops", new ArrayList<>(mall.shopIds()));
    }
    return yaml;
  }

  /** Must be called with the lock held. */
  private void saveAsync() {

    final YamlConfiguration yaml = snapshot();
    final long sequence = ++saveSequence;
    if(!plugin.isEnabled()) {
      write(yaml, sequence);
      return;
    }
    Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> write(yaml, sequence));
  }

  /** Saves synchronously, for example when the plugin is disabled. */
  public synchronized void saveNow() {

    write(snapshot(), ++saveSequence);
  }

  /** Older snapshots never overwrite newer ones, even if async tasks run out of order. */
  private void write(final YamlConfiguration yaml, final long sequence) {

    synchronized(fileLock) {
      if(sequence < writtenSequence) {
        return;
      }
      writtenSequence = sequence;
      try {
        plugin.getDataFolder().mkdirs();
        yaml.save(file);
      } catch(final IOException ex) {
        plugin.getLogger().log(Level.SEVERE, "Could not save malls.yml", ex);
      }
    }
  }
}
