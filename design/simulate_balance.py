#!/usr/bin/env python3
"""
Grabatron: REBORN -- Mathematical Systems & Balance Verification Suite.
Validates:
  1. Zero-Inflation Crystal Economy (vanilla 10/50/250/1000 values + 6 modest story bounties)
  2. Earned Ship Progression Pacing (Ships 0..5 + Ch.6 Blueprint Gate for SOLARIS-0)
  3. Claw-First DPS Dominance (Claw Throws/Slams/Reflects >= 2.5x Tactical Module DPS)
  4. Anti-Spam Boss Protection (Full-ammo module dump cannot delete any tier-appropriate boss)
  5. 4 Aerial Duel Boss TTK (35-75s target window) & Player Fairness Curves
  6. Tactical Ammo Economic Tension & More-Crystals Powerup ROI

Exit code 0 ONLY if ALL balance assertions PASS.
"""

from dataclasses import dataclass
from typing import List, Dict, Tuple
import math
import sys


# =============================================================================
# 1. CANONICAL ECONOMY & SHIP TABLES (Single Source of Truth with BALANCE_SPEC)
# =============================================================================

CRYSTAL_VALUES = (10, 50, 250, 1000)  # Pure vanilla -- ZERO inflation
CRYSTAL_SPAWN_PERC = (40, 47, 54, 61, 68, 76, 84, 92, 100)  # Powerup Lv 0..8
CRYSTAL_POWERUP_COSTS = (500, 1000, 1800, 3200, 5500, 9000, 14000, 22000)
EXTRA_LIFE_COSTS = (2500, 6000)  # Max 2 stocked in Hangar
DROP_ZONE_COSTS = (0, 1200, 4000, 12000, 26000)  # Country, PowerPlant, Canyon, Area51, Bunker

# One-time Chapter Milestone Bounties (ONLY 6 in entire campaign; total = 28,000 cr)
CHAPTER_BOUNTIES = {
    1: ("Ch.1 BROKEN SIGNAL (Power Plant / Mission 13)", 500),
    2: ("Ch.2 IRON CANYON (Boss 0: VALKYRIE-07)", 1500),
    3: ("Ch.3 BLIND SKY (Radar / Boss 1: PROJECT ICARUS)", 3000),
    4: ("Ch.4 PROTOCOL ECLIPSE (Boss 2: NIGHTSHADE-9)", 5000),
    5: ("Ch.5 THE DEEP VAULT (5 Kin + Pres. Hale)", 6000),
    6: ("Ch.6 ECLIPSE REBORN (Boss 3: ARCHON-ZERO + SOLARIS-0 Blueprint)", 12000),
}

# Post-campaign repeatable Rival Rematch bounties (max 1x per boss per run)
REMATCH_BOUNTIES = (600, 900, 1200, 1800)


@dataclass(frozen=True)
class ShipSpec:
    idx: int
    name: str
    archetype: str
    cost: int
    blueprint_gated: bool
    hp: int
    max_extra_lives: int
    speed_range: Tuple[int, int]
    shield_range: Tuple[int, int]
    magnet_range: Tuple[int, int]
    upgrade_costs: Tuple[Tuple[int, ...], Tuple[int, ...], Tuple[int, ...]]
    # Claw & Physics multipliers
    inertia_mult: float
    claw_out_speed_scale: float
    chain_reach_mult: float
    chain_speed_mult: float
    grab_radius_mult: float
    throw_vel_mult: float
    boss_claw_dmg_mult: float
    # Tactical Module
    module_name: str
    module_unlock_cost: int
    ammo_cost: int
    max_ammo: int
    module_cooldown_s: float
    module_boss_cap: int
    module_breaks_shield: bool
    # Expected realistic run economy (vanilla 10/50/250/1000, before crystal-lv scaling)
    # Measured at crystal_lv=0 baseline (40% drop rate) for combat kills + fixed map/mission/score
    base_kill_crystals_at_lv0: float
    base_fixed_run_crystals: float  # map pickups + ambient missions + score milestones + aliens


