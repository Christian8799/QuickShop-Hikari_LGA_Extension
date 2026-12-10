package io.github.christian8799.lgamarket;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * What one player holds: purchased licenses and at most one subscription. Mutable, main thread only.
 */
public final class LicenseAccount {

  /** One purchased license unit. expiresAt 0 = permanent. */
  public record Holding(String planId, long purchasedAt, long expiresAt) {}

  private static final int MAX_NOTICES = 5;

  private final UUID id;
  private String name;
  private final List<Holding> licenses = new ArrayList<>();
  private String subscriptionPlan;
  private long subscriptionStarted;
  private long subscriptionExpires;
  private boolean autoRenew;
  private long graceUntil;
  private boolean claimsGranted;
  private long claimGraceUntil;
  private final List<String> notices = new ArrayList<>();

  public LicenseAccount(final UUID id, final String name) {

    this.id = id;
    this.name = name;
  }

  public UUID id() {

    return id;
  }

  public String name() {

    return name == null || name.isBlank() ? id.toString() : name;
  }

  public void setName(final String name) {

    if(name != null && !name.isBlank()) {
      this.name = name;
    }
  }

  public List<Holding> licenses() {

    return licenses;
  }

  public boolean hasSubscription() {

    return subscriptionPlan != null;
  }

  public String subscriptionPlan() {

    return subscriptionPlan;
  }

  public long subscriptionStarted() {

    return subscriptionStarted;
  }

  public long subscriptionExpires() {

    return subscriptionExpires;
  }

  public boolean autoRenew() {

    return autoRenew;
  }

  public void setAutoRenew(final boolean value) {

    this.autoRenew = value;
  }

  public void setSubscription(final String planId, final long started, final long expires, final boolean autoRenew) {

    this.subscriptionPlan = planId;
    this.subscriptionStarted = started;
    this.subscriptionExpires = expires;
    this.autoRenew = autoRenew;
  }

  public void setSubscriptionExpires(final long expires) {

    this.subscriptionExpires = expires;
  }

  public void clearSubscription() {

    this.subscriptionPlan = null;
    this.subscriptionStarted = 0;
    this.subscriptionExpires = 0;
    this.autoRenew = false;
  }

  /** Time until which excess published shops are tolerated; 0 = no grace period running. */
  public long graceUntil() {

    return graceUntil;
  }

  public void setGraceUntil(final long value) {

    this.graceUntil = value;
  }

  /** True once a plan has given this player claim chunks; the claim rules only ever touch land of such players. */
  public boolean claimsGranted() {

    return claimsGranted;
  }

  public void setClaimsGranted(final boolean value) {

    this.claimsGranted = value;
  }

  /** Time until which claims of an ended plan stay; 0 = no grace period running. */
  public long claimGraceUntil() {

    return claimGraceUntil;
  }

  public void setClaimGraceUntil(final long value) {

    this.claimGraceUntil = value;
  }

  /** Messages (MiniMessage) to show on the next login. */
  public List<String> notices() {

    return notices;
  }

  public void addNotice(final String miniMessage) {

    notices.add(miniMessage);
    while(notices.size() > MAX_NOTICES) {
      notices.remove(0);
    }
  }

  public boolean isEmpty() {

    return licenses.isEmpty() && subscriptionPlan == null && graceUntil == 0 && notices.isEmpty() && !claimsGranted && claimGraceUntil == 0;
  }
}
