package io.github.christian8799.lgamarket;

import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The plan editor as dialog / Bedrock form pages. Instead of typing values in chat, every field of a plan is an input
 * of one form; saving validates everything first and only then replaces the plan. Admin only.
 */
final class EditorPages {

  private final LgaMarketPlugin plugin;

  EditorPages(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  private boolean denied(final Player player) {

    if(player.hasPermission("lgamarket.admin")) {
      return false;
    }
    plugin.send(player, "no-permission");
    return true;
  }

  // ---------------------------------------------------------------- list

  void openList(final Player player) {

    if(denied(player)) {
      return;
    }
    final UiPage ui = new UiPage(MiniMessage.miniMessage().deserialize(plugin.settings().license().editorTitle()));
    ui.line("<gray>Pick a plan to edit it, or create a new one.");
    for(final Plan plan : plugin.plans().all()) {
      final String planId = plan.id();
      final String state = plan.enabled() ? "" : ", disabled";
      ui.button(UiPage.mini(plan.name() + "<reset> <dark_gray>(" + UiPage.esc(planId) + state + ")"),
                UiPage.mini("<gray>" + plan.kind().name().toLowerCase(Locale.ROOT) + " | held by <white>" + plugin.licenses().holders(planId)),
                () -> openEdit(player, planId, null));
    }
    ui.button("<green>+ New license", "<gray>A single publishing license", () -> openCreate(player, Plan.Kind.LICENSE));
    ui.button("<green>+ New subscription", "<gray>A recurring plan with slots and bigger malls", () -> openCreate(player, Plan.Kind.SUBSCRIPTION));
    ui.back("<yellow>Back to the license shop", () -> plugin.ui().openLicenses(player));
    plugin.ui().show(player, ui);
  }

  // ---------------------------------------------------------------- edit

  private static String initial(final Map<String, String> submitted, final String key, final String fallback) {

    return submitted != null && submitted.containsKey(key) ? submitted.get(key) : fallback;
  }

  /** Opens the edit form. submitted: values the admin entered before a validation error, so nothing is lost. */
  void openEdit(final Player player, final String planId, final Map<String, String> submitted) {

    if(denied(player)) {
      return;
    }
    final Plan plan = plugin.plans().get(planId);
    if(plan == null) {
      openList(player);
      return;
    }
    final boolean subscription = plan.kind() == Plan.Kind.SUBSCRIPTION;
    final UiPage ui = new UiPage(UiPage.mini("<dark_red>Edit <white>" + UiPage.esc(planId)));
    ui.line("<gray>" + (subscription ? "Subscription" : "License") + ". Numbers use a dot, for example 2.5.");

    ui.text("name", UiPage.mini("<white>Name <gray>(MiniMessage colors allowed)"), initial(submitted, "name", plan.name()), 120, false);
    ui.text("description", UiPage.mini("<white>Description <gray>(one line per row; use | on Bedrock)"),
            initial(submitted, "description", String.join("\n", plan.description())), 800, true);
    ui.text("icon", UiPage.mini("<white>Icon <gray>(item name, e.g. gold_ingot)"),
            initial(submitted, "icon", plan.icon().name().toLowerCase(Locale.ROOT)), 64, false);
    ui.bool("enabled", UiPage.mini("<white>Enabled <gray>(visible to players)"), Boolean.parseBoolean(initial(submitted, "enabled", String.valueOf(plan.enabled()))));
    ui.text("price", UiPage.mini("<white>Price" + (subscription ? " <gray>(per period)" : "")),
            initial(submitted, "price", plan.price().stripTrailingZeros().toPlainString()), 24, false);
    ui.text("duration", UiPage.mini(subscription ? "<white>Period <gray>(e.g. 30d, 12h)" : "<white>Duration <gray>(e.g. 30d, permanent)"),
            initial(submitted, "duration", plan.durationMillis() == 0 ? "permanent" : Durations.format(plan.durationMillis()).replace(" ", "")), 24, false);
    ui.text("permission", UiPage.mini("<white>Required permission <gray>(empty = none)"), initial(submitted, "permission", plan.permission()), 96, false);
    ui.text("slots", UiPage.mini("<white>Publish slots <gray>(-1 = unlimited)"), initial(submitted, "slots", String.valueOf(plan.publishSlots())), 8, false);
    if(subscription) {
      ui.text("malls", UiPage.mini("<white>Malls <gray>(0 = no change, -1 = unlimited)"), initial(submitted, "malls", String.valueOf(plan.malls())), 8, false);
      ui.text("shops-per-mall", UiPage.mini("<white>Shops per mall <gray>(0 = no change, -1 = unlimited)"),
              initial(submitted, "shops-per-mall", String.valueOf(plan.shopsPerMall())), 8, false);
      ui.text("distance", UiPage.mini("<white>Mall distance in blocks <gray>(0 = no change)"),
              initial(submitted, "distance", PlanItems.number(plan.mallDistance())), 12, false);
      ui.text("sale-percent", UiPage.mini("<white>Sale fee in % <gray>(empty = global value)"),
              initial(submitted, "sale-percent", plan.salePercentage() == null ? "" : plan.salePercentage().toPlainString()), 12, false);
      ui.text("warps", UiPage.mini("<white>Player warps <gray>(0 = none, -1 = unlimited)"), initial(submitted, "warps", String.valueOf(plan.warps())), 8, false);
      ui.text("claims", UiPage.mini("<white>Claim chunks <gray>(0 = none, -1 = unlimited)"), initial(submitted, "claims", String.valueOf(plan.claims())), 8, false);
    } else {
      ui.text("max-per-player", UiPage.mini("<white>Max per player <gray>(0 = unlimited)"),
              initial(submitted, "max-per-player", String.valueOf(plan.maxPerPlayer())), 8, false);
    }
    ui.text("priority", UiPage.mini("<white>Priority <gray>(sort order; higher subscription = upgrade)"),
            initial(submitted, "priority", String.valueOf(plan.priority())), 8, false);
    ui.bool("delete", UiPage.mini("<red>Delete this plan <gray>(asks to confirm)"), false);

    ui.form("Save", values -> save(player, planId, values));
    ui.back("<yellow>Back", () -> openList(player));
    plugin.ui().show(player, ui);
  }

  private void save(final Player player, final String planId, final Map<String, String> values) {

    if(denied(player)) {
      return;
    }
    final Plan original = plugin.plans().get(planId);
    if(original == null) {
      openList(player);
      return;
    }
    final Plan working = original.copy();
    final List<String> errors = apply(working, values);
    if(!errors.isEmpty()) {
      plugin.send(player, "form-invalid", Placeholder.unparsed("reason", String.join("; ", errors)));
      openEdit(player, planId, values);
      return;
    }
    plugin.plans().put(working);
    plugin.send(player, "editor-saved", Placeholder.unparsed("id", planId));
    if("true".equals(values.get("delete"))) {
      openDelete(player, planId);
    } else {
      openList(player);
    }
  }

  /** Applies the submitted values to a copy of the plan. Returns one message per invalid field. */
  private List<String> apply(final Plan plan, final Map<String, String> v) {

    final List<String> errors = new ArrayList<>();
    final boolean subscription = plan.kind() == Plan.Kind.SUBSCRIPTION;

    field(errors, "name", () -> {
      final String name = text(v, "name");
      if(!name.isEmpty()) {
        plan.setName(name);
      }
    });
    field(errors, "description", () -> {
      final String raw = text(v, "description");
      plan.setDescription(raw.equalsIgnoreCase("none") ? List.of()
                                                       : Arrays.stream(raw.split("\\r?\\n|\\|")).map(String::trim).filter(line -> !line.isEmpty()).toList());
    });
    field(errors, "icon", () -> {
      final Material material = Material.matchMaterial(text(v, "icon").toLowerCase(Locale.ROOT).replace(' ', '_'));
      if(material == null || !material.isItem() || material.isAir()) {
        throw new IllegalArgumentException("unknown item");
      }
      plan.setIcon(material);
    });
    plan.setEnabled("true".equals(v.get("enabled")));
    field(errors, "price", () -> {
      final BigDecimal price = decimal(text(v, "price"));
      if(price.signum() < 0) {
        throw new IllegalArgumentException("must not be negative");
      }
      plan.setPrice(price);
    });
    field(errors, "duration", () -> plan.setDurationMillis(Durations.parse(text(v, "duration"))));
    field(errors, "permission", () -> {
      final String permission = text(v, "permission");
      plan.setPermission(permission.equalsIgnoreCase("none") ? "" : permission);
    });
    field(errors, "slots", () -> plan.setPublishSlots(integer(text(v, "slots"))));
    if(subscription) {
      field(errors, "malls", () -> plan.setMalls(integer(text(v, "malls"))));
      field(errors, "shops-per-mall", () -> plan.setShopsPerMall(integer(text(v, "shops-per-mall"))));
      field(errors, "distance", () -> plan.setMallDistance(decimal(text(v, "distance")).doubleValue()));
      field(errors, "warps", () -> plan.setWarps(integer(text(v, "warps"))));
      field(errors, "claims", () -> plan.setClaims(integer(text(v, "claims"))));
      field(errors, "sale-percent", () -> {
        final String raw = text(v, "sale-percent");
        plan.setSalePercentage(raw.isEmpty() || raw.equalsIgnoreCase("default") ? null : decimal(raw));
      });
    } else {
      field(errors, "max-per-player", () -> plan.setMaxPerPlayer(integer(text(v, "max-per-player"))));
    }
    field(errors, "priority", () -> plan.setPriority(integer(text(v, "priority"))));
    return errors;
  }

  private static void field(final List<String> errors, final String name, final Runnable apply) {

    try {
      apply.run();
    } catch(final IllegalArgumentException ex) {
      errors.add(name + ": " + ex.getMessage());
    }
  }

  private static String text(final Map<String, String> values, final String key) {

    final String value = values.get(key);
    return value == null ? "" : value.trim();
  }

  private static BigDecimal decimal(final String raw) {

    try {
      return new BigDecimal(raw.trim().replace(',', '.'));
    } catch(final NumberFormatException ex) {
      throw new IllegalArgumentException("must be a number");
    }
  }

  private static int integer(final String raw) {

    try {
      return Integer.parseInt(raw.trim());
    } catch(final NumberFormatException ex) {
      throw new IllegalArgumentException("must be a whole number");
    }
  }

  // ---------------------------------------------------------------- create / delete

  private void openCreate(final Player player, final Plan.Kind kind) {

    if(denied(player)) {
      return;
    }
    final UiPage ui = new UiPage(UiPage.mini("<dark_red>New " + (kind == Plan.Kind.LICENSE ? "license" : "subscription")));
    ui.line("<gray>Choose a short id: 2-32 characters, a-z, 0-9, - and _. It cannot be changed later.");
    ui.text("id", UiPage.mini("<white>Plan id"), "", 32, false);
    ui.form("Create", values -> create(player, kind, text(values, "id")));
    ui.back("<yellow>Cancel", () -> openList(player));
    plugin.ui().show(player, ui);
  }

  private void create(final Player player, final Plan.Kind kind, final String rawId) {

    if(denied(player)) {
      return;
    }
    final String id = rawId.toLowerCase(Locale.ROOT);
    if(!Plan.ID.matcher(id).matches()) {
      plugin.send(player, "editor-id-invalid");
      openCreate(player, kind);
      return;
    }
    if(plugin.plans().get(id) != null) {
      plugin.send(player, "editor-id-taken", Placeholder.unparsed("id", id));
      openCreate(player, kind);
      return;
    }
    final Plan plan = new Plan(id, kind);
    plan.setPrice(kind == Plan.Kind.LICENSE ? new BigDecimal("50000") : new BigDecimal("5000"));
    plan.setIcon(kind == Plan.Kind.LICENSE ? Material.PAPER : Material.CLOCK);
    plan.setName("<gold>" + id);
    plan.setEnabled(false);
    plugin.plans().put(plan);
    plugin.send(player, "editor-created", Placeholder.unparsed("id", id));
    openEdit(player, id, null);
  }

  private void openDelete(final Player player, final String planId) {

    if(denied(player)) {
      return;
    }
    final UiPage ui = new UiPage(UiPage.mini("<dark_red>Delete " + UiPage.esc(planId) + "?"));
    ui.line("<gray>Held by <white>" + plugin.licenses().holders(planId) + "<gray> purchases. Holders keep nothing from a deleted plan.");
    ui.button("<red>Yes, delete it", null, () -> {
      if(denied(player)) {
        return;
      }
      plugin.plans().remove(planId);
      plugin.send(player, "editor-deleted", Placeholder.unparsed("id", planId));
      openList(player);
    });
    ui.back("<green>No, keep it", () -> openEdit(player, planId, null));
    plugin.ui().show(player, ui);
  }
}
