package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.event.Phase;
import com.ghostchu.quickshop.api.event.economy.ShopSuccessPurchaseEvent;
import com.ghostchu.quickshop.api.event.management.ShopDeleteEvent;
import com.ghostchu.quickshop.api.shop.Shop;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

/** Fires shop actions after purchases, completes target selection by right-click, and cleans up deleted shops. */
@SuppressWarnings("rawtypes")
final class ShopActionListener implements Listener {

  private final LgaMarketPlugin plugin;
  private final ShopActionService service;

  ShopActionListener(final LgaMarketPlugin plugin, final ShopActionService service) {

    this.plugin = plugin;
    this.service = service;
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void onPurchase(final ShopSuccessPurchaseEvent event) {

    final Player buyer = event.getPurchaser().getBukkitPlayer().orElse(null);
    if(buyer == null) {
      return;
    }
    final Shop shop = event.getShop();
    if(Bukkit.isPrimaryThread()) {
      service.trigger(buyer, shop);
    } else {
      Bukkit.getScheduler().runTask(plugin, () -> service.trigger(buyer, shop));
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onShopDelete(final ShopDeleteEvent event) {

    if(!event.isPhase(Phase.POST) || event.memory()) {
      return;
    }
    event.shop().ifPresent(shop -> service.storage().remove(shop.getShopId()));
  }

  /** The right-click that picks the target block after "/shop action add ...". The click does not open or use the block. */
  @EventHandler(priority = EventPriority.HIGH)
  public void onInteract(final PlayerInteractEvent event) {

    if(event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
      return;
    }
    final ShopActionService.Selection selection = service.selection(event.getPlayer());
    if(selection == null) {
      return;
    }
    event.setCancelled(true);
    event.setUseInteractedBlock(Event.Result.DENY);
    event.setUseItemInHand(Event.Result.DENY);
    final Block block = event.getClickedBlock();
    final Player player = event.getPlayer();
    service.cancelSelection(player.getUniqueId());
    if(block == null) {
      return;
    }
    final ShopActionService.Result result = service.addBlockTarget(player, selection.shopId(), selection.type(), selection.seconds(), block);
    service.report(player, result, selection.type());
    if(result == ShopActionService.Result.OK) {
      plugin.ui().openActions(player, selection.shopId());
    }
  }

  @EventHandler
  public void onQuit(final PlayerQuitEvent event) {

    service.cancelSelection(event.getPlayer().getUniqueId());
  }
}
