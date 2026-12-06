package io.github.christian8799.lgamarket;

import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.ConfigurationSection;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Immutable, validated settings loaded from config.yml.
 */
public record Settings(FeeMode feeMode, BigDecimal oneTimeFee, BigDecimal percentage, int maxPublishedPerPlayer,
                       boolean hideOutOfStock, boolean teleportEnabled, boolean logFees, String guiTitle,
                       MallSettings mall, LicenseSettings license, Map<String, String> messages) {

  public enum FeeMode {
    ONE_TIME, PERCENTAGE, BOTH;

    public boolean hasOneTime() {

      return this == ONE_TIME || this == BOTH;
    }

    public boolean hasPercentage() {

      return this == PERCENTAGE || this == BOTH;
    }
  }

  /** Mall rules. maxShops and maxMallsPerPlayer: 0 = unlimited. */
  public record MallSettings(boolean enabled, double maxDistance, int maxShops, int maxMallsPerPlayer) {}

  /**
   * License and subscription settings. Durations are in milliseconds (0 = none).
   * loreLicense / loreSubscription are MiniMessage templates for plan items in the menus.
   */
  public record LicenseSettings(boolean enabled, int basePublishSlots, long graceMillis, long expiryWarningMillis,
                                boolean autoRenewDefault, boolean prorateUpgrades, boolean mallsRequireSubscription,
                                boolean renewOnlyWhenOnline, long renewWaitMillis, String currency,
                                String guiTitle,
                                String editorTitle, java.util.List<String> loreLicense, java.util.List<String> loreSubscription) {}

  public static Settings load(final ConfigurationSection config) {

    final FeeMode mode;
    try {
      mode = FeeMode.valueOf(config.getString("publish.fee-mode", "ONE_TIME").trim().toUpperCase(Locale.ROOT));
    } catch(final IllegalArgumentException ex) {
      throw new IllegalArgumentException("publish.fee-mode must be ONE_TIME, PERCENTAGE, or BOTH", ex);
    }

    final BigDecimal oneTime = amount(config, "publish.one-time-fee", "500");
    final BigDecimal percentage = amount(config, "publish.sale-percentage", "5");
    if(percentage.compareTo(BigDecimal.valueOf(100)) > 0) {
      throw new IllegalArgumentException("publish.sale-percentage must not exceed 100");
    }

    final double maxDistance = config.getDouble("mall.max-distance", 50.0);
    if(!(maxDistance > 0) || maxDistance > 100_000) {
      throw new IllegalArgumentException("mall.max-distance must be greater than 0 and at most 100000");
    }
    final MallSettings mall = new MallSettings(config.getBoolean("mall.enabled", true), maxDistance,
                                               Math.max(0, config.getInt("mall.max-shops", 10)),
                                               Math.max(0, config.getInt("mall.max-per-player", 1)));

    final LicenseSettings license = new LicenseSettings(config.getBoolean("license.enabled", false),
                                                        Math.max(0, config.getInt("license.base-publish-slots", 0)),
                                                        duration(config, "license.grace-period", "3d"),
                                                        duration(config, "license.expiry-warning", "3d"),
                                                        config.getBoolean("license.auto-renew-default", true),
                                                        config.getBoolean("license.prorate-upgrades", true),
                                                        config.getBoolean("license.malls-require-subscription", false),
                                                        config.getBoolean("license.renew-only-when-online", true),
                                                        duration(config, "license.renew-wait", "7d"),
                                                        blankToNull(config.getString("license.currency", "")),
                                                        config.getString("license.gui-title", "<dark_green>Licenses <gray>(<page>/<pages>)"),
                                                        config.getString("license.editor-title", "<dark_red>Plan editor"),
                                                        java.util.List.copyOf(config.getStringList("license.lore.license")),
                                                        java.util.List.copyOf(config.getStringList("license.lore.subscription")));
    final Set<String> keys = new LinkedHashSet<>();
    final ConfigurationSection actual = config.getConfigurationSection("messages");
    if(actual != null) {
      keys.addAll(actual.getKeys(false));
    }
    final Configuration root = config.getRoot();
    final Configuration defaults = root == null ? null : root.getDefaults();
    if(defaults != null) {
      final ConfigurationSection fallback = defaults.getConfigurationSection("messages");
      if(fallback != null) {
        keys.addAll(fallback.getKeys(false));
      }
    }

    final Map<String, String> messages = new HashMap<>();
    for(final String key : keys) {
      final String value = config.getString("messages." + key);
      messages.put(key, value == null ? key : value);
    }

    return new Settings(mode, oneTime, percentage, Math.max(0, config.getInt("publish.max-per-player", 5)),
                        config.getBoolean("market.hide-out-of-stock", false),
                        config.getBoolean("market.teleport-enabled", true),
                        config.getBoolean("log-fees", false),
                        config.getString("gui-title", "<dark_green>Marktplatz <gray>(<page>/<pages>)"),
                        mall, license, Map.copyOf(messages));
  }

  private static long duration(final ConfigurationSection config, final String key, final String fallback) {

    try {
      return Durations.parse(config.getString(key, fallback));
    } catch(final IllegalArgumentException ex) {
      throw new IllegalArgumentException(key + ": " + ex.getMessage(), ex);
    }
  }

  private static String blankToNull(final String value) {

    return value == null || value.isBlank() ? null : value.trim();
  }

  private static BigDecimal amount(final ConfigurationSection config, final String key, final String fallback) {

    final BigDecimal value;
    try {
      value = new BigDecimal(String.valueOf(config.get(key, fallback)));
    } catch(final NumberFormatException ex) {
      throw new IllegalArgumentException(key + " is not a valid number", ex);
    }
    if(value.signum() < 0 || value.compareTo(new BigDecimal("1000000000000")) > 0) {
      throw new IllegalArgumentException(key + " is outside the allowed range");
    }
    return value;
  }
}
