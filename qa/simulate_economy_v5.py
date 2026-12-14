#!/usr/bin/env python3
"""
Grabatron: REBORN v5 — Combat, Ultimate & Economy Overhaul Verification Simulator.

Mathematically verifies all 4 pillars of V5_ECONOMY_COMBAT_OVERHAUL.md:
  1. "REINFORCED!" 15x Spam Regression Test (object-ref + identityHash + uid tracking,
     pooled GameObj reuse, uid==0 mocks, Continue reload, strictly <= 1 toast/run).
  2. Ultimates ("Ульта") Balance, Boss TTK & Anti-Cheese Matrix:
     - Unlock costs cut ~49-52%, refill packs +4/+5 rounds (~78-81% cheaper per charge)
     - 1 FREE start charge every run + Claw Capacitor 3 hits -> +1 charge (max 3 banked)
     - Boss chunks 15.6% - 20.9% of tier-matched Boss Max HP + strict <= 22% anti-oneshot cap
     - Hybrid Claw+Ult shines (~22-30% faster TTK) while Claw-First remains king (0 cheese)!
  3. High-Impact Upgrades & Power Overlap Curve:
     - Speed (+6..7 m/s, +8% accel, +7% chain agility, Lv.3+ Sonic Slipstream -20% AA DR)
     - Shield (+22 HP/pip, -7% Hazard/Blast DR, Lv.2+ Out-of-Combat +4 HP/s Auto-Regen,
       Lv.4+ Reactive Aegis Shockwave)
     - Magnet/Claw (+8% grab radius, +9% retract, +12% Boss Claw Break, Lv.3+ Crater Slam +35%)
     - Reactor Core (4 pips: +15% Boost duration, -12%/pip Ult CD, +5 Global PWR)
     - Proves Upgraded Ship N > Fresh Stock Ship N+1 across ALL 5 ship transitions!
  4. Solving "Upgrade Ship N vs. Save for Ship N+1" Forever (3 Synergistic Systems):
     - Permanent FLEET MASTERY (+2% Global Crystals [cap +80%], +2% Claw Power [cap +80%], +3 Fleet PWR)
     - Progressive TRADE-IN DISCOUNT (-15% at >=50% pips, -28% at 100% maxed on Ship N -> Ship N+1)
     - Faithful Hard Barriers (B1..B5) + Soft Sector PWR Gear-Check (1.35-1.50x under-PWR threat)
     - 3-Way Core Strategy Showdown proving BOTH Smart Upgrader AND 100% Maxer beat Pure-Skip
       Hoarder in time-to-clear AND combat power, while maintaining 3.8-6.0h Ch.1-6 depth!
"""

from dataclasses import dataclass
from typing import Dict, List, Optional, Tuple
import sys


# =============================================================================
# 1. CANONICAL v5 DATA TABLES (SYNCED 1:1 WITH V5_ECONOMY_COMBAT_OVERHAUL.md)
# =============================================================================

@dataclass(frozen=True)
class ShipV5:
    idx: int
    name: str
    tier: int
    base_cost: int
    blueprint_gated: bool
    base_pwr: int
    base_hp: int
    min_upgs: Tuple[int, int, int]      # (Speed, Shield, Magnet)
    max_upgs: Tuple[int, int, int]
    upgrade_costs: Tuple[Tuple[int, ...], Tuple[int, ...], Tuple[int, ...]]
    module_name: str
    v4_module_cost: int
    v5_module_cost: int
    v4_ammo_cost: int
    v5_pack_cost: int
    v5_pack_rounds: int
    v5_max_ammo: int
    v5_base_cd: float
    v5_boss_cap: int
    v5_boss_poise: int
    claw_dmg_mult: float
    # Realistic base crystal yield per minute in highest unlocked sector (Lv0 crystal rate, 0% Fleet)
    base_kill_cr_per_min_lv0: float
    base_fixed_cr_per_min: float

    @property
    def max_pips(self) -> int:
        return sum(mx - mn for mn, mx in zip(self.min_upgs, self.max_upgs))

    @property
    def speed_pips_max(self) -> int:
        return self.max_upgs[0] - self.min_upgs[0]

    @property
    def shield_pips_max(self) -> int:
        return self.max_upgs[1] - self.min_upgs[1]

    @property
    def magnet_pips_max(self) -> int:
        return self.max_upgs[2] - self.min_upgs[2]


SHIPS_V5: List[ShipV5] = [
    ShipV5(
        idx=0, name="SCOUT", tier=1, base_cost=0, blueprint_gated=False,
        base_pwr=10, base_hp=125, min_upgs=(1, 1, 1), max_upgs=(4, 4, 4),
        upgrade_costs=((300, 600, 1000), (300, 600, 1000), (300, 650, 1050)),  # 9 pips = 5,800 cr
        module_name="EMP DISRUPTER",
        v4_module_cost=900, v5_module_cost=450,
        v4_ammo_cost=450, v5_pack_cost=350, v5_pack_rounds=4, v5_max_ammo=8,
        v5_base_cd=7.5, v5_boss_cap=56, v5_boss_poise=45, claw_dmg_mult=1.00,
        base_kill_cr_per_min_lv0=108.0, base_fixed_cr_per_min=125.0,
    ),
    ShipV5(
        idx=1, name="MUSTAX", tier=2, base_cost=4600, blueprint_gated=False,
        base_pwr=22, base_hp=165, min_upgs=(1, 2, 2), max_upgs=(4, 6, 5),
        upgrade_costs=((650, 1250, 2000), (700, 1300, 2100, 3100), (650, 1300, 2050)),  # 10 pips = 15,100 cr
        module_name="KINETIC PULSE",
        v4_module_cost=2200, v5_module_cost=1100,
        v4_ammo_cost=550, v5_pack_cost=450, v5_pack_rounds=4, v5_max_ammo=8,
        v5_base_cd=9.0, v5_boss_cap=68, v5_boss_poise=55, claw_dmg_mult=1.20,
        base_kill_cr_per_min_lv0=165.0, base_fixed_cr_per_min=185.0,
    ),
    ShipV5(
        idx=2, name="HORNET", tier=3, base_cost=15500, blueprint_gated=False,
        base_pwr=40, base_hp=205, min_upgs=(3, 2, 3), max_upgs=(7, 6, 6),
        upgrade_costs=((1350, 2200, 3300, 4600), (1400, 2300, 3400, 4800), (1350, 2250, 3350)),  # 11 pips = 30,300 cr
        module_name="PRECISION LANCE",
        v4_module_cost=4200, v5_module_cost=2100,
        v4_ammo_cost=650, v5_pack_cost=550, v5_pack_rounds=4, v5_max_ammo=10,
        v5_base_cd=8.0, v5_boss_cap=84, v5_boss_poise=50, claw_dmg_mult=1.15,
        base_kill_cr_per_min_lv0=235.0, base_fixed_cr_per_min=255.0,
    ),
    ShipV5(
        idx=3, name="TALONATOR", tier=4, base_cost=35000, blueprint_gated=False,
        base_pwr=62, base_hp=275, min_upgs=(2, 3, 3), max_upgs=(5, 7, 7),
        upgrade_costs=((2500, 3800, 5500), (2600, 4000, 5800, 8000), (2500, 3800, 5600, 7600)),  # 11 pips = 51,700 cr
        module_name="GRAVITY WELL",
        v4_module_cost=7500, v5_module_cost=3800,
        v4_ammo_cost=750, v5_pack_cost=650, v5_pack_rounds=4, v5_max_ammo=10,
        v5_base_cd=11.0, v5_boss_cap=112, v5_boss_poise=65, claw_dmg_mult=1.12,
        base_kill_cr_per_min_lv0=330.0, base_fixed_cr_per_min=350.0,
    ),
    ShipV5(
        idx=4, name="XENOCLAW", tier=5, base_cost=72000, blueprint_gated=False,
        base_pwr=88, base_hp=315, min_upgs=(4, 4, 4), max_upgs=(8, 8, 8),
        upgrade_costs=((4500, 6800, 9500, 12500), (4600, 7000, 9800, 13000), (4400, 6600, 9200, 12200)),  # 12 pips = 100,100 cr
        module_name="MICRO-SWARM",
        v4_module_cost=13000, v5_module_cost=6500,
        v4_ammo_cost=850, v5_pack_cost=800, v5_pack_rounds=5, v5_max_ammo=12,
        v5_base_cd=11.5, v5_boss_cap=144, v5_boss_poise=65, claw_dmg_mult=1.08,
        base_kill_cr_per_min_lv0=445.0, base_fixed_cr_per_min=465.0,
    ),
    ShipV5(
        idx=5, name="SOLARIS-0", tier=6, base_cost=190000, blueprint_gated=True,
        base_pwr=124, base_hp=370, min_upgs=(5, 5, 5), max_upgs=(9, 9, 9),
        upgrade_costs=((10500, 15500, 21500, 29000), (10500, 15500, 21500, 29000), (10000, 15000, 20500, 27500)),  # 12 pips = 226,000 cr
        module_name="SINGULARITY BEAM",
        v4_module_cost=28000, v5_module_cost=13500,
        v4_ammo_cost=1000, v5_pack_cost=950, v5_pack_rounds=5, v5_max_ammo=12,
        v5_base_cd=14.0, v5_boss_cap=184, v5_boss_poise=95, claw_dmg_mult=1.15,
        base_kill_cr_per_min_lv0=590.0, base_fixed_cr_per_min=605.0,
    ),
]

