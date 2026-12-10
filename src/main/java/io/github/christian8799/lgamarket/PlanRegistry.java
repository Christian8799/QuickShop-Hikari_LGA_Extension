package io.github.christian8799.lgamarket;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/**
 * All plans from plans.yml. Edited by hand (then /shop reload) or in game via the plan editor.
 * Main thread only; the file is written asynchronously from a snapshot.
 */
public final class PlanRegistry {

  private final LgaMarketPlugin plugin;
  private final File file;
  private final Map<String, Plan> plans = new LinkedHashMap<>();
  private final Object fileLock = new Object();

  public PlanRegistry(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
    this.file = new File(plugin.getDataFolder(), "plans.yml");
  }

  public void load() {

    plans.clear();
    if(!file.exists()) {
      plugin.saveResource("plans.yml", false);
    }
    final YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
    final ConfigurationSection section = yaml.getConfigurationSection("plans");
    if(section == null) {
      return;
    }
    for(final String id : section.getKeys(false)) {
      final ConfigurationSection entry = section.getConfigurationSection(id);
      if(entry == null) {
        continue;
      }
      try {
        plans.put(id, read(id, entry));
      } catch(final RuntimeException ex) {
        plugin.getLogger().warning("Skipping invalid plan '" + id + "' in plans.yml: " + ex.getMessage());
      }
    }
  }

  private static Plan read(final String id, final ConfigurationSection s) {

    if(!Plan.ID.matcher(id).matches()) {
      throw new IllegalArgumentException("plan ids must be 2-32 characters: a-z, 0-9, _ and -");
    }
    final Plan.Kind kind = Plan.Kind.valueOf(s.getString("kind", "LICENSE").trim().toUpperCase(Locale.ROOT));
    final Plan plan = new Plan(id, kind);
    plan.setName(s.getString("name"));
    if(s.isList("description")) {
      plan.setDescription(s.getStringList("description"));
    } else if(s.isString("description")) {
      plan.setDescription(List.of(s.getString("description", "")));
    }
    final String icon = s.getString("icon", "PAPER");
    plan.setIcon(Material.matchMaterial(icon));
    plan.setEnabled(s.getBoolean("enabled", true));
    try {
      plan.setPrice(new BigDecimal(String.valueOf(s.get("price", 0))));
    } catch(final NumberFormatException ex) {
      throw new IllegalArgumentException("price is not a number");
    }
    plan.setDurationMillis(Durations.parse(String.valueOf(s.get("duration", kind == Plan.Kind.LICENSE ? "permanent" : "30d"))));
    plan.setPublishSlots(s.getInt("publish-slots", 1));
    plan.setMalls(s.getInt("malls", 0));
    plan.setWarps(s.getInt("warps", 0));
    plan.setClaims(s.getInt("claims", 0));
    plan.setShopsPerMall(s.getInt("shops-per-mall", 0));
    plan.setMallDistance(s.getDouble("mall-distance", 0));
    if(s.contains("sale-percentage") && s.get("sale-percentage") != null) {
      try {
        plan.setSalePercentage(new BigDecimal(String.valueOf(s.get("sale-percentage"))));
      } catch(final NumberFormatException ex) {
        throw new IllegalArgumentException("sale-percentage is not a number");
      }
    }
    plan.setMaxPerPlayer(s.getInt("max-per-player", 0));
    plan.setPriority(s.getInt("priority", 0));
    plan.setPermission(s.getString("permission", ""));
    return plan;
  }

  public Plan get(final String id) {

    return id == null ? null : plans.get(id);
  }

  /** All plans sorted by priority, then kind, then id. */
  public List<Plan> all() {

    final List<Plan> result = new ArrayList<>(plans.values());
    result.sort(Comparator.comparingInt(Plan::priority).thenComparing(Plan::kind).thenComparing(Plan::id));
    return result;
  }

  public void put(final Plan plan) {

    plans.put(plan.id(), plan);
    saveAsync();
  }

  public boolean remove(final String id) {

    final boolean removed = plans.remove(id) != null;
    if(removed) {
      saveAsync();
    }
    return removed;
  }

  /** Persists edits made on a plan object returned by get(). */
  public void changed() {

    saveAsync();
  }

  private YamlConfiguration snapshot() {

    final YamlConfiguration yaml = new YamlConfiguration();
    yaml.options().header("LGAMarket plans. Edit by hand and run /shop reload, or use the in-game editor (/shop license admin).");
    for(final Plan plan : plans.values()) {
      final String base = "plans." + plan.id();
      yaml.set(base + ".kind", plan.kind().name());
      yaml.set(base + ".name", plan.name());
      yaml.set(base + ".description", plan.description());
      yaml.set(base + ".icon", plan.icon().name());
      yaml.set(base + ".enabled", plan.enabled());
      yaml.set(base + ".price", plan.price().stripTrailingZeros().toPlainString());
      yaml.set(base + ".duration", plan.durationMillis() == 0 ? "permanent" : Durations.format(plan.durationMillis()).replace(" ", ""));
      yaml.set(base + ".publish-slots", plan.publishSlots());
      if(plan.kind() == Plan.Kind.SUBSCRIPTION) {
        yaml.set(base + ".malls", plan.malls());
        yaml.set(base + ".warps", plan.warps());
        yaml.set(base + ".claims", plan.claims());
        yaml.set(base + ".shops-per-mall", plan.shopsPerMall());
        yaml.set(base + ".mall-distance", plan.mallDistance());
        if(plan.salePercentage() != null) {
          yaml.set(base + ".sale-percentage", plan.salePercentage().toPlainString());
        }
      } else {
        yaml.set(base + ".max-per-player", plan.maxPerPlayer());
      }
      yaml.set(base + ".priority", plan.priority());
      yaml.set(base + ".permission", plan.permission());
    }
    return yaml;
  }

  private void saveAsync() {

    final YamlConfiguration yaml = snapshot();
    Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> write(yaml));
    if(plugin.permissions() != null) {
      plugin.permissions().refreshAll(); // plan values changed: online holders get their new warp and claim limits
    }
  }

  public void saveNow() {

    write(snapshot());
  }

  private void write(final YamlConfiguration yaml) {

    synchronized(fileLock) {
      try {
        plugin.getDataFolder().mkdirs();
        yaml.save(file);
      } catch(final IOException ex) {
        plugin.getLogger().log(Level.SEVERE, "plans.yml could not be saved", ex);
      }
    }
  }
}
