package io.github.christian8799.lgamarket;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Properties;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps LGAMarket up to date, in the same way as the ThatsABan updater.
 * <p>
 * Every successful build of the main branch is published as the GitHub release "main-&lt;commit&gt;" with the assets
 * LGAMarket.jar and LGAMarket.jar.sha256. The jar knows its own commit (build-info.properties). The updater compares it
 * with the latest main commit, downloads the new jar, verifies the SHA-256 checksum and that the file really is this
 * plugin, and stages it in plugins/update/. The server installs it on the next full restart; nothing is replaced while it
 * runs. Any failure leaves the installed plugin untouched.
 */
final class AutoUpdater implements Listener {

  enum State { NOT_CHECKED, UP_TO_DATE, STAGED, UNKNOWN_BUILD, FAILED }

  record Outcome(State state, String message) {}

  private static final String REPOSITORY = "Christian8799/QuickShop-Hikari_LGA_Extension";
  private static final String ASSET = "LGAMarket.jar";
  private static final String PLUGIN_NAME = "LGAMarket";
  private static final String USER_AGENT = "LGAMarket-AutoUpdater/1.0";
  private static final Pattern COMMIT_SHA = Pattern.compile("\"sha\"\\s*:\\s*\"([0-9a-f]{40})\"");
  private static final Pattern CHECKSUM = Pattern.compile("^([0-9a-fA-F]{64})\\s+.*$", Pattern.MULTILINE);
  private static final int MAX_JAR_BYTES = 100 * 1024 * 1024;

  private final LgaMarketPlugin plugin;
  private final HttpClient http = HttpClient.newBuilder()
                                            .connectTimeout(Duration.ofSeconds(10))
                                            .followRedirects(HttpClient.Redirect.NORMAL)
                                            .build();
  private volatile Outcome last = new Outcome(State.NOT_CHECKED, "not checked yet");
  private volatile String stagedCommit;

  AutoUpdater(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  boolean enabled() {

    return plugin.getConfig().getBoolean("updater.enabled", true);
  }

  Outcome last() {

    return last;
  }

  /** The commit of the jar waiting in plugins/update/, or null. */
  String stagedCommit() {

    return stagedCommit;
  }

  /** The commit this running jar was built from, or null for local builds. */
  String installedCommit() {

    try(InputStream input = plugin.getResource("build-info.properties")) {
      if(input == null) {
        return null;
      }
      final Properties properties = new Properties();
      properties.load(input);
      final String commit = properties.getProperty("build-commit");
      return commit != null && commit.matches("[0-9a-f]{40}") ? commit : null;
    } catch(final IOException ex) {
      return null;
    }
  }

  static String shortCommit(final String commit) {

    return commit == null ? "unknown" : commit.substring(0, Math.min(7, commit.length()));
  }

  /** Checks for a new build and stages it. Blocking: always call from an asynchronous task. */
  synchronized Outcome check() {

    try {
      final String installed = installedCommit();
      if(installed == null) {
        return remember(State.UNKNOWN_BUILD, "This build has no Git commit metadata (a local build); nothing to compare.");
      }
      final String latest = latestMainCommit();
      if(installed.equals(latest)) {
        stagedCommit = null;
        return remember(State.UP_TO_DATE, "Already running the latest build (" + shortCommit(installed) + ").");
      }

      final Path currentJar = Path.of(plugin.getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
      if(!Files.isRegularFile(currentJar)) {
        throw new IOException("Could not locate the installed plugin jar.");
      }
      final Path updateDirectory = currentJar.getParent().resolve("update");
      final Path stagedJar = updateDirectory.resolve(currentJar.getFileName().toString());
      if(Files.isRegularFile(stagedJar) && latest.equals(commitOf(stagedJar))) {
        stagedCommit = latest;
        return remember(State.STAGED, "Build " + shortCommit(latest) + " is already staged in plugins/update/. Restart the server to install it.");
      }

      final String assetBase = "https://github.com/" + REPOSITORY + "/releases/download/main-" + latest + "/" + ASSET;
      final Matcher checksum = CHECKSUM.matcher(new String(getBytes(assetBase + ".sha256", 4096), StandardCharsets.UTF_8));
      if(!checksum.find()) {
        throw new IOException("The published SHA-256 checksum is missing or invalid.");
      }
      final byte[] jarBytes = getBytes(assetBase, MAX_JAR_BYTES);
      final String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jarBytes));
      if(!actual.equalsIgnoreCase(checksum.group(1))) {
        throw new IOException("The downloaded jar failed SHA-256 verification.");
      }

      Files.createDirectories(updateDirectory);
      final Path temporary = Files.createTempFile(updateDirectory, "lgamarket-", ".tmp");
      try {
        Files.write(temporary, jarBytes);
        verifyPluginJar(temporary);
        try {
          Files.move(temporary, stagedJar, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch(final AtomicMoveNotSupportedException ignored) {
          Files.move(temporary, stagedJar, StandardCopyOption.REPLACE_EXISTING);
        }
      } finally {
        Files.deleteIfExists(temporary);
      }
      stagedCommit = latest;
      return remember(State.STAGED, "Build " + shortCommit(latest) + " is staged in plugins/update/. It is installed on the next full server restart.");
    } catch(final Exception ex) {
      return remember(State.FAILED, "Update check failed, the installed plugin was left untouched: " + ex.getClass().getSimpleName()
                                    + (ex.getMessage() == null ? "" : ": " + ex.getMessage()));
    }
  }

  /** Runs a check in the background, logs the result and tells online admins when a new build is waiting. */
  void checkInBackground() {

    Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
      final Outcome outcome = check();
      if(outcome.state() == State.FAILED) {
        plugin.getLogger().warning("Auto-updater: " + outcome.message());
      } else {
        plugin.getLogger().info("Auto-updater: " + outcome.message());
      }
      if(outcome.state() == State.STAGED) {
        Bukkit.getScheduler().runTask(plugin, this::notifyAdmins);
      }
    });
  }

