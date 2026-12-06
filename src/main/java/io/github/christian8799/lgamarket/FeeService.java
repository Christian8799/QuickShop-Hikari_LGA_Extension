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
 * Charges publishing and sales fees through QuickShop's economy provider.
 * Fees are withdrawn from the shop owner and are not credited to another account (a money sink).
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

  private static final java.util.regex.Pattern LEGACY_CODES = java.util.regex.Pattern.compile("(?i)\u00a7x(?:\u00a7[0-9a-f]){6}|\u00a7[0-9a-fk-or]");

  /**
   * Removes legacy color codes (the section sign plus a code character) from text. Economy plugins such as ItemEconomy
   * format money like "&sect;b50 diamonds&sect;r", and MiniMessage refuses to parse strings that contain them.
   */
  public static String plain(final String text) {

    if(text == null) {
      return "";
    }
    return LEGACY_CODES.matcher(text).replaceAll("").replace("\u00a7", "");
  }

  /** Formats an amount using the economy provider's currency format, without legacy color codes. */
  public String format(final BigDecimal amount, final Shop shop) {

    final EconomyProvider provider = provider();
    if(provider == null) {
      return amount.toPlainString();
    }
    return plain(provider.format(amount, shop == null ? defaultWorld() : worldOf(shop), shop == null ? null : shop.getCurrency()));
  }

  private static String defaultWorld() {

    return org.bukkit.Bukkit.getWorlds().isEmpty() ? "world" : org.bukkit.Bukkit.getWorlds().get(0).getName();
  }

  /** Balance and withdrawal for plan purchases (works for offline players too). */
  public Result chargePlayer(final java.util.UUID id, final String name, final BigDecimal amount) {

    if(amount.signum() <= 0) {
      return Result.OK;
    }
    final EconomyProvider provider = provider();
    if(provider == null) {
      return Result.ECONOMY_UNAVAILABLE;
    }
    final QUser payer = com.ghostchu.quickshop.obj.QUserImpl.createFullFilled(id, name, true);
    final String world = defaultWorld();
    final String currency = plugin.settings().license().currency();
    try {
      if(provider.balance(payer, world, currency).compareTo(amount) < 0) {
        return Result.INSUFFICIENT;
      }
      return provider.withdraw(payer, world, currency, amount) ? Result.OK : Result.FAILED;
    } catch(final RuntimeException ex) {
      plugin.getLogger().log(Level.SEVERE, "Could not charge " + name + " for a plan purchase", ex);
      return Result.FAILED;
    }
  }

  /** Charges the one-time publishing fee to the shop owner. */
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
      plugin.getLogger().log(Level.SEVERE, "Could not collect publishing fee (Shop " + shop.getShopId() + ")", ex);
      return Result.FAILED;
    }
  }

  /** Deducts the percentage fee from a sale amount. Returns the deducted amount (0 = none). */
  public BigDecimal chargeSaleFee(final Shop shop, final BigDecimal saleAmount) {

    final Settings settings = plugin.settings();
    if(!settings.feeMode().hasPercentage()) {
      return BigDecimal.ZERO;
    }
    final QUser owner = shop.getOwner();
    if(!owner.isRealPlayer()) {
      return BigDecimal.ZERO;
    }
    final BigDecimal percentage = plugin.licenses().salePercentage(owner.getUniqueId());
    if(percentage.signum() == 0) {
      return BigDecimal.ZERO;
    }
    final BigDecimal fee = saleAmount.multiply(percentage).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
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
          plugin.getLogger().info("Marketplace fee " + fee.toPlainString() + " von " + owner.getDisplay() + " (Shop " + shop.getShopId() + ")");
        }
        return fee;
      }
      plugin.getLogger().warning("Marketplace fee " + fee.toPlainString() + " konnte bei " + owner.getDisplay() + " nicht abgezogen werden (Shop " + shop.getShopId() + ")");
    } catch(final RuntimeException ex) {
      plugin.getLogger().log(Level.SEVERE, "Marketplace fee fehlgeschlagen (Shop " + shop.getShopId() + ")", ex);
    }
    return BigDecimal.ZERO;
  }
}
