package com.fgol.reborn;

import com.fgol.game.CampaignBridge;
import com.fgol.game.FrontEnd;
import com.fgol.game.GameApp;
import com.fgol.game.GameLogic;
import com.fgol.game.GameObj;
import com.fgol.game.ObjPlayer;
import com.fgol.game.GameScreen;
import com.fgol.game.PlatformBridge;
import com.fgol.game.ShipBridge;
import com.fgol.game.TiledLevel;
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

/**
 * Grabatron: REBORN v3 - Unified 6-Chapter / 22-Stage Story Campaign Engine ("Protocol Eclipse"),
 * Power-Gated Meridian Defense Barriers, Escalating Sector Threats, Economy Anti-Exploit Masks,
 * and Post-Campaign Sovereign Apex Threat Ranks (APEX-I .. APEX-V).
 *
 * Persists cross-run campaign progress atomically in reborn_campaign.bin (v3, reading v1/v2 cleanly)
 * + .bak without touching vanilla missions.bin or options.bin, and enforces P0-V2-01 consume-once
 * reborn_runstate.bin persistence across Continue Game.
 */
public final class CampaignManager {

    // Chapter progression indices (0..5 active chapters, 6 = Sovereign Mastery / Apex post-campaign)
    public static final int CH_1_BROKEN_SIGNAL = 0;
    public static final int CH_2_IRON_CANYON = 1;
    public static final int CH_3_BLIND_SKY = 2;
    public static final int CH_4_PROTOCOL_ECLIPSE = 3;
    public static final int CH_5_THE_DEEP_VAULT = 4;
    public static final int CH_6_ECLIPSE_REBORN = 5;
    public static final int CH_COMPLETE_MASTERY = 6;

    // 22 persistent tactical operation stages (0..21 active, 22 = Sovereign Mastery / Apex)
    public static final int STAGE_1A = 0;
    public static final int STAGE_1B = 1;
    public static final int STAGE_1C = 2;
    public static final int STAGE_2A = 3;
    public static final int STAGE_2B = 4;
    public static final int STAGE_2C = 5;
    public static final int STAGE_2D = 6;
    public static final int STAGE_3A = 7;
    public static final int STAGE_3B = 8;
    public static final int STAGE_3C = 9;
    public static final int STAGE_3D = 10;
    public static final int STAGE_4A = 11;
    public static final int STAGE_4B = 12;
    public static final int STAGE_4C = 13;
    public static final int STAGE_4D = 14;
    public static final int STAGE_5A = 15;
    public static final int STAGE_5B = 16;
    public static final int STAGE_5C = 17;
    public static final int STAGE_5D = 18;
    public static final int STAGE_6A = 19;
    public static final int STAGE_6B = 20;
    public static final int STAGE_6C = 21;
    public static final int STAGE_MASTERY = 22;

    // Boss IDs synced with RebornBosses
    public static final int BOSS_VALKYRIE = 0;
    public static final int BOSS_ICARUS = 1;
    public static final int BOSS_NIGHTSHADE = 2;
    public static final int BOSS_ARCHON = 3;

    // 5 Physical Meridian World Barriers (exact level1.bin coordinates)
    public static final int BARRIER_B1_WEST_HV = 0;      // tileX = 112 (blocks West)
    public static final int BARRIER_B2_SAM_WALL = 1;     // tileX = 430 (blocks East)
    public static final int BARRIER_B3_PHASE_LOCK = 2;   // tileX = 716 (blocks East)
    public static final int BARRIER_B4_A51_QUAR = 3;     // tileX = 896 (blocks East)
    public static final int BARRIER_B5_DEEP_VAULT = 4;   // tileY = 16, tileX >= 992 (blocks Down)
    public static final int NUM_BARRIERS = 5;

    public static final int[] BARRIER_TILE_X = { 112, 430, 716, 896, 1000 };
    public static final int BARRIER_VAULT_TILE_Y = 16;
    public static final int BARRIER_VAULT_MIN_X = 992;

    public static final int[] BARRIER_REQ_TIER = { 1, 2, 3, 4, 5 };
    public static final int[] BARRIER_REQ_PWR = { 20, 42, 75, 115, 160 };
    public static final int[] BARRIER_REQ_CHAPTER = { 0, 1, 2, 3, 4 };
    public static final int[] BARRIER_ACCENT_COLORS = {
        0xFFFFAA33, // B1 West HV amber
        0xFFFF3344, // B2 SAM Wall crimson
        0xFFBB55FF, // B3 Phase-Lock violet
        0xFFFF4422, // B4 A51 Quarantine orange-red
        0xFFFF2244  // B5 Deep Vault bulkhead red
    };
    public static final String[] BARRIER_SHORT_TAGS = {
        "PWR 20",
        "T2 PWR 42",
        "T3 PWR 75",
        "T4 PWR 115",
        "T5 PWR 160"
    };
    public static final String[] BARRIER_LOCK_ALERTS = {
        "LOCKED: PWR 20 - OR THROW/ULT 3X!",
        "LOCKED: PWR 42 - OR THROW/ULT 3X!",
        "LOCKED: PWR 75 - OR THROW/ULT 3X!",
        "LOCKED: PWR 115 - OR THROW/ULT 3X!",
        "LOCKED: PWR 160 - OR THROW/ULT 3X!"
    };
    private static final String[] BARRIER_CHAPTER_LOCK_ALERTS = {
        "LOCKED: CLEAR CH.1 OBJECTIVE FIRST!",
        "LOCKED: CLEAR CH.1 OBJECTIVE FIRST!",
        "LOCKED: CLEAR CH.2 OBJECTIVE FIRST!",
        "LOCKED: CLEAR CH.3 OBJECTIVE FIRST!",
        "LOCKED: CLEAR STAGE 5A OBJECTIVE FIRST!"
    };
    private static final String[] BARRIER_TIER_LOCK_ALERTS = {
        "LOCKED: WEST HV FENCE - NEED PWR 20",
        "LOCKED: CANYON GRID - NEED MUSTAX T2 (PWR 42)",
        "LOCKED: BOOM TOWN - NEED HORNET T3 (PWR 75)",
        "LOCKED: AREA 51 - NEED TALONATOR T4 (PWR 115)",
        "LOCKED: DEEP VAULT - NEED XENOCLAW T5 (PWR 160)"
    };
    public static final String[] BARRIER_BREACH_BANNERS = {
        "PERIMETER BREACHED: POWER PLANT OPEN!",
        "PERIMETER BREACHED: IRON CANYON OPEN!",
        "PERIMETER BREACHED: BOOM TOWN OPEN!",
        "PERIMETER BREACHED: AREA 51 OPEN!",
        "PERIMETER BREACHED: DEEP VAULT UNSEALED!"
    };

    // Locked v9 Zero-Inflation Stage Bounties across 22 stages (exact sum = 40,000 cr, V9_CONTENT_SPEC §8.4)
    public static final int[] STAGE_BOUNTIES = {
        350, 550, 900,             // Ch.1 (1A..1C = 1,800)
        650, 800, 950, 1800,       // Ch.2 (2A..2D = 4,200)
        900, 1100, 1300, 2500,     // Ch.3 (3A..3D = 5,800)
        1300, 1600, 1900, 3600,    // Ch.4 (4A..4D = 8,400)
        2000, 2200, 2500, 3300,    // Ch.5 (5A..5D = 10,000)
        2200, 2600, 5000           // Ch.6 (6A..6C = 9,800)
    };

    // Guaranteed Boss Rematch Bounties (NEVER pay 0 CR for any boss kill; +8%/Apex rank)
    public static final int[] REMATCH_BOUNTIES = {
        1500, 2200, 3200, 4800
    };

    // One-time Sovereign Apex Threat Trial clear bounties (Rank I..V = 31,300 cr total)
    public static final int[] APEX_TRIAL_BOUNTIES = {
        3000, 4200, 5800, 7800, 10500
    };

    // Locked v9 MapScreen Drop-Zone costs & PWR gates aligned 1:1 with BARRIER_REQ_PWR (§8.1)
    public static final int[] MAP_DROP_ZONE_COSTS = {
        0, 600, 0, 4500, 8500
    };
    public static final int[] MAP_DROP_ZONE_REQ_PWR = {
        0, 20, 42, 115, 160
    };

    // 4 Static Black Relic cache coordinates from level1.bin (1x 1,000 cr per save, Blue 250 cr repeat)
    private static final int[][] STATIC_BLACK_RELIC_TILES = {
        { 71, 6 },
        { 546, 32 },
        { 586, 37 },
        { 1000, 35 }
    };

    // 22 Stage Codes & Goals (strict universal BitmapFont ASCII)
    public static final String[] STAGE_CODES = {
        "1A", "1B", "1C",
        "2A", "2B", "2C", "2D",
        "3A", "3B", "3C", "3D",
        "4A", "4B", "4C", "4D",
        "5A", "5B", "5C", "5D",
        "6A", "6B", "6C",
        "APEX"
    };

    public static final int[] STAGE_CHAPTER = {
        0, 0, 0,
        1, 1, 1, 1,
        2, 2, 2, 2,
        3, 3, 3, 3,
        4, 4, 4, 4,
        5, 5, 5,
        6
    };

    public static final int[] STAGE_GOALS = {
        1, 1, 1, 1, 8, 1, 1, 6, 1, 1, 1, 1, 1, 2, 1, 1, 1, 5, 1, 1, 3, 1, 4
    };

    public static final int[] STAGE_TARGET_TILE_X = {
        260, 82, 25, 478, 535, 560, 560, 754, 795, 835, 835,
        935, 950, 980, 960, 1000, 1000, 1060, 1045, 1020, 940, 1020, -1
    };

    public static final String[] STAGE_NAMES = {
        "BEAM UP A SAMPLE", "HURL WEST PAST FENCE", "WRECK POWER PLANT",
        "GRAB CANYON CARGO", "TOW ONE LOAD", "THROW THE LURE", "HUNT VALKYRIE",
        "FLY LOW", "FLING UP OR HIT AIRCRAFT", "BREAK RADAR DISH", "FACE ICARUS",
        "LOWER EMPTY CLAW", "TAKE TANK OR SLAM DOWN", "DROP DECOYS SLOWLY", "FIND NIGHTSHADE",
        "DROP LOAD AT SHAFT", "DIVE BELOW SEAL", "BEAM UP SCOUTS", "BEAM UP HALE",
        "SURFACE AND LOWER CLAW", "LOWER EMPTY CLAW", "MEET ARCHON", "SOVEREIGN APEX"
    };

    private static final String[] FIELD_GUIDE = {
        "BEAM UP A LIVING SAMPLE IN THE PASTURES",
        "WEST OF THE FENCE, FLING CARGO LEFT",
        "BREAK THE PLANT TO CUT POWER TO THE WALL",
        "PICK UP A CAR OR PROP IN THE CANYON",
        "CARRY ONE LOAD 128M WITHOUT LETTING GO",
        "THROW FAST AT THE CANYON MARKER",
        "MEET VALKYRIE IN OPEN CANYON SKY",
        "SKIM 96M WITHIN 64M OF THE GROUND",
        "FLING CARGO UP OR DESTROY AN AIRCRAFT",
        "DESTROY THE RADAR DISH EAST OF TOWN",
        "MEET ICARUS ABOVE THE RADAR RIDGE",
        "LOWER AN EMPTY CLAW OVER THE AIRFIELD",
        "GRAB A TANK OR HURL A LOAD DOWN HARD",
        "TOW 32M. DROP A NEW LOAD SLOWLY AT EACH",
        "DRAW NIGHTSHADE INTO THE OPEN SKY",
        "DROP CARGO OVER EITHER SHAFT MOUTH",
        "DESCEND THE SHAFT PAST THE VAULT SEAL",
        "BEAM FIVE SCOUTS OUT OF THE DEEP VAULT",
        "FIND HALE AT THE REACTOR AND BEAM HIM UP",
        "SURFACE AND LOWER AN EMPTY CLAW",
        "HOLD EMPTY CLAW DOWN AT EACH BEACON",
        "MEET ARCHON IN THE OPEN SKY"
    };

    private static final String[] APEX_RANK_CODES = {
        "NONE",
        "APEX-I",
        "APEX-II",
        "APEX-III",
        "APEX-IV",
        "APEX-V"
    };

    // 3 Harmonic Sky Beacons for Stage 6B (tileX at open sky tileY <= 10)
    private static final int[] STAGE_6B_BEACON_TILES = { 940, 1020, 1085 };

    // Key map landmark tiles (verified against level1.bin / TiledLevel / MissionManager)
    public static final int TILE_POWER_PLANT = 25;
    public static final int TILE_RADIO_SHACK = 231;
    public static final int TILE_SAM_WALL = 430;
    public static final int TILE_CANYON_DUEL = 560;
    public static final int TILE_EASTERN_RADAR = 835;
    public static final int TILE_AREA51_SURFACE = 960;
    public static final int TILE_BUNKER_SHAFT = 1000;      // Real open West Vault shaft (tx=999..1001)
    public static final int TILE_BUNKER_SHAFT_EAST = 1135; // Real open East Vault shaft (tx=1134..1136)
    public static final int TILE_HALE_REACTOR = 1045;      // Pres. Hale underground reactor (1045, 33)
    public static final int WORLD_TILES_APPROX = 1149;

    // Dead Air: v9 saves retain their old perk. Bit 16 records the alternative live mast.
    public static final int SIDE_BIT_SHACK_WRECKED = RadioRelay.WRECKED;
    public static final int SIDE_BIT_DALE_ABDUCTED = RadioRelay.BOARDED;
    public static final int SIDE_BIT_QUEST_COMPLETE = RadioRelay.JAMMER;
    public static final int SIDE_BIT_DALE_DISCOVERED = RadioRelay.DISCOVERED;
    public static final int SIDE_BIT_DISH_RELAYED = RadioRelay.TUNED;

    // Chapter Titles (strict universal BitmapFont ASCII)
    public static final String[] CHAPTER_TITLES = {
        "CH.1/6: BROKEN SIGNAL",
        "CH.2/6: IRON CANYON",
        "CH.3/6: BLIND SKY",
        "CH.4/6: PROTOCOL ECLIPSE",
        "CH.5/6: THE DEEP VAULT",
        "CH.6/6: ECLIPSE REBORN",
        "SOVEREIGN MASTERY [6/6]"
    };

    // Primary speaker portrait associated with each chapter (for Pause Dossier)
    public static final int[] CHAPTER_DOSSIER_SPEAKERS = {
        CommsDialogUI.SPEAKER_VEX,
        CommsDialogUI.SPEAKER_KANE,
        CommsDialogUI.SPEAKER_VANCE,
        CommsDialogUI.SPEAKER_VEX,
        CommsDialogUI.SPEAKER_HALE,
        CommsDialogUI.SPEAKER_ARCHON,
        CommsDialogUI.SPEAKER_ARCHON
    };

    // Recommended MapScreen Drop-Zone index (0..4) for each chapter
    public static final int[] CHAPTER_TARGET_DROP_ZONE = {
        1, 2, 2, 3, 4, 3, -1
    };

    // 6 Mystery Clues (STORY_SCRIPT.md section 4 - strict universal BitmapFont ASCII)
    public static final String[] CLUE_TITLES = {
        "CLUE 1/6: PRE-WAR SAM GRID",
        "CLUE 2/6: VANGUARD FIVE",
        "CLUE 3/6: THE FIRST WRECK",
        "CLUE 4/6: PROTOCOL ECLIPSE",
        "CLUE 5/6: SOVEREIGN KEY",
        "CLUE 6/6: ECLIPSE REBORN"
    };

    public static final String[] CLUE_SHORT_SUMMARIES = {
        "1: SAM GRID BUILT BEFORE ARRIVAL",
        "2: FIVE SCOUTS CAGED IN BUNKER",
        "3: ANCIENT SHIP DUG UP 40Y AGO",
        "4: VEX SENT NIGHTSHADE TO PURGE",
        "5: KIN USED AS ARCHON DAMPERS",
        "6: ARCHON FREED - SOLARIS-0 BP"
    };

    public static final String[] CLUE_LINE1 = {
        "HUMANS WIRED THE WESTERN POWER PLANT TO AN ANTI-SAUCER",
        "VALKYRIE LOGS SHOW FIVE HARVESTER SCOUTS WERE CAPTURED",
        "CAPT. VANCE REVEALED ICARUS WAS BUILT FROM AN ANCIENT",
        "ARCHIVIST VEX SENT NIGHTSHADE-9 TO PURGE UNIT-09. THE",
        "PRES. HALE CONFIRMS KANE USED OUR KIN AS NEURAL DAMPERS.",
        "ARCHON-ZERO SHATTERED THE ARMADA LEASH AND GIFTED THE"
    };

    public static final String[] CLUE_LINE2 = {
        "SAM WALL BEFORE WE DROPPED. EARTH KNEW WE WERE COMING.",
        "THREE WEEKS AGO AND CAGED DEEP BENEATH AREA 51.",
        "PRECURSOR SHIP DUG UP UNDER AREA 51 FORTY YEARS AGO.",
        "HARVESTER ARMADA FEARS WHAT SLEEPS INSIDE THE VAULT.",
        "WITH THE LOCKS BROKEN, ARCHON-ZERO HAS RISEN TO THE SKY.",
        "SOLARIS-0 BLUEPRINT. COMMISSION IT IN THE HANGAR."
    };

    public static final String DOSSIER_LOCKED_TITLE = "CLUES UNLOCKED: 0/6";
    public static final String DOSSIER_LOCKED_LINE1 = "NO INTEL DECRYPTED YET. UPGRADE YOUR SAUCER AND PUSH";
    public static final String DOSSIER_LOCKED_LINE2 = "WEST THROUGH THE HV FENCE TO SHATTER THE POWER PLANT.";

    // Map Screen 5 Drop-Zone Sector Briefs aligned 1:1 to 6-Sector Naming (V9_CONTENT_SPEC §7.2)
    public static final String[] MAP_SECTOR_HEADERS = {
        "SECTOR I: NEVADA PASTURES",
        "SECTOR II: WESTERN POWER PLANT",
        "SECTOR III-IV: CANYON & BOOM TOWN",
        "SECTOR V: AREA 51 SURFACE",
        "SECTOR VI: THE DEEP VAULT"
    };

    public static final String[] MAP_SECTOR_LINE1 = {
        "QUIET RURAL DROP ZONE. HARVEST BIOMASS AND BUILD PWR.",
        "HIGH-VOLTAGE COOLING TOWERS FEED KANE'S SAM WALL.",
        "RED ROCK CANYON, DRONE MOTHERSHIP AND NEON BOOM TOWN.",
        "HEAVY TANKS, COMPOSITE HANGARS AND NIGHTSHADE PATROLS.",
        "SUBTERRANEAN VAULT HOLDING FIVE CAGED HARVESTER KIN."
    };

    public static final String[] MAP_SECTOR_LINE2 = {
        "UPGRADE TO PWR 20 OR THROW/ULT WEST FENCE 3X",
        "SHATTER REACTORS TO OPEN CANYON FOR MUSTAX TIER 2.",
        "FREE ON CH.1 CLEAR. MUSTAX T2 (42), HORNET T3 (75).",
        "NEED TALONATOR T4 (PWR 115) FOR CERAMIC TANKS.",
        "NEED XENOCLAW T5 + PWR 160 (OR THROW/ULT SEAL 3X)."
    };

    // 6 Rotating Loading/Field Tips (strict universal BitmapFont ASCII)
    public static final String[] LOADING_TIPS = {
        "GRAB BOSS DRONES, RELAY PODS AND SHARDS - WHIP THEM INTO THE BOSS!",
        "EVERY UPGRADE BUILDS FLEET MASTERY (+2% CR/CLAW) + TRADE-IN OFF!",
        "HURL CARS, SWING CLAW OR FIRE ULTS AT TIER WALLS 3X TO OVERLOAD!",
        "DESTROYING HELIS, TANKS AND JETS AWARDS BONUS COMBAT CRYSTALS!",
        "STAY BELOW HIGH-ALT FLAK IN CANYON AND AREA 51. PAUSE FOR DOSSIER.",
        "CLEAR CH.6 TO UNLOCK SOLARIS-0 BLUEPRINT AND APEX THREAT RANKS I-V."
    };

    // Isolated atomic save file constants
    private static final String SAVE_FILE = "reborn_campaign.bin";
    private static final String SAVE_TMP_FILE = "reborn_campaign.bin.tmp";
    private static final String SAVE_BAK_FILE = "reborn_campaign.bin.bak";
    private static final String SAVE_BAK_TMP_FILE = "reborn_campaign.bin.bak.tmp";
    private static final int SAVE_MAGIC = 0x52424350; // "RBCP"
    private static final int SAVE_VERSION = 4; // v4 adds sideQuestMask & daleAbductionCount (reads v1/v2/v3)

    // Companion runstate save file (Continue Game anti-dupe + CD/Boss/DirectBounty restore)
    private static final String RUNSTATE_FILE = "reborn_runstate.bin";
    private static final String RUNSTATE_TMP_FILE = "reborn_runstate.bin.tmp";
    private static final int RUNSTATE_MAGIC = 0x52425253; // "RBRS"
    private static final int RUNSTATE_VERSION = 3; // v2 adds bounty, v3 appends the planted cargo UID

    private static final Object SAVE_LOCK = new Object();

    // Persistent campaign state (saved atomically in reborn_campaign.bin v4 - zero format change!)
    private static volatile boolean loadedOnce = false;
    private static int chapter = CH_1_BROKEN_SIGNAL;
    private static int cluesMask = 0;
    private static int bossesDefeatedMask = 0;
    private static int persistedCh5Kin = 0; // Persisted in upper bits (8..10) of reserved legacy int slot
    private static boolean ship6BlueprintUnlocked = false;
    private static boolean migrationApplied = false;
    private static boolean ch3RadarCleared = false;
    private static boolean ch5KinFreed = false;
    private static boolean ch5HaleExtracted = false;

    // v3 persistent fields
    private static int stageIndex = STAGE_1A;          // 0..22
    private static int stageProgress = 0;              // current stage sub-counter
    private static int stageBountyClaimedMask = 0;     // 22-bit mask for 1A..6C one-time bounties
    private static int breachedBarrierMask = 0;        // 5-bit mask for B1..B5 first breach fanfare
    private static int staticRelicClaimedMask = 0;     // 4-bit mask for level1.bin static Black Relics
    private static long firstClearMissionMask = 0L;    // 64-bit mask for vanilla Mission first clears
    private static int apexRank = 0;                   // 0 during Ch.1..6, 1..5 in Sovereign Mastery
    private static int apexTrialBossMask = 0;          // 4-bit mask of rivals cleared in current Apex Rank
    private static int apexTrialBountyClaimedMask = 0; // 5-bit mask of Apex Rank I..V clear bounties

    // v4 persistent fields (Radio Dale / SIGNAL BREAKER side-quest)
    private static int sideQuestMask = 0;
    private static int daleAbductionCount = 0;

    // Staging buffer for per-ship ammo read from reborn_campaign.bin v2/v3
    private static final int[] loadedShipAmmoBuf = new int[6];
    private static boolean hasLoadedShipAmmo = false;

    // One-time notice flag when v5 crystal bloat was normalized on first migration
    private static boolean pendingCalibrationNotice = false;

