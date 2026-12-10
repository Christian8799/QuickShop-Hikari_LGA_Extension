package io.github.christian8799.lgamarket;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * In-game editor for plans (admin only): list, create, edit every field, delete.
 * <p>
 * Number fields: left/right click = +/- step, shift = x10, Q (drop) = type an exact value in chat.
 * Text fields: click, then type in chat. Icon: click with an item on your cursor.
 */
public final class PlanEditorMenu implements Listener {

  private static final int PAGE_SIZE = 45;
  private static final int SLOT_PREV = 45;
  private static final int SLOT_NEW_LICENSE = 47;
  private static final int SLOT_BACK = 49;
  private static final int SLOT_NEW_SUBSCRIPTION = 51;
  private static final int SLOT_NEXT = 53;

  private static final int E_NAME = 10;
  private static final int E_DESCRIPTION = 11;
  private static final int E_ICON = 12;
  private static final int E_ENABLED = 13;
  private static final int E_PRICE = 14;
  private static final int E_DURATION = 15;
  private static final int E_PERMISSION = 16;
  private static final int E_SLOTS = 19;
  private static final int E_MALLS = 20;
  private static final int E_SHOPS_PER_MALL = 21;
  private static final int E_DISTANCE = 22;
  private static final int E_SALE_PERCENT = 23;
  private static final int E_MAX_PER_PLAYER = 24;
  private static final int E_PRIORITY = 25;
  private static final int E_WARPS = 26;
  private static final int E_CLAIMS = 27;
  private static final int E_BACK = 45;
  private static final int E_PREVIEW = 49;
  private static final int E_DELETE = 53;

  private static final long DAY = 86_400_000L;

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

  private static final class EditHolder implements InventoryHolder {

    private final String planId;
    private Inventory inventory;

    private EditHolder(final String planId) {

      this.planId = planId;
    }

    @Override
    public @NotNull Inventory getInventory() {

      return inventory;
    }
  }

  private static final class DeleteHolder implements InventoryHolder {

    private final String planId;
    private Inventory inventory;

    private DeleteHolder(final String planId) {

      this.planId = planId;
    }

    @Override
    public @NotNull Inventory getInventory() {

      return inventory;
    }
  }

  private final LgaMarketPlugin plugin;

