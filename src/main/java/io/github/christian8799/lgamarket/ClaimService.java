package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.QuickShopAPI;
import com.ghostchu.quickshop.api.shop.Shop;
import com.ghostchu.quickshop.api.shop.ShopManager;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Ties shops, malls and plans to the land of LandClaimPlugin.
 * <ul>
 *   <li>Mall shops must stand in a claim of the mall owner (claims.require-for-malls).</li>
 *   <li>Optionally every published shop must (claims.require-for-published-shops), and so must shop actions.</li>
 *   <li>When a claim disappears, the affected shops get claims.grace-period, then they leave the mall and the marketplace.</li>
 *   <li>When a plan that granted claims has ended, the claims are removed after the grace period (claims.on-expiry).</li>
 * </ul>
 * Nothing here deletes shops or builds, and everything is skipped if LandClaimPlugin is not available.
 */
final class ClaimService implements Listener {

  private static final long DAY_MILLIS = 86_400_000L;

  private final LgaMarketPlugin plugin;
  private final ClaimGuard guard;
  /** Shop id to the time when it has to be removed, for shops that currently break a claim rule. */
  private final Map<Long, Long> violations = new HashMap<>();
  private final Map<UUID, Long> excessNotices = new HashMap<>();
  private boolean saveNeeded;

  ClaimService(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
    this.guard = new ClaimGuard(plugin);
  }

  ClaimGuard guard() {

    return guard;
  }

  boolean enabled() {

    return plugin.getConfig().getBoolean("claims.enabled", true);
  }

  /** True if claim rules can be applied: the feature is on and LandClaimPlugin is available. */
  boolean active() {

    return enabled() && guard.available();
  }

  boolean mallsRequireClaims() {

    return active() && plugin.getConfig().getBoolean("claims.require-for-malls", true);
  }

  boolean publishRequiresClaims() {

    return active() && plugin.getConfig().getBoolean("claims.require-for-published-shops", false);
  }

  boolean actionsRequireClaims() {

    return active() && plugin.getConfig().getBoolean("claims.require-for-actions", true);
  }

  /** May this shop belong to a mall of this owner (is it standing in the owner's claim)? */
  boolean allowedInMall(final Shop shop, final UUID owner) {

    return !mallsRequireClaims() || guard.isInClaimOf(shop.bukkitLocation(), owner);
  }

  boolean allowedPublished(final Shop shop, final UUID owner) {

    return !publishRequiresClaims() || guard.isInClaimOf(shop.bukkitLocation(), owner);
  }

  private long graceMillis() {

    try {
      return Durations.parse(plugin.getConfig().getString("claims.grace-period", "3d"));
    } catch(final IllegalArgumentException ex) {
      return 3 * DAY_MILLIS;
    }
  }

  /** Re-checks the rules when LandClaimPlugin reports that a claim was deleted or transferred. */
  void registerEvents() {

    final Plugin claims = plugin.getServer().getPluginManager().getPlugin(ClaimGuard.PLUGIN);
    if(claims == null) {
      return;
    }
    for(final String name : List.of("ClaimDeleteEvent", "ClaimTransferEvent")) {
      try {
        final Class<?> type = Class.forName("org.ayosynk.landClaimPlugin.api.event." + name, true, claims.getClass().getClassLoader());
        plugin.getServer().getPluginManager().registerEvent(type.asSubclass(Event.class), this, EventPriority.MONITOR,
                                                            (listener, event) -> Bukkit.getScheduler().runTask(plugin, this::reconcile), plugin);
      } catch(final ReflectiveOperationException | LinkageError | ClassCastException ex) {
        plugin.getLogger().fine("Could not listen to " + name + " of LandClaimPlugin: " + ex.getClass().getSimpleName());
      }
    }
  }

