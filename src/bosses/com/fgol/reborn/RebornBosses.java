package com.fgol.reborn;

import com.fgol.game.BossBridge;
import com.fgol.game.FrontEnd;
import com.fgol.game.GameApp;
import com.fgol.game.GameLogic;
import com.fgol.game.GameObj;
import com.fgol.game.GameScreen;
import com.fgol.game.GfxBridge;
import com.fgol.game.MissionManager;
import com.fgol.game.ObjBlastRadius;
import com.fgol.game.ObjBullet;
import com.fgol.game.ObjCrystal;
import com.fgol.game.ObjInteractive;
import com.fgol.game.ObjPlayer;
import com.fgol.game.ObjRocket;
import com.fgol.game.PlatformBridge;
import com.fgol.game.TiledLevel;
import com.fgol.lib.gfx.ClipRect;
import com.fgol.lib.gui.BitmapFont;
import com.fgol.lib.sys.FixedPoint;
import com.fgol.lib.sys.VecMath;
import com.fgol.platform.graphics.fgolGraphics;
import com.fgol.platform.system.SoundBank;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Vector;

/**
 * Grabatron: REBORN v4 ("ANIMATIONS, SEAMLESS TILES & 3 SAVE SLOTS") — Multi-Part Aerial Rival Duel Boss Engine.
 *
 * Implements all 4 open-sky claw-first aerial boss setpieces with 11 custom HD WebP sprites
 * (including v4 articulated animation frames: Valkyrie ventral Hive-Bay open doors, Icarus
 * rotating cyan rim-light pulse, Nightshade supercharged prism-vein afterburner frame, and
 * Archon dual counter-rotating sacred astrolabe rings), zero-allocation shatter debris bursts,
 * 32-bit TiledLevel.worldToScreenPos overflow guards (MAX_SAFE_SCREEN_TILE_DIST = 24), Shadow
 * Grabbable ObjInteractive satellite proxies, Boss Poise + 4.5s Hyper-Armor, per-projectile
 * multi-hit diminishing scaling, Apex Threat Ranks (APEX-I .. APEX-V), 45ms Hit-Stop,
 * floating damage popups, and glossy RebornUiPanel arcade HUD with 0px overlap:
 *   - Boss 0 (Ch.2): HIVE-CARRIER VALKYRIE (360 HP, 3->4 grabbable Wasp-Drones + animated Hive-Bay)
 *   - Boss 1 (Ch.3): PROJECT ICARUS        (480 HP, 2->3 tethered Aegis Relay Pods + rim pulse & anti-grav ripples)
 *   - Boss 2 (Ch.4): NIGHTSHADE-9          (640 HP, 2 Holographic Mirror-Clones + afterburner ribbons & prism burn)
 *   - Boss 3 (Ch.6): ARCHON-ZERO           (880 HP, 4 Solar-Monolith Shards + dual astrolabe rings & supernova eye)
 */
public final class RebornBosses {

    public static final int BOSS_NONE = -1;
    public static final int BOSS_VALKYRIE = 0;
    public static final int BOSS_ICARUS = 1;
    public static final int BOSS_NIGHTSHADE = 2;
    public static final int BOSS_ARCHON = 3;
    private static final int BOSS_COUNT = 4;

    private static final int FP_ONE = 65536;
    private static final int ANGLE_90 = 4194304;
    private static final int ANGLE_180 = 8388608;
    private static final int ANGLE_FULL = 16777216;
    private static final int ANGLE_MASK = 16777215;

    private static final int SKY_MIN_Y = 1310720;              // 20.0m top sky ceiling
    private static final int MAX_LIFT_STEP = 78643;            // 1.2m smooth obstacle lift cap
    private static final int FACING_HYSTERESIS = 196608;       // 3.0m horizontal deadband
    private static final int PROGRESS_DMG_MULT_CAP = 81920;    // 1.25x max vanilla progress scale

    // Hardcore v3 multi-hit scaling: 0.06s frame-dedup + 100% / 55% / 35% volley scaling within 0.45s
    private static final int PLAYER_DEDUP_IFRAMES = 3932;      // 0.06s
    private static final int PLAYER_VOLLEY_WINDOW = 29491;     // 0.45s
    private static final int BEAM_TICK_COOLDOWN = 19661;       // 0.30s solar beam contact tick

    private static final int BOSS_UID_BASE = -5200;
    private static final int BOSS_UID_MAX = -5100;
    private static final int DMG_RESULT_SHIELD_BLOCKED = -2;
    private static final int RUNSTATE_VERSION_V1 = 1;
    private static final int RUNSTATE_VERSION_V2 = 2;
    private static final int RUNSTATE_VERSION = 3;

    // 45ms tactile Hit-Stop on signature satellite counters, poise breaks & lethal blows
    private static final int HITSTOP_DEFAULT_FP = 2949;        // 0.045s

    // 32-bit TiledLevel.worldToScreenPos overflow guard (prevents 2^32 wrap at >= 256 tiles!)
    private static final int MAX_SAFE_SCREEN_TILE_DIST = 24;

    // 8-slot Zero-Allocation Shatter Debris Shard Pool (Aegis / Mirage / Hive / Archon bursts)
    private static final int MAX_DEBRIS = 8;

    // Satellite pool states (ZERO per-frame heap allocations!)
    private static final int MAX_SATS = 4;
    private static final int SAT_DEAD = 0;
    private static final int SAT_ORBIT = 1;
    private static final int SAT_DIVE_OR_MINE = 2;
    private static final int SAT_STUNNED = 3;
    private static final int SAT_GRABBED = 4;
    private static final int SAT_THROWN = 5;

    // Zero-texture Nightshade Holographic Mirror-Clones
    private static final int MAX_MIRAGES = 2;

    // 8-slot Floating Boss Damage / Event Popup Pool (0..399 for v5 Ult & Apex V bursts!)
    private static final int MAX_POPUPS = 8;
    private static final String[] DMG_POPUP_CACHE = new String[400];
    static {
        for (int i = 0; i < 400; i++) {
            DMG_POPUP_CACHE[i] = i + "!";
        }
    }

    // -------------------------------------------------------------------------
    // Canonical v3 Asset Keys, HUD Strings & Tuning Tables
    // Strictly universal BitmapFont ASCII (zero pipe/quote/lowercase/Unicode)
    // -------------------------------------------------------------------------
    private static final String[] BOSS_ASSET_KEYS = {
        "boss_valkyrie",
        "boss_icarus",
        "boss_nightshade",
        "boss_archon"
    };

    private static final String[] BOSS_SAT_ASSET_KEYS = {
        "boss_drone_valkyrie",
        "boss_relay_pod",
        "",
        "boss_archon_shard"
    };

    // Canonical v7 Nano Banana Pre-Rendered 3D Multi-Frame Sprite Sheet Keys (RebornGfx slots 331..334, 336..338)
    private static final String[] BOSS_SHEET_KEYS = {
        "boss_valkyrie_sheet",   // 2 cols x 4 rows (512x256 cells)
        "boss_icarus_sheet",     // 2 cols x 4 rows (512x256 cells)
        "boss_nightshade_sheet", // 2 cols x 4 rows (512x256 cells)
        "boss_archon_sheet"      // 2 cols x 4 rows (512x256 cells)
    };

    private static final String[] BOSS_SAT_SHEET_KEYS = {
        "boss_drone_valkyrie_sheet", // 2 cols x 2 rows (256x256 cells)
        "boss_relay_pod_sheet",      // 2 cols x 2 rows (256x256 cells)
        "",
        "boss_archon_shard_sheet"    // 2 cols x 2 rows (256x256 cells)
    };

    // Legacy / Single-Frame Fallback & Overlay Keys
    private static final String KEY_VALKYRIE_BAY_OPEN = "boss_valkyrie_bay_open";
    private static final String KEY_ICARUS_PULSE = "boss_icarus_pulse";
    private static final String KEY_NIGHTSHADE_BURN = "boss_nightshade_burn";
    private static final String KEY_ARCHON_RING = "boss_archon_ring";

    // v7 Valkyrie 3D Effect Anchor Offsets (per-mille 0..1000 of RIGHT-facing 512x256 cell)
    private static final int VALK_THRUSTER_X_PM = 195;       // Rear 3D VTOL thruster core glow X
    private static final int VALK_THRUSTER_Y_PM = 550;       // Rear 3D VTOL thruster core glow Y
    private static final int VALK_CHIN_MUZZLE_X_PM = 865;    // 3D chin autocannon barrel tip X
    private static final int VALK_CHIN_MUZZLE_Y_PM = 805;    // 3D chin autocannon barrel tip Y
    private static final int VALK_BAY_X_PM = 490;            // Ventral 3D Hive-Bay tractor launch beam X
    private static final int VALK_BAY_Y_PM = 785;            // Ventral 3D Hive-Bay tractor launch beam Y
    private static final int VALK_BAY_OPEN_DUR_FP = 157286;  // 2.40s total (0.20s F4 open + 2.20s F5 wide-open + 0.25s F4 close)
    private static final int VALK_BAY_HOLD_THRESHOLD_FP = 144179; // 2.20s F5 wide-open hold
    private static final int VALK_BAY_CLOSE_DUR_FP = 16384;  // 0.25s F4 closing animation
    private static final int VALK_TURN_DUR_FP = 27525;       // 0.42s 3D turnaround sweep (F0->F1->F2->F1f->F0f)
    private static final int NIGHT_TURN_DUR_FP = 24904;      // 0.38s 3D barrel-roll turnaround sweep

    private static final String[] PRELOAD_KEYS = {
        "boss_valkyrie_sheet",
        "boss_icarus_sheet",
        "boss_nightshade_sheet",
        "boss_archon_sheet",
        "boss_drone_valkyrie_sheet",
        "boss_relay_pod_sheet",
        "boss_archon_shard_sheet",
        "boss_valkyrie",
        "boss_valkyrie_bay_open",
        "boss_drone_valkyrie",
        "boss_icarus",
        "boss_icarus_pulse",
        "boss_relay_pod",
        "boss_nightshade",
        "boss_nightshade_burn",
        "boss_archon",
        "boss_archon_ring",
        "boss_archon_shard"
    };

    private static final boolean[] BOSS_IS_DIRECTIONAL = {
        true,   // HIVE-CARRIER VALKYRIE: side-profile facing RIGHT
        false,  // PROJECT ICARUS: front-symmetric wide saucer
        true,   // NIGHTSHADE-9: strict flat 2D side-profile facing RIGHT
        false   // ARCHON-ZERO: front-symmetric wide Precursor Sovereign Core
    };

    private static final String[] BOSS_NAMES = {
        "HIVE-CARRIER VALKYRIE",
        "PROJECT ICARUS",
        "NIGHTSHADE-9",
        "ARCHON-ZERO"
    };

    private static final String[] BOSS_WARN_BANNERS = {
        "HIVE-CARRIER VALKYRIE DEPLOYED!",
        "INCOMING RIVAL: PROJECT ICARUS",
        "ARMADA PURGE: NIGHTSHADE-9",
        "FINAL TRIAL: ARCHON-ZERO DESCENDING!"
    };

    private static final String[] BOSS_REMATCH_WARN_BANNERS = {
        "REMATCH: HIVE-CARRIER VALKYRIE!",
        "REMATCH: PROJECT ICARUS!",
        "REMATCH: NIGHTSHADE-9!",
        "REMATCH: ARCHON-ZERO!"
    };

    private static final String[] BOSS_EDGE_LEFT = {
        "VALKYRIE",
        "ICARUS",
        "NIGHTSHADE",
        "ARCHON"
    };

    private static final String[] BOSS_EDGE_RIGHT = {
        "VALKYRIE",
        "ICARUS",
        "NIGHTSHADE",
        "ARCHON"
    };

    private static final String[] BOSS_SHATTER_CALLOUTS = {
        "CARAPACE CRACKED!",
        "AEGIS SHATTERED!",
        "MIRAGE CRASHED!",
        "PHALANX BREACHED!"
    };

    private static final String[] BOSS_DEFEAT_CALLOUTS = {
        "VALKYRIE CARRIER DOWN!",
        "ICARUS DISABLED!",
        "NIGHTSHADE PURGED!",
        "SOLARIS-0 BLUEPRINT UNLOCKED!"
    };

    private static final String[][] APEX_BASE_TITLES = {
        {"HIVE-CARRIER VALKYRIE", "VALKYRIE [APEX-I]", "VALKYRIE [APEX-II]", "VALKYRIE [APEX-III]", "VALKYRIE [APEX-IV]", "VALKYRIE [APEX-V]"},
        {"PROJECT ICARUS", "ICARUS [APEX-I]", "ICARUS [APEX-II]", "ICARUS [APEX-III]", "ICARUS [APEX-IV]", "ICARUS [APEX-V]"},
        {"NIGHTSHADE-9", "NIGHTSHADE [APEX-I]", "NIGHTSHADE [APEX-II]", "NIGHTSHADE [APEX-III]", "NIGHTSHADE [APEX-IV]", "NIGHTSHADE [APEX-V]"},
        {"ARCHON-ZERO", "ARCHON [APEX-I]", "ARCHON [APEX-II]", "ARCHON [APEX-III]", "ARCHON [APEX-IV]", "ARCHON [APEX-V]"}
    };

    private static final String[] REMATCH_BASE_TITLES = {
        "VALKYRIE [REMATCH]",
        "ICARUS [REMATCH]",
        "NIGHTSHADE [REMATCH]",
        "ARCHON [REMATCH]"
    };

    private static final String STR_ARCHON_REMATCH_DOWN = "ARCHON-ZERO DEFEATED!";
    private static final String STR_REFLECT_HIT = "REFLECT HIT!";
    private static final String STR_SHIELDED = "AEGIS SHIELDED!";
    private static final String STR_TELEGRAPH_BROKEN = "TELEGRAPH BROKEN!";
    private static final String STR_DISRUPTED = "DISRUPTED!";
    private static final String STR_GRAV_LOCKED = "GRAV-LOCKED!";
    private static final String STR_DRONE_CAPTURED = "DRONE CAPTURED!";
    private static final String STR_HIVE_OVERLOAD = "HIVE OVERLOAD!";
    private static final String STR_TETHER_SNAPPED = "TETHER SNAPPED!";
    private static final String STR_AEGIS_SHATTERED = "AEGIS SHATTERED!";
    private static final String STR_DECOY_SHATTERED = "DECOY SHATTERED!";
    private static final String STR_TARGET_REVEALED = "TARGET REVEALED!";
    private static final String STR_MIRAGE_CRASHED = "MIRAGE CRASHED!";
    private static final String STR_SHARD_RIPPED = "SHARD RIPPED!";
    private static final String STR_PHALANX_BLOCKED = "PHALANX BLOCKED - USE SHARDS!";
    private static final String STR_PHALANX_BREACHED = "PHALANX BREACHED!";
    private static final String STR_MONOLITH_SHATTER = "MONOLITH SHATTER!";
    private static final String STR_STAGGER_BREAK = "STAGGER BREAK!";
    private static final String STR_HYPER_ARMOR = "UNSTOPPABLE!";
    private static final String STR_BOSS_REGEN = "LOCKDOWN REGEN!";

    private static final String STR_POP_OVERLOAD = "OVERLOAD!";
    private static final String STR_POP_SHATTER = "SHATTER!";
    private static final String STR_POP_CRASH = "MIRAGE BREAK!";
    private static final String STR_POP_DECOY = "DECOY!";
    private static final String STR_POP_BREACH = "BREACH!";
    private static final String STR_POP_STAGGER = "STAGGER!";
    private static final String STR_POP_BLOCKED = "BLOCKED";

    private static final String STR_HUD_VALK_P2 = "VALKYRIE [HIVE SURGE]";
    private static final String STR_HUD_VALK_STAGGER = "VALKYRIE [BAY OVERLOAD!]";
    private static final String STR_HUD_ICARUS_P1_1 = "ICARUS [AEGIS: 1 POD]";
    private static final String STR_HUD_ICARUS_P1_2 = "ICARUS [AEGIS: 2 PODS]";
    private static final String STR_HUD_ICARUS_P2_3 = "ICARUS [AEGIS: 3 PODS]";
    private static final String STR_HUD_ICARUS_BROKEN = "ICARUS [AEGIS BROKEN!]";
    private static final String STR_HUD_NIGHT_MIRAGE = "NIGHTSHADE-9 [PRISM MIRAGE]";
    private static final String STR_HUD_NIGHT_EXPOSED = "NIGHTSHADE-9 [MIRAGE BROKEN!]";
    private static final String STR_HUD_ARCHON_P1 = "ARCHON-ZERO [P1: ORBITAL]";
    private static final String STR_HUD_ARCHON_P2 = "ARCHON-ZERO [P2: PHALANX]";
    private static final String STR_HUD_ARCHON_P3 = "ARCHON-ZERO [P3: ECLIPSE]";

    // Hardcore v3 Boss Curves (#138 & PLAYTEST_HARDCORE_CHALLENGE.md)
    private static final int[] BOSS_MAX_HP = {360, 480, 640, 880};
    private static final int[] BOSS_POISE_MAX = {100, 115, 130, 160};
    private static final int BOSS_HYPER_ARMOR_DUR = 294912;                             // 4.5s unstoppable hyper-armor
    private static final int[] BOSS_CRUISE_SPEED_FP = {2883584, 3538944, 4194304, 4456448}; // 44, 54, 64, 68 m/s fixed!
    private static final int[] BOSS_HIT_IFRAMES = {14418, 13107, 13107, 11796};         // 0.22s, 0.20s, 0.20s, 0.18s
    private static final int[] BOSS_ATTACK_CYCLE = {163840, 144179, 134349, 127795};    // 2.50s, 2.20s, 2.05s, 1.95s
    private static final int[] BOSS_TELEGRAPH_DUR = {55706, 45875, 52429, 49152};       // 0.85s, 0.70s, 0.80s, 0.75s
    private static final int[] BOSS_BOLT_DMG_HP = {11, 15, 18, 22};
    private static final int[] BOSS_MISSILE_DMG_HP = {34, 44, 54, 66};
    private static final int ARCHON_BEAM_DMG_HP = 30;
    private static final int ARCHON_BEAM_TELEGRAPH = 68813;                             // 1.05s laser warning
    private static final int ARCHON_BEAM_DURATION = 111411;                             // 1.70s P2 dual scissor sweep
    private static final int ARCHON_BEAM_P3_DURATION = 75366;                           // 1.15s P3 fast lance sweep
    private static final int[] BOSS_SHATTER_BONUS = {10, 12, 12, 16};
    private static final int[] BOSS_SAT_COUNTER_DMG = {36, 38, 34, 40};                 // Drone/Pod/Mirage/Shard counter!
    private static final int[] BOSS_SAT_COUNTER_POISE = {75, 80, 85, 90};
    private static final int[] BOSS_SHATTER_STAGGER = {144179, 131072, 131072, 144179}; // 2.2s, 2.0s, 2.0s, 2.2s
    private static final int[] BOSS_SCORE_BONUS = {8000, 14000, 22000, 40000};
    // v6 Auto-Homing Boss Crystal Shower counts (Blue = +250 CR each: 1000 / 1250 / 1500 / 2000 CR!)
    private static final int[] BOSS_HOMING_BLUE_CRYSTALS = {4, 5, 6, 8};

    // Apex Threat Rank scaling tables (Rank 0 = Campaign base, Ranks 1..5 = APEX-I .. APEX-V)
    private static final int[] APEX_HP_MULT_PERC = {100, 125, 150, 175, 200, 220};
    private static final int[] APEX_DMG_MULT_PERC = {100, 112, 125, 138, 152, 165};
    private static final int[] APEX_SPEED_MULT_PERC = {100, 105, 110, 114, 118, 122};
    private static final int[] APEX_CADENCE_MULT_PERC = {100, 92, 86, 80, 75, 70};
    private static final int[] APEX_POISE_MULT_PERC = {100, 115, 130, 145, 160, 175};

    // Synced 1:1 v5 Ship Special Module (Ult) Boss Caps, Poise Shock & Apex Rematch Scaling
    // (V5_ECONOMY_COMBAT_OVERHAUL.md §2.3B & §5.2; universal <= 22% bossMaxHp anti-oneshot clamp!)
    public static final int[] SHIP_MODULE_BOSS_CAPS = {56, 68, 84, 112, 144, 184};
    public static final int[] MODULE_BOSS_POISE = {45, 55, 50, 65, 65, 95};
    private static final int[] APEX_ULT_SCALE_PERC = {100, 118, 136, 154, 172, 190};
    private static final int[] REFLECT_TIER_DMG = {18, 24, 28, 32, 36, 42};

    // World visual sizes (16.16 FP metres) & exact v3 WebP solid-alpha ellipses (hitbox_bounds.json #145)
    private static final int[] BOSS_WORLD_W = {950272, 865075, 930611, 1153434};        // 14.5m, 13.2m, 14.2m, 17.6m
    private static final int[] BOSS_WORLD_H = {475136, 432538, 465306, 576717};         // 7.25m, 6.6m, 7.1m, 8.8m
    private static final int[] BOSS_HIT_HALF_W = {405536, 369955, 392129, 493273};      // 6.19m, 5.65m, 5.98m, 7.53m
    private static final int[] BOSS_HIT_HALF_H = {142578, 175651, 129595, 210367};      // 2.18m, 2.68m, 1.98m, 3.21m
    private static final int[] BOSS_SKY_CLEARANCE = {557056, 557056, 589824, 655360};   // 8.5m, 8.5m, 9.0m, 10.0m

    // Satellite visual sizes (1:1 256x256 POT WebPs) & grab/hit radii
    private static final int[] SAT_WORLD_SIZE = {222822, 209715, 0, 249037};            // 3.4m Drone, 3.2m Pod, 3.8m Shard
    private static final int SAT_HIT_RADIUS = 131072;                                   // 2.0m satellite collision radius

    // Fixed fair boss bolt speeds in FP m/s (immune to vanilla 2.0x fpDifficulty scaling, P1-08)
    private static final int[] BOSS_BOLT_SPEED_FP = {4980736, 5505024, 6553600, 6029312}; // 76, 84, 100, 92 m/s
    private static final int BOSS_BOLT_LIFETIME_FP = 163840;                            // 2.5s clean air lifetime
    private static final int ARCHON_BEAM_HIT_RADIUS_FP = 144179;                        // 2.20m (0.8m beam + 1.4m ship)
    private static final int ARCHON_BEAM_VIS_HALF_M_FP = 52429;                         // 0.80m visual beam half-width

    // Faction HUD & aura ARGB colors (always 0xAARRGGBB per RENDER_AUDIT.md)
    private static final int[] BOSS_BAR_COLORS = {0xFFFF6A28, 0xFF3FA8FF, 0xFFB84BFF, 0xFFFFD25A};
    private static final int[] BOSS_BORDER_COLORS = {0xEEFF5533, 0xEE4DA6FF, 0xEED048FF, 0xEEFFD25A};
    private static final int[] BOSS_TITLE_COLORS = {0xFFFFC890, 0xFFB8E8FF, 0xFFE8B8FF, 0xFFFFEAA0};

    private static final int[] SPAWN_SLOTS_RIGHT = {80, 20, 70, 30, 60, 40, 50};
    private static final int[] SPAWN_SLOTS_LEFT = {20, 80, 30, 70, 40, 60, 50};

    // -------------------------------------------------------------------------
    // Active Boss Encounter State
    // -------------------------------------------------------------------------
    private static int activeBossId = BOSS_NONE;
    private static boolean activeIsRematch = false;
    private static int activeApexRank = 0; // 0 = story, 1..5 = APEX-I..V
    private static int pendingBossId = BOSS_NONE;
    private static boolean pendingIsRematch = false;
    private static int fpPendingRetryTimer = 0;

    private static final int[] bossPos = new int[2];
    private static final int[] bossVel = new int[2];
    private static int bossDesiredY = SKY_MIN_Y;
    private static int bossHp = 0;
    private static int bossMaxHp = 360;
    private static int bossPhase = 1;           // 1..3
    private static boolean reportedHalfOrP2 = false;
    private static boolean reportedP3 = false;

    // Hardcore Poise & Hyper-Armor state
    private static int bossPoise = 0;
    private static int bossPoiseMax = 100;
    private static int fpPoiseDecayDelay = 0;
    private static int fpHyperArmorTimer = 0;

    private static int bossRot = 0;
    private static int bossBankFP = 0;
    private static boolean bossFacingRight = true;
    private static boolean bossFlankRight = true;
    private static boolean bossDying = false;
    private static boolean defeatCommitted = false;

    // Defense / Stagger / Vulnerability / Status Effects
    private static boolean defenseActive = false;
    private static int fpDefenseTimer = 0;
    private static int fpDefenseCycleTimer = 0;
    private static int fpShieldRebuildTimer = 0;         // Icarus post-break pod rebuild / Valkyrie bay timer
    private static boolean pendingArchonBarrier = false; // Deferred barrier if Archon phases while staggered (P2-06)
    private static int fpStaggerTimer = 0;
    private static boolean staggerVulnBoost = false;     // 1.35x vuln on true poise/overload/mirage stagger
    private static int fpGravitySlowTimer = 0;           // 35% movement slow for 3.0s from Gravity Well
    private static int fpHitIFrames = 0;
    private static int fpHitFlash = 0;
    private static int fpSlamCooldown = 0;
    private static int fpEmptyLashCooldown = 0;
    private static int fpBumpCooldown = 0;
    private static int fpShieldMsgCooldown = 0;
    private static int fpShieldClangSfxCd = 0;           // 150ms anti-spam cooldown on Icarus shield clang
    private static int fpHitSfxCd = 0;                   // 80ms anti-stacking cooldown on hit impact SFX
    private static boolean pendingDefeatScoreSfx = false;
    private static int fpRepositionCooldown = 0;
    private static int fpUndergroundTimer = 0;
    private static int fpRegenAccumTimer = 0;
    private static int fpDyingTimer = 0;
    private static int fpDyingBurstTimer = 0;
    private static int fpTrailTimer = 0;
    private static int fpDmgFxTimer = 0;                 // Progressive hull wear VFX throttle
    private static int fpStaggerSparkTimer = 0;
    private static int fpBobPhase = 0;
    private static int fpAuraRot = 0;
    private static int fpHudPulsePhase = 0;
    private static int fpTrailRatio = FP_ONE;
    private static int vfxClockMs = 0;

    // 45ms Hit-Stop & Procedural VFX Timers
    private static int fpHitStopTimer = 0;
    private static boolean hitStopHookedThisFrame = false;
    private static int fpShockwaveTimer = 0;
    private static int shockwaveColor = 0xEEFFFFFF;
    private static int fpBayFlareTimer = 0;              // Valkyrie ventral Hive-Bay launch cone

    // v4+v7 Pre-Rendered 3D Sprite-Sheet Animation State (ZERO per-frame heap allocations!)
    private static int bossSmoothVx = 0;                 // Smoothed horizontal velocity for 3D saucer bank / Archon yaw
    private static int fpBossTurnTimer = 0;              // Smooth 3D turnaround countdown (Valkyrie 0.42s, Nightshade 0.38s)
    private static int fpBossTurnDur = VALK_TURN_DUR_FP; // Active turnaround duration
    private static boolean turnFromFacingRight = true;   // Pre-flip facing side for 5-step F0->F1->F2->F1f->F0f sweep
    private static int fpBayOpenTimer = 0;               // Valkyrie ventral Hive-Bay open doors timer (2.40s: 0.20s F4 + 2.20s F5)
    private static int fpBayCloseTimer = 0;              // Valkyrie ventral Hive-Bay closing transition (0.25s F4 -> F0)
    private static int fpValkFireFrameTimer = 0;         // Valkyrie 3D F6 firing frame hold (0.28s)
    private static int fpValkTurretAngle = 0;            // Valkyrie chin aim angle for sweeping red target laser
    private static int fpValkMuzzleFlashTimer = 0;       // Valkyrie chin autocannon fire muzzle flash (0.18s)
    private static int fpValkHitRecoilX = 0;             // Valkyrie sharp visual hit-recoil kickback X (16.16 px)
    private static int fpValkHitRecoilY = 0;             // Valkyrie sharp visual hit-recoil kickback Y (16.16 px)
    private static int fpValkP2SmokeTimer = 0;           // Valkyrie Phase 2 (<50% HP) smoke & spark damage timer
    private static int fpIcarusPulsePhase = 0;           // Icarus rotating cyan rim-light pulse phase
    private static int fpAntiGravRipplePhase = 0;        // Icarus downward ventral anti-grav ripple phase [0..65535]
    private static int fpMirageFadeFP = 0;               // Nightshade smooth 0.30s clone materialization [0..FP_ONE]
    private static int fpArchonRingOuterRot = 0;         // Archon outer golden astrolabe ring (CW)
    private static int fpArchonRingInnerRot = 0;         // Archon inner turquoise astrolabe ring (CCW)
    // Zero-alloc scratch outputs for selectBoss3DFrameAndFlip(): [0]=frameIdx [0..7], [1]=flipX (0/1), [2]=suppress2DRot (0/1)
    private static final int[] bossFrameOut = new int[3];

    // 8-Slot Shatter Debris Burst Pool (ZERO per-frame heap allocations!)
    private static final int[] debrisX = new int[MAX_DEBRIS];
    private static final int[] debrisY = new int[MAX_DEBRIS];
    private static final int[] debrisVx = new int[MAX_DEBRIS];
    private static final int[] debrisVy = new int[MAX_DEBRIS];
    private static final int[] debrisRot = new int[MAX_DEBRIS];
    private static final int[] debrisTimer = new int[MAX_DEBRIS];
    private static final int[] debrisMaxTimer = new int[MAX_DEBRIS];
    private static final int[] debrisColor = new int[MAX_DEBRIS];
    private static int debrisCursor = 0;

    // Static scratch buffers for zero-allocation Nightshade mirage slot calculation
    private static final int[] mirageSlotX = new int[3];
    private static final int[] mirageSlotY = new int[3];

    // Attack & Archon Sweeping Single/Dual Scissor Solar Beam state
    private static int fpAttackTimer = 0;
    private static int fpTelegraphTimer = 0;
    private static int fpTelegraphMax = 49152;
    private static int nextAttackKind = 0;               // 0=missiles, 1=bolts, 2=Archon solar beam
    private static int attackIndex = 0;
    private static boolean beamActive = false;
    private static boolean beamDualMode = false;         // True in Archon Phase 2 Dual Scissor Beams!
    private static int fpBeamTimer = 0;
    private static int fpBeamAngle = ANGLE_90;
    private static int fpBeamSweepSpeed = 0;
    private static int fpBeamAngle2 = ANGLE_90;
    private static int fpBeamSweepSpeed2 = 0;
    private static int fpBeamSparkTimer = 0;
    private static int fpBeamTickCd = 0;
    private static final int[] beamEndPos = new int[2];
    private static final int[] beamEndPos2 = new int[2];
    private static final int[] telegraphAimEnd = new int[2];

    // Nightshade Mirage & Decoy Neural-Feedback state (ZERO extra textures!)
    private static int fpDashTimer = 0;
    private static boolean mirageSwapDone = false;
    private static final boolean[] mirageActive = new boolean[MAX_MIRAGES];
    private static final int[] mirageX = new int[MAX_MIRAGES];
    private static final int[] mirageY = new int[MAX_MIRAGES];
    private static final int[] mirageTargetX = new int[MAX_MIRAGES];
    private static final int[] mirageTargetY = new int[MAX_MIRAGES];
    private static final int[] mirageShotTimer = new int[MAX_MIRAGES];
    private static int fpFeedbackArcTimer = 0;
    private static int feedbackSrcX = 0;
    private static int feedbackSrcY = 0;
    private static int fpRevealReticleTimer = 0;

    // Multi-Part Orbiting & Grabbable Satellite Pool (MAX_SATS = 4, ZERO allocations!)
    private static final int[] satState = new int[MAX_SATS];
    private static final int[] satX = new int[MAX_SATS];
    private static final int[] satY = new int[MAX_SATS];
    private static final int[] satVx = new int[MAX_SATS];
    private static final int[] satVy = new int[MAX_SATS];
    private static final int[] satRot = new int[MAX_SATS];
    private static final int[] satOrbitAngle = new int[MAX_SATS];
    private static final int[] satTimer = new int[MAX_SATS];
    private static final int[] satAttackTimer = new int[MAX_SATS];
    private static final int[] satHp = new int[MAX_SATS];
    private static final GameObj[] satProxy = new GameObj[MAX_SATS];
    private static int fpSatRespawnTimer = 0;
    private static int fpSatTrailFxTimer = 0;
    private static int fpTetherSnapFxTimer = 0;
    private static int snapSrcX = 0;
    private static int snapSrcY = 0;
    private static int snapDstX = 0;
    private static int snapDstY = 0;

    // Mid-boss heal cap timer (max 1 health orb per 20s, 0 on Apex IV+)
    private static int fpMidBossHealCooldown = 0;
    private static int fpPowerupScanTimer = 0;

    // Hardcore Per-Projectile Multi-Hit Diminishing Scaling (replaces 0.38s blank i-frames!)
    private static int fpPlayerDedupIFrames = 0;
    private static int fpPlayerVolleyWindow = 0;
    private static int playerVolleyHitCount = 0;

    private static final int MAX_BOSS_BULLETS = 32;
    private static final int[] bossBulletUids = new int[MAX_BOSS_BULLETS];
    private static final int[] bossBulletOwner = new int[MAX_BOSS_BULLETS];
    private static final int[] bossBulletCustomDmg = new int[MAX_BOSS_BULLETS];
    private static int bossBulletCursor = 0;

    // Per-cast Tactical Module damage cap, 1x-per-cast Poise/Shatter & Crater callback i-frame bypass
    private static int lastModuleCastId = -1;
    private static int lastModuleCastDmgDealt = 0;
    private static boolean lastModuleCastPoiseApplied = false;
    private static boolean lastModuleCastCounterApplied = false;
    private static boolean lastModuleCastShatterApplied = false;
    private static boolean allowClawBonusBypassIFrames = false;
    private static int fpLastModuleCastAge = 0;
    private static int fpLastFlakRegAge = 0;
    private static int syntheticFlakCastSeq = 100000;

    // v9 Underground Pause HP Snapshot (pauses boss cleanly instead of 100%-resetting HP!)
    private static int pausedBossId = BOSS_NONE;
    private static boolean pausedBossIsRematch = false;
    private static int pausedBossApexRank = 0;
    private static int pausedBossHp = 0;
    private static int pausedBossMaxHp = 0;
    private static int pausedBossPhase = 1;
    private static boolean pausedReportedHalf = false;
    private static boolean pausedReportedP3 = false;

    // Player-thrown & module-flung object tracker (100% validated player-originated damage)
    private static final int MAX_THROWN_TRACK = 12;
    private static GameObj lastPlayerGrabbedObj = null;
    private static final GameObj[] thrownObjs = new GameObj[MAX_THROWN_TRACK];
    private static final int[] thrownTimers = new int[MAX_THROWN_TRACK];
    private static final boolean[] thrownFromModule = new boolean[MAX_THROWN_TRACK];
    private static final int[] thrownModuleCastId = new int[MAX_THROWN_TRACK];
    private static int thrownCursor = 0;

    // 8-Slot Floating Boss Damage / Event Popup Pool
    private static final int[] popWorldX = new int[MAX_POPUPS];
    private static final int[] popWorldY = new int[MAX_POPUPS];
    private static final int[] popTimer = new int[MAX_POPUPS];
    private static final int[] popColor = new int[MAX_POPUPS];
    private static final String[] popText = new String[MAX_POPUPS];
    private static int popCursor = 0;

    // Post-defeat aerial explosion chain
    private static int chainBurstCount = 0;
    private static int fpChainBurstTimer = 0;
    private static final int[] chainBurstPos = new int[2];

    // Scratch buffers (ZERO per-frame allocations!)
    private static final int[] tempPos = new int[2];
    private static final int[] tempPos2 = new int[2];
    private static final int[] muzzlePos = new int[2];
    private static final int[] tempDir = new int[2];
    private static final int[] tempRotDir = new int[2];
    private static final int[] tempScreen = new int[2];
    private static final int[] tempScreen2 = new int[2];
    private static final int[] tempScreen3 = new int[2];
    private static final int[] valkPt = new int[2];
    private static final int[] valkPt2 = new int[2];
    private static final int[] tempScaleIn = new int[2];
    private static final int[] tempScaleOut = new int[2];
    private static final ClipRect hudClip = new ClipRect(0, 0, 480, 320);

    private RebornBosses() {
    }

    // =========================================================================
    // PUBLIC QUERIES, HIT-STOP & CAMPAIGN / SHIP API (LOCKED v2 + v3)
    // =========================================================================

