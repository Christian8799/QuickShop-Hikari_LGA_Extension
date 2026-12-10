package io.github.christian8799.lgamarket;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Persists all license accounts in licenses.yml. Main thread only; the file is written asynchronously from a snapshot.
 */
public final class LicenseStorage {

  private final LgaMarketPlugin plugin;
  private final File file;
  private final Map<UUID, LicenseAccount> accounts = new HashMap<>();
  private final Object fileLock = new Object();

  public LicenseStorage(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
    this.file = new File(plugin.getDataFolder(), "licenses.yml");
  }

  public void load() {

    accounts.clear();
    if(!file.exists()) {
      return;
    }
    final YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
    final ConfigurationSection players = yaml.getConfigurationSection("players");
    if(players == null) {
      return;
    }
    for(final String key : players.getKeys(false)) {
      try {
        final UUID id = UUID.fromString(key);
        final ConfigurationSection s = players.getConfigurationSection(key);
        if(s == null) {
          continue;
        }
        final LicenseAccount account = new LicenseAccount(id, s.getString("name"));
        for(final Map<?, ?> raw : s.getMapList("licenses")) {
          final Object plan = raw.get("plan");
          if(plan != null) {
            account.licenses().add(new LicenseAccount.Holding(String.valueOf(plan), asLong(raw.get("purchased-at")), asLong(raw.get("expires-at"))));
          }
        }
        final ConfigurationSection sub = s.getConfigurationSection("subscription");
        if(sub != null && sub.getString("plan") != null) {
          account.setSubscription(sub.getString("plan"), sub.getLong("started-at"), sub.getLong("expires-at"), sub.getBoolean("auto-renew", false));
        }
        account.setGraceUntil(s.getLong("grace-until", 0));
        account.setClaimsGranted(s.getBoolean("claims-granted", false));
        account.setClaimGraceUntil(s.getLong("claim-grace-until", 0));
        account.notices().addAll(s.getStringList("notices"));
        accounts.put(id, account);
      } catch(final IllegalArgumentException ex) {
        plugin.getLogger().warning("Skipping invalid entry in licenses.yml: " + key);
      }
    }
  }

  private static long asLong(final Object value) {

    return value instanceof Number number ? number.longValue() : 0L;
  }

  /** The account, or null if the player never bought anything. */
  public LicenseAccount get(final UUID id) {

    return accounts.get(id);
  }

  public LicenseAccount getOrCreate(final UUID id, final String name) {

    final LicenseAccount existing = accounts.get(id);
    if(existing != null) {
      existing.setName(name);
      return existing;
    }
    final LicenseAccount created = new LicenseAccount(id, name);
    accounts.put(id, created);
    return created;
  }

  public List<LicenseAccount> all() {

    return new ArrayList<>(accounts.values());
  }

  private YamlConfiguration snapshot() {

    final YamlConfiguration yaml = new YamlConfiguration();
    for(final LicenseAccount account : accounts.values()) {
      if(account.isEmpty()) {
        continue;
      }
      final String base = "players." + account.id();
      yaml.set(base + ".name", account.name());
      final List<Map<String, Object>> licenses = new ArrayList<>();
      for(final LicenseAccount.Holding holding : account.licenses()) {
        final Map<String, Object> entry = new HashMap<>();
        entry.put("plan", holding.planId());
        entry.put("purchased-at", holding.purchasedAt());
        entry.put("expires-at", holding.expiresAt());
        licenses.add(entry);
      }
      yaml.set(base + ".licenses", licenses);
      if(account.hasSubscription()) {
        yaml.set(base + ".subscription.plan", account.subscriptionPlan());
        yaml.set(base + ".subscription.started-at", account.subscriptionStarted());
        yaml.set(base + ".subscription.expires-at", account.subscriptionExpires());
        yaml.set(base + ".subscription.auto-renew", account.autoRenew());
      }
      yaml.set(base + ".grace-until", account.graceUntil());
      yaml.set(base + ".claims-granted", account.claimsGranted());
      yaml.set(base + ".claim-grace-until", account.claimGraceUntil());
      yaml.set(base + ".notices", new ArrayList<>(account.notices()));
    }
    return yaml;
  }

  public void saveAsync() {

    final YamlConfiguration yaml = snapshot();
    Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> write(yaml));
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
        plugin.getLogger().log(Level.SEVERE, "licenses.yml could not be saved", ex);
      }
    }
  }
}
