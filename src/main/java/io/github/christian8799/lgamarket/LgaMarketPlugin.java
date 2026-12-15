package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.QuickShopAPI;
import com.ghostchu.quickshop.api.shop.Shop;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * LGAMarket – a two-tier shop system for QuickShop-Hikari:
 * private shops (free, local visibility) and published shops (fee-based listing in the central marketplace).
 */
@SuppressWarnings("rawtypes")
public final class LgaMarketPlugin extends JavaPlugin {

  private volatile Settings settings;
  private MarketStorage storage;
  private MallStorage malls;
  private FeeService fees;
  private MarketMenu menu;
  private MallService mallService;
  private PlanRegistry plans;
  private LicenseStorage licenseStorage;
  private LicenseService licenses;
  private LicenseMenu licenseMenu;
  private PlanEditorMenu planEditor;
  private ChatPrompts prompts;
  private UiRouter ui;
  private PlanPermissions permissions;
  private ClaimService claims;
  private ShopActionStorage actionStorage;
  private ShopActionService actions;
  private ActionPages actionPages;
  private AutoUpdater updater;
  private ShopStudio studio;
  private ShopCommand shopCommand;

  @Override
  public void onEnable() {

    saveDefaultConfig();
    try {
      settings = Settings.load(getConfig());
    } catch(final RuntimeException ex) {
      getLogger().log(Level.SEVERE, "Invalid config.yml – disabling plugin.", ex);
      getServer().getPluginManager().disablePlugin(this);
      return;
    }

    storage = new MarketStorage(this);
    storage.load();
    malls = new MallStorage(this);
    malls.load();
    fees = new FeeService(this);
    menu = new MarketMenu(this);
    mallService = new MallService(this);
    plans = new PlanRegistry(this);
    plans.load();
    licenseStorage = new LicenseStorage(this);
    licenseStorage.load();
    licenses = new LicenseService(this);
    permissions = new PlanPermissions(this);
    claims = new ClaimService(this);
    actionStorage = new ShopActionStorage(this);
    actionStorage.load();
    actions = new ShopActionService(this, actionStorage);
    actionPages = new ActionPages(this);
    updater = new AutoUpdater(this);
    studio = new ShopStudio(this);
    licenseMenu = new LicenseMenu(this);
    planEditor = new PlanEditorMenu(this);
    prompts = new ChatPrompts(this);
    ui = new UiRouter(this);

    getServer().getPluginManager().registerEvents(menu, this);
    getServer().getPluginManager().registerEvents(new ShopListener(this), this);
    getServer().getPluginManager().registerEvents(licenseMenu, this);
    getServer().getPluginManager().registerEvents(permissions, this);
    getServer().getPluginManager().registerEvents(updater, this);
    getServer().getPluginManager().registerEvents(new ShopActionListener(this, actions), this);
    getServer().getPluginManager().registerEvents(planEditor, this);
    getServer().getPluginManager().registerEvents(prompts, this);
    getServer().getPluginManager().registerEvents(new LicenseListener(this), this);
    getServer().getScheduler().runTaskTimer(this, licenses::tick, 20L * 30, 20L * 60);

    final PluginCommand command = getCommand("ah");
    if(command != null) {
      final MarketCommand executor = new MarketCommand(this);
      command.setExecutor(executor);
      command.setTabCompleter(executor);
    }
    final PluginCommand shopCommand = getCommand("shop");
    if(shopCommand != null) {
      final ShopCommand shopExecutor = new ShopCommand(this);
      this.shopCommand = shopExecutor;
      shopCommand.setExecutor(shopExecutor);
      shopCommand.setTabCompleter(shopExecutor);
    }
    studio.registerPermissions();
    studio.registerBehaviors();
    getServer().getScheduler().runTask(this, () -> {
      permissions.checkPlugins();
      claims.registerEvents();
    });
    getServer().getScheduler().runTaskTimer(this, claims::reconcile, 20L * 60, 20L * 60);
    if(updater.enabled()) {
      updater.checkInBackground();
      final long hours = getConfig().getLong("updater.check-interval-hours", 24L);
      if(hours > 0) {
        final long ticks = Math.min(hours, 24L * 30) * 60L * 60L * 20L;
        getServer().getScheduler().runTaskTimer(this, () -> {
          if(updater.enabled()) {
            updater.checkInBackground();
          }
        }, ticks, ticks);
      }
    }
    getLogger().info("LGAMarket enabled, " + storage.all().size() + " published shops, " + malls.all().size() + " malls and "
                     + plans.all().size() + " plans loaded (licenses " + (settings.license().enabled() ? "enabled" : "disabled") + ").");
  }

