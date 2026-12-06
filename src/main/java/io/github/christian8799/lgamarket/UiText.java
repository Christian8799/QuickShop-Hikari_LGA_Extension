package io.github.christian8799.lgamarket;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.List;

/** Converts Adventure components to the legacy text that Bedrock forms understand. */
final class UiText {

  /** Without hex colors on purpose: Bedrock does not render the Java hex format, so Adventure downsamples to named colors. */
  private static final LegacyComponentSerializer LEGACY =
      LegacyComponentSerializer.builder().character(LegacyComponentSerializer.SECTION_CHAR).build();

  private UiText() {
  }

  static String legacy(final Component component) {

    return component == null ? "" : LEGACY.serialize(component);
  }

  static String legacy(final List<Component> lines) {

    final StringBuilder out = new StringBuilder();
    for(final Component line : lines) {
      if(!out.isEmpty()) {
        out.append('\n');
      }
      out.append(legacy(line));
    }
    return out.toString();
  }
}
