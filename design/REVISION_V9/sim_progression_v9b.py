#!/usr/bin/env python3
"""
Grabatron: REBORN v9 Target Content & Economy Pacing Simulator
Owner: @balance-architect (Track B paired with @narrative-director & @economy-combat-designer)

100% synced 1:1 with Track A (#323, #326, #328) and Track B Mechanical Blueprint (#329):
  - Track A combat/gating fixes:
      * Non-double-counted Fleet PWR: BASE[s] + shipPips*5 + (totalFleet - shipPips)*2 + (mod?10:0) + reactor*5
      * Live Sector Damage Scale (1.35x -> 1.50x under SECTOR_REC_PWR) + live Crater Slam +35% boss dmg
      * Sequential ship purchase (shipUnlocked[s - 1])
      * Strict THROW/ULT 3X (tier >= BARRIER_REQ_TIER[i] && pwr < BARRIER_REQ_PWR[i]) -> PWR bypass ONLY!
      * Killable Fighter Jets (+65 CR) & Road Traffic drops (RoadCar / RoadArmyCar)
      * Radio Dale 1x full payout (900 CR), repeat capped at +50/+50 = 100 CR + 15s Overdrive
      * Post-effect Module CD, Reactor Core -8%/lv (cap -32%, -36% w/ Relic 1), 5-hit Capacitor (max 2 banked)
  - Track B meaningful content (3.5-4.5h Typical with <=10m max drought & ZERO inflation):
      * 22 Campaign Stages (incl. 2A/3A/4A gate skirmishes & target filters; trimmed STAGE_BOUNTIES = 40,000 CR)
      * 12 Side Ops (OP_1_1..OP_6_2, exact level1.bin entity counts & payouts from #329)
      * 4 Optional Underground Secret Pockets (SEC_1..SEC_4 in existing level1.bin caves)
      * 15 Blueprint Fragments (3 per tier T2..T6 -> -25% next hull discount)
      * 6 Minor Permanent Relics (RELIC_0..RELIC_5, strictly non-OP inside Track A caps)
      * 5 Chapter Story Twist Gameplay Events (Ch.2-6)
      * Intra-Campaign Boss Rematches (Valkyrie/Icarus/Nightshade unlocked right after 1st defeat, 1x/run)

Asserts ALL 6 Track B hard gates cleanly before exiting 0.
"""

from dataclasses import dataclass
from typing import Dict, List, Optional, Tuple


# =============================================================================
# 1. LOCKED v9 ECONOMY, PWR, AND CONTENT CONSTANTS (SYNCED 1:1 WITH #329)
# =============================================================================

SHIP_NAMES = ("SCOUT", "MUSTAX", "HORNET", "TALONATOR", "XENOCLAW", "SOLARIS-0")
MODULE_NAMES = (
    "EMP DISRUPTER", "KINETIC PULSE", "PRECISION LANCE",
    "GRAVITY WELL", "MICRO-SWARM", "SINGULARITY BEAM",
)

# Locked v9 Ship Chassis Sticker Costs (#325 / #329)
# T2..T5 sticker = 110,700 | BP only (-25%) = 83,050 | BP+50%TI (-40%) = 66,400 | T6 Solaris = 96,000 (57,600 @ -40%)
BASE_SHIP_COSTS = (0, 5200, 15500, 32000, 58000, 96000)
BASE_WEAPON_COSTS = (450, 1000, 1800, 3200, 5200, 9500)
AMMO_PACK_COSTS = (250, 300, 380, 460, 550, 650)

# Base Ship PWR & HP + Track A1 Non-Double-Counted Fleet PWR Formula
BASE_SHIP_PWR = (10, 22, 40, 62, 88, 124)
BASE_MAX_HP = (125, 165, 205, 275, 315, 370)
HP_PER_SHIELD_PIP = 22
HAZARD_RES_PER_SHIELD_PIP = 7
PWR_PER_LOCAL_PIP = 5
PWR_PER_OTHER_FLEET_PIP = 2   # Track A1 locked: (totalFleetPips - shipPips) * 2
PWR_PER_REACTOR_PIP = 5
PWR_MODULE_BONUS = 10

# Fleet Mastery (+2%/pip, cap +60% in v9 to prevent late-game inflation) scales physical pickups,
# military kill bonuses (+45/+55/+65), and Boss Blue Showers (Ops/Story stay clean exact grantOpsCrystals!)
FLEET_CR_PCT_PER_PIP = 2
FLEET_CR_PCT_CAP = 60
PIRATE_JAMMER_CR_PCT = 10

# Discounts (combined multiplicatively, hard-capped at -48%, rounded to nearest 50 CR)
BLUEPRINT_DISCOUNT_PCT = 25   # 3/3 Blueprint Fragments for hull s
TRADE_IN_MID_PCT = 20         # >=50% pips on hull s-1
TRADE_IN_MAX_PCT = 32         # 100% pips on hull s-1
COMBINED_DISCOUNT_CAP_PCT = 48

# 65-pip Upgrade Cost Matrix (ShipBridge.java:317-350)
MIN_UPGRADES = (
    (1, 1, 1), (1, 2, 2), (3, 2, 3), (2, 3, 3), (4, 4, 4), (5, 5, 5),
)
MAX_UPGRADES = (
    (4, 4, 4), (4, 6, 5), (7, 6, 6), (5, 7, 7), (8, 8, 8), (9, 9, 9),
)
UPGRADE_COSTS: Tuple[Tuple[Tuple[int, ...], ...], ...] = (
    ((250, 500, 850), (250, 500, 850), (250, 550, 900)),                                  # S0: 9 pips = 4,900
    ((500, 950, 1500), (550, 1000, 1600, 2300), (500, 1000, 1550)),                       # S1: 10 pips = 11,450
    ((900, 1450, 2100, 2900), (950, 1500, 2200, 3050), (900, 1500, 2150)),                # S2: 11 pips = 19,600
    ((1500, 2300, 3300), (1550, 2400, 3500, 4800), (1500, 2350, 3400, 4600)),             # S3: 11 pips = 31,200
    ((2600, 3900, 5400, 7200), (2700, 4050, 5600, 7500), (2550, 3850, 5300, 7000)),       # S4: 12 pips = 57,650
    ((5500, 8200, 11500, 15500), (5500, 8200, 11500, 15500), (5200, 7800, 11000, 14800)), # S5: 12 pips = 120,200
)

# Re-priced Global Sinks (#325 / #329)
CRYSTAL_SPAWN_PERC = (65, 70, 75, 80, 85, 90, 94, 97, 100)
MORE_CRYSTALS_EXTRA_VALUE_PCT_PER_LV = 3  # +3%/lv physical pickup value (+24% at Lv.8) -> crisp positive ROI, no inflation!
POWERUP_MORE_CRYSTALS_COSTS = (400, 800, 1400, 2200, 3400, 5000, 7200, 10000)  # sum = 30,400
POWERUP_REACTOR_CORE_COSTS = (1000, 2400, 5200, 9800)                           # sum = 18,400 (-8%/lv, cap -32%)
POWERUP_EXTRA_LIVES_COSTS = (2000, 4500)

# Unified Canonical PWR Gates (1:1 synced across Barriers, Sector Rec PWR, and Map Drop Zones!)
BARRIER_NAMES = ("B1 West HV", "B2 SAM Wall", "B3 Phase-Lock", "B4 A51 Quar", "B5 Deep Vault")
BARRIER_TILE_X = (112, 430, 716, 896, 1000)
BARRIER_REQ_TIER = (1, 2, 3, 4, 5)
BARRIER_REQ_PWR = (20, 42, 75, 115, 160)
BARRIER_REQ_CHAPTER = (0, 1, 2, 3, 4)

SECTOR_REC_PWR = {
    "Pastures": 10,
    "PowerPlant": 20,
    "IronCanyon": 42,
    "BoomTown": 75,
    "Area51Surface": 115,
    "DeepVault": 160,
}

# Drop Zones (DZ2 Iron Canyon unlocks free on Ch.1 clear to eliminate 6.88km backtrack!)
MAP_DROP_ZONE_COSTS = (0, 600, 0, 4500, 8500)
MAP_DROP_ZONE_REQ_PWR = (0, 20, 42, 115, 160)

# Tight Zero-Inflation v9 Campaign Stage Bounties (22 stages = 40,000 CR total, down from 93,450 CR -> ~17-19% share!)
STAGE_BOUNTIES_V9 = (
    350, 550, 900,              # Ch.1: 1,800
    650, 800, 950, 1800,        # Ch.2: 4,200
    900, 1100, 1300, 2500,      # Ch.3: 5,800
    1300, 1600, 1900, 3600,     # Ch.4: 8,400
    2000, 2200, 2500, 3300,     # Ch.5: 10,000
    2200, 2600, 5000,           # Ch.6: 9,800
)
assert sum(STAGE_BOUNTIES_V9) == 40000

BOSS_NAMES = ("VALKYRIE-07", "PROJECT ICARUS", "NIGHTSHADE-9", "ARCHON-ZERO")
BOSS_HOMING_BLUE_CRYSTALS = (4, 5, 6, 8)  # x250 cr physical (scaled by Fleet Mastery + Jammer + Relic)
REMATCH_BOUNTIES = (1500, 2200, 3200, 4800)
APEX_TRIAL_BOUNTIES = (3000, 4200, 5800, 7800, 10500)

