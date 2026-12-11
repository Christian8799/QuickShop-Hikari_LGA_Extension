package io.github.christian8799.lgamarket;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Picks the menu style per player and opens the menus.
 * <ul>
 *   <li>BEDROCK: native forms for Floodgate/Geyser players (gui.bedrock-forms).</li>
 *   <li>DIALOG (V2): Minecraft dialogs, if the player prefers V2 and their client supports them (1.21.6+).</li>
 *   <li>INVENTORY (V1): the classic inventory menus; also the safe fallback.</li>
 * </ul>
 * Menu content is built once as UiPage objects by MarketPages, LicensePages and EditorPages.
 */
final class UiRouter {

  enum Mode { INVENTORY, DIALOG, BEDROCK }

  /** Minecraft 1.21.6 (protocol 771) introduced dialogs. */
  private static final int DIALOG_PROTOCOL = 771;

  private final LgaMarketPlugin plugin;
  private final PlayerSettingsStore settings;
  private final SharedGuiSettings shared;
  private final DialogUi dialogs;
  private final MarketPages marketPages;
  private final LicensePages licensePages;
  private final EditorPages editorPages;

  UiRouter(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
    this.settings = new PlayerSettingsStore(plugin);
    this.shared = new SharedGuiSettings(plugin);
    this.dialogs = createDialogs();
    this.marketPages = new MarketPages(plugin);
    this.licensePages = new LicensePages(plugin);
    this.editorPages = new EditorPages(plugin);
  }

  /** Dialogs need Paper 1.21.6+. On older servers the classes are missing and V2 stays unavailable. */
  private DialogUi createDialogs() {

    try {
      Class.forName("io.papermc.paper.dialog.Dialog");
      final DialogUi ui = new DialogUi(plugin);
      plugin.getServer().getPluginManager().registerEvents(ui, plugin);
      return ui;
    } catch(final ClassNotFoundException | LinkageError ex) {
      plugin.getLogger().info("The Dialog API is not available on this server; V2 (dialog) menus are disabled.");
      return null;
    }
  }

  void saveNow() {

    settings.saveNow();
  }

  // ---------------------------------------------------------------- mode

  Mode modeOf(final Player player) {

    if(plugin.getConfig().getBoolean("gui.bedrock-forms", true) && BedrockForms.isBedrock(plugin, player)) {
      return Mode.BEDROCK;
    }
    if(versionOf(player.getUniqueId()) == GuiVersion.V2 && supportsDialogs(player)) {
      return Mode.DIALOG;
    }
    return Mode.INVENTORY;
  }

  /**
   * The menu style of a player. With ThatsABan installed, its /playersettings choice counts for both plugins; a player who
   * never chose there falls back to a choice made here, then to gui.default-version.
   */
  private GuiVersion versionOf(final UUID playerId) {

    if(shared.active()) {
      final java.util.Optional<GuiVersion> theirs = shared.guiVersion(playerId);
      if(theirs.isPresent()) {
        return theirs.get();
      }
    }
    return settings.guiVersion(playerId);
  }

  /**
   * True if this player's client can show dialogs. With ViaVersion the negotiated protocol is checked; without it,
   * a direct connection uses the server's protocol, which supports dialogs. Any failure means "no".
   */
  boolean supportsDialogs(final Player player) {

    if(dialogs == null) {
      return false;
    }
    if(plugin.getServer().getPluginManager().isPluginEnabled("ViaVersion")) {
      try {
        final Class<?> via = Class.forName("com.viaversion.viaversion.api.Via");
        final Object api = via.getMethod("getAPI").invoke(null);
        final Class<?> apiType = Class.forName("com.viaversion.viaversion.api.ViaAPI");
        final Object protocol = apiType.getMethod("getPlayerVersion", UUID.class).invoke(api, player.getUniqueId());
        return protocol instanceof Number number && number.intValue() >= DIALOG_PROTOCOL;
      } catch(final ReflectiveOperationException | LinkageError ex) {
        plugin.getLogger().fine("Could not determine the client protocol through ViaVersion; using V1.");
        return false;
      }
    }
    return true;
  }

