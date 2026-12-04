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

    getServer().getPluginManager().registerEvents(menu, this);
    getServer().getPluginManager().registerEvents(new ShopListener(this), this);

    final PluginCommand command = getCommand("ah");
    if(command != null) {
      final MarketCommand executor = new MarketCommand(this);
      command.setExecutor(executor);
      command.setTabCompleter(executor);
    }
    getLogger().info("LGAMarket enabled, " + storage.all().size() + " published shops and " + malls.all().size() + " malls loaded.");
  }

  @Override
  public void onDisable() {

    if(storage != null) {
      storage.saveNow();
    }
    if(malls != null) {
      malls.saveNow();
    }
  }

  /** Reloads config.yml. Previous settings remain active if loading fails. */
  public boolean reloadSettings() {

    try {
      reloadConfig();
      settings = Settings.load(getConfig());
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
}