    public static void reset() {
        clearAllSatellitesAndMirages();
        activeBossId = BOSS_NONE;
        activeIsRematch = false;
        activeApexRank = 0;
        pausedBossId = BOSS_NONE;
        pausedBossHp = 0;
        pendingBossId = BOSS_NONE;
        pendingIsRematch = false;
        fpPendingRetryTimer = 0;

        bossPos[0] = 0;
        bossPos[1] = 0;
        bossVel[0] = 0;
        bossVel[1] = 0;
        bossDesiredY = SKY_MIN_Y;
        bossHp = 0;
        bossMaxHp = BOSS_MAX_HP[0];
        bossPhase = 1;
        reportedHalfOrP2 = false;
        reportedP3 = false;

        bossPoise = 0;
        bossPoiseMax = BOSS_POISE_MAX[0];
        fpPoiseDecayDelay = 0;
        fpHyperArmorTimer = 0;

        bossRot = 0;
        bossBankFP = 0;
        bossFacingRight = true;
        bossFlankRight = true;
        bossDying = false;
        defeatCommitted = false;

        defenseActive = false;
        fpDefenseTimer = 0;
        fpDefenseCycleTimer = 0;
        fpShieldRebuildTimer = 0;
        pendingArchonBarrier = false;
        fpStaggerTimer = 0;
        staggerVulnBoost = false;
        fpGravitySlowTimer = 0;
        fpHitIFrames = 0;
        fpHitFlash = 0;
        fpSlamCooldown = 0;
        fpEmptyLashCooldown = 0;
        fpBumpCooldown = 0;
        fpShieldMsgCooldown = 0;
        fpShieldClangSfxCd = 0;
        fpHitSfxCd = 0;
        pendingDefeatScoreSfx = false;
        fpRepositionCooldown = 0;
        fpUndergroundTimer = 0;
        fpRegenAccumTimer = 0;
        fpDyingTimer = 0;
        fpDyingBurstTimer = 0;
        fpTrailTimer = 0;
        fpDmgFxTimer = 0;
        fpStaggerSparkTimer = 0;
        fpBobPhase = 0;
        fpAuraRot = 0;
        fpHudPulsePhase = 0;
        fpTrailRatio = FP_ONE;
        vfxClockMs = 0;

        fpHitStopTimer = 0;
        hitStopHookedThisFrame = false;
        fpShockwaveTimer = 0;
        fpBayFlareTimer = 0;
        bossSmoothVx = 0;
        fpBossTurnTimer = 0;
        fpBossTurnDur = VALK_TURN_DUR_FP;
        turnFromFacingRight = true;
        fpBayOpenTimer = 0;
        fpBayCloseTimer = 0;
        fpValkFireFrameTimer = 0;
        fpValkTurretAngle = 0;
        fpValkMuzzleFlashTimer = 0;
        fpValkHitRecoilX = 0;
        fpValkHitRecoilY = 0;
        fpValkP2SmokeTimer = 0;
        fpIcarusPulsePhase = 0;
        fpAntiGravRipplePhase = 0;
        fpMirageFadeFP = 0;
        fpArchonRingOuterRot = 0;
        fpArchonRingInnerRot = 0;
        clearDebrisShards();

        fpAttackTimer = 0;
        fpTelegraphTimer = 0;
        fpTelegraphMax = 49152;
        nextAttackKind = 0;
        attackIndex = 0;
        beamActive = false;
        beamDualMode = false;
        fpBeamTimer = 0;
        fpBeamAngle = ANGLE_90;
        fpBeamSweepSpeed = 0;
        fpBeamAngle2 = ANGLE_90;
        fpBeamSweepSpeed2 = 0;
        fpBeamSparkTimer = 0;
        fpBeamTickCd = 0;
        fpDashTimer = 0;

        fpMidBossHealCooldown = 0;
        fpPowerupScanTimer = 0;
        fpPlayerDedupIFrames = 0;
        fpPlayerVolleyWindow = 0;
        playerVolleyHitCount = 0;
        for (int i = 0; i < MAX_BOSS_BULLETS; i++) {
            bossBulletUids[i] = -1;
            bossBulletOwner[i] = BOSS_NONE;
            bossBulletCustomDmg[i] = 0;
        }
        bossBulletCursor = 0;

        lastModuleCastId = -1;
        lastModuleCastDmgDealt = 0;
        lastModuleCastPoiseApplied = false;
        lastModuleCastCounterApplied = false;
        lastModuleCastShatterApplied = false;
        allowClawBonusBypassIFrames = false;
        fpLastModuleCastAge = 0;
        fpLastFlakRegAge = 0;
        pausedBossId = BOSS_NONE;
        pausedBossIsRematch = false;
        pausedBossApexRank = 0;
        pausedBossHp = 0;
        pausedBossMaxHp = 0;
        pausedBossPhase = 1;
        pausedReportedHalf = false;
        pausedReportedP3 = false;

        lastPlayerGrabbedObj = null;
        for (int i = 0; i < MAX_THROWN_TRACK; i++) {
            thrownObjs[i] = null;
            thrownTimers[i] = 0;
            thrownFromModule[i] = false;
            thrownModuleCastId[i] = -1;
        }
        thrownCursor = 0;

        for (int i = 0; i < MAX_POPUPS; i++) {
            popTimer[i] = 0;
            popText[i] = null;
        }
        popCursor = 0;

        chainBurstCount = 0;
        fpChainBurstTimer = 0;

        RebornGfx.preload(PRELOAD_KEYS);
        RebornNpcWorld.reset();
    }

    /**
     * Locked v3 API: scales world delta-time during 45ms tactile Hit-Stop on
     * signature satellite counters, poise breaks, and lethal boss impacts.
     * Never returns 0 (minimum 1) so GameLogic.fpInvDeltaTime never divides by zero.
     */
    public static int scaleGameDtForHitStop(int dt) {
        hitStopHookedThisFrame = true;
        if (fpHitStopTimer <= 0 || dt <= 0) {
            return dt;
        }
        fpHitStopTimer = (fpHitStopTimer > dt) ? (fpHitStopTimer - dt) : 0;
        int slowed = dt >> 3;
        return slowed > 1 ? slowed : 1;
    }

    private static void triggerHitStop(int fpDur) {
        if (fpDur > fpHitStopTimer) {
            fpHitStopTimer = fpDur;
        }
    }

    public static boolean isBossActive() {
        return activeBossId != BOSS_NONE;
    }

    public static boolean isBossPending() {
        return pendingBossId != BOSS_NONE;
    }

    public static int getPendingBossId() {
        return pendingBossId;
    }

    public static int getActiveBossId() {
        return activeBossId;
    }

    public static int getActiveApexRank() {
        return activeApexRank;
    }

    public static boolean isActiveBossRematch() {
        return activeBossId != BOSS_NONE && activeIsRematch;
    }

    public static String getSpawnWarnBanner(int bossId, boolean isRematch) {
        if (bossId < 0 || bossId >= BOSS_COUNT) {
            return "";
        }
        return isRematch ? BOSS_REMATCH_WARN_BANNERS[bossId] : BOSS_WARN_BANNERS[bossId];
    }

    public static String getActiveBossName() {
        if (activeBossId < 0 || activeBossId >= BOSS_COUNT) {
            return "";
        }
        return BOSS_NAMES[activeBossId];
    }

    public static int[] getActiveBossPos() {
        if (activeBossId == BOSS_NONE || bossDying || bossHp <= 0) {
            return null;
        }
        return bossPos;
    }

    public static int getActiveBossHpRatioFP() {
        if (activeBossId == BOSS_NONE || bossDying || bossHp <= 0 || bossMaxHp <= 0) {
            return 0;
        }
        return (int) ((((long) bossHp) << 16) / (long) bossMaxHp);
    }

    public static boolean isPlayerInOpenSky() {
        ObjPlayer player = GameLogic.player;
        if (player == null) {
            return false;
        }
        MissionManager mm = MissionManager.get();
        if (mm != null && mm.currentPlace == 12) {
            return false;
        }
        int tileX = player.fpPos[0] >> 20;
        int tileY = player.fpPos[1] >> 20;
        if (tileX >= 985 && tileY >= 16) {
            return false;
        }
        return BossBridge.hasOpenSkyAbove(player.fpPos[0], player.fpPos[1]);
    }

    public static boolean summonChapterBoss(int bossId) {
        return summonChapterBoss(bossId, CampaignManager.isCampaignComplete());
    }

    public static boolean summonChapterBoss(int bossId, boolean isRematch) {
        if (bossId < 0 || bossId >= BOSS_COUNT) {
            return false;
        }
        GameLogic game = GameScreen.game;
        if (game == null || game.gameState != 2) {
            return false;
        }
        if (activeBossId == bossId) {
            return true;
        }
        if (activeBossId != BOSS_NONE) {
            return false;
        }
        if (isRematch && !CampaignManager.isCampaignComplete()
                && !RebornOps.canTriggerIntraRematch(bossId)) {
            return false;
        }
        if (trySpawnBossNow(game, bossId, isRematch)) {
            pendingBossId = BOSS_NONE;
            pendingIsRematch = false;
            fpPendingRetryTimer = 0;
            return true;
        }
        pendingBossId = bossId;
        pendingIsRematch = isRematch;
        fpPendingRetryTimer = 32768;
        return true;
    }

    public static void cancelPendingBoss() {
        pendingBossId = BOSS_NONE;
        pendingIsRematch = false;
        fpPendingRetryTimer = 0;
    }

    /**
     * P0-V2-01: Commits any mid-death boss defeat BEFORE CampaignManager serializes
     * rematch masks, cooldowns, and ship runstate — silently skipping pause-time audio,
     * VFX, and ObjCrystal world spawns, and clearing any shadow satellite proxies!
     */
    public static void flushDyingBossBeforeSave() {
        BossBridge.clearAllSatelliteProxies();
        for (int i = 0; i < MAX_SATS; i++) {
            if (satProxy[i] != null) {
                satProxy[i] = null;
                if (satState[i] == SAT_GRABBED || satState[i] == SAT_THROWN) {
                    satState[i] = SAT_ORBIT;
                }
            }
        }
        if (activeBossId != BOSS_NONE && (bossDying || bossHp <= 0) && !defeatCommitted) {
            finishBossDefeat(true);
        }
    }

    /**
     * Serializes active/pending boss duel state for Continue Game persistence (P0-03).
     * NEVER serializes shadow satellite proxies (clears proxies cleanly; satellites regenerate on load).
     */
    public static void saveRunState(DataOutputStream out) throws IOException {
        if (out == null) {
            return;
        }
        flushDyingBossBeforeSave();
        out.writeInt(RUNSTATE_VERSION);
        out.writeInt(activeBossId);
        out.writeBoolean(activeIsRematch);
        out.writeInt(activeApexRank);
        out.writeInt(pendingBossId);
        out.writeBoolean(pendingIsRematch);
        out.writeInt(bossPos[0]);
        out.writeInt(bossPos[1]);
        out.writeInt(bossVel[0]);
        out.writeInt(bossVel[1]);
        out.writeInt(bossDesiredY);
        out.writeInt(bossHp);
        out.writeInt(bossMaxHp);
        out.writeInt(bossPhase);
        out.writeBoolean(reportedHalfOrP2);
        out.writeBoolean(reportedP3);
        out.writeBoolean(defenseActive);
        out.writeInt(fpDefenseTimer);
        out.writeInt(fpDefenseCycleTimer);
        out.writeBoolean(pendingArchonBarrier);
        out.writeInt(fpStaggerTimer);
        out.writeBoolean(staggerVulnBoost);
        out.writeInt(fpGravitySlowTimer);
        out.writeInt(fpAttackTimer);
        out.writeInt(attackIndex);
        out.writeBoolean(bossFacingRight);
        out.writeBoolean(bossFlankRight);
        out.writeInt(bossPoise);
        out.writeInt(bossPoiseMax);
        out.writeInt(fpHyperArmorTimer);
        RebornNpcWorld.saveRunState(out);
    }

    /**
     * Restores active/pending boss duel state on Continue Game with strict bounds validation
     * and fresh satellite regeneration (never restores dangling proxy GameObj refs!).
     */
    public static void loadRunState(DataInputStream in) throws IOException {
        reset();
        if (in == null) {
            return;
        }
        int ver = in.readInt();
        if (ver != RUNSTATE_VERSION && ver != RUNSTATE_VERSION_V2 && ver != RUNSTATE_VERSION_V1) {
            return;
        }
        int savedActive = in.readInt();
        boolean savedActiveRematch = in.readBoolean();
        int savedApex = (ver >= RUNSTATE_VERSION_V2) ? in.readInt() : 0;
        int savedPending = in.readInt();
        boolean savedPendingRematch = in.readBoolean();
        int px = in.readInt();
        int py = in.readInt();
        int vx = in.readInt();
        int vy = in.readInt();
        int desY = in.readInt();
        int hp = in.readInt();
        int maxHp = in.readInt();
        int phase = in.readInt();
        boolean repHalf = in.readBoolean();
        boolean repP3 = in.readBoolean();
        boolean defAct = in.readBoolean();
        int defTimer = in.readInt();
        int defCycle = in.readInt();
        boolean pendBarrier = in.readBoolean();
        int stagTimer = in.readInt();
        boolean stagVuln = in.readBoolean();
        int gravTimer = in.readInt();
        int atkTimer = in.readInt();
        int atkIdx = in.readInt();
        boolean faceR = in.readBoolean();
        boolean flankR = in.readBoolean();
        int savedPoise = (ver >= RUNSTATE_VERSION_V2) ? in.readInt() : 0;
        int savedPoiseMax = (ver >= RUNSTATE_VERSION_V2) ? in.readInt() : 0;
        int savedHyper = (ver >= RUNSTATE_VERSION_V2) ? in.readInt() : 0;
        if (ver >= RUNSTATE_VERSION) {
            RebornNpcWorld.loadRunState(in);
        }

        if (savedPending >= 0 && savedPending < BOSS_COUNT) {
            pendingBossId = savedPending;
            pendingIsRematch = savedPendingRematch;
            fpPendingRetryTimer = 32768;
        }
        if (savedActive >= 0 && savedActive < BOSS_COUNT && hp > 0) {
            int safeApex = savedApex < 0 ? 0 : (savedApex > 5 ? 5 : savedApex);
            int expectedMax = computeBossMaxHp(savedActive, safeApex);
            if (maxHp <= 0 || maxHp > expectedMax) {
                maxHp = expectedMax;
            }
            if (hp > maxHp) {
                hp = maxHp;
            }
            if (phase < 1) {
                phase = 1;
            } else if (phase > 3) {
                phase = 3;
            }
            int expectedPoise = computeBossPoiseMax(savedActive, safeApex);
            if (savedPoiseMax <= 0 || savedPoiseMax > expectedPoise) {
                savedPoiseMax = expectedPoise;
            }
            if (savedPoise < 0) {
                savedPoise = 0;
            } else if (savedPoise > savedPoiseMax) {
                savedPoise = savedPoiseMax;
            }

            activeBossId = savedActive;
            activeIsRematch = savedActiveRematch;
            activeApexRank = safeApex;
            bossPos[0] = clampWorldX(px);
            bossPos[1] = py < SKY_MIN_Y ? SKY_MIN_Y : py;
            bossVel[0] = vx;
            bossVel[1] = vy;
            bossDesiredY = desY < SKY_MIN_Y ? SKY_MIN_Y : desY;
            bossMaxHp = maxHp;
            bossHp = hp;
            bossPhase = phase;
            reportedHalfOrP2 = repHalf;
            reportedP3 = repP3;
            bossPoise = savedPoise;
            bossPoiseMax = savedPoiseMax;
            fpHyperArmorTimer = savedHyper > 0 ? savedHyper : 0;
            bossDying = false;
            defeatCommitted = false;
            defenseActive = defAct;
            fpDefenseTimer = defTimer > 0 ? defTimer : 0;
            fpDefenseCycleTimer = defCycle > 0 ? defCycle : 0;
            pendingArchonBarrier = pendBarrier && (savedActive == BOSS_ARCHON);
            fpStaggerTimer = stagTimer > 0 ? stagTimer : 0;
            staggerVulnBoost = stagVuln && fpStaggerTimer > 0;
            fpGravitySlowTimer = gravTimer > 0 ? gravTimer : 0;
            fpAttackTimer = atkTimer > 0 ? (atkTimer > 65536 ? 65536 : atkTimer) : 0;
            attackIndex = atkIdx >= 0 ? atkIdx : 0;
            bossFacingRight = faceR;
            bossFlankRight = flankR;
            bossSmoothVx = vx;
            fpBossTurnTimer = 0;
            turnFromFacingRight = faceR;
            fpBayCloseTimer = 0;
            fpValkFireFrameTimer = 0;
            fpValkTurretAngle = faceR ? 0 : ANGLE_180;
            // Fair resume grace: zero instant telegraph/beam hit on continue
            fpHitIFrames = 32768;
            fpPlayerDedupIFrames = 65536;
            fpTelegraphTimer = 0;
            beamActive = false;
            beamDualMode = false;
            fpBeamTimer = 0;
            fpTrailRatio = getActiveBossHpRatioFP();
            RebornGfx.preload(PRELOAD_KEYS);
            initSatellitesForActiveBoss();
        }
    }

    public static boolean damageBossInRadius(int[] pos, int radius, int rawHits, boolean isModuleWeapon) {
        int shipIdx = BossBridge.getCurrentShip();
        int cap = SHIP_MODULE_BOSS_CAPS[shipIdx];
        int autoCastId = isModuleWeapon ? (lastModuleCastId >= 0 ? lastModuleCastId : 1) : -1;
        return damageBossInRadius(pos, radius, rawHits, isModuleWeapon, autoCastId, cap);
    }

    public static boolean damageBossInRadius(int[] pos, int radius, int rawDmg, boolean isModuleWeapon, int castId, int castCap) {
        int shipIdx = BossBridge.getCurrentShip();
        return applyHitToBossInternal(pos, radius, rawDmg, isModuleWeapon, shipIdx, castId, castCap, false, false, false, 0);
    }

    public static boolean applyModuleHitToBoss(
            int[] pos,
            int radius,
            int rawDmg,
            int shipIdx,
            int castId,
            int castCap,
            boolean canShatterShield,
            boolean disruptsTelegraphOrCloak,
            boolean appliesGravitySlow,
            int knockbackForce) {
        return applyHitToBossInternal(
                pos,
                radius,
                rawDmg,
                true,
                shipIdx,
                castId,
                castCap,
                canShatterShield,
                disruptsTelegraphOrCloak,
                appliesGravitySlow,
                knockbackForce);
    }

    private static boolean applyHitToBossInternal(
            int[] pos,
            int radius,
            int rawDmg,
            boolean isModuleWeapon,
            int shipIdx,
            int castId,
            int castCap,
            boolean canShatterShield,
            boolean disruptsTelegraphOrCloak,
            boolean appliesGravitySlow,
            int knockbackForce) {
        // Forward Ship Tactical Modules / explosions to PARANOIA RADIO SHACK even when no boss is active!
        if (isModuleWeapon && pos != null && radius > 0) {
            RebornNpcWorld.onModuleExplosion(pos, radius, rawDmg);
        }
        if (pos == null || radius <= 0 || activeBossId == BOSS_NONE || bossDying || bossHp <= 0) {
            return false;
        }
        if (!isBossVisibleOnScreen()) {
            return false;
        }

        // Surgical Tactical Module interaction against Boss Satellites / Mirror-Clones!
        boolean hitSubEntity = checkModuleHitOnSatellitesOrMirages(
                pos, radius, shipIdx, disruptsTelegraphOrCloak, appliesGravitySlow, canShatterShield);

        if (!isCircleIntersectingBossEllipse(pos, radius)) {
            return hitSubEntity;
        }

        int safeShip = shipIdx < 0 ? 0 : (shipIdx > 5 ? 5 : shipIdx);
        boolean isNewCast = isModuleWeapon && (castId != lastModuleCastId);
        if (isNewCast) {
            lastModuleCastId = castId;
            lastModuleCastDmgDealt = 0;
            lastModuleCastPoiseApplied = false;
            lastModuleCastCounterApplied = false;
            lastModuleCastShatterApplied = false;
            fpLastModuleCastAge = 0;
        }

        boolean tacticalTriggered = hitSubEntity;

        // v5 Universal Ult Telegraph Interrupt (ANY Ship Ult cancels telegraph + pops DISRUPTED!)
        if ((disruptsTelegraphOrCloak || isModuleWeapon) && fpTelegraphTimer > 0 && !beamActive) {
            fpTelegraphTimer = 0;
            fpAttackTimer = 0;
            BossBridge.spawnEffect(37, 3, bossPos, 85196);
            SoundBank.sfxPlay(35, false, 85, 0);
            showWorldCallout(isModuleWeapon ? STR_DISRUPTED : STR_TELEGRAPH_BROKEN, 0xFF33EEFF, bossPos);
            tacticalTriggered = true;
        } else if (disruptsTelegraphOrCloak && activeBossId == BOSS_NIGHTSHADE && hasAnyActiveMirage()) {
            shatterAllMiragesFromRealHit(pos);
            tacticalTriggered = true;
        }

        if (appliesGravitySlow) {
            fpGravitySlowTimer = 196608; // 3.0s 35% slow
            if (activeBossId == BOSS_NIGHTSHADE && hasAnyActiveMirage()) {
                shatterAllMiragesFromRealHit(pos);
            } else {
                showWorldCallout(STR_GRAV_LOCKED, 0xFFC080FF, bossPos);
            }
            tacticalTriggered = true;
        }
        if (knockbackForce > 0 && fpHyperArmorTimer <= 0) {
            pushBossAwayFrom(pos, knockbackForce);
            tacticalTriggered = true;
        }

        // v5+v9 Shield & Satellite Counterplay on Ult hit (Icarus Aegis NEVER bypassed; shatter capped 1x/castId!)
        boolean ultShatter = canShatterShield;
        boolean ultPierceDr = false;
        if (isModuleWeapon) {
            boolean isShieldBreaker = (safeShip == 0 || safeShip == 3 || safeShip == 5); // EMP / GravWell / Singularity Beam
            boolean isArmorPiercer = (safeShip == 1 || safeShip == 2 || safeShip == 4);  // Pulse / Lance / Micro-Swarm
            if (activeBossId == BOSS_ICARUS) {
                ultShatter = false; // Icarus Aegis requires breaking Relay Pods; Ults deal 50% + stun 1 pod!
            } else if (isShieldBreaker) {
                ultShatter = true;
            }
            if (lastModuleCastShatterApplied) {
                ultShatter = false; // Cap shield-shatter bonus to at most ONCE per castId!
            }
            if (isArmorPiercer && (activeBossId == BOSS_VALKYRIE || activeBossId == BOSS_NIGHTSHADE)) {
                ultPierceDr = true;
            }
            if (!lastModuleCastCounterApplied) {
                lastModuleCastCounterApplied = true;
                if (activeBossId == BOSS_NIGHTSHADE && hasAnyActiveMirage()) {
                    // Dispel 1 active Mirage clone immediately!
                    for (int m = 0; m < MAX_MIRAGES; m++) {
                        if (mirageActive[m]) {
                            shatterNightshadeDecoy(m);
                            tacticalTriggered = true;
                            break;
                        }
                    }
                } else if (activeBossId != BOSS_NIGHTSHADE) {
                    // Stun/dislodge 1 active satellite (Valkyrie Drone / Icarus Relay Pod / Archon Shard)!
                    if (stunOneActiveSatelliteForUlt()) {
                        tacticalTriggered = true;
                    }
                }
            }
        }

        if (rawDmg <= 0) {
            return tacticalTriggered;
        }

        if (isModuleWeapon) {
            int apexIdx = activeApexRank < 0 ? 0 : (activeApexRank > 5 ? 5 : activeApexRank);
            int rawCap = SHIP_MODULE_BOSS_CAPS[safeShip];
            int scaledCap = (rawCap * APEX_ULT_SCALE_PERC[apexIdx] + 50) / 100;
            // Universal anti-oneshot cap: NEVER exceeds 22% of bossMaxHp!
            int pctCap = (bossMaxHp * 22 + 50) / 100;
            if (pctCap < 10) {
                pctCap = 10;
            }
            int specCap = scaledCap < pctCap ? scaledCap : pctCap;
            int scaledCallerCap = (castCap > 0 && activeApexRank > 0)
                    ? ((castCap * APEX_ULT_SCALE_PERC[apexIdx] + 50) / 100) : castCap;
            int effectiveCap = (scaledCallerCap > 0 && scaledCallerCap < specCap) ? scaledCallerCap : specCap;

            int remaining = effectiveCap - lastModuleCastDmgDealt;
            if (remaining <= 0) {
                return true; // Consume projectile cleanly on hull/shield contact
            }
            int scaledRaw = (activeApexRank > 0)
                    ? ((rawDmg * APEX_ULT_SCALE_PERC[apexIdx] + 50) / 100) : rawDmg;
            if (scaledRaw > remaining) {
                scaledRaw = remaining;
            }
            int poiseAdd = 0;
            if (!lastModuleCastPoiseApplied) {
                poiseAdd = MODULE_BOSS_POISE[safeShip];
                lastModuleCastPoiseApplied = true;
            }
            int applied = applyBossDamageInternal(
                    scaledRaw, true, ultShatter, false, ultPierceDr, castId, remaining, poiseAdd, pos);
            if (applied == DMG_RESULT_SHIELD_BLOCKED) {
                return true;
            }
            if (applied > 0) {
                lastModuleCastDmgDealt += applied;
                return true;
            }
            return tacticalTriggered;
        }

        int safeNonModuleCap = castCap > 0 ? castCap : rawDmg;
        int applied = applyBossDamageInternal(rawDmg, false, canShatterShield, false, false, -1, safeNonModuleCap, 15, pos);
        return applied > 0 || applied == DMG_RESULT_SHIELD_BLOCKED || tacticalTriggered;
    }

    private static boolean stunOneActiveSatelliteForUlt() {
        for (int i = 0; i < MAX_SATS; i++) {
            if (satState[i] == SAT_ORBIT || satState[i] == SAT_DIVE_OR_MINE) {
                satState[i] = SAT_STUNNED;
                satTimer[i] = 229376; // 3.5s stunned easy claw snatch!
                satVx[i] = 0;
                satVy[i] = 0;
                tempPos2[0] = satX[i];
                tempPos2[1] = satY[i];
                BossBridge.spawnEffect(37, 3, tempPos2, 85196);
                SoundBank.sfxPlay(60, false, 88, 0);
                if (activeBossId == BOSS_ICARUS) {
                    showWorldCallout(STR_TETHER_SNAPPED, 0xFF38E8FF, tempPos2);
                }
                return true;
            }
        }
        return false;
    }

    public static boolean damageBossFromReflect(int[] pos, int radius, int dmg) {
        if (pos == null || radius <= 0 || activeBossId == BOSS_NONE || bossDying || bossHp <= 0) {
            return false;
        }
        if (!isBossVisibleOnScreen()) {
            return false;
        }
        if (!isCircleIntersectingBossEllipse(pos, radius)) {
            return false;
        }
        int shipTier = BossBridge.getCurrentShip();
        int safeDmg = dmg > 0 ? (dmg > 44 ? 44 : dmg) : REFLECT_TIER_DMG[shipTier];
        int applied = applyBossDamageInternal(safeDmg, false, true, true, true, -1, 48, 55, pos);
        if (applied > 0) {
            RebornShipSystems.onClawMasteryAction(2);
            pushBossAwayFrom(pos, 1441792);
            showWorldCallout(STR_REFLECT_HIT, 0xFF44EEFF, bossPos);
            PlatformBridge.triggerHaptic(30);
            return true;
        }
        return false;
    }

    public static void onModuleTacticalEffect(int shipIdx, int[] pos, int radius, int subStep) {
        if (pos != null && radius > 0) {
            RebornNpcWorld.onModuleExplosion(pos, radius, 55);
        }
        if (pos == null || radius <= 0 || activeBossId == BOSS_NONE || bossDying || bossHp <= 0) {
            return;
        }
        boolean emp = (shipIdx == 0);
        int kb = (shipIdx == 1) ? 1441792 : 0;
        boolean grav = (shipIdx == 3);
        boolean beamShatter = (shipIdx == 5 && subStep == 3
                && activeBossId != BOSS_ICARUS && !lastModuleCastShatterApplied);
        if (beamShatter && isBossVisibleOnScreen()
                && isCircleIntersectingBossEllipse(pos, radius)
                && defenseActive) {
            lastModuleCastShatterApplied = true;
            shatterBossDefense(pos, false);
            return;
        }
        applyModuleHitToBoss(pos, radius, 0, shipIdx, -1, 0, beamShatter, emp || grav, grav, kb);
    }

    // =========================================================================
    // SMALI HOOK LIFECYCLE ENTRY POINTS
    // =========================================================================

    public static void onPlayerDeath() {
        if (activeBossId == BOSS_NONE) {
            return;
        }
        BossBridge.clearAllSatelliteProxies();
        for (int i = 0; i < MAX_SATS; i++) {
            satProxy[i] = null;
            if (satState[i] == SAT_GRABBED || satState[i] == SAT_THROWN) {
                satState[i] = SAT_ORBIT;
            }
        }
        if (GameLogic.player == null || GameLogic.player.losingLastLife) {
            pausedBossId = BOSS_NONE;
            pausedBossHp = 0;
        }
        // P0-04: Commit dying boss defeat immediately if player is losing last life
        if (bossDying) {
            if (!defeatCommitted && (GameLogic.player == null || GameLogic.player.losingLastLife)) {
                finishBossDefeat(false);
            }
            return;
        }
        fpAttackTimer = -131072; // 2.0s respawn breathing room
        fpTelegraphTimer = 0;
        beamActive = false;
        beamDualMode = false;
        fpBeamTimer = 0;
        fpBumpCooldown = 196608;
        fpPlayerDedupIFrames = 65536;
        playerVolleyHitCount = 0;
        fpPlayerVolleyWindow = 0;
        pendingArchonBarrier = false;

        ObjPlayer player = GameLogic.player;
        if (player != null) {
            int safeX = clampWorldX(player.fpPos[0] + (bossFlankRight ? 1179648 : -1179648));
            int surfY = getNeighborhoodSurfaceY(safeX, 262144) - BOSS_SKY_CLEARANCE[activeBossId];
            if (surfY < SKY_MIN_Y) {
                surfY = SKY_MIN_Y;
            }
            if (BossBridge.isHullInOpenSky(safeX, surfY, 229376, 163840)) {
                bossPos[0] = safeX;
                bossPos[1] = surfY;
                bossDesiredY = surfY;
                bossVel[0] = 0;
                bossVel[1] = 0;
            }
        }
    }

    public static void onBlastRadius(ObjBlastRadius blast) {
        if (blast == null || activeBossId == BOSS_NONE || bossDying || bossHp <= 0 || !isBossVisibleOnScreen()) {
            return;
        }
        if (blast.ignoreObjID >= BOSS_UID_BASE && blast.ignoreObjID <= BOSS_UID_MAX) {
            return;
        }
        ObjPlayer player = GameLogic.player;
        if (player == null) {
            return;
        }
        int sub = blast.subType;
        if (sub < 0 || sub >= ObjBlastRadius.data.length) {
            return;
        }
        boolean isSmartBomb = (sub == ObjBlastRadius.eTypeSmartBomb
                || sub == ObjBlastRadius.eTypePlayerDeathNormal
                || sub == ObjBlastRadius.eTypePlayerDeathFinal);
        boolean isPlayerOrigin = (blast.ignoreObjID == player.uid) || isSmartBomb;
        if (!isPlayerOrigin) {
            return;
        }
        int blastRadius = ObjBlastRadius.data[sub][ObjBlastRadius.eDataRadius];
        if (!isCircleIntersectingBossEllipse(blast.fpPos, blastRadius)) {
            return;
        }
        int dmg = isSmartBomb ? 26 : 16;
        applyBossDamageInternal(dmg, false, isSmartBomb, false, false, -1, dmg, isSmartBomb ? 45 : 20, blast.fpPos);
        if (fpHyperArmorTimer <= 0) {
            pushBossAwayFrom(blast.fpPos, isSmartBomb ? 1441792 : 983040);
        }
    }

    /**
     * Hooked from ObjBlastRadius when obj.objClass == 0 (player).
     * Enforces v3 boss missile lethality, Apex Rank multiplier, and per-projectile
     * diminishing multi-hit scaling (100% -> 55% -> 35% within 0.45s, 0.06s frame-dedup).
     */
    public static int adjustPlayerBlastDamage(ObjBlastRadius blast, int rawFpDamage) {
        if (blast == null) {
            return rawFpDamage;
        }
        int ownerBoss = decodeBossFromUid(blast.ignoreObjID);
        if (ownerBoss < 0 || ownerBoss >= BOSS_COUNT) {
            return rawFpDamage;
        }
        return computePlayerIncomingBossDamage(BOSS_MISSILE_DMG_HP[ownerBoss]);
    }

    /**
     * Hooked from ObjBullet when obj.objClass == 0 (player).
     * Enforces v3 boss bolt / drone dart / holo-dart lethality, Apex multiplier,
     * and per-projectile diminishing multi-hit scaling.
     */
    public static int adjustPlayerBulletDamage(ObjBullet bullet, int rawFpDamage) {
        if (bullet == null) {
            return rawFpDamage;
        }
        int slot = findBossBulletSlot(bullet.uid);
        if (slot < 0) {
            return rawFpDamage;
        }
        int ownerBoss = bossBulletOwner[slot];
        if (ownerBoss < 0 || ownerBoss >= BOSS_COUNT) {
            return rawFpDamage;
        }
        int baseHp = bossBulletCustomDmg[slot] > 0 ? bossBulletCustomDmg[slot] : BOSS_BOLT_DMG_HP[ownerBoss];
        return computePlayerIncomingBossDamage(baseHp);
    }

    private static int computePlayerIncomingBossDamage(int baseHp) {
        if (fpPlayerDedupIFrames > 0) {
            return 0;
        }
        fpPlayerDedupIFrames = PLAYER_DEDUP_IFRAMES; // 0.06s frame-dedup ONLY!
        int scaledHp = scaleByApexDmg(baseHp);
        // Diminishing multi-hit scaling within 0.45s volley window: 100% / 55% / 35%
        int volleyPerc;
        if (fpPlayerVolleyWindow <= 0 || playerVolleyHitCount <= 0) {
            volleyPerc = 100;
            playerVolleyHitCount = 1;
        } else if (playerVolleyHitCount == 1) {
            volleyPerc = 55;
            playerVolleyHitCount = 2;
        } else {
            volleyPerc = 35;
            playerVolleyHitCount++;
        }
        fpPlayerVolleyWindow = PLAYER_VOLLEY_WINDOW;
        int finalHp = (scaledHp * volleyPerc + 50) / 100;
        if (finalHp < 2) {
            finalHp = 2;
        }
        return normalizeBossDamageForPlayer(finalHp << 16);
    }

    public static void process(GameLogic game) {
        if (game == null || GameLogic.world == null || GameLogic.player == null) {
            return;
        }
        int dt = GameApp.fp_deltatime;
        if (dt <= 0) {
            return;
        }
        if (dt > 13107) {
            dt = 13107; // clamp 0.2s max step
        }

        vfxClockMs = (vfxClockMs + ((dt * 1000) >> 16)) & 0x3FFFFFFF;
        updateExplosionChain(dt);
        updateFloatingPopups(dt);
        updateDebrisShards(dt);
        RebornNpcWorld.process(game);

        fpHudPulsePhase = (fpHudPulsePhase + (int) ((12582912L * (long) dt) >> 16)) & ANGLE_MASK;
        if (fpLastModuleCastAge < 6553600) {
            fpLastModuleCastAge += dt;
        }
        if (fpLastFlakRegAge < 6553600) {
            fpLastFlakRegAge += dt;
        }
        if (fpHitFlash > 0) {
            fpHitFlash = fpHitFlash > dt ? fpHitFlash - dt : 0;
        }
        if (fpPlayerDedupIFrames > 0) {
            fpPlayerDedupIFrames = fpPlayerDedupIFrames > dt ? fpPlayerDedupIFrames - dt : 0;
        }
        if (fpPlayerVolleyWindow > 0) {
            fpPlayerVolleyWindow = fpPlayerVolleyWindow > dt ? fpPlayerVolleyWindow - dt : 0;
            if (fpPlayerVolleyWindow == 0) {
                playerVolleyHitCount = 0;
            }
        }
        if (fpBeamTickCd > 0) {
            fpBeamTickCd = fpBeamTickCd > dt ? fpBeamTickCd - dt : 0;
        }
        if (fpShieldClangSfxCd > 0) {
            fpShieldClangSfxCd = fpShieldClangSfxCd > dt ? fpShieldClangSfxCd - dt : 0;
        }
        if (fpHitSfxCd > 0) {
            fpHitSfxCd = fpHitSfxCd > dt ? fpHitSfxCd - dt : 0;
        }
        if (fpShockwaveTimer > 0) {
            fpShockwaveTimer = fpShockwaveTimer > dt ? fpShockwaveTimer - dt : 0;
        }
        if (fpBayFlareTimer > 0) {
            fpBayFlareTimer = fpBayFlareTimer > dt ? fpBayFlareTimer - dt : 0;
        }
        if (fpBayOpenTimer > 0) {
            fpBayOpenTimer = fpBayOpenTimer > dt ? fpBayOpenTimer - dt : 0;
            if (fpBayOpenTimer == 0 && activeBossId == BOSS_VALKYRIE && !bossDying) {
                fpBayCloseTimer = VALK_BAY_CLOSE_DUR_FP; // smooth 0.25s F4 closing frame -> F0
            }
        }
        if (fpFeedbackArcTimer > 0) {
            fpFeedbackArcTimer = fpFeedbackArcTimer > dt ? fpFeedbackArcTimer - dt : 0;
        }
        if (fpTetherSnapFxTimer > 0) {
            fpTetherSnapFxTimer = fpTetherSnapFxTimer > dt ? fpTetherSnapFxTimer - dt : 0;
        }
        if (fpRevealReticleTimer > 0) {
            fpRevealReticleTimer = fpRevealReticleTimer > dt ? fpRevealReticleTimer - dt : 0;
        }

        // P0-04: Never freeze boss crash/defeat if player dies during bossDying!
        if (activeBossId != BOSS_NONE && bossDying) {
            if (game.gameState != 2 && game.gameState != 3) {
                if (!defeatCommitted) {
                    finishBossDefeat(false);
                }
            } else {
                processBossDying(dt);
            }
            updateTrailRatio(dt);
            hitStopHookedThisFrame = false;
            return;
        }

        if (game.gameState != 2) {
            hitStopHookedThisFrame = false;
            return;
        }

        updateThrownObjectTracker(GameLogic.player, dt);

        if (pendingBossId != BOSS_NONE && activeBossId == BOSS_NONE) {
            if (pendingIsRematch && !CampaignManager.isCampaignComplete()
                    && !RebornOps.canTriggerIntraRematch(pendingBossId)) {
                cancelPendingBoss();
            } else {
                fpPendingRetryTimer -= dt;
                if (fpPendingRetryTimer <= 0) {
                    if (trySpawnBossNow(game, pendingBossId, pendingIsRematch)) {
                        pendingBossId = BOSS_NONE;
                        pendingIsRematch = false;
                        fpPendingRetryTimer = 0;
                    } else {
                        fpPendingRetryTimer = 32768;
                    }
                }
            }
        }

        if (activeBossId != BOSS_NONE) {
            int bossDt = dt;
            // Standalone hit-stop fallback if GameLogic did not invoke scaleGameDtForHitStop
            if (!hitStopHookedThisFrame && fpHitStopTimer > 0) {
                fpHitStopTimer = (fpHitStopTimer > dt) ? (fpHitStopTimer - dt) : 0;
                bossDt = (bossDt >> 3) > 1 ? (bossDt >> 3) : 1;
            }
            // P2-02: Boss AI, satellites, attacks & solar beams obey PHASE FOCUS 0.55x world slow
            if (RebornShipSystems.isPhaseFocusActive()) {
                bossDt = (bossDt * 55) / 100;
                if (bossDt < 1) {
                    bossDt = 1;
                }
            }
            processActiveBoss(game, bossDt);
        }

        hitStopHookedThisFrame = false;
        updateTrailRatio(dt);
    }

