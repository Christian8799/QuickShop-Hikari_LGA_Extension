package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.QuickShopAPI;
import com.ghostchu.quickshop.api.shop.Shop;
import com.ghostchu.quickshop.api.shop.ShopManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Der zentrale Marktplatz als Kisten-GUI: zeigt nur veröffentlichte Shops, mit Seiten, Suche und Teleport.
 */
@SuppressWarnings("rawtypes")
public final class MarketMenu implements Listener {

  private static final int PAGE_SIZE = 45;
  private static final int SLOT_PREV = 45;
  private static final int SLOT_INFO = 49;
  private static final int SLOT_NEXT = 53;

  /** Suchfilter: Text (Item/Besitzer) und/oder Besitzer-UUID. */
  public record Filter(String text, UUID owner) {

    public static final Filter NONE = new Filter(null, null);
  }

  private static final class Holder implements InventoryHolder {

    private final Filter filter;
    private final int page;
    private final int pages;
    private final long[] slotShops = new long[PAGE_SIZE];
    private Inventory inventory;

    private Holder(final Filter filter, final int page, final int pages) {

      this.filter = filter;
      this.page = page;
      this.pages = pages;
      Arrays.fill(slotShops, -1L);
    }

    @Override
    public @NotNull Inventory getInventory() {

      return inventory;
    }
  }

  private final LgaMarketPlugin plugin;