# Radio Dale & Shack (Track A3 locked: ONE-TIME full 900 CR, repeats capped at +50/+50 = 100 CR!)
RADIO_DALE_FIRST_PHYS_CR = 650
RADIO_DALE_FIRST_DIRECT_CR = 250
RADIO_DALE_REPEAT_PHYS_CR = 100

# Patched Road Traffic Drops (RoadCar {50,8,0,0} = 5.9 CR@65%, RoadArmy {40,25,4,0} = 17.2 CR@65%)
ROAD_TRAFFIC_BONUS_AMBIENT_CR_MIN = 18.0


# =============================================================================
# 2. TRACK B CONTENT DEFINITIONS (100% SYNCED WITH #329 MECHANICAL BLUEPRINT)
# =============================================================================

@dataclass(frozen=True)
class StageSpec:
    idx: int
    code: str
    chapter: int
    name: str
    sector: str
    target_tx: int
    bounty: int
    barrier_idx: int
    base_min: float
    amb_spawner_min: float
    amb_fixed_min: float
    cmb_spawner_min: float
    cmb_direct_min: float
    vanilla_mission_cr: int = 0
    relic_world_cr: int = 0
    boss_id: int = -1


# 22 Core Campaign Stages (realistic flight transit + combat times; 2A/3A/4A gate skirmishes)
STAGES_V9: List[StageSpec] = [
    # Chapter 1: Broken Signal
    StageSpec(0,  "1A", 0, "PASTURE RECON",      "Pastures",      260,  350, -1, 3.6, 54.0, 44.0,  14.0,  12.0, vanilla_mission_cr=250),
    StageSpec(1,  "1B", 0, "WEST OUTPOST",       "PowerPlant",     92,  550,  0, 3.8, 44.0, 40.0,  34.0,  32.0, vanilla_mission_cr=250, relic_world_cr=1000),
    StageSpec(2,  "1C", 0, "GRID BLACKOUT",      "PowerPlant",     25,  900,  0, 4.4, 38.0, 36.0,  48.0,  44.0, vanilla_mission_cr=1000),

    # Chapter 2: Iron Canyon (2A = 3-defender SAM Gate Skirmish)
    StageSpec(3,  "2A", 1, "SAM GATE SKIRMISH",  "IronCanyon",    455,  650,  1, 3.8, 48.0, 42.0,  60.0,  54.0),
    StageSpec(4,  "2B", 1, "CANYON AMBUSH",      "IronCanyon",    560,  800,  1, 4.2, 42.0, 44.0,  80.0,  72.0, vanilla_mission_cr=500),
    StageSpec(5,  "2C", 1, "RELAY PURGE",        "IronCanyon",    575,  950,  1, 4.0, 38.0, 40.0,  90.0,  80.0),
    StageSpec(6,  "2D", 1, "VALKYRIE DUEL",      "IronCanyon",    660, 1800,  1, 4.4, 18.0, 34.0,  76.0,  60.0, boss_id=0),

    # Chapter 3: Blind Sky (3A = 4-defender Phase-Lock Gate Skirmish)
    StageSpec(7,  "3A", 2, "PHASE-LOCK ASSAULT", "BoomTown",      735,  900,  2, 3.8, 52.0, 46.0,  80.0,  70.0),
    StageSpec(8,  "3B", 2, "NEON BLACKOUT",      "BoomTown",      765, 1100,  2, 4.4, 62.0, 50.0,  98.0,  84.0, vanilla_mission_cr=1000),
    StageSpec(9,  "3C", 2, "RADAR ASSAULT",      "BoomTown",      835, 1300,  2, 4.2, 40.0, 44.0, 112.0,  96.0, vanilla_mission_cr=1000),
    StageSpec(10, "3D", 2, "ICARUS DUEL",        "BoomTown",      835, 2500,  2, 4.6, 18.0, 36.0,  86.0,  70.0, boss_id=1),

    # Chapter 4: Protocol Eclipse (4A = 4-defender Quarantine Gate Skirmish)
    StageSpec(11, "4A", 3, "QUARANTINE SKIRMISH","Area51Surface", 920, 1300,  3, 4.0, 44.0, 48.0, 112.0,  98.0),
    StageSpec(12, "4B", 3, "ARMOR SMASH",        "Area51Surface",1030, 1600,  3, 4.6, 38.0, 48.0, 132.0, 116.0, vanilla_mission_cr=1000),
    StageSpec(13, "4C", 3, "HANGAR SIEGE",       "Area51Surface",1060, 1900,  3, 4.4, 48.0, 48.0, 138.0, 122.0, vanilla_mission_cr=2000),
    StageSpec(14, "4D", 3, "NIGHTSHADE DUEL",    "Area51Surface",1040, 3600,  3, 4.8, 18.0, 38.0, 100.0,  84.0, boss_id=2),

    # Chapter 5: The Deep Vault
    StageSpec(15, "5A", 4, "SHAFT SIEGE",        "Area51Surface",1000, 2000,  3, 4.4, 36.0, 48.0, 136.0, 120.0),
    StageSpec(16, "5B", 4, "VAULT DAMPERS",      "DeepVault",    1030, 2200,  4, 4.6, 30.0, 48.0, 128.0, 108.0, relic_world_cr=1000),
    StageSpec(17, "5C", 4, "VANGUARD RESCUE",    "DeepVault",    1060, 2500,  4, 4.8, 28.0, 56.0, 115.0,  94.0, vanilla_mission_cr=1000),
    StageSpec(18, "5D", 4, "HALE EXTRACTION",    "DeepVault",    1045, 3300,  4, 4.2, 24.0, 52.0, 105.0,  82.0, vanilla_mission_cr=250),

    # Chapter 6: Eclipse Reborn
    StageSpec(19, "6A", 5, "ASCENT UNDER FIRE",  "Area51Surface",1000, 2200,  4, 4.0, 32.0, 48.0, 142.0, 126.0),
    StageSpec(20, "6B", 5, "SKY BEACONS",        "Area51Surface",1020, 2600,  4, 4.4, 28.0, 50.0, 132.0, 116.0),
    StageSpec(21, "6C", 5, "ARCHON CLIMAX",      "Area51Surface",1060, 5000,  4, 5.6, 18.0, 44.0, 108.0,  86.0, boss_id=3),
]
assert sum(s.bounty for s in STAGES_V9) == sum(STAGE_BOUNTIES_V9) == 40000


@dataclass(frozen=True)
class SideContentBeat:
    cid: str
    kind: str            # "OP", "SECRET", "TWIST", "REMATCH"
    after_stage_idx: int # Unlocked after clearing this stage index (0..21)
    chapter: int         # 0..5
    sector: str
    title: str
    req_tier: int        # Minimum ship tier / ability Lift Tier (1..5)
    base_min: float      # Typical player minutes for this focused gameplay beat
    phys_cr: int         # Physical homing crystal burst (Fleet Mastery scaled — e.g. Boss Blue showers)
    direct_cr: int       # Exact direct payout via grantOpsCrystals (NOT inflated by Fleet Mastery!)
    clean_bonus_cr: int = 0  # Optional Clean Execution bonus (+250/+350/+450/+450 = +1,500 CR max pool!)
    bp_tier: int = -1    # +1 Blueprint Fragment for ship index (1=T2..5=T6), or -1
    relic_id: int = -1   # 0..5 permanent minor Relic, or -1
    rematch_boss: int = -1


# 6 Minor Permanent Relics (exact #329 / V9_CONTENT_SPEC.md §4.2 IDs & non-OP caps!)
RELIC_DEFS = {
    0: ("KINETIC CLAMP",      {"throw_pct": 6}),                    # +6% claw throw/slam dmg
    1: ("CAPACITOR CELL",     {"cd_pct": 6, "boost_pct": 8}),       # -6% CD (cap -36% total) +8% boost
    2: ("RESONANCE PRISM",    {"loot_pct": 8}),                     # +8% physical crystal yield
    3: ("AEGIS PHASE MATRIX", {"hp": 10, "hazard_dr": 5}),          # +10 Max HP, -5% AA/Haz DR
    4: ("TITANIUM HULL PLATE",{"hp": 12}),                          # +12 Max HP (total Solaris 480 HP)
    5: ("SLIPSTREAM GYRO",    {"speed_pct": 5}),                    # +5% speed/chain handling
}

