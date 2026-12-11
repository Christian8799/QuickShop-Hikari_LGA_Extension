package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.QuickShopAPI;
import com.ghostchu.quickshop.api.shop.Shop;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Dispenser;
import org.bukkit.block.Dropper;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.Powerable;
import org.bukkit.block.data.type.Door;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Makes shops do more than trade: after a purchase they can open a door, switch redstone, fire a dispenser, send a
 * message or run a command. Targets are chosen by the shop owner and checked (type, world, distance, claim).
 * Everything runs on the main thread. Temporary changes (open doors, powered levers) are undone when the time is up
 * and when the plugin shuts down.
 */
@SuppressWarnings("rawtypes")
final class ShopActionService {

  enum Result { OK, DISABLED, NOT_ALLOWED, SHOP_MISSING, WRONG_WORLD, TOO_FAR, NOT_IN_CLAIM, INVALID_BLOCK, LIMIT }

  /** A player who is about to click the target block of a new action. */
  record Selection(long shopId, ShopAction.Type type, int seconds, long expiresAt) {}

  private static final long SELECTION_MILLIS = 30_000L;

  private final LgaMarketPlugin plugin;
  private final ShopActionStorage storage;
  private final Map<UUID, Selection> selections = new HashMap<>();
  private final Map<String, Long> cooldowns = new HashMap<>();
  private final Map<String, BukkitTask> tasks = new HashMap<>();
  private final Map<String, Runnable> reverts = new HashMap<>();

  ShopActionService(final LgaMarketPlugin plugin, final ShopActionStorage storage) {

    this.plugin = plugin;
    this.storage = storage;
  }

  ShopActionStorage storage() {

    return storage;
  }

  boolean enabled() {

    return plugin.getConfig().getBoolean("shop-actions.enabled", true);
  }

  int maxActions() {

    return Math.max(1, plugin.getConfig().getInt("shop-actions.max-actions-per-shop", 4));
  }

  private int maxDistance() {

    return Math.max(0, plugin.getConfig().getInt("shop-actions.max-distance", 48));
  }

  private int maxSeconds() {

    return Math.max(1, plugin.getConfig().getInt("shop-actions.max-duration-seconds", 60));
  }

  int defaultSeconds(final ShopAction.Type type) {

    return type == ShopAction.Type.POWER ? Math.max(1, plugin.getConfig().getInt("shop-actions.default-power-seconds", 1))
                                         : Math.max(1, plugin.getConfig().getInt("shop-actions.default-door-seconds", 3));
  }

  int clampSeconds(final int seconds) {

    return Math.max(1, Math.min(seconds, maxSeconds()));
  }

  Shop shop(final long shopId) {

    return QuickShopAPI.getInstance().getShopManager().getShop(shopId);
  }

  /** The shop's owner (with lgamarket.actions) or an admin. */
  boolean canConfigure(final Player player, final Shop shop) {

    if(player.hasPermission("lgamarket.admin")) {
      return true;
    }
    return player.hasPermission("lgamarket.actions") && player.getUniqueId().equals(shop.getOwner().getUniqueId());
  }

  // ---------------------------------------------------------------- configuring

  /** Does this block work for this action type? */
  static boolean matches(final ShopAction.Type type, final Block block) {

    final BlockData data = block.getBlockData();
    return switch(type) {
      case DOOR -> data instanceof Openable;
      case POWER -> (data instanceof Powerable && !(data instanceof Openable)) || data instanceof Lightable;
      case DISPENSE -> {
        final BlockState state = block.getState();
        yield state instanceof Dispenser || state instanceof Dropper;
      }
      default -> false;
    };
  }

  Result addBlockTarget(final Player player, final long shopId, final ShopAction.Type type, final int seconds, final Block target) {

    if(!enabled()) {
      return Result.DISABLED;
    }
    final Shop shop = shop(shopId);
    if(shop == null) {
      return Result.SHOP_MISSING;
    }
    if(!canConfigure(player, shop)) {
      return Result.NOT_ALLOWED;
    }
    final ShopActionConfig config = storage.getOrCreate(shopId);
    if(config.actions().size() >= maxActions()) {
      return Result.LIMIT;
    }
    if(!type.needsBlock() || !matches(type, target)) {
      return Result.INVALID_BLOCK;
    }
    if(!player.hasPermission("lgamarket.admin")) {
      final Location shopLocation = shop.bukkitLocation();
      if(shopLocation.getWorld() == null || !shopLocation.getWorld().equals(target.getWorld())) {
        return Result.WRONG_WORLD;
      }
      final int max = maxDistance();
      if(max > 0 && shopLocation.distance(target.getLocation()) > max) {
        return Result.TOO_FAR;
      }
      if(plugin.claims().actionsRequireClaims() && !plugin.claims().guard().isInClaimOf(target.getLocation(), shop.getOwner().getUniqueId())) {
        return Result.NOT_IN_CLAIM;
      }
    }
    config.actions().add(ShopAction.block(type, target, clampSeconds(seconds)));
    storage.saveAsync();
    return Result.OK;
  }