  public MarketMenu(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  public void open(final Player player, final Filter filter, final int requestedPage) {

    final List<Shop> shops = collect(filter);
    if(shops.isEmpty()) {
      plugin.send(player, filter.text() == null && filter.owner() == null ? "market-empty" : "search-empty");
      return;
    }

    final int pages = Math.max(1, (shops.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    final int page = Math.min(Math.max(1, requestedPage), pages);
    final Holder holder = new Holder(filter, page, pages);
    final Component title = MiniMessage.miniMessage().deserialize(plugin.settings().guiTitle(),
                                                                  Placeholder.unparsed("page", String.valueOf(page)),
                                                                  Placeholder.unparsed("pages", String.valueOf(pages)));
    final Inventory inventory = Bukkit.createInventory(holder, 54, title);
    holder.inventory = inventory;

    final int from = (page - 1) * PAGE_SIZE;
    for(int i = 0; i < PAGE_SIZE && from + i < shops.size(); i++) {
      final Shop shop = shops.get(from + i);
      inventory.setItem(i, icon(shop));
      holder.slotShops[i] = shop.getShopId();
    }

    if(page > 1) {
      inventory.setItem(SLOT_PREV, button(Material.ARROW, "<yellow>Vorherige Seite"));
    }
    if(page < pages) {
      inventory.setItem(SLOT_NEXT, button(Material.ARROW, "<yellow>Nächste Seite"));
    }
    inventory.setItem(SLOT_INFO, button(Material.BOOK, "<gold>" + shops.size() + " Shops",
                                        plugin.settings().teleportEnabled() ? "<gray>Klick auf einen Eintrag: zum Shop teleportieren" : "<gray>Suche mit /markt suche <Begriff>"));
    player.openInventory(inventory);
  }

  private List<Shop> collect(final Filter filter) {

    final ShopManager manager = QuickShopAPI.getInstance().getShopManager();
    final List<Shop> result = new ArrayList<>();
    for(final MarketStorage.Entry entry : plugin.storage().all()) {
      final Shop shop = manager.getShop(entry.shopId());
      if(shop == null || !shop.isValid()) {
        continue;
      }
      if(!matches(shop, filter)) {
        continue;
      }
      if(plugin.settings().hideOutOfStock() && isOutOfStock(shop)) {
        continue;
      }
      result.add(shop);
    }
    result.sort((a, b) -> {
      final int byItem = a.getItem().getType().name().compareTo(b.getItem().getType().name());
      return byItem != 0 ? byItem : Long.compare(a.getShopId(), b.getShopId());
    });
    return result;
  }

  private static boolean isOutOfStock(final Shop shop) {

    if(shop.isUnlimited() || shop.shopType().isBuying() || !shop.isLoaded() || !shop.inventoryAvailable()) {
      return false;
    }
    return shop.getRemainingStock() <= 0;
  }

  private static boolean matches(final Shop shop, final Filter filter) {

    if(filter.owner() != null && !filter.owner().equals(shop.getOwner().getUniqueId())) {
      return false;
    }
    if(filter.text() == null) {
      return true;
    }
    final ItemStack item = shop.getItem();
    final StringBuilder haystack = new StringBuilder(item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' '));
    final ItemMeta meta = item.getItemMeta();
    if(meta != null && meta.hasDisplayName() && meta.displayName() != null) {
      haystack.append(' ').append(PlainTextComponentSerializer.plainText().serialize(meta.displayName()).toLowerCase(Locale.ROOT));
    }
    haystack.append(' ').append(shop.getOwner().getDisplay().toLowerCase(Locale.ROOT));
    return haystack.toString().contains(filter.text().toLowerCase(Locale.ROOT));
  }

  private ItemStack icon(final Shop shop) {

    final ItemStack item = shop.getItem().clone();
    item.setAmount(Math.max(1, Math.min(item.getAmount(), item.getMaxStackSize())));
    final ItemMeta meta = item.getItemMeta();
    if(meta == null) {
      return item;
    }

    final Location location = shop.bukkitLocation();
    final String world = location.getWorld() == null ? "world" : location.getWorld().getName();
    final boolean buying = shop.shopType().isBuying();

    final List<Component> lore = new ArrayList<>();
    if(meta.hasLore() && meta.lore() != null) {
      lore.addAll(meta.lore());
      lore.add(Component.empty());
    }
    lore.add(line("<gray>Typ: " + (buying ? "<aqua>Kauft an" : "<green>Verkauft")));
    lore.add(line("<gray>Preis: <white>" + shop.format(world, shop.getCurrency())));
    lore.add(line("<gray>" + (buying ? "Platz" : "Lager") + ": <white>" + stock(shop, buying)));
    lore.add(line("<gray>Besitzer: <white>" + shop.getOwner().getDisplay()));
    lore.add(line("<gray>Welt: <white>" + world));
    if(plugin.settings().teleportEnabled()) {
      lore.add(Component.empty());
      lore.add(line("<yellow>Klick: zum Shop teleportieren"));
    }
    meta.lore(lore);
    item.setItemMeta(meta);
    return item;
  }

  private static String stock(final Shop shop, final boolean buying) {

    if(shop.isUnlimited()) {
      return "∞";
    }
    if(!shop.isLoaded() || !shop.inventoryAvailable()) {
      return "?";
    }
    return Integer.toString(buying ? shop.getRemainingSpace() : shop.getRemainingStock());
  }

  private static Component line(final String miniMessage) {

    return MiniMessage.miniMessage().deserialize(miniMessage).decoration(TextDecoration.ITALIC, false);
  }

  private static ItemStack button(final Material material, final String name, final String... lore) {

    final ItemStack item = new ItemStack(material);
    final ItemMeta meta = item.getItemMeta();
    meta.displayName(line(name));
    if(lore.length > 0) {
      meta.lore(Arrays.stream(lore).map(MarketMenu::line).toList());
    }
    item.setItemMeta(meta);
    return item;
  }

  @EventHandler
  public void onClick(final InventoryClickEvent event) {

    if(!(event.getView().getTopInventory().getHolder() instanceof final Holder holder)) {
      return;
    }
    event.setCancelled(true);
    if(event.getClickedInventory() != event.getView().getTopInventory() || !(event.getWhoClicked() instanceof final Player player)) {
      return;
    }

    final int slot = event.getRawSlot();
    if(slot == SLOT_PREV && holder.page > 1) {
      Bukkit.getScheduler().runTask(plugin, () -> open(player, holder.filter, holder.page - 1));
    } else if(slot == SLOT_NEXT && holder.page < holder.pages) {
      Bukkit.getScheduler().runTask(plugin, () -> open(player, holder.filter, holder.page + 1));
    } else if(slot >= 0 && slot < PAGE_SIZE && holder.slotShops[slot] >= 0) {
      final long shopId = holder.slotShops[slot];
      Bukkit.getScheduler().runTask(plugin, () -> teleport(player, shopId));
    }
  }

  @EventHandler
  public void onDrag(final InventoryDragEvent event) {

    if(event.getView().getTopInventory().getHolder() instanceof Holder) {
      event.setCancelled(true);
    }
  }

  private void teleport(final Player player, final long shopId) {

    if(!plugin.settings().teleportEnabled()) {
      plugin.send(player, "teleport-disabled");
      return;
    }
    if(!player.hasPermission("lgamarket.teleport")) {
      plugin.send(player, "no-permission");
      return;
    }
    final Shop shop = QuickShopAPI.getInstance().getShopManager().getShop(shopId);
    if(shop == null || !plugin.storage().isPublished(shopId)) {
      plugin.send(player, "teleport-gone");
      return;
    }
    final Location target = safeLocation(shop.getShopBlock());
    if(target == null) {
      plugin.send(player, "teleport-unsafe");
      return;
    }
    player.closeInventory();
    player.teleportAsync(target);
    plugin.send(player, "teleporting");
  }

  /** Sucht einen begehbaren Platz neben oder auf dem Shop-Block. */
  private static Location safeLocation(final Block shopBlock) {

    if(shopBlock.getWorld() == null) {
      return null;
    }
    final BlockFace[] faces = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST, BlockFace.UP};
    for(final BlockFace face : faces) {
      final Block feet = shopBlock.getRelative(face);
      final Block head = feet.getRelative(BlockFace.UP);
      final Block below = feet.getRelative(BlockFace.DOWN);
      if(isFree(feet) && isFree(head) && isStandable(below)) {
        final Location location = feet.getLocation().add(0.5, 0, 0.5);
        final Location look = shopBlock.getLocation().add(0.5, 0.5, 0.5);
        location.setDirection(look.toVector().subtract(location.clone().add(0, 1.6, 0).toVector()));
        return location;
      }
    }
    return null;
  }

  private static boolean isFree(final Block block) {

    return block.isPassable() && !block.isLiquid() && block.getType() != Material.FIRE && block.getType() != Material.SOUL_FIRE;
  }

  private static boolean isStandable(final Block block) {

    final Material type = block.getType();
    return type.isSolid() && type != Material.MAGMA_BLOCK && type != Material.CACTUS && type != Material.CAMPFIRE
           && type != Material.SOUL_CAMPFIRE;
  }
}
