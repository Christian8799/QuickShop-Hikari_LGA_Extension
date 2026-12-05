package io.github.christian8799.lgamarket;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Material;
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
import java.util.List;
import java.util.UUID;

/**
 * The player-facing shop for licenses and subscriptions (/ah license): browse plans, buy with a confirmation step,
 * see your status and toggle automatic renewal.
 */
public final class LicenseMenu implements Listener {

  private static final int PAGE_SIZE = 45;
  private static final int SLOT_PREV = 45;
  private static final int SLOT_RENEW = 47;
  private static final int SLOT_STATUS = 49;
  private static final int SLOT_EDITOR = 51;
  private static final int SLOT_NEXT = 53;
  private static final int CONFIRM_YES = 11;
  private static final int CONFIRM_INFO = 13;
  private static final int CONFIRM_NO = 15;

  private static final class ListHolder implements InventoryHolder {

    private final int page;
    private final int pages;
    private final String[] slotPlans = new String[PAGE_SIZE];
    private Inventory inventory;

    private ListHolder(final int page, final int pages) {

      this.page = page;
      this.pages = pages;
    }

    @Override
    public @NotNull Inventory getInventory() {

      return inventory;
    }
  }

  private static final class ConfirmHolder implements InventoryHolder {

    private final String planId;
    private final int returnPage;
    private Inventory inventory;

    private ConfirmHolder(final String planId, final int returnPage) {

      this.planId = planId;
      this.returnPage = returnPage;
    }

    @Override
    public @NotNull Inventory getInventory() {

      return inventory;
    }
  }

  private final LgaMarketPlugin plugin;

