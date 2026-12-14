package com.fgol.reborn;

import com.fgol.game.BossBridge;
import com.fgol.game.GameApp;
import com.fgol.game.GameLogic;
import com.fgol.game.GameObj;
import com.fgol.game.GfxBridge;
import com.fgol.game.NpcBridge;
import com.fgol.game.ObjPlayer;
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

/**
 * Grabatron: REBORN v5 — Original Character ("RADIO DALE 51.9"), Interactive Landmark
 * Building ("PARANOIA RADIO SHACK"), Rotating/Rippable Rooftop Signal Dish & "SIGNAL BREAKER"
 * Side-Quest Engine.
 *
 * Strictly obeys RENDER_AUDIT.md & V5_NEW_CHARACTER_SPEC.md:
 * - Zero invasive vanilla SpawnerManager / ObjHuman / ObjObstacle hacks.
 * - All worldToScreenPos calls strictly guarded by MAX_SAFE_SCREEN_TILE_DIST = 24.
 * - Zero per-frame heap allocations (static scratch buffers & pre-cached ASCII strings).
 * - 100% Universal BitmapFont ASCII (zero pipe/quote/lowercase/Unicode).
 * - 2-pass world depth rendering: paintWorldBehindPlayer() draws Shack/Mounted Dish/Grounded
 *   Dale strictly behind the saucer & claw; paintWorldForeground() draws grabbed/thrown toys,
 *   Tractor Abduction beam, Tin-Foil Cone particle, EMP burst & Crystal Sonar diamonds.
 */
public final class RebornNpcWorld {

    // -------------------------------------------------------------------------
    // Binary-Verified level1.bin Placement (tx = 231, flat meadow tx = 228..233)
    // -------------------------------------------------------------------------
    public static final int SHACK_TILE_X = 231;
    private static final int SHACK_WORLD_X = (SHACK_TILE_X << 20) + 524288; // 242,745,344 (3,704.0m)
    private static final int SHACK_GROUND_Y_FALLBACK = 15204352;            // 232.00m (mapY=1856)

    private static final int SHACK_WORLD_W = 1179648;   // 18.0m
    private static final int SHACK_WORLD_H = 589824;    // 9.0m
    // v7 3D Shack sandbag base locked at y=248/256 (+120/256 below center -> center = groundY - 276480 + 4096 = groundY - 272384)
    private static final int SHACK_CENTER_ABOVE_GROUND = 272384;
    private static final int SHACK_MAX_HP = 80;

    // v7 3D Shack flat corrugated roof @ y=70/256 (178/256 * 9m = 410112 above ground)
    // + Dish tripod feet locked @ y=240/256 (112/256 * 5.2m = 149094 below center) - 6554 bolt overlap = 552652!
    private static final int DISH_MOUNT_OFFSET_Y = 552652; // Bolted flush onto Shack y=70 corrugated roofline!
    private static final int DISH_WORLD_SIZE = 340787;     // 5.2m x 5.2m
    private static final int DISH_MASS_FP = 104858;        // 1.6 crisp medium throw

    private static final int DALE_WORLD_SIZE = 262144;     // 4.0m x 4.0m
    // v7 3D Dale grounded frames (F0..F3, F6, F7) foot baseline locked @ y=242/256 (+114/256 below center = 116736)
    private static final int DALE_CENTER_ABOVE_GROUND = 116736;
    private static final int DALE_MASS_FP = 39322;         // 0.6 snappy light whip
    private static final int DALE_RUN_SPEED = 622592;      // 9.5 m/s fanboy sprint toward saucer

    private static final int FP_ONE = 65536;
    private static final int ANGLE_90 = 4194304;
    private static final int ANGLE_FULL = 16777216;
    private static final int ANGLE_MASK = 16777215;

    // 32-bit TiledLevel.worldToScreenPos overflow guard (prevents 2^32 wrap at >= 256 tiles!)
    private static final int MAX_SAFE_SCREEN_TILE_DIST = 24;

    // State enums
    private static final int SHACK_INTACT = 0;
    private static final int SHACK_RUIN = 1;

    private static final int DISH_MOUNTED = 0;
    private static final int DISH_GRABBED = 1;
    private static final int DISH_THROWN = 2;
    private static final int DISH_SHATTERED = 3;

    private static final int DALE_GROUND = 0;
    private static final int DALE_DIZZY = 1;
    private static final int DALE_GRABBED = 2;
    private static final int DALE_THROWN = 3;
    private static final int DALE_ABDUCTING = 4;
    private static final int DALE_ABDUCTED = 5;
    private static final int DALE_DEAD = 6;

    private static final int RUNSTATE_VERSION = 2; // v1 prefix + remaining rescue cooldown
    private static final RadioRelay relay = new RadioRelay();
    private static final int OVERDRIVE_DUR_FP = 983040;    // 15.0s PIRATE RADIO OVERDRIVE
    private static final int ABDUCT_DUR_FP = 42598;        // 0.65s phosphor-lime tractor beam
    private static final int SONAR_SCAN_RADIUS = 7864320;  // 120.0m Nevada Crystal Sonar
    private static final int SCRAMBLE_RADIUS = 2949120;    // 45.0m AA Missile Scrambler
    private static final int DISH_EMP_RADIUS = 786432;     // 12.0m Pirate EMP Shock Burst

    // -------------------------------------------------------------------------
    // Canonical v5+v7 3D Asset Keys (RebornGfx slots 322..328, 339..340)
    // -------------------------------------------------------------------------
    private static final String KEY_DALE_SHEET = "npc_dale_sheet";       // 4 cols x 2 rows (1024x512, 256x256 cells)
    private static final String KEY_DISH_SHEET = "bldg_radio_dish_sheet"; // 2 cols x 2 rows (512x512, 256x256 cells)
    private static final String KEY_DALE_WALK1 = "npc_dale_walk1";
    private static final String KEY_DALE_WALK2 = "npc_dale_walk2";
    private static final String KEY_DALE_FLAIL = "npc_dale_flail";
    private static final String KEY_SHACK = "bldg_radio_shack";
    private static final String KEY_SHACK_RUIN = "bldg_radio_shack_ruin";
    private static final String KEY_DISH = "bldg_radio_dish";
    private static final String KEY_PORTRAIT_DALE = "portrait_dale";

    // Ping-pong 3D Dish radar scan sequence: F0 -> F1 -> F2 -> F3 -> F2 -> F1
    private static final int[] DISH_SWEEP_FRAMES = {0, 1, 2, 3, 2, 1};

    private static final String[] PRELOAD_KEYS = {
        KEY_DALE_SHEET,
        KEY_DISH_SHEET,
        KEY_DALE_WALK1,
        KEY_DALE_WALK2,
        KEY_DALE_FLAIL,
        KEY_SHACK,
        KEY_SHACK_RUIN,
        KEY_DISH,
        KEY_PORTRAIT_DALE
    };

    // -------------------------------------------------------------------------
    // Strict Universal BitmapFont ASCII World Callout Strings (Zero Comms Spam!)
    // -------------------------------------------------------------------------
    private static final String STR_DISH_RIPPED = "LIFT DISH 8M";
    private static final String STR_DISH_OVERLOAD = "DISH OVERLOAD! +400 CR";
    private static final String STR_DISH_OVERLOAD_REPEAT = "DISH OVERLOAD! +50 CR";
    private static final String STR_SHACK_WRECKED = "SHACK WRECKED! +400 CR";
    private static final String STR_SHACK_REPEAT = "SHACK WRECKED! +50 CR";
    private static final String STR_PIRATE_EMP = "PIRATE EMP!";
    private static final String STR_TINFOIL_POPPED = "TINFOIL POPPED!";
    private static final String STR_ABDUCTED_DALE = "DALE ABOARD! +500 CR";
    private static final String STR_ABDUCTED_DALE_REPEAT = "DALE ABOARD! +50 CR";
    private static final String STR_DALE_SILENCED = "51.9 FM - DEAD AIR";
    private static final String STR_MISSILE_JAMMED = "MISSILE JAMMED!";
    private static final String STR_JAMMER_UNLOCKED = "PIRATE JAMMER UNLOCKED: -18% AA / +10% CR";

    // Zero-allocation pre-cached HUD countdown & Crystal Sonar edge labels
    private static final String[] JAMMER_PILL_LABELS = new String[16];
    private static final String[] CRYSTAL_LEFT_LABELS = new String[13];
    private static final String[] CRYSTAL_RIGHT_LABELS = new String[13];
    static {
        for (int i = 0; i <= 15; i++) {
            JAMMER_PILL_LABELS[i] = "51.9 FM JAMMER " + i + "S";
        }
        for (int i = 0; i <= 12; i++) {
            int m = (i == 0) ? 10 : (i * 10);
            CRYSTAL_LEFT_LABELS[i] = "< CRYSTAL " + m + "M";
            CRYSTAL_RIGHT_LABELS[i] = "CRYSTAL " + m + "M >";
        }
    }

    // -------------------------------------------------------------------------
    // Live Run State (ZERO per-frame heap allocations!)
    // -------------------------------------------------------------------------
    private static int shackGroundY = SHACK_GROUND_Y_FALLBACK;
    private static boolean groundResolved = false;
    private static int shackState = SHACK_INTACT;
    private static int shackHp = SHACK_MAX_HP;
    private static int fpShackHitFlash = 0;
    private static int fpRuinSmokeTimer = 0;
    private static int fpRuinSparkTimer = 0;

    private static int dishState = DISH_MOUNTED;
    private static int dishX = SHACK_WORLD_X;
    private static int dishY = SHACK_GROUND_Y_FALLBACK - DISH_MOUNT_OFFSET_Y;
    private static int dishRot = 0;
    private static int fpDishSweepPhase = 0;
    private static int fpDishTimer = 0;
    private static GameObj dishProxy = null;
    private static int fpEmpRingTimer = 0;
    private static int empRingX = 0;
    private static int empRingY = 0;

    private static int daleState = DALE_GROUND;
    private static int daleX = SHACK_WORLD_X + 393216; // +6.0m east of shack door
    private static int daleY = SHACK_GROUND_Y_FALLBACK;
    private static int daleRot = 0;
    private static boolean daleFacingRight = true;
    private static boolean daleMoving = false;
    private static boolean hatOn = true;
    private static int fpDaleStateTimer = 0;
    private static int fpDaleRetractHold = 0;
    private static int dalePeakLiftY = SHACK_GROUND_Y_FALLBACK;
    private static int daleReleaseSpeed = 0;
    private static int fpStaticArcTimer = 0;
    private static int fpPingRingTimer = 0;
    private static int fpPingCycleTimer = 131072; // 2.0s first cheeky ping
    private static GameObj daleProxy = null;
    private static int abductStartX = 0;
    private static int abductStartY = 0;

