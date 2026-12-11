package io.github.christian8799.lgamarket;

import java.util.ArrayList;
import java.util.List;

/** The actions of one shop plus how often and how likely they fire. Main thread only. */
final class ShopActionConfig {

  private final List<ShopAction> actions = new ArrayList<>();
  private double chance = 100.0;
  private int cooldownSeconds;

  List<ShopAction> actions() {

    return actions;
  }

  /** Chance in percent that the actions fire for a purchase (100 = always). */
  double chance() {

    return chance;
  }

  void setChance(final double chance) {

    this.chance = Math.max(0.0, Math.min(100.0, chance));
  }

  /** Seconds a buyer has to wait before the actions can fire for them again (0 = no limit). */
  int cooldownSeconds() {

    return cooldownSeconds;
  }

  void setCooldownSeconds(final int seconds) {

    this.cooldownSeconds = Math.max(0, Math.min(seconds, 86_400));
  }
}
