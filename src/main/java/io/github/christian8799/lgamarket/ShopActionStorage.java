package io.github.christian8799.lgamarket;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/** Persists the shop actions in shop-actions.yml, keyed by QuickShop shop id. Main thread only; saved asynchronously. */
final class ShopActionStorage {

  private final LgaMarketPlugin plugin;
  private final File file;
  private final Map<Long, ShopActionConfig> configs = new HashMap<>();
  private final Object fileLock = new Object();

  ShopActionStorage(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
    this.file = new File(plugin.getDataFolder(), "shop-actions.yml");
  }

  void load() {

    configs.clear();
    if(!file.exists()) {
      return;
    }
    final ConfigurationSection shops = YamlConfiguration.loadConfiguration(file).getConfigurationSection("shops");
    if(shops == null) {
      return;
    }
    for(final String key : shops.getKeys(false)) {
      final ConfigurationSection s = shops.getConfigurationSection(key);
      if(s == null) {
        continue;
      }
      try {
        final ShopActionConfig config = new ShopActionConfig();
        config.setChance(s.getDouble("chance", 100.0));
        config.setCooldownSeconds(s.getInt("cooldown", 0));
        for(final Map<?, ?> raw : s.getMapList("actions")) {
          final ShopAction.Type type = ShopAction.Type.valueOf(String.valueOf(raw.get("type")).toUpperCase(Locale.ROOT));
          config.actions().add(ShopAction.raw(type, text(raw.get("world")), number(raw.get("x")), number(raw.get("y")), number(raw.get("z")),
                                              Math.max(1, number(raw.get("seconds"))), text(raw.get("text"))));
        }
        configs.put(Long.parseLong(key), config);
      } catch(final IllegalArgumentException ex) {
        plugin.getLogger().warning("Skipping invalid entry in shop-actions.yml: " + key);
      }
    }
  }

  private static String text(final Object value) {

    return value == null ? "" : String.valueOf(value);
  }

  private static int number(final Object value) {

    return value instanceof Number number ? number.intValue() : 0;
  }

  ShopActionConfig get(final long shopId) {

    return configs.get(shopId);
  }

  ShopActionConfig getOrCreate(final long shopId) {

    return configs.computeIfAbsent(shopId, id -> new ShopActionConfig());
  }

  void remove(final long shopId) {

    if(configs.remove(shopId) != null) {
      saveAsync();
    }
  }

  void saveAsync() {

    final String snapshot = snapshot().saveToString();
    Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> write(snapshot));
  }

  void saveNow() {

    write(snapshot().saveToString());
  }

  private YamlConfiguration snapshot() {

    final YamlConfiguration yaml = new YamlConfiguration();
    for(final Map.Entry<Long, ShopActionConfig> entry : configs.entrySet()) {
      final ShopActionConfig config = entry.getValue();
      if(config.actions().isEmpty()) {
        continue;
      }
      final String base = "shops." + entry.getKey();
      yaml.set(base + ".chance", config.chance());
      yaml.set(base + ".cooldown", config.cooldownSeconds());
      final List<Map<String, Object>> actions = new java.util.ArrayList<>();
      for(final ShopAction action : config.actions()) {
        final Map<String, Object> map = new java.util.LinkedHashMap<>();
        map.put("type", action.type().name());
        if(action.type().needsBlock()) {
          map.put("world", action.worldName());
          map.put("x", action.x());
          map.put("y", action.y());
          map.put("z", action.z());
        }
        if(action.type().timed()) {
          map.put("seconds", action.seconds());
        }
        if(!action.text().isEmpty()) {
          map.put("text", action.text());
        }
        actions.add(map);
      }
      yaml.set(base + ".actions", actions);
    }
    return yaml;
  }

  private void write(final String content) {

    synchronized(fileLock) {
      try {
        plugin.getDataFolder().mkdirs();
        Files.writeString(file.toPath(), content, StandardCharsets.UTF_8);
      } catch(final IOException ex) {
        plugin.getLogger().log(Level.SEVERE, "shop-actions.yml could not be saved", ex);
      }
    }
  }
}