  public PlanEditorMenu(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  // ---------------------------------------------------------------- list

  public void openList(final Player player, final int requestedPage) {

    if(!player.hasPermission("lgamarket.admin")) {
      plugin.send(player, "no-permission");
      return;
    }
    final List<Plan> plans = plugin.plans().all();
    final int pages = Math.max(1, (plans.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    final int page = Math.min(Math.max(1, requestedPage), pages);
    final ListHolder holder = new ListHolder(page, pages);
    final Component title = MiniMessage.miniMessage().deserialize(plugin.settings().license().editorTitle());
    final Inventory inventory = Bukkit.createInventory(holder, 54, title);
    holder.inventory = inventory;

    final int from = (page - 1) * PAGE_SIZE;
    for(int i = 0; i < PAGE_SIZE && from + i < plans.size(); i++) {
      final Plan plan = plans.get(from + i);
      final List<Component> extra = new ArrayList<>();
      extra.add(PlanItems.line("<dark_gray>id: " + plan.id() + " | " + plan.kind().name().toLowerCase(Locale.ROOT)));
      extra.add(PlanItems.line(plan.enabled() ? "<green>Enabled" : "<red>Disabled (hidden from players)"));
      extra.add(PlanItems.line("<gray>Held by: <white>" + plugin.licenses().holders(plan.id())));
      extra.add(PlanItems.line("<yellow>Click: edit"));
      inventory.setItem(i, PlanItems.planItem(plugin, plan, extra));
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
    inventory.setItem(SLOT_NEW_LICENSE, PlanItems.button(Material.PAPER, "<green>New license", "<gray>A single publishing license"));
    inventory.setItem(SLOT_NEW_SUBSCRIPTION, PlanItems.button(Material.CLOCK, "<green>New subscription", "<gray>A recurring plan with slots and malls"));
    inventory.setItem(SLOT_BACK, PlanItems.button(Material.BARRIER, "<red>Back to the license shop"));
    player.openInventory(inventory);
  }

  // ---------------------------------------------------------------- edit

  public void openEdit(final Player player, final Plan plan) {

    final EditHolder holder = new EditHolder(plan.id());
    final Inventory inventory = Bukkit.createInventory(holder, 54, PlanItems.line("<dark_red>Edit <white>" + plan.id()));
    holder.inventory = inventory;
    render(inventory, plan);
    player.openInventory(inventory);
  }

  private void render(final Inventory inventory, final Plan plan) {

    for(int slot = 0; slot < 54; slot++) {
      inventory.setItem(slot, PlanItems.filler());
    }
    final boolean subscription = plan.kind() == Plan.Kind.SUBSCRIPTION;
    final String text = "<dark_gray>Click, then type in chat";
    final String numbers = "<dark_gray>Left/right: +/-  Shift: x10  Q: type a value";

    inventory.setItem(E_NAME, PlanItems.button(Material.NAME_TAG, "<yellow>Name", "<gray>" + escape(plan.name()), "<white>Preview: " + plan.name(), text));
    inventory.setItem(E_DESCRIPTION, PlanItems.button(Material.BOOK, "<yellow>Description",
                                                      descriptionLines(plan)));
    inventory.setItem(E_ICON, PlanItems.button(plan.icon(), "<yellow>Icon", "<gray>" + plan.icon().name(), "<dark_gray>Click with an item on your cursor"));
    inventory.setItem(E_ENABLED, PlanItems.button(plan.enabled() ? Material.LIME_DYE : Material.GRAY_DYE,
                                                  plan.enabled() ? "<green>Enabled" : "<red>Disabled", "<dark_gray>Click to toggle"));
    inventory.setItem(E_PRICE, PlanItems.button(Material.GOLD_INGOT, "<yellow>Price", "<white>" + plugin.fees().format(plan.price(), null),
                                                "<gray>Step: 100", numbers));
    inventory.setItem(E_DURATION, PlanItems.button(Material.CLOCK, subscription ? "<yellow>Period" : "<yellow>Duration",
                                                   "<white>" + Durations.format(plan.durationMillis()),
                                                   "<gray>Step: 1 day, shift: 7 days",
                                                   subscription ? "<gray>Length of one billing period" : "<gray>0 = permanent", numbers));
    inventory.setItem(E_PERMISSION, PlanItems.button(Material.TRIPWIRE_HOOK, "<yellow>Required permission",
                                                     "<white>" + (plan.permission().isEmpty() ? "none" : plan.permission()), text, "<dark_gray>Type 'none' to clear"));
    inventory.setItem(E_SLOTS, PlanItems.button(Material.CHEST, "<yellow>Publish slots", "<white>" + Plan.count(plan.publishSlots()),
                                                "<gray>Shops that may be published", "<gray>-1 = unlimited", numbers));
    if(subscription) {
      inventory.setItem(E_MALLS, PlanItems.button(Material.ENDER_CHEST, "<yellow>Malls", "<white>" + Plan.count(plan.malls()),
                                                  "<gray>0 = no change, -1 = unlimited", numbers));
      inventory.setItem(E_SHOPS_PER_MALL, PlanItems.button(Material.BARREL, "<yellow>Shops per mall", "<white>" + Plan.count(plan.shopsPerMall()),
                                                           "<gray>0 = no change, -1 = unlimited", numbers));
      inventory.setItem(E_DISTANCE, PlanItems.button(Material.COMPASS, "<yellow>Mall distance",
                                                     "<white>" + (plan.mallDistance() <= 0 ? "-" : PlanItems.number(plan.mallDistance()) + " blocks"),
                                                     "<gray>Step: 10, 0 = no change", numbers));
      inventory.setItem(E_SALE_PERCENT, PlanItems.button(Material.EMERALD, "<yellow>Sale fee",
                                                         "<white>" + (plan.salePercentage() == null ? "global" : plan.salePercentage().toPlainString() + "%"),
                                                         "<gray>Step: 0.5, below 0 = use the global value", numbers));
      inventory.setItem(E_WARPS, PlanItems.button(Material.ENDER_PEARL, "<yellow>Player warps", "<white>" + Plan.count(plan.warps()),
                                                  "<gray>Warps a holder may create (needs a warp plugin, see warps in config.yml)",
                                                  "<gray>0 = none, -1 = unlimited", numbers));
      inventory.setItem(E_CLAIMS, PlanItems.button(Material.GRASS_BLOCK, "<yellow>Claim chunks", "<white>" + Plan.count(plan.claims()),
                                                   "<gray>Chunks in LandClaimPlugin (see claims in config.yml)",
                                                   "<gray>0 = none, -1 = unlimited", numbers));
    } else {
      inventory.setItem(E_MAX_PER_PLAYER, PlanItems.button(Material.HOPPER, "<yellow>Max per player",
                                                           "<white>" + (plan.maxPerPlayer() == 0 ? "unlimited" : String.valueOf(plan.maxPerPlayer())),
                                                           "<gray>How many a player may hold at once", numbers));
    }
    inventory.setItem(E_PRIORITY, PlanItems.button(Material.COMPARATOR, "<yellow>Priority", "<white>" + plan.priority(),
                                                   "<gray>Sort order; a higher subscription priority is an upgrade", numbers));
    inventory.setItem(E_BACK, PlanItems.button(Material.ARROW, "<yellow>Back"));
    inventory.setItem(E_PREVIEW, PlanItems.planItem(plugin, plan, List.of(PlanItems.line("<dark_gray>Preview"))));
    inventory.setItem(E_DELETE, PlanItems.button(Material.BARRIER, "<red>Delete plan", "<gray>Held by: <white>" + plugin.licenses().holders(plan.id())));
  }

  private static String[] descriptionLines(final Plan plan) {

    final List<String> lines = new ArrayList<>();
    if(plan.description().isEmpty()) {
      lines.add("<gray>(empty)");
    }
    for(final String line : plan.description()) {
      lines.add("<white>" + line);
    }
    lines.add("<dark_gray>Click, then type in chat");
    lines.add("<dark_gray>Separate lines with |, 'none' clears");
    return lines.toArray(new String[0]);
  }

  /** Stops MiniMessage tags in raw text from being interpreted when it is shown as plain info. */
  private static String escape(final String raw) {

    return MiniMessage.miniMessage().escapeTags(raw);
  }

  private void handleEdit(final Player player, final EditHolder holder, final InventoryClickEvent event) {

    final Plan plan = plugin.plans().get(holder.planId);
    if(plan == null) {
      player.closeInventory();
      return;
    }
    final int slot = event.getRawSlot();
    final ClickType click = event.getClick();
    final int step = switch(click) {
      case LEFT -> 1;
      case RIGHT -> -1;
      case SHIFT_LEFT -> 10;
      case SHIFT_RIGHT -> -10;
      default -> 0;
    };
    final boolean typeIt = click == ClickType.DROP || click == ClickType.CONTROL_DROP;
    final boolean subscription = plan.kind() == Plan.Kind.SUBSCRIPTION;

    switch(slot) {
      case E_BACK -> Bukkit.getScheduler().runTask(plugin, () -> openList(player, 1));
      case E_DELETE -> Bukkit.getScheduler().runTask(plugin, () -> openDelete(player, plan));
      case E_NAME -> prompt(player, "editor-prompt-name", plan, value -> plan.setName(value));
      case E_DESCRIPTION -> prompt(player, "editor-prompt-description", plan, value -> plan.setDescription(
          value.equalsIgnoreCase("none") ? List.of() : Arrays.stream(value.split("\\|")).map(String::trim).filter(s -> !s.isEmpty()).toList()));
      case E_PERMISSION -> prompt(player, "editor-prompt-value", plan, value -> plan.setPermission(value.equalsIgnoreCase("none") ? "" : value));
      case E_ICON -> {
        final ItemStack cursor = event.getCursor();
        if(cursor.getType().isAir()) {
          plugin.send(player, "editor-icon-hint");
        } else {
          plan.setIcon(cursor.getType());
          changed(event.getView().getTopInventory(), plan);
        }
      }
      case E_ENABLED -> {
        plan.setEnabled(!plan.enabled());
        changed(event.getView().getTopInventory(), plan);
      }
      case E_PRICE -> number(player, plan, event, step, typeIt, value -> plan.setPrice(new BigDecimal(value)),
                             () -> plan.setPrice(plan.price().add(BigDecimal.valueOf(100L * step))));
      case E_DURATION -> number(player, plan, event, step, typeIt, value -> plan.setDurationMillis(Durations.parse(value)),
                                () -> plan.setDurationMillis(plan.durationMillis() + (Math.abs(step) >= 10 ? 7 * DAY : DAY) * Integer.signum(step)));
      case E_SLOTS -> number(player, plan, event, step, typeIt, value -> plan.setPublishSlots(Integer.parseInt(value)),
                             () -> plan.setPublishSlots(plan.publishSlots() + step));
      case E_PRIORITY -> number(player, plan, event, step, typeIt, value -> plan.setPriority(Integer.parseInt(value)),
                                () -> plan.setPriority(plan.priority() + step));
      case E_MALLS -> {
        if(subscription) {
          number(player, plan, event, step, typeIt, value -> plan.setMalls(Integer.parseInt(value)), () -> plan.setMalls(plan.malls() + step));
        }
      }
      case E_SHOPS_PER_MALL -> {
        if(subscription) {
          number(player, plan, event, step, typeIt, value -> plan.setShopsPerMall(Integer.parseInt(value)),
                 () -> plan.setShopsPerMall(plan.shopsPerMall() + step));
        }
      }
      case E_DISTANCE -> {
        if(subscription) {
          number(player, plan, event, step, typeIt, value -> plan.setMallDistance(Double.parseDouble(value)),
                 () -> plan.setMallDistance(plan.mallDistance() + 10.0 * step));
        }
      }
      case E_SALE_PERCENT -> {
        if(subscription) {
          number(player, plan, event, step, typeIt,
                 value -> plan.setSalePercentage(value.equalsIgnoreCase("default") ? null : new BigDecimal(value)),
                 () -> {
                   final BigDecimal base = plan.salePercentage() != null ? plan.salePercentage() : plugin.settings().percentage();
                   plan.setSalePercentage(base.add(BigDecimal.valueOf(5L * step, 1)));
                 });
        }
      }
      case E_WARPS -> {
        if(subscription) {
          number(player, plan, event, step, typeIt, value -> plan.setWarps(Integer.parseInt(value)), () -> plan.setWarps(plan.warps() + step));
        }
      }
      case E_CLAIMS -> {
        if(subscription) {
          number(player, plan, event, step, typeIt, value -> plan.setClaims(Integer.parseInt(value)), () -> plan.setClaims(plan.claims() + step));
        }
      }
      case E_MAX_PER_PLAYER -> {
        if(!subscription) {
          number(player, plan, event, step, typeIt, value -> plan.setMaxPerPlayer(Integer.parseInt(value)),
                 () -> plan.setMaxPerPlayer(plan.maxPerPlayer() + step));
        }
      }
      default -> {
      }
    }
  }

  /** Applies a click on a number field: a step change, or a chat prompt for an exact value. */
  private void number(final Player player, final Plan plan, final InventoryClickEvent event, final int step, final boolean typeIt,
                      final Consumer<String> typed, final Runnable stepper) {

    if(typeIt) {
      prompt(player, "editor-prompt-value", plan, typed);
    } else if(step != 0) {
      stepper.run();
      changed(event.getView().getTopInventory(), plan);
    }
  }

  private void changed(final Inventory inventory, final Plan plan) {

    plugin.plans().changed();
    render(inventory, plan);
  }

  /** Asks for a chat value, applies it (reporting parse errors), saves and reopens the editor. */
  private void prompt(final Player player, final String messageKey, final Plan plan, final Consumer<String> apply) {

    Bukkit.getScheduler().runTask(plugin, () -> plugin.prompts().ask(player, messageKey, value -> {
      try {
        apply.accept(value);
        plugin.plans().changed();
      } catch(final IllegalArgumentException ex) {
        plugin.send(player, "editor-invalid-value", Placeholder.unparsed("reason", String.valueOf(ex.getMessage())));
      }
      openEdit(player, plan);
    }));
  }

  // ---------------------------------------------------------------- create / delete

  private void createPrompt(final Player player, final Plan.Kind kind) {

    Bukkit.getScheduler().runTask(plugin, () -> plugin.prompts().ask(player, "editor-prompt-id", value -> {
      final String id = value.toLowerCase(Locale.ROOT);
      if(!Plan.ID.matcher(id).matches()) {
        plugin.send(player, "editor-id-invalid");
        openList(player, 1);
        return;
      }
      if(plugin.plans().get(id) != null) {
        plugin.send(player, "editor-id-taken", Placeholder.unparsed("id", id));
        openList(player, 1);
        return;
      }
      final Plan plan = new Plan(id, kind);
      plan.setPrice(kind == Plan.Kind.LICENSE ? new BigDecimal("50000") : new BigDecimal("5000"));
      plan.setIcon(kind == Plan.Kind.LICENSE ? Material.PAPER : Material.CLOCK);
      plan.setName("<gold>" + id);
      plan.setEnabled(false);
      plugin.plans().put(plan);
      plugin.send(player, "editor-created", Placeholder.unparsed("id", id));
      openEdit(player, plan);
    }));
  }

  private void openDelete(final Player player, final Plan plan) {

    final DeleteHolder holder = new DeleteHolder(plan.id());
    final Inventory inventory = Bukkit.createInventory(holder, 27, PlanItems.line("<dark_red>Delete " + plan.id() + "?"));
    holder.inventory = inventory;
    for(int slot = 0; slot < 27; slot++) {
      inventory.setItem(slot, PlanItems.filler());
    }
    final int held = plugin.licenses().holders(plan.id());
    inventory.setItem(11, PlanItems.button(Material.RED_CONCRETE, "<red>Delete this plan",
                                           "<gray>Held by <white>" + held + "<gray> purchases", "<gray>Holders keep nothing from a deleted plan"));
    inventory.setItem(15, PlanItems.button(Material.LIME_CONCRETE, "<green>Keep it"));
    player.openInventory(inventory);
  }

  // ---------------------------------------------------------------- events

  @EventHandler
  public void onClick(final InventoryClickEvent event) {

    final InventoryHolder top = event.getView().getTopInventory().getHolder();
    if(!(top instanceof ListHolder) && !(top instanceof EditHolder) && !(top instanceof DeleteHolder)) {
      return;
    }
    event.setCancelled(true);
    if(!(event.getWhoClicked() instanceof final Player player)) {
      return;
    }
    if(!player.hasPermission("lgamarket.admin")) {
      player.closeInventory();
      return;
    }
    if(event.getClickedInventory() != event.getView().getTopInventory()) {
      return;
    }
    final int slot = event.getRawSlot();

    if(top instanceof final ListHolder holder) {
      if(slot == SLOT_PREV && holder.page > 1) {
        Bukkit.getScheduler().runTask(plugin, () -> openList(player, holder.page - 1));
      } else if(slot == SLOT_NEXT && holder.page < holder.pages) {
        Bukkit.getScheduler().runTask(plugin, () -> openList(player, holder.page + 1));
      } else if(slot == SLOT_NEW_LICENSE) {
        createPrompt(player, Plan.Kind.LICENSE);
      } else if(slot == SLOT_NEW_SUBSCRIPTION) {
        createPrompt(player, Plan.Kind.SUBSCRIPTION);
      } else if(slot == SLOT_BACK) {
        Bukkit.getScheduler().runTask(plugin, () -> plugin.licenseMenu().open(player, 1));
      } else if(slot >= 0 && slot < PAGE_SIZE && holder.slotPlans[slot] != null) {
        final Plan plan = plugin.plans().get(holder.slotPlans[slot]);
        if(plan != null) {
          Bukkit.getScheduler().runTask(plugin, () -> openEdit(player, plan));
        }
      }
    } else if(top instanceof final EditHolder holder) {
      handleEdit(player, holder, event);
    } else if(top instanceof final DeleteHolder holder) {
      if(slot == 11) {
        plugin.plans().remove(holder.planId);
        plugin.send(player, "editor-deleted", Placeholder.unparsed("id", holder.planId));
        Bukkit.getScheduler().runTask(plugin, () -> openList(player, 1));
      } else if(slot == 15) {
        final Plan plan = plugin.plans().get(holder.planId);
        Bukkit.getScheduler().runTask(plugin, () -> {
          if(plan != null) {
            openEdit(player, plan);
          } else {
            openList(player, 1);
          }
        });
      }
    }
  }

  @EventHandler
  public void onDrag(final InventoryDragEvent event) {

    final InventoryHolder top = event.getView().getTopInventory().getHolder();
    if(top instanceof ListHolder || top instanceof EditHolder || top instanceof DeleteHolder) {
      event.setCancelled(true);
    }
  }
}
