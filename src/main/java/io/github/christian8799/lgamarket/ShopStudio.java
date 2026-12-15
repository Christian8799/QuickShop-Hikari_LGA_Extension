package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.QuickShop;
import com.ghostchu.quickshop.api.QuickShopAPI;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The shop experience without chat input, on top of QuickShop's engine.
 * <p>
 * QuickShop decides what a click on a shop does through "interaction behaviors" mapped in its interaction.yml.
 * LGAMarket registers two of its own, LGA_TRADE and LGA_CONTROL. They show dialogs (Java 1.21.6+) or forms (Bedrock) to
 * create a shop, buy and sell with a quantity, and manage a shop, and they hand the actual work to QuickShop, so its
 * permissions, protection checks, limits, taxes and events all stay in charge. Players on inventory menus fall back to
 * QuickShop's own menus.
 */
final class ShopStudio {

  static final String TRADE_ID = "LGA_TRADE";
  static final String CONTROL_ID = "LGA_CONTROL";

  private static final Pattern LINE = Pattern.compile("^(\\s*)([A-Z_]+)(\\s*:\\s*)([A-Za-z_]+)(.*)$");

  private final LgaMarketPlugin plugin;
  private final StudioPages pages;
  private Permission playerPermission;

  ShopStudio(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
    this.pages = new StudioPages(plugin);
  }

  StudioPages pages() {

    return pages;
  }

  /** Adds LGA_TRADE and LGA_CONTROL to QuickShop. They only do something once interaction.yml points at them (/shop setup). */
  void registerBehaviors() {

    try {
      final var manager = QuickShopAPI.getInstance().getInteractionManager();
      manager.behavior(new StudioBehaviors.Trade(plugin));
      manager.behavior(new StudioBehaviors.Control(plugin));
    } catch(final RuntimeException | LinkageError ex) {
      plugin.getLogger().warning("Could not register the shop dialogs in QuickShop: " + ex.getClass().getSimpleName() + " " + ex.getMessage());
    }
  }

  /**
   * QuickShop only lets operators create shops until players are given its permission group quickshop.player. This adds
   * that group to everybody (shops.grant-quickshop-player). Individual players can still be denied in the permission plugin.
   */
  void registerPermissions() {

    final var manager = Bukkit.getPluginManager();
    if(playerPermission != null) {
      manager.removePermission(playerPermission);
      playerPermission = null;
    }
    if(!plugin.getConfig().getBoolean("shops.grant-quickshop-player", true)) {
      return;
    }
    playerPermission = new Permission("lgamarket.shopuser", "Gives everybody QuickShop's player permissions (quickshop.player)",
                                      PermissionDefault.TRUE, Map.of("quickshop.player", Boolean.TRUE));
    manager.addPermission(playerPermission);
  }

  void shutdown() {

    if(playerPermission != null) {
      Bukkit.getPluginManager().removePermission(playerPermission);
      playerPermission = null;
    }
  }

  // ---------------------------------------------------------------- /shop setup

  private static Map<String, String> mapping(final String trade, final String control, final String sneakTrade, final String sneakControl) {

    final Map<String, String> map = new LinkedHashMap<>();
    map.put("STANDING_LEFT_CLICK_SIGN", trade);
    map.put("STANDING_RIGHT_CLICK_SIGN", control);
    map.put("STANDING_LEFT_CLICK_SHOPBLOCK", trade);
    map.put("STANDING_LEFT_CLICK_CONTAINER", trade);
    map.put("SNEAKING_LEFT_CLICK_SIGN", sneakTrade);
    map.put("SNEAKING_RIGHT_CLICK_SIGN", sneakControl);
    map.put("SNEAKING_LEFT_CLICK_SHOPBLOCK", sneakTrade);
    return map;
  }

