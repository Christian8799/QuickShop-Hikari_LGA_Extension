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
 * LGAMarket – zweistufiges Shop-System für QuickShop-Hikari:
 * private Shops (kostenlos, nur in der Welt) und veröffentlichte Shops (gegen Gebühr im zentralen Marktplatz).
 */
@SuppressWarnings("rawtypes")
public final class LgaMarketPlugin extends JavaPlugin {

  private volatile Settings settings;
  private MarketStorage storage;
  private FeeService fees;
  private MarketMenu menu;

  @Override
  public void onEnable() {

    saveDefaultConfig();
    try {
      settings = Settings.load(getConfig());
    } catch(final RuntimeException ex) {
      getLogger().log(Level.SEVERE, "Ungültige config.yml – Plugin wird deaktiviert.", ex);
      getServer().getPluginManager().disablePlugin(this);
      return;
    }

    storage = new MarketStorage(this);
    storage.load();
    fees = new FeeService(this);
    menu = new MarketMenu(this);

    getServer().getPluginManager().registerEvents(menu, this);
    getServer().getPluginManager().registerEvents(new ShopListener(this), this);

    final PluginCommand command = getCommand("markt");
    if(command != null) {
      final MarketCommand executor = new MarketCommand(this);
      command.setExecutor(executor);
      command.setTabCompleter(executor);
    }
    getLogger().info("LGAMarket aktiv, " + storage.all().size() + " veröffentlichte Shops geladen.");
  }

  @Override
  public void onDisable() {

    if(storage != null) {
      storage.saveNow();
    }
  }

  /** Lädt die config.yml neu. Bei Fehlern bleiben die alten Einstellungen aktiv. */
  public boolean reloadSettings() {

    try {
      reloadConfig();
      settings = Settings.load(getConfig());
      return true;
    } catch(final RuntimeException ex) {
      getLogger().log(Level.WARNING, "config.yml konnte nicht neu geladen werden", ex);
      return false;
    }
  }

  /** Anzahl der veröffentlichten Shops, die aktuell dem Spieler gehören. */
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

  public FeeService fees() {

    return fees;
  }

  public MarketMenu menu() {

    return menu;
  }
}
