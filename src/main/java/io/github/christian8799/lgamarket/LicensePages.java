package io.github.christian8799.lgamarket;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The license and subscription shop as dialog / Bedrock form pages: status, plan list, plan details with a buy button,
 * and the auto-renew switch. Purchases go through LicenseService, exactly like the inventory menu.
 */
final class LicensePages {

  private final LgaMarketPlugin plugin;

  LicensePages(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  void open(final Player player) {

    if(!plugin.licenses().enabled()) {
      plugin.send(player, "license-disabled");
      return;
    }
    final UiPage ui = new UiPage(MiniMessage.miniMessage().deserialize(plugin.settings().license().guiTitle(),
                                                                       Placeholder.unparsed("page", "1"),
                                                                       Placeholder.unparsed("pages", "1")));
    for(final Component line : PlanItems.statusLines(plugin, player.getUniqueId())) {
      ui.line(line);
    }

    int planButtons = 0;
    for(final Plan plan : plugin.plans().all()) {
      if(!plan.enabled()) {
        continue;
      }
      final String planId = plan.id();
      ui.button(label(plan), Component.join(JoinConfiguration.newlines(), detailLines(player, plan)), () -> openPlan(player, planId));
      planButtons++;
    }
    if(planButtons == 0) {
      ui.line("<yellow>No plans are available right now.");
    }

    final LicenseService.Entitlements entitlements = plugin.licenses().entitlements(player.getUniqueId());
    if(entitlements.subscription() != null) {
      final boolean on = entitlements.autoRenew();
      ui.button(on ? "<green>Auto-renew: on" : "<red>Auto-renew: off", "<gray>Click to turn " + (on ? "off" : "on"), () -> {
        plugin.licenses().setAutoRenew(player.getUniqueId(), !on);
        open(player);
      });
    }
    if(player.hasPermission("lgamarket.admin")) {
      ui.button("<red>Plan editor", "<gray>Create and edit licenses and subscriptions", () -> plugin.ui().openPlanEditor(player));
    }
    if(planButtons == 0 && entitlements.subscription() == null && !player.hasPermission("lgamarket.admin")) {
      ui.button("<gray>Refresh", null, () -> open(player));
    }
    plugin.ui().show(player, ui);
  }

  private Component label(final Plan plan) {

    final String period = plan.kind() == Plan.Kind.SUBSCRIPTION ? " <gray>/ " + Durations.format(plan.durationMillis()) : "";
    return UiPage.mini(plan.name() + "<reset> <dark_gray>|</dark_gray> <gold>" + UiPage.esc(plugin.fees().format(plan.price(), null)) + period);
  }

  /** Description, the lore template of the plan's kind (config.yml), and what the player already has. */
  private List<Component> detailLines(final Player player, final Plan plan) {

    final List<Component> lines = new ArrayList<>();
    for(final String text : plan.description()) {
      lines.add(PlanItems.line(text));
    }
    final TagResolver[] resolvers = PlanItems.placeholders(plugin, plan);
    final Settings.LicenseSettings cfg = plugin.settings().license();
    for(final String template : plan.kind() == Plan.Kind.LICENSE ? cfg.loreLicense() : cfg.loreSubscription()) {
      lines.add(PlanItems.line(template, resolvers));
    }
    lines.addAll(plugin.licenseMenu().planStatus(player, plan));
    return lines;
  }

  private void openPlan(final Player player, final String planId) {

    final Plan plan = plugin.plans().get(planId);
    if(plan == null || !plan.enabled()) {
      plugin.send(player, "purchase-unavailable");
      open(player);
      return;
    }
    final UiPage ui = new UiPage(PlanItems.line(plan.name()));
    ui.icon(new ItemStack(plan.icon()));
    for(final Component line : detailLines(player, plan)) {
      ui.line(line);
    }
    ui.button("<green>Buy for " + UiPage.esc(plugin.fees().format(plan.price(), null)), "<gray>The price is taken from your balance now",
              () -> buy(player, planId));
    ui.back("<yellow>Back", () -> open(player));
    plugin.ui().show(player, ui);
  }

  private void buy(final Player player, final String planId) {

    final Plan plan = plugin.plans().get(planId);
    if(plan == null) {
      plugin.send(player, "purchase-unavailable");
    } else {
      plugin.licenseMenu().report(player, plan, plugin.licenses().buy(player, plan));
    }
    open(player);
  }
}
