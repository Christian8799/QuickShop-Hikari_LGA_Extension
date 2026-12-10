package io.github.christian8799.lgamarket;

import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Read access to LandClaimPlugin's public API (LandClaimAPI), by reflection so that LGAMarket has no compile-time
 * dependency on it. Every call fails soft: if the plugin is missing or something changes, the answers are "no claim".
 * Classes are loaded through LandClaimPlugin's own class loader, which also works for Paper-style plugins.
 */
final class ClaimGuard {

  static final String PLUGIN = "LandClaimPlugin";
  private static final String API_CLASS = "org.ayosynk.landClaimPlugin.api.LandClaimAPI";

  private final LgaMarketPlugin plugin;
  private final long enabledAt = System.currentTimeMillis();
  private boolean resolved;
  private Object api;
  private Method getClaimAt;
  private Method getTotalChunksByOwner;
  private Method getClaimsByOwner;
  private Method unclaimAll;
  private Method profileOwnerId;
  private Method profileId;

  ClaimGuard(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  /** True if LandClaimPlugin is running and its API could be resolved. */
  boolean available() {

    final Plugin claims = plugin.getServer().getPluginManager().getPlugin(PLUGIN);
    if(claims == null || !claims.isEnabled()) {
      return false;
    }
    if(!resolved) {
      resolved = true;
      try {
        final Class<?> apiType = Class.forName(API_CLASS, true, claims.getClass().getClassLoader());
        api = apiType.getMethod("getInstance").invoke(null);
        getClaimAt = apiType.getMethod("getClaimAt", Location.class);
        getTotalChunksByOwner = apiType.getMethod("getTotalChunksByOwner", UUID.class);
        getClaimsByOwner = apiType.getMethod("getClaimsByOwner", UUID.class);
        unclaimAll = apiType.getMethod("unclaimAll", UUID.class);
      } catch(final ReflectiveOperationException | LinkageError ex) {
        api = null;
        plugin.getLogger().warning("LandClaimPlugin was found, but its API could not be used (" + ex.getClass().getSimpleName()
                                   + "). Claim rules are disabled.");
      }
    }
    return api != null;
  }

  /**
   * LandClaimPlugin loads its claims while it starts. Rules that remove things are not applied during the first seconds
   * after LGAMarket starts, so that half-loaded data is never mistaken for "no claims".
   */
  boolean dataReady() {

    return System.currentTimeMillis() - enabledAt > 30_000L;
  }

  /** The owner of the claim at the location, or null in the wilderness or if the API is unavailable. */
  UUID ownerAt(final Location location) {

    if(!available() || location == null || location.getWorld() == null) {
      return null;
    }
    try {
      final Object profile = getClaimAt.invoke(api, location);
      return profile == null ? null : ownerOf(profile);
    } catch(final ReflectiveOperationException | RuntimeException ex) {
      plugin.getLogger().fine("Claim lookup failed: " + ex.getClass().getSimpleName());
      return null;
    }
  }

  /** True if the location lies in a claim owned by this player. */
  boolean isInClaimOf(final Location location, final UUID player) {

    return player != null && player.equals(ownerAt(location));
  }

  /** Number of claimed chunks of a player. */
  int totalChunks(final UUID player) {

    if(!available()) {
      return 0;
    }
    try {
      return ((Number) getTotalChunksByOwner.invoke(api, player)).intValue();
    } catch(final ReflectiveOperationException | RuntimeException ex) {
      return 0;
    }
  }

  /** Unclaims everything the player owns. Returns the number of chunks removed. */
  int unclaimAll(final UUID player) {

    if(!available()) {
      return 0;
    }
    int removed = 0;
    try {
      final Object profiles = getClaimsByOwner.invoke(api, player);
      final List<UUID> ids = new ArrayList<>();
      if(profiles instanceof Collection<?> collection) {
        for(final Object profile : collection) {
          ids.add(idOf(profile));
        }
      }
      for(final UUID id : ids) {
        removed += ((Number) unclaimAll.invoke(api, id)).intValue();
      }
    } catch(final ReflectiveOperationException | RuntimeException ex) {
      plugin.getLogger().warning("Could not unclaim the land of " + player + ": " + ex.getClass().getSimpleName());
    }
    return removed;
  }

  private UUID ownerOf(final Object profile) throws ReflectiveOperationException {

    if(profileOwnerId == null) {
      profileOwnerId = profile.getClass().getMethod("getOwnerId");
    }
    return (UUID) profileOwnerId.invoke(profile);
  }

  private UUID idOf(final Object profile) throws ReflectiveOperationException {

    if(profileId == null) {
      profileId = profile.getClass().getMethod("getProfileId");
    }
    return (UUID) profileId.invoke(profile);
  }
}
