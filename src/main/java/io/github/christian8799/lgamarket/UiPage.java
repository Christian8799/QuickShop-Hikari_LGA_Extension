package io.github.christian8799.lgamarket;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Renderer-independent description of one screen. Controllers build pages; the dialog renderer (V2) and the Bedrock form
 * renderer turn them into their native UI. There are two kinds:
 * <ul>
 *   <li>List page: text lines plus buttons. A "back" button is shown as the exit button.</li>
 *   <li>Form page: text lines plus input fields and a submit button. The back button is the cancel button.</li>
 * </ul>
 */
final class UiPage {

  enum FieldType { TEXT, BOOL }

  /** A button with an action that runs on the main thread. Tooltips are only shown by dialogs. */
  record Button(Component label, Component tooltip, Runnable action) {}

  /** An input of a form page. BOOL fields use "true"/"false" as initial value and in the submitted values. */
  record Field(String key, Component label, FieldType type, String initial, int maxLength, boolean multiline) {}

  private final Component title;
  private final List<Component> body = new ArrayList<>();
  private final List<Button> buttons = new ArrayList<>();
  private final List<Field> fields = new ArrayList<>();
  private ItemStack icon;
  private Button back;
  private Component submitLabel;
  private Consumer<Map<String, String>> onSubmit;

  UiPage(final Component title) {

    this.title = title;
  }

  /** MiniMessage text without italics; legacy color codes are removed. */
  static Component mini(final String miniMessage) {

    return PlanItems.line(miniMessage);
  }

  /** Escapes dynamic text (names, prices) so it is shown literally inside a MiniMessage string. */
  static String esc(final String raw) {

    return MiniMessage.miniMessage().escapeTags(FeeService.plain(raw));
  }

  /** "DIAMOND_SWORD" becomes "Diamond Sword". */
  static String pretty(final Material material) {

    final StringBuilder out = new StringBuilder();
    for(final String word : material.name().toLowerCase(Locale.ROOT).split("_")) {
      if(word.isEmpty()) {
        continue;
      }
      if(!out.isEmpty()) {
        out.append(' ');
      }
      out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
    }
    return out.toString();
  }

  UiPage line(final String miniMessage) {

    body.add(mini(miniMessage));
    return this;
  }

  UiPage line(final Component component) {

    body.add(component);
    return this;
  }

  UiPage icon(final ItemStack item) {

    this.icon = item;
    return this;
  }

  UiPage button(final String label, final String tooltip, final Runnable action) {

    return button(mini(label), tooltip == null ? null : mini(tooltip), action);
  }

  UiPage button(final Component label, final Component tooltip, final Runnable action) {

    buttons.add(new Button(label, tooltip, action));
    return this;
  }

  UiPage back(final String label, final Runnable action) {

    this.back = new Button(mini(label), null, action);
    return this;
  }

  UiPage text(final String key, final Component label, final String initial, final int maxLength, final boolean multiline) {

    fields.add(new Field(key, label, FieldType.TEXT, initial == null ? "" : initial, maxLength, multiline));
    return this;
  }

  UiPage bool(final String key, final Component label, final boolean initial) {

    fields.add(new Field(key, label, FieldType.BOOL, String.valueOf(initial), 0, false));
    return this;
  }

  /** Makes this a form page: the values of all fields are passed to onSubmit (on the main thread). */
  UiPage form(final String submitLabel, final Consumer<Map<String, String>> onSubmit) {

    this.submitLabel = mini(submitLabel);
    this.onSubmit = onSubmit;
    return this;
  }

  boolean isForm() {

    return onSubmit != null;
  }

  Component title() {

    return title;
  }

  List<Component> body() {

    return body;
  }

  List<Button> buttons() {

    return buttons;
  }

  List<Field> fields() {

    return fields;
  }

  ItemStack icon() {

    return icon;
  }

  Button back() {

    return back;
  }

  Component submitLabel() {

    return submitLabel;
  }

  Consumer<Map<String, String>> onSubmit() {

    return onSubmit;
  }
}