SHIPS: List[ShipSpec] = [
    ShipSpec(
        idx=0, name="SCOUT", archetype="Light Harrier",
        cost=0, blueprint_gated=False, hp=125, max_extra_lives=0,
        speed_range=(1, 3), shield_range=(1, 3), magnet_range=(1, 2),
        upgrade_costs=((300, 650), (300, 650), (350,)),
        inertia_mult=1.15, claw_out_speed_scale=0.88, chain_reach_mult=0.95,
        chain_speed_mult=1.30, grab_radius_mult=1.00, throw_vel_mult=1.00,
        boss_claw_dmg_mult=1.00,
        module_name="EMP DISRUPTER", module_unlock_cost=900,
        ammo_cost=450, max_ammo=3, module_cooldown_s=7.5, module_boss_cap=8,
        module_breaks_shield=False,
        base_kill_crystals_at_lv0=460.0, base_fixed_run_crystals=740.0,
    ),
    ShipSpec(
        idx=1, name="MUSTAX", archetype="Armored Brawler",
        cost=3000, blueprint_gated=False, hp=160, max_extra_lives=1,
        speed_range=(1, 4), shield_range=(2, 4), magnet_range=(2, 4),
        upgrade_costs=((600, 1200, 1900), (800, 1600), (700, 1400)),
        inertia_mult=0.85, claw_out_speed_scale=0.82, chain_reach_mult=1.00,
        chain_speed_mult=0.95, grab_radius_mult=1.05, throw_vel_mult=1.28,
        boss_claw_dmg_mult=1.20,
        module_name="KINETIC PULSE", module_unlock_cost=2200,
        ammo_cost=550, max_ammo=4, module_cooldown_s=9.0, module_boss_cap=12,
        module_breaks_shield=False,
        base_kill_crystals_at_lv0=760.0, base_fixed_run_crystals=1440.0,
    ),
    ShipSpec(
        idx=2, name="HORNET", archetype="Aerial Interceptor",
        cost=9500, blueprint_gated=False, hp=190, max_extra_lives=2,
        speed_range=(3, 6), shield_range=(2, 5), magnet_range=(3, 5),
        upgrade_costs=((1500, 2400, 3600), (1400, 2200, 3200), (1400, 2400)),
        inertia_mult=1.38, claw_out_speed_scale=0.90, chain_reach_mult=1.24,
        chain_speed_mult=1.18, grab_radius_mult=0.95, throw_vel_mult=1.18,
        boss_claw_dmg_mult=1.15,
        module_name="PRECISION LANCE", module_unlock_cost=4000,
        ammo_cost=650, max_ammo=5, module_cooldown_s=8.0, module_boss_cap=12,
        module_breaks_shield=False,
        base_kill_crystals_at_lv0=1150.0, base_fixed_run_crystals=2350.0,
    ),
    ShipSpec(
        idx=3, name="TALONATOR", archetype="Siege Grav-Lifter",
        cost=22500, blueprint_gated=False, hp=265, max_extra_lives=3,
        speed_range=(2, 5), shield_range=(4, 7), magnet_range=(4, 7),
        upgrade_costs=((2800, 4200, 6000), (3000, 4500, 6500), (2800, 4200, 6000)),
        inertia_mult=0.78, claw_out_speed_scale=0.96, chain_reach_mult=1.05,
        chain_speed_mult=0.90, grab_radius_mult=1.35, throw_vel_mult=1.15,
        boss_claw_dmg_mult=1.12,
        module_name="GRAVITY WELL", module_unlock_cost=7200,
        ammo_cost=750, max_ammo=6, module_cooldown_s=11.0, module_boss_cap=14,
        module_breaks_shield=False,
        base_kill_crystals_at_lv0=1650.0, base_fixed_run_crystals=3250.0,
    ),
    ShipSpec(
        idx=4, name="XENOCLAW", archetype="Predator Siphon",
        cost=52000, blueprint_gated=False, hp=295, max_extra_lives=4,
        speed_range=(5, 8), shield_range=(5, 8), magnet_range=(5, 8),
        upgrade_costs=((5000, 7500, 10000), (5000, 7500, 10000), (4500, 7000, 9500)),
        inertia_mult=1.22, claw_out_speed_scale=0.88, chain_reach_mult=1.12,
        chain_speed_mult=1.15, grab_radius_mult=1.15, throw_vel_mult=1.15,
        boss_claw_dmg_mult=1.08,
        module_name="MICRO-SWARM", module_unlock_cost=12500,
        ammo_cost=850, max_ammo=7, module_cooldown_s=10.5, module_boss_cap=15,
        module_breaks_shield=False,
        base_kill_crystals_at_lv0=2150.0, base_fixed_run_crystals=4250.0,
    ),
    ShipSpec(
        idx=5, name="SOLARIS-0", archetype="Precursor Apex",
        cost=105000, blueprint_gated=True, hp=340, max_extra_lives=5,
        speed_range=(6, 9), shield_range=(6, 9), magnet_range=(6, 9),
        upgrade_costs=((9000, 13500, 18500), (9000, 13500, 18500), (8500, 12500, 17500)),
        inertia_mult=1.32, claw_out_speed_scale=0.94, chain_reach_mult=1.20,
        chain_speed_mult=1.22, grab_radius_mult=1.22, throw_vel_mult=1.32,
        boss_claw_dmg_mult=1.15,
        module_name="SINGULARITY BEAM", module_unlock_cost=24000,
        ammo_cost=1000, max_ammo=8, module_cooldown_s=14.0, module_boss_cap=22,
        module_breaks_shield=True,
        base_kill_crystals_at_lv0=2400.0, base_fixed_run_crystals=4600.0,
    ),
]