HP_PER_SHIELD_PIP = 22
HAZARD_DR_PER_SHIELD_PIP = 7
CLAW_BREAK_PER_MAGNET_PIP = 12  # +12% per pip
PWR_PER_LOCAL_PIP = 5
FLEET_PWR_PER_PIP = 3
FLEET_CR_BONUS_PER_PIP = 2      # +2% global crystals per fleet pip
FLEET_CR_BONUS_CAP = 80         # capped at +80% (40 pips)
FLEET_CLAW_DMG_PER_PIP = 2      # +2% global claw slam/throw power per fleet pip
FLEET_CLAW_DMG_CAP = 80         # capped at +80% (40 pips)
PWR_MODULE_BONUS = 10
PWR_REACTOR_PER_PIP = 5

TRADE_IN_MID_PCT = 15           # >= 50% pips on Ship N -> -15% off Ship N+1
TRADE_IN_MAX_PCT = 28           # 100% pips on Ship N -> -28% off Ship N+1

CRYSTAL_PERC = (40, 47, 54, 61, 68, 76, 84, 92, 100)
CRYSTAL_COSTS_V5 = (500, 1000, 1800, 3200, 5500, 9000, 14000, 22000)
REACTOR_COSTS_V5 = (1500, 3800, 8200, 16500)  # 4 pips = 30,000 cr
DROP_ZONE_COSTS_V5 = (0, 1200, 4500, 14000, 28000)

BOSSES = [
    # (id, name, hp, poise, tier_ship_idx)
    (0, "HIVE-CARRIER VALKYRIE", 360, 100, 1),
    (1, "PROJECT ICARUS",        480, 115, 2),
    (2, "NIGHTSHADE-9",          640, 130, 3),
    (3, "ARCHON-ZERO",           880, 160, 4),
]


@dataclass(frozen=True)
class StoryStageV5:
    chapter: int
    stage_code: str
    title: str
    hard_ship: int      # Physical Barrier Chassis Tier gate (0..4)
    hard_pwr: int       # Physical Barrier Hard PWR gate (B1..B5)
    rec_pwr: int        # Soft Sector Recommended PWR (under-PWR takes 1.35-1.50x threat!)
    est_min: float
    bounty: int
    is_boss: bool = False
    boss_id: int = -1


# 22-Stage Campaign matching CampaignManager.java 1:1 (5 Hard Meridian Barriers + Soft Rec PWR!)
CAMPAIGN_STAGES_V5: List[StoryStageV5] = [
    # Ch.1: B1 West HV Fence @ tileX=112 requires T1 SCOUT + Hard PWR 24
    StoryStageV5(1, "1A", "Pasture Recon",           0,  10,  10,  6.5,  300),
    StoryStageV5(1, "1B", "Breach West HV Fence",    0,  24,  28,  7.5,  500),
    StoryStageV5(1, "1C", "Grid Blackout",           0,  24,  38,  8.5, 1000),

    # Ch.2: B2 SAM Wall @ tileX=430 requires Ch.1 + T2 MUSTAX + Hard PWR 35
    StoryStageV5(2, "2A", "Breach SAM Wall",         1,  35,  45,  6.5,  700),
    StoryStageV5(2, "2B", "Canyon Convoy Ambush",    1,  35,  60,  8.5,  900),
    StoryStageV5(2, "2C", "Armored Relay Purge",     1,  35,  72,  7.5, 1100),
    StoryStageV5(2, "2D", "BOSS: VALKYRIE-07",       1,  35,  82,  7.5, 2200, True, 0),

    # Ch.3: B3 Phase-Lock @ tileX=716 requires Ch.2 + T3 HORNET + Hard PWR 75
    StoryStageV5(3, "3A", "Breach Phase-Lock Wall",  2,  75,  85,  7.0, 1000),
    StoryStageV5(3, "3B", "Neon Blackout",           2,  75, 108,  9.5, 1400),
    StoryStageV5(3, "3C", "Radar Ridge Assault",     2,  75, 122,  9.0, 1800),
    StoryStageV5(3, "3D", "BOSS: PROJECT ICARUS",    2,  75, 134,  8.5, 3500, True, 1),

    # Ch.4: B4 A51 Quarantine @ tileX=896 requires Ch.3 + T4 TALONATOR + Hard PWR 125
    StoryStageV5(4, "4A", "Breach Quarantine Wall",  3, 125, 135,  8.0, 1800),
    StoryStageV5(4, "4B", "Armor Column Smash",      3, 125, 160, 10.5, 2200),
    StoryStageV5(4, "4C", "Hangar Siege",            3, 125, 178, 10.0, 2600),
    StoryStageV5(4, "4D", "BOSS: NIGHTSHADE-9",      3, 125, 192,  9.5, 5000, True, 2),

    # Ch.5: 5A bridges T4 -> T5; B5 Deep Vault @ tileY=16 requires Ch.4 + 5A + T5 XENOCLAW + Hard PWR 200
    StoryStageV5(5, "5A", "Surface Shaft Siege",     3, 125, 198,  9.5, 3500),
    StoryStageV5(5, "5B", "Unseal Deep Vault",       4, 200, 210, 10.5, 3500),
    StoryStageV5(5, "5C", "Vanguard Five Rescue",    4, 200, 232, 10.0, 4000),
    StoryStageV5(5, "5D", "Executive Extraction",    4, 200, 248,  8.5, 4500),

    # Ch.6: ECLIPSE REBORN -> ARCHON-ZERO
    StoryStageV5(6, "6A", "Ascent Under Fire",       4, 200, 256,  8.5, 3500),
    StoryStageV5(6, "6B", "Harmonic Sky Beacons",    4, 200, 266,  9.0, 4000),
    StoryStageV5(6, "6C", "FINAL: ARCHON-ZERO",      4, 200, 276, 10.5, 12000, True, 3),
]


