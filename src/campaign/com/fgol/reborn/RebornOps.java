package com.fgol.reborn;

import com.fgol.game.CampaignBridge;
import com.fgol.game.GameApp;
import com.fgol.game.GameLogic;
import com.fgol.game.GameObj;
import com.fgol.game.GameScreen;
import com.fgol.game.ObjHelicopter;
import com.fgol.game.ObjPlayer;
import com.fgol.game.PlatformBridge;
import com.fgol.game.ShipBridge;
import com.fgol.game.TiledLevel;
import com.fgol.lib.sys.VecMath;
import com.fgol.platform.system.Host;
import com.fgol.platform.system.SoundBank;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Vector;

/**
 * Grabatron: REBORN v9 - Standalone Side Ops, Ability-Gated Underground Secrets,
 * Blueprint Fragments (3/tier -> -25% next hull), 6 Minor Permanent Relics,
 * Intra-Campaign Boss Rematches (1x/run), and 5 Chapter Story Twists Engine.
 *
 * Strictly isolated per-slot atomic persistence via reborn_ops.bin (+ .bak) and
 * reborn_ops_runstate.bin using CampaignManager.slotFileFor(...) — NEVER alters
 * reborn_campaign.bin or reborn_runstate.bin formats!
 *
 * Strictly zero per-frame heap allocations in processFrame() and all HUD getters;
 * 100% Universal BitmapFont ASCII across all strings (no brackets or '!' in radar).
 */
public final class RebornOps {

    // =========================================================================
    // PUBLIC CONSTANTS (SYNCED 1:1 WITH V9_CONTENT_SPEC.md)
    // =========================================================================

    public static final int NUM_OPS = 12;
    public static final int OP_1_1 = 0;  // TRACTOR RESCUE (Delivery + Clean)
    public static final int OP_1_2 = 1;  // SIPHON SABOTAGE (Precision Throw + Twist #1)
    public static final int OP_2_1 = 2;  // CANYON RUNNER (3-Gate Timed Blitz + Clean)
    public static final int OP_2_2 = 3;  // ACE GUNSHIP RED-1 (Named HVT Hunt)
    public static final int OP_3_1 = 4;  // NEON INFORMANT (Rescue-Escort + Twist #2)
    public static final int OP_3_2 = 5;  // 51.9 FM RELAY HOLD (Zone Hold / Defense)
    public static final int OP_4_1 = 6;  // IRON CONSPIRACY (2-Step Chain + HVT + Twist #3)
    public static final int OP_4_2 = 7;  // ORBITAL ARRAY SMASH (Precision Throw x2)
    public static final int OP_5_1 = 8;  // VAULT EXTRACTION (Underground Rescue-Escort)
    public static final int OP_5_2 = 9;  // CORE OVERLOAD (3-Step Chain + Zone Hold)
    public static final int OP_6_1 = 10; // HEAVY SALVAGE DROP (Delivery + Clean)
    public static final int OP_6_2 = 11; // AERIAL ACE HUNT (Combat Hunt + Clean)

    public static final int NUM_SECRETS = 4;
    public static final int SEC_1_DALE_VAULT = 0;     // tx 205..235, ty 16..28
    public static final int SEC_2_PASTURES_CAVE = 1;  // tx 266..315, ty 16..30 (SuperBoulder Lift T2)
    public static final int SEC_3_SUBSTATION = 2;     // tx 0..35, ty 16..26 (CtrlPanel Lift T3 + Module)
    public static final int SEC_4_MEGA_CHASM = 3;     // tx 540..612, ty 14..39 (Casket Lift T4 + Throw/Mod)

    public static final int[] SECRET_RADAR_TILE_X = { 229, 301, 16, 572 };
    private static final int[] SECRET_BEACON_TILE_Y = { 24, 22, 23, 35 };

    public static final int NUM_RELICS = 6;
    public static final int RELIC_0_KINETIC_CLAMP = 0;      // +6% claw throw/slam dmg
    public static final int RELIC_1_CAPACITOR_CELL = 1;     // -6% CD, +8% boost dur
    public static final int RELIC_2_RESONANCE_PRISM = 2;    // +8% physical crystal pickup yield
    public static final int RELIC_3_AEGIS_MATRIX = 3;       // +10 Max HP, -5% hazard/AA dmg
    public static final int RELIC_4_TITANIUM_HULL = 4;      // +12 Max HP (+22 total w/ RELIC_3)
    public static final int RELIC_5_SLIPSTREAM_GYRO = 5;    // +5% speed & chain agility

    public static final int NUM_TWISTS = 5;
    public static final int TWIST_CH2 = 0; // STOLEN ALLOY AMBUSH (2D)
    public static final int TWIST_CH3 = 1; // PHANTOM TRANSPONDER (3C)
    public static final int TWIST_CH4 = 2; // TETHER SEVERED (4B - temp DZ3 jam 40s!)
    public static final int TWIST_CH5 = 3; // REACTOR LOCKDOWN (5D)
    public static final int TWIST_CH6 = 4; // ORBITAL ULTIMATUM (6C)

    public static final int NUM_BP_FRAGS = 15; // 3/tier for T2..T6 (shipIdx 1..5)
    public static final int BP_SALVAGE_CR = 500;
    public static final int BP_DISCOUNT_PCT = 25;

    // Exact locked §8.4 base payouts (direct grantOpsCrystals, zero Fleet Mastery inflation)
    public static final int[] OP_BASE_REWARDS = {
        700, 900,
        1400, 1700,
        2200, 2600,
        3400, 3800,
        4500, 4800,
        5200, 5800
    };
    public static final int[] OP_CLEAN_BONUSES = {
        250, 0,
        350, 0,
        0, 0,
        0, 0,
        0, 0,
        450, 450
    };
    public static final int[] SECRET_REWARDS = { 600, 1400, 2200, 3200 };
    public static final int[] TWIST_REWARDS = { 1200, 1600, 2400, 3000, 3500 };

    // Persistent multi-step completion bits inside opsStepMask
    private static final int STEP_OP41_IRON0_DOWN = 1;
    private static final int STEP_OP52_VESSELS_DONE = 2;
    private static final int STEP_OP52_RING_DONE = 4;

    // Physics / timing thresholds (16.16 FP & ms)
    private static final int THROW_SPEED_MIN_FP = 12 << 16;  // 12.0 m/s precision/heavy throw
    private static final int THROW_SPEED_SEC3_FP = 14 << 16; // 14.0 m/s substation panel overload
    private static final int DROP_MAX_SPEED_FP = 10 << 16;   // < 10.0 m/s or atRest (#345 bounce-safe)
    private static final int OP21_START_MS = 42000;
    private static final int OP21_CHECKPOINT_ADD_MS = 38000;
    private static final int OP21_MAX_MS = 80000;
    private static final int OP32_HOLD_GOAL_MS = 35000;
    private static final int OP32_KILL_ACCEL_MS = 4000;
    private static final int OP52_HOLD_GOAL_MS = 20000;
    private static final int VIP_EXFIL_DWELL_MS = 1500;
    private static final int HVT_LOST_TIMEOUT_MS = 45000;
    private static final int HVT_RED1_TARGET_HITS = 30;
    private static final int HVT_IRON0_TARGET_HITS = 15;
    private static final int SEC3_PANEL_OVERLOAD_MS = 1200;
    private static final int TEASER_ICD_MS = 4000;
    private static final int THROWN_TTL_MS = 4000;

    // Clean Execution slot indices (0=OP_1_1, 1=OP_2_1, 2=OP_6_1, 3=OP_6_2)
    private static final int CLEAN_IDX_OP11 = 0;
    private static final int CLEAN_IDX_OP21 = 1;
    private static final int CLEAN_IDX_OP61 = 2;
    private static final int CLEAN_IDX_OP62 = 3;

    // Isolated atomic persistence constants (ZERO changes to reborn_campaign.bin!)
    private static final String OPS_SAVE_FILE = "reborn_ops.bin";
    private static final String OPS_SAVE_TMP_FILE = "reborn_ops.bin.tmp";
    private static final String OPS_SAVE_BAK_FILE = "reborn_ops.bin.bak";
    private static final String OPS_SAVE_BAK_TMP_FILE = "reborn_ops.bin.bak.tmp";
    private static final int OPS_SAVE_MAGIC = 0x52424F50; // "RBOP"
    private static final int OPS_SAVE_VERSION = 1;

    private static final String OPS_RUNSTATE_FILE = "reborn_ops_runstate.bin";
    private static final String OPS_RUNSTATE_TMP_FILE = "reborn_ops_runstate.bin.tmp";
    private static final int OPS_RUNSTATE_MAGIC = 0x52424F52; // "RBOR"
    private static final int OPS_RUNSTATE_VERSION = 2;

    private static final Object OPS_SAVE_LOCK = new Object();

    // =========================================================================
    // STRICT UNIVERSAL BITMAPFONT ASCII TABLES (PRE-CACHED, ZERO HOT ALLOCS!)
    // =========================================================================

    private static final String[] BP_SHIP_NAMES = {
        "SCOUT", "MUSTAX", "HORNET", "TALONATOR", "XENOCLAW", "SOLARIS-0"
    };

    private static final String[] OP_PAUSE_LINES = {
        "OP 1.1 ROADBLOCK BOWLING - THROW SMASH 3 (T2)",
        "OP 1.2 SIPHON SABOTAGE - THROW AT PLANT (T2)",
        "OP 2.1 CANYON RUNNER - 3-GATE BLITZ (T3)",
        "OP 2.2 ACE GUNSHIP RED-1 - CANYON HVT (T3)",
        "OP 3.1 HOT EXTRACTION - BREAKOUT EXFIL (T4)",
        "OP 3.2 RELAY HOLD - DEFEND TX 800 35S (T4)",
        "OP 4.1 IRON CONSPIRACY - HVT CHAIN (T5)",
        "OP 4.2 ORBITAL ARRAY - THROW 2 AT 1112 (T5)",
        "OP 5.1 VAULT JAILBREAK - EXFIL SKY (T6)",
        "OP 5.2 CORE OVERLOAD - 3-STEP CHAIN (RELIC)",
        "OP 6.1 SKY CATAPULT - HURL SMASH 3 / AIR (T6)",
        "OP 6.2 AERIAL ACE HUNT - OPEN SKY (RELIC)"
    };

    private static final String PAUSE_ALL_OPS_DONE = "SIDE OPS: 12/12 ALL CONTRACTS COMPLETE";

    private static final String[] OP_RADAR_STATIC = {
        "OP 1.1 BOWLING: THROW SMASH 0/3 OR AIR",
        "OP 1.2 SABOTAGE: HURL TANKER INTO PLANT",
        "OP 2.1 BLITZ: HIT GATE A AT TX 468",
        "OP 2.2 HVT RED-1: HUNT CANYON ACE",
        "OP 3.1 BREAKOUT: ABDUCT VIP TX 740-795",
        "OP 3.2 DEFEND RELAY 800: HOLD 0/35S",
        "OP 4.1 HVT IRON-0: CRUSH COMMAND TANK",
        "OP 4.2 ARRAY: HURL 0/2 INTO DISHES 1112",
        "OP 5.1 JAILBREAK: ABDUCT VAULT SCIENTIST",
        "OP 5.2 OVERLOAD: SMASH 0/2 VESSELS",
        "OP 6.1 CATAPULT: HURL SMASH 0/3 OR AIR",
        "OP 6.2 ACE HUNT: 0/3 JETS OR 0/5 AIR"
    };

    private static final String OP31_RADAR_EXFIL = "OP 3.1 HOT EXFIL: FLY 695 - DROP CHASERS";
    private static final String OP51_RADAR_EXFIL = "OP 5.1 JAILBREAK: ASCEND TO SKY TX 1000";

    private static final String[] OP11_RADAR = new String[4];
    private static final String[] OP61_RADAR = new String[4];
    private static final String[] OP21_RADAR_B = new String[81];
    private static final String[] OP21_RADAR_C = new String[81];
    private static final String[] OP32_RADAR = new String[36];
    private static final String[] OP41_RADAR_S2 = new String[3];
    private static final String[] OP42_RADAR = new String[3];
    private static final String[] OP52_RADAR_S1 = new String[3];
    private static final String[] OP52_RADAR_S2 = new String[21];
    private static final String[] OP52_RADAR_S3 = new String[5];
    private static final String[][] OP62_RADAR = new String[4][6];

    private static final String[][] TWIST2_RADAR = new String[31][4];
    private static final String[] TWIST3_RADAR = new String[3];
    private static final String[][] TWIST4_RADAR = new String[41][5];
    private static final String[] TWIST5_RADAR = new String[5];
    private static final String[][] TWIST6_RADAR = new String[26][4];

    private static final String[] BEACON_HOLD35_SUB = new String[36];
    private static final String[] BEACON_HOLD20_SUB = new String[21];
    private static final String[] BEACON_TIME_SUB = new String[81];

    static {
        for (int n = 0; n <= 3; n++) {
            OP11_RADAR[n] = "OP 1.1 BOWLING: THROW SMASH " + n + "/3 OR AIR";
            OP61_RADAR[n] = "OP 6.1 CATAPULT: HURL SMASH " + n + "/3 OR AIR";
        }
        for (int s = 0; s <= 80; s++) {
            OP21_RADAR_B[s] = "OP 2.1 BLITZ: GATE B 542 -> C 616 " + s + "S";
            OP21_RADAR_C[s] = "OP 2.1 BLITZ: FINISH GATE C 616 " + s + "S";
            BEACON_TIME_SUB[s] = s + "S LEFT";
        }
        for (int s = 0; s <= 35; s++) {
            OP32_RADAR[s] = "OP 3.2 DEFEND RELAY 800: HOLD " + s + "/35S";
            BEACON_HOLD35_SUB[s] = "HOLD " + s + "/35S";
        }
        for (int n = 0; n <= 2; n++) {
            OP41_RADAR_S2[n] = "OP 4.1 PURGE: DESTROY " + n + "/2 A51 TANKS";
            OP42_RADAR[n] = "OP 4.2 ARRAY: HURL " + n + "/2 INTO DISHES 1112";
            OP52_RADAR_S1[n] = "OP 5.2 OVERLOAD: SMASH " + n + "/2 VESSELS";
        }
        for (int s = 0; s <= 20; s++) {
            OP52_RADAR_S2[s] = "OP 5.2 OVERLOAD: HOLD CORE 1046 " + s + "/20S";
            BEACON_HOLD20_SUB[s] = "HOLD " + s + "/20S";
        }
        for (int n = 0; n <= 4; n++) {
            OP52_RADAR_S3[n] = "OP 5.2 OVERLOAD: CLEAR " + n + "/4 KEMPY GUARD";
            TWIST5_RADAR[n] = "TWIST CH.5: CLEAR " + n + "/4 KEMPY OR EXTRACT";
        }
        for (int j = 0; j <= 3; j++) {
            for (int a = 0; a <= 5; a++) {
                OP62_RADAR[j][a] = "OP 6.2 ACE HUNT: " + j + "/3 JETS OR " + a + "/5 AIR";
            }
        }
        for (int s = 0; s <= 30; s++) {
            for (int n = 0; n <= 3; n++) {
                TWIST2_RADAR[s][n] = "TWIST CH.2: SURVIVE " + s + "S OR KILL " + n + "/3 ARMY";
            }
        }
        for (int n = 0; n <= 2; n++) {
            TWIST3_RADAR[n] = "TWIST CH.3: DOWN " + n + "/2 AIR OR REACH RADAR";
        }
        for (int s = 0; s <= 40; s++) {
            for (int n = 0; n <= 4; n++) {
                TWIST4_RADAR[s][n] = "TWIST CH.4: DZ3 JAM " + s + "S OR KILL " + n + "/4 A51";
            }
        }
        for (int s = 0; s <= 25; s++) {
            for (int n = 0; n <= 3; n++) {
                TWIST6_RADAR[s][n] = "TWIST CH.6: SURVIVE " + s + "S OR KILL " + n + "/3 WAVE";
            }
        }
    }

    private static final String[] SECRET_TEASER_TOASTS = {
        "VAULT SEALED - WRECK SHACK + USE MODULE",
        "BOULDER TOO HEAVY - NEED LIFT TIER 2",
        "PANEL SHIELDED - NEED TIER 3 + MODULE",
        "VAULT CASKET LOCKED - NEED LIFT TIER 4"
    };

    private static final String[] SECRET_BEACON_SUBS = {
        "SHACK+MOD",
        "NEED LIFT 2",
        "TIER 3+MOD",
        "NEED LIFT 4"
    };

    private static final String[] SECRET_BEACON_TITLES = {
        "SECRET VAULT",
        "SEALED CAVE",
        "SUB-LAB ?",
        "CHASM CASKET"
    };

    // =========================================================================
    // PERSISTENT PER-SLOT STATE (SAVED IN reborn_ops.bin)
    // =========================================================================

    private static volatile boolean loadedOnce = false;
    private static int opsCompletedMask = 0;
    private static int opsDiscoveredMask = 0;
    private static int opsStepMask = 0;
    private static final int[] opsProgress = new int[NUM_OPS];
    private static int op62JetKills = 0;
    private static int secretDiscoveredMask = 0;
    private static int secretClearedMask = 0;
    private static int bpFragMask = 0;
    private static int relicMask = 0;
    private static int twistClearedMask = 0;
    private static int intraRematchFragMask = 0;

    // =========================================================================
    // PER-RUN TRANSIENT STATE (PERSISTED IN reborn_ops_runstate.bin ON CONTINUE)
    // =========================================================================

    private static int runRematchClaimedMask = 0; // 3 bits: Valkyrie(0), Icarus(1), Nightshade(2)
    private static int activeVipOp = -1;          // -1, OP_3_1, or OP_5_1
    private static boolean vipAboard = false;
    private static boolean vipChaseBonusEarned = false;
    private static int vipExfilDwellMs = 0;
    private static int op21GateState = 0;         // 0=Wait A, 1=To B, 2=To C
    private static int op21TimerMs = 0;
    private static int op32HoldMs = 0;
    private static int op52HoldMs = 0;
    private static int activeTwistId = -1;        // -1 or 0..4
    private static int activeTwistTimerMs = 0;
    private static int activeTwistProgress = 0;
    private static final int[] cleanDamageTaken = new int[4];
    private static int cleanFlakHitMask = 0;

    // Runtime-only volatile trackers (zero heap allocations, cleared on new run / Continue)
    private static int lastObservedHealthFp = -1;
    private static int externalDamageFrameGuardMs = 0;
    private static final int[] secretTeaserCdMs = new int[NUM_SECRETS];

    // UID deduplication ring buffers
    private static final int[] actionDedupUids = new int[16];
    private static int actionDedupCursor = 0;
    private static final int[] op42ThrowUids = new int[4];
    private static int op42ThrowUidCount = 0;