    // Flying detached silver Tin-Foil Cone particle
    private static boolean hatParticleActive = false;
    private static int hatPartX = 0;
    private static int hatPartY = 0;
    private static int hatPartVx = 0;
    private static int hatPartVy = 0;
    private static int hatPartRot = 0;
    private static int fpHatPartTimer = 0;

    // One-shot per-run Comms / callout gates
    private static boolean discoverTriggered = false;
    private static boolean tinfoilWarnTriggered = false;
    private static boolean dishWarnTriggered = false;
    private static boolean missileJammedPopShown = false;

    // 15s PIRATE RADIO OVERDRIVE + Permanent PIRATE JAMMER timers
    private static int fpOverdriveTimer = 0;
    private static int fpSonarPulsePhase = 0;
    private static int fpScrambleSparkTimer = 0;
    private static int fpSonarScanTimer = 0;
    private static int vfxClockMs = 0;

    // 16-slot Crystal Sonar scratch pool
    private static final int MAX_SONAR_CRYSTALS = 16;
    private static final int[] sonarX = new int[MAX_SONAR_CRYSTALS];
    private static final int[] sonarY = new int[MAX_SONAR_CRYSTALS];
    private static final int[] sonarType = new int[MAX_SONAR_CRYSTALS];
    private static int sonarCount = 0;

    // Scratch buffers (ZERO per-frame heap allocations!)
    private static final int[] tempPos = new int[2];
    private static final int[] tempPos2 = new int[2];
    private static final int[] tempScreen = new int[2];
    private static final int[] tempScreen2 = new int[2];
    private static final int[] tempScaleIn = new int[2];
    private static final int[] tempScaleOut = new int[2];
    private static final ClipRect hudClip = new ClipRect(0, 0, 480, 320);

    private RebornNpcWorld() {
    }

    // =========================================================================
    // PUBLIC LIFECYCLE, CAMPAIGN QUERIES & RUN-STATE PERSISTENCE
    // =========================================================================

    public static void reset() {
        NpcBridge.clearAllNpcProxies();
        shackGroundY = SHACK_GROUND_Y_FALLBACK;
        groundResolved = false;

        shackState = SHACK_INTACT;
        shackHp = SHACK_MAX_HP;
        fpShackHitFlash = 0;
        fpRuinSmokeTimer = 0;
        fpRuinSparkTimer = 0;

        dishState = DISH_MOUNTED;
        dishX = SHACK_WORLD_X;
        dishY = shackGroundY - DISH_MOUNT_OFFSET_Y;
        dishRot = 0;
        fpDishSweepPhase = 0;
        fpDishTimer = 0;
        dishProxy = null;
        fpEmpRingTimer = 0;

        daleState = DALE_GROUND;
        daleX = SHACK_WORLD_X + 393216;
        daleY = shackGroundY;
        daleRot = 0;
        daleFacingRight = false;
        daleMoving = false;
        hatOn = true;
        fpDaleStateTimer = 0;
        fpDaleRetractHold = 0;
        dalePeakLiftY = shackGroundY;
        daleReleaseSpeed = 0;
        fpStaticArcTimer = 0;
        fpPingRingTimer = 0;
        fpPingCycleTimer = 131072;
        daleProxy = null;

        hatParticleActive = false;
        fpHatPartTimer = 0;

        discoverTriggered = false;
        tinfoilWarnTriggered = false;
        dishWarnTriggered = false;
        missileJammedPopShown = false;

        fpOverdriveTimer = 0;
        fpSonarPulsePhase = 0;
        fpScrambleSparkTimer = 0;
        fpSonarScanTimer = 0;
        relay.reset(0);
        vfxClockMs = 0;
        sonarCount = 0;

        RebornGfx.preload(PRELOAD_KEYS);
    }

    public static void onNewRun() {
        reset();
    }

    public static int getShackTileX() {
        return SHACK_TILE_X;
    }

    public static boolean isDaleAvailableThisRun() {
        return daleState != DALE_ABDUCTED && daleState != DALE_DEAD;
    }

    public static boolean isShackIntactThisRun() {
        return shackState == SHACK_INTACT;
    }

    public static boolean isDaleAlive() {
        return daleState != DALE_DEAD;
    }

    public static boolean isDaleAboard() {
        return daleState == DALE_ABDUCTED;
    }

    public static boolean isDishRelayedThisRun() {
        return shackState == SHACK_INTACT && dishState == DISH_MOUNTED && CampaignManager.isRadioDishRelayed();
    }

    /** Reuse one line of the pause dossier. No new permanent HUD elements. */
    public static String getDaleDossierLine() {
        if (!isDaleAlive()) return "51.9 FM - DEAD AIR. DALE RETURNS NEXT RUN.";
        if (isDishRelayedThisRun()) {
            if (!isDaleAboard()) return "51.9 FM LIVE - REEL DALE IN FOR COVER";
            return relay.remaining() > 0 ? "51.9 FM - CARGO COVER RECHARGING"
                    : "51.9 FM - HAUL CARGO TO BREAK A LOCK";
        }
        if (shackState == SHACK_RUIN) {
            return isDaleAboard() ? "51.9 FM - JAMMER ONLY. MAST LOST."
                    : "51.9 FM - MAST LOST. REEL IN DALE.";
        }
        if (dishState == DISH_GRABBED) {
            return relay.sampled() ? "51.9 FM - LOWER DISH TO GREEN SOCKET"
                    : "51.9 FM - LIFT DISH 8M ABOVE ROOF";
        }
        if (dishState == DISH_SHATTERED || dishState == DISH_THROWN) {
            return CampaignManager.isPirateJammerUnlocked() ? "51.9 FM - JAMMER ONLY. RETRY NEXT RUN."
                    : "51.9 FM - WRECK SHACK AND REEL IN DALE";
        }
        if ((CampaignManager.getSideQuestMask() & CampaignManager.SIDE_BIT_DALE_DISCOVERED) == 0) {
            return "51.9 FM - EAST PASTURES, TILE 231";
        }
        return "51.9 FM - LIFT DISH 8M THEN LOWER IT";
    }

    public static boolean isOverdriveActive() {
        return fpOverdriveTimer > 0;
    }

    public static int getOverdriveRemainingSec() {
        if (fpOverdriveTimer <= 0) {
            return 0;
        }
        int sec = (fpOverdriveTimer + 65535) >> 16;
        if (sec > 15) {
            sec = 15;
        }
        return sec;
    }

    public static void saveRunState(DataOutputStream out) throws IOException {
        if (out == null) {
            return;
        }
        out.writeInt(RUNSTATE_VERSION);
        out.writeInt(shackState);
        out.writeInt(shackHp);
        // Never persist a mid-grab/mid-throw shadow proxy state into savegame (P1-V3-01 safe!)
        // P1-V5-01: Never save mid-tractor DALE_ABDUCTING as DALE_ABDUCTED (would lose +650/+350 CR,
        // PIRATE JAMMER unlock & 15s Overdrive on Continue!). Restore unhatted DALE_GROUND cleanly.
        // An interrupted calibration returns to its socket, without credit. A thrown
        // EMP is already spent and may not be duplicated by quitting during flight.
        int safeDishState = (dishState == DISH_MOUNTED || dishState == DISH_GRABBED)
                && shackState == SHACK_INTACT ? DISH_MOUNTED : DISH_SHATTERED;
        int safeDaleState = (daleState == DALE_ABDUCTED || daleState == DALE_DEAD)
                ? daleState : DALE_GROUND;
        out.writeInt(safeDishState);
        out.writeInt(safeDaleState);
        out.writeBoolean(hatOn);
        out.writeBoolean(discoverTriggered);
        out.writeBoolean(tinfoilWarnTriggered);
        out.writeBoolean(dishWarnTriggered);
        out.writeInt(fpOverdriveTimer);
        out.writeInt(relay.remaining());
    }

    public static void loadRunState(DataInputStream in) throws IOException {
        reset();
        if (in == null) {
            return;
        }
        int ver = in.readInt();
        if (ver != 1 && ver != RUNSTATE_VERSION) {
            return;
        }
        int stShack = in.readInt();
        shackState = (stShack == SHACK_RUIN) ? SHACK_RUIN : SHACK_INTACT;
        int hp = in.readInt();
        shackHp = (shackState == SHACK_RUIN) ? 0 : (hp < 1 ? 1 : (hp > SHACK_MAX_HP ? SHACK_MAX_HP : hp));
        int stDish = in.readInt();
        dishState = (stDish == DISH_MOUNTED && shackState == SHACK_INTACT) ? DISH_MOUNTED : DISH_SHATTERED;
        int stDale = in.readInt();
        daleState = (stDale == DALE_ABDUCTED) ? DALE_ABDUCTED
                : ((stDale == DALE_DEAD) ? DALE_DEAD : DALE_GROUND);
        hatOn = in.readBoolean();
        discoverTriggered = in.readBoolean();
        tinfoilWarnTriggered = in.readBoolean();
        dishWarnTriggered = in.readBoolean();
        int od = in.readInt();
        fpOverdriveTimer = (od > 0 && od <= OVERDRIVE_DUR_FP) ? od : 0;
        relay.reset(ver >= 2 ? in.readInt() : 0);
    }

    /**
     * Called by RebornBosses whenever a Ship Tactical Module or Ultimate explodes/fires,
     * allowing Ship Ultimates to smash PARANOIA RADIO SHACK and silence Radio Dale organically!
     */
    public static void onModuleExplosion(int[] pos, int radiusFp, int rawDamage) {
        if (pos == null || radiusFp <= 0) {
            return;
        }
        if (shackState == SHACK_INTACT) {
            int shackCenterY = shackGroundY - SHACK_CENTER_ABOVE_GROUND;
            int dx = pos[0] - SHACK_WORLD_X;
            if (dx < 0) {
                dx = -dx;
            }
            int dy = pos[1] - shackCenterY;
            if (dy < 0) {
                dy = -dy;
            }
            if (dx <= (SHACK_WORLD_W >> 1) + radiusFp && dy <= (SHACK_WORLD_H >> 1) + radiusFp) {
                int dmg = (rawDamage > 0) ? rawDamage : 60;
                if (dmg < 50) {
                    dmg = 50;
                } else if (dmg > 80) {
                    dmg = 80;
                }
                damageShack(dmg, pos[0], pos[1], false);
            }
        }
        if (daleState == DALE_GROUND || daleState == DALE_DIZZY || daleState == DALE_THROWN) {
            int ddx = pos[0] - daleX;
            if (ddx < 0) {
                ddx = -ddx;
            }
            int ddy = pos[1] - (daleY - (DALE_WORLD_SIZE >> 1));
            if (ddy < 0) {
                ddy = -ddy;
            }
            if (ddx <= radiusFp + 163840 && ddy <= radiusFp + 163840) {
                killRadioDale(daleX, daleY - 98304);
            }
        }
    }

