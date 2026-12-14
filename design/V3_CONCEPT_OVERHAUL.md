# GRABATRON: REBORN v3 — CREATIVE CONCEPT, BOSS SETPIECE & VISUAL IDENTITY OVERHAUL

> **Owner:** `@concept-director` (Creative Boss, Enemy & World Visual Concept Lead)  
> **Team Sync:** Designed for direct integration with `@art-critic` (`V3_ART_AUDIT.md`), `@vfx-polisher` (`V3_VFX_AND_SPRITE_POLISH.md`), `@playtester-hardcore`, and `@playtester-progress`  
> **Creative Mandate:** Zero generic "big helicopter" bosses. Every boss encounter, faction silhouette, character portrait, and the apex `SOLARIS-0` saucer must be an **unforgettable, mechanically unique, Claw-First Grabatron arcade setpiece** 100% cohesive with vanilla Grabatron 1.5.5 HD and 100% feasible inside OpenGL ES 1.1 (`<= 16` WebP assets).

---

## 1. CREATIVE MANIFESTO & WORLD VISUAL GRAMMAR

### 1.1 Root Diagnosis of `v2` Visual & Concept Gaps
Side-by-side inspection of `BOARD_VANILLA_STYLE.png`, `BOARD_VANILLA_ENTITIES.png`, and `BOARD_REBORN_ASSETS.png` reveals four core creative failures that `v3` permanently eliminates:

1. **"Just a Big Helicopter" Syndrome (`boss_valkyrie`):** `v2` Valkyrie is a chunky rotorless gunship fuselage firing rockets on a timer. It has zero mechanical personality and ignores Grabatron's greatest gift: **grabbing live enemies out of the sky and hurling them back into their own mothership**.
2. **Passive Timer-Based Boss Shields:** In `v2`, `ICARUS` toggles a generic invulnerability ring on a `5.0s / 2.5s` clock, `NIGHTSHADE` simply fades to `40%` alpha for `2.2s`, and `ARCHON` relies on thin 2D `drawLine` ellipses. In `v3`, **every boss defense is a physical, readable, multi-part spatial toy** you can dismantle with your claw!
3. **Broken `SOLARIS-0` Continuity & Static Claw:** In `v2`, `ship6_hangar_icon.webp` (an upright vertical-ring shuttle) and `ship6_hull.webp` (a flat horizontal oval saucer) are **two completely different ships**, and `ship6_claw.webp` never closes its jaws (`0.90x` shrink cheat vs vanilla's 3-frame animated clamping claws).
4. **Style Clash vs. Vanilla Grabatron HD:** Vanilla Grabatron (`saucer_00`, `powersaucer_00`, `saucerblack_00`, `upgrades_00`, `common4444_00/01`) uses **lineless / soft-edge glossy 2.5D painterly shading** with rich specular bevels and neon recessed slits — NOT thick black comic ink outlines! Meanwhile, `v2`'s 5 character portraits span **four unrelated art styles** (flat minimalist vector Archon vs. heavy crosshatched ink Kane/Hale vs. cartoon cel Vance vs. soft airbrush Vex).

### 1.2 The Grabatron `v3` Aesthetic Lock (Playful-Yet-Badass 2011 Pulp Sci-Fi)
- **Sprites (Saucers, Bosses, Satellites, Claws):** Smooth **lineless 2.5D painterly digital rendering** matching `saucerblack_00` / `powersaucer_00` / `common4444_00`: sculpted volumetric metallic bevels, warm top-left desert sun speculars (`#FFF0C8`), deep dark undersides (`#141822`), high-contrast glowing internal slits/cores, **ZERO heavy black cartoon outlines**. Readable on BOTH bright Nevada day sky (`#6FAEE0`) and deep Area 51 night sky (`#172235`).
- **Hangar Hero Icons:** Exact `upgrades_00` elevated 3/4 front-angled showcase matching flight silhouettes **1:1**, finished with vanilla's signature subtle outer rim glow (applied cleanly post-key in `pack_assets.py`).
- **Portraits (All 5 Characters):** Unified **Stylized Semi-Realistic Painted Arcade Illustration** matching `title_16b` cover art — cohesive volumetric brushwork, crisp rim highlights, atmospheric dark backdrops, zero flat vector minimalism, zero muddy ink crosshatching.

### 1.3 Three-Faction Visual & Mechanical Grammar
Every boss and ship immediately communicates **who built it** and **how it fights** in under `0.3` seconds on a phone screen:

| Faction | Lore Owner | Shape Language | Surface & Palette | Signature Combat Motif |
| :--- | :--- | :--- | :--- | :--- |
| **`MERIDIAN`** (Human Black-Ops) | Director Kane / Capt. Vance | Asymmetrical brutalist barges, bolted plates, exposed cables, industrial gyro-buoys | Weathered gunmetal-slate (`#38404A`), brushed titanium, ochre hazard stripes (`#E89828`), amber/crimson tactical lamps | **Deployable Hardware:** Autonomous Drone Swarms & Tethered Aegis Relay Pods |
| **`ARMADA`** (Harvester Conclave) | Archivist Vex / Vanilla Ships 0–4 | Glossy swept obsidian-violet carapaces, predatory forward-raked prism blades, recessed neon slits | Lacquered obsidian (`#181A26`), deep violet alloy (`#4A256E`), razor scarlet-crimson (`#FF2244`) & cold cyan (`#38E8FF`) | **Predatory Deception:** Holographic Mirror-Clones & Synchronized Pincer Strikes |
| **`PRECURSOR`** (Ancient First Ark) | Archon-Zero / `SOLARIS-0` | Symmetrical floating split crescents, carved monolith pillars, concentric celestial geometry with visible open air-gaps | Matte pearl-ivory ceramic (`#E6E2D5`), brushed obsidian (`#1C202B`), burnished molten gold (`#FFD25A`), blazing turquoise (`#32F5D0`) | **Levitating Resonance:** Physically Orbiting Monolith Phalanx & Sweeping Solar Lance |

---

## 2. THE FOUR ELEVATED AERIAL BOSS SETPIECES

> **Sector & Lore Harmony Note:** All 4 bosses preserve the canonical 6-Chapter *Protocol Eclipse* arc in `LORE_BIBLE.md` and `CampaignManager.java` (including Archivist Vex's Chapter 4 betrayal!). Each boss spawns strictly in verified open sky via `RebornBosses.summonChapterBoss(bossId)` and adapts seamlessly whether summoned in Power Plant / Canyon / Radar / City / Area 51 airspace if `@playtester-progress` tunes chapter progression milestones.

---

### BOSS 0 (Chapter 2) — `HIVE-CARRIER VALKYRIE` (Reimagining `VALKYRIE-07`)
*Zero "big helicopter"! An asymmetrical Meridian Aerial Drone Mothership with an open glowing hive-belly and a live grabbable escort swarm.*

- **Lore & Sector:** Meridian Directorate (`MERIDIAN`), remotely commanded by **Director Kane** to seal the Red Canyon / Western Power-Grid corridor (`IRON CANYON`, Ch.2).
- **Sprites (`2` POT WebPs):**
  1. **`boss_valkyrie.webp` (`512x256`, strict flat 2D side-profile facing RIGHT, `flipX` left, `#00FF00` key):**
     - **Silhouette Overhaul:** Abandon helicopter/gunship proportions entirely! Design an **asymmetrical brutalist aerial drone carrier**: a broad, hunched, heavily armored dark gunmetal-and-ochre **dorsal blast carapace** curving overhead like a flying armored manta-barge; a protruding forward-right **command sensor prow** with a twin amber optical visor and radar vane; massive angled rear-left **vectored twin ducted lift-turbines** (angled downward-back, glowing furnace-orange inside shrouded vents — NO rotor blades, NO tail boom!); and the unmistakable centerpiece: a **deep recessed glowing amber-orange open ventral HIVE-BAY** underneath the belly lined with metallic drone-launch rails and warm industrial hazard beacons!
  2. **`boss_drone_valkyrie.webp` (`256x256`, symmetric compact 1:1 orb-wasp facing outward/tilting with velocity, `#00FF00` key):**
     - **Silhouette:** Compact, punchy Meridian **Tactical Wasp-Drone** (`~3.4m` world diameter — instant readability at mobile zoom!). Faceted gunmetal-charcoal armored core flanked by twin stubby ochre-striped vertical ducted hover-rings, a glaring circular **crimson target-lock eye** front-center, an underslung micro plasma-dart muzzle, and two high-visibility **amber-yellow grab-handle bumper rails** along its rim (subtly signaling to the player: *"GRAB ME!"*).
- **Interactive Multi-Part Mechanics (`3` Drones in P1 -> `4` Drones in P2):**
  - **Live Orbiting Escort Swarm:** On spawn, Valkyrie's glowing ventral bay opens with a chime and deploys **3 autonomous Wasp-Drones** that weave in fluid figure-8 / elliptical escort lanes around the Mothership (`7m–12m` orbit), taking independent staggered potshots (telegraphed `0.65s` crimson eye glint -> single slow `4 HP` orange dart) and intercepting flanks.
  - **Dorsal Carapace Armor:** While **`>= 2` Escort Drones** are active, Valkyrie's armored dorsal blast shield stays **ENGAGED** (`0.35×` chip damage from Tactical Modules and empty claw lashes; regular canyon cars deal normal `16 HP` without staggering).
  - **SIGNATURE GRABATRON CLAW HOOK — "DRONE-TO-CORE OVERLOAD":**
    1. **Mid-Air Claw Snatch:** Fly near any orbiting or diving Wasp-Drone with your open claw (`chainState == 1/2`) -> your claw **literally clamps shut onto the live, sparking, thrashing Drone** (via Shadow Grabbable Proxy — Section 5.2)!
    2. **Alternate Setup (Car-Swat):** Whipping a canyon car/truck through an orbiting Drone knocks it into **`STUNNED`** (`3.5s` sputtering hover with bright yellow-cyan sparks) — making it an effortless high-priority claw catch (or detonating it outright on a heavy tank hit!).
    3. **Whip-Throw Into the Hive Core:** Swing the captured Drone on your chain and **WHIP-THROW it straight back into Valkyrie's glowing ventral Hive-Bay**!
    4. **Payoff (`HIVE OVERLOAD!`):**
       - Deals **`32 HP`** massive overload damage (double a standard car throw!) + **shatters Valkyrie's Dorsal Armor**!
       - Triggers **`2.2s` Deep Hive Stagger** (`1.35×` vulnerability window — Mothership tilts downward sputtering amber-cyan arcs from its open bay!) and sends a concussive shockwave that briefly knocks surviving Drones wide!
       - Destroyed/thrown Drones respawn from the open Hive-Bay one at a time on a **`7.5s` bay-fabrication cooldown** (telegraphed by bright amber launch flares under the belly), preventing deadlock while guaranteeing you ALWAYS have fresh Drones to snatch — even in high open sky!
- **Phase Escalation (`<= 50% HP` — Phase 2: `HIVE SURGE`):**
  - Drone cap jumps from **`3` -> `4`**.
  - **Synchronized Pincer Dive:** Every other cycle, 2 Drones lock onto the player (`0.85s` crimson laser sightline) and swoop diagonally past your altitude while Valkyrie launches its **3-Rocket Wide Fan** (`18 HP/rocket`, reflectable!). Daring players can **snatch a diving Drone right out of its attack run** and sling it immediately back into the Mothership!
- **Strict ASCII HUD & Combat Callouts:**
  - Base / Phase / Stagger Titles: `HIVE-CARRIER VALKYRIE` | `VALKYRIE [HIVE SURGE]` | `VALKYRIE [BAY OVERLOAD!]`
  - World Callouts: `DRONE CAPTURED!` / `HIVE OVERLOAD!` / `CARAPACE CRACKED!` / `VALKYRIE CARRIER DOWN!`

---

### BOSS 1 (Chapter 3) — `PROJECT ICARUS` + AEGIS RELAY PODS
*Humanity's stolen alien fire elevated from a timer-shield saucer into a tactile plasma-tether dismantling duel.*

- **Lore & Sector:** Meridian Experimental Flight Wing (`MERIDIAN`), piloted personally by **Capt. Elena Vance (`ICARUS-1`)** defending the Eastern Radar / Canyon-Area 51 corridor (`BLIND SKY`, Ch.3).
- **Sprites (`2` POT WebPs):**
  1. **`boss_icarus.webp` (`512x256`, front-symmetric wide 2:1, banks via `fpRot`, `#00FF00` key):**
     - **Restyle & Upgrade:** Re-render in **lineless 2.5D painterly brushed titanium-steel** matching vanilla Grabatron's glossy saucers (`saucer_00` / `powersaucer_00`), keeping its beloved "human-welded reverse-engineered UFO" DNA: riveted alloy dome, recessed armored amber-crimson flight canopy, twin crimson-gold plasma thruster cowlings, dorsal telemetry antennas, and **3 vivid glowing cyan-cobalt perimeter Tether Socket Ports** (left rim, right rim, top-center arch) where Relay Pod beams visibly plug in!
  2. **`boss_relay_pod.webp` (`256x256`, symmetric octagonal gyro-buoy, spins smoothly via `fpRot`, `#00FF00` key):**
     - **Silhouette:** Chunky human-built **Aegis Relay Pod** (`~3.2m` world size) — riveted brushed-steel octagonal capacitor core housing a bright electric-cyan plasma coil ring (`#38E8FF`), framed by two heavy orange-gold armored clamp bumpers and a central glowing cobalt energy emitter aimed toward Icarus!
- **Interactive Multi-Part Mechanics (`2` Relay Pods in P1 -> `3` Relay Pods in P2):**
  - **Crackling Plasma Tether Beams:** Each active Relay Pod orbits Icarus at `6.5m–9.0m` (smooth elliptical weave that rotates around Icarus's flanks) and projects a **visible, segmented crackling cyan-gold lightning tether** straight into Icarus's hull emitter ports!
  - **Live Tethered Aegis Field:** While **`>= 1` Relay Pod** remains tethered to Icarus:
    - Icarus maintains an active **Aegis Forcefield** (visible luminous cyan double-ellipse aura + soft hexagonal flash on block) that **100% blocks cheap module/weapon spam** and reduces direct hits to `0` (`SHIELDED!`).
    - Each snapped Relay Pod visibly dims the Aegis ring (`2/2` blazing cyan -> `1/2` flickering unstable blue -> `0/2` **SHIELD COLLAPSE!**).
  - **SIGNATURE GRABATRON CLAW HOOK — "SNAP THE TETHER, THROW THE CAPACITOR":**
    1. **Direct Claw Snatch:** Dive onto an orbiting Relay Pod with open claw -> **SNAP!** The crackling tether visually whips and shatters in a shower of cyan sparks (`TETHER SNAPPED!`) as the destabilized, supercharged Relay Pod locks into your closed claw (`6.0s` overload fuse ticking with pulsing white-cyan glow!).
    2. **Vehicle Slam Snap:** Whipping a car/tank/boulder straight through a Relay Pod snaps its tether immediately and knocks it flying (or into a `3.0s` grab-ready drift if hit by a light object).
    3. **Capacitor Counter-Slam (`AEGIS SHATTERED!`):**
       - Hurling a freshly ripped Relay Pod directly into Icarus triggers a **catastrophic feedback detonation**:
         - Even if another Relay Pod is still alive, a **direct thrown Relay Pod instantly OVERLOADS AND SHATTERS the entire remaining Aegis Field** (`34 HP` + `2.0s` total system stun + remaining tethers short-circuit!), rewarding bold single-grab mastery!
         - Alternatively, snapping ALL pods drops the shield cleanly for `6.5s`, leaving Icarus completely exposed to heavy vehicle throws (`24–29 HP`) and reflected plasma rockets (`26 HP`) before Icarus deploys a fresh set of Relay Pods!
- **Phase Escalation (`<= 50% HP` — Phase 2: `AEGIS TRIAD`):**
  - Icarus deploys **3 Relay Pods** in a faster rotating triangle orbit and weaves tighter high-speed strafing swoops between **3-Shot Crimson Plasma Sweeps** (`9 HP/bolt`) and **Twin Homing Plasma Missiles** (`22 HP/rocket`, reflectable!).
  - Elena Vance's mid-fight comms reveal the 40-year-old First Wreck beneath Area 51 while her triad orbit forces creative claw routing!
- **Strict ASCII HUD & Combat Callouts:**
  - Base / Shield / Broken Titles: `PROJECT ICARUS` | `ICARUS [AEGIS: 2 PODS]` / `ICARUS [AEGIS: 3 PODS]` | `ICARUS [AEGIS BROKEN!]`
  - World Callouts: `TETHER SNAPPED!` / `AEGIS SHATTERED!` / `POD OVERLOAD!` / `ICARUS DISABLED!`

---

### BOSS 2 (Chapter 4) — `NIGHTSHADE-9: PHANTOM PRISM-WING`
*The Harvester Armada's obsidian stealth inquisitor — turning flat invisibility into a razor-sharp 3-way Holographic Mirror-Clone pincer duel using ZERO extra textures!*

- **Lore & Sector:** Harvester Armada Sanction Division (`ARMADA`), dispatched by **Archivist Vex** under **Protocol Eclipse** upon Unit-09's betrayal (`PROTOCOL ECLIPSE`, Ch.4 — Area 51 Surface / City Skyline approach).
- **Sprites (`1` POT WebP — Reused Dynamically for Mirror-Clones!):**
  1. **`boss_nightshade.webp` (`512x256`, STRICT flat 2D side-profile facing RIGHT, `flipX` left, `#00FF00` key):**
     - **Perspective, Style & Night-Sky Readability Fix:** Replace `v2`'s awkwardly angled 3/4 black-outlined jet (`lum = 44.2`, vanishes into `#172235` night sky!) with a **razor-clean strict 2D side-profile stealth prism-wing** in **lineless glossy obsidian-and-deep-violet metallic shading** (matching `saucerblack_00`'s sleek sheen) **elevated with bright brushed cool-silver/amethyst top-edge bevel highlights and high-luminance glowing scarlet-magenta plasma blade conduits** so the silhouette pops sharply against BOTH `#6FAEE0` day sky and `#172235` night sky! Forward-swept split arrowhead wing-blade, razor predator beak pointing strictly RIGHT with a recessed **burning scarlet-crimson core lens**, twin jagged violet-cyan **Holographic Prism Emitters** mounted along the upper/lower spine, and twin crimson-violet plasma exhaust vents on the left tail!
     - **Zero Extra Textures for Clones:** Its **2 Holographic Mirror-Clones** reuse `boss_nightshade.webp` rendered via `RebornGfx.drawSprite(...)` with translucent electric cyan-violet hologram tint (`0x8870D8FF` / `0x77B848FF`, oscillating alpha), slight `±2px` horizontal glitch offset jitter every `90ms`, and `3` crisp thin horizontal scanline flicker bars (`g.drawLine`) across the silhouette!
- **Interactive Multi-Part Mechanics (`PRISM MIRAGE` 3-Craft Pincer Formation):**
  - **Formation Split (`every 6.2s`, lasting `5.5s` or until broken):** Nightshade flashes violet, splits smoothly outward (ZERO teleport pop — clones glide out smoothly from Nightshade's center over `0.35s`!) into a **3-Point Pincer Triangle** flanking the player: **Left High Flank**, **Right High Flank**, and **Overhead Apex**. The real Nightshade randomly occupies one of the 3 slots each split!
  - **Readable Skill Tell (Zero Pure Guessing!):**
    - While moving into pincer, all 3 silhouettes shimmer similarly for `0.6s`, then **subtle physical tells diverge**:
      1. **Real Nightshade:** Solid dark obsidian body (slightly warmer crimson wing slits), casts real engine exhaust sparks (`preset 46`), and **`0.85s` before firing emits a blazing CRIMSON THERMAL FLARE (`#FF2244` muzzle crosshair + crisp red rail-lock laser)**!
      2. **Mirror-Clones (2×):** Slightly translucent cyan-violet hologram shimmer, intermittent horizontal glitch scanlines, ZERO smoke particles, and emit a **pale violet-cyan holo-glint** before firing weak non-lethal holo-darts (`3 HP`, translucent cyan tint — dodgeable or swattable!).
  - **SIGNATURE GRABATRON CLAW HOOK — "EXPOSE THE REAL ONE OR SHATTER THE MIRAGE":**
    - **Path A — Snipe / Catch the REAL Nightshade:** Hurling a vehicle/crate, landing a Claw Whip-Slam, or reflecting a pincer dart into the **REAL Nightshade** during Mirage triggers **`MIRAGE CRASHED!`**: deals **`30 HP`**, instantly vaporizes BOTH Mirror-Clones in synchronized prism explosions, and inflicts **`2.0s` Exposed Stagger (`1.30×` vuln)**!
    - **Path B — Smash a Car Straight Through a Mirror-Clone:** Never feels punishing! Slamming or throwing ANY vehicle/crate (or empty fast claw lash!) through a Mirror-Clone triggers **`DECOY SHATTERED!`**:
      - Explodes the clone in dazzling cyan-violet prism shards (`Effects` spark burst + glass-shatter SFX).
      - Fires a **visible bright cyan feedback lightning arc straight from the shattered clone directly into the REAL Nightshade**, dealing **`10 HP` neural feedback damage**, cutting remaining Mirage duration in half, and visibly pulsing a **`TARGET REVEALED!`** crimson lock onto the real craft!
      - Shattering BOTH Mirror-Clones immediately collapses Mirage and staggers the real Nightshade (`1.5s`)!
    - **Tactical Synergy:** Scout's `EMP DISRUPTER` or Talonator's `GRAVITY WELL` instantly fries both holographic clones on contact!
- **Phase Escalation (`<= 50% HP` — Phase 2: `ECLIPSE PRISM`):**
  - Nightshade performs a high-speed **Cross-Screen Mirage Swap** mid-cycle (clones smoothly cross paths with the real craft, leaving glowing violet-crimson ribbon trails so sharp eyes can literally track the real jet!), upgrading its real volley to **4-Bolt Crimson Rail-Lance** (`10 HP/bolt`) + **Twin Curved Pincer Missiles** (`25 HP/rocket`, reflectable!).
- **Strict ASCII HUD & Combat Callouts:**
  - Base / Mirage / Exposed Titles: `NIGHTSHADE-9` | `NIGHTSHADE-9 [PRISM MIRAGE]` | `NIGHTSHADE-9 [MIRAGE BROKEN!]`
  - World Callouts: `DECOY SHATTERED!` / `TARGET REVEALED!` / `MIRAGE CRASHED!` / `NIGHTSHADE PURGED!`

---

### BOSS 3 (Chapter 6 Climax) — `ARCHON-ZERO: SOVEREIGN CORE` + 4 SOLAR-MONOLITH SHARDS
*An unforgettable 3-phase cosmic finale against an awakened Precursor Sovereign Core physically guarded by 4 rotating, rippable Solar-Monolith Orbital Shards.*

- **Lore & Sector:** The Awakened First Vessel (`PRECURSOR`), bursting out of the Deep Vault beneath Area 51 into open desert sky to test whether Unit-09 is free enough to inherit the `SOLARIS-0` Sovereign Blueprint (`ECLIPSE REBORN`, Ch.6 Finale).
- **Sprites (`2` POT WebPs):**
  1. **`boss_archon.webp` (`512x256`, front-symmetric wide 2:1, smooth banking via `fpRot`, `#FF00FF` key):**
     - **Restyle & Upgrade:** Elevate `v2`'s majestic core into **lineless luminous 2.5D painterly Precursor craftsmanship** (matching `SOLARIS-0`'s unified pearl-ivory/obsidian/molten-gold/turquoise lineage!) and **REMOVE `v2`'s static baked flat pancake rings** above/below the core! Sculpted cathedral-like obsidian and matte pearl-ivory sovereign core with sweeping inner golden crescent wing-pylons and a **colossal blazing electric-turquoise Solar Reactor Eye** dead-center — leaving clean negative space around its perimeter so its **4 LIVE physically orbiting Solar-Monolith Shards** + dynamic golden harmonic arcs provide true kinetic majesty without fighting static painted ellipses!
  2. **`boss_archon_shard.webp` (`256x256`, tall sculpted monolith blade pointing outward along orbit radius via `fpRot`, `#FF00FF` key):**
     - **Silhouette:** A **floating Solar-Monolith Orbital Shard** (`~3.8m` long sculpted pillar-crescent) forged from matte pearl-ivory ceramic and dark obsidian, beveled with burnished molten-gold ribs and pulsing **turquoise fracture-energy veins** along its core — looking like a detached piece of an ancient god-engine!
- **Interactive 3-Phase Multi-Part Finale (`4` Live Solar-Monolith Shards):**
  - **Phase 1 (`100% -> 65%` — `ORBITAL SOVEREIGN`):**
    - All **4 Solar-Monolith Shards** orbit Archon-Zero smoothly on a wide tilted celestial ellipse (`rx = 9.5m, ry = 5.2m`), visibly rotating tangentially to the ring and casting subtle golden starlight sparks.
    - Shards act as active orbital weapons: on bolt volleys, the 2 front-most Shards flare molten gold and fire synchronized **4-Bolt Golden Kinetic Ring Fans** (`11 HP/bolt`), alternating with Archon's **Twin Solar Pincer Missiles** (`28 HP/rocket`, reflectable!).
    - **Claw Counterplay:** Even in Phase 1, skilled players can **swoop in and GRAB an orbiting Shard right off its orbit** (or smash it loose with a tank!) and **WHIP-THROW the Shard straight back into Archon's Solar Eye** (`MONOLITH SHATTER! 36 HP + 1.8s stagger`)!
  - **Phase 2 (`65% -> 30%` — `SOLAR PHALANX`):**
    - On crossing `65% HP`, Archon flares radiant gold, **regenerates all 4 Shards**, and **tightens them inward into a locked rotating PHALANX SHIELD WALL** (`rx = 5.8m, ry = 3.8m`), connecting adjacent Shards with glowing golden harmonic arcs!
    - **Mechanical Puzzle:** Any projectile or thrown car colliding with an active Phalanx Shard **ricochets off with a golden clang** (`PHALANX BLOCKED!`) — Archon's Eye is physically shielded behind its rotating fortress of 4 orbiting blades!
    - **How You Break the Phalanx (3 Skillful Paths!):**
      1. **Rip & Slam (Signature Claw Mastery):** Time your swoop into the outer edge of the Phalanx -> **GRAB a Phalanx Shard live out of the wall** (tearing open a physical 90° breach in the shield ring!) and **WHIP-THROW the Shard directly through the breach into Archon's exposed Eye** -> **`PHALANX BREACHED!`** (`36 HP` + `2.2s` Eclipse Stagger + remaining Shards fly wide!).
      2. **Thread the Breach:** Once 1–2 Shards are torn out or shattered by heavy tanks, skillfully lob Area 51 tanks/boulders straight through the rotating gap into Archon's Core!
      3. **Reflected Solar Missile / `SOLARIS-0` Beam (Rematch):** Reflecting Archon's homing missiles curves right over the Shards to stagger Archon directly!
    - **Sweeping Solar Lance:** Archon pairs the Phalanx with its iconic **1.10s thin crimson aiming laser -> 1.35s sweeping Turquoise-Gold Solar Lance** (`18 HP`, `0.38s` i-frames, terrain-terminated) — forcing dramatic vertical/horizontal dodging while hunting a Shard grab!
  - **Phase 3 (`30% -> 0%` — `ECLIPSE OVERDRIVE`):**
    - On crossing `30% HP`, Archon's core fractures molten gold (`1.25×` Core Overload damage taken!). Its remaining/reformed Shards **flare blazing gold-crimson and split outward into erratic counter-rotating orbits**, periodically detaching **1 Charged Fracture-Shard** that drifts humming toward the player as a **5.0s Proximity Solar Mine**!
    - **Heroic Climax Loop:** Instead of just running from the Fracture-Shard mines, **SNATCH a glowing Fracture-Shard with your claw before it detonates** and **HURL IT STRAIGHT INTO ARCHON'S EXPOSED CORE** between faster `1.15s` Solar Lance sweeps to finish the Sovereign in a blinding golden eclipse!
- **Strict ASCII HUD & Combat Callouts:**
  - Phase Titles: `ARCHON-ZERO [P1: ORBITAL]` | `ARCHON-ZERO [P2: PHALANX]` | `ARCHON-ZERO [P3: ECLIPSE]`
  - World Callouts: `SHARD RIPPED!` / `PHALANX BREACHED!` / `MONOLITH SHATTER!` / `SOLARIS-0 BLUEPRINT UNLOCKED!`

---

## 3. COHESIVE `SOLARIS-0` REDESIGN (1:1 HANGAR-TO-FLIGHT PARITY + TRUE 2-STATE CLAW)

### 3.1 Solving `v2`'s Continuity Failure
Look at `BOARD_REBORN_ASSETS.png` (bottom row):
- `v2 ship6_hangar_icon.webp` shows an upright shuttle threaded inside a **VERTICAL** golden gyro-ring with three forward crab-tusks.
- `v2 ship6_hull.webp` shows a flat **HORIZONTAL** oval saucer dome with two recessed cyan eyes and a bottom orb.
- **Verdict:** Players buy Ship A in the Hangar and fly Ship B in the sky. Completely unacceptable.

### 3.2 The Unified `SOLARIS-0` Ship Blueprint (100% Identical Across Hangar & Flight)
`SOLARIS-0` must unmistakably look like the **mythic Precursor ancestor of Grabatron's saucer family** (`saucer_00`, `powersaucer_00`, `saucerblack_00`, `upgrades_00`) — NOT an unrelated egg-shuttle, and NOT a black-outlined cartoon!

**Canonical 5-Point Shape Contract (Locked Identically in BOTH `ship6_hull` AND `ship6_hangar_icon`):**
1. **Classic Sleek Saucer Dome Silhouette (2:1 Wide Proportions):** Low-slung aerodynamic curved dome matching `saucerblack_00` / `powersaucer_00`'s iconic broad shoulder line, sculpted from **glossy satin pearl-ivory ceramic plates (`#EAE5D8`) inlaid over dark lacquered obsidian (`#181D28`)** — instant royal contrast against all 5 dark/olive/red/violet/black vanilla saucers!
2. **Floating Horizontal Split Molten-Gold Twin-Crescent Rim:** Two sweeping **burnished molten-gold metallic crescent wing-arcs (`#FFD25A` -> `#B8781C`)** levitating strictly **HORIZONTALLY** along the left and right equator with crisp open air-gaps between the obsidian inner hull and outer gold rim! *(ZERO vertical upright gyro-ring!)*
3. **Signature Grabatron Recessed Neon Visor Slits:** Twin swept **blazing electric-turquoise (`#32F5D0`) recessed energy slits** on the forward upper dome + two smaller turquoise intake vents glowing inside the open gold rim channels (echoing `saucerblack_00`'s famous glowing yellow/red eye slits in Precursor turquoise!).
4. **Compact Ventral Claw-Dock Socket:** Sleek dark-obsidian & turquoise glowing circular docking ring tucked cleanly at exact bottom-center where the chain attaches seamlessly.
5. **Lineless Glossy 2.5D Painterly Finish:** Smooth studio-lit metallic speculars, warm top-left desert sunlight highlights, deep grounded underside shading, **ZERO thick black ink outline**!

### 3.3 Exact 4-Asset Spec for `SOLARIS-0`

| Asset Key | POT Size | Camera & Pose Contract | Rendering / Code Hook |
| :--- | :---: | :--- | :--- |
| **`ship6_hull.webp`** | `512x256` | **Front-symmetric wide (2:1)**, centered hull core, exact elevation & saucer proportion matching `saucerblack_00` / `powersaucer_00`, banks smoothly via `player.fpRot`, `#FF00FF` chroma key. | `ShipBridge.paintCustomShipHull()` |
| **`ship6_hangar_icon.webp`** | `512x512` | **EXACT SAME SHIP** tilted to `upgrades_00`'s exact elevated 3/4 front showcase angle (dome crown + split horizontal gold crescents + twin turquoise visor slits clearly visible from 3/4 top-front!). Generated clean on `#FF00FF` key; `pack_assets.py` adds vanilla `upgrades_00`'s signature subtle **mint-turquoise (`#40F5C8`) outer rim glow**! | `ShipBridge.Ship6TabImage` + `paintShip6HangarPreview()` |
| **`ship6_claw_open.webp`** | `256x256` | **Vertical hanging straight DOWN, JAWS WIDE OPEN (`~115°` spread).** Compact top-center circular obsidian-and-gold chain ring (exact anchor pivot `(128, 34)`), sculpted pearl-ivory & obsidian palm housing a bright hexagonal **turquoise energy crystal**, and twin sweeping **molten-gold & obsidian curved crescent pincers** splayed wide ready to snatch vehicles or boss drones! Lineless glossy 2.5D shading, `#FF00FF` key. | `ShipBridge.paintCustomShipClaw()` when `clawState == 0` (Open) or `3` (Opening) |
| **`ship6_claw_closed.webp`** | `256x256` | **Vertical hanging straight DOWN, JAWS CLAMPED TIGHTLY SHUT (`~28°` inward grip).** **100% IDENTICAL** top chain ring anchor `(128, 34)` and hexagonal turquoise palm center `(128, 108)` so swapping frames produces ZERO positional jitter! Articulated curved molten-gold pincers clamped firmly inward into a locked vise with blazing **electric-turquoise plasma grip inlays** along the inner jaws! Lineless glossy 2.5D shading, `#FF00FF` key. | `ShipBridge.paintCustomShipClaw()` when `clawState == 1` (Closing) or `2` (Closed) |

**Tactile Clamp Animation & Chain-Link Harmony Upgrade in `ShipBridge`:**
- **2-State Claw Swap (`paintCustomShipClaw`):**
  - When `player.clawState == 0` (Open) or `3` (Opening) -> draw `ship6_claw_open` at `1.00×` scale.
  - When `player.clawState == 1` (Closing transition, ~0.12s) -> draw `ship6_claw_closed` with a snappy `1.06×` kinetic impact flare + bright turquoise palm flash!
  - When `player.clawState == 2` (Closed / Holding payload) -> draw `ship6_claw_closed` at `0.98×` scale PLUS a crisp shimmering turquoise-gold plasma clamp arc bridging the closed jaw tips! *(Backwards-safe fallback: if `ship6_claw_closed` is absent, gracefully falls back to `ship6_claw_open`.)*
- **Precursor Chain-Link Color Harmony (Audit Sync `#131`):** `v2` `SOLARIS-0` inherits vanilla Ship 5's black-and-red chain links (`animSetLink = 156`), clashing with its ivory/gold/turquoise hull & claw. In `v3`, tint `SOLARIS-0`'s chain links to warm burnished gold (`0xFFFFDC88`) with subtle turquoise energy pulse nodes at the socket (zero extra texture slot needed!), unifying hull -> chain -> 2-state claw into one cohesive Precursor silhouette!

---

## 4. COHESIVE CHARACTER PORTRAIT DIRECTION (ALL 5 PORTRAITS)

### 4.1 Diagnosing `v2` Portrait Style Fragmentation
In `BOARD_REBORN_ASSETS.png`, the 5 portraits break visual immersion because they belong to four clashing styles:
- `portrait_archon`: Flat, smooth minimalist vector cel-art (looks like a modern UI icon, not a rendered character).
- `portrait_kane` & `portrait_hale`: Heavy dark comic-book ink crosshatching & gritty rough textures.
- `portrait_vance`: Glossy clean cartoon/anime cel-shading with thick outlines.
- `portrait_vex`: Soft muted airbrushed sci-fi concept art.

### 4.2 Unified `v3` Portrait Bible (Matching Grabatron's `title_16b` Dramatic Painted Arcade Style)
Every single portrait (`256x256` square opaque `.webp`, `Q92`) MUST share **one identical painting pipeline**:
- **Medium & Brushwork:** **Stylized semi-realistic painted arcade digital illustration** directly echoing Grabatron's `title_16b` splash art — rich sculpted 3D form, smooth painterly metallic/skin/ceramic gradients, crisp painted rim-light accents (NO heavy pen crosshatching, NO flat vector shapes, NO thick uniform cartoon ink lines!).
- **Shared Composition & Scale:** Tight head-and-shoulders comms bust (`face/mask fills ~58% of frame height`) so eyes/visor/expression read instantly at **`52×52 px`** inside `CommsDialogUI` on mobile!
- **Shared Lighting Rig:** Dramatic two-point sci-fi rim lighting — subtle cool/warm ambient key light on the face + vivid **faction-signature side rim highlight** carving the silhouette cleanly off a soft-focus dark environmental backdrop. **ZERO text, ZERO borders, ZERO UI scanlines.**

| Portrait Key | Character & Framing | Specific `v3` Unification Fix | Faction Rim Color | Backdrop |
| :--- | :--- | :--- | :---: | :--- |
| **`portrait_vex`** | **Archivist Vex** (3/4 left) | **Redesign face & brighten luminance (`lum >= 82`, Audit Sync `#131`)!** Ditch `v2`'s "purple human in Oakley sport shades" look; sculpt a **true seamless Harvester alien cranial visor-helm** fused smoothly across the upper brow (zero human nose/sunglasses!), elongated pale metallic-chitin cheekbones, sleek obsidian collar with luminous cyan conduits, painted in crisp `title_16b` brushwork. | Cold Cyan `#38E8FF` | Dim Harvester bridge with soft-bokeh cyan holo-rings |
| **`portrait_kane`** | **Director Kane** (3/4 right) | **Remove gritty crosshatch ink clutter!** Keep his fierce silver-haired scarred military silhouette, gunmetal tactical greatcoat collar & brass Meridian pin, painted in clean dramatic volumetric arcade brushwork. | Tactical Amber-Red `#FF5533` | Dark subterranean command room, blurred amber monitors |
| **`portrait_vance`** | **Capt. Elena Vance** (3/4 left) | **Upgrade from flat cartoon cel-art** to sculpted painterly semi-realism matching Kane & Hale! Confident fierce test-pilot gaze, brushed titanium & crimson flight helmet with reflective flipped-up amber visor, throat mic. | Cockpit Cobalt `#4DA6FF` + warm gold visor bounce | Dim saucer-interceptor cockpit with soft cobalt HUD glow |
| **`portrait_hale`** | **President Hale** (3/4 right) | **Smooth out muddy crosshatching** into crisp dramatic painted portraiture matching Vance & Kane! Weary steel-willed statesman, swept silver-templed hair, charcoal suit, loosened crimson tie, glowing emerald-gold vault clearance badge. | Bunker Gold `#E8C85A` + faint reactor green edge | Riveted concrete Area 51 vault bulkhead & amber warning lamp |
| **`portrait_archon`** | **Archon-Zero** (dead-center symmetry) | **COMPLETE STYLE OVERHAUL FROM FLAT VECTOR!** Re-paint as a **volumetric sculpted physical artifact**: tactile satin pearl-porcelain & carved dark obsidian monolith mask with recessed bevel shadows, real brushed burnished-gold floating astrolabe rings catching warm metallic specular reflections, and a faceted glowing turquoise crystal ocular prism emitting subtle atmospheric bloom! | Molten Gold `#FFD25A` + Turquoise `#32F5D0` | Deep obsidian starlit Precursor chamber with soft golden circuit bokeh |

---

## 5. STRICT OPENGL ES 1.1 FEASIBILITY, ASSET BUDGET & NATIVE CLAW-GRAB ARCHITECTURE

### 5.1 Master 16-Asset WebP Budget (`<= 16` Hard Limit — 100% Met!)

| # | Asset Key (`assets/reborn/*.webp`) | POT Size | `v3` Action | Est. Packed Size | `RebornGfx` Slot |
| :-: | :--- | :-: | :--- | :-: | :-: |
| 1 | `boss_valkyrie.webp` | `512x256` | **FULL REDESIGN** (Hive-Carrier Mothership) | ~42 KB | `300` |
| 2 | `boss_drone_valkyrie.webp` | `256x256` | **NEW** (Grabbable Wasp Escort Drone) | ~20 KB | `301` |
| 3 | `boss_icarus.webp` | `512x256` | **RESTYLE** (Lineless + Tether Socket Ports) | ~36 KB | `302` |
| 4 | `boss_relay_pod.webp` | `256x256` | **NEW** (Grabbable Aegis Relay Pod) | ~18 KB | `303` |
| 5 | `boss_nightshade.webp` | `512x256` | **REDESIGN** (Strict Side Profile + Reused for Clones!) | ~34 KB | `304` |
| 6 | `boss_archon.webp` | `512x256` | **RESTYLE** (Lineless Sovereign Core) | ~46 KB | `305` |
| 7 | `boss_archon_shard.webp` | `256x256` | **NEW** (Orbiting/Rippable Monolith Shard) | ~19 KB | `306` |
| 8 | `ship6_hull.webp` | `512x256` | **FULL REDESIGN** (1:1 Precursor Saucer Flight Hull) | ~40 KB | `307` |
| 9 | `ship6_hangar_icon.webp` | `512x512` | **FULL REDESIGN** (1:1 Matching 3/4 Hangar Icon) | ~58 KB | `308` |
| 10 | `ship6_claw_open.webp` | `256x256` | **REDESIGN** (Open Pincers State — replaces `ship6_claw`) | ~18 KB | `309` |
| 11 | `ship6_claw_closed.webp` | `256x256` | **NEW** (Clamped Shut Pincers State) | ~17 KB | `310` |
| 12 | `portrait_vex.webp` | `256x256` | **UNIFY STYLE** (`title_16b` painted arcade) | ~22 KB | `311` |
| 13 | `portrait_kane.webp` | `256x256` | **UNIFY STYLE** (`title_16b` painted arcade) | ~23 KB | `312` |
| 14 | `portrait_vance.webp` | `256x256` | **UNIFY STYLE** (`title_16b` painted arcade) | ~23 KB | `313` |
| 15 | `portrait_hale.webp` | `256x256` | **UNIFY STYLE** (`title_16b` painted arcade) | ~22 KB | `314` |
| 16 | `portrait_archon.webp` | `256x256` | **REDESIGN / UNIFY** (Volumetric Porcelain-Gold Bust) | ~24 KB | `315` |
| | **TOTAL (`16 / 16` ASSETS)** | **100% POT** | **4 New Interactive Gameplay Assets + 100% Unified Style** | **~462 KB** (`0.45 MB`) | **16 / 201 slots (`8%`)** |

- **APK Headroom:** Current `v2` APK is **`37.76 MiB`** with `347.8 KiB` of Reborn WebPs. `v3` adds only **`~115–150 KiB`** net (`~462–500 KiB` total) -> final APK stays **`~37.9 MiB`**, over **12 MiB below Telegram's 50 MB cap!**
- **Zero Texture Waste:** `NIGHTSHADE-9`'s 2 Holographic Mirror-Clones use `0` additional texture slots by tinting/glitch-striping `boss_nightshade.webp` directly in `RebornGfx`!

### 5.2 Bytecode-Verified Engineering Architecture: Grabbing & Whip-Throwing Boss Satellites (`ObjPlayer` + `RebornBosses`)

> **Why naive solutions fail:** If boss drones are pure structs disconnected from `ObjPlayer.grabbedObj`, then grabbing a drone will NOT close the claw (`clawState`), will NOT engage chain pendulum physics, and will BREAK `RebornGamepad`'s whip-slingshot (which inspects `player.grabbedObj`). Conversely, subclassing `GameObj` requires fragile smali patches to `World.allocateGameObj` and `savegame.bin`.

**THE `v3` SOLUTION — "HYBRID STRUCT + SHADOW GRABBABLE `ObjInteractive` HANDOFF" (100% Bytecode-Verified!):**

Direct verification of decompiled `World.java:180`, `MissionManager.java:404`, `ObjPlayer.java:949-1200`, and `BossBridge.java:214-245` confirms three golden engine properties:
1. `World.java:180`: `if (!obj.deleted && !obj.hidden)` — setting **`proxy.hidden = true`** completely suppresses the vanilla crate sprite while **keeping 100% of physics, collisions, claw grab, touch swipe-fling, and `RebornGamepad` whip-slingshot alive!**
2. `MissionManager.java:404`: `if (!obj.deleted && !obj.hidden && ...)` — a hidden proxy **NEVER** interferes with vanilla MissionManager crate/destroy tracking!
3. `BossBridge.spawnOrdnancePod()` already safely allocates `ObjInteractive(eTypeA51Crate)` from Grabatron's always-loaded `common4444.is` pool in mid-air with zero smali edits!

**Zero-Allocation Data Model inside `RebornBosses.java`:**
```java
// Zero per-frame heap allocations! All satellite states in flat static arrays:
private static final int MAX_SATELLITES = 4; // 3-4 Valkyrie Drones, 2-3 Icarus Pods, 4 Archon Shards
// States: 0=DEAD, 1=ORBIT, 2=DIVE_OR_MINE, 3=STUNNED, 4=GRABBED, 5=THROWN
private static final int[] satState = new int[MAX_SATELLITES];
private static final int[] satX = new int[MAX_SATELLITES];
private static final int[] satY = new int[MAX_SATELLITES];
private static final int[] satVx = new int[MAX_SATELLITES];
private static final int[] satVy = new int[MAX_SATELLITES];
private static final int[] satRot = new int[MAX_SATELLITES];
private static final int[] satOrbitAngle = new int[MAX_SATELLITES];
private static final int[] satTimer = new int[MAX_SATELLITES];        // attack / stun / fuse / respawn timer
private static final int[] satHp = new int[MAX_SATELLITES];           // for direct vehicle-slam knockout
private static final GameObj[] satProxy = new GameObj[MAX_SATELLITES]; // null unless GRABBED or THROWN!

// Zero-texture Holographic Mirror-Clones for NIGHTSHADE-9:
private static final int MAX_MIRAGES = 2;
private static final boolean[] mirageActive = new boolean[MAX_MIRAGES];
private static final int[] mirageX = new int[MAX_MIRAGES];
private static final int[] mirageY = new int[MAX_MIRAGES];
private static final int[] mirageTargetX = new int[MAX_MIRAGES];
private static final int[] mirageTargetY = new int[MAX_MIRAGES];
private static final int[] mirageGlitchTimer = new int[MAX_MIRAGES];
```

**Exact 5-Step Grab-to-Overload Lifecycle:**
1. **`STATE_ORBIT` / `STATE_DIVE` / `STATE_STUNNED` (`satProxy[i] == null`):**
   - `RebornBosses` smoothly steps `(satX[i], satY[i])` along parametric open-sky orbits (terrain-clamped via `BossBridge.isPointInSolidTerrain`), updates drone fire / relay tether / shard phalanx blocking, and renders the crisp HD WebP (`boss_drone_valkyrie` / `boss_relay_pod` / `boss_archon_shard`) in `RebornBosses.paintWorld()`.
   - If the player throws or slams a vanilla car/tank into a satellite (`dist <= satRadius + objR`), the satellite either enters **`STATE_STUNNED`** (easier grab target, tethers snapped!) or detonates if hit by a heavy tank (`>= 3.0` mass).
2. **Instant Mid-Air Claw Catch (`STATE_ORBIT/DIVE/STUNNED` -> `STATE_GRABBED`):**
   - Every frame in `RebornBosses.updateSatellites()`, when `player.grabbedObj == null && (player.chainState == 1 || player.chainState == 2) && player.clawState == 0 && player.fpGrabLockTimer <= 0`:
   - Check `dist(player.fpPosClawGrab, satPos) <= RebornShipSystems.getClawGrabRadius(131072) + SAT_GRAB_MAGNET_BONUS` (`~3.8m–4.5m` generous arcade grab feel!).
   - On match:
     - Call `BossBridge.spawnSatelliteProxy(satX[i], satY[i], satMass)` -> allocates `ObjInteractive(eTypeA51Crate)`, sets **`proxy.hidden = true`**, `proxy.fpMass = 131072` (`2.0` medium-heavy crisp throw weight), `proxy.numHitsToDestroy = 99` (never breaks prematurely in claw!), `proxy.canRotate = true`.
     - Call `BossBridge.attachSatelliteToPlayerClaw(player, proxy)` -> executes `ObjPlayer`'s exact native grab assignment (`player.grabbedObj = proxy`, `proxy.grabbed = true`, `proxy.setAIState(4)`, `player.clawState = 1`, plays metal clamp SFX `31`, notifies `RebornShipSystems.onClawGrab(proxy)`!).
     - Immediately snaps Icarus's tether or tears open Archon's Phalanx breach + pops `DRONE CAPTURED!` / `TETHER SNAPPED!` / `SHARD RIPPED!` callout!
     - **`SOLARIS-0` automatically switches from `ship6_claw_open` -> `ship6_claw_closed`**, and **100% of Touch Swipe-Fling AND `RebornGamepad` Whip-Slingshot work natively!**
3. **Carried Struggle State (`STATE_GRABBED`):**
   - Sync `satX[i] = proxy.fpPos[0]`, `satY[i] = proxy.fpPos[1]`, `satRot[i] = proxy.fpRot`.
   - `RebornBosses.paintWorld()` draws the HD satellite sprite directly at `proxy.fpPos` with frantic electric struggle sparks + crackling overload ring!
   - Safety timer (`6.0s` max hold): if held too long, the overloaded Drone/Pod bursts safely away from the claw (`player.forceDrop = true`), encouraging aggressive whip-throws!
4. **Whip-Throw & Arcade Homing Assist (`STATE_GRABBED` -> `STATE_THROWN`):**
   - The frame `player.grabbedObj != proxy`, transition `satState[i] = STATE_THROWN` (`satTimer[i] = 262144` = `4.0s` flight fuse).
   - If the player launched it at `>= 10 m/s` within a `35°` cone of the Boss, apply a subtle **`12°/s` magnetic curve assist** toward `bossPos` so aerial throws feel **effortlessly heroic on both touchscreens and controllers**!
   - `RebornBosses.paintWorld()` renders the spinning HD satellite sprite + blazing plasma-comet trail right on `proxy.fpPos`.
5. **Boss Impact & Leak-Free Cleanup (`STATE_THROWN` -> `STATE_DEAD`):**
   - On `isCircleIntersectingBossEllipse(proxy.fpPos, SAT_HIT_RADIUS)`:
     - Triggers signature boss damage (`32 / 34 / 36 HP`), instant defense shatter, `2.0s–2.2s` stagger, shockwave burst (`Effects 37 + 38 + 2`), screen shake, and **`HIVE OVERLOAD!` / `AEGIS SHATTERED!` / `MONOLITH SHATTER!`** callout!
     - Immediately calls `proxy.requestDelete()`, clears `satProxy[i] = null`, sets `satState[i] = STATE_DEAD`, and starts fair respawn cooldown (`7.5s` Valkyrie / `6.5s` post-expose Icarus / Phase-transition Archon).
   - On ground collision / timeout / boss death / `saveRunState()`: cleanly calls `proxy.requestDelete()` and nulls `satProxy[i]` — **zero dangling `GameObj` refs on Continue Game!**

### 5.3 OpenGL ES 1.1 Draw-Pool Headroom Proof (Zero Black Squares)
All visuals render exclusively through `RebornGfx.drawSprite(...)` (bound `SimpleGLRenderer.textureCache[300..315]`) and native `fgolGraphics` batched primitives:

| OpenGL ES 1.1 Draw Pool | Engine Hard Limit | `v3` Worst-Case Active Boss Peak (Archon P2 / Icarus P2) | Pool Utilization |
| :--- | :---: | :--- | :---: |
| **`SpriteEx` Quads** | `2048` | `1` Boss + `1` Flash + `4` Satellites (or `2` Mirage Clones) + `2` Solaris Hull/Claw = **`8–10` quads** | **`< 0.5%`** |
| **`Line2D` Segments** | `1024` | `3` Icarus Tethers (`3 × 6 segs × 2 layers = 36`) + `2` Aura Rings (`28`) + Telegraph/Beam (`22`) + Mirage Glitch Scanlines (`12`) = **`~98` lines max** | **`9.6%`** (`<< 50%` budget!) |
| **`Triangle2D` / Rects** | `1024` | Boss HUD panel + bevel accents + callout backs = **`~18` rects** | **`1.8%`** |
| **Texture Cache Slots** | `201` (`300..500`) | `16` packed POT WebPs (`~462 KB`) | **`8.0%`** |

---

## 6. STORY SCRIPT & TUTORIAL CALLOUT DELTAS (STRICT BITMAP-FONT ASCII)

Every line below strictly obeys Grabatron's universal BitmapFont ASCII contract (`<= 58 chars/line`, uppercase only, zero `| " \ ~ ^ { }`) so `CampaignManager` / `STORY_SCRIPT.md` naturally teaches players each boss's interactive claw hook during combat:

```yaml
# Boss 0 (Ch.2) — HIVE-CARRIER VALKYRIE
CH2_BOSS_SPAWN:
  line1: HIVE-CARRIER VALKYRIE DEPLOYED! ESCORT DRONES LIVE!
  line2: SNATCH ITS DRONES AND HURL THEM INTO THE BELLY BAY!
CH2_BOSS_HALF:
  line1: HIVE CORE DAMAGED - CARRIER ENTERING HIVE SURGE!
  line2: CATCH DIVING WASP-DRONES TO CRACK ITS DORSAL ARMOR!

# Boss 1 (Ch.3) — PROJECT ICARUS + RELAY PODS
CH3_BOSS_SPAWN:
  line1: RADAR IS DOWN. FINE - RELAY PODS, LOCK AEGIS GRID!
  line2: SNAP MY TETHER PODS IF YOUR CLAW CAN REACH THEM!
CH3_BOSS_HALF:
  line1: AEGIS TRIAD ONLINE! SURPRISED BY HUMAN REVERSE TECH?
  line2: WE DUG UP AN ANCIENT SHIP UNDER AREA 51 40 YEARS AGO!

# Boss 2 (Ch.4) — NIGHTSHADE-9 PRISM MIRAGE
CH4_BOSS_SPAWN:
  line1: NIGHTSHADE-9 ENGAGED! PRISM MIRAGE LOCKED ON TARGET!
  line2: WATCH FOR THE CRIMSON FLARE - OR SMASH ITS DECOYS!
CH4_BOSS_HALF:
  line1: VANCE ON BACKUP COMMS! ITS CLONES ARE HOLOGRAMS!
  line2: SLAM CARS THROUGH DECOYS TO SHOCK THE REAL CRAFT!

# Boss 3 (Ch.6) — ARCHON-ZERO + SOLAR-MONOLITH SHARDS
CH6_BOSS_SPAWN:
  line1: NO ARMADA MASTER. NO HUMAN CAGE. FOUR SHARDS AWAKE.
  line2: RIP MY MONOLITHS FROM ORBIT AND CLAIM MY BLUEPRINT!
CH6_BOSS_P2:
  line1: SOLAR PHALANX LOCKED! SURRENDER THE CORE, ROGUE SCOUT!
  line2: TEAR A SHARD FROM ITS SHIELD WALL TO EXPOSE THE EYE!
CH6_BOSS_P3:
  line1: MONOLITHS FRACTURING! CATCH THE SOLAR SHARDS IN AIR!
  line2: SHATTER MY ECLIPSE CORE AND BREAK YOUR CHAINS FOREVER!
```

---

## 7. DESIGN TEAM HANDOFF & COORDINATION MATRIX

- **For `@art-critic` (`V3_ART_AUDIT.md`):**
  - Confirms `REDESIGN` on `boss_valkyrie` (Mothership overhaul), `ship6_hull` + `ship6_hangar_icon` (1:1 unified Precursor saucer), `ship6_claw` -> `ship6_claw_open` + `ship6_claw_closed`, `boss_nightshade` (strict flat 2D side profile), and `portrait_archon` (volumetric sculptural repaint); `RESTYLE` to lineless painterly 2.5D on `boss_icarus`, `boss_archon`, and the 4 remaining portraits; plus `3` brand-new interactive companion sprites (`boss_drone_valkyrie`, `boss_relay_pod`, `boss_archon_shard`).
- **For `@vfx-polisher` (`V3_VFX_AND_SPRITE_POLISH.md`):**
  - Please anchor the `image-generator` Prompt Bible to **16 exact POT WebPs** listed in Section 5.1 (**lineless glossy 2.5D painterly shading**, ZERO thick black outlines, exact `upgrades_00` 3/4 angle + programmatic mint-turquoise glow on `ship6_hangar_icon.webp`).
  - Please spec the procedural OpenGL ES 1.1 VFX layers that bring these concepts to life:
    1. **Valkyrie:** Glowing amber belly-bay hatch flare on drone launch + frantic yellow-blue sparks on captured drones + fiery orange-cyan `HIVE OVERLOAD!` burst.
    2. **Icarus:** Segmented jagged crackling cyan-gold plasma tether beams connecting each live `boss_relay_pod` to Icarus's 3 rim ports + whip-snap spark dissipation when grabbed!
    3. **Nightshade:** Translucent cyan-violet hologram tint + `3` horizontal glitch scanlines on Mirror-Clones + unmistakable crimson thermal flare on the real craft + electric cyan feedback arc from shattered decoy -> real craft!
    4. **Archon:** Golden harmonic arc links between adjacent Phalanx Shards in P2 + molten-crimson proximity pulse rings on Fracture-Shards in P3 + upgraded multi-layer Solar Lance!
    5. **`SOLARIS-0`:** 2-state claw clamp swap (`ship6_claw_open` / `ship6_claw_closed`) + golden-turquoise clamp impact arc!
- **For `@playtester-hardcore` & `@playtester-progress`:**
  - All 4 boss multi-part mechanics raise the skill ceiling dramatically (impossible to brainlessly kite or spam modules!) and naturally scale with ship claw upgrades (longer chain reach on `HORNET` / wider grab radius on `TALONATOR` / faster snap on `SCOUT` / auto-parry on `SOLARIS-0` feel awesome when snagging drones, relay pods, and orbiting monolith shards!).