  public LicenseMenu(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  public void open(final Player player, final int requestedPage) {

    if(!plugin.licenses().enabled()) {
      plugin.send(player, "license-disabled");
      return;
    }
    final List<Plan> plans = plugin.plans().all().stream().filter(Plan::enabled).toList();
    final int pages = Math.max(1, (plans.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    final int page = Math.min(Math.max(1, requestedPage), pages);
    final ListHolder holder = new ListHolder(page, pages);
    final Component title = MiniMessage.miniMessage().deserialize(plugin.settings().license().guiTitle(),
                                                                  Placeholder.unparsed("page", String.valueOf(page)),
                                                                  Placeholder.unparsed("pages", String.valueOf(pages)));
    final Inventory inventory = Bukkit.createInventory(holder, 54, title);
    holder.inventory = inventory;

    final int from = (page - 1) * PAGE_SIZE;
    for(int i = 0; i < PAGE_SIZE && from + i < plans.size(); i++) {
      final Plan plan = plans.get(from + i);
      inventory.setItem(i, PlanItems.planItem(plugin, plan, planStatus(player, plan)));
      holder.slotPlans[i] = plan.id();
    }
    for(int slot = 45; slot < 54; slot++) {
      inventory.setItem(slot, PlanItems.filler());
    }
    if(page > 1) {
      inventory.setItem(SLOT_PREV, PlanItems.button(Material.ARROW, "<yellow>Previous page"));
    }
    if(page < pages) {
      inventory.setItem(SLOT_NEXT, PlanItems.button(Material.ARROW, "<yellow>Next page"));
    }
    inventory.setItem(SLOT_STATUS, statusItem(player));
    final LicenseService.Entitlements entitlements = plugin.licenses().entitlements(player.getUniqueId());
    if(entitlements.subscription() != null) {
      inventory.setItem(SLOT_RENEW, renewItem(entitlements.autoRenew()));
    }
    if(player.hasPermission("lgamarket.admin")) {
      inventory.setItem(SLOT_EDITOR, PlanItems.button(Material.COMMAND_BLOCK, "<red>Plan editor", "<gray>Create and edit licenses and subscriptions"));
    }
    player.openInventory(inventory);
  }

  private ItemStack renewItem(final boolean on) {

    return PlanItems.button(on ? Material.LIME_DYE : Material.GRAY_DYE, on ? "<green>Auto-renew: on" : "<red>Auto-renew: off",
                            "<gray>Click to turn " + (on ? "off" : "on"));
  }

  private ItemStack statusItem(final Player player) {

    final ItemStack item = new ItemStack(Material.BOOK);
    final ItemMeta meta = item.getItemMeta();
    meta.displayName(plugin.text("gui-status-title"));
    meta.lore(PlanItems.statusLines(plugin, player.getUniqueId()));
    item.setItemMeta(meta);
    return item;
  }

  /** The "your status" lines at the end of a plan item. */
  private List<Component> planStatus(final Player player, final Plan plan) {

    final List<Component> lines = new ArrayList<>();
    final UUID id = player.getUniqueId();
    if(plan.kind() == Plan.Kind.LICENSE) {
      final int owned = plugin.licenses().ownedUnits(id, plan.id());
      if(owned > 0) {
        lines.add(plugin.text("plan-owned", Placeholder.unparsed("count", String.valueOf(owned))));
      }
      if(plan.maxPerPlayer() > 0 && owned >= plan.maxPerPlayer()) {
        lines.add(plugin.text("plan-limit-reached"));
        return lines;
      }
    } else {
      final LicenseService.Entitlements e = plugin.licenses().entitlements(id);
      if(e.subscription() != null && e.subscription().id().equals(plan.id())) {
        lines.add(plugin.text("plan-active", Placeholder.unparsed("time",
                                                                  Durations.formatRemaining(e.subscriptionExpires() - System.currentTimeMillis()))));
        return lines;
      }
      if(e.subscription() != null) {
        lines.add(plugin.text(plan.priority() > e.subscription().priority() ? "plan-upgrade" : "plan-no-downgrade"));
        if(plan.priority() <= e.subscription().priority()) {
          return lines;
        }
      }
    }
    if(!plan.permission().isEmpty() && !player.hasPermission(plan.permission())) {
      lines.add(plugin.text("plan-locked"));
      return lines;
    }
    lines.add(plugin.text("plan-click-buy"));
    return lines;
  }

  private void openConfirm(final Player player, final Plan plan, final int returnPage) {

    final ConfirmHolder holder = new ConfirmHolder(plan.id(), returnPage);
    final Inventory inventory = Bukkit.createInventory(holder, 27, plugin.text("gui-confirm-title"));
    holder.inventory = inventory;
    for(int slot = 0; slot < 27; slot++) {
      inventory.setItem(slot, PlanItems.filler());
    }
    inventory.setItem(CONFIRM_INFO, PlanItems.planItem(plugin, plan, List.of()));
    final ItemStack yes = new ItemStack(Material.LIME_CONCRETE);
    final ItemMeta yesMeta = yes.getItemMeta();
    yesMeta.displayName(plugin.text("gui-confirm-yes", Placeholder.unparsed("price", plugin.fees().format(plan.price(), null))));
    yes.setItemMeta(yesMeta);
    final ItemStack no = new ItemStack(Material.RED_CONCRETE);
    final ItemMeta noMeta = no.getItemMeta();
    noMeta.displayName(plugin.text("gui-confirm-no"));
    no.setItemMeta(noMeta);
    inventory.setItem(CONFIRM_YES, yes);
    inventory.setItem(CONFIRM_NO, no);
    player.openInventory(inventory);
  }

  @EventHandler
  public void onClick(final InventoryClickEvent event) {

    final InventoryHolder top = event.getView().getTopInventory().getHolder();
    if(!(top instanceof ListHolder) && !(top instanceof ConfirmHolder)) {
      return;
    }
    event.setCancelled(true);
    if(event.getClickedInventory() != event.getView().getTopInventory() || !(event.getWhoClicked() instanceof final Player player)) {
      return;
    }
    final int slot = event.getRawSlot();
    if(top instanceof final ListHolder holder) {
      handleList(player, holder, slot);
    } else if(top instanceof final ConfirmHolder holder) {
      handleConfirm(player, holder, slot);
    }
  }

  private void handleList(final Player player, final ListHolder holder, final int slot) {

    if(slot == SLOT_PREV && holder.page > 1) {
      Bukkit.getScheduler().runTask(plugin, () -> open(player, holder.page - 1));
    } else if(slot == SLOT_NEXT && holder.page < holder.pages) {
      Bukkit.getScheduler().runTask(plugin, () -> open(player, holder.page + 1));
    } else if(slot == SLOT_RENEW) {
      final LicenseService.Entitlements e = plugin.licenses().entitlements(player.getUniqueId());
      if(e.subscription() != null && plugin.licenses().setAutoRenew(player.getUniqueId(), !e.autoRenew())) {
        Bukkit.getScheduler().runTask(plugin, () -> open(player, holder.page));
      }
    } else if(slot == SLOT_EDITOR && player.hasPermission("lgamarket.admin")) {
      Bukkit.getScheduler().runTask(plugin, () -> plugin.planEditor().openList(player, 1));
    } else if(slot >= 0 && slot < PAGE_SIZE && holder.slotPlans[slot] != null) {
      final Plan plan = plugin.plans().get(holder.slotPlans[slot]);
      if(plan == null) {
        return;
      }
      Bukkit.getScheduler().runTask(plugin, () -> openConfirm(player, plan, holder.page));
    }
  }

  private void handleConfirm(final Player player, final ConfirmHolder holder, final int slot) {

    if(slot == CONFIRM_YES) {
      Bukkit.getScheduler().runTask(plugin, () -> {
        final Plan plan = plugin.plans().get(holder.planId);
        if(plan == null) {
          plugin.send(player, "purchase-unavailable");
        } else {
          report(player, plan, plugin.licenses().buy(player, plan));
        }
        open(player, holder.returnPage);
      });
    } else if(slot == CONFIRM_NO) {
      Bukkit.getScheduler().runTask(plugin, () -> open(player, holder.returnPage));
    }
  }

  private void report(final Player player, final Plan plan, final LicenseService.Purchase result) {

    final TagResolver name = Placeholder.parsed("plan", plan.name());
    final TagResolver price = Placeholder.unparsed("price", plugin.fees().format(result.charged().signum() > 0 ? result.charged() : plan.price(), null));
    switch(result.status()) {
      case OK -> {
        if(plan.kind() == Plan.Kind.LICENSE) {
          plugin.send(player, "license-purchased", name, price);
        } else {
          plugin.send(player, "sub-purchased", name, price,
                      Placeholder.unparsed("time", Durations.formatRemaining(result.expiresAt() - System.currentTimeMillis())));
        }
      }
      case DISABLED -> plugin.send(player, "license-disabled");
      case NO_PERMISSION -> plugin.send(player, "no-permission");
      case UNAVAILABLE -> plugin.send(player, "purchase-unavailable");
      case LIMIT_REACHED -> plugin.send(player, "purchase-limit", Placeholder.unparsed("max", String.valueOf(plan.maxPerPlayer())));
      case ALREADY_SUBSCRIBED -> plugin.send(player, "purchase-already-subscribed", name);
      case UPGRADE_ONLY -> plugin.send(player, "purchase-upgrade-only");
      case INSUFFICIENT -> plugin.send(player, "purchase-insufficient", price);
      case ECONOMY_UNAVAILABLE -> plugin.send(player, "economy-unavailable");
      case FAILED -> plugin.send(player, "payment-failed");
    }
  }

  @EventHandler
  public void onDrag(final InventoryDragEvent event) {

    final InventoryHolder top = event.getView().getTopInventory().getHolder();
    if(top instanceof ListHolder || top instanceof ConfirmHolder) {
      event.setCancelled(true);
    }
  }
}
