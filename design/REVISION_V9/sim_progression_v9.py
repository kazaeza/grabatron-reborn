#!/usr/bin/env python3
"""
Grabatron: REBORN v8 -> Revision v9 Fresh-Eyes Progression & Economy Simulator
Owner: @balance-architect (Lens 1 paired with @economy-combat-designer)

100% grounded in EXACT verified v8 source constants from:
  - scratch/reborn/src/ships/com/fgol/game/ShipBridge.java
  - scratch/reborn/src/ships/com/fgol/reborn/RebornShipSystems.java
  - scratch/reborn/src/campaign/com/fgol/reborn/CampaignManager.java
  - scratch/reborn/src/campaign/com/fgol/game/CampaignBridge.java
  - scratch/reborn/src/bosses/com/fgol/reborn/RebornBosses.java
  - scratch/reborn/src/bosses/com/fgol/reborn/RebornNpcWorld.java
  - scratch/reborn/src/bosses/com/fgol/game/NpcBridge.java
  - scratch/verify_reborn_v8_jadx/sources/com/fgol/game/ShipStats.java
  - scratch/verify_reborn_v8_jadx/sources/com/fgol/game/ObjCrystal.java
  - scratch/verify_reborn_v8_jadx/sources/com/fgol/game/SpawnerManager.java
  - scratch/verify_reborn_v8_jadx/sources/com/fgol/game/ObjMovingCar.java
  - scratch/verify_reborn_v8_jadx/sources/com/fgol/game/ObjPlayer.java
  - scratch/verify_reborn_v8_jadx/sources/com/fgol/game/MissionManager.java

Zero edits to game code/assets. Exits 0 and emits full diagnostic tables for
01_progression_timeline.md.
"""

from dataclasses import dataclass, field
from typing import Dict, List, Optional, Tuple
import math


# =============================================================================
# 1. EXACT VERIFIED v8 CODE CONSTANTS (WITH FILE:LINE PROVENANCE)
# =============================================================================

# ObjCrystal.java:58 / GameOverScreen.java:36
CRYSTAL_VALUES = (10, 50, 250, 1000)  # Red, Green, Blue, Black

# ShipStats.java:5 (VANILLA UNMODIFIED in v8! NOT {40..100} as assumed in v5 sim!)
CRYSTAL_SPAWN_PERC = (65, 70, 75, 80, 85, 90, 94, 97, 100)

# ShipBridge.java:67-76, 115-118, 249-350
BASE_SHIP_COSTS = (0, 3200, 9500, 20000, 38000, 88000)
BASE_WEAPON_COSTS = (400, 900, 1600, 2800, 4800, 9500)
AMMO_PACK_COSTS = (350, 450, 550, 650, 800, 950)
AMMO_PACK_ROUNDS = (4, 4, 4, 4, 5, 5)
MAX_SHIP_AMMO = (8, 8, 10, 10, 12, 12)
BASE_SHIP_PWR = (10, 22, 40, 62, 88, 124)
BASE_MAX_HP = (125, 165, 205, 275, 315, 370)

HP_PER_SHIELD_PIP = 22
HAZARD_RES_PER_SHIELD_PIP = 7
PWR_PER_STAT_PIP = 5
PWR_PER_FLEET_PIP = 3
PWR_PER_REACTOR_PIP = 5
PWR_MODULE_BONUS = 10

FLEET_CR_PCT_PER_PIP = 2
FLEET_CR_PCT_CAP = 80
FLEET_CLAW_PCT_PER_PIP = 2
FLEET_CLAW_PCT_CAP = 80
PIRATE_JAMMER_CR_PCT = 10

TRADE_IN_MID_PCT = 15  # bought * 2 >= max
TRADE_IN_MAX_PCT = 28  # bought >= max

SHIP_NAMES = ("SCOUT", "MUSTAX", "HORNET", "TALONATOR", "XENOCLAW", "SOLARIS-0")
MODULE_NAMES = (
    "EMP DISRUPTER", "KINETIC PULSE", "PRECISION LANCE",
    "GRAVITY WELL", "MICRO-SWARM", "SINGULARITY BEAM",
)

MIN_UPGRADES = (
    (1, 1, 1), (1, 2, 2), (3, 2, 3), (2, 3, 3), (4, 4, 4), (5, 5, 5),
)
MAX_UPGRADES = (
    (4, 4, 4), (4, 6, 5), (7, 6, 6), (5, 7, 7), (8, 8, 8), (9, 9, 9),
)
# ShipBridge.java:317-350 -> 9/10/11/11/12/12 = 65 total fleet pips (245,000 cr)
UPGRADE_COSTS: Tuple[Tuple[Tuple[int, ...], ...], ...] = (
    ((250, 500, 850), (250, 500, 850), (250, 550, 900)),                                  # S0: 9 pips = 4,900
    ((500, 950, 1500), (550, 1000, 1600, 2300), (500, 1000, 1550)),                       # S1: 10 pips = 11,450
    ((900, 1450, 2100, 2900), (950, 1500, 2200, 3050), (900, 1500, 2150)),                # S2: 11 pips = 19,600
    ((1500, 2300, 3300), (1550, 2400, 3500, 4800), (1500, 2350, 3400, 4600)),             # S3: 11 pips = 31,200
    ((2600, 3900, 5400, 7200), (2700, 4050, 5600, 7500), (2550, 3850, 5300, 7000)),       # S4: 12 pips = 57,650
    ((5500, 8200, 11500, 15500), (5500, 8200, 11500, 15500), (5200, 7800, 11000, 14800)), # S5: 12 pips = 120,200
)

# ShipBridge.java:284-290
POWERUP_MORE_CRYSTALS_COSTS = (500, 1000, 1800, 3200, 5500, 9000, 14000, 22000)  # sum = 57,000
POWERUP_EXTRA_LIVES_COSTS = (2500, 5000)
POWERUP_REACTOR_CORE_COSTS = (1500, 3800, 8200, 16500)                            # sum = 30,000

# CampaignManager.java:81-87, 132-162
BARRIER_NAMES = ("B1 West HV", "B2 SAM Wall", "B3 Phase-Lock", "B4 A51 Quar", "B5 Deep Vault")
BARRIER_TILE_X = (112, 430, 716, 896, 1000)
BARRIER_REQ_TIER = (1, 2, 3, 4, 5)
BARRIER_REQ_PWR = (18, 30, 52, 82, 116)
BARRIER_REQ_CHAPTER = (0, 1, 2, 3, 4)

# CampaignManager.java:132-139 (sum = 93,450 cr)
STAGE_BOUNTIES = (
    450, 800, 1600,             # Ch.1: 2,850
    1100, 1400, 1800, 3400,     # Ch.2: 7,700
    1600, 2200, 2800, 5200,     # Ch.3: 11,800
    2800, 3400, 4200, 7800,     # Ch.4: 18,200
    5200, 5500, 6200, 7500,     # Ch.5: 24,400
    5500, 6500, 16500,          # Ch.6: 28,500
)
# CampaignManager.java:142-144 (DEAD UNUSED reference array matching stage climaxes)
CHAPTER_BOUNTIES_DEAD = (1600, 3400, 5200, 7800, 7500, 16500)
# CampaignManager.java:147-154
REMATCH_BOUNTIES = (1500, 2200, 3200, 4800)
APEX_TRIAL_BOUNTIES = (3000, 4200, 5800, 7800, 10500)  # sum = 31,300
# CampaignManager.java:157-162
MAP_DROP_ZONE_COSTS = (0, 800, 2800, 8000, 16000)      # sum = 27,600
MAP_DROP_ZONE_REQ_PWR = (0, 18, 44, 78, 112)

# CampaignManager.java:213-221 (DEAD UNUSED array vs live getSectorRecPwr L1197-1214!)
STAGE_REQ_PWR_DEAD = (
    10, 18, 26,
    30, 40, 46, 52,
    52, 66, 74, 82,
    82, 96, 106, 116,
    116, 124, 132, 140,
    148, 156, 166,
    180,
)
# CampaignManager.java:1197-1214 (LIVE soft-gate sector recommended PWR)
SECTOR_REC_PWR_LIVE = {
    "Pastures": 10, "PowerPlant": 18, "IronCanyon": 40,
    "BoomTown": 66, "Area51Surface": 96, "DeepVault": 124,
}

# RebornBosses.java:278, 297, 300, 308
BOSS_NAMES = ("VALKYRIE-07", "PROJECT ICARUS", "NIGHTSHADE-9", "ARCHON-ZERO")
BOSS_MAX_HP = (360, 480, 640, 880)
BOSS_HOMING_BLUE_CRYSTALS = (4, 5, 6, 8)  # x250 cr physical crystals -> 1000, 1250, 1500, 2000 base!
APEX_HP_MULT_PERC = (100, 125, 150, 175, 200, 220)