  /** Shows a page as a dialog or a Bedrock form, depending on the player. Not for INVENTORY players. */
  void show(final Player player, final UiPage page) {

    final Mode mode = modeOf(player);
    if(mode == Mode.BEDROCK) {
      showBedrock(player, page);
    } else if(mode == Mode.DIALOG) {
      dialogs.show(player, page);
    }
  }

  private void showBedrock(final Player player, final UiPage page) {

    final String title = UiText.legacy(page.title());
    if(page.isForm()) {
      BedrockForms.showCustom(plugin, player, title, UiText.legacy(page.body()), page.fields(), page.onSubmit());
      return;
    }
    final List<BedrockForms.Action> actions = new ArrayList<>();
    for(final UiPage.Button button : page.buttons()) {
      actions.add(new BedrockForms.Action(UiText.legacy(button.label()), button.action()));
    }
    if(page.back() != null) {
      actions.add(new BedrockForms.Action(UiText.legacy(page.back().label()), page.back().action()));
    }
    BedrockForms.showSimple(plugin, player, title, UiText.legacy(page.body()), actions);
  }

  // ---------------------------------------------------------------- entry points

  void openMarket(final Player player, final MarketMenu.Filter filter) {

    if(modeOf(player) == Mode.INVENTORY) {
      plugin.menu().open(player, filter, 1);
    } else {
      marketPages.open(player, filter, 1);
    }
  }

  void openLicenses(final Player player) {

    if(modeOf(player) == Mode.INVENTORY) {
      plugin.licenseMenu().open(player, 1);
    } else {
      licensePages.open(player);
    }
  }

  /** Opens the shop action editor for a shop. Players on inventory menus get a text list instead. */
  void openActions(final Player player, final long shopId) {

    if(modeOf(player) == Mode.INVENTORY) {
      plugin.actionPages().sendText(player, shopId);
    } else {
      plugin.actionPages().open(player, shopId);
    }
  }

  void openPlanEditor(final Player player) {

    if(!player.hasPermission("lgamarket.admin")) {
      plugin.send(player, "no-permission");
      return;
    }
    if(modeOf(player) == Mode.INVENTORY) {
      plugin.planEditor().openList(player, 1);
    } else {
      editorPages.openList(player);
    }
  }

  /** /shop settings: choose between V1 and V2. Works for every player; Bedrock players only set their Java preference. */
  void openSettings(final Player player) {

    if(shared.openSettings(player)) {
      return; // ThatsABan's /playersettings is the one place to choose
    }
    final boolean bedrock = modeOf(player) == Mode.BEDROCK;
    if(!bedrock && !supportsDialogs(player)) {
      plugin.send(player, "gui-dialogs-unsupported");
      return;
    }
    final GuiVersion current = versionOf(player.getUniqueId());
    final UiPage page = new UiPage(UiPage.mini("<dark_green>Menu style"));
    page.line("<gray>Choose how menus are shown.");
    page.line("<aqua>Current: <white>" + (current == GuiVersion.V1 ? "V1 - inventory menus" : "V2 - dialogs"));
    if(bedrock) {
      page.line("<gray>Bedrock always uses native forms. This only sets your preference for Java Edition.");
    }
    page.button("<white>V1 - Inventory menus", "<gray>The classic chest-style menus", () -> select(player, GuiVersion.V1));
    page.button("<green>V2 - Dialogs", "<gray>Windows with buttons and input fields", () -> select(player, GuiVersion.V2));
    page.back("<yellow>Close", () -> { });
    if(bedrock) {
      showBedrock(player, page);
    } else {
      dialogs.show(player, page);
    }
  }

  /** Sets the preference; used by /shop settings v1|v2 and the settings screen. */
  void select(final Player player, final GuiVersion version) {

    if(shared.active()) {
      // The style lives in ThatsABan. Writing it here would be overwritten by ThatsABan, so send the player there.
      if(shared.openSettings(player)) {
        plugin.send(player, "gui-settings-shared");
        return;
      }
    }
    final boolean bedrock = modeOf(player) == Mode.BEDROCK;
    if(version == GuiVersion.V2 && !bedrock && !supportsDialogs(player)) {
      plugin.send(player, "gui-dialogs-unsupported");
      return;
    }
    settings.setGuiVersion(player.getUniqueId(), version);
    plugin.send(player, "gui-version-set", Placeholder.unparsed("version", version.name()));
  }
}