    // =========================================================================
    // FRAME UPDATE (GAME LOGIC PROCESS)
    // =========================================================================

    public static void process(GameLogic game) {
        if (game == null || GameLogic.world == null || GameLogic.player == null) {
            return;
        }
        if (game.gameState != 2) {
            return;
        }
        int dt = GameApp.fp_deltatime;
        if (dt <= 0) {
            return;
        }
        if (dt > 13107) {
            dt = 13107;
        }
        long ldt = dt;
        vfxClockMs = (vfxClockMs + ((dt * 1000) >> 16)) & 0x3FFFFFFF;

        if (!groundResolved) {
            resolveGroundHeight();
        }

        // Timers
        if (fpShackHitFlash > 0) {
            fpShackHitFlash = fpShackHitFlash > dt ? fpShackHitFlash - dt : 0;
        }
        if (fpEmpRingTimer > 0) {
            fpEmpRingTimer = fpEmpRingTimer > dt ? fpEmpRingTimer - dt : 0;
        }
        if (fpStaticArcTimer > 0) {
            fpStaticArcTimer = fpStaticArcTimer > dt ? fpStaticArcTimer - dt : 0;
        }
        if (fpPingRingTimer > 0) {
            fpPingRingTimer = fpPingRingTimer > dt ? fpPingRingTimer - dt : 0;
        }

        ObjPlayer player = GameLogic.player;

        // 1. Flying detached Tin-Foil Cone particle physics
        updateHatParticle(dt);

        // A living operator and an intact, calibrated mast can scramble an actual
        // closing lock while the claw is busy. No passive procs while flying empty.
        boolean linked = isDaleAboard() && isDishRelayedThisRun() && fpOverdriveTimer == 0;
        if (relay.shouldScan(dt, linked, linked && NpcBridge.carriesRadioCargo(player))
                && NpcBridge.hasIncomingLock(player)) {
            relay.rescue();
            fpOverdriveTimer = RadioRelay.RESCUE_DURATION;
            fpSonarPulsePhase = 0;
            fpSonarScanTimer = 0;
            missileJammedPopShown = true;
            NpcBridge.showWorldText("DALE: GOT THAT ONE!", 0xFF98FFBA,
                    player.fpPos[0], player.fpPos[1] - (3 << 16));
            PlatformBridge.triggerHaptic(16);
        }

        // 3. Active 15.0s PIRATE RADIO OVERDRIVE (AA Missile Scrambler + Nevada Crystal Sonar)
        updateOverdriveBuff(player, dt);

        // Fast horizontal distance cull for shack/dish/dale AI when player is far across Nevada
        int dxPlayerShack = player.fpPos[0] - SHACK_WORLD_X;
        int absDxShack = dxPlayerShack < 0 ? -dxPlayerShack : dxPlayerShack;
        boolean nearLandmark = absDxShack <= 3276800; // within 50.0m

        // Give the pilot a warning before reaching the roof. Never page a pilot in the cave.
        if (!discoverTriggered && absDxShack <= (80 << 16) && player.fpPos[1] <= shackGroundY
                && isDaleAvailableThisRun()) {
            discoverTriggered = true;
            CampaignManager.onRadioDaleDiscovered();
        }

        // 5. Shack Destruction & Ambient Ruin Smoke/Sparks
        if (shackState == SHACK_INTACT && nearLandmark) {
            int shackCenterY = shackGroundY - SHACK_CENTER_ABOVE_GROUND;
            int impactDmg = NpcBridge.scanThrownImpactOnShack(
                    SHACK_WORLD_X, shackCenterY, SHACK_WORLD_W >> 1, SHACK_WORLD_H >> 1, dt, tempPos);
            if (impactDmg > 0) {
                damageShack(impactDmg, tempPos[0], tempPos[1], false);
            }
        } else if (shackState == SHACK_RUIN && absDxShack <= 2621440) { // within 40m
            fpRuinSmokeTimer -= dt;
            if (fpRuinSmokeTimer <= 0) {
                fpRuinSmokeTimer = 62259; // 0.95s
                tempPos[0] = SHACK_WORLD_X + (((vfxClockMs & 1) == 0) ? -196608 : 196608);
                tempPos[1] = shackGroundY - 262144;
                BossBridge.spawnEffect(((vfxClockMs & 2) == 0) ? 14 : 15, 1, tempPos, 78643);
            }
            fpRuinSparkTimer -= dt;
            if (fpRuinSparkTimer <= 0) {
                fpRuinSparkTimer = 117965; // 1.8s
                tempPos[0] = SHACK_WORLD_X + 131072;
                tempPos[1] = shackGroundY - 196608;
                BossBridge.spawnEffect(46, 2, tempPos, 58982);
            }
        }

        // Claw grab eligibility shared by Dish & Dale
        boolean canClawGrab = (player.crashState == 0
                && player.grabbedObj == null
                && (player.chainState == ObjPlayer.eChainStateExpanding || player.chainState == ObjPlayer.eChainStateDown)
                && player.clawState == ObjPlayer.eClawStateOpen
                && player.fpGrabLockTimer <= 0);
        int baseGrabR = canClawGrab ? BossBridge.getClawGrabRadiusForSatellite() : 0;

        // 6. Rooftop Signal Dish lifecycle
        canClawGrab = updateSignalDish(player, dt, ldt, absDxShack, canClawGrab, baseGrabR);

        // 7. Radio Dale AI, Grab, Tin-Foil Shield, Whip-Slam & Tractor Abduction
        updateRadioDale(player, dt, ldt, absDxShack, canClawGrab, baseGrabR);
    }

    private static void resolveGroundHeight() {
        int gy = NpcBridge.getTerrainGroundY(SHACK_WORLD_X, SHACK_GROUND_Y_FALLBACK);
        if (gy > 65536) {
            shackGroundY = gy;
            groundResolved = true;
            if (dishState == DISH_MOUNTED) {
                dishX = SHACK_WORLD_X;
                dishY = shackGroundY - DISH_MOUNT_OFFSET_Y;
            }
            if (daleState == DALE_GROUND || daleState == DALE_DIZZY) {
                daleY = NpcBridge.getTerrainGroundY(daleX, shackGroundY);
            }
        }
    }

    private static boolean updateSignalDish(
            ObjPlayer player, int dt, long ldt, int absDxShack, boolean canClawGrab, int baseGrabR) {
        if (dishState == DISH_SHATTERED) {
            return canClawGrab;
        }
        if (dishState == DISH_MOUNTED) {
            if (shackState == SHACK_RUIN) {
                dishState = DISH_SHATTERED;
                return canClawGrab;
            }
            dishX = SHACK_WORLD_X;
            dishY = shackGroundY - DISH_MOUNT_OFFSET_Y;

            // Sweep +-42 deg @ 0.45Hz when idle; spin excited 360 deg @ 1.1 rev/s when player <= 38m!
            if (absDxShack <= 2490368) {
                dishRot = (dishRot + (int) ((18454937L * ldt) >> 16)) & ANGLE_MASK;
            } else {
                fpDishSweepPhase = (fpDishSweepPhase + (int) ((7549747L * ldt) >> 16)) & ANGLE_MASK;
                dishRot = ((int) (((long) FixedPoint.sinLut(fpDishSweepPhase) * 1957342L) >> 16)) & ANGLE_MASK;
            }

            // Claw snatch to RIP Dish off roof!
            if (!isDishRelayedThisRun() && canClawGrab && absDxShack <= 2490368) {
                tempPos[0] = dishX;
                tempPos[1] = dishY;
                if (GameObj.isPointInsideRangeOfPoint(player.fpPosClawGrab, tempPos, baseGrabR + 157286)) { // +2.4m
                    GameObj proxy = NpcBridge.spawnNpcProxy(NpcBridge.SLOT_DISH, dishX, dishY, DISH_MASS_FP);
                    if (proxy != null && NpcBridge.attachProxyToPlayerClaw(player, proxy, 59, true)) {
                        dishProxy = proxy;
                        dishState = DISH_GRABBED;
                        relay.startLift();
                        if (!dishWarnTriggered) RebornShipSystems.onClawMasteryAction(1);
                        PlatformBridge.triggerHaptic(28);
                        BossBridge.spawnEffect(22, 3, tempPos, 78643);
                        BossBridge.spawnEffect(37, 2, tempPos, 78643);
                        NpcBridge.showWorldText(STR_DISH_RIPPED, 0xFF39FF88, dishX, dishY - 98304);
                        dishWarnTriggered = true;
                        return false;
                    } else if (proxy != null) {
                        NpcBridge.releaseNpcProxy(NpcBridge.SLOT_DISH);
                    }
                }
            }
        } else if (dishState == DISH_GRABBED) {
            GameObj proxy = dishProxy;
            if (proxy == null || proxy.deleted) {
                NpcBridge.releaseNpcProxy(NpcBridge.SLOT_DISH);
                dishProxy = null;
                dishState = shackState == SHACK_INTACT ? DISH_MOUNTED : DISH_SHATTERED;
                dishX = SHACK_WORLD_X;
                dishY = shackGroundY - DISH_MOUNT_OFFSET_Y;
                return canClawGrab;
            }
            dishX = proxy.fpPos[0];
            dishY = proxy.fpPos[1];
            dishRot = proxy.fpRot;
            int action = relay.guide(dishX - SHACK_WORLD_X, dishY - (shackGroundY - DISH_MOUNT_OFFSET_Y),
                    proxy.fpVel == null ? 0 : proxy.fpVel[0], proxy.fpVel == null ? 0 : proxy.fpVel[1],
                    player.grabbedObj == proxy, shackState == SHACK_INTACT && player.crashState == 0);
            if (action == RadioRelay.SAMPLED) {
                PlatformBridge.triggerHaptic(12);
                NpcBridge.showWorldText("LOWER TO GREEN SOCKET", 0xFF39FF88, dishX, dishY - (3 << 16));
            } else if (action == RadioRelay.TUNE || action == RadioRelay.RESEAT) {
                returnDishToRoof(action == RadioRelay.TUNE);
                return false;
            } else if (action == RadioRelay.THROW) {
                dishState = DISH_THROWN;
                fpDishTimer = 262144; // 4.0s flight fuse
            }
        } else if (dishState == DISH_THROWN) {
            GameObj proxy = dishProxy;
            if (proxy == null || proxy.deleted) {
                detonateThrownDish(dishX, dishY, false);
                return canClawGrab;
            }
            dishX = proxy.fpPos[0];
            dishY = proxy.fpPos[1];
            dishRot = (dishRot + (int) ((20971520L * ldt) >> 16)) & ANGLE_MASK;
            fpDishTimer -= dt;

            // Check direct 1-shot DISH OVERLOAD impact into intact PARANOIA RADIO SHACK!
            if (shackState == SHACK_INTACT) {
                int shackCenterY = shackGroundY - SHACK_CENTER_ABOVE_GROUND;
                int dx = dishX - SHACK_WORLD_X;
                if (dx < 0) {
                    dx = -dx;
                }
                int dy = dishY - shackCenterY;
                if (dy < 0) {
                    dy = -dy;
                }
                if (dx <= (SHACK_WORLD_W >> 1) + 98304 && dy <= (SHACK_WORLD_H >> 1) + 98304) {
                    detonateThrownDish(dishX, dishY, true);
                    return canClawGrab;
                }
            }

            // Check hostile enemy impact, ground impact, rest, or fuse timeout -> 12m Pirate EMP Shock Burst!
            int groundAtDish = NpcBridge.getTerrainGroundY(dishX, shackGroundY);
            boolean hitEnemy = NpcBridge.isThrownDishHittingEnemy(dishX, dishY, 163840);
            boolean hitGround = (dishY >= groundAtDish - 65536) || proxy.atRest;
            if (hitEnemy || hitGround || fpDishTimer <= 0) {
                detonateThrownDish(dishX, dishY, false);
            }
        }
        return canClawGrab;
    }

