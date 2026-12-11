package io.github.christian8799.lgamarket;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;

/**
 * One thing that happens when somebody buys from a shop.
 * <ul>
 *   <li>DOOR: opens a door, trapdoor or fence gate and closes it again after a few seconds.</li>
 *   <li>POWER: switches on a lever, button, pressure plate or lamp for a moment (redstone trigger).</li>
 *   <li>DISPENSE: fires a dispenser or dropper once (prizes, tickets, casino payouts).</li>
 *   <li>MESSAGE: sends a message to the buyer.</li>
 *   <li>COMMAND: runs a console command (admins only). Placeholders: %player% %uuid% %shop% %owner%.</li>
 * </ul>
 */
final class ShopAction {

  enum Type {
    DOOR, POWER, DISPENSE, MESSAGE, COMMAND;

    boolean needsBlock() {

      return this == DOOR || this == POWER || this == DISPENSE;
    }

    boolean timed() {

      return this == DOOR || this == POWER;
    }
  }

  private final Type type;
  private final String world;
  private final int x;
  private final int y;
  private final int z;
  private int seconds;
  private String text;

  private ShopAction(final Type type, final String world, final int x, final int y, final int z, final int seconds, final String text) {

    this.type = type;
    this.world = world;
    this.x = x;
    this.y = y;
    this.z = z;
    this.seconds = seconds;
    this.text = text;
  }

  static ShopAction block(final Type type, final Block block, final int seconds) {

    return new ShopAction(type, block.getWorld().getName(), block.getX(), block.getY(), block.getZ(), seconds, "");
  }

  static ShopAction text(final Type type, final String text) {

    return new ShopAction(type, "", 0, 0, 0, 0, text);
  }

  /** For the storage: any combination of values. */
  static ShopAction raw(final Type type, final String world, final int x, final int y, final int z, final int seconds, final String text) {

    return new ShopAction(type, world == null ? "" : world, x, y, z, seconds, text == null ? "" : text);
  }

  Type type() {

    return type;
  }

  String worldName() {

    return world;
  }

  int x() {

    return x;
  }

  int y() {

    return y;
  }

  int z() {

    return z;
  }

  int seconds() {

    return seconds;
  }

  void setSeconds(final int seconds) {

    this.seconds = Math.max(1, seconds);
  }

  String text() {

    return text;
  }

  void setText(final String text) {

    this.text = text == null ? "" : text;
  }

  /** The target block's location, or null for message/command actions and unloaded worlds. */
  Location location() {

    if(!type.needsBlock()) {
      return null;
    }
    final World loaded = Bukkit.getWorld(world);
    return loaded == null ? null : new Location(loaded, x, y, z);
  }

  /** Human-readable summary for lists. */
  String describe() {

    return switch(type) {
      case DOOR -> "Door at " + x + " " + y + " " + z + " (" + seconds + "s)";
      case POWER -> "Redstone at " + x + " " + y + " " + z + " (" + seconds + "s)";
      case DISPENSE -> "Dispenser at " + x + " " + y + " " + z;
      case MESSAGE -> "Message: " + shorten(text);
      case COMMAND -> "Command: " + shorten(text);
    };
  }

  private static String shorten(final String value) {

    return value.length() <= 40 ? value : value.substring(0, 37) + "...";
  }
}