    private static void updateTrailRatio(int dt) {
        int hpRatio = getActiveBossHpRatioFP();
        if (fpTrailRatio > hpRatio) {
            fpTrailRatio -= (int) ((22937L * (long) dt) >> 16);
            if (fpTrailRatio < hpRatio) {
                fpTrailRatio = hpRatio;
            }
        } else {
            fpTrailRatio = hpRatio;
        }
    }

    // =========================================================================
    // SPAWN, APEX SCALING & MULTI-PART SATELLITE INITIALIZATION
    // =========================================================================

    private static int computeBossMaxHp(int bossId, int apexRank) {
        int r = apexRank < 0 ? 0 : (apexRank > 5 ? 5 : apexRank);
        return (BOSS_MAX_HP[bossId] * APEX_HP_MULT_PERC[r] + 50) / 100;
    }

    private static int computeBossPoiseMax(int bossId, int apexRank) {
        int r = apexRank < 0 ? 0 : (apexRank > 5 ? 5 : apexRank);
        return (BOSS_POISE_MAX[bossId] * APEX_POISE_MULT_PERC[r] + 50) / 100;
    }

    private static int scaleByApexDmg(int baseDmg) {
        int r = activeApexRank < 0 ? 0 : (activeApexRank > 5 ? 5 : activeApexRank);
        return (baseDmg * APEX_DMG_MULT_PERC[r] + 50) / 100;
    }

    private static boolean trySpawnBossNow(GameLogic game, int bossId, boolean isRematch) {
        if (game == null || game.gameState != 2 || GameLogic.world == null || GameLogic.player == null) {
            return false;
        }
        if (activeBossId != BOSS_NONE || bossId < 0 || bossId >= BOSS_COUNT) {
            return false;
        }
        if (isRematch && !CampaignManager.isCampaignComplete()
                && !RebornOps.canTriggerIntraRematch(bossId)) {
            return false;
        }
        ObjPlayer player = GameLogic.player;
        if (player.crashState != 0 || player.losingLastLife || !isPlayerInOpenSky()) {
            return false;
        }
        if (!findOpenSkySpawnSlot(game, player, bossId, tempPos)) {
            return false;
        }

        clearAllSatellitesAndMirages();
        int spawnX = tempPos[0];
        int spawnY = tempPos[1];
        boolean rightOfPlayer = spawnX >= player.fpPos[0];

        int apex = (isRematch && CampaignManager.isCampaignComplete()) ? CampaignManager.getApexRank() : 0;
        if (apex < 0) {
            apex = 0;
        } else if (apex > 5) {
            apex = 5;
        }

        activeBossId = bossId;
        activeIsRematch = isRematch;
        activeApexRank = apex;
        bossPos[0] = spawnX;
        bossPos[1] = spawnY;
        bossDesiredY = spawnY;
        bossVel[0] = 0;
        bossVel[1] = 0;

        bossMaxHp = computeBossMaxHp(bossId, apex);
        bossHp = bossMaxHp;
        bossPoiseMax = computeBossPoiseMax(bossId, apex);
        bossPoise = 0;
        fpPoiseDecayDelay = 0;
        fpHyperArmorTimer = 0;
        bossPhase = 1;
        reportedHalfOrP2 = false;
        reportedP3 = false;
        if (pausedBossId == bossId && pausedBossApexRank == apex
                && pausedBossIsRematch == isRematch && pausedBossHp > 0) {
            bossHp = pausedBossHp > bossMaxHp ? bossMaxHp : pausedBossHp;
            bossPhase = pausedBossPhase < 1 ? 1 : (pausedBossPhase > 3 ? 3 : pausedBossPhase);
            reportedHalfOrP2 = pausedReportedHalf;
            reportedP3 = pausedReportedP3;
            pausedBossId = BOSS_NONE;
            pausedBossHp = 0;
        }

        bossRot = 0;
        bossBankFP = 0;
        bossFacingRight = !rightOfPlayer;
        bossFlankRight = rightOfPlayer;
        bossDying = false;
        defeatCommitted = false;

        defenseActive = false;
        fpDefenseTimer = 0;
        fpDefenseCycleTimer = 0;
        fpShieldRebuildTimer = 0;
        pendingArchonBarrier = false;
        fpStaggerTimer = 0;
        staggerVulnBoost = false;
        fpGravitySlowTimer = 0;
        fpHitIFrames = 32768;
        fpHitFlash = 0;
        fpSlamCooldown = 0;
        fpEmptyLashCooldown = 0;
        fpBumpCooldown = 0;
        fpShieldMsgCooldown = 0;
        fpShieldClangSfxCd = 0;
        fpHitSfxCd = 0;
        pendingDefeatScoreSfx = false;
        fpRepositionCooldown = 196608;
        fpUndergroundTimer = 0;
        fpRegenAccumTimer = 0;
        fpDyingTimer = 0;
        fpDyingBurstTimer = 0;
        fpTrailTimer = 0;
        fpDmgFxTimer = 0;
        fpStaggerSparkTimer = 0;
        fpBobPhase = 0;
        fpAuraRot = 0;
        fpTrailRatio = getActiveBossHpRatioFP();
        bossSmoothVx = 0;
        fpBossTurnTimer = 0;
        fpBossTurnDur = (bossId == BOSS_NIGHTSHADE) ? NIGHT_TURN_DUR_FP : VALK_TURN_DUR_FP;
        turnFromFacingRight = bossFacingRight;
        fpBayOpenTimer = 0;
        fpBayCloseTimer = 0;
        fpValkFireFrameTimer = 0;
        fpValkTurretAngle = bossFacingRight ? 0 : ANGLE_180;
        fpValkMuzzleFlashTimer = 0;
        fpValkHitRecoilX = 0;
        fpValkHitRecoilY = 0;
        fpValkP2SmokeTimer = 0;
        fpIcarusPulsePhase = 0;
        fpAntiGravRipplePhase = 0;
        fpMirageFadeFP = 0;
        fpArchonRingOuterRot = 0;
        fpArchonRingInnerRot = 0;
        clearDebrisShards();

        fpAttackTimer = 49152;
        fpTelegraphTimer = 0;
        fpTelegraphMax = BOSS_TELEGRAPH_DUR[bossId];
        nextAttackKind = 0;
        attackIndex = 0;
        beamActive = false;
        beamDualMode = false;
        fpBeamTimer = 0;
        fpDashTimer = 0;
        fpMidBossHealCooldown = 0;
        fpPowerupScanTimer = 0;
        fpSatRespawnTimer = 0;

        lastModuleCastId = -1;
        lastModuleCastDmgDealt = 0;
        lastModuleCastPoiseApplied = false;
        lastModuleCastCounterApplied = false;
        lastModuleCastShatterApplied = false;
        allowClawBonusBypassIFrames = false;
        fpLastModuleCastAge = 0;

        RebornGfx.preload(PRELOAD_KEYS);
        initSatellitesForActiveBoss();

        BossBridge.spawnEffect(38, 2, bossPos, 114688);
        BossBridge.spawnEffect(35, 8, bossPos, 78643);
        SoundBank.sfxPlay(180, false, 100, 0);
        SoundBank.sfxPlay(183, false, 95, 0);
        PlatformBridge.triggerHaptic(35);

        if (GameApp.gameScreen != null) {
            GameApp.gameScreen.addWorldTextMessageFixed(getSpawnWarnBanner(bossId, isRematch), BOSS_BAR_COLORS[bossId], true);
        }

        CampaignManager.onBossSpawned(bossId, isRematch);
        return true;
    }

    private static void clearAllSatellitesAndMirages() {
        BossBridge.clearAllSatelliteProxies();
        for (int i = 0; i < MAX_SATS; i++) {
            satState[i] = SAT_DEAD;
            satProxy[i] = null;
            satX[i] = 0;
            satY[i] = 0;
            satVx[i] = 0;
            satVy[i] = 0;
            satRot[i] = 0;
            satOrbitAngle[i] = 0;
            satTimer[i] = 0;
            satAttackTimer[i] = 0;
            satHp[i] = 0;
        }
        for (int i = 0; i < MAX_MIRAGES; i++) {
            mirageActive[i] = false;
            mirageShotTimer[i] = 0;
        }
        mirageSwapDone = false;
        fpFeedbackArcTimer = 0;
        fpRevealReticleTimer = 0;
        fpTetherSnapFxTimer = 0;
    }

    private static int getDesiredSatCount() {
        switch (activeBossId) {
            case BOSS_VALKYRIE:
                return (bossPhase >= 2 || activeApexRank >= 1) ? 4 : 3;
            case BOSS_ICARUS:
                return (bossPhase >= 2 || activeApexRank >= 1) ? 3 : 2;
            case BOSS_ARCHON:
                return 4;
            default:
                return 0;
        }
    }

    private static void initSatellitesForActiveBoss() {
        clearAllSatellitesAndMirages();
        int count = getDesiredSatCount();
        if (count <= 0) {
            return;
        }
        int step = ANGLE_FULL / count;
        for (int i = 0; i < count; i++) {
            spawnSatelliteInSlot(i, (i * step) & ANGLE_MASK);
        }
        if (activeBossId == BOSS_VALKYRIE) {
            fpBayFlareTimer = VALK_BAY_OPEN_DUR_FP; // 2.20s bold orange tractor launch beam
            fpBayOpenTimer = VALK_BAY_OPEN_DUR_FP;  // 2.20s (>= 2.0s) wide-open ventral blast doors
            defenseActive = count >= 2;
        } else if (activeBossId == BOSS_ICARUS) {
            defenseActive = count >= 1;
        } else if (activeBossId == BOSS_ARCHON) {
            defenseActive = (bossPhase == 2);
        }
    }

    private static void spawnSatelliteInSlot(int slot, int orbitAngle) {
        if (slot < 0 || slot >= MAX_SATS) {
            return;
        }
        BossBridge.releaseSatelliteProxy(slot);
        satProxy[slot] = null;
        satState[slot] = SAT_ORBIT;
        satOrbitAngle[slot] = orbitAngle & ANGLE_MASK;
        satX[slot] = bossPos[0];
        satY[slot] = bossPos[1] + ((activeBossId == BOSS_VALKYRIE) ? 163840 : 0);
        satVx[slot] = 0;
        satVy[slot] = 0;
        satRot[slot] = 0;
        satTimer[slot] = 0;
        satAttackTimer[slot] = 131072 + slot * 52429; // staggered drone/shard cadence
        satHp[slot] = 2;
    }

    private static int countLiveOrbitSatellites() {
        int c = 0;
        for (int i = 0; i < MAX_SATS; i++) {
            int st = satState[i];
            if (st == SAT_ORBIT || st == SAT_DIVE_OR_MINE) {
                c++;
            }
        }
        return c;
    }

    private static int countActiveSatellitesAnyState() {
        int c = 0;
        for (int i = 0; i < MAX_SATS; i++) {
            if (satState[i] != SAT_DEAD) {
                c++;
            }
        }
        return c;
    }

    private static boolean hasAnyActiveMirage() {
        return mirageActive[0] || mirageActive[1];
    }

    private static boolean findOpenSkySpawnSlot(GameLogic game, ObjPlayer player, int bossId, int[] outPos) {
        int viewW = game.rectVisible[2] > 1310720 ? game.rectVisible[2] : 3932160;
        int viewH = game.rectVisible[3] > 917504 ? game.rectVisible[3] : 2621440;
        int viewLeft = game.rectVisible[0];
        int viewTop = game.rectVisible[1];

        int minViewY = viewTop + (int) ((10L * (long) viewH) / 100L);
        int maxViewY = viewTop + (int) ((72L * (long) viewH) / 100L);
        int prefY = viewTop + (int) ((24L * (long) viewH) / 100L);

        int[] slots = (player.fpVel[0] < -131072) ? SPAWN_SLOTS_LEFT : SPAWN_SLOTS_RIGHT;
        int clearance = BOSS_SKY_CLEARANCE[bossId];
        int halfW = BOSS_WORLD_W[bossId] >> 2;
        int halfH = BOSS_WORLD_H[bossId] >> 2;

        for (int pass = 0; pass < 2; pass++) {
            int minDist = (pass == 0) ? 655360 : 327680;
            for (int i = 0; i < slots.length; i++) {
                int candX = clampWorldX(viewLeft + (int) (((long) viewW * (long) slots[i]) / 100L));
                int dx = candX - player.fpPos[0];
                if (dx < 0) {
                    dx = -dx;
                }
                if (dx < minDist) {
                    continue;
                }
                int surfY = getWideSurfaceY(candX) - clearance;
                if (surfY < SKY_MIN_Y) {
                    continue;
                }
                int candY = prefY < surfY ? prefY : surfY;
                if (candY < SKY_MIN_Y) {
                    candY = SKY_MIN_Y;
                }
                if (candY >= minViewY && candY <= maxViewY && BossBridge.isHullInOpenSky(candX, candY, halfW, halfH)) {
                    outPos[0] = candX;
                    outPos[1] = candY;
                    return true;
                }
            }
        }
        return false;
    }

    // =========================================================================
    // ACTIVE BOSS AI, SATELLITE / MIRAGE SETPIECES & ATTACK PATTERNS
    // =========================================================================

    private static void processActiveBoss(GameLogic game, int dt) {
        ObjPlayer player = GameLogic.player;
        if (player == null) {
            return;
        }
        if (bossDying) {
            processBossDying(dt);
            return;
        }

        long ldt = dt;
        fpBobPhase = (fpBobPhase + (int) ((5242880L * ldt) >> 16)) & ANGLE_MASK;
        fpAuraRot = (fpAuraRot + (int) ((10485760L * ldt) >> 16)) & ANGLE_MASK;

        // v7 3D Sprite-Sheet Turnaround & Smooth Velocity Kinesthetics
        bossSmoothVx = GameLogic.moveValueWithDamping(bossSmoothVx, bossVel[0], (int) ((7864320L * ldt) >> 16), 524288, 16384);
        if (fpBossTurnTimer > 0) {
            fpBossTurnTimer = fpBossTurnTimer > dt ? fpBossTurnTimer - dt : 0;
        }
        if (fpBayCloseTimer > 0) {
            fpBayCloseTimer = fpBayCloseTimer > dt ? fpBayCloseTimer - dt : 0;
        }
        if (fpValkFireFrameTimer > 0) {
            fpValkFireFrameTimer = fpValkFireFrameTimer > dt ? fpValkFireFrameTimer - dt : 0;
        }

        // v4+v7 Articulated Boss Animation Oscillators (Valkyrie laser/P2/bay, Icarus pulse, Archon rings)
        if (activeBossId == BOSS_VALKYRIE) {
            updateValkyrie3DState(player, dt, ldt);
        } else if (activeBossId == BOSS_ICARUS) {
            long pulseRate = (defenseActive || fpTelegraphTimer > 0) ? 26424115L : 12582912L;
            fpIcarusPulsePhase = (fpIcarusPulsePhase + (int) ((pulseRate * ldt) >> 16)) & ANGLE_MASK;
            fpAntiGravRipplePhase = (fpAntiGravRipplePhase + (int) ((58982L * ldt) >> 16)) & 0xFFFF;
        } else if (activeBossId == BOSS_ARCHON) {
            long phaseScale = (bossPhase >= 3) ? 280L : ((bossPhase == 2) ? 175L : 100L);
            int outerStep = (int) (((2621440L * phaseScale / 100L) * ldt) >> 16);
            int innerStep = (int) (((4194304L * phaseScale / 100L) * ldt) >> 16);
            fpArchonRingOuterRot = (fpArchonRingOuterRot + outerStep) & ANGLE_MASK;
            fpArchonRingInnerRot = (fpArchonRingInnerRot - innerStep) & ANGLE_MASK;
        }

        if (fpHitIFrames > 0) {
            fpHitIFrames = fpHitIFrames > dt ? fpHitIFrames - dt : 0;
        }
        if (fpSlamCooldown > 0) {
            fpSlamCooldown = fpSlamCooldown > dt ? fpSlamCooldown - dt : 0;
        }
        if (fpEmptyLashCooldown > 0) {
            fpEmptyLashCooldown = fpEmptyLashCooldown > dt ? fpEmptyLashCooldown - dt : 0;
        }
        if (fpBumpCooldown > 0) {
            fpBumpCooldown = fpBumpCooldown > dt ? fpBumpCooldown - dt : 0;
        }
        if (fpShieldMsgCooldown > 0) {
            fpShieldMsgCooldown = fpShieldMsgCooldown > dt ? fpShieldMsgCooldown - dt : 0;
        }
        if (fpRepositionCooldown > 0) {
            fpRepositionCooldown = fpRepositionCooldown > dt ? fpRepositionCooldown - dt : 0;
        }
        if (fpGravitySlowTimer > 0) {
            fpGravitySlowTimer = fpGravitySlowTimer > dt ? fpGravitySlowTimer - dt : 0;
        }
        if (fpDashTimer > 0) {
            fpDashTimer = fpDashTimer > dt ? fpDashTimer - dt : 0;
        }
        if (fpHyperArmorTimer > 0) {
            fpHyperArmorTimer = fpHyperArmorTimer > dt ? fpHyperArmorTimer - dt : 0;
        }

        // Poise decay after 4.0s without poise damage (frozen during Hyper-Armor or Stagger)
        if (fpHyperArmorTimer <= 0 && fpStaggerTimer <= 0 && bossPoise > 0) {
            if (fpPoiseDecayDelay > 0) {
                fpPoiseDecayDelay = fpPoiseDecayDelay > dt ? fpPoiseDecayDelay - dt : 0;
            } else {
                int decay = (int) ((393216L * ldt) >> 16); // ~6 poise/s
                if (decay < 1 && (fpHudPulsePhase & 0xFFFF) < 2048) {
                    decay = 1;
                }
                bossPoise -= decay;
                if (bossPoise < 0) {
                    bossPoise = 0;
                }
            }
        }

        // Mid-boss sustain cap (v9: max 1 health orb <= 25 HP per 20s Story/Apex I-III, 25s Apex IV-V; zero Ult drops)
        if (fpMidBossHealCooldown > 0) {
            fpMidBossHealCooldown = fpMidBossHealCooldown > dt ? fpMidBossHealCooldown - dt : 0;
        }
        fpPowerupScanTimer -= dt;
        if (fpPowerupScanTimer <= 0) {
            fpPowerupScanTimer = 19661; // check every 0.30s
            if (BossBridge.enforceMidBossPowerupCap(activeApexRank, 25, fpMidBossHealCooldown <= 0)) {
                fpMidBossHealCooldown = (activeApexRank >= 4) ? 1638400 : 1310720; // 25.0s Apex IV-V, 20.0s Story/Apex I-III
            }
        }

        // v9 Anti-kite & underground pause: widened 120m horizontal leash; underground pauses (NEVER 100%-resets!) boss HP
        boolean playerOpenSky = isPlayerInOpenSky();
        int dxPlayer = player.fpPos[0] - bossPos[0];
        int absDx = dxPlayer < 0 ? -dxPlayer : dxPlayer;
        boolean outOfDuel = !playerOpenSky || absDx > 7864320; // underground or > 120m away
        if (outOfDuel) {
            fpUndergroundTimer += dt;
            if (playerOpenSky && fpUndergroundTimer >= 327680) { // > 5.0s open-sky kiting > 120m -> 2.5% HP/s lockdown regen
                fpRegenAccumTimer += dt;
                if (fpRegenAccumTimer >= 65536) {
                    fpRegenAccumTimer -= 65536;
                    int heal = (bossMaxHp * 25 + 500) / 1000;
                    if (heal < 3) {
                        heal = 3;
                    }
                    if (bossHp < bossMaxHp) {
                        bossHp += heal;
                        if (bossHp > bossMaxHp) {
                            bossHp = bossMaxHp;
                        }
                        showWorldCallout(STR_BOSS_REGEN, 0xFFFF5555, bossPos);
                    }
                }
            }
            if (!playerOpenSky && fpUndergroundTimer >= 786432) { // 12s underground -> pause & preserve exact remaining HP!
                int savedId = activeBossId;
                boolean savedRematch = activeIsRematch;
                pausedBossId = savedId;
                pausedBossIsRematch = savedRematch;
                pausedBossApexRank = activeApexRank;
                pausedBossHp = bossHp;
                pausedBossMaxHp = bossMaxHp;
                pausedBossPhase = bossPhase;
                pausedReportedHalf = reportedHalfOrP2;
                pausedReportedP3 = reportedP3;
                clearAllSatellitesAndMirages();
                activeBossId = BOSS_NONE;
                bossDying = false;
                bossHp = 0;
                fpTelegraphTimer = 0;
                beamActive = false;
                beamDualMode = false;
                pendingBossId = savedId;
                pendingIsRematch = savedRematch;
                fpPendingRetryTimer = 65536;
                return;
            }
        } else {
            fpUndergroundTimer = 0;
            fpRegenAccumTimer = 0;
        }

        // Smooth open-sky flanking target with 5-point terrain lookahead
        int viewW = game.rectVisible[2] > 1310720 ? game.rectVisible[2] : 3932160;
        int viewH = game.rectVisible[3] > 917504 ? game.rectVisible[3] : 2621440;
        int viewLeft = game.rectVisible[0];
        int viewTop = game.rectVisible[1];

        int minScreenX = viewLeft + (int) ((14L * (long) viewW) / 100L);
        int maxScreenX = viewLeft + (int) ((86L * (long) viewW) / 100L);
        int minScreenY = viewTop + (int) ((14L * (long) viewH) / 100L);
        int maxScreenY = viewTop + (int) ((62L * (long) viewH) / 100L);

        int flankPerc = getDesiredFlankPerc();
        int flankDist = (int) (((long) flankPerc * (long) viewW) / 100L);
        if (flankDist < 720896) {
            flankDist = 720896;
        } else if (flankDist > 1572864) {
            flankDist = 1572864;
        }
        int targetX = player.fpPos[0] + (bossFlankRight ? flankDist : -flankDist);
        if (targetX < minScreenX) {
            targetX = minScreenX;
        } else if (targetX > maxScreenX) {
            targetX = maxScreenX;
        }
        targetX = clampWorldX(targetX);

        int curSurfaceY = getWideSurfaceY(bossPos[0]);
        int tgtSurfaceY = getNeighborhoodSurfaceY(targetX, 262144);
        int highestGroundY = curSurfaceY < tgtSurfaceY ? curSurfaceY : tgtSurfaceY;
        int safeCeilingFloor = highestGroundY - BOSS_SKY_CLEARANCE[activeBossId];
        if (safeCeilingFloor < SKY_MIN_Y) {
            safeCeilingFloor = SKY_MIN_Y;
        }

        int bobAmp = (activeBossId == BOSS_ARCHON) ? 163840 : 131072;
        int bobY = (int) (((long) FixedPoint.sinLut(fpBobPhase) * (long) bobAmp) >> 16);
        int hoverAbovePlayer = (activeBossId == BOSS_ARCHON) ? 393216 : (activeBossId == BOSS_NIGHTSHADE ? 327680 : 262144);
        int rawTargetY = playerOpenSky ? (player.fpPos[1] - hoverAbovePlayer + bobY) : (safeCeilingFloor - 131072);
        if (rawTargetY < minScreenY) {
            rawTargetY = minScreenY;
        } else if (rawTargetY > maxScreenY) {
            rawTargetY = maxScreenY;
        }
        if (rawTargetY > safeCeilingFloor) {
            rawTargetY = safeCeilingFloor;
        }
        if (rawTargetY < SKY_MIN_Y) {
            rawTargetY = SKY_MIN_Y;
        }

        bossDesiredY = GameLogic.moveValueWithDamping(bossDesiredY, rawTargetY, (int) ((1441792L * ldt) >> 16), 131072, 8192);

        boolean visible = isBossVisibleOnScreen();
        int farLimit = (int) ((220L * (long) viewW) / 100L);
        if (!visible && playerOpenSky && absDx > farLimit && fpRepositionCooldown <= 0) {
            boolean aheadRight = player.fpVel[0] >= 0;
            int repoX = clampWorldX(viewLeft + (int) (((long) viewW * (aheadRight ? 108L : -8L)) / 100L));
            int repoY = viewTop + (int) ((24L * (long) viewH) / 100L);
            int repoSurf = getWideSurfaceY(repoX) - BOSS_SKY_CLEARANCE[activeBossId];
            if (repoY > repoSurf) {
                repoY = repoSurf;
            }
            if (repoY < SKY_MIN_Y) {
                repoY = SKY_MIN_Y;
            }
            if (BossBridge.isHullInOpenSky(repoX, repoY, BOSS_WORLD_W[activeBossId] >> 2, BOSS_WORLD_H[activeBossId] >> 2)) {
                bossPos[0] = repoX;
                bossPos[1] = repoY;
                bossDesiredY = repoY;
                bossVel[0] = player.fpVel[0];
                bossVel[1] = 0;
                bossFlankRight = aheadRight;
                fpRepositionCooldown = 262144;
            }
        }

        boolean prevFacing = bossFacingRight;
        if (dxPlayer > FACING_HYSTERESIS) {
            bossFacingRight = true;
        } else if (dxPlayer < -FACING_HYSTERESIS) {
            bossFacingRight = false;
        }
        if (bossFacingRight != prevFacing && (activeBossId == BOSS_VALKYRIE || activeBossId == BOSS_NIGHTSHADE)) {
            turnFromFacingRight = prevFacing;
            fpBossTurnDur = (activeBossId == BOSS_VALKYRIE) ? VALK_TURN_DUR_FP : NIGHT_TURN_DUR_FP;
            fpBossTurnTimer = fpBossTurnDur;
        }

        // Progressive Hull Damage Ambient Particles (< 65% smoke+sparks; <= 30% heavy smoke+red sparks+arc)
        if (visible && bossMaxHp > 0) {
            int hpPct = (bossHp * 100) / bossMaxHp;
            if (hpPct <= 65) {
                fpDmgFxTimer -= dt;
                if (fpDmgFxTimer <= 0) {
                    fpDmgFxTimer = (hpPct <= 30) ? 7209 : 10486; // 110ms critical vs 160ms breached
                    tempPos[0] = bossPos[0] + GameLogic.randRange(-196608, 196608);
                    tempPos[1] = bossPos[1] + GameLogic.randRange(-98304, 98304);
                    if (hpPct <= 30) {
                        BossBridge.spawnEffect(8, 1, tempPos, 65536);  // black smoke trail
                        BossBridge.spawnEffect(44, 2, tempPos, 49152); // red spark
                        if ((vfxClockMs % 330) < 120) {
                            BossBridge.spawnEffect(36, 1, bossPos, 65536); // electric saucer spark
                        }
                    } else {
                        BossBridge.spawnEffect(12, 1, tempPos, 65536); // low health smoke
                        BossBridge.spawnEffect(23, 2, tempPos, 49152); // fiery spark
                    }
                }
            }
        }

        // Active Stagger State vs Normal Combat AI
        if (fpStaggerTimer > 0) {
            fpStaggerTimer -= dt;
            if (fpStaggerTimer <= 0) {
                fpStaggerTimer = 0;
                staggerVulnBoost = false;
                // Hardcore v3: Trigger 4.5s Hyper-Armor immediately after stagger ends!
                fpHyperArmorTimer = BOSS_HYPER_ARMOR_DUR;
                bossPoise = 0;
                showWorldCallout(STR_HYPER_ARMOR, 0xFFFFEA88, bossPos);
                // P2-06: Activate deferred Archon Harmonic Phase Barrier cleanly after stagger ends
                if (pendingArchonBarrier && activeBossId == BOSS_ARCHON && !bossDying && bossHp > 0) {
                    pendingArchonBarrier = false;
                    defenseActive = true;
                    fpDefenseTimer = 196608;
                    BossBridge.spawnEffect(38, 3, bossPos, 114688);
                    SoundBank.sfxPlay(180, false, 95, 0);
                }
            }
            fpTelegraphTimer = 0;
            beamActive = false;
            beamDualMode = false;
            fpBeamTimer = 0;
            int brake = (int) ((1966080L * ldt) >> 16);
            bossVel[0] = GameLogic.moveValueWithDamping(bossVel[0], 0, brake, 262144, 8192);
            bossVel[1] = GameLogic.moveValueWithDamping(bossVel[1], 0, brake, 262144, 8192);
            stepBossPositionSmooth(dt);
            bossRot = ((int) (((long) FixedPoint.sinLut(fpHudPulsePhase << 1) * 327680L) >> 16)) & ANGLE_MASK;
            fpStaggerSparkTimer -= dt;
            if (fpStaggerSparkTimer <= 0) {
                fpStaggerSparkTimer = 7864;
                BossBridge.spawnEffect(23, 2, bossPos, 65536);
            }
        } else {
            updateBossDefenseState(game, player, visible, playerOpenSky, dt);

            // v9 Fair Boss Speed Cap: cruise <= 1.05x active player fpMovementSpeedFast (up to 1.22x on APEX-V!)
            int baseCruise = (int) (((long) BOSS_CRUISE_SPEED_FP[activeBossId] * (long) APEX_SPEED_MULT_PERC[activeApexRank]) / 100L);
            int playerFast = (player.fpMovementSpeedFast > 1310720) ? player.fpMovementSpeedFast : 2621440;
            int maxCruisePct = (activeApexRank >= 5) ? 122 : (105 + activeApexRank * 3);
            int fairCruiseCap = (int) (((long) playerFast * (long) maxCruisePct) / 100L);
            int cruise = baseCruise > fairCruiseCap ? fairCruiseCap : baseCruise;
            int desiredSpeed;
            int accelMult;
            if (!visible) {
                desiredSpeed = (int) (((long) cruise * 138L) / 100L);
                accelMult = 6;
            } else if (beamActive) {
                desiredSpeed = 786432; // steady hover while sweeping solar beam(s)
                accelMult = 4;
            } else if (fpTelegraphTimer > 0) {
                desiredSpeed = 1048576;
                accelMult = 5;
            } else if (fpDashTimer > 0 && activeBossId == BOSS_NIGHTSHADE) {
                desiredSpeed = (int) (((long) cruise * 124L) / 100L);
                accelMult = 7;
            } else {
                desiredSpeed = cruise;
                accelMult = 5;
            }

            if (fpGravitySlowTimer > 0) {
                desiredSpeed = (desiredSpeed * 65) / 100; // 35% Gravity Well slow
            }

            tempPos[0] = targetX - bossPos[0];
            tempPos[1] = bossDesiredY - bossPos[1];
            int distToTarget = VecMath.norm2d(tempPos, tempPos);
            int scaledSpeed = desiredSpeed;
            if (visible && distToTarget < 393216) {
                int frac = (int) ((((long) distToTarget) << 16) / 393216L);
                scaledSpeed = (int) (((long) desiredSpeed * (long) frac) >> 16);
            }

            int desiredVx = (int) (((long) tempPos[0] * (long) scaledSpeed) >> 16);
            int desiredVy = (int) (((long) tempPos[1] * (long) scaledSpeed) >> 16);
            if (visible && fpTelegraphTimer <= 0 && !beamActive) {
                desiredVx += player.fpVel[0] >> 3;
            }

            int velStep = (int) ((((long) desiredSpeed * (long) accelMult) * ldt) >> 16);
            bossVel[0] = GameLogic.moveValueWithDamping(bossVel[0], desiredVx, velStep, 524288, 8192);
            bossVel[1] = GameLogic.moveValueWithDamping(bossVel[1], desiredVy, velStep, 524288, 8192);

            stepBossPositionSmooth(dt);

            int targetBank;
            if (BOSS_IS_DIRECTIONAL[activeBossId]) {
                int pitchRef = bossFacingRight ? bossVel[1] : -bossVel[1];
                targetBank = (int) ((((long) pitchRef) << 16) / 2621440L);
            } else {
                targetBank = (int) ((((long) bossVel[0]) << 16) / 2490368L);
            }
            if (targetBank < -FP_ONE) {
                targetBank = -FP_ONE;
            } else if (targetBank > FP_ONE) {
                targetBank = FP_ONE;
            }
            bossBankFP = GameLogic.moveValueWithDamping(bossBankFP, targetBank, dt * 2, 16384, 16384);
            int maxTilt = BOSS_IS_DIRECTIONAL[activeBossId] ? 262144 : 393216;
            int targetRot = ((int) (((long) bossBankFP * (long) maxTilt) >> 16)) & ANGLE_MASK;
            bossRot = GameLogic.moveAngleWithDamping(bossRot, targetRot, (int) ((3145728L * ldt) >> 16), 524288, 8192);

            fpTrailTimer -= dt;
            if (fpTrailTimer <= 0) {
                fpTrailTimer = 7209;
                BossBridge.spawnEffect(getBossTrailPreset(), 1, bossPos, 49152);
            }

            if (beamActive) {
                updateArchonSolarBeam(player, dt);
            } else {
                updateBossAttacks(player, visible, playerOpenSky, dt);
            }
        }

        // Update multi-part satellites (Drones / Relay Pods / Monolith Shards) OR Nightshade Mirror-Clones
        if (activeBossId == BOSS_NIGHTSHADE) {
            updateNightshadeMirages(game, player, dt);
        } else {
            updateSatellites(player, dt);
        }

        if (isBossVisibleOnScreen()) {
            checkBossCollisions(player);
        }
    }

    // =========================================================================
    // MULTI-PART SATELLITE LIFECYCLE (ORBIT -> SNATCH -> THROW -> COUNTER!)
    // =========================================================================