    private static void returnDishToRoof(boolean tuned) {
        NpcBridge.releaseNpcProxy(NpcBridge.SLOT_DISH);
        dishProxy = null;
        dishState = DISH_MOUNTED;
        dishX = SHACK_WORLD_X;
        dishY = shackGroundY - DISH_MOUNT_OFFSET_Y;
        dishRot = 0;
        if (!tuned) {
            NpcBridge.showWorldText("TRY AGAIN - LIFT 8M", 0xFFFFB038, dishX, dishY - (3 << 16));
            return;
        }
        boolean unlocked = CampaignManager.onRadioDishRelayed();
        PlatformBridge.triggerHaptic(28);
        SoundBank.sfxPlay(41, false, 85, 0);
        NpcBridge.showWorldText(isDaleAvailableThisRun() ? "51.9 LIVE - REEL DALE IN"
                : "51.9 FM LIVE", 0xFF39FF88, dishX, dishY - (3 << 16));
        if (unlocked) NpcBridge.showFixedBanner(STR_JAMMER_UNLOCKED, 0xFF39FF88, true);
    }

    private static void detonateThrownDish(int wx, int wy, boolean hitShack) {
        NpcBridge.releaseNpcProxy(NpcBridge.SLOT_DISH);
        dishProxy = null;
        dishState = DISH_SHATTERED;

        empRingX = wx;
        empRingY = wy;
        fpEmpRingTimer = 29491; // 0.45s expanding cyan-lime EMP ring
        tempPos[0] = wx;
        tempPos[1] = wy;

        if (hitShack) {
            damageShack(SHACK_MAX_HP, wx, wy, true);
            NpcBridge.detonatePirateEmpBurst(tempPos, DISH_EMP_RADIUS);
            RebornShipSystems.onClawMasteryAction(2);
        } else {
            int hits = NpcBridge.detonatePirateEmpBurst(tempPos, DISH_EMP_RADIUS);
            PlatformBridge.triggerHaptic(32);
            NpcBridge.requestScreenShake(114688);
            if (hits > 0) {
                RebornShipSystems.onClawMasteryAction(2);
                NpcBridge.showWorldText(STR_PIRATE_EMP, 0xFF38E8FF, wx, wy - 98304);
            }
        }
    }

    private static void damageShack(int dmg, int hitX, int hitY, boolean dishOverload) {
        if (shackState != SHACK_INTACT || dmg <= 0) {
            return;
        }
        shackHp -= dmg;
        fpShackHitFlash = 9830;
        tempPos[0] = hitX;
        tempPos[1] = hitY;
        BossBridge.spawnEffect(23, 3, tempPos, 78643);
        BossBridge.spawnEffect(22, 3, tempPos, 65536);

        // Any Shack damage blows Dale's Tin-Foil Shield clean off!
        if (hatOn && isDaleAvailableThisRun()) {
            popTinFoilHat(true);
        }

        if (shackHp > 0) {
            SoundBank.sfxPlay(70, false, 92, 0);
            NpcBridge.requestScreenShake(78643);
            PlatformBridge.triggerHaptic(24);
            return;
        }

        // Collapse into smoking ruin!
        shackHp = 0;
        shackState = SHACK_RUIN;
        if (dishState == DISH_MOUNTED) {
            dishState = DISH_SHATTERED;
        }
        tempPos[0] = SHACK_WORLD_X;
        tempPos[1] = shackGroundY - 196608;
        BossBridge.spawnEffect(2, 2, tempPos, 114688);  // Large explosion
        BossBridge.spawnEffect(3, 3, tempPos, 114688);  // Smoke cloud
        BossBridge.spawnEffect(22, 6, tempPos, 98304);  // Neon sparks
        SoundBank.sfxPlay(132, false, 100, 0);          // Building collapse
        NpcBridge.requestScreenShake(163840);
        PlatformBridge.triggerHaptic(48);
        if (GameLogic.player != null) {
            GameLogic.player.awardPointsOnly(2500);
        }
        // E-04: Full +400 CR payout ONE-TIME per save; repeat runs pay capped +50 CR!
        boolean firstShack = !CampaignManager.isRadioShackWrecked();
        boolean justCompleted = CampaignManager.onRadioShackWrecked();
        if (firstShack) {
            NpcBridge.spawnShackWreckageCrystals(SHACK_WORLD_X, shackGroundY); // 1 Blue + 3 Green = +400 CR homing!
            NpcBridge.showWorldText(dishOverload ? STR_DISH_OVERLOAD : STR_SHACK_WRECKED,
                    0xFFFFB038, SHACK_WORLD_X, shackGroundY - 393216);
        } else {
            NpcBridge.spawnHomingCrystalBurst(SHACK_WORLD_X, shackGroundY - 98304, 0, 1); // 1 Green = +50 CR repeat!
            NpcBridge.showWorldText(dishOverload ? STR_DISH_OVERLOAD_REPEAT : STR_SHACK_REPEAT,
                    0xFFFFB038, SHACK_WORLD_X, shackGroundY - 393216);
        }
        if (justCompleted && GameApp.gameScreen != null) {
            try {
                GameApp.gameScreen.addWorldTextMessageFixed(STR_JAMMER_UNLOCKED, 0xFF39FF88, true);
            } catch (Throwable ignore) {
            }
        }
    }

