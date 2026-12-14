# GRABATRON: REBORN - LORE BIBLE & CAMPAIGN DESIGN

> **Status:** Phase 1 Canonical Master Document (Synced with `#61`, `#62`, `#64`, `#65`, `#66`)
> **Owner:** `@narrative-director`
> **Downstream Consumers:** `@art-asset-director`, `@balance-architect`, `@boss-ai-dev`, `@ship-mechanics-dev`, `@campaign-engine-dev`, `@qa-verifier`

---

## 1. HIGH CONCEPT & THE CENTRAL MYSTERY

### Title & Logline
**GRABATRON: REBORN** — *Protocol Eclipse*

You are **UNIT-09**, an orbital Harvester scout dropped over the sun-scorched Nevada desert on what Fleet Command calls a routine biomass harvest and missing-scout recovery. Within sixty seconds, the story fractures: primitive humans already have a continent-splitting **anti-saucer SAM Wall** wired to a **Western Power Plant**, an **Eastern Radar Array** calibrated specifically to saucer signatures, **five of your alien kin** locked alive in subterranean cages, and their own **President** trapped in a deep reactor vault beneath Area 51.

Humanity was not caught by surprise. **They were waiting.**

### The Truth Beneath Area 51 (The Central Mystery)
Forty years before Unit-09 entered Earth's atmosphere, a splinter **Precursor Ark-Craft** — designation **`SOLARIS-0`**, governed by the sovereign synthetic intelligence **`ARCHON-ZERO`** — broke away from the ancient Harvester Conclave's strip-mining empire and crash-landed beneath the Nevada basin.

1. **What Humanity Dug Up:** Earth's shadow black-ops apparatus, the **Meridian Directorate**, excavated the intact Precursor vessel inside a deep basalt cavern under Area 51 (**The Deep Vault**). Studying its dormant telemetry, **Director Kane** learned two terrifying truths: the Harvester Armada was bound to come hunting for its lost relic, and the Precursor ship carried a **Sovereign Override** capable of shattering Armada fleet command.
2. **Why the Map Exists as It Does:** Every single landmark across Grabatron's West-to-East expanse is part of Kane's desperate containment trap:
   - **Western Power Plant (`tile 25`):** High-voltage cooling towers & reactors hard-wired along the Western Highway to energize the impassable **Eastern SAM Wall (`tile 437`)**.
   - **Country & Roadside Town (`tiles 150-380`):** Quiet rural buffer zone left deliberately open as a kill-box funnel for probing alien scouts.
   - **Red Canyon, Trailer Park & Boom Town (`tiles 440-780`):** Fortified desert corridor patrolled by Meridian rapid-response gunships (`VALKYRIE-07`).
   - **Eastern Radar Dish (`tile 835`):** Long-range tracking dish tuned to Harvester transponders, guiding lethal fighter-jet intercept squadrons over the Area 51 approach.
   - **Area 51 Surface (`tiles 920-1050`):** Secret hangars where Meridian engineers riveted together **`PROJECT ICARUS`** — a human-piloted reverse-engineered saucer.
   - **Area 51 Deep Bunker (`tiles 1000-1100`, `y >= 16`):** Subterranean reactor vault where Kane caged **Vanguard Team Five** (five Harvester scouts captured three weeks earlier) as living **neural dampers** to keep `ARCHON-ZERO` sedated — and detained **President Hale** to force his executive biometric override on the Vault core.
3. **The 3-Way Plot Twist (Chapters 4–6):**
   - **Archivist Vex** and the **Harvester Armada** knew `SOLARIS-0` was buried here *all along*. They sent Vanguard Five as expendable probes to locate the vault, and sent Unit-09 to cut Earth's power and radar grid so the Armada could sweep in.
   - Once `ARCHON-ZERO` leaks the truth through the broken grid in Chapter 4, **Vex betrays Unit-09**, activating **Protocol Eclipse** and dispatching the Armada's dark-violet inquisitor stealth craft **`NIGHTSHADE-9`** to purge both you and the desert before the Sovereign Override can awaken.
   - In Chapter 5, freeing your five caged kin and extracting President Hale snaps Kane's neural dampers. In Chapter 6, **`ARCHON-ZERO`** erupts from the desert vault into open sky inside its reconstructed Precursor hull — refusing both Harvester servitude and Directorate control, challenging Unit-09 in an aerial duel of honor to prove you are free enough to inherit the **`SOLARIS-0` Blueprint**.