  private Outcome remember(final State state, final String message) {

    final Outcome outcome = new Outcome(state, message);
    last = outcome;
    return outcome;
  }

  private void notifyAdmins() {

    if(!plugin.getConfig().getBoolean("updater.notify-admins", true) || stagedCommit == null) {
      return;
    }
    for(final Player player : Bukkit.getOnlinePlayers()) {
      if(player.hasPermission("lgamarket.admin")) {
        plugin.send(player, "update-staged-notice", Placeholder.unparsed("commit", shortCommit(stagedCommit)));
      }
    }
  }

  @EventHandler
  public void onJoin(final PlayerJoinEvent event) {

    final Player player = event.getPlayer();
    if(stagedCommit == null || !player.hasPermission("lgamarket.admin")) {
      return;
    }
    Bukkit.getScheduler().runTaskLater(plugin, () -> {
      if(player.isOnline() && stagedCommit != null && plugin.getConfig().getBoolean("updater.notify-admins", true)) {
        plugin.send(player, "update-staged-notice", Placeholder.unparsed("commit", shortCommit(stagedCommit)));
      }
    }, 60L);
  }

  // ---------------------------------------------------------------- helpers

  private String latestMainCommit() throws IOException, InterruptedException {

    final byte[] response = getBytes("https://api.github.com/repos/" + REPOSITORY + "/commits/main", 256 * 1024);
    final Matcher matcher = COMMIT_SHA.matcher(new String(response, StandardCharsets.UTF_8));
    if(!matcher.find()) {
      throw new IOException("GitHub did not return the main-branch commit.");
    }
    return matcher.group(1);
  }

  private byte[] getBytes(final String url, final int maxBytes) throws IOException, InterruptedException {

    final HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                                           .timeout(Duration.ofSeconds(30))
                                           .header("User-Agent", USER_AGENT)
                                           .header("Accept", "application/vnd.github+json")
                                           .GET()
                                           .build();
    final HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
    try(InputStream body = response.body()) {
      if(response.statusCode() != 200) {
        throw new IOException("GitHub returned HTTP " + response.statusCode() + " for " + url);
      }
      final byte[] bytes = body.readNBytes(maxBytes + 1);
      if(bytes.length > maxBytes) {
        throw new IOException("The download exceeded the size limit.");
      }
      return bytes;
    }
  }

  /** The commit recorded in a jar's build-info.properties, or null. */
  private static String commitOf(final Path jarPath) {

    try(JarFile jar = new JarFile(jarPath.toFile())) {
      final var entry = jar.getJarEntry("build-info.properties");
      if(entry == null) {
        return null;
      }
      try(InputStream input = jar.getInputStream(entry)) {
        final Properties properties = new Properties();
        properties.load(input);
        return properties.getProperty("build-commit");
      }
    } catch(final IOException ex) {
      return null;
    }
  }

  private static void verifyPluginJar(final Path jarPath) throws IOException {

    try(JarFile jar = new JarFile(jarPath.toFile())) {
      final var descriptor = jar.getJarEntry("plugin.yml");
      if(descriptor == null) {
        throw new IOException("The downloaded file has no plugin.yml.");
      }
      try(InputStream input = jar.getInputStream(descriptor)) {
        final String yaml = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        if(yaml.lines().noneMatch(line -> line.trim().equals("name: " + PLUGIN_NAME))) {
          throw new IOException("The downloaded jar is not the " + PLUGIN_NAME + " plugin.");
        }
      }
    }
  }
}
