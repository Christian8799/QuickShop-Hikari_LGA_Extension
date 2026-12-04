package io.github.christian8799.lgamarket;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * A mall: a named group of shop chests (QuickShop shop IDs) owned by one player.
 * Immutable; MallStorage swaps in updated copies. A shop is either a single shop (in no mall)
 * or belongs to exactly one mall.
 */
public record Mall(String name, UUID owner, long createdAt, Set<Long> shopIds) {

  public Mall {

    shopIds = Collections.unmodifiableSet(new LinkedHashSet<>(shopIds));
  }

  /** Mall names are unique and case-insensitive. */
  public static String key(final String name) {

    return name.toLowerCase(Locale.ROOT);
  }

  public String key() {

    return key(name);
  }

  public Mall with(final long shopId) {

    final Set<Long> copy = new LinkedHashSet<>(shopIds);
    copy.add(shopId);
    return new Mall(name, owner, createdAt, copy);
  }

  public Mall without(final long shopId) {

    final Set<Long> copy = new LinkedHashSet<>(shopIds);
    copy.remove(shopId);
    return new Mall(name, owner, createdAt, copy);
  }
}