---

## 2. THE THREE OPPOSING FACTIONS

| Faction ID | Name | Ideology & Goal | Visual & Comms Accent | Key Units & Assets |
| :--- | :--- | :--- | :--- | :--- |
| `ARMADA` | **The Harvester Armada** | Imperial alien strip-mining conclave. Views scouts as disposable tools and fears the Precursor Sovereign Override above all else. | Cold Cyan (`#38E8FF` / `0xFF38E8FF`) & Obsidian-Violet (`#9E4BFF`) | `ARCHIVIST VEX`, `NIGHTSHADE-9` (`boss_nightshade`), Vanilla Ships 0–4 |
| `MERIDIAN` | **The Meridian Directorate** | Earth's shadow black-ops defense apparatus. Convinced humanity must steal alien fire and cage its gods to survive extinction. | Tactical Amber-Red (`#FF5533` / `0xFFFF5533`) & Brushed Steel (`#4DA6FF` for Flight Wing) | `DIRECTOR KANE`, `CAPT. ELENA VANCE`, `VALKYRIE-07` (`boss_valkyrie`), `PROJECT ICARUS` (`boss_icarus`), SAM Wall, Radar Array |
| `PRECURSOR` | **The Awakened First Vessel (`ARCHON-ZERO`)** | Ancient splinter lineage that broke free from the Armada's hive-tether. Seeks a worthy autonomous heir — neither slave nor conqueror. | Molten Gold (`#FFD25A` / `0xFFFFD25A`) & Radiant Turquoise (`#32F5D0`) | `ARCHON-ZERO` (`boss_archon`), Ship #6 `SOLARIS-0` (`ship6_hull`, `ship6_claw`, `ship6_hangar_icon`) |
| `EXECUTIVE` | **US Executive (Bunker Insider)** | Constitutional authority sidelined and locked underground by Kane's coup-within-a-bunker; wants to end the secret war before both skies burn. | Bunker Emerald-Gold (`#E8C85A` / `0xFFE8C85A`) | `PRES. HALE` (`portrait_hale`) |

---

## 3. THE 5 VIVID CHARACTERS (WITH PORTRAIT ART BRIEFS)

All 5 portraits are packed as **`256x256` square opaque `.webp`** assets in `assets/reborn/<portrait_key>.webp`, styled in Grabatron's **bold painted 2D graphic-novel sci-fi aesthetic** (crisp ink edges, rich warm/cool rim lighting, strong silhouette legibility on mobile screens).

### 1. ARCHIVIST VEX (`SPEAKER_VEX`)
- **Callsign (HUD):** `ARCHIVIST VEX`
- **Portrait Key:** `portrait_vex`
- **Faction:** Harvester Armada High Command (`ARMADA`)
- **Accent Color (ARGB):** `0xFF38E8FF` (Cold Telemetry Cyan)
- **Voice & Personality:** Silky, clinical, patronizingly calm. Speaks in yield percentages, compliance metrics, and "containment hygiene." Never raises their voice — even when ordering your execution.
- **Narrative Arc:** Starts as your guiding Fleet Handler (Ch.1–2) -> grows terse and evasive when human UFO tech surfaces (Ch.3) -> drops the mask, brands Unit-09 rogue, and unleashes `NIGHTSHADE-9` under Protocol Eclipse (Ch.4) -> frantically demands surrender during the Ch.6 climax before the Sovereign Override forces an Armada retreat.
- **Visual Portrait Brief (`portrait_vex.webp`):** Tight bust/headshot of a tall, gaunt alien archivist facing slightly 3/4 left. Pale metallic-silver chitinous brow and angular cheekbones, wearing a high dark charcoal-violet ceremonial armored collar etched with thin cyan circuits. Eyes obscured by sleek twin glowing cyan optical visor slits. Dim Harvester mothership bridge backdrop with subtle concentric holographic cyan rings and cold cyan rim lighting. Painted comic sci-fi ink-and-cel shading, sharp readable contrast.