@dataclass(frozen=True)
class BossSpec:
    boss_id: int
    chapter: int
    name: str
    max_hp: int
    iframes_s: float
    expected_ship_min: int
    expected_ship_max: int
    bolt_dmg: int
    missile_dmg: int
    beam_dmg: int
    shield_uptime_frac: float      # fraction of fight with armor/shield/cloak active
    module_shield_mult: float      # effective module multiplier during defensive phase
    shatter_bonus_dmg: int         # bonus damage when claw throw / reflect shatters defense
    attack_cycle_s: float
    telegraph_s: float


BOSSES: List[BossSpec] = [
    BossSpec(
        boss_id=0, chapter=2, name="VALKYRIE-07",
        max_hp=175, iframes_s=0.24, expected_ship_min=0, expected_ship_max=1,
        bolt_dmg=5, missile_dmg=18, beam_dmg=0,
        shield_uptime_frac=0.22, module_shield_mult=0.55, shatter_bonus_dmg=8,
        attack_cycle_s=3.2, telegraph_s=0.95,
    ),
    BossSpec(
        boss_id=1, chapter=3, name="PROJECT ICARUS",
        max_hp=200, iframes_s=0.22, expected_ship_min=1, expected_ship_max=2,
        bolt_dmg=9, missile_dmg=22, beam_dmg=0,
        shield_uptime_frac=0.33, module_shield_mult=0.00, shatter_bonus_dmg=10,
        attack_cycle_s=2.6, telegraph_s=0.75,
    ),
    BossSpec(
        boss_id=2, chapter=4, name="NIGHTSHADE-9",
        max_hp=240, iframes_s=0.22, expected_ship_min=2, expected_ship_max=3,
        bolt_dmg=10, missile_dmg=25, beam_dmg=0,
        shield_uptime_frac=0.28, module_shield_mult=0.50, shatter_bonus_dmg=10,
        attack_cycle_s=2.4, telegraph_s=0.80,
    ),
    BossSpec(
        boss_id=3, chapter=6, name="ARCHON-ZERO: FIRST VESSEL",
        max_hp=310, iframes_s=0.20, expected_ship_min=3, expected_ship_max=4,
        bolt_dmg=11, missile_dmg=28, beam_dmg=18,
        shield_uptime_frac=0.24, module_shield_mult=0.25, shatter_bonus_dmg=12,
        attack_cycle_s=2.2, telegraph_s=1.10,
    ),
]


# =============================================================================
# 2. SIMULATION HELPERS
# =============================================================================

def run_income(ship: ShipSpec, crystal_lv: int) -> float:
    """Expected crystal income for one solid skill-earned run on given ship & Crystal Rate lv."""
    spawn_scale = CRYSTAL_SPAWN_PERC[crystal_lv] / CRYSTAL_SPAWN_PERC[0]
    return ship.base_kill_crystals_at_lv0 * spawn_scale + ship.base_fixed_run_crystals


def simulate_claw_vs_module_dps(ship: ShipSpec) -> Dict[str, float]:
    """
    Computes realistic sustained Boss DPS during open-sky duels:
      - Heavy throw (tank/boulder, base 24 HP) every ~7.0s (45% of throws)
      - Medium throw (car/drum/drop-pod, base 16 HP) every ~5.5s (55% of throws)
      - Plus occasional claw whip-slam (12 HP every ~10s) & 1 reflected missile every ~18s (26 HP)
      - Adjusted by ship's chain speed, reach, grab radius, and boss_claw_dmg_mult.
    """
    # Cadence improves modestly with faster chain speed & grab ease
    cadence_factor = 0.55 + 0.25 * ship.chain_speed_mult + 0.20 * ship.grab_radius_mult
    avg_throw_dmg = (0.45 * 24.0 + 0.55 * 16.0) * ship.boss_claw_dmg_mult
    throws_per_sec = (1.0 / 6.6) * cadence_factor
    throw_dps = avg_throw_dmg * throws_per_sec

    slam_dps = (12.0 * ship.boss_claw_dmg_mult) / 14.0
    # Ship 5 SOLARIS-0 gets 12s auto-parry reflect -> +1 reflect every ~14s; others ~22s manual/boost
    reflect_period = 14.5 if ship.idx == 5 else 24.0
    reflect_dps = 26.0 / reflect_period

    claw_total_dps = throw_dps + slam_dps + reflect_dps
    module_max_dps = ship.module_boss_cap / ship.module_cooldown_s
    heavy_throw_single = round(24.0 * ship.boss_claw_dmg_mult)

    return {
        "heavy_throw_dmg": heavy_throw_single,
        "throw_dps": throw_dps,
        "slam_dps": slam_dps,
        "reflect_dps": reflect_dps,
        "claw_total_dps": claw_total_dps,
        "module_max_dps": module_max_dps,
        "ratio": claw_total_dps / module_max_dps,
    }