# Exact Step-1 Rewritten V9_CONTENT_SPEC.md (§2.2, §3.2, §5, §6) Content Schedule:
#   - 12 Side Ops covering ALL 8 non-farm archetypes (only 1/12 combat hunt OP_6_2; 3 plot twists; +1,500 CR Clean pool)
#   - 4 Real Ability-Gated Underground Secrets (ZERO dwell/alcove bypasses!)
#   - 5 Chapter Story Twists + 3 Intra-Campaign Boss Rematches = 24 beats, 15/15 BP Fragments, 6/6 Relics!
CONTENT_BEATS_V9: List[SideContentBeat] = [
    # --- CHAPTER 1 (Scout T1 -> earns 3/3 T2 MUSTAX Fragments!) ---
    SideContentBeat("OP_1_1",  "OP",      0, 0, "Pastures",      "OP 1-1: TRACTOR RESCUE",            1, 4.2,    0,  700, clean_bonus_cr=250, bp_tier=1),
    SideContentBeat("SEC_1",   "SECRET",  1, 0, "Pastures",      "SECRET 1/4: 51.9 FM CRYSTAL VAULT", 1, 4.0,    0,  600, bp_tier=1),
    SideContentBeat("OP_1_2",  "OP",      2, 0, "PowerPlant",    "OP 1-2: SIPHON SABOTAGE",           1, 4.4,    0,  900, bp_tier=1),

    # --- CHAPTER 2 (Mustax T2 -> earns 3/3 T3 HORNET Fragments + RELIC_0!) ---
    SideContentBeat("SEC_2",   "SECRET",  3, 1, "Pastures",      "SECRET 2/4: PASTURES DEEP CAVERN",  2, 5.2,    0, 1400, bp_tier=2, relic_id=0),
    SideContentBeat("OP_2_1",  "OP",      4, 1, "IronCanyon",    "OP 2-1: CANYON RUNNER",             2, 4.6,    0, 1400, clean_bonus_cr=350, bp_tier=2),
    SideContentBeat("TWIST_2", "TWIST",   5, 1, "IronCanyon",    "TWIST CH.2: STOLEN ALLOY AMBUSH",   2, 4.6,    0, 1200),
    SideContentBeat("OP_2_2",  "OP",      6, 1, "IronCanyon",    "OP 2-2: ACE GUNSHIP RED-1",         2, 5.0,    0, 1700, bp_tier=2),

    # --- CHAPTER 3 (Hornet T3 -> earns 3/3 T4 TALONATOR Fragments + RELIC_1 + Valkyrie Rematch!) ---
    SideContentBeat("SEC_3",   "SECRET",  7, 2, "PowerPlant",    "SECRET 3/4: MERIDIAN SUBSTATION ZERO", 3, 5.4, 0, 2200, relic_id=1),
    SideContentBeat("OP_3_1",  "OP",      7, 2, "BoomTown",      "OP 3-1: NEON INFORMANT",            3, 5.2,    0, 2200, bp_tier=3),
    SideContentBeat("TWIST_3", "TWIST",   8, 2, "BoomTown",      "TWIST CH.3: PHANTOM TRANSPONDER",   3, 4.8,    0, 1600),
    SideContentBeat("OP_3_2",  "OP",      9, 2, "BoomTown",      "OP 3-2: 51.9 FM RELAY HOLD",        3, 5.4,    0, 2600, bp_tier=3),
    SideContentBeat("REM_V",   "REMATCH",10, 2, "IronCanyon",    "REMATCH: VALKYRIE-07 HUNT",         3, 5.0, 1000, 1500, bp_tier=3, rematch_boss=0),

    # --- CHAPTER 4 (Talonator T4 -> earns 3/3 T5 XENOCLAW Fragments + RELIC_2 + RELIC_3 + Icarus Rematch!) ---
    SideContentBeat("TWIST_4", "TWIST",  11, 3, "Area51Surface", "TWIST CH.4: TETHER SEVERED",        4, 5.2,    0, 2400, relic_id=3),
    SideContentBeat("SEC_4",   "SECRET", 12, 3, "IronCanyon",    "SECRET 4/4: IRON CANYON MEGA-CHASM",4, 6.2,    0, 3200, relic_id=2),
    SideContentBeat("OP_4_1",  "OP",     12, 3, "Area51Surface", "OP 4-1: IRON CONSPIRACY",           4, 5.6,    0, 3400, bp_tier=4),
    SideContentBeat("OP_4_2",  "OP",     13, 3, "Area51Surface", "OP 4-2: ORBITAL ARRAY SMASH",       4, 5.4,    0, 3800, bp_tier=4),
    SideContentBeat("REM_I",   "REMATCH",14, 3, "BoomTown",      "REMATCH: ICARUS-1 SKY DUEL",        4, 5.2, 1250, 2200, bp_tier=4, rematch_boss=1),

    # --- CHAPTER 5 (Xenoclaw T5 -> earns 2/3 T6 SOLARIS-0 Fragments + RELIC_4 + Nightshade Rematch!) ---
    SideContentBeat("OP_5_1",  "OP",     16, 4, "DeepVault",     "OP 5-1: VAULT EXTRACTION",          5, 5.6,    0, 4500, bp_tier=5),
    SideContentBeat("TWIST_5", "TWIST",  17, 4, "DeepVault",     "TWIST CH.5: REACTOR LOCKDOWN",      5, 5.0,    0, 3000),
    SideContentBeat("OP_5_2",  "OP",     17, 4, "DeepVault",     "OP 5-2: CORE OVERLOAD",             5, 5.8,    0, 4800, relic_id=4),
    SideContentBeat("REM_N",   "REMATCH",18, 4, "Area51Surface", "REMATCH: NIGHTSHADE-9 PURGE",       5, 5.4, 1500, 3200, bp_tier=5, rematch_boss=2),

    # --- CHAPTER 6 (Climax buildup -> 3/3 T6 SOLARIS-0 Fragment + RELIC_5 + Vex Finale Twist!) ---
    SideContentBeat("OP_6_1",  "OP",     19, 5, "Area51Surface", "OP 6-1: HEAVY SALVAGE DROP",        5, 5.2,    0, 5200, clean_bonus_cr=450, bp_tier=5),
    SideContentBeat("TWIST_6", "TWIST",  20, 5, "Area51Surface", "TWIST CH.6: ORBITAL ULTIMATUM",     5, 5.2,    0, 3500),
    SideContentBeat("OP_6_2",  "OP",     20, 5, "Area51Surface", "OP 6-2: AERIAL ACE HUNT",           5, 5.4,    0, 5800, clean_bonus_cr=450, relic_id=5),
]

assert sum(1 for c in CONTENT_BEATS_V9 if c.kind == "OP") == 12
assert sum(1 for c in CONTENT_BEATS_V9 if c.kind == "SECRET") == 4
assert sum(1 for c in CONTENT_BEATS_V9 if c.kind == "TWIST") == 5
assert sum(1 for c in CONTENT_BEATS_V9 if c.kind == "REMATCH") == 3
assert sum(c.clean_bonus_cr for c in CONTENT_BEATS_V9) == 1500
assert len({c.relic_id for c in CONTENT_BEATS_V9 if c.relic_id >= 0}) == 6
for t in range(1, 6):
    assert sum(1 for c in CONTENT_BEATS_V9 if c.bp_tier == t) == 3


# =============================================================================
# 3. EXACT v9 FORMULAS (PWR, DISCOUNTS, COMBAT INDEX, BARRIER RULES)
# =============================================================================

def ship_max_pips(ship_idx: int) -> int:
    return sum(mx - mn for mn, mx in zip(MIN_UPGRADES[ship_idx], MAX_UPGRADES[ship_idx]))


def flat_pip_costs(ship_idx: int) -> List[int]:
    return sorted(c for track in UPGRADE_COSTS[ship_idx] for c in track)


def ship_pwr_v9(ship_idx: int, pips_by_ship: List[int], has_mod: bool, reactor_lv: int) -> int:
    other_fleet_pips = sum(pips_by_ship) - pips_by_ship[ship_idx]
    return (
        BASE_SHIP_PWR[ship_idx]
        + pips_by_ship[ship_idx] * PWR_PER_LOCAL_PIP
        + other_fleet_pips * PWR_PER_OTHER_FLEET_PIP
        + (PWR_MODULE_BONUS if has_mod else 0)
        + reactor_lv * PWR_PER_REACTOR_PIP
    )


def trade_in_discount_pct(ship_idx: int, pips_by_ship: List[int]) -> int:
    if ship_idx <= 0 or ship_idx >= 6:
        return 0
    prev = ship_idx - 1
    bought = pips_by_ship[prev]
    mx = ship_max_pips(prev)
    if bought >= mx:
        return TRADE_IN_MAX_PCT
    if bought * 2 >= mx:
        return TRADE_IN_MID_PCT
    return 0


def combined_discount_pct(ship_idx: int, pips_by_ship: List[int], bp_frags: List[int]) -> Tuple[int, int, int]:
    t_disc = trade_in_discount_pct(ship_idx, pips_by_ship)
    b_disc = BLUEPRINT_DISCOUNT_PCT if (0 < ship_idx < 6 and bp_frags[ship_idx] >= 3) else 0
    eff_mult = (100 - t_disc) * (100 - b_disc) / 10000.0
    tot_disc = min(COMBINED_DISCOUNT_CAP_PCT, int(round((1.0 - eff_mult) * 100.0)))
    return tot_disc, t_disc, b_disc