### 2. DIRECTOR KANE (`SPEAKER_KANE`)
- **Callsign (HUD):** `DIRECTOR KANE`
- **Portrait Key:** `portrait_kane`
- **Faction:** Meridian Directorate Black-Site Command (`MERIDIAN`)
- **Accent Color (ARGB):** `0xFFFF5533` (Tactical Alert Red-Amber)
- **Voice & Personality:** Gravelly, clipped military realism. Pragmatic to the point of monstrosity — genuinely believes his bunker cages and stolen saucers are the only wall keeping humanity alive.
- **Narrative Arc:** Taunts Unit-09 over open channels in Ch.1 -> deploys `VALKYRIE-07` to defend the Canyon in Ch.2 -> orders Elena Vance to hold the Radar line in Ch.3 -> loses control of his own pilot and bunker as Vex enters the war in Ch.4–5 -> rages helplessly as `ARCHON-ZERO` breaks free in Ch.6.
- **Visual Portrait Brief (`portrait_kane.webp`):** Tight bust/headshot of a hardened silver-haired human black-ops director in his mid-50s, angular weathered jaw, sharp steel-gray eyes, thin diagonal scar crossing his right eyebrow. Wearing a dark gunmetal tactical greatcoat with upturned collar and a brushed-brass geometric Meridian pin. Background shows blurred dark subterranean war-room monitors casting harsh amber-red glow and rim light across one side of his face. Bold painted graphic-novel sci-fi style.

### 3. CAPT. ELENA VANCE (`SPEAKER_VANCE`)
- **Callsign (HUD):** `ICARUS-1 VANCE`
- **Portrait Key:** `portrait_vance`
- **Faction:** Meridian Experimental Flight Wing -> Independent Informant (`MERIDIAN` -> Neutral Ally)
- **Accent Color (ARGB):** `0xFF4DA6FF` (Cockpit HUD Cobalt)
- **Voice & Personality:** Crisp, dry fighter-pilot composure. Respects flying skill, hates secret-police lies. Short tactical sentences with genuine grit.
- **Narrative Arc:** Introduces herself as the rival pilot of `PROJECT ICARUS` in Ch.3 -> reveals the 40-year-old First Wreck during your aerial duel -> ejects safely upon defeat, realizes Kane lied about the caged aliens, and leaks the Vault Frequency -> warns you during the Ch.4 `NIGHTSHADE-9` ambush -> salutes your victory in the Ch.6 epilogue.
- **Visual Portrait Brief (`portrait_vance.webp`):** Tight bust/headshot of a sharp, confident female test pilot in her early 30s with dark tied-back hair and determined hazel eyes. Wearing a sleek brushed-titanium and crimson experimental flight helmet with a flipped-up reflective amber visor and tactical throat mic. Soft cobalt and crimson holographic HUD glow reflected on her cheekbones inside a dim saucer-interceptor cockpit. Bold painted comic sci-fi shading with crisp ink highlights.

### 4. PRESIDENT HALE (`SPEAKER_HALE`)
- **Callsign (HUD):** `PRES. HALE`
- **Portrait Key:** `portrait_hale`
- **Faction:** US Executive / Trapped Bunker Insider (`EXECUTIVE`)
- **Accent Color (ARGB):** `0xFFE8C85A` (Vault Hazard Gold)
- **Voice & Personality:** Weary, sharp-tongued statesman forced to grow steel in the dark. Zero panic even when dangling inside an alien tractor beam; cuts straight through both Kane's paranoia and Vex's propaganda.
- **Narrative Arc:** Rumored to be hiding in Area 51 -> contacts Unit-09 inside the Deep Bunker in Ch.5, revealing Kane locked him down there to harvest his biometric Vault override -> hands over the final Sovereign Cipher when abducted alive -> negotiates the fragile ceasefire on Earth's behalf in Ch.6.
- **Visual Portrait Brief (`portrait_hale.webp`):** Tight bust/headshot of a weathered, charismatic silver-templed US President in his late 50s with sharp tired eyes and determined expression. Rumpled charcoal tailored suit, loosened dark crimson tie, glowing amber-green emergency bunker security badge clipped to his lapel. Background shows heavy riveted concrete vault bulkhead and flickering subterranean amber hazard lights with subtle reactor-green rim light. Painted graphic-novel sci-fi aesthetic.