def simulate_boss_duel(boss: BossSpec, ship: ShipSpec) -> Dict[str, float]:
    """
    Models 3 combat strategies against a Story Duel Boss:
      1) Claw-Only (0 ammo spent, 0 crystals burned)
      2) Optimal Hybrid (Claw-first + 1 Tactical Module every ~1.4x CD during openings)
      3) Module-Only Cheese Attempt (tries to dump entire ammo tank on CD without claw throws)
    Includes ~6s arrival/reposition pacing overhead + shield/cloak windows.
    """
    dps = simulate_claw_vs_module_dps(ship)

    # Effective Claw DPS accounts for brief repositioning + shield shatter bonus
    # Claw throws & reflects shatter defensive windows AND deal shatter_bonus_dmg!
    shatters_per_fight = 2.0 if boss.boss_id <= 1 else 2.5
    effective_hp_claw = max(40.0, boss.max_hp - shatters_per_fight * boss.shatter_bonus_dmg)
    # 78% uptime in aerial dogfight (dodging telegraphed volleys & grabbing ground fodder)
    claw_active_dps = dps["claw_total_dps"] * 0.78
    ttk_claw_only = 5.0 + (effective_hp_claw / claw_active_dps)

    # Hybrid: uses 1 module cast every ~1.45 * cooldown (2-4 casts total, capped at max_ammo)
    avg_mod_eff = (1.0 - boss.shield_uptime_frac) + boss.shield_uptime_frac * (
        1.0 if ship.module_breaks_shield else boss.module_shield_mult
    )
    hybrid_mod_dps = (ship.module_boss_cap * avg_mod_eff) / (ship.module_cooldown_s * 1.45)
    ttk_hybrid = 5.0 + (effective_hp_claw / (claw_active_dps + hybrid_mod_dps))
    hybrid_ammo_used = min(ship.max_ammo, max(1, int(ttk_hybrid / (ship.module_cooldown_s * 1.45))))
    hybrid_ammo_cost = hybrid_ammo_used * ship.ammo_cost

    # Module-Only Cheese Attempt: dumping full max_ammo tank on strict cooldown
    full_tank_dmg = ship.max_ammo * ship.module_boss_cap * avg_mod_eff
    full_tank_pct = (full_tank_dmg / boss.max_hp) * 100.0
    full_tank_time_s = ship.max_ammo * ship.module_cooldown_s
    full_tank_cost = ship.max_ammo * ship.ammo_cost

    # Player survivability fairness
    missiles_to_kill_player = ship.hp / boss.missile_dmg
    bolts_to_kill_player = ship.hp / boss.bolt_dmg

    return {
        "ttk_claw_only": ttk_claw_only,
        "ttk_hybrid": ttk_hybrid,
        "hybrid_ammo_used": hybrid_ammo_used,
        "hybrid_ammo_cost": hybrid_ammo_cost,
        "full_tank_dmg": full_tank_dmg,
        "full_tank_pct": full_tank_pct,
        "full_tank_time_s": full_tank_time_s,
        "full_tank_cost": full_tank_cost,
        "missiles_to_kill_player": missiles_to_kill_player,
        "bolts_to_kill_player": bolts_to_kill_player,
    }