    private static void updateSatellites(ObjPlayer player, int dt) {
        int maxSlots = getDesiredSatCount();
        long ldt = dt;
        fpSatTrailFxTimer -= dt;
        boolean emitThrownTrail = false;
        if (fpSatTrailFxTimer <= 0) {
            fpSatTrailFxTimer = 4588; // 70ms thrown comet spark throttle
            emitThrownTrail = true;
        }

        // Handle satellite respawn cadence
        if (activeBossId == BOSS_VALKYRIE && countActiveSatellitesAnyState() < maxSlots) {
            fpSatRespawnTimer += dt;
            if (fpSatRespawnTimer >= 491520) { // 7.5s bay fabrication
                fpSatRespawnTimer = 0;
                for (int i = 0; i < maxSlots; i++) {
                    if (satState[i] == SAT_DEAD) {
                        spawnSatelliteInSlot(i, (fpAuraRot + i * (ANGLE_FULL / maxSlots)) & ANGLE_MASK);
                        fpBayFlareTimer = VALK_BAY_OPEN_DUR_FP; // 2.20s bold orange tractor launch beam
                        fpBayOpenTimer = VALK_BAY_OPEN_DUR_FP;  // 2.20s (>= 2.0s) ventral blast doors open
                        tempPos[0] = bossPos[0];
                        tempPos[1] = bossPos[1] + 196608;
                        BossBridge.spawnEffect(26, 2, tempPos, 78643);
                        SoundBank.sfxPlay(181, false, 80, 0);
                        break;
                    }
                }
            }
        } else if (activeBossId == BOSS_ICARUS && countActiveSatellitesAnyState() == 0) {
            // After all pods are broken/shattered, Icarus stays exposed for 6.5s then deploys fresh Relay Pods
            fpShieldRebuildTimer += dt;
            if (fpShieldRebuildTimer >= 425984 && fpStaggerTimer <= 0) { // 6.5s exposed window
                fpShieldRebuildTimer = 0;
                int step = ANGLE_FULL / maxSlots;
                for (int i = 0; i < maxSlots; i++) {
                    spawnSatelliteInSlot(i, (fpAuraRot + i * step) & ANGLE_MASK);
                }
                BossBridge.spawnEffect(38, 2, bossPos, 98304);
                SoundBank.sfxPlay(180, false, 90, 0);
            }
        } else if (activeBossId == BOSS_ARCHON && bossPhase == 3 && countActiveSatellitesAnyState() < 2) {
            // In Phase 3, slowly regenerate fractured Solar Shards so players always have Shards to catch & hurl
            fpSatRespawnTimer += dt;
            if (fpSatRespawnTimer >= 524288) { // 8.0s
                fpSatRespawnTimer = 0;
                for (int i = 0; i < MAX_SATS; i++) {
                    if (satState[i] == SAT_DEAD) {
                        spawnSatelliteInSlot(i, (fpAuraRot + i * ANGLE_90) & ANGLE_MASK);
                        BossBridge.spawnEffect(22, 3, bossPos, 85196);
                        break;
                    }
                }
            }
        }

        // Generous mid-air claw snatch eligibility
        boolean canPlayerGrabSat = (player != null && player.crashState == 0
                && player.grabbedObj == null
                && (player.chainState == ObjPlayer.eChainStateExpanding || player.chainState == ObjPlayer.eChainStateDown)
                && player.clawState == ObjPlayer.eClawStateOpen
                && player.fpGrabLockTimer <= 0);
        int grabRadius = canPlayerGrabSat ? (BossBridge.getClawGrabRadiusForSatellite() + 131072) : 0; // +2.0m generous arcade catch

        int orbitSpeed;
        int rx;
        int ry;
        if (activeBossId == BOSS_VALKYRIE) {
            orbitSpeed = (bossPhase >= 2) ? 3145728 : 2490368;
            rx = 655360; // 10.0m wide escort figure-8
            ry = 327680; // 5.0m
        } else if (activeBossId == BOSS_ICARUS) {
            orbitSpeed = (bossPhase >= 2) ? 2883584 : 2228224;
            rx = 524288; // 8.0m tether radius
            ry = 360448; // 5.5m
        } else {
            // ARCHON-ZERO: P1 wide orbital (9.5m x 5.2m), P2 tight Phalanx wall (5.8m x 3.8m), P3 fast erratic (8.2m x 4.8m)
            if (bossPhase == 2) {
                orbitSpeed = 3670016;
                rx = 380109; // 5.8m tight rotating Phalanx shield wall
                ry = 249037; // 3.8m
            } else if (bossPhase == 3) {
                orbitSpeed = 4587520;
                rx = 537395; // 8.2m
                ry = 314573; // 4.8m
            } else {
                orbitSpeed = 2359296;
                rx = 622592; // 9.5m
                ry = 340787; // 5.2m
            }
        }

        for (int i = 0; i < MAX_SATS; i++) {
            int st = satState[i];
            if (st == SAT_DEAD) {
                continue;
            }

            if (st == SAT_ORBIT) {
                int dirSign = (activeBossId == BOSS_ARCHON && bossPhase == 3 && (i & 1) == 1) ? -1 : 1;
                satOrbitAngle[i] = (satOrbitAngle[i] + dirSign * (int) (((long) orbitSpeed * ldt) >> 16)) & ANGLE_MASK;
                int ang = satOrbitAngle[i];
                int sinA = FixedPoint.sinLut(ang);
                int cosA = FixedPoint.sinLut((ang + ANGLE_90) & ANGLE_MASK);
                // Valkyrie drones weave a subtle figure-8 (sin(2*ang)) for organic escort motion
                int yWave = (activeBossId == BOSS_VALKYRIE) ? FixedPoint.sinLut((ang << 1) & ANGLE_MASK) : sinA;
                int destX = clampWorldX(bossPos[0] + (int) (((long) cosA * (long) rx) >> 16));
                int destY = bossPos[1] + (int) (((long) yWave * (long) ry) >> 16);
                if (destY < SKY_MIN_Y) {
                    destY = SKY_MIN_Y;
                }
                if (BossBridge.isPointInSolidTerrain(destX, destY)) {
                    destY = bossPos[1];
                }
                satX[i] = satX[i] + ((destX - satX[i]) >> 2);
                satY[i] = satY[i] + ((destY - satY[i]) >> 2);
                satRot[i] = (activeBossId == BOSS_ARCHON) ? ((ang + ANGLE_90) & ANGLE_MASK)
                        : ((activeBossId == BOSS_ICARUS) ? ((fpAuraRot + i * ANGLE_90) & ANGLE_MASK) : 0);

                // Satellite autonomous attacks / dives / proximity mines
                if (player != null && player.crashState == 0 && isBossVisibleOnScreen() && fpStaggerTimer <= 0) {
                    satAttackTimer[i] -= dt;
                    if (satAttackTimer[i] <= 0) {
                        if (activeBossId == BOSS_VALKYRIE) {
                            if (bossPhase >= 2 && (i & 1) == 0) {
                                // P2 Synchronized Pincer Dive! (0.85s lock sightline -> dive past player)
                                satState[i] = SAT_DIVE_OR_MINE;
                                satTimer[i] = 55706; // 0.85s lock -> then dives for 1.2s
                                satVx[i] = player.fpPos[0]; // store aim target
                                satVy[i] = player.fpPos[1];
                                satAttackTimer[i] = 360448; // 5.5s
                            } else {
                                fireSatelliteDart(i, player, 5, 0xFF8822, 3670016); // slow 56 m/s drone dart
                                satAttackTimer[i] = 229376 + (i * 26214); // ~3.5s
                            }
                        } else if (activeBossId == BOSS_ARCHON) {
                            if (bossPhase == 3 && !hasAnyDiveOrMineSat()) {
                                // P3 Detach 1 Charged Fracture-Shard Proximity Solar Mine (5.0s fuse, grabbable!)
                                satState[i] = SAT_DIVE_OR_MINE;
                                satTimer[i] = 327680; // 5.0s fuse
                                satVx[i] = 0;
                                satVy[i] = 0;
                                satAttackTimer[i] = 393216;
                            } else if (bossPhase == 1) {
                                fireSatelliteDart(i, player, 14, 0xFFD85A, 4587520); // P1 orbital shard lance
                                satAttackTimer[i] = 249037 + (i * 32768);
                            } else {
                                satAttackTimer[i] = 196608;
                            }
                        } else {
                            satAttackTimer[i] = 196608;
                        }
                    }
                }
            } else if (st == SAT_DIVE_OR_MINE) {
                if (activeBossId == BOSS_VALKYRIE) {
                    // Phase 1: 0.85s lock-on telegraph (satTimer > 0), Phase 2: high-speed swoop (satTimer <= 0 down to -78643)
                    satTimer[i] -= dt;
                    if (satTimer[i] > 0) {
                        if (player != null) {
                            satVx[i] = player.fpPos[0];
                            satVy[i] = player.fpPos[1];
                        }
                    } else {
                        if (satTimer[i] + dt > 0) {
                            // Launch dive impulse!
                            tempDir[0] = satVx[i] - satX[i];
                            tempDir[1] = satVy[i] - satY[i];
                            VecMath.norm2d(tempDir, tempDir);
                            satVx[i] = (int) (((long) tempDir[0] * 3407872L) >> 16); // 52 m/s dive
                            satVy[i] = (int) (((long) tempDir[1] * 3407872L) >> 16);
                            SoundBank.sfxPlay(80, false, 78, 0);
                        }
                        int nx = clampWorldX(satX[i] + (int) (((long) satVx[i] * ldt) >> 16));
                        int ny = satY[i] + (int) (((long) satVy[i] * ldt) >> 16);
                        if (ny < SKY_MIN_Y) {
                            ny = SKY_MIN_Y;
                        }
                        if (!BossBridge.isPointInSolidTerrain(nx, ny)) {
                            satX[i] = nx;
                            satY[i] = ny;
                        }
                        if (player != null && player.crashState == 0) {
                            tempPos[0] = satX[i];
                            tempPos[1] = satY[i];
                            if (GameObj.isPointInsideRangeOfPoint(tempPos, player.fpPos, 170394)) {
                                int dmg = computePlayerIncomingBossDamage(18);
                                if (dmg > 0) {
                                    player.inflictPointDamage(dmg, true, false, false, player.fpPos);
                                }
                                satState[i] = SAT_ORBIT;
                                continue;
                            }
                        }
                        if (satTimer[i] <= -78643) { // 1.2s dive done -> return to orbit
                            satState[i] = SAT_ORBIT;
                        }
                    }
                } else {
                    // Archon P3 Fracture-Shard Proximity Solar Mine (5.0s fuse, drifts toward player, GRABBABLE!)
                    satTimer[i] -= dt;
                    satRot[i] = (satRot[i] + (int) ((12582912L * ldt) >> 16)) & ANGLE_MASK;
                    if (player != null) {
                        tempDir[0] = player.fpPos[0] - satX[i];
                        tempDir[1] = player.fpPos[1] - satY[i];
                        VecMath.norm2d(tempDir, tempDir);
                        int mineSpd = 1179648; // 18 m/s steady drift (easy to catch or dodge!)
                        int nx = clampWorldX(satX[i] + (int) (((long) tempDir[0] * (long) mineSpd * ldt) >> 32));
                        int ny = satY[i] + (int) (((long) tempDir[1] * (long) mineSpd * ldt) >> 32);
                        if (ny < SKY_MIN_Y) {
                            ny = SKY_MIN_Y;
                        }
                        if (!BossBridge.isPointInSolidTerrain(nx, ny)) {
                            satX[i] = nx;
                            satY[i] = ny;
                        }
                    }
                    tempPos[0] = satX[i];
                    tempPos[1] = satY[i];
                    boolean nearPlayer = (player != null && player.crashState == 0
                            && GameObj.isPointInsideRangeOfPoint(tempPos, player.fpPos, 216269));
                    if (satTimer[i] <= 0 || nearPlayer) {
                        BossBridge.spawnEffect(43, 2, tempPos, 98304);
                        BossBridge.spawnEffect(2, 1, tempPos, 98304);
                        SoundBank.sfxPlay(2, false, 95, 0);
                        if (player != null && player.crashState == 0
                                && GameObj.isPointInsideRangeOfPoint(tempPos, player.fpPos, 393216)) {
                            int dmg = computePlayerIncomingBossDamage(38);
                            if (dmg > 0) {
                                player.inflictPointDamage(dmg, true, false, false, player.fpPos);
                            }
                            PlatformBridge.triggerHaptic(35);
                        }
                        satState[i] = SAT_DEAD;
                        continue;
                    }
                }
            } else if (st == SAT_STUNNED) {
                satTimer[i] -= dt;
                satRot[i] = (satRot[i] + (int) ((14680064L * ldt) >> 16)) & ANGLE_MASK;
                satVx[i] = (satVx[i] * 92) / 100;
                satVy[i] = (satVy[i] * 92) / 100;
                int nx = clampWorldX(satX[i] + (int) (((long) satVx[i] * ldt) >> 16));
                int ny = satY[i] + (int) (((long) satVy[i] * ldt) >> 16);
                if (ny >= SKY_MIN_Y && !BossBridge.isPointInSolidTerrain(nx, ny)) {
                    satX[i] = nx;
                    satY[i] = ny;
                }
                if (satTimer[i] <= 0) {
                    satState[i] = SAT_ORBIT;
                }
            } else if (st == SAT_GRABBED) {
                GameObj proxy = satProxy[i];
                if (proxy == null || proxy.deleted) {
                    BossBridge.releaseSatelliteProxy(i);
                    satProxy[i] = null;
                    satState[i] = SAT_DEAD;
                    continue;
                }
                if (player == null || player.grabbedObj != proxy) {
                    // Player whipped / released the captured satellite -> SAT_THROWN!
                    satState[i] = SAT_THROWN;
                    satTimer[i] = 262144; // 4.0s flight fuse
                    satX[i] = proxy.fpPos[0];
                    satY[i] = proxy.fpPos[1];
                    satRot[i] = proxy.fpRot;
                    continue;
                }
                satX[i] = proxy.fpPos[0];
                satY[i] = proxy.fpPos[1];
                satRot[i] = proxy.fpRot;
                satTimer[i] -= dt;
                if (satTimer[i] <= 0) {
                    // 6.0s overload hold fuse -> safe burst away from claw
                    player.forceDrop = true;
                    tempPos[0] = satX[i];
                    tempPos[1] = satY[i];
                    BossBridge.spawnEffect(37, 2, tempPos, 78643);
                    BossBridge.releaseSatelliteProxy(i);
                    satProxy[i] = null;
                    satState[i] = SAT_DEAD;
                }
                continue;
            } else if (st == SAT_THROWN) {
                GameObj proxy = satProxy[i];
                if (proxy == null || proxy.deleted || proxy.atRest) {
                    tempPos[0] = satX[i];
                    tempPos[1] = satY[i];
                    BossBridge.spawnEffect(2, 1, tempPos, 65536);
                    SoundBank.sfxPlay(3, false, 82, 0);
                    BossBridge.releaseSatelliteProxy(i);
                    satProxy[i] = null;
                    satState[i] = SAT_DEAD;
                    continue;
                }
                satX[i] = proxy.fpPos[0];
                satY[i] = proxy.fpPos[1];
                satRot[i] = (satRot[i] + (int) ((16777216L * ldt) >> 16)) & ANGLE_MASK;
                satTimer[i] -= dt;

                // Subtle 12 deg/s magnetic homing assist when thrown >= 10 m/s within ~35 deg of boss!
                int spd = VecMath.len2d(proxy.fpVel);
                if (spd >= 655360) {
                    tempDir[0] = bossPos[0] - proxy.fpPos[0];
                    tempDir[1] = bossPos[1] - proxy.fpPos[1];
                    VecMath.norm2d(tempDir, tempDir);
                    int vxNorm = (int) ((((long) proxy.fpVel[0]) << 16) / (long) spd);
                    int vyNorm = (int) ((((long) proxy.fpVel[1]) << 16) / (long) spd);
                    long dot = (((long) vxNorm * (long) tempDir[0]) + ((long) vyNorm * (long) tempDir[1])) >> 16;
                    if (dot >= 53000L) { // cos(36 deg) ~= 0.809 -> 53018 FP
                        int steerX = (int) (((long) tempDir[0] * (long) spd) >> 16);
                        int steerY = (int) (((long) tempDir[1] * (long) spd) >> 16);
                        proxy.fpVel[0] = (proxy.fpVel[0] * 7 + steerX) >> 3;
                        proxy.fpVel[1] = (proxy.fpVel[1] * 7 + steerY) >> 3;
                    }
                }
                if (emitThrownTrail) {
                    tempPos[0] = satX[i];
                    tempPos[1] = satY[i];
                    BossBridge.spawnEffect(23, 1, tempPos, 49152);
                }

                // Check thrown satellite collision against Boss hull!
                if (isBossVisibleOnScreen() && isCircleIntersectingBossEllipse(proxy.fpPos, SAT_HIT_RADIUS + 65536)) {
                    onThrownSatelliteHitBoss(i, proxy.fpPos);
                    continue;
                }
                if (satTimer[i] <= 0) {
                    BossBridge.releaseSatelliteProxy(i);
                    satProxy[i] = null;
                    satState[i] = SAT_DEAD;
                }
                continue;
            }

            // Try instant mid-air claw snatch on ORBIT / DIVE_OR_MINE / STUNNED satellites!
            if (canPlayerGrabSat) {
                tempPos[0] = satX[i];
                tempPos[1] = satY[i];
                if (GameObj.isPointInsideRangeOfPoint(player.fpPosClawGrab, tempPos, grabRadius)) {
                    GameObj proxy = BossBridge.spawnSatelliteProxy(i, satX[i], satY[i], 131072);
                    if (proxy != null && BossBridge.attachSatelliteToPlayerClaw(player, proxy)) {
                        satProxy[i] = proxy;
                        satState[i] = SAT_GRABBED;
                        satTimer[i] = 393216; // 6.0s overload hold fuse
                        canPlayerGrabSat = false;
                        RebornShipSystems.onClawMasteryAction(1);
                        PlatformBridge.triggerHaptic(25);
                        if (activeBossId == BOSS_ICARUS) {
                            fpTetherSnapFxTimer = 16384; // 0.25s whip recoil
                            snapSrcX = bossPos[0];
                            snapSrcY = bossPos[1];
                            snapDstX = satX[i];
                            snapDstY = satY[i];
                            BossBridge.spawnEffect(37, 3, tempPos, 85196);
                            showWorldCallout(STR_TETHER_SNAPPED, 0xFF38E8FF, tempPos);
                        } else if (activeBossId == BOSS_ARCHON) {
                            BossBridge.spawnEffect(37, 3, tempPos, 85196);
                            showWorldCallout(STR_SHARD_RIPPED, 0xFFFFD25A, tempPos);
                        } else {
                            BossBridge.spawnEffect(23, 3, tempPos, 78643);
                            showWorldCallout(STR_DRONE_CAPTURED, 0xFFFFC866, tempPos);
                        }
                    } else if (proxy != null) {
                        BossBridge.releaseSatelliteProxy(i);
                    }
                }
            }
        }
    }

    private static boolean hasAnyDiveOrMineSat() {
        for (int i = 0; i < MAX_SATS; i++) {
            if (satState[i] == SAT_DIVE_OR_MINE) {
                return true;
            }
        }
        return false;
    }

    private static void fireSatelliteDart(int slot, ObjPlayer player, int dmgHp, int tintRgb, int spdFp) {
        tempPos[0] = satX[slot];
        tempPos[1] = satY[slot];
        tempDir[0] = player.fpPos[0] - tempPos[0];
        tempDir[1] = player.fpPos[1] - tempPos[1];
        VecMath.norm2d(tempDir, tempDir);
        ObjBullet b = ObjBullet.spawn(ObjBullet.eTypeHeli, tempPos, tempDir);
        if (b != null) {
            int prePlayerFP = normalizeBossDamageForPlayer(scaleByApexDmg(dmgHp) << 16);
            b.fpDamage = (int) ((((long) prePlayerFP) << 16) / (long) ObjBullet.cfpGlobalPlayerDamageScale);
            b.tintColor = tintRgb;
            b.fpScale = 98304;
            b.fpVel[0] = (int) (((long) tempDir[0] * (long) spdFp) >> 16);
            b.fpVel[1] = (int) (((long) tempDir[1] * (long) spdFp) >> 16);
            b.fpLifeTime = 147456; // 2.25s
            registerBossBullet(b.uid, activeBossId, dmgHp);
        }
        BossBridge.spawnEffect(26, 1, tempPos, 52428);
    }

    private static void onThrownSatelliteHitBoss(int slot, int[] hitPos) {
        BossBridge.releaseSatelliteProxy(slot);
        satProxy[slot] = null;
        satState[slot] = SAT_DEAD;

        int counterDmg = BOSS_SAT_COUNTER_DMG[activeBossId];
        int counterPoise = BOSS_SAT_COUNTER_POISE[activeBossId];
        int applied = applyBossDamageInternal(counterDmg, false, true, false, true, -1, counterDmg + 16, counterPoise, hitPos);

        // Dramatic signature payoff regardless of Hyper-Armor
        triggerHitStop(HITSTOP_DEFAULT_FP);
        triggerShockwave(BOSS_BAR_COLORS[activeBossId]);
        if (GameScreen.game != null) {
            GameScreen.game.requestScreenShake(196608);
        }
        PlatformBridge.triggerHaptic(45);
        BossBridge.spawnEffect(37, 4, bossPos, 114688);
        BossBridge.spawnEffect(38, 2, bossPos, 114688);
        BossBridge.spawnEffect(2, 2, hitPos, 98304);
        SoundBank.sfxPlay(35, false, 100, 0);
        RebornShipSystems.onClawMasteryAction(2);
        CampaignManager.onBossSatelliteCounterHit(activeBossId);

        if (activeBossId == BOSS_VALKYRIE) {
            defenseActive = false;
            applySignatureStagger(BOSS_SHATTER_STAGGER[0], true);
            spawnDebrisBurst(bossPos[0], bossPos[1], 0xFFFF9933, 6);
            showWorldCallout(STR_HIVE_OVERLOAD, 0xFFFF9933, bossPos);
            spawnFloatingPopup(bossPos[0], bossPos[1] - 229376, STR_POP_OVERLOAD, 0xFFFFCC44);
        } else if (activeBossId == BOSS_ICARUS) {
            // Direct thrown Relay Pod short-circuits ALL remaining tethered pods & collapses Aegis!
            for (int k = 0; k < MAX_SATS; k++) {
                if (satState[k] == SAT_ORBIT || satState[k] == SAT_STUNNED) {
                    tempPos2[0] = satX[k];
                    tempPos2[1] = satY[k];
                    BossBridge.spawnEffect(37, 2, tempPos2, 78643);
                    satState[k] = SAT_DEAD;
                }
            }
            defenseActive = false;
            fpShieldRebuildTimer = 0;
            applySignatureStagger(BOSS_SHATTER_STAGGER[1], true);
            spawnDebrisBurst(bossPos[0], bossPos[1], 0xFF38E8FF, 8);
            showWorldCallout(STR_AEGIS_SHATTERED, 0xFF38E8FF, bossPos);
            spawnFloatingPopup(bossPos[0], bossPos[1] - 229376, STR_POP_SHATTER, 0xFF66F4FF);
        } else if (activeBossId == BOSS_ARCHON) {
            boolean wasPhalanx = (bossPhase == 2 && defenseActive);
            if (wasPhalanx) {
                defenseActive = false;
                fpDefenseTimer = 0;
            }
            applySignatureStagger(BOSS_SHATTER_STAGGER[3], true);
            spawnDebrisBurst(bossPos[0], bossPos[1], wasPhalanx ? 0xFFFFD25A : 0xFF32F5D0, 8);
            showWorldCallout(wasPhalanx ? STR_PHALANX_BREACHED : STR_MONOLITH_SHATTER, 0xFFFFD25A, bossPos);
            spawnFloatingPopup(bossPos[0], bossPos[1] - 262144, wasPhalanx ? STR_POP_BREACH : STR_POP_SHATTER, 0xFFFFE478);
        }

        if (applied > 0) {
            spawnDamagePopup(hitPos[0], hitPos[1] - 98304, applied, 0xFFFFFFFF);
        }
    }

    // =========================================================================
    // NIGHTSHADE-9 HOLOGRAPHIC MIRROR-CLONES (ZERO EXTRA TEXTURES!)
    // =========================================================================

    private static void startNightshadeMirage(GameLogic game, ObjPlayer player) {
        int viewW = game.rectVisible[2] > 1310720 ? game.rectVisible[2] : 3932160;
        int flankX = (int) (((long) viewW * 26L) / 100L);
        if (flankX < 786432) {
            flankX = 786432;
        }
        int baseX = player.fpPos[0];
        int baseY = player.fpPos[1] - 327680;
        if (baseY < SKY_MIN_Y) {
            baseY = SKY_MIN_Y;
        }

        // 3 Pincer Triangle slots: 0=Left High, 1=Right High, 2=Overhead Apex (zero-alloc scratch)
        mirageSlotX[0] = clampWorldX(baseX - flankX);
        mirageSlotX[1] = clampWorldX(baseX + flankX);
        mirageSlotX[2] = clampWorldX(baseX);
        mirageSlotY[0] = baseY;
        mirageSlotY[1] = baseY;
        mirageSlotY[2] = (baseY - 262144) < SKY_MIN_Y ? SKY_MIN_Y : (baseY - 262144);
        int realSlot = GameLogic.randRange(0, 2);
        bossFlankRight = (realSlot == 1);
        mirageSwapDone = false;
        fpMirageFadeFP = 0;

        int mIdx = 0;
        for (int s = 0; s < 3 && mIdx < MAX_MIRAGES; s++) {
            if (s == realSlot) {
                continue;
            }
            mirageActive[mIdx] = true;
            mirageX[mIdx] = bossPos[0]; // Smooth glide out from Nightshade center (zero pop!)
            mirageY[mIdx] = bossPos[1];
            mirageTargetX[mIdx] = mirageSlotX[s];
            mirageTargetY[mIdx] = mirageSlotY[s];
            mirageShotTimer[mIdx] = 117965 + mIdx * 45875;
            mIdx++;
        }

        defenseActive = true;
        fpDefenseTimer = 380109; // 5.8s Mirage formation
        fpDashTimer = 52429;
        BossBridge.spawnEffect(38, 1, bossPos, 85196);
        SoundBank.sfxPlay(180, false, 85, 0);
    }

    private static void updateNightshadeMirages(GameLogic game, ObjPlayer player, int dt) {
        if (!hasAnyActiveMirage()) {
            fpMirageFadeFP = 0;
            return;
        }
        // Smooth 0.30s holo clone materialization fade-in (and 0.45s fade-out at timer end)
        if (fpMirageFadeFP < FP_ONE) {
            fpMirageFadeFP += (dt * 10) / 3;
            if (fpMirageFadeFP > FP_ONE) {
                fpMirageFadeFP = FP_ONE;
            }
        }
        int viewW = game.rectVisible[2] > 1310720 ? game.rectVisible[2] : 3932160;
        int flankX = (int) (((long) viewW * 26L) / 100L);
        if (flankX < 786432) {
            flankX = 786432;
        }

        // P2 mid-cycle Cross-Screen Swap!
        if (bossPhase >= 2 && !mirageSwapDone && fpDefenseTimer <= 196608) {
            mirageSwapDone = true;
            bossFlankRight = !bossFlankRight;
            int swapTx = mirageTargetX[0];
            mirageTargetX[0] = mirageTargetX[1];
            mirageTargetX[1] = swapTx;
            BossBridge.spawnEffect(33, 2, bossPos, 78643);
        }

        for (int i = 0; i < MAX_MIRAGES; i++) {
            if (!mirageActive[i]) {
                continue;
            }
            // Keep pincer slots anchored around player's open-sky zone
            int desiredX = clampWorldX(player.fpPos[0] + (i == 0 ? (bossFlankRight ? -flankX : flankX) : 0));
            int desiredY = player.fpPos[1] - (i == 1 ? 524288 : 327680);
            int surf = getNeighborhoodSurfaceY(desiredX, 262144) - BOSS_SKY_CLEARANCE[BOSS_NIGHTSHADE];
            if (desiredY > surf) {
                desiredY = surf;
            }
            if (desiredY < SKY_MIN_Y) {
                desiredY = SKY_MIN_Y;
            }
            mirageTargetX[i] = desiredX;
            mirageTargetY[i] = desiredY;

            // Smooth 0.35s glide convergence
            mirageX[i] = mirageX[i] + ((mirageTargetX[i] - mirageX[i]) >> 2);
            mirageY[i] = mirageY[i] + ((mirageTargetY[i] - mirageY[i]) >> 2);

            // Clones fire weak cyan holo-darts (6 HP)
            if (player.crashState == 0 && fpStaggerTimer <= 0) {
                mirageShotTimer[i] -= dt;
                if (mirageShotTimer[i] <= 0) {
                    mirageShotTimer[i] = 170394; // 2.6s
                    tempPos[0] = mirageX[i];
                    tempPos[1] = mirageY[i];
                    tempDir[0] = player.fpPos[0] - tempPos[0];
                    tempDir[1] = player.fpPos[1] - tempPos[1];
                    VecMath.norm2d(tempDir, tempDir);
                    ObjBullet b = ObjBullet.spawn(ObjBullet.eTypeHeli, tempPos, tempDir);
                    if (b != null) {
                        int preFP = normalizeBossDamageForPlayer(scaleByApexDmg(6) << 16);
                        b.fpDamage = (int) ((((long) preFP) << 16) / (long) ObjBullet.cfpGlobalPlayerDamageScale);
                        b.tintColor = 0x55E8FF;
                        b.fpScale = 98304;
                        b.fpVel[0] = (int) (((long) tempDir[0] * 4980736L) >> 16); // 76 m/s
                        b.fpVel[1] = (int) (((long) tempDir[1] * 4980736L) >> 16);
                        b.fpLifeTime = 147456;
                        registerBossBullet(b.uid, BOSS_NIGHTSHADE, 6);
                    }
                }
            }
        }
    }

    private static void shatterNightshadeDecoy(int mIdx) {
        if (mIdx < 0 || mIdx >= MAX_MIRAGES || !mirageActive[mIdx]) {
            return;
        }
        mirageActive[mIdx] = false;
        feedbackSrcX = mirageX[mIdx];
        feedbackSrcY = mirageY[mIdx];
        fpFeedbackArcTimer = 29491; // 0.45s crackling cyan feedback arc into real Nightshade!
        fpRevealReticleTimer = 163840; // 2.5s crimson TARGET REVEALED reticle on real Nightshade!

        tempPos[0] = feedbackSrcX;
        tempPos[1] = feedbackSrcY;
        BossBridge.spawnEffect(37, 3, tempPos, 98304);
        BossBridge.spawnEffect(46, 4, tempPos, 78643);
        spawnDebrisBurst(feedbackSrcX, feedbackSrcY, 0xFFB858FF, 5);
        SoundBank.sfxPlay(35, false, 88, 0);
        PlatformBridge.triggerHaptic(28);
        CampaignManager.onBossSatelliteCounterHit(BOSS_NIGHTSHADE);

        int applied = applyBossDamageInternal(12, false, false, false, true, -1, 16, 35, bossPos);
        if (applied > 0) {
            spawnDamagePopup(bossPos[0], bossPos[1] - 131072, applied, 0xFF66F4FF);
        }
        spawnFloatingPopup(feedbackSrcX, feedbackSrcY - 131072, STR_POP_DECOY, 0xFF70D8FF);
        showWorldCallout(STR_DECOY_SHATTERED, 0xFF38E8FF, tempPos);
        showWorldCallout(STR_TARGET_REVEALED, 0xFFFF3355, bossPos);

        fpDefenseTimer >>= 1; // cut remaining Mirage duration in half!
        if (!hasAnyActiveMirage()) {
            // Both decoys shattered -> Mirage collapses & staggers real Nightshade!
            defenseActive = false;
            fpDefenseTimer = 0;
            fpDefenseCycleTimer = 0;
            applySignatureStagger(98304, true); // 1.5s exposed stagger
            triggerShockwave(0xFFD048FF);
        }
    }

    private static void shatterAllMiragesFromRealHit(int[] hitPos) {
        for (int i = 0; i < MAX_MIRAGES; i++) {
            if (mirageActive[i]) {
                mirageActive[i] = false;
                tempPos2[0] = mirageX[i];
                tempPos2[1] = mirageY[i];
                BossBridge.spawnEffect(37, 3, tempPos2, 98304);
                spawnDebrisBurst(mirageX[i], mirageY[i], 0xFFE066FF, 4);
            }
        }
        fpMirageFadeFP = 0;
        defenseActive = false;
        fpDefenseTimer = 0;
        fpDefenseCycleTimer = 0;
        fpRevealReticleTimer = 0;
        triggerHitStop(HITSTOP_DEFAULT_FP);
        triggerShockwave(0xFFD048FF);
        if (GameScreen.game != null) {
            GameScreen.game.requestScreenShake(163840);
        }
        PlatformBridge.triggerHaptic(40);
        applySignatureStagger(BOSS_SHATTER_STAGGER[BOSS_NIGHTSHADE], true);
        showWorldCallout(STR_MIRAGE_CRASHED, 0xFFE066FF, bossPos);
        spawnFloatingPopup(bossPos[0], bossPos[1] - 229376, STR_POP_CRASH, 0xFFE888FF);
        CampaignManager.onBossSatelliteCounterHit(BOSS_NIGHTSHADE);
    }

    private static boolean checkModuleHitOnSatellitesOrMirages(
            int[] pos, int radius, int shipIdx, boolean disrupts, boolean gravSlow, boolean canShatter) {
        boolean hitAny = false;
        if (activeBossId == BOSS_NIGHTSHADE) {
            for (int i = 0; i < MAX_MIRAGES; i++) {
                if (!mirageActive[i]) {
                    continue;
                }
                tempPos[0] = mirageX[i];
                tempPos[1] = mirageY[i];
                if (GameObj.isPointInsideRangeOfPoint(pos, tempPos, radius + 229376)) {
                    // Xenoclaw Micro-Swarm (shipIdx == 4) auto-ignores decoys to lock onto real core!
                    if (shipIdx == 4) {
                        continue;
                    }
                    shatterNightshadeDecoy(i);
                    hitAny = true;
                }
            }
            return hitAny;
        }

        // EMP (0), Kinetic Pulse (1), Hornet Precision Lance (2), Gravity Well (3), Solaris Beam (5) can stun/dislodge satellites!
        for (int i = 0; i < MAX_SATS; i++) {
            if (satState[i] != SAT_ORBIT && satState[i] != SAT_DIVE_OR_MINE) {
                continue;
            }
            tempPos[0] = satX[i];
            tempPos[1] = satY[i];
            if (GameObj.isPointInsideRangeOfPoint(pos, tempPos, radius + SAT_HIT_RADIUS)) {
                if (shipIdx == 5 && canShatter) {
                    // Solaris Singularity Beam shatters satellites outright
                    BossBridge.spawnEffect(37, 3, tempPos, 85196);
                    satState[i] = SAT_DEAD;
                    hitAny = true;
                } else if (disrupts || gravSlow || shipIdx == 1 || shipIdx == 2) {
                    // Stuns Drone/Pod/Shard into easy-grab 3.5s hover & snaps Icarus tether!
                    satState[i] = SAT_STUNNED;
                    satTimer[i] = 229376; // 3.5s
                    satVx[i] = 0;
                    satVy[i] = 0;
                    BossBridge.spawnEffect(37, 2, tempPos, 78643);
                    SoundBank.sfxPlay(60, false, 85, 0);
                    hitAny = true;
                }
            }
        }
        return hitAny;
    }

    // =========================================================================
    // BOSS DEFENSES, ATTACK PATTERNS & DUAL SCISSOR SOLAR BEAMS
    // =========================================================================

    private static int getDesiredFlankPerc() {
        switch (activeBossId) {
            case BOSS_VALKYRIE:
                return defenseActive ? 28 : 25;
            case BOSS_ICARUS:
                return defenseActive ? 26 : 22;
            case BOSS_NIGHTSHADE:
                return defenseActive ? 30 : 24;
            case BOSS_ARCHON:
                return beamActive ? 20 : 26;
            default:
                return 24;
        }
    }

    private static int getBossTrailPreset() {
        switch (activeBossId) {
            case BOSS_VALKYRIE:
                return 10;
            case BOSS_ICARUS:
                return defenseActive ? 33 : 44;
            case BOSS_NIGHTSHADE:
                return defenseActive ? 33 : 46;
            case BOSS_ARCHON:
                return (bossPhase == 3) ? 23 : 22;
            default:
                return 44;
        }
    }

    private static void updateBossDefenseState(GameLogic game, ObjPlayer player, boolean visible, boolean playerOpenSky, int dt) {
        if (!visible || !playerOpenSky) {
            return;
        }
        switch (activeBossId) {
            case BOSS_VALKYRIE:
                // Dorsal Carapace stays engaged while >= 2 Escort Wasp-Drones are alive!
                defenseActive = (countLiveOrbitSatellites() >= 2);
                break;

            case BOSS_ICARUS:
                // Aegis Forcefield stays active while >= 1 Tethered Relay Pod is in ORBIT!
                // Icarus KEEPS SHOOTING while shielded (zero pacifist shield!).
                defenseActive = (countLiveOrbitSatellites() >= 1);
                break;

            case BOSS_NIGHTSHADE:
                if (hasAnyActiveMirage()) {
                    defenseActive = true;
                    fpDefenseTimer -= dt;
                    if (fpDefenseTimer <= 0) {
                        for (int i = 0; i < MAX_MIRAGES; i++) {
                            mirageActive[i] = false;
                        }
                        defenseActive = false;
                        fpDefenseCycleTimer = 0;
                    }
                } else {
                    defenseActive = false;
                    fpDefenseCycleTimer += dt;
                    if (fpDefenseCycleTimer >= 425984 && fpTelegraphTimer <= 0) { // every 6.5s
                        fpDefenseCycleTimer = 0;
                        startNightshadeMirage(game, player);
                    }
                }
                break;

            case BOSS_ARCHON:
                // Phase 2 Phalanx Shield Wall stays active while >= 2 Shards remain in orbit OR timed barrier
                if (bossPhase == 2) {
                    if (fpDefenseTimer > 0) {
                        fpDefenseTimer -= dt;
                        defenseActive = true;
                    } else {
                        defenseActive = (countLiveOrbitSatellites() >= 2);
                    }
                } else if (defenseActive) {
                    fpDefenseTimer -= dt;
                    if (fpDefenseTimer <= 0) {
                        defenseActive = false;
                    }
                }
                break;
        }
    }

    private static void updateBossAttacks(ObjPlayer player, boolean visible, boolean playerOpenSky, int dt) {
        // Hardcore v3: Project Icarus NEVER stops shooting while its Relay Pod Aegis is up!
        boolean canAttack = visible && playerOpenSky && player.crashState == 0;
        if (!canAttack) {
            fpTelegraphTimer = 0;
            return;
        }

        if (fpTelegraphTimer > 0) {
            if (activeBossId == BOSS_VALKYRIE
                    || (activeBossId == BOSS_ARCHON && nextAttackKind == 2)
                    || (activeBossId == BOSS_NIGHTSHADE && nextAttackKind == 1)) {
                updateTelegraphAimLine(player);
            }
            fpTelegraphTimer -= dt;
            if (fpTelegraphTimer <= 0) {
                fpTelegraphTimer = 0;
                executeBossAttack(player);
                fpAttackTimer = 0;
            }
            return;
        }

        fpAttackTimer += dt;
        int cycle = BOSS_ATTACK_CYCLE[activeBossId];
        if (activeBossId == BOSS_ARCHON && bossPhase == 3) {
            cycle = 104858; // 1.60s P3 Eclipse Overdrive cadence
        } else if (reportedHalfOrP2 && activeBossId != BOSS_ARCHON) {
            cycle = (cycle * 84) / 100;
        }
        // Apply Apex Threat Rank cadence boost
        cycle = (cycle * APEX_CADENCE_MULT_PERC[activeApexRank]) / 100;

        if (fpAttackTimer >= cycle && BossBridge.isHullInOpenSky(bossPos[0], bossPos[1], 163840, 131072)) {
            chooseNextAttackKind();
            fpTelegraphMax = (activeBossId == BOSS_ARCHON && nextAttackKind == 2)
                    ? ARCHON_BEAM_TELEGRAPH
                    : BOSS_TELEGRAPH_DUR[activeBossId];
            fpTelegraphTimer = fpTelegraphMax;
            updateTelegraphAimLine(player);
            SoundBank.sfxPlay(181, false, 90, 0);
            getBossMuzzleWorldPos(muzzlePos);
            BossBridge.spawnEffect(activeBossId == BOSS_ARCHON ? 22 : 23, 3, muzzlePos, 78643);
        }
    }

    private static void chooseNextAttackKind() {
        if (activeBossId == BOSS_ARCHON) {
            if (bossPhase >= 2) {
                int mod = attackIndex % 3;
                nextAttackKind = (mod == 0) ? 2 : (mod == 1 ? 0 : 1);
            } else {
                nextAttackKind = (attackIndex & 1);
            }
        } else if (activeBossId == BOSS_NIGHTSHADE) {
            nextAttackKind = (attackIndex & 1) == 0 ? 1 : 0;
        } else {
            nextAttackKind = (attackIndex & 1);
        }
    }

