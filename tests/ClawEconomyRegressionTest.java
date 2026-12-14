package com.fgol.game;

/** Run with the same compiled Reborn and vanilla classpath as V9ShipFixesTest. */
public final class ClawEconomyRegressionTest {
    public static void main(String[] args) {
        for (int ship = 0; ship < ShipBridge.BASE_SHIP_COSTS.length; ship++) {
            int max = ShipBridge.getMaxAmmoForShip(ship);
            int pack = ShipBridge.getAmmoPackSizeForShip(ship);
            int base = ShipBridge.getAmmoCostForShip(ship);
            for (int ammo = 0; ammo <= max; ammo++) {
                int count = ShipBridge.getAmmoRefillCount(ship, ammo);
                int cost = ShipBridge.getAmmoRefillCost(ship, ammo);
                if (count != Math.min(pack, max - ammo)
                        || cost != (base * count + pack - 1) / pack) {
                    throw new AssertionError("Illegal refill: ship=" + ship + " ammo=" + ammo);
                }
                if (count == pack && cost != base) {
                    throw new AssertionError("Full-pack price changed");
                }
                if (count < pack && cost >= base) {
                    throw new AssertionError("Partial pack charged full price");
                }
            }
        }
        System.out.println("ClawEconomyRegressionTest PASS");
    }
}