  /** /shop setup [status|studio|menus|chat]: chooses how a click on a shop works, by editing QuickShop's interaction.yml. */
  void setup(final CommandSender sender, final String[] args) {

    if(!sender.hasPermission("lgamarket.admin")) {
      plugin.send(sender, "no-permission");
      return;
    }
    final Plugin quickShop = plugin.getServer().getPluginManager().getPlugin("QuickShop-Hikari");
    final File file = quickShop == null ? null : new File(quickShop.getDataFolder(), "interaction.yml");
    if(file == null || !file.isFile()) {
      plugin.send(sender, "setup-missing");
      return;
    }
    final String mode = args.length < 2 ? "status" : args[1].toLowerCase(Locale.ROOT);
    switch(mode) {
      case "status" -> status(sender, file);
      case "studio" -> apply(sender, file, mapping(TRADE_ID, CONTROL_ID, TRADE_ID, CONTROL_ID), "studio");
      case "menus" -> apply(sender, file, mapping("TRADE_UI", "CONTROL_PANEL_UI", "TRADE_UI", "CONTROL_PANEL_UI"), "menus");
      case "chat" -> apply(sender, file, mapping("TRADE_INTERACTION", "CONTROL_PANEL", "NONE", "NONE"), "chat");
      default -> plugin.send(sender, "setup-usage");
    }
  }

  private void status(final CommandSender sender, final File file) {

    try {
      final Map<String, String> values = new LinkedHashMap<>();
      for(final String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
        if(line.trim().startsWith("#")) {
          continue;
        }
        final Matcher matcher = LINE.matcher(line);
        if(matcher.matches()) {
          values.put(matcher.group(2), matcher.group(4));
        }
      }
      final String trade = values.getOrDefault("STANDING_LEFT_CLICK_SIGN", "?");
      final String control = values.getOrDefault("STANDING_RIGHT_CLICK_SIGN", "?");
      final String style = trade.equalsIgnoreCase(TRADE_ID) ? "LGAMarket dialogs and forms"
                           : trade.equalsIgnoreCase("TRADE_UI") ? "QuickShop menus"
                           : trade.equalsIgnoreCase("TRADE_INTERACTION") ? "QuickShop chat mode" : "custom";
      plugin.send(sender, "setup-status", Placeholder.unparsed("style", style), Placeholder.unparsed("trade", trade), Placeholder.unparsed("control", control));
    } catch(final IOException ex) {
      plugin.send(sender, "setup-failed", Placeholder.unparsed("reason", String.valueOf(ex.getMessage())));
    }
  }

  private void apply(final CommandSender sender, final File file, final Map<String, String> wanted, final String name) {

    try {
      final List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
      final List<String> result = new ArrayList<>();
      final Map<String, String> missing = new LinkedHashMap<>(wanted);
      for(final String line : lines) {
        final Matcher matcher = LINE.matcher(line);
        if(!line.trim().startsWith("#") && matcher.matches() && wanted.containsKey(matcher.group(2))) {
          result.add(matcher.group(1) + matcher.group(2) + matcher.group(3) + wanted.get(matcher.group(2)) + matcher.group(5));
          missing.remove(matcher.group(2));
        } else {
          result.add(line);
        }
      }
      for(final Map.Entry<String, String> entry : missing.entrySet()) {
        result.add(entry.getKey() + ": " + entry.getValue());
      }
      final File backup = new File(file.getParentFile(), "interaction.yml.lgamarket-backup");
      Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
      Files.write(file.toPath(), result, StandardCharsets.UTF_8);
      try {
        QuickShop.getInstance().getInteractionManager().loadConfig();
        plugin.send(sender, "setup-applied", Placeholder.unparsed("mode", name));
      } catch(final RuntimeException | LinkageError ex) {
        plugin.send(sender, "setup-applied-restart", Placeholder.unparsed("mode", name));
      }
    } catch(final IOException ex) {
      plugin.send(sender, "setup-failed", Placeholder.unparsed("reason", String.valueOf(ex.getMessage())));
    }
  }
}