  @Override
  public void onDisable() {

    if(storage != null) {
      storage.saveNow();
    }
    if(malls != null) {
      malls.saveNow();
    }
    if(plans != null) {
      plans.saveNow();
    }
    if(licenseStorage != null) {
      licenseStorage.saveNow();
    }
    if(ui != null) {
      ui.saveNow();
    }
    if(permissions != null) {
      permissions.clearAll();
    }
    if(actions != null) {
      actions.shutdown();
    }
    if(studio != null) {
      studio.shutdown();
    }
    if(actionStorage != null) {
      actionStorage.saveNow();
    }
  }

  /** Reloads config.yml. Previous settings remain active if loading fails. */
  public boolean reloadSettings() {

    try {
      reloadConfig();
      settings = Settings.load(getConfig());
      plans.load();
      permissions.reset();
      studio.registerPermissions();
      return true;
    } catch(final RuntimeException ex) {
      getLogger().log(Level.WARNING, "Could not reload config.yml", ex);
      return false;
    }
  }

  /** Returns the number of currently published shops owned by the player. */
  public int countPublishedBy(final UUID owner) {

    int count = 0;
    for(final MarketStorage.Entry entry : storage.all()) {
      final Shop shop = QuickShopAPI.getInstance().getShopManager().getShop(entry.shopId());
      if(shop != null && owner.equals(shop.getOwner().getUniqueId())) {
        count++;
      }
    }
    return count;
  }

  public Component message(final String key, final TagResolver... resolvers) {

    final Map<String, String> messages = settings.messages();
    return MiniMessage.miniMessage().deserialize(messages.getOrDefault("prefix", "") + messages.getOrDefault(key, key), resolvers);
  }

  public void send(final CommandSender to, final String key, final TagResolver... resolvers) {

    to.sendMessage(message(key, resolvers));
  }

  /** Like message(), but without the chat prefix and without italics: for menu text. */
  public Component text(final String key, final TagResolver... resolvers) {

    return MiniMessage.miniMessage().deserialize(settings.messages().getOrDefault(key, key), resolvers)
                      .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false);
  }

  public Settings settings() {

    return settings;
  }

  public MarketStorage storage() {

    return storage;
  }

  public MallStorage malls() {

    return malls;
  }

  public MallService mallService() {

    return mallService;
  }

  public FeeService fees() {

    return fees;
  }

  public MarketMenu menu() {

    return menu;
  }

  public PlanRegistry plans() {

    return plans;
  }

  public LicenseStorage licenseStorage() {

    return licenseStorage;
  }

  public LicenseService licenses() {

    return licenses;
  }

  public LicenseMenu licenseMenu() {

    return licenseMenu;
  }

  public PlanEditorMenu planEditor() {

    return planEditor;
  }

  public ChatPrompts prompts() {

    return prompts;
  }

  UiRouter ui() {

    return ui;
  }

  PlanPermissions permissions() {

    return permissions;
  }

  ClaimService claims() {

    return claims;
  }

  ShopStudio studio() {

    return studio;
  }

  ShopCommand shopCommand() {

    return shopCommand;
  }

  AutoUpdater updater() {

    return updater;
  }

  ShopActionService actions() {

    return actions;
  }

  ActionPages actionPages() {

    return actionPages;
  }
}