# CampaignManager.java:3025-3039 (direct non-multiplied military bonuses)
MILITARY_BONUS_HELI = 45
MILITARY_BONUS_TANK = 55
MILITARY_BONUS_JET = 65

# RebornNpcWorld.java:698, 1029-1030 (resets EVERY run in onNewRun()!)
RADIO_SHACK_PHYS_CR = 400     # 1 Blue + 3 Green auto-homing
RADIO_DALE_PHYS_CR = 250      # 5 Green auto-homing
RADIO_DALE_DIRECT_CR = 250    # CampaignManager.grantSideQuestCrystals(250)

# Static Black Relics (CampaignManager.java:165-170): 4x 1,000 cr 1st claim (250 cr repeat)
STATIC_BLACK_RELIC_FIRST_CR = 1000
STATIC_BLACK_RELIC_REPEAT_CR = 250


# =============================================================================
# 2. EXACT VANILLA CRYSTAL DROP EXPECTATIONS (SpawnerManager.java:363)
# =============================================================================

# Verified rows from SpawnerManager.crystalSpawnTable[id] -> (pRed, pGreen, pBlue, pBlack)
CRYSTAL_TABLES = {
    "animal":         (20, 5, 0, 0),    # EV@100% = 4.5 cr
    "civilian":       (95, 5, 0, 0),    # EV@100% = 12.0 cr
    "cop":            (35, 10, 5, 0),   # EV@100% = 21.0 cr
    "soldier":        (55, 15, 5, 0),   # EV@100% = 25.5 cr
    "elite_soldier":  (0, 40, 10, 2),   # EV@100% = 65.0 cr
    "tank":           (60, 30, 10, 0),  # EV@100% = 46.0 cr (+55 direct)
    "elite_tank":     (30, 50, 15, 5),  # EV@100% = 115.5 cr (+55 direct)
    "heli_easy":      (0, 75, 25, 0),   # EV@100% = 100.0 cr (+45 direct)
    "heli_med":       (0, 40, 58, 2),   # EV@100% = 185.0 cr (+45 direct)
    "heli_hard":      (0, 0, 95, 5),    # EV@100% = 287.5 cr (+45 direct)
    "parked_car":     (90, 10, 0, 0),   # EV@100% = 14.0 cr
    "farm_bldg":      (0, 90, 10, 0),   # EV@100% = 70.0 cr
    "a51_bldg":       (0, 70, 28, 2),   # EV@100% = 125.0 cr
    "town_bldg":      (0, 90, 10, 0),   # EV@100% = 70.0 cr
    "road_car":       (0, 0, 0, 0),     # EV@100% = 0.0 cr (ObjMovingCar.java:655 -> table 31/32!)
    "abduct_civ":     (80, 20, 0, 0),   # EV@100% = 18.0 cr
    "abduct_soldier": (0, 100, 0, 0),   # EV@100% = 50.0 cr
    "abduct_kempy":   (0, 50, 50, 0),   # EV@100% = 150.0 cr
    "abduct_sci":     (0, 50, 50, 0),   # EV@100% = 150.0 cr
    "world_crystal":  (50, 35, 15, 0),  # EV = 60.0 cr (NOT scaled by globalCrystalSpawnPerc!)
}


def ev_drop_100(key: str) -> float:
    probs = CRYSTAL_TABLES[key]
    return sum((p / 100.0) * v for p, v in zip(probs, CRYSTAL_VALUES))


def ship_max_pips(ship_idx: int) -> int:
    return sum(mx - mn for mn, mx in zip(MIN_UPGRADES[ship_idx], MAX_UPGRADES[ship_idx]))


def flat_pip_costs(ship_idx: int) -> List[int]:
    return sorted(c for track in UPGRADE_COSTS[ship_idx] for c in track)


def ship_total_upg_cost(ship_idx: int) -> int:
    return sum(flat_pip_costs(ship_idx))


def trade_in_discount_pct(ship_idx: int, pips_by_ship: List[int]) -> int:
    # Exact ShipBridge.java:2432-2449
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