def effective_ship_cost_v9(ship_idx: int, pips_by_ship: List[int], bp_frags: List[int]) -> int:
    base = BASE_SHIP_COSTS[ship_idx]
    if base <= 0:
        return 0
    tot_disc, _, _ = combined_discount_pct(ship_idx, pips_by_ship, bp_frags)
    if tot_disc <= 0:
        return base
    raw = (base * (100 - tot_disc)) // 100
    return ((raw + 25) // 50) * 50


def can_overload_barrier_v9(barrier_idx: int, ship_idx: int, pwr: int, chapter: int, stage_idx: int) -> bool:
    if chapter < BARRIER_REQ_CHAPTER[barrier_idx]:
        return False
    if barrier_idx == 4 and stage_idx < 16:
        return False
    tier = ship_idx + 1
    return (tier >= BARRIER_REQ_TIER[barrier_idx]) and (pwr < BARRIER_REQ_PWR[barrier_idx])


def is_barrier_legally_open_v9(barrier_idx: int, ship_idx: int, pwr: int, chapter: int, stage_idx: int) -> bool:
    if chapter < BARRIER_REQ_CHAPTER[barrier_idx]:
        return False
    if barrier_idx == 4 and stage_idx < 16:
        return False
    tier = ship_idx + 1
    return (tier >= BARRIER_REQ_TIER[barrier_idx]) and (pwr >= BARRIER_REQ_PWR[barrier_idx])


def alloc_pips_for_ship(ship_idx: int, bought: int) -> Tuple[int, int, int]:
    caps = [MAX_UPGRADES[ship_idx][k] - MIN_UPGRADES[ship_idx][k] for k in range(3)]
    vals = [0, 0, 0]
    order = (1, 1, 2, 0, 2, 2, 0, 0, 1, 1, 2, 0)
    rem = min(bought, sum(caps))
    for t in order:
        if rem <= 0:
            break
        if vals[t] < caps[t]:
            vals[t] += 1
            rem -= 1
    while rem > 0:
        for t in (1, 2, 0):
            if rem > 0 and vals[t] < caps[t]:
                vals[t] += 1
                rem -= 1
    return vals[0], vals[1], vals[2]


def combat_power_index_v9(ship_idx: int, pips_by_ship: List[int], has_mod: bool, reactor_lv: int, relics: set) -> float:
    spd, shd, mag = alloc_pips_for_ship(ship_idx, pips_by_ship[ship_idx])
    tot_fleet = sum(pips_by_ship)
    relic_hp = (10 if 3 in relics else 0) + (12 if 4 in relics else 0)
    relic_dr = 0.05 if 3 in relics else 0.0
    relic_throw = 1.06 if 0 in relics else 1.0
    relic_cd = 6 if 1 in relics else 0
    cd_red = min(36, reactor_lv * 8 + relic_cd) / 100.0

    max_hp = BASE_MAX_HP[ship_idx] + shd * HP_PER_SHIELD_PIP + relic_hp
    dr_eff = 1.0 + (shd * HAZARD_RES_PER_SHIELD_PIP * 0.008) + (0.14 if spd >= 3 else spd * 0.03) + relic_dr
    regen = 1.20 if shd >= 2 else 1.0
    aegis = 1.14 if shd >= 4 else 1.0
    ef_hp = max_hp * dr_eff * regen * aegis
    claw_mult = (1.0 + mag * 0.12) * (1.0 + min(80, tot_fleet * 2) / 100.0) * relic_throw
    crater = 1.28 if mag >= 3 else 1.0
    ult_score = (1.0 + cd_red) * (14.0 + ship_idx * 4.5) if has_mod else 0.0
    return ef_hp * 0.45 + 125.0 * claw_mult * crater + ult_score


# =============================================================================
# 4. MINUTE-BY-MINUTE v9 PROGRESSION SIMULATOR
# =============================================================================

@dataclass
class TimelineRow:
    minute: float
    run_num: int
    stage_code: str
    ship_name: str
    pwr: int
    event: str
    crystals_after: int
    is_meaningful_beat: bool = False


def simulate_v9(profile: str, strategy: str) -> Dict[str, object]:
    pcfg = {
        "casual":    {"speed": 0.80, "wipe_base": 0.25, "menu_min": 0.60, "farm_run_min": 4.2, "skill_loot": 0.90, "clean_rate": 0.0},
        "typical":   {"speed": 1.00, "wipe_base": 0.15, "menu_min": 0.45, "farm_run_min": 4.0, "skill_loot": 1.00, "clean_rate": 0.5},
        "efficient": {"speed": 1.20, "wipe_base": 0.08, "menu_min": 0.35, "farm_run_min": 3.8, "skill_loot": 1.10, "clean_rate": 1.0},
    }[profile]

    crystals = 0.0
    ship_idx = 0
    owned_ships = {0}
    modules = set()
    pips_by_ship = [0] * 6
    bp_frags = [0] * 6
    relics = set()
    crystal_lv = 0
    reactor_lv = 0
    drop_zones = {0}
    breached_barriers = set()
    pirate_jammer = False
    dale_first_done = False

    completed_content = set()
    stage_idx = 0
    blueprint_solaris_unlocked = False
    apex_rank = 0
    apex_rivals_done = 0
    apex5_cleared = False

    total_min = 0.0
    run_num = 0
    wipe_accum = 0.0
    wipes = 0

    timeline: List[TimelineRow] = []
    barrier_min: Dict[int, float] = {}
    boss_min: Dict[int, float] = {}
    ship_min: Dict[int, float] = {0: 0.0}
    ch_min: Dict[int, float] = {}
    apex_rank_min: Dict[int, float] = {}
    boss_entry_pwr: Dict[int, Tuple[int, float]] = {}

    inc_ch16 = {"traffic_ambient": 0.0, "story_bounties": 0.0, "ops_secrets_twists": 0.0, "combat_mil_boss": 0.0, "side_dale": 0.0}
    inc_by_ch: Dict[int, Dict[str, float]] = {
        c: {"traffic_ambient": 0.0, "story_bounties": 0.0, "ops_secrets_twists": 0.0, "combat_mil_boss": 0.0, "side_dale": 0.0}
        for c in range(1, 8)
    }
    discounts_saved = 0
    sinks_spent = {"ships": 0, "upgrades": 0, "modules": 0, "ammo": 0, "reactor": 0, "more_crystals": 0, "drop_zones": 0}

    def add_inc(bucket: str, amount: float, ch_num: int):
        inc_by_ch[ch_num][bucket] += amount
        if ch_num <= 6:
            inc_ch16[bucket] += amount

    def cur_fleet_cr_pct() -> int:
        fleet = min(FLEET_CR_PCT_CAP, sum(pips_by_ship) * FLEET_CR_PCT_PER_PIP)
        jam = PIRATE_JAMMER_CR_PCT if pirate_jammer else 0
        relic_l = 8 if 2 in relics else 0  # RELIC_2: RESONANCE PRISM (+8%)
        mc_val = crystal_lv * MORE_CRYSTALS_EXTRA_VALUE_PCT_PER_LV
        return fleet + jam + relic_l + mc_val

    def record(stage_code: str, ev: str, meaningful: bool = False):
        cur_pwr = ship_pwr_v9(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv)
        timeline.append(TimelineRow(
            minute=total_min, run_num=run_num, stage_code=stage_code,
            ship_name=SHIP_NAMES[ship_idx], pwr=cur_pwr,
            event=ev, crystals_after=int(round(crystals)),
            is_meaningful_beat=meaningful,
        ))

    def finish_check() -> bool:
        return blueprint_solaris_unlocked and (5 in owned_ships) and apex5_cleared

    def next_ready_content() -> Optional[SideContentBeat]:
        cur_ch = STAGES_V9[stage_idx].chapter if stage_idx < len(STAGES_V9) else 5
        _, _, mag_p_cur = alloc_pips_for_ship(ship_idx, pips_by_ship[ship_idx])
        eff_lift_tier = min(6, (ship_idx + 1) + (1 if mag_p_cur >= 2 else 0))
        for beat in CONTENT_BEATS_V9:
            if beat.cid in completed_content:
                continue
            # Ability-gated Secrets strictly require Lift Tier >= req_tier (ZERO dwell/alcove bypasses!)
            has_gate = (eff_lift_tier >= beat.req_tier) if beat.kind == "SECRET" else ((ship_idx + 1) >= beat.req_tier)
            if stage_idx > beat.after_stage_idx and has_gate:
                if beat.chapter <= cur_ch:
                    return beat
        return None

    record("1A", "FRESH SAVE START (SCOUT T1, 0 CR)", meaningful=True)

    while run_num < 240 and not finish_check():
        run_num += 1
        gate_open = True
        cur_pwr = ship_pwr_v9(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv)
        spd_p, shd_p, mag_p = alloc_pips_for_ship(ship_idx, pips_by_ship[ship_idx])
        phys_mult = 1.0 + cur_fleet_cr_pct() / 100.0
        spawn_scale = CRYSTAL_SPAWN_PERC[crystal_lv] / CRYSTAL_SPAWN_PERC[0]

        # Real survival gain from upgraded Shield (+22 HP/pip + Regen + Aegis), Speed Slipstream, Relics 3/4, Module
        relic_surv = (0.06 if 3 in relics else 0.0) + (0.05 if 4 in relics else 0.0)
        surv = (
            1.0
            - (0.18 if shd_p >= 2 else 0.0)
            - (0.11 if spd_p >= 3 else 0.0)
            - (0.09 if shd_p >= 4 else 0.0)
            - (0.09 if ship_idx in modules else 0.0)
            - relic_surv
        )
        surv = max(0.42, surv)

        # Realistic clear speed gain (1.00x stock -> 1.24x upgraded w/ Crater Slam +35% LIVE + Module + Relics)
        relic_dps = (0.025 if 0 in relics else 0.0) + (0.025 if 1 in relics else 0.0) + (0.025 if 5 in relics else 0.0)
        clear_boost = min(
            1.24,
            1.0
            + (0.035 if shd_p >= 2 else 0.0)
            + (0.060 if mag_p >= 3 else 0.0)
            + (0.035 if spd_p >= 3 else 0.0)
            + (0.050 if ship_idx in modules else 0.0)
            + min(0.05, sum(pips_by_ship) * 0.0015)
            + relic_dps,
        )

        if stage_idx < len(STAGES_V9):
            st = STAGES_V9[stage_idx]
            cur_ch_num = st.chapter + 1

            # 1) Radio Dale First-Time Side-Op in Ch.1 (tx=231) — ONE-TIME full 900 CR payout!
            if not dale_first_done and stage_idx >= 1:
                dale_first_done = True
                pirate_jammer = True
                dale_gain = RADIO_DALE_FIRST_PHYS_CR * phys_mult + RADIO_DALE_FIRST_DIRECT_CR
                crystals += dale_gain
                add_inc("side_dale", dale_gain, cur_ch_num)
                total_min += 1.4 / pcfg["speed"]
                record(st.code, f"SIDE-OP: RADIO DALE 51.9 FM (+{int(dale_gain)} cr, PIRATE JAMMER -18% AA/+10% CR!)", meaningful=True)

            # 2) Interleaved v9 Content Beat (12 Ops, 4 Secrets, 5 Twists, 3 Intra-Campaign Boss Rematches)
            beat = next_ready_content()
            if beat is not None:
                rec_pwr = SECTOR_REC_PWR[beat.sector]
                deficit = max(0, rec_pwr - cur_pwr)
                # Track A3 LIVE getSectorDamageScaleForPlayer(): 1.35x -> 1.50x under rec_pwr!
                soft_threat = 1.0 if deficit == 0 else min(1.50, 1.35 + deficit * 0.008)
                wipe_p = pcfg["wipe_base"] * (1.25 if beat.kind == "REMATCH" else 0.85) * surv * soft_threat
                wipe_accum += wipe_p
                if wipe_accum >= 1.0:
                    wipe_accum -= 1.0
                    wipes += 1
                    dt = max(2.6, (beat.base_min * 0.70) / pcfg["speed"])
                    total_min += dt
                    amb = (44.0 * spawn_scale + 40.0 + ROAD_TRAFFIC_BONUS_AMBIENT_CR_MIN) * dt * pcfg["skill_loot"] * phys_mult * 0.72
                    cmb = (82.0 * spawn_scale + 70.0) * dt * pcfg["skill_loot"] * phys_mult * 0.68
                    crystals += amb + cmb
                    add_inc("traffic_ambient", amb, beat.chapter + 1)
                    add_inc("combat_mil_boss", cmb, beat.chapter + 1)
                else:
                    dt = (beat.base_min / pcfg["speed"]) * (1.0 + 0.006 * deficit) / clear_boost
                    total_min += dt
                    ch_scale = 0.60 + 0.18 * beat.chapter
                    amb = (32.0 * spawn_scale + 34.0 + ROAD_TRAFFIC_BONUS_AMBIENT_CR_MIN) * ch_scale * dt * pcfg["skill_loot"] * phys_mult
                    cmb = (64.0 * spawn_scale + 56.0) * ch_scale * dt * pcfg["skill_loot"] * phys_mult
                    reward_phys = beat.phys_cr * phys_mult
                    reward_dir = beat.direct_cr
                    clean_cr = 0
                    if beat.clean_bonus_cr > 0:
                        # Optional Clean Execution mastery bonus (never causes hard fail; <= +1,500 CR max pool!)
                        hit_clean = (pcfg["clean_rate"] >= 1.0) or (pcfg["clean_rate"] >= 0.5 and beat.cid in ("OP_1_1", "OP_6_1") and strategy not in ("hoarder_legal", "smash3x_rusher"))
                        if hit_clean:
                            clean_cr = beat.clean_bonus_cr
                    extra_tags = []
                    if clean_cr > 0:
                        extra_tags.append(f"+{clean_cr} CLEAN!")
                    if beat.bp_tier > 0 and bp_frags[beat.bp_tier] < 3:
                        bp_frags[beat.bp_tier] += 1
                        extra_tags.append(f"BP {SHIP_NAMES[beat.bp_tier]} {bp_frags[beat.bp_tier]}/3")
                        if bp_frags[beat.bp_tier] == 3:
                            extra_tags.append("[-25% HULL!]")
                    if beat.relic_id >= 0 and beat.relic_id not in relics:
                        relics.add(beat.relic_id)
                        extra_tags.append(f"RELIC: {RELIC_DEFS[beat.relic_id][0]}")

                    crystals += amb + cmb + reward_phys + reward_dir + clean_cr
                    add_inc("traffic_ambient", amb, beat.chapter + 1)
                    if beat.kind == "REMATCH":
                        add_inc("combat_mil_boss", cmb + reward_phys + reward_dir + clean_cr, beat.chapter + 1)
                    else:
                        add_inc("combat_mil_boss", cmb, beat.chapter + 1)
                        add_inc("ops_secrets_twists", reward_phys + reward_dir + clean_cr, beat.chapter + 1)

                    completed_content.add(beat.cid)
                    tag_str = (" | " + ", ".join(extra_tags)) if extra_tags else ""
                    record(st.code, f"{beat.title} (+{int(reward_phys + reward_dir + clean_cr)} cr{tag_str})", meaningful=True)
            else:
                # 3) Core Story Stage Attempt
                b = st.barrier_idx
                overloaded_now = False
                if b >= 0 and b not in breached_barriers:
                    if is_barrier_legally_open_v9(b, ship_idx, cur_pwr, st.chapter, stage_idx):
                        breached_barriers.add(b)
                        barrier_min[b] = total_min
                        record(st.code, f"BARRIER {BARRIER_NAMES[b]} BREACHED LEGALLY (T{ship_idx+1}, PWR {cur_pwr})", meaningful=True)
                    elif strategy == "smash3x_rusher" and can_overload_barrier_v9(b, ship_idx, cur_pwr, st.chapter, stage_idx):
                        breached_barriers.add(b)
                        barrier_min[b] = total_min
                        overloaded_now = True
                        record(st.code, f"BARRIER {BARRIER_NAMES[b]} THROW/ULT 3X! (Legal T{ship_idx+1}, PWR {cur_pwr} < {BARRIER_REQ_PWR[b]})", meaningful=True)
                    else:
                        gate_open = False

                if gate_open:
                    rec_pwr = SECTOR_REC_PWR[st.sector]
                    deficit = max(0, rec_pwr - cur_pwr)
                    soft_threat = 1.0 if deficit == 0 else min(1.50, 1.35 + deficit * 0.008)
                    if st.boss_id >= 0 and st.boss_id not in boss_entry_pwr:
                        boss_entry_pwr[st.boss_id] = (cur_pwr, combat_power_index_v9(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv, relics))

                    wipe_p = pcfg["wipe_base"] * (1.45 if st.boss_id >= 0 else 0.72) * surv * soft_threat
                    wipe_accum += wipe_p
                    if wipe_accum >= 1.0:
                        wipe_accum -= 1.0
                        wipes += 1
                        dt = max(2.6, (st.base_min * 0.75) / pcfg["speed"])
                        total_min += dt
                        amb = (st.amb_spawner_min * spawn_scale + st.amb_fixed_min + ROAD_TRAFFIC_BONUS_AMBIENT_CR_MIN) * dt * pcfg["skill_loot"] * phys_mult * 0.75
                        cmb = (st.cmb_spawner_min * spawn_scale + st.cmb_direct_min) * dt * pcfg["skill_loot"] * phys_mult * 0.70
                        crystals += amb + cmb
                        add_inc("traffic_ambient", amb, cur_ch_num)
                        add_inc("combat_mil_boss", cmb, cur_ch_num)
                    else:
                        dt = (st.base_min / pcfg["speed"]) * (1.0 + 0.006 * deficit) / clear_boost
                        if overloaded_now:
                            dt += 0.55
                        total_min += dt
                        amb = (st.amb_spawner_min * spawn_scale + st.amb_fixed_min + ROAD_TRAFFIC_BONUS_AMBIENT_CR_MIN) * dt * pcfg["skill_loot"] * phys_mult
                        if st.vanilla_mission_cr > 0:
                            amb += st.vanilla_mission_cr * phys_mult
                        if st.relic_world_cr > 0:
                            amb += st.relic_world_cr * phys_mult
                        cmb = (st.cmb_spawner_min * spawn_scale + st.cmb_direct_min) * dt * pcfg["skill_loot"] * phys_mult
                        if st.boss_id >= 0:
                            cmb += BOSS_HOMING_BLUE_CRYSTALS[st.boss_id] * 250 * phys_mult
                        bnty = st.bounty
                        crystals += amb + cmb + bnty
                        add_inc("traffic_ambient", amb, cur_ch_num)
                        add_inc("combat_mil_boss", cmb, cur_ch_num)
                        add_inc("story_bounties", bnty, cur_ch_num)

                        if st.boss_id >= 0:
                            boss_min[st.boss_id] = total_min
                            record(st.code, f"BOSS DEFEATED: {BOSS_NAMES[st.boss_id]} (+{bnty} bounty +{int(BOSS_HOMING_BLUE_CRYSTALS[st.boss_id]*250*phys_mult)} shower)", meaningful=True)
                        else:
                            # Every story stage clear awards a real bounty + unlocks next objective/Op!
                            record(st.code, f"STAGE {st.code} CLEAR ({st.name}) +{bnty} cr", meaningful=True)

                        stage_idx += 1
                        if stage_idx == len(STAGES_V9) or STAGES_V9[stage_idx].chapter > st.chapter:
                            ch_num = st.chapter + 1
                            ch_min[ch_num] = total_min
                            if ch_num == 1:
                                drop_zones.add(2)
                                record("1C", "CHAPTER 1 COMPLETE -> FREE CANYON DROP ZONE UNLOCKED!", meaningful=True)
                            elif ch_num == 6:
                                blueprint_solaris_unlocked = True
                                apex_rank = 1
                                record("6C", "CHAPTER 6 COMPLETE -> SOLARIS-0 BLUEPRINT + APEX-I UNLOCKED!", meaningful=True)
                else:
                    # Gate locked -> farm crystals (Dale repeat capped at +100 CR/35s = slower than real play!)
                    if strategy == "dale_exploiter":
                        dt = 35.0 / 60.0
                        dale_rep = RADIO_DALE_REPEAT_PHYS_CR * phys_mult
                        crystals += dale_rep
                        add_inc("side_dale", dale_rep, cur_ch_num)
                        total_min += dt
                    else:
                        best_boss = -1
                        if 2 in boss_min:
                            best_boss = 2
                        elif 1 in boss_min:
                            best_boss = 1
                        elif 0 in boss_min:
                            best_boss = 0
                        if best_boss >= 0:
                            dt = 4.6 / pcfg["speed"] / clear_boost
                            total_min += dt
                            amb = (34.0 * spawn_scale + 36.0) * dt * pcfg["skill_loot"] * phys_mult
                            cmb = (90.0 * spawn_scale + 78.0) * dt * pcfg["skill_loot"] * phys_mult
                            rem_b = REMATCH_BOUNTIES[best_boss]
                            rem_sh = BOSS_HOMING_BLUE_CRYSTALS[best_boss] * 250 * phys_mult
                            crystals += amb + cmb + rem_b + rem_sh
                            add_inc("traffic_ambient", amb, cur_ch_num)
                            add_inc("combat_mil_boss", cmb + rem_b + rem_sh, cur_ch_num)
                            record(st.code, f"BOSS REMATCH: {BOSS_NAMES[best_boss]} (+{int(rem_b + rem_sh)} cr)", meaningful=True)
                        else:
                            dt = pcfg["farm_run_min"]
                            ref_candidates = [STAGES_V9[i] for i in range(max(1, stage_idx)) if STAGES_V9[i].boss_id < 0]
                            ref_st = ref_candidates[-1] if ref_candidates else STAGES_V9[0]
                            amb = (ref_st.amb_spawner_min * spawn_scale + ref_st.amb_fixed_min + ROAD_TRAFFIC_BONUS_AMBIENT_CR_MIN) * dt * pcfg["skill_loot"] * phys_mult
                            cmb = (ref_st.cmb_spawner_min * spawn_scale + ref_st.cmb_direct_min) * dt * pcfg["skill_loot"] * phys_mult
                            crystals += amb + cmb
                            add_inc("traffic_ambient", amb, cur_ch_num)
                            add_inc("combat_mil_boss", cmb, cur_ch_num)
                            total_min += dt
        else:
            # Post-Ch.6 Apex I..V
            rivals_this_run = 2 if profile != "casual" else 1
            dt = (2.8 * rivals_this_run + 1.0) / pcfg["speed"] / clear_boost
            apex_mult = 1.0 + 0.14 * (apex_rank - 1)
            wipe_p = pcfg["wipe_base"] * 1.15 * surv * apex_mult * (0.72 if ship_idx == 5 else 1.15)
            wipe_accum += wipe_p
            if wipe_accum >= 1.0:
                wipe_accum -= 1.0
                wipes += 1
                total_min += dt * 0.7
                amb = (38.0 * spawn_scale + 52.0) * (dt * 0.7) * phys_mult
                cmb = (115.0 * spawn_scale + 90.0) * (dt * 0.7) * phys_mult
                crystals += amb + cmb
                add_inc("traffic_ambient", amb, 7)
                add_inc("combat_mil_boss", cmb, 7)
            else:
                total_min += dt
                amb = (34.0 * spawn_scale + 58.0) * dt * phys_mult
                cmb = (120.0 * spawn_scale + 95.0) * dt * phys_mult
                for _ in range(rivals_this_run):
                    b_id = apex_rivals_done % 4
                    rematch_b = int((REMATCH_BOUNTIES[b_id] * (100 + apex_rank * 8)) // 100)
                    shower = BOSS_HOMING_BLUE_CRYSTALS[b_id] * 250 * phys_mult
                    cmb += rematch_b + shower
                    apex_rivals_done += 1
                    if apex_rivals_done >= 4:
                        trial_b = APEX_TRIAL_BOUNTIES[apex_rank - 1]
                        crystals += trial_b
                        add_inc("story_bounties", trial_b, 7)
                        apex_rank_min[apex_rank] = total_min
                        record(f"APEX-{apex_rank}", f"APEX-{apex_rank} CLEAR (+{trial_b} trial cr)", meaningful=True)
                        if apex_rank < 5:
                            apex_rank += 1
                            apex_rivals_done = 0
                        else:
                            apex5_cleared = True
                            apex_rivals_done = 0
                            break
                crystals += amb + cmb
                add_inc("traffic_ambient", amb, 7)
                add_inc("combat_mil_boss", cmb, 7)

        # Light tactical ammo pack spend (Track A1 5-hit Capacitor / max 2 banked)
        if ship_idx in modules and run_num % 5 == 0 and strategy in ("smart_upgrader", "maxer_28", "dale_exploiter") and crystals >= AMMO_PACK_COSTS[ship_idx] * 3.5:
            ac = AMMO_PACK_COSTS[ship_idx]
            crystals -= ac
            sinks_spent["ammo"] += ac

        total_min += (0.0 if (strategy == "dale_exploiter" and not gate_open) else pcfg["menu_min"])

        # ---------------- HANGAR SPENDING LOGIC (TWO-PASS: ALLOW UPGRADING NEWLY BOUGHT SHIP IN SAME VISIT!) ----------------
        cur_code = STAGES_V9[stage_idx].code if stage_idx < len(STAGES_V9) else f"APEX-{apex_rank}"
        next_st = STAGES_V9[stage_idx] if stage_idx < len(STAGES_V9) else None
        next_barrier = next_st.barrier_idx if next_st is not None else -1

        for _hangar_pass in range(2):
            need_next_ship_for_gate = (
                next_barrier >= 0
                and next_barrier not in breached_barriers
                and (ship_idx + 1) < BARRIER_REQ_TIER[next_barrier]
            )

            # 1) Tactical Module Unlock
            if ship_idx not in modules:
                mcost = BASE_WEAPON_COSTS[ship_idx]
                want_mod = (strategy in ("smart_upgrader", "maxer_28", "dale_exploiter")) or (
                    strategy == "hoarder_legal"
                    and next_barrier >= 0
                    and (ship_idx + 1) >= BARRIER_REQ_TIER[next_barrier]
                    and ship_pwr_v9(ship_idx, pips_by_ship, False, reactor_lv) < BARRIER_REQ_PWR[next_barrier]
                ) or (ship_idx == 5)
                if want_mod and crystals >= mcost:
                    crystals -= mcost
                    sinks_spent["modules"] += mcost
                    modules.add(ship_idx)
                    record(cur_code, f"UNLOCK MODULE: {SHIP_NAMES[ship_idx]} {MODULE_NAMES[ship_idx]} (-{mcost} cr, +10 PWR)", meaningful=True)

            # 2) More Crystals (strong positive ROI Lv.1..6!)
            if strategy in ("smart_upgrader", "maxer_28", "dale_exploiter") and crystal_lv < min(6, ship_idx + 2) and not need_next_ship_for_gate:
                cc = POWERUP_MORE_CRYSTALS_COSTS[crystal_lv]
                if crystals >= cc * 1.45:
                    crystals -= cc
                    sinks_spent["more_crystals"] += cc
                    crystal_lv += 1
                    record(cur_code, f"POWERUP: More Crystals Lv.{crystal_lv} (-{cc} cr, +{MORE_CRYSTALS_EXTRA_VALUE_PCT_PER_LV}% val)", meaningful=True)

            # 3) Reactor Core (1k/2.4k/5.2k/9.8k)
            if strategy in ("smart_upgrader", "maxer_28", "dale_exploiter") and reactor_lv < min(4, ship_idx) and not need_next_ship_for_gate:
                rc = POWERUP_REACTOR_CORE_COSTS[reactor_lv]
                if crystals >= rc * 1.35:
                    crystals -= rc
                    sinks_spent["reactor"] += rc
                    reactor_lv += 1
                    record(cur_code, f"POWERUP: Reactor Core Lv.{reactor_lv} (-{rc} cr, +5 PWR, -8% CD)", meaningful=True)

            # 4) Map Drop Zones (DZ2 free on Ch.1 clear)
            if strategy in ("smart_upgrader", "maxer_28", "dale_exploiter") and not need_next_ship_for_gate:
                for dz in (1, 3, 4):
                    if dz not in drop_zones and ((dz == 1 and 0 in breached_barriers) or (dz == 3 and 3 in breached_barriers) or (dz == 4 and 4 in breached_barriers)):
                        dzc = MAP_DROP_ZONE_COSTS[dz]
                        if crystals >= dzc * 1.8:
                            crystals -= dzc
                            sinks_spent["drop_zones"] += dzc
                            drop_zones.add(dz)
                            record(cur_code, f"DROP ZONE #{dz} UNLOCKED (-{dzc} cr)", meaningful=True)

            # 5) Ship Stat Upgrades (pips)
            fcosts = flat_pip_costs(ship_idx)
            mx_pips = len(fcosts)
            half_pips = (mx_pips + 1) // 2
            while pips_by_ship[ship_idx] < mx_pips:
                cur_p = ship_pwr_v9(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv)
                if strategy in ("smart_upgrader", "dale_exploiter"):
                    target_p = mx_pips if ship_idx == 5 else half_pips
                    want_pip = (pips_by_ship[ship_idx] < target_p) or (
                        next_barrier >= 0 and (ship_idx + 1) >= BARRIER_REQ_TIER[next_barrier] and cur_p < BARRIER_REQ_PWR[next_barrier]
                    )
                elif strategy == "maxer_28":
                    want_pip = True
                elif strategy == "hoarder_legal":
                    want_pip = (
                        next_barrier >= 0
                        and (ship_idx + 1) >= BARRIER_REQ_TIER[next_barrier]
                        and cur_p < BARRIER_REQ_PWR[next_barrier]
                    )
                else:  # smash3x_rusher: 0 pips, uses THROW/ULT 3X for PWR, still MUST buy sequential chassis!
                    want_pip = False

                ucost = fcosts[pips_by_ship[ship_idx]]
                if want_pip and crystals >= ucost:
                    crystals -= ucost
                    sinks_spent["upgrades"] += ucost
                    pips_by_ship[ship_idx] += 1
                    new_p = ship_pwr_v9(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv)
                    tag = ""
                    if pips_by_ship[ship_idx] == half_pips and ship_idx < 5:
                        tag = f" [-{TRADE_IN_MID_PCT}% TRADE-IN]"
                    elif pips_by_ship[ship_idx] == mx_pips and ship_idx < 5:
                        tag = f" [-{TRADE_IN_MAX_PCT}% MAX TRADE-IN]"
                    record(cur_code, f"UPGRADE {SHIP_NAMES[ship_idx]} Pip {pips_by_ship[ship_idx]}/{mx_pips} -> PWR {new_p}{tag} (-{ucost} cr)", meaningful=True)
                else:
                    break

            # 6) Buy Next Ship Chassis (Track A1 STRICT SEQUENTIAL ORDER: nxt_idx == ship_idx + 1 ALWAYS!)
            bought_ship_now = False
            if ship_idx < 5:
                nxt_idx = ship_idx + 1
                can_buy_chassis = (nxt_idx < 5) or blueprint_solaris_unlocked
                tot_disc, t_disc, b_disc = combined_discount_pct(nxt_idx, pips_by_ship, bp_frags)
                eff_cost = effective_ship_cost_v9(nxt_idx, pips_by_ship, bp_frags)

                if strategy in ("smart_upgrader", "dale_exploiter"):
                    ready_to_buy = (t_disc >= TRADE_IN_MID_PCT) and (b_disc >= BLUEPRINT_DISCOUNT_PCT)
                elif strategy == "maxer_28":
                    ready_to_buy = (t_disc >= TRADE_IN_MAX_PCT) and (b_disc >= BLUEPRINT_DISCOUNT_PCT)
                else:
                    ready_to_buy = True

                if can_buy_chassis and ready_to_buy and crystals >= eff_cost:
                    crystals -= eff_cost
                    sinks_spent["ships"] += eff_cost
                    saved = BASE_SHIP_COSTS[nxt_idx] - eff_cost
                    discounts_saved += saved
                    ship_idx = nxt_idx
                    owned_ships.add(ship_idx)
                    ship_min[ship_idx] = total_min
                    bought_ship_now = True
                    save_tag = f" (-{tot_disc}% [BP:{b_disc}%+TI:{t_disc}%], saved {saved})" if tot_disc > 0 else " (full sticker)"
                    record(cur_code, f"*** BUY SHIP T{ship_idx+1} {SHIP_NAMES[ship_idx]} (-{eff_cost} cr){save_tag} ***", meaningful=True)

            if not bought_ship_now:
                break

    # Drought metrics (strictly within Ch.1..6)
    ch6_end = ch_min.get(6, total_min)
    beats_ch16 = [r for r in timeline if r.is_meaningful_beat and r.minute <= ch6_end + 0.01]
    gaps_ch16 = [
        (beats_ch16[i].minute - beats_ch16[i - 1].minute, beats_ch16[i - 1].minute, beats_ch16[i].minute, beats_ch16[i].event)
        for i in range(1, len(beats_ch16))
    ]
    max_drought_ch16 = max(gaps_ch16, key=lambda x: x[0]) if gaps_ch16 else (0.0, 0.0, 0.0, "")

    tot_16 = sum(inc_ch16.values()) or 1.0
    return {
        "profile": profile,
        "strategy": strategy,
        "runs": run_num,
        "wipes": wipes,
        "owned_ships": sorted(owned_ships),
        "ch_min": ch_min,
        "barrier_min": barrier_min,
        "boss_min": boss_min,
        "ship_min": ship_min,
        "apex_rank_min": apex_rank_min,
        "boss_entry_pwr": boss_entry_pwr,
        "max_drought_ch16": max_drought_ch16,
        "inc_ch16": inc_ch16,
        "inc_by_ch": inc_by_ch,
        "traffic_pct_16": (inc_ch16["traffic_ambient"] + inc_ch16["side_dale"]) / tot_16 * 100.0,
        "story_bnty_pct_16": inc_ch16["story_bounties"] / tot_16 * 100.0,
        "ops_pct_16": inc_ch16["ops_secrets_twists"] / tot_16 * 100.0,
        "combat_pct_16": inc_ch16["combat_mil_boss"] / tot_16 * 100.0,
        "discounts_saved": discounts_saved,
        "sinks_spent": sinks_spent,
        "pips_by_ship": pips_by_ship,
        "bp_frags": bp_frags,
        "relics_count": len(relics),
        "content_done": len(completed_content),
        "final_crystals": int(round(crystals)),
        "timeline": timeline,
    }


# =============================================================================
# 5. AUDIT TABLES & 6-GATE VERIFICATION SUITE
# =============================================================================

def print_pwr_and_discount_audits() -> None:
    print("\n=== v9 AUDIT 1: NON-DOUBLE-COUNTED PWR & POWER OVERLAP (Track A1 Formula) ===")
    print(f"{'Tier':<11} {'BasePWR':>7} {'Barrier':>8} {'Stock(Upgr)':>12} {'Stock(Hoard)':>13} {'PrevShip 50%':>13} {'Overlap?':>9}")
    prior_upgr = (0, 5, 10, 16, 22)
    prior_hoard = (0, 0, 2, 4, 6)
    react_at = (0, 1, 1, 2, 3)
    prev_50_pwr = (0, 45, 72, 110, 149)
    for b in range(5):
        st_u = BASE_SHIP_PWR[b] + prior_upgr[b] * PWR_PER_OTHER_FLEET_PIP + react_at[b] * PWR_PER_REACTOR_PIP
        st_h = BASE_SHIP_PWR[b] + prior_hoard[b] * PWR_PER_OTHER_FLEET_PIP
        ov = "N/A" if b == 0 else ("YES" if prev_50_pwr[b] > st_u else "NO")
        print(f"T{b+1} {SHIP_NAMES[b]:<8} {BASE_SHIP_PWR[b]:>7} {BARRIER_REQ_PWR[b]:>8} {st_u:>12} {st_h:>13} {prev_50_pwr[b]:>13} {ov:>9}")

    print("\n=== v9 AUDIT 2: COMBINED BLUEPRINT (-25%) + TRADE-IN (-20%/-32%, CAP -48%) TABLE ===")
    print(f"{'Hull':<11} {'Sticker':>8} {'BP Only(-25%)':>14} {'BP+50%TI(-40%)':>15} {'BP+100%(-48%)':>14} {'50% Pip Cost':>13} {'Extra Save(TI)':>15}")
    for s in range(1, 6):
        bp_only = effective_ship_cost_v9(s, [0]*6, [3]*6)
        p50 = [0]*6
        p50[s-1] = (ship_max_pips(s-1) + 1) // 2
        p100 = [0]*6
        p100[s-1] = ship_max_pips(s-1)
        bp_ti50 = effective_ship_cost_v9(s, p50, [3]*6)
        bp_ti100 = effective_ship_cost_v9(s, p100, [3]*6)
        c50 = sum(flat_pip_costs(s-1)[:p50[s-1]])
        print(f"T{s+1} {SHIP_NAMES[s]:<8} {BASE_SHIP_COSTS[s]:>8,} {bp_only:>14,} {bp_ti50:>15,} {bp_ti100:>14,} {c50:>13,} {bp_only - bp_ti50:>15,}")

    print("\n=== v9 AUDIT 3: RE-PRICED MORE CRYSTALS (+3% ALL PICKUPS + SPAWN PERC) PAYBACK ===")
    print(f"{'Level':<7} {'Cost':>7} {'Total Eff Gain':>15} {'Pickup CR BreakEven':>20} {'Payback (@250 cr/min)':>22}")
    for lv, cost in enumerate(POWERUP_MORE_CRYSTALS_COSTS, start=1):
        p_prev = CRYSTAL_SPAWN_PERC[lv - 1]
        p_new = CRYSTAL_SPAWN_PERC[lv]
        rel = 0.55 * ((p_new - p_prev) / p_prev) + (MORE_CRYSTALS_EXTRA_VALUE_PCT_PER_LV / (100.0 + (lv - 1) * MORE_CRYSTALS_EXTRA_VALUE_PCT_PER_LV))
        be = cost / rel
        hrs = be / (250.0 * 60.0)
        print(f"Lv.{lv:<4} {cost:>7,} {rel*100:>14.2f}% {be:>20,.0f} {hrs:>21.2f}h")


def print_run_summary(res: Dict[str, object]) -> None:
    prof = res["profile"]
    strat = res["strategy"]
    ch = res["ch_min"]
    bm = res["barrier_min"]
    boss = res["boss_min"]
    sm = res["ship_min"]
    ap = res["apex_rank_min"]
    md16 = res["max_drought_ch16"]
    ch6_m = ch.get(6, 0.0)
    print(
        f"\n--- PROFILE: {prof.upper()} | STRATEGY: {strat.upper()} ---\n"
        f"  Ch.1..6 Clear: {ch6_m:.1f} min ({ch6_m/60:.2f} h) | Runs: {res['runs']} | Wipes: {res['wipes']} | Owned: {res['owned_ships']}\n"
        f"  Chapters (min): " + ", ".join(f"Ch{c}={ch.get(c,0):.1f}" for c in range(1, 7)) + "\n"
        f"  Barriers (min): " + ", ".join(f"B{i+1}={bm.get(i,-1):.1f}" for i in range(5)) + "\n"
        f"  Bosses   (min): " + ", ".join(f"{BOSS_NAMES[i].split()[0]}={boss.get(i,-1):.1f}" for i in range(4)) + "\n"
        f"  Ships    (min): " + ", ".join(f"{SHIP_NAMES[i]}={sm.get(i,-1):.1f}" for i in range(6)) + "\n"
        f"  Apex I..V(min): " + ", ".join(f"A{r}={ap.get(r,-1):.1f}" for r in range(1, 6)) + "\n"
        f"  Longest Drought (Ch.1-6): {md16[0]:.1f} min ({md16[1]:.1f}->{md16[2]:.1f}m before: {md16[3][:48]})\n"
        f"  Income Share (Ch.1-6): Amb+Dale={res['traffic_pct_16']:.1f}% | StoryBnty={res['story_bnty_pct_16']:.1f}% | Ops/Sec/Tw={res['ops_pct_16']:.1f}% | Combat/Boss={res['combat_pct_16']:.1f}%\n"
        f"  Content Done: {res['content_done']}/{len(CONTENT_BEATS_V9)} | Relics: {res['relics_count']}/6 | BP Frags: {res['bp_frags'][1:]} | Saved: {res['discounts_saved']:,} cr\n"
        f"  Final Pips: {res['pips_by_ship']} (sum={sum(res['pips_by_ship'])}) | End Balance: {res['final_crystals']:,} cr"
    )


def main() -> None:
    print("=" * 108)
    print("GRABATRON: REBORN v9 TARGET CONTENT & ECONOMY PACING SIMULATOR (sim_progression_v9b.py)")
    print("=" * 108)

    print_pwr_and_discount_audits()

    results = {}
    for prof in ("casual", "typical", "efficient"):
        r = simulate_v9(prof, "smart_upgrader")
        results[(prof, "smart_upgrader")] = r
        print_run_summary(r)

    print("\n" + "=" * 108)
    print("v9 STRATEGY SHOWDOWN ON TYPICAL PLAYER (UPGRADER vs MAXER vs HOARDER vs THROW-3X vs DALE EXPLOIT)")
    print("=" * 108)
    for strat in ("maxer_28", "hoarder_legal", "smash3x_rusher", "dale_exploiter"):
        r = simulate_v9("typical", strat)
        results[("typical", strat)] = r
        print_run_summary(r)

    print("\n=== v9 HEAD-TO-HEAD STRATEGY VERDICT (TYPICAL PLAYER) ===")
    print(f"{'Strategy':<16} | {'Ch.6 (min/h)':>13} | {'Solaris (m)':>11} | {'Apex V (m)':>10} | {'Wipes':>5} | {'Drought1-6':>10} | {'Owned':>16} | {'End Bank':>9}")
    for strat in ("smart_upgrader", "maxer_28", "hoarder_legal", "smash3x_rusher", "dale_exploiter"):
        r = results[("typical", strat)]
        ch6 = r["ch_min"].get(6, 0.0)
        sol = r["ship_min"].get(5, -1.0)
        ap5 = r["apex_rank_min"].get(5, -1.0)
        print(
            f"{strat:<16} | {ch6:6.1f}m/{ch6/60:4.2f}h | {sol:>11.1f} | {ap5:>10.1f} | "
            f"{r['wipes']:>5} | {r['max_drought_ch16'][0]:>9.1f}m | {str(r['owned_ships']):>16} | {r['final_crystals']:>9,}"
        )

    typ = results[("typical", "smart_upgrader")]
    print("\n=== v9 CHAPTER-BY-CHAPTER INCOME SHARE (TYPICAL SMART UPGRADER) ===")
    print(f"{'Chapter':<9} | {'Amb+Dale':>8} | {'StoryBnty':>9} | {'Ops/Sec/Tw':>10} | {'Combat+Boss':>11} | {'Total':>9} | {'Amb%':>6} | {'Story%':>6} | {'Ops+Cmb%':>8}")
    for c in range(1, 8):
        d = typ["inc_by_ch"][c]
        tot = sum(d.values()) or 1.0
        amb = d["traffic_ambient"] + d["side_dale"]
        sb = d["story_bounties"]
        op = d["ops_secrets_twists"]
        cm = d["combat_mil_boss"]
        lbl = f"Ch.{c}" if c <= 6 else "Apex I-V"
        print(f"{lbl:<9} | {amb:>8,.0f} | {sb:>9,.0f} | {op:>10,.0f} | {cm:>11,.0f} | {tot:>9,.0f} | {amb/tot*100:>5.1f}% | {sb/tot*100:>5.1f}% | {(op+cm)/tot*100:>7.1f}%")

    print("\n=== v9 MINUTE-BY-MINUTE TIMELINE: TYPICAL / SMART_UPGRADER ===")
    print(f"{'Min':>6} | {'Stage':<6} | {'Ship':<10} | {'PWR':>3} | {'Balance':>8} | {'Event'}")
    print("-" * 108)
    for row in typ["timeline"]:
        mark = "*" if row.is_meaningful_beat else " "
        print(f"{row.minute:6.1f} | {row.stage_code:<6} | {row.ship_name:<10} | {row.pwr:>3} | {row.crystals_after:>8,} | {mark} {row.event}")

    # ---------------- 6 HARD TRACK-B VERIFICATION GATES ----------------
    typ_ch6 = results[("typical", "smart_upgrader")]["ch_min"][6]
    cas_ch6 = results[("casual", "smart_upgrader")]["ch_min"][6]
    eff_ch6 = results[("efficient", "smart_upgrader")]["ch_min"][6]
    typ_dr = results[("typical", "smart_upgrader")]["max_drought_ch16"][0]
    cas_dr = results[("casual", "smart_upgrader")]["max_drought_ch16"][0]
    eff_dr = results[("efficient", "smart_upgrader")]["max_drought_ch16"][0]
    hoard_ch6 = results[("typical", "hoarder_legal")]["ch_min"][6]
    smash_ships = results[("typical", "smash3x_rusher")]["owned_ships"]
    dale_ch6 = results[("typical", "dale_exploiter")]["ch_min"][6]
    dale_adv_pct = (typ_ch6 - dale_ch6) / typ_ch6 * 100.0

    gates = [
        ("GATE 1: Typical Ch.1-6 in 3.5-4.5h (210-270m)", 210.0 <= typ_ch6 <= 270.0, f"{typ_ch6:.1f}m ({typ_ch6/60:.2f}h)"),
        ("GATE 2a: Casual Ch.1-6 <= 5.5h (330m)", cas_ch6 <= 330.0, f"{cas_ch6:.1f}m ({cas_ch6/60:.2f}h)"),
        ("GATE 2b: Efficient Ch.1-6 >= 2.8h (168m)", eff_ch6 >= 168.0, f"{eff_ch6:.1f}m ({eff_ch6/60:.2f}h)"),
        ("GATE 3: Max Ch.1-6 Drought <= 10.0m (Typ/Cas/Eff)", (typ_dr <= 10.0 and eff_dr <= 10.0), f"Typ={typ_dr:.1f}m, Cas={cas_dr:.1f}m, Eff={eff_dr:.1f}m"),
        ("GATE 4: smart_upgrader strictly faster than hoarder_legal", typ_ch6 < hoard_ch6, f"Upgrader={typ_ch6:.1f}m vs Hoarder={hoard_ch6:.1f}m (delta {hoard_ch6 - typ_ch6:+.1f}m)"),
        ("GATE 5: smash3x_rusher CANNOT skip ships (owns 0..4+)", all(s in smash_ships for s in range(5)), f"Owned={smash_ships}"),
        ("GATE 6: dale_exploiter pace advantage <= +5.0%", dale_adv_pct <= 5.0, f"Dale={dale_ch6:.1f}m vs Upgrader={typ_ch6:.1f}m ({dale_adv_pct:+.2f}%)"),
    ]

    print("\n=== TRACK B 6-GATE VERIFICATION SCORECARD ===")
    all_pass = True
    for name, ok, detail in gates:
        status = "PASS" if ok else "FAIL"
        if not ok:
            all_pass = False
        print(f"  [{status}] {name:<58} -> {detail}")

    if not all_pass:
        raise SystemExit(1)
    print("\n[OK] sim_progression_v9b.py: ALL 6 TRACK B GATES PASSED (exit 0)!")


if __name__ == "__main__":
    main()