    // Per-run transient runtime state (reset cleanly on onNewGame; persisted in reborn_runstate.bin)
    private static int runTimeMs = 0;
    private static int runDirectBountyCrystals = 0;
    private static boolean introBeatPlayed = false;
    private static int deferredNextChBeat = -1;
    private static int deferredBeatDelayMs = 0;
    private static int sectorBeatMask = 0;
    private static int bossHalfBeatMask = 0;
    private static int bossSummonCooldownMs = 0;
    private static int ch1FallbackDwellMs = 0;
    private static int ch1ZeroBuildingsDwellMs = 0;
    private static int ch6AscentOpenSkyMs = 0;
    private static int stage6BBeaconMask = 0;
    private static int stage6BBeaconDwellMs = 0;
    private static int stage6BActiveBeaconIdx = -1;
    private static int ch5BunkerKinRescued = 0;
    private static final int[] ch5BunkerKinUids = new int[8];
    private static int ch5BunkerKinUidCursor = 0;
    private static final int[] stageActionUids = new int[16];
    private static int stageActionUidCursor = 0;
    private static boolean presidentExtractedThisRun = false;
    private static boolean ch5KinHalfPlayed = false;
    private static int runRematchBountyClaimedMask = 0;
    private static final int[] rematchCooldownMs = new int[4];
    private static int globalRematchCooldownMs = 0;
    private static int rematchDwellBossId = -1;
    private static int rematchDwellMs = 0;

    // Physical barrier & sector hazard timers (per-run transient)
    private static int barrierShockCooldownMs = 0;
    private static int barrierRepulseFlashMs = 0;
    private static int lastRepulsedBarrierIdx = -1;
    private static final int[] barrierOverloadHits = new int[NUM_BARRIERS];
    private static final int[] barrierOverloadCdMs = new int[NUM_BARRIERS];
    private static final int[] barrierOverloadFlashMs = new int[NUM_BARRIERS];
    private static final int[] tmpBarrierWorldPos = new int[2];
    private static final int[] militaryRewardUids = new int[16];
    private static int militaryRewardUidCursor = 0;
    private static int lastCombatSaveMs = -2000;
    private static final String COMBAT_CR_HELI = "+45 CR";
    private static final String COMBAT_CR_TANK = "+55 CR";
    private static final String COMBAT_CR_JET = "+65 CR";
    private static final String OVERLOAD_TOAST_1 = "BARRIER OVERLOAD 1/3 - HIT AGAIN!";
    private static final String OVERLOAD_TOAST_2 = "BARRIER OVERLOAD 2/3 - ONE MORE!";
    private static int highAltFlakTimerMs = 0;
    private static int highAltWarnCooldownMs = 0;
    private static int vaultJammerTimerMs = 0;
    private static int vaultWarnCooldownMs = 0;
    private static int satelliteCounterToastCdMs = 0;

    // Cached HUD objective state (updated in process(), read zero-alloc in paint())
    private static String cachedRadarText = "1A BEAM UP A SAMPLE";
    private static String cachedPauseGoalText = FIELD_GUIDE[0];
    private static String cachedProgressSummary = "1A BEAM UP A SAMPLE";
    private static String cachedSectorDangerText = null;
    private static int lastRecPwr = -1;
    private static int cachedRadarColor = 0xFFFFD866;
    private static int cachedTargetTileX = 260;
    private static int cachedTargetTileY = 8;
    private static int lastQuantizedDistM = -999;
    private static int lastHudStage = -1;
    private static int lastHudProgress = -1;
    private static int lastHudSubState = -1;
    private static int lastHudKinCount = -1;
    private static int lastHudBossId = -2;
    private static int lastHudApexRank = -1;
    private static int lastHudApexMask = -1;
    private static int lastHudPlayerPwr = -1;
    private static boolean lastHudShip6Owned = false;

    private CampaignManager() {
    }

    // =========================================================================
    // LOCKED PHASE 5B INTER-MODULE APIs (#138) + PUBLIC QUERIES
    // =========================================================================

    public static int getChapter() {
        return chapter;
    }

    public static int getStageIndex() {
        return stageIndex;
    }

    /**
     * v4 P1-V4-02: True iff in-memory campaign holds any non-default progression/unlocks
     * (used to prevent autoSave / empty-slot switches from dirtying untouched/wiped slots).
     */
    public static boolean hasLiveCampaignProgress() {
        return chapter > CH_1_BROKEN_SIGNAL
            || stageIndex > STAGE_1A
            || stageProgress > 0
            || cluesMask != 0
            || bossesDefeatedMask != 0
            || persistedCh5Kin > 0
            || ship6BlueprintUnlocked
            || ch3RadarCleared
            || ch5KinFreed
            || ch5HaleExtracted
            || stageBountyClaimedMask != 0
            || breachedBarrierMask != 0
            || staticRelicClaimedMask != 0
            || firstClearMissionMask != 0L
            || apexRank > 0
            || apexTrialBossMask != 0
            || apexTrialBountyClaimedMask != 0
            || (sideQuestMask & RadioRelay.PROGRESS) != 0
            || daleAbductionCount > 0
            || safeHasLiveOpsProgress();
    }

    public static int getStaticRelicClaimedMask() {
        return staticRelicClaimedMask;
    }

    public static int getBossesDefeatedMask() {
        return bossesDefeatedMask;
    }

    public static void requestHudRefresh() {
        refreshHudCache(true);
    }

    // =========================================================================
    // v5 RADIO DALE / SIGNAL BREAKER SIDE-QUEST APIs (#216 / #218)
    // =========================================================================

    public static int getSideQuestMask() {
        return sideQuestMask;
    }

    public static boolean isPirateJammerUnlocked() {
        return (sideQuestMask & SIDE_BIT_QUEST_COMPLETE) != 0;
    }

    public static boolean isRadioShackWrecked() {
        return (sideQuestMask & SIDE_BIT_SHACK_WRECKED) != 0;
    }

    public static boolean isRadioDaleAbductedOnce() {
        return (sideQuestMask & SIDE_BIT_DALE_ABDUCTED) != 0;
    }

    public static int getDaleAbductionCount() {
        return daleAbductionCount;
    }

    public static boolean isRadioDishRelayed() {
        return (sideQuestMask & SIDE_BIT_DISH_RELAYED) != 0;
    }