def effective_ship_cost(ship_idx: int, pips_by_ship: List[int]) -> int:
    # Exact ShipBridge.java:2452-2464
    base = BASE_SHIP_COSTS[ship_idx]
    if base <= 0:
        return 0
    disc = trade_in_discount_pct(ship_idx, pips_by_ship)
    if disc <= 0:
        return base
    raw = (base * (100 - disc)) // 100
    return ((raw + 25) // 50) * 50


def ship_pwr(ship_idx: int, pips_by_ship: List[int], has_mod: bool, reactor_lv: int) -> int:
    # Exact ShipBridge.java:2481-2491
    tot_fleet = sum(pips_by_ship)
    return (
        BASE_SHIP_PWR[ship_idx]
        + pips_by_ship[ship_idx] * PWR_PER_STAT_PIP
        + tot_fleet * PWR_PER_FLEET_PIP
        + (PWR_MODULE_BONUS if has_mod else 0)
        + reactor_lv * PWR_PER_REACTOR_PIP
    )


def fleet_cr_bonus_pct(pips_by_ship: List[int], pirate_jammer: bool) -> int:
    # Exact CampaignManager.java:1349-1351
    fleet = min(FLEET_CR_PCT_CAP, sum(pips_by_ship) * FLEET_CR_PCT_PER_PIP)
    return fleet + (PIRATE_JAMMER_CR_PCT if pirate_jammer else 0)


def can_overload_barrier(barrier_idx: int, ship_idx: int, pwr: int, chapter: int, stage_idx: int) -> bool:
    # Exact CampaignManager.java:1081-1097
    if chapter < BARRIER_REQ_CHAPTER[barrier_idx]:
        return False
    if barrier_idx == 4 and stage_idx < 16:  # STAGE_5B == 16
        return False
    tier = ship_idx + 1
    return (tier >= BARRIER_REQ_TIER[barrier_idx] - 1) or (pwr >= BARRIER_REQ_PWR[barrier_idx] - 28)


def is_barrier_legally_open(barrier_idx: int, ship_idx: int, pwr: int, chapter: int, stage_idx: int) -> bool:
    # Exact CampaignManager.java:1039-1061
    tier = ship_idx + 1
    if tier < BARRIER_REQ_TIER[barrier_idx]:
        return False
    if pwr < BARRIER_REQ_PWR[barrier_idx]:
        return False
    if chapter < BARRIER_REQ_CHAPTER[barrier_idx]:
        return False
    if barrier_idx == 4 and stage_idx < 16:
        return False
    return True


# =============================================================================
# 3. 22-STAGE CAMPAIGN MODEL (EXACT v8 CODE PARAMETERS + REALISTIC RUN TIMES)
# =============================================================================

@dataclass(frozen=True)
class StageSpec:
    idx: int
    code: str
    chapter: int         # 0..5
    name: str
    sector: str
    target_tx: int
    goal_count: int
    bounty: int
    barrier_idx: int     # -1 if none, else 0..4 required to enter/clear this stage
    base_min: float      # Typical player flight + objective minutes (single-stage clear)
    # Per-minute expected raw pickups at Lv0 crystal spawn (65%), split by source:
    #   ambient_spawner_cr: parked cars, buildings, civs/animals (scaled by globalCrystalSpawnPerc & Fleet/Jammer)
    #   ambient_fixed_cr:   world crystals, score milestones, vanilla side-missions (scaled by Fleet/Jammer only)
    #   combat_spawner_cr:  military heli/tank/soldier physical drops (scaled by globalCrystalSpawnPerc & Fleet/Jammer)
    #   combat_direct_cr:   v8 direct +45 Heli / +55 Tank / +65 Jet bonuses (NOT scaled by Fleet/Jammer)
    ambient_spawner_cr_min: float
    ambient_fixed_cr_min: float
    combat_spawner_cr_min: float
    combat_direct_cr_min: float
    vanilla_mission_cr: int = 0   # First-clear auto-homing vanilla mission crystal bundled with stage
    relic_cr: int = 0             # Nearby static Black Relic (1,000 cr 1x)
    boss_id: int = -1             # 0..3 if boss stage


# Stage durations grounded in actual v8 goals (CampaignManager.java:193-201 & 2916-2981):
# Notice 1A..6B require only 1..12 kills/abducts/destroys (any kill/abduct/destroy counts in zone!),
# plus flight distance (~150-350 tiles @ 40-83 m/s = 0.5-1.5 min transit) and 1 boss duel (~1.2-2.2 min).
STAGES_V8: List[StageSpec] = [
    # Chapter 1: Broken Signal (Pastures -> West HV Fence B1 -> Power Plant)
    StageSpec(0,  "1A", 0, "PASTURE RECON",     "Pastures",      260,  8,   450, -1, 2.2,  55.0,  75.0,  15.0,  10.0, vanilla_mission_cr=250),
    StageSpec(1,  "1B", 0, "WEST HV BREACH",    "PowerPlant",     92,  4,   800,  0, 2.4,  45.0,  65.0,  35.0,  35.0, vanilla_mission_cr=250, relic_cr=1000),
    StageSpec(2,  "1C", 0, "GRID BLACKOUT",     "PowerPlant",     25,  1,  1600,  0, 3.0,  40.0,  60.0,  55.0,  55.0, vanilla_mission_cr=1000),

    # Chapter 2: Iron Canyon (B2 SAM Wall -> Convoy -> Relay -> Valkyrie)
    StageSpec(3,  "2A", 1, "BREACH SAM WALL",   "IronCanyon",    455,  1,  1100,  1, 1.8,  50.0,  70.0,  50.0,  45.0),
    StageSpec(4,  "2B", 1, "CANYON AMBUSH",     "IronCanyon",    560, 10,  1400,  1, 2.8,  45.0,  70.0,  95.0,  85.0, vanilla_mission_cr=500, relic_cr=1000),
    StageSpec(5,  "2C", 1, "RELAY PURGE",       "IronCanyon",    640,  6,  1800,  1, 2.4,  40.0,  65.0, 110.0,  95.0, relic_cr=1000),
    StageSpec(6,  "2D", 1, "HIVE-CARRIER DUEL", "IronCanyon",    560,  1,  3400,  1, 2.6,  20.0,  50.0,  90.0,  70.0, boss_id=0),

    # Chapter 3: Blind Sky (B3 Phase-Lock -> Boom Town -> Radar -> Icarus)
    StageSpec(7,  "3A", 2, "PHASE-LOCK BREACH", "BoomTown",      735,  1,  1600,  2, 2.0,  55.0,  75.0,  80.0,  65.0),
    StageSpec(8,  "3B", 2, "NEON BLACKOUT",     "BoomTown",      765, 12,  2200,  2, 3.0,  75.0,  85.0, 115.0,  95.0, vanilla_mission_cr=1000),
    StageSpec(9,  "3C", 2, "RADAR ASSAULT",     "BoomTown",      835,  1,  2800,  2, 2.8,  45.0,  70.0, 135.0, 115.0, vanilla_mission_cr=1000),
    StageSpec(10, "3D", 2, "ICARUS DUEL",       "BoomTown",      835,  1,  5200,  2, 2.8,  20.0,  55.0, 105.0,  80.0, boss_id=1),

    # Chapter 4: Protocol Eclipse (B4 A51 Quar -> Armor -> Hangar -> Nightshade)
    StageSpec(11, "4A", 3, "QUARANTINE BREACH", "Area51Surface", 920,  1,  2800,  3, 2.1,  50.0,  75.0, 125.0, 110.0),
    StageSpec(12, "4B", 3, "ARMOR SMASH",       "Area51Surface",1030, 10,  3400,  3, 3.2,  45.0,  80.0, 165.0, 145.0, vanilla_mission_cr=1000),
    StageSpec(13, "4C", 3, "HANGAR SIEGE",      "Area51Surface",1060,  8,  4200,  3, 3.0,  60.0,  80.0, 175.0, 150.0, vanilla_mission_cr=2000),
    StageSpec(14, "4D", 3, "NIGHTSHADE DUEL",   "Area51Surface", 960,  1,  7800,  3, 3.2,  20.0,  60.0, 125.0, 100.0, boss_id=2),

    # Chapter 5: The Deep Vault (Shaft Siege -> B5 Vault -> Kin -> Hale)
    StageSpec(15, "5A", 4, "SHAFT SIEGE",       "Area51Surface",1005, 10,  5200,  3, 3.0,  45.0,  80.0, 175.0, 155.0),
    StageSpec(16, "5B", 4, "UNSEAL VAULT",      "DeepVault",    1030,  8,  5500,  4, 3.2,  35.0,  75.0, 160.0, 130.0, relic_cr=1000),
    StageSpec(17, "5C", 4, "VANGUARD RESCUE",   "DeepVault",    1060,  5,  6200,  4, 3.5,  30.0,  90.0, 145.0, 110.0, vanilla_mission_cr=1000),
    StageSpec(18, "5D", 4, "HALE EXTRACTION",   "DeepVault",    1045,  1,  7500,  4, 2.8,  25.0,  85.0, 130.0,  95.0, vanilla_mission_cr=250),

    # Chapter 6: Eclipse Reborn (Ascent -> Sky Beacons -> Archon-Zero)
    StageSpec(19, "6A", 5, "ASCENT UNDER FIRE", "Area51Surface", 980,  6,  5500,  4, 2.5,  35.0,  75.0, 185.0, 165.0),
    StageSpec(20, "6B", 5, "SKY BEACONS",       "Area51Surface", 960,  3,  6500,  4, 2.8,  30.0,  80.0, 170.0, 150.0),
    StageSpec(21, "6C", 5, "ARCHON CLIMAX",     "Area51Surface", 960,  1, 16500,  4, 3.8,  20.0,  70.0, 130.0,  95.0, boss_id=3),
]

assert sum(s.bounty for s in STAGES_V8) == sum(STAGE_BOUNTIES) == 93450


# =============================================================================
# 4. MINUTE-BY-MINUTE PROGRESSION SIMULATOR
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
    is_meaningful_unlock: bool = False


def alloc_pips_for_ship(ship_idx: int, bought: int) -> Tuple[int, int, int]:
    caps = [MAX_UPGRADES[ship_idx][k] - MIN_UPGRADES[ship_idx][k] for k in range(3)]
    vals = [0, 0, 0]
    # Prioritize Shield Lv2 (Auto-Regen), Mag Lv3 (Crater + Lift), Spd Lv3 (Slipstream), Shield Lv4 (Aegis)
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


def combat_power_index(ship_idx: int, pips_by_ship: List[int], has_mod: bool, reactor_lv: int) -> float:
    spd, shd, mag = alloc_pips_for_ship(ship_idx, pips_by_ship[ship_idx])
    tot_fleet = sum(pips_by_ship)
    max_hp = BASE_MAX_HP[ship_idx] + shd * HP_PER_SHIELD_PIP
    dr_eff = 1.0 + (shd * HAZARD_RES_PER_SHIELD_PIP * 0.007) + (0.14 if spd >= 3 else spd * 0.03)
    regen = 1.18 if shd >= 2 else 1.0
    aegis = 1.12 if shd >= 4 else 1.0
    ef_hp = max_hp * dr_eff * regen * aegis
    claw_mult = (1.0 + mag * 0.12) * (1.0 + min(80, tot_fleet * 2) / 100.0)
    crater = 1.18 if mag >= 3 else 1.0
    ult_score = (1.0 + reactor_lv * 0.12) * (12.0 + ship_idx * 4.0) if has_mod else 0.0
    return ef_hp * 0.45 + 120.0 * claw_mult * crater + ult_score


def simulate_v8(profile: str, strategy: str, include_dale_once: bool = True) -> Dict[str, object]:
    """
    Profiles:
      - 'casual'    : slower clear (0.78x), higher wipe rate (0.34), explores a bit longer, occasional menu pauses
      - 'typical'   : standard player (1.00x), moderate wipe rate (0.20)
      - 'efficient' : veteran player (1.22x), low wipe rate (0.10), tight routing

    Strategies:
      - 'smart_upgrader' : buys module + >=50% pips (-15% Trade-In) + Reactor Lv1-2 + Drop Zones; respects legal barriers
      - 'maxer_28'       : 100% maxes each ship (-28% Trade-In) before moving to next tier
      - 'hoarder_legal'  : skips ALL optional pips; only buys minimum pips/ships needed to pass legal barriers
      - 'smash3x_rusher' : exploits v8 SMASH 3X barrier overload + non-sequential Hangar buy (Scout -> Talonator+2Mag, skips Mustax/Hornet/Xenoclaw!)
      - 'dale_exploiter' : legal smart_upgrader who farms Radio Shack+Dale (tx=231, 35s Pause->End loop) whenever short on crystals
    """
    pcfg = {
        "casual":    {"speed": 0.78, "wipe_base": 0.34, "menu_min": 0.85, "farm_run_min": 4.8, "skill_loot": 0.88},
        "typical":   {"speed": 1.00, "wipe_base": 0.20, "menu_min": 0.60, "farm_run_min": 4.4, "skill_loot": 1.00},
        "efficient": {"speed": 1.22, "wipe_base": 0.10, "menu_min": 0.40, "farm_run_min": 4.0, "skill_loot": 1.12},
    }[profile]

    crystals = 0.0
    ship_idx = 0
    owned_ships = {0}
    modules = set()
    pips_by_ship = [0] * 6
    crystal_lv = 0
    reactor_lv = 0
    drop_zones = {0}
    breached_barriers = set()
    pirate_jammer = False
    dale_done = False

    stage_idx = 0
    blueprint_unlocked = False
    apex_rank = 0
    apex_rivals_done = 0  # 0..4 per rank
    apex5_cleared = False

    total_min = 0.0
    run_num = 0
    wipe_accum = 0.0
    wipes = 0

    # Tracking exact milestones & income breakdown
    timeline: List[TimelineRow] = []
    barrier_min: Dict[int, float] = {}
    boss_min: Dict[int, float] = {}
    ship_min: Dict[int, float] = {0: 0.0}
    ch_min: Dict[int, float] = {}
    apex_rank_min: Dict[int, float] = {}
    boss_entry_pwr: Dict[int, Tuple[int, float]] = {}

    # Income buckets (Ch.1-6 campaign vs full run through Apex V)
    inc_ch16 = {"traffic_ambient": 0.0, "story_bounties": 0.0, "combat_mil_boss": 0.0, "side_dale": 0.0}
    inc_total = {"traffic_ambient": 0.0, "story_bounties": 0.0, "combat_mil_boss": 0.0, "side_dale": 0.0}
    inc_by_ch: Dict[int, Dict[str, float]] = {
        c: {"traffic_ambient": 0.0, "story_bounties": 0.0, "combat_mil_boss": 0.0, "side_dale": 0.0}
        for c in range(1, 8)  # 1..6 + 7=Apex
    }
    trade_in_saved = 0
    sinks_spent = {"ships": 0, "upgrades": 0, "modules": 0, "ammo": 0, "reactor": 0, "more_crystals": 0, "drop_zones": 0}

    def add_inc(bucket: str, amount: float, ch_num: int):
        inc_total[bucket] += amount
        inc_by_ch[ch_num][bucket] += amount
        if ch_num <= 6:
            inc_ch16[bucket] += amount

    def record(stage_code: str, ev: str, meaningful: bool = False):
        cur_pwr = ship_pwr(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv)
        timeline.append(TimelineRow(
            minute=total_min, run_num=run_num, stage_code=stage_code,
            ship_name=SHIP_NAMES[ship_idx], pwr=cur_pwr,
            event=ev, crystals_after=int(round(crystals)),
            is_meaningful_unlock=meaningful,
        ))

    def finish_check() -> bool:
        return blueprint_unlocked and (5 in owned_ships) and apex5_cleared

    # Fresh save start
    record("1A", "FRESH SAVE START (SCOUT T1, 0 CR)", meaningful=True)

    # Cap at 160 runs safety limit
    while run_num < 160 and not finish_check():
        run_num += 1
        gate_open = True
        cur_pwr = ship_pwr(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv)
        spd_p, shd_p, mag_p = alloc_pips_for_ship(ship_idx, pips_by_ship[ship_idx])
        phys_mult = 1.0 + fleet_cr_bonus_pct(pips_by_ship, pirate_jammer) / 100.0
        spawn_scale = CRYSTAL_SPAWN_PERC[crystal_lv] / CRYSTAL_SPAWN_PERC[0]  # relative to Lv0 (65%)

        # Survival factor from real Shield +22 HP/pip, Regen, Slipstream, Aegis, Ult
        surv = 1.0 - (0.15 if shd_p >= 2 else 0.0) - (0.10 if spd_p >= 3 else 0.0) - (0.08 if shd_p >= 4 else 0.0) - (0.07 if ship_idx in modules else 0.0)
        surv = max(0.48, surv)
        clear_boost = 1.0 + (0.05 * (1 if shd_p >= 2 else 0) + 0.05 * (1 if mag_p >= 3 else 0) + 0.05 * (1 if spd_p >= 3 else 0)) + (0.06 if ship_idx in modules else 0.0)

        # In real play, a single flight run can clear 1..2 short stages before player returns to Hangar or dies.
        # Model realistic 1-stage-per-run cadence for bosses/hard stages, or 2 chained short stages if strong & no gate!
        if stage_idx < len(STAGES_V8):
            st = STAGES_V8[stage_idx]
            cur_ch_num = st.chapter + 1

            # Optional Radio Dale Side-Quest during Ch.1 (tx=231, right next to spawn!)
            if include_dale_once and not dale_done and stage_idx >= 1:
                dale_done = True
                pirate_jammer = True
                dale_phys = (RADIO_SHACK_PHYS_CR + RADIO_DALE_PHYS_CR) * phys_mult
                dale_dir = RADIO_DALE_DIRECT_CR
                crystals += dale_phys + dale_dir
                add_inc("side_dale", dale_phys + dale_dir, cur_ch_num)
                total_min += 0.65
                record(st.code, f"SIDE-OP: SIGNAL BREAKER (Radio Dale + Shack -> +{int(dale_phys+dale_dir)} cr, +10% CR Jammer)", meaningful=True)

            # Check barrier gate
            b = st.barrier_idx
            gate_open = True
            overloaded_now = False
            if b >= 0 and b not in breached_barriers:
                if is_barrier_legally_open(b, ship_idx, cur_pwr, st.chapter, stage_idx):
                    breached_barriers.add(b)
                    barrier_min[b] = total_min
                    record(st.code, f"BARRIER {BARRIER_NAMES[b]} BREACHED LEGALLY (T{ship_idx+1}, PWR {cur_pwr})", meaningful=True)
                elif strategy == "smash3x_rusher" and can_overload_barrier(b, ship_idx, cur_pwr, st.chapter, stage_idx):
                    breached_barriers.add(b)
                    barrier_min[b] = total_min
                    overloaded_now = True
                    record(st.code, f"BARRIER {BARRIER_NAMES[b]} SMASHED 3X! (Bypassed T{BARRIER_REQ_TIER[b]}/PWR {BARRIER_REQ_PWR[b]} w/ T{ship_idx+1} PWR {cur_pwr})", meaningful=True)
                else:
                    gate_open = False

            if gate_open:
                # Can attempt up to 2 consecutive non-boss stages in a single run if next stage is also open
                stages_this_run = 0
                run_dur = 0.0
                run_wiped = False
                while stage_idx < len(STAGES_V8) and stages_this_run < 2:
                    cur_st = STAGES_V8[stage_idx]
                    if stages_this_run > 0:
                        # Only chain if same chapter, not a boss, and no new locked barrier
                        if cur_st.boss_id >= 0:
                            break
                        nb = cur_st.barrier_idx
                        if nb >= 0 and nb not in breached_barriers:
                            break
                        if profile == "casual":
                            break  # Casual players return to Hangar after 1 stage

                    rec_pwr = SECTOR_REC_PWR_LIVE[cur_st.sector]
                    deficit = max(0, rec_pwr - cur_pwr)
                    # Note: CampaignManager.getSectorDamageScaleForPlayer() (L748-781) is dead code (0 callers in v8, per Lens 3 #311);
                    # real v8 threat scaling comes from getSectorMinDifficultyFP (L2296) + vanilla GameLogic.fpDamageMultiplier (1.0x->3.0x).
                    soft_threat = 1.0 if deficit == 0 else min(1.50, 1.35 + deficit * 0.005)
                    # Extra survivability risk if severely under-tier (e.g. smash3x_rusher flying Scout in Area 51!)
                    expected_tier = max(1, cur_st.chapter + 1) if cur_st.chapter <= 4 else 5
                    tier_gap = max(0, expected_tier - (ship_idx + 1))
                    tier_risk = 1.0 + tier_gap * 0.45

                    if cur_st.boss_id >= 0 and cur_st.boss_id not in boss_entry_pwr:
                        boss_entry_pwr[cur_st.boss_id] = (cur_pwr, combat_power_index(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv))

                    wipe_p = pcfg["wipe_base"] * (1.45 if cur_st.boss_id >= 0 else 0.72) * surv * soft_threat * tier_risk
                    wipe_accum += wipe_p
                    if wipe_accum >= 1.0:
                        wipe_accum -= 1.0
                        wipes += 1
                        run_wiped = True
                        dt = max(2.2, (cur_st.base_min * 0.78) / pcfg["speed"])
                        run_dur += dt
                        amb = (cur_st.ambient_spawner_cr_min * spawn_scale + cur_st.ambient_fixed_cr_min) * dt * pcfg["skill_loot"] * phys_mult * 0.85
                        cmb = (cur_st.combat_spawner_cr_min * spawn_scale * phys_mult + cur_st.combat_direct_cr_min) * dt * pcfg["skill_loot"] * 0.80
                        crystals += amb + cmb
                        add_inc("traffic_ambient", amb, cur_st.chapter + 1)
                        add_inc("combat_mil_boss", cmb, cur_st.chapter + 1)
                        break

                    # Stage cleared!
                    dt = (cur_st.base_min / pcfg["speed"]) * (1.0 + 0.004 * deficit + 0.12 * tier_gap) / clear_boost
                    if overloaded_now and stages_this_run == 0:
                        dt += 0.45  # Time to hurl 3 cars at wall
                    run_dur += dt
                    amb = (cur_st.ambient_spawner_cr_min * spawn_scale + cur_st.ambient_fixed_cr_min) * dt * pcfg["skill_loot"] * phys_mult
                    if cur_st.vanilla_mission_cr > 0:
                        amb += cur_st.vanilla_mission_cr * phys_mult
                    if cur_st.relic_cr > 0:
                        amb += cur_st.relic_cr * phys_mult
                    cmb = (cur_st.combat_spawner_cr_min * spawn_scale * phys_mult + cur_st.combat_direct_cr_min) * dt * pcfg["skill_loot"]
                    if cur_st.boss_id >= 0:
                        boss_shower = BOSS_HOMING_BLUE_CRYSTALS[cur_st.boss_id] * 250 * phys_mult
                        cmb += boss_shower
                    bnty = cur_st.bounty
                    crystals += amb + cmb + bnty
                    add_inc("traffic_ambient", amb, cur_st.chapter + 1)
                    add_inc("combat_mil_boss", cmb, cur_st.chapter + 1)
                    add_inc("story_bounties", bnty, cur_st.chapter + 1)

                    total_min += dt
                    if cur_st.boss_id >= 0:
                        boss_min[cur_st.boss_id] = total_min
                        record(cur_st.code, f"BOSS DEFEATED: {BOSS_NAMES[cur_st.boss_id]} (+{bnty} bounty +{int(BOSS_HOMING_BLUE_CRYSTALS[cur_st.boss_id]*250*phys_mult)} shower)", meaningful=True)
                    else:
                        record(cur_st.code, f"STAGE {cur_st.code} CLEAR ({cur_st.name}) +{bnty} cr", meaningful=False)

                    stage_idx += 1
                    stages_this_run += 1
                    if stage_idx == len(STAGES_V8) or STAGES_V8[stage_idx].chapter > cur_st.chapter:
                        ch_num = cur_st.chapter + 1
                        ch_min[ch_num] = total_min
                        if ch_num == 6:
                            blueprint_unlocked = True
                            apex_rank = 1
                            record("6C", "CHAPTER 6 COMPLETE -> SOLARIS-0 BLUEPRINT + APEX-I UNLOCKED!", meaningful=True)
                        break

                if run_wiped:
                    total_min += run_dur
            else:
                # Gate locked -> player farms crystals in highest unlocked sector (or abuses Dale loop)
                if strategy == "dale_exploiter":
                    # 35s Pause->End loop at Radio Shack + Dale (tx=231): +650*mult + 250 direct!
                    dt = 35.0 / 60.0
                    dale_gain = (RADIO_SHACK_PHYS_CR + RADIO_DALE_PHYS_CR) * phys_mult + RADIO_DALE_DIRECT_CR
                    crystals += dale_gain
                    add_inc("side_dale", dale_gain, cur_ch_num)
                    total_min += dt
                else:
                    dt = pcfg["farm_run_min"]
                    # Best unlocked NON-BOSS patrol stage (real players farm Boom Town 3C / A51 4C/5A, not empty boss sky!)
                    ref_candidates = [STAGES_V8[i] for i in range(max(1, stage_idx)) if STAGES_V8[i].boss_id < 0]
                    ref_st = ref_candidates[-1] if ref_candidates else STAGES_V8[0]
                    amb = (ref_st.ambient_spawner_cr_min * spawn_scale + ref_st.ambient_fixed_cr_min + 25.0) * dt * pcfg["skill_loot"] * phys_mult
                    cmb = (ref_st.combat_spawner_cr_min * spawn_scale * phys_mult + ref_st.combat_direct_cr_min) * dt * pcfg["skill_loot"]
                    crystals += amb + cmb
                    add_inc("traffic_ambient", amb, ref_st.chapter + 1)
                    add_inc("combat_mil_boss", cmb, ref_st.chapter + 1)
                    total_min += dt
        else:
            # Post-Ch.6 Sovereign Apex Mastery (Apex I .. Apex V, 4 rivals per rank)
            # Player hunts 2 Apex rivals per sortie (~5.5 min/run incl. transit & 35s global rematch CD)
            rivals_this_run = 2 if profile != "casual" else 1
            dt = (2.6 * rivals_this_run + 1.1) / pcfg["speed"]
            # Check Apex difficulty wipe chance
            apex_mult = 1.0 + 0.14 * (apex_rank - 1)
            wipe_p = pcfg["wipe_base"] * 1.15 * surv * apex_mult * (0.72 if ship_idx == 5 else 1.15)
            wipe_accum += wipe_p
            if wipe_accum >= 1.0:
                wipe_accum -= 1.0
                wipes += 1
                total_min += dt * 0.7
                amb = (45.0 * spawn_scale + 70.0) * (dt * 0.7) * phys_mult
                cmb = (140.0 * spawn_scale * phys_mult + 110.0) * (dt * 0.7)
                crystals += amb + cmb
                add_inc("traffic_ambient", amb, 7)
                add_inc("combat_mil_boss", cmb, 7)
            else:
                total_min += dt
                amb = (40.0 * spawn_scale + 75.0) * dt * phys_mult
                cmb = (145.0 * spawn_scale * phys_mult + 115.0) * dt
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

        # Realistic v8 ammo spend: starter 4/5 rounds + 1 FREE start charge + 3-hit Claw Capacitor + boss +1 drops
        # makes Hangar ammo packs a near-zero sink (~1 optional boss-prep pack every ~8 runs)
        if ship_idx in modules and run_num % 8 == 0 and strategy in ("smart_upgrader", "maxer_28") and crystals >= AMMO_PACK_COSTS[ship_idx] * 4.0:
            ac = AMMO_PACK_COSTS[ship_idx]
            crystals -= ac
            sinks_spent["ammo"] += ac

        total_min += (0.0 if strategy == "dale_exploiter" and not gate_open else pcfg["menu_min"])

        # ---------------- HANGAR SPENDING LOGIC ----------------
        cur_code = STAGES_V8[stage_idx].code if stage_idx < len(STAGES_V8) else f"APEX-{apex_rank}"
        next_st = STAGES_V8[stage_idx] if stage_idx < len(STAGES_V8) else None
        next_barrier = next_st.barrier_idx if next_st is not None else -1

        # Determine if player is saving for next ship tier right now
        need_next_ship_for_gate = (
            next_barrier >= 0
            and next_barrier not in breached_barriers
            and (ship_idx + 1) < BARRIER_REQ_TIER[next_barrier]
            and strategy != "smash3x_rusher"
        )

        # 1) Tactical Module Unlock (gives +10 PWR + 4/5 rounds + 1 FREE start charge — huge value!)
        if ship_idx not in modules:
            mcost = BASE_WEAPON_COSTS[ship_idx]
            want_mod = (strategy in ("smart_upgrader", "maxer_28", "dale_exploiter")) or (
                strategy == "hoarder_legal"
                and next_barrier >= 0
                and ship_pwr(ship_idx, pips_by_ship, False, reactor_lv) < BARRIER_REQ_PWR[next_barrier]
            ) or (ship_idx == 5)
            if want_mod and crystals >= mcost:
                crystals -= mcost
                sinks_spent["modules"] += mcost
                modules.add(ship_idx)
                record(cur_code, f"UNLOCK MODULE: {SHIP_NAMES[ship_idx]} {MODULE_NAMES[ship_idx]} (-{mcost} cr, +10 PWR)", meaningful=True)

        # 2) More Crystals (only Lv.1-2 have decent early ROI; realistic smart player buys Lv.1-2 max)
        if strategy in ("smart_upgrader", "maxer_28", "dale_exploiter") and crystal_lv < 2 and not need_next_ship_for_gate:
            cc = POWERUP_MORE_CRYSTALS_COSTS[crystal_lv]
            if crystals >= cc * 1.4:
                crystals -= cc
                sinks_spent["more_crystals"] += cc
                crystal_lv += 1
                record(cur_code, f"POWERUP: More Crystals Lv.{crystal_lv} ({CRYSTAL_SPAWN_PERC[crystal_lv]}%) (-{cc} cr)", meaningful=True)

        # 3) Reactor Core (Lv.1-2 for upgrader/maxer; +5 PWR, -12% Ult CD)
        if strategy in ("smart_upgrader", "maxer_28", "dale_exploiter") and reactor_lv < min(4, ship_idx) and not need_next_ship_for_gate:
            rc = POWERUP_REACTOR_CORE_COSTS[reactor_lv]
            if crystals >= rc * 1.35:
                crystals -= rc
                sinks_spent["reactor"] += rc
                reactor_lv += 1
                record(cur_code, f"POWERUP: Reactor Core Lv.{reactor_lv} (-{rc} cr, +5 PWR)", meaningful=True)

        # 4) Map Drop Zones (when eligible & affordable without stalling ship unlock)
        if strategy in ("smart_upgrader", "maxer_28", "dale_exploiter") and not need_next_ship_for_gate:
            for dz in (1, 2, 3, 4):
                if dz not in drop_zones and (dz - 1 in breached_barriers or (dz == 3 and 3 in breached_barriers) or (dz == 4 and 4 in breached_barriers)):
                    dzc = MAP_DROP_ZONE_COSTS[dz]
                    # Only buy DZ 1..3 if comfortable surplus (avoid stalling next ship!)
                    if dz <= 3 and crystals >= dzc * 2.2:
                        crystals -= dzc
                        sinks_spent["drop_zones"] += dzc
                        drop_zones.add(dz)
                        record(cur_code, f"DROP ZONE #{dz} UNLOCKED (-{dzc} cr)", meaningful=True)

        # 5) Ship Stat Upgrades (pips)
        fcosts = flat_pip_costs(ship_idx)
        mx_pips = len(fcosts)
        half_pips = (mx_pips + 1) // 2  # bought*2 >= max
        while pips_by_ship[ship_idx] < mx_pips:
            cur_p = ship_pwr(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv)
            if strategy in ("smart_upgrader", "dale_exploiter"):
                # Upgrade to >=50% (-15% Trade-In + key perks), or max Solaris-0
                target_p = mx_pips if ship_idx == 5 else half_pips
                want_pip = (pips_by_ship[ship_idx] < target_p) or (
                    next_barrier >= 0 and (ship_idx + 1) >= BARRIER_REQ_TIER[next_barrier] and cur_p < BARRIER_REQ_PWR[next_barrier]
                )
            elif strategy == "maxer_28":
                want_pip = True
            elif strategy == "hoarder_legal":
                # Strictly bare minimum pips to pass BARRIER_REQ_PWR legally
                want_pip = (
                    next_barrier >= 0
                    and (ship_idx + 1) >= BARRIER_REQ_TIER[next_barrier]
                    and cur_p < BARRIER_REQ_PWR[next_barrier]
                )
            else:  # smash3x_rusher: 2 cheap Scout pips for B3 (PWR 26>=24), then 2 Mag pips on Talonator for Lift Tier 5 (5C Kin!)
                need_b_overload = (
                    next_barrier >= 0
                    and next_barrier not in breached_barriers
                    and not can_overload_barrier(next_barrier, ship_idx, cur_p, next_st.chapter, stage_idx)
                )
                need_5c_lift = (ship_idx == 3 and stage_idx >= 15 and pips_by_ship[3] < 2)
                want_pip = need_b_overload or need_5c_lift

            ucost = fcosts[pips_by_ship[ship_idx]]
            if want_pip and crystals >= ucost:
                crystals -= ucost
                sinks_spent["upgrades"] += ucost
                pips_by_ship[ship_idx] += 1
                new_p = ship_pwr(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv)
                is_milestone = pips_by_ship[ship_idx] in (1, 2, half_pips, mx_pips)
                tag = ""
                if pips_by_ship[ship_idx] == half_pips and ship_idx < 5:
                    tag = f" [-15% TRADE-IN]"
                elif pips_by_ship[ship_idx] == mx_pips and ship_idx < 5:
                    tag = f" [-28% MAX TRADE-IN]"
                record(cur_code, f"UPGRADE {SHIP_NAMES[ship_idx]} Pip {pips_by_ship[ship_idx]}/{mx_pips} -> PWR {new_p}{tag} (-{ucost} cr)", meaningful=is_milestone)
            else:
                break

        # 6) Buy Next Ship Chassis (Ships 1..5; ScreenUpgrades.java:782 allows non-sequential skipping!)
        if ship_idx < 5:
            if strategy == "smash3x_rusher":
                # Exploits non-sequential Hangar buy: skips Mustax(1) & Hornet(2) -> buys Talonator(3) for 5C Lift T5 & B5 Smash,
                # skips Xenoclaw(4) -> buys Solaris-0(5) instantly after Archon-Zero!
                if ship_idx == 0 and crystals >= BASE_SHIP_COSTS[3]:
                    nxt_idx = 3
                elif blueprint_unlocked and crystals >= BASE_SHIP_COSTS[5]:
                    nxt_idx = 5
                else:
                    nxt_idx = -1
            else:
                nxt_idx = ship_idx + 1

            if nxt_idx >= 0:
                can_buy_chassis = (nxt_idx < 5) or blueprint_unlocked
                disc = trade_in_discount_pct(nxt_idx, pips_by_ship)
                eff_cost = effective_ship_cost(nxt_idx, pips_by_ship)

                if strategy in ("smart_upgrader", "dale_exploiter"):
                    ready_to_buy = (disc >= TRADE_IN_MID_PCT)
                elif strategy == "maxer_28":
                    ready_to_buy = (disc >= TRADE_IN_MAX_PCT)
                else:
                    ready_to_buy = True

                if can_buy_chassis and ready_to_buy and crystals >= eff_cost:
                    crystals -= eff_cost
                    sinks_spent["ships"] += eff_cost
                    saved = BASE_SHIP_COSTS[nxt_idx] - eff_cost
                    trade_in_saved += saved
                    ship_idx = nxt_idx
                    owned_ships.add(ship_idx)
                    ship_min[ship_idx] = total_min
                    save_tag = f" (-{disc}% Trade-In, saved {saved})" if disc > 0 else " (full sticker)"
                    record(cur_code, f"*** BUY SHIP T{ship_idx+1} {SHIP_NAMES[ship_idx]} (-{eff_cost} cr){save_tag} ***", meaningful=True)

    # Compute droughts between meaningful unlocks/purchases (strictly within Ch.1..6 AND full timeline)
    ch6_end = ch_min.get(6, total_min)
    unlock_times_ch16 = [r.minute for r in timeline if r.is_meaningful_unlock and r.minute <= ch6_end + 0.01]
    gaps_ch16 = [
        (unlock_times_ch16[i] - unlock_times_ch16[i - 1], unlock_times_ch16[i - 1], unlock_times_ch16[i])
        for i in range(1, len(unlock_times_ch16))
    ]
    max_drought_ch16 = max(gaps_ch16, key=lambda x: x[0]) if gaps_ch16 else (0.0, 0.0, 0.0)

    unlock_times_all = [r.minute for r in timeline if r.is_meaningful_unlock]
    gaps_all = [
        (unlock_times_all[i] - unlock_times_all[i - 1], unlock_times_all[i - 1], unlock_times_all[i])
        for i in range(1, len(unlock_times_all))
    ]
    max_drought_all = max(gaps_all, key=lambda x: x[0]) if gaps_all else (0.0, 0.0, 0.0)

    tot_inc_16 = sum(inc_ch16.values()) or 1.0
    traffic_pct_16 = (inc_ch16["traffic_ambient"] + inc_ch16["side_dale"]) / tot_inc_16 * 100.0
    story_combat_pct_16 = (inc_ch16["story_bounties"] + inc_ch16["combat_mil_boss"]) / tot_inc_16 * 100.0

    return {
        "profile": profile,
        "strategy": strategy,
        "runs": run_num,
        "wipes": wipes,
        "ch_min": ch_min,
        "barrier_min": barrier_min,
        "boss_min": boss_min,
        "ship_min": ship_min,
        "apex_rank_min": apex_rank_min,
        "boss_entry_pwr": boss_entry_pwr,
        "max_drought_ch16": max_drought_ch16,
        "max_drought_all": max_drought_all,
        "inc_ch16": inc_ch16,
        "inc_total": inc_total,
        "inc_by_ch": inc_by_ch,
        "traffic_pct_16": traffic_pct_16,
        "story_combat_pct_16": story_combat_pct_16,
        "trade_in_saved": trade_in_saved,
        "sinks_spent": sinks_spent,
        "pips_by_ship": pips_by_ship,
        "final_crystals": int(round(crystals)),
        "timeline": timeline,
    }


# =============================================================================
# 5. STANDALONE ECONOMIC AUDITS (TRADE-IN ROI, MORE CRYSTALS ROI, DALE EXPLOIT)
# =============================================================================

def audit_trade_in_roi() -> None:
    print("\n=== AUDIT A: TRADE-IN DISCOUNT & UPGRADE ROI (EXACT v8 ShipBridge.java) ===")
    print(f"{'Ship':<11} {'MaxPips':>7} {'50% Pips':>8} {'50% Cost':>9} {'-15% Save':>10} {'Net 50%':>9} | {'100% Cost':>9} {'-28% Save':>10} {'Net 100%':>9} | {'Fleet CR%':>9}")
    for s in range(5):
        fc = flat_pip_costs(s)
        mx = len(fc)
        half = (mx + 1) // 2
        c50 = sum(fc[:half])
        c100 = sum(fc)
        nxt_base = BASE_SHIP_COSTS[s + 1]
        p50 = [0] * 6
        p50[s] = half
        p100 = [0] * 6
        p100[s] = mx
        save15 = nxt_base - effective_ship_cost(s + 1, p50)
        save28 = nxt_base - effective_ship_cost(s + 1, p100)
        print(
            f"{SHIP_NAMES[s]:<11} {mx:>7} {half:>8} {c50:>9,} {save15:>10,} {c50-save15:>+9,} | "
            f"{c100:>9,} {save28:>10,} {c100-save28:>+9,} | +{half*2}%/+{mx*2}%"
        )


def audit_more_crystals_roi() -> None:
    print("\n=== AUDIT B: MORE CRYSTALS POWERUP ROI (ShipStats.cCrystalLevels = {65..100}!) ===")
    print(f"{'Level':<7} {'Cost':>8} {'Perc':>10} {'Rel Gain':>9} {'Spawner CR Needed to Break Even':>33} {'Est. Hours to Payback (@120 spawner cr/min)':>44}")
    for lv, cost in enumerate(POWERUP_MORE_CRYSTALS_COSTS, start=1):
        p_prev = CRYSTAL_SPAWN_PERC[lv - 1]
        p_new = CRYSTAL_SPAWN_PERC[lv]
        rel = (p_new - p_prev) / p_prev
        breakeven_spawner_cr = cost / rel
        hrs = breakeven_spawner_cr / (120.0 * 60.0)
        print(f"Lv.{lv:<4} {cost:>8,} {p_prev}%->{p_new}% {rel*100:>8.2f}% {breakeven_spawner_cr:>33,.0f} {hrs:>43.1f}h")


def audit_barrier_and_pwr_math() -> None:
    print("\n=== AUDIT C: BARRIER PWR & SMASH-3X BYPASS TABLE (CampaignManager.java:85-87, 1081-1097) ===")
    print(f"{'Barrier':<14} {'tx':>4} {'ReqTier':>7} {'ReqPWR':>7} {'Smash3X Rule':>28} {'Min Ship+Pips to Bypass Smash3X':>35} {'Stock NextShip PWR w/ Fleet':>28}")
    fleet_at_entry = (0, 3, 6, 9, 12)  # modest prior fleet pips
    for b in range(5):
        rule = f"T>={BARRIER_REQ_TIER[b]-1} OR PWR>={BARRIER_REQ_PWR[b]-28}"
        if b == 0:
            bypass = "Stock SCOUT T1 (PWR 10) at min 0!"
        elif b == 1:
            bypass = "Stock SCOUT T1 (PWR 10)!"
        elif b == 2:
            bypass = "SCOUT T1 + 2 pips (PWR 26>=24)!"
        elif b == 3:
            bypass = "SCOUT T1 + 5 pips+Mod (PWR 60>=54)!"
        else:
            bypass = "HORNET T3 / TALONATOR T4 (T>=4)!"
        stock_next = BASE_SHIP_PWR[b] + fleet_at_entry[b] * PWR_PER_FLEET_PIP
        print(f"{BARRIER_NAMES[b]:<14} {BARRIER_TILE_X[b]:>4} T{BARRIER_REQ_TIER[b]:>6} {BARRIER_REQ_PWR[b]:>7} {rule:>28} {bypass:>35} {'T'+str(b+1)+' stock='+str(stock_next)+' vs '+str(BARRIER_REQ_PWR[b]):>28}")


def audit_radio_dale_exploit() -> None:
    print("\n=== AUDIT D: RADIO DALE / SHACK REPEAT-RUN LOOPHOLE (RebornNpcWorld.java:290, 698, 1029-1030) ===")
    for label, mult in [("Fresh Scout (0% bonus)", 1.00), ("Ch.1 + Jammer (+10%)", 1.10), ("Mid-Game (+40%)", 1.40), ("Late-Game (+90%)", 1.90)]:
        per_run = (RADIO_SHACK_PHYS_CR + RADIO_DALE_PHYS_CR) * mult + RADIO_DALE_DIRECT_CR
        cr_per_min = per_run / (35.0 / 60.0)  # ~25s flight + 10s restart
        print(f"  {label:<24}: {per_run:>7.0f} cr / 35s run -> {cr_per_min:>7,.0f} cr/min (Zero threat, tx=231!)")


def audit_dead_and_divergent_constants() -> None:
    print("\n=== AUDIT E: CODE CONSTANT DISCREPANCIES IN v8 ===")
    print(f"  1. STAGE_BOUNTIES sum = {sum(STAGE_BOUNTIES):,} cr (22 stages) vs CHAPTER_BOUNTIES (DEAD/UNUSED) sum = {sum(CHAPTER_BOUNTIES_DEAD):,} cr (6 climaxes only).")
    print(f"  2. STAGE_REQ_PWR (DEAD/UNUSED, L213) peaks at 166 (6C) & 180 (Apex) vs LIVE getSectorRecPwr (L1197) = 96 on Area51Surface during ALL of Ch.6!")
    print(f"  3. MAP_DROP_ZONE_REQ_PWR[2] (Iron Canyon) = {MAP_DROP_ZONE_REQ_PWR[2]} > BARRIER_REQ_PWR[1] (B2) = {BARRIER_REQ_PWR[1]} (+14 PWR mismatch).")
    print(f"  4. ShipStats.cCrystalLevels = {CRYSTAL_SPAWN_PERC} (vanilla 65..100%), NOT v5 sim's (40..100%).")
    print(f"  5. ObjMovingCar.java:655 -> SpawnerManager.crystalSpawnTable[31/32] = [0,0,0,0] (moving road cars drop 0 direct crystals).")
    print(f"  6. Direct bounties (93,450 cr stages + +45/+55/+65 military + rematches + Apex) bypass Fleet Mastery (+80%) & Pirate Jammer (+10%) multiplier.")
    print(f"  7. Fleet Mastery PWR counts localPips TWICE (local*5 + fleet*3 = +8 PWR/pip on active ship), causing stock next-tier ships to trivialize B2..B5!")
    print(f"  8. CampaignManager.bountyClaimedMask (L407) is write-only dead state; never read by any completion/reward check.")
    print(f"  9. ScreenUpgrades.java:782-791 + ShipBridge.java:960-974 enforce NO sequential ship unlock for T2..T5 (Scout -> Talonator direct skip works!).")
    print(f" 10. CampaignManager.getSectorDamageScaleForPlayer() (L748-781) is dead code (0 callers in v8; Lens 3 #311) — under-PWR ships take 1.0x on fresh runs.")


# =============================================================================
# 6. MAIN RUNNER & FORMATTED OUTPUT
# =============================================================================

def print_run_summary(res: Dict[str, object]) -> None:
    prof = res["profile"]
    strat = res["strategy"]
    ch = res["ch_min"]
    bm = res["barrier_min"]
    boss = res["boss_min"]
    sm = res["ship_min"]
    ap = res["apex_rank_min"]
    md16 = res["max_drought_ch16"]
    mdall = res["max_drought_all"]
    ch6_m = ch.get(6, 0.0)
    print(
        f"\n--- PROFILE: {prof.upper()} | STRATEGY: {strat.upper()} ---\n"
        f"  Ch.1..6 Clear: {ch6_m:.1f} min ({ch6_m/60:.2f} h) | Runs: {res['runs']} | Wipes: {res['wipes']}\n"
        f"  Chapters (min): Ch1={ch.get(1,0):.1f}, Ch2={ch.get(2,0):.1f}, Ch3={ch.get(3,0):.1f}, "
        f"Ch4={ch.get(4,0):.1f}, Ch5={ch.get(5,0):.1f}, Ch6={ch6_m:.1f}\n"
        f"  Barriers (min): " + ", ".join(f"B{i+1}={bm.get(i, -1):.1f}" for i in range(5)) + "\n"
        f"  Bosses   (min): " + ", ".join(f"{BOSS_NAMES[i].split()[0]}={boss.get(i, -1):.1f}" for i in range(4)) + "\n"
        f"  Ships    (min): " + ", ".join(f"{SHIP_NAMES[i]}={sm.get(i, -1):.1f}" for i in range(6)) + "\n"
        f"  Apex I..V(min): " + ", ".join(f"A{r}={ap.get(r, -1):.1f}" for r in range(1, 6)) + "\n"
        f"  Longest Drought (Ch.1-6): {md16[0]:.1f} min ({md16[1]:.1f}->{md16[2]:.1f}m) | Full w/ Apex: {mdall[0]:.1f} min ({mdall[1]:.1f}->{mdall[2]:.1f}m)\n"
        f"  Income Share (Ch.1-6): Traffic/Ambient+Dale = {res['traffic_pct_16']:.1f}% | Story Bounties+Combat/Boss = {res['story_combat_pct_16']:.1f}%\n"
        f"    Breakdown (Ch.1-6): Ambient={res['inc_ch16']['traffic_ambient']:,.0f} | Dale={res['inc_ch16']['side_dale']:,.0f} | "
        f"StoryBounties={res['inc_ch16']['story_bounties']:,.0f} | Combat+Boss={res['inc_ch16']['combat_mil_boss']:,.0f}\n"
        f"  Trade-In Saved: {res['trade_in_saved']:,} cr | Final Pips: {res['pips_by_ship']} (sum={sum(res['pips_by_ship'])}) | End Balance: {res['final_crystals']:,} cr\n"
        f"  Sinks Spent: {res['sinks_spent']}"
    )
    be = res["boss_entry_pwr"]
    if be:
        print("  Boss Entry (PWR / CombatIdx): " + ", ".join(
            f"{BOSS_NAMES[i].split()[0]}=PWR {be[i][0]} (CP {be[i][1]:.0f})" for i in sorted(be)
        ))


def print_timeline_table(res: Dict[str, object], max_rows: int = 80) -> None:
    print(f"\n=== MINUTE-BY-MINUTE TIMELINE: {res['profile'].upper()} / {res['strategy'].upper()} ===")
    print(f"{'Min':>6} | {'Stage':<6} | {'Ship':<10} | {'PWR':>3} | {'Balance':>8} | {'Event'}")
    print("-" * 105)
    for row in res["timeline"][:max_rows]:
        mark = "*" if row.is_meaningful_unlock else " "
        print(f"{row.minute:6.1f} | {row.stage_code:<6} | {row.ship_name:<10} | {row.pwr:>3} | {row.crystals_after:>8,} | {mark} {row.event}")


def main() -> None:
    print("=" * 105)
    print("GRABATRON: REBORN v8 -> REVISION v9 PROGRESSION & ECONOMY TIMELINE SIMULATOR")
    print("=" * 105)

    audit_dead_and_divergent_constants()
    audit_barrier_and_pwr_math()
    audit_trade_in_roi()
    audit_more_crystals_roi()
    audit_radio_dale_exploit()

    # Primary 3 skill profiles on intended Smart Upgrader strategy
    results = {}
    for prof in ("casual", "typical", "efficient"):
        r = simulate_v8(prof, "smart_upgrader", include_dale_once=True)
        results[(prof, "smart_upgrader")] = r
        print_run_summary(r)

    # Strategy Showdown on Typical player (Upgrade ROI, Smash-3X bypass, & Radio Dale exploit test!)
    print("\n" + "=" * 105)
    print("STRATEGY SHOWDOWN ON TYPICAL PLAYER (SMART UPGRADER vs MAXER -28% vs LEGAL HOARDER vs SMASH-3X SKIP vs DALE LOOP)")
    print("=" * 105)
    for strat in ("maxer_28", "hoarder_legal", "smash3x_rusher", "dale_exploiter"):
        r = simulate_v8("typical", strat, include_dale_once=True)
        results[("typical", strat)] = r
        print_run_summary(r)

    # Print full minute-by-minute timeline for Typical Smart Upgrader + Casual + Efficient summaries
    print_timeline_table(results[("typical", "smart_upgrader")], max_rows=100)
    print_timeline_table(results[("casual", "smart_upgrader")], max_rows=60)
    print_timeline_table(results[("efficient", "smart_upgrader")], max_rows=60)

    # Chapter-by-chapter income share table for Typical Smart Upgrader
    typ = results[("typical", "smart_upgrader")]
    print("\n=== CHAPTER-BY-CHAPTER INCOME SHARE (TYPICAL SMART UPGRADER) ===")
    print(f"{'Chapter':<10} | {'Ambient':>9} | {'Dale':>6} | {'StoryBnty':>10} | {'Combat+Boss':>11} | {'Total':>10} | {'Traffic%':>8} | {'Story+Cmb%':>10}")
    for c in range(1, 8):
        d = typ["inc_by_ch"][c]
        tot = sum(d.values()) or 1.0
        tr_pct = (d["traffic_ambient"] + d["side_dale"]) / tot * 100.0
        sc_pct = (d["story_bounties"] + d["combat_mil_boss"]) / tot * 100.0
        lbl = f"Ch.{c}" if c <= 6 else "Apex I-V"
        print(f"{lbl:<10} | {d['traffic_ambient']:>9,.0f} | {d['side_dale']:>6,.0f} | {d['story_bounties']:>10,.0f} | {d['combat_mil_boss']:>11,.0f} | {tot:>10,.0f} | {tr_pct:>7.1f}% | {sc_pct:>9.1f}%")

    # Print all droughts > 10.0 min for primary 3 profiles
    print("\n=== DROUGHTS > 10.0 MIN (TARGET <= 8-10 MIN) ===")
    for prof in ("casual", "typical", "efficient"):
        r = results[(prof, "smart_upgrader")]
        ch6_end = r["ch_min"].get(6, 9999.0)
        tl = [row for row in r["timeline"] if row.is_meaningful_unlock]
        long_gaps = []
        for i in range(1, len(tl)):
            gap = tl[i].minute - tl[i - 1].minute
            if gap > 10.0:
                zone = "Ch1-6" if tl[i].minute <= ch6_end + 0.01 else "Apex"
                long_gaps.append(f"{gap:.1f}m [{zone}: {tl[i-1].minute:.1f}m->{tl[i].minute:.1f}m waiting for {tl[i].event[:42]}]")
        print(f"  {prof.upper():<9}: " + (" | ".join(long_gaps) if long_gaps else "NONE"))

    # Head-to-head ROI Verdict Table
    print("\n=== HEAD-TO-HEAD STRATEGY VERDICT (TYPICAL PLAYER) ===")
    print(f"{'Strategy':<16} | {'Ch.6 (min/h)':>13} | {'Solaris (m)':>11} | {'Apex V (m)':>10} | {'Wipes':>5} | {'Drought1-6':>10} | {'Archon CP':>9} | {'End Bank':>9}")
    for strat in ("smart_upgrader", "maxer_28", "hoarder_legal", "smash3x_rusher", "dale_exploiter"):
        r = results[("typical", strat)]
        ch6 = r["ch_min"].get(6, 0.0)
        sol = r["ship_min"].get(5, -1.0)
        ap5 = r["apex_rank_min"].get(5, -1.0)
        acp = r["boss_entry_pwr"].get(3, (0, 0.0))[1]
        print(
            f"{strat:<16} | {ch6:6.1f}m/{ch6/60:4.2f}h | {sol:>11.1f} | {ap5:>10.1f} | "
            f"{r['wipes']:>5} | {r['max_drought_ch16'][0]:>9.1f}m | {acp:>9.0f} | {r['final_crystals']:>9,}"
        )

    print("\n[OK] sim_progression_v9.py completed cleanly (exit 0).")


if __name__ == "__main__":
    main()