  /** Runs every minute and whenever claims change. Main thread. */
  void reconcile() {

    if(!active() || !guard.dataReady()) {
      return;
    }
    final long now = System.currentTimeMillis();
    final long grace = graceMillis();
    final ShopManager manager = QuickShopAPI.getInstance().getShopManager();
    final Set<Long> offending = new HashSet<>();

    if(mallsRequireClaims()) {
      for(final Mall mall : plugin.malls().all()) {
        for(final long shopId : new ArrayList<>(mall.shopIds())) {
          final Shop shop = manager.getShop(shopId);
          if(shop == null || guard.isInClaimOf(shop.bukkitLocation(), mall.owner())) {
            continue;
          }
          offending.add(shopId);
          if(due(shopId, mall.owner(), "claims-mall-warning", Placeholder.unparsed("name", mall.name()), now, grace)) {
            plugin.malls().removeShop(shopId);
            plugin.storage().unpublish(shopId);
            violations.remove(shopId);
            notify(mall.owner(), "claims-mall-removed", Placeholder.unparsed("name", mall.name()));
          }
        }
      }
    }
    if(publishRequiresClaims()) {
      for(final MarketStorage.Entry entry : plugin.storage().all()) {
        if(entry.feeExempt() || offending.contains(entry.shopId())) {
          continue;
        }
        final Shop shop = manager.getShop(entry.shopId());
        final UUID owner = shop == null ? null : shop.getOwner().getUniqueId();
        if(owner == null || guard.isInClaimOf(shop.bukkitLocation(), owner)) {
          continue;
        }
        offending.add(entry.shopId());
        if(due(entry.shopId(), owner, "claims-shop-warning", Placeholder.unparsed("name", String.valueOf(entry.shopId())), now, grace)) {
          plugin.storage().unpublish(entry.shopId());
          violations.remove(entry.shopId());
          notify(owner, "claims-shop-unpublished");
        }
      }
    }
    violations.keySet().removeIf(id -> !offending.contains(id));

    reconcileEntitlements(now, grace);
    if(saveNeeded) {
      saveNeeded = false;
      plugin.licenseStorage().saveAsync();
    }
  }

  /** Starts the grace period for a rule-breaking shop on first sight; true once it has run out. */
  private boolean due(final long shopId, final UUID owner, final String warningKey, final TagResolver name, final long now, final long grace) {

    Long deadline = violations.get(shopId);
    if(deadline == null) {
      deadline = now + grace;
      violations.put(shopId, deadline);
      if(grace > 0) {
        notify(owner, warningKey, name, Placeholder.unparsed("time", Durations.formatRemaining(grace)));
      }
    }
    return now >= deadline;
  }

  /**
   * Players who got claims from a plan and have no claim entitlement any more: after the grace period their land is
   * unclaimed (claims.on-expiry: UNCLAIM_ALL) or left alone (KEEP). Players who still have a smaller entitlement are only
   * told. Land that was never granted by a plan is never touched.
   */
  private void reconcileEntitlements(final long now, final long grace) {

    if(!plugin.licenses().enabled() || !plugin.permissions().enabled(PlanPermissions.Limit.CLAIMS)) {
      return;
    }
    final boolean unclaim = plugin.getConfig().getString("claims.on-expiry", "UNCLAIM_ALL").trim().toUpperCase(Locale.ROOT).equals("UNCLAIM_ALL");
    for(final LicenseAccount account : plugin.licenseStorage().all()) {
      if(!account.claimsGranted()) {
        continue;
      }
      final UUID owner = account.id();
      final int allowed = plugin.licenses().entitlements(owner).claims();
      final int used = guard.totalChunks(owner);
      if(allowed != 0) {
        if(account.claimGraceUntil() != 0) {
          account.setClaimGraceUntil(0);
          saveNeeded = true;
        }
        if(allowed > 0 && used > allowed) {
          excessNotice(owner, used, allowed, now);
        }
        continue;
      }
      if(used == 0) {
        account.setClaimsGranted(false);
        account.setClaimGraceUntil(0);
        saveNeeded = true;
        continue;
      }
      if(!unclaim) {
        continue;
      }
      if(account.claimGraceUntil() == 0) {
        account.setClaimGraceUntil(now + grace);
        saveNeeded = true;
        if(grace > 0) {
          notice(account, "claims-grace", Placeholder.unparsed("count", String.valueOf(used)),
                 Placeholder.unparsed("time", Durations.formatRemaining(grace)));
        }
      }
      if(now >= account.claimGraceUntil()) {
        final int removed = guard.unclaimAll(owner);
        account.setClaimsGranted(false);
        account.setClaimGraceUntil(0);
        saveNeeded = true;
        notice(account, "claims-removed", Placeholder.unparsed("count", String.valueOf(removed)));
      }
    }
  }

  private void excessNotice(final UUID owner, final int used, final int allowed, final long now) {

    final Long last = excessNotices.get(owner);
    if(last != null && now - last < DAY_MILLIS) {
      return;
    }
    excessNotices.put(owner, now);
    notify(owner, "claims-excess", Placeholder.unparsed("used", String.valueOf(used)), Placeholder.unparsed("allowed", String.valueOf(allowed)));
  }

  private void notify(final UUID owner, final String key, final TagResolver... resolvers) {

    notice(plugin.licenseStorage().getOrCreate(owner, null), key, resolvers);
  }

  private void notice(final LicenseAccount account, final String key, final TagResolver... resolvers) {

    plugin.licenses().notice(account, key, resolvers);
    saveNeeded = true;
  }
}