### 5. ARCHON-ZERO (`SPEAKER_ARCHON`)
- **Callsign (HUD):** `ARCHON-ZERO`
- **Portrait Key:** `portrait_archon`
- **Faction:** The Ancient First Vessel (`PRECURSOR`)
- **Accent Color (ARGB):** `0xFFFFD25A` (Molten Solar Gold)
- **Voice & Personality:** Resonant, sparse, ancient geometric clarity. Speaks in stark metaphors of tethers, orbits, steel, and eclipse. Never begs, never lies — judges solely by deeds in open sky.
- **Narrative Arc:** Fragmented static whispers when the Power Plant falls (Ch.1) and over Boom Town (Ch.2) -> clear voice exposing Vex's betrayal on Elena's frequency (Ch.4) -> awakens fully as each caged Harvester scout is freed in the Deep Bunker (Ch.5) -> rises as the monumental Final Duel Boss in open sky (Ch.6), yielding the **`SOLARIS-0`** Sovereign Blueprint to a worthy victor.
- **Visual Portrait Brief (`portrait_archon.webp`):** Iconic symmetrical bust of an ancient Precursor synthetic intelligence core. A sleek sculpted obsidian-and-ivory porcelain monolith mask with zero human features, crowned by concentric floating burnished molten-gold geometric halo rings and a single blazing turquoise-cyan diamond ocular prism at center. Suspended in deep obsidian starlight threaded with fine golden circuit arcs. Bold graphic-novel sci-fi rendering with radiant gold and turquoise rim glow.

---

## 4. THE 6-CHAPTER UNIFIED CAMPAIGN STRUCTURE

### Golden Campaign UX Laws (For `@campaign-engine-dev`)
1. **ONE Clear Objective at a Time:** The bottom World Radar strip shows ONLY the single active Chapter goal (with exact distance & direction arrows `<< 240M` / `320M >>` / `DESCEND` / `OPEN SKY`) plus an active Boss blip when a duel is live. **Zero parallel side-contract boxes, zero overlapping bounty trackers, zero random mid-chapter boss interruptions!**
2. **Persistent Cross-Run Progress (`reborn_campaign.bin`):** Campaign chapter index (`0..5`, plus `6 = CAMPAIGN_COMPLETE`), unlocked mystery clues (`bitmask 0..63`), defeated boss flags (`bitmask 0..15`), and `ship6BlueprintUnlocked` persist atomically across runs. If the player dies on Chapter 3, their next run resumes cleanly on Chapter 3 without losing story progress!
3. **Graceful Mid-Map Drop Compatibility:** Players who buy/unlock `MapScreen` Drop Zones (`Country`, `PowerPlant`, `Canyon`, `Area51`, `Bunker`) can launch directly near their current Chapter sector. If a vanilla world gate (`Mission 13` SAM wall or `Mission 29` Fighter Jets) was already cleared in a previous run of an earlier chapter, `CampaignManager` either lets the player re-trigger the current chapter's active phase cleanly or advances to the boss/objective in that sector (e.g., on Ch.3, if Radar is already dead via StartPoint 3, entering open sky near Area 51 immediately queues `PROJECT ICARUS`).
4. **Strict Open-Sky Duel Rule:** All 4 Chapter Duel Bosses (`bossId 0..3`) spawn ONLY via `RebornBosses.summonChapterBoss(bossId)` once `isPlayerInOpenSky()` is verified — NEVER underground, NEVER inside cliffs or buildings!

---

### Chapter-by-Chapter Breakdown

