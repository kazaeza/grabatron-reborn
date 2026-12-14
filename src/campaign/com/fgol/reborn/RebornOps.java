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
 * Grabatron: REBORN - Dead Air Side Ops, Ability-Gated Underground Secrets,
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
    // PUBLIC CONSTANTS (v9 IDs and reward bits are part of the save format)
    // =========================================================================

    public static final int NUM_OPS = 12;
    public static final int OP_1_1 = 0; // SPARE BATTERY
    public static final int OP_1_2 = 1; // BLOW A FUSE
    public static final int OP_2_1 = 2; // TRAFFIC REPORT
    public static final int OP_2_2 = 3; // OPEN MIC
    public static final int OP_3_1 = 4; // LAST CALLER
    public static final int OP_3_2 = 5; // DEAD AIR
    public static final int OP_4_1 = 6; // MOTOR POOL
    public static final int OP_4_2 = 7; // CROSSTALK
    public static final int OP_5_1 = 8; // NIGHT SHIFT
    public static final int OP_5_2 = 9; // FAILSAFE
    public static final int OP_6_1 = 10; // FALSE ECHO
    public static final int OP_6_2 = 11; // ALL CLEAR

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
    private static final int RELAY_LEG_MS = 4000;
    private static final int TAP_MS = 3000;
    private static final int SHACK_PARKING_X = 239; // avoid Dale and his mast at 231
    private static final int ARRAY_WEST = 1104, ARRAY_EAST = 1120;
    private static final int SKY_ECHO_X = 1060;
    private static final int[] OP_HOME_X = {239, 23, 468, 565, 768, 786, 955, 1104, 1085, 1032, 1060, 960};
    private static final int VIP_EXFIL_DWELL_MS = 1500;
    private static final int HVT_LOST_TIMEOUT_MS = 45000;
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
    private static final int OPS_RUNSTATE_VERSION = 3;

    private static final Object OPS_SAVE_LOCK = new Object();

    // =========================================================================
    // STRICT UNIVERSAL BITMAPFONT ASCII TABLES (PRE-CACHED, ZERO HOT ALLOCS!)
    // =========================================================================

    private static final String[] BP_SHIP_NAMES = {
        "SCOUT", "MUSTAX", "HORNET", "TALONATOR", "XENOCLAW", "SOLARIS-0"
    };

    private static final String[] OP_PAUSE_LINES = {
        "SPARE BATTERY - PARK A CAR EAST OF DALE",
        "BLOW A FUSE - THROW A CAR AT THE PLANT",
        "TRAFFIC REPORT - FLY THE 3 CANYON GATES",
        "OPEN MIC - SHADOW RED-1 OR BRING IT DOWN",
        "LAST CALLER - LIFT A BOOM TOWN LOCAL",
        "DEAD AIR - TUNE TWO RELAYS WITH A CAR",
        "MOTOR POOL - STEAL OR WRECK IRON-0",
        "CROSSTALK - HIT BOTH FEEDS WITH VEHICLES",
        "NIGHT SHIFT - EVACUATE A VAULT WORKER",
        "FAILSAFE - BREAK THE TWO COOLANT TANKS",
        "FALSE ECHO - THROW ARMOR THROUGH THE SKY",
        "ALL CLEAR - COVER THE EVACUATION"
    };

    private static final String PAUSE_ALL_OPS_DONE = "SIDE OPS: 12/12 ALL CONTRACTS COMPLETE";
    private static final String[] OP_RADAR_STATIC = {
        "OP 1.1 PARK CAR OR TRACTOR AT 239",
        "OP 1.2 THROW VEHICLE THROUGH RELAY 23",
        "OP 2.1 ENTER CANYON GATE 468",
        "OP 2.2 SHADOW RED-1 3S OR DOWN IT",
        "OP 3.1 LIFT A LOCAL AT 740-795",
        "OP 3.2 HOLD VEHICLE AT WEST RELAY 786",
        "OP 4.1 LIFT IRON-0 OR DESTROY IT",
        "OP 4.2 THROW VEHICLE THROUGH FEED 1104",
        "OP 5.1 LIFT A VAULT WORKER",
        "OP 5.2 BREAK TWO VAULT VESSELS",
        "OP 6.1 THROW TANK OR TRUCK AT SKY 1060",
        "OP 6.2 COVER THE EVACUATION"
    };
    private static final String[] OP21_RADAR_B = new String[81];
    private static final String[] OP21_RADAR_C = new String[81];
    private static final String[] OP41_RADAR_S2 = new String[3];
    private static final String[] OP52_RADAR_S1 = new String[3];
    private static final String[] OP52_RADAR_S3 = new String[5];
    private static final String[][] OP62_RADAR = new String[4][6];

    private static final String[][] TWIST2_RADAR = new String[31][4];
    private static final String[] TWIST3_RADAR = new String[3];
    private static final String[][] TWIST4_RADAR = new String[41][5];
    private static final String[] TWIST5_RADAR = new String[5];
    private static final String[][] TWIST6_RADAR = new String[26][4];

    private static final String[] BEACON_TIME_SUB = new String[81];

    static {
        for (int s = 0; s <= 80; s++) {
            OP21_RADAR_B[s] = "OP 2.1 CLIMB TO 542 - " + s + "S";
            OP21_RADAR_C[s] = "OP 2.1 DIP TO 616 - " + s + "S";
            BEACON_TIME_SUB[s] = s + "S LEFT";
        }
        for (int n = 0; n <= 2; n++) {
            OP41_RADAR_S2[n] = "OP 4.1 PURGE: DESTROY " + n + "/2 A51 TANKS";
            OP52_RADAR_S1[n] = "OP 5.2 BREAK VESSELS " + n + "/2";
        }
        for (int n = 0; n <= 4; n++) {
            OP52_RADAR_S3[n] = "OP 5.2 LIFT OR CLEAR " + n + "/4 GUARDS";
            TWIST5_RADAR[n] = "REACTOR: CLEAR " + n + "/4 GUARDS OR LIFT HALE";
        }
        for (int j = 0; j <= 3; j++) {
            for (int a = 0; a <= 5; a++) {
                OP62_RADAR[j][a] = "OP 6.2 COVER: " + j + "/3 JETS OR " + a + "/5 AIR";
            }
        }
        for (int s = 0; s <= 30; s++) {
            for (int n = 0; n <= 3; n++) {
                TWIST2_RADAR[s][n] = "AMBUSH: HOLD " + s + "S OR KILL " + n + "/3 ARMY";
            }
        }
        for (int n = 0; n <= 2; n++) {
            TWIST3_RADAR[n] = "RADAR: DOWN " + n + "/2 AIR OR REACH RADAR";
        }
        for (int s = 0; s <= 40; s++) {
            for (int n = 0; n <= 4; n++) {
                TWIST4_RADAR[s][n] = "UPLINK: DZ3 JAM " + s + "S OR KILL " + n + "/4 A51";
            }
        }
        for (int s = 0; s <= 25; s++) {
            for (int n = 0; n <= 3; n++) {
                TWIST6_RADAR[s][n] = "ON AIR: HOLD " + s + "S OR KILL " + n + "/3 WAVE";
            }
        }
    }

    private static final String[] SECRET_TEASER_TOASTS = {
        "RETUNE DISH OR WRECK SHACK ABOVE",
        "BOULDER TOO HEAVY - NEED LIFT TIER 2",
        "PANEL SHIELDED - NEED TIER 3 + MODULE",
        "VAULT CASKET LOCKED - NEED LIFT TIER 4"
    };

    private static final String[] SECRET_BEACON_SUBS = {
        "DISH OR HIT",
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
    private static int briefingDelayMs;
    private static int op32HoldMs = 0;
    // The old passive core timer is reserved in RBOR to preserve the v9 layout.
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
    // Dedicated action identities survive incidental action-ring eviction and Continue.
    private static final int[] coreGuardUids = new int[5];
    private static final int[] finalWaveUids = new int[3];

    // A single claw carries a single piece of cargo. Never accept ambient parked cars.
    private static GameObj cargo;
    private static int cargoUid;
    private static int cargoStartX;
    private static int parkingWindowMs;
    private static boolean carrying;
    private static int hvtTapMs;
    private static boolean opInProgress;
    private static int nearestShaft = 1000;

    // 8-slot zero-alloc Thrown Object flight monitor (Precision Throw + Heavy Throw Secrets)
    private static final int THROWN_SLOTS = 8;
    private static final GameObj[] thrownObjs = new GameObj[THROWN_SLOTS];
    private static final int[] thrownTtlMs = new int[THROWN_SLOTS];
    private static final int[] thrownSpeedFp = new int[THROWN_SLOTS];
    private static final int[] thrownUids = new int[THROWN_SLOTS];
    private static final int[] thrownCls = new int[THROWN_SLOTS];
    private static final int[] throwStartX = new int[THROWN_SLOTS];
    private static final int[] throwStartY = new int[THROWN_SLOTS];

    // Live Named HVT state (OP_2_2 RED-1 & OP_4_1 Step 1 IRON-0)
    private static GameObj hvtObj = null;
    private static int hvtUid = Integer.MIN_VALUE;
    private static int hvtOpId = -1;
    private static int hvtMaxHits = 0;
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
                dos.writeInt(vipExfilDwellMs | (vipChaseBonusEarned ? 0x10000 : 0));
                dos.writeInt(op21GateState);
                dos.writeInt(op21TimerMs);
                dos.writeInt(op32HoldMs);
                dos.writeInt(0); // reserved v9 core timer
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
                dos.writeInt(op42ThrowUidCount);
                for (int uid : op42ThrowUids) dos.writeInt(uid);
                for (int uid : coreGuardUids) dos.writeInt(uid);
                for (int uid : finalWaveUids) dos.writeInt(uid);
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
                        if (magic == OPS_RUNSTATE_MAGIC && (ver >= 1 && ver <= OPS_RUNSTATE_VERSION)) {
                            runRematchClaimedMask = dis.readInt() & 0x07;
                            int vOp = dis.readInt();
                            boolean vAb = dis.readBoolean();
                            int vDw = dis.readInt();
                            if (vAb && (vOp == OP_3_1 || vOp == OP_5_1) && !isOpCompleted(vOp)) {
                                activeVipOp = vOp;
                                vipAboard = true;
                                vipExfilDwellMs = clampInt(vDw & 0xFFFF, 0, VIP_EXFIL_DWELL_MS);
                                vipChaseBonusEarned = (vDw & 0x10000) != 0;
                            }
                            int gs = dis.readInt();
                            int gt = dis.readInt();
                            if (!isOpCompleted(OP_2_1) && gs >= 1 && gs <= 2 && gt > 0) {
                                op21GateState = gs;
                                op21TimerMs = clampInt(gt, 1, OP21_MAX_MS);
                            }
                            int rawOp32 = dis.readInt();
                            dis.readInt(); // reserved v9 core timer
                            // Even an old completed dwell needs a live second relay sample.
                            op32HoldMs = isOpCompleted(OP_3_2) ? 0
                                : clampInt(rawOp32, 0, 2 * RELAY_LEG_MS - 1);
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
                            if (ver >= 3) {
                                op42ThrowUidCount = clampInt(dis.readInt(), 0, op42ThrowUids.length);
                                for (int i = 0; i < op42ThrowUids.length; i++) op42ThrowUids[i] = dis.readInt();
                                for (int i = 0; i < coreGuardUids.length; i++) coreGuardUids[i] = dis.readInt();
                                for (int i = 0; i < finalWaveUids.length; i++) finalWaveUids[i] = dis.readInt();
                            } else if (activeTwistId == TWIST_CH6) {
                                // Old callbacks accepted abductions and unrelated actions.
                                // Keep the survival timer, but start the confirmed kill count fresh.
                                activeTwistProgress = 0;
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
                resetRunTransientInMemory(); // Reject partially read escorts, cargo and timers.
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
        briefingDelayMs = 4500;
        runRematchClaimedMask = 0;
        activeVipOp = -1;
        vipAboard = false;
        vipChaseBonusEarned = false;
        vipExfilDwellMs = 0;
        op21GateState = 0;
        op21TimerMs = 0;
        op32HoldMs = 0;
        nearestShaft = 1000;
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
        for (int i = 0; i < coreGuardUids.length; i++) coreGuardUids[i] = Integer.MIN_VALUE;
        for (int i = 0; i < finalWaveUids.length; i++) finalWaveUids[i] = Integer.MIN_VALUE;
        clearCargo();
        opInProgress = false;
        for (int i = 0; i < THROWN_SLOTS; i++) {
            thrownObjs[i] = null;
            thrownTtlMs[i] = 0;
            thrownSpeedFp[i] = 0;
            thrownUids[i] = Integer.MIN_VALUE;
            thrownCls[i] = -1;
        }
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
        hvtMaxHits = 0;
        hvtTapMs = 0;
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

        // Decrement teaser cooldowns
        for (int i = 0; i < NUM_SECRETS; i++) {
            if (secretTeaserCdMs[i] > 0) {
                secretTeaserCdMs[i] = secretTeaserCdMs[i] > deltaMs ? secretTeaserCdMs[i] - deltaMs : 0;
            }
        }
        if (externalDamageFrameGuardMs > 0) {
            externalDamageFrameGuardMs = externalDamageFrameGuardMs > deltaMs ? externalDamageFrameGuardMs - deltaMs : 0;
        }

        // Passive player hull damage watermark (captures all damage sources cleanly w/o double-counting!)
        syncPlayerDamageWatermark();

        // 1. Auto-sync Chapter Story Twists (TWIST_CH2..TWIST_CH6)
        checkAndUpdateStoryTwists(playerTileX, playerTileY, deltaMs);

        // 2. Check Op start/discovery triggers (Comms briefings)
        briefingDelayMs = Math.max(0, briefingDelayMs - deltaMs);
        if (briefingDelayMs == 0 && !CommsDialogUI.isActiveOrQueued()
                && !RebornBosses.isBossActive() && !RebornBosses.isBossPending()) {
            checkOpDiscoveryTriggers(playerTileX, playerTileY);
        }

        // 3. Process active Delivery cargo (OP_1_1 & OP_6_1)
        updateDeliveryCargo(deltaMs);

        // 4. Process in-flight Thrown Objects (OP_1_2, OP_4_2, SEC_2/3/4)
        updateThrownMonitor(deltaMs);

        // 5. Process OP_2_1 3-Gate Timed Blitz
        updateOp21Blitz(playerTileX, playerTileY, deltaMs);

        // 6. Process Named HVTs (OP_2_2 RED-1 & OP_4_1 Step 1 IRON-0)
        updateActiveHvt(playerTileX, playerTileY, deltaMs);

        // 7. Process VIP Extraction Pillars (OP_3_1 & OP_5_1)
        updateVipExtraction(playerTileX, playerTileY, deltaMs);

        updateRelay(playerTileX, playerTileY, deltaMs);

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
        if (actionType != 0 && actionType != 1 && actionType != 3) {
            return;
        }

        // Final wave needs confirmed military destruction, not an abduction or
        // precursor callback. Its own identity set is independent of the global ring.
        if (activeTwistId == TWIST_CH6 && actionType == 3 && tileX >= 896 && tileY < 16
                && isMilitaryOrAir(objType, objClass) && rememberUnique(finalWaveUids, objUid)) {
            if (++activeTwistProgress >= 3) completeTwist(TWIST_CH6);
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

        // Guard clearance is based on actual capture/destruction, with a separate
        // identity set so even a late notification for the key carrier cannot score.
        if (isOpUnlocked(OP_5_2) && !isOpCompleted(OP_5_2) && tileX >= 990 && tileY >= 16
                && objClass == 22 && (actionType == 1 || actionType == 3)
                && (opsStepMask & STEP_OP52_VESSELS_DONE) != 0) {
            if ((opsStepMask & STEP_OP52_RING_DONE) == 0) {
                if (actionType == 1 && rememberUnique(coreGuardUids, objUid)) cutCoreInterlock();
            } else if (rememberUnique(coreGuardUids, objUid)) {
                if (++opsProgress[OP_5_2] >= 4) completeOp(OP_5_2, false);
                else {
                    save();
                    showWorldToast("VAULT GUARD CLEARED: " + opsProgress[OP_5_2] + "/4", 0xFFFF6644, false);
                }
            }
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

        // Interceptors count only on the escape route. Settle the bounty at handoff,
        // never upon a kill; death and retry cannot farm the same passengers.
        if (vipAboard && !vipChaseBonusEarned && (actionType == 0 || actionType == 3)
                && isMilitaryOrAir(objType, objClass)
                && ((activeVipOp == OP_3_1 && tileX >= 688 && tileX <= 795 && tileY < 16)
                || (activeVipOp == OP_5_1 && tileX >= 992 && tileY >= 12))) {
            vipChaseBonusEarned = true;
            showWorldToast("ESCORT CLEAR - QUICK HANDOFF", 0xFFFFD25A, false);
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
                showWorldToast("PASSENGER ABOARD - WEST TO 695", 0xFF39FF88, false);
                enqueueComms(
                    CommsDialogUI.SPEAKER_KANE,
                    "A WITNESS JUST LEFT BOOM TOWN BY AIR.",
                    "CLOSE THE ROAD. YES, I HEARD WHAT I SAID.",
                    6400, true);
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
                showWorldToast("WORKER ABOARD - TAKE EITHER SHAFT", 0xFF38E8FF, false);
                enqueueComms(
                    CommsDialogUI.SPEAKER_ARCHON,
                    "I KNOW THAT VOICE. SHE READ THE NIGHT ROLL.",
                    "THERE IS DAYLIGHT AT BOTH ENDS OF THIS CELL.",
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
            }
        }

        // Cover both shaft exits. A cleared radar can stop jets, so helicopters count too.
        if (actionType == 3 && isOpUnlocked(OP_6_2) && !isOpCompleted(OP_6_2)
                && !airLaneClear() && tileX >= 896 && tileY < 14) {
            boolean isJet = (objClass == 31 || objType == 9);
            boolean isHeli = (objClass == 27 || objType == 8);
            if (isJet || isHeli) {
                markOpDiscoveredSilent(OP_6_2);
                opsProgress[OP_6_2]++;
                if (isJet) {
                    op62JetKills++;
                }
                if (op62JetKills >= 3 || opsProgress[OP_6_2] >= 5) {
                    if (opsProgress[OP_6_2] == 5 || op62JetKills == 3 && isJet) {
                        showWorldToast("LANE CLEAR - CHECK IN AT 960", 0xFF39FF88, false);
                    }
                }
                save();
            }
        }

        // 8. Ability-Gated Underground Secrets world-action hooks (STRICT gates — zero dwell bypass!)
        // SEC_1's physical route is a fast throw through the vault seal (see checkThrownAtCoords).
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
        clearCargo();
        for (int i = 0; i < THROWN_SLOTS; i++) {
            if (thrownObjs[i] == obj) clearThrow(i);
        }
        if (obj.fpPos != null && isVehicle(obj)) {
            cargo = obj;
            carrying = true;
            cargoUid = obj.uid;
            cargoStartX = TiledLevel.worldToTileX(obj.fpPos[0]);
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
        if (obj == cargo && obj.uid == cargoUid) {
            carrying = false;
            if (speedFp < DROP_MAX_SPEED_FP && isOp11Vehicle(obj)
                    && absInt(cargoStartX - SHACK_PARKING_X) > 4
                    && obj.fpPos != null && absInt(TiledLevel.worldToTileX(obj.fpPos[0]) - SHACK_PARKING_X) <= 4) {
                parkingWindowMs = 3500;
            } else {
                clearCargo();
            }
        }
        if (speedFp >= THROW_SPEED_MIN_FP && obj.fpPos != null) {
            trackThrownObj(obj, speedFp);
            int tx = TiledLevel.worldToTileX(obj.fpPos[0]);
            int ty = obj.fpPos[1] >> 20;
            // Secret throw gates use the release position too. Precision ops require flight.
            checkThrownAtCoords(-1, obj.uid, obj.objClass, tx, ty, speedFp, false);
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

        if (coreNeedsKey() && absInt(tx - 1046) <= 6 + radTiles && ty >= 18) {
            cutCoreInterlock();
        }

        // SEC_1 accepts either outcome of the radio encounter.
        if (!isSecretCleared(SEC_1_DALE_VAULT)
                && tx >= (205 - radTiles) && tx <= (235 + radTiles) && ty >= 18) {
            if (radioVaultReady()) {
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
        return discountForParts(getBlueprintFragments(shipIdx));
    }

    private static int discountForParts(int parts) {
        // Two local jobs are enough to matter, even before a secret or rematch.
        return parts >= 3 ? BP_DISCOUNT_PCT : parts == 2 ? 14 : parts == 1 ? 6 : 0;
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
        // The worker and the reactor share the same basement. Never send a pilot
        // down a second time just because the passenger already reached daylight.
        if ((opId & 1) == 0 || opId == OP_5_2) {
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

    public static boolean isOpInProgress() {
        return opInProgress;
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
        // Only the nearest local contract may cut in. In particular, arriving at
        // Area 51 after the credits must not enqueue six old briefings.
        if (activeTwistId >= 0 || vipAboard || op21GateState > 0) return;
        int op = selectSpotlightOpId(ptx, pty);
        if (op < 0 || isOpDiscovered(op) || absInt(ptx - OP_HOME_X[op]) > 38) return;
        // Let the first harvest establish the premise before pitching a detour.
        if (CampaignManager.getStageIndex() == CampaignManager.STAGE_1A) return;
        if ((op == OP_5_1 || op == OP_5_2) != (pty >= 16)) return;
        discoverOpWithBriefing(op);
    }

    private static void markOpDiscoveredSilent(int opId) {
        if (opId >= 0 && opId < NUM_OPS) {
            opsDiscoveredMask |= (1 << opId);
        }
    }

    private static void discoverOpWithBriefing(int opId) {
        markOpDiscoveredSilent(opId);
        switch (opId) {
            case OP_1_1:
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "POWER'S OUT. I CAN RUN THE MIC OFF A CAR BATTERY.",
                    "PARK ONE EAST OF THE MAST. RUBBER SIDE DOWN.", 5200, false);
                break;
            case OP_1_2:
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "THAT PLANT IS SENDING THE SAME FIVE BEEPS ALL DAY.",
                    "TRY THROWING A TRUCK THROUGH THE RELAY.", 5200, false);
                break;
            case OP_2_1:
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "THREE TRAFFIC CAMERAS. ONE EMPTY HIGHWAY.",
                    "FLY THE GATES. I'LL SEE WHO'S WATCHING.", 5200, false);
                break;
            case OP_2_2:
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "RED-1 HAS A STUCK MIC. STAY CLOSE FOR THREE SECONDS.",
                    "OR BRING IT DOWN. THERE'S ALWAYS THE RECORDER.", 5200, false);
                break;
            case OP_3_1:
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "BOOM TOWN'S EVACUATION BUS IS STILL IN THE GARAGE.",
                    "GIVE SOMEBODY A LIFT WEST OF THE ROADBLOCK.", 5200, false);
                break;
            case OP_3_2:
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "A CAR ROOF MAKES A FINE ANTENNA.",
                    "HOLD ONE UNDER YOUR CLAW AT BOTH RELAYS.", 5200, false);
                break;
            case OP_4_1:
                enqueueComms(CommsDialogUI.SPEAKER_VANCE,
                    "IRON-0 HAS THE CONVOY LOG. LIFT IT ABOVE THE ROAD.",
                    "IF IT BLOWS, GET THE TWO BACKUPS FROM ITS ESCORT.", 5200, false);
                break;
            case OP_4_2:
                enqueueComms(CommsDialogUI.SPEAKER_VANCE,
                    "TWIN FEEDS. ONE LISTENS, ONE REPEATS.",
                    "THROW A VEHICLE THROUGH EACH, WEST FIRST.", 5200, false);
                break;
            case OP_5_1:
                enqueueComms(CommsDialogUI.SPEAKER_HALE,
                    "NIGHT SHIFT NEVER GOT AN EVACUATION ORDER.",
                    "TAKE A WORKER UP EITHER SHAFT.", 5200, false);
                break;
            case OP_5_2:
                enqueueComms(CommsDialogUI.SPEAKER_HALE,
                    "TWO BROKEN COOLANT VESSELS WILL TRIP THE FAILSAFE.",
                    "THEN LIFT A GUARD FOR HIS KEY OR PULSE THE CORE.", 5200, false);
                break;
            case OP_6_1:
                enqueueComms(CommsDialogUI.SPEAKER_VANCE,
                    "THEIR RADAR CAN'T TELL A SAUCER FROM A FLYING TANK.",
                    "PUT ONE THROUGH THE SKY MARKER. A TRUCK WORKS TOO.", 5200, false);
                break;
            case OP_6_2:
                enqueueComms(CommsDialogUI.SPEAKER_VANCE,
                    "KEEP THE AIR ABOVE BOTH SHAFTS CLEAR FOR THE BUS.",
                    "CHECK IN OVER THE WEST RUNWAY WHEN IT'S SAFE.", 5200, false);
                break;
        }
        save();
    }

    private static void clearCargo() {
        cargo = null;
        carrying = false;
        parkingWindowMs = 0;
    }

    private static boolean isVehicle(GameObj obj) {
        return isOp11Vehicle(obj) || isOp61Vehicle(obj);
    }

    private static void updateDeliveryCargo(int deltaMs) {
        if (cargo == null) return;
        if (cargo.deleted || cargo.uid != cargoUid || cargo.fpPos == null
                || (cargo.numHitsToDestroy > 0 && cargo.numDamageHits >= cargo.numHitsToDestroy)) {
            clearCargo();
            return;
        }
        int tx = TiledLevel.worldToTileX(cargo.fpPos[0]);
        int ty = cargo.fpPos[1] >> 20;
        if (carrying) {
            if (!cargo.grabbed) {
                clearCargo();
            } else if (cargo == hvtObj && hvtOpId == OP_4_1 && tx >= 896 && ty <= 8) {
                clearHvtRuntime();
                completeOp(OP_4_1, false);
            }
            return;
        }
        parkingWindowMs -= deltaMs;
        if (parkingWindowMs <= 0 || cargo.grabbed || absInt(tx - SHACK_PARKING_X) > 4 || ty >= 16) {
            clearCargo();
            return;
        }
        if (ty >= 10 && (cargo.atRest || (cargo.fpVel != null && VecMath.len2d(cargo.fpVel) < DROP_MAX_SPEED_FP))
                && isOpUnlocked(OP_1_1) && !isOpCompleted(OP_1_1)) {
            clearCargo();
            completeOp(OP_1_1, cleanDamageTaken[CLEAN_IDX_OP11] <= 25);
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
        throwStartX[slot] = obj.fpPos[0];
        throwStartY[slot] = obj.fpPos[1];
    }

    private static void clearThrow(int i) {
        thrownObjs[i] = null;
        thrownTtlMs[i] = 0;
    }

    private static void updateThrownMonitor(int deltaMs) {
        for (int i = 0; i < THROWN_SLOTS; i++) {
            GameObj obj = thrownObjs[i];
            if (obj == null || thrownTtlMs[i] <= 0) {
                continue;
            }
            thrownTtlMs[i] -= deltaMs;
            if (obj.deleted || obj.uid != thrownUids[i] || obj.grabbed || obj.atRest || thrownTtlMs[i] <= 0) {
                thrownObjs[i] = null;
                thrownTtlMs[i] = 0;
                continue;
            }
            if (obj.fpPos != null) {
                int tx = TiledLevel.worldToTileX(obj.fpPos[0]);
                int ty = obj.fpPos[1] >> 20;
                if (checkThrownAtCoords(i, thrownUids[i], thrownCls[i], tx, ty, thrownSpeedFp[i], false)) {
                    thrownObjs[i] = null;
                    thrownTtlMs[i] = 0;
                }
            }
        }
    }

    private static void checkThrownImpactOnDestroy(int uid, int objClass, int tileX, int tileY) {
        for (int i = 0; i < THROWN_SLOTS; i++) {
            if (thrownTtlMs[i] > 0 && thrownUids[i] == uid) {
                if (thrownObjs[i] != null && thrownObjs[i].uid == uid && objClass == thrownCls[i]) {
                    checkThrownAtCoords(i, uid, objClass, tileX, tileY, thrownSpeedFp[i], true);
                }
                thrownObjs[i] = null;
                thrownTtlMs[i] = 0;
                return;
            }
        }
    }

    private static boolean checkThrownAtCoords(int slot, int uid, int objClass, int tx, int ty, int speedFp, boolean destroyed) {
        boolean consumed = false;
        GameObj shot = slot >= 0 ? thrownObjs[slot] : null;
        // Precision objectives are spatial targets. Require a full tile of
        // independent flight AND entry from outside the target area. A live
        // projectile must still be moving fast; impact can consume its velocity.
        if (shot != null && shot.fpPos != null && speedFp >= THROW_SPEED_MIN_FP
                && (destroyed || (shot.fpVel != null && VecMath.len2d(shot.fpVel) >= THROW_SPEED_MIN_FP))
                && (absInt(shot.fpPos[0] - throwStartX[slot]) >= (16 << 16)
                || absInt(shot.fpPos[1] - throwStartY[slot]) >= (16 << 16))) {
            int sx = TiledLevel.worldToTileX(throwStartX[slot]);
            int sy = throwStartY[slot] >> 20;
            if (isVehicle(shot) && isOpUnlocked(OP_1_2) && !isOpCompleted(OP_1_2)
                    && absInt(tx - 23) <= 5 && ty >= 7 && ty <= 14
                    && (absInt(sx - 23) > 5 || sy < 7 || sy > 14)) {
                completeOp(OP_1_2, false);
                return true;
            }
            if (isVehicle(shot) && isOpUnlocked(OP_4_2) && !isOpCompleted(OP_4_2)
                    && absInt(tx - arrayFeedX()) <= 4 && ty >= 8 && ty <= 14
                    && (absInt(sx - arrayFeedX()) > 4 || sy < 8 || sy > 14)
                    && !isOp42UidAlreadyCounted(uid)) {
                markOpDiscoveredSilent(OP_4_2);
                recordOp42Uid(uid);
                if (++opsProgress[OP_4_2] >= 2) {
                    completeOp(OP_4_2, false);
                } else {
                    save();
                    showWorldToast("WEST FEED CUT - NEW VEHICLE EAST", 0xFFFFAA33, false);
                }
                return true;
            }
            if (isOp61Vehicle(shot) && isOpUnlocked(OP_6_1) && !isOpCompleted(OP_6_1)
                    && absInt(tx - SKY_ECHO_X) <= 5 && ty >= 4 && ty <= 8
                    && (absInt(sx - SKY_ECHO_X) > 5 || sy < 4 || sy > 8)) {
                completeOp(OP_6_1, cleanDamageTaken[CLEAN_IDX_OP61] <= 40);
                return true;
            }
        }

        if (!isSecretCleared(SEC_1_DALE_VAULT) && radioVaultReady()
                && absInt(tx - 229) <= 5 && ty >= 20 && ty <= 28 && speedFp >= THROW_SPEED_MIN_FP) {
            completeSecret(SEC_1_DALE_VAULT);
            consumed = true;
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

    private static boolean rememberUnique(int[] ids, int uid) {
        if (uid == Integer.MIN_VALUE) return false;
        int free = -1;
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] == uid) return false;
            if (free < 0 && ids[i] == Integer.MIN_VALUE) free = i;
        }
        if (free < 0) return false;
        ids[free] = uid;
        return true;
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

    private static int arrayFeedX() {
        return opsProgress[OP_4_2] == 0 ? ARRAY_WEST : ARRAY_EAST;
    }

    private static void updateOp21Blitz(int ptx, int pty, int deltaMs) {
        if (!isOpUnlocked(OP_2_1) || isOpCompleted(OP_2_1)) {
            op21GateState = 0;
            op21TimerMs = 0;
            return;
        }
        if (op21GateState == 0) {
            // The first pass belongs to the tow lesson. Fly back through the
            // starting gate to race, or enter it empty-handed on a later pass.
            if (CampaignManager.getStageIndex() == CampaignManager.STAGE_2B) return;
            if (absInt(ptx - 468) <= 6 && absInt(pty - 9) <= 2) {
                markOpDiscoveredSilent(OP_2_1);
                op21GateState = 1;
                op21TimerMs = OP21_START_MS;
                cleanDamageTaken[CLEAN_IDX_OP21] = 0;
                cleanFlakHitMask &= ~(1 << CLEAN_IDX_OP21);
                SoundBank.sfxPlay(41, false, 95, 0);
                showWorldToast("CLIMB TO THE HIGH GATE AT 542", 0xFF39FF88, false);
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
            if (absInt(ptx - 542) <= 6 && absInt(pty - 6) <= 1) {
                op21GateState = 2;
                op21TimerMs += OP21_CHECKPOINT_ADD_MS;
                if (op21TimerMs > OP21_MAX_MS) {
                    op21TimerMs = OP21_MAX_MS;
                }
                SoundBank.sfxPlay(41, false, 100, 0);
                showWorldToast("+38S - DIP TO THE LOW GATE AT 616", 0xFFFFD25A, false);
            }
        } else if (op21GateState == 2) {
            if (absInt(ptx - 616) <= 6 && absInt(pty - 9) <= 1) {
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
            if (hvtObj.uid != hvtUid) {
                softResetHvt();
                return;
            }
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
            if (hvtOpId == OP_2_2) {
                boolean close = absInt(ptx - htx) <= 4 && absInt(pty - (hvtWorldPos[1] >> 20)) <= 3;
                hvtTapMs = close ? hvtTapMs + deltaMs : 0;
                if (hvtTapMs >= TAP_MS) {
                    clearHvtRuntime();
                    completeOp(OP_2_2, false);
                    return;
                }
            }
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
            tryPromoteWorldHvt(OP_2_2, ptx);
        } else if (isOpUnlocked(OP_4_1) && !isOpCompleted(OP_4_1)
                && (opsStepMask & STEP_OP41_IRON0_DOWN) == 0
                && ptx >= 896 && pty < 16) {
            tryPromoteWorldHvt(OP_4_1, ptx);
        }
    }

    private static void tryPromoteWorldHvt(int targetOpId, int ptx) {
        Vector<?> list = GameLogic.world.vecObjectList;
        int n = list.size();
        boolean seekResume = (pendingResumeHvtUid != Integer.MIN_VALUE && pendingResumeHvtOpId == targetOpId);
        GameObj chosen = null;
        boolean resumedMatch = false;
        int closest = 66;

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
            int distance = absInt(ptx - tx);
            if (distance < closest && (obj.numHitsToDestroy <= 0 || obj.numDamageHits < obj.numHitsToDestroy)) {
                chosen = obj;
                closest = distance;
            }
        }

        if (chosen == null) {
            return;
        }
        if (pendingResumeHvtOpId == targetOpId) {
            pendingResumeHvtUid = Integer.MIN_VALUE;
            pendingResumeHvtOpId = -1;
        }

        // Name the nearest real unit. Rewriting its health would leave an
        // overpowered vanilla enemy behind after tapping the radio or escaping.
        hvtObj = chosen;
        hvtUid = chosen.uid;
        hvtOpId = targetOpId;
        hvtMaxHits = chosen.numHitsToDestroy;
        hvtLostTimerMs = hvtTapMs = 0;
        hvtWorldPos[0] = chosen.fpPos[0];
        hvtWorldPos[1] = chosen.fpPos[1];
        markOpDiscoveredSilent(targetOpId);
        if (!resumedMatch) {
            showWorldToast(targetOpId == OP_2_2 ? "RED-1 - SHADOW FOR 3S OR DOWN IT"
                : "IRON-0 - LIFT HIGH OR WRECK IT", getHvtColor(), false);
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
            // A damaged record needs both halves of the escort log.
            enqueueComms(
                CommsDialogUI.SPEAKER_VEX,
                "THAT MANIFEST IS CLASSIFIED, UNIT-09.",
                "YOU HAVE NO REASON TO COUNT THE RETURN TRIPS.",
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
        nearestShaft = ptx < 1068 ? 1000 : 1135;
        if (!vipAboard) return;
        boolean town = activeVipOp == OP_3_1;
        boolean atExit = town ? absInt(ptx - 695) <= 7 && pty <= 14
            : absInt(ptx - nearestShaft) <= 8 && pty <= 11;
        vipExfilDwellMs = atExit ? vipExfilDwellMs + (vipChaseBonusEarned ? 2 * deltaMs : deltaMs) : 0;
        if (vipExfilDwellMs >= VIP_EXFIL_DWELL_MS) {
            int op = activeVipOp;
            boolean bonus = vipChaseBonusEarned;
            vipAboard = vipChaseBonusEarned = false;
            activeVipOp = -1;
            vipExfilDwellMs = 0;
            if (bonus && !isOpCompleted(op)) {
                grantOpsCrystalsSafe(town ? 250 : 350, town ? "ESCORT +250 CR" : "ESCORT +350 CR", 0xFFFFD25A);
            }
            completeOp(op, false);
        }
    }

    private static boolean airLaneClear() {
        return op62JetKills >= 3 || opsProgress[OP_6_2] >= 5;
    }

    private static int relayX() {
        return op32HoldMs < RELAY_LEG_MS ? 786 : 812;
    }

    private static void updateRelay(int x, int y, int deltaMs) {
        if (isOpUnlocked(OP_3_2) && !isOpCompleted(OP_3_2) && carrying
                && absInt(x - relayX()) <= 6 && y >= 4 && y <= 13) {
            int prev = op32HoldMs;
            op32HoldMs += deltaMs;
            if (op32HoldMs >= 2 * RELAY_LEG_MS) {
                completeOp(OP_3_2, false);
            } else if (prev < RELAY_LEG_MS && op32HoldMs >= RELAY_LEG_MS) {
                op32HoldMs = RELAY_LEG_MS;
                showWorldToast("WEST TUNED - CARRY TO 812", 0xFF39FF88, false);
            }
        }
        if (isOpUnlocked(OP_6_2) && !isOpCompleted(OP_6_2) && airLaneClear()
                && absInt(x - 960) <= 6 && absInt(y - 7) <= 2) {
            completeOp(OP_6_2, (cleanFlakHitMask & (1 << CLEAN_IDX_OP62)) == 0
                && cleanDamageTaken[CLEAN_IDX_OP62] <= 50);
        }
    }

    private static boolean coreNeedsKey() {
        return isOpUnlocked(OP_5_2) && !isOpCompleted(OP_5_2)
            && (opsStepMask & STEP_OP52_VESSELS_DONE) != 0 && (opsStepMask & STEP_OP52_RING_DONE) == 0;
    }

    private static void cutCoreInterlock() {
        opsStepMask |= STEP_OP52_RING_DONE;
        opsProgress[OP_5_2] = 0;
        save();
        showWorldToast("INTERLOCK CUT - CLEAR 4 GUARDS", 0xFF38E8FF, false);
    }

    private static void advanceOp52VesselProgress() {
        opsProgress[OP_5_2]++;
        if (opsProgress[OP_5_2] >= 2) {
            opsStepMask |= STEP_OP52_VESSELS_DONE;
            opsProgress[OP_5_2] = 0;
            save();
            SoundBank.sfxPlay(41, false, 100, 0);
            showWorldToast("LIFT GUARD OR USE MODULE AT 1046", 0xFF38E8FF, false);
            enqueueComms(
                CommsDialogUI.SPEAKER_ARCHON,
                "THE LOCK NEEDS A GUARD. YOUR CLAW CAN PROVIDE ONE.",
                "A MODULE AT THE CORE CAN ALSO OPEN IT.",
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
                    grantOpsCrystalsSafe(OP_CLEAN_BONUSES[OP_1_1], "CLEAN DROP: +250 CR", 0xFFFFD25A);
                }
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "THE BATTERY WORKS. I CAN HEAR THE EVACUATION BAND.",
                    "AND SOMEBODY WANTS TO KNOW WHERE HIS CAR IS.",
                    5200, false);
                break;

            case OP_1_2:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 1, 1), 0xFF38E8FF);
                awardBlueprintFragment(1, 1, null);
                // Plot Twist #1: Vex hurriedly orders a log purge!
                enqueueComms(CommsDialogUI.SPEAKER_VEX,
                    "DISREGARD THE FIVE PULSES. IT IS AN EMPTY CHANNEL.",
                    "DELETE THE RECORDING.",
                    5200, false);
                break;

            case OP_2_1:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 3, 2), 0xFF39FF88);
                awardBlueprintFragment(3, 2, null);
                if (cleanBonusEarned) {
                    grantOpsCrystalsSafe(OP_CLEAN_BONUSES[OP_2_1], "CLEAN BLITZ BONUS: +350 CR", 0xFFFFD25A);
                }
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "I KNOW THAT ROAR. ONE OF THOSE CAMERAS IS AIRBORNE.",
                    "SOMEBODY'S LISTENING FROM A CHOPPER.",
                    5200, false);
                break;

            case OP_2_2:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 4, 2), 0xFFFF6644);
                awardBlueprintFragment(4, 2, null);
                enqueueComms(CommsDialogUI.SPEAKER_KANE,
                    "RED-1, YOU ARE STILL ON THE PUBLIC FREQUENCY.",
                    "DO NOT READ THE PICKUP LIST. RED-1?",
                    5200, false);
                break;

            case OP_3_1:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 6, 3), 0xFF39FF88);
                awardBlueprintFragment(6, 3, null);
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "OUR CALLER SAW THE BUSES. ALL FIVE.",
                    "THEY WENT INTO THE BASE WITH THE WINDOWS PAINTED.",
                    5200, false);
                break;

            case OP_3_2:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 7, 3), 0xFF39FF88);
                awardBlueprintFragment(7, 3, null);
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "FIVE NAMES ON THE TAPE. FIVE NAMES ON THE MANIFEST.",
                    "THAT'S A LOT OF PAPERWORK FOR AN EMPTY CHANNEL.",
                    5200, false);
                break;

            case OP_4_1:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 9, 4), 0xFFFFD25A);
                awardBlueprintFragment(9, 4, null);
                enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                    "FIVE TRIPS INTO THE DESERT. FIVE EMPTY TRIPS BACK.",
                    "THEY WERE STILL ALIVE WHEN THEY ARRIVED.",
                    5200, false);
                break;

            case OP_4_2:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 10, 4), 0xFFFFAA33);
                awardBlueprintFragment(10, 4, null);
                enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                    "I HEAR THE WIND AGAIN.",
                    "IT HAS BEEN A VERY LONG TIME.",
                    5200, false);
                break;

            case OP_5_1:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 12, 5), 0xFF38E8FF);
                awardBlueprintFragment(12, 5, null);
                enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                    "THE WORKER HAS A LIST OF EVERYONE STILL BELOW.",
                    "IT'S WRITTEN ON THE BACK OF A LUNCH ORDER.",
                    5200, false);
                break;

            case OP_5_2:
                relicMask |= (1 << RELIC_4_TITANIUM_HULL);
                grantOpsCrystalsSafe(baseCr, "OP CLEAR: +4800 CR + TITANIUM HULL", 0xFFFFD25A);
                enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                    "THE COOLANT PUMPS HAVE STOPPED.",
                    "NOW I CAN HEAR THEM KNOCKING ON THE OTHER SIDE.",
                    5200, false);
                break;

            case OP_6_1:
                grantOpsCrystalsSafe(baseCr, buildFragOpToast(baseCr, 13, 5), 0xFF4DA6FF);
                awardBlueprintFragment(13, 5, null);
                if (cleanBonusEarned) {
                    grantOpsCrystalsSafe(OP_CLEAN_BONUSES[OP_6_1], "CLEAN DECOY: +450 CR", 0xFFFFD25A);
                }
                enqueueComms(CommsDialogUI.SPEAKER_VANCE,
                    "THE CONTROLLER JUST LOGGED A TANK AT CRUISING HEIGHT.",
                    "I'M KEEPING THAT TAPE.",
                    5200, false);
                break;

            case OP_6_2:
                relicMask |= (1 << RELIC_5_SLIPSTREAM_GYRO);
                grantOpsCrystalsSafe(baseCr, "OP CLEAR: +5800 CR + SLIPSTREAM GYRO", 0xFF39FF88);
                if (cleanBonusEarned) {
                    grantOpsCrystalsSafe(OP_CLEAN_BONUSES[OP_6_2], "CLEAN AIRSPACE BONUS: +450 CR", 0xFFFFD25A);
                }
                enqueueComms(CommsDialogUI.SPEAKER_DALE,
                    "51.9 FM. THE LAST BUS JUST CLEARED THE COUNTY LINE.",
                    "AND NOW, BY POPULAR REQUEST, A LITTLE QUIET.",
                    5200, false);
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
                "RETUNE THE DISH OR KNOCK OUT THE SHACK ABOVE.",
                "THEN THROW THROUGH THE SEAL OR USE YOUR MODULE.",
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
        showWorldToast(secId == SEC_1_DALE_VAULT && radioVaultReady()
            ? "THROW OR USE MODULE IN VAULT" : SECRET_TEASER_TOASTS[secId], 0xFFFFD25A, false);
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
                "THE TAG IS CALLING A CARRIER. IT ANSWERED.",
                "THIRTY SECONDS. OR TAKE OUT THREE PATROLS.",
                5200, true);
        } else if (twistId == TWIST_CH3) {
            activeTwistTimerMs = 35000;
            enqueueComms(CommsDialogUI.SPEAKER_VANCE,
                "THAT CODE IS FROM THE FIVE IN THE VAULT.",
                "STAY LOW. MY ESCORT STILL HAS YOU ON RADAR.",
                5200, true);
        } else if (twistId == TWIST_CH4) {
            activeTwistTimerMs = 40000;
            enqueueComms(CommsDialogUI.SPEAKER_VEX,
                "PROTOCOL ECLIPSE. LANDING CLEARANCE REVOKED.",
                "YOUR POSITION HAS BEEN FORWARDED TO EARTH.",
                5400, true);
        } else if (twistId == TWIST_CH5) {
            activeTwistTimerMs = 0;
            enqueueComms(CommsDialogUI.SPEAKER_KANE,
                "THOSE CAGES WERE HOLDING THE SHIP ASLEEP.",
                "FIND HALE BEFORE HE OPENS THE EMERGENCY BAND.",
                5200, true);
        } else if (twistId == TWIST_CH6) {
            activeTwistTimerMs = 25000;
            enqueueComms(CommsDialogUI.SPEAKER_VANCE,
                "THE TAPE IS RUNNING. KEEP IT IN THE AIR.",
                "TWENTY FIVE SECONDS OR DROP THREE PATROLS.",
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
                "I KNOW THAT ENGINE. SOME OF IT WAS MINE.",
                "THE BAY OPENS WITH EVERY LAUNCH.",
                5200, true);
        } else if (twistId == TWIST_CH3) {
            grantOpsCrystalsSafe(cr, "TWIST CLEAR: +1600 CR - RADAR EXPOSED", 0xFF4DA6FF);
            enqueueComms(CommsDialogUI.SPEAKER_VANCE,
                "MY ESCORT LOST YOU. I DIDN'T.",
                "I'LL SEE YOU OVER THE DISH.",
                5200, true);
        } else if (twistId == TWIST_CH4) {
            relicMask |= (1 << RELIC_3_AEGIS_MATRIX);
            grantOpsCrystalsSafe(cr, "TWIST CLEAR: +2400 CR + AEGIS MATRIX", 0xFFFFD25A);
            enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                "I HAVE YOUR SIGNAL AGAIN.",
                "YOU CAN LAND AT THE BASE NOW.",
                5400, true);
        } else if (twistId == TWIST_CH5) {
            grantOpsCrystalsSafe(cr, "VAULT CHANNEL OPEN  +3000 CR", 0xFFE8C85A);
            enqueueComms(CommsDialogUI.SPEAKER_HALE,
                "THE VAULT CHANNEL IS OPEN.",
                "I'VE GOT A CLEAR LINE ALL THE WAY TO THE SKY.",
                5200, true);
        } else if (twistId == TWIST_CH6) {
            grantOpsCrystalsSafe(cr, "TWIST CLEAR: +3500 CR - ARCHON RISING", 0xFFFFD25A);
            enqueueComms(CommsDialogUI.SPEAKER_ARCHON,
                "THE CARRIER IS YOURS, NINE.",
                "THE TRANSMITTER IS STILL INSIDE ME.",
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
        return "+" + baseCr + " CR  " + name + " " + k + "/3  -" + discountForParts(k) + "%";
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
        if (hasActiveHvt() && hvtOpId >= 0 && !isOpCompleted(hvtOpId)
                && absInt(ptx - TiledLevel.worldToTileX(hvtWorldPos[0])) <= 65 && pty < 16) {
            return hvtOpId;
        }
        if (carrying && pty < 16) {
            if (ptx >= 716 && ptx <= 895 && isOpUnlocked(OP_3_2) && !isOpCompleted(OP_3_2)) return OP_3_2;
            if (ptx >= 896 && isOp61Vehicle(cargo) && isOpUnlocked(OP_6_1) && !isOpCompleted(OP_6_1)) return OP_6_1;
        }
        int nearest = -1;
        int best = Integer.MAX_VALUE;
        for (int i = 0; i < NUM_OPS; i++) {
            if (!isOpUnlocked(i) || isOpCompleted(i)) continue;
            int dest = OP_HOME_X[i];
            if (i == OP_4_2) dest = arrayFeedX();
            if (i == OP_3_2) dest = relayX();
            if (i == OP_4_1 && (opsStepMask & STEP_OP41_IRON0_DOWN) != 0) dest = 1055;
            if (i == OP_5_2 && coreNeedsKey()) dest = 1046;
            int distance = absInt(ptx - dest);
            if ((i == OP_5_1 || i == OP_5_2) != (pty >= 16)) distance += 150;
            if (CampaignManager.getChapter() == (i >> 1)) distance -= 30;
            if (distance < best) {
                best = distance;
                nearest = i;
            }
        }
        return nearest;
    }

    private static void refreshHudOutputs(int ptx, int pty) {
        refreshMetaSummaryCache();
        beaconCount = 0;
        opInProgress = activeTwistId >= 0;
        // A timed flight still needs its destination while an alert is live.
        if (activeTwistId >= 0 && (vipAboard || op21GateState > 0)) {
            populateOpHudAndBeacons(vipAboard ? activeVipOp : OP_2_1);
            cachedPauseOpLine = cachedRadarOpLine;
            return;
        }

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
                // Only an actual commitment can hide story guidance. Merely
                // carrying a car or passing a tagged patrol is not accepting an op.
                opInProgress = vipAboard || op21GateState > 0
                    || (spot == OP_2_2 && hvtTapMs > 0)
                    || (spot == OP_3_2 && carrying && absInt(cachedActiveOpTileX - ptx) <= 6)
                    || (spot == OP_6_2 && airLaneClear() && absInt(ptx - 960) <= 12);
                if (opInProgress || isOpDiscovered(spot)) cachedPauseOpLine = cachedRadarOpLine;
            }
        }

        // Append discovered-but-uncleared Underground Secret focal lock-rings (up to MAX_BEACONS)
        for (int s = 0; s < NUM_SECRETS && beaconCount < MAX_BEACONS; s++) {
            if (isSecretDiscovered(s) && !isSecretCleared(s)) {
                addBeacon(SECRET_RADAR_TILE_X[s], SECRET_BEACON_TILE_Y[s],
                    0xFFFFD25A, -1, SECRET_BEACON_TITLES[s],
                    s == SEC_1_DALE_VAULT && radioVaultReady() ? "THROW OR MOD" : SECRET_BEACON_SUBS[s]);
            }
        }
    }

    private static void populateOpHudAndBeacons(int opId) {
        switch (opId) {
            case OP_1_1:
                cachedRadarOpColor = 0xFF39FF88;
                cachedRadarOpLine = OP_RADAR_STATIC[OP_1_1];
                cachedActiveOpTileX = SHACK_PARKING_X;
                addBeacon(SHACK_PARKING_X, 12, 0xFF39FF88, -1, "PARKING", "SOFT DROP");
                break;

            case OP_1_2:
                cachedRadarOpColor = 0xFFFFAA33;
                cachedRadarOpLine = OP_RADAR_STATIC[OP_1_2];
                cachedActiveOpTileX = 23;
                addBeacon(23, 10, 0xFFFFAA33, -1, "PLANT RELAY", "THROW CAR");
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
                    addBeacon(542, 6, 0xFFFFD25A, -1, "GATE B 542", BEACON_TIME_SUB[s]);
                } else {
                    int s = clampInt((op21TimerMs + 999) / 1000, 0, 80);
                    cachedRadarOpLine = OP21_RADAR_C[s];
                    cachedActiveOpTileX = 616;
                    addBeacon(616, 9, 0xFF55FFA8, -1, "FINISH 616", BEACON_TIME_SUB[s]);
                }
                break;

            case OP_2_2:
                cachedRadarOpColor = 0xFFFF4444;
                cachedRadarOpLine = OP_RADAR_STATIC[OP_2_2];
                cachedActiveOpTileX = (hasActiveHvt() && hvtOpId == OP_2_2)
                    ? TiledLevel.worldToTileX(hvtWorldPos[0]) : 565;
                if (hvtTapMs > 0) {
                    addBeacon(cachedActiveOpTileX, hvtWorldPos[1] >> 20, 0xFF39FF88,
                        hvtTapMs * 100 / TAP_MS, "OPEN MIC", "STAY CLOSE");
                }
                break;

            case OP_3_1:
                cachedRadarOpColor = 0xFF39FF88;
                if (vipAboard && activeVipOp == OP_3_1) {
                    cachedRadarOpLine = "OP 3.1 WEST TO 695 - HOLD FOR PICKUP";
                    cachedActiveOpTileX = 695;
                    int pct = clampInt((vipExfilDwellMs * 100) / VIP_EXFIL_DWELL_MS, 0, 100);
                    addBeacon(695, 10, 0xFF55FFA8, pct, "EXFIL 695", "HOLD 1.5S");
                } else {
                    cachedRadarOpLine = OP_RADAR_STATIC[OP_3_1];
                    cachedActiveOpTileX = 768;
                    addBeacon(768, 12, 0xFF39FF88, -1, "BOOM TOWN", "LIFT LOCAL");
                }
                break;

            case OP_3_2:
                cachedRadarOpColor = 0xFF39FF88;
                cachedRadarOpLine = op32HoldMs < RELAY_LEG_MS ? OP_RADAR_STATIC[OP_3_2]
                    : "OP 3.2 HOLD VEHICLE AT EAST RELAY 812";
                cachedActiveOpTileX = relayX();
                addBeacon(relayX(), 9, 0xFF39FF88, (op32HoldMs % RELAY_LEG_MS) * 100 / RELAY_LEG_MS,
                    "RELAY", carrying ? "HOLD 4S" : "BRING CAR");
                break;

            case OP_4_1:
                if ((opsStepMask & STEP_OP41_IRON0_DOWN) == 0) {
                    cachedRadarOpColor = 0xFFFFD25A;
                    cachedRadarOpLine = carrying && cargo == hvtObj ? "OP 4.1 RAISE IRON-0 ABOVE THE ROAD" : OP_RADAR_STATIC[OP_4_1];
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

            case OP_4_2:
                cachedRadarOpColor = 0xFFFFAA33;
                cachedRadarOpLine = opsProgress[OP_4_2] == 0 ? OP_RADAR_STATIC[OP_4_2]
                    : "OP 4.2 THROW NEW VEHICLE THROUGH 1120";
                cachedActiveOpTileX = arrayFeedX();
                addBeacon(arrayFeedX(), 12, 0xFFFFAA33, -1, "FEED", "THROW HERE");
                break;

            case OP_5_1:
                cachedRadarOpColor = 0xFF38E8FF;
                if (vipAboard && activeVipOp == OP_5_1) {
                    cachedRadarOpLine = nearestShaft == 1000 ? "OP 5.1 EXIT WEST 1000 OR EAST 1135"
                        : "OP 5.1 EXIT EAST 1135 OR WEST 1000";
                    cachedActiveOpTileX = nearestShaft;
                    int pct = clampInt((vipExfilDwellMs * 100) / VIP_EXFIL_DWELL_MS, 0, 100);
                    addBeacon(nearestShaft, 9, 0xFF38E8FF, pct, "SKY EXFIL", "HOLD 1.5S");
                } else {
                    cachedRadarOpLine = OP_RADAR_STATIC[OP_5_1];
                    cachedActiveOpTileX = 1085;
                    addBeacon(1085, 32, 0xFFFFD25A, -1, "NIGHT SHIFT", "LIFT STAFF");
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
                    cachedRadarOpColor = 0xFF38E8FF;
                    cachedRadarOpLine = "OP 5.2 LIFT GUARD OR USE MODULE AT 1046";
                    cachedActiveOpTileX = 1046;
                    addBeacon(1046, 25, 0xFF38E8FF, -1, "INTERLOCK", "USE MODULE");
                } else {
                    int n = clampInt(opsProgress[OP_5_2], 0, 4);
                    cachedRadarOpColor = 0xFFFF4444;
                    cachedRadarOpLine = OP52_RADAR_S3[n];
                    cachedActiveOpTileX = 1075;
                    addBeacon(1075, 28, 0xFFFF4444, -1, "KEMPY GUARD", "CLEAR 4");
                }
                break;

            case OP_6_1:
                cachedRadarOpColor = 0xFF4DA6FF;
                cachedRadarOpLine = OP_RADAR_STATIC[OP_6_1];
                cachedActiveOpTileX = SKY_ECHO_X;
                addBeacon(SKY_ECHO_X, 6, 0xFF4DA6FF, -1, "DECOY", "THROW HERE");
                break;

            case OP_6_2: {
                int j = clampInt(op62JetKills, 0, 3);
                int a = clampInt(opsProgress[OP_6_2], 0, 5);
                cachedRadarOpColor = 0xFF39FF88;
                cachedRadarOpLine = airLaneClear() ? "OP 6.2 CHECK IN OVER RUNWAY 960" : OP62_RADAR[j][a];
                cachedActiveOpTileX = 960;
                if (airLaneClear()) addBeacon(960, 7, 0xFF39FF88, -1, "RUNWAY", "CHECK IN");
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

    private static boolean radioVaultReady() {
        return CampaignManager.isRadioDishRelayed()
            || (CampaignManager.getSideQuestMask() & CampaignManager.SIDE_BIT_SHACK_WRECKED) != 0;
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
            if (speaker == CommsDialogUI.SPEAKER_DALE && !RebornNpcWorld.isDaleAlive()) return;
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
