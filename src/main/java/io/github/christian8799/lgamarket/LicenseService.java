package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.QuickShopAPI;
import com.ghostchu.quickshop.api.shop.Shop;
import com.ghostchu.quickshop.api.shop.ShopManager;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Licenses and subscriptions: what a player may publish and how big their malls may be.
 * <p>
 * Rules (when license.enabled is true):
 * <ul>
 *   <li>Publish slots = license.base-publish-slots + all active licenses + the active subscription.</li>
 *   <li>Mall limits = the config value, raised to the subscription's value if that is higher.</li>
 *   <li>Sale percentage = the subscription's own value if it has one, otherwise the global value.</li>
 *   <li>A published shop uses one slot. Shops published by players with the bypass permission use none.</li>
 * </ul>
 * Everything runs on the main thread.
 */
@SuppressWarnings("rawtypes")
public final class LicenseService {

  /** What a player is currently entitled to. publishSlots is Integer.MAX_VALUE for unlimited; maxMalls/maxShopsPerMall use 0 = unlimited. */
  public record Entitlements(int publishSlots, int maxMalls, int maxShopsPerMall, double maxDistance, BigDecimal salePercentage,
                             Plan subscription, long subscriptionExpires, boolean autoRenew, int activeLicenses, int warps, int claims) {}

  public enum Status {
    OK, DISABLED, NO_PERMISSION, UNAVAILABLE, LIMIT_REACHED, ALREADY_SUBSCRIBED, UPGRADE_ONLY, INSUFFICIENT, ECONOMY_UNAVAILABLE, FAILED
  }

  public record Purchase(Status status, BigDecimal charged, long expiresAt) {

    static Purchase of(final Status status) {

      return new Purchase(status, BigDecimal.ZERO, 0L);
    }
  }

  private final LgaMarketPlugin plugin;