    /** Discovery alone still does not occupy a fresh slot. */
    public static void onRadioDaleDiscovered() {
        boolean firstTime = (sideQuestMask & SIDE_BIT_DALE_DISCOVERED) == 0;
        sideQuestMask |= SIDE_BIT_DALE_DISCOVERED;
        if (firstTime || !isPirateJammerUnlocked()) {
            boolean tuned = RebornNpcWorld.isDishRelayedThisRun();
            boolean wrecked = !RebornNpcWorld.isShackIntactThisRun();
            CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_DALE,
                tuned ? "FIVE VOICES UNDER THE STATIC. SAME AS LAST NIGHT."
                      : wrecked ? "WELL, THAT SETTLES THE RENT."
                                : "KANE TRACKS YOU ON MY WEATHER BAND.",
                tuned || wrecked ? "REEL ME IN. I CAN JAM HIM FROM UP THERE."
                                 : "LIFT MY DISH 8M. LOWER IT BACK. THEN REEL ME IN.",
                5200, false);
        }
    }

    public static boolean onRadioShackWrecked() {
        return recordRadioEvent(SIDE_BIT_SHACK_WRECKED);
    }

    public static boolean onRadioDishRelayed() {
        return recordRadioEvent(SIDE_BIT_DISH_RELAYED);
    }

    public static boolean onRadioDaleAbducted() {
        return recordRadioEvent(SIDE_BIT_DALE_ABDUCTED);
    }

    // Either order, even across runs. Wreckage is still a separate one-time salvage flag.
    private static boolean recordRadioEvent(int event) {
        boolean justCompleted;
        synchronized (SAVE_LOCK) {
            boolean wasComplete = isPirateJammerUnlocked();
            if (event == SIDE_BIT_DALE_ABDUCTED && daleAbductionCount < 999999) {
                daleAbductionCount++;
            }
            sideQuestMask = RadioRelay.normalize(sideQuestMask | event);
            justCompleted = !wasComplete && isPirateJammerUnlocked();
            if (loadedOnce && Host.instance != null) saveLocked(Host.instance);
        }
        if (justCompleted && RebornNpcWorld.isDaleAlive()) {
            boolean live = RebornNpcWorld.isDishRelayedThisRun() && RebornNpcWorld.isDaleAboard();
            CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_DALE,
                live ? "51.9 IS BACK. KEEP SOMETHING IN THAT CLAW."
                     : "I TAPED THE JAMMER TO YOUR HULL. MIND THE WIRE.",
                live ? "YOU HAUL THE LOAD. I BREAK THE MISSILE LOCK."
                     : "PIRATE JAMMER ONLINE. -18% MISSILE TURN, +10% LOOT.",
                5600, true);
        }
        return justCompleted;
    }

    public static int getRunDirectBountyCrystals() {
        return runDirectBountyCrystals;
    }

    public static void grantOpsCrystals(int amount, String toastText) {
        grantOpsCrystals(amount, toastText, 0xFF39FF88);
    }

    /**
     * Direct unscaled Ops / Secret / Twist / Blueprint-Salvage crystal payout (§8.4 / #353).
     * Updates FrontEnd.totalCrystals + live HUD counter + SFX 41 + atomic options flush.
     */
    public static void grantOpsCrystals(int amount, String toastText, int argbColor) {
        if (amount <= 0) {
            return;
        }
        FrontEnd.totalCrystals += amount;
        runDirectBountyCrystals += amount;
        SoundBank.sfxPlay(41, false, 100, 0);
        if (GameApp.gameScreen != null && toastText != null) {
            try {
                GameApp.gameScreen.addWorldTextMessageFixed(toastText, argbColor, false);
            } catch (Throwable ignore) {
            }
        }
        try {
            PlatformBridge.saveOptionsAtomic();
        } catch (Throwable ignore) {
            try {
                GameApp.saveOptions();
            } catch (Throwable ignore2) {
            }
        }
    }

    public static void grantSideQuestCrystals(int amount) {
        grantSideQuestCrystals(amount, null);
    }

    public static void grantSideQuestCrystals(int amount, String toastText) {
        grantOpsCrystals(amount, toastText, 0xFF39FF88);
    }

    public static String getSideQuestDossierLine() {
        return RebornNpcWorld.getDaleDossierLine();
    }

    public static int getSideQuestDossierColor() {
        if ((sideQuestMask & SIDE_BIT_QUEST_COMPLETE) != 0) {
            return 0xFF39FF88;
        }
        if ((sideQuestMask & (SIDE_BIT_SHACK_WRECKED | SIDE_BIT_DALE_ABDUCTED | SIDE_BIT_DALE_DISCOVERED)) != 0) {
            return 0xFF7CFFB2;
        }
        return 0xFF8EC8A6;
    }

    public static int getStageProgress() {
        if (stageIndex == STAGE_6B) {
            return countBits3(stage6BBeaconMask);
        }
        return (stageIndex == STAGE_2B || stageIndex == STAGE_3A) ? maneuverTiles : stageProgress;
    }

    public static int getStage6BBeaconCount() {
        return STAGE_6B_BEACON_TILES.length;
    }

    public static int getStage6BBeaconTileX(int idx) {
        if (idx < 0 || idx >= STAGE_6B_BEACON_TILES.length) {
            return TILE_AREA51_SURFACE;
        }
        return STAGE_6B_BEACON_TILES[idx];
    }

    public static int getStage6BBeaconMask() {
        return stage6BBeaconMask & 0x07;
    }

    public static int getStage6BActiveBeaconIdx() {
        return stage6BActiveBeaconIdx;
    }

    public static int getStage6BDwellPerc() {
        if (stage6BActiveBeaconIdx < 0 || stage6BBeaconDwellMs <= 0) {
            return 0;
        }
        int p = (stage6BBeaconDwellMs * 100) / 800;
        return p > 100 ? 100 : p;
    }

    private static int countBits3(int mask) {
        int c = 0;
        if ((mask & 1) != 0) c++;
        if ((mask & 2) != 0) c++;
        if ((mask & 4) != 0) c++;
        return c;
    }

    private static int decodeStage6BBeaconMaskFromProgress(int prog) {
        if ((prog & 0x10) != 0) {
            return prog & 0x07;
        }
        if (prog <= 0) {
            return 0;
        }
        if (prog == 1) {
            return 1;
        }
        if (prog == 2) {
            return 3;
        }
        return 7;
    }

    public static boolean isCampaignComplete() {
        return chapter >= CH_COMPLETE_MASTERY || stageIndex >= STAGE_MASTERY;
    }

    /**
     * Locked v3 API (#138): Returns active Sovereign Apex Threat Rank (0 during Ch.1..6, 1..5 post-Ch.6).
     */
    public static int getApexRank() {
        if (chapter < CH_COMPLETE_MASTERY) {
            return 0;
        }
        int r = apexRank;
        if (r < 1) {
            r = 1;
        } else if (r > 5) {
            r = 5;
        }
        return r;
    }

    /**
     * v4 Helper: Formats compact uppercase stage tag ("CH.1 1A".."CH.6 6C" or "APEX-I".."APEX-V")
     * from peeked slot campaign summary values for SaveSlotsScreen cards.
     */
    public static String formatStageSummaryTag(int ch, int stIdx, int apRank) {
        if (ch >= CH_COMPLETE_MASTERY || stIdx >= STAGE_MASTERY) {
            int r = apRank;
            if (r < 1) {
                r = 1;
            } else if (r > 5) {
                r = 5;
            }
            return APEX_RANK_CODES[r];
        }
        if (stIdx < 0) {
            stIdx = 0;
        }
        int displayCh = (stIdx < STAGE_CHAPTER.length) ? (STAGE_CHAPTER[stIdx] + 1) : (ch + 1);
        if (displayCh < 1) {
            displayCh = 1;
        } else if (displayCh > 6) {
            displayCh = 6;
        }
        String code = (stIdx < STAGE_CODES.length) ? STAGE_CODES[stIdx] : "1A";
        return "CH." + displayCh + " " + code;
    }

    /**
     * Locked v3 API (#138): Returns compact uppercase stage code ("1A".."6C" or "APEX-I".."APEX-V").
     */
    public static String getCurrentStageCode() {
        if (stageIndex >= 0 && stageIndex < STAGE_MASTERY) {
            return STAGE_CODES[stageIndex];
        }
        int r = getApexRank();
        if (r >= 1 && r < APEX_RANK_CODES.length) {
            return APEX_RANK_CODES[r];
        }
        return "APEX-I";
    }

    /**
     * Locked v3 API (#138): Incoming damage multiplier (16.16 FP) based on sector recommended PWR
     * vs active ship PWR, mitigated by ShipBridge.getHazardResistancePerc() (Shield upgrade).
     */
    public static int getSectorDamageScaleForPlayer(int tileX, int tileY) {
        int recPwr = getSectorRecPwr(tileX, tileY);
        int curPwr = safeGetActiveShipPwr();
        int activeShip = safeGetActiveShipIdx();
        int hazardRes = safeGetHazardResistancePerc(activeShip);

        int scaleFP = 65536; // 1.00x base
        if (curPwr < recPwr) {
            int deficit = recPwr - curPwr;
            // 1.35x floor when under-powered, up to 1.50x if severely under-leveled
            scaleFP = 88474 + ((deficit > 30 ? 30 : deficit) * 328);
            if (scaleFP > 98304) {
                scaleFP = 98304;
            }
        }
        // Apply Shield hazard resistance (+6% DR per Shield pip) cleanly
        if (hazardRes > 0) {
            if (hazardRes > 35) {
                hazardRes = 35;
            }
            scaleFP = (scaleFP * (100 - hazardRes)) / 100;
        }
        // Apex Rank endgame threat escalation (+8% per Apex Rank above I)
        int r = getApexRank();
        if (r > 1) {
            scaleFP = (scaleFP * (100 + ((r - 1) * 8))) / 100;
        }
        if (scaleFP < 49152) {
            scaleFP = 49152; // 0.75x minimum floor
        } else if (scaleFP > 114688) {
            scaleFP = 114688; // 1.75x maximum ceiling
        }
        return scaleFP;
    }

    /**
     * Locked v3 API (#138): Per-sector base GameLogic.fpDifficulty floor (0..65536) independent
     * of vanilla GameLogic.progress so deep sectors are ALWAYS genuinely hostile!
     */
    public static int getSectorMinDifficultyFP(int tileX) {
        int minDiff;
        if (tileX < 112) {
            minDiff = 16384; // Sector II Power Plant: 0.25
        } else if (tileX < 430) {
            minDiff = 0;     // Sector I Pastures: 0.00 (safe starter zone)
        } else if (tileX < 716) {
            minDiff = 32768; // Sector III Iron Canyon: 0.50
        } else if (tileX < 896) {
            minDiff = 49152; // Sector IV Boom Town / Radar: 0.75
        } else {
            minDiff = 65536; // Sector V/VI Area 51 & Deep Vault: 1.00
        }
        int r = getApexRank();
        if (r >= 1) {
            int apexFloor = 26214 + (r * 7864);
            if (apexFloor > 65536) {
                apexFloor = 65536;
            }
            if (minDiff < apexFloor && tileX >= 112) {
                minDiff = apexFloor;
            }
        }
        return minDiff;
    }

    /**
     * Locked v3 API (#138): Returns tileX of the next locked vertical Meridian barrier (B1..B4)
     * blocking player progression, or -1 if all vertical barriers are cleared for current ship/PWR.
     */
    public static int getNextLockedBarrierTileX() {
        for (int i = 0; i < 4; i++) {
            if (isBarrierLockedForCurrentShip(i)) {
                return BARRIER_TILE_X[i];
            }
        }
        return -1;
    }

    public static int getPlayerPowerRating() {
        return safeGetActiveShipPwr();
    }

    /**
     * Locked v3 API (#138): Drop-Zone Clearance Lock for MapScreen (eliminates Area 51 sequence break
     * AND prevents deploying an under-tier ship into a locked frontier).
     */
    public static boolean isDropZoneAllowed(int idx) {
        if (idx <= 0) {
            return true; // Zone 0: Nevada Pastures always open
        }
        int tier = safeGetActiveShipTier();
        int pwr = safeGetActiveShipPwr();
        switch (idx) {
            case 1: // Power Plant
                return (breachedBarrierMask & 1) != 0
                    || (pwr >= MAP_DROP_ZONE_REQ_PWR[1] && stageIndex >= STAGE_1B);
            case 2: // Iron Canyon
                return chapter >= CH_2_IRON_CANYON
                    && ((breachedBarrierMask & 2) != 0 || (tier >= 2 && pwr >= MAP_DROP_ZONE_REQ_PWR[2]));
            case 3: // Area 51 Surface
                if (safeIsDropZone3JammedByTwist()) {
                    return false;
                }
                return chapter >= CH_4_PROTOCOL_ECLIPSE
                    && ((breachedBarrierMask & 8) != 0 || (tier >= 4 && pwr >= MAP_DROP_ZONE_REQ_PWR[3]));
            case 4: // Deep Vault
                return chapter >= CH_5_THE_DEEP_VAULT && stageIndex >= STAGE_5C
                    && ((breachedBarrierMask & 16) != 0 || (tier >= 5 && pwr >= MAP_DROP_ZONE_REQ_PWR[4]));
            default:
                return false;
        }
    }

    /**
     * Locked v3 API (#138): Strict universal BitmapFont ASCII lock reason for MapScreen dialog & dossier.
     */
    public static String getDropZoneLockReason(int idx) {
        if (idx <= 0) {
            return "OPEN DEPLOYMENT ZONE";
        }
        switch (idx) {
            case 1:
                if (stageIndex < STAGE_1B && (breachedBarrierMask & 1) == 0) {
                    return "CLEAR STAGE 1A AND REACH PWR 20 FIRST!";
                }
                return "UPGRADE TO PWR 20 OR BREACH WEST FENCE!";
            case 2:
                if (chapter < CH_2_IRON_CANYON) {
                    return "CLEAR CH.1 POWER PLANT TO UNLOCK CANYON!";
                }
                return "EQUIP MUSTAX T2 (PWR 42) OR BREACH CANYON!";
            case 3:
                if (safeIsDropZone3JammedByTwist()) {
                    return "DZ3 BEACON JAMMED BY VEX - BREAK TWIST!";
                }
                if (chapter < CH_4_PROTOCOL_ECLIPSE) {
                    return "CLEAR CH.3 PROJECT ICARUS TO UNLOCK AREA 51!";
                }
                return "EQUIP TALONATOR T4 (PWR 115) OR BREACH A51!";
            case 4:
                if (chapter < CH_5_THE_DEEP_VAULT || stageIndex < STAGE_5C) {
                    return "UNSEAL DEEP VAULT (STAGE 5B) FIRST!";
                }
                return "EQUIP XENOCLAW T5 (PWR 160) OR BREACH SEAL!";
            default:
                return "SECTOR CLEARANCE REQUIRED!";
        }
    }

    /**
     * S-02: Marks the corresponding sector barrier permanently breached upon legal Drop Zone deploy
     * so deploying via MapScreen can NEVER bounce the player off the entry wall!
     */
    public static void onDropZoneDeployed(int zoneId) {
        if (zoneId <= 0 || !isDropZoneAllowed(zoneId)) {
            return;
        }
        int bit = 0;
        if (zoneId == 1) {
            bit = 1 << BARRIER_B1_WEST_HV;
        } else if (zoneId == 2) {
            bit = 1 << BARRIER_B2_SAM_WALL;
        } else if (zoneId == 3) {
            bit = 1 << BARRIER_B4_A51_QUAR;
        } else if (zoneId == 4) {
            bit = 1 << BARRIER_B5_DEEP_VAULT;
        }
        if (bit != 0 && (breachedBarrierMask & bit) == 0) {
            breachedBarrierMask |= bit;
            save();
            refreshHudCache(true);
        }
    }

    /**
     * Locked v3 API (#138): Compact active campaign/Apex progress summary for Pause & GameOver cards.
     */
    public static String getActiveChapterProgressSummary() {
        return cachedProgressSummary;
    }

    /**
     * Locked v3 API (#138): Invoked by RebornBosses when the player grabs & slams a Boss
     * Wasp-Drone, Aegis Relay Pod, or Solar-Monolith Shard back into the boss!
     */
    public static void onBossSatelliteCounterHit(int bossId) {
        if (satelliteCounterToastCdMs > 0) {
            return;
        }
        satelliteCounterToastCdMs = 1500;
        if (bossId == BOSS_VALKYRIE && chapter == CH_2_IRON_CANYON && (sectorBeatMask & 64) == 0) {
            sectorBeatMask |= 64;
            CommsDialogUI.enqueue(
                CommsDialogUI.SPEAKER_VEX,
                "THE BAY IS OPEN. ANOTHER LOAD, UNIT-09.",
                "RETURN THEIR EQUIPMENT.",
                4000,
                false
            );
        } else if (bossId == BOSS_ICARUS && chapter == CH_3_BLIND_SKY && (sectorBeatMask & 128) == 0) {
            sectorBeatMask |= 128;
            CommsDialogUI.enqueue(
                CommsDialogUI.SPEAKER_VANCE,
                "THERE GOES A WHOLE YEAR OF FLIGHT TESTS.",
                "NICE SWING.",
                4000,
                false
            );
        } else if (bossId == BOSS_ARCHON && chapter == CH_6_ECLIPSE_REBORN && (sectorBeatMask & 256) == 0) {
            sectorBeatMask |= 256;
            CommsDialogUI.enqueue(
                CommsDialogUI.SPEAKER_ARCHON,
                "YOU FOUND THE SEAM.",
                "AGAIN. WHILE THE EYE IS BRIGHT.",
                4200,
                false
            );
        }
    }

    public static boolean isShip6BlueprintUnlocked() {
        return ship6BlueprintUnlocked;
    }

    public static int getCluesMask() {
        return cluesMask;
    }

    public static int getUnlockedClueCount() {
        int c = 0;
        for (int i = 0; i < 6; i++) {
            if ((cluesMask & (1 << i)) != 0) {
                c++;
            }
        }
        return c;
    }

    public static int getLatestClueIndex() {
        for (int i = 5; i >= 0; i--) {
            if ((cluesMask & (1 << i)) != 0) {
                return i;
            }
        }
        return -1;
    }

    public static String getCurrentChapterTitle() {
        int idx = chapter;
        if (idx < 0) {
            idx = 0;
        } else if (idx >= CHAPTER_TITLES.length) {
            idx = CHAPTER_TITLES.length - 1;
        }
        return CHAPTER_TITLES[idx];
    }

    public static int getDossierSpeaker() {
        int idx = chapter;
        if (idx < 0) {
            idx = 0;
        } else if (idx >= CHAPTER_DOSSIER_SPEAKERS.length) {
            idx = CHAPTER_DOSSIER_SPEAKERS.length - 1;
        }
        return CHAPTER_DOSSIER_SPEAKERS[idx];
    }

    public static int getRecommendedDropZone() {
        int idx = chapter;
        if (idx < 0 || idx >= CHAPTER_TARGET_DROP_ZONE.length) {
            return -1;
        }
        return CHAPTER_TARGET_DROP_ZONE[idx];
    }

    public static String getRadarObjectiveText() {
        return cachedRadarText;
    }

    public static String getPauseGoalText() {
        return cachedPauseGoalText;
    }

    public static String getSectorDangerText() {
        return cachedSectorDangerText;
    }

    public static int getRadarObjectiveColor() {
        return cachedRadarColor;
    }

    public static int getTargetTileX() {
        return cachedTargetTileX;
    }

    public static int getTargetTileY() {
        return cachedTargetTileY;
    }

    public static boolean isBossDefeated(int bossId) {
        if (bossId < 0 || bossId > 3) {
            return false;
        }
        return (bossesDefeatedMask & (1 << bossId)) != 0;
    }

    public static int getApexTrialBossMask() {
        return apexTrialBossMask;
    }

    public static int getBreachedBarrierMask() {
        return breachedBarrierMask;
    }

    public static boolean isBarrierRepulsing(int barrierIdx) {
        return barrierRepulseFlashMs > 0 && lastRepulsedBarrierIdx == barrierIdx;
    }

    /**
     * Checks whether Meridian World Barrier idx (0..4) is currently LOCKED for the active ship.
     * v8 Permanent Breach Unlock (#292): once breached on a save slot, a wall NEVER re-locks!
     */
    public static boolean isBarrierLockedForCurrentShip(int barrierIdx) {
        if (barrierIdx < 0 || barrierIdx >= NUM_BARRIERS) {
            return false;
        }
        if ((breachedBarrierMask & (1 << barrierIdx)) != 0) {
            return false;
        }
        int tier = safeGetActiveShipTier();
        int pwr = safeGetActiveShipPwr();
        if (tier < BARRIER_REQ_TIER[barrierIdx]) {
            return true;
        }
        if (pwr < BARRIER_REQ_PWR[barrierIdx]) {
            return true;
        }
        if (chapter < BARRIER_REQ_CHAPTER[barrierIdx]) {
            return true;
        }
        if (barrierIdx == BARRIER_B5_DEEP_VAULT && stageIndex < STAGE_5B) {
            return true;
        }
        return false;
    }

    public static int getBarrierOverloadHits(int idx) {
        if (idx < 0 || idx >= NUM_BARRIERS) {
            return 0;
        }
        return barrierOverloadHits[idx];
    }

    public static boolean isBarrierOverloadFlashing(int idx) {
        if (idx < 0 || idx >= NUM_BARRIERS) {
            return false;
        }
        return barrierOverloadFlashMs[idx] > 0;
    }

    /**
     * Returns true iff barrierIdx is currently blocked purely/primarily by chapter/stage progression.
     */
    public static boolean isBarrierBlockedByChapter(int barrierIdx) {
        if (barrierIdx < 0 || barrierIdx >= NUM_BARRIERS) {
            return false;
        }
        if ((breachedBarrierMask & (1 << barrierIdx)) != 0) {
            return false;
        }
        if (chapter < BARRIER_REQ_CHAPTER[barrierIdx]) {
            return true;
        }
        return barrierIdx == BARRIER_B5_DEEP_VAULT && stageIndex < STAGE_5B;
    }

    /**
     * v9 Barrier Overload Eligibility (User Decision #2 / S-01):
     * PWR-shortage bypass ONLY! Strictly requires BOTH chapter progression AND the right ship tier
     * (never lets a player skip ship tiers or softlock Deep Vault Kin lifts!).
     */
    public static boolean canOverloadBarrier(int barrierIdx) {
        if (barrierIdx < 0 || barrierIdx >= NUM_BARRIERS) {
            return false;
        }
        if (!isBarrierLockedForCurrentShip(barrierIdx)) {
            return false;
        }
        if (chapter < BARRIER_REQ_CHAPTER[barrierIdx]) {
            return false;
        }
        if (barrierIdx == BARRIER_B5_DEEP_VAULT && stageIndex < STAGE_5B) {
            return false;
        }
        int tier = safeGetActiveShipTier();
        int pwr = safeGetActiveShipPwr();
        return tier >= BARRIER_REQ_TIER[barrierIdx] && pwr < BARRIER_REQ_PWR[barrierIdx];
    }

    /**
     * Locked v8 cross-module API (#292/#293): Invoked by Tactical Modules & fast thrown objects
     * (>= 18 m/s) in RebornShipSystems to overload any nearby eligible Meridian barrier (3 hits = permanent breach!).
     */
    public static boolean tryOverloadBarrierAt(int worldX, int worldY, boolean isModuleHit) {
        int rangeX = 16 << 16; // 16.0m around vertical barriers B1..B4
        for (int i = 0; i < 4; i++) {
            if (!canOverloadBarrier(i)) {
                continue;
            }
            int bx = BARRIER_TILE_X[i] << 20;
            int dx = worldX - bx;
            if (dx < 0) {
                dx = -dx;
            }
            if (dx <= rangeX) {
                return applyBarrierOverloadHit(i, bx, worldY);
            }
        }
        if (canOverloadBarrier(BARRIER_B5_DEEP_VAULT)) {
            int tx = TiledLevel.worldToTileX(worldX);
            if (tx >= BARRIER_VAULT_MIN_X) {
                int by = BARRIER_VAULT_TILE_Y << 20;
                int dy = worldY - by;
                if (dy < 0) {
                    dy = -dy;
                }
                if (dy <= (14 << 16)) { // 14.0m around B5 Deep Vault Seal
                    return applyBarrierOverloadHit(BARRIER_B5_DEEP_VAULT, worldX, by);
                }
            }
        }
        return false;
    }

    /**
     * Internal helper invoked by CampaignBridge.scanFastObjectsAgainstBarriers() when a fast
     * non-grabbed object (>= 18 m/s) crosses within 6m of an overloadable barrier.
     */
    public static boolean tryOverloadBarrierFromProjectile(int barrierIdx, int fxWorldX, int fxWorldY) {
        if (!canOverloadBarrier(barrierIdx)) {
            return false;
        }
        return applyBarrierOverloadHit(barrierIdx, fxWorldX, fxWorldY);
    }

    private static boolean applyBarrierOverloadHit(int barrierIdx, int fxWorldX, int fxWorldY) {
        if (barrierIdx < 0 || barrierIdx >= NUM_BARRIERS) {
            return false;
        }
        if (barrierOverloadCdMs[barrierIdx] > 0) {
            return false;
        }
        barrierOverloadCdMs[barrierIdx] = 450; // 450ms ICD prevents multi-frame double-count
        barrierOverloadFlashMs[barrierIdx] = 550;
        barrierRepulseFlashMs = 450;
        lastRepulsedBarrierIdx = barrierIdx;
        barrierOverloadHits[barrierIdx]++;
        tmpBarrierWorldPos[0] = fxWorldX;
        tmpBarrierWorldPos[1] = fxWorldY;

        if (barrierOverloadHits[barrierIdx] >= 3) {
            barrierOverloadHits[barrierIdx] = 0;
            CampaignBridge.spawnEffect(38, 3, tmpBarrierWorldPos, 131072);
            SoundBank.sfxPlay(132, false, 100, 0);
            onBarrierLegallyBreached(barrierIdx);
            refreshHudCache(true);
            return true;
        }

        CampaignBridge.spawnEffect(37, 2, tmpBarrierWorldPos, 98304);
        SoundBank.sfxPlay(60, false, 100, 0);
        try {
            if (GameScreen.game != null) {
                GameScreen.game.requestScreenShake(98304);
            }
        } catch (Throwable ignore) {
        }
        try {
            PlatformBridge.triggerHaptic(35);
        } catch (Throwable ignore) {
        }
        if (GameApp.gameScreen != null) {
            try {
                if (barrierOverloadHits[barrierIdx] == 1) {
                    GameApp.gameScreen.addWorldTextMessageFixed(OVERLOAD_TOAST_1, 0xFFFFCC33, true);
                } else {
                    GameApp.gameScreen.addWorldTextMessageFixed(OVERLOAD_TOAST_2, 0xFF55FFA8, true);
                }
            } catch (Throwable ignore) {
            }
        }
        return true;
    }

    /**
     * Soft-gate Recommended PWR for current world coordinates — synced 1:1 with BARRIER_REQ_PWR (E-08/C-03).
     */
    public static int getSectorRecPwr(int tileX, int tileY) {
        if (tileX >= BARRIER_VAULT_MIN_X && tileY >= BARRIER_VAULT_TILE_Y) {
            return BARRIER_REQ_PWR[BARRIER_B5_DEEP_VAULT]; // Sector VI: Deep Vault (116)
        }
        if (tileX >= 896) {
            return BARRIER_REQ_PWR[BARRIER_B4_A51_QUAR];   // Sector V: Area 51 Surface (82)
        }
        if (tileX >= 716) {
            return BARRIER_REQ_PWR[BARRIER_B3_PHASE_LOCK]; // Sector IV: Boom Town / Radar (52)
        }
        if (tileX >= 430) {
            return BARRIER_REQ_PWR[BARRIER_B2_SAM_WALL];   // Sector III: Iron Canyon (30)
        }
        if (tileX < 112) {
            return BARRIER_REQ_PWR[BARRIER_B1_WEST_HV];    // Sector II: Power Plant (18)
        }
        return 10;                                         // Sector I: Nevada Pastures
    }

    /**
     * L-01: Terrain-relative high-altitude clearance check (> 6 tiles / 96m above local ground).
     * Eliminates unavoidable AA Flak & Jet triggers over Boom Town Radar mountain ridge (tx=854..868, ty=3.24)!
     */
    public static boolean isHighAltRelativeClearanceExceeded(int fpWorldX, int fpWorldY) {
        int tileX = TiledLevel.worldToTileX(fpWorldX);
        int tileY = fpWorldY >> 20;
        if (tileX < 435 || tileY >= 4) {
            return false;
        }
        int floorTy = CampaignBridge.getTerrainFloorTileY(fpWorldX, fpWorldY);
        return (floorTy - tileY) > 6;
    }

    /**
     * Returns whether vanilla MissionManager.setStartPoint() is permitted to auto-complete
     * Mission 13 (Power Plant) or Mission 29 (Radar). Prevents Drop-Zone sequence breaks!
     */
    public static boolean allowDropZoneAutoComplete(int missionEnum) {
        if (missionEnum == 13) {
            return chapter >= CH_2_IRON_CANYON;
        }
        if (missionEnum == 29) {
            return chapter >= CH_4_PROTOCOL_ECLIPSE || ch3RadarCleared;
        }
        return false;
    }

    /**
     * Economy Anti-Exploit (#136): Maps static Black Crystal spawns in level1.bin to 4 one-time
     * Relic slots. Returns 3 (Black, 1000 cr) if unclaimed, or 2 (Blue, 250 cr) on repeat runs!
     */
    public static int filterStaticBlackRelicType(int tileX, int tileY) {
        int slot = matchStaticRelicSlot(tileX, tileY);
        if (slot < 0) {
            return 3;
        }
        if ((staticRelicClaimedMask & (1 << slot)) != 0) {
            return 2; // Already claimed once -> downgrade to Blue (250 cr)
        }
        return 3;
    }

    public static void onStaticBlackRelicCollected(int tileX, int tileY) {
        int slot = matchStaticRelicSlot(tileX, tileY);
        if (slot < 0) {
            return;
        }
        int bit = 1 << slot;
        if ((staticRelicClaimedMask & bit) == 0) {
            staticRelicClaimedMask |= bit;
            save();
            if (GameApp.gameScreen != null) {
                GameApp.gameScreen.addWorldTextMessageFixed("RELIC CACHE CLAIMED (+1000 CR)", 0xFFFFD25A, false);
            }
        }
        try {
            RebornOps.onStaticBlackRelicCollected(tileX, tileY);
        } catch (Throwable ignore) {
        }
    }

    private static int matchStaticRelicSlot(int tileX, int tileY) {
        for (int i = 0; i < STATIC_BLACK_RELIC_TILES.length; i++) {
            int dx = tileX - STATIC_BLACK_RELIC_TILES[i][0];
            int dy = tileY - STATIC_BLACK_RELIC_TILES[i][1];
            if (dx < 0) {
                dx = -dx;
            }
            if (dy < 0) {
                dy = -dy;
            }
            if (dx <= 6 && dy <= 6) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Economy Anti-Exploit (#136): Returns true on FIRST-EVER clear of vanilla missionEnum
     * (full vanilla crystal payout) and false on repeat runs (capped to 1x Blue = 250 cr).
     */
    public static boolean claimVanillaMissionFirstClear(int missionEnum) {
        if (missionEnum < 0 || missionEnum >= 64) {
            return false;
        }
        long bit = 1L << missionEnum;
        if ((firstClearMissionMask & bit) == 0L) {
            firstClearMissionMask |= bit;
            save();
            return true;
        }
        return false;
    }

    private static final int[] V9_FALLBACK_SHIP_COSTS = {
        0, 5200, 15500, 32000, 58000, 96000
    };
    private static final int[] SHIP_BASE_SHIELD_LEVELS = {
        1, 2, 2, 3, 4, 5
    };
    private static final String[] NEXT_SHIP_LABELS = {
        "SCOUT T1",
        "MUSTAX T2",
        "HORNET T3",
        "TALONATOR T4",
        "XENOCLAW T5",
        "SOLARIS-0"
    };

    /**
     * Compact next-goal motivation line for GameOverScreen post-run card (strict ASCII).
     * Reflects live v5 Trade-In Discounts from ShipBridge.getEffectiveShipCost(s)!
     */
    public static String getNextUnlockGoalLine() {
        int bank = FrontEnd.totalCrystals;
        for (int s = 1; s <= 4; s++) {
            if (!CampaignBridge.isShipOwned(s)) {
                int cost = safeGetEffectiveShipCost(s);
                int disc = safeGetCombinedShipDiscountPct(s);
                int rem = cost - bank;
                if (rem <= 0) {
                    return NEXT_SHIP_LABELS[s] + " READY IN HANGAR!";
                }
                if (disc > 0) {
                    return "NEXT: " + NEXT_SHIP_LABELS[s] + " (" + rem + " CR -" + disc + "%)";
                }
                return "NEXT: " + NEXT_SHIP_LABELS[s] + " (" + rem + " CR)";
            }
        }
        if (!CampaignBridge.isShip6Owned()) {
            if (!ship6BlueprintUnlocked) {
                return "BEAT CH.6 FOR SOLARIS-0 BP!";
            }
            int cost = safeGetEffectiveShipCost(5);
            int disc = safeGetCombinedShipDiscountPct(5);
            int rem = cost - bank;
            if (rem <= 0) {
                return "SOLARIS-0 READY IN HANGAR!";
            }
            if (disc > 0) {
                return "NEXT: SOLARIS-0 (" + rem + " CR -" + disc + "%)";
            }
            return "NEXT: SOLARIS-0 (" + rem + " CR)";
        }
        int r = getApexRank();
        return "APEX RANK " + r + "/5 - MAX SOLARIS-0!";
    }

    /**
     * Combined permanent crystal pickup bonus % (§8.4):
     * Fleet Mastery (+2%/pip, cap +60%) + MoreCrystals (+3%/lv, cap +24%)
     * + Radio Dale PIRATE JAMMER (+10%) + RELIC_2 Resonance Prism (+8%).
     */
    public static int getEffectiveCrystalBonusPct() {
        return safeGetFleetMasteryCrystalBonusPct()
            + safeGetMoreCrystalsPickupBonusPct()
            + (isPirateJammerUnlocked() ? 10 : 0)
            + safeGetRelicCrystalBonusPct();
    }

    // =========================================================================
    // ISOLATED ATOMIC PERSISTENCE (3-SLOT AWARE reborn_campaign.bin v4 + .bak)
    // =========================================================================

    public static String slotFile(String baseName) {
        try {
            return PlatformBridge.getActiveSlotFileName(baseName);
        } catch (Throwable ignore) {
            return baseName;
        }
    }

    public static String slotFileFor(int slot, String baseName) {
        try {
            return PlatformBridge.getSlotFileName(slot, baseName);
        } catch (Throwable ignore) {
            return baseName;
        }
    }

    private static int getActiveSlotSafe() {
        try {
            return PlatformBridge.getActiveSaveSlot();
        } catch (Throwable ignore) {
            return 0;
        }
    }

    public static void load() {
        synchronized (SAVE_LOCK) {
            Host host = Host.instance;
            if (host == null) {
                return;
            }
            int activeSlot = getActiveSlotSafe();
            hasLoadedShipAmmo = false;
            boolean loadedFromDisk = tryLoadFromFile(host, slotFile(SAVE_FILE));
            if (!loadedFromDisk) {
                hasLoadedShipAmmo = false;
                loadedFromDisk = tryLoadFromFile(host, slotFile(SAVE_BAK_FILE));
                if (loadedFromDisk) {
                    if (hasLoadedShipAmmo) {
                        CampaignBridge.restoreShipAmmoArray(loadedShipAmmoBuf);
                    }
                    saveLocked(host);
                }
            }
            if (!loadedFromDisk) {
                resetStateInMemory();
            } else if (hasLoadedShipAmmo) {
                CampaignBridge.restoreShipAmmoArray(loadedShipAmmoBuf);
            }
            loadedOnce = true;

            if (!migrationApplied) {
                if (activeSlot == 0) {
                    // S-05: Restrict legacy pre-v6 crystal sanitization STRICTLY to legacy options.bin < 6!
                    // Never strip crystals or Solaris-0 from a v6+ save if reborn_campaign.bin was lost/corrupt.
                    boolean isLegacyPreV6 = false;
                    try {
                        isLegacyPreV6 = CampaignBridge.isLegacyPreV6OptionsFile(0);
                    } catch (Throwable ignore) {
                    }
                    if (isLegacyPreV6) {
                        boolean normalizedCrystals = CampaignBridge.sanitizeV5EconomyOnFirstMigration();
                        migrationApplied = true;
                        if (normalizedCrystals) {
                            pendingCalibrationNotice = true;
                        }
                        saveLocked(host);
                    } else {
                        migrationApplied = true;
                    }
                } else {
                    // Slots 2 & 3 never have legacy v5 data; keep empty slots genuinely empty until played
                    migrationApplied = true;
                }
            }
            if (chapter >= CH_2_IRON_CANYON) {
                CampaignBridge.unlockFreeDropZone(2);
            }
            try {
                RebornOps.load();
            } catch (Throwable ignore) {
            }
            refreshHudCache(true);
        }
    }

    /**
     * v4 3-Slot Support: Reloads campaign state cleanly for the newly selected active save slot.
     */
    public static void reloadForActiveSlot() {
        synchronized (SAVE_LOCK) {
            loadedOnce = false;
            pendingCalibrationNotice = false;
            CommsDialogUI.clearAll();
            resetStateInMemory();
            load();
            try {
                RebornOps.reloadForActiveSlot();
            } catch (Throwable ignore) {
            }
        }
    }

    /**
     * v4 3-Slot Support: Non-destructively reads [existsFlag, chapter, stageIndex, apexRank]
     * from the given slot's reborn_campaign.bin (with .bak fallback) without mutating live state.
     */
    public static boolean peekSlotCampaignSummary(int slot, int[] outSummary) {
        if (outSummary != null && outSummary.length >= 4) {
            outSummary[0] = 0;
            outSummary[1] = CH_1_BROKEN_SIGNAL;
            outSummary[2] = STAGE_1A;
            outSummary[3] = 0;
        }
        synchronized (SAVE_LOCK) {
            Host host = Host.instance;
            if (host == null) {
                return false;
            }
            if (tryPeekCampaignFile(host, slotFileFor(slot, SAVE_FILE), outSummary)) {
                return true;
            }
            return tryPeekCampaignFile(host, slotFileFor(slot, SAVE_BAK_FILE), outSummary);
        }
    }

    private static boolean tryPeekCampaignFile(Host host, String fileName, int[] outSummary) {
        File f = host.getFileStreamPath(fileName);
        if (f == null || !f.exists() || f.length() < 28) {
            return false;
        }
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(f);
            DataInputStream dis = new DataInputStream(fis);
            int magic = dis.readInt();
            if (magic != SAVE_MAGIC) {
                return false;
            }
            int ver = dis.readInt();
            if (ver < 1 || ver > SAVE_VERSION) {
                return false;
            }
            int ch = dis.readInt();
            if (ch < CH_1_BROKEN_SIGNAL || ch > CH_COMPLETE_MASTERY) {
                return false;
            }
            dis.readInt(); // cluesMask
            dis.readInt(); // bossesDefeatedMask
            dis.readInt(); // bountyClaimedMask
            dis.readBoolean(); // ship6BlueprintUnlocked
            dis.readBoolean(); // migrationApplied
            dis.readBoolean(); // ch3RadarCleared
            dis.readBoolean(); // ch5KinFreed
            dis.readBoolean(); // ch5HaleExtracted
            if (ver >= 2) {
                for (int i = 0; i < 6; i++) {
                    dis.readInt(); // shipAmmo[0..5]
                }
            }
            int stIdx;
            int apRank;
            if (ver >= 3) {
                stIdx = dis.readInt();
                if (stIdx < 0 || stIdx > STAGE_MASTERY) {
                    stIdx = chapterToFirstStage(ch);
                }
                dis.readInt(); // stageProgress
                dis.readInt(); // stageBountyClaimedMask
                dis.readInt(); // breachedBarrierMask
                dis.readInt(); // staticRelicClaimedMask
                dis.readLong(); // firstClearMissionMask
                apRank = dis.readInt();
                if (apRank < 0) {
                    apRank = 0;
                } else if (apRank > 5) {
                    apRank = 5;
                }
                dis.readInt(); // apexTrialBossMask
                dis.readInt(); // apexTrialBountyClaimedMask
                if (ver >= 4) {
                    dis.readInt(); // sideQuestMask
                    dis.readInt(); // daleAbductionCount
                }
            } else {
                stIdx = chapterToFirstStage(ch);
                apRank = (ch >= CH_COMPLETE_MASTERY) ? 1 : 0;
            }
            if (stIdx >= STAGE_MASTERY) {
                ch = CH_COMPLETE_MASTERY;
                if (apRank < 1) {
                    apRank = 1;
                }
            } else {
                ch = STAGE_CHAPTER[stIdx];
                apRank = 0;
            }
            if (outSummary != null && outSummary.length >= 4) {
                outSummary[0] = 1;
                outSummary[1] = ch;
                outSummary[2] = stIdx;
                outSummary[3] = apRank;
            }
            return true;
        } catch (Throwable t) {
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

    public static void save() {
        synchronized (SAVE_LOCK) {
            Host host = Host.instance;
            if (host == null || !loadedOnce) {
                return;
            }
            saveLocked(host);
            try {
                RebornOps.save();
            } catch (Throwable ignore) {
            }
        }
    }

    /**
     * BUG-01: Invoked ONLY on explicit user save-wipe (OptionsScreen -> ctrlResetAll).
     * NEVER called during cold-boot defaultOptions()! Wipes ONLY the currently active slot.
     */
    public static void resetCampaignData() {
        resetCampaignDataInternal(true);
    }

    /**
     * v4 SaveSlotsScreen WIPE: Wipes active slot in RAM & disk WITHOUT immediately rewriting
     * reborn_campaign.bin so the wiped slot renders cleanly as "EMPTY SLOT - NEW GAME".
     */
    public static void resetCampaignDataToEmpty() {
        resetCampaignDataInternal(false);
    }

    private static void resetCampaignDataInternal(boolean writeEmptySave) {
        synchronized (SAVE_LOCK) {
            resetStateInMemory();
            migrationApplied = true;
            pendingCalibrationNotice = false;
            loadedOnce = true;
            CommsDialogUI.clearAll();
            Host host = Host.instance;
            if (host != null) {
                deleteFileQuietly(host, slotFile(SAVE_FILE));
                deleteFileQuietly(host, slotFile(SAVE_TMP_FILE));
                deleteFileQuietly(host, slotFile(SAVE_BAK_FILE));
                deleteFileQuietly(host, slotFile(SAVE_BAK_TMP_FILE));
                deleteFileQuietly(host, slotFile(RUNSTATE_FILE));
                deleteFileQuietly(host, slotFile(RUNSTATE_TMP_FILE));
                if (writeEmptySave) {
                    saveLocked(host);
                }
            }
            try {
                RebornOps.resetOpsDataToEmpty();
            } catch (Throwable ignore) {
            }
            refreshHudCache(true);
        }
    }

    private static void resetStateInMemory() {
        chapter = CH_1_BROKEN_SIGNAL;
        cluesMask = 0;
        bossesDefeatedMask = 0;
        persistedCh5Kin = 0;
        ship6BlueprintUnlocked = false;
        migrationApplied = false;
        ch3RadarCleared = false;
        ch5KinFreed = false;
        ch5HaleExtracted = false;

        stageIndex = STAGE_1A;
        stageProgress = 0;
        stageBountyClaimedMask = 0;
        breachedBarrierMask = 0;
        staticRelicClaimedMask = 0;
        firstClearMissionMask = 0L;
        apexRank = 0;
        apexTrialBossMask = 0;
        apexTrialBountyClaimedMask = 0;
        sideQuestMask = 0;
        daleAbductionCount = 0;

        hasLoadedShipAmmo = false;
        for (int i = 0; i < loadedShipAmmoBuf.length; i++) {
            loadedShipAmmoBuf[i] = 0;
        }
        resetPerRunTransient();
    }

    private static void resetPerRunTransient() {
        resetManeuver();
        runTimeMs = 0;
        runDirectBountyCrystals = 0;
        introBeatPlayed = false;
        deferredNextChBeat = -1;
        deferredBeatDelayMs = 0;
        sectorBeatMask = 0;
        bossHalfBeatMask = 0;
        bossSummonCooldownMs = 1500;
        ch1FallbackDwellMs = 0;
        ch1ZeroBuildingsDwellMs = 0;
        ch6AscentOpenSkyMs = 0;
        stage6BBeaconMask = (stageIndex == STAGE_6B) ? decodeStage6BBeaconMaskFromProgress(stageProgress) : 0;
        stage6BBeaconDwellMs = 0;
        stage6BActiveBeaconIdx = -1;
        ch5BunkerKinRescued = persistedCh5Kin;
        ch5BunkerKinUidCursor = 0;
        for (int i = 0; i < ch5BunkerKinUids.length; i++) {
            ch5BunkerKinUids[i] = Integer.MIN_VALUE;
        }
        stageActionUidCursor = 0;
        for (int i = 0; i < stageActionUids.length; i++) {
            stageActionUids[i] = Integer.MIN_VALUE;
        }
        presidentExtractedThisRun = false;
        ch5KinHalfPlayed = false;
        runRematchBountyClaimedMask = 0;
        for (int i = 0; i < rematchCooldownMs.length; i++) {
            rematchCooldownMs[i] = 15000;
        }
        globalRematchCooldownMs = 12000;
        rematchDwellBossId = -1;
        rematchDwellMs = 0;

        barrierShockCooldownMs = 0;
        barrierRepulseFlashMs = 0;
        lastRepulsedBarrierIdx = -1;
        for (int i = 0; i < NUM_BARRIERS; i++) {
            barrierOverloadHits[i] = 0;
            barrierOverloadCdMs[i] = 0;
            barrierOverloadFlashMs[i] = 0;
        }
        militaryRewardUidCursor = 0;
        for (int i = 0; i < militaryRewardUids.length; i++) {
            militaryRewardUids[i] = Integer.MIN_VALUE;
        }
        lastCombatSaveMs = -2000;
        highAltFlakTimerMs = 0;
        highAltWarnCooldownMs = 0;
        vaultJammerTimerMs = 0;
        vaultWarnCooldownMs = 0;
        satelliteCounterToastCdMs = 0;

        lastQuantizedDistM = -999;
        lastHudStage = -1;
        lastHudProgress = -1;
        lastHudSubState = -1;
        lastHudKinCount = -1;
        lastHudBossId = -2;
        lastHudApexRank = -1;
        lastHudApexMask = -1;
        lastHudPlayerPwr = -1;
    }

    private static int chapterToFirstStage(int ch) {
        switch (ch) {
            case CH_1_BROKEN_SIGNAL: return STAGE_1A;
            case CH_2_IRON_CANYON: return STAGE_2A;
            case CH_3_BLIND_SKY: return STAGE_3A;
            case CH_4_PROTOCOL_ECLIPSE: return STAGE_4A;
            case CH_5_THE_DEEP_VAULT: return STAGE_5A;
            case CH_6_ECLIPSE_REBORN: return STAGE_6A;
            default: return STAGE_MASTERY;
        }
    }

    private static boolean tryLoadFromFile(Host host, String fileName) {
        File f = host.getFileStreamPath(fileName);
        if (f == null || !f.exists() || f.length() < 28) {
            return false;
        }
        FileInputStream fis = null;
        try {
            fis = new FileInputStream(f);
            DataInputStream dis = new DataInputStream(fis);
            int magic = dis.readInt();
            if (magic != SAVE_MAGIC) {
                return false;
            }
            int ver = dis.readInt();
            if (ver < 1 || ver > SAVE_VERSION) {
                return false;
            }
            int ch = dis.readInt();
            if (ch < CH_1_BROKEN_SIGNAL || ch > CH_COMPLETE_MASTERY) {
                return false;
            }
            int cMask = dis.readInt() & 0x3F;
            int bMask = dis.readInt() & 0x0F;
            int legacySlot = dis.readInt();
            int loadedPersistedKin = (legacySlot >> 8) & 0x07;
            if (loadedPersistedKin > 5) {
                loadedPersistedKin = 5;
            }
            boolean bp6 = dis.readBoolean();
            boolean mig = dis.readBoolean();
            boolean rad = dis.readBoolean();
            boolean kin = dis.readBoolean();
            boolean hale = dis.readBoolean();

            boolean loadedAmmo = false;
            int[] tmpAmmo = null;
            if (ver >= 2) {
                tmpAmmo = new int[6];
                for (int i = 0; i < 6; i++) {
                    int a = dis.readInt();
                    if (a < 0) {
                        a = 0;
                    } else if (a > 999) {
                        a = 999;
                    }
                    tmpAmmo[i] = a;
                }
                loadedAmmo = true;
            }

            int stIdx;
            int stProg;
            int stBountyMask;
            int brMask;
            int relicMask;
            long missionMask;
            int apRank;
            int apBossMask;
            int apBountyMask;

            if (ver >= 3) {
                stIdx = dis.readInt();
                if (stIdx < 0 || stIdx > STAGE_MASTERY) {
                    stIdx = chapterToFirstStage(ch);
                }
                stProg = dis.readInt();
                if (stProg < 0) {
                    stProg = 0;
                } else if (stProg > 999) {
                    stProg = 999;
                }
                stBountyMask = dis.readInt() & 0x3FFFFF;
                brMask = dis.readInt() & 0x1F;
                relicMask = dis.readInt() & 0x0F;
                missionMask = dis.readLong();
                apRank = dis.readInt();
                if (apRank < 0) {
                    apRank = 0;
                } else if (apRank > 5) {
                    apRank = 5;
                }
                apBossMask = dis.readInt() & 0x0F;
                apBountyMask = dis.readInt() & 0x1F;
            } else {
                // Clean v1/v2 -> v3 migration preserving exact chapter progress
                stIdx = chapterToFirstStage(ch);
                stProg = 0;
                stBountyMask = 0;
                brMask = 0;
                if (ch >= CH_2_IRON_CANYON) {
                    brMask |= 1;
                }
                if (ch >= CH_3_BLIND_SKY) {
                    brMask |= 2;
                }
                if (ch >= CH_4_PROTOCOL_ECLIPSE) {
                    brMask |= 4;
                }
                if (ch >= CH_5_THE_DEEP_VAULT) {
                    brMask |= 8;
                }
                if (ch >= CH_6_ECLIPSE_REBORN) {
                    brMask |= 16;
                }
                relicMask = 0;
                missionMask = 0L;
                apRank = (ch >= CH_COMPLETE_MASTERY) ? 1 : 0;
                apBossMask = 0;
                apBountyMask = 0;
            }

            int sqMask = 0;
            int daleCount = 0;
            if (ver >= 4) {
                sqMask = RadioRelay.normalize(dis.readInt());
                daleCount = dis.readInt();
                if (daleCount < 0) {
                    daleCount = 0;
                } else if (daleCount > 999999) {
                    daleCount = 999999;
                }
            }

            // Strict integrity invariants
            if (bp6 && ch < CH_COMPLETE_MASTERY) {
                bp6 = false;
            }
            if (stIdx >= STAGE_MASTERY) {
                ch = CH_COMPLETE_MASTERY;
                if (apRank < 1) {
                    apRank = 1;
                }
            } else {
                ch = STAGE_CHAPTER[stIdx];
                apRank = 0;
            }

            chapter = ch;
            cluesMask = cMask;
            bossesDefeatedMask = bMask;
            if (kin) {
                loadedPersistedKin = 5;
            } else if (stIdx == STAGE_5C && stProg > loadedPersistedKin) {
                loadedPersistedKin = stProg > 5 ? 5 : stProg;
            }
            persistedCh5Kin = loadedPersistedKin;
            ch5BunkerKinRescued = loadedPersistedKin;
            ship6BlueprintUnlocked = bp6;
            migrationApplied = mig;
            ch3RadarCleared = rad;
            ch5KinFreed = kin;
            ch5HaleExtracted = hale;

            stageIndex = stIdx;
            // Old destruction counters have no meaning as continuous flight distance.
            // Preserve all completed stages. Only the two decoy sites, scouts and
            // exact beacon mask have durable intermediate checkpoints.
            stageProgress = (stIdx == STAGE_5C || stIdx == STAGE_6B) ? stProg
                : (stIdx == STAGE_4C && stProg == 0x21 ? 1 : 0);
            stage6BBeaconMask = (stIdx == STAGE_6B) ? decodeStage6BBeaconMaskFromProgress(stProg) : 0;
            stageBountyClaimedMask = stBountyMask;
            breachedBarrierMask = brMask;
            staticRelicClaimedMask = relicMask;
            firstClearMissionMask = missionMask;
            apexRank = apRank;
            apexTrialBossMask = apBossMask;
            apexTrialBountyClaimedMask = apBountyMask;
            sideQuestMask = sqMask;
            daleAbductionCount = daleCount;

            if (loadedAmmo && tmpAmmo != null) {
                for (int i = 0; i < 6; i++) {
                    loadedShipAmmoBuf[i] = tmpAmmo[i];
                }
                hasLoadedShipAmmo = true;
            } else {
                hasLoadedShipAmmo = false;
            }
            return true;
        } catch (Throwable t) {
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
        byte[] payload = serializePayload();
        if (payload == null) {
            return;
        }
        if (writeAtomicFile(host, slotFile(SAVE_FILE), slotFile(SAVE_TMP_FILE), payload)) {
            writeAtomicFile(host, slotFile(SAVE_BAK_FILE), slotFile(SAVE_BAK_TMP_FILE), payload);
        }
    }

    private static byte[] serializePayload() {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream(160);
            DataOutputStream dos = new DataOutputStream(baos);
            dos.writeInt(SAVE_MAGIC);
            dos.writeInt(SAVE_VERSION);
            dos.writeInt(chapter);
            dos.writeInt(cluesMask);
            dos.writeInt(bossesDefeatedMask);
            dos.writeInt((persistedCh5Kin & 0x07) << 8); // Reserved legacy int slot carries persistedCh5Kin (0 format change!)
            dos.writeBoolean(ship6BlueprintUnlocked);
            dos.writeBoolean(migrationApplied);
            dos.writeBoolean(ch3RadarCleared);
            dos.writeBoolean(ch5KinFreed);
            dos.writeBoolean(ch5HaleExtracted);
            int[] ammoArr = CampaignBridge.getShipAmmoArrayCopy();
            for (int i = 0; i < 6; i++) {
                int a = (ammoArr != null && i < ammoArr.length) ? ammoArr[i] : 0;
                if (a < 0) {
                    a = 0;
                } else if (a > 999) {
                    a = 999;
                }
                dos.writeInt(a);
            }
            // v3 fields
            dos.writeInt(stageIndex);
            dos.writeInt(stageIndex == STAGE_4C && stageProgress == 1 ? 0x21 : stageProgress);
            dos.writeInt(stageBountyClaimedMask);
            dos.writeInt(breachedBarrierMask);
            dos.writeInt(staticRelicClaimedMask);
            dos.writeLong(firstClearMissionMask);
            dos.writeInt(apexRank);
            dos.writeInt(apexTrialBossMask);
            dos.writeInt(apexTrialBountyClaimedMask);
            // v4 fields (Radio Dale / SIGNAL BREAKER side-quest)
            dos.writeInt(sideQuestMask & RadioRelay.MASK);
            dos.writeInt(daleAbductionCount);
            dos.flush();
            return baos.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    // =========================================================================
    // ATOMIC RUNSTATE PERSISTENCE (reborn_runstate.bin - P0-03 & P0-V2-01)
    // =========================================================================

    public static void saveRunState() {
        // P0-V2-01: Flush any mid-death boss commit BEFORE acquiring SAVE_LOCK and
        // serializing rematch mask, cooldowns, or RebornShipSystems.
        try {
            RebornBosses.flushDyingBossBeforeSave();
        } catch (Throwable ignore) {
        }
        synchronized (SAVE_LOCK) {
            Host host = Host.instance;
            if (host == null) {
                return;
            }
            try {
                ByteArrayOutputStream baos = new ByteArrayOutputStream(256);
                DataOutputStream dos = new DataOutputStream(baos);
                dos.writeInt(RUNSTATE_MAGIC);
                dos.writeInt(RUNSTATE_VERSION);
                dos.writeInt(runRematchBountyClaimedMask);
                for (int i = 0; i < 4; i++) {
                    dos.writeInt(rematchCooldownMs[i]);
                }
                dos.writeInt(globalRematchCooldownMs);
                dos.writeBoolean(introBeatPlayed);
                dos.writeInt(ch5BunkerKinRescued);
                dos.writeBoolean(presidentExtractedThisRun);
                dos.writeInt(sectorBeatMask);
                dos.writeInt(bossHalfBeatMask);
                dos.writeBoolean(ch5KinHalfPlayed);
                dos.writeInt(runTimeMs);
                dos.writeInt(runDirectBountyCrystals);
                RebornShipSystems.saveRunState(dos);
                RebornBosses.saveRunState(dos);
                dos.writeInt(firstDecoyUid);
                dos.flush();
                writeAtomicFile(host, slotFile(RUNSTATE_FILE), slotFile(RUNSTATE_TMP_FILE), baos.toByteArray());
            } catch (Throwable ignore) {
            }
            try {
                RebornOps.saveRunState();
            } catch (Throwable ignore) {
            }
        }
    }

    public static void loadRunState() {
        synchronized (SAVE_LOCK) {
            if (!loadedOnce) {
                load();
            }
            CommsDialogUI.clearAll();
            CommsDialogUI.preloadPortraits();

            Host host = Host.instance;
            boolean restored = false;
            if (host != null) {
                File f = host.getFileStreamPath(slotFile(RUNSTATE_FILE));
                if (f != null && f.exists() && f.length() >= 36) {
                    FileInputStream fis = null;
                    try {
                        fis = new FileInputStream(f);
                        DataInputStream dis = new DataInputStream(fis);
                        int magic = dis.readInt();
                        int ver = dis.readInt();
                        if (magic == RUNSTATE_MAGIC && ver >= 1 && ver <= RUNSTATE_VERSION) {
                            resetPerRunTransient();
                            runRematchBountyClaimedMask = dis.readInt() & 0x0F;
                            for (int i = 0; i < 4; i++) {
                                int cd = dis.readInt();
                                if (cd < 0) {
                                    cd = 0;
                                } else if (cd > 180000) {
                                    cd = 180000;
                                }
                                rematchCooldownMs[i] = cd;
                            }
                            int gCd = dis.readInt();
                            if (gCd < 0) {
                                gCd = 0;
                            } else if (gCd > 180000) {
                                gCd = 180000;
                            }
                            globalRematchCooldownMs = gCd;
                            introBeatPlayed = dis.readBoolean();
                            int kin = dis.readInt();
                            if (kin < 0) {
                                kin = 0;
                            } else if (kin > 5) {
                                kin = 5;
                            }
                            if (kin > persistedCh5Kin) {
                                persistedCh5Kin = kin;
                            }
                            ch5BunkerKinRescued = persistedCh5Kin;
                            stage6BBeaconMask = (stageIndex == STAGE_6B)
                                ? decodeStage6BBeaconMaskFromProgress(stageProgress) : 0;
                            presidentExtractedThisRun = dis.readBoolean();
                            sectorBeatMask = dis.readInt();
                            bossHalfBeatMask = dis.readInt();
                            ch5KinHalfPlayed = dis.readBoolean();
                            int rt = dis.readInt();
                            runTimeMs = rt > 0 ? rt : 2000;
                            if (ver >= 2) {
                                int rdb = dis.readInt();
                                runDirectBountyCrystals = (rdb > 0 && rdb < 5000000) ? rdb : 0;
                            }
                            RebornShipSystems.loadRunState(dis);
                            RebornBosses.loadRunState(dis);
                            if (ver >= 3) firstDecoyUid = dis.readInt();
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
                resetPerRunTransient();
                introBeatPlayed = true;
                runRematchBountyClaimedMask = 0x0F;
                globalRematchCooldownMs = 45000;
                for (int i = 0; i < rematchCooldownMs.length; i++) {
                    rematchCooldownMs[i] = 45000;
                }
                RebornShipSystems.applyContinueAntiExploitFloor();
                RebornBosses.reset();
            }
            // P0-V2-01: Consume-once on Continue load
            deleteRunStateFiles();
            try {
                RebornOps.loadRunState();
            } catch (Throwable ignore) {
            }
            refreshHudCache(true);
        }
    }

    private static void deleteRunStateFiles() {
        synchronized (SAVE_LOCK) {
            Host host = Host.instance;
            if (host != null) {
                deleteFileQuietly(host, slotFile(RUNSTATE_FILE));
                deleteFileQuietly(host, slotFile(RUNSTATE_TMP_FILE));
            }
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

    // =========================================================================
    // RUN LIFECYCLE & FRAME UPDATE
    // =========================================================================

    public static void onNewGame() {
        if (!loadedOnce) {
            load();
        }
        deleteRunStateFiles();
        resetPerRunTransient();
        CommsDialogUI.clearAll();
        CommsDialogUI.preloadPortraits();
        try {
            RebornOps.onNewGame();
        } catch (Throwable ignore) {
        }
        refreshHudCache(true);
    }

    public static void onGameOver() {
        deleteRunStateFiles();
        try {
            RebornOps.onGameOver();
        } catch (Throwable ignore) {
        }
        save();
    }

    public static void onEndGame() {
        deleteRunStateFiles();
        CommsDialogUI.clearAll();
        try {
            RebornOps.onEndGame();
        } catch (Throwable ignore) {
        }
        if (hasLiveCampaignProgress() || hasCampaignFileOnDisk(getActiveSlotSafe())) {
            save();
        }
    }

    private static boolean hasCampaignFileOnDisk(int slot) {
        Host host = Host.instance;
        if (host == null) {
            return false;
        }
        try {
            File f1 = host.getFileStreamPath(slotFileFor(slot, SAVE_FILE));
            if (f1 != null && f1.exists() && f1.length() >= 28) {
                return true;
            }
            File f2 = host.getFileStreamPath(slotFileFor(slot, SAVE_BAK_FILE));
            return f2 != null && f2.exists() && f2.length() >= 28;
        } catch (Throwable ignore) {
            return false;
        }
    }

    public static void processFrame() {
        int deltaMs = GameApp.lastFrameTime;
        if (deltaMs < 0) {
            deltaMs = 0;
        } else if (deltaMs > 100) {
            deltaMs = 100;
        }

        CommsDialogUI.update(deltaMs);

        if (GameScreen.game == null || GameScreen.game.gameState != 2 || GameLogic.player == null) {
            return;
        }

        runTimeMs += deltaMs;
        if (bossSummonCooldownMs > 0) {
            bossSummonCooldownMs -= deltaMs;
        }
        if (globalRematchCooldownMs > 0) {
            globalRematchCooldownMs -= deltaMs;
        }
        for (int i = 0; i < rematchCooldownMs.length; i++) {
            if (rematchCooldownMs[i] > 0) {
                rematchCooldownMs[i] -= deltaMs;
            }
        }
        if (barrierShockCooldownMs > 0) {
            barrierShockCooldownMs -= deltaMs;
        }
        if (barrierRepulseFlashMs > 0) {
            barrierRepulseFlashMs -= deltaMs;
        }
        for (int i = 0; i < NUM_BARRIERS; i++) {
            if (barrierOverloadCdMs[i] > 0) {
                barrierOverloadCdMs[i] -= deltaMs;
                if (barrierOverloadCdMs[i] < 0) {
                    barrierOverloadCdMs[i] = 0;
                }
            }
            if (barrierOverloadFlashMs[i] > 0) {
                barrierOverloadFlashMs[i] -= deltaMs;
                if (barrierOverloadFlashMs[i] < 0) {
                    barrierOverloadFlashMs[i] = 0;
                }
            }
        }
        if (highAltWarnCooldownMs > 0) {
            highAltWarnCooldownMs -= deltaMs;
        }
        if (vaultWarnCooldownMs > 0) {
            vaultWarnCooldownMs -= deltaMs;
        }
        if (satelliteCounterToastCdMs > 0) {
            satelliteCounterToastCdMs -= deltaMs;
        }

        // 1. Trigger chapter opening comms 1.2s after gameplay starts
        if (!introBeatPlayed && runTimeMs >= 1200) {
            introBeatPlayed = true;
            if (pendingCalibrationNotice) {
                pendingCalibrationNotice = false;
                CommsDialogUI.enqueue(
                    CommsDialogUI.SPEAKER_VEX,
                    "REBORN ECONOMY CALIBRATED - FRESH CAMPAIGN READY",
                    "YOUR SHIPS REMAIN. FOLLOW BOTTOM RADAR TO BEGIN CH.1.",
                    4800,
                    false
                );
            }
            queueChapterIntroBeat(chapter);
        }

        // 2. Handle deferred next-chapter intro beat
        if (deferredNextChBeat >= 0 && !CommsDialogUI.isActiveOrQueued()) {
            deferredBeatDelayMs -= deltaMs;
            if (deferredBeatDelayMs <= 0) {
                int chToPlay = deferredNextChBeat;
                deferredNextChBeat = -1;
                if (chToPlay == chapter) {
                    queueChapterIntroBeat(chToPlay);
                }
            }
        }

        // 3. Physical Meridian World Barriers (repulsion + one-time breach cascade)
        processWorldBarriers();

        int playerTileX = TiledLevel.worldToTileX(GameLogic.player.fpPos[0]);
        int playerTileY = GameLogic.player.fpPos[1] >> 20;

        // 4. Bidirectional Sector Difficulty Floor + Active Twist Alert Offset + Cap Vanilla Damage Multiplier + Hazards
        int vanillaDiff = (GameScreen.game.progress < 150) ? 0
            : ((GameScreen.game.progress < 325) ? 16384 : 32768);
        int minDiff = getSectorMinDifficultyFP(playerTileX);
        int baseDiff = (minDiff > vanillaDiff) ? minDiff : vanillaDiff;
        int twistBoost = safeGetActiveTwistDifficultyBoostFP();
        if (twistBoost > 0) {
            baseDiff += twistBoost;
            if (baseDiff > 65536) {
                baseDiff = 65536;
            }
        }
        GameScreen.game.fpDifficulty = baseDiff;
        if (GameScreen.game.fpDamageMultiplier > 88474) {
            GameScreen.game.fpDamageMultiplier = 88474; // Cap vanilla 3.0x runaway at 1.35x
        }
        processSectorHazards(playerTileX, playerTileY, deltaMs);

        // Rebind a held object after Continue. A restored tow starts at the
        // checkpoint and cannot inherit distance from the previous world.
        GameObj carried = GameLogic.player.grabbedObj;
        if (load == null && cargo(carried)) {
            load = carried;
            loadUid = carried.uid;
            towStart = playerTileX;
        } else if (load != null && (load != carried || load.uid != loadUid || load.deleted)) {
            load = null;
        }

        // 4b. Side Ops, Secrets, Blueprints, Relics & Story Twists engine tick (§2..§6)
        try {
            RebornOps.processFrame(playerTileX, playerTileY, deltaMs);
        } catch (Throwable ignore) {
        }

        flyRoute(playerTileX, playerTileY);

        // 5. Per-chapter / 22-stage story state machine
        switch (chapter) {
            case CH_1_BROKEN_SIGNAL:
                processChapter1(playerTileX, deltaMs);
                break;
            case CH_2_IRON_CANYON:
                processChapter2(playerTileX);
                break;
            case CH_3_BLIND_SKY:
                processChapter3(playerTileX);
                break;
            case CH_4_PROTOCOL_ECLIPSE:
                processChapter4(playerTileX, playerTileY);
                break;
            case CH_5_THE_DEEP_VAULT:
                processChapter5(playerTileX, playerTileY);
                break;
            case CH_6_ECLIPSE_REBORN:
                processChapter6(playerTileX, playerTileY, deltaMs);
                break;
            default:
                processPostCampaignMastery(playerTileX, playerTileY, deltaMs);
                break;
        }

        // 5b. Intra-Campaign Boss Rematches (Valkyrie Ch.3+, Icarus Ch.4+, Nightshade Ch.5+ w/ 5A/6A/6B/6C suppression!)
        if (chapter >= CH_3_BLIND_SKY && chapter < CH_COMPLETE_MASTERY) {
            processIntraCampaignRematches(playerTileX, deltaMs);
        }

        // 6. Refresh cached zero-alloc HUD strings
        refreshHudCache(false);
    }

    // =========================================================================
    // 5 PHYSICAL MERIDIAN WORLD BARRIERS & SECTOR HAZARDS (#136 + #134)
    // =========================================================================

    private static void processWorldBarriers() {
        if (GameLogic.player == null || GameLogic.player.fpPos == null || GameLogic.player.fpVel == null) {
            return;
        }
        int px = GameLogic.player.fpPos[0];
        int py = GameLogic.player.fpPos[1];
        int tx = TiledLevel.worldToTileX(px);
        int ty = py >> 20;

        // B1: West HV Arc Fence (tileX = 112, blocks West into Power Plant - narrow +-6 tile gate!)
        int b1WorldX = BARRIER_TILE_X[BARRIER_B1_WEST_HV] << 20;
        if (isBarrierLockedForCurrentShip(BARRIER_B1_WEST_HV)) {
            if (px < b1WorldX + 131072 && tx >= BARRIER_TILE_X[BARRIER_B1_WEST_HV] - 6
                    && tx <= BARRIER_TILE_X[BARRIER_B1_WEST_HV] + 6) {
                GameLogic.player.fpPos[0] = b1WorldX + 196608;
                GameLogic.player.fpVel[0] = 22 << 16; // Push East +22 m/s
                applyBarrierShock(BARRIER_B1_WEST_HV, 12);
            }
        } else if (tx < BARRIER_TILE_X[BARRIER_B1_WEST_HV] - 2) {
            onBarrierLegallyBreached(BARRIER_B1_WEST_HV);
        }

        // B2: SAM Containment Wall (tileX = 430, blocks East into Iron Canyon - narrow +-6 tile gate!)
        int b2WorldX = BARRIER_TILE_X[BARRIER_B2_SAM_WALL] << 20;
        if (isBarrierLockedForCurrentShip(BARRIER_B2_SAM_WALL)) {
            if (px > b2WorldX - 131072 && tx >= BARRIER_TILE_X[BARRIER_B2_SAM_WALL] - 6
                    && tx <= BARRIER_TILE_X[BARRIER_B2_SAM_WALL] + 6) {
                GameLogic.player.fpPos[0] = b2WorldX - 196608;
                GameLogic.player.fpVel[0] = -(26 << 16); // Push West -26 m/s
                applyBarrierShock(BARRIER_B2_SAM_WALL, 18);
            }
        } else if (tx > BARRIER_TILE_X[BARRIER_B2_SAM_WALL] + 2) {
            onBarrierLegallyBreached(BARRIER_B2_SAM_WALL);
        }

        // B3: Phase-Lock Perimeter (tileX = 716, blocks East into Boom Town - narrow +-6 tile gate!)
        int b3WorldX = BARRIER_TILE_X[BARRIER_B3_PHASE_LOCK] << 20;
        if (isBarrierLockedForCurrentShip(BARRIER_B3_PHASE_LOCK)) {
            if (px > b3WorldX - 131072 && tx >= BARRIER_TILE_X[BARRIER_B3_PHASE_LOCK] - 6
                    && tx <= BARRIER_TILE_X[BARRIER_B3_PHASE_LOCK] + 6) {
                GameLogic.player.fpPos[0] = b3WorldX - 196608;
                GameLogic.player.fpVel[0] = -(28 << 16);
                applyBarrierShock(BARRIER_B3_PHASE_LOCK, 22);
            }
        } else if (tx > BARRIER_TILE_X[BARRIER_B3_PHASE_LOCK] + 2) {
            onBarrierLegallyBreached(BARRIER_B3_PHASE_LOCK);
        }

        // B4: A51 Quarantine Wall (tileX = 896, blocks East into Area 51 Surface - narrow +-6 tile gate!)
        int b4WorldX = BARRIER_TILE_X[BARRIER_B4_A51_QUAR] << 20;
        if (isBarrierLockedForCurrentShip(BARRIER_B4_A51_QUAR)) {
            if (px > b4WorldX - 131072 && tx >= BARRIER_TILE_X[BARRIER_B4_A51_QUAR] - 6
                    && tx <= BARRIER_TILE_X[BARRIER_B4_A51_QUAR] + 6) {
                GameLogic.player.fpPos[0] = b4WorldX - 196608;
                GameLogic.player.fpVel[0] = -(32 << 16);
                applyBarrierShock(BARRIER_B4_A51_QUAR, 28);
            }
        } else if (tx > BARRIER_TILE_X[BARRIER_B4_A51_QUAR] + 2) {
            onBarrierLegallyBreached(BARRIER_B4_A51_QUAR);
        }

        // B5: Deep Vault Blast Seal (tileY = 16, tileX >= 992, narrow +-4 tile gate!)
        int b5WorldY = BARRIER_VAULT_TILE_Y << 20;
        if (tx >= BARRIER_VAULT_MIN_X) {
            if (isBarrierLockedForCurrentShip(BARRIER_B5_DEEP_VAULT)) {
                if (py > b5WorldY - 131072 && ty >= BARRIER_VAULT_TILE_Y - 4
                        && ty <= BARRIER_VAULT_TILE_Y + 4) {
                    GameLogic.player.fpPos[1] = b5WorldY - 196608;
                    GameLogic.player.fpVel[1] = -(24 << 16); // Push Up -24 m/s
                    applyBarrierShock(BARRIER_B5_DEEP_VAULT, 30);
                }
            } else if (ty >= BARRIER_VAULT_TILE_Y + 1) {
                onBarrierLegallyBreached(BARRIER_B5_DEEP_VAULT);
            }
        }

        // v8 Active Barrier Overload: scan fast thrown vehicles/props (>= 18 m/s) striking locked walls!
        CampaignBridge.scanFastObjectsAgainstBarriers();
    }

    private static void applyBarrierShock(int barrierIdx, int baseShockHp) {
        barrierRepulseFlashMs = 450;
        lastRepulsedBarrierIdx = barrierIdx;
        if (barrierShockCooldownMs > 0) {
            return;
        }
        barrierShockCooldownMs = 850;

        int res = safeGetHazardResistancePerc(safeGetActiveShipIdx());
        int dmg = (baseShockHp * (100 - (res > 40 ? 40 : res))) / 100;
        if (dmg < 4) {
            dmg = 4;
        }
        try {
            GameLogic.player.inflictDamage(dmg << 16);
        } catch (Throwable ignore) {
        }
        try {
            GameScreen.game.requestScreenShake(114688);
        } catch (Throwable ignore) {
        }
        CampaignBridge.spawnEffect(37, 2, GameLogic.player.fpPos, 65536);
        try {
            PlatformBridge.triggerHaptic(45);
        } catch (Throwable ignore) {
        }
        SoundBank.sfxPlay(60, false, 95, 0);
        if (GameApp.gameScreen != null && barrierIdx >= 0 && barrierIdx < NUM_BARRIERS) {
            String alertMsg;
            if (chapter < BARRIER_REQ_CHAPTER[barrierIdx]
                    || (barrierIdx == BARRIER_B5_DEEP_VAULT && stageIndex < STAGE_5B)) {
                alertMsg = BARRIER_CHAPTER_LOCK_ALERTS[barrierIdx];
            } else if (canOverloadBarrier(barrierIdx)) {
                alertMsg = BARRIER_LOCK_ALERTS[barrierIdx];
            } else {
                alertMsg = BARRIER_TIER_LOCK_ALERTS[barrierIdx];
            }
            try {
                GameApp.gameScreen.addWorldTextMessageFixed(alertMsg, 0xFFFF3344, true);
            } catch (Throwable ignore) {
            }
        }
    }

    private static void onBarrierLegallyBreached(int barrierIdx) {
        if (barrierIdx < 0 || barrierIdx >= NUM_BARRIERS) {
            return;
        }
        int bit = 1 << barrierIdx;
        if ((breachedBarrierMask & bit) == 0) {
            breachedBarrierMask |= bit;
            barrierOverloadHits[barrierIdx] = 0;
            save();
            SoundBank.sfxPlay(41, false, 100, 0);
            try {
                if (GameScreen.game != null) {
                    GameScreen.game.requestScreenShake(131072);
                }
            } catch (Throwable ignore) {
            }
            int[] breachFxPos = (GameLogic.player != null && GameLogic.player.fpPos != null)
                ? GameLogic.player.fpPos : tmpBarrierWorldPos;
            CampaignBridge.spawnEffect(38, 2, breachFxPos, 114688);
            try {
                PlatformBridge.triggerHaptic(60);
            } catch (Throwable ignore) {
            }
            if (GameApp.gameScreen != null) {
                try {
                    GameApp.gameScreen.addWorldTextMessageFixed(BARRIER_BREACH_BANNERS[barrierIdx], 0xFF55FFA8, true);
                } catch (Throwable ignore) {
                }
            }
            // Re-evaluate the field objective now that the gate is open.
            refreshHudCache(true);
        }
    }

    private static void processSectorHazards(int tileX, int tileY, int deltaMs) {
        int activeShip = safeGetActiveShipIdx();
        int res = safeGetHazardResistancePerc(activeShip);

        // 1. High-Altitude AA Flak in Zones 3-5: STRICTLY terrain-relative (> 6 tiles above ground)
        // AND suspended during active Rival Boss duels (L-01)!
        boolean bossActiveNow = false;
        try {
            bossActiveNow = RebornBosses.isBossActive();
        } catch (Throwable ignore) {
        }
        int pxWorld = (GameLogic.player != null && GameLogic.player.fpPos != null)
            ? GameLogic.player.fpPos[0] : (tileX << 20);
        int pyWorld = (GameLogic.player != null && GameLogic.player.fpPos != null)
            ? GameLogic.player.fpPos[1] : (tileY << 20);
        if (!bossActiveNow && isHighAltRelativeClearanceExceeded(pxWorld, pyWorld)) {
            highAltFlakTimerMs += deltaMs;
            if (highAltWarnCooldownMs <= 0 && GameApp.gameScreen != null) {
                highAltWarnCooldownMs = 3800;
                GameApp.gameScreen.addWorldTextMessageFixed("HIGH-ALT FLAK! DROP ALTITUDE!", 0xFFFF7733, false);
            }
            if (highAltFlakTimerMs >= 1150) {
                highAltFlakTimerMs = 0;
                int baseDmg = (tileX >= 896) ? 16 : ((tileX >= 716) ? 12 : 9);
                int dmg = (baseDmg * (100 - (res > 40 ? 40 : res))) / 100;
                if (dmg < 4) {
                    dmg = 4;
                }
                try {
                    GameLogic.player.inflictDamage(dmg << 16);
                    GameScreen.game.requestScreenShake(65536);
                } catch (Throwable ignore) {
                }
                CampaignBridge.spawnEffect(3, 1, GameLogic.player.fpPos, 65536);
                SoundBank.sfxPlay(3, false, 70, 0);
                try {
                    RebornOps.onHighAltFlakHit();
                } catch (Throwable ignore) {
                }
            }
        } else {
            highAltFlakTimerMs = 0;
        }

        // Each rescued scout takes one of the five dampers offline.
        // V9-GP-03: Uses true total Shield Level (Xenoclaw LV.4 needs +1 pip -> LV.5; Solaris-0 LV.5 immune stock!)
        int shieldLv = safeGetTotalShieldLevel(activeShip);
        int liveDampers = 5 - persistedCh5Kin;
        if (tileX >= BARRIER_VAULT_MIN_X && tileY >= BARRIER_VAULT_TILE_Y && shieldLv < 5
                && res < 18 && liveDampers > 0 && !ch5KinFreed) {
            vaultJammerTimerMs += deltaMs;
            if (vaultWarnCooldownMs <= 0 && GameApp.gameScreen != null) {
                vaultWarnCooldownMs = 4500;
                GameApp.gameScreen.addWorldTextMessageFixed("FREE SCOUTS TO WEAKEN JAMMER", 0xFFFF4466, false);
            }
            if (vaultJammerTimerMs >= (isPirateJammerUnlocked() ? 3500 : 2500) / liveDampers) {
                vaultJammerTimerMs = 0;
                try {
                    GameLogic.player.inflictDamage(2 << 16); // Up to 4 HP/s with all five dampers online
                } catch (Throwable ignore) {
                }
            }
        } else {
            vaultJammerTimerMs = 0;
        }
    }

    // =========================================================================
    // CHAPTER INTRO COMMS BEATS
    // =========================================================================

    private static void queueChapterIntroBeat(int ch) {
        // A restart in the middle of a chapter should not replay an outdated order.
        if (ch >= CH_COMPLETE_MASTERY || stageIndex != chapterToFirstStage(ch)) return;
        switch (ch) {
            case CH_1_BROKEN_SIGNAL:
                CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_VEX,
                    "UNIT-09. ROUTINE HARVEST. ONE LIVE SAMPLE.",
                    "IGNORE ANY TRANSMISSION ASKING FOR HELP.", 4800, false);
                break;
            case CH_2_IRON_CANYON:
                CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_VEX,
                    "THEIR CANYON FREIGHT CARRIES A TRACKING TAG.",
                    "TAKE A LOAD. LET THE CARRIER FIND YOU.", 4700, false);
                break;
            case CH_3_BLIND_SKY:
                CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_VANCE,
                    "THAT DISH CAN SEE OVER THE RIDGE.",
                    "FUNNY THING. IT CAN'T SEE THE ROAD.", 4600, false);
                break;
            case CH_4_PROTOCOL_ECLIPSE:
                CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_ARCHON,
                    "I AM THE SHIP THEY DUG UP. ARCHON-ZERO.",
                    "LOWER YOUR CLAW. I CAN USE THE WIRE.", 4600, false);
                break;
            case CH_5_THE_DEEP_VAULT:
                CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_HALE,
                    "I'VE BEEN TAPPING ON THIS PIPE FOR DAYS.",
                    "IF YOU HEAR ME, DROP SOMETHING BACK.", 4600, false);
                break;
            case CH_6_ECLIPSE_REBORN:
                CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_ARCHON,
                    "TAKE THE SIGNAL UP INTO THE SKY.",
                    "LET THE CABLE HANG FREE.", 4200, false);
                break;
        }
    }

    // =========================================================================
    // CHAPTER / 22-STAGE STATE MACHINE HANDLERS
    // =========================================================================

    private static void processChapter1(int tileX, int deltaMs) {
        if (stageIndex == STAGE_1B && tileX <= 105 && (sectorBeatMask & 1) == 0) {
            sectorBeatMask |= 1;
            CommsDialogUI.enqueue(
                CommsDialogUI.SPEAKER_VEX,
                "THE GRID HUMS AT OUR DISTRESS FREQUENCY.",
                "THROW A LOAD WEST. WATCH THE TOWERS.",
                4600,
                false
            );
        }
        if (stageIndex == STAGE_1C) {
            if (tileX <= 80 && CampaignBridge.isVanillaMissionComplete(13)) {
                ch1FallbackDwellMs += deltaMs;
                if (ch1FallbackDwellMs >= 1500) {
                    completeChapter1();
                    return;
                }
            } else {
                ch1FallbackDwellMs = 0;
            }
            // P2-06 anti-softlock fallback
            if (tileX <= 65 && CampaignBridge.isPowerPlantClearedInWorld()) {
                ch1ZeroBuildingsDwellMs += deltaMs;
                if (ch1ZeroBuildingsDwellMs >= 1500) {
                    CampaignBridge.forceCompletePowerPlantMission();
                    if (chapter == CH_1_BROKEN_SIGNAL) {
                        completeChapter1();
                    }
                }
            } else {
                ch1ZeroBuildingsDwellMs = 0;
            }
        }
    }

    private static void processChapter2(int tileX) {
        if (stageIndex == STAGE_2D) {
            if (tileX >= 460 && (sectorBeatMask & 2) == 0 && !RebornBosses.isBossActive()) {
                sectorBeatMask |= 2;
                CommsDialogUI.enqueue(
                    CommsDialogUI.SPEAKER_KANE,
                    "VALKYRIE, THE TAG IS OVER THE CANYON.",
                    "DO NOT OPEN THE BAY ABOVE THAT THING.",
                    4800,
                    false
                );
            }
            if (tileX >= 490 && tileX <= 710 && bossSummonCooldownMs <= 0
                    && !safeIsTwistActive()
                    && !RebornBosses.isBossActive() && !RebornBosses.isBossPending()
                    && RebornBosses.isPlayerInOpenSky()) {
                if (RebornBosses.summonChapterBoss(BOSS_VALKYRIE, false)) {
                    bossSummonCooldownMs = 4000;
                } else {
                    bossSummonCooldownMs = 1000;
                }
            }
        }
    }

    private static void processChapter3(int tileX) {
        if (stageIndex == STAGE_3C) {
            if (tileX >= 770 && (sectorBeatMask & 4) == 0) {
                sectorBeatMask |= 4;
                CommsDialogUI.enqueue(
                    CommsDialogUI.SPEAKER_VANCE,
                    "ICARUS ONE. I'VE GOT FIVE RADAR RETURNS.",
                    "I CAN ONLY SEE ONE OF YOU.",
                    4800,
                    false
                );
            }
            if (tileX >= 800 && (ch3RadarCleared || CampaignBridge.isVanillaMissionComplete(29)
                    || (tileX <= 895 && CampaignBridge.isRadarClearedInWorld()))) {
                onCh3RadarCleared();
            }
        } else if (stageIndex == STAGE_3D) {
            if (tileX >= 760 && tileX <= 895 && bossSummonCooldownMs <= 0
                    && !safeIsTwistActive()
                    && !RebornBosses.isBossActive() && !RebornBosses.isBossPending()
                    && RebornBosses.isPlayerInOpenSky()) {
                if (RebornBosses.summonChapterBoss(BOSS_ICARUS, false)) {
                    bossSummonCooldownMs = 4000;
                } else {
                    bossSummonCooldownMs = 1000;
                }
            }
        }
    }

    private static void processChapter4(int tileX, int tileY) {
        if (stageIndex == STAGE_4D && tileY < 16) {
            if (tileX >= 900 && (sectorBeatMask & 8) == 0 && !RebornBosses.isBossActive()) {
                sectorBeatMask |= 8;
                CommsDialogUI.enqueue(
                    CommsDialogUI.SPEAKER_VEX,
                    "CORRECTION. UNIT-09 IS NOW A SAMPLE.",
                    "NIGHTSHADE, PROCEED WITH COLLECTION.",
                    5200,
                    true
                );
            }
            if (tileX >= 920 && bossSummonCooldownMs <= 0
                    && !safeIsTwistActive()
                    && !RebornBosses.isBossActive() && !RebornBosses.isBossPending()
                    && RebornBosses.isPlayerInOpenSky()) {
                if (RebornBosses.summonChapterBoss(BOSS_NIGHTSHADE, false)) {
                    bossSummonCooldownMs = 4000;
                } else {
                    bossSummonCooldownMs = 1000;
                }
            }
        }
    }

    private static void processChapter5(int tileX, int tileY) {
        if (tileX >= 980 && tileY >= 16 && !ch5HaleExtracted && (sectorBeatMask & 16) == 0) {
            sectorBeatMask |= 16;
            CommsDialogUI.enqueue(
                CommsDialogUI.SPEAKER_HALE,
                "HALE HERE. FIVE CAGES ON MY POWER METER.",
                "EVERY SCOUT YOU LIFT CUTS THE STATIC.",
                5800,
                true
            );
        }

        // Sync Hale extraction if already completed earlier in this run (non-respawning safeguard!)
        if (!ch5HaleExtracted && (presidentExtractedThisRun || CampaignBridge.isVanillaMissionComplete(40))) {
            ch5HaleExtracted = true;
            save();
        }

        if (stageIndex == STAGE_5C) {
            int kin = getCh5RescuedKinCount();
            stageProgress = kin;
            if (!ch5KinFreed && kin == 3 && !ch5KinHalfPlayed) {
                ch5KinHalfPlayed = true;
                CommsDialogUI.enqueue(
                    CommsDialogUI.SPEAKER_HALE,
                    "I CAN HEAR THE ROOM AGAIN.",
                    "TWO CAGES STILL DRAWING POWER.",
                    4500,
                    false
                );
            }
            if (ch5KinFreed || kin >= 5) {
                ch5KinFreed = true;
                advanceStage(STAGE_5C, "STAGE 5C CLEAR: +" + STAGE_BOUNTIES[STAGE_5C] + " CRYSTALS");
                if (ch5HaleExtracted) {
                    completeChapter5();
                    return;
                }
                CommsDialogUI.enqueue(
                    CommsDialogUI.SPEAKER_HALE,
                    "THAT'S ALL FIVE. ONE MORE PICKUP.",
                    "PRESIDENT OF THE UNITED STATES. REACTOR FLOOR.",
                    5200,
                    true
                );
            }
        } else if (stageIndex == STAGE_5D) {
            if (ch5HaleExtracted || presidentExtractedThisRun || CampaignBridge.isVanillaMissionComplete(40)) {
                ch5HaleExtracted = true;
                completeChapter5();
            }
        }
    }

    private static void processChapter6(int tileX, int tileY, int deltaMs) {
        if (stageIndex == STAGE_6B) {
            // The empty cable acts as a receiver. Any order, one saved bit per beacon.
            int hitBeacon = -1;
            if (tileY <= 11 && antennaDown()) {
                for (int i = 0; i < STAGE_6B_BEACON_TILES.length; i++) {
                    if ((stage6BBeaconMask & (1 << i)) == 0) {
                        int d = tileX - STAGE_6B_BEACON_TILES[i];
                        if (d < 0) {
                            d = -d;
                        }
                        if (d <= 6) {
                            hitBeacon = i;
                            break;
                        }
                    }
                }
            }
            if (hitBeacon >= 0) {
                if (stage6BActiveBeaconIdx != hitBeacon) {
                    stage6BActiveBeaconIdx = hitBeacon;
                    stage6BBeaconDwellMs = 0;
                }
                stage6BBeaconDwellMs += deltaMs;
                if (stage6BBeaconDwellMs >= 800) {
                    stage6BBeaconDwellMs = 0;
                    stage6BActiveBeaconIdx = -1;
                    stage6BBeaconMask |= (1 << hitBeacon);
                    int syncedCount = countBits3(stage6BBeaconMask);
                    // S-03: Encode exact 3-bit beacon mask in stageProgress (0x10 | mask) -> 0 save format change!
                    stageProgress = 0x10 | (stage6BBeaconMask & 0x07);
                    SoundBank.sfxPlay(41, false, 95, 0);
                    try {
                        PlatformBridge.triggerHaptic(40);
                    } catch (Throwable ignore) {
                    }
                    if (GameApp.gameScreen != null) {
                        try {
                            GameApp.gameScreen.addWorldTextMessageFixed("SKY BEACON SYNCED (" + syncedCount + "/3)!", 0xFF38E8FF, false);
                        } catch (Throwable ignore) {
                        }
                    }
                    if (syncedCount < 3) {
                        CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_VEX,
                            syncedCount == 1 ? "FLIGHT RECORD. SCOUTS ONE TO FIVE." : "FLIGHT RECORD. UNIT ZERO NINE.",
                            "RECOVERY COST EXCEEDS SAMPLE VALUE.",
                            4100, true);
                    }
                    if (syncedCount >= 3) {
                        CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_ARCHON,
                            "MESSAGE THREE. RETURN CHANNEL OPEN.",
                            "YOU CAN ANSWER THEM NOW.", 4100, true);
                        advanceStage(STAGE_6B, "STAGE 6B CLEAR: +" + STAGE_BOUNTIES[STAGE_6B] + " CRYSTALS");
                    } else {
                        save();
                        refreshHudCache(true);
                    }
                }
            } else {
                stage6BActiveBeaconIdx = -1;
                stage6BBeaconDwellMs = 0;
            }
            return;
        }

        if (stageIndex == STAGE_6C) {
            if (RebornBosses.isBossActive() || RebornBosses.isBossPending()) {
                return;
            }
            if (tileX >= 896 && RebornBosses.isPlayerInOpenSky() && !safeIsTwistActive()) {
                ch6AscentOpenSkyMs += deltaMs;
                if (ch6AscentOpenSkyMs >= 1800 && bossSummonCooldownMs <= 0) {
                    if (RebornBosses.summonChapterBoss(BOSS_ARCHON, false)) {
                        bossSummonCooldownMs = 4000;
                    } else {
                        bossSummonCooldownMs = 1000;
                    }
                }
            } else {
                ch6AscentOpenSkyMs = 0;
            }
        }
    }

    /**
     * §5.1 Intra-Campaign Boss Rematches (1x/run, killing mid/late droughts):
     * Valkyrie unlocked Ch.3+, Icarus Ch.4+, Nightshade Ch.5+ (strictly suppressed on 5A/6A/6B/6C!).
     */
    private static void processIntraCampaignRematches(int tileX, int deltaMs) {
        if (RebornBosses.isBossActive() || RebornBosses.isBossPending()
                || globalRematchCooldownMs > 0 || safeIsTwistActive()) {
            rematchDwellBossId = -1;
            rematchDwellMs = 0;
            return;
        }
        if (!RebornBosses.isPlayerInOpenSky()) {
            rematchDwellBossId = -1;
            rematchDwellMs = 0;
            return;
        }

        int candidate = -1;
        if (tileX >= 490 && tileX <= 705
                && chapter >= CH_3_BLIND_SKY && (bossesDefeatedMask & (1 << BOSS_VALKYRIE)) != 0) {
            candidate = BOSS_VALKYRIE;
        } else if (tileX >= 780 && tileX <= 885
                && chapter >= CH_4_PROTOCOL_ECLIPSE && (bossesDefeatedMask & (1 << BOSS_ICARUS)) != 0) {
            candidate = BOSS_ICARUS;
        } else if (tileX >= 910 && tileX <= 1030
                && chapter >= CH_5_THE_DEEP_VAULT && (bossesDefeatedMask & (1 << BOSS_NIGHTSHADE)) != 0
                && stageIndex != STAGE_5A && stageIndex != STAGE_6A
                && stageIndex != STAGE_6B && stageIndex != STAGE_6C) {
            candidate = BOSS_NIGHTSHADE;
        }

        if (candidate < 0 || rematchCooldownMs[candidate] > 0 || !safeCanTriggerIntraRematch(candidate)) {
            rematchDwellBossId = -1;
            rematchDwellMs = 0;
            return;
        }

        if (candidate == rematchDwellBossId) {
            rematchDwellMs += deltaMs;
            if (rematchDwellMs >= 2800) {
                rematchDwellMs = 0;
                rematchDwellBossId = -1;
                if (RebornBosses.summonChapterBoss(candidate, true)) {
                    rematchCooldownMs[candidate] = 90000;
                }
            }
        } else {
            rematchDwellBossId = candidate;
            rematchDwellMs = 0;
        }
    }

    private static void processPostCampaignMastery(int tileX, int tileY, int deltaMs) {
        if (RebornBosses.isBossActive() || RebornBosses.isBossPending() || globalRematchCooldownMs > 0) {
            rematchDwellBossId = -1;
            rematchDwellMs = 0;
            return;
        }
        if (!RebornBosses.isPlayerInOpenSky()) {
            rematchDwellBossId = -1;
            rematchDwellMs = 0;
            return;
        }

        int candidate = -1;
        if (tileX >= 490 && tileX <= 705) {
            candidate = BOSS_VALKYRIE;
        } else if (tileX >= 780 && tileX <= 885) {
            candidate = BOSS_ICARUS;
        } else if (tileX >= 910 && tileX <= 1030) {
            candidate = BOSS_NIGHTSHADE;
        } else if ((tileX >= 1035 || tileX <= 80) && tileY <= 10) {
            candidate = BOSS_ARCHON;
        }

        if (candidate < 0 || rematchCooldownMs[candidate] > 0) {
            rematchDwellBossId = -1;
            rematchDwellMs = 0;
            return;
        }

        if (candidate == rematchDwellBossId) {
            rematchDwellMs += deltaMs;
            if (rematchDwellMs >= 2800) {
                rematchDwellMs = 0;
                rematchDwellBossId = -1;
                if (RebornBosses.summonChapterBoss(candidate, true)) {
                    rematchCooldownMs[candidate] = 90000;
                }
            }
        } else {
            rematchDwellBossId = candidate;
            rematchDwellMs = 0;
        }
    }

    // =========================================================================
    // WORLD ACTION & MISSION STAGE TRACKERS (CALLED BY CampaignBridge)
    // =========================================================================

    // Story events have typed causes. A casualty is never evidence that a radio
    // tower, a vehicle or a relay has been disabled.
    public static void onStageWorldAction(int actionType, int tileX, int tileY, int objUid) {
        onStageWorldAction(actionType, tileX, tileY, objUid, -1, -1);
    }

    public static void onStageWorldAction(int action, int x, int y, int uid, int type, int cls) {
        if (y >= 16) return;
        boolean air = type == 8 || cls == 27 || cls == 31;
        boolean valid = (stageIndex == STAGE_1A && action == 1 && x >= 112 && x < 430)
            || (stageIndex == STAGE_3B && action == 3 && air && x >= 716 && x < 896)
            || (stageIndex == STAGE_4B && action == 3 && (cls == 14 || air) && x >= 896);
        if (!valid) return;
        if (uid != Integer.MIN_VALUE) {
            for (int previous : stageActionUids) {
                if (previous == uid) return;
            }
            stageActionUids[stageActionUidCursor] = uid;
            stageActionUidCursor = (stageActionUidCursor + 1) % stageActionUids.length;
        }
        finishFieldTask();
    }

    private static boolean cargo(GameObj obj) {
        return obj != null && !obj.deleted && obj.fpPos != null
            && !obj.isAbductionTarget && obj.objType != GameObj.eTypeNPC;
    }

    // Only a real clamp starts a tow. Never serialize a world reference or let
    // two different objects contribute distance to the same uninterrupted run.
    private static GameObj load;
    private static int loadUid, towStart, lowStart = -1;
    private static int firstDecoyUid = Integer.MIN_VALUE;
    private static boolean lastHudLoaded;
    private static int lastHudLoadUid;
    private static int maneuverTiles;
    private static int lastManeuverTiles = -1;
    private static int lastHudTarget = -1;
    private static int lastHudTargetY = -1;

    private static void resetManeuver() {
        load = null;
        firstDecoyUid = Integer.MIN_VALUE;
        lowStart = -1;
        maneuverTiles = 0;
    }

    public static void onCargoGrab(GameObj obj) {
        load = null;
        if (!cargo(obj)) return;
        load = obj;
        loadUid = obj.uid;
        int x = TiledLevel.worldToTileX(obj.fpPos[0]);
        towStart = x;
        if ((obj.fpPos[1] >> 20) >= 16) return;
        if (stageIndex == STAGE_2A && x >= 430 && x < 716
                && !isBarrierLockedForCurrentShip(BARRIER_B2_SAM_WALL)) {
            finishFieldTask();
        } else if (stageIndex == STAGE_4B && x >= 896 && obj.objClass == 14) {
            finishFieldTask();
        }
    }

    public static int getCargoDropRadius() {
        if (stageIndex == STAGE_2C) return 8;
        if (stageIndex == STAGE_4C) return 6;
        if (stageIndex == STAGE_5A) return 4;
        return 0;
    }

    private static int nearestShaft(int x) {
        return x >= 1068 ? TILE_BUNKER_SHAFT_EAST : TILE_BUNKER_SHAFT;
    }

    public static void onCargoRelease(GameObj obj, int speedFp) {
        boolean tracked = cargo(obj) && obj == load && obj.uid == loadUid;
        load = null;
        if (!tracked || obj.fpVel == null || (obj.fpPos[1] >> 20) >= 16) return;
        int x = TiledLevel.worldToTileX(obj.fpPos[0]);
        switch (stageIndex) {
            case STAGE_1B:
                if (x < 112 && obj.fpVel[0] <= -(8 << 16)) finishFieldTask();
                break;
            case STAGE_2C:
                if (Math.abs(x - TILE_CANYON_DUEL) <= getCargoDropRadius()
                        && speedFp >= (12 << 16)) finishFieldTask();
                break;
            case STAGE_3B:
                if (x >= 716 && x < 896 && obj.fpVel[1] <= -(12 << 16)) finishFieldTask();
                break;
            case STAGE_4B:
                // A failed interception need not depend on another tank spawning.
                if (x >= 896 && obj.fpVel[1] >= (12 << 16)) finishFieldTask();
                break;
            case STAGE_4C:
                if (Math.abs(x - currentTransmitter()) <= getCargoDropRadius()
                        && obj.uid != firstDecoyUid && Math.abs(x - towStart) >= 2
                        && speedFp <= (10 << 16)) {
                    if (stageProgress == 0) {
                        firstDecoyUid = obj.uid;
                        stageProgress = 1;
                        save();
                        refreshHudCache(true);
                        CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_VANCE,
                            "THAT ONE IS REPEATING YOUR CALL SIGN.",
                            "PLANT THE SECOND DECOY FURTHER EAST.", 4200, false);
                    } else {
                        finishFieldTask();
                    }
                } else if (Math.abs(x - currentTransmitter()) <= getCargoDropRadius() && GameApp.gameScreen != null) {
                    String hint = obj.uid == firstDecoyUid ? "USE FRESH CARGO"
                        : Math.abs(x - towStart) < 2 ? "CARRY AT LEAST 32M" : "SLOW DOWN BEFORE RELEASE";
                    GameApp.gameScreen.addWorldTextMessageFixed(hint, 0xFFFFD866, false);
                }
                break;
            case STAGE_5A:
                if (Math.abs(x - nearestShaft(x)) <= getCargoDropRadius()
                        && obj.fpVel[1] >= 0) finishFieldTask();
                break;
            default:
                break;
        }
    }

    private static int currentTransmitter() {
        return stageProgress == 0 ? 980 : 1030;
    }

    private static boolean antennaDown() {
        return GameLogic.player.grabbedObj == null
            && (GameLogic.player.chainState == ObjPlayer.eChainStateExpanding
                || GameLogic.player.chainState == ObjPlayer.eChainStateDown);
    }

    private static void flyRoute(int x, int y) {
        maneuverTiles = 0;
        switch (stageIndex) {
            case STAGE_2B:
                GameObj held = GameLogic.player.grabbedObj;
                if (!cargo(held) || x < 430 || x >= 716 || y >= 16) {
                    load = null;
                    break;
                }
                // Continue can restore an already closed claw without a grab callback.
                if (load != held || loadUid != held.uid || towStart < 430 || towStart >= 716) {
                    load = held;
                    loadUid = held.uid;
                    towStart = x;
                }
                maneuverTiles = Math.abs(x - towStart);
                if (maneuverTiles >= 8) finishFieldTask();
                break;
            case STAGE_3A:
                if (x < 716 || x >= 835 || y >= 16 || isBarrierLockedForCurrentShip(BARRIER_B3_PHASE_LOCK)) {
                    lowStart = -1;
                    break;
                }
                int clearance = CampaignBridge.getTerrainFloorTileY(
                    GameLogic.player.fpPos[0], GameLogic.player.fpPos[1]) - y;
                if (clearance < 0 || clearance > 4) {
                    lowStart = -1;
                    break;
                }
                if (lowStart < 0) lowStart = x;
                maneuverTiles = Math.abs(x - lowStart);
                if (maneuverTiles >= 6) finishFieldTask();
                break;
            case STAGE_4A:
                if (x >= 910 && x <= 960 && y < 14 && antennaDown()
                        && !isBarrierLockedForCurrentShip(BARRIER_B4_A51_QUAR)) finishFieldTask();
                break;
            case STAGE_5B:
                if (x >= 992 && y >= 20 && !isBarrierLockedForCurrentShip(BARRIER_B5_DEEP_VAULT)) {
                    finishFieldTask();
                }
                break;
            case STAGE_6A:
                if (x >= 896 && y <= 10 && antennaDown()) finishFieldTask();
                break;
            default:
                break;
        }
    }

    private static void finishFieldTask() {
        int done = stageIndex;
        maneuverTiles = 0;
        advanceStage(done, STAGE_CODES[done] + "  +" + STAGE_BOUNTIES[done] + " CR");
        switch (done) {
            case STAGE_1A:
                CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_VEX,
                    "SAMPLE ACCEPTED. ANOTHER SIGNAL IN THE BEAM.",
                    "WEST OF THE FENCE. THROW SOMETHING AT THE GRID.", 4600, false);
                break;
            case STAGE_2A:
                CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_KANE,
                    "THE TAG IS MOVING. KEEP THE CARRIER BACK.",
                    "LET'S SEE HOW FAR IT TAKES THE BAIT.", 4100, false);
                break;
            case STAGE_3B:
                CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_VANCE,
                    "MY RADAR JUST CALLED THAT A SCOUT.",
                    "WHAT ELSE HAS IT BEEN GETTING WRONG?", 4400, false);
                break;
            case STAGE_4A:
                CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_VANCE,
                    "THAT ORDER TO SCRAP YOU CAME FROM ORBIT.",
                    "STEAL A TANK OR SLAM A LOAD STRAIGHT DOWN.", 4500, true);
                break;
            case STAGE_5A:
                CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_HALE,
                    "HEARD THAT ALL THE WAY DOWN HERE.",
                    "BOTH SHAFTS LEAD TO US. MIND THE SEAL.", 4200, false);
                break;
            case STAGE_6A:
                CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_ARCHON,
                    "THREE BEACONS. ONE MESSAGE IN EACH.",
                    "LOWER YOUR EMPTY CLAW TO LISTEN.", 4200, false);
                break;
            default:
                break;
        }
    }

    /**
     * v8 Active Combat Crystal Bonus (#292): Awards bonus crystals whenever the player destroys
     * military threats (+45 CR Heli, +55 CR Tank, +65 CR Fighter Jet) so fighting military & bosses
     * ALWAYS out-earns traffic farming! UID-deduped & zero-alloc on hot path.
     */
    public static void onMilitaryThreatDestroyed(int objType, int objClass, int objUid, int fpX, int fpY) {
        int bonus;
        String popup;
        if (objClass == 31) {
            bonus = 65; // Fighter Jet (eObjFighterJet)
            popup = COMBAT_CR_JET;
        } else if (objClass == 14) {
            bonus = 55; // Tank (eObjTank)
            popup = COMBAT_CR_TANK;
        } else if (objType == 8 || objClass == 27) {
            bonus = 45; // Helicopter (ObjHelicopter / eObjArmyHelicopter)
            popup = COMBAT_CR_HELI;
        } else {
            return;
        }

        if (objUid != Integer.MIN_VALUE) {
            for (int i = 0; i < militaryRewardUids.length; i++) {
                if (militaryRewardUids[i] == objUid) {
                    return;
                }
            }
            militaryRewardUids[militaryRewardUidCursor] = objUid;
            militaryRewardUidCursor = (militaryRewardUidCursor + 1) % militaryRewardUids.length;
        }

        int bonusPct = getEffectiveCrystalBonusPct();
        if (bonusPct > 0) {
            bonus += (bonus * bonusPct + 50) / 100;
        }
        FrontEnd.totalCrystals += bonus;
        runDirectBountyCrystals += bonus;
        if (GameApp.gameScreen != null) {
            tmpBarrierWorldPos[0] = fpX;
            tmpBarrierWorldPos[1] = fpY;
            try {
                GameApp.gameScreen.addWorldTextMessageAtWorldPos(popup, 0xFFFFD866, tmpBarrierWorldPos);
            } catch (Throwable ignore) {
            }
        }
        if (runTimeMs - lastCombatSaveMs >= 1500) {
            lastCombatSaveMs = runTimeMs;
            try {
                PlatformBridge.saveOptionsAtomic();
            } catch (Throwable ignore) {
            }
        }
    }

    public static void onVanillaMissionSuccess(int missionEnum) {
        if (chapter == CH_1_BROKEN_SIGNAL && missionEnum == 13) {
            if (stageIndex <= STAGE_1C) {
                completeChapter1();
            }
            return;
        }
        if (chapter == CH_3_BLIND_SKY && missionEnum == 29) {
            onCh3RadarCleared();
            return;
        }
        if (chapter == CH_5_THE_DEEP_VAULT) {
            if (missionEnum == 27) {
                ch5KinFreed = true;
                save();
                if (stageIndex == STAGE_5C) {
                    advanceStage(STAGE_5C, "STAGE 5C CLEAR: +" + STAGE_BOUNTIES[STAGE_5C] + " CRYSTALS");
                }
                if (stageIndex == STAGE_5D && ch5HaleExtracted) {
                    completeChapter5();
                }
            } else if (missionEnum == 40) {
                onPresidentAbducted();
            }
        }
    }

    private static void onCh3RadarCleared() {
        if (ch3RadarCleared && stageIndex >= STAGE_3D) return;
        ch3RadarCleared = true;
        // S-04: Always complete vanilla Mission 29 so Death Zone 2 infinite Fighter Jets stop immediately!
        // stopSuccess can synchronously re-enter the vanilla callback. Commit the stage first.
        // S-04: Retroactively credit any skipped earlier Ch.3 stage bounties (3A/3B)
        creditSkippedStagesBefore(STAGE_3A, STAGE_3C);
        bossSummonCooldownMs = 1200;
        if (stageIndex <= STAGE_3C) {
            stageIndex = STAGE_3C;
            advanceStage(STAGE_3C, "STAGE 3C CLEAR: +" + STAGE_BOUNTIES[STAGE_3C] + " CRYSTALS");
            if (!CampaignBridge.isVanillaMissionComplete(29)) CampaignBridge.forceCompleteRadarMission();
        } else {
            save();
            refreshHudCache(true);
        }
    }

    public static void onAlienRescued() {
        int tx = 0;
        int ty = 0;
        if (GameLogic.player != null) {
            tx = TiledLevel.worldToTileX(GameLogic.player.fpPos[0]);
            ty = GameLogic.player.fpPos[1] >> 20;
        }
        onAlienRescuedAt(tx, ty, Integer.MIN_VALUE);
    }

    /**
     * P1-07: Only counts caged kin rescued inside Deep Bunker coordinates (tileX >= 990 && tileY >= 16).
     */
    public static void onAlienRescuedAt(int tileX, int tileY, int objUid) {
        if (tileX < 990 || tileY < 16) {
            return;
        }
        if (objUid != Integer.MIN_VALUE) {
            for (int i = 0; i < ch5BunkerKinUids.length; i++) {
                if (ch5BunkerKinUids[i] == objUid) {
                    return;
                }
            }
            ch5BunkerKinUids[ch5BunkerKinUidCursor] = objUid;
            ch5BunkerKinUidCursor = (ch5BunkerKinUidCursor + 1) % ch5BunkerKinUids.length;
        }
        if (ch5BunkerKinRescued < 5) {
            ch5BunkerKinRescued++;
        }
        if (ch5BunkerKinRescued > persistedCh5Kin) {
            persistedCh5Kin = ch5BunkerKinRescued;
            save();
        }
        if (chapter == CH_5_THE_DEEP_VAULT) {
            int kin = getCh5RescuedKinCount();
            if (stageIndex == STAGE_5C) {
                stageProgress = kin;
            }
            if (kin >= 5) {
                ch5KinFreed = true;
                persistedCh5Kin = 5;
                save();
                if (stageIndex == STAGE_5C) {
                    advanceStage(STAGE_5C, "STAGE 5C CLEAR: +" + STAGE_BOUNTIES[STAGE_5C] + " CRYSTALS");
                }
                if (stageIndex == STAGE_5D && ch5HaleExtracted) {
                    completeChapter5();
                }
            } else {
                refreshHudCache(true);
            }
        }
    }

    public static void onPresidentAbducted() {
        presidentExtractedThisRun = true;
        if (chapter == CH_5_THE_DEEP_VAULT) {
            ch5HaleExtracted = true;
            save();
            if (stageIndex == STAGE_5D) {
                completeChapter5();
            } else {
                CommsDialogUI.enqueue(
                    CommsDialogUI.SPEAKER_HALE,
                    "WELL. FIRST TIME I'VE FLOWN COACH.",
                    "LET'S GET THE OTHERS.",
                    4800,
                    true
                );
                refreshHudCache(true);
            }
        }
    }

    public static int getCh5RescuedKinCount() {
        if (ch5KinFreed) {
            return 5;
        }
        int c = ch5BunkerKinRescued;
        if (persistedCh5Kin > c) {
            c = persistedCh5Kin;
        }
        int mCount = CampaignBridge.getMissionGoalCount(27);
        if (mCount > c) {
            c = mCount;
        }
        if (CampaignBridge.isVanillaMissionComplete(27)) {
            c = 5;
        }
        if (c < 0) {
            c = 0;
        } else if (c > 5) {
            c = 5;
        }
        return c;
    }

    // =========================================================================
    // BOSS DUEL CALLBACKS (LOCKED INTERFACE WITH RebornBosses)
    // =========================================================================

    public static void onBossSpawned(int bossId, boolean isRematch) {
        if (bossId < 0 || bossId > BOSS_ARCHON) return;
        if (isRematch || chapter >= CH_COMPLETE_MASTERY) {
            // Keep the first exchange in the archive. A rematch needs a cue, not another reveal.
            CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_VANCE,
                BOSS_NAMES[bossId] + " AGAIN. SAME WEAK SPOT.", BOSS_CUES[bossId], 3900, false);
        } else if (bossId == BOSS_VALKYRIE) {
            CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_KANE,
                "BAY DOORS OPEN. START THE LAUNCH.",
                "WAIT. WHAT'S THAT COMING BACK UP?", 4100, true);
        } else if (bossId == BOSS_ICARUS) {
            CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_VANCE,
                "I'VE GOT A SHIELD. YOU'VE GOT A HOOK.",
                "LET'S SEE HOW LONG THOSE CABLES LAST.", 4400, true);
        } else if (bossId == BOSS_NIGHTSHADE) {
            CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_VANCE,
                "HIT A COPY. WATCH FOR THE RED DIAMOND.",
                "THAT'S THE ONE CASTING THE SHADOWS.", 4300, true);
        } else {
            CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_ARCHON,
                "YOU BROUGHT SIX PEOPLE OUT OF MY WRECK.",
                "NOW BREAK THE TRANSMITTER IN MY EYE.", 4400, true);
        }
        refreshHudCache(true);
    }

    private static final String[] BOSS_NAMES = { "VALKYRIE", "ICARUS", "NIGHTSHADE", "ARCHON" };

    private static final String[] BOSS_CUES = {
        "THROW INTO OPEN BAY", "WHIP THE POD CABLES",
        "HIT DECOY THEN RED MARK", "THROW AT CHARGING EYE"
    };

    public static void onBossHpThreshold(int bossId, int stage) {
        if (chapter >= CH_COMPLETE_MASTERY || isBossDefeated(bossId)) {
            return;
        }
        int bit = (bossId * 4) + stage;
        if (bit < 0 || bit >= 30 || (bossHalfBeatMask & (1 << bit)) != 0) {
            return;
        }
        bossHalfBeatMask |= (1 << bit);

        if (bossId == BOSS_VALKYRIE && stage == 1) {
            CommsDialogUI.enqueue(
                CommsDialogUI.SPEAKER_VEX,
                "THERE IS FLEET METAL INSIDE THAT SHIP.",
                "DELETE THE RECORDING AFTER RECOVERY.",
                4400,
                true
            );
        } else if (bossId == BOSS_ICARUS && stage == 1) {
            CommsDialogUI.enqueue(
                CommsDialogUI.SPEAKER_VANCE,
                "MY SHIP IS A COPY. THE ORIGINAL CRASHED",
                "UNDER THIS DESERT FORTY YEARS AGO.",
                5000,
                true
            );
        } else if (bossId == BOSS_NIGHTSHADE && stage == 1) {
            CommsDialogUI.enqueue(
                CommsDialogUI.SPEAKER_VANCE,
                "THAT RED BLIP IS THE REAL ONE.",
                "YOU ONLY GET A MOMENT. SWING AGAIN.",
                4600,
                true
            );
        } else if (bossId == BOSS_ARCHON && stage == 2) {
            // §1.1 Restored CH6_BOSS_P2 Vex hijack + Archon reply!
            CommsDialogUI.enqueue(
                CommsDialogUI.SPEAKER_VEX,
                "NINE. CLOSE THE CHANNEL.",
                "THEY WILL ALL HEAR WHAT WE SENT YOU.",
                4800,
                true
            );
            CommsDialogUI.enqueue(
                CommsDialogUI.SPEAKER_ARCHON,
                "YES. ALL OF THEM.",
                "THROW A SHARD WHEN MY EYE OPENS.",
                4600,
                true
            );
        } else if (bossId == BOSS_ARCHON && stage == 3) {
            CommsDialogUI.enqueue(
                CommsDialogUI.SPEAKER_ARCHON,
                "EVEN THE SHIPS IN ORBIT ARE LISTENING.",
                "ONE LAST TRANSMISSION.",
                4800,
                true
            );
        }
    }

    public static void onBossPhaseChanged(int bossId, int phase) {
        if (bossId == BOSS_ARCHON) {
            onBossHpThreshold(bossId, phase);
        } else if (phase >= 2) {
            onBossHpThreshold(bossId, 1);
        }
    }

    public static void onBossDefeated(int bossId) {
        onBossDefeated(bossId, chapter >= CH_COMPLETE_MASTERY);
    }

    public static void onBossDefeated(int bossId, boolean isRematch) {
        if (bossId < 0 || bossId > BOSS_ARCHON) return;
        // A duplicated death callback must never pay a rematch or jump to the
        // next chapter while its field objectives are still pending.
        if (!isRematch && !((stageIndex == STAGE_2D && bossId == BOSS_VALKYRIE)
                || (stageIndex == STAGE_3D && bossId == BOSS_ICARUS)
                || (stageIndex == STAGE_4D && bossId == BOSS_NIGHTSHADE)
                || (stageIndex == STAGE_6C && bossId == BOSS_ARCHON))) return;
        bossesDefeatedMask |= (1 << bossId);

        if (!isRematch) {
            if (chapter == CH_2_IRON_CANYON && bossId == BOSS_VALKYRIE) {
                boolean paidStory = completeChapter2();
                if (!paidStory) {
                    payGuaranteedBossRematchBounty(bossId);
                }
                safeOpsOnBossDefeated(bossId, false);
                deleteRunStateFiles();
                return;
            }
            if (chapter == CH_3_BLIND_SKY && bossId == BOSS_ICARUS) {
                boolean paidStory = completeChapter3();
                if (!paidStory) {
                    payGuaranteedBossRematchBounty(bossId);
                }
                safeOpsOnBossDefeated(bossId, false);
                deleteRunStateFiles();
                return;
            }
            if (chapter == CH_4_PROTOCOL_ECLIPSE && bossId == BOSS_NIGHTSHADE) {
                boolean paidStory = completeChapter4();
                if (!paidStory) {
                    payGuaranteedBossRematchBounty(bossId);
                }
                safeOpsOnBossDefeated(bossId, false);
                deleteRunStateFiles();
                return;
            }
            if (chapter == CH_6_ECLIPSE_REBORN && bossId == BOSS_ARCHON) {
                boolean paidStory = completeChapter6();
                if (!paidStory) {
                    payGuaranteedBossRematchBounty(bossId);
                }
                safeOpsOnBossDefeated(bossId, false);
                deleteRunStateFiles();
                return;
            }
        }

        // Intra-Campaign Rematch (Ch.3-6) OR Post-campaign Sovereign Mastery / Apex Threat Rank Trials
        // v6 P0 Crystal Guarantee: NEVER pay 0 CR for any boss kill!
        if (bossId >= 0 && bossId <= 3) {
            rematchCooldownMs[bossId] = 90000;
            globalRematchCooldownMs = 35000;
            int bit = 1 << bossId;
            int curRank = getApexRank();
            payGuaranteedBossRematchBounty(bossId);
            safeOpsOnBossDefeated(bossId, true);
            // Advance current Apex Rank 4-boss trial mask
            if (chapter >= CH_COMPLETE_MASTERY && curRank >= 1 && curRank <= 5) {
                apexTrialBossMask |= bit;
                if ((apexTrialBossMask & 0x0F) == 0x0F) {
                    int trialIdx = curRank - 1;
                    int trialBit = 1 << trialIdx;
                    if ((apexTrialBountyClaimedMask & trialBit) == 0) {
                        apexTrialBountyClaimedMask |= trialBit;
                        int trialReward = APEX_TRIAL_BOUNTIES[trialIdx];
                        grantCrystals(trialReward, APEX_RANK_CODES[curRank] + " CLEAR: +" + trialReward + " CR!");
                    }
                    if (apexRank < 5) {
                        apexRank++;
                        apexTrialBossMask = 0;
                        CommsDialogUI.enqueue(
                            CommsDialogUI.SPEAKER_ARCHON,
                            "SOVEREIGN TRIAL PASSED! PROMOTED TO " + APEX_RANK_CODES[apexRank] + "!",
                            "RIVALS ARE NOW OVERCLOCKED FOR HIGHER CRYSTAL BOUNTIES.",
                            5000,
                            true
                        );
                    }
                }
            }
            save();
            // P0-V2-01: Purge any stale pre-kill runstate from an earlier pause/resume cycle
            deleteRunStateFiles();
        }
        refreshHudCache(true);
    }

    private static void payGuaranteedBossRematchBounty(int bossId) {
        if (bossId < 0 || bossId >= REMATCH_BOUNTIES.length) {
            return;
        }
        int bit = 1 << bossId;
        int curRank = getApexRank();
        int baseReward = REMATCH_BOUNTIES[bossId];
        int fullReward = (baseReward * (100 + (curRank * 8))) / 100;
        if ((runRematchBountyClaimedMask & bit) == 0) {
            runRematchBountyClaimedMask |= bit;
            String label = (curRank > 0)
                ? ("APEX BOUNTY: +" + fullReward + " CRYSTALS")
                : ("BOSS BOUNTY: +" + fullReward + " CRYSTALS");
            grantCrystals(fullReward, label);
        } else {
            // Guaranteed >= 50% rematch bounty on repeat kills in the same run (NEVER 0 CR!)
            int repeatReward = fullReward >> 1;
            if (repeatReward < 450) {
                repeatReward = 450;
            }
            grantCrystals(repeatReward, "BOSS BOUNTY: +" + repeatReward + " CRYSTALS");
        }
    }

    // =========================================================================
    // STAGE & CHAPTER COMPLETIONS + MODEST ONE-TIME BOUNTIES
    // =========================================================================

    private static void advanceStage(int completedStage, String toastText) {
        awardStageBountyOnce(completedStage, toastText);
        if (stageIndex <= completedStage) {
            stageIndex = completedStage + 1;
            stageProgress = 0;
            if (stageIndex < STAGE_MASTERY) {
                chapter = STAGE_CHAPTER[stageIndex];
            } else {
                chapter = CH_COMPLETE_MASTERY;
            }
        }
        if (stageIndex >= STAGE_5B || chapter >= CH_2_IRON_CANYON) {
            CampaignBridge.syncWorldBlockerSpawners();
        }
        safeOpsOnStageTransition(completedStage, stageIndex);
        save();
        refreshHudCache(true);
    }

    private static void creditSkippedStagesBefore(int firstStage, int climaxStage) {
        for (int s = firstStage; s < climaxStage; s++) {
            awardStageBountyOnce(s, null);
        }
    }

    private static void completeChapter1() {
        if (chapter != CH_1_BROKEN_SIGNAL) {
            return;
        }
        cluesMask |= (1 << 0);
        creditSkippedStagesBefore(STAGE_1A, STAGE_1C);
        awardStageBountyOnce(STAGE_1C, "CH.1 CLEAR: +" + STAGE_BOUNTIES[STAGE_1C] + " CRYSTALS");
        stageIndex = STAGE_2A;
        stageProgress = 0;
        chapter = CH_2_IRON_CANYON;
        // §8.1: Iron Canyon DZ2 auto-unlocks FREE on Ch.1 clear!
        CampaignBridge.unlockFreeDropZone(2);
        // V9-GP-02: Clear Power Plant basement shaft blocker immediately upon Ch.1 clear!
        CampaignBridge.syncWorldBlockerSpawners();
        safeOpsOnStageTransition(STAGE_1C, stageIndex);
        save();

        notifyNewClueDecrypted(1);
        CommsDialogUI.enqueue(
            CommsDialogUI.SPEAKER_KANE,
            "WEST GRID DOWN. THE WALL'S GONE QUIET.",
            "WHY CAN I STILL HEAR THOSE FIVE?",
            5000,
            true
        );
        CommsDialogUI.enqueue(
            CommsDialogUI.SPEAKER_ARCHON,
            "NINE. THE VOICES ARE COMING FROM BELOW.",
            "THEY LIED ABOUT THE HARVEST.",
            5500,
            true
        );
        scheduleDeferredIntro(CH_2_IRON_CANYON, 2400);
        refreshHudCache(true);
    }

    private static boolean completeChapter2() {
        if (chapter != CH_2_IRON_CANYON) {
            return false;
        }
        cluesMask |= (1 << 1);
        creditSkippedStagesBefore(STAGE_2A, STAGE_2D);
        boolean paid = awardStageBountyOnce(STAGE_2D, "CH.2 CLEAR: +" + STAGE_BOUNTIES[STAGE_2D] + " CRYSTALS");
        stageIndex = STAGE_3A;
        stageProgress = 0;
        chapter = CH_3_BLIND_SKY;
        safeOpsOnStageTransition(STAGE_2D, stageIndex);
        save();

        notifyNewClueDecrypted(2);
        CommsDialogUI.enqueue(
            CommsDialogUI.SPEAKER_VEX,
            "FIVE SCOUTS. ALIVE UNDER AREA 51.",
            "MARK THEM AS LOST IN TRANSIT.",
            5400,
            true
        );
        // Black-box timestamp is the first evidence against Vex.
        CommsDialogUI.enqueue(
            CommsDialogUI.SPEAKER_ARCHON,
            "LISTEN TO THE DATE ON THAT ORDER.",
            "IT WAS SIGNED BEFORE THEY LEFT.",
            5200,
            true
        );
        scheduleDeferredIntro(CH_3_BLIND_SKY, 2400);
        refreshHudCache(true);
        return paid;
    }

    private static boolean completeChapter3() {
        if (chapter != CH_3_BLIND_SKY) {
            return false;
        }
        cluesMask |= (1 << 2);
        creditSkippedStagesBefore(STAGE_3A, STAGE_3D);
        boolean paid = awardStageBountyOnce(STAGE_3D, "CH.3 CLEAR: +" + STAGE_BOUNTIES[STAGE_3D] + " CRYSTALS");
        stageIndex = STAGE_4A;
        stageProgress = 0;
        chapter = CH_4_PROTOCOL_ECLIPSE;
        safeOpsOnStageTransition(STAGE_3D, stageIndex);
        save();

        notifyNewClueDecrypted(3);
        CommsDialogUI.enqueue(
            CommsDialogUI.SPEAKER_VANCE,
            "I'M OUT. TAKE MY FREQUENCY.",
            "KANE CALLS IT STATIC. IT KNOWS MY NAME.",
            5600,
            true
        );
        CommsDialogUI.enqueue(
            CommsDialogUI.SPEAKER_VEX,
            "DELETE THE HUMAN CHANNEL, NINE.",
            "THAT IS YOUR FINAL FLIGHT INSTRUCTION.",
            5200,
            true
        );
        scheduleDeferredIntro(CH_4_PROTOCOL_ECLIPSE, 2400);
        refreshHudCache(true);
        return paid;
    }

    private static boolean completeChapter4() {
        if (chapter != CH_4_PROTOCOL_ECLIPSE) {
            return false;
        }
        cluesMask |= (1 << 3);
        creditSkippedStagesBefore(STAGE_4A, STAGE_4D);
        boolean paid = awardStageBountyOnce(STAGE_4D, "CH.4 CLEAR: +" + STAGE_BOUNTIES[STAGE_4D] + " CRYSTALS");
        stageIndex = STAGE_5A;
        stageProgress = 0;
        chapter = CH_5_THE_DEEP_VAULT;
        safeOpsOnStageTransition(STAGE_4D, stageIndex);
        save();

        notifyNewClueDecrypted(4);
        CommsDialogUI.enqueue(
            CommsDialogUI.SPEAKER_ARCHON,
            "TWO SHAFTS. THE SAME FIVE VOICES.",
            "DROP A WEIGHT AT EITHER MOUTH. LISTEN.",
            5500,
            true
        );
        scheduleDeferredIntro(CH_5_THE_DEEP_VAULT, 2400);
        refreshHudCache(true);
        return paid;
    }

    private static void completeChapter5() {
        if (chapter != CH_5_THE_DEEP_VAULT) {
            return;
        }
        cluesMask |= (1 << 4);
        creditSkippedStagesBefore(STAGE_5A, STAGE_5D);
        awardStageBountyOnce(STAGE_5D, "CH.5 CLEAR: +" + STAGE_BOUNTIES[STAGE_5D] + " CRYSTALS");
        stageIndex = STAGE_6A;
        stageProgress = 0;
        stage6BBeaconMask = 0;
        stage6BBeaconDwellMs = 0;
        stage6BActiveBeaconIdx = -1;
        ch6AscentOpenSkyMs = 0;
        chapter = CH_6_ECLIPSE_REBORN;
        safeOpsOnStageTransition(STAGE_5D, stageIndex);
        save();

        notifyNewClueDecrypted(5);
        CommsDialogUI.enqueue(
            CommsDialogUI.SPEAKER_HALE,
            "SIX PASSENGERS. ALL ACCOUNTED FOR.",
            "I'M GIVING YOU THE EMERGENCY BAND.",
            5400,
            true
        );
        CommsDialogUI.enqueue(
            CommsDialogUI.SPEAKER_KANE,
            "EVERY RECEIVER ON BASE JUST LIT UP.",
            "WHO PUT THE VAULT ON THE AIR?",
            5200,
            true
        );
        scheduleDeferredIntro(CH_6_ECLIPSE_REBORN, 2400);
        refreshHudCache(true);
    }

    private static boolean completeChapter6() {
        if (chapter != CH_6_ECLIPSE_REBORN) {
            return false;
        }
        cluesMask |= (1 << 5);
        // Unlock the blueprint only. The hangar still calculates the actual price.
        ship6BlueprintUnlocked = true;
        creditSkippedStagesBefore(STAGE_6A, STAGE_6C);
        boolean paid = awardStageBountyOnce(STAGE_6C, "CH.6 CLEAR: +" + STAGE_BOUNTIES[STAGE_6C] + " CRYSTALS!");
        stageIndex = STAGE_MASTERY;
        stageProgress = 0;
        chapter = CH_COMPLETE_MASTERY;
        if (apexRank < 1) {
            apexRank = 1;
        }
        apexTrialBossMask = 0;
        safeOpsOnStageTransition(STAGE_6C, stageIndex);
        save();

        if (GameApp.gameScreen != null) {
            try {
                GameApp.gameScreen.addWorldTextMessageFixed("SOLARIS-0 BLUEPRINT + APEX RANKS UNLOCKED!", 0xFFFFD25A, true);
            } catch (Throwable ignore) {
            }
        }

        CommsDialogUI.enqueue(
            CommsDialogUI.SPEAKER_ARCHON,
            "THE FLEET HEARD ITS OWN ORDERS.",
            "ONE BY ONE, THE SHIPS HAVE GONE QUIET.",
            6000,
            true
        );
        CommsDialogUI.enqueue(
            CommsDialogUI.SPEAKER_VANCE,
            "ORBIT IS CLEAR. SIX SAFE ON YOUR SHIP.",
            "I OWE YOU A RIDE, NINE.",
            5400,
            true
        );
        if (isRadioDishRelayed() && RebornNpcWorld.isDishRelayedThisRun()
                && RebornNpcWorld.isDaleAlive()) {
            CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_DALE,
                "THAT WAS FIVE CALLERS AND A PRESIDENT.",
                "AFTER THE BREAK, YOUR LOCAL WEATHER.", 4800, true);
        } else if (isRadioShackWrecked() && RebornNpcWorld.isDaleAboard()) {
            CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_DALE,
                "51.9 FM, LIVE FROM THE BACK OF A SAUCER.",
                "TURNS OUT WE DIDN'T NEED THE BUILDING.", 4800, true);
        } else {
            CommsDialogUI.enqueue(CommsDialogUI.SPEAKER_HALE,
                "WE'RE TAKING THE FENCE DOWN, NINE.",
                "NEXT TIME, COME IN LOW. I'LL WAVE.", 4500, true);
        }
        refreshHudCache(true);
        return paid;
    }

    private static void notifyNewClueDecrypted(int clueNum) {
        if (GameApp.gameScreen != null) {
            try {
                GameApp.gameScreen.addWorldTextMessageFixed("CLUE " + clueNum + "/6 DECRYPTED! (PAUSE FOR DOSSIER)", 0xFF38E8FF, false);
            } catch (Throwable ignore) {
            }
        }
    }

    private static void scheduleDeferredIntro(int nextCh, int delayMs) {
        deferredNextChBeat = nextCh;
        deferredBeatDelayMs = delayMs;
    }

    private static boolean awardStageBountyOnce(int stIdx, String toastText) {
        if (stIdx < 0 || stIdx >= STAGE_BOUNTIES.length) {
            return false;
        }
        int bit = 1 << stIdx;
        if ((stageBountyClaimedMask & bit) != 0) {
            return false;
        }
        stageBountyClaimedMask |= bit;
        grantCrystals(STAGE_BOUNTIES[stIdx], toastText);
        return true;
    }

    private static void grantCrystals(int amount, String toastText) {
        if (amount <= 0) {
            return;
        }
        FrontEnd.totalCrystals += amount;
        runDirectBountyCrystals += amount;
        SoundBank.sfxPlay(41, false, 100, 0);
        if (GameApp.gameScreen != null && toastText != null) {
            try {
                GameApp.gameScreen.addWorldTextMessageFixed(toastText, 0xFFFFD866, false);
            } catch (Throwable ignore) {
            }
        }
        try {
            PlatformBridge.saveOptionsAtomic();
        } catch (Throwable ignore) {
            try {
                GameApp.saveOptions();
            } catch (Throwable ignore2) {
            }
        }
    }

    // =========================================================================
    // CACHED SINGLE-GOAL RADAR, PAUSE & GAMEOVER HUD BUILDER (ZERO-ALLOC PAINT)
    // =========================================================================

    private static void refreshHudCache(boolean force) {
        int playerTileX = 260;
        int playerTileY = 8;
        if (GameLogic.player != null && GameLogic.player.fpPos != null) {
            playerTileX = TiledLevel.worldToTileX(GameLogic.player.fpPos[0]);
            playerTileY = GameLogic.player.fpPos[1] >> 20;
        }

        boolean bossActive = false;
        int bossId = -1;
        String bossName = null;
        try {
            bossActive = RebornBosses.isBossActive();
            if (bossActive) {
                bossId = RebornBosses.getActiveBossId();
                bossName = RebornBosses.getActiveBossName();
            }
        } catch (Throwable ignore) {
        }

        boolean ship6Owned = CampaignBridge.isShip6Owned();
        int kinCount = (chapter == CH_5_THE_DEEP_VAULT) ? getCh5RescuedKinCount() : 0;
        int curPwr = safeGetActiveShipPwr();
        int curTier = safeGetActiveShipTier();
        int recPwr = getSectorRecPwr(playerTileX, playerTileY);
        int curApex = getApexRank();

        // Update soft-gate under-powered danger warning tag
        if (curPwr < recPwr) {
            if (lastRecPwr != recPwr || cachedSectorDangerText == null) {
                cachedSectorDangerText = "DANGER: REC PWR " + recPwr;
                lastRecPwr = recPwr;
            }
        } else {
            cachedSectorDangerText = null;
        }

        int targetTile = (stageIndex >= 0 && stageIndex < STAGE_TARGET_TILE_X.length)
            ? STAGE_TARGET_TILE_X[stageIndex] : -1;
        int targetTileY = 8;
        int nearestShaftX = nearestShaft(playerTileX);
        if (stageIndex == STAGE_4C) {
            targetTile = currentTransmitter();
        } else if (stageIndex == STAGE_5A) {
            targetTile = nearestShaftX;
        } else if (stageIndex == STAGE_5B) {
            targetTileY = 24;
            if (playerTileY < 16) {
                targetTile = nearestShaftX; // L-03: Guide straight to real open shaft (1000 / 1135)
            }
        } else if (stageIndex == STAGE_5C) {
            targetTileY = 28;
            if (playerTileY < 16) {
                targetTile = nearestShaftX;
            }
        } else if (stageIndex == STAGE_5D) {
            targetTileY = 33;
            if (playerTileY < 16) {
                targetTile = nearestShaftX;
            }
        } else if (stageIndex == STAGE_6A && playerTileY >= 14) {
            targetTile = nearestShaftX; // L-03: Guide underground ascent to real open shaft
        } else if (stageIndex == STAGE_6B) {
            int best = Integer.MAX_VALUE;
            for (int i = 0; i < STAGE_6B_BEACON_TILES.length; i++) {
                int distance = Math.abs(STAGE_6B_BEACON_TILES[i] - playerTileX);
                if ((stage6BBeaconMask & (1 << i)) == 0 && distance < best) {
                    targetTile = STAGE_6B_BEACON_TILES[i];
                    best = distance;
                }
            }
        }

        int subState = 0;
        if (bossActive) {
            subState = 99;
        } else if (stageIndex == STAGE_1B && isBarrierLockedForCurrentShip(BARRIER_B1_WEST_HV)) {
            subState = 10; // Need PWR 18 or 3x Overload
        } else if (stageIndex == STAGE_2A && isBarrierLockedForCurrentShip(BARRIER_B2_SAM_WALL)) {
            subState = 11; // Need MUSTAX T2 / PWR 30 or 3x Overload
        } else if (stageIndex == STAGE_3A && isBarrierLockedForCurrentShip(BARRIER_B3_PHASE_LOCK)) {
            subState = 12; // Need HORNET T3 / PWR 52 or 3x Overload
        } else if (stageIndex == STAGE_4A && isBarrierLockedForCurrentShip(BARRIER_B4_A51_QUAR)) {
            subState = 13; // Need TALONATOR T4 / PWR 82 or 3x Overload
        } else if (stageIndex == STAGE_5B && isBarrierLockedForCurrentShip(BARRIER_B5_DEEP_VAULT)) {
            subState = 14; // Need XENOCLAW T5 / PWR 116 or 3x Overload
        } else if (targetTile >= 0) {
            int d = targetTile - playerTileX;
            if (d > 28) {
                subState = 2; // East
            } else if (d < -28) {
                subState = 1; // West
            } else {
                subState = 3; // In zone
            }
        }

        int distM = 0;
        if (targetTile >= 0) {
            int dTiles = targetTile - playerTileX;
            if (dTiles < 0) {
                dTiles = -dTiles;
            }
            distM = ((dTiles * 16) / 10) * 10;
            if (distM < 10) {
                distM = 10;
            }
        }

        if (!force
                && stageIndex == lastHudStage
                && stageProgress == lastHudProgress
                && lastHudTarget == targetTile && lastHudTargetY == targetTileY
                && lastManeuverTiles == maneuverTiles && lastHudLoaded == (load != null)
                && lastHudLoadUid == loadUid
                && subState == lastHudSubState
                && distM == lastQuantizedDistM
                && kinCount == lastHudKinCount
                && bossId == lastHudBossId
                && curApex == lastHudApexRank
                && apexTrialBossMask == lastHudApexMask
                && curPwr == lastHudPlayerPwr
                && ship6Owned == lastHudShip6Owned) {
            return;
        }

        lastHudStage = stageIndex;
        lastHudProgress = stageProgress;
        lastHudTarget = targetTile;
        lastHudTargetY = targetTileY;
        lastManeuverTiles = maneuverTiles;
        lastHudLoaded = load != null;
        lastHudLoadUid = loadUid;
        lastHudSubState = subState;
        lastQuantizedDistM = distM;
        lastHudKinCount = kinCount;
        lastHudBossId = bossId;
        lastHudApexRank = curApex;
        lastHudApexMask = apexTrialBossMask;
        lastHudPlayerPwr = curPwr;
        lastHudShip6Owned = ship6Owned;
        cachedTargetTileX = targetTile;
        cachedTargetTileY = targetTileY;

        // Active Boss Duel always takes primary visual focus (V-02: no outer [ ] brackets or noisy !)
        if (bossActive) {
            cachedRadarColor = 0xFFFF4444;
            String bn = (bossName != null && bossName.length() > 0) ? bossName : "RIVAL BOSS";
            cachedRadarText = bossId >= 0 && bossId < BOSS_CUES.length ? BOSS_CUES[bossId] : "DUEL: " + bn;
            cachedPauseGoalText = bn + " - " + cachedRadarText;
            cachedProgressSummary = getCurrentStageCode() + ": BOSS DUEL ACTIVE";
            return;
        }

        // Post-campaign Sovereign Mastery / Apex Ranks I..V
        if (stageIndex >= STAGE_MASTERY) {
            int defeatedCount = 0;
            for (int i = 0; i < 4; i++) {
                if ((apexTrialBossMask & (1 << i)) != 0) {
                    defeatedCount++;
                }
            }
            String rCode = APEX_RANK_CODES[curApex];
            cachedProgressSummary = rCode + ": " + defeatedCount + "/4 RIVALS";
            if (!ship6Owned) {
                cachedRadarColor = 0xFFFFD25A;
                cachedRadarText = rCode + " (" + defeatedCount + "/4) - FORGE SOLARIS-0";
                cachedPauseGoalText = "GOAL: CLEAR " + rCode + " RIVALS & BUY SOLARIS-0";
            } else {
                cachedRadarColor = 0xFF55F0FF;
                cachedRadarText = rCode + " (" + defeatedCount + "/4) - HUNT APEX RIVALS";
                cachedPauseGoalText = "GOAL: CONQUER " + rCode + " RIVALS (" + defeatedCount + "/4)";
            }
            return;
        }

        String code = STAGE_CODES[stageIndex];
        int goal = STAGE_GOALS[stageIndex];
        int prog = (stageIndex == STAGE_5C) ? kinCount
            : getStageProgress();
        if (prog > goal) {
            prog = goal;
        }

        // Clear upgrade-gate & overload callouts (§8.1 locked PWR 20/42/75/115/160!)
        if (subState == 10) {
            cachedRadarColor = 0xFFFF7733;
            if (canOverloadBarrier(BARRIER_B1_WEST_HV)) {
                cachedRadarText = "STAGE 1B: PWR 20 OR THROW/ULT 3X";
                cachedPauseGoalText = "GOAL: PWR 20 OR THROW/ULT WEST WALL 3X";
                cachedProgressSummary = "STAGE 1B: PWR " + curPwr + "/20 (THROW/ULT 3X)";
            } else {
                cachedRadarText = "STAGE 1B: UPGRADE SCOUT TO PWR 20";
                cachedPauseGoalText = "GOAL: UPGRADE SCOUT TO PWR 20 IN HANGAR";
                cachedProgressSummary = "STAGE 1B: PWR " + curPwr + "/20";
            }
            return;
        } else if (subState == 11) {
            cachedRadarColor = 0xFFFF6644;
            if (curTier < 2) {
                cachedRadarText = "STAGE 2A: BUY MUSTAX T2 IN HANGAR";
                cachedPauseGoalText = "GOAL: BUY MUSTAX T2 FOR IRON CANYON";
                cachedProgressSummary = "STAGE 2A: NEED MUSTAX T2";
            } else if (canOverloadBarrier(BARRIER_B2_SAM_WALL)) {
                cachedRadarText = "STAGE 2A: PWR 42 OR THROW/ULT 3X";
                cachedPauseGoalText = "GOAL: PWR 42 OR THROW/ULT CANYON WALL 3X";
                cachedProgressSummary = "STAGE 2A: PWR " + curPwr + "/42 (THROW/ULT 3X)";
            } else {
                cachedRadarText = "STAGE 2A: UPGRADE MUSTAX TO PWR 42";
                cachedPauseGoalText = "GOAL: UPGRADE MUSTAX T2 TO PWR 42";
                cachedProgressSummary = "STAGE 2A: PWR " + curPwr + "/42";
            }
            return;
        } else if (subState == 12) {
            cachedRadarColor = 0xFFFF6644;
            if (curTier < 3) {
                cachedRadarText = "STAGE 3A: BUY HORNET T3 IN HANGAR";
                cachedPauseGoalText = "GOAL: BUY HORNET T3 FOR BOOM TOWN";
                cachedProgressSummary = "STAGE 3A: NEED HORNET T3";
            } else if (canOverloadBarrier(BARRIER_B3_PHASE_LOCK)) {
                cachedRadarText = "STAGE 3A: PWR 75 OR THROW/ULT 3X";
                cachedPauseGoalText = "GOAL: PWR 75 OR THROW/ULT BOOM WALL 3X";
                cachedProgressSummary = "STAGE 3A: PWR " + curPwr + "/75 (THROW/ULT 3X)";
            } else {
                cachedRadarText = "STAGE 3A: UPGRADE HORNET TO PWR 75";
                cachedPauseGoalText = "GOAL: UPGRADE HORNET T3 TO PWR 75";
                cachedProgressSummary = "STAGE 3A: PWR " + curPwr + "/75";
            }
            return;
        } else if (subState == 13) {
            cachedRadarColor = 0xFFFF6644;
            if (curTier < 4) {
                cachedRadarText = "STAGE 4A: BUY TALONATOR T4 IN HANGAR";
                cachedPauseGoalText = "GOAL: BUY TALONATOR T4 FOR AREA 51";
                cachedProgressSummary = "STAGE 4A: NEED TALONATOR T4";
            } else if (canOverloadBarrier(BARRIER_B4_A51_QUAR)) {
                cachedRadarText = "STAGE 4A: PWR 115 OR THROW/ULT 3X";
                cachedPauseGoalText = "GOAL: PWR 115 OR THROW/ULT A51 WALL 3X";
                cachedProgressSummary = "STAGE 4A: PWR " + curPwr + "/115 (THROW/ULT 3X)";
            } else {
                cachedRadarText = "STAGE 4A: UPGRADE TALONATOR TO PWR 115";
                cachedPauseGoalText = "GOAL: UPGRADE TALONATOR T4 TO PWR 115";
                cachedProgressSummary = "STAGE 4A: PWR " + curPwr + "/115";
            }
            return;
        } else if (subState == 14) {
            cachedRadarColor = 0xFFFF6644;
            if (curTier < 5) {
                cachedRadarText = "STAGE 5B: BUY XENOCLAW T5 IN HANGAR";
                cachedPauseGoalText = "GOAL: BUY XENOCLAW T5 FOR DEEP VAULT";
                cachedProgressSummary = "STAGE 5B: NEED XENOCLAW T5";
            } else if (canOverloadBarrier(BARRIER_B5_DEEP_VAULT)) {
                cachedRadarText = "STAGE 5B: PWR 160 OR THROW/ULT 3X";
                cachedPauseGoalText = "GOAL: XENOCLAW PWR 160 OR THROW/ULT SEAL 3X";
                cachedProgressSummary = "STAGE 5B: PWR " + curPwr + "/160 (THROW/ULT 3X)";
            } else {
                cachedRadarText = "STAGE 5B: UPGRADE XENOCLAW TO PWR 160";
                cachedPauseGoalText = "GOAL: UPGRADE XENOCLAW T5 TO PWR 160";
                cachedProgressSummary = "STAGE 5B: PWR " + curPwr + "/160";
            }
            return;
        }

        cachedRadarColor = (chapter == CH_6_ECLIPSE_REBORN) ? 0xFFFFD25A : 0xFFFFD866;
        // A close marker still needs a direction when the accepted area is narrow.
        int radius = getCargoDropRadius();
        if (radius == 0) radius = stageIndex == STAGE_6B ? 6 : 20;
        String dirPrefix = targetTile < playerTileX - radius ? "<< " : "";
        String dirSuffix = targetTile > playerTileX + radius ? " >>" : "";
        String progress = goal > 1 ? " " + prog + "/" + goal : "";
        String task = STAGE_NAMES[stageIndex];
        if (stageIndex == STAGE_2B && load == null) task = "GRAB CARGO TO TOW";
        if (stageIndex == STAGE_4C && load == null) task = "TOW FRESH CARGO 32M";
        if (stageIndex == STAGE_4C && load != null && load.uid == firstDecoyUid) task = "FIND DIFFERENT CARGO";
        if (stageIndex == STAGE_2C && load == null) task = "BRING CARGO TO MARK";
        if (stageIndex == STAGE_5A && load == null) task = "BRING LOAD TO SHAFT";
        if (stageIndex == STAGE_2B || stageIndex == STAGE_3A) {
            progress = " " + (16 * prog) + "/" + (16 * goal) + "M";
        }
        cachedProgressSummary = code + " " + task + progress;
        cachedRadarText = dirPrefix + cachedProgressSummary + dirSuffix;
        cachedPauseGoalText = code + " " + FIELD_GUIDE[stageIndex];

        // Extra clarity for underground Vault stages (L-03: actual open shafts at tx=1000 & tx=1135!)
        if (stageIndex == STAGE_5B && playerTileY < 16) {
            if (playerTileX >= 996 && playerTileX <= 1004 || playerTileX >= 1131 && playerTileX <= 1139) {
                cachedRadarText = "5B: DIVE SHAFT INTO DEEP VAULT";
            } else {
                cachedRadarText = dirPrefix + "5B: ENTER VAULT SHAFT" + dirSuffix;
            }
        } else if (stageIndex == STAGE_5C && playerTileY < 16) {
            if (playerTileX >= 996 && playerTileX <= 1004 || playerTileX >= 1131 && playerTileX <= 1139) {
                cachedRadarText = "5C: DIVE SHAFT - FREE KIN (" + kinCount + "/5)";
            } else {
                cachedRadarText = dirPrefix + "5C: VAULT SHAFT - FREE KIN (" + kinCount + "/5)" + dirSuffix;
            }
        } else if (stageIndex == STAGE_5D && playerTileY < 16) {
            if (playerTileX >= 996 && playerTileX <= 1004 || playerTileX >= 1131 && playerTileX <= 1139) {
                cachedRadarText = "5D: DIVE SHAFT - EXTRACT HALE";
            } else {
                cachedRadarText = dirPrefix + "5D: VAULT SHAFT - EXTRACT HALE" + dirSuffix;
            }
        } else if (stageIndex == STAGE_6A && playerTileY >= 14) {
            if (playerTileX >= 996 && playerTileX <= 1004 || playerTileX >= 1131 && playerTileX <= 1139) {
                cachedRadarText = "6A: ASCEND OUT OF BUNKER SHAFT";
            } else {
                cachedRadarText = dirPrefix + "6A: REACH EXIT SHAFT" + dirSuffix;
            }
        } else if (stageIndex == STAGE_6C && playerTileY >= 14) {
            cachedRadarText = "6C: ASCEND TO OPEN SKY - ARCHON";
        }
    }

    // =========================================================================
    // SAFE BRIDGE ACCESSORS (HEADLESS / JVM-SAFE)
    // =========================================================================

    private static int safeGetActiveShipPwr() {
        try {
            return ShipBridge.getActiveShipPowerRating();
        } catch (Throwable ignore) {
            return 10;
        }
    }

    private static int safeGetActiveShipTier() {
        try {
            return ShipBridge.getActiveShipTier();
        } catch (Throwable ignore) {
            return 1;
        }
    }

    private static int safeGetActiveShipIdx() {
        int tier = safeGetActiveShipTier();
        int idx = tier - 1;
        if (idx < 0) {
            return 0;
        }
        return (idx > 5) ? 5 : idx;
    }

    private static int safeGetHazardResistancePerc(int shipIdx) {
        // V9-GP-03: ShipBridge.getHazardResistancePerc(shipIdx) ALREADY includes RELIC_3 (+5%) — never double-add!
        try {
            int base = ShipBridge.getHazardResistancePerc(shipIdx);
            if (base < 0) {
                return 0;
            }
            return base > 33 ? 33 : base;
        } catch (Throwable ignore) {
            return 0;
        }
    }

    private static int safeGetTotalShieldLevel(int shipIdx) {
        int s = (shipIdx < 0) ? 0 : (shipIdx >= SHIP_BASE_SHIELD_LEVELS.length ? SHIP_BASE_SHIELD_LEVELS.length - 1 : shipIdx);
        int baseLv = SHIP_BASE_SHIELD_LEVELS[s];
        try {
            int pips = ShipBridge.getStatPipsBought(s, 1);
            if (pips > 0) {
                return baseLv + pips;
            }
        } catch (Throwable ignore) {
        }
        return baseLv;
    }

    private static int safeGetFleetMasteryCrystalBonusPct() {
        try {
            int p = ShipBridge.getFleetMasteryCrystalBonusPct();
            if (p < 0) {
                return 0;
            }
            return p > 60 ? 60 : p; // §8.4 tightened Fleet Mastery crystal cap = 60%
        } catch (Throwable ignore) {
            return 0;
        }
    }

    private static int safeGetMoreCrystalsPickupBonusPct() {
        try {
            int lv = CampaignBridge.getMoreCrystalsLevel();
            if (lv <= 0) {
                return 0;
            }
            int pct = lv * 3; // §8.4: MoreCrystals +3%/lv physical pickup value (Lv.1..8 = +3..24%)
            return pct > 24 ? 24 : pct;
        } catch (Throwable ignore) {
            return 0;
        }
    }

    private static int safeGetRelicCrystalBonusPct() {
        try {
            int p = RebornOps.getRelicCrystalBonusPct();
            return p < 0 ? 0 : (p > 15 ? 15 : p);
        } catch (Throwable ignore) {
            return 0;
        }
    }

    private static boolean safeHasLiveOpsProgress() {
        try {
            return RebornOps.hasLiveOpsProgress();
        } catch (Throwable ignore) {
            return false;
        }
    }

    private static boolean safeIsDropZone3JammedByTwist() {
        try {
            return RebornOps.isDropZone3JammedByTwist();
        } catch (Throwable ignore) {
            return false;
        }
    }

    private static int safeGetActiveTwistDifficultyBoostFP() {
        try {
            int d = RebornOps.getActiveTwistDifficultyBoostFP();
            return d < 0 ? 0 : (d > 26214 ? 26214 : d);
        } catch (Throwable ignore) {
            return 0;
        }
    }

    private static boolean safeIsTwistActive() {
        try {
            return RebornOps.isTwistActive();
        } catch (Throwable ignore) {
            return false;
        }
    }

    private static boolean safeCanTriggerIntraRematch(int bossId) {
        try {
            return RebornOps.canTriggerIntraRematch(bossId);
        } catch (Throwable ignore) {
            return false;
        }
    }

    private static void safeOpsOnBossDefeated(int bossId, boolean isRematch) {
        try {
            RebornOps.onBossDefeated(bossId, isRematch);
        } catch (Throwable ignore) {
        }
    }

    private static void safeOpsOnStageTransition(int completedStage, int newStage) {
        try {
            RebornOps.onStageTransition(completedStage, newStage);
        } catch (Throwable ignore) {
        }
    }

    private static int safeGetEffectiveShipCost(int shipIdx) {
        if (shipIdx < 0 || shipIdx >= V9_FALLBACK_SHIP_COSTS.length) {
            return 0;
        }
        try {
            int c = ShipBridge.getEffectiveShipCost(shipIdx);
            if (c > 0) {
                return c;
            }
        } catch (Throwable ignore) {
        }
        return V9_FALLBACK_SHIP_COSTS[shipIdx];
    }

    private static int safeGetCombinedShipDiscountPct(int shipIdx) {
        try {
            int d = ShipBridge.getCombinedShipDiscountPct(shipIdx);
            return d < 0 ? 0 : d;
        } catch (Throwable ignore) {
            return 0;
        }
    }
}
