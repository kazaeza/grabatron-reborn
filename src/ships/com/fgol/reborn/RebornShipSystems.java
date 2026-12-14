package com.fgol.reborn;

import com.fgol.game.FrontEnd;
import com.fgol.game.GameApp;
import com.fgol.game.GameLogic;
import com.fgol.game.GameObj;
import com.fgol.game.GameScreen;
import com.fgol.game.MissileWeapon;
import com.fgol.game.ObjPlayer;
import com.fgol.game.ObjPowerUp;
import com.fgol.game.ObjRocket;
import com.fgol.game.ShipBridge;
import com.fgol.game.TargetType;
import com.fgol.lib.gfx.BaseScreen;
import com.fgol.lib.gfx.ClipRect;
import com.fgol.lib.gui.BitmapFont;
import com.fgol.lib.gui.control.GuiControl;
import com.fgol.lib.sys.FixedPoint;
import com.fgol.lib.sys.VecMath;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.platform.system.SoundBank;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Vector;

/**
 * Grabatron: REBORN - 6 Distinct Ship Archetypes, Always-On Class Passives,
 * Claw-First Balanced Tactical Modules (hard 7.5-14s CDs, real ammo, strict boss caps),
 * and Earned-Only Tactical Boosts ({0,0,0} run start, max 1 stored, 18s global CD).
 *
 * Extends MissileWeapon so vanilla ObjRocket.updateHeatSeeking() cast
 * ((MissileWeapon) player.weapon) stays 100% type-safe at runtime.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public class RebornShipSystems extends MissileWeapon {
    public static final int SHIP_SCOUT = 0;
    public static final int SHIP_MUSTAX = 1;
    public static final int SHIP_HORNET = 2;
    public static final int SHIP_TALONATOR = 3;
    public static final int SHIP_XENOCLAW = 4;
    public static final int SHIP_SOLARIS = 5;

    // ZERO automatic starter ammo refills per run (BALANCE_SPEC.md Section 2.1)
    public static final int MIN_STARTER_AMMO_PER_RUN = 0;

    private static final int FP_ONE = 65536;
    private static final int ANGLE_MASK = 16777215;
    private static final int ANGLE_QUARTER = 4194304;
    private static final int ANGLE_FULL = 16777216;

    // =========================================================================
    // 6-SHIP ARCHETYPE PHYSICS MODIFIERS (BALANCE_SPEC.md Section 3, 16.16 FP)
    // =========================================================================

    private static final int[] INERTIA_MULT_FP = {
        75366, // 0 SCOUT: 1.15x snappy accel
        55706, // 1 MUSTAX: 0.85x heavy momentum
        90440, // 2 HORNET: 1.38x razor turn/accel
        51118, // 3 TALONATOR: 0.78x steady fortress
        79954, // 4 XENOCLAW: 1.22x predator agility
        86508  // 5 SOLARIS-0: 1.32x Sovereign precision
    };

    private static final int[] HEAVY_INERTIA_MULT_FP = {
        75366, // 0 SCOUT: 1.15x
        58982, // 1 MUSTAX: 0.90x
        85197, // 2 HORNET: 1.30x
        81920, // 3 TALONATOR: 1.25x ZERO heavy-carry drag!
        79954, // 4 XENOCLAW: 1.22x
        86508  // 5 SOLARIS-0: 1.32x
    };

    private static final int[] CLAW_OUT_SPEED_FP = {
        57672, // 0 SCOUT: 0.88x
        53740, // 1 MUSTAX: 0.82x
        58982, // 2 HORNET: 0.90x
        62915, // 3 TALONATOR: 0.96x
        57672, // 4 XENOCLAW: 0.88x
        61604  // 5 SOLARIS-0: 0.94x
    };

    private static final int[] CHAIN_REACH_MULT_FP = {
        62259, // 0 SCOUT: 0.95x (11.9m)
        65536, // 1 MUSTAX: 1.00x (12.5m)
        81265, // 2 HORNET: 1.24x (15.5m sniper reach!)
        68813, // 3 TALONATOR: 1.05x (13.1m)
        73400, // 4 XENOCLAW: 1.12x (14.0m)
        78643  // 5 SOLARIS-0: 1.20x (15.0m)
    };

    private static final int[] CHAIN_SNAP_MULT_FP = {
        85197, // 0 SCOUT: 1.30x fastest snap!
        62259, // 1 MUSTAX: 0.95x
        77332, // 2 HORNET: 1.18x
        58982, // 3 TALONATOR: 0.90x
        75366, // 4 XENOCLAW: 1.15x
        79954  // 5 SOLARIS-0: 1.22x
    };

    private static final int[] GRAB_RADIUS_MULT_FP = {
        65536, // 0 SCOUT: 1.00x (4.0m)
        68813, // 1 MUSTAX: 1.05x (4.2m)
        62259, // 2 HORNET: 0.95x (3.8m)
        88474, // 3 TALONATOR: 1.35x (5.4m!)
        75366, // 4 XENOCLAW: 1.15x (4.6m)
        79954  // 5 SOLARIS-0: 1.22x (4.9m)
    };

    private static final int[] THROW_VEL_MULT_FP = {
        65536, // 0 SCOUT: 1.00x
        83886, // 1 MUSTAX: 1.28x wrecking throw!
        77332, // 2 HORNET: 1.18x
        75366, // 3 TALONATOR: 1.15x
        75366, // 4 XENOCLAW: 1.15x
        86508  // 5 SOLARIS-0: 1.32x hyper-whip!
    };

    private static final int[] BOSS_CLAW_DMG_MULT_FP = {
        65536, // 0 SCOUT: 1.00x
        78643, // 1 MUSTAX: 1.20x
        75366, // 2 HORNET: 1.15x
        73400, // 3 TALONATOR: 1.12x
        70779, // 4 XENOCLAW: 1.08x
        75366  // 5 SOLARIS-0: 1.15x
    };

    private static final int[] BOSS_STAGGER_MULT_FP = {
        65536, // 0 SCOUT: 1.00x
        65536, // 1 MUSTAX: 1.00x
        65536, // 2 HORNET: 1.00x
        81920, // 3 TALONATOR: 1.25x (+25% longer stagger!)
        65536, // 4 XENOCLAW: 1.00x
        65536  // 5 SOLARIS-0: 1.00x
    };

    private static final int[] ABDUCT_TIME_FP = {
        49152, // 0 SCOUT: 0.75s nimble abduct
        65536, // 1 MUSTAX: 1.00s
        65536, // 2 HORNET: 1.00s
        65536, // 3 TALONATOR: 1.00s
        32768, // 4 XENOCLAW: 0.50s (2x rapid abduct!)
        65536  // 5 SOLARIS-0: 1.00s
    };

    // =========================================================================
    // TACTICAL MODULE SPECS (BALANCE_SPEC.md Section 2.2 - ZERO OP SPAM!)
    // =========================================================================

    public static final String[] MODULE_NAMES = {
        "EMP DISRUPTER",
        "KINETIC PULSE",
        "PRECISION LANCE",
        "GRAVITY WELL",
        "MICRO-SWARM",
        "SINGULARITY BEAM"
    };

    public static final int[] MODULE_COLORS = {
        0xFF38E8FF, // 0 SCOUT: Telemetry Cyan
        0xFFFF9933, // 1 MUSTAX: Kinetic Amber
        0xFF32FF9A, // 2 HORNET: Interceptor Emerald-Teal (distinct from Scout Cyan!)
        0xFFBB66FF, // 3 TALONATOR: Gravity Violet
        0xFFFF4455, // 4 XENOCLAW: Predator Crimson
        0xFFFFD25A  // 5 SOLARIS-0: Precursor Molten Gold
    };

    // Hard per-ship base cooldowns in 16.16 FP seconds: 7.5s, 9.0s, 8.0s, 11.0s, 11.5s, 14.0s
    public static final int[] MODULE_COOLDOWNS_FP = {
        491520, // 7.5s
        589824, // 9.0s
        524288, // 8.0s
        720896, // 11.0s
        753664, // 11.5s
        917504  // 14.0s
    };

    // Reactor Core hard cooldown floor: 3.8s (249037 FP)
    public static final int REACTOR_CORE_CD_FLOOR_FP = 249037;

    // Synced v5 per-cast Boss HP caps & Poise damage (V5_ECONOMY_COMBAT_OVERHAUL.md §3.3)
    public static final int[] MODULE_BOSS_CAPS = {56, 68, 84, 112, 144, 184};
    public static final int[] MODULE_BOSS_POISE = {45, 55, 50, 65, 65, 95};

    // Ship 0: EMP Disrupter (34m radius, 3.5s stun, 6/7 hits, 56 HP boss cap + shield shatter)
    private static final int EMP_DURATION_FP = 42598;       // 0.65s ring expand
    private static final int EMP_MAX_RADIUS = 2228224;      // 34.0m (v9 [C-02])
    private static final int EMP_STUN_DURATION_FP = 229376; // 3.5s stun (v9: zero perma-stun w/ RC Lv.4!)

    // Ship 1: Kinetic Pulse (26m shockwave, 8/5 hits, intact vehicle -30 m/s launcher, 68 HP boss cap)
    private static final int PULSE_DURATION_FP = 36045;     // 0.55s ring expand
    private static final int PULSE_MAX_RADIUS = 1703936;    // 26.0m

    // Ship 2: Precision Lance (6 sniper bolts @ 96 m/s, 48m lock + lead + swept segment test, 84 HP boss cap)
    private static final int LANCE_COUNT = 6;
    private static final int LANCE_INTERVAL_FP = 5898;      // 0.09s burst interval
    private static final int LANCE_SPEED = 6291456;         // 96 m/s
    private static final int LANCE_LIFE_FP = 78643;         // 1.2s max flight
    private static final int LANCE_LOCK_RANGE = 3145728;    // 48.0m AA lock-on range (v9 [C-02])

    // Ship 3: Gravity Well v9 (3.0s..3.6s orbital flak slingshot + 36m non-1-shot AA lockdown + rocket hijack -> implosion slam!)
    public static final int VORTEX_PULL_DURATION_FP = 196608; // 3.00s base (scales up to 3.60s w/ Reactor Core Lv.4)
    private static final int VORTEX_RC_BONUS_PER_LV_FP = 9830; // +0.15s per Reactor Core level (+0.60s at Lv.4 -> 3.60s)
    private static final int VORTEX_POP_DURATION_FP = 29491;  // 0.45s implosion slam visual
    private static final int VORTEX_PULL_RADIUS = 1835008;    // 28.0m ground orbital pull radius
    private static final int VORTEX_AIR_LOCK_RADIUS = 2359296; // 36.0m anti-air lockdown radius (v9 [C-02])
    private static final int VORTEX_ROCKET_RADIUS = 1572864;  // 24.0m enemy rocket hijack radius
    private static final int VORTEX_POP_RADIUS = 1441792;     // 22.0m implosion slam radius
    private static final int VORTEX_FLAK_SCAN_RADIUS = 2752512; // 42.0m anti-air / boss / armor slingshot scan
    private static final int VORTEX_FLAK_INTERVAL_FP = 49152; // 0.75s flak launch cadence (v9 nerf)
    private static final int VORTEX_FLAK_SPEED = 4063232;     // 62.0 m/s orbital flak slingshot speed
    private static final int VORTEX_FLAK_HOMING_FP = 42598;   // 0.65s gentle flak homing curve
    private static final int VORTEX_AIR_CRUNCH_INTERVAL_FP = 75366; // 1.15s structural crunch cadence
    public static final int VORTEX_AIR_CRUNCH_MAX_HITS = 2;   // HARD CAP: max 2 hits/cast (NEVER 1-shots jets or choppers!)
    private static final int VORTEX_MAX_PULLED = 5;
    private static final int VORTEX_MAX_AIR_LOCKED = 6;
    private static final int VORTEX_MAX_STREAKS = 4;
    private static final int VORTEX_STREAK_DUR_FP = 22938;    // 0.35s violet-cyan launch streak

    // Talonator Passive Synergy (always active): Magnetic AA Throw Curve Assist (Companion Tether DELETED in v9!)
    private static final int TALON_AA_CURVE_MIN_UP_VY = -393216; // vy < -6.0 m/s (upward/diagonal throw)
    private static final int TALON_AA_CURVE_MIN_SPEED = 1048576; // speed >= 16.0 m/s
    private static final int TALON_AA_CURVE_RANGE = 2228224;  // 34.0m forward cone scan
    private static final int TALON_AA_CURVE_DUR_FP = 32768;   // 0.50s gentle curve assist
    private static final int BARRIER_OVERLOAD_MIN_SPEED = 1179648; // >= 18.0 m/s thrown barrier overload speed

    // Ship 4: Micro-Swarm (8 spread seekers @ 68 m/s, 46m/42m AA lock, 6/8 hits + rocket intercept + 4 HP leech up to 16 HP)
    private static final int SWARM_COUNT = 8;
    private static final int SWARM_INTERVAL_FP = 4588;      // 0.07s stagger
    private static final int SWARM_SPEED = 4456448;         // 68 m/s
    private static final int SWARM_LIFE_FP = 157286;        // 2.4s max flight
    private static final int SWARM_ACQUIRE_RANGE = 3014656; // 46.0m initial lock-on (v9 [C-02])
    private static final int SWARM_REACQUIRE_RANGE = 2752512; // 42.0m mid-flight reacquire (v9 [C-02])
    private static final int SWARM_CAST_HEAL_CAP = 16;

    // Ship 5: Singularity Beam (44m range + 360-deg air lock, 3.2m beam, 5x7=35 hits, 184 HP boss cap + tick-1/3 shatter)
    private static final int BEAM_CHARGE_FP = 22938;        // 0.35s
    private static final int BEAM_TOTAL_FP = 114688;        // 1.75s total (1.40s fire)
    private static final int BEAM_TICK_INTERVAL_FP = 13107; // 0.20s (7 ticks)
    private static final int BEAM_MAX_RANGE = 2883584;      // 44.0m (v9 [C-02])
    private static final int BEAM_HIT_RADIUS = 209715;      // 3.2m beam
    private static final int BEAM_CONE_HALF = 2560000;      // +/- 55 deg downward (ground fallback)
    private static final int BEAM_TRACK_SPEED = 4194304;    // smooth tracking

    // =========================================================================
    // CLAW-CHARGED TACTICAL CAPACITOR (REBORN v9 - 1 FREE START + 5-HIT CHARGE, MAX 2!)
    // =========================================================================

    public static final int CAP_RUN_START_FREE_CHARGES = 1;
    public static final int CAP_UNITS_PER_CHARGE = 5;
    public static final int CAP_MAX_FREE_CHARGES = 2;
    private static final int CAP_THROW_ICD_FP = 52429; // 0.80s ICD on fast-throw credit
    private static final String[] CAP_BADGE_LABELS = {"", "CAP +1", "CAP +2"};

    // =========================================================================
    // EARNED-ONLY TACTICAL BOOSTS (BALANCE_SPEC.md Section 2.3 + v3 Reachability)
    // =========================================================================

    public static final int BOOST_SUBTYPE_BASE = 10;
    public static final int BOOST_PHASE_FOCUS = 0;
    public static final int BOOST_AEGIS_REFLECT = 1;
    public static final int BOOST_TITAN_CLAW = 2;

    private static final String[] BOOST_NAMES = {
        "PHASE FOCUS",
        "AEGIS REFLECT",
        "TITAN CLAW"
    };

    private static final String[] BOOST_BADGE_LABELS = {
        "[Y] FOCUS",
        "[B] AEGIS",
        "[L1] TITAN"
    };

    private static final int[] BOOST_COLORS = {
        0xFF38E8FF,
        0xFFFFD25A,
        0xFFFF66CC
    };

    private static final int[] BOOST_DURATIONS_FP = {
        294912, // 4.5s PHASE FOCUS (0.55x world slow)
        327680, // 5.0s AEGIS REFLECT (6.5m parry)
        425984  // 6.5s TITAN CLAW (1.35x scale, 1.30x throw)
    };

    private static final int MAX_BOOST_CHARGES = 1;
    private static final int GLOBAL_BOOST_CD_FP = 1179648;     // 18.0s global CD
    private static final int STREAK_GRANT_CD_FP = 1835008;     // 28.0s streak grant CD (v3)
    private static final int FIELD_DROP_CD_FP = 2949120;       // 45.0s drop CD
    private static final int MAX_FIELD_AMMO_DROPS_RUN = 2;

    private static final int PHASE_FOCUS_SCALE_FP = 36045;     // 0.55x enemy/world speed
    private static final int AEGIS_REFLECT_RADIUS = 425984;    // 6.5m
    private static final int TITAN_CLAW_SCALE_FP = 88474;      // 1.35x scale/grab
    private static final int TITAN_CLAW_THROW_FP = 85197;      // 1.30x throw vel

    // Passive & v5/v9 Milestone Perk constants
    private static final int SCOUT_WHIP_SPEED_MIN = 1179648;     // 18 m/s (v9 [C-05])
    private static final int SCOUT_DEFLECT_RADIUS = 229376;      // 3.5m (v9 [C-05])
    private static final int SCOUT_DEFLECT_CD_FP = 157286;       // 2.40s
    private static final int TALON_CRATER_RADIUS = 491520;       // 7.5m base Talonator
    private static final int HEAVY_CRATER_RADIUS = 557056;       // 8.5m Magnet Lv.3+ Heavy Crater Slam
    private static final int TITAN_CRATER_RADIUS = 720896;       // 11.0m Talonator + Magnet Lv.3+ Titan Overdrive
    private static final int TALON_CRATER_FX_FP = 26214;         // 0.40s visual ring
    private static final int XENO_SIPHON_ICD_FP = 131072;        // 2.0s vampire ICD
    private static final int SOLAR_AEGIS_CD_FP = 786432;         // 12.0s auto-parry CD
    private static final int SOLAR_AEGIS_RADIUS = 294912;        // 4.5m
    private static final int HULL_REGEN_DELAY_FP = 327680;       // 5.0s no combat damage -> regen starts
    private static final int HULL_REGEN_TICK_FP = 32768;         // 0.50s tick (+2 HP = +4 HP/s)
    private static final int HULL_REGEN_STEP_FP = 131072;        // +2 HP per 0.5s tick
    private static final int REACTIVE_AEGIS_MIN_HIT_FP = 1179648;// >= 18 HP burst triggers Reactive Aegis
    private static final int REACTIVE_AEGIS_CD_FP = 786432;      // 12.0s cooldown
    private static final int REACTIVE_AEGIS_RADIUS = 786432;     // 12.0m cyan-gold shockwave

    // Toast copy (100% strict universal BitmapFont ASCII per STORY_SCRIPT.md Section 7)
    private static final String TOAST_COOLDOWN = "MODULE RECHARGING";
    private static final String TOAST_NO_AMMO = "CHARGE VIA CLAW OR HANGAR";
    private static final String TOAST_LOCKED = "UNLOCK MODULE IN HANGAR";

    // =========================================================================
    // STATIC RUNTIME STATE (zero per-frame heap allocations)
    // =========================================================================

    private static RebornShipSystems activeInstance = null;
    private static final TargetType fallbackTargetType = new TargetType(2047, -1, -1, 3, 12);

    // Scratch buffers
    private static final int[] tmpPos = new int[2];
    private static final int[] tmpPos2 = new int[2];
    private static final int[] tmpDir = new int[2];
    private static final int[] tmpScr = new int[2];
    private static final int[] tmpScr2 = new int[2];
    private static final ClipRect hudClip = new ClipRect(0, 0, 480, 320);

    // Cooldown HUD pre-cached text (LITERAL 0 heap allocations in drawHud bytecode!)
    private static final String[] CD_TEXT_CACHE = new String[146];
    static {
        for (int i = 0; i < CD_TEXT_CACHE.length; i++) {
            CD_TEXT_CACHE[i] = (i / 10) + "." + (i % 10) + "S";
        }
    }
    private static int lastCdTenths = -1;
    private static String cachedCdText = "";

    // Gamepad toast & SFX debounce throttles (P1-AUD-02)
    private static long lastFeedbackMs = 0L;
    private static long lastSfx1Ms = 0L;
    private static long lastSfx60Ms = 0L;

    // Module & Claw Capacitor runtime state
    private static int fpModuleCooldown = 0;
    private static int fpModuleCooldownMax = 0;
    private static boolean moduleCdPending = false;
    private static int pendingCdShip = 0;
    private static int activeCastId = 1;
    private static boolean isModuleDamaging = false;
    private static int clawCapProgress = 0;
    private static int clawCapCharges = 0;
    private static int fpCapThrowIcd = 0;

    // Ship 0: EMP
    private static boolean empActive = false;
    private static int fpEmpTimer = 0;
    private static final int[] empOrigin = new int[2];
    private static final int[] empHitUids = new int[48];
    private static int empHitCount = 0;
    private static final GameObj[] stunnedObjs = new GameObj[24];
    private static final int[] stunnedTimers = new int[24];
    private static boolean empBossHit = false;
    private static boolean empNpcSent = false;

    // Ship 1: Kinetic Pulse
    private static boolean pulseActive = false;
    private static int fpPulseTimer = 0;
    private static final int[] pulseOrigin = new int[2];
    private static boolean pulseApplied = false;

    // Ship 2: Precision Lance (4 lightweight bolts)
    private static int lanceToFire = 0;
    private static int fpLanceTimer = 0;
    private static final boolean[] boltActive = new boolean[LANCE_COUNT];
    private static final int[][] boltPos = new int[LANCE_COUNT][2];
    private static final int[][] boltPrev = new int[LANCE_COUNT][2];
    private static final int[][] boltVel = new int[LANCE_COUNT][2];
    private static final int[] boltLife = new int[LANCE_COUNT];
    private static final int[] boltCastId = new int[LANCE_COUNT];

    // Ship 3: Gravity Well v8 (zero-alloc orbital flak + AA lockdown + launch streaks)
    private static boolean vortexActive = false;
    private static int fpVortexTimer = 0;
    private static int fpVortexDurationMax = VORTEX_PULL_DURATION_FP;
    private static int fpVortexFlakTimer = 0;
    private static boolean vortexPopped = false;
    private static final int[] vortexCenter = new int[2];
    private static boolean vortexBossHit = false;
    private static final GameObj[] vortexPulledObjs = new GameObj[VORTEX_MAX_PULLED];
    private static final int[] vortexOrbitAngles = new int[VORTEX_MAX_PULLED];
    private static final int[] vortexOrbitRadii = new int[VORTEX_MAX_PULLED];
    private static int vortexPulledCount = 0;
    private static final GameObj[] vortexAirObjs = new GameObj[VORTEX_MAX_AIR_LOCKED];
    private static final int[] vortexAirCrunchTimer = new int[VORTEX_MAX_AIR_LOCKED];
    private static final int[] vortexAirCrunchHits = new int[VORTEX_MAX_AIR_LOCKED];
    private static int vortexAirCount = 0;
    private static final int[][] flakStreakStart = new int[VORTEX_MAX_STREAKS][2];
    private static final int[][] flakStreakEnd = new int[VORTEX_MAX_STREAKS][2];
    private static final int[] flakStreakTimer = new int[VORTEX_MAX_STREAKS];
    private static int flakStreakCursor = 0;

    // Ship 4: Micro-Swarm (8 lightweight agile seekers + 16 HP max leech/cast)
    private static int swarmToFire = 0;
    private static int fpSwarmTimer = 0;
    private static int swarmCastHealAccum = 0;
    private static final boolean[] seekerActive = new boolean[SWARM_COUNT];
    private static final int[][] seekerPos = new int[SWARM_COUNT][2];
    private static final int[][] seekerPrev = new int[SWARM_COUNT][2];
    private static final int[][] seekerVel = new int[SWARM_COUNT][2];
    private static final int[] seekerLife = new int[SWARM_COUNT];
    private static final int[] seekerCastId = new int[SWARM_COUNT];
    private static final GameObj[] seekerTarget = new GameObj[SWARM_COUNT];

    // Ship 5: Singularity Beam
    private static boolean beamActive = false;
    private static int fpBeamTimer = 0;
    private static int fpBeamTickTimer = 0;
    private static int beamTickCount = 0;
    private static int fpBeamAngle = ANGLE_QUARTER;
    private static boolean beamKickApplied = false;
    private static int fpBeamMuzzleBurstTimer = 0;
    private static final int BEAM_MUZZLE_BURST_FP = 18350; // 0.28s ignition shock-ring
    private static final int[] beamStart = new int[2];
    private static final int[] beamEnd = new int[2];

    // Passives & v3/v4/v5 ship flight & milestone perk FX state
    private static int fpScoutDeflectCd = 0;
    private static boolean hornetEvading = false;
    private static int fpSiphonIcd = 0;
    private static int fpSolarAegisCd = 0;
    private static int fpParryFlashTimer = 0;
    private static final int[] parryFlashPos = new int[2];
    private static int fpMustaxPulseTimer = 0;
    private static final int[] mustaxPulsePos = new int[2];
    private static int fpSiphonHaloTimer = 0;
    private static int fpDamageRippleTimer = 0;
    private static final int DAMAGE_RIPPLE_DUR_FP = 22938; // 0.35s reactive hit-ripple sparks
    private static int fpFlightFxClockMs = 0;
    private static final int[] tmpScr3 = new int[2];

    // v5 Pillar 3 Shield Milestones: Lv.2 Hull Auto-Regen + Lv.4 Reactive Aegis Shockwave
    private static int lastObservedPlayerHp = -1;
    private static int fpTimeSinceLastDamage = 0;
    private static int fpAutoRegenTickTimer = 0;
    private static int fpAutoRegenFxTimer = 0;
    private static int pendingCombatDamageThisFrame = 0;
    private static int fpReactiveAegisCd = 0;
    private static int fpReactiveAegisFxTimer = 0;
    private static final int[] reactiveAegisFxPos = new int[2];

    // v5 Pillar 1: Zero-alloc 64-slot (GameObj, idHash, uid) ring buffer + <=1 "REINFORCED!" toast/run!
    private static final int MUSTAX_BOOST_CAP = 64;
    private static final GameObj[] mustaxBoostedObjs = new GameObj[MUSTAX_BOOST_CAP];
    private static final int[] mustaxBoostedIdHashes = new int[MUSTAX_BOOST_CAP];
    private static final int[] mustaxBoostedUids = new int[MUSTAX_BOOST_CAP];
    private static int mustaxBoostCursor = 0;
    private static boolean mustaxReinforcedToastShownThisRun = false;

    // P1-05: Persistent claw-hit UID attribution ring buffer (survives 3s chopper crash & burning tanks!)
    private static final int[] clawTaggedUids = new int[24];
    private static int clawTagCursor = 0;

    // Thrown-object physics tracker (Talonator Flak/AA Homing + Magnet Lv.3+ Crater + Xenoclaw leech + Elite claw-kill proof)
    private static final int MAX_THROWN = 10;
    private static final GameObj[] thrownObjs = new GameObj[MAX_THROWN];
    private static final int[] thrownTtl = new int[MAX_THROWN];
    private static final int[] thrownLastSpeed = new int[MAX_THROWN];
    private static final boolean[] thrownCraterArmed = new boolean[MAX_THROWN];
    private static final boolean[] thrownFlakHoming = new boolean[MAX_THROWN];
    private static final int[] thrownFlakTimer = new int[MAX_THROWN];
    private static final GameObj[] thrownFlakTarget = new GameObj[MAX_THROWN];
    private static final boolean[] thrownFlakBossAim = new boolean[MAX_THROWN];
    private static final boolean[] thrownFromModule = new boolean[MAX_THROWN];
    private static int fpCraterFxTimer = 0;
    private static int craterFxRadius = TALON_CRATER_RADIUS;
    private static int craterFxColor = 0xEEBB66FF;
    private static final int[] craterFxPos = new int[2];

    // Earned-Only Tactical Boosts state ({0,0,0} run start!) + touch hitboxes
    private static final int[] boostCharges = new int[3];
    private static final int[] boostTimers = new int[3];
    private static final int[] boostRectX = new int[3];
    private static final int[] boostRectY = new int[3];
    private static final int[] boostRectW = new int[3];
    private static final int[] boostRectH = new int[3];
    private static final boolean[] boostRectVisible = new boolean[3];
    private static int fpGlobalBoostCd = 0;
    private static int fpStreakGrantCd = 0;
    private static int fpFieldAmmoCd = 0;
    private static int fpFieldBoostOrbCd = 0;
    private static int fieldAmmoDropsThisRun = 0;
    private static int fpBoostPhase = 0;

    // Time Slow (PHASE FOCUS) dt isolation & RELIC_5 1x speed application guard
    private static boolean dtSplitActive = false;
    private static int savedFpDt = 1092;
    private static int savedFpInvDt = 3932160;
    private static ObjPlayer lastRelic5SpeedPlayer = null;

    // =========================================================================
    // CONSTRUCTOR & LIFECYCLE HOOKS
    // =========================================================================

    public RebornShipSystems() {
        super();
        activeInstance = this;
    }

    /** Hook from ObjPlayer.initNewObj() replacing vanilla MissileWeapon instantiation. */
    public static void attachToPlayer(ObjPlayer player) {
        if (player == null) {
            return;
        }
        RebornGfx.preload("ship6_hull", "ship6_solaris_sheet", "ship6_claw_open", "ship6_claw_closed",
            "ship6_halo_ring", "ship6_thruster_flare");
        player.tintColor = 0x00FFFFFF;

        // Apply RELIC_5 (+5% max speed, 1x per ObjPlayer instance!) & per-ship claw-deployed speed curve
        int ship = ShipBridge.getCurrentShip();
        applyRelic5SpeedBonusIfReady(player);
        player.fpMovementSpeedSlow = getClawOutSpeed(player.fpMovementSpeedFast);
        ShipBridge.syncScreenAmmoToActiveShip();

        // Attach module controller when unlocked (ZERO free ammo refill!)
        if (ShipBridge.isWeaponUnlockedForCurrentShip()) {
            RebornShipSystems sys = new RebornShipSystems();
            player.weapon = sys;
            activeInstance = sys;
        } else {
            player.weapon = null;
            activeInstance = null;
        }
        // Always ensure ship 5 visual scale/state is clean
        if (ship == SHIP_SOLARIS) {
            fpSolarAegisCd = 0; // Starts charged once on fresh drop
        }
    }

    /** Hook from GameLogic.newGame() and GameLogic.loadState(). */
    public static void resetAll() {
        lastRelic5SpeedPlayer = null;
        fpModuleCooldown = 0;
        fpModuleCooldownMax = 0;
        moduleCdPending = false;
        pendingCdShip = 0;
        lastCdTenths = -1;
        cachedCdText = "";
        isModuleDamaging = false;
        clawCapProgress = 0;
        // v5 Pillar 2: Fresh runs start with 1 free Capacitor charge when module is unlocked!
        // (Continue loads overwrite via loadRunState() or zero via applyContinueAntiExploitFloor().)
        clawCapCharges = ShipBridge.isWeaponUnlockedForCurrentShip() ? CAP_RUN_START_FREE_CHARGES : 0;
        fpCapThrowIcd = 0;

        empActive = false;
        fpEmpTimer = 0;
        empHitCount = 0;
        empBossHit = false;
        empNpcSent = false;
        for (int i = 0; i < stunnedObjs.length; i++) {
            stunnedObjs[i] = null;
            stunnedTimers[i] = 0;
        }

        pulseActive = false;
        fpPulseTimer = 0;
        pulseApplied = false;

        lanceToFire = 0;
        fpLanceTimer = 0;
        for (int i = 0; i < LANCE_COUNT; i++) {
            boltActive[i] = false;
        }

        vortexActive = false;
        fpVortexTimer = 0;
        fpVortexDurationMax = VORTEX_PULL_DURATION_FP;
        fpVortexFlakTimer = 0;
        vortexPopped = false;
        vortexBossHit = false;
        vortexPulledCount = 0;
        for (int i = 0; i < vortexPulledObjs.length; i++) {
            vortexPulledObjs[i] = null;
            vortexOrbitAngles[i] = 0;
            vortexOrbitRadii[i] = 0;
        }
        vortexAirCount = 0;
        for (int i = 0; i < vortexAirObjs.length; i++) {
            vortexAirObjs[i] = null;
            vortexAirCrunchTimer[i] = 0;
            vortexAirCrunchHits[i] = 0;
        }
        flakStreakCursor = 0;
        for (int i = 0; i < flakStreakTimer.length; i++) {
            flakStreakTimer[i] = 0;
        }

        swarmToFire = 0;
        fpSwarmTimer = 0;
        swarmCastHealAccum = 0;
        for (int i = 0; i < SWARM_COUNT; i++) {
            seekerActive[i] = false;
            seekerTarget[i] = null;
        }

        beamActive = false;
        fpBeamTimer = 0;
        fpBeamTickTimer = 0;
        beamTickCount = 0;
        fpBeamAngle = ANGLE_QUARTER;
        beamKickApplied = false;
        fpBeamMuzzleBurstTimer = 0;

        fpScoutDeflectCd = 0;
        hornetEvading = false;
        fpSiphonIcd = 0;
        fpSolarAegisCd = 0;
        fpParryFlashTimer = 0;
        fpCraterFxTimer = 0;
        craterFxRadius = TALON_CRATER_RADIUS;
        craterFxColor = 0xEEBB66FF;
        fpMustaxPulseTimer = 0;
        fpSiphonHaloTimer = 0;
        fpDamageRippleTimer = 0;
        fpFlightFxClockMs = 0;

        lastObservedPlayerHp = -1;
        fpTimeSinceLastDamage = 0;
        fpAutoRegenTickTimer = 0;
        fpAutoRegenFxTimer = 0;
        pendingCombatDamageThisFrame = 0;
        fpReactiveAegisCd = 0;
        fpReactiveAegisFxTimer = 0;

        for (int i = 0; i < MUSTAX_BOOST_CAP; i++) {
            mustaxBoostedObjs[i] = null;
            mustaxBoostedIdHashes[i] = 0;
            mustaxBoostedUids[i] = -1;
        }
        mustaxBoostCursor = 0;
        mustaxReinforcedToastShownThisRun = false;

        for (int i = 0; i < clawTaggedUids.length; i++) {
            clawTaggedUids[i] = 0;
        }
        clawTagCursor = 0;

        for (int i = 0; i < MAX_THROWN; i++) {
            thrownObjs[i] = null;
            thrownTtl[i] = 0;
            thrownLastSpeed[i] = 0;
            thrownCraterArmed[i] = false;
            thrownFlakHoming[i] = false;
            thrownFlakTimer[i] = 0;
            thrownFlakTarget[i] = null;
            thrownFlakBossAim[i] = false;
            thrownFromModule[i] = false;
        }

        // Earned-Only Boosts: ZERO free charges at run start! (BALANCE_SPEC.md Section 2.3)
        for (int i = 0; i < 3; i++) {
            boostCharges[i] = 0;
            boostTimers[i] = 0;
            boostRectVisible[i] = false;
        }
        fpGlobalBoostCd = 0;
        fpStreakGrantCd = 0;
        fpFieldAmmoCd = 0;
        fpFieldBoostOrbCd = 0;
        fieldAmmoDropsThisRun = 0;
        dtSplitActive = false;

        // Sync active ship's isolated ammo count cleanly (ZERO starter-ammo refill, NEVER touches other ships!)
        ShipBridge.resetSolarisVisualState();
        ShipBridge.syncScreenAmmoToActiveShip();
    }

    // =========================================================================
    // RUNSTATE PERSISTENCE & ANTI-EXPLOIT CONTINUE FLOOR (P0-03, P2-02)
    // =========================================================================

    /** P2-02: Allows RebornBosses to scale boss AI/beams smoothly during PHASE FOCUS time slow. */
    public static boolean isPhaseFocusActive() {
        return boostTimers[BOOST_PHASE_FOCUS] > 0;
    }

    /** v7: Returns true while any Tactical Boost (Phase Focus / Aegis Reflect / Titan Claw) is active. */
    public static boolean isAnyTacticalBoostActive() {
        return boostTimers[0] > 0 || boostTimers[1] > 0 || boostTimers[2] > 0;
    }

    /** P0-03 + v5: Persists active cooldowns, earned boosts, drop counters, Capacitor & Mustax toast flag (v3). */
    public static void saveRunState(DataOutputStream out) throws IOException {
        if (out == null) {
            return;
        }
        out.writeInt(3); // format version 3 (adds mustaxReinforcedToastShownThisRun)
        int persistCd = fpModuleCooldown;
        int persistCdMax = fpModuleCooldownMax;
        if (persistCd <= 0 && moduleCdPending) {
            persistCd = getEffectiveModuleCooldownFP(pendingCdShip);
            persistCdMax = persistCd;
        }
        out.writeInt(persistCd);
        out.writeInt(persistCdMax);
        out.writeInt(fpGlobalBoostCd);
        out.writeInt(fpStreakGrantCd);
        out.writeInt(fpFieldAmmoCd);
        out.writeInt(fpFieldBoostOrbCd);
        out.writeInt(fieldAmmoDropsThisRun);
        out.writeInt(fpSolarAegisCd);
        out.writeInt(fpScoutDeflectCd);
        out.writeInt(fpSiphonIcd);
        for (int i = 0; i < 3; i++) {
            out.writeInt(boostCharges[i]);
            out.writeInt(boostTimers[i]);
        }
        out.writeInt(clawCapCharges);
        out.writeInt(clawCapProgress);
        out.writeBoolean(mustaxReinforcedToastShownThisRun);
    }

    /** P0-03 + v5: Restores ship cooldowns, boosts, drop caps, Capacitor & Mustax toast flag (ver 1, 2 or 3). */
    public static void loadRunState(DataInputStream in) throws IOException {
        if (in == null) {
            return;
        }
        int ver = in.readInt();
        if (ver != 1 && ver != 2 && ver != 3) {
            throw new IOException("Unsupported ship runstate version: " + ver);
        }
        int cd = in.readInt();
        int cdMax = in.readInt();
        int gBoost = in.readInt();
        int streak = in.readInt();
        int fAmmoCd = in.readInt();
        int fOrbCd = in.readInt();
        int fAmmoCnt = in.readInt();
        int aegis = in.readInt();
        int deflect = in.readInt();
        int siphon = in.readInt();
        int[] bChg = new int[3];
        int[] bTmr = new int[3];
        for (int i = 0; i < 3; i++) {
            bChg[i] = in.readInt();
            bTmr[i] = in.readInt();
        }
        int capChg = 0;
        int capProg = 0;
        if (ver >= 2) {
            capChg = in.readInt();
            capProg = in.readInt();
        }
        boolean toastShown = false;
        if (ver >= 3) {
            toastShown = in.readBoolean();
        }

        int maxShipCd = MODULE_COOLDOWNS_FP[SHIP_SOLARIS];
        fpModuleCooldown = clampInt(cd, 0, maxShipCd);
        fpModuleCooldownMax = clampInt(cdMax, fpModuleCooldown, maxShipCd);
        moduleCdPending = false;
        pendingCdShip = 0;
        fpGlobalBoostCd = clampInt(gBoost, 0, GLOBAL_BOOST_CD_FP);
        fpStreakGrantCd = clampInt(streak, 0, STREAK_GRANT_CD_FP);
        fpFieldAmmoCd = clampInt(fAmmoCd, 0, FIELD_DROP_CD_FP);
        fpFieldBoostOrbCd = clampInt(fOrbCd, 0, FIELD_DROP_CD_FP);
        fieldAmmoDropsThisRun = clampInt(fAmmoCnt, 0, MAX_FIELD_AMMO_DROPS_RUN);
        fpSolarAegisCd = clampInt(aegis, 0, SOLAR_AEGIS_CD_FP);
        fpScoutDeflectCd = clampInt(deflect, 0, SCOUT_DEFLECT_CD_FP);
        fpSiphonIcd = clampInt(siphon, 0, XENO_SIPHON_ICD_FP);
        for (int i = 0; i < 3; i++) {
            boostCharges[i] = clampInt(bChg[i], 0, MAX_BOOST_CHARGES);
            boostTimers[i] = clampInt(bTmr[i], 0, getEffectiveBoostDurationFP(i));
        }
        clawCapCharges = clampInt(capChg, 0, CAP_MAX_FREE_CHARGES);
        clawCapProgress = (clawCapCharges >= CAP_MAX_FREE_CHARGES) ? 0 : clampInt(capProg, 0, CAP_UNITS_PER_CHARGE - 1);
        mustaxReinforcedToastShownThisRun = toastShown;
        lastCdTenths = -1;
        ShipBridge.syncScreenAmmoToActiveShip();
    }

    /**
     * P0-03 + v5: Conservative anti-exploit fallback when reborn_runstate.bin is missing/corrupt on Continue.
     * Ensures force-killing/resuming can NEVER refresh active module CDs, Solar Parry, capacitor, or drop caps.
     */
    public static void applyContinueAntiExploitFloor() {
        int ship = ShipBridge.getCurrentShip();
        int modCd = getEffectiveModuleCooldownFP(ship);
        moduleCdPending = false;
        pendingCdShip = 0;
        if (fpModuleCooldown < modCd) {
            fpModuleCooldown = modCd;
            fpModuleCooldownMax = modCd;
        }
        if (fpGlobalBoostCd < GLOBAL_BOOST_CD_FP) {
            fpGlobalBoostCd = GLOBAL_BOOST_CD_FP;
        }
        if (fpStreakGrantCd < STREAK_GRANT_CD_FP) {
            fpStreakGrantCd = STREAK_GRANT_CD_FP;
        }
        if (fpSolarAegisCd < SOLAR_AEGIS_CD_FP) {
            fpSolarAegisCd = SOLAR_AEGIS_CD_FP;
        }
        if (fieldAmmoDropsThisRun < MAX_FIELD_AMMO_DROPS_RUN) {
            fieldAmmoDropsThisRun = MAX_FIELD_AMMO_DROPS_RUN;
        }
        if (fpFieldAmmoCd < FIELD_DROP_CD_FP) {
            fpFieldAmmoCd = FIELD_DROP_CD_FP;
        }
        if (fpFieldBoostOrbCd < FIELD_DROP_CD_FP) {
            fpFieldBoostOrbCd = FIELD_DROP_CD_FP;
        }
        clawCapCharges = 0;
        clawCapProgress = 0;
        mustaxReinforcedToastShownThisRun = true;
        lastCdTenths = -1;
        ShipBridge.syncScreenAmmoToActiveShip();
    }

    /** v9 §4.2: Applies RELIC_5 (+5% flight speed, strictly capped at 1.05x) at most ONCE per ObjPlayer instance! */
    private static void applyRelic5SpeedBonusIfReady(ObjPlayer player) {
        if (player == null || lastRelic5SpeedPlayer == player || player.fpMovementSpeedFast <= 0) {
            return;
        }
        int spdBonusPct = ShipBridge.getRelicSpeedBonusPctSafe();
        if (spdBonusPct > 0) {
            if (spdBonusPct > 5) {
                spdBonusPct = 5;
            }
            player.fpMovementSpeedFast = (int) ((((long) player.fpMovementSpeedFast) * (long) (100 + spdBonusPct)) / 100L);
            player.fpMovementSpeedSlow = getClawOutSpeed(player.fpMovementSpeedFast);
            lastRelic5SpeedPlayer = player;
        }
    }

    /** v9 §4.2/§8.2 Effective Ult Cooldown: Reactor Core (-8%/lv, <=-32%) + RELIC_1 (-6%), HARD-CAPPED at -36% max (3.8s floor). */
    public static int getEffectiveModuleCooldownFP(int shipIdx) {
        int s = clampInt(shipIdx, 0, SHIP_SOLARIS);
        int baseCd = MODULE_COOLDOWNS_FP[s];
        int rc = clampInt(ShipBridge.getReactorCoreLevel(), 0, ShipBridge.MAX_REACTOR_CORE_LEVEL);
        int redPct = (rc * 8) + ShipBridge.getRelicCooldownReductionPctSafe();
        if (redPct > 36) {
            redPct = 36;
        }
        int cd = (int) ((((long) baseCd) * (long) (100 - redPct)) / 100L);
        if (cd < REACTOR_CORE_CD_FLOOR_FP) {
            cd = REACTOR_CORE_CD_FLOOR_FP;
        }
        return cd;
    }

    /** v9 §4.2 Effective Tactical Boost duration: +15%/Reactor Core lv + 8% RELIC_1 Capacitor Cell. */
    public static int getEffectiveBoostDurationFP(int boostIdx) {
        int b = clampInt(boostIdx, 0, 2);
        int baseDur = BOOST_DURATIONS_FP[b];
        int rc = ShipBridge.getReactorCoreLevel();
        int bonusPct = (rc * 15) + ShipBridge.getRelicBoostDurationBonusPctSafe();
        return (int) ((((long) baseDur) * (long) (100 + bonusPct)) / 100L);
    }

    /** v9 Talonator Gravity Well duration: 3.00s base + 0.15s per Reactor Core level (max 3.60s at Lv.4). */
    public static int getEffectiveVortexDurationFP() {
        int rc = clampInt(ShipBridge.getReactorCoreLevel(), 0, ShipBridge.MAX_REACTOR_CORE_LEVEL);
        return VORTEX_PULL_DURATION_FP + (rc * VORTEX_RC_BONUS_PER_LV_FP);
    }

    public static int getModuleCooldownFP() {
        return fpModuleCooldown;
    }

    public static boolean isModuleCooldownPending() {
        return moduleCdPending;
    }

    public static boolean isGravityWellActive() {
        return vortexActive;
    }

    public static int getGravityWellPulledCount() {
        return vortexPulledCount;
    }

    public static int getGravityWellAirLockedCount() {
        return vortexAirCount;
    }

    public static int getGravityWellAirCrunchHits(GameObj obj) {
        if (obj == null) {
            return 0;
        }
        for (int i = 0; i < vortexAirCount; i++) {
            if (vortexAirObjs[i] == obj) {
                return vortexAirCrunchHits[i];
            }
        }
        return 0;
    }

    public static boolean isThrownObjectFlakHoming(GameObj obj) {
        if (obj == null) {
            return false;
        }
        for (int i = 0; i < MAX_THROWN; i++) {
            if (thrownObjs[i] == obj && thrownTtl[i] > 0 && thrownFlakHoming[i] && thrownFlakTimer[i] > 0) {
                return true;
            }
        }
        return false;
    }

    public static boolean isMustaxReinforcedToastShownThisRun() {
        return mustaxReinforcedToastShownThisRun;
    }

    public static int getReactiveAegisCooldownFP() {
        return fpReactiveAegisCd;
    }

    private static int clampInt(int v, int lo, int hi) {
        if (v < lo) {
            return lo;
        }
        return v > hi ? hi : v;
    }

    public static void ensurePlayerWeapon() {
        ObjPlayer player = GameLogic.player;
        if (player == null) {
            return;
        }
        player.fpMovementSpeedSlow = getClawOutSpeed(player.fpMovementSpeedFast);
        boolean unlocked = ShipBridge.isWeaponUnlockedForCurrentShip();
        if (unlocked) {
            if (!(player.weapon instanceof RebornShipSystems)) {
                RebornShipSystems sys = new RebornShipSystems();
                player.weapon = sys;
                activeInstance = sys;
            } else {
                activeInstance = (RebornShipSystems) player.weapon;
            }
        } else if (player.weapon != null) {
            player.weapon = null;
            activeInstance = null;
        }
    }

    // =========================================================================
    // CLAW-CHARGED TACTICAL CAPACITOR PUBLIC API (Locked v3 #138)
    // =========================================================================

    /**
     * Locked v3 API (#138): Feeds claw mastery actions (throws, abductions, claw kills,
     * boss slams, missile parries) into the Claw Capacitor (4 units -> +1 free in-run cast,
     * max 2 buffered). Hard cooldowns (7.5-14s) and Boss Damage Caps stay 100% enforced!
     */
    public static void onClawMasteryAction(int weight) {
        if (weight <= 0 || !ShipBridge.isWeaponUnlockedForCurrentShip()) {
            return;
        }
        if (clawCapCharges >= CAP_MAX_FREE_CHARGES) {
            clawCapProgress = 0;
            return;
        }
        clawCapProgress += weight;
        boolean granted = false;
        while (clawCapProgress >= CAP_UNITS_PER_CHARGE && clawCapCharges < CAP_MAX_FREE_CHARGES) {
            clawCapProgress -= CAP_UNITS_PER_CHARGE;
            clawCapCharges++;
            granted = true;
        }
        if (clawCapCharges >= CAP_MAX_FREE_CHARGES) {
            clawCapProgress = 0;
        }
        if (granted) {
            int ship = ShipBridge.getCurrentShip();
            try {
                SoundBank.sfxPlay(41, false, 85, 0);
            } catch (Throwable ignored) {
            }
            ShipBridge.triggerHaptic(18);
            ObjPlayer player = GameLogic.player;
            if (player != null && player.fpPos != null && GameApp.gameScreen != null) {
                GameApp.gameScreen.addWorldTextMessageAtWorldPos(
                    "CAPACITOR CHARGED!", MODULE_COLORS[ship], player.fpPos);
            }
        }
    }

    public static int getClawCapCharges() {
        return clawCapCharges;
    }

    public static int getClawCapProgress() {
        return clawCapProgress;
    }

    public static int getTotalAvailableModuleCharges() {
        return clawCapCharges + ShipBridge.getAmmoCount();
    }

    /** Hook from GameScreen.process() right after vanilla weapon HUD update. */
    public static void syncHud() {
        ensurePlayerWeapon();
        boolean unlocked = ShipBridge.isWeaponUnlockedForCurrentShip();
        int totalCharges = getTotalAvailableModuleCharges();
        if (GameScreen.ctrlWeapon != null) {
            GameScreen.ctrlWeapon.hidden = !unlocked;
            if (unlocked) {
                GameScreen.ctrlWeapon.greyed = (totalCharges <= 0) || (fpModuleCooldown > 0)
                    || moduleCdPending || isAnyModuleRunning();
            }
        }
        if (GameScreen.textWeapons != null) {
            if (!unlocked) {
                GameScreen.textWeapons.setText("");
            } else if (GameScreen.game != null && GameScreen.game.gameState == 2 && !GameScreen.isPaused()) {
                GameScreen.textWeapons.setText("" + totalCharges);
            }
        }
    }

    // =========================================================================
    // USAGE-SITE SHIP ARCHETYPE PHYSICS HOOKS (ART static final safe!)
    // =========================================================================

    /** Hook in ObjPlayer.initNewObj() replacing cfpSlowMovementScale multiply. */
    public static int getClawOutSpeed(int fpFastSpeed) {
        int ship = ShipBridge.getCurrentShip();
        return (int) ((((long) fpFastSpeed) * (long) CLAW_OUT_SPEED_FP[ship]) >> 16);
    }

    /** Hook in ObjPlayer.updateMovementControl() modulating fpInertiaBlend (+8%/Speed pip + 5% RELIC_5 agility!). */
    public static int getInertiaBlend(int baseInertia, boolean carrying) {
        int ship = ShipBridge.getCurrentShip();
        int mult = carrying ? HEAVY_INERTIA_MULT_FP[ship] : INERTIA_MULT_FP[ship];
        int spdPips = ShipBridge.getStatPipsBought(ship, 0);
        int res = (int) ((((long) baseInertia) * (long) mult) >> 16);
        int bonusPct = (spdPips * 8) + ShipBridge.getRelicSpeedBonusPctSafe();
        if (bonusPct > 0) {
            res = (int) ((((long) res) * (long) (100 + bonusPct)) / 100L);
        }
        return res;
    }

    /** Hook in ChainLink.init() modulating per-ship chain length (HORNET 15.5m, SOLARIS-0 15.0m). */
    public static int getChainLinkLength(int baseLinkLen) {
        int ship = ShipBridge.getCurrentShip();
        return (int) ((((long) baseLinkLen) * (long) CHAIN_REACH_MULT_FP[ship]) >> 16);
    }

    /** Hook in ChainLink.updateMovementFirstPass() (+6%/Speed pip +7%/Magnet pip +12% Speed Lv.3 + 5% RELIC_5!). */
    public static int getChainSnapRate(int baseRate) {
        int ship = ShipBridge.getCurrentShip();
        int res = (int) ((((long) baseRate) * (long) CHAIN_SNAP_MULT_FP[ship]) >> 16);
        int spdPips = ShipBridge.getStatPipsBought(ship, 0);
        int magPips = ShipBridge.getStatPipsBought(ship, 2);
        int bonusPct = (spdPips * 6) + (magPips * 7) + (spdPips >= 3 ? 12 : 0) + ShipBridge.getRelicSpeedBonusPctSafe();
        if (bonusPct > 0) {
            res = (int) ((((long) res) * (long) (100 + bonusPct)) / 100L);
        }
        return res;
    }

    /** Hook in ObjPlayer.checkClawGrab() (ship mult + 8%/Magnet pip + TITAN CLAW boost). */
    public static int getClawGrabRadius(int baseRadius) {
        int ship = ShipBridge.getCurrentShip();
        int r = (int) ((((long) baseRadius) * (long) GRAB_RADIUS_MULT_FP[ship]) >> 16);
        int magPips = ShipBridge.getStatPipsBought(ship, 2);
        if (magPips > 0) {
            r = (int) ((((long) r) * (long) (100 + (magPips * 8))) / 100L);
        }
        if (boostTimers[BOOST_TITAN_CLAW] > 0) {
            r = (int) ((((long) r) * (long) TITAN_CLAW_SCALE_FP) >> 16);
        }
        return r;
    }

    /** Hook in ObjPlayer.abductPauseStart() (XENOCLAW 0.50s 2x rapid abduct!). */
    public static int getAbductPauseTime() {
        return ABDUCT_TIME_FP[ShipBridge.getCurrentShip()];
    }

    /** Hook in ObjPlayer.abductPauseFinish() (XENOCLAW +8 HP Vampire Leech + Claw Capacitor!). */
    public static void onAbductionComplete(ObjPlayer player) {
        if (player == null) {
            return;
        }
        onClawMasteryAction(1);
        if (ShipBridge.getCurrentShip() == SHIP_XENOCLAW) {
            tryXenoclawSiphonHeal(player, 8);
        }
    }

    /** Hook in ObjPlayer.inflictCollDamage() (MUSTAX -25% collision damage + regen timer reset + hit-ripple!). */
    public static int scalePlayerCollisionDamage(int damage) {
        if (damage <= 0) {
            return damage;
        }
        fpDamageRippleTimer = DAMAGE_RIPPLE_DUR_FP;
        fpTimeSinceLastDamage = 0;
        fpAutoRegenTickTimer = 0;
        int scaled = (ShipBridge.getCurrentShip() == SHIP_MUSTAX) ? ((damage * 3) >> 2) : damage;
        if (scaled < 1) {
            scaled = 1;
        }
        pendingCombatDamageThisFrame += scaled;
        return scaled;
    }

    /**
     * Hook in ObjPlayer.inflictPointDamage():
     * Combines HORNET -30% high-speed evade, Speed +5%/pip AA DR (>=60%), Speed Lv.3+ SONIC SLIPSTREAM
     * flat -20% DR (>=55%), and Shield blast DR (total combined DR strictly capped at -55%).
     */
    public static int scalePlayerPointDamage(ObjPlayer player, int damage, boolean bulletHit, boolean explosionHit) {
        if (player == null || damage <= 0) {
            return damage;
        }
        fpDamageRippleTimer = DAMAGE_RIPPLE_DUR_FP;
        fpTimeSinceLastDamage = 0;
        fpAutoRegenTickTimer = 0;
        int ship = ShipBridge.getCurrentShip();
        int totalDrPct = 0;

        if ((bulletHit || explosionHit) && player.fpMovementSpeedFast > 0 && player.fpVel != null) {
            int speed = VecMath.len2d(player.fpVel);
            int fast55 = (player.fpMovementSpeedFast * 55) / 100;
            int fast60 = (player.fpMovementSpeedFast * 60) / 100;
            int spdPips = ShipBridge.getStatPipsBought(ship, 0);

            if (ship == SHIP_HORNET && hornetEvading) {
                totalDrPct += 30;
            }
            if (speed >= fast60) {
                totalDrPct += ShipBridge.getSpeedSlipstreamDrPerc(); // +5%/pip (0..20%)
            }
            if (spdPips >= 3 && speed >= fast55) {
                totalDrPct += 20; // v5 Lv.3+ SONIC SLIPSTREAM flat -20% AA/bullet/blast DR!
            }
        } else if (ship == SHIP_HORNET && hornetEvading && (bulletHit || explosionHit)) {
            totalDrPct += 30;
        }

        if (bulletHit || explosionHit) {
            totalDrPct += ShipBridge.getRelicHazardResistancePctSafe(); // v9 §4.2: RELIC_3 -5% AA/Hazard damage
        }
        if (explosionHit) {
            totalDrPct += (ShipBridge.getHazardResistancePerc(ship) >> 1);
        }
        if (totalDrPct > 55) {
            totalDrPct = 55; // Never exceed -55% total DR
        }
        int scaled = totalDrPct > 0 ? (int) ((((long) damage) * (long) (100 - totalDrPct)) / 100L) : damage;
        if (scaled < 1) {
            scaled = 1;
        }
        pendingCombatDamageThisFrame += scaled;
        return scaled;
    }

    /**
     * Hook in ObjPlayer.checkClawGrab() (v5 Pillar 1):
     * Mustax +2 held-VEHICLE durability with zero-alloc 64-slot (GameObj, idHash, uid) ring buffer,
     * ObjInteractive.cSpawnData anti-stack durability cap, subtle clamp flash/click/haptic, and
     * AT MOST ONE "REINFORCED!" world toast per run (persisted in reborn_runstate.bin v3)!
     */
    public static void onClawGrab(GameObj obj) {
        if (obj == null) {
            return;
        }
        // A caught projectile is cargo again, not a live crater/flak projectile.
        // Clear every old record so grabbing it cannot trigger a stale impact.
        for (int i = 0; i < MAX_THROWN; i++) {
            if (thrownObjs[i] == obj) {
                clearThrownSlot(i);
            }
        }
        notifyOpsClawGrabSafe(obj);
        if (ShipBridge.getCurrentShip() == SHIP_MUSTAX && ShipBridge.isVehicleForMustax(obj) && obj.numHitsToDestroy > 0) {
            int idHash = System.identityHashCode(obj);
            int uid = obj.uid;
            for (int i = 0; i < MUSTAX_BOOST_CAP; i++) {
                if (mustaxBoostedObjs[i] == obj
                        && mustaxBoostedIdHashes[i] == idHash
                        && mustaxBoostedUids[i] == uid) {
                    return; // Already reinforced once
                }
            }

            // Anti-stack durability cap across Continue save/reload (never allow +4 on same vehicle!)
            int maxAllowedHits = ShipBridge.getMustaxMaxAllowedHits(obj);
            if (maxAllowedHits > 0 && obj.numHitsToDestroy >= maxAllowedHits) {
                mustaxBoostedObjs[mustaxBoostCursor] = obj;
                mustaxBoostedIdHashes[mustaxBoostCursor] = idHash;
                mustaxBoostedUids[mustaxBoostCursor] = uid;
                mustaxBoostCursor = (mustaxBoostCursor + 1) % MUSTAX_BOOST_CAP;
                return;
            }

            mustaxBoostedObjs[mustaxBoostCursor] = obj;
            mustaxBoostedIdHashes[mustaxBoostCursor] = idHash;
            mustaxBoostedUids[mustaxBoostCursor] = uid;
            mustaxBoostCursor = (mustaxBoostCursor + 1) % MUSTAX_BOOST_CAP;

            int newHits = obj.numHitsToDestroy + 2;
            if (maxAllowedHits > 0 && newHits > maxAllowedHits) {
                newHits = maxAllowedHits;
            }
            obj.numHitsToDestroy = newHits;
            if (obj.numHitsToChangeState > 0) {
                obj.numHitsToChangeState += 1;
            }

            // Subtle tactile & amber clamp-ring confirmation on every newly reinforced vehicle (ZERO text spam!)
            if (obj.fpPos != null) {
                fpMustaxPulseTimer = 19661; // 0.30s amber kinetic clamp ring
                mustaxPulsePos[0] = obj.fpPos[0];
                mustaxPulsePos[1] = obj.fpPos[1];
            }
            playSfxDebounced(60, 62);
            ShipBridge.triggerHaptic(12);

            // Show "REINFORCED!" world toast AT MOST ONCE per run!
            if (!mustaxReinforcedToastShownThisRun) {
                mustaxReinforcedToastShownThisRun = true;
                if (obj.fpPos != null && GameApp.gameScreen != null) {
                    GameApp.gameScreen.addWorldTextMessageAtWorldPos("REINFORCED!", 0xFFFF9933, obj.fpPos);
                }
            }
        }
    }

    /** Hook in ObjPlayer.releaseGrabbedObj() applying per-ship throw vel + TITAN CLAW + Capacitor + tracking! */
    public static void onClawRelease(GameObj obj) {
        try {
            if (obj == null || obj.deleted || obj.fpVel == null) {
                return;
            }
            int ship = ShipBridge.getCurrentShip();
            int mult = THROW_VEL_MULT_FP[ship];
            if (boostTimers[BOOST_TITAN_CLAW] > 0) {
                mult = (int) ((((long) mult) * (long) TITAN_CLAW_THROW_FP) >> 16);
            }
            if (mult != FP_ONE) {
                int vx = (int) ((((long) obj.fpVel[0]) * (long) mult) >> 16);
                int vy = (int) ((((long) obj.fpVel[1]) * (long) mult) >> 16);
                int maxV = 7536640; // 115 m/s anti-tunneling cap
                if (vx > maxV) {
                    vx = maxV;
                } else if (vx < -maxV) {
                    vx = -maxV;
                }
                if (vy > maxV) {
                    vy = maxV;
                } else if (vy < -maxV) {
                    vy = -maxV;
                }
                obj.fpVel[0] = vx;
                obj.fpVel[1] = vy;
            }

            // Track thrown object for Talonator / Magnet Lv.3+ Heavy Crater Slam, Passive AA Curve, Xenoclaw Leech & Claw-Only Elite Drops
            int speed = VecMath.len2d(obj.fpVel);
            notifyOpsClawReleaseSafe(obj, speed);
            int magPips = ShipBridge.getStatPipsBought(ship, 2);
            // A heavy cargo drop is not a slam until it carries real momentum.
            boolean craterArmed = speed >= BARRIER_OVERLOAD_MIN_SPEED
                && ((ship == SHIP_TALONATOR && obj.fpMass >= 131072)
                || (magPips >= 3 && obj.fpMass >= 98304));
            registerThrownWithTalonAssist(obj, speed, craterArmed, ship == SHIP_TALONATOR);

            // v8 Barrier Overload: fast claw-thrown projectile (>= 18 m/s) can overload nearby locked barriers!
            if (speed >= BARRIER_OVERLOAD_MIN_SPEED && obj.fpPos != null) {
                notifyBarrierOverloadSafe(obj.fpPos[0], obj.fpPos[1], false);
            }

            // v9 Claw Capacitor: crisp fast throw (>= 18 m/s, 0.80s ICD) builds capacitor!
            if (speed >= 1179648 && fpCapThrowIcd <= 0) {
                fpCapThrowIcd = CAP_THROW_ICD_FP;
                onClawMasteryAction(1);
            }
            // v3 Heavy throw kinetic feedback (screen shake + haptic + Mustax amber release pulse)
            if (obj.fpMass >= 131072 && speed >= 1310720) {
                ShipBridge.requestScreenShake(49152);
                ShipBridge.triggerHaptic(16);
                if (ship == SHIP_MUSTAX && obj.fpPos != null) {
                    fpMustaxPulseTimer = 19661;
                    mustaxPulsePos[0] = obj.fpPos[0];
                    mustaxPulsePos[1] = obj.fpPos[1];
                }
            }
        } catch (Throwable t) {
            // Crash-hardened
        }
    }

    private static void registerThrownWithTalonAssist(GameObj obj, int speed, boolean craterArmed, boolean isTalonator) {
        boolean armAa = false;
        GameObj aaTarget = null;
        boolean aaBoss = false;
        if (isTalonator && obj.fpPos != null && obj.fpVel != null
                && obj.fpVel[1] < TALON_AA_CURVE_MIN_UP_VY && speed >= TALON_AA_CURVE_MIN_SPEED) {
            aaTarget = findForwardConeAirTarget(obj.fpPos, obj.fpVel, TALON_AA_CURVE_RANGE);
            if (aaTarget != null) {
                armAa = true;
            } else {
                try {
                    if (RebornBosses.isBossActive()) {
                        int[] bp = RebornBosses.getActiveBossPos();
                        if (bp != null && isTargetInForwardCone(obj.fpPos, obj.fpVel, bp, TALON_AA_CURVE_RANGE)) {
                            armAa = true;
                            aaBoss = true;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        registerThrownObject(obj, speed, craterArmed, armAa, armAa ? TALON_AA_CURVE_DUR_FP : 0, aaTarget, aaBoss, false);
    }

    private static void registerThrownObject(GameObj obj, int initialSpeed, boolean craterArmed,
            boolean flakHoming, int flakTimerFp, GameObj flakTarget, boolean flakBossAim, boolean fromModule) {
        // Prefer the object's existing record over ANY earlier hole in the ring.
        int slot = -1;
        int firstFree = -1;
        int oldest = 0;
        int minTtl = Integer.MAX_VALUE;
        for (int i = 0; i < MAX_THROWN; i++) {
            if (thrownObjs[i] == obj) {
                slot = i;
                break;
            }
            if (thrownObjs[i] == null || thrownObjs[i].deleted || thrownTtl[i] <= 0) {
                if (firstFree < 0) firstFree = i;
            } else if (thrownTtl[i] < minTtl) {
                minTtl = thrownTtl[i];
                oldest = i;
            }
        }
        if (slot < 0) slot = firstFree >= 0 ? firstFree : oldest;
        thrownObjs[slot] = obj;
        thrownTtl[slot] = 262144; // 4.0s throw attribution window
        thrownLastSpeed[slot] = initialSpeed;
        thrownCraterArmed[slot] = craterArmed;
        thrownFlakHoming[slot] = flakHoming;
        thrownFlakTimer[slot] = flakHoming ? flakTimerFp : 0;
        thrownFlakTarget[slot] = flakHoming ? flakTarget : null;
        thrownFlakBossAim[slot] = flakHoming && flakBossAim;
        thrownFromModule[slot] = fromModule;
        try {
            RebornBosses.registerPlayerThrownObj(obj, fromModule, fromModule ? activeCastId : -1);
        } catch (Throwable ignored) {
        }
    }

    // =========================================================================
    // BOSS & GAMEPAD CROSS-MODULE PUBLIC APIS (Synced #78, #80, #82, #86)
    // =========================================================================

    public static int getBossClawDamageMultiplierFP() {
        long base = (long) BOSS_CLAW_DMG_MULT_FP[ShipBridge.getCurrentShip()];
        long magBreak = (long) ShipBridge.getClawArmorBreakMultFP(); // +12%/Magnet pip
        long combined = (base * magBreak) >> 16;
        int fleetBonusPct = ShipBridge.getFleetMasteryClawDamageBonusPct(); // +2%/fleet pip, cap +80%
        int relicThrowPct = ShipBridge.getRelicThrowDamageBonusPctSafe();   // v9 §4.2: +6% RELIC_0 Kinetic Clamp
        int totalBonusPct = fleetBonusPct + relicThrowPct;
        if (totalBonusPct > 0) {
            combined = (combined * (long) (100 + totalBonusPct)) / 100L;
        }
        return (int) combined;
    }

    public static int getBossStaggerMultiplierFP() {
        return BOSS_STAGGER_MULT_FP[ShipBridge.getCurrentShip()];
    }

    public static int getEmptyClawLashBossDamage() {
        return (ShipBridge.getCurrentShip() == SHIP_SCOUT) ? 9 : 7;
    }

    public static boolean isSolarAegisReady() {
        return ShipBridge.getCurrentShip() == SHIP_SOLARIS && fpSolarAegisCd <= 0;
    }

    public static boolean isSingularityBeamActive() {
        return beamActive;
    }

    public static boolean isSingularityBeamCharging() {
        return beamActive && fpBeamTimer < BEAM_CHARGE_FP;
    }

    /** Returns 0 when inactive, or elapsed hit-ripple progress (1..65536) during 0.35s reactive spark pulse. */
    public static int getDamageRippleFracFP() {
        if (fpDamageRippleTimer <= 0) {
            return 0;
        }
        int frac = FP_ONE - (int) ((((long) fpDamageRippleTimer) << 16) / (long) DAMAGE_RIPPLE_DUR_FP);
        if (frac < 1) {
            frac = 1;
        } else if (frac > FP_ONE) {
            frac = FP_ONE;
        }
        return frac;
    }

    /** Callback from RebornBosses when player hits boss with claw slam or thrown object. */
    public static void onBossHitByClaw(int dmgDealt) {
        ObjPlayer player = GameLogic.player;
        if (player == null) {
            return;
        }
        if (dmgDealt > 0) {
            onClawMasteryAction(2); // Boss claw slam earns half a free Capacitor charge!
        }
        if (ShipBridge.getCurrentShip() == SHIP_XENOCLAW && dmgDealt > 0) {
            tryXenoclawSiphonHeal(player, 7);
        }
    }

    /**
     * Extended callback alias from RebornBosses (#78, P1-09, v5 Pillar 3):
     * Triggers Magnet Lv.3+ HEAVY CRATER SLAM (+35% bonus boss slam dmg) or
     * Talonator TITAN CRATER OVERDRIVE (11.0m, 5 hits, +35% + 12 flat boss shockwave bonus)!
     */
    public static void onBossClawHit(int[] hitPos, int damageDealt, boolean isHeavyThrow) {
        onBossHitByClaw(damageDealt);
        int ship = ShipBridge.getCurrentShip();
        int magPips = ShipBridge.getStatPipsBought(ship, 2);
        boolean hasMagLv3 = (magPips >= 3);
        boolean isTalonator = (ship == SHIP_TALONATOR);
        if (isHeavyThrow && hitPos != null && (isTalonator || hasMagLv3)) {
            for (int i = 0; i < MAX_THROWN; i++) {
                if (thrownCraterArmed[i] && thrownObjs[i] != null && thrownObjs[i].fpPos != null) {
                    int dx = thrownObjs[i].fpPos[0] - hitPos[0];
                    int dy = thrownObjs[i].fpPos[1] - hitPos[1];
                    if (dx < 0) {
                        dx = -dx;
                    }
                    if (dy < 0) {
                        dy = -dy;
                    }
                    if (dx < 1048576 && dy < 1048576) { // within 16m of boss impact
                        thrownCraterArmed[i] = false;
                    }
                }
            }
            triggerHeavyCraterSlam(hitPos, isTalonator, hasMagLv3);
            if (hasMagLv3 && damageDealt > 0) {
                int bonusDmg = ((damageDealt * 35) + 50) / 100;
                if (isTalonator) {
                    bonusDmg += 12; // TITAN CRATER OVERDRIVE flat boss shockwave bonus!
                }
                int relicThrowPct = ShipBridge.getRelicThrowDamageBonusPctSafe();
                if (relicThrowPct > 0) {
                    bonusDmg = ((bonusDmg * (100 + relicThrowPct)) + 50) / 100;
                }
                int radius = isTalonator ? TITAN_CRATER_RADIUS : HEAVY_CRATER_RADIUS;
                if (bonusDmg > 0) {
                    try {
                        if (RebornBosses.isBossActive()) {
                            RebornBosses.damageBossInRadius(hitPos, radius, bonusDmg, false, -1, bonusDmg);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    /** Callback from RebornBosses on duel boss victory: +1 tactical charge if module unlocked & < max. */
    public static void onBossDefeated(int[] fpBossPos) {
        onBossDefeatedDropAmmo();
    }

    public static void onBossDefeatedDropAmmo() {
        int ship = ShipBridge.getCurrentShip();
        if (ShipBridge.isWeaponUnlocked(ship) && ShipBridge.getAmmoCount() < ShipBridge.getMaxAmmoForShip(ship)) {
            if (ShipBridge.incAmmo()) {
                ObjPlayer player = GameLogic.player;
                if (player != null && GameApp.gameScreen != null) {
                    GameApp.gameScreen.addWorldTextMessageAtWorldPos("+1 MODULE CHARGE!", 0xFF38E8FF, player.fpPos);
                }
            }
        }
    }

    /** Gamepad trigger (X / R1) from RebornGamepad. */
    public static boolean tryFireModuleFromGamepad() {
        try {
            ObjPlayer player = GameLogic.player;
            if (player == null || player.losingLastLife || player.crashState != 0 || player.fpPos == null) {
                return false;
            }
            if (GameScreen.game == null || GameScreen.game.gameState != 2 || GameScreen.isPaused()) {
                return false;
            }
            ensurePlayerWeapon();
            if (!ShipBridge.isWeaponUnlockedForCurrentShip()) {
                showRateLimitedToast(TOAST_LOCKED, 0xFFFFAA44);
                return false;
            }
            if (fpModuleCooldown > 0 || moduleCdPending || isAnyModuleRunning()) {
                showRateLimitedToast(TOAST_COOLDOWN, 0xFF38E8FF);
                return false;
            }
            if (getTotalAvailableModuleCharges() <= 0) {
                showRateLimitedToast(TOAST_NO_AMMO, 0xFFFF5555);
                return false;
            }
            if (activeInstance == null) {
                return false;
            }
            return activeInstance.tryActivateCurrentModule();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Delegating alias for #54 naming. */
    public static boolean tryActivateModuleFromGamepad() {
        return tryFireModuleFromGamepad();
    }

    /**
     * Locked v3 API (#138, #140): Touch-clickable handler for earned Tactical Boost HUD badges.
     * Called by PlatformBridge BEFORE forwarding touch down to ObjPlayer claw deploy/drop!
     * Returns true iff a visible stored Boost badge consumed the tap (suppressing accidental claw drop).
     */
    public static boolean handleBoostBadgeTouch(int screenX, int screenY) {
        try {
            if (GameScreen.game == null || GameScreen.game.gameState != 2 || GameScreen.isPaused()) {
                return false;
            }
            final int pad = 6;
            for (int i = 0; i < 3; i++) {
                if (!boostRectVisible[i] || boostCharges[i] <= 0 || boostTimers[i] > 0) {
                    continue;
                }
                if (screenX >= boostRectX[i] - pad && screenX <= boostRectX[i] + boostRectW[i] + pad
                        && screenY >= boostRectY[i] - pad && screenY <= boostRectY[i] + boostRectH[i] + pad) {
                    tryTriggerTacticalBoostFromGamepad(i);
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Gamepad trigger (Y=0, B=1, L1/L2=2) from RebornGamepad. */
    public static boolean tryTriggerTacticalBoostFromGamepad(int idx) {
        try {
            int b = idx;
            if (b >= BOOST_SUBTYPE_BASE && b < BOOST_SUBTYPE_BASE + 3) {
                b -= BOOST_SUBTYPE_BASE;
            }
            if (b < 0 || b > 2) {
                return false;
            }
            ObjPlayer player = GameLogic.player;
            if (player == null || player.losingLastLife || player.crashState != 0 || player.fpPos == null) {
                return false;
            }
            if (GameScreen.game == null || GameScreen.game.gameState != 2 || GameScreen.isPaused()) {
                return false;
            }
            if (fpGlobalBoostCd > 0) {
                showRateLimitedToast("BOOST COOLDOWN", 0xFF38E8FF);
                return false;
            }
            if (boostCharges[b] <= 0) {
                showRateLimitedToast("EARN BOOST VIA CLAW", 0xFFFFAA44);
                return false;
            }
            boostCharges[b]--;
            activateBoost(b);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static int getBoostCharges(int idx) {
        if (idx < 0 || idx > 2) {
            return 0;
        }
        return boostCharges[idx];
    }

    private static void showRateLimitedToast(String msg, int argb) {
        long now = System.currentTimeMillis();
        if (now - lastFeedbackMs < 1200L) {
            return;
        }
        lastFeedbackMs = now;
        if (GameApp.gameScreen != null) {
            GameApp.gameScreen.addWorldTextMessageFixed(msg, argb, false);
        }
    }

    // =========================================================================
    // ENEMY DESTROYED & KILLSTREAK HOOKS (EARNED-ONLY CLAW REWARDS)
    // =========================================================================

    /** Hook in GameLogic.updateKillChain() when scoreMultiplier reaches 2/4/8 (v3: reachable at X4!). */
    public static void onKillStreak(int mult) {
        if (mult < 4 || fpStreakGrantCd > 0) {
            return;
        }
        grantKillstreakBoost("CLAW X" + mult + ": ");
    }

    private static void grantKillstreakBoost(String prefix) {
        if (fpStreakGrantCd > 0) {
            return;
        }
        // Grant +1 charge to first empty earned boost slot (max 1 per slot)
        int chosen = -1;
        for (int i = 0; i < 3; i++) {
            if (boostCharges[i] < MAX_BOOST_CHARGES) {
                chosen = i;
                break;
            }
        }
        if (chosen < 0) {
            return;
        }
        boostCharges[chosen]++;
        fpStreakGrantCd = STREAK_GRANT_CD_FP;
        SoundBank.sfxPlay(41, false, 95, 0);
        ShipBridge.triggerHaptic(22);
        if (GameApp.gameScreen != null) {
            GameApp.gameScreen.addWorldTextMessageFixed(prefix + BOOST_NAMES[chosen] + " READY!", BOOST_COLORS[chosen], false);
        }
    }

    private static void playSfxDebounced(int id, int vol) {
        long now = System.currentTimeMillis();
        if (id == 1) {
            if (now - lastSfx1Ms < 90L) {
                return;
            }
            lastSfx1Ms = now;
        } else if (id == 60) {
            if (now - lastSfx60Ms < 90L) {
                return;
            }
            lastSfx60Ms = now;
        }
        SoundBank.sfxPlay(id, false, vol, 0);
    }

    /** P1-05: Persistent UID claw-hit tagging for delayed explosions (3s crashing choppers / burning tanks). */
    private static void tagClawUid(int uid) {
        if (uid == 0) {
            return;
        }
        for (int i = 0; i < clawTaggedUids.length; i++) {
            if (clawTaggedUids[i] == uid) {
                return;
            }
        }
        clawTaggedUids[clawTagCursor] = uid;
        clawTagCursor = (clawTagCursor + 1) % clawTaggedUids.length;
    }

    private static void untagClawUid(int uid) {
        if (uid == 0) {
            return;
        }
        for (int i = 0; i < clawTaggedUids.length; i++) {
            if (clawTaggedUids[i] == uid) {
                clawTaggedUids[i] = 0;
            }
        }
    }

    private static boolean isClawTagged(int uid) {
        if (uid == 0) {
            return false;
        }
        for (int i = 0; i < clawTaggedUids.length; i++) {
            if (clawTaggedUids[i] == uid) {
                return true;
            }
        }
        return false;
    }

    private static boolean consumeClawTag(int uid) {
        if (uid == 0) {
            return false;
        }
        for (int i = 0; i < clawTaggedUids.length; i++) {
            if (clawTaggedUids[i] == uid) {
                clawTaggedUids[i] = 0;
                return true;
            }
        }
        return false;
    }

    /** P1-06: Live world scan for active Boost Orbs (never leaks on offscreen cull!). */
    private static int countActiveBoostOrbsInWorld() {
        if (GameLogic.world == null || GameLogic.world.vecObjectList == null) {
            return 0;
        }
        Vector v = GameLogic.world.vecObjectList;
        int n = v.size();
        int count = 0;
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) v.elementAt(i);
            if (obj != null && !obj.deleted && obj.objClass == 24
                    && obj.subType >= BOOST_SUBTYPE_BASE && obj.subType <= BOOST_SUBTYPE_BASE + 2) {
                count++;
            }
        }
        return count;
    }

    /** P1-05: Hook in ObjHelicopter.startDying() to lock claw attribution BEFORE 3.0s spiral crash! */
    public static void onHelicopterStartDying(GameObj heli) {
        if (heli == null || isModuleDamaging || heli.fpPos == null) {
            return;
        }
        ObjPlayer player = GameLogic.player;
        if (player == null) {
            return;
        }
        if (isClawTagged(heli.uid) || isClawAttributedAt(heli.fpPos, player)) {
            tagClawUid(heli.uid);
        }
    }

    /** P1-05: Hook in ObjHuman non-abduction deaths to credit Xenoclaw +4 HP Bio-Siphon on claw/thrown kills! */
    public static void onHumanKilled(GameObj human) {
        if (human == null || isModuleDamaging || human.fpPos == null) {
            return;
        }
        ObjPlayer player = GameLogic.player;
        if (player == null || player.losingLastLife || GameScreen.game == null || GameScreen.game.gameState != 2) {
            return;
        }
        boolean clawAttr = consumeClawTag(human.uid) || isClawAttributedAt(human.fpPos, player);
        if (!clawAttr) {
            return;
        }
        onClawMasteryAction(1);
        if (ShipBridge.getCurrentShip() == SHIP_XENOCLAW) {
            tryXenoclawSiphonHeal(player, 4);
        }
    }

    /**
     * Backwards-compatible 3-arg overload delegating to 4-arg UID-aware destroy hook.
     */
    public static void onEnemyDestroyed(int[] fpPos, int objClass, int subType) {
        onEnemyDestroyed(fpPos, objClass, subType, 0);
    }

    /**
     * Hook in ObjInteractive.onDamageStateChanged, ObjObstacle.onDamageStateChanged,
     * and ObjHelicopter.explode(). Strictly validates claw/thrown attribution (including delayed UID tags)!
     */
    public static void onEnemyDestroyed(int[] fpPos, int objClass, int subType, int uid) {
        if (fpPos == null || isModuleDamaging) {
            return; // Tactical Module kills NEVER earn field ammo or claw leech!
        }
        ObjPlayer player = GameLogic.player;
        if (player == null || player.losingLastLife || GameScreen.game == null || GameScreen.game.gameState != 2) {
            return;
        }

        boolean clawAttributed = (uid != 0 && consumeClawTag(uid)) || isClawAttributedAt(fpPos, player);
        if (!clawAttributed) {
            return;
        }
        onClawMasteryAction(1);

        // Ship 4 (XENOCLAW): Vampire Leech +4 HP on claw-throw kill (2.0s ICD)
        if (ShipBridge.getCurrentShip() == SHIP_XENOCLAW) {
            tryXenoclawSiphonHeal(player, 4);
        }

        // Elite Tank (objClass 14, subType 33) or Hard Army Chopper (objClass 27, subType 2)
        boolean isElite = (objClass == 14 && subType == 33) || (objClass == 27 && subType == 2);
        if (!isElite) {
            return;
        }

        // 15% chance +1 tactical ammo charge (45s CD, max 2 per run, only if module unlocked)
        int ship = ShipBridge.getCurrentShip();
        if (fpFieldAmmoCd <= 0 && fieldAmmoDropsThisRun < MAX_FIELD_AMMO_DROPS_RUN
                && ShipBridge.isWeaponUnlocked(ship)
                && ShipBridge.getAmmoCount() < ShipBridge.getMaxAmmoForShip(ship)) {
            if (GameLogic.randRange(0, 99) < 15) {
                if (ShipBridge.incAmmo()) {
                    fpFieldAmmoCd = FIELD_DROP_CD_FP;
                    fieldAmmoDropsThisRun++;
                    GameApp.gameScreen.addWorldTextMessageAtWorldPos("+1 MODULE CHARGE!", 0xFF38E8FF, fpPos);
                }
            }
        }

        // 12% chance drop glowing Tactical Boost field orb (45s CD, max 1 live orb in world via P1-06 live scan)
        if (fpFieldBoostOrbCd <= 0 && countActiveBoostOrbsInWorld() < 1) {
            if (GameLogic.randRange(0, 99) < 12) {
                int bType = GameLogic.randRange(0, 2);
                if (bType < 0) {
                    bType = 0;
                } else if (bType > 2) {
                    bType = 2;
                }
                ObjPowerUp orb = ObjPowerUp.spawn(fpPos, BOOST_SUBTYPE_BASE + bType, 0);
                if (orb != null) {
                    fpFieldBoostOrbCd = FIELD_DROP_CD_FP;
                }
            }
        }
    }

    private static boolean isClawAttributedAt(int[] fpPos, ObjPlayer player) {
        // 1) Directly near active claw tip
        if (player.chainState != 0 && player.fpPosClaw != null) {
            int dx = fpPos[0] - player.fpPosClaw[0];
            int dy = fpPos[1] - player.fpPosClaw[1];
            if (dx < 0) {
                dx = -dx;
            }
            if (dy < 0) {
                dy = -dy;
            }
            if (dx < 524288 && dy < 524288) { // within 8m of active claw
                return true;
            }
        }
        // 2) Near any recently claw-thrown object
        for (int i = 0; i < MAX_THROWN; i++) {
            GameObj t = thrownObjs[i];
            if (t != null && thrownTtl[i] > 0 && !thrownFromModule[i] && !isPlayerCargo(t)
                    && thrownLastSpeed[i] >= 524288 && t.fpPos != null) {
                int dx = fpPos[0] - t.fpPos[0];
                int dy = fpPos[1] - t.fpPos[1];
                if (dx < 0) {
                    dx = -dx;
                }
                if (dy < 0) {
                    dy = -dy;
                }
                if (dx < 589824 && dy < 589824) { // within 9m of thrown object
                    return true;
                }
            }
        }
        return false;
    }

    private static void tryXenoclawSiphonHeal(ObjPlayer player, int hpAmount) {
        if (fpSiphonIcd > 0 || player == null || player.crashState != 0) {
            return;
        }
        fpSiphonIcd = XENO_SIPHON_ICD_FP;
        fpSiphonHaloTimer = 22938; // 0.35s crimson siphon halo burst!
        player.awardHealth(hpAmount << 16, GameScreen.iconHealth != null);
        ShipBridge.triggerHaptic(16);
        if (GameApp.gameScreen != null) {
            GameApp.gameScreen.addWorldTextMessageAtWorldPos("+" + hpAmount + " SIPHON", 0xFF55FF99, player.fpPos);
        }
    }

    // =========================================================================
    // BOOST POWERUP ORB HOOKS (ObjPowerUp subType 10/11/12)
    // =========================================================================

    public static void onPowerUpInit(ObjPowerUp p) {
        if (p == null) {
            return;
        }
        int b = p.subType - BOOST_SUBTYPE_BASE;
        if (b >= 0 && b <= 2) {
            ShipBridge.setPowerUpFrame(p, 0);
            p.fpScale = 72090; // ~1.10x visible orb
        }
    }

    public static boolean onPowerUpPaint(ObjPowerUp p, fgolGraphics g) {
        if (p == null || g == null) {
            return false;
        }
        int b = p.subType - BOOST_SUBTYPE_BASE;
        if (b < 0 || b > 2) {
            return false;
        }
        ShipBridge.worldToScreen(tmpScr, p.fpPos);
        int scale = (int) ((((long) p.fpScale) * (long) ShipBridge.getCameraZoomScale()) >> 16);
        int col = BOOST_COLORS[b];
        ShipBridge.paintPowerUpSprite(p, g, tmpScr[0], tmpScr[1], scale, p.fpRot, col, 1);
        ShipBridge.paintPowerUpSprite(p, g, tmpScr[0], tmpScr[1], (scale * 3) >> 2, 0, -1, 0);
        RebornGfx.resetGraphicsState(g);
        return true;
    }

    public static boolean onPowerUpCollected(ObjPowerUp p) {
        if (p == null) {
            return false;
        }
        int b = p.subType - BOOST_SUBTYPE_BASE;
        if (b < 0 || b > 2) {
            return false;
        }
        SoundBank.sfxPlay(41, false, 100, 0);
        if (fpGlobalBoostCd <= 0 && boostTimers[b] <= 0) {
            activateBoost(b);
        } else if (boostCharges[b] < MAX_BOOST_CHARGES) {
            boostCharges[b]++;
            if (GameApp.gameScreen != null) {
                GameApp.gameScreen.addWorldTextMessageAtWorldPos(BOOST_NAMES[b] + " STORED", BOOST_COLORS[b], p.fpPos);
            }
        }
        return true;
    }

    private static void activateBoost(int b) {
        boostTimers[b] = getEffectiveBoostDurationFP(b);
        fpGlobalBoostCd = GLOBAL_BOOST_CD_FP;
        SoundBank.sfxPlay(180, false, 100, 0); // P2-AUD-01: non-looping pickup_powerclaw fanfare
        ShipBridge.requestScreenShake(49152);
        ShipBridge.triggerHaptic(32);
        if (GameApp.gameScreen != null) {
            GameApp.gameScreen.addWorldTextMessageFixed(BOOST_NAMES[b] + " ACTIVE!", BOOST_COLORS[b], false);
        }
    }

    // =========================================================================
    // PHASE FOCUS (TIME SLOW) PER-OBJECT DT ISOLATION
    // =========================================================================

    public static void beginObjDt(GameObj obj) {
        if (boostTimers[BOOST_PHASE_FOCUS] <= 0 || obj == null) {
            return;
        }
        ObjPlayer player = GameLogic.player;
        if (obj == player || (player != null && obj == player.grabbedObj)) {
            return; // Player & grabbed target stay 1.0x snappy!
        }
        if (!dtSplitActive) {
            savedFpDt = GameApp.fp_deltatime;
            savedFpInvDt = GameLogic.fpInvDeltaTime;
            int slowDt = (int) ((((long) savedFpDt) * (long) PHASE_FOCUS_SCALE_FP) >> 16);
            if (slowDt < 128) {
                slowDt = 128;
            }
            GameApp.fp_deltatime = slowDt;
            GameLogic.fpInvDeltaTime = (int) (4294967296L / (long) slowDt);
            dtSplitActive = true;
        }
    }

    public static void endObjDt() {
        if (dtSplitActive) {
            GameApp.fp_deltatime = savedFpDt;
            GameLogic.fpInvDeltaTime = savedFpInvDt;
            dtSplitActive = false;
        }
    }

    public static void ensureDtRestored() {
        endObjDt();
    }

    // =========================================================================
    // MAIN FRAME TICK (GameLogic.process hook + BasicWeapon touch override)
    // =========================================================================

    public static void process(GameLogic gl) {
        if (gl == null || gl.gameState != 2 || GameScreen.isPaused()) {
            return;
        }
        int dt = GameApp.fp_deltatime;
        if (dt <= 0 || dt > 16384) {
            dt = 1092;
        }

        fpBoostPhase = (fpBoostPhase + ((int) ((5242880L * dt) >> 16))) & ANGLE_MASK;
        fpFlightFxClockMs = (fpFlightFxClockMs + ((dt * 1000) >> 16)) & 0x3FFFFFFF;

        if (fpModuleCooldown > 0) {
            fpModuleCooldown -= dt;
            if (fpModuleCooldown < 0) {
                fpModuleCooldown = 0;
            }
        }
        if (fpCapThrowIcd > 0) {
            fpCapThrowIcd = fpCapThrowIcd > dt ? fpCapThrowIcd - dt : 0;
        }
        if (fpGlobalBoostCd > 0) {
            fpGlobalBoostCd = fpGlobalBoostCd > dt ? fpGlobalBoostCd - dt : 0;
        }
        if (fpStreakGrantCd > 0) {
            fpStreakGrantCd = fpStreakGrantCd > dt ? fpStreakGrantCd - dt : 0;
        }
        if (fpFieldAmmoCd > 0) {
            fpFieldAmmoCd = fpFieldAmmoCd > dt ? fpFieldAmmoCd - dt : 0;
        }
        if (fpFieldBoostOrbCd > 0) {
            fpFieldBoostOrbCd = fpFieldBoostOrbCd > dt ? fpFieldBoostOrbCd - dt : 0;
        }
        if (fpScoutDeflectCd > 0) {
            fpScoutDeflectCd = fpScoutDeflectCd > dt ? fpScoutDeflectCd - dt : 0;
        }
        if (fpSiphonIcd > 0) {
            fpSiphonIcd = fpSiphonIcd > dt ? fpSiphonIcd - dt : 0;
        }
        if (fpSolarAegisCd > 0) {
            fpSolarAegisCd = fpSolarAegisCd > dt ? fpSolarAegisCd - dt : 0;
        }
        if (fpParryFlashTimer > 0) {
            fpParryFlashTimer = fpParryFlashTimer > dt ? fpParryFlashTimer - dt : 0;
        }
        if (fpCraterFxTimer > 0) {
            fpCraterFxTimer = fpCraterFxTimer > dt ? fpCraterFxTimer - dt : 0;
        }
        if (fpMustaxPulseTimer > 0) {
            fpMustaxPulseTimer = fpMustaxPulseTimer > dt ? fpMustaxPulseTimer - dt : 0;
        }
        if (fpSiphonHaloTimer > 0) {
            fpSiphonHaloTimer = fpSiphonHaloTimer > dt ? fpSiphonHaloTimer - dt : 0;
        }
        if (fpDamageRippleTimer > 0) {
            fpDamageRippleTimer = fpDamageRippleTimer > dt ? fpDamageRippleTimer - dt : 0;
        }
        if (fpBeamMuzzleBurstTimer > 0) {
            fpBeamMuzzleBurstTimer = fpBeamMuzzleBurstTimer > dt ? fpBeamMuzzleBurstTimer - dt : 0;
        }
        if (fpReactiveAegisCd > 0) {
            fpReactiveAegisCd = fpReactiveAegisCd > dt ? fpReactiveAegisCd - dt : 0;
        }
        if (fpAutoRegenFxTimer > 0) {
            fpAutoRegenFxTimer = fpAutoRegenFxTimer > dt ? fpAutoRegenFxTimer - dt : 0;
        }
        if (fpReactiveAegisFxTimer > 0) {
            fpReactiveAegisFxTimer = fpReactiveAegisFxTimer > dt ? fpReactiveAegisFxTimer - dt : 0;
        }
        for (int i = 0; i < VORTEX_MAX_STREAKS; i++) {
            if (flakStreakTimer[i] > 0) {
                flakStreakTimer[i] = flakStreakTimer[i] > dt ? flakStreakTimer[i] - dt : 0;
            }
        }

        // v3 Reachable Killstreak Boost: award at 14-kill chain (in addition to X4/X8 callback)
        if (gl.playerKillChain >= 14 && fpStreakGrantCd <= 0) {
            grantKillstreakBoost("CHAIN 14: ");
        }

        for (int i = 0; i < 3; i++) {
            if (boostTimers[i] > 0) {
                boostTimers[i] -= dt;
                if (boostTimers[i] < 0) {
                    boostTimers[i] = 0;
                }
            }
        }

        ObjPlayer player = GameLogic.player;
        if (player == null || player.crashState != 0 || player.losingLastLife) {
            return;
        }

        // Apply RELIC_5 (+5% flight speed, 1x per ObjPlayer instance!) if unlocked mid-run
        applyRelic5SpeedBonusIfReady(player);

        // Titan Claw scale interpolation (smoothly restores to 1.0x when boost ends)
        int targetClawScale = (boostTimers[BOOST_TITAN_CLAW] > 0) ? TITAN_CLAW_SCALE_FP : FP_ONE;
        player.fpCurrentClawScale = targetClawScale;

        // Tick Ship Archetype Passives & v5 Upgrade Milestones (Speed Slipstream, Shield Regen/Aegis)
        updateShipPassives(player, dt);
        updateShieldMilestonePerks(player, dt);

        // Tick Aegis Reflect boost aura
        if (boostTimers[BOOST_AEGIS_REFLECT] > 0) {
            reflectProjectilesNear(player.fpPos, AEGIS_REFLECT_RADIUS, player, true, false);
        }

        // Tick Thrown-Object physics tracker (Talonator Crater + Hornet Air Bonus)
        updateThrownTracker(player, dt);

        // Tick Active Tactical Module effects & stunned enemies
        updateModuleEffects(player, dt);
    }

    /**
     * v9 [C-03] Hook in GameLogic.process() right AFTER updateGameState() (before checkDeletedObjs()):
     * Re-applies Gravity Well air lockdown pull/jam/wobble & EMP stun weapon freeze AFTER vanilla
     * ObjHelicopter.aiUpdateStateAttack() / ObjFighterJet.aiUpdateStateWander() run, so enemy AI
     * can NEVER overwrite tryToShoot=false, fpAIDesiredPos, or fpPos on the same frame!
     * Strictly zero heap allocations.
     */
    public static void postWorldProcess(GameLogic gl) {
        if (gl == null || gl.gameState != 2 || GameScreen.isPaused()) {
            return;
        }
        int dt = GameApp.fp_deltatime;
        if (dt <= 0 || dt > 16384) {
            dt = 1092;
        }
        ObjPlayer player = GameLogic.player;
        if (player == null || player.crashState != 0 || player.losingLastLife) {
            return;
        }

        // Keep EMP-stunned enemies' weapon timers & tryToShoot locked post-AI!
        for (int i = 0; i < stunnedObjs.length; i++) {
            GameObj obj = stunnedObjs[i];
            if (obj == null || obj.deleted || stunnedTimers[i] <= 0) {
                continue;
            }
            obj.fpAIStateTime = 0;
            ShipBridge.applyEmpStunToEnemy(obj);
        }

        // Apply Gravity Well anti-air lockdown pull/jam/wobble AFTER ObjHelicopter/ObjPlane AI!
        if (vortexActive && !vortexPopped && vortexAirCount > 0) {
            for (int i = 0; i < vortexAirCount; i++) {
                GameObj air = vortexAirObjs[i];
                if (air == null || air.deleted || air.fpPos == null) {
                    continue;
                }
                if (!isWithinRange(vortexCenter, air.fpPos, VORTEX_AIR_LOCK_RADIUS)) {
                    continue;
                }
                int wobblePhase = (fpBoostPhase + (i * 2796202)) & ANGLE_MASK;
                if (ShipBridge.isHelicopterAlive(air)) {
                    ShipBridge.applyGravityLockdownToHelicopter(air, vortexCenter, dt, wobblePhase);
                } else if (ShipBridge.isPlaneAlive(air)) {
                    ShipBridge.applyGravityDragToPlane(air, vortexCenter, dt, wobblePhase);
                }
            }
        }
    }

    private static void updateShipPassives(ObjPlayer player, int dt) {
        int ship = ShipBridge.getCurrentShip();

        // P1-05 + v9 [C-01]: Tag enemies struck by active claw AND allow active claw swipe to down Fighter Jets!
        if (!isModuleDamaging && player.chainState != 0 && player.fpPosClaw != null
                && GameLogic.world != null && GameLogic.world.vecObjectList != null) {
            Vector v = GameLogic.world.vecObjectList;
            int n = v.size();
            for (int i = 0; i < n; i++) {
                GameObj foe = (GameObj) v.elementAt(i);
                if (foe == null || foe.deleted || foe == player || foe.fpPos == null) {
                    continue;
                }
                boolean isJet = ShipBridge.isPlaneAlive(foe);
                if (!isJet && foe.objType != 2 && foe.objType != 8 && foe.objClass != 14 && foe.objClass != 28) {
                    continue;
                }
                int dx = foe.fpPos[0] - player.fpPosClaw[0];
                int dy = foe.fpPos[1] - player.fpPosClaw[1];
                if (dx > -393216 && dx < 393216 && dy > -393216 && dy < 393216) { // within 6m of active claw
                    tagClawUid(foe.uid);
                    // v9 [C-01]: ObjFighterJet spawns with collideType=0 -> claw proximity swipe (<=3.5m) downs it!
                    if (isJet && dx > -229376 && dx < 229376 && dy > -229376 && dy < 229376) {
                        applyHitsToEnemy(foe, 4, player.fpPosClaw);
                        if (!ShipBridge.isPlaneAlive(foe)) {
                            onClawMasteryAction(1);
                            if (ship == SHIP_XENOCLAW) {
                                tryXenoclawSiphonHeal(player, 4);
                            }
                            ShipBridge.createEffect(46, 3, foe.fpPos, 81920);
                            playSfxDebounced(2, 85);
                            ShipBridge.requestScreenShake(65536);
                            ShipBridge.triggerHaptic(24);
                        }
                    }
                }
            }
        }

        // Ship 0 (SCOUT): Quick-Whip Deflect - fast empty claw (>=18 m/s) swats rockets within 3.5m (2.40s CD)!
        if (ship == SHIP_SCOUT && player.grabbedObj == null && player.chainState != 0 && fpScoutDeflectCd <= 0) {
            int clawSpeed = VecMath.len2d(player.fpVelClaw);
            if (clawSpeed >= SCOUT_WHIP_SPEED_MIN) {
                if (reflectProjectilesNear(player.fpPosClaw, SCOUT_DEFLECT_RADIUS, player, false, true)) {
                    fpScoutDeflectCd = SCOUT_DEFLECT_CD_FP;
                    onClawMasteryAction(2);
                    ShipBridge.requestScreenShake(49152);
                    ShipBridge.triggerHaptic(24);
                    if (GameApp.gameScreen != null) {
                        GameApp.gameScreen.addWorldTextMessageAtWorldPos("WHIP DEFLECT!", 0xFF38E8FF, player.fpPosClaw);
                    }
                }
            }
        }

        // Ship 2 (HORNET): High-Speed Evasion (>= 85% top speed -> -30% dmg)
        if (player.fpMovementSpeedFast > 0 && player.fpVel != null) {
            int speed = VecMath.len2d(player.fpVel);
            hornetEvading = (ship == SHIP_HORNET) && (speed >= ((player.fpMovementSpeedFast * 85) / 100));
        } else {
            hornetEvading = false;
        }

        // Ship 5 (SOLARIS-0): Solar Aegis Auto-Parry (every 12.0s reflects incoming missile within 4.5m!)
        if (ship == SHIP_SOLARIS && fpSolarAegisCd <= 0) {
            if (reflectProjectilesNear(player.fpPos, SOLAR_AEGIS_RADIUS, player, false, false)) {
                fpSolarAegisCd = SOLAR_AEGIS_CD_FP;
                fpParryFlashTimer = 26214; // 0.40s golden ring flash
                parryFlashPos[0] = player.fpPos[0];
                parryFlashPos[1] = player.fpPos[1];
                onClawMasteryAction(2);
                ShipBridge.requestScreenShake(49152);
                ShipBridge.triggerHaptic(24);
                if (GameApp.gameScreen != null) {
                    GameApp.gameScreen.addWorldTextMessageAtWorldPos("SOLAR PARRY!", 0xFFFFD25A, player.fpPos);
                }
            }
        }
    }

    /**
     * v5 Pillar 3 Shield Milestones:
     * - Lv.2+ HULL AUTO-REGEN: After 5.0s without combat damage, regenerates +4 HP/s (+2 HP every 0.5s) w/ shimmer.
     * - Lv.4+ REACTIVE AEGIS: Burst damage >= 18 HP triggers 12.0m cyan-gold shockwave vaporizing rockets/bullets
     *   and knocking back nearby foes (+3 hits, 12.0s CD, "AEGIS PULSE!").
     */
    private static void updateShieldMilestonePerks(ObjPlayer player, int dt) {
        int ship = ShipBridge.getCurrentShip();
        int shdPips = ShipBridge.getStatPipsBought(ship, 1);
        int curHp = player.fpHealth;

        // Ignore vanilla passive hunger drain (~2.5-5 HP/s) when detecting combat damage!
        int drainRate = player.fpHealthDrainRate > 327680 ? player.fpHealthDrainRate : 327680;
        int maxPassiveDrain = (int) ((((long) drainRate) * (long) dt) >> 16) + 8192;
        int hpDrop = (lastObservedPlayerHp >= 0) ? (lastObservedPlayerHp - curHp) : 0;
        int combatHit = hpDrop > maxPassiveDrain ? hpDrop : 0;
        if (pendingCombatDamageThisFrame > combatHit) {
            combatHit = pendingCombatDamageThisFrame;
        }
        pendingCombatDamageThisFrame = 0;

        if (combatHit > 0) {
            fpTimeSinceLastDamage = 0;
            fpAutoRegenTickTimer = 0;
            fpDamageRippleTimer = DAMAGE_RIPPLE_DUR_FP;
            if (shdPips >= 4 && combatHit >= REACTIVE_AEGIS_MIN_HIT_FP && fpReactiveAegisCd <= 0) {
                triggerReactiveAegisShockwave(player);
            }
        } else {
            fpTimeSinceLastDamage += dt;
            if (shdPips >= 2 && fpTimeSinceLastDamage >= HULL_REGEN_DELAY_FP
                    && curHp > 0 && curHp < player.fpMaxHealth) {
                fpAutoRegenTickTimer += dt;
                if (fpAutoRegenTickTimer >= HULL_REGEN_TICK_FP) {
                    fpAutoRegenTickTimer -= HULL_REGEN_TICK_FP;
                    if (GameObj.game != null) {
                        player.awardHealth(HULL_REGEN_STEP_FP, false);
                    } else {
                        int nextHp = player.fpHealth + HULL_REGEN_STEP_FP;
                        player.fpHealth = nextHp < player.fpMaxHealth ? nextHp : player.fpMaxHealth;
                    }
                    fpAutoRegenFxTimer = 26214; // 0.40s emerald-cyan hull shimmer ring
                }
            }
        }
        lastObservedPlayerHp = player.fpHealth;
    }

    private static void triggerReactiveAegisShockwave(ObjPlayer player) {
        if (player == null || player.fpPos == null) {
            return;
        }
        fpReactiveAegisCd = REACTIVE_AEGIS_CD_FP;
        fpReactiveAegisFxTimer = 26214; // 0.40s expanding cyan-gold shockwave ring
        reactiveAegisFxPos[0] = player.fpPos[0];
        reactiveAegisFxPos[1] = player.fpPos[1];

        // Reflect/vaporize incoming rockets & bullets within 12.0m!
        reflectProjectilesNear(player.fpPos, REACTIVE_AEGIS_RADIUS, player, true, false);

        // Knock back and deal +3 hits to nearby threats within 12.0m
        if (GameLogic.world != null && GameLogic.world.vecObjectList != null) {
            Vector v = GameLogic.world.vecObjectList;
            int n = v.size();
            for (int i = 0; i < n; i++) {
                GameObj foe = (GameObj) v.elementAt(i);
                if (foe == null || foe.deleted || foe == player || foe.fpPos == null || foe.isAbductionTarget) {
                    continue;
                }
                if (foe.objType != 2 && foe.objType != 8 && foe.objClass != 14 && foe.objClass != 28) {
                    continue;
                }
                int dx = foe.fpPos[0] - player.fpPos[0];
                int dy = foe.fpPos[1] - player.fpPos[1];
                if (dx < -REACTIVE_AEGIS_RADIUS || dx > REACTIVE_AEGIS_RADIUS
                        || dy < -REACTIVE_AEGIS_RADIUS || dy > REACTIVE_AEGIS_RADIUS) {
                    continue;
                }
                tmpDir[0] = dx;
                tmpDir[1] = dy;
                int dist = VecMath.norm2d(tmpDir, tmpDir);
                if (dist <= REACTIVE_AEGIS_RADIUS) {
                    applyHitsToEnemy(foe, 3, player.fpPos);
                    if (foe.fpVel != null && dist > 0) {
                        foe.fpVel[0] += (int) ((((long) tmpDir[0]) * 983040L) >> 16);
                        foe.fpVel[1] += (int) ((((long) tmpDir[1]) * 983040L) >> 16);
                    }
                }
            }
        }

        ShipBridge.createEffect(38, 1, player.fpPos, 98304);
        ShipBridge.createEffect(46, 3, player.fpPos, 81920);
        SoundBank.sfxPlay(179, false, 95, 0); // Verified non-looping pickup_armour burst!
        ShipBridge.requestScreenShake(81920);
        ShipBridge.triggerHaptic(30);
        if (GameApp.gameScreen != null) {
            GameApp.gameScreen.addWorldTextMessageAtWorldPos("AEGIS PULSE!", 0xFF38E8FF, player.fpPos);
        }
    }

    /**
     * Reflects enemy rockets (and bullets when includeBullets==true) within radius around center.
     * Sets ignoreObjID = player.uid so RebornBosses natively detects reflected boss rockets.
     * v3 Hardcore Fix: Un-upgraded SCOUT (Lift Tier < 2) cannot Whip-Deflect Heavy Boss Warheads (subType 4)!
     */
    private static boolean reflectProjectilesNear(int[] center, int radius, ObjPlayer player, boolean includeBullets, boolean isScoutWhip) {
        if (GameLogic.world == null || GameLogic.world.vecObjectList == null || center == null) {
            return false;
        }
        Vector v = GameLogic.world.vecObjectList;
        int n = v.size();
        boolean reflectedAny = false;
        int[] bossPos = null;
        try {
            if (RebornBosses.isBossActive()) {
                bossPos = RebornBosses.getActiveBossPos();
            }
        } catch (Throwable t) {
            bossPos = null;
        }

        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) v.elementAt(i);
            if (obj == null || obj.deleted || obj.fpPos == null) {
                continue;
            }
            if (obj.objClass != 11 && (!includeBullets || obj.objClass != 10)) {
                continue;
            }
            int dx = obj.fpPos[0] - center[0];
            int dy = obj.fpPos[1] - center[1];
            if (dx < -radius || dx > radius || dy < -radius || dy > radius) {
                continue;
            }
            tmpPos[0] = dx;
            tmpPos[1] = dy;
            if (VecMath.len2d(tmpPos) > radius) {
                continue;
            }

            if (obj.objClass == 10) {
                // Vaporize enemy bullet on Aegis Reflect aura
                obj.requestDelete();
                ShipBridge.createEffect(23, 1, obj.fpPos, 32768);
                continue;
            }

            ObjRocket r = (ObjRocket) obj;
            if (r.subType == 7 || r.ignoreObjID == player.uid) {
                continue; // Already player-owned or reflected
            }

            // v3 Hardcore Fix: Heavy Boss Warheads (eTypeFighterJet == 4 during active boss) require Claw Lift Tier >= 2 for Scout Whip!
            if (isScoutWhip && !includeBullets && bossPos != null && r.subType == 4
                    && ShipBridge.getEffectiveClawLiftTier() < 2) {
                playSfxDebounced(60, 85);
                ShipBridge.createEffect(22, 2, r.fpPos, 49152);
                ShipBridge.triggerHaptic(18);
                showRateLimitedToast("HEAVY WARHEAD - UPGRADE CLAW", 0xFFFFAA44);
                continue;
            }

            // v9 [C-05]: Restore full collision mask + redirect toward active boss OR nearest air/armor threat!
            r.ignoreObjID = player.uid;
            r.collideTypeFlags = -1;
            r.isHeatSeeking = false;
            if (r.fpPropelTime < 131072) {
                r.fpPropelTime = 131072; // At least 2.0s return flight
            }
            int spd = VecMath.len2d(r.fpVel);
            if (spd < 3932160) {
                spd = 3932160; // Minimum 60 m/s fast return
            }
            if (bossPos != null) {
                r.targetObj = null;
                tmpDir[0] = bossPos[0] - r.fpPos[0];
                tmpDir[1] = bossPos[1] - r.fpPos[1];
            } else {
                GameObj aimTgt = findNearestHijackTarget(r.fpPos, VORTEX_FLAK_SCAN_RADIUS, player);
                r.targetObj = aimTgt;
                if (aimTgt != null && aimTgt.fpPos != null) {
                    tmpDir[0] = aimTgt.fpPos[0] - r.fpPos[0];
                    tmpDir[1] = aimTgt.fpPos[1] - r.fpPos[1];
                } else {
                    tmpDir[0] = -r.fpVel[0];
                    tmpDir[1] = -r.fpVel[1];
                }
            }
            if (VecMath.norm2d(tmpDir, tmpDir) > 0) {
                r.fpVel[0] = (int) ((((long) tmpDir[0]) * (long) spd) >> 16);
                r.fpVel[1] = (int) ((((long) tmpDir[1]) * (long) spd) >> 16);
                r.setRotToPointInVelDirection();
            }
            ShipBridge.createEffect(22, 3, r.fpPos, 65536);
            reflectedAny = true;

            // Single-rocket parry for Scout Whip & Solar Aegis; full aura for Aegis Reflect boost
            if (!includeBullets) {
                break;
            }
        }
        // P1-AUD-02: Play parry SFX at most ONCE per volley (debounced 90ms)
        if (reflectedAny) {
            playSfxDebounced(60, 95);
        }
        return reflectedAny;
    }

    private static void updateThrownTracker(ObjPlayer player, int dt) {
        int ship = ShipBridge.getCurrentShip();
        for (int i = 0; i < MAX_THROWN; i++) {
            GameObj obj = thrownObjs[i];
            if (obj == null) {
                continue;
            }
            if (isPlayerCargo(obj)) {
                clearThrownSlot(i);
                continue;
            }
            thrownTtl[i] -= dt;
            if (thrownTtl[i] <= 0) {
                clearThrownSlot(i);
                continue;
            }
            if (obj.deleted) {
                if (thrownCraterArmed[i] && obj.fpPos != null
                        && thrownLastSpeed[i] >= BARRIER_OVERLOAD_MIN_SPEED) {
                    int magPips = ShipBridge.getStatPipsBought(ship, 2);
                    triggerTrackedCrater(i, obj.fpPos, ship == SHIP_TALONATOR, magPips >= 3);
                }
                clearThrownSlot(i);
                continue;
            }

            int curSpeed = VecMath.len2d(obj.fpVel);
            int prevSpeed = thrownLastSpeed[i];
            thrownLastSpeed[i] = curSpeed;

            // v8 Barrier Overload: fast flying thrown objects (>= 18 m/s) overload locked barriers on contact!
            if (curSpeed >= BARRIER_OVERLOAD_MIN_SPEED && obj.fpPos != null) {
                notifyBarrierOverloadSafe(obj.fpPos[0], obj.fpPos[1], thrownFromModule[i]);
            }

            // v8 Talonator Flak Slingshot & Passive AA Throw Curve Assist (gentle homing toward Air / Boss / Armor!)
            if (thrownFlakHoming[i] && thrownFlakTimer[i] > 0 && obj.fpPos != null && obj.fpVel != null) {
                thrownFlakTimer[i] -= dt;
                int[] aimPos = null;
                GameObj targetObj = thrownFlakTarget[i];
                if (targetObj != null && !targetObj.deleted && targetObj.fpPos != null
                        && (ShipBridge.isHelicopterAlive(targetObj) || ShipBridge.isPlaneAlive(targetObj)
                            || targetObj.objClass == 14)) {
                    aimPos = targetObj.fpPos;
                } else if (thrownFlakBossAim[i]) {
                    try {
                        if (RebornBosses.isBossActive()) {
                            aimPos = RebornBosses.getActiveBossPos();
                        }
                    } catch (Throwable ignored) {
                        aimPos = null;
                    }
                } else if (curSpeed >= TALON_AA_CURVE_MIN_SPEED) {
                    GameObj reAir = findNearestAirTarget(obj.fpPos, TALON_AA_CURVE_RANGE);
                    if (reAir != null) {
                        thrownFlakTarget[i] = reAir;
                        targetObj = reAir;
                        aimPos = reAir.fpPos;
                    }
                }

                if (aimPos != null && curSpeed > 327680) {
                    tmpDir[0] = aimPos[0] - obj.fpPos[0];
                    tmpDir[1] = aimPos[1] - obj.fpPos[1];
                    int distToTarget = VecMath.norm2d(tmpDir, tmpDir);
                    if (distToTarget > 0) {
                        int desVx = (int) ((((long) tmpDir[0]) * (long) curSpeed) >> 16);
                        int desVy = (int) ((((long) tmpDir[1]) * (long) curSpeed) >> 16);
                        if (thrownFromModule[i]) {
                            obj.fpVel[0] = ((obj.fpVel[0] * 5) + (desVx * 2)) / 7;
                            obj.fpVel[1] = ((obj.fpVel[1] * 5) + (desVy * 2)) / 7;
                        } else {
                            obj.fpVel[0] = ((obj.fpVel[0] * 4) + desVx) / 5;
                            obj.fpVel[1] = ((obj.fpVel[1] * 4) + desVy) / 5;
                        }
                        curSpeed = VecMath.len2d(obj.fpVel);
                        thrownLastSpeed[i] = curSpeed;
                    }
                    // Crisp proximity flak impact so fast orbital cars reliably smash thin rotor/wing hitboxes!
                    if (targetObj != null && distToTarget <= 209715
                            && (ShipBridge.isHelicopterAlive(targetObj) || ShipBridge.isPlaneAlive(targetObj))) {
                        thrownFlakHoming[i] = false;
                        thrownFlakTimer[i] = 0;
                        boolean prevMod = isModuleDamaging;
                        isModuleDamaging = thrownFromModule[i];
                        try {
                            if (!thrownFromModule[i]) {
                                tagClawUid(targetObj.uid);
                            }
                            applyHitsToEnemy(targetObj, 4, obj.fpPos);
                        } finally {
                            isModuleDamaging = prevMod;
                        }
                        ShipBridge.createEffect(46, 3, obj.fpPos, 81920);
                        SoundBank.sfxPlay(2, false, 85, 0);
                        ShipBridge.requestScreenShake(65536);
                        ShipBridge.triggerHaptic(24);
                    }
                }
                if (thrownFlakTimer[i] <= 0) {
                    thrownFlakHoming[i] = false;
                    thrownFlakTimer[i] = 0;
                    thrownFlakTarget[i] = null;
                    thrownFlakBossAim[i] = false;
                }
            }

            // Talonator / Magnet Lv.3+ Kinetic Impact Crater on heavy throw impact!
            if (thrownCraterArmed[i] && prevSpeed > 1179648 && curSpeed < ((prevSpeed * 45) / 100)) {
                thrownCraterArmed[i] = false;
                int magPips = ShipBridge.getStatPipsBought(ship, 2);
                triggerTrackedCrater(i, obj.fpPos, ship == SHIP_TALONATOR, magPips >= 3);
            }

            // P1-05 + v9 [C-01]: Tag enemies near thrown objects, Hornet AIR SNIPE, AND fast thrown hits on ObjFighterJet!
            if (curSpeed > 524288 && obj.fpPos != null && GameLogic.world != null && GameLogic.world.vecObjectList != null) {
                Vector v = GameLogic.world.vecObjectList;
                int n = v.size();
                for (int j = 0; j < n; j++) {
                    GameObj foe = (GameObj) v.elementAt(j);
                    if (foe == null || foe.deleted || foe == obj || foe == player || foe.fpPos == null) {
                        continue;
                    }
                    boolean isJet = ShipBridge.isPlaneAlive(foe);
                    boolean isHeli = (foe.objType == 8) && ShipBridge.isHelicopterAlive(foe);
                    if (!isJet && !isHeli && foe.objType != 2 && foe.objClass != 14 && foe.objClass != 28) {
                        continue;
                    }
                    int dx = foe.fpPos[0] - obj.fpPos[0];
                    int dy = foe.fpPos[1] - obj.fpPos[1];
                    if (dx > -393216 && dx < 393216 && dy > -393216 && dy < 393216) {
                        if (!thrownFromModule[i]) {
                            tagClawUid(foe.uid);
                        }
                        // Ship 2 (HORNET): anti-air snap hit vs alive ObjHelicopter or ObjFighterJet!
                        if (!thrownFromModule[i] && ship == SHIP_HORNET && curSpeed > 983040 && (isHeli || isJet)
                                && dx > -262144 && dx < 262144 && dy > -262144 && dy < 262144) {
                            foe.instantDestructionHit = true;
                            applyHitsToEnemy(foe, 4, foe.fpPos);
                            if (isJet && !ShipBridge.isPlaneAlive(foe)) {
                                onClawMasteryAction(1);
                            }
                            ShipBridge.requestScreenShake(65536);
                            ShipBridge.triggerHaptic(28);
                            if (GameApp.gameScreen != null) {
                                GameApp.gameScreen.addWorldTextMessageAtWorldPos("AIR SNIPE!", 0xFF32FF9A, foe.fpPos);
                            }
                            break;
                        }
                        // v9 [C-01]: Any fast thrown object (claw or flak) within 3.5m downs collideType=0 ObjFighterJet!
                        if (isJet && dx > -229376 && dx < 229376 && dy > -229376 && dy < 229376) {
                            boolean prevMod = isModuleDamaging;
                            isModuleDamaging = thrownFromModule[i];
                            try {
                                applyHitsToEnemy(foe, 4, obj.fpPos);
                            } finally {
                                isModuleDamaging = prevMod;
                            }
                            if (!thrownFromModule[i] && !ShipBridge.isPlaneAlive(foe)) {
                                onClawMasteryAction(1);
                                if (ship == SHIP_XENOCLAW) {
                                    tryXenoclawSiphonHeal(player, 4);
                                }
                            }
                            ShipBridge.createEffect(46, 3, foe.fpPos, 81920);
                            playSfxDebounced(2, 85);
                            ShipBridge.requestScreenShake(65536);
                            ShipBridge.triggerHaptic(24);
                            break;
                        }
                    }
                }
            }
        }
    }

    private static void triggerTrackedCrater(int slot, int[] pos, boolean isTalonator, boolean magLv3) {
        boolean prev = isModuleDamaging;
        isModuleDamaging = prev || thrownFromModule[slot];
        try {
            triggerHeavyCraterSlam(pos, isTalonator, magLv3);
        } finally {
            isModuleDamaging = prev;
        }
    }

    private static void clearThrownSlot(int i) {
        thrownObjs[i] = null;
        thrownTtl[i] = 0;
        thrownLastSpeed[i] = 0;
        thrownCraterArmed[i] = false;
        thrownFlakHoming[i] = false;
        thrownFlakTimer[i] = 0;
        thrownFlakTarget[i] = null;
        thrownFlakBossAim[i] = false;
        thrownFromModule[i] = false;
    }

    private static boolean isMovingClawThrow(GameObj obj) {
        for (int i = 0; i < MAX_THROWN; i++) {
            if (thrownObjs[i] == obj && thrownTtl[i] > 0 && !thrownFromModule[i]
                    && thrownLastSpeed[i] >= 524288) {
                return true;
            }
        }
        return false;
    }

    private static boolean isObjectFlakArmed(GameObj obj) {
        if (obj == null) {
            return false;
        }
        for (int i = 0; i < MAX_THROWN; i++) {
            if (thrownObjs[i] == obj && thrownTtl[i] > 0 && thrownFlakHoming[i] && thrownFlakTimer[i] > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * v5 Pillar 3 Heavy Crater Slam & Talonator Titan Crater Overdrive:
     * - Base Talonator (Mag < 3): 7.5m radius, 3 AoE hits, "CRATER SLAM!"
     * - Magnet Lv.3+ (any ship):  8.5m radius, 4 AoE hits, Effects 46/14, "CRATER SLAM!"
     * - Talonator + Magnet Lv.3+: 11.0m radius, 5 AoE hits, "TITAN CRATER!"
     */
    private static void triggerHeavyCraterSlam(int[] pos, boolean isTalonator, boolean hasMagLv3) {
        if (pos == null || GameLogic.world == null || GameLogic.world.vecObjectList == null) {
            return;
        }
        int radius;
        int hits;
        int shake;
        int haptic;
        String label;
        int color;
        if (isTalonator && hasMagLv3) {
            radius = TITAN_CRATER_RADIUS;
            hits = 5;
            shake = 147456;
            haptic = 55;
            label = "TITAN CRATER!";
            color = 0xFFFF88FF;
        } else if (hasMagLv3) {
            radius = HEAVY_CRATER_RADIUS;
            hits = 4;
            shake = 98304;
            haptic = 38;
            label = "CRATER SLAM!";
            color = 0xFF38E8FF;
        } else {
            radius = TALON_CRATER_RADIUS;
            hits = 3;
            shake = 131072;
            haptic = 45;
            label = "CRATER SLAM!";
            color = 0xFFBB66FF;
        }

        fpCraterFxTimer = TALON_CRATER_FX_FP;
        craterFxRadius = radius;
        craterFxColor = (color & 0x00FFFFFF) | 0xEE000000;
        craterFxPos[0] = pos[0];
        craterFxPos[1] = pos[1];
        ShipBridge.createEffect(hasMagLv3 ? 14 : 4, 3, pos, 98304);
        if (hasMagLv3) {
            ShipBridge.createEffect(46, 4, pos, 81920);
        }
        SoundBank.sfxPlay(2, false, 95, 0);
        ShipBridge.requestScreenShake(shake);
        ShipBridge.triggerHaptic(haptic);
        if (GameApp.gameScreen != null) {
            GameApp.gameScreen.addWorldTextMessageAtWorldPos(label, color, pos);
        }

        Vector v = GameLogic.world.vecObjectList;
        int n = v.size();
        for (int i = 0; i < n; i++) {
            GameObj foe = (GameObj) v.elementAt(i);
            if (foe == null || foe.deleted || foe == GameLogic.player || foe.fpPos == null) {
                continue;
            }
            if (foe.isAbductionTarget) {
                continue;
            }
            if (foe.objType != 2 && foe.objType != 4 && foe.objType != 8 && foe.objClass != 28) {
                continue;
            }
            int dx = foe.fpPos[0] - pos[0];
            int dy = foe.fpPos[1] - pos[1];
            if (dx < -radius || dx > radius || dy < -radius || dy > radius) {
                continue;
            }
            tmpPos[0] = dx;
            tmpPos[1] = dy;
            if (VecMath.len2d(tmpPos) <= radius) {
                applyHitsToEnemy(foe, hits, pos);
                if (foe.collideType == 3 && foe.objType == 4) {
                    foe.wakeFromRest();
                    foe.fpVel[1] -= 917504; // 14 m/s upward pop
                }
            }
        }
    }

    // =========================================================================
    // TOUCH INPUT OVERRIDE (Bypasses MissileWeapon completely - ZERO vanilla salvo!)
    // =========================================================================

    @Override
    public Vector acquireTargetForMissile() {
        Vector result = new Vector();
        GameObj best = findNearestThreat(GameLogic.player != null ? GameLogic.player.fpPos : tmpPos, 2621440, false);
        result.add(best);
        result.add(fallbackTargetType);
        return result;
    }

    @Override
    public boolean fire(int missileNumber) {
        return false; // Never fire vanilla MissileWeapon salvos
    }

    @Override
    public void press() {
        if (this.weaponState == 0) {
            this.weaponState = 1;
        }
    }

    @Override
    public void hold() {
        if (this.weaponState == 1 || this.weaponState == 2) {
            this.weaponState = 2;
        }
    }

    @Override
    public void reset() {
        this.weaponState = 0;
    }

    @Override
    public void release() {
        if (this.weaponState != 1 && this.weaponState != 2) {
            return;
        }
        this.weaponState = 3;
        if (GameScreen.game == null || GameScreen.game.gameState != 2 || GameScreen.isPaused()) {
            this.weaponState = 0;
            return;
        }
        if (fpModuleCooldown > 0 || moduleCdPending || isAnyModuleRunning()) {
            showRateLimitedToast(TOAST_COOLDOWN, 0xFF38E8FF);
            return;
        }
        if (getTotalAvailableModuleCharges() <= 0) {
            showRateLimitedToast(TOAST_NO_AMMO, 0xFFFF5555);
            return;
        }
        tryActivateCurrentModule();
    }

    @Override
    public void update() {
        // Replicate BasicWeapon.update() directly - NEVER call super.update() (MissileWeapon)!
        if (GameScreen.ctrlWeapon == null || GameScreen.ctrlWeapon.hidden) {
            this.weaponState = 0;
            return;
        }
        int pointer = FrontEnd.dpad_enabled ? 1 : 0;
        int key = FrontEnd.dpad_enabled ? 512 : 256;
        boolean isGameplayState = GameScreen.game != null && GameScreen.game.gameState == 2 && !GameScreen.isPaused();

        boolean pressed = isGameplayState && BaseScreen.keysPressed(key);
        if (pressed) {
            if (isPointerInsideWeaponIcon(pointer) && this.weaponState == 0) {
                press();
            }
        }
        boolean held = isGameplayState && BaseScreen.keysDown(key);
        if (held && (this.weaponState == 1 || this.weaponState == 2)) {
            if (isPointerInsideWeaponIcon(pointer)) {
                hold();
            } else {
                reset();
            }
        }
        boolean released = isGameplayState && BaseScreen.keysReleased(key);
        if (released && (this.weaponState == 1 || this.weaponState == 2)) {
            if (isPointerInsideWeaponIcon(pointer)) {
                release();
            } else {
                reset();
            }
        }
        boolean key1Pressed = BaseScreen.keysPressed(256);
        boolean key2Pressed = BaseScreen.keysPressed(512);
        if (FrontEnd.dpad_enabled && isGameplayState && (key1Pressed || key2Pressed) && !held && !released) {
            int ptr = key1Pressed ? 0 : 1;
            if (isPointerInsideWeaponIcon(ptr) && this.weaponState == 0) {
                press();
                release();
            }
        }
        if (this.weaponState == 3) {
            this.weaponState = 0;
        }
    }

    @Override
    public void draw(fgolGraphics g) {
        // World visuals are painted in drawWorldOverlay(g) after bosses/entities for clean layering
    }

    // =========================================================================
    // TACTICAL MODULE ACTIVATION & UPDATE (HARD CDs + REAL AMMO + BOSS CAPS)
    // =========================================================================

    private static boolean isAnyModuleRunning() {
        if (empActive || pulseActive || vortexActive || beamActive) {
            return true;
        }
        if (lanceToFire > 0 || swarmToFire > 0) {
            return true;
        }
        for (int i = 0; i < LANCE_COUNT; i++) {
            if (boltActive[i]) {
                return true;
            }
        }
        for (int i = 0; i < SWARM_COUNT; i++) {
            if (seekerActive[i]) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSustainedModule(int ship) {
        return ship == SHIP_HORNET || ship == SHIP_TALONATOR || ship == SHIP_XENOCLAW || ship == SHIP_SOLARIS;
    }

    private boolean tryActivateCurrentModule() {
        ObjPlayer player = GameLogic.player;
        if (player == null || player.crashState != 0 || player.losingLastLife) {
            return false;
        }
        int ship = ShipBridge.getCurrentShip();
        if (fpModuleCooldown > 0 || moduleCdPending || isAnyModuleRunning()) {
            return false;
        }
        // v3 Claw Capacitor: consume free earned in-run capacitor charge BEFORE paid Hangar reserve!
        if (clawCapCharges > 0) {
            clawCapCharges--;
        } else if (!ShipBridge.useAmmo()) {
            return false;
        }

        // v9: Sustained modules (Lance, Gravity Well, Micro-Swarm, Singularity Beam) start cooldown AFTER finishing!
        activeCastId++;
        if (isSustainedModule(ship)) {
            moduleCdPending = true;
            pendingCdShip = ship;
            fpModuleCooldown = 0;
            fpModuleCooldownMax = 0;
        } else {
            moduleCdPending = false;
            fpModuleCooldown = getEffectiveModuleCooldownFP(ship);
            fpModuleCooldownMax = fpModuleCooldown;
        }

        switch (ship) {
            case SHIP_SCOUT:
                empActive = true;
                fpEmpTimer = 0;
                empOrigin[0] = player.fpPos[0];
                empOrigin[1] = player.fpPos[1];
                empHitCount = 0;
                empBossHit = false;
                empNpcSent = false;
                notifyBarrierOverloadSafe(empOrigin[0], empOrigin[1], true);
                notifyOpsModuleImpactSafe(empOrigin[0], empOrigin[1], EMP_MAX_RADIUS, SHIP_SCOUT);
                SoundBank.sfxPlay(126, false, 100, 0);
                ShipBridge.createEffect(37, 2, empOrigin, 98304);
                ShipBridge.requestScreenShake(114688);
                ShipBridge.triggerHaptic(45);
                break;

            case SHIP_MUSTAX:
                pulseActive = true;
                fpPulseTimer = 0;
                pulseOrigin[0] = player.fpPos[0];
                pulseOrigin[1] = player.fpPos[1];
                pulseApplied = false;
                SoundBank.sfxPlay(2, false, 100, 0);
                ShipBridge.requestScreenShake(147456);
                ShipBridge.triggerHaptic(60);
                break;

            case SHIP_HORNET:
                lanceToFire = LANCE_COUNT;
                fpLanceTimer = 0; // Fire bolt 1 immediately on next tick (spawnLanceBolt plays SFX 25 cleanly)
                notifyOpsModuleImpactSafe(player.fpPos[0], player.fpPos[1], 262144, SHIP_HORNET);
                ShipBridge.requestScreenShake(131072);
                ShipBridge.triggerHaptic(50);
                break;

            case SHIP_TALONATOR:
                vortexActive = true;
                fpVortexTimer = 0;
                fpVortexDurationMax = getEffectiveVortexDurationFP();
                fpVortexFlakTimer = 29491; // 0.45s initial orbit lift before first flak slingshot (then every 0.75s!)
                vortexPopped = false;
                vortexBossHit = false;
                vortexPulledCount = 0;
                for (int i = 0; i < vortexPulledObjs.length; i++) {
                    vortexPulledObjs[i] = null;
                    vortexOrbitAngles[i] = 0;
                    vortexOrbitRadii[i] = 0;
                }
                vortexAirCount = 0;
                for (int i = 0; i < vortexAirObjs.length; i++) {
                    vortexAirObjs[i] = null;
                    vortexAirCrunchTimer[i] = 0;
                    vortexAirCrunchHits[i] = 0;
                }
                vortexCenter[0] = player.fpPos[0];
                vortexCenter[1] = player.fpPos[1] + 294912; // 4.5m beneath saucer
                notifyBarrierOverloadSafe(vortexCenter[0], vortexCenter[1], true);
                notifyOpsModuleImpactSafe(vortexCenter[0], vortexCenter[1], VORTEX_PULL_RADIUS, SHIP_TALONATOR);
                SoundBank.sfxPlay(126, false, 95, 0);
                ShipBridge.requestScreenShake(163840);
                ShipBridge.triggerHaptic(75);
                break;

            case SHIP_XENOCLAW:
                swarmToFire = SWARM_COUNT;
                fpSwarmTimer = 0; // spawnMicroSeeker plays SFX 21 cleanly on bolt 1
                swarmCastHealAccum = 0;
                notifyOpsModuleImpactSafe(player.fpPos[0], player.fpPos[1], 262144, SHIP_XENOCLAW);
                ShipBridge.requestScreenShake(131072);
                ShipBridge.triggerHaptic(55);
                break;

            case SHIP_SOLARIS:
            default:
                beamActive = true;
                fpBeamTimer = 0;
                fpBeamTickTimer = 0;
                beamTickCount = 0;
                beamKickApplied = false;
                fpBeamMuzzleBurstTimer = 0;
                fpBeamAngle = ANGLE_QUARTER; // default straight down
                beamStart[0] = player.fpPos[0];
                beamStart[1] = player.fpPos[1] + 131072;
                // P0-01 + v9 [C-02]: Immediately snap charge telegraph toward active boss OR alive air target in full 360 deg!
                int[] initAim = null;
                boolean initFull360 = false;
                try {
                    if (RebornBosses.isBossActive()) {
                        initAim = RebornBosses.getActiveBossPos();
                        initFull360 = (initAim != null);
                    }
                } catch (Throwable t) {
                    initAim = null;
                }
                if (initAim == null) {
                    GameObj airFoe = findNearestThreat(player.fpPos, BEAM_MAX_RANGE, true);
                    if (airFoe != null && airFoe.fpPos != null) {
                        if (ShipBridge.isHelicopterAlive(airFoe) || ShipBridge.isPlaneAlive(airFoe)) {
                            initAim = airFoe.fpPos;
                            initFull360 = true;
                        } else if (airFoe.fpPos[1] >= beamStart[1]) {
                            initAim = airFoe.fpPos;
                        }
                    }
                }
                if (initAim != null) {
                    if (initFull360 && initAim[1] < player.fpPos[1]) {
                        beamStart[1] = player.fpPos[1];
                    }
                    tmpDir[0] = initAim[0] - beamStart[0];
                    tmpDir[1] = initAim[1] - beamStart[1];
                    if (VecMath.norm2d(tmpDir, tmpDir) > 0) {
                        int ang = FixedPoint.asinLut(tmpDir[1]);
                        if (tmpDir[0] < 0) {
                            ang = 8388608 - ang;
                        }
                        ang &= ANGLE_MASK;
                        if (initFull360) {
                            fpBeamAngle = ang;
                        } else {
                            int delta = ((ang - ANGLE_QUARTER + 8388608) & ANGLE_MASK) - 8388608;
                            delta = clampInt(delta, -BEAM_CONE_HALF, BEAM_CONE_HALF);
                            fpBeamAngle = (ANGLE_QUARTER + delta) & ANGLE_MASK;
                        }
                    }
                }
                beamEnd[0] = beamStart[0] + ((int) ((((long) FixedPoint.sinLut((fpBeamAngle + ANGLE_QUARTER) & ANGLE_MASK)) * 393216L) >> 16));
                beamEnd[1] = beamStart[1] + ((int) ((((long) FixedPoint.sinLut(fpBeamAngle)) * 393216L) >> 16));
                SoundBank.sfxPlay(126, false, 100, 0);
                ShipBridge.requestScreenShake(180224);
                ShipBridge.triggerHaptic(90);
                break;
        }
        return true;
    }

    private static void updateModuleEffects(ObjPlayer player, int dt) {
        updateStunnedEnemies(dt);
        if (empActive) {
            updateEmp(dt);
        }
        if (pulseActive) {
            updateKineticPulse(dt);
        }
        updatePrecisionLance(player, dt);
        if (vortexActive) {
            updateGravityWell(player, dt);
        }
        updateMicroSwarm(player, dt);
        if (beamActive) {
            updateSingularityBeam(player, dt);
        }
        // v9: Start sustained module cooldown strictly AFTER the effect/projectiles finish!
        if (moduleCdPending && !isAnyModuleRunning()) {
            moduleCdPending = false;
            fpModuleCooldown = getEffectiveModuleCooldownFP(pendingCdShip);
            fpModuleCooldownMax = fpModuleCooldown;
        }
    }

    // --- Ship 0: EMP DISRUPTER (22m, 3.0s stun, vaporizes rockets, 8 HP boss cap + interrupt) ---
    private static void updateEmp(int dt) {
        fpEmpTimer += dt;
        int frac = (int) ((((long) fpEmpTimer) << 16) / (long) EMP_DURATION_FP);
        if (frac > FP_ONE) {
            frac = FP_ONE;
        }
        int curRadius = (int) ((((long) EMP_MAX_RADIUS) * (long) frac) >> 16);

        if (GameLogic.world != null && GameLogic.world.vecObjectList != null) {
            isModuleDamaging = true;
            try {
                Vector v = GameLogic.world.vecObjectList;
                int n = v.size();
                for (int i = 0; i < n; i++) {
                    GameObj obj = (GameObj) v.elementAt(i);
                    if (obj == null || obj.deleted || obj == GameLogic.player || obj.fpPos == null || isPlayerCargo(obj) || obj.isAbductionTarget) {
                        continue;
                    }
                    int dx = obj.fpPos[0] - empOrigin[0];
                    int dy = obj.fpPos[1] - empOrigin[1];
                    if (dx < -curRadius || dx > curRadius || dy < -curRadius || dy > curRadius) {
                        continue;
                    }
                    tmpPos[0] = dx;
                    tmpPos[1] = dy;
                    if (VecMath.len2d(tmpPos) > curRadius) {
                        continue;
                    }

                    // Vaporize enemy rockets & bullets
                    if (obj.objClass == 10 || (obj.objClass == 11 && ((ObjRocket) obj).subType != 7)) {
                        obj.requestDelete();
                        ShipBridge.createEffect(23, 1, obj.fpPos, 49152);
                        continue;
                    }

                    boolean empHeli = (obj.objType == 8) && ShipBridge.isHelicopterAlive(obj);
                    boolean empPlane = ShipBridge.isPlaneAlive(obj);
                    if (!wasEmpHit(obj.uid) && (obj.objClass == 14 || obj.objClass == 28 || empHeli || empPlane || obj.objType == 2)) {
                        recordEmpHit(obj.uid);
                        stunObject(obj, EMP_STUN_DURATION_FP);
                        ShipBridge.applyEmpStunToEnemy(obj);
                        int empHits = (obj.objClass == 14 || obj.objClass == 28) ? 7 : 6; // v5: 6 hits (+1 vs tanks/SAMs)
                        applyHitsToEnemy(obj, empHits, empOrigin);
                    }
                }
            } finally {
                isModuleDamaging = false;
            }
        }

        if (!empBossHit) {
            try {
                if (RebornBosses.isBossActive()) {
                    boolean hit = RebornBosses.applyModuleHitToBoss(
                        empOrigin, curRadius, MODULE_BOSS_CAPS[SHIP_SCOUT], SHIP_SCOUT, activeCastId,
                        MODULE_BOSS_CAPS[SHIP_SCOUT], true, true, false, 0);
                    if (hit) {
                        empBossHit = true;
                        empNpcSent = true;
                    }
                } else if (!empNpcSent && curRadius >= (EMP_MAX_RADIUS >> 1)) {
                    empNpcSent = true;
                    RebornNpcWorld.onModuleExplosion(empOrigin, EMP_MAX_RADIUS, MODULE_BOSS_CAPS[SHIP_SCOUT]);
                }
            } catch (Throwable t) {
                // Safe
            }
        }

        if (fpEmpTimer >= EMP_DURATION_FP) {
            empActive = false;
        }
    }

    private static boolean wasEmpHit(int uid) {
        for (int i = 0; i < empHitCount; i++) {
            if (empHitUids[i] == uid) {
                return true;
            }
        }
        return false;
    }

    private static void recordEmpHit(int uid) {
        if (empHitCount < empHitUids.length) {
            empHitUids[empHitCount++] = uid;
        }
    }

    private static void stunObject(GameObj obj, int fpDur) {
        int empty = -1;
        for (int i = 0; i < stunnedObjs.length; i++) {
            if (stunnedObjs[i] == obj) {
                stunnedTimers[i] = fpDur;
                return;
            }
            if (empty < 0 && (stunnedObjs[i] == null || stunnedTimers[i] <= 0)) {
                empty = i;
            }
        }
        if (empty >= 0) {
            stunnedObjs[empty] = obj;
            stunnedTimers[empty] = fpDur;
        }
    }

    private static void updateStunnedEnemies(int dt) {
        for (int i = 0; i < stunnedObjs.length; i++) {
            GameObj obj = stunnedObjs[i];
            if (obj == null) {
                continue;
            }
            stunnedTimers[i] -= dt;
            if (obj.deleted || isPlayerCargo(obj) || stunnedTimers[i] <= 0) {
                stunnedObjs[i] = null;
                stunnedTimers[i] = 0;
                continue;
            }
            // P0-05: Freeze REAL enemy weapon timers & slow movement cleanly for full 3.0s EMP stun
            obj.fpAIStateTime = 0;
            ShipBridge.applyEmpStunToEnemy(obj);
            if (obj.objType == 8) {
                obj.fpVel[0] = (obj.fpVel[0] * 7) >> 3;
                obj.fpVel[1] = (obj.fpVel[1] * 7) >> 3;
            }
        }
    }

    // --- Ship 1: KINETIC PULSE (18m launcher, NO screen-wipe nuke, 12 HP boss cap + knockback) ---
    private static void updateKineticPulse(int dt) {
        fpPulseTimer += dt;
        if (!pulseApplied) {
            pulseApplied = true;
            if (GameLogic.world != null && GameLogic.world.vecObjectList != null) {
                isModuleDamaging = true;
                try {
                    Vector v = GameLogic.world.vecObjectList;
                    int n = v.size();
                    for (int i = 0; i < n; i++) {
                        GameObj obj = (GameObj) v.elementAt(i);
                        if (obj == null || obj.deleted || obj == GameLogic.player || obj.fpPos == null || isPlayerCargo(obj) || obj.isAbductionTarget) {
                            continue;
                        }
                        int dx = obj.fpPos[0] - pulseOrigin[0];
                        int dy = obj.fpPos[1] - pulseOrigin[1];
                        if (dx < -PULSE_MAX_RADIUS || dx > PULSE_MAX_RADIUS || dy < -PULSE_MAX_RADIUS || dy > PULSE_MAX_RADIUS) {
                            continue;
                        }
                        tmpPos[0] = dx;
                        tmpPos[1] = dy;
                        int dist = VecMath.len2d(tmpPos);
                        if (dist > PULSE_MAX_RADIUS) {
                            continue;
                        }
                        // Don't rewrite a manual throw while it is airborne.
                        if (isMovingClawThrow(obj)) {
                            continue;
                        }
                        // v5: Launch throwable cars/trucks/drums/boulders INTACT (-30 m/s, 0 self-damage!) for aerial claw catches!
                        if (obj.objType == 4 && obj.collideType == 3) {
                            obj.wakeFromRest();
                            obj.fpVel[1] = -1966080; // -30 m/s upward launch!
                            obj.fpVel[0] += (dx >= 0 ? 458752 : -458752);
                            if (obj.objClass == 14) {
                                applyHitsToEnemy(obj, 5, pulseOrigin); // v5: 5 hits to tanks (never blow up cars!)
                            }
                        } else if (obj.objType == 2 || ShipBridge.isHelicopterAlive(obj) || ShipBridge.isPlaneAlive(obj) || obj.objClass == 28) {
                            applyHitsToEnemy(obj, 8, pulseOrigin); // v5/v9: 8 hits to infantry/choppers/FighterJets/SAMs
                        } else if (obj.objClass == 10 || (obj.objClass == 11 && ((ObjRocket) obj).subType != 7)) {
                            obj.requestDelete();
                        }
                    }
                } finally {
                    isModuleDamaging = false;
                }
            }
            ShipBridge.createEffect(3, 3, pulseOrigin, 114688);
            ShipBridge.createEffect(4, 4, pulseOrigin, 114688);
            ShipBridge.requestScreenShake(147456);
            ShipBridge.triggerHaptic(60);
            notifyBarrierOverloadSafe(pulseOrigin[0], pulseOrigin[1], true);
            notifyOpsModuleImpactSafe(pulseOrigin[0], pulseOrigin[1], PULSE_MAX_RADIUS, SHIP_MUSTAX);
            try {
                if (RebornBosses.isBossActive()) {
                    RebornBosses.applyModuleHitToBoss(
                        pulseOrigin, PULSE_MAX_RADIUS, MODULE_BOSS_CAPS[SHIP_MUSTAX], SHIP_MUSTAX, activeCastId,
                        MODULE_BOSS_CAPS[SHIP_MUSTAX], false, false, false, 1703936);
                } else {
                    RebornNpcWorld.onModuleExplosion(pulseOrigin, PULSE_MAX_RADIUS, MODULE_BOSS_CAPS[SHIP_MUSTAX]);
                }
            } catch (Throwable t) {
                // Safe
            }
        }
        if (fpPulseTimer >= PULSE_DURATION_FP) {
            pulseActive = false;
        }
    }

    // --- Ship 2: PRECISION LANCE (4 fast bolts @ 82 m/s, 3 HP/bolt, 12 HP boss cap) ---
    private static void updatePrecisionLance(ObjPlayer player, int dt) {
        if (lanceToFire > 0) {
            fpLanceTimer -= dt;
            if (fpLanceTimer <= 0) {
                fpLanceTimer = LANCE_INTERVAL_FP;
                spawnLanceBolt(player, LANCE_COUNT - lanceToFire);
                lanceToFire--;
            }
        }

        isModuleDamaging = true;
        try {
            for (int i = 0; i < LANCE_COUNT; i++) {
                if (!boltActive[i]) {
                    continue;
                }
                boltLife[i] -= dt;
                if (boltLife[i] <= 0) {
                    boltActive[i] = false;
                    continue;
                }
                boltPrev[i][0] = boltPos[i][0];
                boltPrev[i][1] = boltPos[i][1];
                boltPos[i][0] += (int) ((((long) boltVel[i][0]) * (long) dt) >> 16);
                boltPos[i][1] += (int) ((((long) boltVel[i][1]) * (long) dt) >> 16);
                notifyBarrierOverloadSafe(boltPos[i][0], boltPos[i][1], true);

                // Terrain hit
                if (ShipBridge.raycastTerrain(boltPrev[i], boltPos[i], player.uid, tmpPos)) {
                    notifyBarrierOverloadSafe(tmpPos[0], tmpPos[1], true);
                    notifyOpsModuleImpactSafe(tmpPos[0], tmpPos[1], 262144, SHIP_HORNET);
                    ShipBridge.createEffect(22, 2, tmpPos, 49152);
                    try {
                        RebornNpcWorld.onModuleExplosion(tmpPos, 262144, 50);
                    } catch (Throwable ignored) {
                    }
                    boltActive[i] = false;
                    continue;
                }

                // Boss hit (v5: 14 HP/bolt x 6 bolts = 84 HP cap!)
                boolean hitBoss = false;
                try {
                    if (RebornBosses.isBossActive()) {
                        hitBoss = RebornBosses.applyModuleHitToBoss(
                            boltPos[i], 196608, 14, SHIP_HORNET, boltCastId[i], MODULE_BOSS_CAPS[SHIP_HORNET],
                            false, false, false, 0);
                    }
                } catch (Throwable t) {
                    hitBoss = false;
                }
                if (hitBoss) {
                    notifyOpsModuleImpactSafe(boltPos[i][0], boltPos[i][1], 262144, SHIP_HORNET);
                    ShipBridge.createEffect(22, 3, boltPos[i], 65536);
                    boltActive[i] = false;
                    continue;
                }

                // Enemy hit (v9 [C-02]: swept segment test prevents 96 m/s tunneling at 30fps; filters alive air/FighterJets!)
                GameObj hitObj = findEnemyHitBySegment(boltPrev[i], boltPos[i], 180224);
                if (hitObj != null) {
                    applyHitsToEnemy(hitObj, 8, boltPos[i]);
                    notifyOpsModuleImpactSafe(boltPos[i][0], boltPos[i][1], 262144, SHIP_HORNET);
                    ShipBridge.createEffect(22, 2, boltPos[i], 49152);
                    boltActive[i] = false;
                }
            }
        } finally {
            isModuleDamaging = false;
        }
    }

    private static void spawnLanceBolt(ObjPlayer player, int idx) {
        if (idx < 0 || idx >= LANCE_COUNT) {
            return;
        }
        int sx = player.fpPos[0];
        int sy = player.fpPos[1] + 65536;
        int aimX = 0;
        int aimY = 0;
        boolean hasTarget = false;
        try {
            if (RebornBosses.isBossActive()) {
                int[] bp = RebornBosses.getActiveBossPos();
                if (bp != null) {
                    aimX = bp[0];
                    aimY = bp[1];
                    hasTarget = true;
                }
            }
        } catch (Throwable t) {
            hasTarget = false;
        }
        if (!hasTarget) {
            GameObj foe = findNearestThreat(player.fpPos, LANCE_LOCK_RANGE, true);
            if (foe != null && foe.fpPos != null) {
                aimX = foe.fpPos[0];
                aimY = foe.fpPos[1];
                // v9 [C-02]: Predictive velocity lead (<= 0.45s) for fast moving choppers & Fighter Jets!
                if (foe.fpVel != null) {
                    tmpPos[0] = aimX - sx;
                    tmpPos[1] = aimY - sy;
                    int dist = VecMath.len2d(tmpPos);
                    long leadFp = (((long) dist) << 16) / (long) LANCE_SPEED;
                    if (leadFp > 29491L) {
                        leadFp = 29491L; // <= 0.45s lead cap
                    }
                    aimX += (int) ((((long) foe.fpVel[0]) * leadFp) >> 16);
                    aimY += (int) ((((long) foe.fpVel[1]) * leadFp) >> 16);
                }
                hasTarget = true;
            }
        }
        if (hasTarget) {
            tmpDir[0] = aimX - sx;
            tmpDir[1] = aimY - sy;
            if (VecMath.norm2d(tmpDir, tmpDir) <= 0) {
                tmpDir[0] = player.facingRight ? FP_ONE : -FP_ONE;
                tmpDir[1] = 0;
            }
        } else {
            tmpDir[0] = player.facingRight ? 58982 : -58982;
            tmpDir[1] = 26214;
            VecMath.norm2d(tmpDir, tmpDir);
        }

        boltActive[idx] = true;
        boltPos[idx][0] = sx;
        boltPos[idx][1] = sy;
        boltPrev[idx][0] = sx;
        boltPrev[idx][1] = sy;
        boltVel[idx][0] = (int) ((((long) tmpDir[0]) * (long) LANCE_SPEED) >> 16);
        boltVel[idx][1] = (int) ((((long) tmpDir[1]) * (long) LANCE_SPEED) >> 16);
        boltLife[idx] = LANCE_LIFE_FP;
        boltCastId[idx] = activeCastId;
        SoundBank.sfxPlay(25, false, 85, 0);
    }

    // --- Ship 3: GRAVITY WELL v8 (4.2..5.6s orbital anti-air flak + non-1-shot AA lockdown + rocket hijack -> implosion slam!) ---
    private static void updateGravityWell(ObjPlayer player, int dt) {
        fpVortexTimer += dt;
        // Gently follows beneath saucer
        vortexCenter[0] = player.fpPos[0];
        vortexCenter[1] = player.fpPos[1] + 294912;

        if (!vortexPopped && fpVortexTimer < fpVortexDurationMax) {
            // 1) Compact & prune invalid orbiting objects
            int maxOrbitKeep = VORTEX_PULL_RADIUS + 524288; // 36.0m soft tether keep
            int write = 0;
            for (int i = 0; i < vortexPulledCount; i++) {
                GameObj obj = vortexPulledObjs[i];
                if (obj == null || obj.deleted || obj == player || obj == player.grabbedObj
                        || obj.fpPos == null || obj.fpVel == null || obj.isAbductionTarget
                        || isObjectFlakArmed(obj) || !isWithinRange(vortexCenter, obj.fpPos, maxOrbitKeep)) {
                    continue;
                }
                vortexPulledObjs[write] = obj;
                vortexOrbitAngles[write] = vortexOrbitAngles[i];
                vortexOrbitRadii[write] = vortexOrbitRadii[i];
                write++;
            }
            for (int i = write; i < vortexPulledObjs.length; i++) {
                vortexPulledObjs[i] = null;
            }
            vortexPulledCount = write;

            // 2) Single zero-alloc world pass: capture orbiters (<=8), lock air targets (<=6), hijack enemy rockets (<=24m)!
            if (GameLogic.world != null && GameLogic.world.vecObjectList != null) {
                Vector v = GameLogic.world.vecObjectList;
                int n = v.size();
                int hijackUid = (player.uid != 0) ? player.uid : -101;
                for (int i = 0; i < n; i++) {
                    GameObj obj = (GameObj) v.elementAt(i);
                    if (obj == null || obj.deleted || obj == player || isPlayerCargo(obj) || obj.fpPos == null) {
                        continue;
                    }

                    // 2a) Enemy Rocket Hijack within 24.0m (NEVER player subType 7, NEVER re-hijack own!)
                    if ((obj.objType == 6 || obj.objClass == 11) && obj instanceof ObjRocket) {
                        ObjRocket r = (ObjRocket) obj;
                        if (r.subType != 7 && r.ignoreObjID != hijackUid
                                && isWithinRange(vortexCenter, r.fpPos, VORTEX_ROCKET_RADIUS)) {
                            hijackEnemyRocket(r, player, hijackUid);
                        }
                        continue;
                    }

                    // 2b) Direct Anti-Air Lockdown (ObjHelicopter / ObjFighterJet inside 36.0m — STRICTLY NON-1-SHOT, <= 2 hits/cast!)
                    // Pre-AI jam here prevents firing mid-frame; full pull/wobble/collision refresh runs post-AI in postWorldProcess()!
                    boolean isHeli = ShipBridge.isHelicopterAlive(obj);
                    boolean isPlane = !isHeli && ShipBridge.isPlaneAlive(obj);
                    if (isHeli || isPlane) {
                        if (isWithinRange(vortexCenter, obj.fpPos, VORTEX_AIR_LOCK_RADIUS)) {
                            int airSlot = findOrRegisterVortexAir(obj);
                            if (airSlot >= 0) {
                                ShipBridge.jamAirTargetWeapons(obj);
                                vortexAirCrunchTimer[airSlot] -= dt;
                                if (vortexAirCrunchTimer[airSlot] <= 0 && vortexAirCrunchHits[airSlot] < VORTEX_AIR_CRUNCH_MAX_HITS) {
                                    vortexAirCrunchTimer[airSlot] = VORTEX_AIR_CRUNCH_INTERVAL_FP;
                                    vortexAirCrunchHits[airSlot]++;
                                    isModuleDamaging = true;
                                    try {
                                        applyHitsToEnemy(obj, 1, vortexCenter);
                                    } finally {
                                        isModuleDamaging = false;
                                    }
                                    ShipBridge.createEffect(46, 2, obj.fpPos, 65536);
                                    playSfxDebounced(60, 70);
                                }
                            }
                        }
                        continue;
                    }

                    // 2c) Capture up to 8 loose ground throwables / ground enemies into swirling orbital ring!
                    if (vortexPulledCount < VORTEX_MAX_PULLED
                            && obj != player.grabbedObj && !obj.isAbductionTarget
                            && obj.collideType == 3 && (obj.objType == 4 || obj.objType == 2)
                            && obj.fpVel != null && !ShipBridge.isBossProxySafe(obj)
                            && !isInVortexPulled(obj) && !isObjectFlakArmed(obj)
                            && !isMovingClawThrow(obj)
                            && isWithinRange(vortexCenter, obj.fpPos, VORTEX_PULL_RADIUS)) {
                        int idx = vortexPulledCount++;
                        vortexPulledObjs[idx] = obj;
                        vortexOrbitAngles[idx] = computeInitialOrbitAngle(obj.fpPos, vortexCenter, idx);
                        vortexOrbitRadii[idx] = 294912 + ((idx & 3) * 87381); // 4.5m .. 8.5m orbital ring
                    }
                }
            }

            // 3) Drive swirling high-altitude orbital motion (4.5m..8.5m radius, ~26-30 m/s tangential swirl!)
            int angStep = (int) ((12288000L * (long) dt) >> 16);
            int orbitCenterY = vortexCenter[1] - 98304; // Lift orbit 1.5m higher for dramatic aerial ring
            for (int i = 0; i < vortexPulledCount; i++) {
                GameObj obj = vortexPulledObjs[i];
                if (obj == null || obj.deleted || obj.fpPos == null || obj.fpVel == null) {
                    continue;
                }
                vortexOrbitAngles[i] = (vortexOrbitAngles[i] + angStep) & ANGLE_MASK;
                int ang = vortexOrbitAngles[i];
                int rad = vortexOrbitRadii[i];
                int cosA = sinLutSafe(ang + ANGLE_QUARTER);
                int sinA = sinLutSafe(ang);
                int goalX = vortexCenter[0] + ((int) ((((long) rad) * (long) cosA) >> 16));
                int goalY = orbitCenterY + ((int) ((((long) rad) * (long) sinA) >> 16));
                int tanVx = (int) ((((long) (-sinA)) * 1835008L) >> 16); // ~28 m/s tangential swirl
                int tanVy = (int) ((((long) cosA) * 1835008L) >> 16);
                int pullVx = clampInt((goalX - obj.fpPos[0]) * 4, -1966080, 1966080);
                int pullVy = clampInt(((goalY - obj.fpPos[1]) * 4) - 262144, -1966080, 1966080);
                int desVx = clampInt(pullVx + ((tanVx * 3) >> 2), -2293760, 2293760);
                int desVy = clampInt(pullVy + ((tanVy * 3) >> 2), -2293760, 2293760);
                obj.wakeFromRest();
                obj.fpVel[0] = ((obj.fpVel[0] * 3) + desVx) >> 2;
                obj.fpVel[1] = ((obj.fpVel[1] * 3) + desVy) >> 2;
            }

            // 4) Orbital Anti-Air Flak Slingshot (every 0.45s fire orbiting car/prop at Air -> Boss -> Armor @ 62 m/s!)
            fpVortexFlakTimer -= dt;
            if (fpVortexFlakTimer <= 0 && vortexPulledCount > 0) {
                GameObj flakTarget = findNearestAirTarget(vortexCenter, VORTEX_FLAK_SCAN_RADIUS);
                int[] bossAim = null;
                if (flakTarget == null) {
                    try {
                        if (RebornBosses.isBossActive()) {
                            int[] bp = RebornBosses.getActiveBossPos();
                            if (bp != null && isWithinRange(vortexCenter, bp, VORTEX_FLAK_SCAN_RADIUS)) {
                                bossAim = bp;
                            }
                        }
                    } catch (Throwable ignored) {
                        bossAim = null;
                    }
                }
                if (flakTarget == null && bossAim == null) {
                    flakTarget = findNearestArmorTarget(vortexCenter, VORTEX_FLAK_SCAN_RADIUS);
                }
                if (flakTarget != null || bossAim != null) {
                    int pick = pickOrbiterForFlak();
                    if (pick >= 0) {
                        GameObj proj = removeVortexOrbiter(pick);
                        launchOrbitalFlakProjectile(proj, flakTarget, bossAim, VORTEX_FLAK_SPEED, true);
                        fpVortexFlakTimer = VORTEX_FLAK_INTERVAL_FP;
                    }
                } else {
                    fpVortexFlakTimer = 9830; // Re-check in 0.15s if an air/armor threat approaches
                }
            }

            // 5) Boss Gravity Well hit (112 HP cap + shield shatter + cloak/telegraph rip + gravity slow!)
            if (!vortexBossHit) {
                try {
                    if (RebornBosses.isBossActive()) {
                        if (RebornBosses.applyModuleHitToBoss(
                                vortexCenter, VORTEX_PULL_RADIUS, MODULE_BOSS_CAPS[SHIP_TALONATOR], SHIP_TALONATOR,
                                activeCastId, MODULE_BOSS_CAPS[SHIP_TALONATOR], true, true, true, 0)) {
                            vortexBossHit = true;
                        }
                    }
                } catch (Throwable t) {
                    // Safe
                }
            }
        } else if (!vortexPopped) {
            // FINAL IMPLOSION SLAM: launch remaining orbiters at Air/Boss (60 m/s) OR slam violently downward (52 m/s)!
            vortexPopped = true;
            notifyBarrierOverloadSafe(vortexCenter[0], vortexCenter[1], true);
            notifyOpsModuleImpactSafe(vortexCenter[0], vortexCenter[1], VORTEX_POP_RADIUS, SHIP_TALONATOR);

            GameObj airFinishTarget = findNearestAirTarget(vortexCenter, VORTEX_FLAK_SCAN_RADIUS);
            int[] bossFinishAim = null;
            try {
                if (RebornBosses.isBossActive()) {
                    if (!vortexBossHit && RebornBosses.applyModuleHitToBoss(
                            vortexCenter, VORTEX_POP_RADIUS, MODULE_BOSS_CAPS[SHIP_TALONATOR], SHIP_TALONATOR,
                            activeCastId, MODULE_BOSS_CAPS[SHIP_TALONATOR], true, true, true, 0)) {
                        vortexBossHit = true;
                    }
                    int[] bp = RebornBosses.getActiveBossPos();
                    if (bp != null && isWithinRange(vortexCenter, bp, VORTEX_FLAK_SCAN_RADIUS)) {
                        bossFinishAim = bp;
                    }
                } else {
                    RebornNpcWorld.onModuleExplosion(vortexCenter, VORTEX_POP_RADIUS, 60);
                }
            } catch (Throwable ignored) {
            }

            for (int i = 0; i < vortexPulledCount; i++) {
                GameObj obj = vortexPulledObjs[i];
                vortexPulledObjs[i] = null;
                if (obj == null || obj.deleted || isPlayerCargo(obj) || obj.fpPos == null || obj.fpVel == null) {
                    continue;
                }
                if (airFinishTarget != null || bossFinishAim != null) {
                    launchOrbitalFlakProjectile(obj, airFinishTarget, bossFinishAim, 3932160, true); // 60 m/s finish volley
                } else {
                    // Slam violently downward/outward onto ground targets/buildings @ 52 m/s!
                    int sx = obj.fpPos[0] - vortexCenter[0];
                    if (sx > -65536 && sx < 65536) {
                        sx = ((i & 1) == 0) ? 196608 : -196608;
                    }
                    tmpDir[0] = sx;
                    tmpDir[1] = 524288; // Strong downward slam vector
                    if (VecMath.norm2d(tmpDir, tmpDir) > 0) {
                        obj.wakeFromRest();
                        int slamSpeed = 3407872; // 52.0 m/s
                        obj.fpVel[0] = (int) ((((long) tmpDir[0]) * (long) slamSpeed) >> 16);
                        obj.fpVel[1] = (int) ((((long) tmpDir[1]) * (long) slamSpeed) >> 16);
                        registerThrownObject(obj, slamSpeed, obj.fpMass >= 98304, false, 0, null, false, true);
                        recordFlakStreak(obj.fpPos[0], obj.fpPos[1],
                            obj.fpPos[0] + (obj.fpVel[0] >> 2), obj.fpPos[1] + (obj.fpVel[1] >> 2));
                    }
                }
            }
            vortexPulledCount = 0;

            SoundBank.sfxPlay(3, false, 95, 0);
            ShipBridge.createEffect(3, 2, vortexCenter, 114688);
            ShipBridge.createEffect(46, 3, vortexCenter, 98304);
            ShipBridge.requestScreenShake(163840);
            ShipBridge.triggerHaptic(75);

            // Ground implosion shockwave (22.0m): damages ground foes/tanks/SAMs ONLY — NEVER violates <= 3 air crunch cap!
            if (GameLogic.world != null && GameLogic.world.vecObjectList != null) {
                isModuleDamaging = true;
                try {
                    Vector v = GameLogic.world.vecObjectList;
                    int n = v.size();
                    for (int i = 0; i < n; i++) {
                        GameObj obj = (GameObj) v.elementAt(i);
                        if (obj == null || obj.deleted || obj == player || isPlayerCargo(obj) || obj.fpPos == null || obj.isAbductionTarget) {
                            continue;
                        }
                        if (obj.objType == 8 || obj.objType == 9) {
                            continue; // Hard non-1-shot guarantee for helicopters & planes!
                        }
                        if (obj.objType != 2 && obj.objClass != 14 && obj.objClass != 28) {
                            continue;
                        }
                        if (isWithinRange(vortexCenter, obj.fpPos, VORTEX_POP_RADIUS)) {
                            applyHitsToEnemy(obj, 6, vortexCenter);
                        }
                    }
                } finally {
                    isModuleDamaging = false;
                }
            }
        }

        if (fpVortexTimer >= fpVortexDurationMax + VORTEX_POP_DURATION_FP) {
            vortexActive = false;
            vortexPulledCount = 0;
            for (int i = 0; i < vortexPulledObjs.length; i++) {
                vortexPulledObjs[i] = null;
            }
            vortexAirCount = 0;
            for (int i = 0; i < vortexAirObjs.length; i++) {
                vortexAirObjs[i] = null;
                vortexAirCrunchTimer[i] = 0;
                vortexAirCrunchHits[i] = 0;
            }
        }
    }

    private static void hijackEnemyRocket(ObjRocket r, ObjPlayer player, int hijackUid) {
        r.isHeatSeeking = false;
        r.ignoreObjID = hijackUid;
        r.collideTypeFlags = -1; // Restore full collision flags so hijacked missiles can hit choppers/jets/bosses!
        if (r.fpPropelTime < 131072) {
            r.fpPropelTime = 131072; // At least 2.0s return fuel
        }
        int spd = r.fpVel != null ? VecMath.len2d(r.fpVel) : 0;
        if (spd < 3932160) {
            spd = 3932160; // >= 60.0 m/s fast fling
        }

        GameObj enemyTgt = findNearestHijackTarget(r.fpPos, VORTEX_FLAK_SCAN_RADIUS, player);
        int[] bossPos = null;
        if (enemyTgt == null) {
            try {
                if (RebornBosses.isBossActive()) {
                    int[] bp = RebornBosses.getActiveBossPos();
                    if (bp != null && isWithinRange(r.fpPos, bp, VORTEX_FLAK_SCAN_RADIUS)) {
                        bossPos = bp;
                    }
                }
            } catch (Throwable ignored) {
                bossPos = null;
            }
        }
        r.targetObj = enemyTgt;

        if (enemyTgt != null && enemyTgt.fpPos != null) {
            tmpDir[0] = enemyTgt.fpPos[0] - r.fpPos[0];
            tmpDir[1] = enemyTgt.fpPos[1] - r.fpPos[1];
        } else if (bossPos != null) {
            tmpDir[0] = bossPos[0] - r.fpPos[0];
            tmpDir[1] = bossPos[1] - r.fpPos[1];
        } else {
            // Fling cleanly outward away from Talonator!
            tmpDir[0] = r.fpPos[0] - player.fpPos[0];
            tmpDir[1] = r.fpPos[1] - player.fpPos[1];
            if (tmpDir[0] == 0 && tmpDir[1] == 0) {
                tmpDir[0] = player.facingRight ? FP_ONE : -FP_ONE;
                tmpDir[1] = -FP_ONE;
            }
        }

        if (r.fpVel != null && VecMath.norm2d(tmpDir, tmpDir) > 0) {
            r.fpVel[0] = (int) ((((long) tmpDir[0]) * (long) spd) >> 16);
            r.fpVel[1] = (int) ((((long) tmpDir[1]) * (long) spd) >> 16);
            r.setRotToPointInVelDirection();
        }
        ShipBridge.createEffect(46, 2, r.fpPos, 65536);
        playSfxDebounced(60, 85);
        ShipBridge.triggerHaptic(16);
    }

    private static int computeInitialOrbitAngle(int[] objPos, int[] center, int slotIdx) {
        if (objPos != null && center != null && FixedPoint.asinlut != null) {
            tmpDir[0] = objPos[0] - center[0];
            tmpDir[1] = objPos[1] - center[1];
            if (VecMath.norm2d(tmpDir, tmpDir) > 0) {
                int ang = FixedPoint.asinLut(tmpDir[1]);
                if (tmpDir[0] < 0) {
                    ang = 8388608 - ang;
                }
                return ang & ANGLE_MASK;
            }
        }
        return (slotIdx * (ANGLE_FULL / VORTEX_MAX_PULLED)) & ANGLE_MASK;
    }

    private static boolean isInVortexPulled(GameObj obj) {
        for (int i = 0; i < vortexPulledCount; i++) {
            if (vortexPulledObjs[i] == obj) {
                return true;
            }
        }
        return false;
    }

    private static int findOrRegisterVortexAir(GameObj obj) {
        for (int i = 0; i < vortexAirCount; i++) {
            if (vortexAirObjs[i] == obj) {
                return i;
            }
        }
        if (vortexAirCount >= VORTEX_MAX_AIR_LOCKED) {
            return -1;
        }
        int slot = vortexAirCount++;
        vortexAirObjs[slot] = obj;
        vortexAirCrunchTimer[slot] = 49152; // 0.75s first structural crunch, then 1.15s interval (hard cap 2 hits/cast!)
        vortexAirCrunchHits[slot] = 0;
        return slot;
    }

    private static int pickOrbiterForFlak() {
        if (vortexPulledCount <= 0) {
            return -1;
        }
        // Prefer heavy/car throwables (objType == 4) first for satisfying anti-air flak launches!
        for (int i = 0; i < vortexPulledCount; i++) {
            GameObj o = vortexPulledObjs[i];
            if (o != null && !o.deleted && o.objType == 4) {
                return i;
            }
        }
        return 0;
    }

    private static GameObj removeVortexOrbiter(int idx) {
        if (idx < 0 || idx >= vortexPulledCount) {
            return null;
        }
        GameObj picked = vortexPulledObjs[idx];
        int last = vortexPulledCount - 1;
        for (int i = idx; i < last; i++) {
            vortexPulledObjs[i] = vortexPulledObjs[i + 1];
            vortexOrbitAngles[i] = vortexOrbitAngles[i + 1];
            vortexOrbitRadii[i] = vortexOrbitRadii[i + 1];
        }
        vortexPulledObjs[last] = null;
        vortexPulledCount = last;
        return picked;
    }

    private static void launchOrbitalFlakProjectile(GameObj proj, GameObj targetObj, int[] bossPos,
            int launchSpeed, boolean fromModule) {
        if (proj == null || proj.deleted || proj.fpPos == null || proj.fpVel == null) {
            return;
        }
        int aimX;
        int aimY;
        if (targetObj != null && targetObj.fpPos != null) {
            aimX = targetObj.fpPos[0];
            aimY = targetObj.fpPos[1];
            if (targetObj.fpVel != null && launchSpeed > 0) {
                tmpPos[0] = aimX - proj.fpPos[0];
                tmpPos[1] = aimY - proj.fpPos[1];
                int dist = VecMath.len2d(tmpPos);
                long leadFp = (((long) dist) << 16) / (long) launchSpeed;
                if (leadFp > 36045L) {
                    leadFp = 36045L; // <= 0.55s lead prediction
                }
                aimX += (int) ((((long) targetObj.fpVel[0]) * leadFp) >> 16);
                aimY += (int) ((((long) targetObj.fpVel[1]) * leadFp) >> 16);
            }
        } else if (bossPos != null) {
            aimX = bossPos[0];
            aimY = bossPos[1];
        } else {
            return;
        }

        tmpDir[0] = aimX - proj.fpPos[0];
        tmpDir[1] = aimY - proj.fpPos[1];
        if (VecMath.norm2d(tmpDir, tmpDir) <= 0) {
            return;
        }
        proj.wakeFromRest();
        proj.fpVel[0] = (int) ((((long) tmpDir[0]) * (long) launchSpeed) >> 16);
        proj.fpVel[1] = (int) ((((long) tmpDir[1]) * (long) launchSpeed) >> 16);
        registerThrownObject(proj, launchSpeed, proj.fpMass >= 98304, true, VORTEX_FLAK_HOMING_FP,
            targetObj, (targetObj == null && bossPos != null), fromModule);
        recordFlakStreak(proj.fpPos[0], proj.fpPos[1], aimX, aimY);
        notifyBarrierOverloadSafe(proj.fpPos[0], proj.fpPos[1], fromModule);
        SoundBank.sfxPlay(25, false, 85, 0);
        ShipBridge.createEffect(46, 2, proj.fpPos, 81920);
        ShipBridge.triggerHaptic(18);
    }

    private static void recordFlakStreak(int x0, int y0, int x1, int y1) {
        int slot = flakStreakCursor;
        flakStreakCursor = (flakStreakCursor + 1) % VORTEX_MAX_STREAKS;
        flakStreakStart[slot][0] = x0;
        flakStreakStart[slot][1] = y0;
        flakStreakEnd[slot][0] = x1;
        flakStreakEnd[slot][1] = y1;
        flakStreakTimer[slot] = VORTEX_STREAK_DUR_FP;
    }

    private static boolean isWithinRange(int[] a, int[] b, int maxRange) {
        if (a == null || b == null || maxRange <= 0) {
            return false;
        }
        int dx = b[0] - a[0];
        int dy = b[1] - a[1];
        if (dx < -maxRange || dx > maxRange || dy < -maxRange || dy > maxRange) {
            return false;
        }
        tmpPos[0] = dx;
        tmpPos[1] = dy;
        return VecMath.len2d(tmpPos) <= maxRange;
    }

    private static boolean isTargetInForwardCone(int[] origin, int[] vel, int[] targetPos, int maxRange) {
        if (origin == null || vel == null || targetPos == null || maxRange <= 0) {
            return false;
        }
        tmpPos[0] = vel[0];
        tmpPos[1] = vel[1];
        if (VecMath.norm2d(tmpPos, tmpPos) <= 0) {
            return false;
        }
        int ux = tmpPos[0];
        int uy = tmpPos[1];
        int dx = targetPos[0] - origin[0];
        int dy = targetPos[1] - origin[1];
        if (dx < -maxRange || dx > maxRange || dy < -maxRange || dy > maxRange) {
            return false;
        }
        tmpPos2[0] = dx;
        tmpPos2[1] = dy;
        int dist = VecMath.norm2d(tmpPos2, tmpPos2);
        if (dist <= 0 || dist > maxRange) {
            return false;
        }
        long dot = (((long) ux * (long) tmpPos2[0]) + ((long) uy * (long) tmpPos2[1])) >> 16;
        return dot >= 29491L; // ~63 deg forward cone (cos >= 0.45)
    }

    private static GameObj findForwardConeAirTarget(int[] origin, int[] vel, int maxRange) {
        if (GameLogic.world == null || GameLogic.world.vecObjectList == null || origin == null || vel == null) {
            return null;
        }
        Vector v = GameLogic.world.vecObjectList;
        int n = v.size();
        GameObj best = null;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) v.elementAt(i);
            if (obj == null || obj.deleted || obj.fpPos == null) {
                continue;
            }
            if (!ShipBridge.isHelicopterAlive(obj) && !ShipBridge.isPlaneAlive(obj)) {
                continue;
            }
            if (!isTargetInForwardCone(origin, vel, obj.fpPos, maxRange)) {
                continue;
            }
            tmpPos[0] = obj.fpPos[0] - origin[0];
            tmpPos[1] = obj.fpPos[1] - origin[1];
            int dist = VecMath.len2d(tmpPos);
            if (dist < bestDist) {
                bestDist = dist;
                best = obj;
            }
        }
        return best;
    }

    private static GameObj findNearestAirTarget(int[] origin, int maxRange) {
        if (GameLogic.world == null || GameLogic.world.vecObjectList == null || origin == null) {
            return null;
        }
        Vector v = GameLogic.world.vecObjectList;
        int n = v.size();
        GameObj best = null;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) v.elementAt(i);
            if (obj == null || obj.deleted || obj.fpPos == null) {
                continue;
            }
            if (!ShipBridge.isHelicopterAlive(obj) && !ShipBridge.isPlaneAlive(obj)) {
                continue;
            }
            int dx = obj.fpPos[0] - origin[0];
            int dy = obj.fpPos[1] - origin[1];
            if (dx < -maxRange || dx > maxRange || dy < -maxRange || dy > maxRange) {
                continue;
            }
            tmpPos[0] = dx;
            tmpPos[1] = dy;
            int dist = VecMath.len2d(tmpPos);
            if (dist <= maxRange && dist < bestDist) {
                bestDist = dist;
                best = obj;
            }
        }
        return best;
    }

    private static GameObj findNearestArmorTarget(int[] origin, int maxRange) {
        if (GameLogic.world == null || GameLogic.world.vecObjectList == null || origin == null) {
            return null;
        }
        Vector v = GameLogic.world.vecObjectList;
        int n = v.size();
        GameObj best = null;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) v.elementAt(i);
            if (obj == null || obj.deleted || obj.fpPos == null || obj.objClass != 14 || isInVortexPulled(obj)) {
                continue;
            }
            int dx = obj.fpPos[0] - origin[0];
            int dy = obj.fpPos[1] - origin[1];
            if (dx < -maxRange || dx > maxRange || dy < -maxRange || dy > maxRange) {
                continue;
            }
            tmpPos[0] = dx;
            tmpPos[1] = dy;
            int dist = VecMath.len2d(tmpPos);
            if (dist <= maxRange && dist < bestDist) {
                bestDist = dist;
                best = obj;
            }
        }
        return best;
    }

    private static GameObj findNearestHijackTarget(int[] origin, int maxRange, ObjPlayer player) {
        GameObj air = findNearestAirTarget(origin, maxRange);
        if (air != null) {
            return air;
        }
        if (GameLogic.world == null || GameLogic.world.vecObjectList == null || origin == null) {
            return null;
        }
        Vector v = GameLogic.world.vecObjectList;
        int n = v.size();
        GameObj best = null;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) v.elementAt(i);
            if (obj == null || obj.deleted || obj == player || isPlayerCargo(obj) || obj.fpPos == null || obj.isAbductionTarget) {
                continue;
            }
            if (obj.objClass != 14 && obj.objClass != 28 && obj.objType != 2) {
                continue;
            }
            int dx = obj.fpPos[0] - origin[0];
            int dy = obj.fpPos[1] - origin[1];
            if (dx < -maxRange || dx > maxRange || dy < -maxRange || dy > maxRange) {
                continue;
            }
            tmpPos[0] = dx;
            tmpPos[1] = dy;
            int dist = VecMath.len2d(tmpPos);
            if (dist <= maxRange && dist < bestDist) {
                bestDist = dist;
                best = obj;
            }
        }
        return best;
    }

    /**
     * v8 Barrier Overload Hook: Safely notifies CampaignManager when a Tactical Module (isModuleHit=true)
     * or fast claw-thrown projectile >= 18 m/s (isModuleHit=false) impacts near a locked Meridian Barrier.
     */
    private static void notifyBarrierOverloadSafe(int worldX, int worldY, boolean isModuleHit) {
        try {
            CampaignManager.tryOverloadBarrierAt(worldX, worldY, isModuleHit);
        } catch (Throwable ignored) {
            // Safe in headless tests or before CampaignManager init
        }
    }

    /** v9 §7.3: Safe zero-alloc RebornOps hooks for Delivery/Precision-Throw Ops & Ability-Gated Secrets! */
    private static void notifyOpsClawGrabSafe(GameObj obj) {
        try {
            CampaignManager.onCargoGrab(obj);
        } catch (Throwable ignored) {
        }
        try {
            RebornOps.onClawGrab(obj);
        } catch (Throwable ignored) {
        }
    }

    private static void notifyOpsClawReleaseSafe(GameObj obj, int speedFp) {
        try {
            CampaignManager.onCargoRelease(obj, speedFp);
        } catch (Throwable ignored) {
        }
        try {
            RebornOps.onClawRelease(obj, speedFp);
        } catch (Throwable ignored) {
        }
    }

    private static void notifyOpsModuleImpactSafe(int fpWorldX, int fpWorldY, int fpRadius, int shipIdx) {
        try {
            RebornOps.onModuleImpact(fpWorldX, fpWorldY, fpRadius, shipIdx);
        } catch (Throwable ignored) {
        }
    }

    // --- Ship 4: MICRO-SWARM (5 agile anti-air seekers, 3 HP/seeker, 15 HP boss cap) ---
    private static void updateMicroSwarm(ObjPlayer player, int dt) {
        if (swarmToFire > 0) {
            fpSwarmTimer -= dt;
            if (fpSwarmTimer <= 0) {
                fpSwarmTimer = SWARM_INTERVAL_FP;
                spawnMicroSeeker(player, SWARM_COUNT - swarmToFire);
                swarmToFire--;
            }
        }

        isModuleDamaging = true;
        try {
            int[] bossPos = null;
            try {
                if (RebornBosses.isBossActive()) {
                    bossPos = RebornBosses.getActiveBossPos();
                }
            } catch (Throwable t) {
                bossPos = null;
            }

            for (int i = 0; i < SWARM_COUNT; i++) {
                if (!seekerActive[i]) {
                    continue;
                }
                seekerLife[i] -= dt;
                if (seekerLife[i] <= 0) {
                    seekerActive[i] = false;
                    seekerTarget[i] = null;
                    continue;
                }

                // Smooth agile steering toward alive target or active boss (never chase dying chopper corpses!)
                int[] aim = null;
                GameObj tgt = seekerTarget[i];
                if (tgt != null && !tgt.deleted && tgt.fpPos != null && isTargetAliveForSeeker(tgt)) {
                    aim = tgt.fpPos;
                } else {
                    seekerTarget[i] = null;
                    if (bossPos != null) {
                        aim = bossPos;
                    } else {
                        GameObj re = findNearestThreat(seekerPos[i], SWARM_REACQUIRE_RANGE, true);
                        if (re != null) {
                            seekerTarget[i] = re;
                            aim = re.fpPos;
                        }
                    }
                }

                if (aim != null) {
                    tmpDir[0] = aim[0] - seekerPos[i][0];
                    tmpDir[1] = aim[1] - seekerPos[i][1];
                    if (VecMath.norm2d(tmpDir, tmpDir) > 0) {
                        int desX = (int) ((((long) tmpDir[0]) * (long) SWARM_SPEED) >> 16);
                        int desY = (int) ((((long) tmpDir[1]) * (long) SWARM_SPEED) >> 16);
                        seekerVel[i][0] = ((seekerVel[i][0] * 5) + desX) / 6;
                        seekerVel[i][1] = ((seekerVel[i][1] * 5) + desY) / 6;
                    }
                }

                seekerPrev[i][0] = seekerPos[i][0];
                seekerPrev[i][1] = seekerPos[i][1];
                seekerPos[i][0] += (int) ((((long) seekerVel[i][0]) * (long) dt) >> 16);
                seekerPos[i][1] += (int) ((((long) seekerVel[i][1]) * (long) dt) >> 16);
                notifyBarrierOverloadSafe(seekerPos[i][0], seekerPos[i][1], true);

                if (ShipBridge.raycastTerrain(seekerPrev[i], seekerPos[i], player.uid, tmpPos)) {
                    notifyBarrierOverloadSafe(tmpPos[0], tmpPos[1], true);
                    notifyOpsModuleImpactSafe(tmpPos[0], tmpPos[1], 262144, SHIP_XENOCLAW);
                    ShipBridge.createEffect(2, 1, tmpPos, 49152);
                    try {
                        RebornNpcWorld.onModuleExplosion(tmpPos, 262144, 50);
                    } catch (Throwable ignored) {
                    }
                    seekerActive[i] = false;
                    seekerTarget[i] = null;
                    continue;
                }

                // v5: Micro-Swarm also intercepts incoming enemy rockets within 3.0m!
                if (interceptHostileRocketNear(seekerPos[i], 196608, player)) {
                    ShipBridge.createEffect(2, 1, seekerPos[i], 49152);
                    playSfxDebounced(1, 75);
                    seekerActive[i] = false;
                    seekerTarget[i] = null;
                    continue;
                }

                boolean hitBoss = false;
                try {
                    if (RebornBosses.isBossActive()) {
                        hitBoss = RebornBosses.applyModuleHitToBoss(
                            seekerPos[i], 196608, 18, SHIP_XENOCLAW, seekerCastId[i], MODULE_BOSS_CAPS[SHIP_XENOCLAW],
                            false, false, false, 0);
                    }
                } catch (Throwable t) {
                    hitBoss = false;
                }
                if (hitBoss) {
                    tryMicroSwarmLeech(player);
                    ShipBridge.createEffect(2, 1, seekerPos[i], 65536);
                    playSfxDebounced(1, 80);
                    seekerActive[i] = false;
                    seekerTarget[i] = null;
                    continue;
                }

                GameObj hitObj = findEnemyHitBySegment(seekerPrev[i], seekerPos[i], 180224);
                if (hitObj != null) {
                    // v5/v9: 6 hits ground / 8 hits air (choppers & FighterJets) + leeches +4 HP per hit up to +16 HP max/cast!
                    int dmgHits = (hitObj.objType == 8 || hitObj.objType == 9) ? 8 : 6;
                    applyHitsToEnemy(hitObj, dmgHits, seekerPos[i]);
                    notifyOpsModuleImpactSafe(seekerPos[i][0], seekerPos[i][1], 262144, SHIP_XENOCLAW);
                    tryMicroSwarmLeech(player);
                    ShipBridge.createEffect(2, 1, seekerPos[i], 49152);
                    playSfxDebounced(1, 75);
                    seekerActive[i] = false;
                    seekerTarget[i] = null;
                }
            }
        } finally {
            isModuleDamaging = false;
        }
    }

    private static void tryMicroSwarmLeech(ObjPlayer player) {
        if (player == null || player.crashState != 0 || swarmCastHealAccum >= SWARM_CAST_HEAL_CAP) {
            return;
        }
        int heal = SWARM_CAST_HEAL_CAP - swarmCastHealAccum;
        if (heal > 4) {
            heal = 4;
        }
        swarmCastHealAccum += heal;
        fpSiphonHaloTimer = 22938;
        if (GameObj.game != null) {
            player.awardHealth(heal << 16, GameScreen.iconHealth != null);
        } else {
            int nextHp = player.fpHealth + (heal << 16);
            player.fpHealth = nextHp < player.fpMaxHealth ? nextHp : player.fpMaxHealth;
        }
    }

    private static boolean interceptHostileRocketNear(int[] pos, int radius, ObjPlayer player) {
        if (pos == null || GameLogic.world == null || GameLogic.world.vecObjectList == null) {
            return false;
        }
        Vector v = GameLogic.world.vecObjectList;
        int n = v.size();
        int playerUid = player != null ? player.uid : -1;
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) v.elementAt(i);
            if (obj == null || obj.deleted || obj.objClass != 11 || obj.fpPos == null) {
                continue;
            }
            ObjRocket r = (ObjRocket) obj;
            if (r.subType == 7 || r.ignoreObjID == playerUid) {
                continue;
            }
            int dx = obj.fpPos[0] - pos[0];
            int dy = obj.fpPos[1] - pos[1];
            if (dx > -radius && dx < radius && dy > -radius && dy < radius) {
                obj.requestDelete();
                return true;
            }
        }
        return false;
    }

    private static void spawnMicroSeeker(ObjPlayer player, int idx) {
        if (idx < 0 || idx >= SWARM_COUNT) {
            return;
        }
        int fanAngle = (ANGLE_QUARTER - 1228800 + (idx * 351085)) & ANGLE_MASK;
        int sx = player.fpPos[0] + ((int) ((131072L * FixedPoint.sinLut((fanAngle + ANGLE_QUARTER) & ANGLE_MASK)) >> 16));
        int sy = player.fpPos[1] + ((int) ((131072L * FixedPoint.sinLut(fanAngle)) >> 16));

        seekerActive[idx] = true;
        seekerPos[idx][0] = sx;
        seekerPos[idx][1] = sy;
        seekerPrev[idx][0] = sx;
        seekerPrev[idx][1] = sy;
        seekerVel[idx][0] = (int) ((((long) FixedPoint.sinLut((fanAngle + ANGLE_QUARTER) & ANGLE_MASK)) * (long) SWARM_SPEED) >> 16);
        seekerVel[idx][1] = (int) ((((long) FixedPoint.sinLut(fanAngle)) * (long) SWARM_SPEED) >> 16);
        seekerLife[idx] = SWARM_LIFE_FP;
        seekerCastId[idx] = activeCastId;
        seekerTarget[idx] = findSwarmTargetForSlot(player.fpPos, SWARM_ACQUIRE_RANGE, idx);
        SoundBank.sfxPlay(21, false, 75, 0);
    }

    private static boolean isTargetAliveForSeeker(GameObj obj) {
        if (obj == null || obj.deleted || obj.fpPos == null) {
            return false;
        }
        if (obj.objType == 8) {
            return ShipBridge.isHelicopterAlive(obj);
        }
        if (obj.objType == 9) {
            return ShipBridge.isPlaneAlive(obj);
        }
        return true;
    }

    /** v9 [C-02]: Distributes Micro-Swarm seekers across distinct live threats (preferring air targets, zero-alloc!). */
    private static GameObj findSwarmTargetForSlot(int[] origin, int maxRange, int idx) {
        if (GameLogic.world == null || GameLogic.world.vecObjectList == null || origin == null) {
            return null;
        }
        Vector v = GameLogic.world.vecObjectList;
        int n = v.size();
        GameObj best = null;
        int bestAssigned = Integer.MAX_VALUE;
        int bestScore = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) v.elementAt(i);
            if (obj == null || obj.deleted || obj == GameLogic.player || isPlayerCargo(obj) || obj.isAbductionTarget || obj.fpPos == null) {
                continue;
            }
            boolean isAir = (obj.objType == 8 && ShipBridge.isHelicopterAlive(obj)) || ShipBridge.isPlaneAlive(obj);
            if ((obj.objType == 8 || obj.objType == 9) && !isAir) {
                continue;
            }
            boolean isTurret = (obj.objClass == 28 || obj.objClass == 14);
            boolean isTroop = (obj.objClass == 12 || obj.objClass == 13 || obj.objClass == 22);
            if (!isAir && !isTurret && !isTroop) {
                continue;
            }
            if (!isAir && !obj.onScreen) {
                continue;
            }
            int dx = obj.fpPos[0] - origin[0];
            int dy = obj.fpPos[1] - origin[1];
            if (dx < -maxRange || dx > maxRange || dy < -maxRange || dy > maxRange) {
                continue;
            }
            tmpPos[0] = dx;
            tmpPos[1] = dy;
            int dist = VecMath.len2d(tmpPos);
            if (dist > maxRange) {
                continue;
            }
            int assigned = 0;
            for (int k = 0; k < SWARM_COUNT; k++) {
                if (k != idx && seekerActive[k] && seekerTarget[k] == obj) {
                    assigned++;
                }
            }
            int score = dist;
            if (isAir) {
                score >>= 1;
            } else if (isTurret) {
                score = (score * 3) >> 2;
            }
            if (assigned < bestAssigned || (assigned == bestAssigned && score < bestScore)) {
                bestAssigned = assigned;
                bestScore = score;
                best = obj;
            }
        }
        return best;
    }

    // --- Ship 5: SINGULARITY BEAM (0.35s charge + 1.40s = 7 ticks @ 0.20s, 22 HP cap, tick-3 shatter!) ---
    private static void updateSingularityBeam(ObjPlayer player, int dt) {
        fpBeamTimer += dt;

        // P0-01: Full 360-degree tracking for active aerial/elevated bosses (no downward clamp!),
        // with ventral downward-cone fallback when targeting ground threats.
        int[] bossPos = null;
        try {
            if (RebornBosses.isBossActive()) {
                bossPos = RebornBosses.getActiveBossPos();
            }
        } catch (Throwable t) {
            bossPos = null;
        }

        beamStart[0] = player.fpPos[0];
        if (bossPos != null && bossPos[1] < player.fpPos[1]) {
            beamStart[1] = player.fpPos[1]; // Emit from saucer core when aiming upward at aerial boss
        } else {
            beamStart[1] = player.fpPos[1] + 131072; // Ventral Precursor core socket
        }

        int desiredAngle = ANGLE_QUARTER;
        boolean full360Lock = false;
        int[] aim = null;
        if (bossPos != null) {
            aim = bossPos;
            full360Lock = true;
        } else {
            GameObj foe = findNearestThreat(player.fpPos, BEAM_MAX_RANGE, true);
            if (foe != null && foe.fpPos != null) {
                if (ShipBridge.isHelicopterAlive(foe) || ShipBridge.isPlaneAlive(foe)) {
                    // v9 [C-02]: Full 360-degree air tracking on alive choppers & Fighter Jets!
                    aim = foe.fpPos;
                    full360Lock = true;
                } else if (foe.fpPos[1] >= beamStart[1]) {
                    aim = foe.fpPos;
                }
            }
        }
        if (full360Lock && aim != null && aim[1] < player.fpPos[1]) {
            beamStart[1] = player.fpPos[1];
        }
        if (aim != null) {
            tmpDir[0] = aim[0] - beamStart[0];
            tmpDir[1] = aim[1] - beamStart[1];
            if (VecMath.norm2d(tmpDir, tmpDir) > 0) {
                int ang = FixedPoint.asinLut(tmpDir[1]);
                if (tmpDir[0] < 0) {
                    ang = 8388608 - ang;
                }
                ang &= ANGLE_MASK;
                if (full360Lock) {
                    desiredAngle = ang;
                } else {
                    int delta = ((ang - ANGLE_QUARTER + 8388608) & ANGLE_MASK) - 8388608;
                    if (delta < -BEAM_CONE_HALF) {
                        delta = -BEAM_CONE_HALF;
                    } else if (delta > BEAM_CONE_HALF) {
                        delta = BEAM_CONE_HALF;
                    }
                    desiredAngle = (ANGLE_QUARTER + delta) & ANGLE_MASK;
                }
            }
        }
        int trackSpeed = full360Lock ? 12582912 : BEAM_TRACK_SPEED;
        int step = (int) ((((long) trackSpeed) * (long) dt) >> 16);
        fpBeamAngle = GameLogic.moveAngle(fpBeamAngle, desiredAngle, step);

        int dirX = FixedPoint.sinLut((fpBeamAngle + ANGLE_QUARTER) & ANGLE_MASK);
        int dirY = FixedPoint.sinLut(fpBeamAngle);
        tmpPos2[0] = beamStart[0] + ((int) ((((long) dirX) * (long) BEAM_MAX_RANGE) >> 16));
        tmpPos2[1] = beamStart[1] + ((int) ((((long) dirY) * (long) BEAM_MAX_RANGE) >> 16));
        if (ShipBridge.raycastTerrain(beamStart, tmpPos2, player.uid, tmpPos)) {
            beamEnd[0] = tmpPos[0];
            beamEnd[1] = tmpPos[1];
        } else {
            beamEnd[0] = tmpPos2[0];
            beamEnd[1] = tmpPos2[1];
        }

        // Firing phase (after 0.35s charge): crisp ignition kickback + muzzle shock-ring + strictly 7 ticks @ 0.20s!
        if (fpBeamTimer >= BEAM_CHARGE_FP) {
            if (!beamKickApplied) {
                beamKickApplied = true;
                fpBeamMuzzleBurstTimer = BEAM_MUZZLE_BURST_FP;
                if (player.fpVel != null) {
                    int kickVx = player.fpVel[0] - (dirX * 7);
                    int kickVy = player.fpVel[1] - (dirY * 7);
                    int capV = 4587520; // 70 m/s safety cap
                    if (kickVx > capV) {
                        kickVx = capV;
                    } else if (kickVx < -capV) {
                        kickVx = -capV;
                    }
                    if (kickVy > capV) {
                        kickVy = capV;
                    } else if (kickVy < -capV) {
                        kickVy = -capV;
                    }
                    player.fpVel[0] = kickVx;
                    player.fpVel[1] = kickVy;
                }
                ShipBridge.createEffect(38, 1, beamStart, 98304);
                ShipBridge.requestScreenShake(180224);
                ShipBridge.triggerHaptic(90);
            }
            if (beamTickCount < 7) {
                fpBeamTickTimer -= dt;
                if (fpBeamTickTimer <= 0) {
                    fpBeamTickTimer = BEAM_TICK_INTERVAL_FP;
                    beamTickCount++;
                    applySingularityBeamTick(beamTickCount);
                }
            }
        }

        if (fpBeamTimer >= BEAM_TOTAL_FP) {
            beamActive = false;
        }
    }

    private static void applySingularityBeamTick(int tickNum) {
        // v5: 26 HP/tick for ticks 1..6 + 28 HP final pop on tick 7 = 184 HP hard cap across ENTIRE beam!
        int bossTickDmg = (tickNum == 7) ? 28 : 26;
        ShipBridge.createEffect(22, 2, beamEnd, 65536);
        notifyBarrierOverloadSafe(beamEnd[0], beamEnd[1], true);
        notifyBarrierOverloadSafe((beamStart[0] + beamEnd[0]) >> 1, (beamStart[1] + beamEnd[1]) >> 1, true);
        notifyOpsModuleImpactSafe(beamEnd[0], beamEnd[1], BEAM_HIT_RADIUS + 131072, SHIP_SOLARIS);
        notifyOpsModuleImpactSafe((beamStart[0] + beamEnd[0]) >> 1, (beamStart[1] + beamEnd[1]) >> 1,
            BEAM_HIT_RADIUS + 131072, SHIP_SOLARIS);

        isModuleDamaging = true;
        try {
            if (GameLogic.world != null && GameLogic.world.vecObjectList != null) {
                Vector v = GameLogic.world.vecObjectList;
                int n = v.size();
                for (int i = 0; i < n; i++) {
                    GameObj obj = (GameObj) v.elementAt(i);
                    if (obj == null || obj.deleted || obj == GameLogic.player || obj.fpPos == null || isPlayerCargo(obj) || obj.isAbductionTarget) {
                        continue;
                    }
                    if (!isPointNearSegment(obj.fpPos, beamStart, beamEnd, BEAM_HIT_RADIUS)) {
                        continue;
                    }
                    if (obj.objClass == 10 || (obj.objClass == 11 && ((ObjRocket) obj).subType != 7)) {
                        obj.requestDelete();
                    } else if (obj.objType == 2 || obj.objType == 4 || ShipBridge.isHelicopterAlive(obj)
                            || ShipBridge.isPlaneAlive(obj) || obj.objClass == 28) {
                        applyHitsToEnemy(obj, 5, obj.fpPos); // v5/v9: 5 hits/tick x 7 = 35 hits (inc. FighterJets)!
                    }
                }
            }
        } finally {
            isModuleDamaging = false;
        }

        // Boss beam tick (8 dense samples along beam, strictly capped at 184 HP total; ticks 1 & 3 shatter shield!)
        boolean hitBoss = false;
        try {
            if (RebornBosses.isBossActive()) {
                for (int s = 1; s <= 8; s++) {
                    tmpPos[0] = beamStart[0] + (((beamEnd[0] - beamStart[0]) * s) >> 3);
                    tmpPos[1] = beamStart[1] + (((beamEnd[1] - beamStart[1]) * s) >> 3);
                    if (RebornBosses.applyModuleHitToBoss(
                            tmpPos, BEAM_HIT_RADIUS + 65536, bossTickDmg, SHIP_SOLARIS, activeCastId,
                            MODULE_BOSS_CAPS[SHIP_SOLARIS], (tickNum == 1 || tickNum == 3), false, false, 0)) {
                        hitBoss = true;
                        break;
                    }
                }
            } else if (tickNum == 1 || tickNum == 4) {
                RebornNpcWorld.onModuleExplosion(beamEnd, BEAM_HIT_RADIUS + 131072, 60);
            }
        } catch (Throwable t) {
            hitBoss = false;
        }
        // P1-AUD-02: Only play beam tick impact SFX when boss didn't already play its own hit SFX
        if (!hitBoss) {
            playSfxDebounced(60, 75);
        }
    }

    // =========================================================================
    // ENEMY TARGETING & DAMAGE HELPERS
    // =========================================================================

    private static boolean isPlayerCargo(GameObj obj) {
        return GameLogic.player != null && GameLogic.player.grabbedObj == obj;
    }

    private static void applyHitsToEnemy(GameObj obj, int hits, int[] hitPos) {
        if (obj == null || obj.deleted || isPlayerCargo(obj) || obj.isAbductionTarget || hits <= 0) {
            return;
        }
        if (isModuleDamaging) {
            untagClawUid(obj.uid); // Module kills never piggyback on earlier claw tags
        }
        // P1-10: Respect vanilla ObjHelicopter.numHitsToDestroy == 10 (no 3-hit instant-kill override!)
        obj.inflictPointDamage(hits << 22, false, false, true, hitPos);
        // v9 [C-01]: ObjFighterJet uses forceExplode -> ObjPlane.explode() -> MissionManager.onAction(3) (+65 CR!)
        ShipBridge.markPlaneExplodeIfLethal(obj, 4);
    }

    private static GameObj findNearestThreat(int[] origin, int maxRange, boolean preferAir) {
        if (GameLogic.world == null || GameLogic.world.vecObjectList == null || origin == null) {
            return null;
        }
        Vector v = GameLogic.world.vecObjectList;
        int n = v.size();
        GameObj best = null;
        int bestScore = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) v.elementAt(i);
            if (obj == null || obj.deleted || obj == GameLogic.player || isPlayerCargo(obj) || obj.isAbductionTarget || obj.fpPos == null) {
                continue;
            }
            boolean isAir = (obj.objType == 8 && ShipBridge.isHelicopterAlive(obj)) || ShipBridge.isPlaneAlive(obj);
            if ((obj.objType == 8 || obj.objType == 9) && !isAir) {
                continue; // Skip dying chopper corpses & civilian crop sprayers / exploding planes!
            }
            boolean isTurret = (obj.objClass == 28 || obj.objClass == 14);
            boolean isTroop = (obj.objClass == 12 || obj.objClass == 13 || obj.objClass == 22);
            if (!isAir && !isTurret && !isTroop) {
                continue;
            }
            // Air threats hover/attack from up to 48m (often off-screen); ground threats require onScreen
            if (!isAir && !obj.onScreen) {
                continue;
            }
            int dx = obj.fpPos[0] - origin[0];
            int dy = obj.fpPos[1] - origin[1];
            if (dx < -maxRange || dx > maxRange || dy < -maxRange || dy > maxRange) {
                continue;
            }
            tmpPos[0] = dx;
            tmpPos[1] = dy;
            int dist = VecMath.len2d(tmpPos);
            if (dist > maxRange) {
                continue;
            }
            int score = dist;
            if (preferAir && isAir) {
                score >>= 1;
            } else if (isTurret) {
                score = (score * 3) >> 2;
            }
            if (score < bestScore) {
                bestScore = score;
                best = obj;
            }
        }
        return best;
    }

    private static GameObj findEnemyHitByPoint(int[] pos, int radius) {
        if (GameLogic.world == null || GameLogic.world.vecObjectList == null || pos == null) {
            return null;
        }
        Vector v = GameLogic.world.vecObjectList;
        int n = v.size();
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) v.elementAt(i);
            if (obj == null || obj.deleted || obj == GameLogic.player || isPlayerCargo(obj) || obj.isAbductionTarget || obj.fpPos == null) {
                continue;
            }
            if (!isHittableEnemyForProjectile(obj)) {
                continue;
            }
            int dx = obj.fpPos[0] - pos[0];
            int dy = obj.fpPos[1] - pos[1];
            if (dx > -radius && dx < radius && dy > -radius && dy < radius) {
                return obj;
            }
        }
        return null;
    }

    /** v9 [C-02]: Swept segment hit test for fast Precision Lance & Micro-Swarm projectiles (zero 30fps tunneling!). */
    private static GameObj findEnemyHitBySegment(int[] segA, int[] segB, int radius) {
        if (GameLogic.world == null || GameLogic.world.vecObjectList == null || segA == null || segB == null) {
            return null;
        }
        if (segA[0] == segB[0] && segA[1] == segB[1]) {
            return findEnemyHitByPoint(segB, radius);
        }
        int minX = (segA[0] < segB[0] ? segA[0] : segB[0]) - radius;
        int maxX = (segA[0] > segB[0] ? segA[0] : segB[0]) + radius;
        int minY = (segA[1] < segB[1] ? segA[1] : segB[1]) - radius;
        int maxY = (segA[1] > segB[1] ? segA[1] : segB[1]) + radius;
        Vector v = GameLogic.world.vecObjectList;
        int n = v.size();
        GameObj first = null;
        long firstProjection = Long.MAX_VALUE;
        long sx = (long) segB[0] - segA[0];
        long sy = (long) segB[1] - segA[1];
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) v.elementAt(i);
            if (obj == null || obj.deleted || obj == GameLogic.player || isPlayerCargo(obj) || obj.isAbductionTarget || obj.fpPos == null) {
                continue;
            }
            if (!isHittableEnemyForProjectile(obj)) {
                continue;
            }
            int ox = obj.fpPos[0];
            int oy = obj.fpPos[1];
            if (ox < minX || ox > maxX || oy < minY || oy > maxY) {
                continue;
            }
            if (isPointNearSegment(obj.fpPos, segA, segB, radius)) {
                long projection = ((long) ox - segA[0]) * sx + ((long) oy - segA[1]) * sy;
                if (projection < firstProjection) {
                    firstProjection = projection;
                    first = obj;
                }
            }
        }
        return first;
    }

    private static boolean isHittableEnemyForProjectile(GameObj obj) {
        if (obj.objType == 8) {
            return ShipBridge.isHelicopterAlive(obj);
        }
        if (obj.objType == 9) {
            return ShipBridge.isPlaneAlive(obj);
        }
        return obj.objClass == 14 || obj.objClass == 28 || obj.objClass == 12 || obj.objClass == 22;
    }

    private static boolean isPointNearSegment(int[] p, int[] a, int[] b, int radius) {
        long abx = (long) (b[0] - a[0]);
        long aby = (long) (b[1] - a[1]);
        long abLenSq = (abx * abx + aby * aby) >> 16;
        if (abLenSq <= 0L) {
            return false;
        }
        long apx = (long) (p[0] - a[0]);
        long apy = (long) (p[1] - a[1]);
        long t = (((apx * abx + apy * aby) >> 16) << 16) / abLenSq;
        if (t < 0L) {
            t = 0L;
        } else if (t > 65536L) {
            t = 65536L;
        }
        int cx = a[0] + (int) ((abx * t) >> 16);
        int cy = a[1] + (int) ((aby * t) >> 16);
        int dx = p[0] - cx;
        int dy = p[1] - cy;
        if (dx < -radius || dx > radius || dy < -radius || dy > radius) {
            return false;
        }
        tmpPos[0] = dx;
        tmpPos[1] = dy;
        return VecMath.len2d(tmpPos) <= radius;
    }

    // =========================================================================
    // WORLD OVERLAY & HUD RENDERING (REBORN v3 - ZERO SQUARES, ZERO RAILROADS!)
    // =========================================================================

    private static int sinLutSafe(int angle) {
        return FixedPoint.sinlut != null ? FixedPoint.sinLut(angle & ANGLE_MASK) : 0;
    }

    private static int fxHash(int seed, int k) {
        int h = seed ^ (k * 0x45D9F3B);
        h = ((h >>> 16) ^ h) * 0x45D9F3B;
        return (h >>> 16) ^ h;
    }

    private static boolean isNearCameraSafe(int[] worldPos, ObjPlayer player) {
        if (worldPos == null || player == null || player.fpPos == null) {
            return false;
        }
        int dx = worldPos[0] - player.fpPos[0];
        if (dx < 0) {
            dx = -dx;
        }
        // Strictly <= 24 tiles from player prevents 32-bit int overflow wrap inside TiledLevel.worldToScreenPos!
        return dx <= (24 << 20);
    }

    /** Hook in GameScreen.paint() after Bosses, before drawGameFade. Zero black squares, zero allocs! */
    public static void drawWorldOverlay(fgolGraphics g) {
        if (g == null || GameScreen.game == null || GameScreen.game.gameState != 2) {
            return;
        }
        ObjPlayer player = GameLogic.player;
        if (player == null || player.fpPos == null) {
            return;
        }

        int zoom = ShipBridge.getCameraZoomScale();

        // Single grouped BLEND_ADDITIVE pass for all world energy accents & module VFX
        ShipBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);

        // 1) Per-Ship Always-On Flight & Chain Signature (all 6 ships distinct!)
        drawShipFlightSignature(g, player, zoom);

        // 2) Talonator / Magnet Lv.3+ Heavy Crater Slam double shockwave + radial force ticks
        if (fpCraterFxTimer > 0 && isNearCameraSafe(craterFxPos, player)) {
            int frac = FP_ONE - (int) ((((long) fpCraterFxTimer) << 16) / (long) TALON_CRATER_FX_FP);
            int rWorld = (int) ((((long) craterFxRadius) * (long) frac) >> 16);
            drawShockwaveWithTicks(g, craterFxPos, rWorld, zoom, craterFxColor, 0x99FF9944);
        }

        // 2b) v5 Shield Lv.2+ Hull Auto-Regen soft emerald-cyan shimmer ring (v9.1 smooth 24-seg)
        if (fpAutoRegenFxTimer > 0) {
            int frac = FP_ONE - (int) ((((long) fpAutoRegenFxTimer) << 16) / 26214L);
            int rWorld = 163840 + ((int) ((131072L * (long) frac) >> 16));
            int alpha = ((FP_ONE - frac) * 125) >> 16;
            if (alpha > 16) {
                drawWorldRingSegs(g, player.fpPos, rWorld, 24, (alpha << 24) | 0x0044FFCC);
            }
        }

        // 2c) v5 Shield Lv.4+ Reactive Aegis 12.0m cyan-gold shockwave burst!
        if (fpReactiveAegisFxTimer > 0 && isNearCameraSafe(reactiveAegisFxPos, player)) {
            int frac = FP_ONE - (int) ((((long) fpReactiveAegisFxTimer) << 16) / 26214L);
            int rWorld = (int) ((((long) REACTIVE_AEGIS_RADIUS) * (long) frac) >> 16);
            drawShockwaveWithTicks(g, reactiveAegisFxPos, rWorld, zoom, 0xEE38E8FF, 0xCCFFD25A);
        }

        // 3) Solar Aegis Parry burst flash
        if (fpParryFlashTimer > 0 && isNearCameraSafe(parryFlashPos, player)) {
            int frac = FP_ONE - (int) ((((long) fpParryFlashTimer) << 16) / 26214L);
            int rWorld = (int) ((((long) SOLAR_AEGIS_RADIUS) * (long) frac) >> 16);
            drawWorldRing(g, parryFlashPos, rWorld, zoom, 0xEEFFD25A);
            drawWorldRing(g, parryFlashPos, (rWorld * 78) / 100, zoom, 0xAA32F5D0);
        }

        // 4) Aegis Reflect boost shield bubble
        if (boostTimers[BOOST_AEGIS_REFLECT] > 0) {
            drawWorldRing(g, player.fpPos, AEGIS_REFLECT_RADIUS, zoom, 0xCCFFD25A);
            drawWorldRing(g, player.fpPos, (AEGIS_REFLECT_RADIUS * 7) >> 3, zoom, 0xAA38E8FF);
        }

        // 5) EMP Disrupter: 16-vertex jagged lightning ring + echo ring + stun crackles over stunned foes
        if (empActive && isNearCameraSafe(empOrigin, player)) {
            int frac = (int) ((((long) fpEmpTimer) << 16) / (long) EMP_DURATION_FP);
            if (frac > FP_ONE) {
                frac = FP_ONE;
            }
            int rWorld = (int) ((((long) EMP_MAX_RADIUS) * (long) frac) >> 16);
            drawJaggedEmpRing(g, empOrigin, rWorld, zoom, 0xEE38E8FF, (fpFlightFxClockMs / 50) ^ 0x4E11);
            drawWorldRing(g, empOrigin, (rWorld * 84) / 100, zoom, 0x88FFFFFF);
        }
        drawStunnedCrackleArcs(g, player);

        // 6) Kinetic Pulse: double shock-rings + 4 radial force ticks
        if (pulseActive && isNearCameraSafe(pulseOrigin, player)) {
            int frac = (int) ((((long) fpPulseTimer) << 16) / (long) PULSE_DURATION_FP);
            if (frac > FP_ONE) {
                frac = FP_ONE;
            }
            int rWorld = (int) ((((long) PULSE_MAX_RADIUS) * (long) frac) >> 16);
            drawShockwaveWithTicks(g, pulseOrigin, rWorld, zoom, 0xEEFF9933, 0xAAFFDD66);
        }

        // 7) Precision Lance: true-normal velocity-aligned tapered lance ribbons + white core + diamond tip
        for (int i = 0; i < LANCE_COUNT; i++) {
            if (!boltActive[i] || !isNearCameraSafe(boltPos[i], player)) {
                continue;
            }
            ShipBridge.worldToScreen(tmpScr, boltPrev[i]);
            ShipBridge.worldToScreen(tmpScr2, boltPos[i]);
            RebornUiPanel.drawRibbonQuad(g, tmpScr[0], tmpScr[1], tmpScr2[0], tmpScr2[1], 3, 0xCC32FF9A);
            RebornUiPanel.drawRibbonQuad(g, tmpScr[0], tmpScr[1], tmpScr2[0], tmpScr2[1], 1, 0xFFFFFFFF);
            RebornUiPanel.drawDiamond(g, tmpScr2[0], tmpScr2[1], 3, 3, 0xFFFFFFFF);
        }

        // 8) Gravity Well: 3 counter-rotating spiral arms + diamond singularity core + crackling violet pull/AA lockdown tethers + flak launch streaks
        if (vortexActive && isNearCameraSafe(vortexCenter, player)) {
            drawGravityWellVfx(g, player, zoom);
        }
        drawFlakLaunchStreaks(g, player);

        // 9) Micro-Swarm: velocity-aligned pointed dart chevron triangles + plasma tails (ZERO 6x6 squares!)
        for (int i = 0; i < SWARM_COUNT; i++) {
            if (!seekerActive[i] || !isNearCameraSafe(seekerPos[i], player)) {
                continue;
            }
            drawMicroSeekerDart(g, seekerPrev[i], seekerPos[i], seekerVel[i]);
        }

        // 10) Singularity Beam: converging orbital rings -> ignition shockwave -> pulsing ribbons + traveling star-nodes!
        if (beamActive && isNearCameraSafe(beamStart, player)) {
            drawSingularityBeamVfx(g);
        }

        ShipBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
        RebornGfx.resetGraphicsState(g);
    }

    /**
     * v9 Clean Flight VFX: ZERO persistent lines, outlines, brackets, conduits, or Mach corner streaks
     * during idle/carrying flight across ALL 6 ships! Only brief temporary reaction pulses (<= 0.35s).
     */
    private static void drawShipFlightSignature(fgolGraphics g, ObjPlayer player, int zoom) {
        int ship = ShipBridge.getCurrentShip();
        if (ship == SHIP_MUSTAX) {
            // Brief 0.30s expanding amber kinetic pulse ring on vehicle reinforce / heavy throw release
            if (fpMustaxPulseTimer > 0 && isNearCameraSafe(mustaxPulsePos, player)) {
                int frac = FP_ONE - (int) ((((long) fpMustaxPulseTimer) << 16) / 19661L);
                int rWorld = (int) ((262144L * (long) frac) >> 16);
                drawWorldRingSegs(g, mustaxPulsePos, rWorld, 10, 0xCCFF9933);
            }
        } else if (ship == SHIP_XENOCLAW) {
            // Brief 0.35s crimson siphon halo burst on bio-siphon heal trigger
            if (fpSiphonHaloTimer > 0) {
                int frac = FP_ONE - (int) ((((long) fpSiphonHaloTimer) << 16) / 22938L);
                int rWorld = (int) ((229376L * (long) frac) >> 16);
                drawWorldRingSegs(g, player.fpPos, rWorld, 10, 0xDDFF3355);
            }
        }
    }

    private static void drawWorldRing(fgolGraphics g, int[] worldCenter, int fpWorldRadius, int zoom, int argb) {
        drawWorldRingSegs(g, worldCenter, fpWorldRadius, 28, argb);
    }

    private static void drawWorldRingSegs(fgolGraphics g, int[] worldCenter, int fpWorldRadius, int segs, int argb) {
        if (fpWorldRadius <= 0 || worldCenter == null) {
            return;
        }
        ShipBridge.worldToScreen(tmpScr, worldCenter);
        tmpPos[0] = worldCenter[0] + fpWorldRadius;
        tmpPos[1] = worldCenter[1];
        ShipBridge.worldToScreen(tmpScr2, tmpPos);
        int sr = tmpScr2[0] - tmpScr[0];
        if (sr < 0) {
            sr = -sr;
        }
        if (sr < 4) {
            return;
        }
        final int step = ANGLE_FULL / segs;
        g.setColor(argb);
        int prevX = tmpScr[0] + sr;
        int prevY = tmpScr[1];
        for (int i = 1; i <= segs; i++) {
            int a = (i == segs) ? 0 : (step * i) & ANGLE_MASK;
            int nx = tmpScr[0] + ((sr * sinLutSafe(a + ANGLE_QUARTER)) >> 16);
            int ny = tmpScr[1] + ((sr * sinLutSafe(a)) >> 16);
            g.drawLine(prevX, prevY, nx, ny);
            prevX = nx;
            prevY = ny;
        }
    }

    private static void drawShockwaveWithTicks(fgolGraphics g, int[] center, int fpRadius, int zoom, int outerArgb, int innerArgb) {
        if (fpRadius <= 0 || center == null) {
            return;
        }
        // v9.1: Smooth 28-segment dual shockwave rings without jagged diagonal tick lines
        int softOuter = ((((outerArgb >>> 24) * 72) / 100) << 24) | (outerArgb & 0x00FFFFFF);
        int softInner = ((((innerArgb >>> 24) * 65) / 100) << 24) | (innerArgb & 0x00FFFFFF);
        drawWorldRingSegs(g, center, fpRadius, 28, softOuter);
        drawWorldRingSegs(g, center, (fpRadius * 82) / 100, 24, softInner);
    }

    private static void drawJaggedEmpRing(fgolGraphics g, int[] center, int fpRadius, int zoom, int argb, int seed) {
        if (fpRadius <= 0 || center == null) {
            return;
        }
        ShipBridge.worldToScreen(tmpScr, center);
        tmpPos[0] = center[0] + fpRadius;
        tmpPos[1] = center[1];
        ShipBridge.worldToScreen(tmpScr2, tmpPos);
        int sr = tmpScr2[0] - tmpScr[0];
        if (sr < 0) {
            sr = -sr;
        }
        if (sr < 5) {
            return;
        }
        final int segs = 16;
        final int step = ANGLE_FULL / segs;
        int jag = sr / 8;
        if (jag < 3) {
            jag = 3;
        } else if (jag > 12) {
            jag = 12;
        }
        g.setColor(argb);
        int firstR = sr + (((fxHash(seed, 0) & 15) - 7) * jag) / 8;
        int firstX = tmpScr[0] + firstR;
        int firstY = tmpScr[1];
        int prevX = firstX;
        int prevY = firstY;
        for (int i = 1; i <= segs; i++) {
            int nx;
            int ny;
            if (i == segs) {
                nx = firstX;
                ny = firstY;
            } else {
                int a = (step * i) & ANGLE_MASK;
                int r = sr + (((fxHash(seed, i) & 15) - 7) * jag) / 8;
                nx = tmpScr[0] + ((r * sinLutSafe(a + ANGLE_QUARTER)) >> 16);
                ny = tmpScr[1] + ((r * sinLutSafe(a)) >> 16);
            }
            g.drawLine(prevX, prevY, nx, ny);
            prevX = nx;
            prevY = ny;
        }
    }

    private static void drawStunnedCrackleArcs(fgolGraphics g, ObjPlayer player) {
        int drawn = 0;
        int seed = (fpFlightFxClockMs / 65) ^ 0x92A1;
        g.setColor(0xDD38E8FF);
        for (int i = 0; i < stunnedObjs.length && drawn < 6; i++) {
            GameObj obj = stunnedObjs[i];
            if (obj == null || obj.deleted || !obj.onScreen || stunnedTimers[i] <= 0 || !isNearCameraSafe(obj.fpPos, player)) {
                continue;
            }
            ShipBridge.worldToScreen(tmpScr, obj.fpPos);
            int h = fxHash(seed, i);
            int ox = ((h & 7) - 3) * 3;
            int oy = (((h >> 3) & 7) - 3) * 3;
            int sx = tmpScr[0];
            int sy = tmpScr[1];
            g.drawLine(sx - 8, sy - 6 + oy, sx + ox, sy);
            g.drawLine(sx + ox, sy, sx + 8, sy + 6 - oy);
            drawn++;
        }
    }

    private static void drawGravityWellVfx(fgolGraphics g, ObjPlayer player, int zoom) {
        int rWorld = vortexPopped ? VORTEX_POP_RADIUS
            : ((VORTEX_PULL_RADIUS * (75 + ((fpVortexTimer >> 10) & 23))) / 100);
        ShipBridge.worldToScreen(tmpScr, vortexCenter);
        tmpPos[0] = vortexCenter[0] + rWorld;
        tmpPos[1] = vortexCenter[1];
        ShipBridge.worldToScreen(tmpScr2, tmpPos);
        int sr = tmpScr2[0] - tmpScr[0];
        if (sr < 0) {
            sr = -sr;
        }
        int cx = tmpScr[0];
        int cy = tmpScr[1];

        // v9.1: 3 smooth 14-segment counter-rotating inward-curling spiral arms (no polygonal kinks)
        if (sr >= 8) {
            int spin = (fpFlightFxClockMs * 18000) & ANGLE_MASK;
            for (int arm = 0; arm < 3; arm++) {
                int baseAng = (spin + (arm * (ANGLE_FULL / 3))) & ANGLE_MASK;
                g.setColor((arm == 1) ? 0x9938E8FF : 0x88BB66FF);
                int prevX = cx;
                int prevY = cy;
                for (int s = 1; s <= 14; s++) {
                    int rad = (sr * s) / 14;
                    int ang = (baseAng - (s * 325000)) & ANGLE_MASK;
                    int nx = cx + ((rad * sinLutSafe(ang + ANGLE_QUARTER)) >> 16);
                    int ny = cy + ((rad * sinLutSafe(ang)) >> 16);
                    if (s > 1) {
                        g.drawLine(prevX, prevY, nx, ny);
                    }
                    prevX = nx;
                    prevY = ny;
                }
            }
        }
        // Subtle smooth 28-segment cyan-violet orbital ring boundary (6.5m) during active pull
        if (!vortexPopped) {
            drawWorldRingSegs(g, vortexCenter, 425984, 28, 0x4438E8FF);
        }
        // Crackling violet plasma tethers to up to 4 orbiting vehicles + ALL locked air targets (ObjHelicopter / ObjPlane)!
        if (!vortexPopped) {
            int tetherSeed = (fpFlightFxClockMs / 45) ^ 0x71C3;
            int cap = vortexPulledCount > 4 ? 4 : vortexPulledCount;
            for (int i = 0; i < cap; i++) {
                GameObj pulled = vortexPulledObjs[i];
                if (pulled == null || pulled.deleted || !isNearCameraSafe(pulled.fpPos, player)) {
                    continue;
                }
                ShipBridge.worldToScreen(tmpScr3, pulled.fpPos);
                RebornUiPanel.drawPlasmaTether(g, cx, cy, tmpScr3[0], tmpScr3[1],
                    tetherSeed ^ (i * 397), 0xAA9955FF, 0xEEFFFFFF, 5, 4);
            }
            for (int i = 0; i < vortexAirCount; i++) {
                GameObj air = vortexAirObjs[i];
                if (air == null || air.deleted || air.fpPos == null
                        || (!ShipBridge.isHelicopterAlive(air) && !ShipBridge.isPlaneAlive(air))
                        || !isWithinRange(vortexCenter, air.fpPos, VORTEX_AIR_LOCK_RADIUS)
                        || !isNearCameraSafe(air.fpPos, player)) {
                    continue;
                }
                ShipBridge.worldToScreen(tmpScr3, air.fpPos);
                int ax = tmpScr3[0];
                int ay = tmpScr3[1];
                RebornUiPanel.drawPlasmaTether(g, cx, cy, ax, ay,
                    tetherSeed ^ (0xA100 + (i * 521)), 0xDDCC55FF, 0xEE38E8FF, 6, 5);
                RebornUiPanel.drawDiamond(g, ax, ay, 8, 8, 0xBBCC55FF);
            }
        }
        // Pulsing violet-white diamond singularity core (4 Tri)
        int coreR = 7 + (((sinLutSafe(fpBoostPhase << 1) + 65536) * 4) >> 17);
        RebornUiPanel.drawDiamond(g, cx, cy, coreR, coreR, 0xCCBB66FF);
        RebornUiPanel.drawDiamond(g, cx, cy, coreR >> 1, coreR >> 1, 0xFFFFFFFF);
    }

    private static void drawFlakLaunchStreaks(fgolGraphics g, ObjPlayer player) {
        for (int i = 0; i < VORTEX_MAX_STREAKS; i++) {
            int t = flakStreakTimer[i];
            if (t <= 0) {
                continue;
            }
            if (!isNearCameraSafe(flakStreakStart[i], player) || !isNearCameraSafe(flakStreakEnd[i], player)) {
                continue;
            }
            int alpha = (int) ((((long) t) * 238L) / (long) VORTEX_STREAK_DUR_FP);
            if (alpha < 12) {
                continue;
            }
            ShipBridge.worldToScreen(tmpScr, flakStreakStart[i]);
            ShipBridge.worldToScreen(tmpScr2, flakStreakEnd[i]);
            RebornUiPanel.drawRibbonQuad(g, tmpScr[0], tmpScr[1], tmpScr2[0], tmpScr2[1],
                3, (alpha << 24) | 0x00BB66FF);
            RebornUiPanel.drawRibbonQuad(g, tmpScr[0], tmpScr[1], tmpScr2[0], tmpScr2[1],
                1, (alpha << 24) | 0x0038E8FF);
            RebornUiPanel.drawDiamond(g, tmpScr[0], tmpScr[1], 4, 4, (alpha << 24) | 0x00FFFFFF);
        }
    }

    private static void drawMicroSeekerDart(fgolGraphics g, int[] prevPos, int[] curPos, int[] vel) {
        ShipBridge.worldToScreen(tmpScr, prevPos);
        ShipBridge.worldToScreen(tmpScr2, curPos);
        int x0 = tmpScr[0];
        int y0 = tmpScr[1];
        int x1 = tmpScr2[0];
        int y1 = tmpScr2[1];

        tmpDir[0] = vel[0];
        tmpDir[1] = vel[1];
        int dirX = FP_ONE;
        int dirY = 0;
        if (VecMath.norm2d(tmpDir, tmpDir) > 0) {
            dirX = tmpDir[0];
            dirY = tmpDir[1];
        }
        int perpX = -dirY;
        int perpY = dirX;

        // 2 fading plasma tail lines
        int tailX = x1 - ((dirX * 14) >> 16);
        int tailY = y1 - ((dirY * 14) >> 16);
        g.setColor(0xAAFF4455);
        g.drawLine(x1, y1, tailX, tailY);
        g.setColor(0xEEFFDD66);
        g.drawLine(x1, y1, (x0 + x1) >> 1, (y0 + y1) >> 1);

        // Velocity-aligned pointed crimson dart arrowhead + inner gold core (2 Tri — ZERO 6x6 squares!)
        int tipX = x1 + ((dirX * 7) >> 16);
        int tipY = y1 + ((dirY * 7) >> 16);
        int backX = x1 - ((dirX * 5) >> 16);
        int backY = y1 - ((dirY * 5) >> 16);
        int wingX = (perpX * 4) >> 16;
        int wingY = (perpY * 4) >> 16;
        g.setColor(0xEEFF4455);
        g.fillTriangle(tipX, tipY, backX + wingX, backY + wingY, backX - wingX, backY - wingY);

        int inTipX = x1 + ((dirX * 4) >> 16);
        int inTipY = y1 + ((dirY * 4) >> 16);
        int inBackX = x1 - ((dirX * 2) >> 16);
        int inBackY = y1 - ((dirY * 2) >> 16);
        int inWingX = (perpX * 2) >> 16;
        int inWingY = (perpY * 2) >> 16;
        g.setColor(0xFFFFDD66);
        g.fillTriangle(inTipX, inTipY, inBackX + inWingX, inBackY + inWingY, inBackX - inWingX, inBackY - inWingY);
    }

    private static void drawScreenRing(fgolGraphics g, int cx, int cy, int r, int segs, int rotOffset, int argb) {
        if (r < 3 || segs < 4) {
            return;
        }
        final int step = ANGLE_FULL / segs;
        g.setColor(argb);
        int startA = rotOffset & ANGLE_MASK;
        int firstX = cx + ((r * sinLutSafe(startA + ANGLE_QUARTER)) >> 16);
        int firstY = cy + ((r * sinLutSafe(startA)) >> 16);
        int prevX = firstX;
        int prevY = firstY;
        for (int i = 1; i <= segs; i++) {
            int nx;
            int ny;
            if (i == segs) {
                nx = firstX;
                ny = firstY;
            } else {
                int a = (rotOffset + (step * i)) & ANGLE_MASK;
                nx = cx + ((r * sinLutSafe(a + ANGLE_QUARTER)) >> 16);
                ny = cy + ((r * sinLutSafe(a)) >> 16);
            }
            g.drawLine(prevX, prevY, nx, ny);
            prevX = nx;
            prevY = ny;
        }
    }

    private static void drawSingularityBeamVfx(fgolGraphics g) {
        ShipBridge.worldToScreen(tmpScr, beamStart);
        ShipBridge.worldToScreen(tmpScr2, beamEnd);
        int x0 = tmpScr[0];
        int y0 = tmpScr[1];
        int x1 = tmpScr2[0];
        int y1 = tmpScr2[1];

        if (fpBeamTimer < BEAM_CHARGE_FP) {
            // v4 0.35s Charge: dual counter-rotating contracting orbital rings + 6 intake rays + diamond core + target lock reticle!
            int progFP = (int) ((((long) fpBeamTimer) << 16) / (long) BEAM_CHARGE_FP);
            if (progFP > FP_ONE) {
                progFP = FP_ONE;
            }
            int rotBase = (fpFlightFxClockMs * 18000) & ANGLE_MASK;

            // Aiming telegraph laser + contracting 4-tick diamond lock-on reticle at beamEnd
            g.setColor(0x9932F5D0);
            g.drawLine(x0, y0, x1, y1);
            int lockR = 14 - ((progFP * 7) >> 16);
            g.setColor(0xDDFFD25A);
            g.drawLine(x1, y1 - lockR, x1 + lockR, y1);
            g.drawLine(x1 + lockR, y1, x1, y1 + lockR);
            g.drawLine(x1, y1 + lockR, x1 - lockR, y1);
            g.drawLine(x1 - lockR, y1, x1, y1 - lockR);

            // Dual counter-rotating converging orbital charge rings (12 + 8 segs)
            int outerRingR = 34 - ((progFP * 24) >> 16);
            int innerRingR = 22 - ((progFP * 14) >> 16);
            drawScreenRing(g, x0, y0, outerRingR, 12, rotBase, 0xCCFFD25A);
            drawScreenRing(g, x0, y0, innerRingR, 8, (-rotBase) & ANGLE_MASK, 0xEE32F5D0);

            int outerR = 28 - ((progFP * 19) >> 16);
            int innerR = 4 + ((progFP * 9) >> 16);
            for (int k = 0; k < 6; k++) {
                int a = (rotBase + k * (ANGLE_FULL / 6)) & ANGLE_MASK;
                int ca = sinLutSafe(a + ANGLE_QUARTER);
                int sa = sinLutSafe(a);
                g.setColor((k & 1) == 0 ? 0xDDFFD25A : 0xCC32F5D0);
                g.drawLine(x0 + ((outerR * ca) >> 16), y0 + ((outerR * sa) >> 16),
                    x0 + ((innerR * ca) >> 16), y0 + ((innerR * sa) >> 16));
            }
            RebornUiPanel.drawDiamond(g, x0, y0, innerR, innerR, 0xCCFFD25A);
            RebornUiPanel.drawDiamond(g, x0, y0, innerR >> 1, innerR >> 1, 0xFFFFFFFF);
        } else {
            // v4 1.40s Firing: ignition muzzle blast shock-ring + pulsing 3-layer ribbons + 3 traveling bright star-nodes!
            if (fpBeamMuzzleBurstTimer > 0) {
                int burstFrac = FP_ONE - (int) ((((long) fpBeamMuzzleBurstTimer) << 16) / (long) BEAM_MUZZLE_BURST_FP);
                int burstR = 10 + ((burstFrac * 28) >> 16);
                int burstA = ((FP_ONE - burstFrac) * 230) >> 16;
                if (burstA > 12) {
                    RebornUiPanel.drawExpandingShockRing(g, x0, y0, burstR, burstR,
                        fpBoostPhase, 12, (burstA << 24) | 0x00FFD25A, (burstA << 24) | 0x0032F5D0, false);
                }
            }

            // Smooth 18Hz pulsing plasma beam thickness
            int pulseStep = (sinLutSafe((fpFlightFxClockMs * 24000) & ANGLE_MASK) + 65536) >> 15; // 0..4
            int outerW = 7 + (pulseStep >> 1);
            int midW = 4 + (pulseStep >> 2);
            int coreW = 2 + (pulseStep >= 3 ? 1 : 0);
            RebornUiPanel.drawRibbonQuad(g, x0, y0, x1, y1, outerW, 0x66FFD25A);
            RebornUiPanel.drawRibbonQuad(g, x0, y0, x1, y1, midW, 0xCC32F5D0);
            RebornUiPanel.drawRibbonQuad(g, x0, y0, x1, y1, coreW, 0xFFFFFFFF);

            // 6 crackling edge sparks weaving along beam (1 GL_LINE_STRIP batch)
            RebornUiPanel.drawPlasmaTether(g, x0, y0, x1, y1,
                (fpFlightFxClockMs / 40) ^ 0x501A, 0xAAFFF2AA, 0x00000000, 7, 6);

            // 3 traveling bright star-nodes racing down beamStart -> beamEnd!
            int bdx = x1 - x0;
            int bdy = y1 - y0;
            for (int k = 0; k < 3; k++) {
                int phaseMs = (fpFlightFxClockMs * 4 + (k * 333)) % 1000;
                int nx = x0 + ((bdx * phaseMs) / 1000);
                int ny = y0 + ((bdy * phaseMs) / 1000);
                RebornUiPanel.drawDiamond(g, nx, ny, 5, 5, (k == 1) ? 0xDDFFD25A : 0xDD32F5D0);
                RebornUiPanel.drawDiamond(g, nx, ny, 2, 2, 0xFFFFFFFF);
            }

            // Blazing muzzle & impact diamond star-flares + rotating cross-spikes at beamEnd!
            int flareR = 9 + (((sinLutSafe(fpBoostPhase << 2) + 65536) * 4) >> 17);
            RebornUiPanel.drawDiamond(g, x0, y0, 8, 8, 0xDDFFD25A);
            RebornUiPanel.drawDiamond(g, x0, y0, 4, 4, 0xFFFFFFFF);
            RebornUiPanel.drawDiamond(g, x1, y1, flareR, flareR, 0xEEFFD25A);
            RebornUiPanel.drawDiamond(g, x1, y1, flareR >> 1, flareR >> 1, 0xFFFFFFFF);
            int spikeR = flareR + 7;
            int spAng = (fpFlightFxClockMs * 16000) & ANGLE_MASK;
            g.setColor(0xCCFFFFFF);
            for (int k = 0; k < 4; k++) {
                int a = (spAng + k * ANGLE_QUARTER) & ANGLE_MASK;
                int ca = sinLutSafe(a + ANGLE_QUARTER);
                int sa = sinLutSafe(a);
                g.drawLine(x1, y1, x1 + ((spikeR * ca) >> 16), y1 + ((spikeR * sa) >> 16));
            }
        }
    }

    /**
     * Hook in GameScreen.paint() right after drawWorldText(g):
     * Draws glossy RebornUiPanel Module Pill + 4 Claw Capacitor Charge Pips + Cooldown Bar,
     * twin-step fading Phase Focus vignette, and touch-clickable active/stored Boost badges.
     * 100% RENDER_AUDIT.md compliant (NO fillRectVertexColoured, full 0xAARRGGBB, resetGraphicsState!).
     */
    public static void drawHud(fgolGraphics g) {
        for (int i = 0; i < 3; i++) {
            boostRectVisible[i] = false;
        }
        if (g == null || GameScreen.game == null || GameScreen.game.gameState != 2 || GameScreen.isPaused()) {
            return;
        }
        BitmapFont font = FrontEnd.fontSmall;
        if (font == null) {
            return;
        }

        hudClip.x0 = 0;
        hudClip.y0 = 0;
        hudClip.w = (short) BaseScreen.displayWidth;
        hudClip.h = (short) BaseScreen.displayHeight;

        // 1) Soft twin-step translucent Phase Focus screen vignette (smooth fade over final 0.80s!)
        if (boostTimers[BOOST_PHASE_FOCUS] > 0) {
            int fadeAlpha = 255;
            if (boostTimers[BOOST_PHASE_FOCUS] < 52429) {
                fadeAlpha = (boostTimers[BOOST_PHASE_FOCUS] * 255) / 52429;
            }
            int outerA = (0x26 * fadeAlpha) / 255;
            int innerA = (0x44 * fadeAlpha) / 255;
            int w = BaseScreen.displayWidth;
            int h = BaseScreen.displayHeight;
            if (outerA > 0) {
                g.setColor((outerA << 24) | 0x0038E8FF);
                g.fillRect(0, 0, w, 5);
                g.fillRect(0, h - 5, w, 5);
                g.fillRect(0, 5, 5, h - 10);
                g.fillRect(w - 5, 5, 5, h - 10);
            }
            if (innerA > 0) {
                g.setColor((innerA << 24) | 0x0080F4FF);
                g.fillRect(5, 5, w - 10, 2);
                g.fillRect(5, h - 7, w - 10, 2);
                g.fillRect(5, 7, 2, h - 14);
                g.fillRect(w - 7, 7, 2, h - 14);
            }
        }

        // 2) Glossy Chamfered Tactical Module Pill + 4 Claw Capacitor Charge Pips + Cooldown Bar
        int ship = ShipBridge.getCurrentShip();
        GuiControl cw = GameScreen.ctrlWeapon;
        if (ShipBridge.isWeaponUnlocked(ship) && cw != null && !cw.hidden) {
            int wx = cw.getAbsoluteX();
            int wy = cw.getAbsoluteY();
            int ww = cw.clipRect.w;
            int wh = cw.clipRect.h;
            int modCol = MODULE_COLORS[ship];

            String name = MODULE_NAMES[ship];
            int capIdx = clampInt(clawCapCharges, 0, CAP_MAX_FREE_CHARGES);
            String capTag = CAP_BADGE_LABELS[capIdx];

            int savedScale = font.fpScale;
            int labelScale = 42598; // ~0.65x crisp label
            font.fpScale = labelScale;
            int tw = font.getTextWidth(name);
            int capW = capTag.length() > 0 ? font.getTextWidth(capTag) + 6 : 0;
            int th = font.getFontHeight();
            font.fpScale = savedScale;

            int pillW = tw + capW + 10;
            if (pillW < ww) {
                pillW = ww;
            }
            int pillH = th + 12; // v9 [V-01]: Room for +2px top padding + label + 5 Claw Capacitor Charge Pips!
            int px = wx;
            if (px + pillW > BaseScreen.displayWidth - 4) {
                px = BaseScreen.displayWidth - pillW - 4;
            }
            if (px < 4) {
                px = 4;
            }
            int py = wy - pillH - 4;
            if (py < 4) {
                py = 4;
            }

            RebornUiPanel.drawArcadePanel(g, px, py, pillW, pillH, 2, modCol, 225, false);
            hudClip.x0 = (short) (px + 2);
            hudClip.y0 = (short) (py + 2);
            hudClip.w = (short) (pillW - 4);
            hudClip.h = (short) (pillH - 4);
            RebornUiPanel.drawShadowedText(g, font, name, px + 5, py + 5, hudClip, labelScale, RebornUiPanel.HUD_TEXT_WHITE);
            if (capTag.length() > 0) {
                RebornUiPanel.drawShadowedText(g, font, capTag, px + pillW - capW + 1, py + 5, hudClip, labelScale, 0xFFFFEE88);
            }
            hudClip.x0 = 0;
            hudClip.y0 = 0;
            hudClip.w = (short) BaseScreen.displayWidth;
            hudClip.h = (short) BaseScreen.displayHeight;

            // 5 Claw Capacitor Charge Pips along bottom strip of Module Pill (v9: 5 hits/charge, max 2 stored!)
            int pipAreaW = pillW - 10;
            int pipGap = 2;
            int pipW = (pipAreaW - (pipGap * (CAP_UNITS_PER_CHARGE - 1))) / CAP_UNITS_PER_CHARGE;
            if (pipW < 4) {
                pipW = 4;
            }
            int pipY = py + pillH - 5;
            for (int p = 0; p < CAP_UNITS_PER_CHARGE; p++) {
                int ppx = px + 5 + p * (pipW + pipGap);
                boolean lit = (clawCapCharges >= CAP_MAX_FREE_CHARGES) || (p < clawCapProgress);
                int pipCol;
                if (p < clawCapCharges) {
                    pipCol = 0xEEFFEE66; // Golden pip for each buffered free capacitor charge (1..2)
                } else if (lit) {
                    pipCol = modCol;
                } else {
                    pipCol = 0x55223344;
                }
                g.setColor(pipCol);
                g.fillRect(ppx, pipY, pipW, 3);
            }

            // Glossy Hard Cooldown Progress Bar + Remaining Seconds over bottom of ctrlWeapon!
            if (fpModuleCooldown > 0 && fpModuleCooldownMax > 0) {
                int fracDone = FP_ONE - (int) ((((long) fpModuleCooldown) << 16) / (long) fpModuleCooldownMax);
                if (fracDone < 0) {
                    fracDone = 0;
                } else if (fracDone > FP_ONE) {
                    fracDone = FP_ONE;
                }
                int barW = ww > 44 ? ww : 44;
                int barH = 8;
                int bx = wx;
                int by = wy + wh - barH - 2;
                int fillW = (int) ((((long) barW) * (long) fracDone) >> 16);
                RebornUiPanel.drawGlossyBar(g, bx, by, barW, barH, fillW, 0, modCol, 0, 235);

                // Remaining cooldown seconds (e.g. "7.5S"), pre-cached -> LITERAL 0 allocs in drawHud bytecode!
                int tenths = (int) ((((long) fpModuleCooldown) * 10L + 32768L) >> 16);
                if (tenths < 1) {
                    tenths = 1;
                } else if (tenths >= CD_TEXT_CACHE.length) {
                    tenths = CD_TEXT_CACHE.length - 1;
                }
                if (tenths != lastCdTenths) {
                    lastCdTenths = tenths;
                    cachedCdText = CD_TEXT_CACHE[tenths];
                }
                int cdScale = 52429; // ~0.80x
                font.fpScale = cdScale;
                int cwTxt = font.getTextWidth(cachedCdText);
                int chTxt = font.getFontHeight();
                font.fpScale = savedScale;
                int tx = wx + ((barW - cwTxt) >> 1);
                int ty = wy + ((wh - chTxt) >> 1) - 3;
                int panelTop = ty - 4;
                RebornUiPanel.drawArcadePanel(g, tx - 4, panelTop, cwTxt + 8, chTxt + 6, 2, modCol, 220, false);
                RebornUiPanel.drawShadowedText(g, font, cachedCdText, tx, ty, hudClip, cdScale, RebornUiPanel.HUD_TEXT_WHITE);
            }
        }

        // 3) Glossy Touch-Clickable Earned Boost Pills (unscaled 92px width, y=safeTop+68..130)
        int safeRight = RebornDisplayAudio.getSafeRight();
        int safeTop = RebornDisplayAudio.getSafeTop();
        int panelW = 92;
        int panelX = BaseScreen.displayWidth - safeRight - panelW - 4;
        int panelY = safeTop + 68;

        int savedScale = font.fpScale;
        int bScale = 45875;
        font.fpScale = bScale;
        int rowH = font.getFontHeight() + 11; // v9 [V-01]: +2px top clearance below 1px accent stripe!
        font.fpScale = savedScale;

        for (int i = 0; i < 3; i++) {
            if (boostTimers[i] <= 0 && boostCharges[i] <= 0) {
                continue;
            }
            int col = BOOST_COLORS[i];
            boolean isActive = boostTimers[i] > 0;
            RebornUiPanel.drawArcadePanel(g, panelX, panelY, panelW, rowH, 2, col, 225, false);
            if (isActive) {
                int effDur = getEffectiveBoostDurationFP(i);
                int frac = effDur > 0 ? (int) ((((long) boostTimers[i]) << 16) / (long) effDur) : 0;
                if (frac > FP_ONE) {
                    frac = FP_ONE;
                }
                int barW = panelW - 8;
                int fw = (int) ((((long) barW) * (long) frac) >> 16);
                RebornUiPanel.drawGlossyBar(g, panelX + 4, panelY + rowH - 5, barW, 3, fw, 0, col, 0, 235);
            }
            String label = isActive ? BOOST_NAMES[i] : BOOST_BADGE_LABELS[i];
            hudClip.x0 = (short) (panelX + 2);
            hudClip.y0 = (short) (panelY + 2);
            hudClip.w = (short) (panelW - 4);
            hudClip.h = (short) (rowH - 4);
            RebornUiPanel.drawShadowedFittedText(g, font, label, panelX + 5, panelY + 5, panelW - 10,
                bScale, RebornUiPanel.HUD_TEXT_WHITE, hudClip);

            // Store live screen rect for PlatformBridge touch-click boost activation!
            boostRectX[i] = panelX;
            boostRectY[i] = panelY;
            boostRectW[i] = panelW;
            boostRectH[i] = rowH;
            boostRectVisible[i] = true;

            panelY += rowH + 3;
        }
        hudClip.x0 = 0;
        hudClip.y0 = 0;
        hudClip.w = (short) BaseScreen.displayWidth;
        hudClip.h = (short) BaseScreen.displayHeight;

        RebornGfx.resetGraphicsState(g);
    }
}