  /** Adds a message or command action. Commands are for admins only and can be switched off in the config. */
  Result addText(final Player player, final long shopId, final ShopAction.Type type, final String text) {

    if(!enabled()) {
      return Result.DISABLED;
    }
    final Shop shop = shop(shopId);
    if(shop == null) {
      return Result.SHOP_MISSING;
    }
    if(!canConfigure(player, shop)) {
      return Result.NOT_ALLOWED;
    }
    if(type == ShopAction.Type.COMMAND
       && (!player.hasPermission("lgamarket.admin") || !plugin.getConfig().getBoolean("shop-actions.allow-commands", true))) {
      return Result.NOT_ALLOWED;
    }
    if(type.needsBlock() || text.isBlank()) {
      return Result.INVALID_BLOCK;
    }
    final ShopActionConfig config = storage.getOrCreate(shopId);
    if(config.actions().size() >= maxActions()) {
      return Result.LIMIT;
    }
    final String clean = type == ShopAction.Type.COMMAND ? text.trim().replaceFirst("^/+", "") : text.trim();
    config.actions().add(ShopAction.text(type, clean));
    storage.saveAsync();
    return Result.OK;
  }

  /** Tells the player what happened after trying to add an action. */
  void report(final Player player, final Result result, final ShopAction.Type type) {

    switch(result) {
      case OK -> plugin.send(player, "actions-added");
      case DISABLED -> plugin.send(player, "actions-disabled");
      case NOT_ALLOWED -> plugin.send(player, "actions-not-allowed");
      case SHOP_MISSING -> plugin.send(player, "actions-shop-missing");
      case WRONG_WORLD -> plugin.send(player, "actions-wrong-world");
      case TOO_FAR -> plugin.send(player, "actions-too-far", Placeholder.unparsed("max", String.valueOf(maxDistance())));
      case NOT_IN_CLAIM -> plugin.send(player, "actions-not-in-claim");
      case INVALID_BLOCK -> plugin.send(player, "actions-invalid-block", Placeholder.unparsed("type", type.name().toLowerCase(java.util.Locale.ROOT)));
      case LIMIT -> plugin.send(player, "actions-limit", Placeholder.unparsed("max", String.valueOf(maxActions())));
    }
  }

  // ---------------------------------------------------------------- target selection

  void startSelection(final Player player, final long shopId, final ShopAction.Type type, final int seconds) {

    selections.put(player.getUniqueId(), new Selection(shopId, type, seconds, System.currentTimeMillis() + SELECTION_MILLIS));
  }

  Selection selection(final Player player) {

    final Selection selection = selections.get(player.getUniqueId());
    if(selection != null && System.currentTimeMillis() > selection.expiresAt()) {
      selections.remove(player.getUniqueId());
      return null;
    }
    return selection;
  }

  boolean cancelSelection(final UUID player) {

    return selections.remove(player) != null;
  }

  // ---------------------------------------------------------------- running

  /** Called after a successful purchase. Applies the shop's cooldown and chance, then runs every action. */
  void trigger(final Player buyer, final Shop shop) {

    if(!enabled()) {
      return;
    }
    final ShopActionConfig config = storage.get(shop.getShopId());
    if(config == null || config.actions().isEmpty()) {
      return;
    }
    final long now = System.currentTimeMillis();
    if(config.cooldownSeconds() > 0) {
      final String key = shop.getShopId() + ":" + buyer.getUniqueId();
      final Long until = cooldowns.get(key);
      if(until != null && now < until) {
        return;
      }
      cooldowns.put(key, now + config.cooldownSeconds() * 1000L);
    }
    if(config.chance() < 100.0 && ThreadLocalRandom.current().nextDouble(100.0) >= config.chance()) {
      plugin.send(buyer, "actions-no-luck");
      return;
    }
    for(final ShopAction action : List.copyOf(config.actions())) {
      run(action, buyer, shop);
    }
  }

  /** Runs one action right now, as a test by the owner. */
  void test(final Player player, final ShopAction action, final Shop shop) {

    run(action, player, shop);
  }