    private static void updateRadioDale(
            ObjPlayer player, int dt, long ldt, int absDxShack, boolean canClawGrab, int baseGrabR) {
        if (daleState == DALE_ABDUCTED || daleState == DALE_DEAD) {
            return;
        }
        int dxPlayerDale = player.fpPos[0] - daleX;
        int absDxDale = dxPlayerDale < 0 ? -dxPlayerDale : dxPlayerDale;

        if (daleState == DALE_GROUND) {
            daleRot = 0;
            daleMoving = false;
            // Stay near the transmitter until picked up. No chasing traffic to the next town.
            if (absDxDale <= 2752512 && absDxShack <= (32 << 16)) {
                daleFacingRight = dxPlayerDale >= 0;
                if (absDxDale > 262144) { // > 4.0m -> sprint!
                    int step = (int) (((long) DALE_RUN_SPEED * ldt) >> 16);
                    int nextX = clampDaleWorldX(daleX + (dxPlayerDale > 0 ? step : -step));
                    int nextGy = NpcBridge.getTerrainGroundY(nextX, daleY);
                    int slopeDy = nextGy - daleY;
                    if (slopeDy < 0) {
                        slopeDy = -slopeDy;
                    }
                    if (nextX != daleX && slopeDy <= 262144 && !BossBridge.isPointInSolidTerrain(nextX, nextGy - 65536)) {
                        daleX = nextX;
                        daleY = nextGy;
                        daleMoving = true;
                    }
                } else {
                    daleY = NpcBridge.getTerrainGroundY(daleX, daleY);
                }

                // Cheeky harmless green-amber TINFOIL PING pulse every 3.4s while Shack intact
                if (shackState == SHACK_INTACT && absDxDale <= 2097152) {
                    fpPingCycleTimer -= dt;
                    if (fpPingCycleTimer <= 0) {
                        fpPingCycleTimer = 222822; // 3.4s
                        fpPingRingTimer = 39322;   // 0.60s expanding ring
                    }
                }
            }

            // Lethal hit scan (thrown cars/tanks/crates/rockets/explosions kill Dale cleanly!)
            if (absDxDale <= 3276800 && NpcBridge.scanLethalImpactOnDale(daleX, daleY - (DALE_WORLD_SIZE >> 1), 131072)) {
                killRadioDale(daleX, daleY - 98304);
                return;
            }

            // Try claw grab anywhere on map!
            if (canClawGrab && absDxDale <= 3276800) {
                tryClawGrabDale(player, baseGrabR);
            }
        } else if (daleState == DALE_DIZZY) {
            daleRot = 0;
            daleMoving = false;
            daleY = NpcBridge.getTerrainGroundY(daleX, daleY);
            if (absDxDale <= 3276800 && NpcBridge.scanLethalImpactOnDale(daleX, daleY - (DALE_WORLD_SIZE >> 1), 131072)) {
                killRadioDale(daleX, daleY - 98304);
                return;
            }
            fpDaleStateTimer -= dt;
            if (fpDaleStateTimer <= 0) {
                daleState = DALE_GROUND;
            }
            if (canClawGrab && absDxDale <= 3670016) {
                tryClawGrabDale(player, baseGrabR);
            }
        } else if (daleState == DALE_GRABBED) {
            GameObj proxy = daleProxy;
            if (proxy == null || proxy.deleted) {
                NpcBridge.releaseNpcProxy(NpcBridge.SLOT_DALE);
                daleProxy = null;
                daleState = DALE_GROUND;
                daleY = NpcBridge.getTerrainGroundY(daleX, shackGroundY);
                return;
            }
            daleX = proxy.fpPos[0];
            daleY = proxy.fpPos[1];
            if (daleY < dalePeakLiftY) {
                dalePeakLiftY = daleY;
            }
            // Lively +-18 deg comic flailing wobble
            daleRot = ((int) (((long) FixedPoint.sinLut((vfxClockMs * 65536) & ANGLE_MASK) * 838860L) >> 16)) & ANGLE_MASK;

            // Player whipped / released Dale -> DALE_THROWN!
            if (player.grabbedObj != proxy) {
                daleState = DALE_THROWN;
                fpDaleStateTimer = 294912; // 4.5s max air time safety
                daleReleaseSpeed = (proxy.fpVel != null) ? VecMath.len2d(proxy.fpVel) : 0;
                return;
            }

            // 1st whip/shake while grabbed pops the Tin-Foil Shield cleanly!
            if (hatOn && proxy.fpVel != null && VecMath.len2d(proxy.fpVel) >= 917504) { // >= 14 m/s shake
                popTinFoilHat(false);
            }

            // Smooth abduction when carried up to saucer hull (ZERO endless bounce frustration!)
            tempPos[0] = daleX;
            tempPos[1] = daleY;
            boolean retracting = (player.chainState == ObjPlayer.eChainStateCollapsing
                    || player.chainState == ObjPlayer.eChainStateUp);
            if (hatOn) {
                boolean nearSaucer = GameObj.isPointInsideRangeOfPoint(tempPos, player.fpPos, 491520)
                        || (retracting && GameObj.isPointInsideRangeOfPoint(tempPos, player.fpPos, 589824));
                if (nearSaucer) {
                    if (fpDaleRetractHold == 0) {
                        fpStaticArcTimer = 29491; // 0.45s crackling silver-cyan static arc before pop
                        BossBridge.spawnEffect(46, 3, tempPos, 65536);
                        SoundBank.sfxPlay(80, false, 85, 0);
                        PlatformBridge.triggerHaptic(18);
                        tinfoilWarnTriggered = true;
                    }
                    fpDaleRetractHold += dt;
                    if (fpDaleRetractHold >= 29491) { // 0.45s -> auto-pop tin-foil hat & beam Dale in smoothly!
                        popTinFoilHat(false);
                        beginDaleAbduction(player);
                    }
                } else {
                    fpDaleRetractHold = 0;
                }
            } else {
                boolean closeToHull = GameObj.isPointInsideRangeOfPoint(tempPos, player.fpPos, 406323);
                if (retracting && GameObj.isPointInsideRangeOfPoint(tempPos, player.fpPos, 524288)) {
                    fpDaleRetractHold += dt;
                } else {
                    fpDaleRetractHold = 0;
                }
                if (closeToHull || fpDaleRetractHold >= 16384) {
                    beginDaleAbduction(player);
                }
            }
        } else if (daleState == DALE_THROWN) {
            GameObj proxy = daleProxy;
            if (proxy == null || proxy.deleted) {
                landThrownDale(false);
                return;
            }
            daleX = proxy.fpPos[0];
            daleY = proxy.fpPos[1];
            if (daleY < dalePeakLiftY) {
                dalePeakLiftY = daleY;
            }
            int curSpd = (proxy.fpVel != null) ? VecMath.len2d(proxy.fpVel) : 0;
            if (curSpd > daleReleaseSpeed) {
                daleReleaseSpeed = curSpd;
            }
            daleRot = (daleRot + (int) ((22020096L * ldt) >> 16)) & ANGLE_MASK;
            fpDaleStateTimer -= dt;

            // Throwing Dale into intact PARANOIA RADIO SHACK damages Shack (45 HP) AND kills Dale!
            if (shackState == SHACK_INTACT) {
                int scY = shackGroundY - SHACK_CENTER_ABOVE_GROUND;
                int sdx = daleX - SHACK_WORLD_X;
                int sdy = daleY - scY;
                if (sdx < 0) sdx = -sdx;
                if (sdy < 0) sdy = -sdy;
                if (sdx <= (SHACK_WORLD_W >> 1) + 98304 && sdy <= (SHACK_WORLD_H >> 1) + 98304
                        && daleReleaseSpeed >= 327680) { // >= 5 m/s
                    damageShack(45, daleX, daleY, false);
                    killRadioDale(daleX, daleY);
                    return;
                }
            }

            int groundAtDale = NpcBridge.getTerrainGroundY(daleX, shackGroundY);
            boolean hitWall = BossBridge.isPointInSolidTerrain(daleX, daleY);
            if (hitWall || daleY >= groundAtDale - 40960 || proxy.atRest || fpDaleStateTimer <= 0) {
                landThrownDale(hitWall);
            }
        } else if (daleState == DALE_ABDUCTING) {
            fpDaleStateTimer += dt;
            int progFP = (int) ((((long) fpDaleStateTimer) << 16) / (long) ABDUCT_DUR_FP);
            if (progFP > FP_ONE) {
                progFP = FP_ONE;
            }
            daleX = abductStartX + (int) (((long) (player.fpPos[0] - abductStartX) * (long) progFP) >> 16);
            daleY = abductStartY + (int) (((long) (player.fpPos[1] - abductStartY) * (long) progFP) >> 16);
            daleRot = (daleRot + (int) ((16777216L * ldt) >> 16)) & ANGLE_MASK;
            if (fpDaleStateTimer >= ABDUCT_DUR_FP) {
                completeDaleAbduction(player);
            }
        }
    }