  public LicenseService(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  public boolean enabled() {

    return plugin.settings().license().enabled();
  }

  // ---------------------------------------------------------------- entitlements

  public Entitlements entitlements(final UUID owner) {

    final Settings settings = plugin.settings();
    final int baseMalls = settings.mall().maxMallsPerPlayer();
    final int baseShops = settings.mall().maxShops();
    final double baseDistance = settings.mall().maxDistance();
    if(!enabled()) {
      final int max = settings.maxPublishedPerPlayer();
      return new Entitlements(max == 0 ? Integer.MAX_VALUE : max, baseMalls, baseShops, baseDistance, settings.percentage(), null, 0L, false, 0, 0, 0);
    }

    final long now = System.currentTimeMillis();
    long slots = settings.license().basePublishSlots();
    boolean unlimited = false;
    int activeLicenses = 0;
    Plan subscription = null;
    long subscriptionExpires = 0L;
    boolean autoRenew = false;

    final LicenseAccount account = plugin.licenseStorage().get(owner);
    if(account != null) {
      for(final LicenseAccount.Holding holding : account.licenses()) {
        if(holding.expiresAt() != 0 && holding.expiresAt() <= now) {
          continue;
        }
        final Plan plan = plugin.plans().get(holding.planId());
        if(plan == null || plan.kind() != Plan.Kind.LICENSE) {
          continue;
        }
        activeLicenses++;
        if(plan.publishSlots() < 0) {
          unlimited = true;
        } else {
          slots += plan.publishSlots();
        }
      }
      if(subscriptionActive(account, now)) {
        final Plan plan = plugin.plans().get(account.subscriptionPlan());
        if(plan != null && plan.kind() == Plan.Kind.SUBSCRIPTION) {
          subscription = plan;
          subscriptionExpires = account.subscriptionExpires();
          autoRenew = account.autoRenew();
          if(plan.publishSlots() < 0) {
            unlimited = true;
          } else {
            slots += plan.publishSlots();
          }
        }
      }
    }

    int malls = baseMalls;
    int shops = baseShops;
    double distance = baseDistance;
    BigDecimal sale = settings.percentage();
    if(subscription != null) {
      malls = merge(baseMalls, subscription.malls());
      shops = merge(baseShops, subscription.shopsPerMall());
      distance = Math.max(baseDistance, subscription.mallDistance());
      if(subscription.salePercentage() != null) {
        sale = subscription.salePercentage();
      }
    }
    return new Entitlements(unlimited ? Integer.MAX_VALUE : (int) Math.min(slots, Integer.MAX_VALUE), malls, shops, distance, sale,
                            subscription, subscriptionExpires, autoRenew, activeLicenses, subscription == null ? 0 : subscription.warps(),
                            subscription == null ? 0 : subscription.claims());
  }

  /** base: config value (0 = unlimited). plan: 0 = nothing granted, -1 = unlimited. Returns 0 for unlimited. */
  private static int merge(final int base, final int plan) {

    if(base == 0 || plan < 0) {
      return 0;
    }
    return Math.max(base, plan);
  }

  public int maxShopsPerMall(final UUID owner) {

    return entitlements(owner).maxShopsPerMall();
  }

  public int maxMallsPerPlayer(final UUID owner) {

    return entitlements(owner).maxMalls();
  }

  public double maxMallDistance(final UUID owner) {

    return entitlements(owner).maxDistance();
  }

  /** The sale percentage that applies to this player's published shops. */
  public BigDecimal salePercentage(final UUID owner) {

    return entitlements(owner).salePercentage();
  }

  /** False if malls are reserved for subscribers and this player has no subscription that grants malls. */
  public boolean canCreateMall(final UUID owner) {

    if(!enabled() || !plugin.settings().license().mallsRequireSubscription()) {
      return true;
    }
    final Plan subscription = entitlements(owner).subscription();
    return subscription != null && subscription.malls() != 0;
  }

  /** Published shops of this player that use a slot (shops published fee-exempt do not). */
  public int usedSlots(final UUID owner) {

    final ShopManager manager = QuickShopAPI.getInstance().getShopManager();
    int used = 0;
    for(final MarketStorage.Entry entry : plugin.storage().all()) {
      if(entry.feeExempt()) {
        continue;
      }
      final Shop shop = manager.getShop(entry.shopId());
      if(shop != null && owner.equals(shop.getOwner().getUniqueId())) {
        used++;
      }
    }
    return used;
  }

  public boolean hasFreeSlot(final UUID owner) {

    return usedSlots(owner) < entitlements(owner).publishSlots();
  }

  /** How many license units and subscriptions currently reference this plan. */
  public int holders(final String planId) {

    int count = 0;
    for(final LicenseAccount account : plugin.licenseStorage().all()) {
      for(final LicenseAccount.Holding holding : account.licenses()) {
        if(holding.planId().equals(planId)) {
          count++;
        }
      }
      if(planId.equals(account.subscriptionPlan())) {
        count++;
      }
    }
    return count;
  }

  /** Number of active (not expired) units of a license plan a player holds. */
  public int ownedUnits(final UUID owner, final String planId) {

    final LicenseAccount account = plugin.licenseStorage().get(owner);
    return account == null ? 0 : countActive(account, planId, System.currentTimeMillis());
  }

  private static int countActive(final LicenseAccount account, final String planId, final long now) {

    int count = 0;
    for(final LicenseAccount.Holding holding : account.licenses()) {
      if(holding.planId().equals(planId) && (holding.expiresAt() == 0 || holding.expiresAt() > now)) {
        count++;
      }
    }
    return count;
  }

  // ---------------------------------------------------------------- purchases

  public Purchase buy(final Player player, final Plan plan) {

    if(!enabled()) {
      return Purchase.of(Status.DISABLED);
    }
    if(!plan.enabled() || plugin.plans().get(plan.id()) != plan) {
      return Purchase.of(Status.UNAVAILABLE);
    }
    if(!plan.permission().isEmpty() && !player.hasPermission(plan.permission())) {
      return Purchase.of(Status.NO_PERMISSION);
    }

    final UUID id = player.getUniqueId();
    final long now = System.currentTimeMillis();
    final LicenseAccount existing = plugin.licenseStorage().get(id);
    BigDecimal due = plan.price();

    if(plan.kind() == Plan.Kind.LICENSE) {
      if(plan.maxPerPlayer() > 0 && existing != null && countActive(existing, plan.id(), now) >= plan.maxPerPlayer()) {
        return Purchase.of(Status.LIMIT_REACHED);
      }
    } else if(existing != null && subscriptionActive(existing, now)) {
      if(plan.id().equals(existing.subscriptionPlan())) {
        return Purchase.of(Status.ALREADY_SUBSCRIBED);
      }
      final Plan current = plugin.plans().get(existing.subscriptionPlan());
      if(current != null) {
        if(plan.priority() <= current.priority()) {
          return Purchase.of(Status.UPGRADE_ONLY);
        }
        if(plugin.settings().license().prorateUpgrades()) {
          due = due.subtract(credit(current, existing, now)).max(BigDecimal.ZERO);
        }
      }
    }

    final FeeService.Result paid = plugin.fees().chargePlayer(id, player.getName(), due);
    switch(paid) {
      case INSUFFICIENT -> {
        return new Purchase(Status.INSUFFICIENT, due, 0L);
      }
      case ECONOMY_UNAVAILABLE -> {
        return Purchase.of(Status.ECONOMY_UNAVAILABLE);
      }
      case FAILED -> {
        return Purchase.of(Status.FAILED);
      }
      case OK -> {
      }
    }

    final LicenseAccount account = plugin.licenseStorage().getOrCreate(id, player.getName());
    final long expires;
    if(plan.kind() == Plan.Kind.LICENSE) {
      expires = plan.durationMillis() == 0 ? 0L : now + plan.durationMillis();
      account.licenses().add(new LicenseAccount.Holding(plan.id(), now, expires));
    } else {
      expires = now + plan.durationMillis();
      account.setSubscription(plan.id(), now, expires, plugin.settings().license().autoRenewDefault());
    }
    plugin.licenseStorage().saveAsync();
    plugin.permissions().refresh(player);
    return new Purchase(Status.OK, due, expires);
  }

  private static BigDecimal credit(final Plan current, final LicenseAccount account, final long now) {

    if(current.price().signum() == 0 || current.durationMillis() <= 0) {
      return BigDecimal.ZERO;
    }
    final long remaining = Math.min(Math.max(0, account.subscriptionExpires() - now), current.durationMillis());
    final BigDecimal fraction = BigDecimal.valueOf(remaining).divide(BigDecimal.valueOf(current.durationMillis()), 6, RoundingMode.HALF_UP);
    return current.price().multiply(fraction).setScale(2, RoundingMode.HALF_UP);
  }

  private void refreshWarps(final UUID owner) {

    final Player online = Bukkit.getPlayer(owner);
    if(online != null) {
      plugin.permissions().refresh(online);
    }
  }

  /** Turns automatic renewal of the player's subscription on or off. Returns false if they have none. */
  public boolean setAutoRenew(final UUID owner, final boolean value) {

    final LicenseAccount account = plugin.licenseStorage().get(owner);
    if(account == null || !account.hasSubscription()) {
      return false;
    }
    account.setAutoRenew(value);
    plugin.licenseStorage().saveAsync();
    return true;
  }

  /** Admin: gives a plan without charging. durationMillis -1 = the plan's own duration, 0 = permanent (licenses only). */
  public void grant(final UUID owner, final String name, final Plan plan, final long durationMillis) {

    final long now = System.currentTimeMillis();
    final long duration = durationMillis < 0 ? plan.durationMillis() : durationMillis;
    final LicenseAccount account = plugin.licenseStorage().getOrCreate(owner, name);
    if(plan.kind() == Plan.Kind.LICENSE) {
      account.licenses().add(new LicenseAccount.Holding(plan.id(), now, duration == 0 ? 0L : now + duration));
    } else {
      account.setSubscription(plan.id(), now, now + Math.max(duration, 1L), false);
    }
    plugin.licenseStorage().saveAsync();
    refreshWarps(owner);
  }

  /** Admin: removes one unit of a license plan, or the subscription if it is of that plan. */
  public boolean revoke(final UUID owner, final String planId) {

    final LicenseAccount account = plugin.licenseStorage().get(owner);
    if(account == null) {
      return false;
    }
    boolean removed = false;
    if(planId.equals(account.subscriptionPlan())) {
      account.clearSubscription();
      removed = true;
    } else {
      final Iterator<LicenseAccount.Holding> iterator = account.licenses().iterator();
      while(iterator.hasNext()) {
        if(iterator.next().planId().equals(planId)) {
          iterator.remove();
          removed = true;
          break;
        }
      }
    }
    if(removed) {
      plugin.licenseStorage().saveAsync();
      refreshWarps(owner);
    }
    return removed;
  }

  // ---------------------------------------------------------------- scheduled work

  /** Runs every minute: expires licenses, renews subscriptions, and enforces slot limits. */
  public void tick() {

    if(!enabled()) {
      plugin.permissions().refreshAll(); // licenses were switched off: take granted warp limits away again
      return;
    }
    final long now = System.currentTimeMillis();
    boolean dirty = false;
    for(final LicenseAccount account : plugin.licenseStorage().all()) {
      final Iterator<LicenseAccount.Holding> iterator = account.licenses().iterator();
      while(iterator.hasNext()) {
        final LicenseAccount.Holding holding = iterator.next();
        if(holding.expiresAt() != 0 && holding.expiresAt() <= now) {
          iterator.remove();
          final Plan plan = plugin.plans().get(holding.planId());
          notice(account, "license-expired", Placeholder.parsed("plan", plan == null ? holding.planId() : plan.name()));
          dirty = true;
        }
      }
      if(account.hasSubscription() && account.subscriptionExpires() <= now) {
        dirty |= renewOrExpire(account, now);
      }
    }
    dirty |= enforceSlots(now);
    plugin.permissions().refreshAll(); // expired or renewed subscriptions change the warp limit
    if(dirty) {
      plugin.licenseStorage().saveAsync();
    }
  }

  /**
   * True while the subscription runs. With license.renew-only-when-online a subscription that is due for renewal
   * keeps working for license.renew-wait, so that economies that can only charge online players (item economies)
   * do not end it just because the owner was offline when it ran out.
   */
  private boolean subscriptionActive(final LicenseAccount account, final long now) {

    if(!account.hasSubscription()) {
      return false;
    }
    if(account.subscriptionExpires() > now) {
      return true;
    }
    final Settings.LicenseSettings cfg = plugin.settings().license();
    return cfg.renewOnlyWhenOnline() && account.autoRenew() && account.subscriptionExpires() + cfg.renewWaitMillis() > now;
  }

  private boolean renewOrExpire(final LicenseAccount account, final long now) {

    final Settings.LicenseSettings cfg = plugin.settings().license();
    if(cfg.renewOnlyWhenOnline() && account.autoRenew() && Bukkit.getPlayer(account.id()) == null
       && now - account.subscriptionExpires() < cfg.renewWaitMillis()) {
      return false; // charge when the player is online again (retried every minute until renew-wait is over)
    }

    final Plan plan = plugin.plans().get(account.subscriptionPlan());
    final TagResolver planName = Placeholder.parsed("plan", plan == null ? account.subscriptionPlan() : plan.name());
    if(account.autoRenew() && plan != null && plan.enabled() && plan.kind() == Plan.Kind.SUBSCRIPTION) {
      final FeeService.Result result = plugin.fees().chargePlayer(account.id(), account.name(), plan.price());
      if(result == FeeService.Result.OK) {
        long next = account.subscriptionExpires() + plan.durationMillis();
        if(next <= now) {
          next = now + plan.durationMillis();
        }
        account.setSubscriptionExpires(next);
        notice(account, "sub-renewed", planName, Placeholder.unparsed("price", plugin.fees().format(plan.price(), null)));
        return true;
      }
      if(result == FeeService.Result.ECONOMY_UNAVAILABLE) {
        return false; // try again next minute
      }
      notice(account, "sub-renew-failed", planName, Placeholder.unparsed("price", plugin.fees().format(plan.price(), null)));
    }
    account.clearSubscription();
    notice(account, "sub-expired", planName);
    return true;
  }

  private boolean enforceSlots(final long now) {

    final ShopManager manager = QuickShopAPI.getInstance().getShopManager();
    final Map<UUID, List<MarketStorage.Entry>> byOwner = new HashMap<>();
    for(final MarketStorage.Entry entry : plugin.storage().all()) {
      if(entry.feeExempt()) {
        continue;
      }
      final Shop shop = manager.getShop(entry.shopId());
      final UUID owner = shop == null ? null : shop.getOwner().getUniqueId();
      if(owner != null) {
        byOwner.computeIfAbsent(owner, key -> new ArrayList<>()).add(entry);
      }
    }

    boolean dirty = false;
    for(final Map.Entry<UUID, List<MarketStorage.Entry>> group : byOwner.entrySet()) {
      final UUID owner = group.getKey();
      final List<MarketStorage.Entry> entries = group.getValue();
      final int allowed = entitlements(owner).publishSlots();
      final LicenseAccount existing = plugin.licenseStorage().get(owner);
      if(entries.size() <= allowed) {
        if(existing != null && existing.graceUntil() != 0) {
          existing.setGraceUntil(0);
          dirty = true;
        }
        continue;
      }
      final int excess = entries.size() - allowed;
      final String name = Bukkit.getOfflinePlayer(owner).getName();
      final LicenseAccount account = plugin.licenseStorage().getOrCreate(owner, name);
      if(account.graceUntil() == 0) {
        account.setGraceUntil(now + plugin.settings().license().graceMillis());
        dirty = true;
        if(account.graceUntil() > now) {
          notice(account, "slots-grace", Placeholder.unparsed("count", String.valueOf(excess)),
                 Placeholder.unparsed("time", Durations.formatRemaining(account.graceUntil() - now)));
        }
      }
      if(now >= account.graceUntil()) {
        entries.sort(Comparator.comparingLong(MarketStorage.Entry::publishedAt).reversed());
        for(int i = 0; i < excess; i++) {
          plugin.storage().unpublish(entries.get(i).shopId());
        }
        account.setGraceUntil(0);
        notice(account, "slots-unpublished", Placeholder.unparsed("count", String.valueOf(excess)));
        dirty = true;
      }
    }
    return dirty;
  }

  /** Shows pending notices and warnings when a player joins. */
  public void onJoin(final Player player) {

    final LicenseAccount account = plugin.licenseStorage().get(player.getUniqueId());
    if(account == null) {
      return;
    }
    account.setName(player.getName());
    boolean dirty = false;
    if(!account.notices().isEmpty()) {
      for(final String notice : account.notices()) {
        player.sendMessage(MiniMessage.miniMessage().deserialize(notice));
      }
      account.notices().clear();
      dirty = true;
    }
    final long now = System.currentTimeMillis();
    final long warn = plugin.settings().license().expiryWarningMillis();
    if(enabled() && account.hasSubscription() && !account.autoRenew() && account.subscriptionExpires() > now
       && account.subscriptionExpires() - now <= warn) {
      final Plan plan = plugin.plans().get(account.subscriptionPlan());
      plugin.send(player, "sub-expiring", Placeholder.parsed("plan", plan == null ? account.subscriptionPlan() : plan.name()),
                  Placeholder.unparsed("time", Durations.formatRemaining(account.subscriptionExpires() - now)));
    }
    if(dirty) {
      plugin.licenseStorage().saveAsync();
    }
  }

  /** Sends the message now if the player is online, otherwise keeps it for their next login. */
  void notice(final LicenseAccount account, final String key, final TagResolver... resolvers) {

    final Player online = Bukkit.getPlayer(account.id());
    if(online != null) {
      plugin.send(online, key, resolvers);
      return;
    }
    account.addNotice(MiniMessage.miniMessage().serialize(plugin.message(key, resolvers)));
  }
}
