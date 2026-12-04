package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.event.Phase;
import com.ghostchu.quickshop.api.event.economy.ShopSuccessPurchaseEvent;
import com.ghostchu.quickshop.api.event.management.ShopDeleteEvent;
import com.ghostchu.quickshop.api.shop.Shop;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.math.BigDecimal;

/**
 * Reagiert auf QuickShop-Ereignisse: Prozent-Gebühr bei Verkäufen veröffentlichter Shops
 * und Aufräumen, wenn ein Shop endgültig gelöscht wird.
 */
@SuppressWarnings("rawtypes")
public final class ShopListener implements Listener {

  private final LgaMarketPlugin plugin;

  public ShopListener(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void onSale(final ShopSuccessPurchaseEvent event) {

    final Shop shop = event.getShop();
    final MarketStorage.Entry entry = plugin.storage().get(shop.getShopId());
    if(entry == null || entry.feeExempt()) {
      return;
    }
    // Nur Verkäufe des Shops (Spieler kauft Ware) – bei Ankauf-Shops zahlt der Besitzer aus, dort fällt keine Gebühr an.
    if(shop.shopType().isBuying()) {
      return;
    }
    plugin.fees().chargeSaleFee(shop, BigDecimal.valueOf(event.getBalance()));
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onShopDelete(final ShopDeleteEvent event) {

    // memory() = nur aus dem Speicher entladen, der Shop existiert weiter
    if(!event.isPhase(Phase.POST) || event.memory()) {
      return;
    }
    event.shop().ifPresent(shop -> plugin.storage().unpublish(shop.getShopId()));
  }
}