    private static int clampDaleWorldX(int fpX) {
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

    private static void tryClawGrabDale(ObjPlayer player, int baseGrabR) {
        tempPos[0] = daleX;
        tempPos[1] = daleY - (DALE_WORLD_SIZE >> 1);
        if (GameObj.isPointInsideRangeOfPoint(player.fpPosClawGrab, tempPos, baseGrabR + 117965)) { // +1.8m
            GameObj proxy = NpcBridge.spawnNpcProxy(NpcBridge.SLOT_DALE, tempPos[0], tempPos[1], DALE_MASS_FP);
            if (proxy != null && NpcBridge.attachProxyToPlayerClaw(player, proxy, 85, false)) {
                daleProxy = proxy;
                daleState = DALE_GRABBED;
                dalePeakLiftY = tempPos[1];
                daleReleaseSpeed = 0;
                fpDaleRetractHold = 0;
                SoundBank.sfxPlay(138, false, 95, 0); // sfxRedneckPickedUpByUFO
                PlatformBridge.triggerHaptic(22);
            } else if (proxy != null) {
                NpcBridge.releaseNpcProxy(NpcBridge.SLOT_DALE);
            }
        }
    }

    private static void landThrownDale(boolean hitWall) {
        NpcBridge.releaseNpcProxy(NpcBridge.SLOT_DALE);
        daleProxy = null;
        // Carry & drop anywhere on the Nevada map (ZERO teleport clamp back to Shack!)
        daleX = clampDaleWorldX(daleX);
        int groundAtDale = NpcBridge.getTerrainGroundY(daleX, shackGroundY);
        int fallHeight = groundAtDale - dalePeakLiftY;

        // High-speed throw/slam (>= 10 m/s) OR high drop (>= 4.0m) OR fast wall impact KILLS Dale cleanly!
        if (daleReleaseSpeed >= 655360 || fallHeight >= 262144 || (hitWall && daleReleaseSpeed >= 393216)) {
            int deathY = hitWall ? daleY : groundAtDale;
            killRadioDale(daleX, deathY - 65536);
            return;
        }

        // Gentle drop anywhere on map -> pops tin-foil hat on 1st drop/throw and hops back up cleanly!
        daleY = groundAtDale;
        daleRot = 0;
        SoundBank.sfxPlay(8, false, 92, 0); // sfxImpactBodyOnGround1
        if (hatOn) {
            popTinFoilHat(false);
        }
        daleState = DALE_DIZZY;
        fpDaleStateTimer = 52429; // brief 0.8s tumble before standing up where dropped!
    }

    private static void killRadioDale(int wx, int wy) {
        if (daleState == DALE_DEAD || daleState == DALE_ABDUCTED) {
            return;
        }
        NpcBridge.releaseNpcProxy(NpcBridge.SLOT_DALE);
        daleProxy = null;
        daleState = DALE_DEAD;
        daleX = clampDaleWorldX(wx);
        daleY = wy;

        if (hatOn) {
            popTinFoilHat(true);
        }

        tempPos[0] = wx;
        tempPos[1] = wy;
        BossBridge.spawnEffect(19, 1, tempPos, 65536);  // Vanilla cartoon human splat burst
        BossBridge.spawnEffect(22, 5, tempPos, 78643);  // Radio sparks
        BossBridge.spawnEffect(46, 4, tempPos, 65536);  // Static arcs
        SoundBank.sfxPlay(6, false, 100, 0);            // Vanilla human splat SFX
        SoundBank.sfxPlay(8, false, 90, 0);             // Thud impact
        NpcBridge.requestScreenShake(98304);
        PlatformBridge.triggerHaptic(36);

        if (GameLogic.player != null) {
            GameLogic.player.awardPointsOnly(1500);
        }
        int greenDrops = CampaignManager.isRadioDaleAbductedOnce() ? 1 : 3;
        NpcBridge.spawnHomingCrystalBurst(wx, wy - 65536, 0, greenDrops); // +150 CR first time, +50 CR capped repeat!
        NpcBridge.showWorldText(STR_DALE_SILENCED, 0xFFFFB038, wx, wy - 196608);
    }

    private static void popTinFoilHat(boolean fromShackBlast) {
        hatOn = false;
        hatParticleActive = true;
        hatPartX = daleX;
        hatPartY = daleY - DALE_WORLD_SIZE;
        hatPartVx = (daleFacingRight ? -589824 : 589824); // 9 m/s sideways spin-off
        hatPartVy = -1441792;                             // -22 m/s skyward pop!
        hatPartRot = 0;
        fpHatPartTimer = 144179;                          // 2.2s visible spinning arc

        tempPos[0] = hatPartX;
        tempPos[1] = hatPartY;
        BossBridge.spawnEffect(45, 3, tempPos, 78643);
        BossBridge.spawnEffect(46, 4, tempPos, 78643);
        SoundBank.sfxPlay(70, false, 95, 0); // foil crinkle/pop
        PlatformBridge.triggerHaptic(32);
        if (!fromShackBlast) {
            NpcBridge.showWorldText(STR_TINFOIL_POPPED, 0xFF39FF88, daleX, daleY - 262144);
        }
    }

    private static void beginDaleAbduction(ObjPlayer player) {
        NpcBridge.releaseNpcProxy(NpcBridge.SLOT_DALE);
        daleProxy = null;
        daleState = DALE_ABDUCTING;
        fpDaleStateTimer = 0;
        abductStartX = daleX;
        abductStartY = daleY;
        tempPos[0] = daleX;
        tempPos[1] = daleY;
        BossBridge.spawnEffect(21, 2, tempPos, 85196); // ePresetRing
        SoundBank.sfxPlay(126, false, 100, 0);         // sfxShipSuction
        PlatformBridge.triggerHaptic(30);
    }

    private static void completeDaleAbduction(ObjPlayer player) {
        daleState = DALE_ABDUCTED;
        fpOverdriveTimer = OVERDRIVE_DUR_FP;
        fpSonarPulsePhase = 0;
        fpSonarScanTimer = 0;
        missileJammedPopShown = false;

        SoundBank.sfxPlay(41, false, 100, 0);  // sfxShipLevelUp
        SoundBank.sfxPlay(103, false, 100, 0); // sfxCivilianMaleSuckedIntoUFO
        PlatformBridge.triggerHaptic(50);

        player.awardPointsOnly(5000);
        NpcBridge.healPlayerPercent(player, 25);
        // E-04: Full +500 CR payout ONE-TIME per save; repeat runs pay capped +50 CR + 15s Pirate Overdrive!
        boolean firstDale = !CampaignManager.isRadioDaleAbductedOnce();
        boolean justCompleted = CampaignManager.onRadioDaleAbducted();
        if (firstDale) {
            NpcBridge.spawnHomingCrystalBurst(player.fpPos[0], player.fpPos[1] + 98304, 0, 5);
            CampaignManager.grantSideQuestCrystals(250, null);
            NpcBridge.showWorldText(STR_ABDUCTED_DALE, 0xFF39FF88, player.fpPos[0], player.fpPos[1] - 196608);
        } else {
            NpcBridge.spawnHomingCrystalBurst(player.fpPos[0], player.fpPos[1] + 98304, 0, 1);
            NpcBridge.showWorldText(STR_ABDUCTED_DALE_REPEAT, 0xFF39FF88, player.fpPos[0], player.fpPos[1] - 196608);
        }
        if (justCompleted && GameApp.gameScreen != null) {
            try {
                GameApp.gameScreen.addWorldTextMessageFixed(STR_JAMMER_UNLOCKED, 0xFF39FF88, true);
            } catch (Throwable ignore) {
            }
        }
    }

    private static void updateHatParticle(int dt) {
        if (!hatParticleActive) {
            return;
        }
        long ldt = dt;
        fpHatPartTimer -= dt;
        if (fpHatPartTimer <= 0) {
            hatParticleActive = false;
            return;
        }
        hatPartVy += (int) ((2293760L * ldt) >> 16); // gravity
        hatPartX += (int) (((long) hatPartVx * ldt) >> 16);
        hatPartY += (int) (((long) hatPartVy * ldt) >> 16);
        hatPartRot = (hatPartRot + (int) ((26214400L * ldt) >> 16)) & ANGLE_MASK;
    }

    private static void updateOverdriveBuff(ObjPlayer player, int dt) {
        if (fpOverdriveTimer <= 0) {
            sonarCount = 0;
            return;
        }
        fpOverdriveTimer = fpOverdriveTimer > dt ? fpOverdriveTimer - dt : 0;
        if (fpOverdriveTimer == 0) {
            sonarCount = 0;
            return;
        }

        // Expanding 1.6s sonar pulse cycle
        fpSonarPulsePhase = (fpSonarPulsePhase + (int) ((40960L * (long) dt) >> 16)) & 0xFFFF;

        // Scramble nearby hostile rockets every frame (sparks throttled to 0.15s)
        fpScrambleSparkTimer -= dt;
        boolean emitSparks = false;
        if (fpScrambleSparkTimer <= 0) {
            fpScrambleSparkTimer = 9830; // 0.15s
            emitSparks = true;
        }
        int scrambled = NpcBridge.scrambleNearbyHostileRockets(
                player.fpPos, SCRAMBLE_RADIUS, dt, vfxClockMs, emitSparks);
        if (scrambled > 0 && !missileJammedPopShown) {
            missileJammedPopShown = true;
            NpcBridge.showWorldText(STR_MISSILE_JAMMED, 0xFF39FF88, player.fpPos[0], player.fpPos[1] - 196608);
        }

        // Scan nearby crystals every 0.25s into zero-alloc sonar pool
        fpSonarScanTimer -= dt;
        if (fpSonarScanTimer <= 0) {
            fpSonarScanTimer = 16384; // 0.25s
            sonarCount = NpcBridge.scanNearbyCrystals(
                    player.fpPos, SONAR_SCAN_RADIUS, sonarX, sonarY, sonarType, MAX_SONAR_CRYSTALS);
        }
    }

    // =========================================================================
    // WORLD RENDERING — PASS 1: BEHIND PLAYER SAUCER & CLAW (GameScreen Hook!)
    // =========================================================================

    public static void paintWorldBehindPlayer(fgolGraphics g) {
        if (g == null || GameLogic.world == null || GameLogic.player == null) {
            return;
        }
        if (!isWorldXSafeForScreen(SHACK_WORLD_X) && !isWorldXSafeForScreen(daleX)) {
            return;
        }
        RebornGfx.resetGraphicsState(g);

        // 1. PARANOIA RADIO SHACK (3D Intact or Wrecked Ruin — sandbag base y=248/256 locked dead-flush on ground!)
        int shackCenterY = shackGroundY - SHACK_CENTER_ABOVE_GROUND;
        tempPos[0] = SHACK_WORLD_X;
        tempPos[1] = shackCenterY;
        if (safeWorldToScreenPos(tempScreen, tempPos)) {
            int sx = tempScreen[0];
            int sy = tempScreen[1];
            tempScaleIn[0] = SHACK_WORLD_W;
            tempScaleIn[1] = SHACK_WORLD_H;
            TiledLevel.worldToScreenScale(tempScaleOut, tempScaleIn);
            int drawW = tempScaleOut[0];
            int drawH = tempScaleOut[1];
            if (drawW < 40) {
                drawW = 40;
            }
            if (drawH < 20) {
                drawH = 20;
            }

            String shackKey = (shackState == SHACK_INTACT) ? KEY_SHACK : KEY_SHACK_RUIN;
            if (RebornGfx.hasAsset(shackKey)) {
                RebornGfx.drawSprite(g, shackKey, sx, sy, drawW, drawH, 0, false, 0xFFFFFFFF, RebornGfx.BLEND_NORMAL);
                if (fpShackHitFlash > 0 && shackState == SHACK_INTACT) {
                    RebornGfx.drawSprite(g, shackKey, sx, sy, drawW, drawH, 0, false, 0xAAFFE488, RebornGfx.BLEND_ADDITIVE);
                }
            }

            // Compact Shack integrity bar when partially damaged (0 < hp < SHACK_MAX_HP)
            if (shackState == SHACK_INTACT && shackHp > 0 && shackHp < SHACK_MAX_HP) {
                int bw = 44;
                int bh = 5;
                int bx = sx - (bw >> 1);
                int by = sy - (drawH >> 1) - 18;
                int fillW = (bw * shackHp) / SHACK_MAX_HP;
                RebornUiPanel.drawGlossyBar(g, bx, by, bw, bh, fillW, fillW, 0xFFFFB038, 0xFFFF6622, 235);
            }
        }

        // 2. Mounted 3D Rooftop Signal Dish (tripod feet y=240/256 bolted onto Shack y=70 roofline, smooth 3D ping-pong scan!)
        if (dishState == DISH_MOUNTED && shackState == SHACK_INTACT) {
            tempPos[0] = dishX;
            tempPos[1] = dishY;
            if (safeWorldToScreenPos(tempScreen, tempPos)) {
                int dx = tempScreen[0];
                int dy = tempScreen[1];
                int dishPx = worldMetersToScreenPx(DISH_WORLD_SIZE);
                if (dishPx < 18) {
                    dishPx = 18;
                }
                int halfD = dishPx >> 1;

                int playerDx = GameLogic.player.fpPos[0] - SHACK_WORLD_X;
                if (playerDx < 0) {
                    playerDx = -playerDx;
                }
                if (RebornGfx.hasAsset(KEY_DISH_SHEET)) {
                    int dishFrame = selectDish3DFrame(playerDx);
                    RebornGfx.drawSpriteFrame(g, KEY_DISH_SHEET, dishFrame, 2, 2,
                            dx, dy, dishPx, dishPx, 0, false, 0xFFFFFFFF, RebornGfx.BLEND_NORMAL);
                } else if (RebornGfx.hasAsset(KEY_DISH)) {
                    RebornGfx.drawSprite(g, KEY_DISH, dx, dy, dishPx, dishPx, dishRot, false, 0xFFFFFFFF, RebornGfx.BLEND_NORMAL);
                }

                // 3 staggered upward phosphor-lime/cyan broadcast wave arcs emerging above 3D parabolic dish rim
                if (playerDx <= 2621440) { // within 40m
                    paintBroadcastArcs(g, dx, dy - ((halfD * 65) / 100), dishPx);
                }

                // Subtle pulsing grab brackets when player saucer approaches within 22m
                if (!isDishRelayedThisRun() && playerDx <= 1441792) {
                    int b = halfD + 2 + (((vfxClockMs / 180) & 1));
                    drawCornerBrackets(g, dx, dy, b, 4, 0xCC39FF88);
                }
            }
        }

        // The socket lives in the world. Show a lift target above the mast, then
        // move the guide back onto the real mount as soon as the carrier is sampled.
        if (dishState == DISH_GRABBED && shackState == SHACK_INTACT) {
            tempPos[0] = SHACK_WORLD_X;
            tempPos[1] = shackGroundY - DISH_MOUNT_OFFSET_Y - (relay.sampled() ? 0 : RadioRelay.LIFT);
            if (safeWorldToScreenPos(tempScreen, tempPos)) {
                int cx = tempScreen[0];
                int cy = tempScreen[1];
                int r = Math.max(9, worldMetersToScreenPx(3 << 16));
                int col = relay.sampled() ? 0xFF39FF88 : 0xFFFFB038;
                drawCornerBrackets(g, cx, cy, r, 5, col);
                RebornUiPanel.drawArrowTri(g, cx, cy, 5,
                        relay.sampled() ? RebornUiPanel.DIR_DOWN : RebornUiPanel.DIR_UP, col);
            }
        }

        // 3. Grounded / Dizzy 3D RADIO DALE (feet y=242/256 locked dead-flush on terrain!)
        if (daleState == DALE_GROUND || daleState == DALE_DIZZY) {
            tempPos[0] = daleX;
            tempPos[1] = daleY - DALE_CENTER_ABOVE_GROUND;
            if (safeWorldToScreenPos(tempScreen, tempPos)) {
                int dx = tempScreen[0];
                int dy = tempScreen[1];
                int dalePx = worldMetersToScreenPx(DALE_WORLD_SIZE);
                if (dalePx < 16) {
                    dalePx = 16;
                }
                int halfDale = dalePx >> 1;

                // Cheeky TINFOIL PING upward wave ring
                if (fpPingRingTimer > 0) {
                    int pFP = FP_ONE - (int) ((((long) fpPingRingTimer) << 16) / 39322L);
                    int rRx = (dalePx >> 1) + ((dalePx * pFP) >> 16);
                    int rRy = rRx >> 1;
                    int a = ((FP_ONE - pFP) * 190) >> 16;
                    if (a > 12) {
                        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
                        g.setColor((a << 24) | 0x0039FF88);
                        drawArcStrip(g, dx, dy - halfDale - (rRx >> 1), rRx, rRy, 6);
                        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
                    }
                }

                boolean flipX = !daleFacingRight;
                if (RebornGfx.hasAsset(KEY_DALE_SHEET)) {
                    int daleFrame = selectDale3DFrame();
                    // Energetic 1-2px sprint bob when hatless F7 runs (F0..F3 already have full 4-frame 3D stride!)
                    int hopPx = (daleState == DALE_GROUND && !hatOn && daleMoving && (((vfxClockMs / 95) & 1) == 1)) ? -2 : 0;
                    RebornGfx.drawSpriteFrame(g, KEY_DALE_SHEET, daleFrame, 4, 2,
                            dx, dy + hopPx, dalePx, dalePx, 0, flipX, 0xFFFFFFFF, RebornGfx.BLEND_NORMAL);
                } else {
                    int periodMs = daleMoving ? 133 : 222;
                    boolean frame2 = (daleState == DALE_GROUND) && (((vfxClockMs / periodMs) & 1) == 1);
                    int hopPx = (daleState == DALE_GROUND && !daleMoving && frame2) ? -1 : 0;
                    String daleKey = frame2 ? KEY_DALE_WALK2 : KEY_DALE_WALK1;
                    if (RebornGfx.hasAsset(daleKey)) {
                        RebornGfx.drawSprite(g, daleKey, dx, dy + hopPx, dalePx, dalePx, 0, flipX, 0xFFFFFFFF, RebornGfx.BLEND_NORMAL);
                    }
                }

                // Orbiting golden cartoon stars when DALE_DIZZY
                if (daleState == DALE_DIZZY) {
                    GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
                    int starY = dy - halfDale - 5;
                    int baseA = (vfxClockMs * 24000) & ANGLE_MASK;
                    for (int s = 0; s < 3; s++) {
                        int a = (baseA + s * (ANGLE_FULL / 3)) & ANGLE_MASK;
                        int sx = dx + ((FixedPoint.sinLut((a + ANGLE_90) & ANGLE_MASK) * 9) >> 16);
                        int sy = starY + ((FixedPoint.sinLut(a) * 3) >> 16);
                        RebornUiPanel.drawDiamond(g, sx, sy, 2, 2, 0xFFFFE455);
                    }
                    GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
                }

                // Clear pulsing phosphor-lime ABDUCT chevron when Tin-Foil Shield is OFF!
                if (!hatOn || isDishRelayedThisRun()) {
                    int bob = (FixedPoint.sinLut((vfxClockMs * 18000) & ANGLE_MASK) * 3) >> 16;
                    GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
                    RebornUiPanel.drawArrowTri(g, dx, dy - halfDale - 9 + bob, 4, RebornUiPanel.DIR_DOWN, 0xEE39FF88);
                    GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
                }
            }
        }

        RebornGfx.resetGraphicsState(g);
    }

    // =========================================================================
    // WORLD RENDERING — PASS 2: FOREGROUND TOYS, TRACTOR BEAM, SONAR & PARTICLES
    // =========================================================================

    public static void paintWorldForeground(fgolGraphics g) {
        if (g == null || GameLogic.world == null || GameLogic.player == null) {
            return;
        }
        boolean hasAny = (dishState == DISH_GRABBED || dishState == DISH_THROWN
                || daleState == DALE_GRABBED || daleState == DALE_THROWN || daleState == DALE_ABDUCTING
                || hatParticleActive || fpEmpRingTimer > 0 || fpStaticArcTimer > 0 || fpOverdriveTimer > 0);
        if (!hasAny) {
            return;
        }
        RebornGfx.resetGraphicsState(g);

        // 1. Grabbed or Thrown Rooftop Signal Dish
        if (dishState == DISH_GRABBED || dishState == DISH_THROWN) {
            tempPos[0] = dishX;
            tempPos[1] = dishY;
            if (safeWorldToScreenPos(tempScreen, tempPos)) {
                int cx = tempScreen[0];
                int cy = tempScreen[1];
                int dishPx = worldMetersToScreenPx(DISH_WORLD_SIZE);
                if (dishPx < 18) {
                    dishPx = 18;
                }
                if (dishState == DISH_THROWN && dishProxy != null && dishProxy.fpVel != null) {
                    int spd = VecMath.len2d(dishProxy.fpVel);
                    if (spd > 65536) {
                        int tx = cx - (int) (((long) dishProxy.fpVel[0] * 16L) / (long) spd);
                        int ty = cy - (int) (((long) dishProxy.fpVel[1] * 16L) / (long) spd);
                        g.setColor(0xEE39FF88);
                        g.drawLine(cx, cy, tx, ty);
                        g.setColor(0xAA38E8FF);
                        g.drawLine(cx + 1, cy - 1, tx + 1, ty - 1);
                    }
                }
                if (RebornGfx.hasAsset(KEY_DISH_SHEET)) {
                    int fIdx = (vfxClockMs / 150) & 3;
                    RebornGfx.drawSpriteFrame(g, KEY_DISH_SHEET, fIdx, 2, 2,
                            cx, cy, dishPx, dishPx, dishRot, false, 0xFFFFFFFF, RebornGfx.BLEND_NORMAL);
                } else if (RebornGfx.hasAsset(KEY_DISH)) {
                    RebornGfx.drawSprite(g, KEY_DISH, cx, cy, dishPx, dishPx, dishRot, false, 0xFFFFFFFF, RebornGfx.BLEND_NORMAL);
                }
            }
        }

        // 2. Grabbed / Thrown / Tractor-Abducting RADIO DALE
        if (daleState == DALE_GRABBED || daleState == DALE_THROWN || daleState == DALE_ABDUCTING) {
            tempPos[0] = daleX;
            tempPos[1] = daleY;
            if (safeWorldToScreenPos(tempScreen, tempPos)) {
                int cx = tempScreen[0];
                int cy = tempScreen[1];
                int dalePx = worldMetersToScreenPx(DALE_WORLD_SIZE);
                if (dalePx < 16) {
                    dalePx = 16;
                }

                // Shimmering phosphor-lime conical Tractor Beam during DALE_ABDUCTING!
                if (daleState == DALE_ABDUCTING && safeWorldToScreenPos(tempScreen2, GameLogic.player.fpPos)) {
                    int px = tempScreen2[0];
                    int py = tempScreen2[1] + 6;
                    GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
                    g.setColor(0x5539FF88);
                    g.fillTriangle(px - 6, py, px + 6, py, cx - 14, cy + 12);
                    g.fillTriangle(px + 6, py, cx + 14, cy + 12, cx - 14, cy + 12);
                    g.setColor(0x88CCFFDD);
                    g.fillTriangle(px - 3, py, px + 3, py, cx - 6, cy + 10);
                    g.fillTriangle(px + 3, py, cx + 6, cy + 10, cx - 6, cy + 10);
                    GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);

                    // Gently shrink Dale as he enters saucer belly
                    int pFP = (int) ((((long) fpDaleStateTimer) << 16) / (long) ABDUCT_DUR_FP);
                    if (pFP > FP_ONE) pFP = FP_ONE;
                    dalePx = (dalePx * (100 - ((pFP * 45) >> 16))) / 100;
                    if (dalePx < 10) dalePx = 10;
                }

                if (RebornGfx.hasAsset(KEY_DALE_SHEET)) {
                    int flailFrame = selectDale3DFrame(); // alternating F4 <-> F5 panicked 3D flail @ 9 fps!
                    RebornGfx.drawSpriteFrame(g, KEY_DALE_SHEET, flailFrame, 4, 2,
                            cx, cy, dalePx, dalePx, daleRot, !daleFacingRight, 0xFFFFFFFF, RebornGfx.BLEND_NORMAL);
                } else {
                    String key = RebornGfx.hasAsset(KEY_DALE_FLAIL) ? KEY_DALE_FLAIL : KEY_DALE_WALK1;
                    if (RebornGfx.hasAsset(key)) {
                        RebornGfx.drawSprite(g, key, cx, cy, dalePx, dalePx, daleRot, !daleFacingRight, 0xFFFFFFFF, RebornGfx.BLEND_NORMAL);
                    }
                }

                // TINFOIL BLOCKED crackling silver-cyan static arc from saucer belly to Dale's crown
                if (fpStaticArcTimer > 0 && safeWorldToScreenPos(tempScreen2, GameLogic.player.fpPos)) {
                    int seed = (vfxClockMs / 35) ^ 519;
                    RebornUiPanel.drawPlasmaTether(g, tempScreen2[0], tempScreen2[1] + 8,
                            cx, cy - (dalePx >> 1), seed, 0xCC90F0FF, 0xFFFFFFFF, 6, 5);
                }
            }
        }

        // 3. Flying Spinning Detached Silver Tin-Foil Pyramid Cone Particle
        if (hatParticleActive) {
            tempPos[0] = hatPartX;
            tempPos[1] = hatPartY;
            if (safeWorldToScreenPos(tempScreen, tempPos)) {
                paintFlyingTinFoilCone(g, tempScreen[0], tempScreen[1], hatPartRot);
            }
        }

        // 4. Dish Pirate EMP Expanding Shock Ring
        if (fpEmpRingTimer > 0) {
            tempPos[0] = empRingX;
            tempPos[1] = empRingY;
            if (safeWorldToScreenPos(tempScreen, tempPos)) {
                int pFP = FP_ONE - (int) ((((long) fpEmpRingTimer) << 16) / 29491L);
                if (pFP < 0) pFP = 0;
                if (pFP > FP_ONE) pFP = FP_ONE;
                int maxR = worldMetersToScreenPx(DISH_EMP_RADIUS);
                int r = 6 + ((maxR * pFP) >> 16);
                int a = ((FP_ONE - pFP) * 220) >> 16;
                if (a > 12) {
                    RebornUiPanel.drawExpandingShockRing(g, tempScreen[0], tempScreen[1], r, r,
                            (vfxClockMs * 16000) & ANGLE_MASK, 14,
                            (a << 24) | 0x0038E8FF, (a << 24) | 0x0039FF88, true);
                }
            }
        }

        // 5. Active 15s PIRATE RADIO OVERDRIVE: Expanding Lime Sonar Ring + Crystal Target Diamonds
        if (fpOverdriveTimer > 0) {
            if (safeWorldToScreenPos(tempScreen, GameLogic.player.fpPos)) {
                int r = 14 + ((110 * fpSonarPulsePhase) >> 16);
                int a = ((65536 - fpSonarPulsePhase) * 140) >> 16;
                if (a > 14) {
                    RebornUiPanel.drawExpandingShockRing(g, tempScreen[0], tempScreen[1], r, r,
                            0, 14, (a << 24) | 0x0039FF88, ((a >> 1) << 24) | 0x00CCFFDD, true);
                }
            }
            if (sonarCount > 0) {
                GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
                int pulse = 5 + (((vfxClockMs / 140) & 1) << 1);
                for (int i = 0; i < sonarCount; i++) {
                    tempPos[0] = sonarX[i];
                    tempPos[1] = sonarY[i];
                    if (!safeWorldToScreenPos(tempScreen, tempPos)) {
                        continue;
                    }
                    int col = (sonarType[i] == 3) ? 0xEEFFD25A : 0xCC39FF88;
                    RebornUiPanel.drawDiamond(g, tempScreen[0], tempScreen[1], pulse, pulse, col);
                    RebornUiPanel.drawDiamond(g, tempScreen[0], tempScreen[1], 2, 2, 0xEEFFFFFF);
                }
                GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
            }
        }

        RebornGfx.resetGraphicsState(g);
    }