    private static void updateTelegraphAimLine(ObjPlayer player) {
        getBossMuzzleWorldPos(muzzlePos);
        tempDir[0] = player.fpPos[0] - muzzlePos[0];
        tempDir[1] = player.fpPos[1] - muzzlePos[1];
        VecMath.norm2d(tempDir, tempDir);
        int range = 2883584; // 44m
        int endX = muzzlePos[0] + (int) (((long) tempDir[0] * (long) range) >> 16);
        int endY = muzzlePos[1] + (int) (((long) tempDir[1] * (long) range) >> 16);
        BossBridge.raycastBeamEnd(muzzlePos[0], muzzlePos[1], endX, endY, telegraphAimEnd);
    }

    private static void executeBossAttack(ObjPlayer player) {
        if (player == null || !isBossVisibleOnScreen()) {
            return;
        }
        getBossMuzzleWorldPos(muzzlePos);
        tempPos[0] = muzzlePos[0];
        tempPos[1] = muzzlePos[1];
        tempDir[0] = player.fpPos[0] - tempPos[0];
        tempDir[1] = player.fpPos[1] - tempPos[1];
        VecMath.norm2d(tempDir, tempDir);

        int bossUid = encodeBossUid(activeBossId);
        if (activeBossId == BOSS_ARCHON && nextAttackKind == 2) {
            startArchonSolarBeam(player);
        } else if (nextAttackKind == 0) {
            fireBossMissileVolley(bossUid);
        } else {
            fireBossBoltVolley();
        }

        if ((attackIndex & 1) == 1) {
            bossFlankRight = !bossFlankRight;
        }
        attackIndex++;
    }

    private static void fireBossMissileVolley(int bossUid) {
        int count;
        int spreadStep;
        int tintRgb;
        int rocketScale;
        int propelTime;
        switch (activeBossId) {
            case BOSS_VALKYRIE:
                count = 3;
                spreadStep = 760000;
                tintRgb = 0xFF6622;
                rocketScale = 72090;
                propelTime = 124518;
                break;
            case BOSS_ICARUS:
                count = 2;
                spreadStep = 780000;
                tintRgb = 0xFF2A90;
                rocketScale = 78643;
                propelTime = 131072;
                break;
            case BOSS_NIGHTSHADE:
                count = 2;
                spreadStep = 1150000;
                tintRgb = 0xC838FF;
                rocketScale = 75366;
                propelTime = 137626;
                break;
            default:
                count = 2;
                spreadStep = 1050000;
                tintRgb = 0xFFD25A;
                rocketScale = 85197;
                propelTime = 144179;
                break;
        }

        for (int i = 0; i < count; i++) {
            int offsetAngle = (count == 2) ? ((i == 0) ? -spreadStep : spreadStep) : ((i - 1) * spreadStep);
            rotateDir2D(tempDir, offsetAngle, tempRotDir);
            ObjRocket rocket = ObjRocket.spawn(ObjRocket.eTypeFighterJet, tempPos, tempRotDir, bossUid);
            if (rocket != null) {
                rocket.tintColor = tintRgb;
                rocket.fpScale = rocketScale;
                rocket.fpPropelTime = propelTime;
            }
        }
        if (activeBossId == BOSS_VALKYRIE) {
            fpValkFireFrameTimer = 18350;   // 0.28s 3D F6 chin-cannon firing recoil frame
            fpValkMuzzleFlashTimer = 11796; // 0.18s chin cannon muzzle flare
        }
        SoundBank.sfxPlay(25, false, 100, 0);
        BossBridge.spawnEffect(26, 2, tempPos, 78643);
    }

    private static void fireBossBoltVolley() {
        int boltCount;
        int spreadStep;
        int tintRgb;
        switch (activeBossId) {
            case BOSS_VALKYRIE:
                boltCount = (bossPhase >= 2) ? 5 : 4;
                spreadStep = 220000;
                tintRgb = 0xFF9933;
                break;
            case BOSS_ICARUS:
                boltCount = 4;
                spreadStep = 230000;
                tintRgb = 0xFF3A44;
                break;
            case BOSS_NIGHTSHADE:
                boltCount = 4;
                spreadStep = 175000;
                tintRgb = 0xFF2255;
                break;
            default:
                boltCount = 5;
                spreadStep = 290000;
                tintRgb = 0xFFD85A;
                break;
        }

        int halfSpan = ((boltCount - 1) * spreadStep) >> 1;
        int baseHp = BOSS_BOLT_DMG_HP[activeBossId];
        int targetHpFP = scaleByApexDmg(baseHp) << 16;
        int prePlayerFP = normalizeBossDamageForPlayer(targetHpFP);
        int bulletRawFP = (int) ((((long) prePlayerFP) << 16) / (long) ObjBullet.cfpGlobalPlayerDamageScale);
        int boltSpeedFP = BOSS_BOLT_SPEED_FP[activeBossId];

        for (int i = 0; i < boltCount; i++) {
            int offsetAngle = (i * spreadStep) - halfSpan;
            rotateDir2D(tempDir, offsetAngle, tempRotDir);
            ObjBullet b = ObjBullet.spawn(ObjBullet.eTypeHeli, tempPos, tempRotDir);
            if (b != null) {
                b.fpDamage = bulletRawFP;
                b.tintColor = tintRgb;
                b.fpScale = 114688;
                b.fpVel[0] = (int) (((long) tempRotDir[0] * (long) boltSpeedFP) >> 16);
                b.fpVel[1] = (int) (((long) tempRotDir[1] * (long) boltSpeedFP) >> 16);
                b.fpLifeTime = BOSS_BOLT_LIFETIME_FP;
                registerBossBullet(b.uid, activeBossId, baseHp);
            }
        }
        if (activeBossId == BOSS_VALKYRIE) {
            fpValkFireFrameTimer = 18350;   // 0.28s 3D F6 twin-barrel firing recoil frame
            fpValkMuzzleFlashTimer = 11796; // 0.18s twin-barrel autocannon muzzle flash
        }
        int volleySfx = (activeBossId == BOSS_VALKYRIE) ? 57 : 80;
        SoundBank.sfxPlay(volleySfx, false, 92, 0);
        BossBridge.spawnEffect(26, 2, tempPos, 85197);
    }

    private static void startArchonSolarBeam(ObjPlayer player) {
        getBossMuzzleWorldPos(muzzlePos);
        tempDir[0] = player.fpPos[0] - muzzlePos[0];
        tempDir[1] = player.fpPos[1] - muzzlePos[1];
        VecMath.norm2d(tempDir, tempDir);

        int aimAngle = FixedPoint.asinLut(tempDir[1]);
        if (tempDir[0] < 0) {
            aimAngle = ANGLE_180 - aimAngle;
        }
        aimAngle &= ANGLE_MASK;

        beamDualMode = (bossPhase == 2); // P2 = Un-cancellable Dual Scissor Solar Beams!
        int dur = (bossPhase == 3) ? ARCHON_BEAM_P3_DURATION : ARCHON_BEAM_DURATION;
        if (beamDualMode) {
            // Two counter-rotating beams starting +/- 34 deg outside player and closing cleanly to +/- 7 deg gap
            int startSpread = 1580000; // ~34 deg
            int sweepArc = 1250000;    // closes inward ~27 deg (leaving safe dodge corridor!)
            fpBeamAngle = (aimAngle - startSpread) & ANGLE_MASK;
            fpBeamAngle2 = (aimAngle + startSpread) & ANGLE_MASK;
            int spd = (int) ((((long) sweepArc) << 16) / (long) dur);
            fpBeamSweepSpeed = spd;
            fpBeamSweepSpeed2 = -spd;
        } else {
            int halfSweep = 980000;
            boolean sweepCw = (player.fpVel[0] >= 0);
            fpBeamAngle = (aimAngle + (sweepCw ? -halfSweep : halfSweep)) & ANGLE_MASK;
            int totalSweep = halfSweep * 2;
            fpBeamSweepSpeed = (int) ((((long) totalSweep) << 16) / (long) dur);
            if (!sweepCw) {
                fpBeamSweepSpeed = -fpBeamSweepSpeed;
            }
            fpBeamAngle2 = fpBeamAngle;
            fpBeamSweepSpeed2 = 0;
        }
        beamActive = true;
        fpBeamTimer = dur;
        fpBeamSparkTimer = 0;
        SoundBank.sfxPlay(180, false, 100, 0);
        BossBridge.spawnEffect(22, 4, muzzlePos, 98304);
    }

    private static void updateArchonSolarBeam(ObjPlayer player, int dt) {
        fpBeamTimer -= dt;
        if (fpBeamTimer <= 0) {
            beamActive = false;
            beamDualMode = false;
            fpBeamTimer = 0;
            return;
        }
        getBossMuzzleWorldPos(muzzlePos);
        fpBeamAngle = (fpBeamAngle + (int) (((long) fpBeamSweepSpeed * (long) dt) >> 16)) & ANGLE_MASK;
        boolean hitG1 = raycastBeamAngle(muzzlePos, fpBeamAngle, beamEndPos);
        boolean hitG2 = false;
        if (beamDualMode) {
            fpBeamAngle2 = (fpBeamAngle2 + (int) (((long) fpBeamSweepSpeed2 * (long) dt) >> 16)) & ANGLE_MASK;
            hitG2 = raycastBeamAngle(muzzlePos, fpBeamAngle2, beamEndPos2);
        }

        if (hitG1 || hitG2) {
            fpBeamSparkTimer -= dt;
            if (fpBeamSparkTimer <= 0) {
                fpBeamSparkTimer = 5898;
                if (hitG1) {
                    BossBridge.spawnEffect(22, 2, beamEndPos, 65536);
                }
                if (hitG2) {
                    BossBridge.spawnEffect(22, 2, beamEndPos2, 65536);
                }
            }
        }

        if (player.crashState == 0 && fpBeamTickCd <= 0) {
            boolean hit = isPointNearSegment(
                    player.fpPos[0], player.fpPos[1],
                    muzzlePos[0], muzzlePos[1],
                    beamEndPos[0], beamEndPos[1],
                    ARCHON_BEAM_HIT_RADIUS_FP);
            if (!hit && beamDualMode) {
                hit = isPointNearSegment(
                        player.fpPos[0], player.fpPos[1],
                        muzzlePos[0], muzzlePos[1],
                        beamEndPos2[0], beamEndPos2[1],
                        ARCHON_BEAM_HIT_RADIUS_FP);
            }
            if (hit) {
                fpBeamTickCd = BEAM_TICK_COOLDOWN; // 0.30s contact tick
                int dmg = normalizeBossDamageForPlayer(scaleByApexDmg(ARCHON_BEAM_DMG_HP) << 16);
                player.inflictPointDamage(dmg, true, false, false, player.fpPos);
                PlatformBridge.triggerHaptic(30);
                if (GameScreen.game != null) {
                    GameScreen.game.requestScreenShake(98304);
                }
            }
        }
    }

    private static boolean raycastBeamAngle(int[] origin, int angle, int[] outEnd) {
        int sinA = FixedPoint.sinLut(angle);
        int cosA = FixedPoint.sinLut((angle + ANGLE_90) & ANGLE_MASK);
        int range = 2883584; // 44m
        int rawEndX = origin[0] + (int) (((long) cosA * (long) range) >> 16);
        int rawEndY = origin[1] + (int) (((long) sinA * (long) range) >> 16);
        return BossBridge.raycastBeamEnd(origin[0], origin[1], rawEndX, rawEndY, outEnd);
    }

    private static boolean isPointNearSegment(int px, int py, int ax, int ay, int bx, int by, int fpRadius) {
        long vx = (long) (bx - ax);
        long vy = (long) (by - ay);
        long wx = (long) (px - ax);
        long wy = (long) (py - ay);
        long len2 = (vx * vx + vy * vy) >> 16;
        if (len2 <= 16L) {
            return false;
        }
        long dot = (wx * vx + wy * vy) >> 16;
        long tFP;
        if (dot <= 0L) {
            tFP = 0L;
        } else if (dot >= len2) {
            tFP = FP_ONE;
        } else {
            tFP = (dot << 16) / len2;
        }
        int cx = ax + (int) ((vx * tFP) >> 16);
        int cy = ay + (int) ((vy * tFP) >> 16);
        long dx = (long) (px - cx);
        long dy = (long) (py - cy);
        long dist2 = (dx * dx + dy * dy) >> 16;
        long rad2 = ((long) fpRadius * (long) fpRadius) >> 16;
        return dist2 <= rad2;
    }

    // =========================================================================
    // SMOOTH TERRAIN-AVOIDING MOVEMENT (ZERO HARD SNAPS / ZERO WALL CLIPPING)
    // =========================================================================

    private static void stepBossPositionSmooth(int dt) {
        int oldX = bossPos[0];
        int oldY = bossPos[1];
        long ldt = dt;
        int dx = (int) (((long) bossVel[0] * ldt) >> 16);
        int dy = (int) (((long) bossVel[1] * ldt) >> 16);
        int newX = clampWorldX(oldX + dx);
        int newY = oldY + dy;

        if (newY < SKY_MIN_Y) {
            if (bossVel[1] < 0) {
                bossVel[1] = 0;
            }
            newY = SKY_MIN_Y;
        }

        int probeR = 163840;
        boolean clear = BossBridge.testMoveClearOfTerrain(oldX, oldY, newX, newY)
                && !BossBridge.isPointInSolidTerrain(newX, newY + probeR)
                && !BossBridge.isPointInSolidTerrain(newX - probeR, newY)
                && !BossBridge.isPointInSolidTerrain(newX + probeR, newY);

        if (clear) {
            bossPos[0] = newX;
            bossPos[1] = newY;
            return;
        }

        int slideX = clampWorldX(oldX + (dx >> 2));
        if (!BossBridge.isPointInSolidTerrain(slideX, oldY)
                && BossBridge.testMoveClearOfTerrain(oldX, oldY, slideX, oldY)) {
            bossPos[0] = slideX;
        } else {
            bossVel[0] = -(bossVel[0] >> 2);
        }

        int liftY = oldY - MAX_LIFT_STEP;
        if (liftY < SKY_MIN_Y) {
            liftY = SKY_MIN_Y;
        }
        bossPos[1] = liftY;
        if (bossVel[1] > -1310720) {
            bossVel[1] = -1310720;
        }
    }

    // =========================================================================
    // PLAYER-ORIGINATED COLLISIONS, SATELLITE SWAT, POISE & DAMAGE PIPELINE
    // =========================================================================

    private static void checkBossCollisions(ObjPlayer player) {
        if (!isBossVisibleOnScreen()) {
            return;
        }
        int clawMultFP = getSafeClawMultFP();

        // 1. Claw Whip-Slam (swinging grabbed non-proxy object without release, 0.65s CD)
        GameObj grabbed = player.grabbedObj;
        if (grabbed != null && !grabbed.deleted && !BossBridge.isBossProxyObj(grabbed) && fpSlamCooldown <= 0) {
            int objR = getApproxObjRadius(grabbed);
            if (!GameObj.isVectorLengthInRange(grabbed.fpVel, 655360)) {
                // First check Nightshade Mirror-Clones & Orbiting Satellites
                if (checkVehicleHitOnSatellitesOrMirages(grabbed, objR, false)) {
                    fpSlamCooldown = 36045;
                } else if (isCircleIntersectingBossEllipse(grabbed.fpPos, objR)) {
                    boolean isHeavy = grabbed.fpMass >= 196608;
                    int baseDmg = isHeavy ? 18 : (grabbed.fpMass >= 32768 ? 12 : 8);
                    int dmg = scaleByFP(baseDmg, clawMultFP);
                    int poiseAdd = isHeavy ? 28 : 14;
                    boolean hitMirageReal = (activeBossId == BOSS_NIGHTSHADE && hasAnyActiveMirage());
                    int mirageDmg = dmg > BOSS_SAT_COUNTER_DMG[BOSS_NIGHTSHADE] ? dmg : BOSS_SAT_COUNTER_DMG[BOSS_NIGHTSHADE];
                    int applied = applyBossDamageInternal(
                            hitMirageReal ? mirageDmg : dmg,
                            false, hitMirageReal, false, hitMirageReal, -1, 120, hitMirageReal ? 85 : poiseAdd, grabbed.fpPos);
                    if (applied > 0) {
                        if (hitMirageReal) {
                            shatterAllMiragesFromRealHit(grabbed.fpPos);
                        }
                        allowClawBonusBypassIFrames = true;
                        try {
                            RebornShipSystems.onBossClawHit(grabbed.fpPos, applied, false);
                        } finally {
                            allowClawBonusBypassIFrames = false;
                        }
                        RebornShipSystems.onClawMasteryAction(1);
                    }
                    if (fpHyperArmorTimer <= 0) {
                        pushBossAwayFrom(grabbed.fpPos, 1572864);
                    }
                    grabbed.inflictPointDamage(8388608, false, false, false, grabbed.fpPos);
                    fpSlamCooldown = 42598;
                }
            }
        }

        // 2. Player hull collision & Empty High-Speed Claw Lash
        if (player.crashState == 0) {
            if (player.ultimatePower && fpSlamCooldown <= 0) {
                if (isCircleIntersectingBossEllipse(player.fpPos, 196608)) {
                    applyBossDamageInternal(20, false, true, false, false, -1, 24, 30, player.fpPos);
                    pushBossAwayFrom(player.fpPos, 1966080);
                    fpSlamCooldown = 42598;
                }
            } else if (fpBumpCooldown <= 0 && isCircleIntersectingBossEllipse(player.fpPos, 131072)) {
                pushBossAwayFrom(player.fpPos, 1179648);
                tempPos[0] = player.fpPos[0] - bossPos[0];
                tempPos[1] = player.fpPos[1] - bossPos[1];
                VecMath.norm2d(tempPos, tempPos);
                player.fpVel[0] += (int) (((long) tempPos[0] * 1179648L) >> 16);
                player.fpVel[1] += (int) (((long) tempPos[1] * 1179648L) >> 16);
                int bumpDmg = computePlayerIncomingBossDamage(16);
                if (bumpDmg > 0) {
                    player.inflictPointDamage(bumpDmg, true, false, false, player.fpPos);
                }
                fpBumpCooldown = 45875;
            }

            // Empty High-Speed Claw Lash (>20 m/s, 0.55s CD)
            if (grabbed == null
                    && (player.chainState == 1 || player.chainState == 2)
                    && fpEmptyLashCooldown <= 0
                    && !GameObj.isVectorLengthInRange(player.fpVelClaw, 1310720)) {
                if (activeBossId == BOSS_NIGHTSHADE && checkClawLashOnMirages(player.fpPosClaw)) {
                    fpEmptyLashCooldown = 36045;
                } else if (isCircleIntersectingBossEllipse(player.fpPosClaw, 131072)) {
                    int lashDmg = RebornShipSystems.getEmptyClawLashBossDamage();
                    if (lashDmg < 5) {
                        lashDmg = 7;
                    } else if (lashDmg > 14) {
                        lashDmg = 14;
                    }
                    boolean hitMirageReal = (activeBossId == BOSS_NIGHTSHADE && hasAnyActiveMirage());
                    int applied = applyBossDamageInternal(
                            hitMirageReal ? 24 : lashDmg,
                            false, hitMirageReal, false, hitMirageReal, -1, 28, hitMirageReal ? 65 : 10, player.fpPosClaw);
                    if (applied > 0) {
                        if (hitMirageReal) {
                            shatterAllMiragesFromRealHit(player.fpPosClaw);
                        }
                        allowClawBonusBypassIFrames = true;
                        try {
                            RebornShipSystems.onBossClawHit(player.fpPosClaw, applied, false);
                        } finally {
                            allowClawBonusBypassIFrames = false;
                        }
                    }
                    if (fpHyperArmorTimer <= 0) {
                        pushBossAwayFrom(player.fpPosClaw, 917504);
                    }
                    fpEmptyLashCooldown = 36045;
                }
            }
        }

        // 3. World scan: Reflected Rockets, Player Missiles, and Validated Player-Thrown Objects
        Vector<?> list = GameLogic.world.vecObjectList;
        int n = list.size();
        for (int i = 0; i < n; i++) {
            GameObj obj = (GameObj) list.elementAt(i);
            if (obj == null || obj.deleted || obj == player || BossBridge.isBossProxyObj(obj)) {
                continue;
            }
            if (obj.objClass == GameObj.eObjRocket) {
                ObjRocket rocket = (ObjRocket) obj;
                boolean isReflected = (rocket.subType != ObjRocket.eTypeMissilePlayer
                        && rocket.ignoreObjID == player.uid);
                boolean isPlayerMissile = (rocket.subType == ObjRocket.eTypeMissilePlayer);
                if (!isReflected && !isPlayerMissile) {
                    continue;
                }
                if (rocket.fpPropelTime > 0 && (isReflected || rocket.targetObj == null || rocket.targetObj.deleted)) {
                    steerRocketTowardBoss(rocket);
                }
                if (isCircleIntersectingBossEllipse(rocket.fpPos, 114688)) {
                    if (isReflected) {
                        int shipTier = BossBridge.getCurrentShip();
                        int applied = applyBossDamageInternal(REFLECT_TIER_DMG[shipTier], false, true, true, true, -1, 48, 55, rocket.fpPos);
                        if (applied > 0) {
                            if (activeBossId == BOSS_NIGHTSHADE && hasAnyActiveMirage()) {
                                shatterAllMiragesFromRealHit(rocket.fpPos);
                            }
                            RebornShipSystems.onClawMasteryAction(2);
                            pushBossAwayFrom(rocket.fpPos, 1572864);
                            showWorldCallout(STR_REFLECT_HIT, 0xFF44EEFF, bossPos);
                            PlatformBridge.triggerHaptic(30);
                        }
                    } else {
                        applyBossDamageInternal(4, true, false, false, false, lastModuleCastId, 18, 5, rocket.fpPos);
                    }
                    BossBridge.spawnEffect(43, 1, rocket.fpPos, 65536);
                    BossBridge.spawnEffect(2, 1, rocket.fpPos, 52428);
                    SoundBank.sfxPlay(2, false, 95, 0);
                    rocket.requestDelete();
                }
            } else {
                int slot = findThrownObjSlot(obj);
                if (slot < 0) {
                    continue;
                }
                if (GameObj.isVectorLengthInRange(obj.fpVel, 589824)) {
                    continue;
                }
                int objR = getApproxObjRadius(obj);

                // First check Archon P2 Phalanx Shard Ricochet & Satellite Swat / Nightshade Decoys!
                if (checkVehicleHitOnSatellitesOrMirages(obj, objR, true)) {
                    consumeThrownObjSlot(slot);
                    continue;
                }

                if (!isCircleIntersectingBossEllipse(obj.fpPos, objR)) {
                    continue;
                }
                boolean isFromModule = thrownFromModule[slot];
                int modCastId = thrownModuleCastId[slot];
                consumeThrownObjSlot(slot);

                boolean isHeavy = (obj.fpMass >= 196608);
                boolean isMedium = (!isHeavy && obj.objType != GameObj.eTypeNPC && obj.fpMass >= 32768);
                int baseDmg = isHeavy ? 26 : (isMedium ? 17 : 10);
                int finalDmg = scaleByFP(baseDmg, clawMultFP);
                int poiseAdd = isHeavy ? 40 : (isMedium ? 20 : 8);

                boolean hitMirageReal = (activeBossId == BOSS_NIGHTSHADE && hasAnyActiveMirage());
                int mirageDmg = finalDmg > BOSS_SAT_COUNTER_DMG[BOSS_NIGHTSHADE] ? finalDmg : BOSS_SAT_COUNTER_DMG[BOSS_NIGHTSHADE];
                int applied;
                if (isFromModule) {
                    int curShip = BossBridge.getCurrentShip();
                    int cap = SHIP_MODULE_BOSS_CAPS[curShip];
                    int prevDealt = (modCastId == lastModuleCastId) ? lastModuleCastDmgDealt : 0;
                    applyHitToBossInternal(obj.fpPos, objR + 65536, hitMirageReal ? mirageDmg : finalDmg,
                            true, curShip, modCastId, cap, false, false, false, 0);
                    applied = (modCastId == lastModuleCastId) ? (lastModuleCastDmgDealt - prevDealt) : 0;
                    if (applied > 0 && hitMirageReal) {
                        shatterAllMiragesFromRealHit(obj.fpPos);
                    }
                } else {
                    applied = applyBossDamageInternal(
                            hitMirageReal ? mirageDmg : finalDmg,
                            false, hitMirageReal, false, hitMirageReal, -1, 140, hitMirageReal ? 85 : poiseAdd, obj.fpPos);
                    if (applied > 0) {
                        if (hitMirageReal) {
                            shatterAllMiragesFromRealHit(obj.fpPos);
                        }
                        allowClawBonusBypassIFrames = true;
                        try {
                            RebornShipSystems.onBossClawHit(obj.fpPos, applied, isHeavy);
                        } finally {
                            allowClawBonusBypassIFrames = false;
                        }
                        RebornShipSystems.onClawMasteryAction(isHeavy ? 2 : 1);
                        if (isHeavy) {
                            PlatformBridge.triggerHaptic(32);
                        }
                    }
                }

                if (fpHyperArmorTimer <= 0) {
                    pushBossAwayFrom(obj.fpPos, isHeavy ? 1835008 : 1310720);
                }
                obj.fpVel[0] = -(obj.fpVel[0] >> 1);
                obj.fpVel[1] = -(obj.fpVel[1] >> 1);
                obj.inflictPointDamage(16777216, false, false, true, obj.fpPos);
                BossBridge.spawnEffect(2, 1, obj.fpPos, isHeavy ? 78643 : 65536);
                SoundBank.sfxPlay(17, false, 95, 0);
            }
        }
    }

    private static boolean checkClawLashOnMirages(int[] clawPos) {
        for (int i = 0; i < MAX_MIRAGES; i++) {
            if (!mirageActive[i]) {
                continue;
            }
            tempPos[0] = mirageX[i];
            tempPos[1] = mirageY[i];
            if (GameObj.isPointInsideRangeOfPoint(clawPos, tempPos, 294912)) {
                shatterNightshadeDecoy(i);
                return true;
            }
        }
        return false;
    }

    private static boolean checkVehicleHitOnSatellitesOrMirages(GameObj obj, int objR, boolean isThrown) {
        boolean isHeavy = (obj.fpMass >= 196608);
        if (activeBossId == BOSS_NIGHTSHADE) {
            for (int i = 0; i < MAX_MIRAGES; i++) {
                if (!mirageActive[i]) {
                    continue;
                }
                tempPos[0] = mirageX[i];
                tempPos[1] = mirageY[i];
                if (GameObj.isPointInsideRangeOfPoint(obj.fpPos, tempPos, objR + 229376)) {
                    shatterNightshadeDecoy(i);
                    return true;
                }
            }
            return false;
        }

        for (int i = 0; i < MAX_SATS; i++) {
            if (satState[i] != SAT_ORBIT && satState[i] != SAT_DIVE_OR_MINE) {
                continue;
            }
            tempPos[0] = satX[i];
            tempPos[1] = satY[i];
            if (!GameObj.isPointInsideRangeOfPoint(obj.fpPos, tempPos, objR + SAT_HIT_RADIUS)) {
                continue;
            }
            // Archon Phase 2 Rotating Phalanx Shield Wall blocks/ricochets regular thrown cars!
            if (activeBossId == BOSS_ARCHON && bossPhase == 2 && !isHeavy) {
                obj.fpVel[0] = -(obj.fpVel[0] * 3) >> 2;
                obj.fpVel[1] = -(obj.fpVel[1] * 3) >> 2;
                BossBridge.spawnEffect(22, 3, tempPos, 78643);
                if (fpShieldClangSfxCd <= 0) {
                    SoundBank.sfxPlay(GameLogic.randRange(60, 61), false, 92, 0);
                    fpShieldClangSfxCd = 9830;
                }
                if (fpShieldMsgCooldown <= 0) {
                    showWorldCallout(STR_PHALANX_BLOCKED, 0xFFFFD25A, tempPos);
                    spawnFloatingPopup(tempPos[0], tempPos[1] - 98304, STR_POP_BLOCKED, 0xFFFFD25A);
                    fpShieldMsgCooldown = 45875;
                }
                return true;
            }
            // Heavy tank smash destroys Drone/Pod/Shard outright; medium car knocks it into easy-grab STUNNED!
            if (isHeavy && isThrown) {
                BossBridge.spawnEffect(37, 3, tempPos, 98304);
                BossBridge.spawnEffect(2, 1, tempPos, 78643);
                SoundBank.sfxPlay(17, false, 95, 0);
                satState[i] = SAT_DEAD;
                if (activeBossId == BOSS_ICARUS) {
                    showWorldCallout(STR_TETHER_SNAPPED, 0xFF38E8FF, tempPos);
                } else if (activeBossId == BOSS_ARCHON) {
                    showWorldCallout(STR_SHARD_RIPPED, 0xFFFFD25A, tempPos);
                }
            } else {
                satState[i] = SAT_STUNNED;
                satTimer[i] = 229376; // 3.5s sputtering hover -> easy claw catch!
                satVx[i] = obj.fpVel[0] >> 2;
                satVy[i] = obj.fpVel[1] >> 2;
                BossBridge.spawnEffect(37, 2, tempPos, 78643);
                SoundBank.sfxPlay(60, false, 90, 0);
                if (activeBossId == BOSS_ICARUS) {
                    showWorldCallout(STR_TETHER_SNAPPED, 0xFF38E8FF, tempPos);
                }
            }
            obj.fpVel[0] = -(obj.fpVel[0] >> 1);
            obj.fpVel[1] = -(obj.fpVel[1] >> 1);
            return true;
        }
        return false;
    }

    /**
     * Core unified v3 Boss Damage & Poise Pipeline:
     *   - 100% offscreen immunity
     *   - Shielded Icarus blocks non-counter hits cleanly (returning DMG_RESULT_SHIELD_BLOCKED)
     *   - Valkyrie Dorsal Carapace 0.40x DR (bypassed by signature Drone Overload!)
     *   - Archon P2 Phalanx 0.30x DR (bypassed by Shard Counter!)
     *   - NO P3 Archon self-nerf!
     *   - Poise accumulation -> TRUE STAGGER BREAK (2.2s + 1.35x vuln + 45ms Hit-Stop) -> 4.5s Hyper-Armor!
     */
    private static int applyBossDamageInternal(
            int rawDmg,
            boolean isModuleWeapon,
            boolean canShatterDefense,
            boolean isReflect,
            boolean isTrueCounter,
            int moduleCastId,
            int hardCap,
            int poiseAdd,
            int[] hitPos) {
        if (activeBossId == BOSS_NONE || bossDying || bossHp <= 0 || rawDmg <= 0 || !isBossVisibleOnScreen()) {
            return 0;
        }
        if (hitPos == null) {
            hitPos = bossPos;
        }

        // Shielded Icarus (while >= 1 tethered Relay Pod lives):
        // Non-Ult standard hits bounce cleanly; Ship Ultimates punch through for 50% mitigated damage!
        boolean icarusUltMitigated = false;
        if (defenseActive && activeBossId == BOSS_ICARUS && !canShatterDefense && !isTrueCounter) {
            if (isModuleWeapon) {
                icarusUltMitigated = true;
            } else {
                BossBridge.spawnEffect(46, 4, hitPos, 78643);
                if (fpShieldClangSfxCd <= 0) {
                    SoundBank.sfxPlay(GameLogic.randRange(60, 61), false, 92, 0);
                    fpShieldClangSfxCd = 9830;
                }
                if (fpShieldMsgCooldown <= 0) {
                    showWorldCallout(STR_SHIELDED, 0xFF66E0FF, bossPos);
                    spawnFloatingPopup(bossPos[0], bossPos[1] - 131072, STR_POP_BLOCKED, 0xFF66E0FF);
                    fpShieldMsgCooldown = 52428;
                }
                return DMG_RESULT_SHIELD_BLOCKED;
            }
        }

        if (fpHitIFrames > 0) {
            boolean allowSameCastMultiTick = isModuleWeapon && moduleCastId >= 0
                    && moduleCastId == lastModuleCastId && lastModuleCastDmgDealt > 0;
            if (!isReflect && !canShatterDefense && !isTrueCounter
                    && !allowSameCastMultiTick && !allowClawBonusBypassIFrames) {
                return 0;
            }
        }

        int dmg = rawDmg;
        int shatterBonus = 0;
        boolean wasStaggerVuln = staggerVulnBoost && fpStaggerTimer > 0;

        if (icarusUltMitigated) {
            dmg = (dmg * 50 + 50) / 100; // 50% mitigated Ult damage through Icarus Aegis!
            if (dmg < 1) {
                dmg = 1;
            }
        } else if (defenseActive && !isTrueCounter) {
            if (canShatterDefense && !(isModuleWeapon && lastModuleCastShatterApplied)) {
                shatterBonus = shatterBossDefense(hitPos, isReflect);
                if (isModuleWeapon) {
                    lastModuleCastShatterApplied = true;
                }
            } else {
                // Hardcore v3 defensive DR while mechanic defense is active!
                if (activeBossId == BOSS_VALKYRIE) {
                    dmg = (dmg * 40 + 50) / 100; // 0.40x Dorsal Carapace DR until Drone Overload!
                } else if (activeBossId == BOSS_NIGHTSHADE) {
                    dmg = (dmg * 50 + 50) / 100; // 0.50x Prism Mirage DR
                } else if (activeBossId == BOSS_ARCHON) {
                    dmg = (dmg * 30 + 50) / 100; // 0.30x Phalanx / Barrier DR
                }
                if (dmg < 1) {
                    dmg = 1;
                }
            }
        }

        // True Stagger vulnerability (1.35x across all bosses — NO Archon P3 self-nerf!)
        if (wasStaggerVuln) {
            dmg = (dmg * 135 + 50) / 100;
        }

        int totalDmg = dmg + shatterBonus;
        if (isModuleWeapon) {
            if (totalDmg > hardCap) {
                totalDmg = hardCap;
            }
        } else if (hardCap > 0 && totalDmg > hardCap + shatterBonus) {
            totalDmg = hardCap + shatterBonus;
        }
        if (totalDmg <= 0) {
            return 0;
        }

        fpHitIFrames = isModuleWeapon ? 9830 : BOSS_HIT_IFRAMES[activeBossId];
        bossHp -= totalDmg;
        fpHitFlash = 9830;

        // v6 Sharp visual hit-recoil kickback on Valkyrie gunship hull
        if (activeBossId == BOSS_VALKYRIE) {
            tempPos2[0] = bossPos[0] - hitPos[0];
            tempPos2[1] = bossPos[1] - hitPos[1];
            int rLen = VecMath.norm2d(tempPos2, tempPos2);
            int kickPxFP = (isTrueCounter || totalDmg >= 24) ? 393216 : 229376; // 6.0px heavy vs 3.5px standard
            if (rLen > 4096) {
                fpValkHitRecoilX += (int) (((long) tempPos2[0] * (long) kickPxFP) >> 16);
                fpValkHitRecoilY += (int) (((long) tempPos2[1] * (long) kickPxFP) >> 16);
            } else {
                fpValkHitRecoilX += bossFacingRight ? -kickPxFP : kickPxFP;
                fpValkHitRecoilY -= (kickPxFP >> 1);
            }
            if (fpValkHitRecoilX > 458752) {
                fpValkHitRecoilX = 458752;
            } else if (fpValkHitRecoilX < -458752) {
                fpValkHitRecoilX = -458752;
            }
            if (fpValkHitRecoilY > 393216) {
                fpValkHitRecoilY = 393216;
            } else if (fpValkHitRecoilY < -393216) {
                fpValkHitRecoilY = -393216;
            }
        }

        BossBridge.spawnEffect(23, 3, hitPos, 78643);
        BossBridge.spawnEffect(22, 2, hitPos, 65536);
        if (fpHitSfxCd <= 0) {
            SoundBank.sfxPlay(GameLogic.randRange(60, 61), false, 95, 0);
            fpHitSfxCd = 5243;
        }

        // Spawn crisp floating damage popup (for non-counter hits; counter hits spawn big white popup directly)
        if (!isTrueCounter) {
            spawnDamagePopup(hitPos[0], hitPos[1] - 98304, totalDmg, wasStaggerVuln ? 0xFFFFE066 : BOSS_TITLE_COLORS[activeBossId]);
        }

        // Accumulate Boss Poise (frozen during Hyper-Armor or active Stagger!)
        if (poiseAdd > 0 && fpHyperArmorTimer <= 0 && fpStaggerTimer <= 0 && bossHp > 0) {
            bossPoise += poiseAdd;
            fpPoiseDecayDelay = 262144; // 4.0s before decay begins
            if (bossPoise >= bossPoiseMax) {
                bossPoise = bossPoiseMax;
                triggerPoiseStaggerBreak();
            }
        }

        checkHpThresholdsAndPhaseTransitions();

        if (bossHp <= 0) {
            bossHp = 0;
            bossDying = true;
            defenseActive = false;
            pendingArchonBarrier = false;
            beamActive = false;
            beamDualMode = false;
            fpBeamTimer = 0;
            fpTelegraphTimer = 0;
            fpStaggerTimer = 0;
            fpDyingTimer = 0;
            fpDyingBurstTimer = 9830;
            clearAllSatellitesAndMirages();
            triggerHitStop(HITSTOP_DEFAULT_FP);
            triggerShockwave(BOSS_BAR_COLORS[activeBossId]);
            spawnDebrisBurst(bossPos[0], bossPos[1], BOSS_BAR_COLORS[activeBossId], 8);
            PlatformBridge.triggerHaptic(55);
            SoundBank.sfxPlay(35, false, 100, 0);
            BossBridge.spawnEffect(43, 2, bossPos, 98304);
        }

        return totalDmg;
    }

    private static void triggerPoiseStaggerBreak() {
        fpTelegraphTimer = 0;
        beamActive = false; // TRUE Poise Break is the ONLY thing that interrupts Archon P2 Dual Scissor Beams!
        beamDualMode = false;
        fpBeamTimer = 0;
        applyStagger(144179, true); // 2.2s true stagger + 1.35x vuln!
        triggerHitStop(HITSTOP_DEFAULT_FP);
        triggerShockwave(0xFFFFE066);
        spawnDebrisBurst(bossPos[0], bossPos[1], 0xFFFFE066, 6);
        if (GameScreen.game != null) {
            GameScreen.game.requestScreenShake(180224);
        }
        PlatformBridge.triggerHaptic(45);
        BossBridge.spawnEffect(37, 4, bossPos, 114688);
        BossBridge.spawnEffect(38, 2, bossPos, 114688);
        SoundBank.sfxPlay(35, false, 95, 0);
        showWorldCallout(STR_STAGGER_BREAK, 0xFFFFE066, bossPos);
        spawnFloatingPopup(bossPos[0], bossPos[1] - 229376, STR_POP_STAGGER, 0xFFFFE066);
    }