    // 8-slot zero-alloc Delivery Cargo tracker (only player-grabbed vehicles count!)
    private static final int CARGO_SLOTS = 8;
    private static final GameObj[] deliveryCargoObjs = new GameObj[CARGO_SLOTS];

    // 8-slot zero-alloc Thrown Object flight monitor (Precision Throw + Heavy Throw Secrets)
    private static final int THROWN_SLOTS = 8;
    private static final GameObj[] thrownObjs = new GameObj[THROWN_SLOTS];
    private static final int[] thrownTtlMs = new int[THROWN_SLOTS];
    private static final int[] thrownSpeedFp = new int[THROWN_SLOTS];
    private static final int[] thrownUids = new int[THROWN_SLOTS];
    private static final int[] thrownCls = new int[THROWN_SLOTS];
    private static int recentFastThrowMs = 0;
    private static int recentFastThrowTileX = -999;
    private static int recentFastThrowTileY = -999;

    // Live Named HVT state (OP_2_2 RED-1 & OP_4_1 Step 1 IRON-0)
    private static GameObj hvtObj = null;
    private static int hvtUid = Integer.MIN_VALUE;
    private static int hvtOpId = -1;
    private static int hvtMaxHits = HVT_RED1_TARGET_HITS;
    private static int hvtLostTimerMs = 0;
    private static int lastEscapedHvtUid = Integer.MIN_VALUE;
    private static int pendingResumeHvtUid = Integer.MIN_VALUE;
    private static int pendingResumeHvtOpId = -1;
    private static final int[] hvtWorldPos = new int[2];

    // SEC_3 Substation Zero active basement engagement state (strict Lift Tier >= 3, zero passive dwell!)
    private static int sec3BasementProgress = 0;
    private static boolean sec3Engaged = false;
    private static int sec3PanelHoldMs = 0;

    // Zero-alloc generalized world beacon cache (max 4 simultaneous markers for CampaignHud)
    private static final int MAX_BEACONS = 4;
    private static int beaconCount = 0;
    private static final int[] beaconTileX = new int[MAX_BEACONS];
    private static final int[] beaconTileY = new int[MAX_BEACONS];
    private static final int[] beaconColor = new int[MAX_BEACONS];
    private static final int[] beaconProgress = new int[MAX_BEACONS];
    private static final String[] beaconTitle = new String[MAX_BEACONS];
    private static final String[] beaconSub = new String[MAX_BEACONS];

    // Zero-alloc cached HUD strings
    private static String cachedRadarOpLine = null;
    private static int cachedRadarOpColor = 0xFF39FF88;
    private static int cachedActiveOpTileX = -1;
    private static String cachedPauseOpLine = OP_PAUSE_LINES[0];
    private static String cachedPauseMetaLine = "SECRETS 0/4 - RELICS 0/6 - BP 0/15";
    private static int lastMetaSec = -1;
    private static int lastMetaRel = -1;
    private static int lastMetaBp = -1;
    private static final int[] tmpFxPos = new int[2];

    private RebornOps() {
    }

    // =========================================================================
    // 1. ISOLATED PER-SLOT ATOMIC PERSISTENCE (reborn_ops.bin + runstate)
    // =========================================================================

    private static String resolveSlotFile(int slot, String baseName) {
        try {
            return CampaignManager.slotFileFor(slot, baseName);
        } catch (Throwable ignore) {
            try {
                return PlatformBridge.getSlotFileName(slot, baseName);
            } catch (Throwable ignore2) {
                return baseName;
            }
        }
    }

    private static String resolveActiveSlotFile(String baseName) {
        int slot = getActiveSlotSafe();
        return resolveSlotFile(slot, baseName);
    }

    private static int getActiveSlotSafe() {
        try {
            return PlatformBridge.getActiveSaveSlot();
        } catch (Throwable ignore) {
            return 0;
        }
    }

    public static boolean hasLiveOpsProgress() {
        if (opsCompletedMask != 0 || opsDiscoveredMask != 0 || opsStepMask != 0
                || op62JetKills > 0 || secretDiscoveredMask != 0 || secretClearedMask != 0
                || bpFragMask != 0 || relicMask != 0 || twistClearedMask != 0
                || intraRematchFragMask != 0) {
            return true;
        }
        for (int i = 0; i < NUM_OPS; i++) {
            if (opsProgress[i] > 0) {
                return true;
            }
        }
        return false;
    }

    public static void load() {
        synchronized (OPS_SAVE_LOCK) {
            Host host = Host.instance;
            if (host == null) {
                resetPersistentInMemory();
                resetRunTransientInMemory();
                loadedOnce = true;
                refreshHudOutputs(260, 8);
                return;
            }
            boolean ok = tryLoadOpsFile(host, resolveActiveSlotFile(OPS_SAVE_FILE));
            if (!ok) {
                ok = tryLoadOpsFile(host, resolveActiveSlotFile(OPS_SAVE_BAK_FILE));
                if (ok) {
                    saveLocked(host);
                }
            }
            if (!ok) {
                // Clean v8 upgrade or fresh empty slot: NEVER dirty disk!
                resetPersistentInMemory();
            }
            resetRunTransientInMemory();
            loadedOnce = true;
            refreshMetaSummaryCache();
            refreshHudOutputs(260, 8);
        }
    }

    public static void save() {
        synchronized (OPS_SAVE_LOCK) {
            Host host = Host.instance;
            if (host == null || !loadedOnce) {
                return;
            }
            int slot = getActiveSlotSafe();
            if (!hasLiveOpsProgress() && !hasOpsFileOnDisk(host, slot)) {
                return; // P1-V4-02: never soil untouched/wiped empty slots!
            }
            saveLocked(host);
        }
    }

    public static void reloadForActiveSlot() {
        synchronized (OPS_SAVE_LOCK) {
            loadedOnce = false;
            resetPersistentInMemory();
            resetRunTransientInMemory();
            load();
        }
    }

    public static void resetOpsData() {
        resetOpsDataToEmpty();
    }

    public static void resetOpsDataToEmpty() {
        synchronized (OPS_SAVE_LOCK) {
            resetPersistentInMemory();
            resetRunTransientInMemory();
            loadedOnce = true;
            Host host = Host.instance;
            if (host != null) {
                deleteFileQuietly(host, resolveActiveSlotFile(OPS_SAVE_FILE));
                deleteFileQuietly(host, resolveActiveSlotFile(OPS_SAVE_TMP_FILE));
                deleteFileQuietly(host, resolveActiveSlotFile(OPS_SAVE_BAK_FILE));
                deleteFileQuietly(host, resolveActiveSlotFile(OPS_SAVE_BAK_TMP_FILE));
                deleteFileQuietly(host, resolveActiveSlotFile(OPS_RUNSTATE_FILE));
                deleteFileQuietly(host, resolveActiveSlotFile(OPS_RUNSTATE_TMP_FILE));
            }
            refreshMetaSummaryCache();
            refreshHudOutputs(260, 8);
        }
    }

    public static void onNewGame() {
        if (!loadedOnce) {
            load();
        }
        deleteRunStateFiles();
        resetRunTransientInMemory();
        refreshMetaSummaryCache();
        refreshHudOutputs(260, 8);
    }

    public static void onGameOver() {
        if (vipAboard) {
            String lossMsg = (activeVipOp == OP_5_1)
                ? "VIP LOST - ABDUCT VAULT STAFF AGAIN"
                : "VIP LOST - ABDUCT NEW VIP IN TOWN";
            showWorldToast(lossMsg, 0xFFFF6644, false);
        }
        deleteRunStateFiles();
        resetRunTransientInMemory();
        save();
    }

    public static void onEndGame() {
        deleteRunStateFiles();
        resetRunTransientInMemory();
        save();
    }

    public static void saveRunState() {
        synchronized (OPS_SAVE_LOCK) {
            Host host = Host.instance;
            if (host == null) {
                return;
            }
            try {
                ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
                DataOutputStream dos = new DataOutputStream(baos);
                dos.writeInt(OPS_RUNSTATE_MAGIC);
                dos.writeInt(OPS_RUNSTATE_VERSION);
                dos.writeInt(runRematchClaimedMask & 0x07);
                dos.writeInt(activeVipOp);
                dos.writeBoolean(vipAboard);
                dos.writeInt(vipExfilDwellMs);
                dos.writeInt(op21GateState);
                dos.writeInt(op21TimerMs);
                dos.writeInt(op32HoldMs);
                dos.writeInt(op52HoldMs);
                dos.writeInt(activeTwistId);
                dos.writeInt(activeTwistTimerMs);
                dos.writeInt(activeTwistProgress);
                for (int i = 0; i < 4; i++) {
                    dos.writeInt(cleanDamageTaken[i]);
                }
                dos.writeInt(cleanFlakHitMask);
                dos.writeInt(hvtUid);
                dos.writeInt(hvtOpId);
                dos.writeInt(lastEscapedHvtUid);
                dos.flush();
                writeAtomicFile(host,
                    resolveActiveSlotFile(OPS_RUNSTATE_FILE),
                    resolveActiveSlotFile(OPS_RUNSTATE_TMP_FILE),
                    baos.toByteArray());
            } catch (Throwable ignore) {
            }
        }
    }

    public static void loadRunState() {
        synchronized (OPS_SAVE_LOCK) {
            if (!loadedOnce) {
                load();
            }
            resetRunTransientInMemory();
            Host host = Host.instance;
            boolean restored = false;
            if (host != null) {
                File f = host.getFileStreamPath(resolveActiveSlotFile(OPS_RUNSTATE_FILE));
                if (f != null && f.exists() && f.length() >= 40) {
                    FileInputStream fis = null;
                    try {
                        fis = new FileInputStream(f);
                        DataInputStream dis = new DataInputStream(fis);
                        int magic = dis.readInt();
                        int ver = dis.readInt();
                        if (magic == OPS_RUNSTATE_MAGIC && (ver == 1 || ver == OPS_RUNSTATE_VERSION)) {
                            runRematchClaimedMask = dis.readInt() & 0x07;
                            int vOp = dis.readInt();
                            boolean vAb = dis.readBoolean();
                            int vDw = dis.readInt();
                            if (vAb && (vOp == OP_3_1 || vOp == OP_5_1) && !isOpCompleted(vOp)) {
                                activeVipOp = vOp;
                                vipAboard = true;
                                vipExfilDwellMs = clampInt(vDw, 0, VIP_EXFIL_DWELL_MS);
                            }
                            int gs = dis.readInt();
                            int gt = dis.readInt();
                            if (!isOpCompleted(OP_2_1) && gs >= 1 && gs <= 2 && gt > 0) {
                                op21GateState = gs;
                                op21TimerMs = clampInt(gt, 1, OP21_MAX_MS);
                            }
                            int rawOp32 = dis.readInt();
                            int rawOp52 = dis.readInt();
                            op32HoldMs = isOpCompleted(OP_3_2) ? 0 : clampInt(rawOp32, 0, OP32_HOLD_GOAL_MS);
                            op52HoldMs = (isOpCompleted(OP_5_2) || (opsStepMask & STEP_OP52_RING_DONE) != 0)
                                ? 0 : clampInt(rawOp52, 0, OP52_HOLD_GOAL_MS);
                            int twId = dis.readInt();
                            int twTm = dis.readInt();
                            int twPr = dis.readInt();
                            if (twId >= 0 && twId < NUM_TWISTS && !isTwistCleared(twId)) {
                                activeTwistId = twId;
                                activeTwistTimerMs = clampInt(twTm, 0, 45000);
                                activeTwistProgress = clampInt(twPr, 0, 10);
                            }
                            for (int i = 0; i < 4; i++) {
                                cleanDamageTaken[i] = clampInt(dis.readInt(), 0, 9999);
                            }
                            cleanFlakHitMask = dis.readInt() & 0x0F;
                            if (ver >= 2) {
                                int rHvtUid = dis.readInt();
                                int rHvtOp = dis.readInt();
                                int rEscUid = dis.readInt();
                                if (rHvtUid != Integer.MIN_VALUE
                                        && (rHvtOp == OP_2_2 || rHvtOp == OP_4_1)
                                        && !isOpCompleted(rHvtOp)) {
                                    pendingResumeHvtUid = rHvtUid;
                                    pendingResumeHvtOpId = rHvtOp;
                                }
                                lastEscapedHvtUid = rEscUid;
                            }
                            restored = true;
                        }
                    } catch (Throwable ignore) {
                        restored = false;
                    } finally {
                        if (fis != null) {
                            try {
                                fis.close();
                            } catch (Throwable ignore) {
                            }
                        }
                    }
                }
            }
            if (!restored) {
                // Anti-exploit Continue floor: missing runstate never resets 1x/run rematches!
                runRematchClaimedMask = 0x07;
            }
            deleteRunStateFiles();
            refreshHudOutputs(260, 8);
        }
    }

    private static void deleteRunStateFiles() {
        synchronized (OPS_SAVE_LOCK) {
            Host host = Host.instance;
            if (host != null) {
                deleteFileQuietly(host, resolveActiveSlotFile(OPS_RUNSTATE_FILE));
                deleteFileQuietly(host, resolveActiveSlotFile(OPS_RUNSTATE_TMP_FILE));
            }
        }
    }

    private static boolean hasOpsFileOnDisk(Host host, int slot) {
        if (host == null) {
            return false;
        }
        try {
            File f1 = host.getFileStreamPath(resolveSlotFile(slot, OPS_SAVE_FILE));
            if (f1 != null && f1.exists() && f1.length() >= 32) {
                return true;
            }
            File f2 = host.getFileStreamPath(resolveSlotFile(slot, OPS_SAVE_BAK_FILE));
            return f2 != null && f2.exists() && f2.length() >= 32;
        } catch (Throwable ignore) {
            return false;
        }
    }