    // =========================================================================
    // HUD OVERLAY — ZERO-OVERLAP 51.9 FM JAMMER PILL + CRYSTAL SONAR EDGE PING
    // =========================================================================

    public static void paintHudOverlay(fgolGraphics g) {
        if (g == null || fpOverdriveTimer <= 0 || GameLogic.player == null) {
            return;
        }
        int dispW = NpcBridge.getDisplayWidth();
        int dispH = NpcBridge.getDisplayHeight();
        BitmapFont font = NpcBridge.getSmallFont();
        if (dispW <= 0 || dispH <= 0 || font == null) {
            return;
        }

        RebornGfx.resetGraphicsState(g);

        int safeL = RebornDisplayAudio.getSafeLeft();
        int safeR = RebornDisplayAudio.getSafeRight();
        int safeT = RebornDisplayAudio.getSafeTop();
        int savedScale = font.fpScale;
        int scale = 42598; // ~0.65x crisp compact pill font
        font.fpScale = scale;

        hudClip.x0 = 0;
        hudClip.y0 = 0;
        hudClip.w = (short) dispW;
        hudClip.h = (short) dispH;

        int sec = getOverdriveRemainingSec();
        String label = JAMMER_PILL_LABELS[sec];
        int textW = font.getTextWidth(label);
        int textH = font.getFontHeight();
        font.fpScale = savedScale;

        int pillW = textW + 14;
        int pillH = textH + 8;
        int pillX = safeL + (((dispW - safeL - safeR) - pillW) >> 1);
        int pillY = RebornBosses.isBossActive() ? (safeT + 64) : (safeT + 38);

        RebornUiPanel.drawArcadePanel(g, pillX, pillY, pillW, pillH, 2, 0xEE39FF88, 225, false);
        RebornUiPanel.drawShadowedText(g, font, label, pillX + 7, pillY + 4, hudClip, scale, 0xFF98FFBA);

        // Nearest offscreen Crystal Sonar directional ping (strictly clear of Health/Score & Boss edge badge!)
        if (sonarCount > 0) {
            int bestIdx = -1;
            int bestScore = -1;
            int bestDistM = 999;
            int px = GameLogic.player.fpPos[0];
            for (int i = 0; i < sonarCount; i++) {
                int dx = sonarX[i] - px;
                int absDx = dx < 0 ? -dx : dx;
                if (absDx < 1572864) { // already on/near screen (< 24m)
                    continue;
                }
                int valScore = (sonarType[i] + 1) * 1000 - (absDx >> 16);
                if (valScore > bestScore) {
                    bestScore = valScore;
                    bestIdx = i;
                    bestDistM = absDx >> 16;
                }
            }
            if (bestIdx >= 0) {
                boolean isLeft = sonarX[bestIdx] < px;
                int bucket = (bestDistM + 5) / 10;
                if (bucket < 1) bucket = 1;
                if (bucket > 12) bucket = 12;
                String pingTxt = isLeft ? CRYSTAL_LEFT_LABELS[bucket] : CRYSTAL_RIGHT_LABELS[bucket];
                font.fpScale = scale;
                int pw = font.getTextWidth(pingTxt) + 10;
                font.fpScale = savedScale;
                int pingX = safeL + (((dispW - safeL - safeR) - pw) >> 1);
                int pingY = pillY + pillH + 3; // Centered below Jammer pill: 0px overlap w/ Score, BossHP & Boost Badges!
                RebornUiPanel.drawArcadePanel(g, pingX, pingY, pw, pillH, 2, 0xCC39FF88, 210, false);
                RebornUiPanel.drawShadowedText(g, font, pingTxt, pingX + 5, pingY + 4, hudClip, scale, 0xFF39FF88);
            }
        }

        RebornGfx.resetGraphicsState(g);
    }

