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
 * Unveränderliche, validierte Einstellungen aus der config.yml.
 */
public record Settings(FeeMode feeMode, BigDecimal oneTimeFee, BigDecimal percentage, int maxPublishedPerPlayer,
                       boolean hideOutOfStock, boolean teleportEnabled, boolean logFees, String guiTitle,
                       Map<String, String> messages) {

  public enum FeeMode {
    ONE_TIME, PERCENTAGE, BOTH;

    public boolean hasOneTime() {

      return this == ONE_TIME || this == BOTH;
    }

    public boolean hasPercentage() {

      return this == PERCENTAGE || this == BOTH;
    }
  }

  public static Settings load(final ConfigurationSection config) {

    final FeeMode mode;
    try {
      mode = FeeMode.valueOf(config.getString("publish.fee-mode", "ONE_TIME").trim().toUpperCase(Locale.ROOT));
    } catch(final IllegalArgumentException ex) {
      throw new IllegalArgumentException("publish.fee-mode muss ONE_TIME, PERCENTAGE oder BOTH sein", ex);
    }

    final BigDecimal oneTime = amount(config, "publish.one-time-fee", "500");
    final BigDecimal percentage = amount(config, "publish.sale-percentage", "5");
    if(percentage.compareTo(BigDecimal.valueOf(100)) > 0) {
      throw new IllegalArgumentException("publish.sale-percentage darf höchstens 100 sein");
    }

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
                        Map.copyOf(messages));
  }

  private static BigDecimal amount(final ConfigurationSection config, final String key, final String fallback) {

    final BigDecimal value;
    try {
      value = new BigDecimal(String.valueOf(config.get(key, fallback)));
    } catch(final NumberFormatException ex) {
      throw new IllegalArgumentException(key + " ist keine gültige Zahl", ex);
    }
    if(value.signum() < 0 || value.compareTo(new BigDecimal("1000000000000")) > 0) {
      throw new IllegalArgumentException(key + " liegt außerhalb des erlaubten Bereichs");
    }
    return value;
  }
}
