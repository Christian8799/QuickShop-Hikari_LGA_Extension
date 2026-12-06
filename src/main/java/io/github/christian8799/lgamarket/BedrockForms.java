package io.github.christian8799.lgamarket;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Optional bridge to native Bedrock forms (Cumulus). Floodgate/Geyser classes are accessed reflectively, so there is no
 * compile-time dependency; if neither is installed, Bedrock detection simply returns false.
 */
final class BedrockForms {

  record Action(String label, Runnable callback) {}

  private record ApiHandle(Object instance, Class<?> apiType) {}

  private BedrockForms() {
  }

  static boolean isBedrock(final LgaMarketPlugin plugin, final Player player) {

    final ApiHandle handle = api(plugin);
    if(handle == null) {
      return false;
    }
    try {
      Method check;
      try {
        check = handle.apiType().getMethod("isFloodgatePlayer", UUID.class);
      } catch(final NoSuchMethodException ignored) {
        check = handle.apiType().getMethod("isBedrockPlayer", UUID.class);
      }
      return Boolean.TRUE.equals(check.invoke(handle.instance(), player.getUniqueId()));
    } catch(final ReflectiveOperationException | LinkageError ex) {
      plugin.getLogger().fine("Could not detect Bedrock client: " + ex.getClass().getSimpleName());
      return false;
    }
  }

  /** A form with one button per action. Callbacks run on the main thread. */
  static void showSimple(final LgaMarketPlugin plugin, final Player player, final String title, final String content,
                         final List<Action> actions) {

    final ApiHandle handle = api(plugin);
    if(handle == null) {
      plugin.send(player, "bedrock-unavailable");
      return;
    }
    try {
      final ClassLoader loader = handle.apiType().getClassLoader();
      final Class<?> simpleForm = Class.forName("org.geysermc.cumulus.form.SimpleForm", true, loader);
      final Class<?> builderType = Class.forName("org.geysermc.cumulus.form.SimpleForm$Builder", true, loader);
      final Object builder = simpleForm.getMethod("builder").invoke(null);
      builderType.getMethod("title", String.class).invoke(builder, title);
      builderType.getMethod("content", String.class).invoke(builder, content);
      final Method button = builderType.getMethod("button", String.class, Consumer.class);
      for(final Action action : actions) {
        final Consumer<Object> callback = ignored -> Bukkit.getScheduler().runTask(plugin, action.callback());
        button.invoke(builder, action.label(), callback);
      }
      send(plugin, handle, player, builder);
    } catch(final ReflectiveOperationException | LinkageError ex) {
      logFailure(plugin, player, ex);
    }
  }

  /**
   * A form with text inputs and toggles. When the player submits, the callback receives key to value for every field
   * (toggles as "true"/"false"). Closing the form does nothing. The callback runs on the main thread.
   */
  static void showCustom(final LgaMarketPlugin plugin, final Player player, final String title, final String intro,
                         final List<UiPage.Field> fields, final Consumer<Map<String, String>> callback) {

    final ApiHandle handle = api(plugin);
    if(handle == null) {
      plugin.send(player, "bedrock-unavailable");
      return;
    }
    try {
      final ClassLoader loader = handle.apiType().getClassLoader();
      final Class<?> customForm = Class.forName("org.geysermc.cumulus.form.CustomForm", true, loader);
      final Class<?> builderType = Class.forName("org.geysermc.cumulus.form.CustomForm$Builder", true, loader);
      final Class<?> responseType = Class.forName("org.geysermc.cumulus.response.CustomFormResponse", true, loader);
      final Object builder = customForm.getMethod("builder").invoke(null);
      builderType.getMethod("title", String.class).invoke(builder, title);
      if(intro != null && !intro.isBlank()) {
        builderType.getMethod("label", String.class).invoke(builder, intro);
      }
      final Method input = builderType.getMethod("input", String.class, String.class, String.class);
      final Method toggle = builderType.getMethod("toggle", String.class, boolean.class);
      for(final UiPage.Field field : fields) {
        final String label = UiText.legacy(field.label());
        if(field.type() == UiPage.FieldType.BOOL) {
          toggle.invoke(builder, label, Boolean.parseBoolean(field.initial()));
        } else {
          input.invoke(builder, label, "", field.initial().replace("\n", " | "));
        }
      }
      final Method asInput = responseType.getMethod("asInput");
      final Method asToggle = responseType.getMethod("asToggle");
      final Consumer<Object> resultHandler = response -> Bukkit.getScheduler().runTask(plugin, () -> {
        try {
          final Map<String, String> values = new LinkedHashMap<>();
          for(final UiPage.Field field : fields) {
            if(field.type() == UiPage.FieldType.BOOL) {
              values.put(field.key(), String.valueOf(Boolean.TRUE.equals(asToggle.invoke(response))));
            } else {
              final Object value = asInput.invoke(response);
              values.put(field.key(), value instanceof String text ? text : "");
            }
          }
          callback.accept(values);
        } catch(final ReflectiveOperationException ex) {
          plugin.getLogger().warning("Could not read Bedrock form input: " + ex.getClass().getSimpleName());
          plugin.send(player, "bedrock-failed");
        }
      });
      builderType.getMethod("validResultHandler", Consumer.class).invoke(builder, resultHandler);
      send(plugin, handle, player, builder);
    } catch(final ReflectiveOperationException | LinkageError ex) {
      logFailure(plugin, player, ex);
    }
  }

  private static void send(final LgaMarketPlugin plugin, final ApiHandle handle, final Player player, final Object builder)
      throws ReflectiveOperationException {

    Method send = null;
    for(final Method method : handle.apiType().getMethods()) {
      if(method.getName().equals("sendForm") && method.getParameterCount() == 2 && method.getParameterTypes()[0] == UUID.class
         && method.getParameterTypes()[1].isInstance(builder)) {
        send = method;
        break;
      }
    }
    if(send == null) {
      throw new NoSuchMethodException("sendForm(UUID, FormBuilder)");
    }
    final Object result = send.invoke(handle.instance(), player.getUniqueId(), builder);
    if(Boolean.FALSE.equals(result)) {
      plugin.send(player, "bedrock-failed");
    }
  }

  private static void logFailure(final LgaMarketPlugin plugin, final Player player, final Throwable ex) {

    plugin.getLogger().warning("Could not open Bedrock form for " + player.getUniqueId() + ": " + ex.getClass().getSimpleName()
                               + (ex.getMessage() == null ? "" : " - " + ex.getMessage()));
    plugin.send(player, "bedrock-failed");
  }

  private static ApiHandle api(final LgaMarketPlugin plugin) {

    try {
      if(plugin.getServer().getPluginManager().isPluginEnabled("floodgate")) {
        final Class<?> type = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
        final Object instance = type.getMethod("getInstance").invoke(null);
        return instance == null ? null : new ApiHandle(instance, type);
      }
      if(plugin.getServer().getPluginManager().isPluginEnabled("Geyser-Spigot")
         || plugin.getServer().getPluginManager().isPluginEnabled("Geyser")) {
        final Class<?> type = Class.forName("org.geysermc.geyser.api.GeyserApi");
        final Object instance = type.getMethod("api").invoke(null);
        return instance == null ? null : new ApiHandle(instance, type);
      }
    } catch(final ReflectiveOperationException | LinkageError ex) {
      plugin.getLogger().fine("Bedrock forms integration unavailable: " + ex.getClass().getSimpleName());
    }
    return null;
  }
}
