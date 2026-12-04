package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.QuickShopAPI;
import com.ghostchu.quickshop.api.economy.EconomyProvider;
import com.ghostchu.quickshop.api.obj.QUser;
import com.ghostchu.quickshop.api.shop.Shop;
import org.bukkit.Location;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.logging.Level;

/**
 * Bucht Veröffentlichungs- und Verkaufsgebühren über den Economy-Provider von QuickShop.
 * Die Gebühren werden dem Besitzer abgezogen und nicht gutgeschrieben (Geldsenke).
 */
@SuppressWarnings("rawtypes")
public final class FeeService {

  public enum Result { OK, INSUFFICIENT, ECONOMY_UNAVAILABLE, FAILED }

  private final LgaMarketPlugin plugin;

  public FeeService(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  private EconomyProvider provider() {

    final EconomyProvider provider = QuickShopAPI.getInstance().getEconomyManager().provider();
    return (provider == null || !provider.valid()) ? null : provider;
  }

  private static String worldOf(final Shop shop) {

    final Location location = shop.bukkitLocation();
    return location.getWorld() == null ? "world" : location.getWorld().getName();
  }

  /** Formatiert einen Betrag mit dem Währungsformat des Wirtschaftssystems. */
  public String format(final BigDecimal amount, final Shop shop) {

    final EconomyProvider provider = provider();
    if(provider == null) {
      return amount.toPlainString();
    }
    return provider.format(amount, shop == null ? defaultWorld() : worldOf(shop), shop == null ? null : shop.getCurrency());
  }

  private static String defaultWorld() {

    return org.bukkit.Bukkit.getWorlds().isEmpty() ? "world" : org.bukkit.Bukkit.getWorlds().get(0).getName();
  }

  /** Zieht die einmalige Veröffentlichungsgebühr vom Shop-Besitzer ein. */
  public Result chargePublishFee(final Shop shop) {

    final BigDecimal fee = plugin.settings().oneTimeFee();
    if(fee.signum() == 0) {
      return Result.OK;
    }
    final EconomyProvider provider = provider();
    if(provider == null) {
      return Result.ECONOMY_UNAVAILABLE;
    }
    final QUser payer = shop.getOwner();
    final String world = worldOf(shop);
    final String currency = shop.getCurrency();
    try {
      if(provider.balance(payer, world, currency).compareTo(fee) < 0) {
        return Result.INSUFFICIENT;
      }
      return provider.withdraw(payer, world, currency, fee) ? Result.OK : Result.FAILED;
    } catch(final RuntimeException ex) {
      plugin.getLogger().log(Level.SEVERE, "Veröffentlichungsgebühr konnte nicht eingezogen werden (Shop " + shop.getShopId() + ")", ex);
      return Result.FAILED;
    }
  }

  /** Zieht die prozentuale Gebühr von einem Verkaufserlös ab. Gibt den abgezogenen Betrag zurück (0 = nichts). */
  public BigDecimal chargeSaleFee(final Shop shop, final BigDecimal saleAmount) {

    final Settings settings = plugin.settings();
    if(!settings.feeMode().hasPercentage() || settings.percentage().signum() == 0) {
      return BigDecimal.ZERO;
    }
    final QUser owner = shop.getOwner();
    if(!owner.isRealPlayer()) {
      return BigDecimal.ZERO;
    }
    final BigDecimal fee = saleAmount.multiply(settings.percentage()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    if(fee.signum() <= 0) {
      return BigDecimal.ZERO;
    }
    final EconomyProvider provider = provider();
    if(provider == null) {
      return BigDecimal.ZERO;
    }
    try {
      if(provider.withdraw(owner, worldOf(shop), shop.getCurrency(), fee)) {
        if(settings.logFees()) {
          plugin.getLogger().info("Marktgebühr " + fee.toPlainString() + " von " + owner.getDisplay() + " (Shop " + shop.getShopId() + ")");
        }
        return fee;
      }
      plugin.getLogger().warning("Marktgebühr " + fee.toPlainString() + " konnte bei " + owner.getDisplay() + " nicht abgezogen werden (Shop " + shop.getShopId() + ")");
    } catch(final RuntimeException ex) {
      plugin.getLogger().log(Level.SEVERE, "Marktgebühr fehlgeschlagen (Shop " + shop.getShopId() + ")", ex);
    }
    return BigDecimal.ZERO;
  }
}