    private static boolean tryLoadOpsFile(Host host, String fileName) {
        File f = host.getFileStreamPath(fileName);
        if (f == null || !f.exists() || f.length() < 32) {
            return false;
        }
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(f);
            DataInputStream dis = new DataInputStream(fis);
            int magic = dis.readInt();
            if (magic != OPS_SAVE_MAGIC) {
                return false;
            }
            int ver = dis.readInt();
            if (ver < 1 || ver > OPS_SAVE_VERSION) {
                return false;
            }
            int cMask = dis.readInt() & 0x0FFF;
            int dMask = dis.readInt() & 0x0FFF;
            int sMask = dis.readInt() & 0x07;
            int[] prog = new int[NUM_OPS];
            for (int i = 0; i < NUM_OPS; i++) {
                prog[i] = clampInt(dis.readInt(), 0, 999);
            }
            int jetKills = clampInt(dis.readInt(), 0, 10);
            int secDisc = dis.readInt() & 0x0F;
            int secClr = dis.readInt() & 0x0F;
            secDisc |= secClr; // Invariant: cleared secret is always discovered
            int fragMask = dis.readInt() & 0x7FFF;
            int relMask = dis.readInt() & 0x3F;
            int twMask = dis.readInt() & 0x1F;
            int remMask = dis.readInt() & 0x07;

            opsCompletedMask = cMask;
            opsDiscoveredMask = dMask | cMask;
            opsStepMask = sMask;
            for (int i = 0; i < NUM_OPS; i++) {
                opsProgress[i] = prog[i];
            }
            op62JetKills = jetKills;
            secretDiscoveredMask = secDisc;
            secretClearedMask = secClr;
            bpFragMask = fragMask;
            relicMask = relMask;
            twistClearedMask = twMask;
            intraRematchFragMask = remMask;
            return true;
        } catch (Throwable ignore) {
            return false;
        } finally {
            if (fis != null) {
                try {
                    fis.close();
                } catch (Throwable ignore) {
                }
            }
        }
    }

    private static void saveLocked(Host host) {
        byte[] payload = serializeOpsPayload();
        if (payload == null) {
            return;
        }
        String primary = resolveActiveSlotFile(OPS_SAVE_FILE);
        String primaryTmp = resolveActiveSlotFile(OPS_SAVE_TMP_FILE);
        if (writeAtomicFile(host, primary, primaryTmp, payload)) {
            writeAtomicFile(host,
                resolveActiveSlotFile(OPS_SAVE_BAK_FILE),
                resolveActiveSlotFile(OPS_SAVE_BAK_TMP_FILE),
                payload);
        }
    }

    private static byte[] serializeOpsPayload() {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
            DataOutputStream dos = new DataOutputStream(baos);
            dos.writeInt(OPS_SAVE_MAGIC);
            dos.writeInt(OPS_SAVE_VERSION);
            dos.writeInt(opsCompletedMask & 0x0FFF);
            dos.writeInt(opsDiscoveredMask & 0x0FFF);
            dos.writeInt(opsStepMask & 0x07);
            for (int i = 0; i < NUM_OPS; i++) {
                dos.writeInt(opsProgress[i]);
            }
            dos.writeInt(op62JetKills);
            dos.writeInt(secretDiscoveredMask & 0x0F);
            dos.writeInt(secretClearedMask & 0x0F);
            dos.writeInt(bpFragMask & 0x7FFF);
            dos.writeInt(relicMask & 0x3F);
            dos.writeInt(twistClearedMask & 0x1F);
            dos.writeInt(intraRematchFragMask & 0x07);
            dos.flush();
            return baos.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    private static boolean writeAtomicFile(Host host, String finalName, String tmpName, byte[] bytes) {
        File tmpFile = host.getFileStreamPath(tmpName);
        File finalFile = host.getFileStreamPath(finalName);
        if (tmpFile == null || finalFile == null) {
            return false;
        }
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(tmpFile, false);
            fos.write(bytes);
            fos.flush();
            FileDescriptor fd = fos.getFD();
            if (fd != null) {
                fd.sync();
            }
            fos.close();
            fos = null;

            if (tmpFile.renameTo(finalFile)) {
                return true;
            }
            if (finalFile.exists()) {
                finalFile.delete();
            }
            if (tmpFile.renameTo(finalFile)) {
                return true;
            }
            fos = new FileOutputStream(finalFile, false);
            fos.write(bytes);
            fos.flush();
            FileDescriptor fd2 = fos.getFD();
            if (fd2 != null) {
                fd2.sync();
            }
            fos.close();
            fos = null;
            tmpFile.delete();
            return true;
        } catch (Throwable t) {
            if (fos != null) {
                try {
                    fos.close();
                } catch (Throwable ignore) {
                }
            }
            try {
                tmpFile.delete();
            } catch (Throwable ignore) {
            }
            return false;
        }
    }

    private static void deleteFileQuietly(Host host, String name) {
        try {
            File f = host.getFileStreamPath(name);
            if (f != null && f.exists()) {
                f.delete();
            }
        } catch (Throwable ignore) {
        }
    }

    private static void resetPersistentInMemory() {
        opsCompletedMask = 0;
        opsDiscoveredMask = 0;
        opsStepMask = 0;
        for (int i = 0; i < NUM_OPS; i++) {
            opsProgress[i] = 0;
        }
        op62JetKills = 0;
        secretDiscoveredMask = 0;
        secretClearedMask = 0;
        bpFragMask = 0;
        relicMask = 0;
        twistClearedMask = 0;
        intraRematchFragMask = 0;
        lastMetaSec = -1;
        lastMetaRel = -1;
        lastMetaBp = -1;
    }

    private static void resetRunTransientInMemory() {
        runRematchClaimedMask = 0;
        activeVipOp = -1;
        vipAboard = false;
        vipChaseBonusEarned = false;
        vipExfilDwellMs = 0;
        op21GateState = 0;
        op21TimerMs = 0;
        op32HoldMs = 0;
        op52HoldMs = 0;
        activeTwistId = -1;
        activeTwistTimerMs = 0;
        activeTwistProgress = 0;
        for (int i = 0; i < 4; i++) {
            cleanDamageTaken[i] = 0;
        }
        cleanFlakHitMask = 0;
        lastObservedHealthFp = -1;
        externalDamageFrameGuardMs = 0;
        for (int i = 0; i < NUM_SECRETS; i++) {
            secretTeaserCdMs[i] = 0;
        }
        actionDedupCursor = 0;
        for (int i = 0; i < actionDedupUids.length; i++) {
            actionDedupUids[i] = Integer.MIN_VALUE;
        }
        op42ThrowUidCount = 0;
        for (int i = 0; i < op42ThrowUids.length; i++) {
            op42ThrowUids[i] = Integer.MIN_VALUE;
        }
        for (int i = 0; i < CARGO_SLOTS; i++) {
            deliveryCargoObjs[i] = null;
        }
        for (int i = 0; i < THROWN_SLOTS; i++) {
            thrownObjs[i] = null;
            thrownTtlMs[i] = 0;
            thrownSpeedFp[i] = 0;
            thrownUids[i] = Integer.MIN_VALUE;
            thrownCls[i] = -1;
        }
        recentFastThrowMs = 0;
        recentFastThrowTileX = -999;
        recentFastThrowTileY = -999;
        clearHvtRuntime();
        lastEscapedHvtUid = Integer.MIN_VALUE;
        pendingResumeHvtUid = Integer.MIN_VALUE;
        pendingResumeHvtOpId = -1;
        sec3BasementProgress = 0;
        sec3Engaged = false;
        sec3PanelHoldMs = 0;
        beaconCount = 0;
    }

    private static void clearHvtRuntime() {
        hvtObj = null;
        hvtUid = Integer.MIN_VALUE;
        hvtOpId = -1;
        hvtMaxHits = 30;
        hvtLostTimerMs = 0;
    }

    // =========================================================================
    // 2. FRAME TICK: OPS, DELIVERY, BLITZ, HOLD, HVT, SECRETS & TWISTS
    // =========================================================================

    public static void processFrame(int playerTileX, int playerTileY, int deltaMs) {
        if (deltaMs < 0) {
            deltaMs = 0;
        } else if (deltaMs > 100) {
            deltaMs = 100;
        }

        // Decrement teaser cooldowns & throw recency timer
        for (int i = 0; i < NUM_SECRETS; i++) {
            if (secretTeaserCdMs[i] > 0) {
                secretTeaserCdMs[i] = secretTeaserCdMs[i] > deltaMs ? secretTeaserCdMs[i] - deltaMs : 0;
            }
        }
        if (recentFastThrowMs > 0) {
            recentFastThrowMs = recentFastThrowMs > deltaMs ? recentFastThrowMs - deltaMs : 0;
        }
        if (externalDamageFrameGuardMs > 0) {
            externalDamageFrameGuardMs = externalDamageFrameGuardMs > deltaMs ? externalDamageFrameGuardMs - deltaMs : 0;
        }

        // Passive player hull damage watermark (captures all damage sources cleanly w/o double-counting!)
        syncPlayerDamageWatermark();

        // 1. Auto-sync Chapter Story Twists (TWIST_CH2..TWIST_CH6)
        checkAndUpdateStoryTwists(playerTileX, playerTileY, deltaMs);

        // 2. Check Op start/discovery triggers (Comms briefings)
        checkOpDiscoveryTriggers(playerTileX, playerTileY);

        // 3. Process active Delivery cargo (OP_1_1 & OP_6_1)
        updateDeliveryCargo();

        // 4. Process in-flight Thrown Objects (OP_1_2, OP_4_2, SEC_2/3/4)
        updateThrownMonitor(deltaMs);

        // 5. Process OP_2_1 3-Gate Timed Blitz
        updateOp21Blitz(playerTileX, playerTileY, deltaMs);

        // 6. Process Named HVTs (OP_2_2 RED-1 & OP_4_1 Step 1 IRON-0)
        updateActiveHvt(playerTileX, playerTileY, deltaMs);

        // 7. Process VIP Extraction Pillars (OP_3_1 & OP_5_1)
        updateVipExtraction(playerTileX, playerTileY, deltaMs);

        // 8. Process Zone Holds (OP_3_2 35s & OP_5_2 Step 2 20s)
        updateZoneHolds(playerTileX, playerTileY, deltaMs);

        // 9. Process 4 Ability-Gated Underground Secrets (Discovery, Teasers & SEC_3 Engaged Panel Overload — ZERO passive dwell!)
        updateSecretDiscoveryAndTeasers(playerTileX, playerTileY, deltaMs);

        // 10. Refresh zero-alloc HUD lines & generalized world beacons
        refreshHudOutputs(playerTileX, playerTileY);
    }

    private static void syncPlayerDamageWatermark() {
        ObjPlayer p = GameLogic.player;
        if (p == null) {
            return;
        }
        int curFp = p.fpHealth;
        if (lastObservedHealthFp > 0 && curFp < lastObservedHealthFp && externalDamageFrameGuardMs <= 0) {
            int lostHp = (lastObservedHealthFp - curFp) >> 16;
            if (lostHp > 0) {
                recordCleanDamageInternal(lostHp);
            }
        }
        lastObservedHealthFp = curFp;
    }

    public static void onPlayerDamageTaken(int hpLost) {
        if (hpLost <= 0) {
            return;
        }
        externalDamageFrameGuardMs = 50;
        if (GameLogic.player != null) {
            lastObservedHealthFp = GameLogic.player.fpHealth;
        }
        recordCleanDamageInternal(hpLost);
    }

    private static void recordCleanDamageInternal(int hpLost) {
        if (hpLost <= 0) {
            return;
        }
        if (isOpDiscovered(OP_1_1) && !isOpCompleted(OP_1_1)) {
            cleanDamageTaken[CLEAN_IDX_OP11] += hpLost;
        }
        if (op21GateState > 0 && !isOpCompleted(OP_2_1)) {
            cleanDamageTaken[CLEAN_IDX_OP21] += hpLost;
        }
        if (isOpDiscovered(OP_6_1) && !isOpCompleted(OP_6_1)) {
            cleanDamageTaken[CLEAN_IDX_OP61] += hpLost;
        }
        if (isOpDiscovered(OP_6_2) && !isOpCompleted(OP_6_2)) {
            cleanDamageTaken[CLEAN_IDX_OP62] += hpLost;
        }
    }

    public static void onHighAltFlakHit() {
        if (op21GateState > 0 && !isOpCompleted(OP_2_1)) {
            cleanFlakHitMask |= (1 << CLEAN_IDX_OP21);
        }
        if (isOpDiscovered(OP_6_2) && !isOpCompleted(OP_6_2)) {
            cleanFlakHitMask |= (1 << CLEAN_IDX_OP62);
        }
    }

    // =========================================================================
    // 3. WORLD ACTION, CLAW, MODULE & BOSS CALLBACKS
    // =========================================================================

    public static void onWorldAction(
            int actionType, int objType, int objClass, int subType,
            int tileX, int tileY, int objUid) {
        if (actionType == 2) {
            return; // Ignore partial damage events
        }

        // Handle HVT destruction BEFORE generic dedup so kill credit never drops
        if (actionType == 3 && hvtObj != null && objUid != Integer.MIN_VALUE && objUid == hvtUid) {
            onActiveHvtKilled();
            return;
        }

        // Check if destroyed object was a fast-thrown projectile (OP_1_2 / OP_4_2 impact)
        if (actionType == 3 && objUid != Integer.MIN_VALUE) {
            checkThrownImpactOnDestroy(objUid, objClass, tileX, tileY);
        }

        // UID dedup ring (16-slot zero-alloc)
        if (objUid != Integer.MIN_VALUE) {
            for (int i = 0; i < actionDedupUids.length; i++) {
                if (actionDedupUids[i] == objUid) {
                    return;
                }
            }
            actionDedupUids[actionDedupCursor] = objUid;
            actionDedupCursor = (actionDedupCursor + 1) % actionDedupUids.length;
        }

        // 1. Story Twist combat counters
        handleTwistWorldAction(actionType, objType, objClass, tileX, tileY);

        // 1b. v9.1 OP_1_1 ROADBLOCK BOWLING: Fast-throw smash 3 targets in Pastures (112..429) OR instant Air Strike!
        if ((actionType == 0 || actionType == 3) && isOpUnlocked(OP_1_1) && !isOpCompleted(OP_1_1)
                && tileX >= 112 && tileX <= 429 && tileY < 16
                && hasRecentFastThrowNear(tileX, tileY, 24)) {
            markOpDiscoveredSilent(OP_1_1);
            boolean airKill = (objClass == 27 || objType == 8);
            if (airKill) {
                opsProgress[OP_1_1] = 3;
                showWorldToast("AIR STRIKE! INSTANT OP CLEAR!", 0xFFFFD25A, true);
                completeOp(OP_1_1, true);
            } else {
                opsProgress[OP_1_1]++;
                if (opsProgress[OP_1_1] >= 3) {
                    boolean clean = (cleanDamageTaken[CLEAN_IDX_OP11] <= 25);
                    completeOp(OP_1_1, clean);
                } else {
                    save();
                    SoundBank.sfxPlay(41, false, 88, 0);
                    showWorldToast("BOWLING SMASH: " + opsProgress[OP_1_1] + "/3", 0xFF39FF88, false);
                }
            }
        }

        // 1c. v9.1 OP_6_1 SKY CATAPULT: Fast-throw smash 3 targets in Area 51 (tx >= 896) OR instant Air Kill!
        if ((actionType == 0 || actionType == 3) && isOpUnlocked(OP_6_1) && !isOpCompleted(OP_6_1)
                && tileX >= 896 && tileY < 16
                && hasRecentFastThrowNear(tileX, tileY, 26)) {
            markOpDiscoveredSilent(OP_6_1);
            boolean airKill = (objClass == 27 || objClass == 31 || objType == 8 || objType == 9);
            if (airKill) {
                opsProgress[OP_6_1] = 3;
                showWorldToast("SKY CATAPULT! INSTANT OP CLEAR!", 0xFFFFD25A, true);
                completeOp(OP_6_1, true);
            } else {
                opsProgress[OP_6_1]++;
                if (opsProgress[OP_6_1] >= 3) {
                    boolean clean = (cleanDamageTaken[CLEAN_IDX_OP61] <= 40);
                    completeOp(OP_6_1, clean);
                } else {
                    save();
                    SoundBank.sfxPlay(41, false, 92, 0);
                    showWorldToast("CATAPULT SMASH: " + opsProgress[OP_6_1] + "/3", 0xFF4DA6FF, false);
                }
            }
        }

        // 1d. v9.1 Hot-Exfil / Jailbreak Combat Chase Bonus while carrying VIP (OP_3_1 / OP_5_1)
        if (vipAboard && !vipChaseBonusEarned && (actionType == 0 || actionType == 3)) {
            if (activeVipOp == OP_3_1 && (isMilitaryOrAir(objType, objClass) || objClass == 12)) {
                vipChaseBonusEarned = true;
                grantOpsCrystalsSafe(250, "CHASE INTERCEPT BONUS: +250 CR", 0xFFFFD25A);
            } else if (activeVipOp == OP_5_1 && (objClass == 22 || isMilitaryOrAir(objType, objClass))) {
                vipChaseBonusEarned = true;
                grantOpsCrystalsSafe(350, "JAILBREAK KILL BONUS: +350 CR", 0xFFFFD25A);
            }
        }

        // 2. OP_3_1 Step 1: Abduct Boom Town VIP (cls 1 or 13 in tx 740..795) -> triggers Kane intercept!
        if (actionType == 1 && isOpUnlocked(OP_3_1) && !isOpCompleted(OP_3_1) && !vipAboard) {
            if ((objClass == 1 || objClass == 13) && tileX >= 740 && tileX <= 795 && tileY < 16) {
                markOpDiscoveredSilent(OP_3_1);
                vipAboard = true;
                vipChaseBonusEarned = false;
                activeVipOp = OP_3_1;
                vipExfilDwellMs = 0;
                SoundBank.sfxPlay(41, false, 95, 0);
                showWorldToast("HOT EXFIL - DROP CHASERS & FLY TO 695", 0xFF39FF88, false);
                enqueueComms(
                    CommsDialogUI.SPEAKER_KANE,
                    "DEFECTOR IN THAT SAUCER! ALL UNITS INTERCEPT BEFORE 695!",
                    "DALE: SMASH ANY CHASER FOR BONUS CR AND FASTER EXFIL!",
                    6400, true);
            }
        }

        // 3. OP_3_2: +4s upload boost on air/military kill in Boom Town / Radar while active
        if ((actionType == 0 || actionType == 3) && isOpUnlocked(OP_3_2) && !isOpCompleted(OP_3_2)
                && isOpDiscovered(OP_3_2) && tileX >= 716 && tileX <= 895 && tileY < 16) {
            if (isMilitaryOrAir(objType, objClass)) {
                op32HoldMs += OP32_KILL_ACCEL_MS;
                showWorldToast("+4S RELAY UPLOAD BOOST", 0xFF39FF88, false);
                if (op32HoldMs >= OP32_HOLD_GOAL_MS) {
                    completeOp(OP_3_2, false);
                }
            }
        }

        // 4. OP_4_1 Step 2: Destroy 2 Area 51 Tanks / Elite Tanks (cls 14)
        if (actionType == 3 && isOpUnlocked(OP_4_1) && !isOpCompleted(OP_4_1)
                && (opsStepMask & STEP_OP41_IRON0_DOWN) != 0) {
            if (objClass == 14 && tileX >= 980 && tileY < 16) {
                opsProgress[OP_4_1]++;
                if (opsProgress[OP_4_1] >= 2) {
                    completeOp(OP_4_1, false);
                } else {
                    save();
                    showWorldToast("A51 TANKS PURGED: " + opsProgress[OP_4_1] + "/2", 0xFFFFD25A, false);
                }
            }
        }

        // 5. OP_5_1 Step 1: Abduct Deep Vault Scientist / Politician (cls 23 or 17, ty >= 16) -> Jailbreak!
        if (actionType == 1 && isOpUnlocked(OP_5_1) && !isOpCompleted(OP_5_1) && !vipAboard) {
            if ((objClass == 23 || objClass == 17) && tileX >= 990 && tileY >= 16) {
                markOpDiscoveredSilent(OP_5_1);
                vipAboard = true;
                vipChaseBonusEarned = false;
                activeVipOp = OP_5_1;
                vipExfilDwellMs = 0;
                SoundBank.sfxPlay(41, false, 95, 0);
                showWorldToast("VAULT JAILBREAK - ASCEND SHAFT TO TX 1000", 0xFF38E8FF, false);
                enqueueComms(
                    CommsDialogUI.SPEAKER_ARCHON,
                    "CIPHER BEARER ABOARD! BREAK THROUGH THE SHAFT GUARDS!",
                    "DROP ANY KEMPY GUARD FOR BONUS CR AND REACH OPEN SKY 1000!",
                    6400, true);
            }
        }

        // 6. OP_5_2 Step 1 (2 Reactor Vessels cls 3 sub 35) & Step 3 (4 Kempy Commandos cls 22)
        if (isOpUnlocked(OP_5_2) && !isOpCompleted(OP_5_2) && tileX >= 990 && tileY >= 16) {
            if ((opsStepMask & STEP_OP52_VESSELS_DONE) == 0) {
                if (actionType == 3 && objClass == 3 && subType == 35) {
                    markOpDiscoveredSilent(OP_5_2);
                    advanceOp52VesselProgress();
                }
            } else if ((opsStepMask & STEP_OP52_RING_DONE) != 0) {
                if ((actionType == 0 || actionType == 1 || actionType == 3) && objClass == 22) {
                    opsProgress[OP_5_2]++;
                    if (opsProgress[OP_5_2] >= 4) {
                        completeOp(OP_5_2, false);
                    } else {
                        save();
                        showWorldToast("VAULT GUARD CLEARED: " + opsProgress[OP_5_2] + "/4", 0xFFFF6644, false);
                    }
                }
            }
        }

        // 7. OP_6_2: Aerial Ace Hunt (3 Fighter Jets cls 31 OR 5 Air cls 31/27 in tx >= 716, ty < 14)
        if (actionType == 3 && isOpUnlocked(OP_6_2) && !isOpCompleted(OP_6_2)
                && tileX >= 716 && tileY < 14) {
            boolean isJet = (objClass == 31 || objType == 9);
            boolean isHeli = (objClass == 27 || objType == 8);
            if (isJet || isHeli) {
                markOpDiscoveredSilent(OP_6_2);
                opsProgress[OP_6_2]++;
                if (isJet) {
                    op62JetKills++;
                }
                if (op62JetKills >= 3 || opsProgress[OP_6_2] >= 5) {
                    boolean clean = ((cleanFlakHitMask & (1 << CLEAN_IDX_OP62)) == 0)
                        && (cleanDamageTaken[CLEAN_IDX_OP62] <= 50);
                    completeOp(OP_6_2, clean);
                } else {
                    save();
                }
            }
        }

        // 8. Ability-Gated Underground Secrets world-action hooks (STRICT gates — zero dwell bypass!)
        // SEC_1: Shack wrecked + whip/throw kill (>= 12 m/s) on Vault Spy (cls 22 at tx 205..235, ty >= 20)
        if (!isSecretCleared(SEC_1_DALE_VAULT) && isRadioShackWrecked()
                && (actionType == 0 || actionType == 3) && objClass == 22
                && tileX >= 205 && tileX <= 235 && tileY >= 20) {
            if (hasRecentFastThrowNear(tileX, tileY, 24)) {
                completeSecret(SEC_1_DALE_VAULT);
            }
        }
        // SEC_2: Lift Tier >= 2 physically smashing SuperBoulder (cls 3 sub 34) in Pastures Deep Cavern
        if (!isSecretCleared(SEC_2_PASTURES_CAVE) && actionType == 3
                && objClass == 3 && subType == 34
                && tileX >= 266 && tileX <= 315 && tileY >= 16) {
            if (safeGetEffectiveClawLiftTier() >= 2) {
                completeSecret(SEC_2_PASTURES_CAVE);
            }
        }
        // SEC_3: Lift Tier >= 3 destroying A51ControlPanel (cls 2 sub 35..37) OR sweeping 2 basement guards/scientists (cls 12/13/22/23) in Substation Zero!
        if (!isSecretCleared(SEC_3_SUBSTATION) && tileX >= 0 && tileX <= 35 && tileY >= 16) {
            if (actionType == 3 && objClass == 2 && (subType == 35 || subType == 36 || subType == 37)) {
                if (safeGetEffectiveClawLiftTier() >= 3) {
                    completeSecret(SEC_3_SUBSTATION);
                } else {
                    triggerSecretTeaser(SEC_3_SUBSTATION);
                }
            } else if ((actionType == 0 || actionType == 1 || actionType == 3)
                    && tileY >= 20
                    && (objClass == 12 || objClass == 13 || objClass == 22 || objClass == 23)) {
                if (safeGetEffectiveClawLiftTier() >= 3) {
                    discoverSecret(SEC_3_SUBSTATION);
                    sec3Engaged = true;
                    sec3BasementProgress++;
                    if (sec3BasementProgress >= 2) {
                        completeSecret(SEC_3_SUBSTATION);
                    } else {
                        SoundBank.sfxPlay(41, false, 90, 0);
                        showWorldToast("SUBSTATION SECURITY: 1/2 CLEARED", 0xFFFFD25A, false);
                    }
                } else {
                    triggerSecretTeaser(SEC_3_SUBSTATION);
                }
            }
        }
    }

    public static void onClawGrab(GameObj obj) {
        if (obj == null || obj.deleted) {
            return;
        }
        // Track grabbed Delivery cargo (OP_1_1 & OP_6_1) so only player-hauled vehicles count
        if (obj.objClass == 3 || obj.objClass == 8 || obj.objClass == 14) {
            trackDeliveryCargo(obj);
        }

        // SEC_2: Strict Lift Tier >= 2 physically lifting SuperBoulder (cls 3 sub 34) at (301, 22)!
        if (!isSecretCleared(SEC_2_PASTURES_CAVE) && obj.objClass == 3 && obj.subType == 34
                && obj.fpPos != null) {
            int tx = TiledLevel.worldToTileX(obj.fpPos[0]);
            int ty = obj.fpPos[1] >> 20;
            if (tx >= 266 && tx <= 315 && ty >= 16) {
                if (safeGetEffectiveClawLiftTier() >= 2) {
                    completeSecret(SEC_2_PASTURES_CAVE);
                } else {
                    triggerSecretTeaser(SEC_2_PASTURES_CAVE);
                }
            }
        }
    }

    public static void onClawRelease(GameObj obj) {
        if (obj == null) {
            return;
        }
        int spd = (obj.fpVel != null) ? VecMath.len2d(obj.fpVel) : 0;
        onClawRelease(obj, spd);
    }

    public static void onClawRelease(GameObj obj, int speedFp) {
        if (obj == null || obj.deleted) {
            return;
        }
        if (obj.objClass == 3 || obj.objClass == 8 || obj.objClass == 14) {
            trackDeliveryCargo(obj);
        }
        if (speedFp >= THROW_SPEED_MIN_FP) {
            trackThrownObj(obj, speedFp);
            if (obj.fpPos != null) {
                int tx = TiledLevel.worldToTileX(obj.fpPos[0]);
                int ty = obj.fpPos[1] >> 20;
                recentFastThrowMs = 2500;
                recentFastThrowTileX = tx;
                recentFastThrowTileY = ty;

                // OP_5_2 Step 1: hurling a Deep Vault Reactor Vessel (cls 3 sub 35) >= 12 m/s counts (UID-deduped)!
                if (isOpUnlocked(OP_5_2) && !isOpCompleted(OP_5_2)
                        && (opsStepMask & STEP_OP52_VESSELS_DONE) == 0
                        && obj.objClass == 3 && obj.subType == 35
                        && tx >= 990 && ty >= 16) {
                    if (markAndCheckNewActionUid(obj.uid)) {
                        markOpDiscoveredSilent(OP_5_2);
                        advanceOp52VesselProgress();
                    }
                }

                // Immediate zone check if released directly inside target box
                checkThrownAtCoords(obj.uid, obj.objClass, tx, ty, speedFp);
            }
        }
    }

    public static void onModuleImpact(int[] fpPos, int fpRadius, int shipIdx) {
        if (fpPos == null || fpPos.length < 2) {
            return;
        }
        onModuleImpact(fpPos[0], fpPos[1], fpRadius, shipIdx);
    }

    public static void onModuleImpact(int fpWorldX, int fpWorldY, int fpRadius, int shipIdx) {
        int tx = TiledLevel.worldToTileX(fpWorldX);
        int ty = fpWorldY >> 20;
        int radTiles = (fpRadius > 0) ? ((fpRadius >> 20) + 1) : 2;
        if (radTiles > 6) {
            radTiles = 6;
        }
        int liftTier = safeGetEffectiveClawLiftTier();

        // SEC_1: Requires Dale's Shack wrecked + ANY Tactical Module impact INSIDE Dale's Vault (205..235, ty >= 18)
        if (!isSecretCleared(SEC_1_DALE_VAULT)
                && tx >= (205 - radTiles) && tx <= (235 + radTiles) && ty >= 18) {
            if (isRadioShackWrecked()) {
                completeSecret(SEC_1_DALE_VAULT);
            } else {
                triggerSecretTeaser(SEC_1_DALE_VAULT);
            }
        }

        // SEC_2: Post-smash fallback strictly requiring Lift Tier >= 2 + Module INSIDE Pastures Cave (301, 22)
        if (!isSecretCleared(SEC_2_PASTURES_CAVE)
                && absInt(tx - 301) <= (10 + radTiles) && ty >= 18 && ty <= 30) {
            if (liftTier >= 2) {
                completeSecret(SEC_2_PASTURES_CAVE);
            } else {
                triggerSecretTeaser(SEC_2_PASTURES_CAVE);
            }
        }

        // SEC_3: Strictly requires Lift Tier >= 3 + Module impact <= 10t INSIDE Substation Zero (16, 23)!
        if (!isSecretCleared(SEC_3_SUBSTATION)
                && absInt(tx - 16) <= (10 + radTiles) && ty >= 18 && ty <= 28) {
            if (liftTier >= 3) {
                completeSecret(SEC_3_SUBSTATION);
            } else {
                triggerSecretTeaser(SEC_3_SUBSTATION);
            }
        }

        // SEC_4: Strictly requires Lift Tier >= 4 + Module impact deep in Chasm Casket (545..590, ty >= 27)!
        if (!isSecretCleared(SEC_4_MEGA_CHASM)
                && tx >= (545 - radTiles) && tx <= (590 + radTiles) && ty >= 27) {
            if (liftTier >= 4) {
                completeSecret(SEC_4_MEGA_CHASM);
            } else {
                triggerSecretTeaser(SEC_4_MEGA_CHASM);
            }
        }
    }

    public static void onStaticBlackRelicCollected(int tileX, int tileY) {
        // Discovers SEC_4 if player grabbed an Iron Canyon Black Relic early; NEVER bypasses Lift Tier 4 gate!
        if (tileX >= 540 && tileX <= 612 && tileY >= 24) {
            discoverSecret(SEC_4_MEGA_CHASM);
        }
    }

    public static void onStageCleared(int completedStage) {
        onStageTransition(completedStage, completedStage + 1);
    }

    public static void onStageTransition(int completedStage, int newStage) {
        if (newStage == CampaignManager.STAGE_2D) {
            tryStartTwist(TWIST_CH2);
        } else if (newStage == CampaignManager.STAGE_3C) {
            tryStartTwist(TWIST_CH3);
        } else if (newStage == CampaignManager.STAGE_4B) {
            tryStartTwist(TWIST_CH4);
        } else if (newStage == CampaignManager.STAGE_5D) {
            tryStartTwist(TWIST_CH5);
        } else if (newStage == CampaignManager.STAGE_6C) {
            tryStartTwist(TWIST_CH6);
        } else if (completedStage == CampaignManager.STAGE_5D && activeTwistId == TWIST_CH5) {
            // President Hale extracted -> auto-clears Reactor Lockdown twist cleanly!
            completeTwist(TWIST_CH5);
        }
    }

    public static void onBossDefeated(int bossId, boolean isRematch) {
        if (!isRematch || bossId < 0 || bossId > 2) {
            return;
        }
        if (CampaignManager.getChapter() >= CampaignManager.CH_COMPLETE_MASTERY) {
            return;
        }
        // Hard 1x/run intra-campaign rematch cap (persisted across Continue in reborn_ops_runstate.bin!)
        runRematchClaimedMask |= (1 << bossId);

        int remBit = 1 << bossId;
        if ((intraRematchFragMask & remBit) == 0) {
            intraRematchFragMask |= remBit;
            if (bossId == CampaignManager.BOSS_VALKYRIE) {
                awardBlueprintFragment(8, 3, "REMATCH WIN: TALONATOR");
                enqueueComms(
                    CommsDialogUI.SPEAKER_VANCE,
                    "REBOOTED VALKYRIE SCRAPPED! HEAVY LIFTER CORE EXTRACTED!",
                    "TALONATOR BLUEPRINT FRAGMENT EXTRACTED FROM WRECK!",
                    5200, true);
            } else if (bossId == CampaignManager.BOSS_ICARUS) {
                awardBlueprintFragment(11, 4, "REMATCH WIN: XENOCLAW");
                enqueueComms(
                    CommsDialogUI.SPEAKER_VANCE,
                    "CLEAN FLYING, UNIT-09! SENDING ARMADA STEALTH LOGS NOW.",
                    "XENOCLAW BLUEPRINT FRAGMENT LOGGED FROM ARMADA DATA!",
                    5200, true);
            } else if (bossId == CampaignManager.BOSS_NIGHTSHADE) {
                awardBlueprintFragment(14, 5, "REMATCH WIN: SOLARIS-0");
                enqueueComms(
                    CommsDialogUI.SPEAKER_ARCHON,
                    "VEX'S SECOND ASSASSIN IS ASH. ITS CIPHER KEY IS YOURS.",
                    "SOLARIS-0 BLUEPRINT FRAGMENT DECRYPTED FROM WRECK!",
                    5200, true);
            }
            save();
            refreshMetaSummaryCache();
        }
    }

    // =========================================================================
    // 4. INTRA-CAMPAIGN BOSS REMATCHES & STORY TWISTS QUERIES
    // =========================================================================

    public static boolean canTriggerIntraRematch(int bossId) {
        if (bossId < 0 || bossId > 2) {
            return false;
        }
        int ch = CampaignManager.getChapter();
        if (ch >= CampaignManager.CH_COMPLETE_MASTERY) {
            return false;
        }
        if (!CampaignManager.isBossDefeated(bossId)) {
            return false;
        }
        // Valkyrie (0) -> Ch.3+ (2); Icarus (1) -> Ch.4+ (3); Nightshade (2) -> Ch.5+ (4)
        if (ch < (bossId + 2)) {
            return false;
        }
        if ((runRematchClaimedMask & (1 << bossId)) != 0) {
            return false;
        }
        if (activeTwistId >= 0 || vipAboard || op21GateState > 0) {
            return false;
        }
        // Strictly suppress Nightshade rematch during surface story stages 5A, 6A, 6B, 6C (#327 / §5.1)!
        if (bossId == CampaignManager.BOSS_NIGHTSHADE) {
            int st = CampaignManager.getStageIndex();
            if (st == CampaignManager.STAGE_5A || st == CampaignManager.STAGE_6A
                    || st == CampaignManager.STAGE_6B || st == CampaignManager.STAGE_6C) {
                return false;
            }
        }
        return true;
    }

    public static boolean isIntraRematchClaimedThisRun(int bossId) {
        if (bossId < 0 || bossId > 2) {
            return false;
        }
        return (runRematchClaimedMask & (1 << bossId)) != 0;
    }

    public static boolean isIntraRematchAvailableInChapter() {
        return canTriggerIntraRematch(0) || canTriggerIntraRematch(1) || canTriggerIntraRematch(2);
    }

    public static int getIntraRematchFragMask() {
        return intraRematchFragMask;
    }

    public static boolean isTwistActive() {
        return activeTwistId >= 0;
    }

    public static int getActiveTwistId() {
        return activeTwistId;
    }

    public static boolean isTwistCleared(int twistId) {
        if (twistId < 0 || twistId >= NUM_TWISTS) {
            return false;
        }
        return (twistClearedMask & (1 << twistId)) != 0;
    }

    public static boolean isDropZone3JammedByTwist() {
        return activeTwistId == TWIST_CH4 && activeTwistTimerMs > 0;
    }

    public static int getActiveTwistDifficultyBoostFP() {
        if (activeTwistId == TWIST_CH2 || activeTwistId == TWIST_CH4
                || activeTwistId == TWIST_CH5 || activeTwistId == TWIST_CH6) {
            return 13107; // +0.20 alert surge
        }
        if (vipAboard && activeVipOp == OP_3_1) {
            return 9830; // +0.15 Kane alert during Boom Town VIP exfil
        }
        return 0;
    }

    public static int getExtraDifficultyOffsetFP() {
        return getActiveTwistDifficultyBoostFP();
    }

    public static String getActiveTwistRadarLine() {
        return (activeTwistId >= 0) ? cachedRadarOpLine : null;
    }

    // =========================================================================
    // 5. BLUEPRINT FRAGMENTS (3/TIER -> -25%) & 6 MINOR RELICS GETTERS
    // =========================================================================

    public static int getBlueprintFragments(int shipIdx) {
        if (shipIdx < 1 || shipIdx > 5) {
            return 0;
        }
        int baseBit = (shipIdx - 1) * 3;
        int sub = (bpFragMask >> baseBit) & 0x07;
        return popcount3(sub);
    }

    public static int getBlueprintFragCount(int shipIdx) {
        return getBlueprintFragments(shipIdx);
    }

    public static int getBlueprintDiscountPct(int shipIdx) {
        return (getBlueprintFragments(shipIdx) >= 3) ? BP_DISCOUNT_PCT : 0;
    }

    public static int getTotalBlueprintFragments() {
        return popcountInt(bpFragMask & 0x7FFF);
    }

    public static int getBlueprintFragMask() {
        return bpFragMask & 0x7FFF;
    }

    public static int getRelicMask() {
        return relicMask & 0x3F;
    }

    public static int getRelicCount() {
        return popcountInt(relicMask & 0x3F);
    }

    public static boolean hasRelic(int relicId) {
        if (relicId < 0 || relicId >= NUM_RELICS) {
            return false;
        }
        return (relicMask & (1 << relicId)) != 0;
    }

    public static int getRelicBonusMaxHp() {
        int bonus = 0;
        if (hasRelic(RELIC_3_AEGIS_MATRIX)) {
            bonus += 10;
        }
        if (hasRelic(RELIC_4_TITANIUM_HULL)) {
            bonus += 12;
        }
        return bonus; // Max +22 HP (Solaris-0 ceiling 480 HP)
    }

    public static int getRelicHazardResistancePct() {
        return hasRelic(RELIC_3_AEGIS_MATRIX) ? 5 : 0;
    }

    public static int getRelicCooldownReductionPct() {
        return hasRelic(RELIC_1_CAPACITOR_CELL) ? 6 : 0;
    }

    public static int getRelicBoostDurationBonusPct() {
        return hasRelic(RELIC_1_CAPACITOR_CELL) ? 8 : 0;
    }

    public static int getRelicThrowDamageBonusPct() {
        return hasRelic(RELIC_0_KINETIC_CLAMP) ? 6 : 0;
    }

    public static int getRelicCrystalBonusPct() {
        return hasRelic(RELIC_2_RESONANCE_PRISM) ? 8 : 0;
    }

    public static int getRelicSpeedBonusPct() {
        return hasRelic(RELIC_5_SLIPSTREAM_GYRO) ? 5 : 0;
    }

    // =========================================================================
    // 6. ZERO-ALLOC HUD, GENERALIZED WORLD BEACON, HVT & SECRET GETTERS
    // =========================================================================

    public static boolean isOpCompleted(int opId) {
        if (opId < 0 || opId >= NUM_OPS) {
            return false;
        }
        return (opsCompletedMask & (1 << opId)) != 0;
    }

    public static boolean isOpDiscovered(int opId) {
        if (opId < 0 || opId >= NUM_OPS) {
            return false;
        }
        return (opsDiscoveredMask & (1 << opId)) != 0;
    }

    public static boolean isOpUnlocked(int opId) {
        if (opId < 0 || opId >= NUM_OPS) {
            return false;
        }
        int opCh = opId >> 1;
        int curCh = CampaignManager.getChapter();
        if (curCh > opCh) {
            return true;
        }
        if (curCh < opCh) {
            return false;
        }
        if ((opId & 1) == 0) {
            return true;
        }
        return isOpCompleted(opId - 1);
    }

    public static int getCompletedOpsCount() {
        return popcountInt(opsCompletedMask & 0x0FFF);
    }

    public static int getOpProgress(int opId) {
        if (opId < 0 || opId >= NUM_OPS) {
            return 0;
        }
        return opsProgress[opId];
    }

    public static int getSecretCount() {
        return NUM_SECRETS;
    }

    public static int getClearedSecretCount() {
        return popcountInt(secretClearedMask & 0x0F);
    }

    public static int getSecretRadarTileX(int idx) {
        if (idx < 0 || idx >= NUM_SECRETS) {
            return -1;
        }
        return SECRET_RADAR_TILE_X[idx];
    }

    public static boolean isSecretDiscovered(int idx) {
        if (idx < 0 || idx >= NUM_SECRETS) {
            return false;
        }
        return (secretDiscoveredMask & (1 << idx)) != 0;
    }

    public static boolean isSecretCleared(int idx) {
        if (idx < 0 || idx >= NUM_SECRETS) {
            return false;
        }
        return (secretClearedMask & (1 << idx)) != 0;
    }

    public static String getRadarOpLine() {
        return cachedRadarOpLine;
    }

    public static int getRadarOpColor() {
        return cachedRadarOpColor;
    }

    public static int getActiveOpTargetTileX() {
        return cachedActiveOpTileX;
    }

    public static String getPauseOpLine() {
        return cachedPauseOpLine;
    }

    public static String getPauseMetaSummaryLine() {
        refreshMetaSummaryCache();
        return cachedPauseMetaLine;
    }

    public static int getBeaconCount() {
        return beaconCount;
    }

    public static int getBeaconTileX(int idx) {
        return (idx >= 0 && idx < beaconCount) ? beaconTileX[idx] : -1;
    }

    public static int getBeaconTileY(int idx) {
        return (idx >= 0 && idx < beaconCount) ? beaconTileY[idx] : 8;
    }

    public static int getBeaconColor(int idx) {
        return (idx >= 0 && idx < beaconCount) ? beaconColor[idx] : 0xFF39FF88;
    }

    public static int getBeaconProgressPct(int idx) {
        return (idx >= 0 && idx < beaconCount) ? beaconProgress[idx] : -1;
    }

    public static String getBeaconTitle(int idx) {
        return (idx >= 0 && idx < beaconCount) ? beaconTitle[idx] : "";
    }

    public static String getBeaconSubLabel(int idx) {
        return (idx >= 0 && idx < beaconCount) ? beaconSub[idx] : "";
    }

    public static String getBeaconSubtitle(int idx) {
        return getBeaconSubLabel(idx);
    }

    public static boolean hasActiveHvt() {
        return hvtObj != null && !hvtObj.deleted && hvtOpId >= 0;
    }

    public static int[] getHvtWorldPos() {
        if (!hasActiveHvt()) {
            return null;
        }
        return hvtWorldPos;
    }

    public static boolean getHvtWorldPos(int[] outFpXY) {
        if (!hasActiveHvt() || outFpXY == null || outFpXY.length < 2) {
            return false;
        }
        outFpXY[0] = hvtWorldPos[0];
        outFpXY[1] = hvtWorldPos[1];
        return true;
    }

    public static String getHvtLabel() {
        if (hvtOpId == OP_4_1) {
            return "HVT IRON-0";
        }
        return "HVT RED-1";
    }

    public static int getHvtHpPct() {
        if (!hasActiveHvt() || hvtMaxHits <= 0) {
            return 0;
        }
        int rem = hvtObj.numHitsToDestroy - hvtObj.numDamageHits;
        if (rem < 0) {
            rem = 0;
        }
        int pct = (rem * 100) / hvtMaxHits;
        return clampInt(pct, 0, 100);
    }

    public static int getHvtColor() {
        return (hvtOpId == OP_4_1) ? 0xFFFFD25A : 0xFFFF3344;
    }

    // =========================================================================
    // INTERNAL OP MECHANIC HANDLERS
    // =========================================================================

    private static void checkOpDiscoveryTriggers(int ptx, int pty) {
        if (isOpUnlocked(OP_1_1) && !isOpDiscovered(OP_1_1) && ptx >= 150 && ptx <= 350 && pty < 16) {
            discoverOpWithBriefing(OP_1_1);
        }
        if (isOpUnlocked(OP_1_2) && !isOpDiscovered(OP_1_2) && ptx <= 111 && pty < 16) {
            discoverOpWithBriefing(OP_1_2);
        }
        if (isOpUnlocked(OP_2_1) && !isOpDiscovered(OP_2_1) && ptx >= 430 && ptx <= 715 && pty < 16) {
            discoverOpWithBriefing(OP_2_1);
        }
        if (isOpUnlocked(OP_2_2) && !isOpDiscovered(OP_2_2) && ptx >= 460 && ptx <= 690 && pty < 16) {
            discoverOpWithBriefing(OP_2_2);
        }
        if (isOpUnlocked(OP_3_1) && !isOpDiscovered(OP_3_1) && ptx >= 716 && pty < 16) {
            discoverOpWithBriefing(OP_3_1);
        }
        if (isOpUnlocked(OP_3_2) && !isOpDiscovered(OP_3_2) && ptx >= 740 && ptx <= 840 && pty < 16) {
            discoverOpWithBriefing(OP_3_2);
        }
        if (isOpUnlocked(OP_4_1) && !isOpDiscovered(OP_4_1) && ptx >= 900 && pty < 16) {
            discoverOpWithBriefing(OP_4_1);
        }
        if (isOpUnlocked(OP_4_2) && !isOpDiscovered(OP_4_2) && ptx >= 896 && pty < 16) {
            discoverOpWithBriefing(OP_4_2);
        }
        if (isOpUnlocked(OP_5_1) && !isOpDiscovered(OP_5_1) && ptx >= 990 && pty >= 16) {
            discoverOpWithBriefing(OP_5_1);
        }
        if (isOpUnlocked(OP_5_2) && !isOpDiscovered(OP_5_2) && ptx >= 990 && pty >= 16) {
            discoverOpWithBriefing(OP_5_2);
        }
        if (isOpUnlocked(OP_6_1) && !isOpDiscovered(OP_6_1) && ptx >= 896 && pty < 16) {
            discoverOpWithBriefing(OP_6_1);
        }
        if (isOpUnlocked(OP_6_2) && !isOpDiscovered(OP_6_2) && ptx >= 716 && pty < 14) {
            discoverOpWithBriefing(OP_6_2);
        }
    }

    private static void markOpDiscoveredSilent(int opId) {
        if (opId >= 0 && opId < NUM_OPS) {
            opsDiscoveredMask |= (1 << opId);
        }
    }

    private static void discoverOpWithBriefing(int opId) {
        if (opId < 0 || opId >= NUM_OPS) {
            return;
        }
        opsDiscoveredMask |= (1 << opId);
        if (opId == OP_1_1) {
            cleanDamageTaken[CLEAN_IDX_OP11] = 0;
            enqueueComms(CommsDialogUI.SPEAKER_DALE,
                "51.9 FM AMBUSH! COPS SEALED THE PASTURES ROAD BY MY SHACK!",
                "HURL CARS OR COWS TO SMASH 3 TARGETS - AIR KILL WINS INSTANTLY!",
                6400, false);
        } else if (opId == OP_1_2) {
            enqueueComms(CommsDialogUI.SPEAKER_VEX,
                "ANOMALOUS POWER SPIKE AT THE WESTERN PLANT, UNIT-09.",
                "HURL A FUEL TRUCK OR OIL DRUM INTO THEIR TOWER RELAY!",
                5200, false);
        } else if (opId == OP_2_1) {
            enqueueComms(CommsDialogUI.SPEAKER_DALE,
                "51.9 FM DARE! RACE KANE'S CANYON GAUNTLET GATE TO GATE!",
                "HIT TX 468, TAG CHECKPOINT 542, THEN PUNCH FINISH 616!",
                5200, false);
        } else if (opId == OP_2_2) {
            enqueueComms(CommsDialogUI.SPEAKER_KANE,
                "RED-1 LAUNCHED! SHOW THAT ALIEN REAL CANYON AIRPOWER!",
                "ARMORED GUNSHIP ON INTERCEPT - NO MERCY OVER RED ROCK!",
                5000, false);
        } else if (opId == OP_3_1) {
            enqueueComms(CommsDialogUI.SPEAKER_DALE,
                "51.9 FM SCOOP! A MERIDIAN DEFECTOR IS HIDING IN TOWN!",
                "BEAM UP A BOOM TOWN VIP AND HAUL THEM TO EXFIL TX 695!",
                5200, false);
        } else if (opId == OP_3_2) {
            enqueueComms(CommsDialogUI.SPEAKER_DALE,
                "BOUNCED MY PIRATE JAMMER TO BOOM TOWN RELAY TILE 800!",
                "HOLD THAT RING 35 SECONDS - KILLS SPEED UP THE UPLOAD!",
                5200, false);
        } else if (opId == OP_4_1) {
            enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                "COMMAND TANK IRON-0 ROLLS ON ARMADA ALLOY NEAR TX 950.",
                "SHATTER ITS HULL AND EXPOSE HOW KANE GOT ARMADA METAL.",
                5200, false);
        } else if (opId == OP_4_2) {
            enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                "FIVE EASTERN COM DISHES AT TX 1112 LINK KANE TO VEX.",
                "HURL 2 TANKS OR OIL TRUCKS INTO THAT ARRAY TO SEVER IT.",
                5200, false);
        } else if (opId == OP_5_1) {
            enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                "A VAULT ARCHIVIST CARRIES MY ORIGINAL ARK CIPHER KEY.",
                "ABDUCT A VAULT SCIENTIST AND LIFT THEM TO OPEN SKY 1000.",
                5200, false);
        } else if (opId == OP_5_2) {
            enqueueComms(CommsDialogUI.SPEAKER_KANE,
                "GUARD THE REACTOR VESSELS! DO NOT LET IT BLOW THE CORE!",
                "ALL KEMPY TEAMS CONVERGE ON REACTOR DECK TILE 1046 NOW!",
                5000, false);
        } else if (opId == OP_6_1) {
            cleanDamageTaken[CLEAN_IDX_OP61] = 0;
            enqueueComms(CommsDialogUI.SPEAKER_VANCE,
                "VANCE HERE. KANE'S HEAVY AA LOCKED THE EASTERN RUNWAY!",
                "HURL TANKS TO SMASH 3 TARGETS OR SWAT 1 AIRCRAFT OUT OF SKY!",
                6400, false);
        } else if (opId == OP_6_2) {
            cleanDamageTaken[CLEAN_IDX_OP62] = 0;
            cleanFlakHitMask &= ~(1 << CLEAN_IDX_OP62);
            enqueueComms(CommsDialogUI.SPEAKER_DALE,
                "51.9 FM AIRSHOW! KANE SCRAMBLED HIS SUPERSONIC JETS!",
                "SWAT 3 FIGHTER JETS OR 5 AIR TARGETS OUT OF OPEN SKY!",
                5200, false);
        }
        save();
    }

    private static void trackDeliveryCargo(GameObj obj) {
        int emptySlot = -1;
        for (int i = 0; i < CARGO_SLOTS; i++) {
            if (deliveryCargoObjs[i] == obj) {
                return;
            }
            if (emptySlot < 0 && (deliveryCargoObjs[i] == null || deliveryCargoObjs[i].deleted)) {
                emptySlot = i;
            }
        }
        if (emptySlot < 0) {
            emptySlot = 0;
        }
        deliveryCargoObjs[emptySlot] = obj;
    }

    private static void updateDeliveryCargo() {
        boolean check11 = isOpUnlocked(OP_1_1) && !isOpCompleted(OP_1_1);
        boolean check61 = isOpUnlocked(OP_6_1) && !isOpCompleted(OP_6_1);
        if (!check11 && !check61) {
            return;
        }
        for (int i = 0; i < CARGO_SLOTS; i++) {
            GameObj obj = deliveryCargoObjs[i];
            if (obj == null) {
                continue;
            }
            if (obj.deleted) {
                deliveryCargoObjs[i] = null;
                continue;
            }
            if (obj.grabbed || obj.fpPos == null) {
                continue;
            }
            int spd = (obj.fpVel != null) ? VecMath.len2d(obj.fpVel) : 0;
            if (!obj.atRest && spd >= DROP_MAX_SPEED_FP) {
                continue;
            }
            int tx = TiledLevel.worldToTileX(obj.fpPos[0]);
            int ty = obj.fpPos[1] >> 20;
            if (check11 && ty < 16 && absInt(tx - 231) <= 8 && isOp11Vehicle(obj)) {
                boolean intact = (obj.numHitsToDestroy <= 0 || obj.numDamageHits < obj.numHitsToDestroy);
                boolean clean = intact && (cleanDamageTaken[CLEAN_IDX_OP11] <= 25);
                deliveryCargoObjs[i] = null;
                completeOp(OP_1_1, clean);
                check11 = false;
            } else if (check61 && ty < 16 && absInt(tx - 1060) <= 8 && isOp61Vehicle(obj)) {
                boolean clean = (cleanDamageTaken[CLEAN_IDX_OP61] <= 40);
                deliveryCargoObjs[i] = null;
                completeOp(OP_6_1, clean);
                check61 = false;
            }
        }
    }

    private static boolean isOp11Vehicle(GameObj obj) {
        if (obj.objClass == 8) {
            return true; // ObjMovingCar road vehicles
        }
        if (obj.objClass == 3) {
            int st = obj.subType;
            return st == 17 || st == 2 || st == 28 || st == 27 || st == 29 || st == 30 || st == 7;
        }
        return false;
    }

    private static boolean isOp61Vehicle(GameObj obj) {
        if (obj.objClass == 14) {
            return true; // Area 51 Tank / Elite Tank
        }
        if (obj.objClass == 3) {
            int st = obj.subType;
            return st == 25 || st == 26 || st == 24 || st == 18; // Army trucks / fuel truck
        }
        return false;
    }

    private static void trackThrownObj(GameObj obj, int speedFp) {
        int slot = 0;
        int minTtl = Integer.MAX_VALUE;
        for (int i = 0; i < THROWN_SLOTS; i++) {
            if (thrownObjs[i] == obj) {
                slot = i;
                break;
            }
            if (thrownObjs[i] == null || thrownObjs[i].deleted || thrownTtlMs[i] <= 0) {
                slot = i;
                break;
            }
            if (thrownTtlMs[i] < minTtl) {
                minTtl = thrownTtlMs[i];
                slot = i;
            }
        }
        thrownObjs[slot] = obj;
        thrownTtlMs[slot] = THROWN_TTL_MS;
        thrownSpeedFp[slot] = speedFp;
        thrownUids[slot] = obj.uid;
        thrownCls[slot] = obj.objClass;
    }

    private static void updateThrownMonitor(int deltaMs) {
        for (int i = 0; i < THROWN_SLOTS; i++) {
            GameObj obj = thrownObjs[i];
            if (obj == null || thrownTtlMs[i] <= 0) {
                continue;
            }
            thrownTtlMs[i] -= deltaMs;
            if (obj.deleted || thrownTtlMs[i] <= 0) {
                thrownObjs[i] = null;
                thrownTtlMs[i] = 0;
                continue;
            }
            if (obj.fpPos != null) {
                int tx = TiledLevel.worldToTileX(obj.fpPos[0]);
                int ty = obj.fpPos[1] >> 20;
                if (checkThrownAtCoords(thrownUids[i], thrownCls[i], tx, ty, thrownSpeedFp[i])) {
                    thrownObjs[i] = null;
                    thrownTtlMs[i] = 0;
                }
            }
        }
    }

    private static void checkThrownImpactOnDestroy(int uid, int objClass, int tileX, int tileY) {
        for (int i = 0; i < THROWN_SLOTS; i++) {
            if (thrownTtlMs[i] > 0 && thrownUids[i] == uid) {
                checkThrownAtCoords(uid, objClass, tileX, tileY, thrownSpeedFp[i]);
                thrownObjs[i] = null;
                thrownTtlMs[i] = 0;
                return;
            }
        }
    }

    private static boolean checkThrownAtCoords(int uid, int objClass, int tx, int ty, int speedFp) {
        boolean consumed = false;
        // OP_1_2: Hurl Fuel/Oil Truck/Drum (fallback any cls 3) >= 12 m/s into Power Plant Relay (tx 14..32, ty <= 14)
        if (isOpUnlocked(OP_1_2) && !isOpCompleted(OP_1_2) && objClass == 3
                && tx >= 14 && tx <= 32 && ty <= 14 && speedFp >= THROW_SPEED_MIN_FP) {
            markOpDiscoveredSilent(OP_1_2);
            completeOp(OP_1_2, false);
            consumed = true;
        }

        // OP_4_2: Hurl 2 vehicles (cls 3/14) >= 12 m/s into Eastern Comms Dish Array (tx 1098..1126, ty <= 14)
        if (isOpUnlocked(OP_4_2) && !isOpCompleted(OP_4_2)
                && (objClass == 3 || objClass == 14)
                && tx >= 1098 && tx <= 1126 && ty <= 14 && speedFp >= THROW_SPEED_MIN_FP) {
            if (!isOp42UidAlreadyCounted(uid)) {
                markOpDiscoveredSilent(OP_4_2);
                recordOp42Uid(uid);
                opsProgress[OP_4_2]++;
                consumed = true;
                if (opsProgress[OP_4_2] >= 2) {
                    completeOp(OP_4_2, false);
                } else {
                    save();
                    SoundBank.sfxPlay(41, false, 90, 0);
                    showWorldToast("ARRAY HIT: " + opsProgress[OP_4_2] + "/2 VEHICLES", 0xFFFFAA33, false);
                }
            }
        }

        int liftTier = safeGetEffectiveClawLiftTier();

        // SEC_2: Post-smash fallback strictly requiring Lift Tier >= 2 + boulder throw at (301, 22)
        if (!isSecretCleared(SEC_2_PASTURES_CAVE) && objClass == 3
                && absInt(tx - 301) <= 10 && ty >= 16 && ty <= 28 && speedFp >= THROW_SPEED_MIN_FP) {
            if (liftTier >= 2) {
                completeSecret(SEC_2_PASTURES_CAVE);
                consumed = true;
            }
        }

        // SEC_3: Strictly requires Lift Tier >= 3 + heavy throw >= 14 m/s into (16, 23) panel
        if (!isSecretCleared(SEC_3_SUBSTATION) && (objClass == 3 || objClass == 14)
                && absInt(tx - 16) <= 6 && ty >= 16 && ty <= 26 && speedFp >= THROW_SPEED_SEC3_FP) {
            if (liftTier >= 3) {
                completeSecret(SEC_3_SUBSTATION);
                consumed = true;
            } else {
                triggerSecretTeaser(SEC_3_SUBSTATION);
            }
        }

        // SEC_4: Strictly requires Lift Tier >= 4 + heavy throw (cls 3 >= 12 m/s) into Chasm Floor Casket (545..590, ty >= 30)
        if (!isSecretCleared(SEC_4_MEGA_CHASM) && objClass == 3
                && tx >= 545 && tx <= 590 && ty >= 30 && speedFp >= THROW_SPEED_MIN_FP) {
            if (liftTier >= 4) {
                completeSecret(SEC_4_MEGA_CHASM);
                consumed = true;
            } else {
                triggerSecretTeaser(SEC_4_MEGA_CHASM);
            }
        }

        return consumed;
    }

    private static boolean isOp42UidAlreadyCounted(int uid) {
        if (uid == Integer.MIN_VALUE) {
            return false;
        }
        for (int i = 0; i < op42ThrowUidCount; i++) {
            if (op42ThrowUids[i] == uid) {
                return true;
            }
        }
        return false;
    }

    private static void recordOp42Uid(int uid) {
        if (uid != Integer.MIN_VALUE && op42ThrowUidCount < op42ThrowUids.length) {
            op42ThrowUids[op42ThrowUidCount++] = uid;
        }
    }

    private static boolean hasRecentFastThrowNear(int tx, int ty, int maxTileDist) {
        if (recentFastThrowMs > 0 && absInt(recentFastThrowTileX - tx) <= maxTileDist
                && absInt(recentFastThrowTileY - ty) <= 14) {
            return true;
        }
        for (int i = 0; i < THROWN_SLOTS; i++) {
            if (thrownTtlMs[i] > 0 && thrownSpeedFp[i] >= THROW_SPEED_MIN_FP) {
                return true;
            }
        }
        return false;
    }

    private static void updateOp21Blitz(int ptx, int pty, int deltaMs) {
        if (!isOpUnlocked(OP_2_1) || isOpCompleted(OP_2_1)) {
            op21GateState = 0;
            op21TimerMs = 0;
            return;
        }
        if (op21GateState == 0) {
            if (absInt(ptx - 468) <= 8 && pty <= 14) {
                markOpDiscoveredSilent(OP_2_1);
                op21GateState = 1;
                op21TimerMs = OP21_START_MS;
                cleanDamageTaken[CLEAN_IDX_OP21] = 0;
                cleanFlakHitMask &= ~(1 << CLEAN_IDX_OP21);
                SoundBank.sfxPlay(41, false, 95, 0);
                showWorldToast("BLITZ LIVE: HIT GATE B TX 542", 0xFF39FF88, false);
            }
            return;
        }

        op21TimerMs -= deltaMs;
        if (op21TimerMs <= 0) {
            op21GateState = 0;
            op21TimerMs = 0;
            showWorldToast("BLITZ MISSED - RE-ENTER GATE A", 0xFFFF6644, false);
            return;
        }

        if (op21GateState == 1) {
            if (absInt(ptx - 542) <= 8 && pty <= 14) {
                op21GateState = 2;
                op21TimerMs += OP21_CHECKPOINT_ADD_MS;
                if (op21TimerMs > OP21_MAX_MS) {
                    op21TimerMs = OP21_MAX_MS;
                }
                SoundBank.sfxPlay(41, false, 100, 0);
                showWorldToast("CHECKPOINT +38S - FINISH TX 616", 0xFFFFD25A, false);
            }
        } else if (op21GateState == 2) {
            if (absInt(ptx - 616) <= 8 && pty <= 14) {
                op21GateState = 0;
                op21TimerMs = 0;
                boolean clean = ((cleanFlakHitMask & (1 << CLEAN_IDX_OP21)) == 0)
                    && (cleanDamageTaken[CLEAN_IDX_OP21] <= 30);
                completeOp(OP_2_1, clean);
            }
        }
    }

    private static void updateActiveHvt(int ptx, int pty, int deltaMs) {
        if (hvtObj != null) {
            boolean heliDying = (hvtObj instanceof ObjHelicopter) && ((ObjHelicopter) hvtObj).dying;
            boolean reachedKill = (hvtObj.numHitsToDestroy > 0 && hvtObj.numDamageHits >= hvtObj.numHitsToDestroy);
            if (heliDying || reachedKill) {
                onActiveHvtKilled();
                return;
            }
            if (hvtObj.deleted || hvtObj.fpPos == null) {
                softResetHvt();
                return;
            }
            hvtWorldPos[0] = hvtObj.fpPos[0];
            hvtWorldPos[1] = hvtObj.fpPos[1];
            int htx = TiledLevel.worldToTileX(hvtWorldPos[0]);
            boolean far = (absInt(ptx - htx) > 65)
                || (hvtOpId == OP_2_2 && (ptx < 425 || ptx > 725))
                || (hvtOpId == OP_4_1 && (ptx < 890 || pty >= 16));
            if (far) {
                hvtLostTimerMs += deltaMs;
                if (hvtLostTimerMs >= HVT_LOST_TIMEOUT_MS) {
                    softResetHvt();
                }
            } else {
                hvtLostTimerMs = 0;
            }
            return;
        }

        // Try promoting a live world entity into OP_2_2 RED-1 or OP_4_1 Step 1 IRON-0
        if (GameLogic.world == null || GameLogic.world.vecObjectList == null) {
            return;
        }
        if (isOpUnlocked(OP_2_2) && !isOpCompleted(OP_2_2) && ptx >= 440 && ptx <= 715 && pty < 16) {
            tryPromoteWorldHvt(OP_2_2);
        } else if (isOpUnlocked(OP_4_1) && !isOpCompleted(OP_4_1)
                && (opsStepMask & STEP_OP41_IRON0_DOWN) == 0
                && ptx >= 896 && pty < 16) {
            tryPromoteWorldHvt(OP_4_1);
        }
    }

    private static void tryPromoteWorldHvt(int targetOpId) {
        Vector<?> list = GameLogic.world.vecObjectList;
        int n = list.size();
        boolean seekResume = (pendingResumeHvtUid != Integer.MIN_VALUE && pendingResumeHvtOpId == targetOpId);
        GameObj chosen = null;
        boolean resumedMatch = false;

        for (int i = 0; i < n; i++) {
            Object raw = list.elementAt(i);
            if (!(raw instanceof GameObj)) {
                continue;
            }
            GameObj obj = (GameObj) raw;
            if (obj.deleted || obj.fpPos == null || obj.uid == lastEscapedHvtUid) {
                continue;
            }
            int tx = TiledLevel.worldToTileX(obj.fpPos[0]);
            int ty = obj.fpPos[1] >> 20;
            boolean valid;
            if (targetOpId == OP_2_2) {
                valid = (obj.objType == 8 && tx >= 435 && tx <= 715
                    && !((obj instanceof ObjHelicopter) && ((ObjHelicopter) obj).dying));
            } else if (targetOpId == OP_4_1) {
                valid = (obj.objClass == 14 && tx >= 900 && tx <= 1100 && ty < 16);
            } else {
                valid = false;
            }
            if (!valid) {
                continue;
            }
            if (seekResume && obj.uid == pendingResumeHvtUid) {
                chosen = obj;
                resumedMatch = true;
                break;
            }
            if (chosen == null) {
                chosen = obj;
                if (!seekResume) {
                    break;
                }
            }
        }

        if (chosen == null) {
            return;
        }
        if (pendingResumeHvtOpId == targetOpId) {
            pendingResumeHvtUid = Integer.MIN_VALUE;
            pendingResumeHvtOpId = -1;
        }

        if (targetOpId == OP_2_2) {
            // V9-GP-01: Idempotent HP ceiling (30 hits = 3x vanilla 10) — NEVER multiplies across Pause -> Continue!
            if (chosen.numHitsToDestroy < HVT_RED1_TARGET_HITS) {
                chosen.numHitsToDestroy = HVT_RED1_TARGET_HITS;
            }
            if (chosen.numHitsToChangeState < HVT_RED1_TARGET_HITS) {
                chosen.numHitsToChangeState = HVT_RED1_TARGET_HITS;
            }
            hvtObj = chosen;
            hvtUid = chosen.uid;
            hvtOpId = OP_2_2;
            hvtMaxHits = chosen.numHitsToDestroy > 0 ? chosen.numHitsToDestroy : HVT_RED1_TARGET_HITS;
            hvtLostTimerMs = 0;
            hvtWorldPos[0] = chosen.fpPos[0];
            hvtWorldPos[1] = chosen.fpPos[1];
            markOpDiscoveredSilent(OP_2_2);
            if (!resumedMatch) {
                showWorldToast("HVT SPOTTED: ACE GUNSHIP RED-1", 0xFFFF3344, false);
            }
        } else if (targetOpId == OP_4_1) {
            // V9-GP-01: Idempotent HP ceiling (15 hits) — NEVER multiplies across Pause -> Continue!
            if (chosen.numHitsToDestroy < HVT_IRON0_TARGET_HITS) {
                chosen.numHitsToDestroy = HVT_IRON0_TARGET_HITS;
            }
            if (chosen.numHitsToChangeState < HVT_IRON0_TARGET_HITS) {
                chosen.numHitsToChangeState = HVT_IRON0_TARGET_HITS;
            }
            hvtObj = chosen;
            hvtUid = chosen.uid;
            hvtOpId = OP_4_1;
            hvtMaxHits = chosen.numHitsToDestroy > 0 ? chosen.numHitsToDestroy : HVT_IRON0_TARGET_HITS;
            hvtLostTimerMs = 0;
            hvtWorldPos[0] = chosen.fpPos[0];
            hvtWorldPos[1] = chosen.fpPos[1];
            markOpDiscoveredSilent(OP_4_1);
            if (!resumedMatch) {
                showWorldToast("HVT SPOTTED: COMMAND TANK IRON-0", 0xFFFFD25A, false);
            }
        }
    }

    private static boolean markAndCheckNewActionUid(int uid) {
        if (uid == Integer.MIN_VALUE) {
            return true;
        }
        for (int i = 0; i < actionDedupUids.length; i++) {
            if (actionDedupUids[i] == uid) {
                return false;
            }
        }
        actionDedupUids[actionDedupCursor] = uid;
        actionDedupCursor = (actionDedupCursor + 1) % actionDedupUids.length;
        return true;
    }

    private static void onActiveHvtKilled() {
        int killedOp = hvtOpId;
        int killedUid = hvtUid;
        markAndCheckNewActionUid(killedUid); // Prevents IRON-0's own death from counting toward Step 2 tanks!
        clearHvtRuntime();
        if (killedOp == OP_2_2 && !isOpCompleted(OP_2_2)) {
            completeOp(OP_2_2, false);
        } else if (killedOp == OP_4_1 && !isOpCompleted(OP_4_1) && (opsStepMask & STEP_OP41_IRON0_DOWN) == 0) {
            opsStepMask |= STEP_OP41_IRON0_DOWN;
            opsProgress[OP_4_1] = 0;
            save();
            SoundBank.sfxPlay(41, false, 100, 0);
            showWorldToast("IRON-0 DOWN - PURGE 2 A51 TANKS", 0xFFFFD25A, false);
            // Plot Twist #3: Vex hijacks mid-Op comms admitting his 1984 alloy pact!
            enqueueComms(
                CommsDialogUI.SPEAKER_VEX,
                "YES, UNIT-09 - I SOLD KANE THOSE ALLOY SPECS IN 1984.",
                "NOW HIS ELITE TANKS WILL BURY YOU BOTH ABOVE THE VAULT!",
                5600, true);
        }
    }

    private static void softResetHvt() {
        int lostOp = hvtOpId;
        lastEscapedHvtUid = hvtUid;
        clearHvtRuntime();
        if (lostOp == OP_2_2) {
            showWorldToast("HVT ESCAPED - RETURN TO CANYON", 0xFFFF6644, false);
        } else if (lostOp == OP_4_1) {
            showWorldToast("IRON-0 LOST - RE-ENTER AREA 51", 0xFFFF6644, false);
        }
    }

    private static void updateVipExtraction(int ptx, int pty, int deltaMs) {
        if (!vipAboard) {
            vipExfilDwellMs = 0;
            return;
        }
        if (activeVipOp == OP_3_1) {
            if (isOpCompleted(OP_3_1)) {
                vipAboard = false;
                activeVipOp = -1;
                return;
            }
            if (absInt(ptx - 695) <= 7 && pty <= 14) {
                vipExfilDwellMs += vipChaseBonusEarned ? (deltaMs << 1) : deltaMs;
                if (vipExfilDwellMs >= VIP_EXFIL_DWELL_MS) {
                    vipAboard = false;
                    vipChaseBonusEarned = false;
                    activeVipOp = -1;
                    vipExfilDwellMs = 0;
                    completeOp(OP_3_1, false);
                }
            } else {
                vipExfilDwellMs = 0;
            }
        } else if (activeVipOp == OP_5_1) {
            if (isOpCompleted(OP_5_1)) {
                vipAboard = false;
                vipChaseBonusEarned = false;
                activeVipOp = -1;
                return;
            }
            if (absInt(ptx - 1000) <= 8 && pty <= 11) {
                vipExfilDwellMs += vipChaseBonusEarned ? (deltaMs << 1) : deltaMs;
                if (vipExfilDwellMs >= VIP_EXFIL_DWELL_MS) {
                    vipAboard = false;
                    vipChaseBonusEarned = false;
                    activeVipOp = -1;
                    vipExfilDwellMs = 0;
                    completeOp(OP_5_1, false);
                }
            } else {
                vipExfilDwellMs = 0;
            }
        }
    }

    private static void updateZoneHolds(int ptx, int pty, int deltaMs) {
        // OP_3_2: Boom Town Relay Hold (35s cumulative inside |tx - 800| <= 16, ty <= 13)
        if (isOpUnlocked(OP_3_2) && !isOpCompleted(OP_3_2)
                && absInt(ptx - 800) <= 16 && pty <= 13) {
            markOpDiscoveredSilent(OP_3_2);
            op32HoldMs += deltaMs;
            if (op32HoldMs >= OP32_HOLD_GOAL_MS) {
                op32HoldMs = 0;
                completeOp(OP_3_2, false);
            }
        }

        // OP_5_2 Step 2: Reactor Core Ring (20s cumulative inside |tx - 1046| <= 16, ty >= 18)
        if (isOpUnlocked(OP_5_2) && !isOpCompleted(OP_5_2)
                && (opsStepMask & STEP_OP52_VESSELS_DONE) != 0
                && (opsStepMask & STEP_OP52_RING_DONE) == 0
                && absInt(ptx - 1046) <= 16 && pty >= 18) {
            op52HoldMs += deltaMs;
            if (op52HoldMs >= OP52_HOLD_GOAL_MS) {
                op52HoldMs = 0;
                opsStepMask |= STEP_OP52_RING_DONE;
                opsProgress[OP_5_2] = 0;
                save();
                SoundBank.sfxPlay(41, false, 100, 0);
                showWorldToast("CORE OVERLOADED - CLEAR 4 KEMPY", 0xFFFF6644, false);
            }
        }
    }

    private static void advanceOp52VesselProgress() {
        opsProgress[OP_5_2]++;
        if (opsProgress[OP_5_2] >= 2) {
            opsStepMask |= STEP_OP52_VESSELS_DONE;
            opsProgress[OP_5_2] = 0;
            save();
            SoundBank.sfxPlay(41, false, 100, 0);
            showWorldToast("VESSELS CRACKED - HOLD RING 1046", 0xFF38E8FF, false);
            enqueueComms(
                CommsDialogUI.SPEAKER_ARCHON,
                "VESSELS CRACKED! HOLD REACTOR RING 1046 FOR 20 SECONDS!",
                "THEN CLEAR KANE'S 4 LAST COMMANDOS GUARDING THE PLATING.",
                5200, true);
        } else {
            save();
            showWorldToast("REACTOR VESSELS: " + opsProgress[OP_5_2] + "/2", 0xFFFFAA33, false);
        }
    }

    private static void completeOp(int opId, boolean cleanBonusEarned) {
        if (opId < 0 || opId >= NUM_OPS || isOpCompleted(opId)) {
            return;
        }
        opsCompletedMask |= (1 << opId);
        opsDiscoveredMask |= (1 << opId);
        int baseCr = OP_BASE_REWARDS[opId];

        switch (opId) {
            case OP_1_1:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 0, 1), 0xFF39FF88);
                awardBlueprintFragment(0, 1, null);
                if (cleanBonusEarned) {
                    grantOpsCrystalsSafe(OP_CLEAN_BONUSES[OP_1_1], "STRIKE BONUS: +250 CR", 0xFFFFD25A);
                }
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "STRIKE! YOU BOWLED KANE'S ROADBLOCK INTO ORBIT ON LIVE AIR!",
                    "FOUND A MUSTAX BLUEPRINT CHIP IN THEIR WRECKED CRUISER!",
                    6400, true);
                break;

            case OP_1_2:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 1, 1), 0xFF38E8FF);
                awardBlueprintFragment(1, 1, null);
                // Plot Twist #1: Vex hurriedly orders a log purge!
                enqueueComms(CommsDialogUI.SPEAKER_VEX,
                    "WAIT - THAT LINE SIPHONS ALIEN ENERGY! PURGE THAT LOG!",
                    "FORGET WHAT YOU SCANNED. TAKE THIS MUSTAX FRAGMENT NOW.",
                    5400, true);
                break;

            case OP_2_1:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 3, 2), 0xFF39FF88);
                awardBlueprintFragment(3, 2, null);
                if (cleanBonusEarned) {
                    grantOpsCrystalsSafe(OP_CLEAN_BONUSES[OP_2_1], "CLEAN BLITZ BONUS: +350 CR", 0xFFFFD25A);
                }
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "WHOA! YOU SMOKED KANE'S CANYON SPEED TRAPS ON LIVE AIR!",
                    "INTERCEPTED A HORNET BLUEPRINT FRAGMENT ON THEIR FREQ!",
                    5200, true);
                break;

            case OP_2_2:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 4, 2), 0xFFFF6644);
                awardBlueprintFragment(4, 2, null);
                enqueueComms(CommsDialogUI.SPEAKER_KANE,
                    "RED-1 IS BURNING! IT JUST SHOT DOWN MY BEST ACE PILOT!",
                    "[SCANNER] HORNET BLUEPRINT FRAGMENT PULLED FROM WRECK.",
                    5200, true);
                break;

            case OP_3_1:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 6, 3), 0xFF39FF88);
                awardBlueprintFragment(6, 3, null);
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "INFORMANT SAFE! SOMEONE IN YOUR OWN FLEET SOLD YOU OUT!",
                    "HE DROPPED A TALONATOR FRAGMENT TO EVEN THE ODDS!",
                    5400, true);
                break;

            case OP_3_2:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 7, 3), 0xFF39FF88);
                awardBlueprintFragment(7, 3, null);
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "UPLOAD DONE! ALL OF NEVADA JUST HEARD KANE'S BUNKER LOG!",
                    "SNAGGED A TALONATOR BLUEPRINT FRAGMENT OFF THEIR COMMS!",
                    5200, true);
                break;

            case OP_4_1:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 9, 4), 0xFFFFD25A);
                awardBlueprintFragment(9, 4, null);
                enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                    "VEX ADMITTED HIS PACT WITH KANE. NEITHER EMPIRE IS PURE.",
                    "XENOCLAW BLUEPRINT FRAGMENT EXTRACTED FROM THE WRECKAGE.",
                    5400, true);
                break;

            case OP_4_2:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 10, 4), 0xFFFFAA33);
                awardBlueprintFragment(10, 4, null);
                enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                    "THE ORBITAL LINK IS SHATTERED. VEX FLIES BLIND ABOVE US.",
                    "XENOCLAW BLUEPRINT FRAGMENT RECOVERED FROM THE RUINS.",
                    5200, true);
                break;

            case OP_5_1:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 12, 5), 0xFF38E8FF);
                awardBlueprintFragment(12, 5, null);
                enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                    "THE ARK CIPHER SURVIVES IN OPEN LIGHT. WELL FLOWN.",
                    "SOLARIS-0 BLUEPRINT FRAGMENT RESTORED TO YOUR CORE.",
                    5200, true);
                break;

            case OP_5_2:
                relicMask |= (1 << RELIC_4_TITANIUM_HULL);
                grantOpsCrystalsSafe(baseCr, "OP CLEAR: +4800 CR + TITANIUM HULL", 0xFFFFD25A);
                enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                    "REACTOR OVERLOAD COMPLETE. KANE'S VAULT GUARD COLLAPSES.",
                    "RELIC RECOVERED: TITANIUM HULL PLATE (+12 MAX HP)!",
                    5400, true);
                break;

            case OP_6_1:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 13, 5), 0xFF4DA6FF);
                awardBlueprintFragment(13, 5, null);
                if (cleanBonusEarned) {
                    grantOpsCrystalsSafe(OP_CLEAN_BONUSES[OP_6_1], "SKY CATAPULT BONUS: +450 CR", 0xFFFFD25A);
                }
                enqueueComms(CommsDialogUI.SPEAKER_VANCE,
                    "UNBELIEVABLE SHOT, UNIT-09! KANE'S AA BATTERY IS SCRAP!",
                    "TRANSMITTING MY LAST SOLARIS-0 FRAGMENT - GO FINISH IT.",
                    6400, true);
                break;

            case OP_6_2:
                relicMask |= (1 << RELIC_5_SLIPSTREAM_GYRO);
                grantOpsCrystalsSafe(baseCr, "OP CLEAR: +5800 CR + SLIPSTREAM GYRO", 0xFF39FF88);
                if (cleanBonusEarned) {
                    grantOpsCrystalsSafe(OP_CLEAN_BONUSES[OP_6_2], "CLEAN AIRSPACE BONUS: +450 CR", 0xFFFFD25A);
                }
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "UNBELIEVABLE! YOU JUST OUT-FLEW NEVADA'S TOP GUNS!",
                    "RELIC RECOVERED: SLIPSTREAM GYRO (+5% SPEED/CHAIN)!",
                    5400, true);
                break;

            default:
                break;
        }

        save();
        refreshMetaSummaryCache();
        refreshHangarSafe();
        requestCampaignHudRefreshSafe();
    }

    // =========================================================================
    // INTERNAL SECRET DISCOVERY, TEASERS & COMPLETION (ZERO DWELL BYPASS!)
    // =========================================================================

    private static void updateSecretDiscoveryAndTeasers(int ptx, int pty, int deltaMs) {
        int liftTier = safeGetEffectiveClawLiftTier();

        // SEC_1: 51.9 FM Crystal Vault (tx 205..235, ty 16..28)
        if (!isSecretCleared(SEC_1_DALE_VAULT)) {
            if (absInt(ptx - 229) <= 20 && pty >= 15) {
                discoverSecret(SEC_1_DALE_VAULT);
            }
            if (ptx >= 205 && ptx <= 235 && pty >= 18) {
                triggerSecretTeaser(SEC_1_DALE_VAULT);
            }
        }

        // SEC_2: Pastures Deep Cavern (tx 266..315, ty 16..30, SuperBoulder Lift Tier 2)
        if (!isSecretCleared(SEC_2_PASTURES_CAVE)) {
            if (absInt(ptx - 301) <= 20 && pty >= 15) {
                discoverSecret(SEC_2_PASTURES_CAVE);
            }
            if (ptx >= 266 && ptx <= 315 && pty >= 18 && liftTier < 2) {
                triggerSecretTeaser(SEC_2_PASTURES_CAVE);
            }
        }

        // SEC_3: Meridian Substation Zero (tx 0..35, ty 16..26, strict Lift Tier >= 3)
        if (!isSecretCleared(SEC_3_SUBSTATION)) {
            if (ptx <= 38 && pty >= 15) {
                discoverSecret(SEC_3_SUBSTATION);
            }
            if (ptx >= 0 && ptx <= 35 && pty >= 16 && liftTier < 3) {
                sec3PanelHoldMs = 0;
                triggerSecretTeaser(SEC_3_SUBSTATION);
            } else if (liftTier >= 3 && sec3Engaged && absInt(ptx - 16) <= 4 && pty >= 21) {
                // V9-GP-02B: Engaged panel-bay overload (1.2s) after fighting/engaging basement security w/ Tier 3+!
                sec3PanelHoldMs += deltaMs;
                if (sec3PanelHoldMs >= SEC3_PANEL_OVERLOAD_MS) {
                    sec3PanelHoldMs = 0;
                    completeSecret(SEC_3_SUBSTATION);
                }
            } else {
                sec3PanelHoldMs = 0;
            }
        }

        // SEC_4: Iron Canyon Mega-Chasm (tx 540..612, ty 14..39, Lift Tier 4 + Throw/Module)
        if (!isSecretCleared(SEC_4_MEGA_CHASM)) {
            if (ptx >= 540 && ptx <= 612 && pty >= 14) {
                discoverSecret(SEC_4_MEGA_CHASM);
            }
            if (ptx >= 540 && ptx <= 612 && pty >= 24 && liftTier < 4) {
                triggerSecretTeaser(SEC_4_MEGA_CHASM);
            }
        }
    }

    private static void discoverSecret(int secId) {
        if (secId < 0 || secId >= NUM_SECRETS || isSecretDiscovered(secId)) {
            return;
        }
        secretDiscoveredMask |= (1 << secId);
        if (secId == SEC_1_DALE_VAULT) {
            enqueueComms(CommsDialogUI.SPEAKER_DALE,
                "HEY! MY SECRET VAULT LOCKS TO THE RADIO SHACK POWER!",
                "WRECK MY SHACK ABOVE THEN BLAST THE VAULT SEAL BELOW!",
                5000, false);
        } else if (secId == SEC_2_PASTURES_CAVE) {
            enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                "A HEAVY SUPER BOULDER SEALS A BURIED VANGUARD CACHE.",
                "ONLY A HEAVY SALVAGE CLAW CAN HAUL THAT STONE ASIDE.",
                5000, false);
        } else if (secId == SEC_3_SUBSTATION) {
            enqueueComms(CommsDialogUI.SPEAKER_DALE,
                "WAIT - ARMORED AREA 51 PANELS UNDER THE POWER PLANT?!",
                "TOO ARMORED FOR LIGHT GEAR - BLAST IT WITH TIER 3 TECH!",
                5000, false);
        } else if (secId == SEC_4_MEGA_CHASM) {
            enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                "MY SEALED CASKET RESTS AT THE BOTTOM OF IRON CANYON.",
                "ONLY GRAVITIC WEIGHT OR HEAVY SIEGE CAN CRACK THIS SEAL.",
                5000, false);
        }
        save();
    }

    private static void triggerSecretTeaser(int secId) {
        if (secId < 0 || secId >= NUM_SECRETS || isSecretCleared(secId)) {
            return;
        }
        discoverSecret(secId);
        if (secretTeaserCdMs[secId] > 0) {
            return;
        }
        secretTeaserCdMs[secId] = TEASER_ICD_MS;
        showWorldToast(SECRET_TEASER_TOASTS[secId], 0xFFFFD25A, false);
    }

    private static void completeSecret(int secId) {
        if (secId < 0 || secId >= NUM_SECRETS || isSecretCleared(secId)) {
            return;
        }
        secretDiscoveredMask |= (1 << secId);
        secretClearedMask |= (1 << secId);
        int clearedCount = getClearedSecretCount();
        int cr = SECRET_REWARDS[secId];

        // Visual/tactile burst at focal secret landmark
        tmpFxPos[0] = TiledLevel.tileCentreToWorldX(SECRET_RADAR_TILE_X[secId]);
        tmpFxPos[1] = SECRET_BEACON_TILE_Y[secId] << 20;
        CampaignBridge.spawnEffect(22, 4, tmpFxPos, 98304);
        CampaignBridge.spawnEffect(38, 2, tmpFxPos, 98304);
        CampaignBridge.spawnEffect(46, 3, tmpFxPos, 98304);
        try {
            if (GameScreen.game != null) {
                GameScreen.game.requestScreenShake(114688);
            }
        } catch (Throwable ignore) {
        }
        try {
            PlatformBridge.triggerHaptic(50);
        } catch (Throwable ignore) {
        }

        if (secId == SEC_1_DALE_VAULT) {
            grantOpsCrystalsSafe(cr, "SECRET " + clearedCount + "/4: +600 CR + MUSTAX FRAG", 0xFFFFD25A);
            awardBlueprintFragment(2, 1, null);
            enqueueComms(CommsDialogUI.SPEAKER_DALE,
                "MY EMERGENCY RED CRYSTALS AND A BOOTLEG MUSTAX TAPE!",
                "KEEP IT, PAL - MUSTAX BLUEPRINT FRAGMENT UNLOCKED!",
                5400, true);
        } else if (secId == SEC_2_PASTURES_CAVE) {
            relicMask |= (1 << RELIC_0_KINETIC_CLAMP);
            grantOpsCrystalsSafe(cr, "SECRET " + clearedCount + "/4: +1400 CR + HORNET FRAG", 0xFFFFD25A);
            awardBlueprintFragment(5, 2, null);
            enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                "VANGUARD FIVE HID THIS CACHE BEFORE KANE TOOK THEM.",
                "HORNET FRAGMENT AND KINETIC CLAMP RECOVERED!",
                5400, true);
        } else if (secId == SEC_3_SUBSTATION) {
            relicMask |= (1 << RELIC_1_CAPACITOR_CELL);
            grantOpsCrystalsSafe(cr, "SECRET " + clearedCount + "/4: +2200 CR + CAPACITOR CELL", 0xFFFFD25A);
            enqueueComms(CommsDialogUI.SPEAKER_DALE,
                "SUBSTATION ZERO WAS SIPHONING PRECURSOR POWER WESTWARD.",
                "RELIC RECOVERED: CAPACITOR CELL (-6% CD, +8% BOOST)!",
                5400, true);
        } else if (secId == SEC_4_MEGA_CHASM) {
            relicMask |= (1 << RELIC_2_RESONANCE_PRISM);
            grantOpsCrystalsSafe(cr, "SECRET " + clearedCount + "/4: +3200 CR + RESONANCE PRISM", 0xFFFFD25A);
            enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                "THE CASKET OPENS. MERIDIAN BURIED MY SHARDS IN SHAME.",
                "RELIC RECOVERED: RESONANCE PRISM (+8% CRYSTAL YIELD)!",
                5400, true);
        }

        save();
        refreshMetaSummaryCache();
        refreshHangarSafe();
        requestCampaignHudRefreshSafe();
    }

    // =========================================================================
    // INTERNAL STORY TWISTS (TWIST_CH2 .. TWIST_CH6, ZERO SOFTLOCK!)
    // =========================================================================

    private static void checkAndUpdateStoryTwists(int ptx, int pty, int deltaMs) {
        int st = CampaignManager.getStageIndex();
        if (activeTwistId < 0) {
            if (st == CampaignManager.STAGE_2D && !isTwistCleared(TWIST_CH2) && ptx >= 430 && ptx <= 715) {
                tryStartTwist(TWIST_CH2);
            } else if (st == CampaignManager.STAGE_3C && !isTwistCleared(TWIST_CH3) && ptx >= 716 && ptx <= 895) {
                tryStartTwist(TWIST_CH3);
            } else if (st == CampaignManager.STAGE_4B && !isTwistCleared(TWIST_CH4) && ptx >= 896 && pty < 16) {
                tryStartTwist(TWIST_CH4);
            } else if (st == CampaignManager.STAGE_5D && !isTwistCleared(TWIST_CH5) && ptx >= 990 && pty >= 16) {
                tryStartTwist(TWIST_CH5);
            } else if (st == CampaignManager.STAGE_6C && !isTwistCleared(TWIST_CH6) && ptx >= 896 && pty < 16) {
                tryStartTwist(TWIST_CH6);
            }
            return;
        }

        // Update active twist timer / positional bypass
        if (activeTwistId == TWIST_CH2) {
            if (ptx >= 430 && ptx <= 715) {
                activeTwistTimerMs -= deltaMs;
                if (activeTwistTimerMs <= 0) {
                    completeTwist(TWIST_CH2);
                }
            }
        } else if (activeTwistId == TWIST_CH3) {
            if (ptx >= 820) {
                completeTwist(TWIST_CH3);
                return;
            }
            if (ptx >= 716 && ptx <= 895) {
                activeTwistTimerMs -= deltaMs;
                if (activeTwistTimerMs <= 0) {
                    completeTwist(TWIST_CH3);
                }
            }
        } else if (activeTwistId == TWIST_CH4) {
            activeTwistTimerMs -= deltaMs;
            if (activeTwistTimerMs <= 0) {
                completeTwist(TWIST_CH4);
            }
        } else if (activeTwistId == TWIST_CH5) {
            if (CampaignManager.getChapter() >= CampaignManager.CH_6_ECLIPSE_REBORN) {
                completeTwist(TWIST_CH5);
            }
        } else if (activeTwistId == TWIST_CH6) {
            if (ptx >= 896 && pty < 14) {
                activeTwistTimerMs -= deltaMs;
                if (activeTwistTimerMs <= 0) {
                    completeTwist(TWIST_CH6);
                }
            }
        }
    }

    private static void tryStartTwist(int twistId) {
        if (twistId < 0 || twistId >= NUM_TWISTS || isTwistCleared(twistId) || activeTwistId >= 0) {
            return;
        }
        activeTwistId = twistId;
        activeTwistProgress = 0;
        if (twistId == TWIST_CH2) {
            activeTwistTimerMs = 30000;
            enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                "ALERT! CANYON GUNSHIPS BEAR HARVESTER ARMADA ALLOYS!",
                "HOW DID HUMANS FORGE OUR METAL? BREAK THEIR 30S AMBUSH!",
                5200, true);
        } else if (twistId == TWIST_CH3) {
            activeTwistTimerMs = 35000;
            enqueueComms(CommsDialogUI.SPEAKER_VANCE,
                "ICARUS-1 HERE. LIKE THAT SIGNAL? VANGUARD FIVE'S CODE!",
                "WE CRACKED YOUR FREQ YEARS AGO. FLY THROUGH MY ESCORTS!",
                5200, true);
        } else if (twistId == TWIST_CH4) {
            activeTwistTimerMs = 40000;
            enqueueComms(CommsDialogUI.SPEAKER_VEX,
                "DROP-ZONE BEACON LOCKED, UNIT-09. PROTOCOL ECLIPSE LIVE.",
                "I HANDED YOUR COORDS TO KANE'S TANKS. PERISH TOGETHER.",
                5400, true);
        } else if (twistId == TWIST_CH5) {
            activeTwistTimerMs = 0;
            enqueueComms(CommsDialogUI.SPEAKER_KANE,
                "DAMPERS ARE DEAD! SEAL THE SHAFT! KILL TEAM ON HALE NOW!",
                "NEITHER THE PRESIDENT NOR THAT ALIEN LEAVES THIS VAULT!",
                5200, true);
        } else if (twistId == TWIST_CH6) {
            activeTwistTimerMs = 25000;
            enqueueComms(CommsDialogUI.SPEAKER_VANCE,
                "BEACONS LOCKED! VEX IS FEEDING TARGETING DATA TO KANE!",
                "HOLD OPEN SKY FOR 25 SECONDS OR BREAK THEIR LAST WAVE!",
                5200, true);
        }
    }

    private static void handleTwistWorldAction(int actionType, int objType, int objClass, int tileX, int tileY) {
        if (activeTwistId < 0) {
            return;
        }
        if (activeTwistId == TWIST_CH2) {
            if (tileX >= 430 && tileX <= 715 && isMilitaryOrAir(objType, objClass)) {
                activeTwistProgress++;
                if (activeTwistProgress >= 3) {
                    completeTwist(TWIST_CH2);
                }
            }
        } else if (activeTwistId == TWIST_CH3) {
            if (tileX >= 716 && tileX <= 895
                    && (objClass == 27 || objClass == 31 || objType == 8 || objType == 9)) {
                activeTwistProgress++;
                if (activeTwistProgress >= 2) {
                    completeTwist(TWIST_CH3);
                }
            }
        } else if (activeTwistId == TWIST_CH4) {
            if (tileX >= 896 && tileY < 16
                    && (objClass == 14 || objClass == 28 || objClass == 27 || objClass == 22 || objType == 8)) {
                activeTwistProgress++;
                if (activeTwistProgress >= 4) {
                    completeTwist(TWIST_CH4);
                }
            }
        } else if (activeTwistId == TWIST_CH5) {
            if (tileX >= 990 && tileY >= 16 && objClass == 22) {
                activeTwistProgress++;
                if (activeTwistProgress >= 4) {
                    completeTwist(TWIST_CH5);
                }
            }
        } else if (activeTwistId == TWIST_CH6) {
            if (tileX >= 896 && tileY < 16) {
                activeTwistProgress++;
                if (activeTwistProgress >= 3) {
                    completeTwist(TWIST_CH6);
                }
            }
        }
    }

    private static void completeTwist(int twistId) {
        if (twistId < 0 || twistId >= NUM_TWISTS || isTwistCleared(twistId)) {
            activeTwistId = -1;
            activeTwistTimerMs = 0;
            activeTwistProgress = 0;
            return;
        }
        twistClearedMask |= (1 << twistId);
        activeTwistId = -1;
        activeTwistTimerMs = 0;
        activeTwistProgress = 0;

        int cr = TWIST_REWARDS[twistId];
        if (twistId == TWIST_CH2) {
            grantOpsCrystalsSafe(cr, "TWIST CLEAR: +1200 CR - VALKYRIE INBOUND", 0xFFFFD25A);
            enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                "THAT ALLOY IS FORTY YEARS OLD. VEX STAYED SILENT.",
                "VALKYRIE-07 IS INBOUND - TAKE ITS BLACK-BOX RIGHT NOW!",
                5200, true);
        } else if (twistId == TWIST_CH3) {
            grantOpsCrystalsSafe(cr, "TWIST CLEAR: +1600 CR - RADAR EXPOSED", 0xFF4DA6FF);
            enqueueComms(CommsDialogUI.SPEAKER_VANCE,
                "SPOOF BROKEN! YOU FLEW RIGHT THROUGH OUR INTERCEPT NET!",
                "FINE - HIT THE RADAR AT TILE 835 AND FACE ME ONE ON ONE.",
                5200, true);
        } else if (twistId == TWIST_CH4) {
            relicMask |= (1 << RELIC_3_AEGIS_MATRIX);
            grantOpsCrystalsSafe(cr, "TWIST CLEAR: +2400 CR + AEGIS MATRIX", 0xFFFFD25A);
            enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                "VEX'S TETHER LOCK SHATTERED! YOU SURVIVED BOTH EMPIRES.",
                "SALVAGED AEGIS PHASE MATRIX (+10 HP, -5% HAZARD DR)!",
                5400, true);
        } else if (twistId == TWIST_CH5) {
            grantOpsCrystalsSafe(cr, "TWIST CLEAR: +3000 CR - EXTRACT HALE", 0xFFE8C85A);
            enqueueComms(CommsDialogUI.SPEAKER_HALE,
                "KANE'S KILL SQUAD IS SCATTERED! SHAFT LOCK OVERRIDDEN!",
                "PULL ME OUT NOW, PILOT - BEFORE THE BEDROCK TEARS OPEN!",
                5200, true);
        } else if (twistId == TWIST_CH6) {
            grantOpsCrystalsSafe(cr, "TWIST CLEAR: +3500 CR - ARCHON RISING", 0xFFFFD25A);
            enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                "THE JOINT BLOCKADE BREAKS. MY RINGS REACH FULL CHARGE.",
                "RISE INTO THE SUN, UNIT-09. CLAIM YOUR SOVEREIGN SKY!",
                5400, true);
        }

        save();
        refreshMetaSummaryCache();
        refreshHangarSafe();
        requestCampaignHudRefreshSafe();
    }

    // =========================================================================
    // BLUEPRINT FRAGMENT AWARD & DYNAMIC TOAST BUILDER (§4.1)
    // =========================================================================

    private static String buildFragOpToast(int baseCr, int fragBit, int shipIdx) {
        boolean alreadyOwned = safeIsShipOwned(shipIdx);
        String name = (shipIdx >= 0 && shipIdx < BP_SHIP_NAMES.length) ? BP_SHIP_NAMES[shipIdx] : "SHIP";
        if (alreadyOwned) {
            return "OP CLEAR: +" + baseCr + " CR + 500 SALVAGE";
        }
        int afterMask = bpFragMask | (1 << fragBit);
        int baseBit = (shipIdx - 1) * 3;
        int k = popcount3((afterMask >> baseBit) & 0x07);
        if (k >= 3) {
            return "OP CLEAR: +" + baseCr + " CR + " + name + " BP";
        }
        return "OP CLEAR: +" + baseCr + " CR + " + name + " " + k + "/3";
    }

    private static void awardBlueprintFragment(int fragBit, int shipIdx, String standalonePrefix) {
        if (fragBit < 0 || fragBit >= NUM_BP_FRAGS || shipIdx < 1 || shipIdx > 5) {
            return;
        }
        int bit = 1 << fragBit;
        if ((bpFragMask & bit) != 0) {
            return;
        }
        bpFragMask |= bit;
        boolean alreadyOwned = safeIsShipOwned(shipIdx);
        if (alreadyOwned) {
            grantOpsCrystalsSafe(BP_SALVAGE_CR, "EXTRA BLUEPRINT SALVAGE: +500 CR", 0xFFFFD25A);
            return;
        }
        int k = getBlueprintFragments(shipIdx);
        String name = BP_SHIP_NAMES[shipIdx];
        if (k >= 3) {
            showWorldToast(name + " BLUEPRINT -25% READY IN HANGAR", 0xFFFFD25A, true);
        } else if (standalonePrefix != null) {
            showWorldToast(standalonePrefix + " FRAG " + k + "/3", 0xFF38E8FF, false);
        }
    }

    // =========================================================================
    // ZERO-ALLOC HUD & GENERALIZED WORLD BEACON BUILDER
    // =========================================================================

    private static int selectSpotlightOpId(int ptx, int pty) {
        if (vipAboard && (activeVipOp == OP_3_1 || activeVipOp == OP_5_1) && !isOpCompleted(activeVipOp)) {
            return activeVipOp;
        }
        if (op21GateState > 0 && !isOpCompleted(OP_2_1)) {
            return OP_2_1;
        }
        if (hasActiveHvt() && hvtOpId >= 0 && !isOpCompleted(hvtOpId)) {
            return hvtOpId;
        }
        int ch = CampaignManager.getChapter();
        if (ch >= 0 && ch < 6) {
            int opA = ch << 1;
            int opB = opA + 1;
            if (!isOpCompleted(opA)) {
                return opA;
            }
            if (!isOpCompleted(opB)) {
                return opB;
            }
        }
        // Fallback: first unlocked incomplete Op across earlier chapters (zero missable Ops!)
        for (int i = 0; i < NUM_OPS; i++) {
            if (isOpUnlocked(i) && !isOpCompleted(i)) {
                return i;
            }
        }
        return -1;
    }

    private static void refreshHudOutputs(int ptx, int pty) {
        refreshMetaSummaryCache();
        beaconCount = 0;

        // 1. Active Story Twist takes priority on the single radar Op pill
        if (activeTwistId >= 0) {
            cachedRadarOpColor = 0xFFFFD25A;
            int sec = (activeTwistTimerMs + 999) / 1000;
            if (activeTwistId == TWIST_CH2) {
                int s = clampInt(sec, 0, 30);
                int n = clampInt(activeTwistProgress, 0, 3);
                cachedRadarOpLine = TWIST2_RADAR[s][n];
                cachedPauseOpLine = cachedRadarOpLine;
                cachedActiveOpTileX = 560;
            } else if (activeTwistId == TWIST_CH3) {
                int n = clampInt(activeTwistProgress, 0, 2);
                cachedRadarOpLine = TWIST3_RADAR[n];
                cachedPauseOpLine = cachedRadarOpLine;
                cachedActiveOpTileX = 820;
            } else if (activeTwistId == TWIST_CH4) {
                int s = clampInt(sec, 0, 40);
                int n = clampInt(activeTwistProgress, 0, 4);
                cachedRadarOpLine = TWIST4_RADAR[s][n];
                cachedPauseOpLine = cachedRadarOpLine;
                cachedActiveOpTileX = 960;
            } else if (activeTwistId == TWIST_CH5) {
                int n = clampInt(activeTwistProgress, 0, 4);
                cachedRadarOpLine = TWIST5_RADAR[n];
                cachedPauseOpLine = cachedRadarOpLine;
                cachedActiveOpTileX = 1045;
            } else if (activeTwistId == TWIST_CH6) {
                int s = clampInt(sec, 0, 25);
                int n = clampInt(activeTwistProgress, 0, 3);
                cachedRadarOpLine = TWIST6_RADAR[s][n];
                cachedPauseOpLine = cachedRadarOpLine;
                cachedActiveOpTileX = 960;
            }
        } else {
            int spot = selectSpotlightOpId(ptx, pty);
            if (spot < 0) {
                cachedRadarOpLine = null;
                cachedRadarOpColor = 0xFF39FF88;
                cachedActiveOpTileX = -1;
                cachedPauseOpLine = PAUSE_ALL_OPS_DONE;
            } else {
                cachedPauseOpLine = OP_PAUSE_LINES[spot];
                populateOpHudAndBeacons(spot);
            }
        }

        // Append discovered-but-uncleared Underground Secret focal lock-rings (up to MAX_BEACONS)
        for (int s = 0; s < NUM_SECRETS && beaconCount < MAX_BEACONS; s++) {
            if (isSecretDiscovered(s) && !isSecretCleared(s)) {
                addBeacon(SECRET_RADAR_TILE_X[s], SECRET_BEACON_TILE_Y[s],
                    0xFFFFD25A, -1, SECRET_BEACON_TITLES[s], SECRET_BEACON_SUBS[s]);
            }
        }
    }

    private static void populateOpHudAndBeacons(int opId) {
        switch (opId) {
            case OP_1_1: {
                int n = clampInt(opsProgress[OP_1_1], 0, 3);
                cachedRadarOpColor = 0xFF39FF88;
                cachedRadarOpLine = OP11_RADAR[n];
                cachedActiveOpTileX = 231;
                break;
            }

            case OP_1_2:
                cachedRadarOpColor = 0xFFFFAA33;
                cachedRadarOpLine = OP_RADAR_STATIC[OP_1_2];
                cachedActiveOpTileX = 23;
                addBeacon(23, 10, 0xFFFFAA33, -1, "PLANT RELAY", "HURL TANKER");
                break;

            case OP_2_1:
                cachedRadarOpColor = 0xFF39FF88;
                if (op21GateState == 0) {
                    cachedRadarOpLine = OP_RADAR_STATIC[OP_2_1];
                    cachedActiveOpTileX = 468;
                    addBeacon(468, 9, 0xFF39FF88, -1, "GATE A 468", "START BLITZ");
                } else if (op21GateState == 1) {
                    int s = clampInt((op21TimerMs + 999) / 1000, 0, 80);
                    cachedRadarOpLine = OP21_RADAR_B[s];
                    cachedActiveOpTileX = 542;
                    addBeacon(542, 8, 0xFFFFD25A, -1, "GATE B 542", BEACON_TIME_SUB[s]);
                } else {
                    int s = clampInt((op21TimerMs + 999) / 1000, 0, 80);
                    cachedRadarOpLine = OP21_RADAR_C[s];
                    cachedActiveOpTileX = 616;
                    addBeacon(616, 8, 0xFF55FFA8, -1, "FINISH 616", BEACON_TIME_SUB[s]);
                }
                break;

            case OP_2_2:
                cachedRadarOpColor = 0xFFFF4444;
                cachedRadarOpLine = OP_RADAR_STATIC[OP_2_2];
                cachedActiveOpTileX = (hasActiveHvt() && hvtOpId == OP_2_2)
                    ? TiledLevel.worldToTileX(hvtWorldPos[0]) : 565;
                break;

            case OP_3_1:
                cachedRadarOpColor = 0xFF39FF88;
                if (vipAboard && activeVipOp == OP_3_1) {
                    cachedRadarOpLine = OP31_RADAR_EXFIL;
                    cachedActiveOpTileX = 695;
                    int pct = clampInt((vipExfilDwellMs * 100) / VIP_EXFIL_DWELL_MS, 0, 100);
                    addBeacon(695, 10, 0xFF55FFA8, pct, "EXFIL 695", "HOLD 1.5S");
                } else {
                    cachedRadarOpLine = OP_RADAR_STATIC[OP_3_1];
                    cachedActiveOpTileX = 768;
                    addBeacon(768, 12, 0xFF39FF88, -1, "VIP TX 768", "ABDUCT VIP");
                }
                break;

            case OP_3_2: {
                int s = clampInt(op32HoldMs / 1000, 0, 35);
                int pct = clampInt((op32HoldMs * 100) / OP32_HOLD_GOAL_MS, 0, 100);
                cachedRadarOpColor = 0xFF39FF88;
                cachedRadarOpLine = OP32_RADAR[s];
                cachedActiveOpTileX = 800;
                addBeacon(800, 9, 0xFF39FF88, pct, "RELAY 800", BEACON_HOLD35_SUB[s]);
                break;
            }

            case OP_4_1:
                if ((opsStepMask & STEP_OP41_IRON0_DOWN) == 0) {
                    cachedRadarOpColor = 0xFFFFD25A;
                    cachedRadarOpLine = OP_RADAR_STATIC[OP_4_1];
                    cachedActiveOpTileX = (hasActiveHvt() && hvtOpId == OP_4_1)
                        ? TiledLevel.worldToTileX(hvtWorldPos[0]) : 955;
                } else {
                    int n = clampInt(opsProgress[OP_4_1], 0, 2);
                    cachedRadarOpColor = 0xFFFF4444;
                    cachedRadarOpLine = OP41_RADAR_S2[n];
                    cachedActiveOpTileX = 1055;
                    addBeacon(1055, 12, 0xFFFF4444, -1, "A51 TANKS", "PURGE 2");
                }
                break;

            case OP_4_2: {
                int n = clampInt(opsProgress[OP_4_2], 0, 2);
                cachedRadarOpColor = 0xFFFFAA33;
                cachedRadarOpLine = OP42_RADAR[n];
                cachedActiveOpTileX = 1112;
                addBeacon(1112, 12, 0xFFFFAA33, -1, "ARRAY 1112", "HURL 2");
                break;
            }

            case OP_5_1:
                cachedRadarOpColor = 0xFF38E8FF;
                if (vipAboard && activeVipOp == OP_5_1) {
                    cachedRadarOpLine = OP51_RADAR_EXFIL;
                    cachedActiveOpTileX = 1000;
                    int pct = clampInt((vipExfilDwellMs * 100) / VIP_EXFIL_DWELL_MS, 0, 100);
                    addBeacon(1000, 9, 0xFF38E8FF, pct, "SKY EXFIL", "HOLD 1.5S");
                } else {
                    cachedRadarOpLine = OP_RADAR_STATIC[OP_5_1];
                    cachedActiveOpTileX = 1085;
                    addBeacon(1085, 32, 0xFFFFD25A, -1, "VAULT VIP", "ABDUCT VIP");
                }
                break;

            case OP_5_2:
                if ((opsStepMask & STEP_OP52_VESSELS_DONE) == 0) {
                    int n = clampInt(opsProgress[OP_5_2], 0, 2);
                    cachedRadarOpColor = 0xFFFF8833;
                    cachedRadarOpLine = OP52_RADAR_S1[n];
                    cachedActiveOpTileX = 1032;
                    addBeacon(1032, 26, 0xFFFF8833, -1, "VESSELS", "SMASH 2");
                } else if ((opsStepMask & STEP_OP52_RING_DONE) == 0) {
                    int s = clampInt(op52HoldMs / 1000, 0, 20);
                    int pct = clampInt((op52HoldMs * 100) / OP52_HOLD_GOAL_MS, 0, 100);
                    cachedRadarOpColor = 0xFF38E8FF;
                    cachedRadarOpLine = OP52_RADAR_S2[s];
                    cachedActiveOpTileX = 1046;
                    addBeacon(1046, 25, 0xFF38E8FF, pct, "CORE 1046", BEACON_HOLD20_SUB[s]);
                } else {
                    int n = clampInt(opsProgress[OP_5_2], 0, 4);
                    cachedRadarOpColor = 0xFFFF4444;
                    cachedRadarOpLine = OP52_RADAR_S3[n];
                    cachedActiveOpTileX = 1075;
                    addBeacon(1075, 28, 0xFFFF4444, -1, "KEMPY GUARD", "CLEAR 4");
                }
                break;

            case OP_6_1: {
                int n = clampInt(opsProgress[OP_6_1], 0, 3);
                cachedRadarOpColor = 0xFF4DA6FF;
                cachedRadarOpLine = OP61_RADAR[n];
                cachedActiveOpTileX = 1040;
                break;
            }

            case OP_6_2: {
                int j = clampInt(op62JetKills, 0, 3);
                int a = clampInt(opsProgress[OP_6_2], 0, 5);
                cachedRadarOpColor = 0xFF39FF88;
                cachedRadarOpLine = OP62_RADAR[j][a];
                cachedActiveOpTileX = 960;
                addBeacon(960, 7, 0xFF39FF88, -1, "OPEN SKY", "HUNT JETS");
                break;
            }

            default:
                cachedRadarOpLine = null;
                cachedActiveOpTileX = -1;
                break;
        }
    }

    private static void addBeacon(int tx, int ty, int col, int progPct, String title, String sub) {
        if (beaconCount >= MAX_BEACONS) {
            return;
        }
        int i = beaconCount++;
        beaconTileX[i] = tx;
        beaconTileY[i] = ty;
        beaconColor[i] = col;
        beaconProgress[i] = progPct;
        beaconTitle[i] = title;
        beaconSub[i] = sub;
    }

    private static void refreshMetaSummaryCache() {
        int sec = getClearedSecretCount();
        int rel = getRelicCount();
        int bp = getTotalBlueprintFragments();
        if (sec != lastMetaSec || rel != lastMetaRel || bp != lastMetaBp) {
            lastMetaSec = sec;
            lastMetaRel = rel;
            lastMetaBp = bp;
            cachedPauseMetaLine = "SECRETS " + sec + "/4 - RELICS " + rel + "/6 - BP " + bp + "/15";
        }
    }

    // =========================================================================
    // HELPERS & SAFE CROSS-MODULE BRIDGES (JVM / HEADLESS SAFE)
    // =========================================================================

    private static boolean isMilitaryOrAir(int objType, int objClass) {
        return objType == 8 || objType == 9
            || objClass == 12 || objClass == 14 || objClass == 22
            || objClass == 27 || objClass == 28 || objClass == 31;
    }

    private static boolean isRadioShackWrecked() {
        return (CampaignManager.getSideQuestMask() & CampaignManager.SIDE_BIT_SHACK_WRECKED) != 0;
    }

    private static int safeGetEffectiveClawLiftTier() {
        try {
            return ShipBridge.getEffectiveClawLiftTier();
        } catch (Throwable ignore) {
            return 1;
        }
    }

    private static boolean safeIsShipOwned(int shipIdx) {
        try {
            return CampaignBridge.isShipOwned(shipIdx);
        } catch (Throwable ignore) {
            return false;
        }
    }

    private static void grantOpsCrystalsSafe(int amount, String toastText, int argbColor) {
        if (amount <= 0) {
            return;
        }
        try {
            CampaignManager.grantOpsCrystals(amount, toastText, argbColor);
        } catch (Throwable ignore) {
            CampaignManager.grantSideQuestCrystals(amount, toastText);
        }
    }

    private static void showWorldToast(String text, int argbColor, boolean urgent) {
        if (text == null || GameApp.gameScreen == null) {
            return;
        }
        try {
            GameApp.gameScreen.addWorldTextMessageFixed(text, argbColor, urgent);
        } catch (Throwable ignore) {
        }
    }

    private static void enqueueComms(int speaker, String l1, String l2, int holdMs, boolean priority) {
        try {
            CommsDialogUI.enqueue(speaker, l1, l2, holdMs, priority);
        } catch (Throwable ignore) {
        }
    }

    private static void refreshHangarSafe() {
        try {
            ShipBridge.applyLiveShipCosts();
            ShipBridge.refreshHangarDynamicStrings();
        } catch (Throwable ignore) {
        }
    }

    private static void requestCampaignHudRefreshSafe() {
        try {
            CampaignManager.requestHudRefresh();
        } catch (Throwable ignore) {
        }
    }

    private static int absInt(int v) {
        return v < 0 ? -v : v;
    }

    private static int clampInt(int v, int lo, int hi) {
        if (v < lo) {
            return lo;
        }
        return v > hi ? hi : v;
    }

    private static int popcount3(int v) {
        int c = 0;
        if ((v & 1) != 0) c++;
        if ((v & 2) != 0) c++;
        if ((v & 4) != 0) c++;
        return c;
    }

    private static int popcountInt(int v) {
        int c = 0;
        int x = v;
        while (x != 0) {
            x &= (x - 1);
            c++;
        }
        return c;
    }
}
