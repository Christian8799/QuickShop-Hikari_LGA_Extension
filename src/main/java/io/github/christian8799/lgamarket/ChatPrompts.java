package io.github.christian8799.lgamarket;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Lets a menu ask a player to type a value in chat. The next chat message of that player is swallowed
 * and handed to the handler on the main thread. Typing "cancel" aborts.
 */
public final class ChatPrompts implements Listener {

  private final LgaMarketPlugin plugin;
  private final Map<UUID, Consumer<String>> pending = new ConcurrentHashMap<>();

  public ChatPrompts(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  /** Closes the player's menu, shows the prompt message and waits for the next chat message. */
  public void ask(final Player player, final String messageKey, final Consumer<String> handler) {

    pending.put(player.getUniqueId(), handler);
    player.closeInventory();
    plugin.send(player, messageKey);
    plugin.send(player, "prompt-cancel-hint");
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void onChat(final AsyncChatEvent event) {

    final Player player = event.getPlayer();
    final Consumer<String> handler = pending.remove(player.getUniqueId());
    if(handler == null) {
      return;
    }
    event.setCancelled(true);
    final String text = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
    Bukkit.getScheduler().runTask(plugin, () -> {
      if(text.equalsIgnoreCase("cancel")) {
        plugin.send(player, "prompt-cancelled");
        return;
      }
      handler.accept(text);
    });
  }

  @EventHandler
  public void onQuit(final PlayerQuitEvent event) {

    pending.remove(event.getPlayer().getUniqueId());
  }
}
