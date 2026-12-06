package io.github.christian8799.lgamarket;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * V2 renderer: shows a UiPage as a real Minecraft dialog (Paper Dialog API, client 1.21.6+).
 * Button clicks come back through PlayerCustomClickEvent with the namespace "lgamarket". Each dialog registers its
 * own buttons per player; clicks on a dialog that was replaced in the meantime are ignored.
 */
final class DialogUi implements Listener {

  private static final String NAMESPACE = "lgamarket";
  private static final int BUTTON_WIDTH = 300;
  private static final int INPUT_WIDTH = 300;

  private final LgaMarketPlugin plugin;
  /** Per player: button id to a function that reads the response (on the event thread) and returns the work for the main thread. */
  private final Map<UUID, Map<String, Function<DialogResponseView, Runnable>>> handlers = new ConcurrentHashMap<>();

  DialogUi(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  void show(final Player player, final UiPage page) {

    final Map<String, Function<DialogResponseView, Runnable>> actions = new HashMap<>();
    final List<DialogBody> body = new ArrayList<>();
    if(page.icon() != null) {
      body.add(DialogBody.item(page.icon()).showTooltip(true).build());
    }
    for(final Component line : page.body()) {
      body.add(DialogBody.plainMessage(line));
    }
    final DialogBase.Builder base = DialogBase.builder(page.title()).canCloseWithEscape(true).body(body);

    final DialogType type;
    if(page.isForm()) {
      final List<DialogInput> inputs = new ArrayList<>();
      for(final UiPage.Field field : page.fields()) {
        inputs.add(input(field));
      }
      base.inputs(inputs);
      actions.put("submit", view -> {
        final Map<String, String> values = new LinkedHashMap<>();
        for(final UiPage.Field field : page.fields()) {
          if(field.type() == UiPage.FieldType.BOOL) {
            values.put(field.key(), String.valueOf(view != null && Boolean.TRUE.equals(view.getBoolean(field.key()))));
          } else {
            final String text = view == null ? null : view.getText(field.key());
            values.put(field.key(), text == null ? "" : text);
          }
        }
        return () -> page.onSubmit().accept(values);
      });
      final ActionButton submit = ActionButton.builder(page.submitLabel()).width(150).action(action("submit")).build();
      ActionButton cancel = ActionButton.builder(Component.text("Cancel")).width(150).build();
      if(page.back() != null) {
        actions.put("back", view -> page.back().action());
        cancel = ActionButton.builder(page.back().label()).width(150).action(action("back")).build();
      }
      type = DialogType.confirmation(submit, cancel);
    } else {
      final List<ActionButton> buttons = new ArrayList<>();
      int index = 0;
      for(final UiPage.Button button : page.buttons()) {
        final String id = "b" + index++;
        actions.put(id, view -> button.action());
        final ActionButton.Builder builder = ActionButton.builder(button.label()).width(BUTTON_WIDTH).action(action(id));
        if(button.tooltip() != null) {
          builder.tooltip(button.tooltip());
        }
        buttons.add(builder.build());
      }
      ActionButton exit = ActionButton.builder(Component.text("Close")).build();
      if(page.back() != null) {
        actions.put("back", view -> page.back().action());
        exit = ActionButton.builder(page.back().label()).action(action("back")).build();
      }
      type = DialogType.multiAction(buttons, exit, 1);
    }

    final DialogBase built = base.build();
    final Dialog dialog = Dialog.create(builder -> builder.empty().base(built).type(type));
    handlers.put(player.getUniqueId(), actions);
    player.showDialog(dialog);
  }

  private static DialogAction action(final String id) {

    return DialogAction.customClick(Key.key(NAMESPACE, "ui/" + id), null);
  }

  private static DialogInput input(final UiPage.Field field) {

    if(field.type() == UiPage.FieldType.BOOL) {
      return DialogInput.bool(field.key(), field.label()).initial(Boolean.parseBoolean(field.initial())).build();
    }
    final TextDialogInput.Builder text = DialogInput.text(field.key(), field.label())
                                                    .width(INPUT_WIDTH)
                                                    .initial(field.initial())
                                                    .maxLength(field.maxLength() > 0 ? field.maxLength() : 256);
    if(field.multiline()) {
      text.multiline(TextDialogInput.MultilineOptions.create(8, 90));
    }
    return text.build();
  }

  @EventHandler
  public void onCustomClick(final PlayerCustomClickEvent event) {

    final Key key = event.getIdentifier();
    if(!key.namespace().equals(NAMESPACE) || !key.value().startsWith("ui/")) {
      return;
    }
    if(!(event.getCommonConnection() instanceof final PlayerGameConnection connection)) {
      return;
    }
    final Player player = connection.getPlayer();
    final Map<String, Function<DialogResponseView, Runnable>> actions = handlers.get(player.getUniqueId());
    if(actions == null) {
      return;
    }
    final Function<DialogResponseView, Runnable> handler = actions.get(key.value().substring("ui/".length()));
    if(handler == null) {
      return;
    }
    // Read inputs now, run the action on the main thread.
    final Runnable work = handler.apply(event.getDialogResponseView());
    if(Bukkit.isPrimaryThread()) {
      work.run();
    } else {
      Bukkit.getScheduler().runTask(plugin, work);
    }
  }

  @EventHandler
  public void onQuit(final PlayerQuitEvent event) {

    handlers.remove(event.getPlayer().getUniqueId());
  }
}