    private static void applySignatureStagger(int fpBaseDuration, boolean enableVuln) {
        // Signature satellite counters honor Hyper-Armor against infinite stun-lock!
        if (fpHyperArmorTimer > 0) {
            return;
        }
        applyStagger(fpBaseDuration, enableVuln);
        bossPoise = bossPoiseMax;
    }

    private static int shatterBossDefense(int[] hitPos, boolean isReflect) {
        defenseActive = false;
        fpDefenseTimer = 0;
        fpDefenseCycleTimer = 0;
        fpTelegraphTimer = 0;
        if (!beamDualMode) {
            beamActive = false;
            fpBeamTimer = 0;
        }
        triggerShockwave(BOSS_BORDER_COLORS[activeBossId]);
        spawnDebrisBurst(bossPos[0], bossPos[1], BOSS_BORDER_COLORS[activeBossId], 8);
        int bonus = BOSS_SHATTER_BONUS[activeBossId];
        if (fpHyperArmorTimer <= 0) {
            applyStagger(BOSS_SHATTER_STAGGER[activeBossId], true);
        }
        BossBridge.spawnEffect(37, 4, bossPos, 98304);
        BossBridge.spawnEffect(38, 2, bossPos, 98304);
        SoundBank.sfxPlay(35, false, 95, 0);
        if (GameScreen.game != null) {
            GameScreen.game.requestScreenShake(131072);
        }
        if (!isReflect) {
            showWorldCallout(BOSS_SHATTER_CALLOUTS[activeBossId], BOSS_BORDER_COLORS[activeBossId], bossPos);
        }
        return bonus;
    }

    private static void applyStagger(int fpBaseDuration, boolean enableVulnBoost) {
        int multFP = RebornShipSystems.getBossStaggerMultiplierFP();
        if (multFP < FP_ONE) {
            multFP = FP_ONE;
        } else if (multFP > 98304) {
            multFP = 98304;
        }
        int scaledDur = (int) (((long) fpBaseDuration * (long) multFP) >> 16);
        if (scaledDur > fpStaggerTimer) {
            fpStaggerTimer = scaledDur;
        }
        if (enableVulnBoost) {
            staggerVulnBoost = true;
        }
    }

    private static void triggerShockwave(int colorArgb) {
        fpShockwaveTimer = 29491; // 0.45s expanding double-ring shockwave
        shockwaveColor = colorArgb;
    }

    private static void checkHpThresholdsAndPhaseTransitions() {
        if (bossMaxHp <= 0 || bossHp <= 0) {
            return;
        }
        int pct = (bossHp * 100) / bossMaxHp;
        if (activeBossId == BOSS_ARCHON) {
            if (!reportedHalfOrP2 && pct <= 65) {
                reportedHalfOrP2 = true;
                bossPhase = 2;
                fpTelegraphTimer = 0;
                // Regenerate all 4 Solar-Monolith Shards into tight Rotating Phalanx Shield Wall!
                initSatellitesForActiveBoss();
                if (fpStaggerTimer > 0) {
                    pendingArchonBarrier = true;
                    defenseActive = false;
                } else {
                    defenseActive = true;
                    fpDefenseTimer = 196608;
                    pendingArchonBarrier = false;
                }
                triggerShockwave(0xEEFFD25A);
                spawnDebrisBurst(bossPos[0], bossPos[1], 0xFFFFD25A, 6);
                BossBridge.spawnEffect(38, 3, bossPos, 114688);
                SoundBank.sfxPlay(180, false, 100, 0);
                CampaignManager.onBossHpThreshold(BOSS_ARCHON, 2);
            }
            if (!reportedP3 && pct <= 30) {
                reportedP3 = true;
                bossPhase = 3;
                fpTelegraphTimer = 0;
                beamActive = false;
                beamDualMode = false;
                initSatellitesForActiveBoss(); // Shards fracture outward into erratic P3 Solar-Mine orbits
                if (fpStaggerTimer > 0) {
                    pendingArchonBarrier = true;
                    defenseActive = false;
                } else {
                    defenseActive = true;
                    fpDefenseTimer = 196608;
                    pendingArchonBarrier = false;
                }
                triggerShockwave(0xEEFF5533);
                spawnDebrisBurst(bossPos[0], bossPos[1], 0xFFFF5533, 8);
                BossBridge.spawnEffect(38, 3, bossPos, 131072);
                SoundBank.sfxPlay(183, false, 100, 0);
                CampaignManager.onBossHpThreshold(BOSS_ARCHON, 3);
            }
        } else if (!reportedHalfOrP2 && pct <= 50) {
            reportedHalfOrP2 = true;
            bossPhase = 2;
            // Valkyrie P2 spawns 4th Wasp-Drone; Icarus P2 deploys 3rd Relay Pod Triad!
            if (activeBossId == BOSS_VALKYRIE || activeBossId == BOSS_ICARUS) {
                int targetCount = getDesiredSatCount();
                for (int i = 0; i < targetCount; i++) {
                    if (satState[i] == SAT_DEAD) {
                        spawnSatelliteInSlot(i, (fpAuraRot + i * (ANGLE_FULL / targetCount)) & ANGLE_MASK);
                    }
                }
                if (activeBossId == BOSS_VALKYRIE) {
                    fpBayFlareTimer = VALK_BAY_OPEN_DUR_FP;
                    fpBayOpenTimer = VALK_BAY_OPEN_DUR_FP;
                }
                triggerShockwave(BOSS_BAR_COLORS[activeBossId]);
            }
            CampaignManager.onBossHpThreshold(activeBossId, 1);
        }
    }

    // =========================================================================
    // BOSS DYING SEQUENCE & ANTI-INFLATION REWARDS
    // =========================================================================

    private static void processBossDying(int dt) {
        long ldt = dt;
        fpDyingTimer += dt;
        fpDyingBurstTimer -= dt;
        bossVel[1] += (int) ((1638400L * ldt) >> 16);
        bossPos[0] = clampWorldX(bossPos[0] + (int) (((long) bossVel[0] * ldt) >> 16));
        bossPos[1] += (int) (((long) bossVel[1] * ldt) >> 16);

        // Signature per-boss death kinematics (Valkyrie corkscrew, Icarus overload flicker, Archon supernova spin!)
        if (activeBossId == BOSS_VALKYRIE) {
            long spinAccel = 10485760L + (((long) fpDyingTimer * 180L));
            bossRot = (bossRot + (int) ((spinAccel * ldt) >> 16)) & ANGLE_MASK;
        } else if (activeBossId == BOSS_ICARUS) {
            fpIcarusPulsePhase = (fpIcarusPulsePhase + (int) ((44040192L * ldt) >> 16)) & ANGLE_MASK;
            bossRot = (bossRot + (int) ((12582912L * ldt) >> 16)) & ANGLE_MASK;
        } else if (activeBossId == BOSS_ARCHON) {
            // Accelerating 5.5x astrolabe supernova implosion spin!
            fpArchonRingOuterRot = (fpArchonRingOuterRot + (int) ((14417920L * ldt) >> 16)) & ANGLE_MASK;
            fpArchonRingInnerRot = (fpArchonRingInnerRot - (int) ((23068672L * ldt) >> 16)) & ANGLE_MASK;
            bossRot = (bossRot + (int) ((8388608L * ldt) >> 16)) & ANGLE_MASK;
        } else {
            bossRot = (bossRot + (int) ((12582912L * ldt) >> 16)) & ANGLE_MASK;
        }

        if (fpDyingBurstTimer <= 0) {
            fpDyingBurstTimer = 14418;
            tempPos[0] = bossPos[0] + GameLogic.randRange(-262144, 262144);
            tempPos[1] = bossPos[1] + GameLogic.randRange(-196608, 196608);
            BossBridge.spawnEffect(2, 1, tempPos, 78643);
            BossBridge.spawnEffect(44, 2, tempPos, 65536);
            if (activeBossId == BOSS_VALKYRIE) {
                BossBridge.spawnEffect(8, 1, tempPos, 78643);
            }
            if (fpDyingTimer < 58982) {
                SoundBank.sfxPlay(GameLogic.randRange(2, 3), false, 88, 0);
            }
        }
        int crashDur = (GameLogic.player != null && GameLogic.player.losingLastLife) ? 39322 : 72090;
        if (fpDyingTimer >= crashDur) {
            finishBossDefeat(false);
        }
    }

    private static void finishBossDefeat(boolean silentForSave) {
        if (defeatCommitted) {
            return;
        }
        defeatCommitted = true;
        clearAllSatellitesAndMirages();

        int defeatedId = activeBossId;
        boolean wasRematch = activeIsRematch;

        if (!silentForSave) {
            tempPos[0] = bossPos[0];
            tempPos[1] = bossPos[1];

            BossBridge.spawnEffect(43, 3, tempPos, 131072);
            BossBridge.spawnEffect(34, 12, tempPos, 98304);
            BossBridge.spawnEffect(2, 2, tempPos, 131072);
            startExplosionChain(tempPos, 4);
            pendingDefeatScoreSfx = true;

            if (GameScreen.game != null) {
                GameScreen.game.requestScreenShake(262144);
            }
            PlatformBridge.triggerHaptic(70);
            SoundBank.sfxPlay(1, false, 95, 0);

            // v6 AUTO-HOMING BOSS CRYSTAL SHOWER: 4 Blue (Valkyrie), 5 Blue (Icarus), 6 Blue (Nightshade), 8 Blue (Archon)
            if (defeatedId >= 0 && defeatedId < BOSS_COUNT) {
                int blueCount = BOSS_HOMING_BLUE_CRYSTALS[defeatedId];
                int angStep = ANGLE_FULL / blueCount;
                for (int i = 0; i < blueCount; i++) {
                    int ang = (i * angStep + (angStep >> 1)) & ANGLE_MASK;
                    int rad = 117965 + ((i & 1) * 91750); // 1.8m / 3.2m radial shower fan
                    int cosA = FixedPoint.sinLut((ang + ANGLE_90) & ANGLE_MASK);
                    int sinA = FixedPoint.sinLut(ang);
                    tempPos2[0] = tempPos[0] + (int) (((long) cosA * (long) rad) >> 16);
                    tempPos2[1] = tempPos[1] + (int) (((long) sinA * (long) rad) >> 16);
                    BossBridge.spawnHomingCrystal(tempPos2, ObjCrystal.eTypeBlue);
                }
            }
        }

        if (GameLogic.player != null && defeatedId >= 0 && defeatedId < BOSS_COUNT) {
            GameLogic.player.awardPointsOnly(BOSS_SCORE_BONUS[defeatedId]);
        }

        RebornShipSystems.onBossDefeatedDropAmmo();

        if (!silentForSave && GameApp.gameScreen != null && defeatedId >= 0 && defeatedId < BOSS_COUNT) {
            String banner = (defeatedId == BOSS_ARCHON && wasRematch)
                    ? STR_ARCHON_REMATCH_DOWN
                    : BOSS_DEFEAT_CALLOUTS[defeatedId];
            GameApp.gameScreen.addWorldTextMessageFixed(banner, BOSS_BAR_COLORS[defeatedId], true);
        }

        activeBossId = BOSS_NONE;
        activeIsRematch = false;
        activeApexRank = 0;
        pausedBossId = BOSS_NONE;
        pausedBossHp = 0;
        bossDying = false;
        bossHp = 0;
        bossPoise = 0;
        fpHyperArmorTimer = 0;
        defenseActive = false;
        pendingArchonBarrier = false;
        beamActive = false;
        beamDualMode = false;
        fpTelegraphTimer = 0;

        if (defeatedId >= 0 && defeatedId < BOSS_COUNT) {
            CampaignManager.onBossDefeated(defeatedId, wasRematch);
        }
    }

    // =========================================================================
    // WORLD RENDERING (V4 ARTICULATED ANIMATIONS + 32-BIT OVERFLOW GUARDS)
    // =========================================================================

    public static void paintWorld(fgolGraphics g) {
        if (g == null) {
            return;
        }
        RebornNpcWorld.paintWorldForeground(g);
        if (activeBossId == BOSS_NONE) {
            if (hasActiveDebris()) {
                RebornGfx.resetGraphicsState(g);
                paintDebrisShards(g);
                RebornGfx.resetGraphicsState(g);
            }
            return;
        }
        // P2-GL-01: Clear any additive blendMode/tint left by layers 4..9 arrows/bullets
        RebornGfx.resetGraphicsState(g);

        // 32-bit TiledLevel.worldToScreenPos overflow guard: never project > 24 tiles from camera!
        if (!safeWorldToScreenPos(tempScreen, bossPos)) {
            paintDebrisShards(g);
            RebornGfx.resetGraphicsState(g);
            return;
        }
        int sx = tempScreen[0];
        int sy = tempScreen[1];
        if (activeBossId == BOSS_VALKYRIE && !bossDying) {
            // Subtle 2px mechanical VTOL hover bob + sharp hit-recoil kickback (visual only; world hitbox exact!)
            sx += (fpValkHitRecoilX >> 16);
            sy += ((FixedPoint.sinLut(fpBobPhase) * 2) >> 16) + (fpValkHitRecoilY >> 16);
        }

        tempScaleIn[0] = BOSS_WORLD_W[activeBossId];
        tempScaleIn[1] = BOSS_WORLD_H[activeBossId];
        TiledLevel.worldToScreenScale(tempScaleOut, tempScaleIn);
        int drawW = tempScaleOut[0];
        int drawH = tempScaleOut[1];
        if (drawW < 36) {
            drawW = 36;
        }
        if (drawH < 18) {
            drawH = 18;
        }

        // [Z1] Directional Thruster Exhaust Plumes + Anti-Grav Ripples + Mach Ribbons (BEHIND hull)
        if (!bossDying) {
            paintThrusterPlumes(g, sx, sy, drawW, drawH);
        }

        // [Z2] Active Gap-Free 3-Layer Solid Solar Beams OR Upgraded Concentric Telegraph
        if (activeBossId == BOSS_ARCHON && beamActive) {
            paintArchonBeams(g);
        } else if (fpTelegraphTimer > 0 && !bossDying) {
            paintTelegraphVisuals(g, drawW);
        }

        // [Z2.5] ARCHON-ZERO Dual Counter-Rotating Sacred Astrolabe Rings (BEHIND Sovereign Core!)
        if (activeBossId == BOSS_ARCHON && RebornGfx.hasAsset(KEY_ARCHON_RING)) {
            int ringScalePerc = 100;
            if (bossDying) {
                int crashDur = (GameLogic.player != null && GameLogic.player.losingLastLife) ? 39322 : 72090;
                int prog = (crashDur > 0) ? (int) (((long) fpDyingTimer * 65L) / (long) crashDur) : 65;
                if (prog > 65) {
                    prog = 65;
                }
                ringScalePerc = 100 - prog; // implodes 100% -> 35% into supernova core
            }
            int outerSz = (drawW * 114 * ringScalePerc) / 10000;
            int innerSz = (drawW * 84 * ringScalePerc) / 10000;
            if (outerSz < 24) {
                outerSz = 24;
            }
            if (innerSz < 18) {
                innerSz = 18;
            }
            RebornGfx.drawSprite(g, KEY_ARCHON_RING, sx, sy, outerSz, outerSz,
                    fpArchonRingOuterRot, false, 0xEEFFFFFF, RebornGfx.BLEND_NORMAL);
            RebornGfx.drawSprite(g, KEY_ARCHON_RING, sx, sy, innerSz, innerSz,
                    fpArchonRingInnerRot, false, 0x9958FFE8, RebornGfx.BLEND_ADDITIVE);
        }

        // [Z3] v7 Pre-Rendered 3D Boss Sprite Sheets (2 cols x 4 rows) + Nightshade Mirror-Clones + Additive Hit Flash
        selectBoss3DFrameAndFlip(bossFrameOut);
        int boss3DFrame = bossFrameOut[0];
        boolean boss3DFlipX = (bossFrameOut[1] != 0);
        boolean suppress2DRot = (bossFrameOut[2] != 0);
        int renderRot = (suppress2DRot && !bossDying) ? 0 : bossRot;
        String bossSheetKey = BOSS_SHEET_KEYS[activeBossId];
        boolean use3DSheet = RebornGfx.hasAsset(bossSheetKey);

        if (activeBossId == BOSS_NIGHTSHADE && !bossDying) {
            paintNightshadeMirages(g, drawW, drawH, boss3DFrame, boss3DFlipX, renderRot, use3DSheet);
        }

        int hullTint = 0xFFFFFFFF;
        if (fpStaggerTimer > 0 && !bossDying) {
            hullTint = ((fpHudPulsePhase & 0x200000) != 0) ? 0xFFFFD8A0 : 0xFFFFFFFF;
        } else if (fpHyperArmorTimer > 0 && !bossDying) {
            // Subtle golden-white Hyper-Armor sheen
            hullTint = ((fpHudPulsePhase & 0x200000) != 0) ? 0xFFFFF2C0 : 0xFFFFFFFF;
        }

        if (use3DSheet) {
            RebornGfx.drawSpriteFrame(g, bossSheetKey, boss3DFrame, 2, 4,
                    sx, sy, drawW, drawH, renderRot, boss3DFlipX, hullTint, RebornGfx.BLEND_NORMAL);
            if (activeBossId == BOSS_VALKYRIE && !bossDying && (boss3DFrame == 4 || boss3DFrame == 5)) {
                RebornGfx.drawSpriteFrame(g, bossSheetKey, boss3DFrame, 2, 4,
                        sx, sy, drawW, drawH, renderRot, boss3DFlipX, 0x38FFAA33, RebornGfx.BLEND_ADDITIVE);
            }
            if (fpHitFlash > 0 && !bossDying) {
                int flashCol = (activeBossId == BOSS_ARCHON) ? 0xAAFFE488 : 0xAAFFFFFF;
                RebornGfx.drawSpriteFrame(g, bossSheetKey, boss3DFrame, 2, 4,
                        sx, sy, drawW, drawH, renderRot, boss3DFlipX, flashCol, RebornGfx.BLEND_ADDITIVE);
            }
        } else {
            // Graceful single-frame fallback (e.g., headless tests or missing sheet)
            boolean flipX = BOSS_IS_DIRECTIONAL[activeBossId] && !bossFacingRight;
            boolean valkPreLaunch = (activeBossId == BOSS_VALKYRIE && !bossDying
                    && countActiveSatellitesAnyState() < getDesiredSatCount()
                    && fpSatRespawnTimer >= 425984);
            boolean valkBayOpen = (activeBossId == BOSS_VALKYRIE)
                    && (fpBayOpenTimer > 0 || valkPreLaunch || (bossDying && ((vfxClockMs / 70) & 1) == 0))
                    && RebornGfx.hasAsset(KEY_VALKYRIE_BAY_OPEN);
            boolean nightBurnHard = (activeBossId == BOSS_NIGHTSHADE && !bossDying
                    && (fpDashTimer > 0 || (fpTelegraphTimer > 0 && fpTelegraphTimer <= 32768))
                    && RebornGfx.hasAsset(KEY_NIGHTSHADE_BURN));

            String activeHullKey = BOSS_ASSET_KEYS[activeBossId];
            if (valkBayOpen) {
                activeHullKey = KEY_VALKYRIE_BAY_OPEN;
            } else if (nightBurnHard) {
                activeHullKey = KEY_NIGHTSHADE_BURN;
            }
            RebornGfx.drawSprite(g, activeHullKey, sx, sy, drawW, drawH, bossRot, flipX, hullTint, RebornGfx.BLEND_NORMAL);
            if (activeBossId == BOSS_ICARUS && RebornGfx.hasAsset(KEY_ICARUS_PULSE)) {
                int s01 = (FixedPoint.sinLut(fpIcarusPulsePhase) + FP_ONE) >> 1;
                int pulseA = 64 + ((s01 * 128) >> 16);
                RebornGfx.drawSprite(g, KEY_ICARUS_PULSE, sx, sy, drawW, drawH,
                        bossRot, flipX, (pulseA << 24) | 0x00FFFFFF, RebornGfx.BLEND_ADDITIVE);
            }
            if (fpHitFlash > 0 && !bossDying) {
                int flashCol = (activeBossId == BOSS_ARCHON) ? 0xAAFFE488 : 0xAAFFFFFF;
                RebornGfx.drawSprite(g, activeHullKey, sx, sy, drawW, drawH, bossRot, flipX, flashCol, RebornGfx.BLEND_ADDITIVE);
            }
        }

        // [Z3.5] v7 Pure Additive Combat Effects over Valkyrie's 3D Model (Red Target Laser, Muzzle Flare & P2 Red Alarms — ZERO 2D Stickers!)
        if (activeBossId == BOSS_VALKYRIE) {
            paintValkyrieV7Effects(g, sx, sy, drawW, drawH, boss3DFrame, boss3DFlipX, renderRot);
        }

        // ARCHON-ZERO Pulsing Central Solar Reactor Eye Iris / Supernova Death Core
        if (activeBossId == BOSS_ARCHON) {
            GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
            if (bossDying) {
                int crashDur = (GameLogic.player != null && GameLogic.player.losingLastLife) ? 39322 : 72090;
                int pFP = (crashDur > 0) ? (int) ((((long) fpDyingTimer) << 16) / (long) crashDur) : FP_ONE;
                if (pFP > FP_ONE) {
                    pFP = FP_ONE;
                }
                int novaR = 4 + (((drawW * 42 / 100) * pFP) >> 16);
                RebornUiPanel.drawDiamond(g, sx, sy, novaR, novaR, 0xAAFFD25A);
                RebornUiPanel.drawDiamond(g, sx, sy, (novaR * 62) / 100, (novaR * 62) / 100, 0xEEFFFFFF);
                g.setColor(0xDDFFF4CC);
                int ray = (novaR * 145) / 100;
                g.drawLine(sx - ray, sy, sx + ray, sy);
                g.drawLine(sx, sy - ray, sx, sy + ray);
            } else {
                boolean chargingBeam = beamActive || (fpTelegraphTimer > 0 && nextAttackKind == 2);
                int breathe = (FixedPoint.sinLut(fpHudPulsePhase) * 2) >> 16;
                int eyeR = ((drawH * (chargingBeam ? 22 : 14)) / 100) + breathe;
                if (eyeR < 4) {
                    eyeR = 4;
                }
                int outerEyeCol = chargingBeam ? 0xDDFFD25A : 0xAA32F5D0;
                RebornUiPanel.drawDiamond(g, sx, sy, eyeR + 2, eyeR + 2, outerEyeCol);
                RebornUiPanel.drawDiamond(g, sx, sy, (eyeR >> 1) + 1, (eyeR >> 1) + 1, 0xEEFFF8D0);
            }
            GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
        }

        // Nightshade Real Craft Crimson Thermal Flare Tell & Converging Target Revealed Reticle
        if (activeBossId == BOSS_NIGHTSHADE && !bossDying) {
            if (fpTelegraphTimer > 0 && hasAnyActiveMirage()) {
                getBossMuzzleWorldPos(muzzlePos);
                if (safeWorldToScreenPos(tempScreen2, muzzlePos)) {
                    int dr = worldMetersToScreenPx(49152); // 0.75m crimson flare diamond
                    if (dr < 4) {
                        dr = 4;
                    }
                    GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
                    RebornUiPanel.drawDiamond(g, tempScreen2[0], tempScreen2[1], dr + 2, dr + 2, 0xEEFF2244);
                    RebornUiPanel.drawDiamond(g, tempScreen2[0], tempScreen2[1], dr >> 1, dr >> 1, 0xFFFFFFFF);
                    GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
                }
            }
            if (fpRevealReticleTimer > 0) {
                int pulseR = ((FixedPoint.sinLut(fpHudPulsePhase << 1) * 3) >> 16);
                int rr = (drawH >> 1) + 5 + pulseR;
                int innerRr = (rr * 68) / 100;
                g.setColor(0xEEFF2244);
                g.drawLine(sx, sy - rr, sx + rr, sy);
                g.drawLine(sx + rr, sy, sx, sy + rr);
                g.drawLine(sx, sy + rr, sx - rr, sy);
                g.drawLine(sx - rr, sy, sx, sy - rr);
                g.setColor(0xCCFF8899);
                g.drawLine(sx, sy - innerRr, sx + innerRr, sy);
                g.drawLine(sx + innerRr, sy, sx, sy + innerRr);
                g.drawLine(sx, sy + innerRr, sx - innerRr, sy);
                g.drawLine(sx - innerRr, sy, sx, sy - innerRr);
            }
            if (fpFeedbackArcTimer > 0) {
                tempPos2[0] = feedbackSrcX;
                tempPos2[1] = feedbackSrcY;
                if (safeWorldToScreenPos(tempScreen2, tempPos2)) {
                    int seed = (vfxClockMs / 40) ^ 31337;
                    RebornUiPanel.drawPlasmaTether(g, tempScreen2[0], tempScreen2[1], sx, sy, seed, 0xCC38E8FF, 0xFFFFFFFF, 7, 6);
                }
            }
        }

        // [Z4] Orbiting / Grabbed / Thrown Satellites + Crackling Plasma Tethers + Grabbable Corner Brackets
        if (!bossDying && activeBossId != BOSS_NIGHTSHADE) {
            paintSatellitesAndTethers(g, sx, sy, drawW, drawH);
        }

        // [Z5] Progressive Hull Damage Arcs + Glitching Shield / Aura Rings + Expanding Double-Ring Shockwaves + Shatter Debris
        if (!bossDying) {
            paintDefenseAurasAndDamageWear(g, sx, sy, drawW, drawH);
        }
        if (fpShockwaveTimer > 0) {
            paintShockwaveRings(g, sx, sy, drawW, drawH);
        }
        paintDebrisShards(g);

        RebornGfx.resetGraphicsState(g);
    }

    private static void paintThrusterPlumes(fgolGraphics g, int sx, int sy, int drawW, int drawH) {
        int jitter = ((vfxClockMs / 50) * 1103515245 + 12345) & 7; // deterministic 20 Hz integer flicker
        int plumeLen = ((drawW * (22 + jitter * 2)) / 100);
        if (plumeLen < 8) {
            plumeLen = 8;
        }
        int halfW = drawH / 7;
        if (halfW < 3) {
            halfW = 3;
        }

        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
        if (activeBossId == BOSS_VALKYRIE) {
            // v7 Pure Additive VTOL Thruster Plume + Bold Downward Orange Tractor Launch Beam behind 3D Valkyrie!
            selectBoss3DFrameAndFlip(bossFrameOut);
            int curValkFrame = bossFrameOut[0];
            boolean flipX = (bossFrameOut[1] != 0);
            int effRot = (bossFrameOut[2] != 0) ? 0 : bossRot;

            // Additive pulsing amber thruster plume emerging cleanly from Valkyrie's 3D VTOL pod (skipped on F2 front-on!)
            if (curValkFrame != 2) {
                computeHullAnchorPx(sx, sy, drawW, drawH, VALK_THRUSTER_X_PM, VALK_THRUSTER_Y_PM, flipX, effRot, valkPt);
                int dirX = flipX ? 1 : -1;
                int absVx = bossVel[0] < 0 ? -bossVel[0] : bossVel[0];
                int liftBoost = (bossVel[1] < 0 ? (-bossVel[1] >> 17) : 0) + (absVx >> 18);
                if (liftBoost > 12) {
                    liftBoost = 12;
                }
                int vtolLen = plumeLen + 2 + liftBoost;
                int pDx = dirX * ((vtolLen * 55) / 100);
                int pDy = (curValkFrame == 3) ? ((vtolLen * 40) / 100) : ((vtolLen * 82) / 100);
                drawPlumeConeVec(g, valkPt[0], valkPt[1], pDx, pDy, halfW + 1, 0x88FF6A18, 0xEEFFF4CC);
                RebornUiPanel.drawDiamond(g, valkPt[0], valkPt[1], 3, 3, 0xEEFFF6D0);
            }

            // Bold Visible Downward Orange Tractor Launch Beam whenever Ventral Hive-Bay is open (F4/F5, 2.2s wide hold!)
            boolean preLaunchWarm = (countActiveSatellitesAnyState() < getDesiredSatCount() && fpSatRespawnTimer >= 425984);
            boolean bayActive = (fpBayOpenTimer > 0 || fpBayFlareTimer > 0 || fpBayCloseTimer > 0 || preLaunchWarm);
            if (bayActive && curValkFrame != 2) {
                computeHullAnchorPx(sx, sy, drawW, drawH, VALK_BAY_X_PM, VALK_BAY_Y_PM, flipX, effRot, valkPt2);
                int bayX = valkPt2[0];
                int bayY = valkPt2[1];
                boolean fullLaunch = (curValkFrame == 5) || (fpBayOpenTimer > 0 && fpBayOpenTimer <= VALK_BAY_HOLD_THRESHOLD_FP);
                int coneH = fullLaunch ? ((drawH * 88) / 100) : ((drawH * 44) / 100);
                int coneTopW = (drawW * (fullLaunch ? 16 : 10)) / 100;
                int coneBotW = (drawW * (fullLaunch ? 32 : 20)) / 100;
                if (coneTopW < 6) {
                    coneTopW = 6;
                }
                if (coneBotW < 14) {
                    coneBotW = 14;
                }
                g.setColor(fullLaunch ? 0x66FF7A18 : 0x44FF8822);
                g.fillTriangle(bayX - coneTopW, bayY, bayX + coneTopW, bayY, bayX - coneBotW, bayY + coneH);
                g.fillTriangle(bayX + coneTopW, bayY, bayX + coneBotW, bayY + coneH, bayX - coneBotW, bayY + coneH);
                g.setColor(fullLaunch ? 0x99FFD455 : 0x66FFDD77);
                int innerTop = coneTopW >> 1;
                int innerBot = coneBotW >> 1;
                g.fillTriangle(bayX - innerTop, bayY, bayX + innerTop, bayY, bayX - innerBot, bayY + (coneH * 85) / 100);
                g.fillTriangle(bayX + innerTop, bayY, bayX + innerBot, bayY + (coneH * 85) / 100, bayX - innerBot, bayY + (coneH * 85) / 100);
                if (fullLaunch) {
                    int scrollPhase = (vfxClockMs * 48) & 0xFFFF;
                    for (int r = 0; r < 3; r++) {
                        int ph = (scrollPhase + r * 21845) & 0xFFFF;
                        int ry = bayY + ((coneH * ph) >> 16);
                        int rw = coneTopW + (((coneBotW - coneTopW) * ph) >> 16);
                        int barA = ((65536 - ph) * 210) >> 16;
                        if (barA > 20) {
                            g.setColor((barA << 24) | 0x00FFE480);
                            g.drawLine(bayX - rw, ry, bayX + rw, ry);
                        }
                    }
                }
            }
        } else if (activeBossId == BOSS_ICARUS) {
            int ventY = sy + (drawH * 32) / 100;
            drawPlumeCone(g, sx, ventY, 0, plumeLen, halfW + 2, 0x773FA8FF, 0xDDE0FFFF);
            // 2 staggered downward-drifting expanding ventral anti-grav ripple rings!
            int maxDrop = (drawH * 65) / 100;
            if (maxDrop < 12) {
                maxDrop = 12;
            }
            for (int r = 0; r < 2; r++) {
                int ph = (fpAntiGravRipplePhase + (r * 32768)) & 0xFFFF; // [0..65535]
                int dropY = ventY + ((maxDrop * ph) >> 16);
                int ripRx = ((drawW * 16) / 100) + ((((drawW * 26) / 100) * ph) >> 16);
                int ripRy = ripRx / 3;
                if (ripRy < 2) {
                    ripRy = 2;
                }
                int ripA = ((65536 - ph) * 170) >> 16;
                if (ripA > 12) {
                    g.setColor((ripA << 24) | 0x0038E8FF);
                    drawEllipticalRing(g, sx, dropY, ripRx, ripRy, fpAuraRot, 10);
                }
            }
        } else if (activeBossId == BOSS_NIGHTSHADE) {
            // V4-VIS-02 fix: sleek tapered Mach plasma cones (zero blunt pink rectangles!)
            int dirX = bossFacingRight ? -1 : 1;
            int tailX = sx + dirX * ((drawW * 42) / 100);
            boolean dashing = fpDashTimer > 0;
            int absVx = bossVel[0] < 0 ? -bossVel[0] : bossVel[0];
            int machExtra = dashing ? ((drawW * 34) / 100) : ((absVx >> 18) & 12);
            int jetLen = plumeLen + machExtra;
            int coneHalf = dashing ? (halfW + 1) : halfW;
            if (coneHalf < 2) {
                coneHalf = 2;
            }
            drawPlumeCone(g, tailX, sy - 2, dirX * jetLen, 0, coneHalf, 0x77C838FF, 0xDDE0FFFF);
            drawPlumeCone(g, tailX, sy + 2, dirX * ((jetLen * 78) / 100), 0,
                    coneHalf > 2 ? coneHalf - 1 : 2, 0x88FF2255, 0xEEFFF4CC);
            if (dashing) {
                // Mach shock diamonds along tapered hypersonic exhaust!
                RebornUiPanel.drawDiamond(g, tailX + dirX * (jetLen / 3), sy, 3, 2, 0xEEFFFFFF);
                RebornUiPanel.drawDiamond(g, tailX + dirX * ((jetLen * 3) / 5), sy, 2, 2, 0xCC80F0FF);
            }
        } else {
            drawPlumeCone(g, sx, sy + (drawH * 30) / 100, 0, (plumeLen * 4) / 5, halfW + 3, 0x77FFD25A, 0xDDFFF4CC);
        }
        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
    }

    private static void drawPlumeCone(
            fgolGraphics g, int nx, int ny, int dx, int dy, int halfW, int outerCol, int coreCol) {
        drawPlumeConeVec(g, nx, ny, dx, dy, halfW, outerCol, coreCol);
    }

    /**
     * Angle-true tapered exhaust plume cone with exact perpendicular nozzle base for ANY tilt angle!
     */
    private static void drawPlumeConeVec(
            fgolGraphics g, int nx, int ny, int dx, int dy, int halfW, int outerCol, int coreCol) {
        int px;
        int py;
        int len = (int) Math.sqrt((double) (dx * dx + dy * dy));
        if (len >= 2) {
            px = (-dy * halfW) / len;
            py = (dx * halfW) / len;
            if (px == 0 && py == 0) {
                px = halfW;
            }
        } else {
            px = halfW;
            py = 0;
        }
        g.setColor(outerCol);
        g.fillTriangle(nx - px, ny - py, nx + px, ny + py, nx + dx, ny + dy);
        g.setColor(coreCol);
        g.fillTriangle(nx - (px >> 1), ny - (py >> 1), nx + (px >> 1), ny + (py >> 1),
                nx + ((dx * 58) / 100), ny + ((dy * 58) / 100));
    }

    // =========================================================================
    // V7 PRE-RENDERED 3D SPRITE-SHEET FRAME SELECTORS & PURE ADDITIVE VFX
    // =========================================================================

