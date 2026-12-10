package io.github.christian8799.lgamarket;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Builds the menu items for plans and the player status; shared by the player menu, the editor and the commands.
 */
final class PlanItems {

  private PlanItems() {
  }

  static Component line(final String miniMessage, final TagResolver... resolvers) {

    return MiniMessage.miniMessage().deserialize(FeeService.plain(miniMessage), resolvers).decoration(TextDecoration.ITALIC, false);
  }

  static String number(final double value) {

    return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
  }

  /** The placeholders available in the lore templates of config.yml. */
  static TagResolver[] placeholders(final LgaMarketPlugin plugin, final Plan plan) {

    final BigDecimal sale = plugin.settings().feeMode().hasPercentage()
                            ? (plan.salePercentage() != null ? plan.salePercentage() : plugin.settings().percentage())
                            : BigDecimal.ZERO;
    return new TagResolver[] {
        Placeholder.parsed("name", plan.name()),
        Placeholder.unparsed("price", plugin.fees().format(plan.price(), null)),
        Placeholder.unparsed("duration", Durations.format(plan.durationMillis())),
        Placeholder.unparsed("slots", Plan.count(plan.publishSlots())),
        Placeholder.unparsed("malls", Plan.count(plan.malls())),
        Placeholder.unparsed("warps", Plan.count(plan.warps())),
        Placeholder.unparsed("claims", Plan.count(plan.claims())),
        Placeholder.unparsed("shops-per-mall", Plan.count(plan.shopsPerMall())),
        Placeholder.unparsed("distance", plan.mallDistance() <= 0 ? "-" : number(plan.mallDistance())),
        Placeholder.unparsed("sale-percent", sale.stripTrailingZeros().toPlainString() + "%")
    };
  }

  /** A plan as an item: icon, name, description, the lore template of its kind, then extra lines. */
  static ItemStack planItem(final LgaMarketPlugin plugin, final Plan plan, final List<Component> extra) {

    final ItemStack item = new ItemStack(plan.icon());
    final ItemMeta meta = item.getItemMeta();
    if(meta == null) {
      return item;
    }
    meta.displayName(line(plan.name()));
    final List<Component> lore = new ArrayList<>();
    for(final String text : plan.description()) {
      lore.add(line(text));
    }
    if(!plan.description().isEmpty()) {
      lore.add(Component.empty());
    }
    final TagResolver[] resolvers = placeholders(plugin, plan);
    final Settings.LicenseSettings cfg = plugin.settings().license();
    for(final String template : plan.kind() == Plan.Kind.LICENSE ? cfg.loreLicense() : cfg.loreSubscription()) {
      lore.add(line(template, resolvers));
    }
    if(!extra.isEmpty()) {
      lore.add(Component.empty());
      lore.addAll(extra);
    }
    meta.lore(lore);
    meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
    item.setItemMeta(meta);
    return item;
  }

  static ItemStack button(final Material material, final String name, final String... lore) {

    final ItemStack item = new ItemStack(material);
    final ItemMeta meta = item.getItemMeta();
    meta.displayName(line(name));
    if(lore.length > 0) {
      final List<Component> lines = new ArrayList<>();
      for(final String text : lore) {
        lines.add(line(text));
      }
      meta.lore(lines);
    }
    meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
    item.setItemMeta(meta);
    return item;
  }

  static ItemStack filler() {

    final ItemStack item = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
    final ItemMeta meta = item.getItemMeta();
    meta.displayName(Component.empty());
    item.setItemMeta(meta);
    return item;
  }

  /** The player's current slots, subscription, licenses and mall limits. Texts come from config.yml (gui-status-*). */
  static List<Component> statusLines(final LgaMarketPlugin plugin, final UUID id) {

    final LicenseService service = plugin.licenses();
    final LicenseService.Entitlements e = service.entitlements(id);
    final List<Component> lines = new ArrayList<>();
    final String total = e.publishSlots() == Integer.MAX_VALUE ? "unlimited" : String.valueOf(e.publishSlots());
    lines.add(plugin.text("gui-status-slots", Placeholder.unparsed("used", String.valueOf(service.usedSlots(id))),
                          Placeholder.unparsed("total", total)));
    if(e.subscription() != null) {
      lines.add(plugin.text("gui-status-subscription", Placeholder.parsed("plan", e.subscription().name()),
                            Placeholder.unparsed("time", Durations.formatRemaining(e.subscriptionExpires() - System.currentTimeMillis())),
                            Placeholder.unparsed("renew", e.autoRenew() ? "on" : "off")));
    } else {
      lines.add(plugin.text("gui-status-no-subscription"));
    }
    lines.add(plugin.text("gui-status-licenses", Placeholder.unparsed("count", String.valueOf(e.activeLicenses()))));
    lines.add(plugin.text("gui-status-malls", Placeholder.unparsed("malls", e.maxMalls() == 0 ? "unlimited" : String.valueOf(e.maxMalls())),
                          Placeholder.unparsed("shops", e.maxShopsPerMall() == 0 ? "unlimited" : String.valueOf(e.maxShopsPerMall())),
                          Placeholder.unparsed("distance", number(e.maxDistance()))));
    if(plugin.permissions().enabled(PlanPermissions.Limit.CLAIMS)) {
      final int used = plugin.claims().guard().totalChunks(id);
      lines.add(plugin.text("gui-status-claims", Placeholder.unparsed("claims", e.claims() < 0 ? "unlimited" : e.claims() == 0 ? "none" : String.valueOf(e.claims())),
                            Placeholder.unparsed("used", String.valueOf(used))));
    }
    if(plugin.permissions().enabled(PlanPermissions.Limit.WARPS)) {
      lines.add(plugin.text("gui-status-warps", Placeholder.unparsed("warps", e.warps() < 0 ? "unlimited" : e.warps() == 0 ? "none" : String.valueOf(e.warps()))));
    }
    final LicenseAccount account = plugin.licenseStorage().get(id);
    if(account != null && account.graceUntil() > System.currentTimeMillis()) {
      lines.add(plugin.text("gui-status-grace", Placeholder.unparsed("time",
                                                                      Durations.formatRemaining(account.graceUntil() - System.currentTimeMillis()))));
    }
    return lines;
  }
}