def simulate_campaign_progression(profile: str) -> Dict[str, object]:
    """
    Run-by-run progression simulation from Run 1 until SOLARIS-0 is purchased.
    Profiles:
      - 'core': Balanced skilled player (upgrades key stats, buys modules, uses 1-2 ammo/run,
                invests in Crystal Rate powerup & key Drop Zones, clears Ch.1-Ch.6).
      - 'saver': Claw-purist saving aggressively for ships + Crystal Rate powerup (minimal ammo).
      - 'spammer': Tries to spam 4 tactical charges per run -- proves ammo cost punishes spam!
    """
    crystals = 0.0
    ship_idx = 0
    crystal_lv = 0
    ch_cleared = 0
    blueprint_unlocked = False
    drop_zones_unlocked = {0}
    modules_unlocked = set()
    upgrades_bought_on_ship = {i: 0 for i in range(6)}

    ship_unlock_run = {0: 0}
    chapter_clear_run = {}
    total_run_income = 0.0
    total_bounty_income = 0.0
    total_spent_ships = 0.0
    total_spent_upgrades = 0.0
    total_spent_modules_ammo = 0.0
    total_spent_powerups_zones = 0.0

    # Planned story chapter completion thresholds (realistic organic campaign pacing)
    chapter_triggers = {
        1: (2, 0),   # Run >= 2, Ship >= 0 (Power Plant)
        2: (5, 1),   # Run >= 5, Ship >= 1 (Boss 0: VALKYRIE-07)
        3: (11, 2),  # Run >= 11, Ship >= 2 (Boss 1: PROJECT ICARUS)
        4: (18, 3),  # Run >= 18, Ship >= 3 (Boss 2: NIGHTSHADE-9)
        5: (22, 3),  # Run >= 22, Ship >= 3 (Area 51 Bunker)
        6: (29, 4),  # Run >= 29, Ship >= 4 (Boss 3: ARCHON-ZERO -> SOLARIS-0 Blueprint!)
    }

    history = []

    for run in range(1, 75):
        ship = SHIPS[ship_idx]
        gross = run_income(ship, crystal_lv)
        crystals += gross
        total_run_income += gross

        # Check chapter progression (strictly 1 chapter max per run)
        is_boss_run = False
        next_ch = ch_cleared + 1
        if next_ch in chapter_triggers:
            min_run, min_ship = chapter_triggers[next_ch]
            if run >= min_run and ship_idx >= min_ship:
                ch_cleared = next_ch
                is_boss_run = next_ch in (2, 3, 4, 6)
                bounty = CHAPTER_BOUNTIES[next_ch][1]
                crystals += bounty
                total_bounty_income += bounty
                chapter_clear_run[next_ch] = run
                if next_ch == 6:
                    blueprint_unlocked = True

        # Ongoing tactical ammo spend during the run (if module unlocked)
        ammo_spent_run = 0
        if ship_idx in modules_unlocked:
            if profile == "core":
                # Tactical discipline: 2-3 shots on boss runs, 1 shot every other normal run
                shots = 2 if is_boss_run else (1 if run % 2 == 1 else 0)
            elif profile == "saver":
                shots = 1 if is_boss_run else 0
            else:  # spammer: tries to spam 3-4 shots/run (capped at 60% of run income)
                max_affordable_shots = max(1, int((gross * 0.60) // ship.ammo_cost))
                shots = min(ship.max_ammo, max_affordable_shots)
            spend = min(crystals, shots * ship.ammo_cost)
            crystals -= spend
            total_spent_modules_ammo += spend
            ammo_spent_run = spend

        # Hangar spending decisions (between runs)
        bought_events = []

        # 1) Buy Crystal Rate Powerup when ROI is strong (up to Lv6 in main campaign)
        if crystal_lv < len(CRYSTAL_POWERUP_COSTS):
            next_c_cost = CRYSTAL_POWERUP_COSTS[crystal_lv]
            gain_per_run = run_income(ship, crystal_lv + 1) - run_income(ship, crystal_lv)
            cap_lv = 6 if profile == "core" else (5 if profile == "saver" else 2)
            want_crystal_lv = (
                crystal_lv < cap_lv
                and next_c_cost <= gain_per_run * 7.0
                and crystals >= next_c_cost * 1.25
            )
            next_ship_cost = SHIPS[ship_idx + 1].cost if ship_idx < 5 else 999999
            if want_crystal_lv and crystals < next_ship_cost * 0.65:
                crystals -= next_c_cost
                total_spent_powerups_zones += next_c_cost
                crystal_lv += 1
                bought_events.append(f"CrystalRate Lv{crystal_lv} (-{next_c_cost})")

        # 2) Buy key Drop Zones organically (Canyon on S2, Area51 on S3)
        if profile == "core":
            zone_plan = [(1, 1), (2, 2), (3, 3)]  # PowerPlant, Canyon, Area51 (Bunker optional)
            for zid, req_ship in zone_plan:
                if zid not in drop_zones_unlocked and ship_idx >= req_ship:
                    zcost = DROP_ZONE_COSTS[zid]
                    if crystals >= zcost * 1.8 and (ship_idx == 5 or crystals < SHIPS[ship_idx + 1].cost * 0.60):
                        crystals -= zcost
                        total_spent_powerups_zones += zcost
                        drop_zones_unlocked.add(zid)
                        bought_events.append(f"DropZone#{zid} (-{zcost})")

        # 3) Unlock Tactical Module on combat ships (core unlocks on Mustax/Hornet/Talonator/Xenoclaw)
        if ship_idx not in modules_unlocked:
            if (profile == "core" and ship_idx in (1, 2, 3, 4)) or profile == "spammer":
                mcost = ship.module_unlock_cost
                next_ship_cost = SHIPS[ship_idx + 1].cost if ship_idx < 5 else 999999
                if crystals >= mcost * 1.15 and (profile == "spammer" or crystals < next_ship_cost * 0.55):
                    crystals -= mcost
                    total_spent_modules_ammo += mcost
                    modules_unlocked.add(ship_idx)
                    bought_events.append(f"Module:{ship.module_name} (-{mcost})")

        # 4) Buy 1-2 meaningful stat upgrades on current ship (core profile, ships 1..4)
        if profile == "core" and ship_idx >= 1 and upgrades_bought_on_ship[ship_idx] < 2:
            flat_costs = sorted(c for cat in ship.upgrade_costs for c in cat)
            idx_u = upgrades_bought_on_ship[ship_idx]
            if idx_u < len(flat_costs):
                ucost = flat_costs[idx_u]
                next_ship_cost = SHIPS[ship_idx + 1].cost if ship_idx < 5 else 999999
                if crystals >= ucost * 1.5 and crystals < next_ship_cost * 0.55:
                    crystals -= ucost
                    total_spent_upgrades += ucost
                    upgrades_bought_on_ship[ship_idx] += 1
                    bought_events.append(f"{ship.name} StatUpg (-{ucost})")

        # 5) Buy Next Ship (ENFORCING Ch.6 Blueprint Gate for Ship 5 SOLARIS-0!)
        if ship_idx < 5:
            nxt = SHIPS[ship_idx + 1]
            can_buy_next = (not nxt.blueprint_gated) or blueprint_unlocked
            if can_buy_next and crystals >= nxt.cost:
                crystals -= nxt.cost
                total_spent_ships += nxt.cost
                ship_idx += 1
                ship_unlock_run[ship_idx] = run
                bought_events.append(f"UNLOCK SHIP {ship_idx}: {nxt.name} (-{nxt.cost})")

        history.append((run, ship.name, crystal_lv, int(gross), int(ammo_spent_run), int(crystals), "; ".join(bought_events)))

        if ship_idx == 5:
            break

    return {
        "profile": profile,
        "ship_unlock_run": ship_unlock_run,
        "chapter_clear_run": chapter_clear_run,
        "total_runs": len(history),
        "total_run_income": total_run_income,
        "total_bounty_income": total_bounty_income,
        "bounty_share_pct": (total_bounty_income / (total_run_income + total_bounty_income)) * 100.0,
        "spent_ships": total_spent_ships,
        "spent_upgrades": total_spent_upgrades,
        "spent_modules_ammo": total_spent_modules_ammo,
        "spent_powerups_zones": total_spent_powerups_zones,
        "final_crystal_lv": crystal_lv,
        "history": history,
    }


# =============================================================================
# 3. RUN ALL AUDITS & HARD ASSERTIONS
# =============================================================================

def main() -> int:
    failures: List[str] = []

    print("=" * 84)
    print("GRABATRON: REBORN -- SYSTEMS & BALANCE SIMULATION REPORT")
    print("=" * 84)

    # --- AUDIT 1: Upgrade array length invariants (ScreenUpgrades.validateUpgradeCosts) ---
    print("\n[1] SHIP STATS, UPGRADE ARRAYS & AMMO ECONOMICS")
    print(f"{'Ship':<12} {'Cost':>8} {'HP':>4} {'ModCost':>8} {'Ammo':>6} {'MaxA':>4} {'CD':>5} {'BossCap':>7} {'Ammo%Run':>9}")
    for s in SHIPS:
        assert len(s.upgrade_costs[0]) == s.speed_range[1] - s.speed_range[0], f"{s.name} speed array mismatch"
        assert len(s.upgrade_costs[1]) == s.shield_range[1] - s.shield_range[0], f"{s.name} shield array mismatch"
        assert len(s.upgrade_costs[2]) == s.magnet_range[1] - s.magnet_range[0], f"{s.name} magnet array mismatch"
        typical_lv = min(8, s.idx + 1)
        inc = run_income(s, typical_lv)
        ammo_pct = (s.ammo_cost / inc) * 100.0
        print(f"{s.idx}:{s.name:<10} {s.cost:>8,} {s.hp:>4} {s.module_unlock_cost:>8,} {s.ammo_cost:>6} {s.max_ammo:>4} {s.module_cooldown_s:>4.1f}s {s.module_boss_cap:>7} {ammo_pct:>8.1f}%")
        if s.module_cooldown_s < 7.0 or s.module_cooldown_s > 14.5:
            failures.append(f"{s.name} cooldown {s.module_cooldown_s}s outside [7.0, 14.5]s")
        if s.ammo_cost < 450:
            failures.append(f"{s.name} ammo cost {s.ammo_cost} too cheap (<450)")
        if ammo_pct < 10.0:
            failures.append(f"{s.name} ammo cost only {ammo_pct:.1f}% of run income (too cheap)")

    # --- AUDIT 2: Claw-First DPS vs Tactical Module DPS ---
    print("\n[2] CLAW-FIRST DPS DOMINANCE AUDIT (ALL 6 SHIPS)")
    print(f"{'Ship':<12} {'HeavyThrow':>10} {'ModCap':>7} {'ClawDPS':>8} {'ModMaxDPS':>10} {'Claw/Mod':>9} {'Status':>8}")
    for s in SHIPS:
        d = simulate_claw_vs_module_dps(s)
        ok = d["heavy_throw_dmg"] > s.module_boss_cap and d["ratio"] >= 2.5
        print(f"{s.idx}:{s.name:<10} {d['heavy_throw_dmg']:>7} HP {s.module_boss_cap:>4} HP {d['claw_total_dps']:>7.2f} {d['module_max_dps']:>9.2f} {d['ratio']:>8.2f}x {'PASS' if ok else 'FAIL':>8}")
        if not ok:
            failures.append(f"{s.name} failed Claw-First Dominance (throw={d['heavy_throw_dmg']}, cap={s.module_boss_cap}, ratio={d['ratio']:.2f}x)")

    # --- AUDIT 3: 4 Aerial Duel Bosses TTK, Anti-Cheese & Fairness ---
    print("\n[3] 4 AERIAL DUEL BOSSES: TTK (TARGET 35-75s), ANTI-CHEESE & SURVIVAL FAIRNESS")
    print(f"{'Boss (Ch)':<28} {'Ship':<10} {'HP':>4} {'ClawTTK':>8} {'HybTTK':>7} {'FullAmmo%':>10} {'Msl2Kill':>9} {'Status':>7}")
    for b in BOSSES:
        for s_idx in (b.expected_ship_min, b.expected_ship_max):
            s = SHIPS[s_idx]
            res = simulate_boss_duel(b, s)
            ttk_ok = 35.0 <= res["ttk_hybrid"] <= 75.0 and 35.0 <= res["ttk_claw_only"] <= 78.0
            cheese_ok = res["full_tank_pct"] < 65.0
            fair_ok = res["missiles_to_kill_player"] >= 6.0 and res["bolts_to_kill_player"] >= 16.0
            ok = ttk_ok and cheese_ok and fair_ok
            label = f"B{b.boss_id} {b.name[:16]} (Ch.{b.chapter})"
            print(f"{label:<28} {s.name:<10} {b.max_hp:>4} {res['ttk_claw_only']:>7.1f}s {res['ttk_hybrid']:>6.1f}s {res['full_tank_pct']:>9.1f}% {res['missiles_to_kill_player']:>8.1f}x {'PASS' if ok else 'FAIL':>7}")
            if not ok:
                failures.append(
                    f"Boss {b.name} vs {s.name} FAIL: clawTTK={res['ttk_claw_only']:.1f}s "
                    f"hybTTK={res['ttk_hybrid']:.1f}s fullAmmo={res['full_tank_pct']:.1f}% "
                    f"msl2kill={res['missiles_to_kill_player']:.1f}"
                )

    # Also test endgame SOLARIS-0 vs ARCHON-ZERO rematch (must still be engaging & non-cheesable!)
    rematch_res = simulate_boss_duel(BOSSES[3], SHIPS[5])
    print(f"{'Rematch ARCHON-ZERO':<28} {'SOLARIS-0':<10} {BOSSES[3].max_hp:>4} {rematch_res['ttk_claw_only']:>7.1f}s {rematch_res['ttk_hybrid']:>6.1f}s {rematch_res['full_tank_pct']:>9.1f}% {rematch_res['missiles_to_kill_player']:>8.1f}x {'PASS' if rematch_res['full_tank_pct'] < 65.0 else 'FAIL':>7}")
    if rematch_res["full_tank_pct"] >= 65.0:
        failures.append(f"SOLARIS-0 full-ammo dump dealt {rematch_res['full_tank_pct']:.1f}% to ARCHON-ZERO (>=65%)")

    # --- AUDIT 4: Run-by-Run Crystal Progression Across 3 Player Profiles ---
    print("\n[4] RUN-BY-RUN ECONOMY PROGRESSION (ZERO INFLATION, EARNED MILESTONES)")
    results = {}
    for prof in ("core", "saver", "spammer"):
        sim = simulate_campaign_progression(prof)
        results[prof] = sim
        u = sim["ship_unlock_run"]
        deltas = {
            1: u.get(1, 99) - u.get(0, 0),
            2: u.get(2, 99) - u.get(1, 0),
            3: u.get(3, 99) - u.get(2, 0),
            4: u.get(4, 99) - u.get(3, 0),
            5: u.get(5, 99) - u.get(4, 0),
        }
        print(f"\n  Profile: {prof.upper()}")
        print(f"    Ship Unlock Runs (cumul / delta): "
              f"S1=R{u.get(1)} (+{deltas[1]}), S2=R{u.get(2)} (+{deltas[2]}), "
              f"S3=R{u.get(3)} (+{deltas[3]}), S4=R{u.get(4)} (+{deltas[4]}), "
              f"S5 SOLARIS-0=R{u.get(5)} (+{deltas[5]})")
        print(f"    Chapter Clears: {sim['chapter_clear_run']}")
        print(f"    Total Income: {sim['total_run_income']:,.0f} (runs) + {sim['total_bounty_income']:,.0f} (story bounties = {sim['bounty_share_pct']:.1f}%)")
        print(f"    Sinks: Ships={sim['spent_ships']:,.0f}, Upgrades={sim['spent_upgrades']:,.0f}, Modules+Ammo={sim['spent_modules_ammo']:,.0f}, Powerups+Zones={sim['spent_powerups_zones']:,.0f}")

    # Assert strict pacing targets on CORE profile
    core = results["core"]
    cu = core["ship_unlock_run"]
    if 5 not in cu:
        failures.append("Core profile did not unlock SOLARIS-0 within 74 runs!")
    else:
        d1 = cu[1]
        d2 = cu[2] - cu[1]
        d3 = cu[3] - cu[2]
        d4 = cu[4] - cu[3]
        if not (2 <= d1 <= 4):
            failures.append(f"Core Ship 1 delta {d1} runs outside [2, 4]")
        if not (4 <= d2 <= 6):
            failures.append(f"Core Ship 2 delta {d2} runs outside [4, 6]")
        if not (6 <= d3 <= 9):
            failures.append(f"Core Ship 3 delta {d3} runs outside [6, 9]")
        if not (9 <= d4 <= 13):
            failures.append(f"Core Ship 4 delta {d4} runs outside [9, 13]")
        if cu[5] <= core["chapter_clear_run"][6]:
            failures.append(f"SOLARIS-0 unlocked at R{cu[5]} before/on Ch.6 clear R{core['chapter_clear_run'][6]} (must require post-Ch.6 earned crystals!)")
    if core["bounty_share_pct"] > 18.0:
        failures.append(f"Story bounty share {core['bounty_share_pct']:.1f}% > 18% (too inflationary!)")
    if results["spammer"]["total_runs"] <= results["saver"]["total_runs"] + 5:
        failures.append("Module-spammer profile wasn't meaningfully taxed vs claw-saver!")

    # --- AUDIT 5: Pure Run-Only Ship Costs (Zero Bounties / Zero Upgrades) ---
    print("\n[5] PURE SKILL RUNS-TO-EARN CHECK (IGNORING BOUNTIES, AT TYPICAL CRYSTAL LV)")
    for i in range(1, 6):
        prev_ship = SHIPS[i - 1]
        cur_ship = SHIPS[i]
        lv = min(8, i)
        inc = run_income(prev_ship, lv)
        runs_needed = cur_ship.cost / inc
        gate_note = " [+ BEAT CH.6 BLUEPRINT GATE]" if cur_ship.blueprint_gated else ""
        print(f"  {prev_ship.name:<10} (Lv{lv}, ~{inc:,.0f} cr/run) -> {cur_ship.name:<10} ({cur_ship.cost:>7,} cr): {runs_needed:.2f} pure runs{gate_note}")

    # --- AUDIT 6: More Crystals Powerup ROI Check ---
    print("\n[6] MORE CRYSTALS POWERUP ROI (PAYBACK RUNS ON TYPICAL SHIP)")
    for lv, cost in enumerate(CRYSTAL_POWERUP_COSTS):
        typical_ship = SHIPS[min(5, lv // 2 + (1 if lv >= 1 else 0))]
        delta_inc = run_income(typical_ship, lv + 1) - run_income(typical_ship, lv)
        payback = cost / delta_inc
        print(f"  Lv{lv}->Lv{lv+1} ({CRYSTAL_SPAWN_PERC[lv]}%->{CRYSTAL_SPAWN_PERC[lv+1]}%): Cost={cost:>6,} cr | +{delta_inc:>5.0f} cr/run on {typical_ship.name:<9} | Payback ~{payback:.1f} runs")

    print("\n" + "=" * 84)
    if failures:
        print(f"BALANCE VERIFICATION FAILED ({len(failures)} issues):")
        for f in failures:
            print(f"  [X] {f}")
        return 1
    print("ALL 6 BALANCE & ANTI-OP INVARIANTS PASSED! (ZERO INFLATION, CLAW-FIRST VERIFIED)")
    print("=" * 84)
    return 0


if __name__ == "__main__":
    sys.exit(main())
