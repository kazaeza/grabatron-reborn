package com.fgol.game;

import com.fgol.lib.gfx.BaseScreen;
import com.fgol.lib.gfx.ClipRect;
import com.fgol.lib.gfx.ImageSequence;
import com.fgol.lib.gui.BitmapFont;
import com.fgol.lib.gui.control.GuiControl;
import com.fgol.lib.gui.image.TextImage;
import com.fgol.lib.sys.FixedPoint;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.platform.system.Host;
import com.fgol.platform.system.SoundBank;
import com.fgol.reborn.CampaignManager;
import com.fgol.reborn.RebornGfx;
import com.fgol.reborn.RebornOps;
import com.fgol.reborn.RebornShipSystems;
import com.fgol.reborn.RebornUiPanel;
import java.io.DataInputStream;
import java.io.IOException;

/**
 * Grabatron: REBORN - Package-private bridge inside com.fgol.game (classes2.dex)
 * owning 100% of ShipStats & ScreenUpgrades integration, ART-safe <clinit> 6-ship
 * array builders, lossless 5/6-ship save/load with strict bounds, SOLARIS-0
 * (Ship #6) custom HD Hangar & Flight rendering via RebornGfx, and Ship #6
 * Chapter 6 Blueprint gating.
 */
public final class ShipBridge {
    public static final int NUM_SHIPS = 6;
    public static final int SHIP_SOLARIS = 5;

    public static final int STARTER_AMMO_ON_UNLOCK = 4;
    public static final int AMMO_PER_PACK = 4;
    public static final int POWERUP_MORE_CRYSTALS = 0;
    public static final int MAX_MORE_CRYSTALS_LEVEL = 8;
    public static final int POWERUP_REACTOR_CORE = 2;
    public static final int MAX_REACTOR_CORE_LEVEL = 4;
    public static final int FLEET_MASTERY_CRYSTAL_CAP_PCT = 60;
    public static final int MAX_RELIC_BONUS_HP = 22;
    public static final int MAX_COMBINED_SHIP_DISCOUNT_PCT = 48;

    private static final int FP_ONE = 65536;
    private static final int ANGLE_MASK = 16777215;
    private static final int ANGLE_QUARTER = 4194304;
    private static final int ANGLE_FULL = 16777216;

    private static final String ASSET_SHIP6_HULL = "ship6_hull";
    private static final String ASSET_SHIP6_SHEET = "ship6_solaris_sheet";
    private static final String ASSET_SHIP6_CLAW_OPEN = "ship6_claw_open";
    private static final String ASSET_SHIP6_CLAW_CLOSED = "ship6_claw_closed";
    private static final String ASSET_SHIP6_HANGAR = "ship6_hangar_icon";
    private static final String ASSET_SHIP6_HALO_RING = "ship6_halo_ring";
    private static final String ASSET_SHIP6_THRUSTER_FLARE = "ship6_thruster_flare";

    public static final int SOLARIS_SHEET_COLS = 2;
    public static final int SOLARIS_SHEET_ROWS = 4;
    public static final int SOLARIS_FRAME_OVERDRIVE = 6;
    public static final int SOLARIS_FRAME_HANGAR_HERO = 7;

    private static final int SOLARIS_CHAIN_LINK_TINT = 0xFFFFDC88;
    public static final int SHIP6_COST_BASE = 96000;

    private static final String SHIP6_DESC_LOCKED =
        "PRECURSOR ARK BLUEPRINT. DEFEAT ARCHON-ZERO IN CH.6 TO UNLOCK COMMISSION.";
    private static final String SHIP6_DESC_UNLOCKED =
        "PRECURSOR ARK. SOLAR AUTO-PARRY AND +32% THROW. MODULE: SINGULARITY.";
    private static final String SHIP6_LOCKED_TAB = "CH.6 LOCK";
    private static final String SHIP6_LOCKED_DIALOG_TITLE = "BLUEPRINT LOCKED";
    private static final String SHIP6_LOCKED_DIALOG_BODY =
        "DEFEAT ARCHON-ZERO IN CH.6 TO UNLOCK SOLARIS-0 BLUEPRINT!";

    // Exact REBORN v9 locked economy & progression tables (V9_CONTENT_SPEC.md §8.2)
    public static final int[] BASE_SHIP_COSTS = {0, 5200, 15500, 32000, 58000, SHIP6_COST_BASE};
    public static final int[] BASE_WEAPON_COSTS = {450, 1000, 1800, 3200, 5200, 9500};
    public static final int[] BASE_SHIP_PWR = {10, 22, 40, 62, 88, 124};
    public static final int[] BASE_MAX_HP = {125, 165, 205, 275, 315, 370};
    public static final int HP_PER_SHIELD_PIP = 22;
    public static final int HAZARD_RES_PER_SHIELD_PIP = 7;
    public static final int PWR_PER_STAT_PIP = 5;
    public static final int PWR_PER_FLEET_PIP = 2;
    public static final int PWR_PER_REACTOR_PIP = 5;
    public static final int PWR_MODULE_BONUS = 10;

    private static final int[][] MIN_UPGRADES_MIRROR = {
        {1, 1, 1},
        {1, 2, 2},
        {3, 2, 3},
        {2, 3, 3},
        {4, 4, 4},
        {5, 5, 5}
    };

    private static final int[][] MAX_UPGRADES_MIRROR = {
        {4, 4, 4},
        {4, 6, 5},
        {7, 6, 6},
        {5, 7, 7},
        {8, 8, 8},
        {9, 9, 9}
    };

    private static final String[] BASE_SHIP_DESCS = {
        "HARVESTER HARRIER. WHIP-DEFLECT AND FAST ABDUCT. MODULE: EMP DISRUPTER.",
        "HEAVY BRAWLER. +28% THROW AND +2 CAR ARMOR. MODULE: KINETIC PULSE.",
        "CANYON INTERCEPTOR. 15.5M SNIPER CLAW AND AIR SNIPE. MODULE: LANCE.",
        "GRAVITY CRUISER. AA THROW CURVE AND CRATER SLAM. MODULE: GRAVITY WELL.",
        "ARMADA PREDATOR. 2X ABDUCT AND HULL SIPHON. MODULE: MICRO-SWARM.",
        SHIP6_DESC_LOCKED
    };

    private static final String[] ENHANCEMENT_DESCS_V5 = {
        "SPEED +8% + AA DR - LV.3 SLIPSTREAM",
        "+22 HP +7% DR - LV.2 REGEN / LV.4 AEGIS",
        "+12% BREAK +8% GRAB - LV.3 CRATER SLAM"
    };

    private static final String MORE_CRYSTALS_DESC =
        "MORE CRYSTALS: SPAWN % + 3% VALUE PER LV";

    private static final String REACTOR_CORE_DESC =
        "REACTOR CORE: +15% BOOST, -8% ULT CD, +5 PWR";

    // Exact v9 affordable multi-round Ultimate ammo packs (+4/+5 rounds per pack!)
    public static final int[] AMMO_COSTS = {250, 300, 380, 460, 550, 650};
    public static final int[] AMMO_PER_PACK_BY_SHIP = {4, 4, 4, 4, 5, 5};
    public static final int[] STARTER_AMMO_ON_UNLOCK_BY_SHIP = {4, 4, 4, 4, 5, 5};
    public static final int[] MAX_SHIP_AMMO = {8, 8, 10, 10, 12, 12};

    private static final String[] MODULE_SHORT_DESCS = {
        "7.5S CD - 34M EMP STUN + SHIELD SHATTER",
        "9.0S CD - 26M SHOCKWAVE LAUNCHES VEHICLES",
        "8.0S CD - 6 HIGH-SPEED SNIPER BOLTS",
        "11.0S CD - 3S ORBITAL FLAK + AIR LOCKDOWN",
        "11.5S CD - 8 SEEKERS + HULL SIPHON LEECH",
        "14.0S CD - 44M SOLAR LANCE + SHIELD BREAK"
    };

    private static final CollRequest beamReq = new CollRequest();
    private static final int[] tmpScr = new int[2];
    private static final int[] tmpScr2 = new int[2];
    private static final ClipRect uiClip = new ClipRect(0, 0, 480, 320);

    // P0-02: Per-ship isolated module ammo storage (switching to SCOUT NEVER destroys SOLARIS-0 ammo!)
    private static final int[] shipAmmoByShip = new int[NUM_SHIPS];

    // v5 mirror of private ScreenUpgrades.shipUpgrades & shipPowerups[2] (Reactor Core)
    private static final int[][] shipUpgradesMirror = {
        {1, 1, 1},
        {1, 2, 2},
        {3, 2, 3},
        {2, 3, 3},
        {4, 4, 4},
        {5, 5, 5}
    };
    private static int moreCrystalsMirror = 0;
    private static int reactorCoreMirror = 0;

    private static int fpSolarisAnimPhase = 0;
    private static int fpSolarisHaloRot = 0;
    private static int fpSolarisHaloSpeedFP = 2621440;
    private static int solarisSmoothVx = 0;
    private static int lastSolarisSheetFrame = 0;
    private static boolean lastSolarisFlipX = false;
    private static boolean prevSolarisClawClamped = false;
    private static int fpClawSpringTimer = 0;
    private static final int CLAW_SPRING_DUR_FP = 17039; // 0.26s clamp spring-overshoot bounce
    private static int solarisClockMs = 0;
    private static long lastHeavyClawFeedbackMs = 0L;
    private static OkScreen dialogBlueprintLocked = null;
    private static OkScreen dialogPrevShipLocked = null;
    private static int dialogPrevShipLockedFor = -1;

    private ShipBridge() {
    }

    // =========================================================================
    // 1. ShipStats.<clinit> 6-SHIP & LEVEL-9 BUILDERS (ART static final safe)
    // =========================================================================

    public static int[][] buildShipData() {
        // {maxAmmo, maxExtraLives, baseMaxHP} per REBORN v5 tables (+22 HP/Shield pip -> 125..458 HP)
        return new int[][] {
            new int[] {8, 0, 125},  // 0: SCOUT (125 -> 191 HP)
            new int[] {8, 1, 165},  // 1: MUSTAX (165 -> 253 HP)
            new int[] {10, 2, 205}, // 2: HORNET (205 -> 293 HP)
            new int[] {10, 3, 275}, // 3: TALONATOR (275 -> 363 HP)
            new int[] {12, 4, 315}, // 4: XENOCLAW (315 -> 403 HP)
            new int[] {12, 5, 370}  // 5: SOLARIS-0 (370 -> 458 HP)
        };
    }

    public static int[][] buildShipAnimSetData() {
        return new int[][] {
            new int[] {3, 0, 1, 2},
            new int[] {4, 149, 153, 154},
            new int[] {5, 143, 151, 152},
            new int[] {6, 157, 158, 159},
            new int[] {7, 150, 155, 156},
            new int[] {7, 150, 155, 156} // CollData backing only; visuals use RebornGfx ship6_hull/claw
        };
    }

    public static int[] buildSpeedLevels() {
        return new int[] {1, 40, 46, 52, 58, 64, 70, 76, 83, 90};
    }

    public static int[] buildShieldLevels() {
        return new int[] {1, 3, 5, 7, 9, 11, 13, 15, 18, 22};
    }

    public static int[] buildMagnetLevels() {
        return new int[] {1, 5, 10, 15, 20, 26, 32, 38, 44, 52};
    }

    public static int getMaxPossibleShipHealth() {
        // v9 §8.2: SOLARIS-0 base 370 HP + 4 Shield pips * 22 HP + 22 Relic HP (RELIC_3 + RELIC_4) = 480 HP (480 << 16)
        int[][] data = ShipStats.cShipData;
        int maxShieldPips = MAX_UPGRADES_MIRROR[SHIP_SOLARIS][1] - MIN_UPGRADES_MIRROR[SHIP_SOLARIS][1];
        if (data != null && data.length > SHIP_SOLARIS && data[SHIP_SOLARIS] != null && data[SHIP_SOLARIS].length > 2) {
            return (data[SHIP_SOLARIS][2] + (maxShieldPips * HP_PER_SHIELD_PIP) + MAX_RELIC_BONUS_HP) << 16;
        }
        return (BASE_MAX_HP[SHIP_SOLARIS] + (maxShieldPips * HP_PER_SHIELD_PIP) + MAX_RELIC_BONUS_HP) << 16;
    }

    // =========================================================================
    // 2. ScreenUpgrades.<clinit> 6-SHIP BUILDERS (ART static final safe)
    // =========================================================================

    public static boolean[] buildShipUnlocked() {
        return new boolean[] {true, false, false, false, false, false};
    }

    public static boolean[] buildWeaponUnlocked() {
        return new boolean[] {false, false, false, false, false, false};
    }

    public static int[][] buildShipUpgrades() {
        return new int[][] {
            new int[] {1, 1, 1},
            new int[] {1, 2, 2},
            new int[] {3, 2, 3},
            new int[] {2, 3, 3},
            new int[] {4, 4, 4},
            new int[] {5, 5, 5}
        };
    }

    public static int[] buildMaxShipAmmo() {
        return new int[] {8, 8, 10, 10, 12, 12};
    }

    /** 6-ship MissileWeapon.cNumMissiles builder for MissileWeapon.<clinit> (prevents AIOOBE on Ship #6). */
    public static int[] buildNumMissiles() {
        return new int[] {7, 8, 9, 9, 9, 9};
    }

    public static int[] buildMaxEnergy() {
        return new int[] {125, 165, 205, 275, 315, 370};
    }

    public static int[][] buildMinUpgrades() {
        return new int[][] {
            new int[] {1, 1, 1},
            new int[] {1, 2, 2},
            new int[] {3, 2, 3},
            new int[] {2, 3, 3},
            new int[] {4, 4, 4},
            new int[] {5, 5, 5}
        };
    }

    public static int[][] buildMaxUpgrades() {
        return new int[][] {
            new int[] {4, 4, 4},
            new int[] {4, 6, 5},
            new int[] {7, 6, 6},
            new int[] {5, 7, 7},
            new int[] {8, 8, 8},
            new int[] {9, 9, 9}
        };
    }

    public static int[] buildShipCosts() {
        return new int[] {0, 5200, 15500, 32000, 58000, SHIP6_COST_BASE};
    }

    public static int[] buildWeaponCosts() {
        return new int[] {450, 1000, 1800, 3200, 5200, 9500};
    }

    /** v5/v9 ScreenUpgrades.<clinit> builder: Global MoreCrystals(8), ExtraLives(2), ReactorCore(4). */
    public static int[] buildMaxPowerups() {
        return new int[] {MAX_MORE_CRYSTALS_LEVEL, 2, MAX_REACTOR_CORE_LEVEL};
    }

    public static int[][] buildPowerupCosts() {
        return new int[][] {
            new int[] {400, 800, 1400, 2200, 3400, 5000, 7200, 10000},
            new int[] {2000, 4500},
            new int[] {1000, 2400, 5200, 9800}
        };
    }

    /** v5 ScreenUpgrades.<clinit> builder: 3rd global powerup telemetry name for Reactor Core. */
    public static String[] buildPowerupNames() {
        return new String[] {"MoreCrystals", "Lives", "ReactorCore"};
    }

    /** v5 ScreenUpgrades.<clinit> builder: adds symbol-energy icon for Reactor Core (section 3, item 2). */
    public static String[][] buildItemIcons() {
        return new String[][] {
            new String[] {"dummy", "symbol-energy"},
            new String[] {"symbol-missiles"},
            new String[] {"symbol-speed", "symbol-sheild", "symbol-magnet"},
            new String[] {"symbol-crystals", "symbol-extralifes", "symbol-energy"}
        };
    }

    /** v5 ScreenUpgrades.<clinit> builder: adds Reactor Core & milestone enhancement descriptions (strict ASCII). */
    public static String[][] buildItemDescs() {
        return new String[][] {
            new String[] {"NAME", "ENERGY"},
            new String[] {"WEAPON"},
            new String[] {ENHANCEMENT_DESCS_V5[0], ENHANCEMENT_DESCS_V5[1], ENHANCEMENT_DESCS_V5[2]},
            new String[] {MORE_CRYSTALS_DESC, "EXTRA LIVES - CONSUMABLE", REACTOR_CORE_DESC}
        };
    }

    public static int[][][] buildUpgradeCosts() {
        // Verified: cUpgradeCosts[k][j].length == cMaxUpgrades[k][j] - cMinUpgrades[k][j] (v8: 9/10/11/11/12/12 = 65 pips)
        return new int[][][] {
            new int[][] {
                new int[] {250, 500, 850},
                new int[] {250, 500, 850},
                new int[] {250, 550, 900}
            },
            new int[][] {
                new int[] {500, 950, 1500},
                new int[] {550, 1000, 1600, 2300},
                new int[] {500, 1000, 1550}
            },
            new int[][] {
                new int[] {900, 1450, 2100, 2900},
                new int[] {950, 1500, 2200, 3050},
                new int[] {900, 1500, 2150}
            },
            new int[][] {
                new int[] {1500, 2300, 3300},
                new int[] {1550, 2400, 3500, 4800},
                new int[] {1500, 2350, 3400, 4600}
            },
            new int[][] {
                new int[] {2600, 3900, 5400, 7200},
                new int[] {2700, 4050, 5600, 7500},
                new int[] {2550, 3850, 5300, 7000}
            },
            new int[][] {
                new int[] {5500, 8200, 11500, 15500},
                new int[] {5500, 8200, 11500, 15500},
                new int[] {5200, 7800, 11000, 14800}
            }
        };
    }