    /**
     * Deterministic, zero-allocation v7 3D frame selector for all 4 story duel bosses (2x4 sheets).
     * Writes: out[0] = frameIdx [0..7], out[1] = flipX (0/1), out[2] = suppress2DRot (0/1).
     */
    private static void selectBoss3DFrameAndFlip(int[] out) {
        int hpPct = (bossMaxHp > 0) ? (bossHp * 100) / bossMaxHp : 100;
        boolean p2Damaged = (bossPhase >= 2 || hpPct < 50);

        if (activeBossId == BOSS_VALKYRIE) {
            boolean flip = !bossFacingRight;
            // 1. Smooth 0.42s 3D turnaround sweep: F0 -> F1 -> F2 (front-on!) -> F1(flipped) -> F0(flipped)
            if (fpBossTurnTimer > 0 && !bossDying) {
                int dur = fpBossTurnDur > 0 ? fpBossTurnDur : VALK_TURN_DUR_FP;
                int p = ((dur - fpBossTurnTimer) * 100) / dur;
                if (p < 20) {
                    out[0] = 0;
                    out[1] = turnFromFacingRight ? 0 : 1;
                } else if (p < 40) {
                    out[0] = 1;
                    out[1] = turnFromFacingRight ? 0 : 1;
                } else if (p < 60) {
                    out[0] = 2; // Front-on 3D view!
                    out[1] = 0;
                } else if (p < 80) {
                    out[0] = 1;
                    out[1] = flip ? 1 : 0;
                } else {
                    out[0] = 0;
                    out[1] = flip ? 1 : 0;
                }
                out[2] = 1;
                return;
            }
            // 2. Belly Bay Drone Launch / Respawn: F4 (half-open) -> F5 (2.2s wide-open) -> F4 (closing)
            boolean preLaunch = !bossDying && countActiveSatellitesAnyState() < getDesiredSatCount()
                    && fpSatRespawnTimer >= 425984;
            if (fpBayOpenTimer > 0 && !bossDying) {
                out[0] = (fpBayOpenTimer > VALK_BAY_HOLD_THRESHOLD_FP) ? 4 : 5;
                out[1] = flip ? 1 : 0;
                out[2] = 0;
                return;
            }
            if ((preLaunch || fpBayCloseTimer > 0) && !bossDying) {
                out[0] = 4;
                out[1] = flip ? 1 : 0;
                out[2] = 0;
                return;
            }
            // 3. Chin Cannon Firing / Telegraph Peak -> F6 (firing recoil w/ muzzle glow)
            if ((fpValkFireFrameTimer > 0 || (fpTelegraphTimer > 0 && fpTelegraphTimer <= 26214)) && !bossDying) {
                out[0] = 6;
                out[1] = flip ? 1 : 0;
                out[2] = 0;
                return;
            }
            // 4. Fast Dive / Charge Attack -> F3 (pre-rendered 3D forward dive pitch!)
            int absVx = bossVel[0] < 0 ? -bossVel[0] : bossVel[0];
            if (!bossDying && (bossVel[1] > 458752 || (absVx > 2097152 && bossVel[1] > 196608))) {
                out[0] = 3;
                out[1] = flip ? 1 : 0;
                out[2] = 1; // 3D dive angle already rendered cleanly into F3
                return;
            }
            // 5. Phase 2 (<50% HP) Battle-Damaged Sparking 3D Hull -> F7
            if (p2Damaged || bossDying) {
                out[0] = 7;
                out[1] = flip ? 1 : 0;
                out[2] = 0;
                return;
            }
            // 6. Clean Hover / Cruise -> F0
            out[0] = 0;
            out[1] = flip ? 1 : 0;
            out[2] = 0;
            return;
        }

        if (activeBossId == BOSS_ICARUS) {
            boolean flip = (bossSmoothVx < 0);
            int absVx = bossSmoothVx < 0 ? -bossSmoothVx : bossSmoothVx;
            // 1. Aegis Shield Active OR Attack Telegraph -> F4 -> F5 -> F6 cyan-white Aegis overcharge!
            if (!bossDying && fpStaggerTimer <= 0 && (fpTelegraphTimer > 0 || defenseActive)) {
                if (fpTelegraphTimer > 0) {
                    int denom = fpTelegraphMax > 0 ? fpTelegraphMax : 45875;
                    int p = ((denom - fpTelegraphTimer) * 100) / denom;
                    out[0] = (p < 34) ? 4 : ((p < 68) ? 5 : 6);
                } else {
                    int step = (vfxClockMs / 220) & 3;
                    out[0] = (step == 0) ? 4 : ((step == 2) ? 6 : 5);
                }
                out[1] = flip ? 1 : 0;
                out[2] = 0;
                return;
            }
            // 2. Phase 2 (<50% HP) Staggered / Low-HP Idle / Dying -> F7 damaged sparking 3D hull
            if (bossDying || (p2Damaged && (fpStaggerTimer > 0 || absVx < 786432))) {
                out[0] = 7;
                out[1] = flip ? 1 : 0;
                out[2] = 0;
                return;
            }
            // 3. Buttery 3D Saucer Banking from |bossSmoothVx|: F0 (0) -> F1 (20) -> F2 (40) -> F3 (60 deg)
            if (absVx < 524288) {
                out[0] = 0;
                out[1] = 0;
                out[2] = 0;
            } else if (absVx < 1310720) {
                out[0] = 1;
                out[1] = flip ? 1 : 0;
                out[2] = 1;
            } else if (absVx < 2228224) {
                out[0] = 2;
                out[1] = flip ? 1 : 0;
                out[2] = 1;
            } else {
                out[0] = 3;
                out[1] = flip ? 1 : 0;
                out[2] = 1;
            }
            return;
        }

        if (activeBossId == BOSS_NIGHTSHADE) {
            boolean flip = !bossFacingRight;
            // 1. Smooth 0.38s 3D barrel-roll turnaround: F0 -> F1 -> F2 (front-on!) -> F1(flipped) -> F0(flipped)
            if (fpBossTurnTimer > 0 && !bossDying) {
                int dur = fpBossTurnDur > 0 ? fpBossTurnDur : NIGHT_TURN_DUR_FP;
                int p = ((dur - fpBossTurnTimer) * 100) / dur;
                if (p < 20) {
                    out[0] = 0;
                    out[1] = turnFromFacingRight ? 0 : 1;
                } else if (p < 40) {
                    out[0] = 1;
                    out[1] = turnFromFacingRight ? 0 : 1;
                } else if (p < 60) {
                    out[0] = 2; // Razor front-on predator!
                    out[1] = 0;
                } else if (p < 80) {
                    out[0] = 1;
                    out[1] = flip ? 1 : 0;
                } else {
                    out[0] = 0;
                    out[1] = flip ? 1 : 0;
                }
                out[2] = 1;
                return;
            }
            // 2. High-Speed Phantom Dash -> F6
            if (fpDashTimer > 0 && !bossDying) {
                out[0] = 6;
                out[1] = flip ? 1 : 0;
                out[2] = 0;
                return;
            }
            // 3. Mirage Clone Deploy / Telegraph -> F5 (Prism-Wing Flare!)
            if ((hasAnyActiveMirage() || defenseActive || fpTelegraphTimer > 0) && !bossDying) {
                out[0] = 5;
                out[1] = flip ? 1 : 0;
                out[2] = 0;
                return;
            }
            // 4. Diving Attack Sweep -> F3
            if (bossVel[1] > 458752 && !bossDying) {
                out[0] = 3;
                out[1] = flip ? 1 : 0;
                out[2] = 1;
                return;
            }
            // 5. Phase 2 (<50% HP) Magma-Cracked Stealth Hull -> F7
            if (p2Damaged || bossDying) {
                out[0] = 7;
                out[1] = flip ? 1 : 0;
                out[2] = 0;
                return;
            }
            // 6. Afterburner Cruise (|vx| >= 18 m/s) -> F4, else Hover F0
            int absVx = bossVel[0] < 0 ? -bossVel[0] : bossVel[0];
            out[0] = (absVx >= 1179648) ? 4 : 0;
            out[1] = flip ? 1 : 0;
            out[2] = 0;
            return;
        }

        // BOSS_ARCHON (2 cols x 4 rows)
        boolean flip = (bossSmoothVx < 0);
        int absVx = bossSmoothVx < 0 ? -bossSmoothVx : bossSmoothVx;
        // 1. Active Solar Lance Beam Firing -> F6 (Peak Supernova Core!)
        if (beamActive && !bossDying) {
            out[0] = 6;
            out[1] = 0;
            out[2] = 1;
            return;
        }
        // 2. Escalating Solar Lance Charge Telegraph -> F4 -> F5 -> F6
        if (fpTelegraphTimer > 0 && !bossDying) {
            int denom = fpTelegraphMax > 0 ? fpTelegraphMax : 49152;
            int p = ((denom - fpTelegraphTimer) * 100) / denom;
            out[0] = (p < 40) ? 4 : ((p < 78) ? 5 : 6);
            out[1] = 0;
            out[2] = 1;
            return;
        }
        // 3. Phase 3 Eclipse Overdrive / Dying -> F7 (Molten Eclipse Core!)
        if (bossPhase >= 3 || bossDying) {
            out[0] = 7;
            out[1] = flip ? 1 : 0;
            out[2] = 0;
            return;
        }
        // 4. Ascending Tilt -> F3
        if (bossVel[1] < -163840) {
            out[0] = 3;
            out[1] = flip ? 1 : 0;
            out[2] = 1;
            return;
        }
        // 5. Smooth 3D Yaw from |bossSmoothVx|: F0 (0) -> F1 (20) -> F2 (40 deg)
        if (absVx < 655360) {
            out[0] = 0;
            out[1] = 0;
            out[2] = 0;
        } else if (absVx < 1835008) {
            out[0] = 1;
            out[1] = flip ? 1 : 0;
            out[2] = 1;
        } else {
            out[0] = 2;
            out[1] = flip ? 1 : 0;
            out[2] = 1;
        }
    }

    /**
     * Deterministic, zero-allocation v7 3D frame selector for all 3 boss minions (2x2 sheets).
     */
    private static int selectSatellite3DFrame(int bossId, int satIdx) {
        if (bossId == BOSS_VALKYRIE) {
            int st = satState[satIdx];
            if (st == SAT_DIVE_OR_MINE || st == SAT_GRABBED || st == SAT_THROWN) {
                return 2; // F2 crimson alert lens flare!
            }
            int vx = satVx[satIdx];
            if (st == SAT_ORBIT) {
                // Orbit tangent horizontal motion: positive = sweeping right (F1), negative = sweeping left (F3)
                int sinOrb = FixedPoint.sinLut(satOrbitAngle[satIdx]);
                vx = -sinOrb;
            }
            if (vx > 24576) {
                return 1; // F1 turned right
            }
            if (vx < -24576) {
                return 3; // F3 turned left
            }
            return 0; // F0 hovering front-on
        }
        if (bossId == BOSS_ICARUS) {
            // Smooth 6 fps 3D axial spin: F0 -> F1 -> F2 -> F3
            return ((vfxClockMs / 167) + satIdx) & 3;
        }
        if (bossId == BOSS_ARCHON) {
            // Smooth 7 fps 3D crystal tumble: F0 -> F1 -> F2 -> F3
            return ((vfxClockMs / 143) + satIdx) & 3;
        }
        return 0;
    }

    private static void updateValkyrie3DState(ObjPlayer player, int dt, long ldt) {
        if (fpValkMuzzleFlashTimer > 0) {
            fpValkMuzzleFlashTimer = fpValkMuzzleFlashTimer > dt ? fpValkMuzzleFlashTimer - dt : 0;
        }
        if (fpValkHitRecoilX != 0 || fpValkHitRecoilY != 0) {
            int recStep = (int) ((2097152L * ldt) >> 16);
            fpValkHitRecoilX = GameLogic.moveValueWithDamping(fpValkHitRecoilX, 0, recStep, 65536, 4096);
            fpValkHitRecoilY = GameLogic.moveValueWithDamping(fpValkHitRecoilY, 0, recStep, 65536, 4096);
        }

        // Track player aim angle for sweeping crimson target laser & muzzle flash spike
        if (player != null && fpStaggerTimer <= 0) {
            getBossMuzzleWorldPos(muzzlePos);
            tempDir[0] = player.fpPos[0] - muzzlePos[0];
            tempDir[1] = player.fpPos[1] - muzzlePos[1];
            int dist = VecMath.norm2d(tempDir, tempDir);
            if (dist > 4096) {
                int aimAng = FixedPoint.asinLut(tempDir[1]);
                if (tempDir[0] < 0) {
                    aimAng = ANGLE_180 - aimAng;
                }
                aimAng &= ANGLE_MASK;
                fpValkTurretAngle = GameLogic.moveAngleWithDamping(fpValkTurretAngle, aimAng, (int) ((17694720L * ldt) >> 16), 524288, 8192);
            }
        }

        // Phase 2 (< 50% HP) Battle Damage: periodic dark smoke puffs & crackling hull sparks!
        if (bossMaxHp > 0 && (bossPhase >= 2 || (bossHp * 100) < (bossMaxHp * 50)) && isBossVisibleOnScreen()) {
            fpValkP2SmokeTimer -= dt;
            if (fpValkP2SmokeTimer <= 0) {
                fpValkP2SmokeTimer = 15729; // every 0.24s
                int rearSign = bossFacingRight ? -1 : 1;
                tempPos[0] = bossPos[0] + rearSign * ((BOSS_WORLD_W[BOSS_VALKYRIE] * 28) / 100) + GameLogic.randRange(-65536, 65536);
                tempPos[1] = bossPos[1] + GameLogic.randRange(-65536, 65536);
                BossBridge.spawnEffect(8, 1, tempPos, 78643);  // dark battle-damage smoke puff
                BossBridge.spawnEffect(23, 2, tempPos, 58982); // crackling amber hull sparks
                if (((vfxClockMs / 240) & 1) == 0) {
                    tempPos[0] = bossPos[0] + GameLogic.randRange(-131072, 131072);
                    tempPos[1] = bossPos[1] - 32768;
                    BossBridge.spawnEffect(46, 2, tempPos, 58982); // electric short-circuit sparks
                }
            }
        }
    }

    private static void computeHullAnchorPx(
            int sx, int sy, int drawW, int drawH, int xPm, int yPm, boolean flipX, int hullRot, int[] outPx) {
        int lx = ((xPm - 500) * drawW) / 1000;
        int ly = ((yPm - 500) * drawH) / 1000;
        if (flipX) {
            lx = -lx;
        }
        int cosH = FixedPoint.sinLut((hullRot + ANGLE_90) & ANGLE_MASK);
        int sinH = FixedPoint.sinLut(hullRot);
        outPx[0] = sx + ((lx * cosH - ly * sinH) >> 16);
        outPx[1] = sy + ((lx * sinH + ly * cosH) >> 16);
    }

    /**
     * Pure additive VFX accents over Valkyrie's pre-rendered 3D model (ZERO flat 2D sticker overlays!):
     * sweeping crimson target laser, firing muzzle flare, and Phase 2 flashing red alarm beacons.
     */
    private static void paintValkyrieV7Effects(
            fgolGraphics g, int sx, int sy, int drawW, int drawH, int valkFrame, boolean flipX, int renderRot) {
        if (bossDying) {
            return;
        }
        int hpPct = (bossMaxHp > 0) ? (bossHp * 100) / bossMaxHp : 100;
        boolean p2Damaged = (bossPhase >= 2 || hpPct < 50);

        int muzX;
        int muzY;
        if (valkFrame == 2) {
            computeHullAnchorPx(sx, sy, drawW, drawH, 500, 815, false, renderRot, valkPt);
        } else {
            computeHullAnchorPx(sx, sy, drawW, drawH, VALK_CHIN_MUZZLE_X_PM, VALK_CHIN_MUZZLE_Y_PM, flipX, renderRot, valkPt);
        }
        muzX = valkPt[0];
        muzY = valkPt[1];

        int aimAng = fpValkTurretAngle;
        int aimCos = FixedPoint.sinLut((aimAng + ANGLE_90) & ANGLE_MASK);
        int aimSin = FixedPoint.sinLut(aimAng);

        // 1. Sweeping Red Target Laser from Valkyrie's 3D chin barrel during Attack Telegraphs!
        if (fpTelegraphTimer > 0) {
            int denom = fpTelegraphMax > 0 ? fpTelegraphMax : 55706;
            int progFP = FP_ONE - (int) ((((long) fpTelegraphTimer) << 16) / (long) denom);
            if (progFP < 0) {
                progFP = 0;
            } else if (progFP > FP_ONE) {
                progFP = FP_ONE;
            }
            int sweepAmp = ((FP_ONE - progFP) * 420000) >> 16;
            int sweepOff = (int) (((long) FixedPoint.sinLut((vfxClockMs * 32000) & ANGLE_MASK) * (long) sweepAmp) >> 16);
            int laserAng = (aimAng + sweepOff) & ANGLE_MASK;
            int lCos = FixedPoint.sinLut((laserAng + ANGLE_90) & ANGLE_MASK);
            int lSin = FixedPoint.sinLut(laserAng);
            int laserLen = drawW * 3;
            if (laserLen < 160) {
                laserLen = 160;
            }
            int lex = muzX + ((lCos * laserLen) >> 16);
            int ley = muzY + ((lSin * laserLen) >> 16);
            if (safeWorldToScreenPos(tempScreen3, telegraphAimEnd)) {
                int tdx = tempScreen3[0] - muzX;
                int tdy = tempScreen3[1] - muzY;
                int tLen = (int) Math.sqrt((double) (tdx * tdx + tdy * tdy));
                if (tLen > 24 && tLen < laserLen) {
                    lex = muzX + ((lCos * tLen) >> 16);
                    ley = muzY + ((lSin * tLen) >> 16);
                }
            }
            boolean urgentStrobe = (fpTelegraphTimer < 16384 && ((vfxClockMs / 45) & 1) == 0);
            GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
            g.setColor(0x66FF2233);
            g.drawLine(muzX - 1, muzY - 1, lex - 1, ley - 1);
            g.drawLine(muzX + 1, muzY + 1, lex + 1, ley + 1);
            g.setColor(urgentStrobe ? 0xFFFFFFFF : 0xEEFF3344);
            g.drawLine(muzX, muzY, lex, ley);
            int retR = 3 + (((FP_ONE - progFP) * 5) >> 16);
            RebornUiPanel.drawDiamond(g, lex, ley, retR, retR, urgentStrobe ? 0xFFFFFFFF : 0xEEFF3344);
            GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
        }

        // 2. Blazing Additive Muzzle Flare right at 3D chin barrel tip on fire!
        if (fpValkMuzzleFlashTimer > 0) {
            int fProg = (int) ((((long) fpValkMuzzleFlashTimer) << 16) / 11796L);
            if (fProg > FP_ONE) {
                fProg = FP_ONE;
            }
            int fR = 4 + ((fProg * 8) >> 16);
            GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
            RebornUiPanel.drawDiamond(g, muzX, muzY, fR + 2, fR + 2, 0xCCFF8822);
            RebornUiPanel.drawDiamond(g, muzX, muzY, (fR * 60) / 100 + 1, (fR * 60) / 100 + 1, 0xFFFFFFFF);
            int spikeX = muzX + ((aimCos * (fR * 2)) >> 16);
            int spikeY = muzY + ((aimSin * (fR * 2)) >> 16);
            g.setColor(0xEEFFEE88);
            g.drawLine(muzX, muzY, spikeX, spikeY);
            GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
        }

        // 3. Phase 2 (< 50% HP) Flashing Red Alarm Flashers!
        if (p2Damaged) {
            boolean alarmA = ((vfxClockMs / 135) & 1) == 0;
            computeHullAnchorPx(sx, sy, drawW, drawH, alarmA ? 300 : 660, alarmA ? 350 : 530, flipX, renderRot, valkPt);
            GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
            RebornUiPanel.drawDiamond(g, valkPt[0], valkPt[1], 6, 6, 0xAAFF1A2A);
            RebornUiPanel.drawDiamond(g, valkPt[0], valkPt[1], 3, 3, 0xEEFFDDCC);
            g.setColor(0x99FF2233);
            g.drawLine(valkPt[0] - 7, valkPt[1], valkPt[0] + 7, valkPt[1]);
            g.drawLine(valkPt[0], valkPt[1] - 7, valkPt[0], valkPt[1] + 7);
            GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
        }
    }

    private static void paintNightshadeMirages(
            fgolGraphics g, int drawW, int drawH, int frameIdx, boolean flipX, int renderRot, boolean use3DSheet) {
        int glitchTick = (vfxClockMs / 90);
        // Smooth materialization fade-in (fpMirageFadeFP) and end-of-cycle fade-out (last 0.45s)
        int fadeFP = fpMirageFadeFP;
        if (fpDefenseTimer > 0 && fpDefenseTimer < 29491) {
            int endFade = (int) ((((long) fpDefenseTimer) << 16) / 29491L);
            if (endFade < fadeFP) {
                fadeFP = endFade;
            }
        }
        if (fadeFP <= 4096) {
            return;
        }
        int baseSpriteA = ((fadeFP * 120) >> 16);
        int baseScanA = ((fadeFP * 170) >> 16);
        for (int i = 0; i < MAX_MIRAGES; i++) {
            if (!mirageActive[i]) {
                continue;
            }
            tempPos2[0] = mirageX[i];
            tempPos2[1] = mirageY[i];
            if (!safeWorldToScreenPos(tempScreen2, tempPos2)) {
                continue;
            }
            int jitterX = (((glitchTick + i * 3) & 3) == 0) ? ((i == 0) ? 2 : -2) : 0;
            int mx = tempScreen2[0] + jitterX;
            int my = tempScreen2[1];
            int rgb = (((glitchTick + i) & 1) == 0) ? 0x0070D8FF : 0x00B858FF;
            int holoTint = (baseSpriteA << 24) | rgb;
            if (use3DSheet) {
                RebornGfx.drawSpriteFrame(g, BOSS_SHEET_KEYS[BOSS_NIGHTSHADE], frameIdx, 2, 4,
                        mx, my, drawW, drawH, renderRot, flipX, holoTint, RebornGfx.BLEND_ADDITIVE);
            } else {
                RebornGfx.drawSprite(g, BOSS_ASSET_KEYS[BOSS_NIGHTSHADE], mx, my, drawW, drawH, renderRot, flipX, holoTint, RebornGfx.BLEND_ADDITIVE);
            }

            // 3 crisp horizontal hologram glitch scanlines
            int scanHalfW = (drawW * 42) / 100;
            g.setColor((baseScanA << 24) | 0x0090F4FF);
            for (int k = 0; k < 3; k++) {
                int offY = ((((vfxClockMs / 45) + k * 5 + i * 3) % 15) - 7) * (drawH / 16);
                g.drawLine(mx - scanHalfW, my + offY, mx + scanHalfW, my + offY);
            }
        }
    }

    private static void paintSatellitesAndTethers(fgolGraphics g, int bossSx, int bossSy, int drawW, int drawH) {
        String satKey = BOSS_SAT_ASSET_KEYS[activeBossId];
        if (satKey == null || satKey.length() == 0) {
            return;
        }
        int satPx = worldMetersToScreenPx(SAT_WORLD_SIZE[activeBossId]);
        if (satPx < 16) {
            satPx = 16;
        }
        int halfSat = satPx >> 1;
        ObjPlayer player = GameLogic.player;

        // 1. Crackling Plasma Tethers (Icarus -> Relay Pods; Archon P2 Phalanx Shard <-> Adjacent Shard)
        if (activeBossId == BOSS_ICARUS) {
            int sideDx = (drawW * 38) / 100;
            int topDy = -(drawH * 34) / 100;
            for (int i = 0; i < MAX_SATS; i++) {
                if (satState[i] != SAT_ORBIT) {
                    continue;
                }
                tempPos2[0] = satX[i];
                tempPos2[1] = satY[i];
                if (!safeWorldToScreenPos(tempScreen2, tempPos2)) {
                    continue;
                }
                int pIdx = i % 3;
                int px = bossSx + ((pIdx == 0) ? -sideDx : ((pIdx == 1) ? sideDx : 0));
                int py = bossSy + ((pIdx == 2) ? topDy : 0);
                int seed = (vfxClockMs / 45) ^ (i * 7919);
                RebornUiPanel.drawPlasmaTether(g, px, py, tempScreen2[0], tempScreen2[1], seed, 0x9938E8FF, 0xEEFFFFFF, 6, 5);
                GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
                RebornUiPanel.drawDiamond(g, px, py, 3, 3, 0xEE38E8FF);
                GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
            }
            if (fpTetherSnapFxTimer > 0) {
                tempPos2[0] = snapSrcX;
                tempPos2[1] = snapSrcY;
                if (safeWorldToScreenPos(tempScreen2, tempPos2)) {
                    tempPos2[0] = (snapSrcX + snapDstX) >> 1;
                    tempPos2[1] = (snapSrcY + snapDstY) >> 1;
                    if (safeWorldToScreenPos(tempScreen3, tempPos2)) {
                        RebornUiPanel.drawPlasmaTether(g, tempScreen2[0], tempScreen2[1], tempScreen3[0], tempScreen3[1],
                                (vfxClockMs / 30), 0xCC38E8FF, 0xFFFFFFFF, 8, 5);
                    }
                }
            }
        } else if (activeBossId == BOSS_ARCHON && bossPhase == 2) {
            // Link adjacent active Phalanx Shards with molten-gold plasma arcs!
            for (int i = 0; i < MAX_SATS; i++) {
                int nxt = (i + 1) % MAX_SATS;
                if (satState[i] == SAT_ORBIT && satState[nxt] == SAT_ORBIT) {
                    tempPos2[0] = satX[i];
                    tempPos2[1] = satY[i];
                    if (!safeWorldToScreenPos(tempScreen2, tempPos2)) {
                        continue;
                    }
                    tempPos2[0] = satX[nxt];
                    tempPos2[1] = satY[nxt];
                    if (!safeWorldToScreenPos(tempScreen3, tempPos2)) {
                        continue;
                    }
                    int seed = (vfxClockMs / 45) ^ (i * 4099);
                    RebornUiPanel.drawPlasmaTether(g, tempScreen2[0], tempScreen2[1], tempScreen3[0], tempScreen3[1],
                            seed, 0x99FFD25A, 0xEE32F5D0, 5, 5);
                }
            }
        }

        // 2. Render each live Satellite Sprite + v4 Living Motion Signifiers
        int bracketCol = (activeBossId == BOSS_VALKYRIE) ? 0xCCFFE066
                : ((activeBossId == BOSS_ICARUS) ? 0xCC38E8FF : 0xCCFFD25A);
        int pulseOff = ((FixedPoint.sinLut(fpHudPulsePhase) * 2) >> 16);

        for (int i = 0; i < MAX_SATS; i++) {
            int st = satState[i];
            if (st == SAT_DEAD) {
                continue;
            }
            tempPos2[0] = satX[i];
            tempPos2[1] = satY[i];
            if (!safeWorldToScreenPos(tempScreen2, tempPos2)) {
                continue;
            }
            int cx = tempScreen2[0];
            int cy = tempScreen2[1];

            // Diving Drone lock-on sightline (Valkyrie P2)
            if (st == SAT_DIVE_OR_MINE && activeBossId == BOSS_VALKYRIE && satTimer[i] > 0) {
                tempPos2[0] = satVx[i];
                tempPos2[1] = satVy[i];
                if (safeWorldToScreenPos(tempScreen3, tempPos2)) {
                    g.setColor(0xBBFF3344);
                    g.drawLine(cx, cy, tempScreen3[0], tempScreen3[1]);
                }
            }

            // Thrown satellite blazing comet streaks
            if (st == SAT_THROWN && satProxy[i] != null) {
                int vx = satProxy[i].fpVel[0];
                int vy = satProxy[i].fpVel[1];
                int spd = VecMath.len2d(satProxy[i].fpVel);
                if (spd > 65536) {
                    int tx = cx - (int) ((((long) vx * 16L) / (long) spd));
                    int ty = cy - (int) ((((long) vy * 16L) / (long) spd));
                    g.setColor(0xFFFFFFFF);
                    g.drawLine(cx, cy, tx, ty);
                    g.setColor(bracketCol);
                    g.drawLine(cx + 1, cy - 1, tx + 1, ty - 1);
                    g.drawLine(cx - 1, cy + 1, tx - 1, ty + 1);
                }
            }

            String satSheetKey = BOSS_SAT_SHEET_KEYS[activeBossId];
            boolean useSat3DSheet = (satSheetKey != null && satSheetKey.length() > 0 && RebornGfx.hasAsset(satSheetKey));
            int sat3DFrame = useSat3DSheet ? selectSatellite3DFrame(activeBossId, i) : 0;
            int satDrawRot = (useSat3DSheet && st != SAT_THROWN) ? 0 : satRot[i];

            if (useSat3DSheet) {
                RebornGfx.drawSpriteFrame(g, satSheetKey, sat3DFrame, 2, 2,
                        cx, cy, satPx, satPx, satDrawRot, false, 0xFFFFFFFF, RebornGfx.BLEND_NORMAL);
            } else {
                RebornGfx.drawSprite(g, satKey, cx, cy, satPx, satPx, satRot[i], false, 0xFFFFFFFF, RebornGfx.BLEND_NORMAL);
            }

            // Per-Satellite Subtle Additive Core Accents (skip old 2D rotor lines over 3D Wasp-Drone jet pods!)
            if (activeBossId == BOSS_ICARUS && (st == SAT_ORBIT || st == SAT_GRABBED)) {
                int podR = 2 + (((vfxClockMs / 120) + i) & 1);
                GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
                RebornUiPanel.drawDiamond(g, cx, cy, podR + 1, podR + 1, 0x8838E8FF);
                RebornUiPanel.drawDiamond(g, cx, cy, 2, 2, 0xCCFFFFFF);
                GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
            } else if (activeBossId == BOSS_ARCHON && st != SAT_THROWN) {
                GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
                RebornUiPanel.drawDiamond(g, cx, cy, 3, 3, 0x8832F5D0);
                GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
            }

            if (st == SAT_GRABBED) {
                // Frantic electric struggle ring + additive pulse flash while clamped in player claw!
                if (useSat3DSheet) {
                    RebornGfx.drawSpriteFrame(g, satSheetKey, sat3DFrame, 2, 2,
                            cx, cy, satPx, satPx, satDrawRot, false, 0x66FFFFFF, RebornGfx.BLEND_ADDITIVE);
                } else {
                    RebornGfx.drawSprite(g, satKey, cx, cy, satPx, satPx, satRot[i], false, 0x77FFFFFF, RebornGfx.BLEND_ADDITIVE);
                }
                g.setColor(0xEE38E8FF);
                drawEllipticalRing(g, cx, cy, halfSat + 3, halfSat + 3, (fpAuraRot << 1) & ANGLE_MASK, 6);
            } else if (st == SAT_STUNNED) {
                // Sputtering electric cross-sparks
                int sp = halfSat + 2;
                g.setColor(0xEEFFEE55);
                g.drawLine(cx - sp, cy - 2, cx + sp, cy + 2);
                g.drawLine(cx - 2, cy + sp, cx + 2, cy - sp);
            } else if (st == SAT_DIVE_OR_MINE && activeBossId == BOSS_ARCHON) {
                // Pulsing countdown hazard ring on P3 Fracture-Shard Proximity Mine!
                boolean urgent = satTimer[i] < 98304;
                int mCol = (urgent && ((vfxClockMs / 90) & 1) == 0) ? 0xEEFF3333 : 0xEEFFD25A;
                g.setColor(mCol);
                drawEllipticalRing(g, cx, cy, halfSat + 4 + pulseOff, halfSat + 4 + pulseOff, fpAuraRot, 10);
            } else if (st == SAT_ORBIT) {
                // Pulsing 4-corner tactical GRAB ME bracket when defense active or player within 18m!
                tempPos2[0] = satX[i];
                tempPos2[1] = satY[i];
                boolean nearPlayer = (player != null
                        && GameObj.isPointInsideRangeOfPoint(player.fpPos, tempPos2, 1179648));
                if (defenseActive || nearPlayer) {
                    int b = halfSat + 2 + pulseOff;
                    int tick = 4;
                    g.setColor(bracketCol);
                    g.drawLine(cx - b, cy - b, cx - b + tick, cy - b);
                    g.drawLine(cx - b, cy - b, cx - b, cy - b + tick);
                    g.drawLine(cx + b, cy - b, cx + b - tick, cy - b);
                    g.drawLine(cx + b, cy - b, cx + b, cy - b + tick);
                    g.drawLine(cx - b, cy + b, cx - b + tick, cy + b);
                    g.drawLine(cx - b, cy + b, cx - b, cy + b - tick);
                    g.drawLine(cx + b, cy + b, cx + b - tick, cy + b);
                    g.drawLine(cx + b, cy + b, cx + b, cy + b - tick);
                }
            }
        }
    }

    private static void paintDefenseAurasAndDamageWear(fgolGraphics g, int sx, int sy, int drawW, int drawH) {
        int ringRx = (drawW * 54) / 100;
        int ringRy = (drawH * 62) / 100;
        int padPx = worldMetersToScreenPx(26214);
        int hpPct = bossMaxHp > 0 ? (bossHp * 100) / bossMaxHp : 100;
        boolean glitching = (hpPct <= 30);

        if (defenseActive) {
            if (activeBossId == BOSS_VALKYRIE) {
                g.setColor(0xCCFF8833);
                drawEllipticalRingGlitch(g, sx, sy, ringRx, ringRy, fpAuraRot, 14, glitching);
            } else if (activeBossId == BOSS_ICARUS) {
                int livePods = countLiveOrbitSatellites();
                int colOuter = (livePods >= 2) ? 0xEE38E8FF : 0xAA44B8FF;
                g.setColor(colOuter);
                drawEllipticalRingGlitch(g, sx, sy, ringRx, ringRy, fpAuraRot, 16, glitching || livePods == 1);
                g.setColor(0x88B8F8FF);
                drawEllipticalRingGlitch(g, sx, sy, ringRx - padPx, ringRy - padPx, (-fpAuraRot) & ANGLE_MASK, 10, glitching);
            } else if (activeBossId == BOSS_NIGHTSHADE) {
                g.setColor(0xBBBB44FF);
                drawEllipticalRingGlitch(g, sx, sy, ringRx, ringRy, fpAuraRot, 10, glitching);
            } else if (activeBossId == BOSS_ARCHON) {
                g.setColor(0xEEFFD25A);
                drawEllipticalRingGlitch(g, sx, sy, ringRx + padPx, ringRy + padPx, fpAuraRot, 16, glitching);
                g.setColor(0xCC32F5D0);
                drawEllipticalRingGlitch(g, sx, sy, ringRx - padPx, ringRy - padPx, (-fpAuraRot) & ANGLE_MASK, 12, glitching);
            }
        } else if (activeBossId == BOSS_ARCHON && bossPhase == 3) {
            int pulsePx = (FixedPoint.sinLut(fpHudPulsePhase) * padPx) >> 16;
            g.setColor(0xBBFFD25A);
            drawEllipticalRingGlitch(g, sx, sy, ringRx + pulsePx, ringRy + pulsePx, fpAuraRot, 14, true);
        }

        if (fpGravitySlowTimer > 0) {
            g.setColor(0xBBAA66FF);
            drawEllipticalRing(g, sx, sy, (drawW * 48) / 100, (drawH * 54) / 100, (-fpAuraRot) & ANGLE_MASK, 12);
        }

        // Critical <= 30% HP Overload Lightning Arcs leaping across boss hull!
        if (glitching) {
            int seed = (vfxClockMs / 55) ^ 1777;
            int ax = drawW / 3;
            int ay = drawH / 4;
            RebornUiPanel.drawPlasmaTether(g, sx - ax, sy - ay, sx + ax, sy + ay, seed, 0xEEFF3344, 0xEEFFFFFF, 5, 3);
        } else if (hpPct <= 65 && (vfxClockMs % 260) < 90) {
            int ax = drawW / 4;
            g.setColor(0xDDFFAA33);
            g.drawLine(sx - ax, sy - 3, sx - (ax >> 1), sy + 4);
            g.drawLine(sx - (ax >> 1), sy + 4, sx, sy - 2);
        }
    }

    private static void paintShockwaveRings(fgolGraphics g, int sx, int sy, int drawW, int drawH) {
        int progFP = FP_ONE - (int) ((((long) fpShockwaveTimer) << 16) / 29491L);
        if (progFP < 0) {
            progFP = 0;
        } else if (progFP > FP_ONE) {
            progFP = FP_ONE;
        }
        int alpha = ((FP_ONE - progFP) * 235) >> 16;
        if (alpha <= 8) {
            return;
        }
        // Expand 0.45x -> 2.05x boss hull width
        int multFP = 29491 + ((progFP * 104858) >> 16);
        int rx1 = (int) (((long) (drawW >> 1) * (long) multFP) >> 16);
        int ry1 = (int) (((long) (drawH >> 1) * (long) multFP) >> 16);
        int rx2 = (rx1 * 76) / 100;
        int ry2 = (ry1 * 76) / 100;

        int leadCol = (alpha << 24) | 0x00FFF4D0;
        int trailCol = (((alpha * 3) >> 2) << 24) | (shockwaveColor & 0x00FFFFFF);
        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
        g.setColor(leadCol);
        drawEllipticalRing(g, sx, sy, rx1, ry1, fpAuraRot, 16);
        g.setColor(trailCol);
        drawEllipticalRing(g, sx, sy, rx2, ry2, (-fpAuraRot) & ANGLE_MASK, 12);
        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
    }

    private static void paintTelegraphVisuals(fgolGraphics g, int drawW) {
        int denom = fpTelegraphMax > 0 ? fpTelegraphMax : 49152;
        int progFP = FP_ONE - (int) ((((long) fpTelegraphTimer) << 16) / (long) denom);
        if (progFP < 0) {
            progFP = 0;
        } else if (progFP > FP_ONE) {
            progFP = FP_ONE;
        }

        getBossMuzzleWorldPos(muzzlePos);
        if (!safeWorldToScreenPos(tempScreen2, muzzlePos)) {
            return;
        }
        int fx = tempScreen2[0];
        int fy = tempScreen2[1];

        // 3-Layer Directional Danger Laser for Archon Solar Beam or Nightshade Rail-Lance
        if ((activeBossId == BOSS_ARCHON && nextAttackKind == 2)
                || (activeBossId == BOSS_NIGHTSHADE && nextAttackKind == 1)) {
            if (safeWorldToScreenPos(tempScreen2, telegraphAimEnd)) {
                int tx = tempScreen2[0];
                int ty = tempScreen2[1];
                int railCol = (activeBossId == BOSS_ARCHON) ? 0x77FF3344 : 0x77DD44FF;
                boolean urgentStrobe = fpTelegraphTimer < 16384 && ((vfxClockMs / 40) & 1) == 0;
                g.setColor(railCol);
                g.drawLine(fx - 1, fy - 1, tx - 1, ty - 1);
                g.drawLine(fx + 1, fy + 1, tx + 1, ty + 1);
                g.setColor(urgentStrobe ? 0xFFFFFFFF : 0xEEFF4455);
                g.drawLine(fx, fy, tx, ty);
                // Rotated diamond lock reticle at beam endpoint
                g.setColor(0xEEFF4444);
                g.drawLine(tx, ty - 5, tx + 5, ty);
                g.drawLine(tx + 5, ty, tx, ty + 5);
                g.drawLine(tx, ty + 5, tx - 5, ty);
                g.drawLine(tx - 5, ty, tx, ty - 5);
            }
        }

        // 2 Counter-Rotating Concentric Contracting Rings + Nested Diamond Charge Core
        int maxR = (drawW >> 2) + worldMetersToScreenPx(81920);
        int minR = worldMetersToScreenPx(32768);
        if (minR < 3) {
            minR = 3;
        }
        int curR = maxR - (int) (((long) (maxR - minR) * (long) progFP) >> 16);
        int innerR = (curR * 62) / 100;
        int flareCol = (activeBossId == BOSS_ARCHON && nextAttackKind == 2) ? 0xEEFF4433 : BOSS_BORDER_COLORS[activeBossId];

        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
        g.setColor(flareCol);
        drawEllipticalRing(g, fx, fy, curR, curR, fpAuraRot, 12);
        g.setColor(0xCCFFF4CC);
        drawEllipticalRing(g, fx, fy, innerR, innerR, (-fpAuraRot) & ANGLE_MASK, 8);

        int coreR = minR + ((progFP * worldMetersToScreenPx(49152)) >> 16);
        RebornUiPanel.drawDiamond(g, fx, fy, coreR, coreR, (0x88 << 24) | (flareCol & 0x00FFFFFF));
        RebornUiPanel.drawDiamond(g, fx, fy, (coreR >> 1) + 1, (coreR >> 1) + 1, 0xFFFFFFFF);
        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
    }