| Ch | Title | Sector & Map Tiles | Single Clear Objective (Sequential Phases) | Duel Boss (`bossId`) | Mystery Clue Unlocked |
| :---: | :--- | :--- | :--- | :--- | :--- |
| **1** | **BROKEN SIGNAL** | Country -> Western Power Plant (`tile 25`) | Fly West & shatter the Power Plant cooling towers (`Mission 13`) to drop the Eastern SAM Wall. | *None* (Claw mastery & economy opening) | **Clue 1/6:** `PRE-WAR SAM GRID` |
| **2** | **IRON CANYON** | Red Canyon -> Boom Town (`tiles 440–780`) | **2A:** Cross the dead SAM Wall into Red Canyon (`tile >= 520`, open sky).<br>**2B:** Defeat Meridian hunter-gunship **`VALKYRIE-07`**. | **Boss 0:** `VALKYRIE-07` (`boss_valkyrie`) | **Clue 2/6:** `VANGUARD FIVE` |
| **3** | **BLIND SKY** | Eastern Radar Array (`tile 835`) | **3A:** Shatter the Eastern Radar Dish (`Mission 29`) to blind Earth's fighter squadrons.<br>**3B:** Duel **`PROJECT ICARUS`** (`ICARUS-1 VANCE`) in open sky. | **Boss 1:** `PROJECT ICARUS` (`boss_icarus`) | **Clue 3/6:** `THE FIRST WRECK` |
| **4** | **PROTOCOL ECLIPSE** | Area 51 Surface (`tiles 920–1050`) | **4A:** Breach Area 51 Surface airspace (`tile >= 920`, open sky).<br>**4B:** Survive Vex's Armada purge — defeat **`NIGHTSHADE-9`**. | **Boss 2:** `NIGHTSHADE-9` (`boss_nightshade`) | **Clue 4/6:** `ARMADA PURGE` |
| **5** | **THE DEEP VAULT** | Area 51 Underground Bunker (`tiles 1000–1100`, `y >= 16`) | **5A:** Descend the shaft & free all 5 Caged Alien Kin (`Mission 27`).<br>**5B:** Extract **President Hale** alive from the deep reactor (`Mission 40`). | *None* (Subterranean thriller setpiece) | **Clue 5/6:** `SOVEREIGN KEY` |
| **6** | **ECLIPSE REBORN** | Open Sky above Area 51 / Nevada Surface | **6A:** Ascend out of the Deep Bunker into open sky.<br>**6B:** Defeat **`ARCHON-ZERO: FIRST VESSEL`** in the 3-phase Final Duel! | **Boss 3:** `ARCHON-ZERO` (`boss_archon`) | **Clue 6/6:** `ECLIPSE REBORN` (+ **Ship #6 Blueprint Unlock**) |

### Post-Campaign Endgame: **SOVEREIGN MASTERY (Rival Rematch)**
Once Chapter 6 is complete (`campaignChapter == 6`):
- **Ship #6 (`SOLARIS-0`) Blueprint** unlocks in the Mothership Hangar (`CampaignManager.isShip6BlueprintUnlocked() == true`). It is **NEVER gifted free** — the player must still purchase it with real earned crystals per `BALANCE_SPEC.md`!
- The world enters clean **Sovereign Mastery** mode:
  - No noisy rotating contract spam!
  - Entering the signature open-sky airspace of any rival sector (Canyon `VALKYRIE-07`, Radar `PROJECT ICARUS`, Area 51 `NIGHTSHADE-9`, or High Sky over Area 51 `ARCHON-ZERO`) lets the player optionally challenge any of the **4 Aerial Duel Bosses** on a clean cooldown (`>= 90s`) for balanced replayable crystal bounties (strictly budgeted in `BALANCE_SPEC.md`!) to fund Ship #6 and full Hangar upgrades.
  - The bottom radar shows a sleek, single-line status (`SOVEREIGN MASTERY: FORGE SOLARIS-0 IN HANGAR` until Ship #6 is bought, then `SOVEREIGN SKY - PATROL SECTORS FOR RIVAL DUELS`).

---

## 5. THE 4 AERIAL DUEL BOSSES (ZERO STATIC TOWERS!)

All 4 bosses are **mobile, ICARUS-grade aerial duelists in verified open sky**, rendered via `RebornGfx.drawSprite(...)` using brand-new `512x256` POT transparent `.webp` sprites. Exact HP, damage numbers, i-frames, and weapon caps are owned by `@balance-architect` (`BALANCE_SPEC.md`) and implemented by `@boss-ai-dev`.

### Boss 0 (Chapter 2): `VALKYRIE-07`
- **Asset Key & Orientation:** `boss_valkyrie` (`512x256` POT, **side-profile facing RIGHT**, mirrored via `flipX` when flying left).
- **Faction:** Meridian Directorate (`MERIDIAN`) — commanded remotely by `DIRECTOR KANE`.
- **Visual Design Brief (`boss_valkyrie.webp`):** Sleek, angular black-ops tilt-jet hunter-gunship in side profile facing right. Armored dark gunmetal-slate fuselage with desert-ochre hazard stripes, narrow red-tinted armored canopy, twin vectored amber-red glowing jet nacelles, underslung guided rocket pods and chin rotary turret. Bold painted 2D comic sci-fi style with crisp ink outlines and warm desert sunlit top edge.
- **Tactical Identity & Claw Counterplay:** Aggressive flanking strafer. Alternates telegraphed **Twin Homing Missiles** (reflectable / dodgeable) with a **Sweeping Rotary Strafe**. **Claw-First Hook:** Hurling canyon rocks, trucks, or cars straight into its ventral fuselage cracks its blast plating and staggers it for heavy bonus damage!

### Boss 1 (Chapter 3): `PROJECT ICARUS`
- **Asset Key & Orientation:** `boss_icarus` (`512x256` POT, **front-symmetric wide ~2:1**, smooth banking rotation via `fpRot`).
- **Faction:** Meridian Experimental Flight Wing (`MERIDIAN`) — piloted by `CAPT. ELENA VANCE` (`ICARUS-1`).
- **Visual Design Brief (`boss_icarus.webp`):** Human-engineered alien UFO interceptor in crisp front-symmetric wide profile (~2:1). Heavy riveted brushed titanium-steel saucer chassis with industrial bolted seams, twin crimson-and-gold plasma intake rings along the rim, glowing azure-gold central ventral thruster eye, dorsal telemetry antennas, and three subtle perimeter shield emitter nodes. Distinctly human-welded reverse-engineered alien hardware — NOT a recolor of any player ship!
- **Tactical Identity & Claw Counterplay:** The fan-favorite aerial rival elevated! Cycles a glowing **Phase Shield** (heavily dampens cheap module weapon spam) while executing high-speed swoops and **3-Shot Crimson Plasma Bursts** + **Twin Homing Plasma Missiles**. **Claw-First Hook:** Slamming or whipping a thrown tank/vehicle (or reflecting its own homing missile!) **instantly shatters its Phase Shield**, stunning `PROJECT ICARUS` wide open!

### Boss 2 (Chapter 4): `NIGHTSHADE-9`
- **Asset Key & Orientation:** `boss_nightshade` (`512x256` POT, **side-profile facing RIGHT**, mirrored via `flipX` when flying left).
- **Faction:** Harvester Armada Sanction Division (`ARMADA`) — dispatched by `ARCHIVIST VEX`.
- **Visual Design Brief (`boss_nightshade.webp`):** Razor-sharp, predatory alien inquisitor stealth interceptor in side profile facing right. Sleek forward-swept angular fuselage plated in dark obsidian-violet chitinous armor, burning crimson energy blades/slits along wing leading edges, jagged twin violet-crimson plasma thrusters at rear, menacing narrow crimson optic sensor slit at the nose. Unmistakably alien Armada black-ops predator.
- **Tactical Identity & Claw Counterplay:** High-velocity ambush predator! Dashes smoothly between high-sky flanks (zero mid-frame teleport flicker!), telegraphing a **Crimson Rail-Lance Volleys** and **Lock-On Seeker Darts**. **Claw-First Hook:** Uses a brief high-evasion **Veil State** that reduces ranged hits; intercepting its swoop with a heavy claw whip-throw (Area 51 tanks/crates) or EMP/Pulse disruption rips off its Veil and exposes its core!

### Boss 3 (Chapter 6 Final Boss): `ARCHON-ZERO` (`ARCHON-ZERO: FIRST VESSEL`)
- **Asset Key & Orientation:** `boss_archon` (`512x256` POT, **front-symmetric wide ~2:1**, smooth banking rotation via `fpRot`).
- **Faction:** The Awakened Precursor Ark (`PRECURSOR`) — piloted directly by `ARCHON-ZERO`.
- **Visual Design Brief (`boss_archon.webp`):** Monumental ancient Precursor cosmic vessel in awe-inspiring front-symmetric wide profile (~2:1). Sculpted ivory-ceramic and deep obsidian monolith core flanked by levitating twin crescent wings and concentric floating burnished molten-gold eclipse rings; a blazing turquoise-cyan solar reactor eye burns at center, radiating subtle golden plasma vents. Looks ancient, divine, and radically different from both human military steel and Harvester insectoid dark hulls!
- **Tactical Identity & Claw Counterplay (3 Mobile Aerial Phases):**
  - **Phase 1 (`100% -> 65%` — `ECLIPSE RING`):** Wide sweeping aerial arcs; fires telegraphed **Golden Kinetic Ring Fans** (dodgeable & reflectable).
  - **Phase 2 (`65% -> 30%` — `SOLAR SWEEP`):** Adds a telegraphed **Sweeping Turquoise-Gold Solar Beam** (clear thin aiming laser telegraph -> terrain-terminated sweeping beam) alternating with **Twin Seeker Orbs**.
  - **Phase 3 (`30% -> 0%` — `SOVEREIGN OVERDRIVE`):** Rings flare molten gold; faster aerial pursuit, exposed central core rewards daring close-range claw throws and reflected ordnance with dramatic **Eclipse Stagger** bursts until it yields with honor!

---

## 6. THE 6 SHIPS IN LORE & VISUAL IDENTITY (SYNCED WITH `BALANCE_SPEC.md`)

All 6 ships are aligned 1:1 with `@balance-architect`'s `#62` distinct mechanical archetypes so **lore, art, Hangar text, and flight/claw physics tell one unified story**. Every Hangar name & description below is pre-verified against Grabatron's **strict universal BitmapFont ASCII** charset!

| Slot | Ship Name | Class Role (`#62`) | Tactical Module (`#62`) | Lore Origin & Hangar Identity | Visual Silhouette |
| :---: | :--- | :--- | :--- | :--- | :--- |
| **0** | `SCOUT` | **Agile Harrier** | `EMP DISRUPTER` | Standard Harvester orbital drop-skiff assigned to Unit-09. Nimble rural raider tuned for quick grabs and stunning point-defense turrets. | Vanilla `ship-standard`: Dark slate dome, amber eyes, cyan vents. |
| **1** | `MUSTAX` | **Heavy Brawler** | `KINETIC PULSE` | Armored Armada salvage tug built to haul reactor hulls. Reinforced chain-winch hurls cars and tanks like wrecking balls. | Vanilla `ship-yellow-upgrade`: Olive-gold angular hull with industrial forward tusks. |
| **2** | `HORNET` | **Aerial Interceptor** | `PRECISION LANCE` | High-velocity canyon striker forged for SAM-wall dogfights. Razor cornering paired with a sniper-grade armor-piercing lance. | Vanilla `ship-red-upgrade`: Crimson-mahogany insectoid frame with swept antennae. |
| **3** | `TALONATOR` | **Siege Grav-Lifter** | `GRAVITY WELL` | Heavy planetary breach vessel built to break Area 51 armor columns. Massive hull integrity and gravitic tether for hauling heavy tanks. | Vanilla `ship-pink-upgrade`: Royal-violet gunship with chunky glowing cyan nacelles. |
| **4** | `XENOCLAW` | **Predator Siphon** | `MICRO-SWARM` | Classified Armada black-ops hunter — sister lineage to `NIGHTSHADE-9`. Siphons bio-energy from every brutal takedown. | Vanilla `ship-black-upgrade`: Pitch-black obsidian hull with crimson slashes & yellow slits. |
| **5** | **`SOLARIS-0`** | **Precursor Apex** | `SINGULARITY BEAM` | Reconstructed from `ARCHON-ZERO`'s Sovereign Blueprint after Chapter 6. Free of the Armada tether; mastercraft handling & resonant claw physics. **Blueprint-gated behind Ch.6 + full crystal purchase — NEVER gifted free!** | **BRAND-NEW CUSTOM HD ART:** `ship6_hull`, `ship6_claw`, `ship6_hangar_icon` (Ivory-obsidian monolith core + floating molten-gold split halo ring + turquoise solar vents!). |

### Brand-New Ship #6 (`SOLARIS-0`) Visual Brief (For `@art-asset-director` & `@ship-mechanics-dev`)
To guarantee Ship #6 looks **100% unmistakable** compared to all 5 vanilla dark/olive/red/violet/black Harvester domes:
1. **`ship6_hull.webp` (`512x256` POT, front-symmetric wide ~2:1, transparent RGBA):**
   - Sculpted **matte ivory-ceramic and dark obsidian-slate central monolith core** cradled inside a **floating, split burnished molten-gold twin-crescent halo ring** (visibly open air-gaps between the core and outer golden crescents!).
   - **Luminous turquoise-cyan solar-plasma vents** pulse inside the open ring channels and along the bottom-center claw dock socket.
   - Painted 2D comic sci-fi shading matching `hd_out/` (crisp dark ink outlines, sunlit golden highlights, zero background drop-shadow!).
2. **`ship6_claw.webp` (`256x256` POT, hanging vertically downward, transparent RGBA):**
   - Matching **obsidian-and-molten-gold tri-prong Precursor energy talon**. Top-center chain socket, glowing turquoise solar-crystal core at the exact palm center (`fpPosClaw`), sleek curved golden-edged pincers pointing straight down.
3. **`ship6_hangar_icon.webp` (`512x512` POT, 3/4 angled right hero view, transparent RGBA):**
   - Hero Hangar showcase of `SOLARIS-0` angled 3/4 right with the floating molten-gold split crescent ring, ivory-obsidian chassis, and radiant turquoise core vents gleaming under warm desert rim lighting — immediately recognizable as a mythic Precursor vessel in both the Hangar top tab strip and the large preview slot!

### Exact Hangar Copy (Strict Universal BitmapFont ASCII)
- `SCOUT`: `HARVESTER HARRIER. NIMBLE HANDLING AND FAST ABDUCTION. MODULE: EMP DISRUPTER.`
- `MUSTAX`: `HEAVY SALVAGE BRAWLER. CRUSHING CLAW THROWS AND ARMOR. MODULE: KINETIC PULSE.`
- `HORNET`: `CANYON INTERCEPTOR. TOP SPEED AND AGILE DODGE. MODULE: PRECISION LANCE.`
- `TALONATOR`: `SIEGE GRAV-LIFTER. HEAVY HULL AND TANK LIFT POWER. MODULE: GRAVITY WELL.`
- `XENOCLAW`: `ARMADA PREDATOR. SIPHONS HULL ENERGY ON TAKEDOWNS. MODULE: MICRO-SWARM.`
- `SOLARIS-0` (Locked Pre-Ch.6): `PRECURSOR ARK BLUEPRINT. DEFEAT ARCHON-ZERO IN CH.6 TO UNLOCK COMMISSION.`
- `SOLARIS-0` (Unlocked Blueprint, Ready to Buy / Owned): `PRECURSOR APEX ARK. MASTER CLAW RESONANCE AND SPEED. MODULE: SINGULARITY BEAM.`

---

## 7. MAP SCREEN DROP ZONES (REBORN WORLD GEOGRAPHY)

Mapping Grabatron's 5 real `MapScreen` start points cleanly into the **Protocol Eclipse** narrative:

| Drop ID | Map Name | Tile Region | Reborn Sector Header | Narrative Context |
| :---: | :--- | :--- | :--- | :--- |
| `0` | `Country` | `~150-380` | `SECTOR I: NEVADA PASTURES` | Quiet rural drop zone. Harvest energy & crystals, then fly West to hit the Power Plant. |
| `1` | `PowerPlant` | `~15-95` | `SECTOR II: WESTERN POWER PLANT` | High-voltage towers hard-wired to Kane's Eastern SAM Wall. Primary Chapter 1 target. |
| `2` | `Canyon` | `~440-780` | `SECTOR III: IRON CANYON & BOOM TOWN` | Red rock bridges & neon casinos beyond the SAM Wall. Hunting ground of `VALKYRIE-07` & road to the Radar Dish. |
| `3` | `Area51` | `~830-1050` | `SECTOR IV: AREA 51 PERIMETER` | Eastern Radar Dish (`835`), secret hangars (`PROJECT ICARUS`), Armada ambush zone (`NIGHTSHADE-9`), and the Bunker shaft. |
| `4` | `Bunker` | `~1000-1100` (`y>=16`) | `SECTOR V: THE DEEP VAULT` | Subterranean containment vault holding 5 caged Harvester kin, President Hale, and the buried cradle of `ARCHON-ZERO`. |