    public static String[] buildShipIcons() {
        return new String[] {
            "ship-standard",
            "ship-yellow-upgrade",
            "ship-red-upgrade",
            "ship-pink-upgrade",
            "ship-black-upgrade",
            "ship-black-upgrade"
        };
    }

    public static String[] buildWeaponNames() {
        return new String[] {
            "EMP DISRUPTER",
            "KINETIC PULSE",
            "PRECISION LANCE",
            "GRAVITY WELL",
            "MICRO-SWARM",
            "SINGULARITY BEAM"
        };
    }

    public static String[] buildShipNames() {
        return new String[] {
            "SCOUT",
            "MUSTAX",
            "HORNET",
            "TALONATOR",
            "XENOCLAW",
            "SOLARIS-0"
        };
    }

    public static String[] buildShipDescriptions() {
        String[] out = new String[NUM_SHIPS];
        for (int i = 0; i < NUM_SHIPS; i++) {
            out[i] = BASE_SHIP_DESCS[i];
        }
        return out;
    }

    public static String[] buildSectionTitles() {
        return new String[] {
            "SHIP DESCRIPTION",
            "TACTICAL MODULE",
            "SHIP ENHANCEMENTS",
            "POWERUPS"
        };
    }

    public static int getAmmoCostForShip(int shipIdx) {
        if (shipIdx < 0) {
            return AMMO_COSTS[0];
        }
        if (shipIdx >= AMMO_COSTS.length) {
            return AMMO_COSTS[AMMO_COSTS.length - 1];
        }
        return AMMO_COSTS[shipIdx];
    }

    public static int getMaxAmmoForShip(int shipIdx) {
        if (shipIdx < 0) {
            return MAX_SHIP_AMMO[0];
        }
        if (shipIdx >= MAX_SHIP_AMMO.length) {
            return MAX_SHIP_AMMO[MAX_SHIP_AMMO.length - 1];
        }
        return MAX_SHIP_AMMO[shipIdx];
    }

    public static int getAmmoPackSizeForShip(int shipIdx) {
        return AMMO_PER_PACK_BY_SHIP[clampShipIdx(shipIdx)];
    }

    /** Hangar sells only the rounds that fit. Round up so a full pack is never undercut. */
    public static int getAmmoRefillCost(int shipIdx, int currentAmmo) {
        int pack = getAmmoPackSizeForShip(shipIdx);
        int count = getAmmoRefillCount(shipIdx, currentAmmo);
        return (getAmmoCostForShip(shipIdx) * count + pack - 1) / pack;
    }

    public static int getAmmoRefillCount(int shipIdx, int currentAmmo) {
        return Math.min(getAmmoPackSizeForShip(shipIdx),
            Math.max(0, getMaxAmmoForShip(shipIdx) - Math.max(0, currentAmmo)));
    }

    public static int getStarterAmmoForShip(int shipIdx) {
        return STARTER_AMMO_ON_UNLOCK_BY_SHIP[clampShipIdx(shipIdx)];
    }

    private static boolean isShip6BlueprintUnlockedSafe() {
        try {
            return CampaignManager.isShip6BlueprintUnlocked();
        } catch (Throwable t) {
            return false;
        }
    }

    // =========================================================================
    // 3. CUSTOM HANGAR TAB IMAGE FOR SHIP #6 (SOLARIS-0 HD ART, NO VANILLA SHIP 5)
    // =========================================================================

    private static final class Ship6TabImage extends MenuImage {
        Ship6TabImage(ImageSequence fallbackSeq, int frame) {
            super(fallbackSeq, frame);
        }

        @Override
        public void paint(fgolGraphics g) {
            if (g == null) {
                return;
            }
            if (!RebornGfx.hasAsset(ASSET_SHIP6_HANGAR)) {
                super.paint(g);
                return;
            }
            boolean owned = ScreenUpgrades.shipUnlocked != null
                && ScreenUpgrades.shipUnlocked.length > SHIP_SOLARIS
                && ScreenUpgrades.shipUnlocked[SHIP_SOLARIS];
            boolean bpUnlocked = isShip6BlueprintUnlockedSafe();
            int cx = this.clipRect.x0 + (this.clipRect.w >> 1);
            int cy = this.clipRect.y0 + (this.clipRect.h >> 1);
            int baseSide = this.clipRect.w < this.clipRect.h ? this.clipRect.w : this.clipRect.h;
            if (baseSide < 16) {
                baseSide = 16;
            }
            // v9.1: ship6_hangar_icon.webp has ~30% transparent margin; 1.55x matches vanilla tab ship silhouette size
            int drawSide = (int) ((((long) baseSide) * (long) this.fp_scale * 101580L) >> 32);
            int maxTabSide = (this.clipRect.w * 96) / 100;
            if (maxTabSide > 16 && drawSide > maxTabSide) {
                drawSide = maxTabSide;
            }
            if (drawSide < 14) {
                drawSide = 14;
            }
            // P2-GFX-02: Preserve GuiControl's second additive highlight/activated pass on Tab 6
            int prevBlendCol = g.getBlendColor();
            if (prevBlendCol == -2139062144 || prevBlendCol == -2132746016) {
                RebornGfx.drawSprite(g, ASSET_SHIP6_HANGAR, cx, cy, drawSide, drawSide, 0,
                    prevBlendCol, RebornGfx.BLEND_ADDITIVE);
                return;
            }
            int tint;
            boolean glowRim = false;
            if (owned) {
                tint = -1;
                glowRim = (ScreenUpgrades.ship == SHIP_SOLARIS);
            } else if (bpUnlocked) {
                boolean afford = FrontEnd.totalCrystals >= getEffectiveShipCost(SHIP_SOLARIS);
                tint = afford ? 0xFFFFFFFF : 0xCC99AABB;
                glowRim = afford || (ScreenUpgrades.ship == SHIP_SOLARIS);
            } else {
                tint = 0x88556677;
            }
            // v3 Polish: Vanilla-identical #55FFA8 mint-cyan 4-offset additive rim glow on active/ready Tab 6
            if (glowRim) {
                int rimCol = 0x4855FFA8;
                RebornGfx.drawSprite(g, ASSET_SHIP6_HANGAR, cx - 2, cy, drawSide, drawSide, 0, rimCol, RebornGfx.BLEND_ADDITIVE);
                RebornGfx.drawSprite(g, ASSET_SHIP6_HANGAR, cx + 2, cy, drawSide, drawSide, 0, rimCol, RebornGfx.BLEND_ADDITIVE);
                RebornGfx.drawSprite(g, ASSET_SHIP6_HANGAR, cx, cy - 2, drawSide, drawSide, 0, rimCol, RebornGfx.BLEND_ADDITIVE);
                RebornGfx.drawSprite(g, ASSET_SHIP6_HANGAR, cx, cy + 2, drawSide, drawSide, 0, rimCol, RebornGfx.BLEND_ADDITIVE);
            }
            RebornGfx.drawSprite(g, ASSET_SHIP6_HANGAR, cx, cy, drawSide, drawSide, 0, tint, RebornGfx.BLEND_NORMAL);
            if (this.overlay != null) {
                this.overlay.clipRect.x0 = (short) (this.clipRect.x0 + ((this.clipRect.w - this.overlay.clipRect.w) >> 1));
                this.overlay.clipRect.y0 = (short) (this.clipRect.y0 + ((this.clipRect.h - this.overlay.clipRect.h) >> 1));
                this.overlay.paint(g);
            }
            RebornGfx.resetGraphicsState(g);
        }
    }

    // =========================================================================
    // 4. ScreenUpgrades HANGAR LIFECYCLE, ECONOMY LOCK & SHIP #6 RENDERING
    // =========================================================================

    /** Hook at end of ScreenUpgrades.<init>() right after cellItems.layout(). */
    public static void afterUpgradesInit(ScreenUpgrades su) {
        if (su == null) {
            return;
        }
        RebornGfx.preload(ASSET_SHIP6_HANGAR, ASSET_SHIP6_HULL, ASSET_SHIP6_SHEET,
            ASSET_SHIP6_CLAW_OPEN, ASSET_SHIP6_CLAW_CLOSED, ASSET_SHIP6_HALO_RING, ASSET_SHIP6_THRUSTER_FLARE);
        refreshHangarDynamicStrings();

        // Replace Ship #6 tab renderer so vanilla black saucer never appears under SOLARIS-0
        if (su.ctrlShips != null && su.ctrlShips.length > SHIP_SOLARIS && su.ctrlShips[SHIP_SOLARIS] != null
                && su.ctrlShipsImg != null && su.ctrlShipsImg.length > SHIP_SOLARIS && ScreenUpgrades.isUpgrades != null) {
            ImageSequence fallbackSeq = ScreenUpgrades.isUpgrades.getImageSequence(ScreenUpgrades.strShipIcons[SHIP_SOLARIS]);
            MenuImage customTab = new Ship6TabImage(fallbackSeq, 0);
            customTab.initialise();
            customTab.overlay = su.ctrlShips[SHIP_SOLARIS].controlImage != null
                ? su.ctrlShips[SHIP_SOLARIS].controlImage.overlay : null;
            su.ctrlShipsImg[SHIP_SOLARIS] = customTab;
            su.ctrlShips[SHIP_SOLARIS].controlImage = customTab;
        }

        // Disable dead 2012 $0.99 Buy Crystals IAP button
        if (su.ctrlBuy != null) {
            su.ctrlBuy.hidden = true;
            su.ctrlBuy.greyed = true;
        }

        // Replace dead IAP prompt with clean ASCII crystal notice
        su.dialogNotEnoughCrystals = new ConfirmScreen(
            "ALERT",
            "NOT ENOUGH CRYSTALS!\nEARN MORE IN FLIGHT!",
            FrontEnd.gfxMenuOk,
            FrontEnd.gfxMenuNo);
        su.dialogNotEnoughCrystals.controlHandler = su;

        dialogBlueprintLocked = new OkScreen(
            SHIP6_LOCKED_DIALOG_TITLE,
            SHIP6_LOCKED_DIALOG_BODY,
            FrontEnd.gfxMenuOk);
        dialogBlueprintLocked.controlHandler = su;
    }

    /** Hook inside ScreenUpgrades.open() right after vanilla weekend-sale block. */
    public static void onUpgradesOpen(ScreenUpgrades su) {
        RebornGfx.preload(ASSET_SHIP6_HANGAR, ASSET_SHIP6_HULL, ASSET_SHIP6_SHEET,
            ASSET_SHIP6_CLAW_OPEN, ASSET_SHIP6_CLAW_CLOSED, ASSET_SHIP6_HALO_RING, ASSET_SHIP6_THRUSTER_FLARE);

        // Enforce exact REBORN v5 ship & powerup costs (eliminates vanilla overwrite & weekend bypass, applies Trade-In!)
        applyLiveShipCosts();
        ScreenUpgrades.cPowerupCosts = buildPowerupCosts();
        ScreenUpgrades.cAmmoCost = getAmmoCostForShip(getCurrentShip());

        // Sync active ship's isolated ammo & live v5 PWR/HP/Fleet Mastery strings cleanly
        syncScreenAmmoToActiveShip();
        refreshHangarDynamicStrings();

        // Hide dead $0.99 Buy Crystals IAP button
        if (su != null && su.ctrlBuy != null) {
            su.ctrlBuy.hidden = true;
            su.ctrlBuy.greyed = true;
        }
    }

    /** Hook at start of ScreenUpgrades.layout() before Ship descriptions & tabs are built. */
    public static void onUpgradesLayoutStart(ScreenUpgrades su) {
        int curShip = getCurrentShip();
        applyLiveShipCosts();
        ScreenUpgrades.cAmmoCost = getAmmoCostForShip(curShip);
        syncScreenAmmoToActiveShip();
        refreshHangarDynamicStrings();

        // Keep dead Buy Crystals IAP hidden
        if (su != null && su.ctrlBuy != null) {
            su.ctrlBuy.hidden = true;
            su.ctrlBuy.greyed = true;
        }
    }

    /**
     * Hook replacing vanilla eSectionWeapons row layout in ScreenUpgrades.layout().
     * Removes dead "$0.99 Purchase" text and shows real crystal Tactical Module unlock
     * or tiered "+1 CHARGE" ammo cost per BALANCE_SPEC.md!
     */
    public static void layoutWeaponRow(ScreenUpgrades su, int sectionIdx, int itemIdx) {
        if (su == null || su.textItemDesc == null || su.textNumCrystals == null || su.ctrlUpgrade == null) {
            return;
        }
        int curShip = getCurrentShip();
        boolean shipOwned = ScreenUpgrades.shipUnlocked != null
            && curShip < ScreenUpgrades.shipUnlocked.length
            && ScreenUpgrades.shipUnlocked[curShip];
        boolean modUnlocked = isWeaponUnlocked(curShip);
        int maxAmmo = getMaxAmmoForShip(curShip);
        int curAmmo = getAmmoCount();
        if (curAmmo > maxAmmo) {
            curAmmo = maxAmmo;
        }

        su.textItemDesc[sectionIdx][itemIdx].clearText();
        su.textNumCrystals[sectionIdx][itemIdx].clearText();

        if (!modUnlocked) {
            String modName = (ScreenUpgrades.strWeaponNames != null && curShip < ScreenUpgrades.strWeaponNames.length)
                ? ScreenUpgrades.strWeaponNames[curShip] : "TACTICAL MODULE";
            String shortDesc = curShip < MODULE_SHORT_DESCS.length ? MODULE_SHORT_DESCS[curShip] : "TACTICAL MODULE";
            su.textItemDesc[sectionIdx][itemIdx].formatText(FrontEnd.font, modName + " (+10 PWR)", 57344);
            su.textItemDesc[sectionIdx][itemIdx].formatText(FrontEnd.fontSmall, "\n" + shortDesc, 65536);
            su.textItemDesc[sectionIdx][itemIdx].layout();

            int cost = (ScreenUpgrades.cWeaponCosts != null && curShip < ScreenUpgrades.cWeaponCosts.length)
                ? ScreenUpgrades.cWeaponCosts[curShip] : 900;
            int col = FrontEnd.totalCrystals >= cost ? -1 : 0xFFFF0000;
            su.textNumCrystals[sectionIdx][itemIdx].formatText(FrontEnd.font, "" + cost + "\n", 49152, col);
            su.textNumCrystals[sectionIdx][itemIdx].formatText(FrontEnd.font, "CRYSTALS", 32768, col);
            su.textNumCrystals[sectionIdx][itemIdx].layout();

            su.ctrlUpgrade[sectionIdx][itemIdx].greyed = !shipOwned;
        } else {
            int pack = getAmmoRefillCount(curShip, curAmmo);
            int ammoCost = getAmmoRefillCost(curShip, curAmmo);
            su.textItemDesc[sectionIdx][itemIdx].formatText(FrontEnd.font, "" + curAmmo + " / " + maxAmmo + " RDS", 57344);
            su.textItemDesc[sectionIdx][itemIdx].formatText(FrontEnd.fontSmall,
                pack > 0 ? "\n+" + pack + " RDS - CLAW RECHARGES FREE"
                         : "\nFULL - CLAW RECHARGES FREE", 65536);
            su.textItemDesc[sectionIdx][itemIdx].layout();

            if (curAmmo >= maxAmmo) {
                su.textNumCrystals[sectionIdx][itemIdx].formatText(FrontEnd.font, "MAX");
            } else {
                int col = FrontEnd.totalCrystals >= ammoCost ? -1 : 0xFFFF0000;
                su.textNumCrystals[sectionIdx][itemIdx].formatText(FrontEnd.font, "" + ammoCost + "\n", 49152, col);
                su.textNumCrystals[sectionIdx][itemIdx].formatText(FrontEnd.font, "CRYSTALS", 32768, col);
            }
            su.textNumCrystals[sectionIdx][itemIdx].layout();

            su.ctrlUpgrade[sectionIdx][itemIdx].greyed = !shipOwned;
        }
    }