    private static void paintArchonBeams(fgolGraphics g) {
        getBossMuzzleWorldPos(muzzlePos);
        if (!safeWorldToScreenPos(tempScreen2, muzzlePos)) {
            return;
        }
        int sx = tempScreen2[0];
        int sy = tempScreen2[1];
        paintSingleSolidSolarBeam(g, sx, sy, beamEndPos);
        if (beamDualMode) {
            paintSingleSolidSolarBeam(g, sx, sy, beamEndPos2);
        }
    }

    private static void paintSingleSolidSolarBeam(fgolGraphics g, int sx, int sy, int[] endWorld) {
        if (!safeWorldToScreenPos(tempScreen2, endWorld)) {
            return;
        }
        int ex = tempScreen2[0];
        int ey = tempScreen2[1];

        int halfPx = worldMetersToScreenPx(ARCHON_BEAM_VIS_HALF_M_FP); // 0.80m half-width = 1.6m solid beam
        if (halfPx < 4) {
            halfPx = 4;
        } else if (halfPx > 9) {
            halfPx = 9;
        }
        int sheathW = (halfPx * 115) / 100;
        int mantleW = (halfPx * 62) / 100;
        int coreW = (halfPx * 28) / 100;
        if (coreW < 2) {
            coreW = 2;
        }

        // Gap-Free 3-Layer Solid Ribbon Quads (ZERO railroad tracks!)
        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
        RebornUiPanel.drawRibbonQuad(g, sx, sy, ex, ey, sheathW, 0x66FFD25A);
        RebornUiPanel.drawRibbonQuad(g, sx, sy, ex, ey, mantleW, 0xCC32F5D0);
        RebornUiPanel.drawRibbonQuad(g, sx, sy, ex, ey, coreW, 0xFFFFFFFF);

        // Emitter & Impact Diamond Star-Flares
        int capR = worldMetersToScreenPx(58982);
        if (capR < 5) {
            capR = 5;
        }
        RebornUiPanel.drawDiamond(g, sx, sy, capR, capR, 0xCC32F5D0);
        RebornUiPanel.drawDiamond(g, sx, sy, capR >> 1, capR >> 1, 0xFFFFFFFF);
        RebornUiPanel.drawDiamond(g, ex, ey, capR + 2, capR + 2, 0xEEFFD25A);
        RebornUiPanel.drawDiamond(g, ex, ey, capR >> 1, capR >> 1, 0xFFFFFFFF);
        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);

        // Crackling golden edge plasma arc along beam
        RebornUiPanel.drawPlasmaTether(g, sx, sy, ex, ey, (vfxClockMs / 40) ^ 991, 0x99FFF2AA, 0xCCFFFFFF, halfPx, 5);
    }

    private static void drawEllipticalRing(
            fgolGraphics g, int cx, int cy, int rx, int ry, int startAngle, int segments) {
        drawEllipticalRingGlitch(g, cx, cy, rx, ry, startAngle, segments, false);
    }

    private static void drawEllipticalRingGlitch(
            fgolGraphics g, int cx, int cy, int rx, int ry, int startAngle, int segments, boolean glitchGaps) {
        if (rx <= 1 || ry <= 1 || segments < 4) {
            return;
        }
        int step = ANGLE_FULL / segments;
        int glitchPhase = (vfxClockMs / 80);
        int prevX = 0;
        int prevY = 0;
        for (int i = 0; i <= segments; i++) {
            int ang = (startAngle + i * step) & ANGLE_MASK;
            int px = cx + ((FixedPoint.sinLut((ang + ANGLE_90) & ANGLE_MASK) * rx) >> 16);
            int py = cy + ((FixedPoint.sinLut(ang) * ry) >> 16);
            if (i > 0) {
                if (!glitchGaps || ((i + glitchPhase) % 5) != 0) {
                    g.drawLine(prevX, prevY, px, py);
                }
            }
            prevX = px;
            prevY = py;
        }
    }

    // =========================================================================
    // GLOSSY REBORNUIPANEL BOSS HUD + POISE STRIP + POPUPS (0PX OVERLAP!)
    // =========================================================================

    public static void paintHud(fgolGraphics g) {
        if (g == null || GameScreen.game == null || GameScreen.game.gameState != 2 || GameScreen.isPaused()) {
            return;
        }
        BitmapFont font = FrontEnd.fontSmall;
        if (font == null) {
            return;
        }

        int dispW = GameScreen.displayWidth;
        int dispH = GameScreen.displayHeight;
        hudClip.x0 = 0;
        hudClip.y0 = 0;
        hudClip.w = (short) dispW;
        hudClip.h = (short) dispH;

        RebornGfx.resetGraphicsState(g);

        // Always paint floating damage/event popups & Radio Dale HUD cleanly even when no boss is active!
        paintFloatingPopups(g, font, dispW, dispH);
        RebornNpcWorld.paintHudOverlay(g);

        if (activeBossId == BOSS_NONE) {
            RebornGfx.resetGraphicsState(g);
            return;
        }

        String title = getActiveHudTitle();
        int barCol = (fpHitFlash > 0) ? 0xFFFFFFFF : BOSS_BAR_COLORS[activeBossId];
        int borderCol = BOSS_BORDER_COLORS[activeBossId];
        int titleCol = BOSS_TITLE_COLORS[activeBossId];
        if (defenseActive && !bossDying && activeBossId == BOSS_ICARUS) {
            barCol = 0xFF38E8FF;
            borderCol = 0xEE38E8FF;
            titleCol = 0xFFB8F8FF;
        } else if (fpHyperArmorTimer > 0 && !bossDying) {
            borderCol = 0xEEFFF2AA;
        }

        int safeL = RebornDisplayAudio.getSafeLeft();
        int safeR = RebornDisplayAudio.getSafeRight();
        int safeT = RebornDisplayAudio.getSafeTop();
        int safeB = RebornDisplayAudio.getSafeBottom();
        int usableW = dispW - safeL - safeR;
        if (usableW < 120) {
            usableW = dispW;
        }

        // v9 [V-01]: +2px vertical breathing room so top text clears compact accent stripe & iOffsetTop=-1!
        int boxW = (usableW < 600) ? 156 : 196;
        int padX = 5;
        int barW = boxW - (padX << 1);
        int barH = 5;
        int poiseH = 2;
        int boxH = 26;
        int boxX = safeL + ((usableW - boxW) >> 1);
        int boxY = safeT + 36;

        int savedScale = font.fpScale;
        int baseScale = (usableW < 600) ? 45875 : 52429;
        int useScale = baseScale;
        font.fpScale = useScale;
        int textW = font.getTextWidth(title);
        if (textW > barW && textW > 0) {
            useScale = (int) (((long) useScale * (long) (barW - 2)) / (long) textW);
            if (useScale < 34000) {
                useScale = 34000;
            }
            font.fpScale = useScale;
            textW = font.getTextWidth(title);
        }
        font.fpScale = savedScale;

        // Glossy chamfered RebornUiPanel frame (pulses smoothly when boss < 30% HP)
        int hpPct = bossMaxHp > 0 ? (bossHp * 100) / bossMaxHp : 100;
        int panelAccent = borderCol;
        if (hpPct <= 30 && !bossDying) {
            int pulseA = (((FixedPoint.sinLut(fpHudPulsePhase) + FP_ONE) * 80) >> 17) + 170;
            panelAccent = (pulseA << 24) | (borderCol & 0x00FFFFFF);
        }
        RebornUiPanel.drawArcadePanel(g, boxX, boxY, boxW, boxH, 3, panelAccent, 240, false);

        int innerX = boxX + padX;
        int titleY = boxY + 4;
        int barY = boxY + boxH - 2 - poiseH - 1 - barH; // y + 16..21
        int poiseY = barY + barH + 1;                    // y + 22..24 (tucked inside 26px!)

        int fillPx = (int) (((long) getActiveBossHpRatioFP() * (long) barW) >> 16);
        int trailPx = (int) (((long) fpTrailRatio * (long) barW) >> 16);
        RebornUiPanel.drawGlossyBar(g, innerX, barY, barW, barH, fillPx, trailPx, barCol, 0xDDFFCC66, 255);

        // Diamond phase threshold pips on HP bar
        if (activeBossId == BOSS_ARCHON) {
            RebornUiPanel.drawDiamond(g, innerX + (barW * 65) / 100, barY + (barH >> 1), 2, 2, 0xFF0A0E18);
            RebornUiPanel.drawDiamond(g, innerX + (barW * 30) / 100, barY + (barH >> 1), 2, 2, 0xFF0A0E18);
        } else {
            RebornUiPanel.drawDiamond(g, innerX + (barW >> 1), barY + (barH >> 1), 2, 2, 0xFF0A0E18);
        }

        // Sleek 2px Boss Poise / Hyper-Armor strip tucked directly below HP bar
        g.setColor(0xAA101622);
        g.fillRect(innerX, poiseY, barW, poiseH);
        if (fpHyperArmorTimer > 0 && !bossDying) {
            int haW = (int) (((long) fpHyperArmorTimer * (long) barW) / (long) BOSS_HYPER_ARMOR_DUR);
            if (haW > barW) {
                haW = barW;
            }
            if (haW > 0) {
                g.setColor(0xEEFFF2AA); // bright gold-white Hyper-Armor countdown
                g.fillRect(innerX, poiseY, haW, poiseH);
            }
        } else if (bossPoise > 0 && bossPoiseMax > 0) {
            int pW = (bossPoise * barW) / bossPoiseMax;
            if (pW > barW) {
                pW = barW;
            }
            if (pW > 0) {
                g.setColor(0xEEFFCC44); // amber Poise break fill
                g.fillRect(innerX, poiseY, pW, poiseH);
            }
        }

        // Title text (v9 [V-01]: crisp high-contrast shadow + bright white/tinted header clear of accent stripe)
        int titleX = boxX + ((boxW - textW) >> 1);
        int titleRenderCol = (defenseActive && !bossDying && activeBossId == BOSS_ICARUS) ? titleCol : RebornUiPanel.HUD_TEXT_WHITE;
        RebornUiPanel.drawShadowedText(g, font, title, titleX, titleY, hudClip, useScale, titleRenderCol);

        // Offscreen Glossy RebornUiPanel Edge Badge with Pointing Arrow Chevron (0px overlap + 32-bit wrap guard!)
        if (!bossDying && bossHp > 0) {
            boolean showBadge = false;
            boolean isLeft = false;
            int bsy = dispH >> 1;
            if (safeWorldToScreenPos(tempScreen, bossPos)) {
                int bsx = tempScreen[0];
                bsy = tempScreen[1];
                if (bsx < 0 || bsx > dispW) {
                    showBadge = true;
                    isLeft = bsx < 0;
                }
            } else {
                // Boss is > 24 tiles away -> always show accurate directional edge badge without 32-bit wrap!
                showBadge = true;
                int refX = (GameLogic.player != null) ? GameLogic.player.fpPos[0] : TiledLevel.fpGameCameraX;
                isLeft = bossPos[0] < refX;
            }
            if (showBadge) {
                String edgeLabel = isLeft ? BOSS_EDGE_LEFT[activeBossId] : BOSS_EDGE_RIGHT[activeBossId];
                font.fpScale = baseScale;
                int ew = font.getTextWidth(edgeLabel);
                int edgeFontH = font.getFontHeight();
                font.fpScale = savedScale;

                int arrowSpace = 9;
                int pillW = ew + arrowSpace + 8;
                int pillH = edgeFontH + 6;
                int pillX = isLeft ? (safeL + 2) : (dispW - safeR - pillW - 2);
                int minEy = isLeft ? (safeT + 114) : (safeT + 136);
                int maxEy = isLeft ? (dispH - safeB - 82) : (dispH - safeB - 54);
                if (usableW < 600 && CommsDialogUI.isActive()) {
                    int commsTopCap = CommsDialogUI.getActiveBoxTopY() - 24;
                    if (commsTopCap < maxEy) {
                        maxEy = commsTopCap;
                    }
                }
                if (maxEy < minEy) {
                    maxEy = minEy;
                }
                int ey = bsy - (edgeFontH >> 1);
                if (ey < minEy) {
                    ey = minEy;
                } else if (ey > maxEy) {
                    ey = maxEy;
                }
                int pulseAlpha = (((FixedPoint.sinLut(fpHudPulsePhase) + FP_ONE) * 85) >> 17) + 170;
                int edgeCol = (pulseAlpha << 24) | 0x00F4F8FF;
                int panelTop = ey - 4;

                RebornUiPanel.drawArcadePanel(g, pillX, panelTop, pillW, pillH, 2, borderCol, 225, false);
                int arrowCx = isLeft ? (pillX + 6) : (pillX + pillW - 6);
                int arrowCy = panelTop + (pillH >> 1);
                RebornUiPanel.drawArrowTri(g, arrowCx, arrowCy, 3, isLeft ? 0 : 1, edgeCol);
                int tx = isLeft ? (pillX + arrowSpace + 3) : (pillX + 4);
                RebornUiPanel.drawShadowedText(g, font, edgeLabel, tx, ey, hudClip, baseScale, edgeCol);
            }
        }

        RebornGfx.resetGraphicsState(g);
    }

    public static String getActiveHudTitle() {
        int r = activeApexRank < 0 ? 0 : (activeApexRank > 5 ? 5 : activeApexRank);
        switch (activeBossId) {
            case BOSS_VALKYRIE:
                if (fpStaggerTimer > 0 && !bossDying) {
                    return STR_HUD_VALK_STAGGER;
                }
                if (bossPhase >= 2) {
                    return STR_HUD_VALK_P2;
                }
                if (r > 0) {
                    return APEX_BASE_TITLES[0][r];
                }
                return activeIsRematch ? REMATCH_BASE_TITLES[0] : BOSS_NAMES[0];
            case BOSS_ICARUS:
                if (fpStaggerTimer > 0 && !bossDying) {
                    return STR_HUD_ICARUS_BROKEN;
                }
                int pods = countLiveOrbitSatellites();
                if (pods >= 3) {
                    return STR_HUD_ICARUS_P2_3;
                }
                if (pods == 2) {
                    return STR_HUD_ICARUS_P1_2;
                }
                if (pods == 1) {
                    return STR_HUD_ICARUS_P1_1;
                }
                if (r > 0) {
                    return APEX_BASE_TITLES[1][r];
                }
                return activeIsRematch ? REMATCH_BASE_TITLES[1] : APEX_BASE_TITLES[1][0];
            case BOSS_NIGHTSHADE:
                if (fpStaggerTimer > 0 && !bossDying) {
                    return STR_HUD_NIGHT_EXPOSED;
                }
                if (hasAnyActiveMirage() && !bossDying) {
                    return STR_HUD_NIGHT_MIRAGE;
                }
                if (r > 0) {
                    return APEX_BASE_TITLES[2][r];
                }
                return activeIsRematch ? REMATCH_BASE_TITLES[2] : APEX_BASE_TITLES[2][0];
            case BOSS_ARCHON:
                if (bossPhase >= 3) {
                    return STR_HUD_ARCHON_P3;
                }
                if (bossPhase == 2) {
                    return STR_HUD_ARCHON_P2;
                }
                if (r > 0) {
                    return APEX_BASE_TITLES[3][r];
                }
                return activeIsRematch ? REMATCH_BASE_TITLES[3] : STR_HUD_ARCHON_P1;
            default:
                return "";
        }
    }

    // =========================================================================
    // 8-SLOT FLOATING DAMAGE & COUNTER POPUP POOL (ZERO ALLOCATIONS!)
    // =========================================================================

    private static void spawnDamagePopup(int wx, int wy, int dmg, int argbCol) {
        int clamped = dmg < 1 ? 1 : (dmg > 399 ? 399 : dmg);
        int jitterX = ((popCursor & 1) == 0 ? 49152 : -49152) + ((popCursor & 2) == 0 ? 16384 : -16384);
        spawnFloatingPopup(wx + jitterX, wy, DMG_POPUP_CACHE[clamped], argbCol);
    }

    private static void spawnFloatingPopup(int wx, int wy, String text, int argbCol) {
        if (text == null) {
            return;
        }
        int idx = popCursor;
        popCursor = (popCursor + 1) % MAX_POPUPS;
        popWorldX[idx] = wx;
        popWorldY[idx] = wy;
        popTimer[idx] = 52429; // 0.80s crisp rise & fade
        popColor[idx] = argbCol;
        popText[idx] = text;
    }

    private static void updateFloatingPopups(int dt) {
        for (int i = 0; i < MAX_POPUPS; i++) {
            if (popTimer[i] > 0) {
                popTimer[i] -= dt;
                popWorldY[i] -= (int) ((262144L * (long) dt) >> 16); // drift upward 4.0 m/s
                if (popTimer[i] <= 0) {
                    popTimer[i] = 0;
                    popText[i] = null;
                }
            }
        }
    }

    private static void paintFloatingPopups(fgolGraphics g, BitmapFont font, int dispW, int dispH) {
        int savedScale = font.fpScale;
        int popScale = 49152; // 0.75x crisp punchy arcade popup
        for (int i = 0; i < MAX_POPUPS; i++) {
            if (popTimer[i] <= 0 || popText[i] == null) {
                continue;
            }
            tempPos2[0] = popWorldX[i];
            tempPos2[1] = popWorldY[i];
            if (!safeWorldToScreenPos(tempScreen2, tempPos2)) {
                continue;
            }
            int px = tempScreen2[0];
            int py = tempScreen2[1];
            if (px < -40 || px > dispW + 40 || py < 30 || py > dispH - 20) {
                continue;
            }
            int alpha = (popTimer[i] >= 16384) ? 255 : ((popTimer[i] * 255) >> 14);
            if (alpha < 16) {
                continue;
            }
            font.fpScale = popScale;
            int w = font.getTextWidth(popText[i]);
            font.fpScale = savedScale;
            int drawX = px - (w >> 1);
            // Dark 1px shadow for bright Nevada sky contrast
            g.setBlendColor((alpha << 24) | 0x00080C14);
            font.drawTextWithScale(g, popText[i], drawX + 1, py + 1, hudClip, popScale);
            g.setBlendColor((alpha << 24) | (popColor[i] & 0x00FFFFFF));
            font.drawTextWithScale(g, popText[i], drawX, py, hudClip, popScale);
        }
    }

    // =========================================================================
    // INTERNAL HELPERS (ZERO PER-FRAME HEAP ALLOCATIONS)
    // =========================================================================

    private static int normalizeBossDamageForPlayer(int targetHpFP) {
        int mult = FP_ONE;
        if (GameScreen.game != null && GameScreen.game.fpDamageMultiplier > FP_ONE) {
            mult = GameScreen.game.fpDamageMultiplier;
        }
        int effectiveMult = mult > PROGRESS_DMG_MULT_CAP ? PROGRESS_DMG_MULT_CAP : mult;
        return (int) ((((long) targetHpFP) * ((long) effectiveMult)) / (long) mult);
    }

    private static int encodeBossUid(int bossId) {
        return BOSS_UID_BASE + bossId;
    }

    private static int decodeBossFromUid(int uid) {
        if (uid >= BOSS_UID_BASE && uid < BOSS_UID_BASE + BOSS_COUNT) {
            return uid - BOSS_UID_BASE;
        }
        return BOSS_NONE;
    }

    private static void registerBossBullet(int uid, int bossId, int customDmgHp) {
        bossBulletUids[bossBulletCursor] = uid;
        bossBulletOwner[bossBulletCursor] = bossId;
        bossBulletCustomDmg[bossBulletCursor] = customDmgHp;
        bossBulletCursor = (bossBulletCursor + 1) % MAX_BOSS_BULLETS;
    }

    private static int findBossBulletSlot(int uid) {
        if (uid < 0) {
            return -1;
        }
        for (int i = 0; i < MAX_BOSS_BULLETS; i++) {
            if (bossBulletUids[i] == uid) {
                return i;
            }
        }
        return -1;
    }

    private static int getSafeClawMultFP() {
        int m = RebornShipSystems.getBossClawDamageMultiplierFP();
        if (m < FP_ONE) {
            return FP_ONE;
        }
        if (m > 262144) { // v5: allow Magnet (+48%) + Fleet Mastery (+80%) + Crater Slam (+35%) up to 4.0x!
            return 262144;
        }
        return m;
    }

    private static int scaleByFP(int value, int multFP) {
        return (int) ((((long) value) * ((long) multFP) + 32768L) >> 16);
    }

    private static void rotateDir2D(int[] dir, int angleOffset, int[] outDir) {
        int a = angleOffset & ANGLE_MASK;
        long s = FixedPoint.sinLut(a);
        long c = FixedPoint.sinLut((a + ANGLE_90) & ANGLE_MASK);
        outDir[0] = (int) ((((long) dir[0] * c) >> 16) - (((long) dir[1] * s) >> 16));
        outDir[1] = (int) ((((long) dir[0] * s) >> 16) + (((long) dir[1] * c) >> 16));
    }

    private static void steerRocketTowardBoss(ObjRocket rocket) {
        tempDir[0] = bossPos[0] - rocket.fpPos[0];
        tempDir[1] = bossPos[1] - rocket.fpPos[1];
        VecMath.norm2d(tempDir, tempDir);
        int spd = VecMath.len2d(rocket.fpVel);
        if (spd < 1966080) {
            spd = 2621440;
        }
        int desX = (int) (((long) tempDir[0] * (long) spd) >> 16);
        int desY = (int) (((long) tempDir[1] * (long) spd) >> 16);
        rocket.fpVel[0] = ((rocket.fpVel[0] * 3) + desX) >> 2;
        rocket.fpVel[1] = ((rocket.fpVel[1] * 3) + desY) >> 2;
        rocket.setRotToPointInVelDirection();
    }

    private static void pushBossAwayFrom(int[] origin, int fpImpulse) {
        tempPos2[0] = bossPos[0] - origin[0];
        tempPos2[1] = bossPos[1] - origin[1];
        VecMath.norm2d(tempPos2, tempPos2);
        bossVel[0] += (int) (((long) tempPos2[0] * (long) fpImpulse) >> 16);
        bossVel[1] += (int) (((long) tempPos2[1] * (long) fpImpulse) >> 16);
    }

    private static void showWorldCallout(String text, int argbCol, int[] worldPos) {
        if (GameApp.gameScreen != null && text != null && worldPos != null) {
            GameApp.gameScreen.addWorldTextMessageAtWorldPos(text, argbCol, worldPos);
        }
    }

    // =========================================================================
    // 8-SLOT ZERO-ALLOCATION SHATTER DEBRIS SHARD POOL (AEGIS / MIRAGE / HIVE)
    // =========================================================================

    private static void clearDebrisShards() {
        for (int i = 0; i < MAX_DEBRIS; i++) {
            debrisTimer[i] = 0;
            debrisMaxTimer[i] = 0;
        }
        debrisCursor = 0;
    }

    private static boolean hasActiveDebris() {
        for (int i = 0; i < MAX_DEBRIS; i++) {
            if (debrisTimer[i] > 0) {
                return true;
            }
        }
        return false;
    }

    private static void spawnDebrisBurst(int wx, int wy, int argbCol, int count) {
        if (count <= 0) {
            return;
        }
        if (count > MAX_DEBRIS) {
            count = MAX_DEBRIS;
        }
        int step = ANGLE_FULL / count;
        int baseAng = ((vfxClockMs * 13107) ^ (debrisCursor * 2097152)) & ANGLE_MASK;
        for (int k = 0; k < count; k++) {
            int idx = debrisCursor;
            debrisCursor = (debrisCursor + 1) % MAX_DEBRIS;
            int ang = (baseAng + k * step) & ANGLE_MASK;
            int cosA = FixedPoint.sinLut((ang + ANGLE_90) & ANGLE_MASK);
            int sinA = FixedPoint.sinLut(ang);
            int spd = 851968 + ((k & 3) * 262144); // 13..25 m/s radial burst
            debrisX[idx] = wx + (cosA >> 2);
            debrisY[idx] = wy + (sinA >> 2);
            debrisVx[idx] = (int) (((long) cosA * (long) spd) >> 16);
            debrisVy[idx] = (int) (((long) sinA * (long) spd) >> 16) - 196608; // slight upward pop
            debrisRot[idx] = ang;
            int life = 42598 + ((k & 3) * 4096); // 0.65s .. 0.84s
            debrisTimer[idx] = life;
            debrisMaxTimer[idx] = life;
            debrisColor[idx] = argbCol;
        }
    }

    private static void updateDebrisShards(int dt) {
        long ldt = dt;
        for (int i = 0; i < MAX_DEBRIS; i++) {
            if (debrisTimer[i] <= 0) {
                continue;
            }
            debrisTimer[i] -= dt;
            if (debrisTimer[i] <= 0) {
                debrisTimer[i] = 0;
                continue;
            }
            debrisVy[i] += (int) ((1966080L * ldt) >> 16); // arcade gravity arc
            debrisX[i] = clampWorldX(debrisX[i] + (int) (((long) debrisVx[i] * ldt) >> 16));
            debrisY[i] += (int) (((long) debrisVy[i] * ldt) >> 16);
            debrisRot[i] = (debrisRot[i] + (int) ((18874368L * ldt) >> 16)) & ANGLE_MASK;
        }
    }

    private static void paintDebrisShards(fgolGraphics g) {
        boolean started = false;
        for (int i = 0; i < MAX_DEBRIS; i++) {
            int rem = debrisTimer[i];
            if (rem <= 0) {
                continue;
            }
            tempPos2[0] = debrisX[i];
            tempPos2[1] = debrisY[i];
            if (!safeWorldToScreenPos(tempScreen2, tempPos2)) {
                continue;
            }
            int maxT = debrisMaxTimer[i] > 0 ? debrisMaxTimer[i] : 42598;
            int alpha = (int) (((long) rem * 235L) / (long) maxT);
            if (alpha < 16) {
                continue;
            }
            if (!started) {
                GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
                started = true;
            }
            int sx = tempScreen2[0];
            int sy = tempScreen2[1];
            int sz = 2 + ((rem * 3) / maxT);
            int col = (alpha << 24) | (debrisColor[i] & 0x00FFFFFF);
            RebornUiPanel.drawDiamond(g, sx, sy, sz, sz, col);
            int cosA = FixedPoint.sinLut((debrisRot[i] + ANGLE_90) & ANGLE_MASK);
            int sinA = FixedPoint.sinLut(debrisRot[i]);
            int gx = (cosA * (sz + 2)) >> 16;
            int gy = (sinA * (sz + 2)) >> 16;
            g.setColor((alpha << 24) | 0x00FFFFFF);
            g.drawLine(sx - gx, sy - gy, sx + gx, sy + gy);
        }
        if (started) {
            GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
        }
    }

    // =========================================================================
    // 32-BIT WORLD-TO-SCREEN OVERFLOW GUARD & INTERNAL HELPERS
    // =========================================================================

    private static boolean isWorldPointSafeForScreen(int worldX, int worldY) {
        int camTileX = TiledLevel.fpGameCameraX >> 20;
        int dxTiles = (worldX >> 20) - camTileX;
        if (dxTiles < 0) {
            dxTiles = -dxTiles;
        }
        if (dxTiles > MAX_SAFE_SCREEN_TILE_DIST) {
            return false;
        }
        int camTileY = TiledLevel.fpGameCameraY >> 20;
        int dyTiles = (worldY >> 20) - camTileY;
        if (dyTiles < 0) {
            dyTiles = -dyTiles;
        }
        return dyTiles <= MAX_SAFE_SCREEN_TILE_DIST;
    }

    private static boolean safeWorldToScreenPos(int[] outScreen, int[] worldPos) {
        if (outScreen == null || worldPos == null || !isWorldPointSafeForScreen(worldPos[0], worldPos[1])) {
            return false;
        }
        TiledLevel.worldToScreenPos(outScreen, worldPos);
        return true;
    }

    private static boolean isWorldPosOnScreen(int[] pos, int marginPx) {
        if (pos == null || GameScreen.displayWidth <= 0 || GameScreen.displayHeight <= 0) {
            return false;
        }
        if (!safeWorldToScreenPos(tempScreen, pos)) {
            return false;
        }
        int sx = tempScreen[0];
        int sy = tempScreen[1];
        return sx >= -marginPx && sx <= GameScreen.displayWidth + marginPx
                && sy >= -marginPx && sy <= GameScreen.displayHeight + marginPx;
    }

    private static void getBossMuzzleWorldPos(int[] out) {
        if (activeBossId == BOSS_VALKYRIE) {
            int chinDx = (int) (((long) BOSS_WORLD_W[BOSS_VALKYRIE] * (long) (VALK_CHIN_MUZZLE_X_PM - 500)) / 1000L);
            int chinDy = (int) (((long) BOSS_WORLD_H[BOSS_VALKYRIE] * (long) (VALK_CHIN_MUZZLE_Y_PM - 500)) / 1000L);
            int mx = bossPos[0] + (bossFacingRight ? chinDx : -chinDx);
            int my = bossPos[1] + chinDy;
            if (!BossBridge.isPointInSolidTerrain(mx, my)) {
                out[0] = mx;
                out[1] = my;
                return;
            }
        } else if (activeBossId >= 0 && activeBossId < BOSS_COUNT && BOSS_IS_DIRECTIONAL[activeBossId]) {
            int noseDx = (int) (((long) BOSS_WORLD_W[activeBossId] * 34L) / 100L);
            int mx = bossPos[0] + (bossFacingRight ? noseDx : -noseDx);
            int my = bossPos[1] + (BOSS_WORLD_H[activeBossId] >> 3);
            if (!BossBridge.isPointInSolidTerrain(mx, my)) {
                out[0] = mx;
                out[1] = my;
                return;
            }
        }
        out[0] = bossPos[0];
        out[1] = bossPos[1];
    }

    private static boolean isCircleIntersectingBossEllipse(int[] pos, int extraRadius) {
        if (pos == null || activeBossId < 0 || activeBossId >= BOSS_COUNT) {
            return false;
        }
        int safeExtra = extraRadius > 0 ? extraRadius : 0;
        long rx = (long) BOSS_HIT_HALF_W[activeBossId] + (long) safeExtra;
        long ry = (long) BOSS_HIT_HALF_H[activeBossId] + (long) safeExtra;
        if (rx <= 0L || ry <= 0L) {
            return false;
        }
        long dx = (long) pos[0] - (long) bossPos[0];
        if (dx < 0L) {
            dx = -dx;
        }
        if (dx > rx) {
            return false;
        }
        long dy = (long) pos[1] - (long) bossPos[1];
        if (dy < 0L) {
            dy = -dy;
        }
        if (dy > ry) {
            return false;
        }
        long nx = (dx << 16) / rx;
        long ny = (dy << 16) / ry;
        return (nx * nx + ny * ny) <= 4294967296L;
    }

    private static int worldMetersToScreenPx(int fpMeters) {
        int scale = TiledLevel.fpGameCameraScaleX;
        if (scale <= 0) {
            scale = 524288;
        }
        int px = (int) ((((long) fpMeters) * ((long) scale)) >> 32);
        return px < 1 ? 1 : px;
    }

    private static boolean isBossVisibleOnScreen() {
        int marginPx = worldMetersToScreenPx(147456);
        if (marginPx < 12) {
            marginPx = 12;
        }
        return activeBossId != BOSS_NONE
                && !bossDying
                && bossHp > 0
                && isWorldPosOnScreen(bossPos, marginPx);
    }

    private static int getNeighborhoodSurfaceY(int fpX, int span) {
        int y0 = BossBridge.getOpenSkySurfaceY(fpX);
        int y1 = BossBridge.getOpenSkySurfaceY(fpX - span);
        int y2 = BossBridge.getOpenSkySurfaceY(fpX + span);
        int best = y0 < y1 ? y0 : y1;
        return y2 < best ? y2 : best;
    }

    private static int getWideSurfaceY(int fpX) {
        int y0 = BossBridge.getOpenSkySurfaceY(fpX);
        int y1 = BossBridge.getOpenSkySurfaceY(fpX - 262144);
        int y2 = BossBridge.getOpenSkySurfaceY(fpX + 262144);
        int y3 = BossBridge.getOpenSkySurfaceY(fpX - 524288);
        int y4 = BossBridge.getOpenSkySurfaceY(fpX + 524288);
        int best = y0 < y1 ? y0 : y1;
        if (y2 < best) {
            best = y2;
        }
        if (y3 < best) {
            best = y3;
        }
        if (y4 < best) {
            best = y4;
        }
        return best;
    }

    private static int clampWorldX(int fpX) {
        int minX = 4587520;
        int maxX = TiledLevel.fpWorldMaxX - 4587520;
        if (maxX <= minX) {
            return fpX;
        }
        if (fpX < minX) {
            return minX;
        }
        if (fpX > maxX) {
            return maxX;
        }
        return fpX;
    }

    private static int getApproxObjRadius(GameObj obj) {
        if (obj.collBody != null && obj.collBody.primRough != null) {
            int r0 = obj.collBody.primRough.r0;
            int r1 = obj.collBody.primRough.r1;
            int maxR = r0 > r1 ? r0 : r1;
            return maxR > 65536 ? maxR : 196608;
        }
        return 196608;
    }

    /**
     * Locked v9 API (#323 A2): Registers any player-thrown or module-flung object (e.g.,
     * Talonator Gravity Well orbital flak or Magnetic throws) so it collides with active
     * bosses, satellites, and mirages while honoring per-cast module damage caps.
     */
    public static void registerPlayerThrownObj(GameObj obj, boolean fromModule) {
        registerPlayerThrownObj(obj, fromModule, -1);
    }

    public static void registerPlayerThrownObj(GameObj obj, boolean fromModule, int castId) {
        if (obj == null || obj.deleted || BossBridge.isBossProxyObj(obj)) {
            return;
        }
        int existing = findThrownObjSlot(obj);
        int slot;
        if (existing >= 0) {
            slot = existing;
        } else {
            slot = thrownCursor;
            for (int i = 0; i < MAX_THROWN_TRACK; i++) {
                if (thrownObjs[i] == null || thrownObjs[i].deleted) {
                    slot = i;
                    break;
                }
            }
            thrownCursor = (slot + 1) % MAX_THROWN_TRACK;
        }
        thrownObjs[slot] = obj;
        thrownTimers[slot] = 262144; // 4.0s attribution window
        thrownFromModule[slot] = fromModule;
        if (!fromModule) {
            thrownModuleCastId[slot] = -1;
        } else if (castId >= 0) {
            thrownModuleCastId[slot] = castId;
        } else if (lastModuleCastId >= 0 && fpLastModuleCastAge <= 393216) {
            // Within 6.0s of active/recent direct module hit on boss -> share that exact cast's cap!
            thrownModuleCastId[slot] = lastModuleCastId;
        } else {
            // Standalone flak cast whose direct AoE missed boss -> group all flak cars under 1 synthetic cap!
            if (fpLastFlakRegAge > 327680) {
                syntheticFlakCastSeq++;
            }
            fpLastFlakRegAge = 0;
            thrownModuleCastId[slot] = syntheticFlakCastSeq;
        }
    }

    private static void updateThrownObjectTracker(ObjPlayer player, int dt) {
        GameObj currentGrab = (player != null) ? player.grabbedObj : null;
        if (lastPlayerGrabbedObj != null && currentGrab != lastPlayerGrabbedObj
                && !lastPlayerGrabbedObj.deleted && !BossBridge.isBossProxyObj(lastPlayerGrabbedObj)) {
            registerPlayerThrownObj(lastPlayerGrabbedObj, false, -1);
        }
        lastPlayerGrabbedObj = currentGrab;

        for (int i = 0; i < MAX_THROWN_TRACK; i++) {
            GameObj o = thrownObjs[i];
            if (o != null) {
                if (o.deleted || o.atRest || o.grabbed) {
                    thrownObjs[i] = null;
                    thrownTimers[i] = 0;
                    thrownFromModule[i] = false;
                    thrownModuleCastId[i] = -1;
                } else {
                    thrownTimers[i] -= dt;
                    if (thrownTimers[i] <= 0) {
                        thrownObjs[i] = null;
                        thrownTimers[i] = 0;
                        thrownFromModule[i] = false;
                        thrownModuleCastId[i] = -1;
                    }
                }
            }
        }
    }

    private static int findThrownObjSlot(GameObj obj) {
        if (obj == null) {
            return -1;
        }
        for (int i = 0; i < MAX_THROWN_TRACK; i++) {
            if (thrownObjs[i] == obj) {
                return i;
            }
        }
        return -1;
    }

    private static void consumeThrownObjSlot(int slot) {
        if (slot >= 0 && slot < MAX_THROWN_TRACK) {
            thrownObjs[slot] = null;
            thrownTimers[slot] = 0;
            thrownFromModule[slot] = false;
            thrownModuleCastId[slot] = -1;
        }
    }

    private static void startExplosionChain(int[] pos, int count) {
        chainBurstPos[0] = pos[0];
        chainBurstPos[1] = pos[1];
        chainBurstCount = count;
        fpChainBurstTimer = 13107;
    }

    private static void updateExplosionChain(int dt) {
        if (chainBurstCount <= 0) {
            return;
        }
        fpChainBurstTimer -= dt;
        if (fpChainBurstTimer <= 0) {
            fpChainBurstTimer = 13107;
            chainBurstCount--;
            tempPos[0] = chainBurstPos[0] + GameLogic.randRange(-327680, 327680);
            tempPos[1] = chainBurstPos[1] + GameLogic.randRange(-262144, 262144);
            BossBridge.spawnEffect(2, 1, tempPos, GameLogic.randRange(78643, 131072));
            BossBridge.spawnEffect(3, 2, tempPos, 131072);
            if (pendingDefeatScoreSfx && chainBurstCount <= 2) {
                pendingDefeatScoreSfx = false;
                SoundBank.sfxPlay(176, false, 95, 0);
            } else {
                SoundBank.sfxPlay(GameLogic.randRange(2, 3), false, 88, 0);
            }
        }
    }
}
