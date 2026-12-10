package io.github.christian8799.lgamarket;

import org.bukkit.Material;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A purchasable plan, defined in plans.yml and editable in game.
 * <ul>
 *   <li>LICENSE: a single, usually expensive, publishing license. Buying it again stacks another license.</li>
 *   <li>SUBSCRIPTION: a recurring plan that grants publish slots and bigger malls while it is active.</li>
 * </ul>
 * Number conventions for publishSlots, malls, shopsPerMall: 0 = nothing granted, -1 = unlimited.
 */
public final class Plan {

  public enum Kind { LICENSE, SUBSCRIPTION }

  public static final Pattern ID = Pattern.compile("[a-z0-9_-]{2,32}");
  private static final BigDecimal MAX_PRICE = new BigDecimal("1000000000000");
  private static final long MIN_SUBSCRIPTION_PERIOD = 3_600_000L;

  private final String id;
  private final Kind kind;
  private String name;
  private List<String> description = new ArrayList<>();
  private Material icon = Material.PAPER;
  private boolean enabled = true;
  private BigDecimal price = BigDecimal.ZERO;
  private long durationMillis;
  private int publishSlots = 1;
  private int malls;
  private int shopsPerMall;
  private int warps;
  private int claims;
  private double mallDistance;
  private BigDecimal salePercentage;
  private int maxPerPlayer;
  private int priority;
  private String permission = "";

  public Plan(final String id, final Kind kind) {

    this.id = id;
    this.kind = kind;
    this.name = id;
    if(kind == Kind.SUBSCRIPTION) {
      this.durationMillis = 30L * 86_400_000L;
    }
  }

  /** A deep copy with the same id and kind, so edits can be validated before they replace the original. */
  public Plan copy() {

    final Plan plan = new Plan(id, kind);
    plan.name = name;
    plan.description = new ArrayList<>(description);
    plan.icon = icon;
    plan.enabled = enabled;
    plan.price = price;
    plan.durationMillis = durationMillis;
    plan.publishSlots = publishSlots;
    plan.malls = malls;
    plan.shopsPerMall = shopsPerMall;
    plan.warps = warps;
    plan.claims = claims;
    plan.mallDistance = mallDistance;
    plan.salePercentage = salePercentage;
    plan.maxPerPlayer = maxPerPlayer;
    plan.priority = priority;
    plan.permission = permission;
    return plan;
  }

  public String id() {

    return id;
  }

  public Kind kind() {

    return kind;
  }

  public String name() {

    return name;
  }

  public void setName(final String value) {

    this.name = value == null || value.isBlank() ? id : value;
  }

  public List<String> description() {

    return List.copyOf(description);
  }

  public void setDescription(final List<String> lines) {

    this.description = new ArrayList<>(lines == null ? List.of() : lines);
  }

  public Material icon() {

    return icon;
  }

  public void setIcon(final Material material) {

    this.icon = material != null && material.isItem() && !material.isAir() ? material : Material.PAPER;
  }

  public boolean enabled() {

    return enabled;
  }

  public void setEnabled(final boolean value) {

    this.enabled = value;
  }

  public BigDecimal price() {

    return price;
  }

  public void setPrice(final BigDecimal value) {

    if(value == null || value.signum() < 0) {
      this.price = BigDecimal.ZERO;
    } else {
      this.price = value.min(MAX_PRICE).setScale(2, java.math.RoundingMode.HALF_UP);
    }
  }

  /** Duration in milliseconds. For licenses 0 = permanent; subscriptions always have a period of at least one hour. */
  public long durationMillis() {

    return durationMillis;
  }

  public void setDurationMillis(final long value) {

    long clamped = Math.max(0, Math.min(value, Durations.MAX_MILLIS));
    if(kind == Kind.SUBSCRIPTION && clamped < MIN_SUBSCRIPTION_PERIOD) {
      clamped = MIN_SUBSCRIPTION_PERIOD;
    }
    this.durationMillis = clamped;
  }

  public int publishSlots() {

    return publishSlots;
  }

  public void setPublishSlots(final int value) {

    this.publishSlots = Math.max(-1, value);
  }

  public int malls() {

    return malls;
  }

  public void setMalls(final int value) {

    this.malls = Math.max(-1, value);
  }

  public int shopsPerMall() {

    return shopsPerMall;
  }

  public void setShopsPerMall(final int value) {

    this.shopsPerMall = Math.max(-1, value);
  }

  /** Player warps a holder may create (subscriptions only). 0 = none, -1 = unlimited. */
  public int warps() {

    return warps;
  }

  public void setWarps(final int value) {

    this.warps = Math.max(-1, value);
  }

  /** Claim chunks a holder gets in LandClaimPlugin (subscriptions only). 0 = none, -1 = the claims.max-amount limit. */
  public int claims() {

    return claims;
  }

  public void setClaims(final int value) {

    this.claims = Math.max(-1, value);
  }

  public double mallDistance() {

    return mallDistance;
  }

  public void setMallDistance(final double value) {

    this.mallDistance = Math.max(0, Math.min(value, 100_000));
  }

  /** Marketplace sale percentage for holders of this plan, or null to use the global value. Subscriptions only. */
  public BigDecimal salePercentage() {

    return salePercentage;
  }

  public void setSalePercentage(final BigDecimal value) {

    if(value == null || value.signum() < 0) {
      this.salePercentage = null;
    } else {
      this.salePercentage = value.min(BigDecimal.valueOf(100)).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
    }
  }

  /** Licenses: how many of this license one player may hold at the same time (0 = unlimited). */
  public int maxPerPlayer() {

    return maxPerPlayer;
  }

  public void setMaxPerPlayer(final int value) {

    this.maxPerPlayer = Math.max(0, value);
  }

  /** Subscriptions: a higher priority is an upgrade. Also the sort order in menus. */
  public int priority() {

    return priority;
  }

  public void setPriority(final int value) {

    this.priority = value;
  }

  /** Permission required to buy this plan; empty = none. */
  public String permission() {

    return permission;
  }

  public void setPermission(final String value) {

    this.permission = value == null ? "" : value.trim();
  }

  /** Formats a slot/mall count: -1 = "unlimited", 0 = "-". */
  public static String count(final int value) {

    return value < 0 ? "unlimited" : value == 0 ? "-" : String.valueOf(value);
  }
}