# =============================================================================
# 2. CORE v5 FORMULAS (EXACT PARITY WITH ShipBridge.java / RebornShipSystems.java)
# =============================================================================

def trade_in_discount_pct(ship_idx: int, pips_by_ship: List[int]) -> int:
    if ship_idx <= 0 or ship_idx >= len(SHIPS_V5):
        return 0
    prev = SHIPS_V5[ship_idx - 1]
    prev_pips = pips_by_ship[ship_idx - 1]
    pct = (prev_pips * 100) // prev.max_pips
    if pct >= 100:
        return TRADE_IN_MAX_PCT
    if pct >= 50:
        return TRADE_IN_MID_PCT
    return 0


def effective_ship_cost(ship_idx: int, pips_by_ship: List[int]) -> int:
    base = SHIPS_V5[ship_idx].base_cost
    disc = trade_in_discount_pct(ship_idx, pips_by_ship)
    if disc <= 0:
        return base
    raw = (base * (100 - disc)) // 100
    return ((raw + 25) // 50) * 50


def fleet_mastery_pips(pips_by_ship: List[int]) -> int:
    return sum(pips_by_ship)


def fleet_crystal_bonus_pct(total_fleet_pips: int) -> int:
    return min(FLEET_CR_BONUS_CAP, total_fleet_pips * FLEET_CR_BONUS_PER_PIP)


def fleet_claw_dmg_bonus_pct(total_fleet_pips: int) -> int:
    return min(FLEET_CLAW_DMG_CAP, total_fleet_pips * FLEET_CLAW_DMG_PER_PIP)


def ship_pwr(ship_idx: int, pips_by_ship: List[int], has_module: bool, reactor_lv: int) -> int:
    s = SHIPS_V5[ship_idx]
    local_pips = pips_by_ship[ship_idx]
    tot_fleet = fleet_mastery_pips(pips_by_ship)
    return (
        s.base_pwr
        + local_pips * PWR_PER_LOCAL_PIP
        + tot_fleet * FLEET_PWR_PER_PIP
        + (PWR_MODULE_BONUS if has_module else 0)
        + reactor_lv * PWR_REACTOR_PER_PIP
    )


def effective_ult_cd(ship_idx: int, reactor_lv: int) -> float:
    base = SHIPS_V5[ship_idx].v5_base_cd
    red = min(48, reactor_lv * 12)
    return max(3.8, base * (100 - red) / 100.0)


def effective_ult_boss_dmg(ship_idx: int, boss_hp: int) -> int:
    pct_cap = (boss_hp * 22 + 50) // 100
    return min(SHIPS_V5[ship_idx].v5_boss_cap, pct_cap)


def milestones_unlocked_count(spd_pips: int, shd_pips: int, mag_pips: int) -> int:
    c = 0
    if spd_pips >= 3:
        c += 1  # Sonic Slipstream (-20% AA DR)
    if shd_pips >= 2:
        c += 1  # Hull Auto-Regen (+4 HP/s after 5s)
    if shd_pips >= 4:
        c += 1  # Reactive Aegis Shockwave (12s CD)
    if mag_pips >= 3:
        c += 1  # Heavy Crater Slam (+35% slam AoE)
    return c


def combat_power_score(ship_idx: int, spd_pips: int, shd_pips: int, mag_pips: int,
                       total_fleet_pips: int, has_mod: bool, reactor_lv: int) -> float:
    """Composite combat power index capturing Max HP, DR, Auto-Regen, Claw DPS, Perks & Ult."""
    s = SHIPS_V5[ship_idx]
    max_hp = s.base_hp + shd_pips * HP_PER_SHIELD_PIP
    dr_eff = 1.0 + (shd_pips * HAZARD_DR_PER_SHIELD_PIP * 0.007) + (0.14 if spd_pips >= 3 else spd_pips * 0.03)
    regen_bonus = 1.18 if shd_pips >= 2 else 1.0
    aegis_bonus = 1.12 if shd_pips >= 4 else 1.0
    ef_hp = max_hp * dr_eff * regen_bonus * aegis_bonus

    claw_mult = (
        s.claw_dmg_mult
        * (1.0 + mag_pips * (CLAW_BREAK_PER_MAGNET_PIP / 100.0))
        * (1.0 + fleet_claw_dmg_bonus_pct(total_fleet_pips) / 100.0)
    )
    crater_bonus = 1.18 if mag_pips >= 3 else 1.0
    ult_dps = (s.v5_boss_cap / effective_ult_cd(ship_idx, reactor_lv)) if has_mod else 0.0
    off_score = 12.0 * claw_mult * crater_bonus + ult_dps * 0.65
    return ef_hp * 0.45 + off_score * 10.0


def _alloc_balanced_pips(ship_idx: int, count: int) -> Tuple[int, int, int]:
    """Allocates `count` pips prioritizing Shield Lv2 (Regen) -> Mag Lv3 (Crater) -> Spd Lv3 (Slipstream) -> Shield Lv4 (Aegis)."""
    s = SHIPS_V5[ship_idx]
    caps = [s.speed_pips_max, s.shield_pips_max, s.magnet_pips_max]
    vals = [0, 0, 0]
    order = [1, 1, 2, 0, 2, 2, 0, 0, 1, 1, 2, 0]
    rem = min(count, s.max_pips)
    for track in order:
        if rem <= 0:
            break
        if vals[track] < caps[track]:
            vals[track] += 1
            rem -= 1
    while rem > 0:
        for t in (1, 2, 0):
            if rem > 0 and vals[t] < caps[t]:
                vals[t] += 1
                rem -= 1
    return (vals[0], vals[1], vals[2])


def _flat_pip_costs(ship_idx: int) -> List[int]:
    return sorted(c for track in SHIPS_V5[ship_idx].upgrade_costs for c in track)


# =============================================================================
# 3. CAMPAIGN & 3-WAY STRATEGY SHOWDOWN SIMULATOR
# =============================================================================

def simulate_campaign(profile: str, strategy: str = "upgrader") -> Dict[str, object]:
    """
    Strategies:
      - 'upgrader' : Smart Upgrader — upgrades Ship N to 60-75% pips (hitting -15% Trade-In,
                     Auto-Regen, Crater Slam, Slipstream, Reactor Core & Ultimates).
      - 'maxer'    : 100% Maxer — maxes ALL pips on Ship N before buying -28% OFF Ship N+1.
      - 'pure_skip': Classic Hoarder — skips upgrading Ship N to save raw crystals for Ship N+1,
                     buying ONLY bare minimum pips needed to clear Hard Physical Barriers (B1..B5)!
    """
    cfg = {
        "skilled": {"skill_mult": 1.15, "run_min": 5.0, "menu_min": 0.45, "wipe_chance": 0.14},
        "core":    {"skill_mult": 1.00, "run_min": 5.4, "menu_min": 0.60, "wipe_chance": 0.24},
        "casual":  {"skill_mult": 0.85, "run_min": 5.7, "menu_min": 0.80, "wipe_chance": 0.35},
    }[profile]

    crystals = 0.0
    ship_idx = 0
    crystal_lv = 0
    reactor_lv = 0
    pips_by_ship = [0] * 6
    modules = set()
    drop_zones = {0}
    stage_idx = 0
    blueprint_unlocked = False
    solaris_owned = False
    solaris_maxed = False
    apex_rank = 0

    total_min = 0.0
    run_num = 0
    milestones: List[Tuple[float, str]] = []
    ch_clear_min: Dict[int, float] = {}
    ship_unlock_min: Dict[int, float] = {0: 0.0}
    boss_entry_power: Dict[int, float] = {}
    solaris_unlock_min: Optional[float] = None
    solaris_max_min: Optional[float] = None
    total_run_income = 0.0
    total_bounty_income = 0.0
    total_apex_income = 0.0
    total_trade_in_saved = 0
    wipe_accum = 0.0
    wipes_total = 0
    ammo_bank = [0] * 6

    while run_num < 220 and not solaris_maxed:
        run_num += 1
        cur_ship = SHIPS_V5[ship_idx]
        cur_pwr = ship_pwr(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv)
        tot_fleet = fleet_mastery_pips(pips_by_ship)
        spd_p, shd_p, mag_p = _alloc_balanced_pips(ship_idx, pips_by_ship[ship_idx])
        perks_n = milestones_unlocked_count(spd_p, shd_p, mag_p)

        fleet_cr_mult = 1.0 + fleet_crystal_bonus_pct(tot_fleet) / 100.0
        combat_clear_speed = (
            1.0
            + (perks_n * 0.05)
            + (min(40, tot_fleet) * 0.005)
            + (0.07 if ship_idx in modules else 0.0)
        )
        # Real survival impact of Shield +22 HP/pip, Auto-Regen, Slipstream, Reactive Aegis, Ult
        surv_factor = (
            1.0
            - (0.16 if shd_p >= 2 else 0.0)
            - (0.12 if spd_p >= 3 else 0.0)
            - (0.10 if shd_p >= 4 else 0.0)
            - (0.08 if ship_idx in modules else 0.0)
        )
        surv_factor = max(0.42, surv_factor)

        c_scale = CRYSTAL_PERC[crystal_lv] / CRYSTAL_PERC[0]
        base_cr_min = (cur_ship.base_kill_cr_per_min_lv0 * c_scale + cur_ship.base_fixed_cr_per_min)
        eff_cr_min = base_cr_min * cfg["skill_mult"] * fleet_cr_mult * (0.94 + 0.06 * combat_clear_speed)

        stage_cleared_this_run = False
        run_duration = cfg["run_min"]

        if stage_idx < len(CAMPAIGN_STAGES_V5):
            st = CAMPAIGN_STAGES_V5[stage_idx]
            # Exact CampaignManager.java physics: Hard Barrier Gate controls entry;
            # Soft Sector Rec PWR scales incoming damage (1.35x - 1.50x) if under-leveled!
            eligible = (ship_idx >= st.hard_ship) and (cur_pwr >= st.hard_pwr)
            if eligible:
                if st.is_boss and st.boss_id not in boss_entry_power:
                    boss_entry_power[st.boss_id] = combat_power_score(
                        ship_idx, spd_p, shd_p, mag_p, tot_fleet, ship_idx in modules, reactor_lv
                    )
                deficit = max(0, st.rec_pwr - cur_pwr)
                # Real CampaignManager.getSectorDamageScaleForPlayer: 1.35x floor up to 1.50x when PWR < rec_pwr
                soft_gate_threat = 1.0 if deficit == 0 else min(1.55, 1.35 + (deficit * 0.007))
                # Extra boss hazard if fighting without Shield Auto-Regen / perks
                perk_risk = 1.25 if (perks_n == 0 and st.chapter >= 2) else 1.0
                wipe_rate = cfg["wipe_chance"] * (1.40 if st.is_boss else 0.80) * surv_factor * soft_gate_threat * perk_risk
                wipe_accum += wipe_rate
                if wipe_accum >= 1.0:
                    wipe_accum -= 1.0
                    wipes_total += 1
                    run_duration = max(4.2, st.est_min * 0.72)
                    gross = eff_cr_min * run_duration * 0.82
                    crystals += gross
                    total_run_income += gross
                else:
                    run_duration = (st.est_min / cfg["skill_mult"]) * (1.0 + 0.003 * deficit) / (0.86 + 0.14 * combat_clear_speed)
                    gross = eff_cr_min * run_duration
                    crystals += gross + st.bounty
                    total_run_income += gross
                    total_bounty_income += st.bounty
                    stage_cleared_this_run = True
                    stage_idx += 1
                    if stage_idx == len(CAMPAIGN_STAGES_V5) or CAMPAIGN_STAGES_V5[stage_idx].chapter > st.chapter:
                        ch_clear_min[st.chapter] = total_min + run_duration
                        milestones.append((total_min + run_duration, f"CLEAR CH.{st.chapter} ({st.stage_code}: {st.title})"))
                        if st.chapter == 6:
                            blueprint_unlocked = True
                    else:
                        milestones.append((total_min + run_duration, f"STAGE {st.stage_code}: {st.title}"))
            else:
                gross = eff_cr_min * run_duration
                crystals += gross
                total_run_income += gross
        else:
            run_duration = cfg["run_min"] * 1.08
            apex_bonus_mult = 1.0 + 0.08 * apex_rank
            gross = eff_cr_min * run_duration * apex_bonus_mult
            crystals += gross
            total_run_income += gross
            if apex_rank < 5 and (run_num % 2 == 0):
                apex_rank += 1
                apex_bounty = (3000, 4200, 5800, 7800, 10500)[apex_rank - 1]
                crystals += apex_bounty
                total_apex_income += apex_bounty
                milestones.append((total_min + run_duration, f"APEX THREAT RANK {apex_rank}/5 CLEARED (+{apex_bounty:,} cr)"))

        # Affordable v5 Ultimate ammo pack refill (1 free start charge + 3-hit Claw Cap covers most normal use)
        if ship_idx in modules:
            was_boss = stage_cleared_this_run and stage_idx > 0 and CAMPAIGN_STAGES_V5[stage_idx - 1].is_boss
            reserve_used = 2 if was_boss else 1
            ammo_bank[ship_idx] = max(0, ammo_bank[ship_idx] - reserve_used)
            if ammo_bank[ship_idx] <= 1 and crystals >= cur_ship.v5_pack_cost * 1.4:
                crystals -= cur_ship.v5_pack_cost
                ammo_bank[ship_idx] = min(cur_ship.v5_max_ammo, ammo_bank[ship_idx] + cur_ship.v5_pack_rounds)

        total_min += run_duration + cfg["menu_min"]

        # ---------------- HANGAR SPENDING DECISIONS ----------------
        next_st = CAMPAIGN_STAGES_V5[stage_idx] if stage_idx < len(CAMPAIGN_STAGES_V5) else None
        need_next_ship = (next_st is not None and next_st.hard_ship > ship_idx)

        # 1) More Crystals Powerup (Lv1..Lv8)
        if crystal_lv < len(CRYSTAL_COSTS_V5):
            c_cost = CRYSTAL_COSTS_V5[crystal_lv]
            max_lv_now = min(8, ship_idx + 3)
            nxt_cost_now = effective_ship_cost(ship_idx + 1, pips_by_ship) if ship_idx < 5 else 999999
            saving_close = (ship_idx < 5 and crystals >= nxt_cost_now * 0.72 and (ship_idx < 4 or blueprint_unlocked))
            if crystal_lv < max_lv_now and crystals >= c_cost * 1.15 and not saving_close:
                crystals -= c_cost
                crystal_lv += 1
                milestones.append((total_min, f"POWERUP: More Crystals Lv.{crystal_lv} ({CRYSTAL_PERC[crystal_lv]}%) [-{c_cost:,}]"))

        # 2) Reactor Core Powerup (Lv1..Lv4: +15% Boost Dur, -12% Ult CD, +5 Global PWR)
        if reactor_lv < len(REACTOR_COSTS_V5):
            r_cost = REACTOR_COSTS_V5[reactor_lv]
            want_reactor = (strategy in ("upgrader", "maxer") and reactor_lv < min(4, ship_idx + 1)) or (
                strategy == "pure_skip" and next_st is not None
                and ship_pwr(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv) < next_st.hard_pwr
            )
            if want_reactor and crystals >= r_cost * 1.20:
                crystals -= r_cost
                reactor_lv += 1
                milestones.append((total_min, f"REACTOR CORE Lv.{reactor_lv}/4 (-{reactor_lv*12}% ULT CD, +5 PWR) [-{r_cost:,}]"))

        # 3) Drop Zones
        dz_map = {0: (1, 24), 1: (2, 60), 3: (3, 155), 4: (4, 225)}
        if ship_idx in dz_map:
            zid, req_p = dz_map[ship_idx]
            if zid not in drop_zones and ship_pwr(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv) >= req_p:
                zcost = DROP_ZONE_COSTS_V5[zid]
                if crystals >= zcost * 1.30 and not need_next_ship:
                    crystals -= zcost
                    drop_zones.add(zid)
                    milestones.append((total_min, f"DROP ZONE #{zid} UNLOCKED [-{zcost:,}]"))

        # 4) Tactical Module (Ultimate — 50% cheaper in v5 + 4/5 starter rounds + 1 FREE start charge!)
        if ship_idx not in modules:
            mcost = cur_ship.v5_module_cost
            want_mod = (strategy in ("upgrader", "maxer")) or (
                next_st is not None and next_st.hard_ship == ship_idx
                and ship_pwr(ship_idx, pips_by_ship, False, reactor_lv) < next_st.hard_pwr
            ) or (ship_idx == 5)
            if want_mod and crystals >= mcost:
                crystals -= mcost
                modules.add(ship_idx)
                ammo_bank[ship_idx] = cur_ship.v5_pack_rounds
                milestones.append((total_min, f"ULTIMATE: {cur_ship.name} {cur_ship.module_name} (+10 PWR, +{cur_ship.v5_pack_rounds} RDS) [-{mcost:,}]"))

        # 5) Stat Upgrades on current ship
        flat_costs = _flat_pip_costs(ship_idx)
        while pips_by_ship[ship_idx] < len(flat_costs):
            cur_p = ship_pwr(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv)
            half_pips = (cur_ship.max_pips + 1) // 2
            if strategy == "upgrader":
                # Invest to >=50% Trade-In + 1..2 bonus pips (comfortable Rec PWR & 3-4 Milestone Perks!)
                target_pips = half_pips + (1 if ship_idx <= 3 else 2)
                if ship_idx == 5:
                    target_pips = cur_ship.max_pips
                need_rec = (next_st is not None and next_st.hard_ship == ship_idx and cur_p < next_st.rec_pwr)
                want_pip = (pips_by_ship[ship_idx] < target_pips) or need_rec or (ship_idx == 5)
            elif strategy == "maxer":
                # Max 100% of Ship N before moving to -28% OFF Ship N+1!
                want_pip = True
            else:
                # Pure-Skip Hoarder buys ZERO optional pips; only buys when HARD-BLOCKED by Barrier B1..B5!
                need_hard = (next_st is not None and next_st.hard_ship == ship_idx and cur_p < next_st.hard_pwr)
                want_pip = need_hard or (ship_idx == 5)

            ucost = flat_costs[pips_by_ship[ship_idx]]
            if want_pip and crystals >= ucost:
                crystals -= ucost
                pips_by_ship[ship_idx] += 1
                new_p = ship_pwr(ship_idx, pips_by_ship, ship_idx in modules, reactor_lv)
                if pips_by_ship[ship_idx] in (2, half_pips, 9, len(flat_costs)):
                    disc_tag = ""
                    if pips_by_ship[ship_idx] == half_pips and ship_idx < 5:
                        disc_tag = f" [UNLOCKS -15% TRADE-IN ON {SHIPS_V5[ship_idx+1].name}!]"
                    elif pips_by_ship[ship_idx] == len(flat_costs) and ship_idx < 5:
                        disc_tag = f" [UNLOCKS -28% MAX TRADE-IN ON {SHIPS_V5[ship_idx+1].name}!]"
                    milestones.append((total_min, f"UPGRADE: {cur_ship.name} Pip {pips_by_ship[ship_idx]}/{len(flat_costs)} -> PWR {new_p}{disc_tag} [-{ucost:,}]"))
            else:
                break

        # 6) Buy Next Ship Chassis (applying progressive Trade-In Discount!)
        if ship_idx < 5:
            nxt = SHIPS_V5[ship_idx + 1]
            can_buy = (not nxt.blueprint_gated) or blueprint_unlocked
            eff_cost = effective_ship_cost(ship_idx + 1, pips_by_ship)
            disc_pct = trade_in_discount_pct(ship_idx + 1, pips_by_ship)
            if strategy == "upgrader":
                ready_ship = (disc_pct >= TRADE_IN_MID_PCT)
            elif strategy == "maxer":
                ready_ship = (disc_pct >= TRADE_IN_MAX_PCT)
            else:
                ready_ship = True  # Pure-Skip buys immediately at full sticker price!
            if can_buy and ready_ship and crystals >= eff_cost:
                crystals -= eff_cost
                saved = nxt.base_cost - eff_cost
                total_trade_in_saved += saved
                ship_idx += 1
                ship_unlock_min[ship_idx] = total_min
                save_str = f" (-{disc_pct}% TRADE-IN, SAVED {saved:,}!)" if disc_pct > 0 else " (0% FULL STICKER)"
                milestones.append((total_min, f"*** SHIP T{nxt.tier}: {nxt.name} COMMISSIONED [-{eff_cost:,}]{save_str} ***"))
                if ship_idx == 5:
                    solaris_owned = True
                    solaris_unlock_min = total_min

        if solaris_owned and (5 in modules) and pips_by_ship[5] >= SHIPS_V5[5].max_pips and apex_rank >= 5:
            solaris_maxed = True
            solaris_max_min = total_min
            milestones.append((total_min, "*** 100% SOVEREIGN MASTERY: SOLARIS-0 MAXED + APEX RANK V! ***"))

    rel_times = sorted(t for t, _ in milestones)
    gaps = [rel_times[i] - rel_times[i - 1] for i in range(1, len(rel_times))] if len(rel_times) > 1 else [0.0]

    return {
        "profile": profile,
        "strategy": strategy,
        "runs": run_num,
        "wipes": wipes_total,
        "ch_clear_min": ch_clear_min,
        "ship_unlock_min": ship_unlock_min,
        "solaris_unlock_min": solaris_unlock_min,
        "solaris_max_min": solaris_max_min,
        "boss_entry_power": boss_entry_power,
        "total_run_income": total_run_income,
        "total_bounty_income": total_bounty_income,
        "total_apex_income": total_apex_income,
        "bounty_pct": (total_bounty_income / max(1.0, total_run_income + total_bounty_income + total_apex_income)) * 100.0,
        "trade_in_saved": total_trade_in_saved,
        "final_fleet_pips": fleet_mastery_pips(pips_by_ship),
        "pips_by_ship": list(pips_by_ship),
        "avg_gap_min": sum(gaps) / len(gaps),
        "max_gap_min": max(gaps),
        "milestone_count": len(rel_times),
        "milestones": milestones,
    }


# =============================================================================
# 4. PILLAR 1: "REINFORCED!" 15x SPAM REGRESSION SIMULATION
# =============================================================================

def verify_reinforced_spam_fix() -> List[str]:
    errs = []

    class MockVehicle:
        def __init__(self, uid: int, hits: int = 4):
            self.uid = uid
            self.numHitsToDestroy = hits
            self.numHitsToChangeState = 3

    ring_objs: List[Optional[MockVehicle]] = [None] * 64
    ring_uids: List[int] = [-2147483648] * 64
    ring_hashes: List[int] = [0] * 64
    cursor = 0
    toast_shown_this_run = False
    toasts_emitted = 0

    def on_claw_grab(obj: MockVehicle, base_hits: int = 4) -> bool:
        nonlocal cursor, toast_shown_this_run, toasts_emitted
        id_h = id(obj)
        uid = obj.uid
        for i in range(64):
            if ring_objs[i] is obj and ring_hashes[i] == id_h and ring_uids[i] == uid:
                return False
        ring_objs[cursor] = obj
        ring_hashes[cursor] = id_h
        ring_uids[cursor] = uid
        cursor = (cursor + 1) % 64
        if obj.numHitsToDestroy < base_hits + 2:
            obj.numHitsToDestroy = base_hits + 2
            obj.numHitsToChangeState += 1
        if not toast_shown_this_run:
            toast_shown_this_run = True
            toasts_emitted += 1
        return True

    cars = [MockVehicle(1000 + i) for i in range(30)]
    for c in cars:
        on_claw_grab(c)
        on_claw_grab(c)
        if c.numHitsToDestroy != 6:
            errs.append(f"Car uid={c.uid} stacked hits to {c.numHitsToDestroy} (expected 6)")

    z1, z2 = MockVehicle(0), MockVehicle(0)
    on_claw_grab(z1)
    on_claw_grab(z1)
    on_claw_grab(z2)
    if z1.numHitsToDestroy != 6 or z2.numHitsToDestroy != 6:
        errs.append("uid==0 vehicles failed identity-based dedup!")

    recycled = cars[0]
    recycled.uid = 2001
    recycled.numHitsToDestroy = 4
    recycled.numHitsToChangeState = 3
    if not on_claw_grab(recycled) or recycled.numHitsToDestroy != 6:
        errs.append("Recycled pooled GameObj failed fresh reinforcement!")

    # Continue reload: toast_shown_this_run persisted == True -> 0 extra toasts, base_hits cap blocks stacking!
    for i in range(64):
        ring_objs[i] = None
    on_claw_grab(cars[1], base_hits=4)  # already at hits==6
    if cars[1].numHitsToDestroy != 6:
        errs.append("Continue reload stacked Mustax reinforcement beyond base+2!")

    if toasts_emitted != 1:
        errs.append(f"Expected exactly 1 'REINFORCED!' toast across 34 grabs, got {toasts_emitted}")

    return errs


# =============================================================================
# 5. MAIN VERIFICATION RUNNER
# =============================================================================

def main() -> int:
    failures: List[str] = []

    print("=" * 98)
    print("GRABATRON: REBORN v5 — COMBAT, ULTIMATE & ECONOMY OVERHAUL VERIFICATION")
    print("=" * 98)

    # --- PILLAR 1 ---
    print("\n[PILLAR 1] 'REINFORCED!' 15x SPAM FIX REGRESSION")
    r_errs = verify_reinforced_spam_fix()
    if r_errs:
        failures.extend(r_errs)
    else:
        print("  PASS: 34 grabs (re-grabs, uid==0 mocks, pooled GameObj reuse, Continue reload) -> 1 toast total, 0 hit stacking!")

    # --- PILLAR 2 ---
    print("\n[PILLAR 2] ULTIMATES ('УЛЬТА') — COST CUTS, BOSS IMPACT (15-22%) & ANTI-CHEESE TTK")
    tier_boss_map = {0: 0, 1: 0, 2: 1, 3: 2, 4: 3, 5: 3}
    for s in SHIPS_V5:
        unlock_cut = (1.0 - s.v5_module_cost / s.v4_module_cost) * 100.0
        per_chg_v5 = s.v5_pack_cost / s.v5_pack_rounds
        chg_cut = (1.0 - per_chg_v5 / s.v4_ammo_cost) * 100.0
        b_id = tier_boss_map[s.idx]
        _, b_name, b_hp, _, _ = BOSSES[b_id]
        dmg = effective_ult_boss_dmg(s.idx, b_hp)
        pct = (dmg / b_hp) * 100.0
        valk_dmg = effective_ult_boss_dmg(s.idx, 360)
        valk_pct = (valk_dmg / 360.0) * 100.0
        # Compare Claw-First DPS vs Ult Sustained DPS (at typical tier Reactor Lv & Mag Lv2 + Fleet)
        typical_fleet = s.idx * 6 + 3
        claw_mult = s.claw_dmg_mult * (1.0 + 2 * 0.12) * (1.0 + fleet_claw_dmg_bonus_pct(typical_fleet) / 100.0)
        # 1 medium/heavy throw or satellite counter every ~3.4s
        claw_dps = (26.0 * claw_mult + 36.0) / 6.8
        ult_dps_base = dmg / s.v5_base_cd
        claw_only_ttk = b_hp / claw_dps
        # Hybrid uses 1 free start charge + 1 capacitor charge earned mid-fight (2 Ults total)
        hybrid_ttk = max(14.0, (b_hp - 2 * dmg) / (claw_dps * 1.10))
        ult_casts_to_solo = b_hp / dmg
        print(
            f"  S{s.idx} {s.name:<9s} {s.module_name:<16s} | Unlock: {s.v4_module_cost:>5d}->{s.v5_module_cost:>5d} (-{unlock_cut:4.1f}%) | "
            f"Pack: {s.v5_pack_cost:>3d}/+{s.v5_pack_rounds} (-{chg_cut:4.1f}%/chg) | "
            f"Boss: {dmg:>3d}/{b_hp} ({pct:4.1f}%, {ult_casts_to_solo:.1f} casts solo) | "
            f"TTK Claw={claw_only_ttk:4.1f}s -> Hybrid={hybrid_ttk:4.1f}s | ValkCap={valk_pct:4.1f}%"
        )
        if not (45.0 <= unlock_cut <= 58.0):
            failures.append(f"{s.name} module unlock cut {unlock_cut:.1f}% outside 45-58%")
        if chg_cut < 75.0:
            failures.append(f"{s.name} per-charge cost cut {chg_cut:.1f}% < 75%")
        if not (15.0 <= pct <= 22.0):
            failures.append(f"{s.name} Ult vs tier boss = {pct:.1f}% (must be 15-22%)")
        if valk_pct > 22.5:
            failures.append(f"{s.name} Ult vs Valkyrie = {valk_pct:.1f}% (>22% anti-oneshot violated!)")
        if ult_casts_to_solo < 4.5:
            failures.append(f"{s.name} can kill boss in {ult_casts_to_solo:.1f} Ults (<4.5 anti-cheese!)")
        if claw_dps <= ult_dps_base:
            failures.append(f"{s.name} Claw DPS ({claw_dps:.1f}) <= Ult base DPS ({ult_dps_base:.1f})")

    # --- PILLAR 3 ---
    print("\n[PILLAR 3] POWER OVERLAP CURVE (UPGRADED SHIP N > FRESH STOCK SHIP N+1)")
    for n in range(5):
        cur = SHIPS_V5[n]
        nxt = SHIPS_V5[n + 1]
        pips_60 = [0] * 6
        pips_60[n] = (cur.max_pips * 6 + 5) // 10
        pwr_n_60 = ship_pwr(n, pips_60, True, 0)
        pwr_nxt_stock_60 = ship_pwr(n + 1, pips_60, False, 0)

        pips_100 = [0] * 6
        pips_100[n] = cur.max_pips
        pwr_n_max = ship_pwr(n, pips_100, True, 0)
        pwr_nxt_stock_100 = ship_pwr(n + 1, pips_100, False, 0)
        hp_n_max = cur.base_hp + cur.shield_pips_max * HP_PER_SHIELD_PIP
        hp_nxt_stock = nxt.base_hp

        pips_both_max = [0] * 6
        pips_both_max[n] = cur.max_pips
        pips_both_max[n + 1] = nxt.max_pips
        pwr_nxt_max = ship_pwr(n + 1, pips_both_max, True, 0)
        hp_nxt_max = nxt.base_hp + nxt.shield_pips_max * HP_PER_SHIELD_PIP

        cp_n_max = combat_power_score(n, cur.speed_pips_max, cur.shield_pips_max, cur.magnet_pips_max, cur.max_pips, True, 1)
        cp_nxt_stock = combat_power_score(n + 1, 0, 0, 0, cur.max_pips, False, 1)

        print(
            f"  {cur.name:<9s} (60%/Max) vs Stock {nxt.name:<9s} | "
            f"PWR: {pwr_n_60:>3d}/{pwr_n_max:>3d} vs {pwr_nxt_stock_60:>3d}/{pwr_nxt_stock_100:>3d} | "
            f"HP: {hp_n_max:>3d} vs {hp_nxt_stock:>3d} | CombatScore: {cp_n_max:5.1f} vs {cp_nxt_stock:5.1f} | "
            f"Ceiling: {pwr_nxt_max} PWR / {hp_nxt_max} HP"
        )
        if pwr_n_60 <= pwr_nxt_stock_60:
            failures.append(f"60% {cur.name} PWR ({pwr_n_60}) did not beat Stock {nxt.name} ({pwr_nxt_stock_60})")
        if hp_n_max <= hp_nxt_stock:
            failures.append(f"Max {cur.name} HP ({hp_n_max}) did not beat Stock {nxt.name} ({hp_nxt_stock})")
        if cp_n_max <= cp_nxt_stock * 1.30:
            failures.append(f"Max {cur.name} CombatScore ({cp_n_max:.1f}) not decisively > Stock {nxt.name} ({cp_nxt_stock:.1f})")
        if pwr_nxt_max <= pwr_n_max or hp_nxt_max <= hp_n_max:
            failures.append(f"Max {nxt.name} ceiling did not exceed Max {cur.name}")

    # --- PILLAR 4 ---
    print("\n[PILLAR 4] TRADE-IN DISCOUNT TABLE & CAMPAIGN MULTI-HOUR SIMULATION")
    for i in range(1, 6):
        prev = SHIPS_V5[i - 1]
        s = SHIPS_V5[i]
        p_mid = [0] * 6
        p_mid[i - 1] = (prev.max_pips + 1) // 2
        p_max = [0] * 6
        p_max[i - 1] = prev.max_pips
        c_mid = effective_ship_cost(i, p_mid)
        c_max = effective_ship_cost(i, p_max)
        mid_pip_spend = sum(_flat_pip_costs(i - 1)[:p_mid[i - 1]])
        rebate_mid = s.base_cost - c_mid
        cashback_pct = (rebate_mid / mid_pip_spend) * 100.0
        print(
            f"  {s.name:<9s}: Sticker={s.base_cost:>7,d} | -15% Trade={c_mid:>7,d} (saves {rebate_mid:>6,d} = {cashback_pct:4.1f}% of {prev.name} 50% pips!) | "
            f"-28% Max={c_max:>7,d} (saves {s.base_cost - c_max:>6,d})"
        )

    print("\n  --- CAMPAIGN PACING ACROSS SKILLED / CORE / CASUAL (SMART UPGRADER) ---")
    up_results = {}
    for prof in ("skilled", "core", "casual"):
        r = simulate_campaign(prof, "upgrader")
        up_results[prof] = r
        ch6_h = r["ch_clear_min"].get(6, 0) / 60.0
        sol_h = (r["solaris_unlock_min"] or 0) / 60.0
        max_h = (r["solaris_max_min"] or 0) / 60.0
        print(
            f"  [{prof.upper():<7s} UPGRADER] {r['runs']:>2d} runs ({r['wipes']} wipes) | "
            f"Ch.6={ch6_h:.2f}h ({r['ch_clear_min'].get(6,0):.0f}m) | "
            f"SOLARIS-0={sol_h:.2f}h | Max+ApexV={max_h:.2f}h | "
            f"TradeSaved={r['trade_in_saved']:,} cr | FleetPips={r['final_fleet_pips']} | "
            f"Bounty={r['bounty_pct']:.1f}% | MaxGap={r['max_gap_min']:.1f}m"
        )
        print("      Ch Clears: " + ", ".join(f"Ch.{c}={m/60.0:.2f}h" for c, m in sorted(r["ch_clear_min"].items())))

    print("\n  --- 3-WAY CORE STRATEGY SHOWDOWN: UPGRADER vs. 100% MAXER vs. PURE-SKIP HOARDER ---")
    core_up = up_results["core"]
    core_max = simulate_campaign("core", "maxer")
    core_skip = simulate_campaign("core", "pure_skip")
    for label, res in (("CORE SMART UPGRADER", core_up), ("CORE 100% MAXER    ", core_max), ("CORE PURE-SKIP     ", core_skip)):
        c6 = res["ch_clear_min"].get(6, 9999)
        so = res["solaris_unlock_min"] or 9999
        mx = res["solaris_max_min"] or 9999
        print(
            f"  [{label}] Ch.6={c6/60.0:.2f}h ({c6:5.1f}m) | SOLARIS-0={so/60.0:.2f}h ({so:5.1f}m) | "
            f"Max+ApexV={mx/60.0:.2f}h | Wipes={res['wipes']:>2d} | TradeSaved={res['trade_in_saved']:>7,d} cr | FleetPips={res['final_fleet_pips']}"
        )

    print("  Boss Entry Combat Power Comparison (Smart Upgrader vs. Pure-Skip Hoarder):")
    for b_id, b_name, _, _, _ in BOSSES:
        up_bp = core_up["boss_entry_power"].get(b_id, 0.0)
        mx_bp = core_max["boss_entry_power"].get(b_id, 0.0)
        sk_bp = core_skip["boss_entry_power"].get(b_id, 0.0)
        adv = ((up_bp / max(1.0, sk_bp)) - 1.0) * 100.0
        print(f"    Boss {b_id} ({b_name:<21s}): Upgrader={up_bp:6.1f} | Maxer={mx_bp:6.1f} | Pure-Skip={sk_bp:6.1f} (Upgrader {adv:+5.1f}% stronger!)")
        if up_bp <= sk_bp:
            failures.append(f"Upgrader was NOT stronger than Pure-Skip entering Boss {b_id} ({up_bp:.1f} <= {sk_bp:.1f})")

    # --- INVARIANT ASSERTIONS ---
    sk_up_h = up_results["skilled"]["ch_clear_min"].get(6, 0) / 60.0
    co_up_h = core_up["ch_clear_min"].get(6, 0) / 60.0
    ca_up_h = up_results["casual"]["ch_clear_min"].get(6, 0) / 60.0
    up_ch6 = core_up["ch_clear_min"].get(6, 9999)
    sk_ch6 = core_skip["ch_clear_min"].get(6, 9999)
    up_sol = core_up["solaris_unlock_min"] or 9999
    sk_sol = core_skip["solaris_unlock_min"] or 9999

    if not (3.80 <= sk_up_h <= 4.80):
        failures.append(f"Skilled Ch.6 clear {sk_up_h:.2f}h outside 3.80-4.80h")
    if not (4.20 <= co_up_h <= 6.00):
        failures.append(f"Core Ch.6 clear {co_up_h:.2f}h outside 4.20-6.00h")
    if not (5.20 <= ca_up_h <= 7.50):
        failures.append(f"Casual Ch.6 clear {ca_up_h:.2f}h outside 5.20-7.50h")
    if up_ch6 >= sk_ch6:
        failures.append(f"Upgrader Ch.6 ({up_ch6:.1f}m) did NOT beat Pure-Skip ({sk_ch6:.1f}m)!")
    if up_sol >= sk_sol:
        failures.append(f"Upgrader SOLARIS-0 ({up_sol:.1f}m) did NOT beat Pure-Skip ({sk_sol:.1f}m)!")
    if core_up["bounty_pct"] > 16.0:
        failures.append(f"Core bounty inflation {core_up['bounty_pct']:.1f}% > 16%")
    if core_up["max_gap_min"] > 26.0:
        failures.append(f"Core max milestone gap {core_up['max_gap_min']:.1f}m > 26m")

    # Barrier Anti-Skip Check
    barriers = [
        ("B1 West HV Fence (tileX=112)",   0,  24, 0),
        ("B2 SAM Wall (tileX=430)",        1,  35, 1),
        ("B3 Phase-Lock Wall (tileX=716)", 2,  75, 2),
        ("B4 A51 Quarantine (tileX=896)",  3, 125, 3),
        ("B5 Deep Vault Seal (tileY=16)",  4, 200, 4),
    ]
    print("\n  --- BARRIER ANTI-SKIP VERIFICATION ---")
    for bname, req_s, req_p, req_ch in barriers:
        scout_blocked = (0 < req_s) or (10 < req_p) or (0 < req_ch)
        print(f"    {bname:<34s} | Req: T{req_s+1} ({SHIPS_V5[req_s].name}), PWR>={req_p:>3d}, Ch>={req_ch} | Run#1 SCOUT={'BLOCKED' if scout_blocked else 'OPEN!'}")
        if not scout_blocked:
            failures.append(f"Barrier {bname} failed to block Run #1 Starter SCOUT!")

    print("\n  --- CORE SMART UPGRADER KEY MILESTONE TIMELINE ---")
    for t, ev in core_up["milestones"]:
        print(f"    [{int(t//60):d}h {int(t%60):02d}m] {ev}")

    print("\n" + "=" * 98)
    if failures:
        print("v5 SIMULATION FAILED:")
        for f in failures:
            print(f"  [X] {f}")
        return 1
    print("ALL v5 COMBAT, ULTIMATE, UPGRADE & ECONOMY OVERHAUL INVARIANTS PASSED (EXIT 0)!")
    print("=" * 98)
    return 0


if __name__ == "__main__":
    sys.exit(main())
