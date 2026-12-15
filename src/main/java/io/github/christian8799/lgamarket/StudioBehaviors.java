package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.QuickShopAPI;
import com.ghostchu.quickshop.api.shop.Shop;
import com.ghostchu.quickshop.api.shop.interaction.InteractionBehavior;
import com.ghostchu.quickshop.api.shop.interaction.InteractionClick;
import com.ghostchu.quickshop.api.shop.interaction.InteractionType;
import com.ghostchu.quickshop.api.shop.permission.BuiltInShopPermissionGroup;
import com.ghostchu.quickshop.util.Util;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.player.PlayerInteractEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The two behaviors that QuickShop calls when a player clicks a shop, once interaction.yml points at them:
 * <ul>
 *   <li>LGA_TRADE: click on a shop sign or chest. Creates a shop (item in hand, no shop yet) or opens the trade dialog.</li>
 *   <li>LGA_CONTROL: click on the sign as owner or staff. Opens the management dialog.</li>
 * </ul>
 * Players on inventory menus, and everything these behaviors do not cover, are passed on to QuickShop's own menus.
 */
@SuppressWarnings("rawtypes")
final class StudioBehaviors {

  private StudioBehaviors() {
  }

  private static void handled(final PlayerInteractEvent event) {

    event.setCancelled(true);
    event.setUseInteractedBlock(Event.Result.DENY);
    event.setUseItemInHand(Event.Result.DENY);
  }

  private static void delegate(final QuickShopAPI api, final Shop shop, final Player player, final PlayerInteractEvent event,
                               final InteractionClick click, final InteractionType type, final String behaviorId) {

    api.getInteractionManager().behavior(behaviorId).ifPresent(behavior -> behavior.handle(api, shop, player, event, click, type));
  }

  static final class Trade implements InteractionBehavior {

    private final LgaMarketPlugin plugin;

    Trade(final LgaMarketPlugin plugin) {

      this.plugin = plugin;
    }

    @Override
    public @NotNull String identifier() {

      return ShopStudio.TRADE_ID;
    }

    @Override
    public void handle(final @NotNull QuickShopAPI api, final @Nullable Shop shop, final @NotNull Player player,
                       final @NotNull PlayerInteractEvent event, final @NotNull InteractionClick clickType, final @Nullable InteractionType interaction) {

      final UiRouter.Mode mode = plugin.ui().modeOf(player);
      if(shop == null) {
        // Same start as QuickShop's own behavior: it checks permissions, protection and limits and waits for the price.
        if(event.getItem() != null && event.getHand() != null
           && Util.createShop(player, event.getClickedBlock(), event.getBlockFace(), event.getHand(), event.getItem())) {
          handled(event);
          if(mode != UiRouter.Mode.INVENTORY) {
            Bukkit.getScheduler().runTask(plugin, () -> plugin.studio().pages().openCreate(player));
          }
        }
        return;
      }
      if(mode == UiRouter.Mode.INVENTORY || shop.isFrozen()) {
        delegate(api, shop, player, event, clickType, interaction, "TRADE_UI");
        return;
      }
      if(player.getInventory().getItemInMainHand().getType() == Material.GOLDEN_AXE) {
        return;
      }
      handled(event);
      final long shopId = shop.getShopId();
      shop.shopType().remainingStockAsync(shop).thenAccept(stock -> Bukkit.getScheduler().runTask(plugin, () -> plugin.studio().pages().openTrade(player, shopId, stock)));
    }
  }

  static final class Control implements InteractionBehavior {

    private final LgaMarketPlugin plugin;

    Control(final LgaMarketPlugin plugin) {

      this.plugin = plugin;
    }

    @Override
    public @NotNull String identifier() {

      return ShopStudio.CONTROL_ID;
    }

    @Override
    public void handle(final @NotNull QuickShopAPI api, final @Nullable Shop shop, final @NotNull Player player,
                       final @NotNull PlayerInteractEvent event, final @NotNull InteractionClick clickType, final @Nullable InteractionType interaction) {

      if(shop == null) {
        return;
      }
      final String group = shop.getPlayerGroup(player.getUniqueId());
      final boolean manager = group.equalsIgnoreCase(BuiltInShopPermissionGroup.STAFF.getNamespacedNode())
                              || group.equalsIgnoreCase(BuiltInShopPermissionGroup.ADMINISTRATOR.getNamespacedNode());
      if(!manager || plugin.ui().modeOf(player) == UiRouter.Mode.INVENTORY) {
        delegate(api, shop, player, event, clickType, interaction, "CONTROL_PANEL_UI");
        return;
      }
      handled(event);
      final long shopId = shop.getShopId();
      Bukkit.getScheduler().runTask(plugin, () -> plugin.studio().pages().openControl(player, shopId));
    }
  }
}