  private void run(final ShopAction action, final Player buyer, final Shop shop) {

    switch(action.type()) {
      case DOOR -> door(action);
      case POWER -> power(action);
      case DISPENSE -> dispense(action);
      case MESSAGE -> buyer.sendMessage(MiniMessage.miniMessage().deserialize(FeeService.plain(action.text()),
                                                                              Placeholder.unparsed("player", buyer.getName())));
      case COMMAND -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), fill(action.text(), buyer, shop));
    }
  }

  private String fill(final String command, final Player buyer, final Shop shop) {

    return command.replace("%player%", buyer.getName())
                  .replace("%uuid%", buyer.getUniqueId().toString())
                  .replace("%shop%", String.valueOf(shop.getShopId()))
                  .replace("%owner%", shop.getOwner().getDisplay());
  }

  /** The target block, or null if its chunk is not loaded (a trade never loads chunks just to open a door). */
  private Block blockOf(final ShopAction action) {

    final Location location = action.location();
    if(location == null || location.getWorld() == null || !location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)) {
      return null;
    }
    return location.getBlock();
  }

  private void door(final ShopAction action) {

    final Block block = blockOf(action);
    if(block == null || !matches(ShopAction.Type.DOOR, block)) {
      return;
    }
    final boolean previous = ((Openable) block.getBlockData()).isOpen();
    timed(block, action.seconds() * 20, () -> {
      setOpen(block, true);
      if(!previous) {
        doorSound(block, true);
      }
    }, () -> {
      setOpen(block, previous);
      if(!previous) {
        doorSound(block, false);
      }
    });
  }

  private void power(final ShopAction action) {

    final Block block = blockOf(action);
    if(block == null || !matches(ShopAction.Type.POWER, block)) {
      return;
    }
    final BlockData data = block.getBlockData();
    if(data instanceof final Lightable lightable && !(data instanceof Powerable)) {
      final boolean previous = lightable.isLit();
      timed(block, action.seconds() * 20, () -> setLit(block, true), () -> setLit(block, previous));
    } else if(data instanceof final Powerable powerable) {
      final boolean previous = powerable.isPowered();
      timed(block, action.seconds() * 20, () -> setPowered(block, true), () -> setPowered(block, previous));
    }
  }

  private void dispense(final ShopAction action) {

    final Block block = blockOf(action);
    if(block == null) {
      return;
    }
    final BlockState state = block.getState();
    if(state instanceof final Dispenser dispenser) {
      dispenser.dispense();
    } else if(state instanceof final Dropper dropper) {
      dropper.drop();
    }
  }

  /** Applies a change now and undoes it after the given ticks. A second trigger on the same block restarts the timer. */
  private void timed(final Block block, final int ticks, final Runnable apply, final Runnable revert) {

    final String key = block.getWorld().getName() + ":" + block.getX() + ":" + block.getY() + ":" + block.getZ();
    final BukkitTask running = tasks.remove(key);
    if(running != null) {
      running.cancel(); // keep the first revert: it knows the original state
    } else {
      reverts.put(key, revert);
    }
    apply.run();
    tasks.put(key, Bukkit.getScheduler().runTaskLater(plugin, () -> {
      tasks.remove(key);
      final Runnable undo = reverts.remove(key);
      if(undo != null) {
        undo.run();
      }
    }, Math.max(1, ticks)));
  }

  /** Undoes everything that is still temporarily changed. Called when the plugin is disabled. */
  void shutdown() {

    for(final BukkitTask task : tasks.values()) {
      task.cancel();
    }
    tasks.clear();
    for(final Runnable undo : reverts.values()) {
      undo.run();
    }
    reverts.clear();
  }

  private static void setOpen(final Block block, final boolean open) {

    final BlockData data = block.getBlockData();
    if(!(data instanceof final Openable openable)) {
      return;
    }
    openable.setOpen(open);
    block.setBlockData(openable, true);
    if(data instanceof final Door door) {
      final Block other = block.getRelative(door.getHalf() == Bisected.Half.BOTTOM ? BlockFace.UP : BlockFace.DOWN);
      if(other.getBlockData() instanceof final Door otherDoor) {
        otherDoor.setOpen(open);
        other.setBlockData(otherDoor, true);
      }
    }
  }

  private static void setPowered(final Block block, final boolean powered) {

    if(block.getBlockData() instanceof final Powerable powerable) {
      powerable.setPowered(powered);
      block.setBlockData(powerable, true);
    }
  }

  private static void setLit(final Block block, final boolean lit) {

    if(block.getBlockData() instanceof final Lightable lightable) {
      lightable.setLit(lit);
      block.setBlockData(lightable, true);
    }
  }

  private static void doorSound(final Block block, final boolean open) {

    final String name = block.getType().name();
    final Sound sound;
    if(name.contains("FENCE_GATE")) {
      sound = open ? Sound.BLOCK_FENCE_GATE_OPEN : Sound.BLOCK_FENCE_GATE_CLOSE;
    } else if(name.contains("TRAPDOOR")) {
      sound = name.contains("IRON") ? (open ? Sound.BLOCK_IRON_TRAPDOOR_OPEN : Sound.BLOCK_IRON_TRAPDOOR_CLOSE)
                                    : (open ? Sound.BLOCK_WOODEN_TRAPDOOR_OPEN : Sound.BLOCK_WOODEN_TRAPDOOR_CLOSE);
    } else {
      sound = name.contains("IRON") ? (open ? Sound.BLOCK_IRON_DOOR_OPEN : Sound.BLOCK_IRON_DOOR_CLOSE)
                                    : (open ? Sound.BLOCK_WOODEN_DOOR_OPEN : Sound.BLOCK_WOODEN_DOOR_CLOSE);
    }
    block.getWorld().playSound(block.getLocation().add(0.5, 0.5, 0.5), sound, 1.0f, 1.0f);
  }
}