    /**
     * Hook at end of ScreenUpgrades.layout() and ScreenUpgrades.setShipActive():
     * Applies Ship #6 Blueprint Lock tab/cost copy and hides vanilla Ship 5 preview image
     * when Ship #6 is selected so RebornGfx draws the real HD SOLARIS-0 sprite cleanly.
     */
    public static void styleShip6HangarLayout(ScreenUpgrades su) {
        if (su == null) {
            return;
        }
        // v5: Keep live Trade-In costs, mirror, Fleet Mastery PWR, Hull HP (+22/Shield pip), and milestone badges fresh!
        applyLiveShipCosts();
        refreshHangarDynamicStrings();
        int curShip = getCurrentShip();
        if (su.textItemDesc != null && su.textItemDesc.length > 0 && su.textItemDesc[0] != null) {
            if (su.textItemDesc[0].length > 0 && su.textItemDesc[0][0] != null
                    && ScreenUpgrades.strShipNames != null && curShip < ScreenUpgrades.strShipNames.length
                    && ScreenUpgrades.strShipDescritions != null && curShip < ScreenUpgrades.strShipDescritions.length) {
                su.textItemDesc[0][0].clearText();
                su.textItemDesc[0][0].formatText(FrontEnd.font, ScreenUpgrades.strShipNames[curShip] + "\n");
                su.textItemDesc[0][0].formatText(FrontEnd.fontSmall, ScreenUpgrades.strShipDescritions[curShip]);
                su.textItemDesc[0][0].layout();
            }
            if (su.textItemDesc[0].length > 1 && su.textItemDesc[0][1] != null
                    && ScreenUpgrades.cMaxEnergy != null && curShip < ScreenUpgrades.cMaxEnergy.length
                    && ScreenUpgrades.strItemDescs != null && ScreenUpgrades.strItemDescs.length > 0
                    && ScreenUpgrades.strItemDescs[0] != null && ScreenUpgrades.strItemDescs[0].length > 1) {
                su.textItemDesc[0][1].clearText();
                int maxE = ScreenUpgrades.cMaxEnergy[curShip];
                int step = maxE > 360 ? 35 : (maxE > 260 ? 30 : 25);
                if (ScreenUpgrades.gfxEnergyCell != null) {
                    for (int c = 0; c < maxE; c += step) {
                        su.textItemDesc[0][1].addImage(ScreenUpgrades.gfxEnergyCell, 0);
                    }
                }
                su.textItemDesc[0][1].formatText(FrontEnd.fontSmall, "\n" + ScreenUpgrades.strItemDescs[0][1], 65536);
                su.textItemDesc[0][1].layout();
            }
        }

        boolean owned = ScreenUpgrades.shipUnlocked != null
            && ScreenUpgrades.shipUnlocked.length > SHIP_SOLARIS
            && ScreenUpgrades.shipUnlocked[SHIP_SOLARIS];
        boolean bpUnlocked = isShip6BlueprintUnlockedSafe();

        // Tab 5 overlay: clear when locked (single sleek bottom CH.6 LOCK pill drawn by paintShip6HangarTab),
        // then live Trade-In effective cost once Ch.6 Blueprint is unlocked
        if (su.ctrlShips != null && su.ctrlShips.length > SHIP_SOLARIS
                && su.ctrlShips[SHIP_SOLARIS] != null && su.ctrlShips[SHIP_SOLARIS].controlImage != null) {
            if (!owned) {
                if (!bpUnlocked) {
                    su.ctrlShips[SHIP_SOLARIS].controlImage.overlay = null;
                } else {
                    int cost = getEffectiveShipCost(SHIP_SOLARIS);
                    int col = FrontEnd.totalCrystals >= cost ? -1 : 0xFFFF0000;
                    su.ctrlShips[SHIP_SOLARIS].controlImage.overlay =
                        new TextImage(FrontEnd.font, "" + cost, 29491, col);
                }
            } else {
                su.ctrlShips[SHIP_SOLARIS].controlImage.overlay = null;
            }
        }

        // Hide vanilla Ship 5 large preview sprite when SOLARIS-0 is selected (drawn by paintShip6HangarPreview)
        if (su.iconShip != null) {
            if (ScreenUpgrades.ship == SHIP_SOLARIS && RebornGfx.hasAsset(ASSET_SHIP6_HANGAR)) {
                su.iconShip.image = -1;
            } else if (su.iconShip.image == -1) {
                su.iconShip.image = 1;
            }
        }

        // Display Trade-In Discount callout & sequential lock state on locked ships (Ships 1..5)
        boolean curOwned = ScreenUpgrades.shipUnlocked != null
            && curShip < ScreenUpgrades.shipUnlocked.length
            && ScreenUpgrades.shipUnlocked[curShip];
        boolean seqReady = canBuyShipSequential(curShip);
        if (!curOwned && su.textNumCrystals != null && su.textNumCrystals.length > 0
                && su.textNumCrystals[0] != null && su.textNumCrystals[0].length > 1
                && su.textNumCrystals[0][1] != null) {
            if (curShip == SHIP_SOLARIS && !bpUnlocked) {
                su.textNumCrystals[0][1].clearText();
                su.textNumCrystals[0][1].formatText(FrontEnd.font, "LOCKED\nCH.6", 57344, 0xFFFF4444);
                su.textNumCrystals[0][1].layout();
            } else if (!seqReady) {
                String prevName = (ScreenUpgrades.strShipNames != null && curShip > 0
                        && (curShip - 1) < ScreenUpgrades.strShipNames.length)
                    ? ScreenUpgrades.strShipNames[curShip - 1] : "PREV SHIP";
                su.textNumCrystals[0][1].clearText();
                su.textNumCrystals[0][1].formatText(FrontEnd.font, "LOCKED\n", 57344, 0xFFFF4444);
                su.textNumCrystals[0][1].formatText(FrontEnd.fontSmall, "BUY " + prevName, 57344, 0xFFFF8866);
                su.textNumCrystals[0][1].layout();
            } else {
                int bpFrags = getBlueprintFragmentsSafe(curShip);
                int bpPct = getBlueprintDiscountPctSafe(curShip);
                int tiPct = getTradeInDiscountPct(curShip);
                int combDisc = getCombinedShipDiscountPct(curShip);
                int effCost = getEffectiveShipCost(curShip);
                int col = FrontEnd.totalCrystals >= effCost ? -1 : 0xFFFF0000;
                su.textNumCrystals[0][1].clearText();
                if (bpPct > 0 && tiPct > 0) {
                    su.textNumCrystals[0][1].formatText(FrontEnd.font, "COST:\n" + effCost + "\n", 57344, col);
                    su.textNumCrystals[0][1].formatText(FrontEnd.fontSmall, "-" + combDisc + "% BP+TRADE", 57344, 0xFFFFD25A);
                } else if (bpPct > 0) {
                    su.textNumCrystals[0][1].formatText(FrontEnd.font, "COST:\n" + effCost + "\n", 57344, col);
                    su.textNumCrystals[0][1].formatText(FrontEnd.fontSmall, "BP " + bpFrags + "/3 -" + bpPct + "%", 57344, 0xFFFFD25A);
                } else if (tiPct > 0) {
                    su.textNumCrystals[0][1].formatText(FrontEnd.font, "COST:\n" + effCost + "\n", 57344, col);
                    String tag = "-" + tiPct + "% TRADE-IN";
                    if (bpFrags > 0) {
                        tag = "-" + tiPct + "% + BP " + bpFrags + "/3";
                    }
                    su.textNumCrystals[0][1].formatText(FrontEnd.fontSmall, tag, 57344, 0xFF55FFA8);
                } else if (bpFrags > 0) {
                    su.textNumCrystals[0][1].formatText(FrontEnd.font, "COST:\n" + effCost + "\n", 57344, col);
                    su.textNumCrystals[0][1].formatText(FrontEnd.fontSmall, "BP " + bpFrags + "/3", 57344, 0xFFFFD25A);
                } else {
                    su.textNumCrystals[0][1].formatText(FrontEnd.font, "COST:\n" + effCost, 65536, col);
                }
                su.textNumCrystals[0][1].layout();
            }
        }

        // Update Buy button animation state for blueprint-locked or out-of-order ships
        if (su.buyShipIcon != null) {
            if (curOwned) {
                su.buyShipIcon.DoBounce(false);
                su.buyShipIcon.colour = 0x00000000;
            } else if ((curShip == SHIP_SOLARIS && !bpUnlocked) || !seqReady) {
                su.buyShipIcon.DoBounce(false);
                su.buyShipIcon.colour = 0x99777788;
            } else {
                su.buyShipIcon.DoBounce(true);
                su.buyShipIcon.colour = -1;
            }
        }
    }

    /**
     * Hook inside ScreenUpgrades.paint(fgolGraphics) right after cellItems.paint(g)
     * (while BaseScreen.visibleRect clip is active and cellItems.clipRect is translated):
     * Renders the real HD SOLARIS-0 hangar hero sprite (ship6_hangar_icon.webp) with
     * gentle hover motion and molten-gold/turquoise energy accents.
     */
    public static void paintShip6HangarPreview(ScreenUpgrades su, fgolGraphics g) {
        if (su == null || g == null || ScreenUpgrades.ship != SHIP_SOLARIS
                || su.iconShip == null || su.cellItems == null) {
            return;
        }
        int dt = GameApp.fp_deltatime;
        if (dt > 0 && dt < 16384) {
            fpSolarisAnimPhase = (fpSolarisAnimPhase + ((int) ((4194304L * dt) >> 16))) & ANGLE_MASK;
            fpSolarisHaloRot = (fpSolarisHaloRot + ((int) ((2621440L * dt) >> 16))) & ANGLE_MASK;
            solarisClockMs = (solarisClockMs + ((dt * 1000) >> 16)) & 0x3FFFFFFF;
        }
        ClipRect ic = su.iconShip.clipRect;
        if (ic == null || ic.w <= 0 || ic.h <= 0) {
            return;
        }

        int cx = su.cellItems.clipRect.x0 + ic.x0 + (ic.w >> 1);
        int cy = su.cellItems.clipRect.y0 + ic.y0 + (ic.h >> 1);

        // P0-GFX-01: Strict Row-2 scroll viewport bounds (0px bleed over Row 1 ship tabs!)
        int clipTopY = 0;
        int clipBotY = BaseScreen.displayHeight;
        if (su.cellClipRect != null && su.cellClipRect.length > 2
                && su.cellClipRect[2] != null && su.cellClipRect[2][0] != null) {
            ClipRect area = su.cellClipRect[2][0];
            clipTopY = area.y0;
            clipBotY = area.y0 + area.h;
        }
        if (clipBotY <= clipTopY) {
            return;
        }

        boolean owned = ScreenUpgrades.shipUnlocked != null
            && ScreenUpgrades.shipUnlocked.length > SHIP_SOLARIS
            && ScreenUpgrades.shipUnlocked[SHIP_SOLARIS];
        boolean bpUnlocked = isShip6BlueprintUnlockedSafe();

        // v9.1: Compensate for ~30% transparent margin in 512x512 ship6_hangar_icon.webp so SOLARIS-0
        // stands full flagship size (matching Talonator/XenoClaw) while strictly clipped to Row-2 viewport!
        int bobY = (FixedPoint.sinLut(fpSolarisAnimPhase) * 3) >> 16;
        int side = ic.w < ic.h ? ic.w : ic.h;
        if (side < 40) {
            side = 40;
        }
        int drawSide = (side * 165) / 100;
        int drawX = cx - (drawSide >> 1);
        int drawY = cy + bobY - (drawSide >> 1);
        if (drawY + drawSide <= clipTopY || drawY >= clipBotY) {
            return;
        }

        int tint;
        if (owned) {
            tint = -1;
        } else if (bpUnlocked) {
            tint = 0xEECCEEFF;
        } else {
            tint = 0xAA667788;
        }

        if (RebornGfx.hasAsset(ASSET_SHIP6_HANGAR)) {
            if (owned || bpUnlocked) {
                // v4 Animated rotating solar astrolabe halo ring behind SOLARIS-0 (strictly inside Row-2 viewport!)
                int haloCy = cy + bobY;
                int maxHaloH = (clipBotY - clipTopY) - 6;
                int haloSide = (drawSide * 80) / 100;
                if (maxHaloH > 24 && haloSide > maxHaloH) {
                    haloSide = maxHaloH;
                }
                int haloHalf = haloSide >> 1;
                if (RebornGfx.hasAsset(ASSET_SHIP6_HALO_RING)
                        && (haloCy - haloHalf) >= clipTopY && (haloCy + haloHalf) <= clipBotY) {
                    int breath = (sinLutSafe(fpSolarisAnimPhase) + 65536) >> 1; // 0..65536
                    int baseA = owned ? (116 + ((breath * 64) >> 16)) : (88 + ((breath * 48) >> 16));
                    int outerTint = (baseA << 24) | (owned ? 0x00FFFFFF : 0x00CCEEFF);
                    RebornGfx.drawSprite(g, ASSET_SHIP6_HALO_RING, cx, haloCy, haloSide, haloSide,
                        fpSolarisHaloRot, outerTint, RebornGfx.BLEND_ADDITIVE);
                    int innerSide = (haloSide * 72) / 100;
                    int innerRot = (-(fpSolarisHaloRot + (fpSolarisHaloRot >> 1))) & ANGLE_MASK;
                    int innerA = (baseA * 55) / 100;
                    RebornGfx.drawSprite(g, ASSET_SHIP6_HALO_RING, cx, haloCy, innerSide, innerSide,
                        innerRot, (innerA << 24) | 0x0032F5D0, RebornGfx.BLEND_ADDITIVE);
                }
            }
            RebornGfx.drawSpriteClippedY(g, ASSET_SHIP6_HANGAR, drawX, drawY, drawSide, drawSide,
                tint, RebornGfx.BLEND_NORMAL, clipTopY, clipBotY);
        }

        if (!owned && !bpUnlocked && FrontEnd.fontSmall != null) {
            BitmapFont font = FrontEnd.fontSmall;
            int savedScale = font.fpScale;
            int scale = 49152;
            font.fpScale = scale;
            int tw = font.getTextWidth(SHIP6_LOCKED_TAB);
            int th = font.getFontHeight();
            font.fpScale = savedScale;
            int bx = cx - (tw >> 1) - 5;
            int by = cy + (drawSide >> 2);
            if (by >= clipTopY && (by + th + 6) <= clipBotY) {
                RebornUiPanel.drawArcadePanel(g, bx, by, tw + 10, th + 6, 2, 0xFFFF4455, 225, false);
                uiClip.x0 = 0;
                uiClip.y0 = (short) clipTopY;
                uiClip.w = (short) BaseScreen.displayWidth;
                uiClip.h = (short) (clipBotY - clipTopY);
                RebornUiPanel.drawShadowedText(g, font, SHIP6_LOCKED_TAB, bx + 5, by + 4,
                    uiClip, scale, RebornUiPanel.HUD_TEXT_WHITE);
            }
        }

        RebornGfx.resetGraphicsState(g);
    }

    /**
     * Hook at end of ScreenUpgrades.paint(fgolGraphics) right after super.paint(g):
     * v3 Polish (V3_VFX_AND_SPRITE_POLISH.md 4.4B): borderless vanilla-matched Tab 5
     * (relying on #55FFA8 additive rim glow in Ship6TabImage), showing ONLY a sleek
     * bottom chamfered mini-lock pill prior to Chapter 6 Blueprint unlock.
     */
    public static void paintShip6HangarTab(ScreenUpgrades su, fgolGraphics g) {
        if (su == null || g == null || su.cellClipRect == null || su.cellClipRect.length <= 1
                || su.cellClipRect[1] == null || su.cellClipRect[1].length <= SHIP_SOLARIS) {
            return;
        }
        ClipRect cell = su.cellClipRect[1][SHIP_SOLARIS];
        if (cell == null || cell.w <= 4 || cell.h <= 4) {
            return;
        }
        int dt = GameApp.fp_deltatime;
        if (ScreenUpgrades.ship != SHIP_SOLARIS && dt > 0 && dt < 16384) {
            fpSolarisAnimPhase = (fpSolarisAnimPhase + ((int) ((3145728L * dt) >> 16))) & ANGLE_MASK;
        }

        boolean bpUnlocked = isShip6BlueprintUnlockedSafe();
        boolean owned = ScreenUpgrades.shipUnlocked != null
            && ScreenUpgrades.shipUnlocked.length > SHIP_SOLARIS
            && ScreenUpgrades.shipUnlocked[SHIP_SOLARIS];

        if (!owned && !bpUnlocked && FrontEnd.fontSmall != null) {
            BitmapFont font = FrontEnd.fontSmall;
            int savedScale = font.fpScale;
            int tagScale = 39322; // ~0.60x sleek bottom mini-pill
            font.fpScale = tagScale;
            int tw = font.getTextWidth(SHIP6_LOCKED_TAB);
            int th = font.getFontHeight();
            font.fpScale = savedScale;

            int pw = tw + 8;
            int ph = th + 6;
            int px = cell.x0 + ((cell.w - pw) >> 1);
            int py = cell.y0 + cell.h - ph - 2;
            RebornUiPanel.drawArcadePanel(g, px, py, pw, ph, 2, 0xFFFF4455, 215, false);
            uiClip.x0 = 0;
            uiClip.y0 = 0;
            uiClip.w = (short) BaseScreen.displayWidth;
            uiClip.h = (short) BaseScreen.displayHeight;
            RebornUiPanel.drawShadowedText(g, font, SHIP6_LOCKED_TAB, px + 4, py + 4,
                uiClip, tagScale, RebornUiPanel.HUD_TEXT_WHITE);
            RebornGfx.resetGraphicsState(g);
        }
    }