    // =========================================================================
    // V7 PRE-RENDERED 3D SPRITE-SHEET FRAME SELECTORS & PROCEDURAL VFX HELPERS
    // =========================================================================

    /**
     * Deterministic, zero-allocation v7 3D frame selector for Radio Dale (4 cols x 2 rows):
     *   - Grabbed/Thrown/Abducting: alternating F4 <-> F5 panicked flail (9 fps)
     *   - Dizzy: F6 (rubbing head)
     *   - Grounded hatless (!hatOn): F7 (wild spiky hair run!)
     *   - Grounded running w/ hat: F0 -> F1 -> F2 -> F3 smooth 3D sprint (10 fps)
     *   - Grounded idle w/ hat: F0
     */
    private static int selectDale3DFrame() {
        if (daleState == DALE_GRABBED || daleState == DALE_THROWN || daleState == DALE_ABDUCTING) {
            return 4 + ((vfxClockMs / 111) & 1); // 9 fps F4 <-> F5
        }
        if (daleState == DALE_DIZZY) {
            return 6; // F6 rubbing head
        }
        if (!hatOn) {
            return 7; // F7 wild hatless spiky hair!
        }
        if (daleMoving) {
            return (vfxClockMs / 100) & 3; // 10 fps F0 -> F1 -> F2 -> F3
        }
        return 0; // F0 idle standing
    }

    /**
     * Deterministic, zero-allocation v7 3D ping-pong scan selector for Rooftop Signal Dish (2x2):
     * F0 -> F1 -> F2 -> F3 -> F2 -> F1 @ 3.5 fps (286ms step; faster 6 fps when saucer <= 38m).
     */
    private static int selectDish3DFrame(int absDxPlayerShack) {
        int stepMs = (absDxPlayerShack <= 2490368) ? 167 : 286; // 6 fps excited vs 3.5 fps scan
        return DISH_SWEEP_FRAMES[(vfxClockMs / stepMs) % DISH_SWEEP_FRAMES.length];
    }

    private static void paintBroadcastArcs(fgolGraphics g, int cx, int cy, int dishPx) {
        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
        int basePhase = (vfxClockMs * 32) & 0xFFFF;
        for (int k = 0; k < 3; k++) {
            int ph = (basePhase + k * 21845) & 0xFFFF;
            int r = (dishPx >> 2) + ((dishPx * ph) >> 16);
            int a = ((65536 - ph) * 175) >> 16;
            if (a <= 14) {
                continue;
            }
            int rgb = ((k & 1) == 0) ? 0x0039FF88 : 0x0038E8FF;
            g.setColor((a << 24) | rgb);
            drawArcStrip(g, cx, cy, r, (r * 72) / 100, 6);
        }
        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
    }

    private static void drawArcStrip(fgolGraphics g, int cx, int cy, int rx, int ry, int segs) {
        if (rx < 2 || ry < 2 || segs < 2) {
            return;
        }
        // Upper 120-degree arc (-150 deg to -30 deg in screen Y-down coords)
        int startAng = 9786709;  // 210 deg
        int sweepAng = 5592405;  // 120 deg -> 330 deg
        int step = sweepAng / segs;
        int prevX = 0;
        int prevY = 0;
        for (int i = 0; i <= segs; i++) {
            int ang = (startAng + i * step) & ANGLE_MASK;
            int px = cx + ((FixedPoint.sinLut((ang + ANGLE_90) & ANGLE_MASK) * rx) >> 16);
            int py = cy + ((FixedPoint.sinLut(ang) * ry) >> 16);
            if (i > 0) {
                g.drawLine(prevX, prevY, px, py);
            }
            prevX = px;
            prevY = py;
        }
    }

    private static void paintFlyingTinFoilCone(fgolGraphics g, int cx, int cy, int rot) {
        int cosA = FixedPoint.sinLut((rot + ANGLE_90) & ANGLE_MASK);
        int sinA = FixedPoint.sinLut(rot);
        // Rotated gleaming silver origami pyramid triangle (tip + base L/R)
        int tipX = cx + ((sinA * 9) >> 16);
        int tipY = cy - ((cosA * 9) >> 16);
        int bLx = cx - ((cosA * 7) >> 16) - ((sinA * 5) >> 16);
        int bLy = cy - ((sinA * 7) >> 16) + ((cosA * 5) >> 16);
        int bRx = cx + ((cosA * 7) >> 16) - ((sinA * 5) >> 16);
        int bRy = cy + ((sinA * 7) >> 16) + ((cosA * 5) >> 16);

        g.setColor(0xFFD0DCE8);
        g.fillTriangle(tipX, tipY, bLx, bLy, bRx, bRy);
        g.setColor(0xFFFFFFFF);
        g.drawLine(tipX, tipY, bLx, bLy);
        g.drawLine(tipX, tipY, bRx, bRy);
        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE);
        RebornUiPanel.drawDiamond(g, tipX, tipY, 3, 3, 0xEE39FF88);
        GfxBridge.syncBlendMode(g, RebornGfx.BLEND_NORMAL);
    }

    private static void drawCornerBrackets(fgolGraphics g, int cx, int cy, int b, int tick, int col) {
        g.setColor(col);
        g.drawLine(cx - b, cy - b, cx - b + tick, cy - b);
        g.drawLine(cx - b, cy - b, cx - b, cy - b + tick);
        g.drawLine(cx + b, cy - b, cx + b - tick, cy - b);
        g.drawLine(cx + b, cy - b, cx + b, cy - b + tick);
        g.drawLine(cx - b, cy + b, cx - b + tick, cy + b);
        g.drawLine(cx - b, cy + b, cx - b, cy + b - tick);
        g.drawLine(cx + b, cy + b, cx + b - tick, cy + b);
        g.drawLine(cx + b, cy + b, cx + b, cy + b - tick);
    }

    private static int worldMetersToScreenPx(int fpMeters) {
        tempScaleIn[0] = fpMeters;
        tempScaleIn[1] = fpMeters;
        TiledLevel.worldToScreenScale(tempScaleOut, tempScaleIn);
        return tempScaleOut[0] > 0 ? tempScaleOut[0] : 1;
    }

    private static boolean isWorldXSafeForScreen(int worldX) {
        int camTileX = TiledLevel.fpGameCameraX >> 20;
        int dxTiles = (worldX >> 20) - camTileX;
        if (dxTiles < 0) {
            dxTiles = -dxTiles;
        }
        return dxTiles <= MAX_SAFE_SCREEN_TILE_DIST;
    }

    private static boolean isWorldPointSafeForScreen(int worldX, int worldY) {
        if (!isWorldXSafeForScreen(worldX)) {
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
}
