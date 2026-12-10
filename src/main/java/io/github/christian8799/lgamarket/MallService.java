package io.github.christian8799.lgamarket;

import com.ghostchu.quickshop.api.QuickShopAPI;
import com.ghostchu.quickshop.api.shop.Shop;
import com.ghostchu.quickshop.api.shop.ShopManager;
import org.bukkit.Location;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Shop counting and mall rules.
 * <p>
 * Every QuickShop shop is either a single shop (counted on its own) or part of exactly one mall.
 * The limit methods ({@link #maxShopsPerMall}, {@link #maxMallsPerPlayer}, {@link #maxDistance}) are the single
 * place a future shop/mall license system hooks into: they return the config values, raised by the player's active subscription when licenses are enabled.
 */
@SuppressWarnings("rawtypes")
public final class MallService {

  /** What a player owns: single shops, malls, and the shops inside those malls. */
  public record Counts(int singleShops, int malls, int mallShops) {

    public int totalShops() {

      return singleShops + mallShops;
    }
  }

  public enum JoinCheck { OK, WRONG_OWNER, ALREADY_IN_MALL, NOT_IN_CLAIM, FULL, DIFFERENT_WORLD, TOO_FAR }

  private final LgaMarketPlugin plugin;

  public MallService(final LgaMarketPlugin plugin) {

    this.plugin = plugin;
  }

  /** Maximum number of shop chests in one mall owned by this player (0 = unlimited). */
  public int maxShopsPerMall(final UUID owner) {

    return plugin.licenses().maxShopsPerMall(owner);
  }

  /** Maximum number of malls this player may own (0 = unlimited). */
  public int maxMallsPerPlayer(final UUID owner) {

    return plugin.licenses().maxMallsPerPlayer(owner);
  }

  /** Maximum distance in blocks between the shop chests of one mall. */
  public double maxDistance(final UUID owner) {

    return plugin.licenses().maxMallDistance(owner);
  }

  /** Counts the shops of a player. A shop only counts toward a mall if the mall belongs to the same player. */
  public Counts count(final UUID owner) {

    int single = 0;
    int inMall = 0;
    for(final Shop shop : QuickShopAPI.getInstance().getShopManager().getAllShops()) {
      if(!owner.equals(shop.getOwner().getUniqueId())) {
        continue;
      }
      final Mall mall = plugin.malls().mallOf(shop.getShopId());
      if(mall != null && owner.equals(mall.owner())) {
        inMall++;
      } else {
        single++;
      }
    }
    return new Counts(single, plugin.malls().ownedBy(owner).size(), inMall);
  }

  /** The shops of a mall that still exist and still belong to the mall owner. */
  public List<Shop> members(final Mall mall) {

    final ShopManager manager = QuickShopAPI.getInstance().getShopManager();
    final List<Shop> result = new ArrayList<>();
    for(final long shopId : mall.shopIds()) {
      final Shop shop = manager.getShop(shopId);
      if(shop != null && mall.owner().equals(shop.getOwner().getUniqueId())) {
        result.add(shop);
      }
    }
    return result;
  }

  /**
   * Checks whether a shop may join a mall: same owner, not in a mall yet, standing in the owner's claim (if required), mall not full, and
   * within the maximum distance of every shop already in the mall (same world).
   */
  public JoinCheck checkJoin(final Mall mall, final Shop shop) {

    if(!mall.owner().equals(shop.getOwner().getUniqueId())) {
      return JoinCheck.WRONG_OWNER;
    }
    if(plugin.malls().mallOf(shop.getShopId()) != null) {
      return JoinCheck.ALREADY_IN_MALL;
    }
    if(!plugin.claims().allowedInMall(shop, mall.owner())) {
      return JoinCheck.NOT_IN_CLAIM;
    }
    final List<Shop> members = members(mall);
    final int max = maxShopsPerMall(mall.owner());
    if(max > 0 && members.size() >= max) {
      return JoinCheck.FULL;
    }
    final Location target = shop.bukkitLocation();
    if(target.getWorld() == null) {
      return JoinCheck.DIFFERENT_WORLD;
    }
    final double maxDistance = maxDistance(mall.owner());
    final double maxSquared = maxDistance * maxDistance;
    for(final Shop member : members) {
      final Location location = member.bukkitLocation();
      if(location.getWorld() == null) {
        continue;
      }
      if(!location.getWorld().equals(target.getWorld())) {
        return JoinCheck.DIFFERENT_WORLD;
      }
      if(location.distanceSquared(target) > maxSquared) {
        return JoinCheck.TOO_FAR;
      }
    }
    return JoinCheck.OK;
  }
}