    /**
     * Hook at start of ScreenUpgrades.controlExecuted(...) right after sfxPlay:
     * Handles dismissing dialogBlueprintLocked, blocks dead ctrlBuy / screenIAP,
     * and blocks Ship #6 purchase when Blueprint is still locked!
     * Returns true if control was fully handled (caller should return immediately).
     */
    public static boolean interceptUpgradesControl(ScreenUpgrades su, GuiControl control) {
        if (su == null || control == null) {
            return false;
        }
        // Dismiss our Blueprint Locked or Sequential Locked OkScreen
        if (dialogBlueprintLocked != null && control == dialogBlueprintLocked.ctrlOK) {
            FrontEnd.instance.popDialog();
            return true;
        }
        if (dialogPrevShipLocked != null && control == dialogPrevShipLocked.ctrlOK) {
            FrontEnd.instance.popDialog();
            return true;
        }
        // Block dead $0.99 Buy Crystals button
        if (control == su.ctrlBuy) {
            return true;
        }
        // Block dead IAP push on NotEnoughCrystals Yes button -> just close dialog
        if (su.dialogNotEnoughCrystals != null && control == su.dialogNotEnoughCrystals.ctrlYes) {
            FrontEnd.instance.popDialog();
            return true;
        }
        // Blueprint & Sequential Purchase Gate on Buy Ship button (ctrlUpgrade[0][1])
        if (su.ctrlUpgrade != null && su.ctrlUpgrade.length > 0
                && su.ctrlUpgrade[0] != null && su.ctrlUpgrade[0].length > 1
                && control == su.ctrlUpgrade[0][1]) {
            int curShip = getCurrentShip();
            boolean curOwned = ScreenUpgrades.shipUnlocked != null
                && curShip < ScreenUpgrades.shipUnlocked.length
                && ScreenUpgrades.shipUnlocked[curShip];
            if (!curOwned) {
                if (curShip == SHIP_SOLARIS && !isShip6BlueprintUnlockedSafe()) {
                    if (dialogBlueprintLocked != null) {
                        FrontEnd.instance.pushDialog(dialogBlueprintLocked);
                    }
                    return true;
                }
                if (!canBuyShipSequential(curShip)) {
                    String prevName = (ScreenUpgrades.strShipNames != null && curShip > 0
                            && (curShip - 1) < ScreenUpgrades.strShipNames.length)
                        ? ScreenUpgrades.strShipNames[curShip - 1] : "PREVIOUS SHIP";
                    if (dialogPrevShipLocked == null || dialogPrevShipLockedFor != curShip) {
                        dialogPrevShipLockedFor = curShip;
                        dialogPrevShipLocked = new OkScreen(
                            "SHIP LOCKED",
                            "BUY " + prevName + " FIRST!",
                            FrontEnd.gfxMenuOk);
                        dialogPrevShipLocked.controlHandler = su;
                    }
                    FrontEnd.instance.pushDialog(dialogPrevShipLocked);
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Hook replacing vanilla eSectionWeapons click handler in ScreenUpgrades.controlExecuted().
     * Unlocks per-ship Tactical Module for real crystals (granting STARTER_AMMO_ON_UNLOCK = 1)
     * or buys +1 tactical charge at tiered AMMO_COSTS[ship] (AMMO_PER_PACK = 1).
     */
    public static void handleWeaponOrAmmoPurchase(ScreenUpgrades su) {
        if (su == null) {
            return;
        }
        int curShip = getCurrentShip();
        if (ScreenUpgrades.shipUnlocked == null || curShip >= ScreenUpgrades.shipUnlocked.length
                || !ScreenUpgrades.shipUnlocked[curShip]) {
            return;
        }

        if (!isWeaponUnlocked(curShip)) {
            int cost = (ScreenUpgrades.cWeaponCosts != null && curShip < ScreenUpgrades.cWeaponCosts.length)
                ? ScreenUpgrades.cWeaponCosts[curShip] : BASE_WEAPON_COSTS[curShip];
            if (FrontEnd.totalCrystals >= cost) {
                FrontEnd.totalCrystals -= cost;
                ScreenUpgrades.weaponUnlocked[curShip] = true;
                // v5: Grant full starter pack on unlock (4/4/4/4/5/5 rounds, per-ship isolated!)
                int starterRounds = getStarterAmmoForShip(curShip);
                for (int i = 0; i < starterRounds; i++) {
                    incAmmo();
                }
                SoundBank.sfxPlay(41, false, 100, 0); // P2-AUD-01: clean non-looping ship_levelup chime
                GameApp.saveOptions();
            } else {
                FrontEnd.instance.pushDialog(su.dialogNotEnoughCrystals);
            }
        } else {
            int maxAmmo = getMaxAmmoForShip(curShip);
            if (getAmmoCount() < maxAmmo) {
                int ammoCost = getAmmoRefillCost(curShip, getAmmoCount());
                if (FrontEnd.totalCrystals >= ammoCost) {
                    FrontEnd.totalCrystals -= ammoCost;
                    int packSize = getAmmoRefillCount(curShip, getAmmoCount());
                    for (int i = 0; i < packSize; i++) {
                        if (!incAmmo()) {
                            break;
                        }
                    }
                    SoundBank.sfxPlay(41, false, 85, 0);
                    GameApp.saveOptions();
                } else {
                    FrontEnd.instance.pushDialog(su.dialogNotEnoughCrystals);
                }
            } else {
                FrontEnd.instance.pushDialog(su.dialogMaxedOut);
            }
        }
    }

    /**
     * Hook at end of ScreenUpgrades.resetData(): resets in-memory per-ship ammo ONLY.
     * BUG-01 FIX: NEVER calls CampaignManager.resetCampaignData() here because FrontEnd.defaultOptions()
     * invokes ScreenUpgrades.resetData() on EVERY cold boot before reading options.bin!
     */
    public static void onResetData() {
        for (int i = 0; i < shipAmmoByShip.length; i++) {
            shipAmmoByShip[i] = 0;
        }
        resetUpgradesMirror();
        resetSolarisVisualState();
    }

    /**
     * Explicit user save-wipe hook (called ONLY from CampaignBridge.onExplicitUserResetAll()
     * when the player confirms Options -> Reset All).
     */
    public static void onExplicitUserResetAll() {
        for (int i = 0; i < shipAmmoByShip.length; i++) {
            shipAmmoByShip[i] = 0;
        }
        resetUpgradesMirror();
        resetSolarisVisualState();
        syncScreenAmmoToActiveShip();
    }

    /** Resets zero-alloc SOLARIS-0 3D turnaround smoothing & animation state on new run / loadState. */
    public static void resetSolarisVisualState() {
        solarisSmoothVx = 0;
        lastSolarisSheetFrame = 0;
        lastSolarisFlipX = false;
        fpSolarisAnimPhase = 0;
        fpSolarisHaloRot = 0;
        fpSolarisHaloSpeedFP = 2621440;
        prevSolarisClawClamped = false;
        fpClawSpringTimer = 0;
    }

    /**
     * Maps smoothed lateral velocity |smoothVx| relative to topSpd onto SOLARIS-0's
     * 6-step pre-rendered 3D yaw turnaround: F0 (0 deg) -> F1 (12 deg) -> F2 (25 deg)
     * -> F3 (38 deg) -> F4 (50 deg) -> F5 (62 deg).
     */
    public static int selectSolarisTurnaroundFrame(int smoothVx, int topSpd) {
        int absVx = smoothVx < 0 ? -smoothVx : smoothVx;
        int safeTop = topSpd > 65536 ? topSpd : 4587520;
        int pct = (int) ((((long) absVx) * 100L) / (long) safeTop);
        if (pct < 10) {
            return 0; // F0: 0 deg upright
        }
        if (pct < 25) {
            return 1; // F1: 12 deg bank
        }
        if (pct < 42) {
            return 2; // F2: 25 deg bank
        }
        if (pct < 59) {
            return 3; // F3: 38 deg bank
        }
        if (pct < 76) {
            return 4; // F4: 50 deg bank
        }
        return 5;     // F5: 62 deg full lateral bank
    }

    public static int getSolarisSmoothVx() {
        return solarisSmoothVx;
    }

    public static int getLastSolarisSheetFrame() {
        return lastSolarisSheetFrame;
    }

    public static boolean getLastSolarisFlipX() {
        return lastSolarisFlipX;
    }

    /** P0-02: Returns a defensive copy of the 6-ship isolated ammo array for CampaignManager persistence. */
    public static int[] getShipAmmoArrayCopy() {
        int[] copy = new int[NUM_SHIPS];
        for (int i = 0; i < NUM_SHIPS; i++) {
            int v = shipAmmoByShip[i];
            int max = getMaxAmmoForShip(i);
            if (v < 0) {
                v = 0;
            } else if (v > max) {
                v = max;
            }
            copy[i] = v;
        }
        return copy;
    }

    /** P0-02: Restores all 6 per-ship ammo slots from CampaignManager and syncs active ScreenUpgrades.shipAmmo. */
    public static void restoreShipAmmoArray(int[] arr) {
        if (arr == null) {
            return;
        }
        int n = arr.length < NUM_SHIPS ? arr.length : NUM_SHIPS;
        for (int i = 0; i < n; i++) {
            int v = arr[i];
            int max = getMaxAmmoForShip(i);
            if (v < 0) {
                v = 0;
            } else if (v > max) {
                v = max;
            }
            shipAmmoByShip[i] = v;
        }
        syncScreenAmmoToActiveShip();
    }

    /**
     * Synchronizes vanilla private ScreenUpgrades.shipAmmo to shipAmmoByShip[currentShip]
     * without ever destroying charges stored on any other ship.
     */
    public static void syncScreenAmmoToActiveShip() {
        int curShip = getCurrentShip();
        int max = getMaxAmmoForShip(curShip);
        int target = shipAmmoByShip[curShip];
        if (target < 0) {
            target = 0;
        } else if (target > max) {
            target = max;
        }
        shipAmmoByShip[curShip] = target;

        try {
            int guard = 0;
            while (ScreenUpgrades.getAmmoCount() > target && guard < 1024) {
                if (!ScreenUpgrades.useAmmo()) {
                    break;
                }
                guard++;
            }
            guard = 0;
            while (ScreenUpgrades.getAmmoCount() < target && guard < 64) {
                if (!ScreenUpgrades.incAmmo()) {
                    break;
                }
                guard++;
            }
        } catch (ArrayIndexOutOfBoundsException ignored) {
            // Safe in headless unpatched-classpath JVM tests where vanilla cMaxShipAmmo has length 5
        }
    }

    private static void saveCampaignSafe() {
        try {
            CampaignManager.save();
        } catch (Throwable t) {
            // Headless / early-boot safe
        }
    }

    // =========================================================================
    // 5. LOSSLESS 5/6-SHIP SAVE/LOAD + ONE-TIME v5 ECONOMY SANITIZATION
    // =========================================================================

    public static void loadDataSafe(DataInputStream inputStream, int[][] shipUpgrades, int[] shipPowerups) throws IOException {
        boolean[] unlocked = ScreenUpgrades.shipUnlocked;
        if (unlocked != null) {
            for (int i = 0; i < unlocked.length; i++) {
                unlocked[i] = (i == 0);
            }
        }
        if (shipUpgrades != null) {
            for (int i = 0; i < shipUpgrades.length; i++) {
                if (shipUpgrades[i] == null) {
                    continue;
                }
                for (int j = 0; j < shipUpgrades[i].length; j++) {
                    int defVal = (i < ScreenUpgrades.cMinUpgrades.length && j < ScreenUpgrades.cMinUpgrades[i].length)
                        ? ScreenUpgrades.cMinUpgrades[i][j] : 0;
                    shipUpgrades[i][j] = defVal;
                    if (i < NUM_SHIPS && j < 3) {
                        shipUpgradesMirror[i][j] = defVal;
                    }
                }
            }
        } else {
            resetUpgradesMirror();
        }
        if (shipPowerups != null) {
            for (int i = 0; i < shipPowerups.length; i++) {
                shipPowerups[i] = 0;
            }
        }

        int savedShip = inputStream.readInt();
        int ships = inputStream.readInt();
        if (ships < 5 || ships > 64) {
            throw new IOException("Corrupt ship count: " + ships);
        }
        for (int i = 0; i < ships; i++) {
            boolean flag = inputStream.readBoolean();
            if (unlocked != null && i < unlocked.length) {
                unlocked[i] = flag;
            }
        }
        if (unlocked != null && unlocked.length > 0) {
            unlocked[0] = true;
        }
        if (unlocked == null || savedShip < 0 || savedShip >= unlocked.length || !unlocked[savedShip]) {
            ScreenUpgrades.ship = 0;
        } else {
            ScreenUpgrades.ship = savedShip;
        }

        int shipsUpgradesCount = inputStream.readInt();
        if (shipsUpgradesCount < 5 || shipsUpgradesCount > 64) {
            throw new IOException("Corrupt upgrade ship count: " + shipsUpgradesCount);
        }
        for (int i = 0; i < shipsUpgradesCount; i++) {
            int upgradesCount = inputStream.readInt();
            if (upgradesCount < 1 || upgradesCount > 64) {
                throw new IOException("Corrupt upgrade stat count: " + upgradesCount);
            }
            for (int j = 0; j < upgradesCount; j++) {
                int val = inputStream.readInt();
                if (shipUpgrades != null && i < shipUpgrades.length && shipUpgrades[i] != null && j < shipUpgrades[i].length) {
                    int minV = (i < ScreenUpgrades.cMinUpgrades.length && j < ScreenUpgrades.cMinUpgrades[i].length)
                        ? ScreenUpgrades.cMinUpgrades[i][j] : 0;
                    int maxV = (i < ScreenUpgrades.cMaxUpgrades.length && j < ScreenUpgrades.cMaxUpgrades[i].length)
                        ? ScreenUpgrades.cMaxUpgrades[i][j] : val;
                    if (val < minV) {
                        val = minV;
                    } else if (val > maxV) {
                        val = maxV;
                    }
                    shipUpgrades[i][j] = val;
                    if (i < NUM_SHIPS && j < 3) {
                        shipUpgradesMirror[i][j] = val;
                    }
                }
            }
        }

        int powerupsCount = inputStream.readInt();
        if (powerupsCount < 1 || powerupsCount > 64) {
            throw new IOException("Corrupt powerup count: " + powerupsCount);
        }
        moreCrystalsMirror = 0;
        reactorCoreMirror = 0;
        for (int i = 0; i < powerupsCount; i++) {
            int val = inputStream.readInt();
            if (val < 0) {
                val = 0;
            } else if (ScreenUpgrades.cMaxPowerups != null && i < ScreenUpgrades.cMaxPowerups.length && val > ScreenUpgrades.cMaxPowerups[i]) {
                val = ScreenUpgrades.cMaxPowerups[i];
            } else if (i == POWERUP_REACTOR_CORE && val > MAX_REACTOR_CORE_LEVEL) {
                val = MAX_REACTOR_CORE_LEVEL;
            }
            if (shipPowerups != null && i < shipPowerups.length) {
                shipPowerups[i] = val;
            }
            if (i == POWERUP_REACTOR_CORE) {
                reactorCoreMirror = val;
            }
        }

        int startpointsCount = inputStream.readInt();
        if (startpointsCount < 5 || startpointsCount > 64) {
            throw new IOException("Corrupt startpoint count: " + startpointsCount);
        }
        for (int i = 0; i < startpointsCount; i++) {
            boolean locked = inputStream.readBoolean();
            if (MapScreen.startPointLocked != null && i < MapScreen.startPointLocked.length) {
                MapScreen.startPointLocked[i] = locked;
            }
        }
        int spId = inputStream.readInt();
        if (MapScreen.startPointLocked != null && (spId < 0 || spId >= MapScreen.startPointLocked.length)) {
            spId = 0;
        }
        MapScreen.startPointId = spId;
    }

    public static int loadWeaponDataSafe(DataInputStream inputStream) throws IOException {
        boolean[] wUnlocked = ScreenUpgrades.weaponUnlocked;
        if (wUnlocked != null) {
            for (int i = 0; i < wUnlocked.length; i++) {
                wUnlocked[i] = false;
            }
        }
        int numWeapons = inputStream.readInt();
        if (numWeapons < 5 || numWeapons > 64) {
            throw new IOException("Corrupt weapon count: " + numWeapons);
        }
        for (int i = 0; i < numWeapons; i++) {
            boolean flag = inputStream.readBoolean();
            if (wUnlocked != null && i < wUnlocked.length) {
                wUnlocked[i] = flag;
            }
        }
        int ammo = inputStream.readInt();
        if (ammo < 0) {
            ammo = 0;
        }
        int curShip = getCurrentShip();
        int maxAmmo = getMaxAmmoForShip(curShip);
        if (ammo > maxAmmo) {
            ammo = maxAmmo;
        }
        shipAmmoByShip[curShip] = ammo;
        return ammo;
    }

    /**
     * One-time v5 -> REBORN economy sanitization called by CampaignManager when
     * reborn_campaign.bin is first created (BALANCE_SPEC.md Section 1.6):
     * - Revokes v5's accidental free Ship #6 unlock (vanilla ships 0..4 untouched!)
     * - Preserves legacy global ammo on fallback ship while clamping to MAX_SHIP_AMMO & clearing Ship #6
     * - Soft-normalizes bloated >15,000 v5 crystal banks to 5,000
     * - Purges incompatible legacy v5 savegame.bin / runstate so Continue cannot load stale state (P2-07)
     * Returns true iff crystals were soft-normalized (so CampaignManager queues calibration comms).
     */
    public static boolean sanitizeV5EconomyOnFirstMigration() {
        boolean changed = false;
        boolean normalizedCrystals = false;

        if (ScreenUpgrades.shipUnlocked != null && ScreenUpgrades.shipUnlocked.length > SHIP_SOLARIS) {
            if (ScreenUpgrades.shipUnlocked[SHIP_SOLARIS]) {
                ScreenUpgrades.shipUnlocked[SHIP_SOLARIS] = false;
                changed = true;
            }
        }
        if (ScreenUpgrades.weaponUnlocked != null && ScreenUpgrades.weaponUnlocked.length > SHIP_SOLARIS) {
            if (ScreenUpgrades.weaponUnlocked[SHIP_SOLARIS]) {
                ScreenUpgrades.weaponUnlocked[SHIP_SOLARIS] = false;
                changed = true;
            }
        }
        if (ScreenUpgrades.ship == SHIP_SOLARIS) {
            int carriedLegacyAmmo = shipAmmoByShip[SHIP_SOLARIS];
            if (ScreenUpgrades.getAmmoCount() > carriedLegacyAmmo) {
                carriedLegacyAmmo = ScreenUpgrades.getAmmoCount();
            }
            int best = 0;
            if (ScreenUpgrades.shipUnlocked != null) {
                for (int i = SHIP_SOLARIS - 1; i >= 0; i--) {
                    if (i < ScreenUpgrades.shipUnlocked.length && ScreenUpgrades.shipUnlocked[i]) {
                        best = i;
                        break;
                    }
                }
            }
            ScreenUpgrades.ship = best;
            int bestMax = getMaxAmmoForShip(best);
            if (carriedLegacyAmmo > bestMax) {
                carriedLegacyAmmo = bestMax;
            }
            if (carriedLegacyAmmo > shipAmmoByShip[best]) {
                shipAmmoByShip[best] = carriedLegacyAmmo;
            }
            changed = true;
        }

        if (shipAmmoByShip[SHIP_SOLARIS] != 0) {
            shipAmmoByShip[SHIP_SOLARIS] = 0;
            changed = true;
        }
        for (int i = 0; i < NUM_SHIPS; i++) {
            int max = getMaxAmmoForShip(i);
            if (shipAmmoByShip[i] < 0) {
                shipAmmoByShip[i] = 0;
                changed = true;
            } else if (shipAmmoByShip[i] > max) {
                shipAmmoByShip[i] = max;
                changed = true;
            }
        }
        if (clampAmmoToShipMax()) {
            changed = true;
        }
        syncScreenAmmoToActiveShip();

        if (FrontEnd.totalCrystals > 15000) {
            FrontEnd.totalCrystals = 5000;
            normalizedCrystals = true;
            changed = true;
        }

        // P2-07 + v4 3-Slot Safety: Delete mid-run savegame/runstate strictly for the ACTIVE slot only!
        try {
            if (Host.instance != null) {
                Host.instance.deleteFile(PlatformBridge.getActiveSlotFileName("savegame.bin"));
                Host.instance.deleteFile(PlatformBridge.getActiveSlotFileName("reborn_runstate.bin"));
                Host.instance.deleteFile(PlatformBridge.getActiveSlotFileName("reborn_runstate.bin.tmp"));
            }
            GameApp.continueGameAvailable = false;
        } catch (Throwable t) {
            // Safe in headless test harness
        }

        if (changed) {
            try {
                GameApp.saveOptions();
            } catch (Throwable t) {
                // Ignore if filesystem unavailable during early boot
            }
        }
        return normalizedCrystals;
    }

    public static boolean clampAmmoToShipMax() {
        int curShip = getCurrentShip();
        int maxAmmo = getMaxAmmoForShip(curShip);
        boolean clamped = false;
        if (shipAmmoByShip[curShip] > maxAmmo) {
            shipAmmoByShip[curShip] = maxAmmo;
            clamped = true;
        }
        while (ScreenUpgrades.getAmmoCount() > maxAmmo) {
            if (!ScreenUpgrades.useAmmo()) {
                break;
            }
            clamped = true;
        }
        return clamped;
    }

    // =========================================================================
    // 6. SHIP #6 (SOLARIS-0) IN-FLIGHT CUSTOM HD SPRITE RENDERING (RebornGfx)
    // =========================================================================

    private static int sinLutSafe(int angle) {
        return FixedPoint.sinlut != null ? FixedPoint.sinLut(angle & ANGLE_MASK) : 0;
    }

    /**
     * Hook in ObjPlayer.paint() right before animSpriteClaw.paint(g, x, y).
     * v4: Articulated 2-state swap (ship6_claw_open <-> ship6_claw_closed) with spring-overshoot
     * clamp bounce (1.12x -> 0.97x -> 1.00x on grab) and crackling golden-cyan energy pincer arcs!
     */
    public static boolean paintCustomShipClaw(ObjPlayer player, fgolGraphics g) {
        if (player == null || g == null || getCurrentShip() != SHIP_SOLARIS) {
            return false;
        }
        boolean clamped = (player.clawState == 1 || player.clawState == 2);
        String clawAsset = ASSET_SHIP6_CLAW_OPEN;
        if (clamped && RebornGfx.hasAsset(ASSET_SHIP6_CLAW_CLOSED)) {
            clawAsset = ASSET_SHIP6_CLAW_CLOSED;
        } else if (!RebornGfx.hasAsset(ASSET_SHIP6_CLAW_OPEN)) {
            return false;
        }

        // Trigger damped spring-overshoot clamp bounce on open -> closed transition!
        int dt = GameApp.fp_deltatime;
        if (dt <= 0 || dt >= 16384) {
            dt = 1092;
        }
        if (clamped && !prevSolarisClawClamped) {
            fpClawSpringTimer = CLAW_SPRING_DUR_FP;
        }
        prevSolarisClawClamped = clamped;
        if (fpClawSpringTimer > 0) {
            fpClawSpringTimer = fpClawSpringTimer > dt ? fpClawSpringTimer - dt : 0;
        }

        TiledLevel.worldToScreenPos(tmpScr, player.fpPosClaw);
        int sx = tmpScr[0];
        int sy = tmpScr[1];
        int clawScale = (int) ((((long) player.fpScaleClaw) * (long) TiledLevel.fpCameraZoomScale) >> 16);
        int refSize = 36;
        if (player.animSpriteClaw != null && player.animSpriteClaw.gfx != null) {
            int rw = player.animSpriteClaw.gfx.getRectWidth(0);
            int rh = player.animSpriteClaw.gfx.getRectHeight(0);
            int m = rw > rh ? rw : rh;
            if (m > 12) {
                refSize = m;
            }
        }

        // Damped spring-overshoot scale curve: 1.00x -> 1.12x peak -> 0.97x settle -> 1.00x!
        int stateScaleFP = 65536;
        if (fpClawSpringTimer > 0) {
            int elapsedFP = FP_ONE - (int) ((((long) fpClawSpringTimer) << 16) / (long) CLAW_SPRING_DUR_FP);
            if (elapsedFP < 20316) {
                // 0.00 -> 0.31: punch out to 1.12x (73400 FP)
                stateScaleFP = 65536 + ((elapsedFP * 7864) / 20316);
            } else if (elapsedFP < 45875) {
                // 0.31 -> 0.70: snap inward from 1.12x -> 0.97x (63570 FP)
                int seg = elapsedFP - 20316;
                stateScaleFP = 73400 - ((seg * 9830) / 25559);
            } else {
                // 0.70 -> 1.00: settle crisply from 0.97x -> 1.00x (65536 FP)
                int seg = elapsedFP - 45875;
                stateScaleFP = 63570 + ((seg * 1966) / 19661);
            }
        } else if (player.clawState == 1) {
            stateScaleFP = 70124; // ~1.07x crisp closing lead-in
        }

        int drawSize = (int) (((((long) refSize) * (long) clawScale) >> 16) * (long) stateScaleFP >> 16);
        if (drawSize < 16) {
            drawSize = 16;
        }
        int alpha = player.fpFadeAlpha >= 65536 ? 255 : ((player.fpFadeAlpha * 255) >> 16);
        if (alpha < 0) {
            alpha = 0;
        } else if (alpha > 255) {
            alpha = 255;
        }
        int clawTint = (alpha << 24) | 0x00FFFFFF;
        int clawRot = player.fpRotClaw & ANGLE_MASK;
        RebornGfx.drawSprite(g, clawAsset, sx, sy, drawSize, drawSize,
            clawRot, clawTint, RebornGfx.BLEND_NORMAL);

        // Brief golden-cyan additive snap flash on the claw during peak spring-clamp (<= 0.13s)
        if (fpClawSpringTimer > (CLAW_SPRING_DUR_FP >> 1) && alpha > 24) {
            int flashA = (int) (((long) (fpClawSpringTimer - (CLAW_SPRING_DUR_FP >> 1)) * 180L) / (long) (CLAW_SPRING_DUR_FP >> 1));
            flashA = (flashA * alpha) >> 8;
            if (flashA > 0) {
                RebornGfx.drawSprite(g, clawAsset, sx, sy, (drawSize * 106) / 100, (drawSize * 106) / 100,
                    clawRot, (flashA << 24) | 0x0032F5D0, RebornGfx.BLEND_ADDITIVE);
            }
        }

        RebornGfx.resetGraphicsState(g);
        return true;
    }

    /**
     * Hook in ObjPlayer.paint() right before animSprite.paint(g, x, y).
     * v7: True pre-rendered 3D multi-frame SOLARIS-0 turnaround (ship6_solaris_sheet 2x4,
     * F0..F5 silky 0..62 deg 3D yaw banking with flipX + F6 electric cyan-white Overdrive!)
     * paired with rotating ship6_halo_ring, dynamic twin thruster flares, and hit-ripple sparks.
     */
    public static boolean paintCustomShipHull(ObjPlayer player, fgolGraphics g) {
        if (player == null || g == null || getCurrentShip() != SHIP_SOLARIS) {
            return false;
        }
        boolean hasSheet = RebornGfx.hasAsset(ASSET_SHIP6_SHEET);
        if (!hasSheet && !RebornGfx.hasAsset(ASSET_SHIP6_HULL)) {
            return false;
        }
        TiledLevel.worldToScreenPos(tmpScr, player.fpPos);
        int sx = tmpScr[0];
        int sy = tmpScr[1];
        int baseScale = (int) ((((long) player.fpScale) * (long) TiledLevel.fpCameraZoomScale) >> 16);
        int dt = GameApp.fp_deltatime;
        if (dt <= 0 || dt >= 16384) {
            dt = 1092;
        }
        fpSolarisAnimPhase = (fpSolarisAnimPhase + ((int) ((5242880L * dt) >> 16))) & ANGLE_MASK;
        solarisClockMs = (solarisClockMs + ((dt * 1000) >> 16)) & 0x3FFFFFFF;

        // Compute normalized velocity (0..65536) and dt-normalized low-pass solarisSmoothVx for silky 3D yaw!
        int speedNorm = 0;
        int vx = 0;
        int topSpd = player.fpMovementSpeedFast > 65536 ? player.fpMovementSpeedFast : 4587520;
        if (player.fpVel != null) {
            vx = player.fpVel[0];
            int vy = player.fpVel[1];
            int ax = vx < 0 ? -vx : vx;
            int ay = vy < 0 ? -vy : vy;
            int approxSpd = ax > ay ? (ax + (ay >> 1)) : (ay + (ax >> 1));
            speedNorm = (int) ((((long) approxSpd) << 16) / (long) topSpd);
            if (speedNorm > FP_ONE) {
                speedNorm = FP_ONE;
            }
        }

        // Framerate-independent low-pass filter (~95ms tau across 60Hz & 120Hz displays, 0 allocs!)
        int alphaFP = (int) ((((long) dt) * 688128L) >> 16);
        if (alphaFP < 2048) {
            alphaFP = 2048;
        } else if (alphaFP > 32768) {
            alphaFP = 32768;
        }
        solarisSmoothVx += (int) ((((long) (vx - solarisSmoothVx)) * (long) alphaFP) >> 16);
        if (vx > -32768 && vx < 32768 && solarisSmoothVx > -16384 && solarisSmoothVx < 16384) {
            solarisSmoothVx = 0;
        }

        boolean beamActive = RebornShipSystems.isSingularityBeamActive();
        boolean beamCharging = RebornShipSystems.isSingularityBeamCharging();
        boolean aegisReady = RebornShipSystems.isSolarAegisReady();
        boolean boostActive = RebornShipSystems.isAnyTacticalBoostActive();
        boolean overdriveActive = beamActive || boostActive || player.ultimatePower || player.fpPowerUpTime > 0;

        int turnFrame = selectSolarisTurnaroundFrame(solarisSmoothVx, topSpd);
        boolean flipX = (solarisSmoothVx < 0);
        boolean useOverdriveBase = overdriveActive && (turnFrame == 0);
        int activeFrame = useOverdriveBase ? SOLARIS_FRAME_OVERDRIVE : turnFrame;
        boolean activeFlipX = useOverdriveBase ? false : flipX;
        lastSolarisSheetFrame = activeFrame;
        lastSolarisFlipX = activeFlipX;

        // Smoothly accelerate halo ring spin during thrust, Solar Aegis, or Singularity Beam!
        int targetHaloSpd = 2621440 + (speedNorm * 45);
        if (aegisReady || overdriveActive || player.fpGlowFactor > 0) {
            targetHaloSpd += 3145728;
        }
        if (beamActive) {
            targetHaloSpd += beamCharging ? 11534336 : 8388608;
        }
        fpSolarisHaloSpeedFP = ((fpSolarisHaloSpeedFP * 7) + targetHaloSpd) >> 3;
        fpSolarisHaloRot = (fpSolarisHaloRot + ((int) ((((long) fpSolarisHaloSpeedFP) * (long) dt) >> 16))) & ANGLE_MASK;

        int refW = 84;
        if (player.animSprite != null && player.animSprite.gfx != null) {
            int rw = player.animSprite.gfx.getRectWidth(0);
            if (rw > 20) {
                refW = rw;
            }
        }
        // 1.18x width to showcase floating molten-gold split halo ring cleanly in exact 2:1 POT ratio
        int drawW = (int) (((((long) refW) * (long) baseScale) >> 16) * 77332L >> 16);
        if (drawW < 32) {
            drawW = 32;
        }
        int drawH = drawW >> 1;
        if (drawH < 16) {
            drawH = 16;
        }

        // P2-GFX-02: Exact ObjPlayer.fpRot parity (zero bankLean socket desync vs chain/collision!)
        int drawRot = player.fpRot & ANGLE_MASK;

        int alpha = player.fpFadeAlpha >= 65536 ? 255 : ((player.fpFadeAlpha * 255) >> 16);
        if (alpha < 0) {
            alpha = 0;
        } else if (alpha > 255) {
            alpha = 255;
        }
        int hullTint = (alpha << 24) | 0x00FFFFFF;

        // 0) Continuously rotating ship6_halo_ring behind SOLARIS-0 (square draw -> wobble-free 360-deg spin!)
        if (alpha > 24 && RebornGfx.hasAsset(ASSET_SHIP6_HALO_RING)) {
            int breath = (sinLutSafe(fpSolarisAnimPhase) + 65536) >> 1;
            int ringSide = (drawW * (beamActive ? 84 : 76)) / 100;
            int baseRingA = 108 + ((speedNorm * 52) >> 16) + ((breath * 36) >> 16);
            if (aegisReady) {
                baseRingA += 32;
            }
            if (beamActive) {
                baseRingA = 235;
            }
            if (baseRingA > 245) {
                baseRingA = 245;
            }
            int effA = (baseRingA * alpha) >> 8;
            int ringRgb = beamCharging ? 0x0032F5D0 : (beamActive ? 0x00FFEE99 : 0x00FFFFFF);
            RebornGfx.drawSprite(g, ASSET_SHIP6_HALO_RING, sx, sy, ringSide, ringSide,
                fpSolarisHaloRot, (effA << 24) | ringRgb, RebornGfx.BLEND_ADDITIVE);

            // Counter-rotating inner astrolabe ring during Solar Aegis, Singularity Beam, or Shield PowerUp!
            if (beamActive || aegisReady || player.fpPowerUpTime > 0) {
                int innerSide = (ringSide * 72) / 100;
                int innerRot = (-(fpSolarisHaloRot << 1)) & ANGLE_MASK;
                int innerA = ((beamActive ? 190 : 105) * alpha) >> 8;
                int innerRgb = beamActive ? 0x0032F5D0 : 0x00FFD25A;
                RebornGfx.drawSprite(g, ASSET_SHIP6_HALO_RING, sx, sy, innerSide, innerSide,
                    innerRot, (innerA << 24) | innerRgb, RebornGfx.BLEND_ADDITIVE);
            }
        }

        // 1) Dynamic animated twin ship6_thruster_flare plumes banked cleanly with player.fpRot!
        if (alpha > 24) {
            int cosR = sinLutSafe(drawRot + ANGLE_QUARTER);
            int sinR = sinLutSafe(drawRot);
            int downX = -sinR;
            int downY = cosR;
            int podOffX = (drawW * 18) / 100;
            int podOffY = (drawH * 30) / 100;

            int velLag = -(vx >> 3); // subtle counter-tilt up to ~6 deg during fast lateral burn
            if (velLag > 280000) {
                velLag = 280000;
            } else if (velLag < -280000) {
                velLag = -280000;
            }
            int flareRot = (drawRot + velLag) & ANGLE_MASK;

            if (RebornGfx.hasAsset(ASSET_SHIP6_THRUSTER_FLARE)) {
                int fDownX = -sinLutSafe(flareRot);
                int fDownY = sinLutSafe(flareRot + ANGLE_QUARTER);
                for (int side = -1; side <= 1; side += 2) {
                    int flickAngle = (fpSolarisAnimPhase * 3 + (side > 0 ? 5242880 : 0)) & ANGLE_MASK;
                    int flickPct = ((sinLutSafe(flickAngle) + 65536) * 14) >> 17; // 0..14%
                    int flareSize = (drawH * (54 + ((speedNorm * 44) >> 16) + flickPct)) / 100;
                    if (flareSize < 14) {
                        flareSize = 14;
                    }
                    int podX = sx + ((side * podOffX * cosR) >> 16) + ((podOffY * downX) >> 16);
                    int podY = sy + ((side * podOffX * sinR) >> 16) + ((podOffY * downY) >> 16);
                    int centerDrop = (flareSize * 28) / 100;
                    int fx = podX + ((centerDrop * fDownX) >> 16);
                    int fy = podY + ((centerDrop * fDownY) >> 16);
                    int flareA = ((155 + ((speedNorm * 85) >> 16)) * alpha) >> 8;
                    if (flareA > 245) {
                        flareA = 245;
                    }
                    RebornGfx.drawSprite(g, ASSET_SHIP6_THRUSTER_FLARE, fx, fy, flareSize, flareSize,
                        flareRot, (flareA << 24) | 0x00FFFFFF, RebornGfx.BLEND_ADDITIVE);
                }
            } else {
                // Clean dual-harmonic additive jet cone fallback via RebornUiPanel.drawAnimatedJetCone
                int outerLen = (drawH * 42) / 100 + ((speedNorm * 12) >> 16);
                int halfW = (drawW * 12) / 100;
                int outA = (alpha * 135) >> 8;
                int inA = (alpha * 200) >> 8;
                int jetDirAngle = (flareRot + ANGLE_QUARTER) & ANGLE_MASK;
                for (int side = -1; side <= 1; side += 2) {
                    int podX = sx + ((side * podOffX * cosR) >> 16) + ((podOffY * downX) >> 16);
                    int podY = sy + ((side * podOffX * sinR) >> 16) + ((podOffY * downY) >> 16);
                    int flkPhase = (fpSolarisAnimPhase * 3 + (side > 0 ? 5242880 : 0)) & ANGLE_MASK;
                    RebornUiPanel.drawAnimatedJetCone(g, podX, podY, jetDirAngle, outerLen, halfW,
                        (outA << 24) | 0x00FFD25A, (inA << 24) | 0x0032F5D0, flkPhase);
                }
            }
        }

        // 2) Main HD Pre-Rendered 3D SOLARIS-0 Hull (v7 2x4 sprite sheet F0..F5 turnaround + F6 Overdrive!)
        if (hasSheet) {
            RebornGfx.drawSpriteFrame(g, ASSET_SHIP6_SHEET, activeFrame,
                SOLARIS_SHEET_COLS, SOLARIS_SHEET_ROWS, sx, sy, drawW, drawH,
                drawRot, activeFlipX, hullTint, RebornGfx.BLEND_NORMAL);

            // Blazing electric cyan-white Overdrive F6 pulse blend during Ultimate / Boost / PowerUp!
            if (overdriveActive && alpha > 24) {
                int pulseWave = (sinLutSafe(fpSolarisAnimPhase << 1) + 65536) >> 1; // 0..65536
                int odBaseA = beamActive ? (145 + ((pulseWave * 80) >> 16)) : (82 + ((pulseWave * 96) >> 16));
                int odA = (odBaseA * alpha) >> 8;
                if (odA > 12) {
                    int odFrame = (turnFrame <= 1) ? SOLARIS_FRAME_OVERDRIVE : activeFrame;
                    boolean odFlip = (odFrame == SOLARIS_FRAME_OVERDRIVE) ? false : activeFlipX;
                    int odRgb = beamCharging ? 0x0055FFFF : 0x0099FFFF;
                    RebornGfx.drawSpriteFrame(g, ASSET_SHIP6_SHEET, odFrame,
                        SOLARIS_SHEET_COLS, SOLARIS_SHEET_ROWS, sx, sy, drawW, drawH,
                        drawRot, odFlip, (odA << 24) | odRgb, RebornGfx.BLEND_ADDITIVE);
                }
            }
        } else {
            RebornGfx.drawSprite(g, ASSET_SHIP6_HULL, sx, sy, drawW, drawH, drawRot, hullTint, RebornGfx.BLEND_NORMAL);
        }

        // 3) Heal / energy glow pulse (locked to live 3D turnaround frame!)
        if (player.fpGlowFactor > 0) {
            int c = (player.fpGlowFactor * 220) >> 16;
            int glowTint = (c << 24) | 0x0032F5D0;
            int gw = (drawW * 108) / 100;
            int gh = gw >> 1;
            if (hasSheet) {
                RebornGfx.drawSpriteFrame(g, ASSET_SHIP6_SHEET, activeFrame,
                    SOLARIS_SHEET_COLS, SOLARIS_SHEET_ROWS, sx, sy, gw, gh,
                    drawRot, activeFlipX, glowTint, RebornGfx.BLEND_ADDITIVE);
            } else {
                RebornGfx.drawSprite(g, ASSET_SHIP6_HULL, sx, sy, gw, gh, drawRot, glowTint, RebornGfx.BLEND_ADDITIVE);
            }
        }

        // 4) Shield / Ultimate Power golden-turquoise harmonic aura (locked to live 3D turnaround frame!)
        if (player.fpPowerUpTime > 0) {
            boolean on = player.fpPowerUpTime >= 131072 || (player.fpPowerUpTime & 4096) >= 2048;
            if (on) {
                int shieldCol = player.ultimatePower ? 0xBBFFD25A : 0xAA32F5D0;
                int sw = (drawW * 114) / 100;
                int sh = sw >> 1;
                if (hasSheet) {
                    RebornGfx.drawSpriteFrame(g, ASSET_SHIP6_SHEET, activeFrame,
                        SOLARIS_SHEET_COLS, SOLARIS_SHEET_ROWS, sx, sy, sw, sh,
                        drawRot, activeFlipX, shieldCol, RebornGfx.BLEND_ADDITIVE);
                } else {
                    RebornGfx.drawSprite(g, ASSET_SHIP6_HULL, sx, sy, sw, sh, drawRot, shieldCol, RebornGfx.BLEND_ADDITIVE);
                }
            }
        }

        // 5) v9.1 Smooth Reactive Hit-Ripple Ring whenever SOLARIS-0 absorbs damage (<= 0.35s, zero jagged whisker lines!)
        int rippleFrac = RebornShipSystems.getDamageRippleFracFP();
        if (rippleFrac <= 0 && player.fpHitReactWibbleFactor > 8192) {
            rippleFrac = 16384; // Subtle fallback pulse synced to vanilla hit wibble
        }
        if (rippleFrac > 0 && alpha > 24) {
            int fadeA = ((FP_ONE - rippleFrac) * 165) >> 16;
            if (fadeA > 16) {
                int rx = ((drawW * (38 + ((rippleFrac * 36) >> 16))) / 100);
                int ry = ((drawH * (44 + ((rippleFrac * 38) >> 16))) / 100);
                int ringCol = (fadeA << 24) | 0x0032F5D0;
                int sparkCol = (((fadeA * 72) / 100) << 24) | 0x00FFD25A;
                RebornUiPanel.drawExpandingShockRing(g, sx, sy, rx, ry,
                    drawRot, 24, ringCol, sparkCol, true);
            }
        }

        RebornGfx.resetGraphicsState(g);
        return true;
    }

    // =========================================================================
    // 7. RUNTIME GAME ACCESSORS & ENGINE HELPERS FOR RebornShipSystems
    // =========================================================================

    public static int getCurrentShip() {
        int s = ScreenUpgrades.ship;
        if (s < 0) {
            return 0;
        }
        if (s >= NUM_SHIPS) {
            return SHIP_SOLARIS;
        }
        return s;
    }

    public static boolean isWeaponUnlocked(int ship) {
        if (ScreenUpgrades.weaponUnlocked == null) {
            return false;
        }
        if (ship < 0 || ship >= ScreenUpgrades.weaponUnlocked.length) {
            return false;
        }
        return ScreenUpgrades.weaponUnlocked[ship];
    }

    public static boolean isWeaponUnlockedForCurrentShip() {
        return isWeaponUnlocked(getCurrentShip());
    }

    public static int getAmmoCount() {
        int curShip = getCurrentShip();
        int v = shipAmmoByShip[curShip];
        int max = getMaxAmmoForShip(curShip);
        if (v < 0) {
            v = 0;
        } else if (v > max) {
            v = max;
        }
        return v;
    }

    public static boolean useAmmo() {
        int curShip = getCurrentShip();
        if (shipAmmoByShip[curShip] <= 0) {
            syncScreenAmmoToActiveShip();
            return false;
        }
        shipAmmoByShip[curShip]--;
        syncScreenAmmoToActiveShip();
        saveCampaignSafe();
        return true;
    }

    public static boolean incAmmo() {
        int curShip = getCurrentShip();
        int max = getMaxAmmoForShip(curShip);
        if (shipAmmoByShip[curShip] >= max) {
            syncScreenAmmoToActiveShip();
            return false;
        }
        shipAmmoByShip[curShip]++;
        syncScreenAmmoToActiveShip();
        saveCampaignSafe();
        return true;
    }

    /**
     * v8 Talonator Helpers: Null-safe airborne target detection, boss-proxy check,
     * helicopter gravity lockdown (pull + fpAIDesiredPos bias + tryToShoot=false + timer jam + wobble),
     * and plane off-axis drag — all 0-allocation!
     */
    public static boolean isBossProxySafe(GameObj obj) {
        if (obj == null) {
            return false;
        }
        try {
            return BossBridge.isBossProxyObj(obj);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isHelicopterAlive(GameObj obj) {
        if (!(obj instanceof ObjHelicopter) || obj.deleted) {
            return false;
        }
        return !((ObjHelicopter) obj).dying;
    }

    public static boolean isPlaneAlive(GameObj obj) {
        // v9 [C-01]: Strictly military ObjFighterJet ONLY (excludes civilian ObjCropSprayer!)
        if (!(obj instanceof ObjFighterJet) || obj.deleted) {
            return false;
        }
        return !((ObjPlane) obj).forceExplode;
    }

    /**
     * v9 [C-01]: Marks ObjFighterJet for immediate vanilla ObjPlane.explode() once accumulated
     * damage hits reach minHitsThreshold (e.g. 4 hits), triggering MissionManager.onAction(3) -> +65 CR!
     * Returns true iff forceExplode transitioned from false -> true on this call.
     */
    public static boolean markPlaneExplodeIfLethal(GameObj obj, int minHitsThreshold) {
        if (!(obj instanceof ObjFighterJet) || obj.deleted) {
            return false;
        }
        ObjPlane p = (ObjPlane) obj;
        if (p.forceExplode) {
            return false;
        }
        if (obj.instantDestructionHit || obj.numDamageHits >= minHitsThreshold) {
            p.forceExplode = true;
            return true;
        }
        return false;
    }

    /** v9 [C-03]: Pre-AI weapon jam so Gravity Well targets cannot fire mid-frame before postWorldProcess. */
    public static void jamAirTargetWeapons(GameObj obj) {
        if (obj == null || obj.deleted) {
            return;
        }
        if (obj instanceof ObjHelicopter) {
            ObjHelicopter h = (ObjHelicopter) obj;
            if (h.dying) {
                return;
            }
            h.tryToShoot = false;
            if (h instanceof ObjArmyHelicopter) {
                ObjArmyHelicopter ah = (ObjArmyHelicopter) h;
                if (ah.fpFrontGunShotTimer < 65536) {
                    ah.fpFrontGunShotTimer = 65536;
                }
                if (ah.fpMissileShotTimer < 65536) {
                    ah.fpMissileShotTimer = 65536;
                }
                ah.attackBurstOn = false;
                ah.fpAttackBurstTimer = 0;
            }
        } else if (obj instanceof ObjFighterJet) {
            ObjFighterJet jet = (ObjFighterJet) obj;
            if (!jet.forceExplode && jet.fpShotTimer < 65536) {
                jet.fpShotTimer = 65536;
            }
        }
    }

    public static void applyGravityLockdownToHelicopter(GameObj obj, int[] vortexCenter, int dt, int wobblePhase) {
        if (!(obj instanceof ObjHelicopter) || obj.deleted || obj.fpPos == null || vortexCenter == null) {
            return;
        }
        ObjHelicopter h = (ObjHelicopter) obj;
        if (h.dying) {
            return;
        }
        // Jam all guns & missiles immediately
        jamAirTargetWeapons(h);

        // Pull target slightly below vortex center so chopper visibly sinks under gravity crush
        int targetX = vortexCenter[0];
        int targetY = vortexCenter[1] + 196608; // +3.0m downward crush bias
        if (h.fpMaxYPosToAvoidGround > 0 && targetY > h.fpMaxYPosToAvoidGround) {
            targetY = h.fpMaxYPosToAvoidGround;
        }
        // Bias vanilla AI desired position so ObjHelicopter.updateBasicMovement() does not fight the pull!
        if (h.fpAIDesiredPos != null) {
            h.fpAIDesiredPos[0] = ((h.fpAIDesiredPos[0] * 3) + targetX) >> 2;
            h.fpAIDesiredPos[1] = ((h.fpAIDesiredPos[1] * 3) + targetY) >> 2;
        }
        int dx = targetX - h.fpPos[0];
        int dy = targetY - h.fpPos[1];
        if (h.fpVel != null) {
            // Pull velocity strongly inward & downward (~12 m/s clamped)
            int pullVx = dx << 1;
            int pullVy = (dy << 1) + 262144; // extra +4 m/s downward drag
            int maxPull = 917504; // 14 m/s max drag
            if (pullVx > maxPull) {
                pullVx = maxPull;
            } else if (pullVx < -maxPull) {
                pullVx = -maxPull;
            }
            if (pullVy > maxPull) {
                pullVy = maxPull;
            } else if (pullVy < -maxPull) {
                pullVy = -maxPull;
            }
            h.fpVel[0] = ((h.fpVel[0] * 3) + pullVx) >> 2;
            h.fpVel[1] = ((h.fpVel[1] * 3) + pullVy) >> 2;
        }
        // Direct gentle position drift toward target (frame-rate scaled)
        int safeDt = (dt > 0 && dt < 16384) ? dt : 1092;
        int driftX = (int) ((((long) dx) * (long) safeDt * 2L) >> 16);
        int driftY = (int) ((((long) dy) * (long) safeDt * 2L) >> 16);
        int maxStep = 32768; // <= 0.5m/frame smooth drag
        if (driftX > maxStep) {
            driftX = maxStep;
        } else if (driftX < -maxStep) {
            driftX = -maxStep;
        }
        if (driftY > maxStep) {
            driftY = maxStep;
        } else if (driftY < -maxStep) {
            driftY = -maxStep;
        }
        h.fpPos[0] += driftX;
        int nextY = h.fpPos[1] + driftY;
        if (h.fpMaxYPosToAvoidGround > 0 && nextY > h.fpMaxYPosToAvoidGround) {
            nextY = h.fpMaxYPosToAvoidGround;
        }
        h.fpPos[1] = nextY;

        // Visible gravity-crush tilt wobble (~+/-12 deg)
        int wobble = (sinLutSafe(wobblePhase) * 8);
        h.fpRot = (wobble) & ANGLE_MASK;

        if (h.collBody != null && h.collBody.primSource != null && GameObj.world != null) {
            h.refreshCollision();
        }
    }

    public static void applyGravityDragToPlane(GameObj obj, int[] vortexCenter, int dt, int wobblePhase) {
        if (!(obj instanceof ObjFighterJet) || obj.deleted || obj.fpPos == null || vortexCenter == null) {
            return;
        }
        ObjFighterJet p = (ObjFighterJet) obj;
        if (p.forceExplode) {
            return;
        }
        if (p.fpShotTimer < 65536) {
            p.fpShotTimer = 65536; // Jam fighter jet missiles while trapped in Gravity Well!
        }
        int dy = (vortexCenter[1] + 131072) - p.fpPos[1];
        if (p.fpVel != null) {
            p.fpVel[0] = (p.fpVel[0] * 15) >> 4; // bleed horizontal speed slightly
            int dragVy = dy << 1;
            int maxDrag = 983040; // 15 m/s vertical pull off-axis
            if (dragVy > maxDrag) {
                dragVy = maxDrag;
            } else if (dragVy < -maxDrag) {
                dragVy = -maxDrag;
            }
            p.fpVel[1] = ((p.fpVel[1] * 3) + dragVy) >> 2;
        }
        int wobble = (sinLutSafe(wobblePhase) * 10);
        p.fpRot = wobble & ANGLE_MASK;
    }

    /**
     * P2-05 + v9 [C-01]: Freezes real weapon firing timers on every vanilla shooter class (including ObjFighterJet)
     * during Scout EMP Disrupter. Fully reversible once the 3.5s stun expires.
     */
    public static void applyEmpStunToEnemy(GameObj obj) {
        if (obj == null || obj.deleted) {
            return;
        }
        if (obj instanceof ObjTank) {
            ObjTank t = (ObjTank) obj;
            if (t.fpShotTimer < 98304) {
                t.fpShotTimer = 98304; // 1.5s held while EMP ticks
            }
            if (t.fpVel != null) {
                t.fpVel[0] = (t.fpVel[0] * 3) >> 2;
            }
        } else if (obj instanceof ObjArmyHelicopter) {
            ObjArmyHelicopter h = (ObjArmyHelicopter) obj;
            h.tryToShoot = false;
            h.fpFrontGunShotTimer = 65536;
            h.fpMissileShotTimer = 65536;
            h.attackBurstOn = false;
            h.fpAttackBurstTimer = 0;
        } else if (obj instanceof ObjFighterJet) {
            ObjFighterJet jet = (ObjFighterJet) obj;
            if (jet.fpShotTimer < 65536) {
                jet.fpShotTimer = 65536;
            }
        } else if (obj instanceof ObjMissileLauncher) {
            ObjMissileLauncher m = (ObjMissileLauncher) obj;
            m.fpShotTimer = 65536;
            m.attackBurstOn = false;
            m.fpBurstTimer = 0;
        } else if (obj instanceof ObjSoldier) {
            // Covers both ObjSoldier and subclass ObjKempyCommando
            ObjSoldier s = (ObjSoldier) obj;
            if (s.fpShotTimer < 65536) {
                s.fpShotTimer = 65536;
            }
            if (s.animState == 6) {
                s.setAnimState(1);
                s.fpAnimScaleRate = 65536;
            }
        } else if (obj instanceof ObjCop) {
            ObjCop c = (ObjCop) obj;
            if (c.fpShotTimer < 65536) {
                c.fpShotTimer = 65536;
            }
            if (c.animState == 6) {
                c.setAnimState(1);
                c.shotBurstCount = 0;
            }
        } else if (obj instanceof ObjFarmer) {
            ObjFarmer f = (ObjFarmer) obj;
            if (f.fpShotTimer < 65536) {
                f.fpShotTimer = 65536;
            }
            if (f.animState == 6) {
                f.setAnimState(1);
            }
        } else if (obj instanceof ObjRedneck) {
            ObjRedneck r = (ObjRedneck) obj;
            if (r.fpThrowTimer < 65536) {
                r.fpThrowTimer = 65536;
            }
            if (r.animState == 6) {
                r.setAnimState(1);
            }
        }
    }

    /**
     * P2-03 + v5: Returns true ONLY for real vehicles (cars, trucks, tanks, tractors; never boss proxies,
     * crates, oil drums, boulders, or signs).
     */
    public static boolean isVehicleForMustax(GameObj obj) {
        if (obj == null || obj.objType != 4) {
            return false;
        }
        try {
            if (BossBridge.isBossProxyObj(obj)) {
                return false;
            }
        } catch (Throwable ignored) {
        }
        if (obj.objClass == 8 || obj.objClass == 14) {
            return true;
        }
        if (obj.objClass == 3) {
            int st = obj.subType;
            if (st >= 0 && st < ObjInteractive.cSpawnData.length) {
                int[] row = ObjInteractive.cSpawnData[st];
                if (row != null && row.length > 10 && (row[10] & ObjInteractive.eFlagIsVehicle) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * v5 Pillar 1 Anti-Stack Cap: Returns vanilla ObjInteractive.cSpawnData[subType][eParamHitPointsDestroy] + 2
     * so Continue save/reload can NEVER stack Mustax +2 durability twice (+4) on the same vehicle!
     */
    public static int getMustaxMaxAllowedHits(GameObj obj) {
        if (obj == null) {
            return 0;
        }
        int st = obj.subType;
        if (st >= 0 && st < ObjInteractive.cSpawnData.length) {
            int[] row = ObjInteractive.cSpawnData[st];
            if (row != null && row.length > ObjInteractive.eParamHitPointsDestroy) {
                int base = row[ObjInteractive.eParamHitPointsDestroy];
                if (base > 0) {
                    return base + 2;
                }
            }
        }
        return 0;
    }

    public static void createEffect(int preset, int numSpawn, int[] fpWorldPos, int fpScale) {
        if (GameScreen.effects != null && fpWorldPos != null && preset >= 0 && preset <= 49) {
            GameScreen.effects.create(preset, numSpawn, fpWorldPos, fpScale);
        }
    }

    public static void createEffectLayer(int preset, int numSpawn, int[] fpWorldPos, int fpScale, int layer) {
        if (GameScreen.effects != null && fpWorldPos != null && preset >= 0 && preset <= 49 && layer >= 0 && layer <= 2) {
            GameScreen.effects.create(preset, numSpawn, fpWorldPos, fpScale, layer);
        }
    }

    public static boolean raycastTerrain(int[] from, int[] to, int ignoreUid, int[] outHitPos) {
        if (GameLogic.world == null || from == null || to == null || outHitPos == null) {
            return false;
        }
        beamReq.set(CollRequest.cReqMapGroundHeight | CollRequest.eFlagRayStopInSolidSpace, 1024, ignoreUid);
        if (GameLogic.world.testRay(beamReq, from, to)) {
            if (beamReq.inSolidSpace) {
                outHitPos[0] = from[0];
                outHitPos[1] = from[1];
            } else {
                outHitPos[0] = beamReq.fpHitPos[0];
                outHitPos[1] = beamReq.fpHitPos[1];
            }
            return true;
        }
        return false;
    }

    public static void setPowerUpFrame(ObjPowerUp powerUp, int frame) {
        if (powerUp != null && powerUp.animSprite != null) {
            powerUp.animSprite.setFrame(frame);
            powerUp.animSprite.pause(true);
        }
    }

    public static void paintPowerUpSprite(ObjPowerUp powerUp, fgolGraphics g, int sx, int sy, int fpScale, int fpRot, int tintColor, int blendMode) {
        if (powerUp == null || powerUp.animSprite == null || g == null) {
            return;
        }
        AnimSprite spr = powerUp.animSprite;
        spr.flipped = !powerUp.facingRight;
        spr.fpRot = fpRot;
        spr.fpScale = fpScale;
        spr.tintColor = tintColor;
        spr.blendMode = blendMode;
        spr.paint(g, sx, sy);
    }

    public static int getTargetPriority(TargetType tt) {
        return tt != null ? tt.priority : 0;
    }

    public static int getTargetMaxMissiles(TargetType tt) {
        return tt != null ? tt.maxMissiles : 1;
    }

    public static void worldToScreen(int[] outScreen, int[] worldPos) {
        TiledLevel.worldToScreenPos(outScreen, worldPos);
    }

    public static int getCameraZoomScale() {
        return TiledLevel.fpCameraZoomScale;
    }

    public static void resetGraphicsState(fgolGraphics g) {
        RebornGfx.resetGraphicsState(g);
    }

    public static void syncBlendMode(fgolGraphics g, int blendMode) {
        if (g != null) {
            GfxBridge.syncBlendMode(g, blendMode);
        }
    }

    // =========================================================================
    // 8. REBORN v5 PROGRESSION: FLEET MASTERY, TRADE-IN, REACTOR CORE & PERKS
    // =========================================================================

    private static void resetUpgradesMirror() {
        for (int i = 0; i < NUM_SHIPS; i++) {
            for (int j = 0; j < 3; j++) {
                shipUpgradesMirror[i][j] = MIN_UPGRADES_MIRROR[i][j];
            }
        }
        moreCrystalsMirror = 0;
        reactorCoreMirror = 0;
    }

    private static int clampShipIdx(int shipIdx) {
        if (shipIdx < 0) {
            return 0;
        }
        return shipIdx >= NUM_SHIPS ? SHIP_SOLARIS : shipIdx;
    }

    /** Keeps active ship's stat mirror in sync with private ScreenUpgrades.shipUpgrades via getUpgradeCount(). */
    public static void syncUpgradesMirrorForActiveShip() {
        int s = getCurrentShip();
        try {
            for (int stat = 0; stat < 3; stat++) {
                int v = ScreenUpgrades.getUpgradeCount(stat);
                int minV = MIN_UPGRADES_MIRROR[s][stat];
                int maxV = MAX_UPGRADES_MIRROR[s][stat];
                if (v < minV) {
                    v = minV;
                } else if (v > maxV) {
                    v = maxV;
                }
                shipUpgradesMirror[s][stat] = v;
            }
        } catch (Throwable ignored) {
            // Safe during early boot / headless unit tests when ScreenUpgrades.shipUpgrades is uninitialized
        }
    }

    /** Returns number of Hangar pips bought above base minimum for (shipIdx, stat 0=Speed,1=Shield,2=Magnet). */
    public static int getStatPipsBought(int shipIdx, int stat) {
        int s = clampShipIdx(shipIdx);
        if (stat < 0 || stat > 2) {
            return 0;
        }
        if (s == getCurrentShip()) {
            syncUpgradesMirrorForActiveShip();
        }
        int cur = shipUpgradesMirror[s][stat];
        int minV = MIN_UPGRADES_MIRROR[s][stat];
        int maxV = MAX_UPGRADES_MIRROR[s][stat];
        if (cur < minV) {
            cur = minV;
        } else if (cur > maxV) {
            cur = maxV;
        }
        return cur - minV;
    }

    /** Returns total upgrade pips bought on one ship (0..12). */
    public static int getShipBoughtPips(int shipIdx) {
        int s = clampShipIdx(shipIdx);
        return getStatPipsBought(s, 0) + getStatPipsBought(s, 1) + getStatPipsBought(s, 2);
    }

    /** Returns max purchasable upgrade pips on one ship (9/10/11/11/12/12). */
    public static int getShipMaxPips(int shipIdx) {
        int s = clampShipIdx(shipIdx);
        return (MAX_UPGRADES_MIRROR[s][0] - MIN_UPGRADES_MIRROR[s][0])
             + (MAX_UPGRADES_MIRROR[s][1] - MIN_UPGRADES_MIRROR[s][1])
             + (MAX_UPGRADES_MIRROR[s][2] - MIN_UPGRADES_MIRROR[s][2]);
    }

    /** Locked v5 API (§5.1): Total stat upgrade pips bought across ALL 6 ships (0..65). */
    public static int getTotalFleetBoughtPips() {
        syncUpgradesMirrorForActiveShip();
        int total = 0;
        for (int s = 0; s < NUM_SHIPS; s++) {
            total += getShipBoughtPips(s);
        }
        return total;
    }

    /** Alias matching #222 summary naming. */
    public static int getTotalFleetUpgradePips() {
        return getTotalFleetBoughtPips();
    }

    /** Locked v9 API (§8.4): Global Fleet Mastery Crystal Drop Bonus (+2%/pip across all ships, cap +60%). */
    public static int getFleetMasteryCrystalBonusPct() {
        int pct = getTotalFleetBoughtPips() * 2;
        return pct > FLEET_MASTERY_CRYSTAL_CAP_PCT ? FLEET_MASTERY_CRYSTAL_CAP_PCT : pct;
    }

    /** Alias matching #222 summary naming. */
    public static int getFleetMasteryCrystalMultPct() {
        return getFleetMasteryCrystalBonusPct();
    }

    /** Locked v5 API (§5.1): Global Fleet Mastery Claw Power Bonus (+2%/pip across all ships, cap +80%). */
    public static int getFleetMasteryClawDamageBonusPct() {
        int pct = getTotalFleetBoughtPips() * 2;
        return pct > 80 ? 80 : pct;
    }

    /** Alias matching #222 summary naming. */
    public static int getFleetMasteryClawMultPct() {
        return getFleetMasteryClawDamageBonusPct();
    }

    /** v9 [E-05]: Sequential ship purchase gate (Ship s requires shipUnlocked[s - 1]; Ship 5 also requires Ch.6 Blueprint). */
    public static boolean canBuyShipSequential(int shipIdx) {
        int s = clampShipIdx(shipIdx);
        if (s <= 0) {
            return true;
        }
        if (ScreenUpgrades.shipUnlocked == null || (s - 1) >= ScreenUpgrades.shipUnlocked.length) {
            return false;
        }
        if (!ScreenUpgrades.shipUnlocked[s - 1]) {
            return false;
        }
        if (s == SHIP_SOLARIS && !isShip6BlueprintUnlockedSafe()) {
            return false;
        }
        return true;
    }

    /** v9 [E-05]: Non-double-counted Fleet Mastery PWR bonus (+2 PWR per pip on OTHER ships). */
    public static int getFleetMasteryPwrForShip(int shipIdx) {
        int s = clampShipIdx(shipIdx);
        int otherPips = getTotalFleetBoughtPips() - getShipBoughtPips(s);
        if (otherPips < 0) {
            otherPips = 0;
        }
        return otherPips * PWR_PER_FLEET_PIP;
    }

    /** Locked v5/v9 API: Fleet Mastery PWR bonus for active ship (+2 PWR per non-active fleet pip). */
    public static int getFleetMasteryPwr() {
        return getFleetMasteryPwrForShip(getCurrentShip());
    }

    /** Locked v9 API (§8.2/§8.4): Global MORE CRYSTALS powerup level (0..8). */
    public static int getMoreCrystalsLevel() {
        try {
            if (ScreenUpgrades.cMaxPowerups != null && ScreenUpgrades.cMaxPowerups.length > POWERUP_MORE_CRYSTALS) {
                int v = ScreenUpgrades.getPowerupCount(POWERUP_MORE_CRYSTALS);
                if (v < 0) {
                    v = 0;
                } else if (v > MAX_MORE_CRYSTALS_LEVEL) {
                    v = MAX_MORE_CRYSTALS_LEVEL;
                }
                moreCrystalsMirror = v;
                return v;
            }
        } catch (Throwable ignored) {
            // Safe in headless tests against unpatched ScreenUpgrades
        }
        return moreCrystalsMirror < 0 ? 0 : (moreCrystalsMirror > MAX_MORE_CRYSTALS_LEVEL ? MAX_MORE_CRYSTALS_LEVEL : moreCrystalsMirror);
    }

    /** Locked v9 API (§8.2/§8.4): More Crystals physical pickup value bonus (+3%/lv, 0..24%). */
    public static int getMoreCrystalsValueBonusPct() {
        return getMoreCrystalsLevel() * 3;
    }

    /** Locked v5/v9 API: Global REACTOR CORE powerup level (0..4; -8% Ult CD max -32%, +15% Boost Dur, +5 PWR/pip). */
    public static int getReactorCoreLevel() {
        try {
            if (ScreenUpgrades.cMaxPowerups != null && ScreenUpgrades.cMaxPowerups.length > POWERUP_REACTOR_CORE) {
                int v = ScreenUpgrades.getPowerupCount(POWERUP_REACTOR_CORE);
                if (v < 0) {
                    v = 0;
                } else if (v > MAX_REACTOR_CORE_LEVEL) {
                    v = MAX_REACTOR_CORE_LEVEL;
                }
                reactorCoreMirror = v;
                return v;
            }
        } catch (Throwable ignored) {
            // Safe in headless tests against unpatched ScreenUpgrades
        }
        return reactorCoreMirror < 0 ? 0 : (reactorCoreMirror > MAX_REACTOR_CORE_LEVEL ? MAX_REACTOR_CORE_LEVEL : reactorCoreMirror);
    }

    /**
     * Locked v9 API (§8.3): Trade-In Discount % for buying Ship N based on Ship N-1 upgrade investment:
     * 0% (<50%), 20% (>=50% pips bought), 32% (100% maxed!).
     */
    public static int getTradeInDiscountPct(int shipIdx) {
        if (shipIdx <= 0 || shipIdx >= NUM_SHIPS) {
            return 0;
        }
        int prev = shipIdx - 1;
        int bought = getShipBoughtPips(prev);
        int max = getShipMaxPips(prev);
        if (max <= 0) {
            return 0;
        }
        if (bought >= max) {
            return 32;
        }
        if (bought * 2 >= max) {
            return 20;
        }
        return 0;
    }

    /** Zero-alloc safe wrapper for RebornOps.getBlueprintFragments(shipIdx) (0..3). */
    public static int getBlueprintFragmentsSafe(int shipIdx) {
        int s = clampShipIdx(shipIdx);
        if (s <= 0) {
            return 0;
        }
        try {
            int v = RebornOps.getBlueprintFragments(s);
            return v < 0 ? 0 : (v > 3 ? 3 : v);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** Zero-alloc safe wrapper for RebornOps.getBlueprintDiscountPct(shipIdx) (0, 6, 14 or 25). */
    public static int getBlueprintDiscountPctSafe(int shipIdx) {
        int s = clampShipIdx(shipIdx);
        if (s <= 0) {
            return 0;
        }
        try {
            int v = RebornOps.getBlueprintDiscountPct(s);
            return v < 0 ? 0 : (v > 25 ? 25 : v);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /**
     * Locked v9 API (§8.3): Multiplicative Blueprint (-25%) x Trade-In (-20%/-32%) discount,
     * hard-capped at -48% max!
     */
    public static int getCombinedShipDiscountPct(int shipIdx) {
        int s = clampShipIdx(shipIdx);
        if (s <= 0) {
            return 0;
        }
        int bpPct = getBlueprintDiscountPctSafe(s);
        int tiPct = getTradeInDiscountPct(s);
        if (bpPct <= 0 && tiPct <= 0) {
            return 0;
        }
        int mult = (100 - bpPct) * (100 - tiPct);
        int effDisc = 100 - ((mult + 50) / 100);
        if (effDisc < 0) {
            effDisc = 0;
        } else if (effDisc > MAX_COMBINED_SHIP_DISCOUNT_PCT) {
            effDisc = MAX_COMBINED_SHIP_DISCOUNT_PCT;
        }
        return effDisc;
    }

    /** Zero-alloc safe wrappers for the 6 permanent minor Relics (V9_CONTENT_SPEC.md §4.2). */
    public static int getRelicBonusMaxHpSafe() {
        try {
            int v = RebornOps.getRelicBonusMaxHp();
            return v < 0 ? 0 : (v > MAX_RELIC_BONUS_HP ? MAX_RELIC_BONUS_HP : v);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static int getRelicHazardResistancePctSafe() {
        try {
            int v = RebornOps.getRelicHazardResistancePct();
            return v < 0 ? 0 : (v > 5 ? 5 : v);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static int getRelicCooldownReductionPctSafe() {
        try {
            int v = RebornOps.getRelicCooldownReductionPct();
            return v < 0 ? 0 : (v > 6 ? 6 : v);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static int getRelicBoostDurationBonusPctSafe() {
        try {
            int v = RebornOps.getRelicBoostDurationBonusPct();
            return v < 0 ? 0 : (v > 8 ? 8 : v);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static int getRelicThrowDamageBonusPctSafe() {
        try {
            int v = RebornOps.getRelicThrowDamageBonusPct();
            return v < 0 ? 0 : (v > 6 ? 6 : v);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static int getRelicSpeedBonusPctSafe() {
        try {
            int v = RebornOps.getRelicSpeedBonusPct();
            return v < 0 ? 0 : (v > 5 ? 5 : v);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** Locked v9 API (§8.3): Live discounted ship purchase cost (BP x Trade-In, cap -48%) rounded to nearest 50 CR. */
    public static int getEffectiveShipCost(int shipIdx) {
        int s = clampShipIdx(shipIdx);
        int base = BASE_SHIP_COSTS[s];
        if (base <= 0) {
            return 0;
        }
        int disc = getCombinedShipDiscountPct(s);
        if (disc <= 0) {
            return base;
        }
        int raw = (base * (100 - disc)) / 100;
        return ((raw + 25) / 50) * 50;
    }

    /** Writes live Trade-In discounted ship costs directly into ScreenUpgrades.cShipCosts[0..5]. */
    public static void applyLiveShipCosts() {
        syncUpgradesMirrorForActiveShip();
        int[] costs = ScreenUpgrades.cShipCosts;
        if (costs != null && costs.length >= NUM_SHIPS) {
            for (int i = 0; i < NUM_SHIPS; i++) {
                costs[i] = getEffectiveShipCost(i);
            }
        }
    }

    /**
     * Locked v5/v9 API ([E-05]): Unified Ship Power Rating (PWR) with non-double-counted Fleet Mastery & Reactor Core!
     * Formula: BASE_SHIP_PWR[s] + shipPips*5 + (totalFleetPips - shipPips)*2 + (weaponUnlocked ? 10 : 0) + reactorCore*5.
     */
    public static int getShipPowerRating(int shipIdx) {
        int s = clampShipIdx(shipIdx);
        if (s == getCurrentShip()) {
            syncUpgradesMirrorForActiveShip();
        }
        int shipPips = getShipBoughtPips(s);
        int fleetPwr = getFleetMasteryPwrForShip(s);
        int modBonus = isWeaponUnlocked(s) ? PWR_MODULE_BONUS : 0;
        int rcBonus = getReactorCoreLevel() * PWR_PER_REACTOR_PIP;
        return BASE_SHIP_PWR[s] + (shipPips * PWR_PER_STAT_PIP) + fleetPwr + modBonus + rcBonus;
    }

    /** Locked v5 API (§5.1): Active ship PWR rating. */
    public static int getActiveShipPowerRating() {
        return getShipPowerRating(getCurrentShip());
    }

    /** Locked v3/v5 API: Active ship chassis tier (1..6). */
    public static int getActiveShipTier() {
        return getCurrentShip() + 1;
    }

    /**
     * Locked v5 API (§4.1): Effective Claw Lift Tier (1..6).
     * Base = ship + 1; +1 (capped at 6) when Magnet pips bought >= 2!
     */
    public static int getEffectiveClawLiftTier() {
        int s = getCurrentShip();
        int baseTier = s + 1;
        int magPips = getStatPipsBought(s, 2);
        if (magPips >= 2 && baseTier < NUM_SHIPS) {
            baseTier++;
        }
        return baseTier;
    }

    /**
     * Locked v5/v9 API (§4.2): Bonus Max HP granted by Shield pips (+22 HP/pip) + RELIC_3/4 (<= +22 HP).
     * Hooked directly into ShipStats.updateStats() (SMALI_PATCHES_SHIPS_V3.md).
     */
    public static int getBonusMaxHpForShip(int shipIdx) {
        return (getStatPipsBought(shipIdx, 1) * HP_PER_SHIELD_PIP) + getRelicBonusMaxHpSafe();
    }

    /**
     * Locked v5/v9 API (§4.2): Barrier / Hazard / Jammer damage resistance (+7%/Shield pip + 5% RELIC_3, 0..33%).
     */
    public static int getHazardResistancePerc(int shipIdx) {
        int res = (getStatPipsBought(shipIdx, 1) * HAZARD_RES_PER_SHIELD_PIP) + getRelicHazardResistancePctSafe();
        if (res < 0) {
            return 0;
        }
        return res > 33 ? 33 : res;
    }

    /** Returns 16.16 FP claw armor-break / boss throw multiplier (+12% per Magnet pip = +7864 FP). */
    public static int getClawArmorBreakMultFP() {
        int magPips = getStatPipsBought(getCurrentShip(), 2);
        return 65536 + (magPips * 7864);
    }

    /** Returns base AA evasion slipstream DR % (+5% per Speed pip, 0..20%) applied at >= 60% speed. */
    public static int getSpeedSlipstreamDrPerc() {
        int spdPips = getStatPipsBought(getCurrentShip(), 0);
        int res = spdPips * 5;
        return res > 20 ? 20 : res;
    }

    /**
     * Returns live shimmering golden chain-link tint for SOLARIS-0 (oscillating molten-gold
     * <-> luminous sun-gold, shifting turquoise-gold during Singularity Beam!), or -1 for ships 0..4.
     */
    public static int getChainLinkTint() {
        if (getCurrentShip() != SHIP_SOLARIS) {
            return -1;
        }
        if (fpSolarisAnimPhase == 0 && !RebornShipSystems.isSingularityBeamActive()) {
            return SOLARIS_CHAIN_LINK_TINT; // Exact baseline 0xFFFFDC88 at phase 0
        }
        int wave = (sinLutSafe(fpSolarisAnimPhase << 1) + 65536) >> 1; // 0..65536
        if (RebornShipSystems.isSingularityBeamActive()) {
            int r = 0xCC + ((wave * (0xFF - 0xCC)) >> 16);
            int g = 0xF8;
            int b = 0xE8 - ((wave * (0xE8 - 0xAA)) >> 16);
            return 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        // Smooth golden shimmer centered around 0xFFFFDC88 (0xFFFFD070 .. 0xFFFFF2B8)
        int g = 0xD0 + ((wave * (0xF2 - 0xD0)) >> 16);
        int b = 0x70 + ((wave * (0xB8 - 0x70)) >> 16);
        return 0xFFFF0000 | (g << 8) | b;
    }

    /**
     * Locked v3 API (#138): Enforces progressive Claw Lift Tiers in ObjPlayer.checkClawGrab().
     * Boss satellite proxies (Drones/Relay Pods/Monolith Shards) are ALWAYS grabbable (never soft-lock!).
     */
    public static boolean canClawLiftObj(GameObj obj) {
        if (obj == null) {
            return false;
        }
        try {
            if (BossBridge.isBossProxyObj(obj)) {
                return true;
            }
        } catch (Throwable ignored) {
            // Safe if BossBridge is unavailable in standalone unit tests
        }

        int reqTier = 1;
        if (obj.objClass == GameObj.eObjAlienHostage) {
            // Deep Vault Shielded Kin Cages (Area 12: tileX >= 992, tileY >= 16) require Tier 5; surface aliens Tier 1
            if (obj.fpPos != null && obj.fpPos[0] >= (992 << 20) && obj.fpPos[1] >= (16 << 20)) {
                reqTier = 5;
            }
        } else if (obj.objClass == GameObj.eObjTank) {
            // Elite Tanks (subType 33) or Area 51 Ceramic Tanks (tileX >= 896) require Tier 4;
            // uncracked Canyon tanks (remainingHits > 2) require Tier 3, dropping to Tier 1 once cracked (P1-V3-02)!
            int remainingHits = obj.numHitsToDestroy - obj.numDamageHits;
            if (remainingHits < 0) {
                remainingHits = 0;
            }
            if (obj.subType == ObjInteractive.eTypeTankElite
                    || (obj.fpPos != null && obj.fpPos[0] >= (896 << 20))) {
                reqTier = 4;
            } else if (remainingHits > 2) {
                reqTier = 3;
            }
        } else if (obj.objClass == GameObj.eObjInteractive) {
            int st = obj.subType;
            if (st == ObjInteractive.eTypeA51ReactorVessel) {
                reqTier = 5;
            } else if (st == ObjInteractive.eTypeCasinoSign1
                    || st == ObjInteractive.eTypeCasinoSign2
                    || st == ObjInteractive.eTypeStripBarSign) {
                reqTier = 3;
            } else if (st == ObjInteractive.eTypeSuperBoulder) {
                reqTier = 2;
            }
        }

        if (getEffectiveClawLiftTier() >= reqTier) {
            return true;
        }

        // Blocked by armor hardness: rate-limited clang + spark + haptic + clear ASCII toast
        long now = System.currentTimeMillis();
        if (now - lastHeavyClawFeedbackMs >= 1100L) {
            lastHeavyClawFeedbackMs = now;
            try {
                SoundBank.sfxPlay(60, false, 95, 0);
            } catch (Throwable ignored) {
            }
            if (obj.fpPos != null) {
                createEffect(22, 3, obj.fpPos, 65536);
            }
            triggerHaptic(22);
            if (GameApp.gameScreen != null) {
                if (obj.fpPos != null) {
                    GameApp.gameScreen.addWorldTextMessageAtWorldPos(
                        "ARMOR TOO HEAVY - UPGRADE CLAW", 0xFFFFAA44, obj.fpPos);
                } else {
                    GameApp.gameScreen.addWorldTextMessageFixed(
                        "ARMOR TOO HEAVY - UPGRADE CLAW", 0xFFFFAA44, false);
                }
            }
        }
        return false;
    }

    /** Refreshes Hangar live Max HP bars, ship PWR, Fleet Mastery, Trade-In, and milestone perk copy. */
    public static void refreshHangarDynamicStrings() {
        syncUpgradesMirrorForActiveShip();
        boolean bpUnlocked = isShip6BlueprintUnlockedSafe();

        if (ScreenUpgrades.cMaxEnergy != null) {
            int n = ScreenUpgrades.cMaxEnergy.length < NUM_SHIPS ? ScreenUpgrades.cMaxEnergy.length : NUM_SHIPS;
            for (int s = 0; s < n; s++) {
                ScreenUpgrades.cMaxEnergy[s] = BASE_MAX_HP[s] + getBonusMaxHpForShip(s);
            }
        }

        if (ScreenUpgrades.strShipDescritions != null) {
            int n = ScreenUpgrades.strShipDescritions.length < NUM_SHIPS ? ScreenUpgrades.strShipDescritions.length : NUM_SHIPS;
            for (int s = 0; s < n; s++) {
                String base;
                if (s == SHIP_SOLARIS) {
                    base = bpUnlocked ? SHIP6_DESC_UNLOCKED : SHIP6_DESC_LOCKED;
                } else {
                    base = BASE_SHIP_DESCS[s];
                }
                String bpSuffix = "";
                boolean sOwned = ScreenUpgrades.shipUnlocked != null
                    && s < ScreenUpgrades.shipUnlocked.length
                    && ScreenUpgrades.shipUnlocked[s];
                if (s > 0 && !sOwned) {
                    int frags = getBlueprintFragmentsSafe(s);
                    if (frags >= 3) {
                        bpSuffix = " BP -25% READY.";
                    } else if (frags > 0) {
                        bpSuffix = " BP " + frags + "/3 (-" + getBlueprintDiscountPctSafe(s) + "%).";
                    }
                }
                ScreenUpgrades.strShipDescritions[s] = base + " PWR " + getShipPowerRating(s) + "." + bpSuffix;
            }
        }

        int curShip = getCurrentShip();
        int totalHp = BASE_MAX_HP[curShip] + getBonusMaxHpForShip(curShip);
        int pwr = getShipPowerRating(curShip);
        int fleetCrBonus = getFleetMasteryCrystalBonusPct();
        int fleetClawBonus = getFleetMasteryClawDamageBonusPct();
        int spdPips = getStatPipsBought(curShip, 0);
        int shdPips = getStatPipsBought(curShip, 1);
        int magPips = getStatPipsBought(curShip, 2);

        if (ScreenUpgrades.strItemDescs != null) {
            if (ScreenUpgrades.strItemDescs.length > 0 && ScreenUpgrades.strItemDescs[0] != null
                    && ScreenUpgrades.strItemDescs[0].length > 1) {
                String hullLine = "HULL " + totalHp + " HP - TIER " + (curShip + 1) + " - PWR " + pwr;
                if (fleetCrBonus > 0 || fleetClawBonus > 0) {
                    if (fleetCrBonus == fleetClawBonus) {
                        hullLine = hullLine + " - FLEET +" + fleetCrBonus + "% CR/CLAW";
                    } else {
                        hullLine = hullLine + " - FLEET +" + fleetCrBonus + "% CR/+" + fleetClawBonus + "% CLAW";
                    }
                }
                ScreenUpgrades.strItemDescs[0][1] = hullLine;
            }
            if (ScreenUpgrades.strItemDescs.length > 2 && ScreenUpgrades.strItemDescs[2] != null
                    && ScreenUpgrades.strItemDescs[2].length >= 3) {
                ScreenUpgrades.strItemDescs[2][0] = ENHANCEMENT_DESCS_V5[0] + (spdPips >= 3 ? " [ACTIVE]" : "");
                String shdTag = shdPips >= 4 ? " [AEGIS ON]" : (shdPips >= 2 ? " [REGEN ON]" : "");
                ScreenUpgrades.strItemDescs[2][1] = ENHANCEMENT_DESCS_V5[1] + shdTag;
                String magTag = magPips >= 3 ? (curShip == 3 ? " [TITAN ON]" : " [ACTIVE]") : "";
                ScreenUpgrades.strItemDescs[2][2] = ENHANCEMENT_DESCS_V5[2] + magTag;
            }
            if (ScreenUpgrades.strItemDescs.length > 3 && ScreenUpgrades.strItemDescs[3] != null) {
                if (ScreenUpgrades.strItemDescs[3].length > POWERUP_MORE_CRYSTALS) {
                    int mc = getMoreCrystalsLevel();
                    ScreenUpgrades.strItemDescs[3][POWERUP_MORE_CRYSTALS] = mc > 0
                        ? ("MORE CRYSTALS LV." + mc + ": +" + (mc * 3) + "% PICKUP VALUE")
                        : MORE_CRYSTALS_DESC;
                }
                if (ScreenUpgrades.strItemDescs[3].length > POWERUP_REACTOR_CORE) {
                    int rc = getReactorCoreLevel();
                    ScreenUpgrades.strItemDescs[3][POWERUP_REACTOR_CORE] = rc > 0
                        ? ("REACTOR CORE LV." + rc + ": +" + (rc * 15) + "% BOOST, -" + (rc * 8) + "% CD")
                        : REACTOR_CORE_DESC;
                }
            }
        }
    }

    /** Triggers camera screen shake cleanly without ever decreasing a stronger active shake. */
    public static void requestScreenShake(int fpAmount) {
        if (fpAmount <= 0) {
            return;
        }
        int clamped = fpAmount > 196608 ? 196608 : fpAmount;
        try {
            if (GameScreen.game != null) {
                GameScreen.game.requestScreenShake(clamped);
            } else if (clamped > GameLogic.fpScreenShakeAmount) {
                GameLogic.fpScreenShakeAmount = clamped;
            }
        } catch (Throwable ignored) {
            if (clamped > GameLogic.fpScreenShakeAmount) {
                GameLogic.fpScreenShakeAmount = clamped;
            }
        }
    }

    /** Triggers an Android Vibrator haptic pulse via PlatformBridge (safe no-op in headless JVM). */
    public static void triggerHaptic(int durationMs) {
        if (durationMs <= 0) {
            return;
        }
        try {
            PlatformBridge.triggerHaptic(durationMs);
        } catch (Throwable ignored) {
            // Safe in headless tests or before PlatformBridge init
        }
    }
}
