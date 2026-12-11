package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.shop.Shop;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.Locale;

/**
 * The shop action editor as dialog / Bedrock form pages: list of actions, add door / redstone / dispenser / message /
 * command, edit, test, remove, and the chance and cooldown of the shop. Players on inventory menus get a text list.
 */
@SuppressWarnings("rawtypes")
final class ActionPages {

  private final LgaMarketPlugin plugin;

  ActionPages(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  /** The shop if the player may configure it, otherwise null (the player is told why). */
  private Shop allowed(final Player player, final long shopId) {

    final ShopActionService service = plugin.actions();
    if(!service.enabled()) {
      plugin.send(player, "actions-disabled");
      return null;
    }
    final Shop shop = service.shop(shopId);
    if(shop == null) {
      plugin.send(player, "actions-shop-missing");
      return null;
    }
    if(!service.canConfigure(player, shop)) {
      plugin.send(player, "actions-not-allowed");
      return null;
    }
    return shop;
  }

  /** Text version for players without dialogs or forms. */
  void sendText(final Player player, final long shopId) {

    if(allowed(player, shopId) == null) {
      return;
    }
    final ShopActionConfig config = plugin.actions().storage().getOrCreate(shopId);
    plugin.send(player, "actions-header", Placeholder.unparsed("chance", PlanItems.number(config.chance())),
                Placeholder.unparsed("cooldown", String.valueOf(config.cooldownSeconds())));
    if(config.actions().isEmpty()) {
      plugin.send(player, "actions-empty");
    }
    int index = 1;
    for(final ShopAction action : config.actions()) {
      plugin.send(player, "actions-line", Placeholder.unparsed("index", String.valueOf(index++)), Placeholder.unparsed("description", action.describe()));
    }
    plugin.send(player, "actions-help");
  }

  void open(final Player player, final long shopId) {

    final Shop shop = allowed(player, shopId);
    if(shop == null) {
      return;
    }
    final ShopActionService service = plugin.actions();
    final ShopActionConfig config = service.storage().getOrCreate(shopId);
    final UiPage ui = new UiPage(UiPage.mini("<dark_green>Shop actions"));
    final ItemStack icon = shop.getItem().clone();
    icon.setAmount(1);
    ui.icon(icon);
    ui.line("<gray>What happens when somebody buys from this shop.");
    ui.line("<gray>Chance: <white>" + PlanItems.number(config.chance()) + "% <gray>| Cooldown: <white>" + config.cooldownSeconds() + "s <gray>| Actions: <white>"
            + config.actions().size() + "/" + service.maxActions());

    for(int i = 0; i < config.actions().size(); i++) {
      final int index = i;
      ui.button("<white>" + (i + 1) + ". " + UiPage.esc(config.actions().get(i).describe()), null, () -> openAction(player, shopId, index));
    }
    if(config.actions().size() < service.maxActions()) {
      ui.button("<green>+ Door or gate", "<gray>Opens a door, trapdoor or fence gate for a few seconds", () -> select(player, shopId, ShopAction.Type.DOOR));
      ui.button("<green>+ Redstone (lever, button, lamp)", "<gray>Switches it on for a moment: rides, machines, lights",
                () -> select(player, shopId, ShopAction.Type.POWER));
      ui.button("<green>+ Dispenser or dropper", "<gray>Fires it once: prizes, tickets, casino payouts", () -> select(player, shopId, ShopAction.Type.DISPENSE));
      ui.button("<green>+ Message", "<gray>Shows the buyer a message", () -> openText(player, shopId, ShopAction.Type.MESSAGE));
      if(player.hasPermission("lgamarket.admin") && plugin.getConfig().getBoolean("shop-actions.allow-commands", true)) {
        ui.button("<red>+ Command (admin)", "<gray>Runs a console command, see %player% %uuid% %shop% %owner%", () -> openText(player, shopId, ShopAction.Type.COMMAND));
      }
    }
    ui.button("<aqua>Chance and cooldown", "<gray>Lottery style shops: fire only sometimes", () -> openSettings(player, shopId));
    ui.back("<yellow>Close", () -> { });
    plugin.ui().show(player, ui);
  }

  private void select(final Player player, final long shopId, final ShopAction.Type type) {

    if(allowed(player, shopId) == null) {
      return;
    }
    plugin.actions().startSelection(player, shopId, type, plugin.actions().defaultSeconds(type));
    plugin.send(player, "actions-select", Placeholder.unparsed("type", type.name().toLowerCase(Locale.ROOT)));
  }

  private void openAction(final Player player, final long shopId, final int index) {

    if(allowed(player, shopId) == null) {
      return;
    }
    final List<ShopAction> actions = plugin.actions().storage().getOrCreate(shopId).actions();
    if(index < 0 || index >= actions.size()) {
      open(player, shopId);
      return;
    }
    final ShopAction action = actions.get(index);
    final UiPage ui = new UiPage(UiPage.mini("<dark_green>Action " + (index + 1)));
    ui.line("<white>" + UiPage.esc(action.describe()));
    if(action.type().timed() || !action.type().needsBlock()) {
      ui.button("<aqua>Edit", null, () -> openEdit(player, shopId, index));
    }
    ui.button("<green>Test it now", "<gray>Runs this action once without a purchase", () -> {
      final Shop shop = allowed(player, shopId);
      if(shop != null && index < actions.size()) {
        plugin.actions().test(player, actions.get(index), shop);
        plugin.send(player, "actions-test-ran");
      }
      openAction(player, shopId, index);
    });
    ui.button("<red>Remove", null, () -> {
      if(allowed(player, shopId) != null && index < actions.size()) {
        actions.remove(index);
        plugin.actions().storage().saveAsync();
        plugin.send(player, "actions-removed");
      }
      open(player, shopId);
    });
    ui.back("<yellow>Back", () -> open(player, shopId));
    plugin.ui().show(player, ui);
  }

  private void openEdit(final Player player, final long shopId, final int index) {

    if(allowed(player, shopId) == null) {
      return;
    }
    final List<ShopAction> actions = plugin.actions().storage().getOrCreate(shopId).actions();
    if(index < 0 || index >= actions.size()) {
      open(player, shopId);
      return;
    }
    final ShopAction action = actions.get(index);
    final UiPage ui = new UiPage(UiPage.mini("<dark_green>Edit action " + (index + 1)));
    ui.line("<white>" + UiPage.esc(action.describe()));
    if(action.type().timed()) {
      ui.text("seconds", UiPage.mini("<white>Seconds <gray>(how long it stays on)"), String.valueOf(action.seconds()), 6, false);
    } else {
      ui.text("text", UiPage.mini(action.type() == ShopAction.Type.COMMAND ? "<white>Command" : "<white>Message <gray>(colors like <gold> work)"),
              action.text(), 240, false);
    }
    ui.form("Save", values -> {
      if(allowed(player, shopId) == null || index >= actions.size()) {
        return;
      }
      if(action.type().timed()) {
        try {
          action.setSeconds(plugin.actions().clampSeconds(Integer.parseInt(values.getOrDefault("seconds", "").trim())));
        } catch(final NumberFormatException ex) {
          plugin.send(player, "form-invalid", Placeholder.unparsed("reason", "seconds: must be a whole number"));
          openEdit(player, shopId, index);
          return;
        }
      } else {
        final String text = values.getOrDefault("text", "").trim();
        if(text.isEmpty() || (action.type() == ShopAction.Type.COMMAND && !player.hasPermission("lgamarket.admin"))) {
          plugin.send(player, "actions-not-allowed");
          return;
        }
        action.setText(action.type() == ShopAction.Type.COMMAND ? text.replaceFirst("^/+", "") : text);
      }
      plugin.actions().storage().saveAsync();
      openAction(player, shopId, index);
    });
    ui.back("<yellow>Cancel", () -> openAction(player, shopId, index));
    plugin.ui().show(player, ui);
  }

  private void openText(final Player player, final long shopId, final ShopAction.Type type) {

    if(allowed(player, shopId) == null) {
      return;
    }
    final UiPage ui = new UiPage(UiPage.mini(type == ShopAction.Type.COMMAND ? "<dark_red>New command action" : "<dark_green>New message action"));
    ui.line(type == ShopAction.Type.COMMAND ? "<gray>Console command without the slash. Placeholders: %player% %uuid% %shop% %owner%"
                                             : "<gray>Shown to the buyer after the purchase. <white><player></white> is the buyer's name.");
    ui.text("text", UiPage.mini(type == ShopAction.Type.COMMAND ? "<white>Command" : "<white>Message"), "", 240, false);
    ui.form("Add", values -> {
      plugin.actions().report(player, plugin.actions().addText(player, shopId, type, values.getOrDefault("text", "")), type);
      open(player, shopId);
    });
    ui.back("<yellow>Cancel", () -> open(player, shopId));
    plugin.ui().show(player, ui);
  }

  private void openSettings(final Player player, final long shopId) {

    if(allowed(player, shopId) == null) {
      return;
    }
    final ShopActionConfig config = plugin.actions().storage().getOrCreate(shopId);
    final UiPage ui = new UiPage(UiPage.mini("<dark_green>Chance and cooldown"));
    ui.line("<gray>Chance: how often the actions fire for a purchase (100 = always).");
    ui.line("<gray>Cooldown: seconds before the same buyer can trigger them again (0 = no limit).");
    ui.text("chance", UiPage.mini("<white>Chance in %"), PlanItems.number(config.chance()), 8, false);
    ui.text("cooldown", UiPage.mini("<white>Cooldown in seconds"), String.valueOf(config.cooldownSeconds()), 8, false);
    ui.form("Save", values -> {
      if(allowed(player, shopId) == null) {
        return;
      }
      try {
        final double chance = Double.parseDouble(values.getOrDefault("chance", "").trim().replace(',', '.'));
        final int cooldown = Integer.parseInt(values.getOrDefault("cooldown", "").trim());
        if(chance < 0 || chance > 100 || cooldown < 0) {
          throw new NumberFormatException();
        }
        config.setChance(chance);
        config.setCooldownSeconds(cooldown);
        plugin.actions().storage().saveAsync();
      } catch(final NumberFormatException ex) {
        plugin.send(player, "form-invalid", Placeholder.unparsed("reason", "chance must be 0-100 and cooldown a whole number of seconds"));
        openSettings(player, shopId);
        return;
      }
      open(player, shopId);
    });
    ui.back("<yellow>Cancel", () -> open(player, shopId));
    plugin.ui().show(player, ui);
  }
}
