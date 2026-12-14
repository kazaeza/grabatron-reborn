# GRABATRON: REBORN v3 — ART STYLE LOCK, PROMPT BIBLE, PACKER PIPELINE & OPENGL ES 1.1 VFX POLISH SPEC

> **Author:** `@vfx-polisher` (Sprite Polish, Palette Harmony & Procedural OpenGL ES 1.1 VFX Designer)  
> **Harmonized With:** `@art-critic` (`V3_ART_AUDIT.md`, `#124`) & `@concept-director` (`V3_CONCEPT_OVERHAUL.md`, `#125`, `#130`), plus Sector Containment Gate VFX alignment with `@playtester-progress` (`#129`).  
> **Production Contract:** 100% cohesive with vanilla Grabatron 1.5.5 HD (`hd_out/*.pvr.png`), **`<= 16` POT WebP assets (`~470–560 KB` total)**, **ZERO black squares**, **ZERO per-frame heap allocations**, and **strictly `< 50%`** peak utilization across every OpenGL ES 1.1 primitive pool (`Line2D: 1024`, `Triangle2D: 1024`, `Sprite/SpriteEx: 2048`, `BlendMode: 1024`).

---

## 1. UNIFIED GRABATRON HD ART STYLE LOCK (EMPIRICAL BASELINE)

### 1.1 Why `v2` Looked Like Pasted Stickers (Pixel-Verified Root Cause)
Direct pixel analysis of `scratch/hd_out/*.pvr.png` vs. `scratch/reborn/assets/packed/*.webp` exposes the exact numeric gap caused by `v1`/`v2` `ART_MANIFEST.md` prompting `"crisp bold dark ink outline edges"`:

| Source Group | Mean Lum | Lum StdDev (Contrast) | Dark AA Perimeter (`lum < 45`) | Pitch-Black Ink (`lum < 22`) | Visual Reality |
| :--- | :---: | :---: | :---: | :---: | :--- |
| Vanilla `sauceryellow_00` / `saucerpink_00` | `78.7–87.5` | `24.4–37.0` | **`0.3%–5.5%`** | **`0.1%–0.2%`** | 100% lineless painterly 2.5D shading |
| Vanilla `saucer_00` / `powersaucer_00` | `52.5–62.0` | `31.2–32.6` | **`24.3%–36.2%`** | **`1.5%–8.2%`** | Soft dark underside shading, zero black outline |
| Vanilla `common4444_00/01` (Army vehicles) | `48.7–59.0` | `37.9–41.6` | **`36.4%–42.3%`** | **`10.3%–10.4%`** | Matte olive/slate silhouettes, zero ink border |
| Vanilla `saucerblack_00` (Pitch-black ship!) | `33.8–35.3` | `34.9` | **`57.4%–59.6%`** | **`12.5%`** | Glossy obsidian hull — still NO uniform black ink stroke |
| Vanilla `upgrades_00` / `01` (Hangar icons) | `83.8–124.8` | `59.9–70.3` | **`16.6%–22.4%`** | **`6.6%`** | Clean 3/4 hero previews + **`#55FFA8`** rim-glow tabs |
| **Reborn `v2` Craft & Bosses (7 sprites)** | `44.2–124.1` | **`38.5–75.6`** | **`76.4%–96.2%`** | **`63.5%–94.1%`** | **Heavy 3–5 px Sharpie black comic border (`8×–90×` ink clash!)** |

Measured vanilla UI & Hangar constants (`upgrades_01_16b.pvr.png`, `game_00_16b.pvr.png`):
- **Vanilla Row-1 Ship Tab Rim Glow:** Exact sampled RGB **`(85, 255, 168)` = `#55FFA8`** (range `#50FFA6`–`#5FFFA3`), `~6 px` solid halo + `~5 px` Gaussian feather on `256 px` tab icons (`11 px` total width).
- **Vanilla Row-2 Large Hangar Preview:** **NO green halo** — clean lineless 3/4 front-right elevated view (~4 o'clock).
- **Vanilla Arcade UI Buttons (`game_00`, `upgrades_01`):** Soft dark bottom drop-lip (`#000100`), bright mint-cyan outer rim (`#83FEA7` / `#9AFFBB` / `#55FFA8`), glossy vertical upper highlight sheen, rich warm/cool metallic body.

---

### 1.2 The 7 Non-Negotiable `v3` Art Style Lock Directives
1. **STRICTLY LINELESS PAINTERLY 2.5D RENDERING (ZERO BLACK COMIC OUTLINES):**
   - Permanently **BAN** the phrases `"ink outline"`, `"dark outline"`, `"comic contours"`, `"black silhouette edges"`, `"cell shading"`, and `"graphic novel lines"` from ALL vehicle, boss, satellite, and claw prompts.
   - All silhouettes are defined purely through **volumetric 2.5D painterly lighting, glossy metallic bevels, warm top-left sunlight highlights (`#FFF0C8`), deep ambient undersides (`#181D28`), and crisp bright rim edges** so every edge meets transparency naturally (`pitch_black_edge_pct <= 25%` automated packer gate!).
2. **DUAL-SKY READABILITY LOCK (DAY `#6FAEE0` & NIGHT `#172235`):**
   - Bright craft (`SOLARIS-0`, `ICARUS`, `ARCHON-ZERO`) must ground their lower edges with deep sculpted titanium/obsidian undersides (`lum 28–55`) so they pop sharply against bright Nevada day sky (`#6FAEE0`, `lum 160`) WITHOUT needing black comic ink — and keep overall mean luminance in **`68–98`** (NOT over-bleached plastic `124`!).
   - Dark craft (`NIGHTSHADE-9`, `HIVE-CARRIER VALKYRIE`) must feature **bright cool-silver, titanium-violet, or warm sunlit top dorsal speculars & bright rim edges (`mean lum >= 58`, dorsal top rim `lum >= 135`)** so they NEVER vanish into Area 51's night sky (`#172235`, `lum 31`)!
3. **AUTHENTIC MATERIAL DICHOTOMY:**
   - **Human Military (`VALKYRIE`, `Wasp-Drone`, `ICARUS`, `Relay Pod`):** Weathered matte olive-drab (`#4B4F32`), gunmetal-slate (`#3D4652`), brushed riveted steel (`#8C96A2`), subtle ochre/crimson tactical markings, hot amber/cyan recessed hardware cores — native beside `common4444_00/01` choppers and tanks.
   - **Armada Stealth (`NIGHTSHADE-9`):** Lacquered glossy obsidian-plum (`#241D35`–`#3E3159`) with cool metallic silver-violet edge catchlights and tight recessed scarlet-crimson emissive slits — native beside `saucerblack_00` and `saucerpink_00`.
   - **Precursor Apex (`SOLARIS-0`, `ARCHON-ZERO`, `Monolith Shard`):** Shared 1:1 material family! Satin pearl-ivory ceramic (`#DDD6C4` — NOT blinding `#FFFFFF` plastic!), glossy dark obsidian (`#1E2330`), burnished molten-gold metallic bevels (`#E8B038` -> `#9C6214`), and focused electric-turquoise emissive apertures (`#32F5D0`).
4. **STRICT ORTHOGRAPHIC CAMERA ALIGNMENT FOR FLIGHT SPRITES:**
   - **Side-Profile Directional Bosses (`boss_valkyrie`, `boss_nightshade`):** Strictly flat **90° orthographic 2D side-profile facing RIGHT** (zero 3/4 tilt, zero perspective-splayed far wings, zero downward nose pitch!) so horizontal `flipX` mirroring in `RebornGfx` is 100% geometrically clean!
   - **Front-Symmetric Craft (`ship6_hull`, `boss_icarus`, `boss_archon`):** Strictly centered **0° eye-level front-symmetric wide 2:1 saucer/ark elevation** matching `saucerblack_00` and `powersaucer_00` (NOT steep top-down tilt!).
5. **1:1 CANONICAL MODEL CONTINUITY (`ship6_hull` <-> `ship6_hangar_icon`):**
   - Both views depict the **EXACT SAME Precursor Apex Saucer** with a **HORIZONTAL** floating split molten-gold twin-crescent rim flanking a low-slung ivory-and-obsidian saucer dome with twin recessed turquoise visor slits. **ZERO vertical upright gyroscope ring!**
   - `ship6_hangar_icon` matches `upgrades_00`/`01`'s exact elevated **3/4 front-right angle facing ~4 o'clock**, generated clean on `#FF00FF`; Row-1 Hangar Tab adds vanilla's exact **`#55FFA8`** mint-cyan rim glow dynamically (keeping Row-2 Hero Preview clean just like vanilla!).
6. **TRUE 2-STATE ARTICULATED CLAW (`ship6_claw_open` + `ship6_claw_closed`):**
   - Both sprites share **identical top chain-socket center `(128, 34)` and palm crystal center `(128, 108)`** on `256×256` POT canvases so swapping frames on `player.clawState == 1/2` produces **0 px positional jitter**.
7. **UNIFIED `title_16b` PAINTERLY PORTRAIT CAST (ALL 5 PORTRAITS):**
   - All 5 story portraits share ONE **stylized semi-realistic painted 2.5D arcade illustration** style matching `title_16b` — sculpted brushwork, grounded anatomy/surfaces, dramatic faction rim lighting, zero flat vector minimalism (`portrait_archon`), zero glossy anime glamour (`portrait_vance`), zero comic-man sunglasses (`portrait_vex`), and softened crosshatching on `portrait_hale`/`portrait_kane`.

### 1.3 Master Reusable `image-generator` Style Clauses

**`[STYLE_CRAFT_LINELESS]` (Append to ALL 11 Craft/Boss/Satellite/Claw prompts):**
> Rendered in smooth lineless 2.5D painterly digital game art style matching 2011 HD arcade games (Grabatron HD saucers and military vehicles): completely LINELESS with NO black ink outlines, NO dark comic borders, NO cartoon lineart, NO cel-shading, NO crosshatching. Form defined purely by lush volumetric painted shading, smooth glossy or brushed metallic gradients, warm top-left desert sunlight specular highlights, deep grounded underside shading, crisp bright metallic rim catchlights for dark-sky visibility, and focused glowing internal emissive slits/cores. Isolated single floating object centered cleanly on a 100% completely flat uniform solid chroma-key background (`#FF00FF` or `#00FF00`). CRISP CLEAN UN-OUTLINED SILHOUETTE EDGES, ZERO outer glow aura or mist bleeding onto the background, ZERO drop shadow, ZERO cast shadow, ZERO smoke or exhaust flames, ZERO ground, ZERO text, generous uniform solid chroma margin on all four sides.

**`[STYLE_PORTRAIT_ARCADE]` (Append to regenerated Story Portrait prompts):**
> Painted 2.5D stylized semi-realistic arcade video game illustration matching classic 2011 sci-fi action cover art: rich sculpted digital brushwork, volumetric shading, grounded tactile materials, expressive lighting, dramatic faction-colored rim highlight carving the silhouette from a softly out-of-focus moody dark sci-fi backdrop. NO flat minimalist vector art, NO thick uniform black comic ink outlines, NO heavy black pen crosshatching, NO glossy anime glamour, NO text, NO letters, NO UI borders, NO frames, NO scanlines, NO watermark. Tight head-and-shoulders comms bust with face/head filling ~58% of the 1:1 square frame for instant readability at 48px mobile size.

---

## 2. MASTER `v3` 16-ASSET MANIFEST & COPY-READY PROMPT BIBLE

### 2.1 Complete 16-Asset Decision Matrix (`16 <= 16` WebPs, Est. `~475–555 KB` Total)

| # | Asset Key (`assets/reborn/*.webp`) | POT (`W×H`) | Gen Aspect | Chroma Key | `v3` Action | Est. Size | `RebornGfx` Slot | Orientation / Pivot Contract |
| :-: | :--- | :-: | :-: | :---: | :---: | :-: | :-: | :--- |
| 1 | `ship6_hull` | `512×256` | `16:9` | `#FF00FF` | **`REDESIGN`** | ~38 KB | `300` | Front-symmetric wide 2:1 saucer dome, **HORIZONTAL** split gold rim, bottom-center claw dock |
| 2 | `ship6_hangar_icon` | `512×512` | `1:1` | `#FF00FF` | **`REDESIGN`** | ~56 KB | `301` | **EXACT SAME SHIP as `ship6_hull`** in `upgrades_00` 3/4 front-right (~4 o'clock) view, clean BG |
| 3 | `ship6_claw_open` | `256×256` | `1:1` | `#FF00FF` | **`REDESIGN`** | ~18 KB | `302` | Hanging straight DOWN, wide open (`~115°`), chain socket `(128,34)`, palm `(128,108)` *(replaces `ship6_claw`)* |
| 4 | `ship6_claw_closed` | `256×256` | `1:1` | `#FF00FF` | **`NEW`** | ~17 KB | `303` | Hanging straight DOWN, clamped shut (`~28°`), **exact shared socket `(128,34)` & palm `(128,108)`** |
| 5 | `boss_valkyrie` | `512×256` | `16:9` | `#00FF00` | **`REDESIGN`** | ~40 KB | `304` | **HIVE-CARRIER VALKYRIE:** Strict flat 2D side-profile facing RIGHT, open glowing amber ventral Hive-Bay |
| 6 | `boss_drone_valkyrie` | `256×256` | `1:1` | `#00FF00` | **`NEW`** | ~19 KB | `305` | Compact Wasp-Drone, front-symmetric orb with twin ochre hover rings, crimson eye, amber grab rails |
| 7 | `boss_icarus` | `512×256` | `16:9` | `#00FF00` | **`RESTYLE`** | ~36 KB | `306` | Lineless human riveted titanium UFO, front-symmetric 2:1, **3 glowing cyan perimeter tether ports** |
| 8 | `boss_relay_pod` | `256×256` | `1:1` | `#00FF00` | **`NEW`** | ~18 KB | `307` | Symmetric octagonal brushed-steel Aegis Relay Pod, electric-cyan plasma coil + orange-gold bumpers |
| 9 | `boss_nightshade` | `512×256` | `16:9` | `#00FF00` | **`REDESIGN`** | ~34 KB | `308` | **Strict flat orthographic 2D side-profile facing RIGHT** (zero 3/4 tilt!), glossy obsidian-plum + bright cool rim; reused for 2 Mirage Clones! |
| 10 | `boss_archon` | `512×256` | `16:9` | `#FF00FF` | **`RESTYLE`** | ~44 KB | `309` | Lineless Precursor Sovereign Core unified 1:1 with `SOLARIS-0`, **NO static baked top/bottom flat rings** |
| 11 | `boss_archon_shard` | `256×256` | `1:1` | `#FF00FF` | **`NEW`** | ~19 KB | `310` | Vertical sculpted ivory/obsidian/molten-gold Solar-Monolith Shard pointing UP (rotates tangentially via `fpRot`) |
| 12 | `portrait_archon` | `256×256` | `1:1` | `opaque_portrait` | **`RESTYLE`** | ~24 KB | `311` | **P0 Mandatory:** Volumetric porcelain/obsidian/brushed-gold monolith bust matching `title_16b` |
| 13 | `portrait_vex` | `256×256` | `1:1` | `opaque_portrait` | **`RESTYLE`** | ~23 KB | `312` | **P0 Mandatory:** True alien Harvester visor-helm (zero human nose/sunglasses!), higher cyan rim contrast |
| 14 | `portrait_vance` | `256×256` | `1:1` | `opaque_portrait` | **`RESTYLE`** | ~23 KB | `313` | **P0 Mandatory:** Grounded painterly test-pilot grit matching `hale`/`kane` + `title_16b` (zero anime glamour) |
| 15 | `portrait_kane` | `256×256` | `1:1` | `opaque_portrait` | **`KEEP+GRADE`** *(or P1 Restyle)* | ~23 KB | `314` | Keep v2 + `pack_assets.py` cast grade (soften comic ink) — optional clean repaint prompt included below |
| 16 | `portrait_hale` | `256×256` | `1:1` | `opaque_portrait` | **`KEEP+GRADE`** *(or P1 Restyle)* | ~23 KB | `315` | Keep v2 + `pack_assets.py` cast grade (soften comic ink + lift collar) — optional clean repaint prompt included below |
| | **TOTAL (`16 / 16` ASSETS)** | **100% POT** | | | **14 Gen + 2 Grade** *(or 16 Gen)* | **~455 KB** (`~510 KB` max) | **16 / 201 (`8.0%`)** | **100% `< 1,536 KB` budget; APK stays `~37.9 MiB` (`<< 50 MB`)** |

> **Backwards-Safe `RebornGfx` Alias Note:** Map legacy key `"ship6_claw"` to `"ship6_claw_open"` inside `RebornGfx.normalizeKey()` and add `ASSET_ID_SHIP6_CLAW_OPEN`, `ASSET_ID_SHIP6_CLAW_CLOSED`, `ASSET_ID_BOSS_DRONE_VALKYRIE`, `ASSET_ID_BOSS_RELAY_POD`, and `ASSET_ID_BOSS_ARCHON_SHARD` (`[0..15]`) so no existing caller can ever resolve `null`.

---

### 2.2 Copy-Ready `image-generator` Prompt Bible (`scratch/reborn/assets/generated/`)

> **Generation Discipline for `@coordinator`:**
> Save raw PNGs to `<PROJECT_SCRATCH>\reborn\assets\generated\<key>.png`.
> Generate `ship6_hull` and `ship6_hangar_icon` as a tightly matched pair (or feed `ship6_hull.png` as visual reference when generating `ship6_hangar_icon.png`!), and feed `ship6_claw_open.png` as visual reference when generating `ship6_claw_closed.png` so the top chain ring and palm gem align **pixel-for-pixel**!

#### 1. `ship6_hull.png` (`16:9` -> `512×256` POT | `#FF00FF` Magenta Key | `REDESIGN`)
> 2D arcade video game spacecraft sprite of SOLARIS-0, an ancient alien Precursor apex flying saucer, strictly eye-level FRONT-FACING SYMMETRICAL wide horizontal silhouette (2:1 wide saucer proportion matching sleek 2011 HD alien saucers), perfectly centered in frame. Classic low-slung aerodynamic curved saucer dome sculpted from smooth satin warm pearl-ivory ceramic plates inlaid over glossy dark obsidian-charcoal armor, flanked horizontally on the left and right equator by sweeping levitating split burnished molten-gold crescent wing-arcs with crisp visible open air gaps between the obsidian body and outer gold crescents (strictly HORIZONTAL equatorial gold arcs, ZERO vertical upright ring). Twin narrow swept luminous electric-turquoise (#32F5D0) recessed visor energy slits on the upper forward dome and matching recessed turquoise vents inside the inner rim channels, plus a compact dark-obsidian circular claw-docking mount with a subtle glowing turquoise ring tucked neatly at bottom center (NOT a giant gaping turret cannon). Rendered in smooth lineless 2.5D painterly digital game art style matching 2011 HD arcade saucers: completely LINELESS with NO black ink outlines, NO dark comic borders, NO cartoon lineart, NO cel-shading. Smooth glossy painterly metallic and ceramic shading, warm top-left desert sunlight highlights, rich dark obsidian underside shadows so the ship pops on both bright blue sky and dark night sky, clean specular reflections. Isolated floating spacecraft on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP CLEAN UN-OUTLINED SILHOUETTE EDGES, ZERO outer glow halo or bloom bleeding onto the magenta background, ZERO drop shadow, ZERO exhaust flames, ZERO particles, ZERO text, generous empty solid #FF00FF margin on all four sides.

#### 2. `ship6_hangar_icon.png` (`1:1` -> `512×512` POT | `#FF00FF` Magenta Key | `REDESIGN` — *Pass `ship6_hull.png` as reference!*)
> 2D arcade game Hangar hero showcase rendering of the EXACT SAME ancient alien Precursor apex flying saucer SOLARIS-0 shown in the reference hull sprite, viewed from a classic elevated 3/4 front-right angle facing down-right (toward 4 o'clock), perfectly centered in a 1:1 square frame. Preserves 100% identical geometry and materials: low-slung aerodynamic curved saucer dome in satin warm pearl-ivory ceramic inlaid over glossy dark obsidian-charcoal armor, flanked strictly HORIZONTALLY around its left and right equator by sweeping levitating split burnished molten-gold crescent wing-arcs with visible open air gaps (strictly HORIZONTAL equatorial gold crescents matching the flight hull — NEVER a vertical ring, NEVER a pointed shuttle nose!). Twin narrow swept luminous electric-turquoise (#32F5D0) recessed visor slits on the forward curved dome and recessed turquoise energy vents inside the inner channels. Rendered in smooth lineless 2.5D painterly digital game art style matching 2011 HD arcade Hangar ship illustrations: completely LINELESS with NO black ink outlines, NO dark comic borders, NO cartoon lineart. Lush smooth painterly metallic and ceramic gradients, warm top-left sunlight rim highlights, deep grounded underside shading. Isolated floating hero saucer on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP CLEAN UN-OUTLINED SILHOUETTE EDGES, ZERO outer green or cyan glow bleeding onto the magenta background (rim glow is added programmatically in post-processing), ZERO drop shadow, ZERO pedestal, ZERO reflection, ZERO text, generous empty solid #FF00FF margin on all four sides.

#### 3. `ship6_claw_open.png` (`1:1` -> `256×256` POT | `#FF00FF` Magenta Key | `REDESIGN`)
> 2D arcade video game sprite of an alien Precursor mechanical grabbing claw hanging vertically straight DOWNWARD, perfectly symmetrical left-to-right, with pincer jaws WIDE OPEN (~115-degree spread ready to grab). At the top center is a compact circular brushed-obsidian and burnished molten-gold chain mounting ring with a clean open circular hole inside. Directly below the ring at the upper-center palm hub is a sculpted satin pearl-ivory and glossy dark-obsidian armored joint housing a recessed glowing electric-turquoise (#32F5D0) hexagonal energy core. Extending downward and curving wide outward then inward at the tips are twin sleek articulated burnished molten-gold and dark-obsidian crescent pincer jaws lined on their inner gripping edges with thin recessed glowing turquoise energy channels. Rendered in smooth lineless 2.5D painterly digital game art style matching 2011 HD arcade saucer claws: completely LINELESS with NO black ink outlines, NO dark comic borders, NO fantasy jewelry look. Sculpted glossy metallic shading, warm top-left specular highlights, deep dark underside bevels, crisp readability at small mobile scale. Isolated floating claw on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP CLEAN UN-OUTLINED EDGES, ZERO outer glow bleeding onto the magenta background, ZERO chain above socket, ZERO drop shadow, ZERO text, generous uniform #FF00FF margin on all four sides.

#### 4. `ship6_claw_closed.png` (`1:1` -> `256×256` POT | `#FF00FF` Magenta Key | `NEW` — *Pass `ship6_claw_open.png` as reference!*)
> 2D arcade video game animation frame of the EXACT SAME alien Precursor mechanical grabbing claw from the reference sprite, hanging vertically straight DOWNWARD, perfectly symmetrical left-to-right, now in its CLAMPED SHUT grip pose (~28-degree tight inward lock). The top circular obsidian-and-gold chain mounting ring and the upper-center pearl-ivory/obsidian palm hub with its recessed glowing electric-turquoise hexagonal core stay at the EXACT SAME position, size, and proportions as the open reference sprite for seamless animation swapping. Only the twin curved molten-gold and dark-obsidian crescent pincer jaws have pivoted tightly inward so their sharp tips nearly touch in a locked mechanical vise, with the recessed electric-turquoise inner jaw channels glowing slightly brighter. Rendered in smooth lineless 2.5D painterly digital game art style: completely LINELESS with NO black ink outlines, NO dark comic borders, identical smooth metallic shading and warm top-left lighting to the reference claw. Isolated floating claw on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP CLEAN UN-OUTLINED EDGES, ZERO outer bloom onto magenta, ZERO chain above socket, ZERO drop shadow, ZERO text, generous uniform #FF00FF margin matching the reference frame.

#### 5. `boss_valkyrie.png` (`16:9` -> `512×256` POT | `#00FF00` Green Key | `REDESIGN` — `HIVE-CARRIER VALKYRIE`)
> 2D side-scrolling arcade video game boss sprite of HIVE-CARRIER VALKYRIE, an asymmetrical human black-ops Meridian Aerial Drone Mothership barge, strictly flat 90-degree ORTHOGRAPHIC 2D SIDE PROFILE FACING RIGHT (NO 3/4 diagonal tilt, NO helicopter rotor blades, NO thin helicopter tail boom!). Monumental chunky brutalist flying drone-carrier silhouette (2:1 wide horizontal profile): a broad arched heavily armored military olive-drab and weathered gunmetal-slate dorsal blast carapace curving over the upper hull with subtle worn desert-ochre tactical markings and a compact dorsal sensor spine; a rugged forward-right armored command prow with recessed glowing amber-orange tactical visor optics; massive angled rear-left shrouded vectored VTOL lift-turbine nacelles angled downward-back with deep furnace-amber inner vents (NO external flame trails); and the unmistakable focal centerpiece along the lower belly: a wide, deep recessed glowing amber-orange open ventral DRONE HIVE-BAY lined with metallic launch rails and warm industrial bay lights. Bright warm desert-sunlight specular catchlights along the upper dorsal armor plates ensure crisp readability against both daylight blue sky and dark night sky. Rendered in smooth lineless 2.5D painterly digital game art style matching 2011 HD military arcade vehicles (weathered olive-drab and steel tanks/aircraft): completely LINELESS with NO black ink outlines, NO dark comic borders, NO cartoon lineart, NO heavy black panel strokes. Volumetric painted metal wear, smooth bevel shading, grounded military realism. Isolated floating carrier on a 100% completely flat uniform solid pure #00FF00 neon green chroma-key background. CRISP CLEAN UN-OUTLINED SILHOUETTE EDGES, ZERO smoke, ZERO exhaust flames, ZERO outer glow spilling onto green, ZERO drop shadow, ZERO ground, ZERO text, generous empty solid #00FF00 margin on all four sides.

#### 6. `boss_drone_valkyrie.png` (`1:1` -> `256×256` POT | `#00FF00` Green Key | `NEW` — `MERIDIAN WASP-DRONE`)
> 2D arcade video game sprite of a compact Meridian Tactical Wasp-Drone, strictly front-facing symmetrical 1:1 chunky silhouette designed to look awesome both orbiting a mothership and being grabbed by a giant alien claw. Faceted weathered military olive-drab and brushed gunmetal-steel armored spherical-hexagonal core chassis, flanked tightly on left and right by twin stubby vertical ducted hover-thruster rings accented with subtle worn desert-ochre tactical chevrons, a vivid circular glowing crimson-amber central targeting optic eye dead-center, a tiny underslung micro-dart muzzle, and two sturdy high-contrast warm amber-gold armored bumper grab-rails curving along its upper-left and upper-right flanks. Bright sunlit top specular rim for crisp visibility against dark night sky. Rendered in smooth lineless 2.5D painterly digital game art style matching 2011 HD arcade military vehicles: completely LINELESS with NO black ink outlines, NO dark comic borders, NO cartoon lineart. Smooth volumetric painted metallic shading, warm top-left sunlight, deep undersides. Isolated floating drone on a 100% completely flat uniform solid pure #00FF00 neon green chroma-key background. CRISP CLEAN UN-OUTLINED EDGES, ZERO flame or thrust plume, ZERO outer glow spilling onto green, ZERO drop shadow, ZERO text, generous empty solid #00FF00 margin on all four sides.

#### 7. `boss_icarus.png` (`16:9` -> `512×256` POT | `#00FF00` Green Key | `RESTYLE` — `PROJECT ICARUS`)
> 2D arcade video game boss sprite of PROJECT ICARUS, a human-built reverse-engineered experimental UFO combat saucer, strictly eye-level FRONT-FACING SYMMETRICAL wide horizontal silhouette (2:1 wide saucer proportion matching 2011 HD flying saucers, low front elevation — NOT steep top-down view), perfectly centered in frame. Unmistakably human industrial military hardware crafted from weathered brushed titanium-steel and matte slate-olive riveted armor plating with soft painterly bolted panel seams (NO black comic ink lines!), a recessed armored flight-deck visor slit trimmed with muted crimson-and-gold experimental test-aircraft bands, twin compact dorsal radio-telemetry antennas, twin aggressive metallic crimson-accented intake cowlings on the flanks, a bright glowing cobalt-azure and warm amber central ventral propulsion core, and THREE distinct recessed glowing electric-cyan (#38E8FF) perimeter energy tether socket ports (one on the far left rim, one on the far right rim, one on the upper-center dorsal crown arch). Rendered in smooth lineless 2.5D painterly digital game art style matching 2011 HD arcade saucers and military aircraft: completely LINELESS with NO black ink outlines, NO dark comic borders, NO cartoon lineart. Rich brushed-metal volumetric speculars, warm top-left desert sunlight, deep charcoal-steel undersides so it reads clearly on bright day sky and dark night sky. Isolated floating saucer on a 100% completely flat uniform solid pure #00FF00 neon green chroma-key background. CRISP CLEAN UN-OUTLINED EDGES, ZERO outer bloom onto green, ZERO exhaust smoke, ZERO drop shadow, ZERO text, generous empty solid #00FF00 margin on all four sides.

#### 8. `boss_relay_pod.png` (`1:1` -> `256×256` POT | `#00FF00` Green Key | `NEW` — `AEGIS RELAY POD`)
> 2D arcade video game sprite of a human-built Meridian Aegis Shield Relay Pod, strictly front-facing symmetrical compact 1:1 octagonal military energy buoy silhouette, centered in frame. Heavy brushed titanium-steel and dark slate-gunmetal octagonal armored capacitor casing reinforced with two chunky burnished amber-orange industrial bumper clamps on the top/bottom rims and weathered crimson test-hardware trim, housing a vivid luminous electric-cyan (#38E8FF) circular plasma coil reactor ring and bright white-cyan emitter core at dead center. Bright metallic top-left specular bevels ensure clear visibility against both daylight blue sky and dark night sky. Rendered in smooth lineless 2.5D painterly digital game art style matching 2011 HD arcade sci-fi hardware: completely LINELESS with NO black ink outlines, NO dark comic borders, NO cartoon lineart. Smooth painted brushed-metal shading and recessed glowing plasma depth. Isolated floating buoy on a 100% completely flat uniform solid pure #00FF00 neon green chroma-key background. CRISP CLEAN UN-OUTLINED EDGES, ZERO outer glow halo or sparks bleeding onto green, ZERO drop shadow, ZERO text, generous empty solid #00FF00 margin on all four sides.

#### 9. `boss_nightshade.png` (`16:9` -> `512×256` POT | `#00FF00` Green Key | `REDESIGN` — `NIGHTSHADE-9`)
> 2D side-scrolling arcade video game boss sprite of NIGHTSHADE-9, an extraterrestrial Harvester Armada inquisitor stealth prism-wing interceptor, strictly flat 90-degree ORTHOGRAPHIC 2D SIDE PROFILE FACING RIGHT (100% pure level side profile pointing straight horizontally RIGHT — ZERO 3/4 diagonal angle, ZERO perspective-splayed far wing, ZERO nose-down tilt!). Sleek predatory horizontal 2:1 blade-wing silhouette aligned cleanly left-to-right: razor-sharp forward-pointing predator nose beak on the far RIGHT with a focused recessed glowing scarlet-crimson (#FF2244) optical sensor slit; sculpted lacquered obsidian-charcoal and deep metallic royal-violet (#3E2963) faceted alien carapace fuselage matching glossy dark alien saucers; crisp bright cool silver-lavender (#9BA8CC) sunlit dorsal spine specular highlights and metallic upper bevel catchlights so the entire craft silhouette pops unmistakably against dark midnight-navy sky (#172235); twin compact glowing electric-cyan/violet holographic prism emitter crystals recessed along the upper and lower mid-hull; and sleek swept dorsal/ventral tail stabilizers with recessed glowing crimson-violet twin thruster vents on the far LEFT. Rendered in smooth lineless 2.5D painterly digital game art style matching 2011 HD glossy alien saucers: completely LINELESS with NO black ink outlines, NO dark comic borders, NO anime cel-shading. Smooth glossy lacquered metallic shading, strong top specular rim for night-sky visibility, tight focused emissive slits. Isolated floating spacecraft on a 100% completely flat uniform solid pure #00FF00 neon green chroma-key background. CRISP CLEAN UN-OUTLINED EDGES, ZERO flame trails, ZERO smoke, ZERO outer glow spilling onto green, ZERO drop shadow, ZERO text, generous empty solid #00FF00 margin on all four sides.

#### 10. `boss_archon.png` (`16:9` -> `512×256` POT | `#FF00FF` Magenta Key | `RESTYLE` — `ARCHON-ZERO`)
> 2D arcade video game final boss sprite of ARCHON-ZERO SOVEREIGN CORE, a monumental ancient cosmic Precursor dreadnought-ark, strictly eye-level FRONT-FACING SYMMETRICAL wide horizontal silhouette (2:1 wide proportion), perfectly centered in frame. Shares exact 1:1 material craftsmanship with SOLARIS-0: a grand stepped cathedral-like sculpted core forged from glossy dark obsidian-charcoal and matte warm antique pearl-ivory ceramic armor plates, flanked symmetrically left and right by sweeping armored twin burnished molten-gold crescent dreadnought wing-pylons, and dominated at exact dead center by a colossal recessed radiant electric-turquoise (#32F5D0) and solar-gold concentric reactor eye. IMPORTANT COMPOSITION RULE: leave clean open empty space above the top crown and below the bottom keel — DO NOT draw floating flat pancake rings above or below the hull (separate live orbital shard sprites orbit the vessel dynamically in-engine!). Rendered in smooth lineless 2.5D painterly digital game art style matching 2011 HD arcade spacecraft: completely LINELESS with NO black ink outlines, NO dark comic borders, NO fantasy RPG emblem linework, NO black filigree outlines. Smooth lush metallic gold, polished obsidian, and warm ceramic volumetric shading with dramatic top-left golden sunlight speculars and deep sculpted shadow depth. Isolated floating dreadnought on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP CLEAN UN-OUTLINED EDGES, ZERO outer bloom or golden mist spilling onto magenta, ZERO drop shadow, ZERO stars, ZERO particles, ZERO text, generous empty solid #FF00FF margin on all four sides.

#### 11. `boss_archon_shard.png` (`1:1` -> `256×256` POT | `#FF00FF` Magenta Key | `NEW` — `SOLAR-MONOLITH SHARD`)
> 2D arcade video game sprite of an ancient Precursor Solar-Monolith Orbital Shard, strictly symmetrical vertical sculpted blade-pillar pointing straight UPWARD, perfectly centered in a 1:1 square frame. Forged from the exact same materials as ARCHON-ZERO and SOLARIS-0: an angular tapered floating alien monolith-blade crafted from glossy dark obsidian and satin warm pearl-ivory ceramic plates, framed with beveled burnished molten-gold metallic outer ribs, split slightly down the center by a focused glowing electric-turquoise (#32F5D0) vertical resonance energy channel. Bright warm gold and ivory sunlit specular facets make it pop sharply on both daylight sky and midnight night sky. Rendered in smooth lineless 2.5D painterly digital game art style: completely LINELESS with NO black ink outlines, NO dark comic borders, NO cartoon lineart. Smooth sculptural 3D metallic and ceramic bevel shading. Isolated floating monolith shard on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP CLEAN UN-OUTLINED EDGES, ZERO outer glow or sparkles spilling onto magenta, ZERO drop shadow, ZERO text, generous empty solid #FF00FF margin on all four sides.

#### 12. `portrait_archon.png` (`1:1` -> `256×256` Opaque Portrait | `RESTYLE` — P0 Mandatory)
> Tight head-and-shoulders sci-fi video game comms portrait bust of ARCHON-ZERO, an awakened ancient Precursor sovereign intelligence, strictly symmetrical and centered in a 1:1 square frame. Sculpted tactile physical artifact (NOT flat minimalist vector art!): a weathered yet majestic carved glossy obsidian-black and matte antique pearl-ivory porcelain alien monolith mask with zero human facial features, subtle recessed metallic surface seams and sculpted bevel shadows, crowned behind by concentric floating brushed burnished-gold astrolabe rings catching rich warm metallic specular highlights. Embedded deeply in the center of the mask burns a faceted crystalline electric-turquoise (#32F5D0) diamond ocular prism casting soft volumetric cyan bounce light across the surrounding porcelain bevels. Deep atmospheric dark cosmic obsidian monolith-chamber background with soft out-of-focus golden light dust. Dramatic molten-gold (#FFD25A) and cool turquoise rim lighting. Painted 2.5D stylized semi-realistic arcade video game illustration matching classic 2011 sci-fi action cover art: rich sculpted digital brushwork, volumetric shading, grounded tactile materials, expressive lighting. NO flat minimalist vector art, NO thick black comic outlines, NO text, NO UI frame, NO borders, NO scanlines, NO watermark.

#### 13. `portrait_vex.png` (`1:1` -> `256×256` Opaque Portrait | `RESTYLE` — P0 Mandatory)
> Tight head-and-shoulders sci-fi video game comms portrait bust of ARCHIVIST VEX, an uncanny calculating extraterrestrial Harvester Armada fleet archivist turned 3/4 left, perfectly framed in a 1:1 square. Genuinely alien sculpted biomechanical extraterrestrial head — ZERO human nose, ZERO human lips, ZERO sunglasses! Smooth elongated pale silvery-chitinous cranium seamlessly integrated with a sleek dark lacquered-obsidian visor-helm housing narrow, deeply recessed twin piercing electric-cyan (#38E8FF) horizontal slit optics and delicate alien cranial sensor ridges. Wearing a structured high charcoal-violet ceremonial armored collar etched with faint luminous cyan telemetry lines. Dim shadowed alien mothership bridge background with softly blurred glowing cyan holographic rings. Strong high-contrast cold electric-cyan (#38E8FF) and bright pale silver rim lighting carving the alien silhouette clearly so it stays vividly readable at 48px mobile size. Painted 2.5D stylized semi-realistic arcade video game illustration matching classic 2011 sci-fi action cover art: rich sculpted brushwork, glossy biomechanical speculars, dramatic volumetric lighting. NO thick black comic ink outlines, NO cartoon supervillain look, NO text, NO UI borders, NO scanlines, NO watermark.

#### 14. `portrait_vance.png` (`1:1` -> `256×256` Opaque Portrait | `RESTYLE` — P0 Mandatory)
> Tight head-and-shoulders sci-fi video game comms portrait bust of CAPT. ELENA VANCE (callsign ICARUS-1), a hardened, fearless 33-year-old human experimental test pilot turned 3/4 left, perfectly framed in a 1:1 square. Grounded realistic painterly facial proportions and weathered grit (NOT glossy anime glamour, NOT poreless mobile-ad doll face!): sharp determined hazel eyes, faint brow tension, stray dark tied-back hair under a scuffed brushed-titanium and muted crimson-striped experimental flight helmet with its reflective amber-gold visor flipped up, wearing a rugged charcoal-slate armored flight suit collar with a tactical throat mic. Dim experimental prototype saucer cockpit background with softly blurred cobalt-blue and warm amber instrument glow. Dramatic cobalt-blue (#4DA6FF) and warm amber-gold rim lighting carving her helmet and cheekbone. Painted 2.5D stylized semi-realistic arcade video game illustration matching classic 2011 sci-fi action cover art: rich sculpted digital brushwork, grounded weathered skin and brushed-metal texture, volumetric contrast readable at 48px mobile size. NO anime style, NO thick comic ink outlines, NO heavy pen crosshatching, NO text, NO UI frame, NO scanlines, NO watermark.

#### 15–16. `portrait_kane.png` & `portrait_hale.png` (`KEEP + GRADE` in `pack_assets.py` — Optional P1 Repaint Prompts)
> - **Default v3 Recommendation:** **KEEP** existing `portrait_kane.png` & `portrait_hale.png` and run `pack_assets.py`'s unified `grade_portrait_cast()` pass (edge-preserving ink softening + unified black-floor `#080C14` + `+10%` shoulder/collar rim lift + subtle 12% vignette) — they already score `8/10` on readability & character cohesion (`V3_ART_AUDIT.md`).
> - **Optional P1 Full-Cast Repaint (if `@coordinator` prefers 100% zero-ink cast uniformity in the same batch):** Re-run `portrait_kane` (hardened 55yo intelligence director, steel-silver buzzcut, eyebrow scar, dark slate tactical greatcoat collar + brass compass pin, dark war room amber monitors, `#FF5533` rim) and `portrait_hale` (weary resolute 60yo President, swept silver-templed hair, charcoal suit, loosened crimson tie, glowing emerald-gold clearance card, subterranean concrete bunker, `#E8C85A` warm gold + faint emerald rim) using the exact `[STYLE_PORTRAIT_ARCADE]` suffix above with explicit `"NO black pen crosshatching, NO comic ink outlines"`.

---

## 3. `pack_assets.py` v3 POST-PROCESSING POLISH SPEC

Keep 100% pure Python 3.12 + Pillow (`Image`, `ImageFilter`, `ImageEnhance` — ZERO `numpy`/`cv2` dependency!), upgrading `scratch/reborn/assets/pack_assets.py` from `v2` (`12` assets) to `v3` (`16` assets) with **six deterministic post-processing & QA passes**:

### Pass 1 — Auto-Calibrated Chroma Matte + Soft Halo/Shadow Rejection (Upgraded `chroma_key_matte`)
- Retain `v2`'s corner/border median BG calibration (`sample_border_bg`), exterior 4-neighbor BFS flood-fill, and enclosed interior-hole BFS (critical for `ship6_hull` / `ship6_hangar_icon` floating gold-crescent gaps and `ship6_claw_open` / `ship6_claw_closed` mounting ring hole!).
- **Upgrade A — Bright Neutral/Off-Chroma Haze Catch:** AI generators occasionally produce a pale pink/lavender (`#FFCCFF`) or pale mint (`#CCFFCC`) 1–2 px outer mist around bright pearl-ivory/titanium silhouettes. Lower exterior edge transition threshold on `d == 1` (`ex >= 26 -> a = 0`, smooth ramp `ex 3..26`) and add a **pale-mist guard**: if `d <= 2` and `ex >= 12` AND pixel saturation is chroma-biased with `lum > 200`, attenuate alpha smoothly by `(26 - ex) / 14.0` before unmixing.
- **Upgrade B — Shared Claw Pivot Alignment Lock (`ship6_claw_open` & `ship6_claw_closed`):**
  - Add `align_mode: str` to `AssetSpec` (`"center"`, `"top"`, `"claw_pivot"`).
  - For both `ship6_claw_open` and `ship6_claw_closed`, compute a **shared uniform scale factor** from `ship6_claw_open`'s tight height (`avail_h = 232`, `pad_top = 12`, `pad_bottom = 12`) and lock both sprites' **top-most opaque ring center** to exact pixel `(128, 34)`! That guarantees `0 px` jump when toggling `clawState`!

### Pass 2 — 1 px Anti-Fringe Alpha Erosion & Inward RGB Color-Pull (`erode_and_defringe`)
Runs at high working resolution (`~1024–1280 px`) **immediately BEFORE `premultiply_resize()`**, completely eliminating BOTH white/grey halos on dark night sky (`#172235`) AND dark/colored halos on bright day sky (`#6FAEE0`):
1. **Soft 1 px Morphological Alpha Erosion (boundary pixels only):**
   - For every pixel with `0 < a < 255` touching an `a == 0` 4-neighbor: compute `min_nb = min(a_left, a_right, a_up, a_down)`. Replace `a_new = clamp(int(a * 0.55 + min_nb * 0.45) - 18)` (clamping `a_new < 10 -> 0`). This shaves off sub-pixel AI chroma contamination cleanly without creating jagged stair-steps!
2. **Inward Solid-Core RGB Pull (Color-Bleed Fix on Semi-Transparent Edges):**
   - For every surviving semi-transparent boundary pixel (`10 <= a < 245`), find the average RGB `(sr, sg, sb)` of all `a >= 245` solid interior pixels within a `5×5` (`radius=2`) window.
   - Replace the boundary pixel's RGB with `0.85 * solid_avg + 0.15 * unmixed_rgb`, followed by hard orthogonal despill (`g = min(g, max(r, b))` for green key; `r -= spill, b -= spill` for magenta key).
   - **Why this works on BOTH `#6FAEE0` AND `#172235`:** Straight-alpha edge pixels now carry the **exact clean material color of the solid hull right behind them**, NEVER pale chroma mist and NEVER darkened unmix noise!

### Pass 3 — Vanilla HD Palette, Contrast & Ink-Softening Grade (`grade_to_vanilla_hd`)
Runs strictly on foreground RGB (preserving alpha channel intact) using Pillow `ImageEnhance` + pixel LUTs:
- **Craft / Bosses / Satellites / Claws (`category in {"ship6", "boss", "satellite"}`):**
  1. Measure foreground `mean_lum`, `std_lum`, and `mean_sat` on `a >= 200` pixels.
  2. **Contrast Compression Guard:** If `std_lum > 56.0` (excessive comic-book punch vs vanilla `24–42`), apply gentle `ImageEnhance.Contrast(max(0.86, 54.0 / std_lum))` so lighting reads like smooth 2.5D painted metal instead of harsh cel art.
  3. **Luminance Range Normalization:**
     - If `mean_lum > 106.0` (e.g., over-bright plastic ivory `SOLARIS-0` like v2's `124.1`), apply gentle brightness `0.93` + warm ivory micro-tint `(1.01, 1.00, 0.97)` so ivory feels like satin ceramic matching vanilla's tonal weight!
     - If `mean_lum < 54.0` (dark craft risk on night sky `#172235`, e.g. `NIGHTSHADE-9`), apply gentle shadow-toe lift `c = int(c + (14 * (255 - c)) / 255)` on highlights/midtones to guarantee night-sky silhouette separation!
  4. **Saturation Harmony:** Clamp extreme oversaturation (`if mean_sat > 0.52`: `ImageEnhance.Color(0.90)`).
- **Portraits (`category == "portrait"`):**
  1. **Unified Black Floor & Portrait Visibility:** Lift crushed `#000000` shadows smoothly to `#080C14` (`r = max(8, r)`, `g = max(12, g)`, `b = max(20, b)` blended softly over darks `lum < 32`) so portraits blend seamlessly into our obsidian-glass `CommsBox` frame! Enforce `portrait_vex` foreground/overall luminance **`>= 82`** (per `#131`/`#132`) so Vex's alien visor-helm pops clearly at `40–54 px` mobile comms scale!
  2. **Cast Contrast Harmony:** Nudge contrast gently toward target `std_lum = 50.0` (clamped factor `0.90..1.10`) + soft `ImageFilter.SMOOTH` blended at `18%` opacity on kept `hale`/`kane` portraits to subtly soften harsh pen crosshatching without losing crisp eyes/scars!
  3. **Subtle Framing Vignette:** Smooth radial edge darkening (`12%` at corners, `0%` inside inner `68%` radius) focusing attention cleanly on the character's eyes/visor at `48×48 px` mobile scale!

### Pass 4 — Programmatic Vanilla Hangar Mint-Cyan Rim Glow (`apply_hangar_rim_glow`)
Replicates `upgrades_00`/`01`'s exact measured **`#55FFA8`** (`RGBA(85, 255, 168)`) mint-cyan tab halo in pure Pillow:
```python
def apply_hangar_rim_glow(im: Image.Image, glow_rgb=(85, 255, 168), dilate_size=11, blur_radius=5.0, strength=1.40) -> Image.Image:
    # 1. Extract alpha mask, dilate by MaxFilter(dilate_size), feather with GaussianBlur(blur_radius)
    alpha = im.getchannel("A")
    dilated = alpha.filter(ImageFilter.MaxFilter(size=dilate_size))
    blurred = dilated.filter(ImageFilter.GaussianBlur(radius=blur_radius))
    halo_a = blurred.point(lambda v: min(255, int(v * strength)))
    # 2. Build glowing mint-cyan RGBA layer and alpha-composite the crisp ship cleanly on top
    r_ch = Image.new("L", im.size, glow_rgb[0])
    g_ch = Image.new("L", im.size, glow_rgb[1])
    b_ch = Image.new("L", im.size, glow_rgb[2])
    halo = Image.merge("RGBA", (r_ch, g_ch, b_ch, halo_a))
    return Image.alpha_composite(halo, im)
```
- **Recommended Deployment (Zero Extra WebP, Exact Vanilla Two-Tier Parity!):**
  - Keep packed **`ship6_hangar_icon.webp` (`512×512`) CLEAN** (NO baked green halo) so the large Row-2 Hangar Hero Preview matches vanilla `upgrades_00`/`01`'s clean borderless hero ships 1:1!
  - In **`ShipBridge.Ship6TabImage.paint(g)`** (the small Row-1 Hangar Ship Tab ONLY), render the `#55FFA8` mint-cyan rim glow dynamically using **4 subtle `±2 px` cardinal additive passes** (`0x5555FFA8`, `drawSide * 1.05`, `BLEND_ADDITIVE`) directly behind the normal `ship6_hangar_icon` pass! Cost: `4` `Sprite` slots in Hangar only (`0.2%` of `2048`), `0` extra WebPs, 100% vanilla parity!
  - Still expose `--bake-hangar-glow` in `pack_assets.py` (with `pad=28` so the halo never clips edges) as an instant 1-flag fallback if ever desired!

### Pass 5 — Premultiplied LANCZOS Downsample + 6-Pass RGB Edge-Bleed + 2 px Rotation Safe Margin
- Retain `premultiply_resize()` (`Image.Resampling.LANCZOS`), guaranteeing zero dark resize halos.
- Enforce **`pad >= 14 px`** on all sides (always well above the `2 px` transparent border required by `glGraphics.drawSpriteRotated`'s `u+1, v+1, w-2, h-2` UV inset).
- Upgrade `alpha_edge_bleed()` from `4` passes to **`6` passes** (covers `GL_LINEAR` bilinear filtering even when camera zooms out to `0.35×`!), saved with WebP **`quality=92, method=6, exact=True`**.

### Pass 6 — Automated Hitbox Alpha-Bounds Export & Dual-Sky Visual QA Gates (`validate_packed_webp`)
Every run of `pack_assets.py` automatically outputs **`scratch/reborn/assets/packed/hitbox_bounds.json`** AND prints copy-ready Java 16.16 FP hitbox constants!
- **Solid Alpha Bounds Measurement (`a >= 128`):**
  - Computes `bbox = (x0, y0, x1, y1)`, normalized fill ratios `w_frac = (x1 - x0 + 1) / target_w`, `h_frac = (y1 - y0 + 1) / target_h`, centroid offset `(dx_norm, dy_norm)`, and **inscribed 92% elliptical hitbox half-axes**:
    - `BOSS_HIT_HALF_W[i] = int(BOSS_WORLD_W[i] * w_frac * 0.46)`
    - `BOSS_HIT_HALF_H[i] = int(BOSS_WORLD_H[i] * h_frac * 0.46)`
  - Eliminates manual hitbox guessing forever — every boss & satellite hitbox matches its visible painted hull 1:1!
- **4 Strict Automated Fail-Loud QA Gates Added to `validate_packed_webp()`:**
  1. **Zero Black-Ink Gate (`pitch_black_edge_pct`):** Inspect all outer 2 px foreground edge pixels (`a >= 64` within 2 px of `a == 0`); **WARN if `> 20%`** and **FAIL if `> 32%`** have `lum < 22` (unless dark obsidian craft like `boss_nightshade`, which gets a `<= 38%` cap + mandatory dorsal bright-rim check!). Guarantees comic-ink regressions are impossible!
  2. **Tighter Chroma-Fringe Gate:** Residual chroma excess on `8 < a < 240` pixels must be **`<= 24`** (tightened from `32`).
  3. **Dual-Sky Halo & Contrast Gate (`#6FAEE0` Day Sky + `#172235` Night Sky):**
     - Composite the packed sprite over solid `#6FAEE0` (day) and `#172235` (night).
     - Verify outer 1 px transition ring never exhibits a bright white/grey halo spike (`ring_lum > interior_edge_lum + 38` on `#172235`).
     - Verify **Night-Sky Separation:** Mean luminance of top 35% of opaque hull pixels must be **`>= 58`** (at least `+27` above `#172235`'s `lum=31`) so NO boss or drone can disappear at night!
  4. **Total Bundle Budget Gate:** Strictly `<= 16` WebPs, `100%` POT dimensions, `0` corner alpha leaks, total packed size **`<= 1,536 KB`**.

---

## 4. OPENGL ES 1.1 PROCEDURAL VFX UPGRADE BLUEPRINT

### 4.1 Verified Engine Laws (From `glGraphics.java`, `BatchGLRenderer.java`, `SimpleGLRenderer.java`)
1. **Verified Native Additive Primitives:** `SimpleGLRenderer.setGLBlendMode(gl, 1)` sets `glBlendFunc(GL_SRC_ALPHA, GL_ONE)` globally for **`Sprite`, `SpriteEx`, `Line2D`, AND `Triangle2D`**! Always switch via `GfxBridge.syncBlendMode(g, RebornGfx.BLEND_ADDITIVE)` and group all additive draws into **1 contiguous block per pass**, restoring `BLEND_NORMAL` via `RebornGfx.resetGraphicsState(g)` at exit (costs only **2 `BlendMode` slots** per pass!).
2. **Verified GPU Draw-Call Batching (`BatchGLRenderer.java:79–117`):**
   - **Connected Polylines (`Line2D`):** Emitting consecutive `g.drawLine(prevX, prevY, nx, ny)` in the **same color** merges all segments into **1 `GL_LINE_STRIP` draw call**! Always finish a full polyline/ring/tether in one color before switching colors.
   - **Same-Color Polygons (`Triangle2D`):** Consecutive `g.fillTriangle(...)` / `g.fillRect(...)` of the **same color** merge into **1 `GL_TRIANGLES` draw call**!
3. **ZERO Naked Pixel Squares & ZERO Axis-Broken Offsets (`V3_ART_AUDIT.md` Fix):**
   - **BANNED:** Raw `fillRect` dots/squares (`4×4`, `6×6`, `10×10`, `28×28` energy orbs), `moreHoriz` 45° snapping, and `y ± 1` non-perpendicular beam/lance offsets.
   - **REQUIRED:** Solid filled rotated **diamond star-flares** (`2 Triangle2D`s = 1 rotated diamond!), solid **true-normal filled ribbon quads** (`2 Triangle2D`s using exact `(-sinA, cosA)` normals — zero railroad gaps!), and velocity-aligned **chevron darts**.
4. **ZERO `fillRectVertexColoured` Usage:** Keeps `Triangle2DVertexColoured` at **`0 / 1024`** — eliminating any `0xAABBGGRR` vs `0xAARRGGBB` color bugs permanently.
5. **ZERO Per-Frame Allocations & Throttled `Effects` Spawns:** All coordinates live in pre-allocated static `int[]` scratch buffers; all world radii scale via `worldMetersToScreenPx()` (never `BaseScreen.getScaledX()`); continuous `Effects.create()` emitters strictly throttle to `90–180 ms` (`< 22` of `400` pool slots!).

---

### 4.2 Boss Encounter Procedural VFX Blueprint (`RebornBosses.paintWorld`)

Exact Z-Order inside `RebornBosses.paintWorld(fgolGraphics g)`:
`[1. Directional Thruster Exhaust Plumes]` -> `[2. Active Beams / Telegraphs]` -> `[3. Boss Hull + Hit Flash + Mirror-Clones]` -> `[4. Orbiting Satellites + Grab Brackets + Plasma Tethers]` -> `[5. Progressive Damage Arcs + Glitching Shield / Phalanx Arcs + Expanding Shockwaves]` -> `[6. RebornGfx.resetGraphicsState(g)]`.

#### A. Directional Thruster Exhaust Plumes (Drawn BEHIND Hull, Additive)
- **Geometry:** For each engine nozzle `(nx, ny)` derived from boss world position, `bossFacingRight`, and `bossRot`, compute exhaust direction `(ex, ey)` opposite nozzle orientation and length `len = baseLen * (0.85 + 0.35 * jitter + velBoost)` (20 Hz deterministic integer flicker!).
- **2 Nested Additive `fillTriangle` Cones per Nozzle (`2 Triangle2D`s / nozzle):**
  - Outer Plume (`1 Tri`): Apex at `(nx + ex*len, ny + ey*len)`, base `(nx ± px*halfW, ny ± py*halfW)` in faction color (`0x77FF6A20` Valkyrie twin angled rear-left VTOL nozzles; `0x773FA8FF` Icarus ventral core; `0x77DD33FF` Nightshade twin rear tail jets; `0x77FFD25A` Archon ventral solar glow).
  - Inner Hot Core (`1 Tri`): `0.55×` length & `0.50×` width in `0xDDFFF4CC` (warm) or `0xDDE0FFFF` (cool).
- **Valkyrie Ventral Hive-Bay Launch Flare:** For `0.45 s` whenever a new Wasp-Drone launches from Valkyrie's belly bay, emit an expanding warm amber downward light cone (`2 Triangle2D`s in `0x66FF9922` + `1` `Effects.create(26, 1, bayPos, 78643)` flash!).
- **Max Cost:** `4 Triangle2D`s (`2` nozzles × `2` cones).

#### B. Orbiting Drones, Relay Pods, Monolith Shards & Mirror-Clones
1. **Live Satellite Sprites (`<= 4` units: `boss_drone_valkyrie`, `boss_relay_pod`, `boss_archon_shard`):**
   - Rendered via `RebornGfx.drawSprite(...)` (`1 SpriteEx` each) at zoom-scaled world size (`3.4m` Drone, `3.2m` Relay Pod, `3.8m` Monolith Shard).
   - **State-Specific Visual Signifiers (Instant Zero-Text Readability!):**
     - **`STATE_ORBIT` (Grabbable Signifier):** Subtle pulsing **4-corner tactical grab bracket** (`8 Line2D`s, `4` short L-corner ticks pulsing `±2 px` sinusoidally via `sinLut`) in `#CCFFE066` (Valkyrie Drones) / `#CC38E8FF` (Icarus Pods) / `#CCFFD25A` (Archon Shards) whenever the boss defense is active or the satellite is within `16 m` of the player!
     - **`STATE_DIVE_OR_MINE`:**
       - *Valkyrie P2 Diving Drone:* Crisp `0.85 s` crimson lock-on sightline (`1 Line2D` `#BBFF3344`) + glowing amber thruster wedge (`1 Tri`).
       - *Archon P3 Fracture-Shard Proximity Mine:* Pulsing crimson-gold double countdown hazard ring (`12 Line2D`s alternating `#EEFF4433` / `#EEFFD25A` accelerating as fuse drops below `1.5 s`!).
     - **`STATE_STUNNED`:** Sputtering electric cross-sparks (`4 Line2D`s jittering at 16 Hz in `#EEFFEE55` + `Effects.create(22, 1, satPos, 49152)` every `220 ms`).
     - **`STATE_GRABBED` (Held in Player Claw!):** Frantic electric struggle arcs (`6 Line2D`s jagged mini-ring around satellite in `#EE38E8FF` / `#EEFFD25A`) + `1` pulsing additive sprite flash (`+1 SpriteEx`) so holding a live enemy drone feels electrifying!
     - **`STATE_THROWN` (Whip-Comet Trail!):** `3` tapering velocity-aligned additive comet streaks behind `proxy.fpPos` (`3 Line2D`s: center `#FFFFFFFF`, flanks `#BBFFD25A` / `#BB38E8FF`) + `Effects.create(23, 1, satPos, 49152)` every `70 ms`!
2. **Nightshade-9 Holographic Mirror-Clones (`2` Clones — ZERO Extra Textures!):**
   - Each active clone draws `boss_nightshade` via `RebornGfx.drawSprite(...)` (`BLEND_ADDITIVE`, tint `0x7770D8FF` alternating subtly with `0x66B858FF`, `±2 px` horizontal jitter every `90 ms`) + **`3` crisp horizontal glitch scanlines** (`3 Line2D`s in `#AA90F4FF` spanning `drawW * 0.85` at rotating vertical offsets).
   - **Real Nightshade Thermal Flare Tell:** `0.85 s` before firing, real Nightshade emits a sharp **crimson diamond thermal flare** (`2 Triangle2D`s `#EEFF2244` + `2 Triangle2D`s `#FFFFFFFF` inner diamond) at its beak optic so attentive players spot the real craft immediately!
   - **Decoy Shatter Neural-Feedback Arc (`0.45 s` burst when a clone is smashed):** Connects shattered clone `(dx, dy)` straight to REAL Nightshade `(bx, by)` with a **6-segment crackling cyan lightning bolt** (`12 Line2D`s: outer `#9938E8FF` + core `#FFFFFFFF`) + `1` pulsing crimson **`TARGET REVEALED`** diamond reticle (`4 Line2D`s) around the real Nightshade!

#### C. Crackling Plasma Tether Beams (Mothership/Icarus/Archon <-> Satellites)
Used for **Icarus <-> 2–3 Relay Pods** (electric cyan-gold), **Archon P2 Phalanx Shard <-> Adjacent Shard** (molten gold-turquoise ring walls, `<= 4` links), and **Valkyrie Bay-Overload Link** (brief amber tether during drone launch):
- **Fast Zero-Alloc Integer Lightning Generator (`drawPlasmaTether(g, x0, y0, x1, y1, seed, outerArgb, coreArgb, segments)`):**
  - `segments = 5` (`6` vertices: `t = 0/5 .. 5/5`). Compute unit perpendicular `(px, py)` once.
  - Refresh integer hash `seed = (clockMs / 45) ^ (satIdx * 7919)` every **`45 ms`** (~22 Hz organic crackle, identical smoothness on 60 Hz & 120 Hz!).
  - For interior vertices `k = 1..4`: perpendicular displacement `disp = (((hash(seed, k) % 15) - 7) * ampPx) / 7` (`ampPx = 5..8 px` zoom-scaled; taper by `0.6×` at `k=1,4`).
  - **Pass 1 (Outer Sheath — 1 `GL_LINE_STRIP` batch):** `5` connected `Line2D`s in additive `outerArgb` (`0x9938E8FF` Icarus / `0x99FFD25A` Archon Phalanx / `0x88FF8833` Valkyrie).
  - **Pass 2 (Hot Inner Filament — 1 `GL_LINE_STRIP` batch):** `5` connected `Line2D`s displaced by `0.45×` independent hash in `coreArgb` (`0xEEFFFFFF`).
  - **Anchor Socket Glow Diamonds:** `1` tiny rotated diamond (`2 Triangle2D`s) pulsing at the boss port and satellite core.
- **Cost per Tether:** `10 Line2D` + `2 Triangle2D` -> **Peak `40 Line2D` + `8 Triangle2D`** for `4` simultaneous Archon Phalanx links!
- **Tether Snap Effect:** On grab/slam snap, spawn `Effects.create(37, 3, satPos, 85196)` (vanilla electric saucer-arc!) + `0.25 s` whipping half-tether recoil (`5 Line2D`s).

#### D. Progressive Hull Damage Stages & Glitching Shield
Visualizes boss wear directly on the hull with zero UI clutter:
- **Stage 1 (`65% -> 31% HP` — Hull Breached):**
  - Every `160 ms` (throttled timer `fpDmgFxTimer`): spawn `1×` `Effects` preset `12` (`ePresetLowHealthSmokeTrail`, `scale = 65536`) + `2×` preset `23` (`ePresetFireySpark`, `scale = 49152`) at deterministic hull socket offsets.
  - Every `260 ms` (for `90 ms` duration): `1` small 2-segment amber spark crackle (`2 Line2D`s `#DDFFAA33`) on hull flank.
- **Stage 2 (`<= 30% HP` — Critical Core Failure):**
  - Every `110 ms`: spawn `1×` preset `8` (`ePresetBlackSmokeTrail`) + `2×` preset `44` (`ePresetRedSpark`) + every `330 ms` `1×` preset `36` (`ePresetShipSparkSmall`, vanilla blue/electric saucer arc!).
  - Procedural **Critical Hull Overload Arcs:** `2` jagged 3-segment additive lightning arcs (`6 Line2D`s in `#EEFF3344` + `#EEFFFFFF`) leaping across the boss silhouette, jittering every `55 ms`.
  - **Glitching Shield Rendering:** Whenever `defenseActive && hpPct <= 30`, the boss's defense ellipse intentionally **skips 3 rotating arc gaps** (`if (((i + glitchPhase) % 5) == 0) continue;`) and modulates alpha sinusoidally `0x44..0xEE` — visibly telegraphing an unstable, failing barrier!

#### E. Gap-Free Solid Solar Beam & Upgraded Concentric Telegraph (`V3_ART_AUDIT.md` Fix)
1. **Upgraded Telegraph Charge-Up (`paintTelegraphVisuals`):**
   - **2 Counter-Rotating Concentric Contracting Rings** (`12 + 8 = 20 Line2D`s): outer faction-colored ring contracting `maxR -> minR`, inner white-gold octagon (`0.62×` radius) rotating opposite direction!
   - **Charging Diamond Core** (replaces v2's bare `+` sign!): `2` nested rotated diamonds (`4 Triangle2D`s: outer faction glow `0x88` + inner blazing `#FFFFFFFF`) scaling smoothly with `progFP`!
   - **3-Layer Directional Danger Laser** (Archon Solar Beam / Nightshade Rail-Lance): True perpendicular `(-sinA, cosA)` `±2 px` outer crimson warning rails (`2 Line2D`s `#66FF3344`) + pulsing center ray (`1 Line2D` `#EEFFFFFF`, rapid 16 Hz strobe in final `0.25 s`) + 4-tick rotated diamond lock reticle (`4 Line2D`s) at terrain/target endpoint!
   - **Total Telegraph Cost:** `27 Line2D` + `4 Triangle2D`.
2. **Gap-Free Solid Archon Solar Beam (`paintArchonBeam`):**
   - Replaces v2's 9 railroad-track wires with **3 nested solid filled rotated ribbon quads (`6 Triangle2D`s total!)** built from exact perpendicular `(-sinA, cosA)` normals along `(sx, sy) -> (ex, ey)`:
     - Layer 1 — Outer Molten-Gold Sheath (`2 Tri`, `halfW = halfPx * 1.15`, `0x66FFD25A`, `BLEND_ADDITIVE`).
     - Layer 2 — Radiant Turquoise Mantle (`2 Tri`, `halfW = halfPx * 0.62`, `0xCC32F5D0`, `BLEND_ADDITIVE`).
     - Layer 3 — Blazing White Solar Core (`2 Tri`, `halfW = max(2, halfPx * 0.28)`, `0xFFFFFFFF`, `BLEND_ADDITIVE`).
   - **2 Helical Crackling Plasma Edge Arcs** (`12 Line2D`s total: 6 segments weaving along each side of the beam in `#AAFFF2AA`).
   - **Emitter & Ground Impact Diamond Star-Flares** (`4 Triangle2D`s + `4 Line2D`s cross spikes at muzzle and terrain hit point, replacing bare 8-seg octagons!).
   - **Total Beam Cost:** `10 Triangle2D` + `16 Line2D` (cheaper AND 10× more solid than v2!).

#### F. Shockwave Expanding Double-Rings (Shield Shatter & Heavy Stagger)
- Triggered on `shatterBossDefense()`, `HIVE OVERLOAD!`, `AEGIS SHATTERED!`, `MIRAGE CRASHED!`, and `MONOLITH SHATTER!` (`fpShockwaveTimer` decays `0.45 s -> 0.0 s`):
  - **Ring 1 (Leading Blast Wave):** 16-segment connected additive `Line2D` ellipse expanding `0.45× -> 2.10×` boss width, smooth fade `0xEE -> 0x00` in white-tinted faction color.
  - **Ring 2 (Trailing Harmonic Wave):** 12-segment connected additive `Line2D` ellipse at `0.76×` radius in pure faction color.
  - **4 Radial Impact Burst Streaks:** `4 Line2D`s shooting outward during the first `0.15 s` + `1` vanilla `Effects.create(38, 1, bossPos, 114688)` painterly warp ring!
- **Peak Cost:** `32 Line2D`s.

#### G. Bonus — Power-Gated Sector Containment Barrier VFX (`@playtester-progress` `#129` Synergy)
Whenever the player flies within `28 m` of a locked Sector Defense Perimeter (`borderWorldX`, e.g., Canyon / City / Area 51 clearance gate):
- Render a vertical **Meridian Containment Energy Wall** spanning `skyTopY .. groundY` at `borderWorldX`:
  - Translucent crimson-amber field curtain (`1` narrow vertical `fillRect` = `2 Triangle2D`s in `0x30FF3344`, width `10 px`).
  - Crisp framing rails (`2 Line2D`s in `0xDDFF4455`).
  - `3` upward-scrolling warning chevron bands (`6 Line2D`s in `0xBBFF8844`).
  - When saucer distance `< 6 m`: `1` crackling vertical plasma arc (`6 Line2D`s in `0xEEFFFFFF`) + sparks on repulsion (`Effects.create(37, 2, player.fpPos, 65536)`).
- **Peak Cost (only when near a locked gate):** `14 Line2D` + `2 Triangle2D`.

---

### 4.3 6 Ships Visual Identity in Flight (`RebornShipSystems` + `ShipBridge`)

Every ship gets a **distinct, subtle, non-cluttering flight signature** (hull aura + claw/chain accent) rendered in one additive sub-block inside `RebornShipSystems.drawWorldOverlay()` (reading existing `player.links[i].fpPosCentre` — zero allocations!), PLUS upgraded **ability-unique module VFX** fixing every flaw in `V3_ART_AUDIT.md`:

#### A. Per-Ship Always-On Flight & Chain Signatures (Only 1 Ship Active at a Time!)

| Ship | Accent Color | Subtle Chain & Claw Flight Accent (when `chainState != 0`) | Subtle Hull-Aura & Motion Signature | Peak Cost |
| :--- | :---: | :--- | :--- | :---: |
| **0: SCOUT** | Telemetry Cyan `#38E8FF` | Traveling cyan telemetry pulse diamond gliding down `links[0..9]` (`2 Tri`) + crisp 3-segment cyan **whip-deflect arc** trailing claw when `velClaw > 20 m/s` (`6 Line`) | Twin sleek curved cyan **speed arcs** hugging flanks when flying `> 75%` top speed (`8 Line`) | `14 Line`, `2 Tri` |
| **1: MUSTAX** | Kinetic Amber `#FF9933` | Heavy amber energy clamp-brackets framing held reinforced vehicles (`4 Line`) + occasional warm spark glint on chain links | Twin subtle ventral orange thrust wedges (`2 Tri`) + `0.30 s` expanding amber kinetic pulse ring (`10 Line`) on heavy grab/throw release | `14 Line`, `2 Tri` |
| **2: HORNET** | Emerald-Teal `#32FF9A` *(visually distinct from Scout cyan!)* | Sleek emerald laser-sight hairline down the extended `15.5 m` sniper chain (`5 Line`) + crisp 4-corner **emerald target reticle** (`8 Line`) softly bracketing the nearest airborne threat within range | **Upgraded Velocity-Reactive Slipstream Chevrons** (`6 Line` tapered swept Mach wings behind saucer, replacing v2's 3 rigid lines!) during High-Speed Evasion (`>= 85%` speed) | `19 Line`, `0 Tri` |
| **3: TALONATOR** | Gravity Violet `#BB66FF` | Rotating violet **gravity-lens ring** (`10 Line`) around `fpPosClawGrab` visually revealing the enlarged `1.35×` grab radius! | Soft translucent downward violet tractor cone (`2 Tri`) when carrying heavy vehicles (`mass >= 3.0`) + dual expanding crater shockwaves on heavy slam | `10 Line`, `2 Tri` |
| **4: XENOCLAW** | Bio-Crimson `#FF3355` | **`3` crimson bio-siphon energy diamonds (`6 Tri`)** streaming UPWARD along `links[9 -> 0]` toward the saucer during `0.50 s` rapid abduction & after `+8 HP` Vampire Leech! | Subtle pulsing crimson predator glint arcs on lower rim (`6 Line`) + `0.35 s` crimson siphon halo burst (`10 Line`) on heal trigger | `16 Line`, `6 Tri` |
| **5: SOLARIS-0** | Molten Gold `#FFD25A` + Turquoise `#32F5D0` | **TRUE 2-State Articulated Claw Swap** (`ship6_claw_open` when `clawState == 0/3` -> **`ship6_claw_closed`** when `clawState == 1/2`, with `1.06×` snappy closing flare!) + **burnished-gold chain-link tint (`0xFFFFDC88` on `ObjPlayer.paint` link `AnimSprite`, 0 extra textures!)** + **golden-turquoise harmonic chain conduit** (`5 Line` along `links[0..9]` harmonizing links 1:1 with hull & claw per `#132`!) + true-normal curved plasma grip arc across closed tips (`3 Line` + `2 Tri` diamond, fixing v2's `ly±1` bug!) | **Golden-Cyan Solar Thruster Shimmer** (2 nested ventral additive shimmer triangles `2 Tri` reacting to velocity) + **Upgraded Solar Aegis Ready Halo** (12-seg gold ring `12 Line` with **2 sleek 4-point turquoise diamond glints** `4 Tri`, replacing v2's `4×4` pixel squares!) | `20 Line`, `10 Tri`, `2 SpriteEx` |

#### B. Upgraded Tactical Module VFX (Fixing Every `V3_ART_AUDIT.md` Wireframe/Square Bug!)
1. **EMP Disrupter (`SCOUT`):** Replaces plain circle with **16-vertex jagged crackling lightning ring** (`16 Line2D`s with 20 Hz radial perturbation `#EE38E8FF`) + smooth inner white-cyan echo ring (`12 Line2D`s `#88FFFFFF`) + `Effects.create(37, 2, empOrigin, 85196)`. *(Cost: `28 Line`)*
2. **Kinetic Pulse (`MUSTAX`) & Crater (`TALONATOR`):** Concentric **double shock-rings** (`16 + 12 = 28 Line2D`s) + `4` radial force ticks (`4 Line2D`s) in molten amber `#EEFF9933` / `#AAFFDD66`. *(Cost: `32 Line`)*
3. **Precision Lance (`HORNET`):** Replaces axis-broken `y±1` lines with **velocity-aligned true-normal tapered lance quads** (`2 Triangle2D`s in `#CCFF55CC` + `1 Line2D` bright `#FFFFFFFF` core per bolt, `4` bolts max -> `8 Tri` + `4 Line`!). Never collapses vertically!
4. **Gravity Well (`TALONATOR`):** Replaces generic circles with **3 counter-rotating inward-curling spiral arms** (`3 × 6 = 18 Line2D`s spiraling inward `#CCBB66FF` / `#EE38E8FF`) + pulsing violet-white **diamond singularity core** (`4 Triangle2D`s). *(Cost: `18 Line`, `4 Tri`)*
5. **Micro-Swarm (`XENOCLAW`):** Replaces `6×6` red squares with **velocity-aligned pointed dart chevrons** (`1 Triangle2D` crimson arrowhead + `1` smaller gold core `Triangle2D` + `2 Line2D` fading plasma tail per seeker, `5` seekers max -> `10 Tri` + `10 Line`!).
6. **Singularity Beam (`SOLARIS-0`):**
   - *Charge (`0.35 s`):* Replaces the **`28×28` yellow box** with **`6` converging radial golden-turquoise intake rays** (`6 Line2D`s pulling into `beamStart`) + crisp pulsing rotated diamond core (`4 Triangle2D`s) + aiming hairline (`1 Line2D`).
   - *Firing (`1.40 s`):* Replaces `moreHoriz` railroad wires & `10×10` white box with **3 nested true-normal solid filled ribbon quads (`6 Triangle2D`s: gold sheath -> turquoise mantle -> white core)** + `6` crackling edge sparks (`6 Line2D`s) + **diamond star-flare** at `beamEnd` (`4 Triangle2D`s)! *(Cost: `10 Tri`, `7 Line`!)*

---

### 4.4 Sleek Beveled Glossy-Frame Sci-Fi Arcade UI / HUD Spec (`RebornUiPanel`)

Create ONE shared zero-allocation utility class **`com.fgol.reborn.RebornUiPanel`** used uniformly by **`CommsDialogUI`**, **`CampaignHud`** (`WorldRadar`, `PauseDossier`, `MapDossier`), **`RebornBosses`** (`Boss.HPBar`, Edge Badge), and **`RebornShipSystems`** (`ModulePill`, `BoostPills`) — elevating every flat `#09111C` rectangle into a **glossy beveled arcade panel** that belongs natively next to vanilla `game_00` / `upgrades_01`!

#### A. Shared `RebornUiPanel.drawArcadePanel(g, x, y, w, h, cut, accentArgb, alpha, heroStyle)` Anatomy
All alphas scale smoothly by `alpha / 255` (preserving `CommsDialogUI`'s smooth enter/exit fade!):
1. **Grounded Soft Drop Shadow (`+2 px` right, `+3 px` down, `0x55000000`):** `1` chamfered shadow body (`2 Tri`) lifting the panel cleanly off bright Nevada skies.
2. **Chamfered Smoky Obsidian-Slate Glass Body (`0xDC0C1522`, corner cut `cut = 4 px` HD / `2 px` SD):**
   - Center rect `(x, y+cut, w, h-2*cut)` + top cap `(x+cut, y, w-2*cut, cut)` + bottom cap `(x+cut, y+h-cut, w-2*cut, cut)` + `4` 45° corner bevel `fillTriangle`s = **`10 Triangle2D`s** (all same color -> **1 GPU batch!**).
3. **Vanilla-Style Upper Glossy Arcade Sheen (top `36%` of panel height):**
   - Translucent ice-white upper glass band `(x+cut, y+1, w-2*cut, h*36/100)` in `0x18FFFFFF` + crisp `1 px` top inner specular highlight line `(x+cut, y+1, w-2*cut, 1)` in `0x42FFFFFF` = **`4 Triangle2D`s**.
4. **Lower Recessed Depth Shade (bottom `20%`):** `1` subtle dark lip `(x+cut, y+h-h/5, w-2*cut, h/5-1)` in `0x2A03060B` = **`2 Triangle2D`s**.
5. **Glowing Faction Accent Stripe + Inner Core:**
   - Top/left luminous faction bar (`3 px` HD / `2 px` SD) in `accentArgb` + `1 px` white-tinted inner gleam (`0x66FFFFFF`) = **`4 Triangle2D`s**.
6. **Chamfered Outer Bevel Frame (`8` connected `Line2D`s -> `1` `GL_LINE_STRIP` batch!):**
   - Traces all 8 chamfered octagon edges in subtle mint-tinted slate (`0xAA4A7B8C`, or `0xCC55FFA8` on primary focus borders to echo vanilla `game_00`!).
7. **Hero Corner Tech Brackets (`heroStyle == true` only — `CommsBox`, `MapDossier`, `PauseDossier`):**
   - `4` crisp `6 px` bright faction-colored L-brackets hugging corners (`8 Line2D`s, optional pulsing top accents).
- **Primitive Cost:**
  - **Full Hero Panel (`heroStyle=true`):** `22 Triangle2D` + `16 Line2D`.
  - **Compact HUD Panel (`heroStyle=false`, `cut=2..3`, skips lower lip & brackets):** `14 Triangle2D` + `8 Line2D`.

#### B. Per-Widget Polish Upgrades (Replacing Every Flat Rect & 1-Bit Blink!)
1. **`CommsDialogUI` (`CommsBox`):**
   - Uses `drawArcadePanel(..., heroStyle=true)` with bold 4px left faction stripe + subtle glow line.
   - **Recessed Portrait Socket:** Inner dark bezel (`2 Tri`) + `4` glowing corner brackets (`8 Line2D`s) around `RebornGfx.drawPortrait()` + delicate top glass glint (`1 Line2D` `0x33FFFFFF`) across the top of the portrait!
   - **Live Animated 3-Bar Voice Equalizer (Replaces 1-Bit Blinking Square!):** Beside the `COMMS` tag, draw `3` slender vertical audio bars (`6 Triangle2D`s) whose heights oscillate smoothly via `sinLut(pulseClockMs)` at 3 staggered phases (`0°, 110°, 230°`) in `accentArgb`, pulsing smoothly while transmitting!
2. **`CampaignHud` (`WorldRadar`):**
   - Uses compact `drawArcadePanel(..., cut=3, heroStyle=false)` with luminous top objective-color accent strip.
   - Recessed dark radar channel (`2 Tri` + `4 Line`) with subtle landmark graduation ticks (`4 Line`).
   - **Upgraded Non-Square Blips (Sinusoidal Smooth Pulse, Zero 1-Bit Blink!):**
     - *Objective Beacon:* Glowing gold **rotated diamond** (`2 Tri` `#FFFFD25A`) + smooth sinusoidal outer halo diamond (`2 Tri` alpha `0x30..0x88`).
     - *Active Boss Blip:* Pulsing crimson **downward warning chevron** (`2 Tri` `#FFFF3344` + smooth outer halo `2 Tri`).
     - *Player Blip:* Crisp **cyan-white saucer chevron** (`2 Tri` `#FF38E8FF` + `2 Tri` `#FFFFFFFF` core).
     - *Locked Sector Gate Tick (if present):* Crimson vertical barrier pip (`1 Line2D`).
3. **`RebornBosses` (`Boss.HPBar` & Offscreen Edge Badge):**
   - Uses compact `drawArcadePanel(..., cut=3, heroStyle=false)` with smooth pulsing border when boss is `< 30% HP`.
   - **Glossy 2-Tone Enamel HP Fill:** Dark recessed track (`2 Tri`) -> warm molten-gold trailing damage bar (`2 Tri`) -> live faction HP fill (`2 Tri`) -> **bright `0x55FFFFFF` upper-45% specular gloss strip** (`2 Tri`) over the filled width!
   - **Diamond Phase Notches:** Crisp dark-bordered gold pips at `50%` (or `65%` & `30%` on Archon).
   - **Offscreen Edge Indicator Badge:** Compact chamfered pill (`10 Tri` + `6 Line`) + **pointing directional arrow triangle** (`1 Tri` pointing `<` left or `>` right) with smooth `sinLut` alpha pulse!
4. **`CampaignHud` (`Map.Dossier`, `Pause.Dossier` & `TARGET` Map Badge):**
   - Uses `drawArcadePanel(..., heroStyle=true)` with faction header strip, glowing horizontal divider, and **glossy beveled 6-Pip Mystery Clue cells** (each unlocked pip draws dark socket + molten-gold core + `1 px` top white gloss highlight).
   - **`TARGET` Map Pin Badge:** Chamfered golden-glass pill (`10 Tri` + `8 Line`) + sleek **downward pointer triangle** (`1 Tri`) anchoring directly onto the active Chapter Drop Zone pin!
5. **`RebornShipSystems` (`ModulePill`, `CooldownBar`, `BoostPills`, `PhaseFocus` Frame):**
   - Upgrade `ModulePill` and active `BoostPills` to compact `drawArcadePanel(..., cut=2)` with glossy 2-tone cooldown/duration bars (upper `0x44FFFFFF` sheen) so they sit naturally beside vanilla's glossy `ctrlWeapon` button!
   - Upgrade `PhaseFocus` screen frame from 4 flat 6px cyan slabs to **soft layered twin-step translucent screen vignette strips** (`outer 5 px 0x2638E8FF` + `inner 2 px 0x4480F4FF` = `8` thin rects = `16 Tri`, smooth fade out during last `0.8 s`!).
   - **`ShipBridge.paintShip6HangarTab()` Polish:** Remove the jarring hard binary-strobing `1 px` square `drawRect` and solid `#0A0D18` name box covering the icon; rely on vanilla-identical borderless **`#55FFA8` mint-cyan additive rim glow** on the 3/4 `SOLARIS-0` icon, adding ONLY a sleek subtle chamfered mini-lock pill (`CH.6 LOCK`) along the bottom edge prior to Blueprint unlock!

---

## 5. OPENGL ES 1.1 DRAW-POOL BUDGET PROOF (`< 50%` HARD GUARANTEE)

### 5.1 Verified Engine Pool Capacities (`glGraphics.java:16–21`, `Effects.java:120`)
- `Line2D` (`cMaxLines`): **`1,024`** -> **50% Safety Ceiling = `512`**
- `Triangle2D` (`cMaxTriangles`): **`1,024`** -> **50% Safety Ceiling = `512`** *(Note: `1 fillRect = 2 Triangle2D`, `1 fillTriangle = 1 Triangle2D`)*
- `Triangle2DVertexColoured`: **`1,024`** -> **Reborn v3 uses `0`**
- `Sprite` (`cMaxSprites`): **`2,048`** -> **50% Safety Ceiling = `1,024`**
- `SpriteEx` (`cMaxSpriteExs`): **`2,048`** -> **50% Safety Ceiling = `1,024`**
- `BlendMode` (`cMaxBlendModes`, deduplicated!): **`1,024`** -> **50% Safety Ceiling = `512`**
- `Effects` Particle Pool (`cMaxEffects`): **`400`**

### 5.2 Absolute Worst-Case Simultaneous Combat Frame Stress Test
**Worst-Case Scenario:** `ARCHON-ZERO` Phase 3 (`<= 30% HP`, glitching shield + `4` live Monolith Shards + `4` crackling Phalanx/Fracture tethers + `4` grab brackets + Sweeping Solar Beam OR 3-layer Telegraph + Expanding Shatter Double-Shockwave + Critical Red Hull Arcs + Directional Thruster Plumes) **+** Player flying `SOLARIS-0` with deployed 2-state claw & chain conduit + `Singularity Beam` firing + `Aegis Reflect` active + `Phase Focus` border **+** Locked Sector Containment Barrier visible **+** ALL HUD overlays simultaneously visible (`CommsBox` + `WorldRadar` + `Boss.HPBar` + `Offscreen Edge Badge` + `ModulePill` + `CooldownBar` + `3 BoostPills`) **+** Busy Vanilla Grabatron City/Area 51 combat scene!

| Subsystem / Layer | `Line2D` (`/ 1024`) | `Triangle2D` (`/ 1024`) | `Sprite` (`/ 2048`) | `SpriteEx` (`/ 2048`) | `BlendMode` (`/ 1024`) | Notes / Verification |
| :--- | :---: | :---: | :---: | :---: | :---: | :--- |
| **Vanilla Grabatron Peak Scene** *(tiles, parallax, ~35 objs, ~160 `Effects` particles, vanilla HUD)* | `16` | `32` | `255` | `220` | `120` | Verified: vanilla uses almost zero `Line2D`/`Triangle2D`; dedup caps `BlendMode` |
| **Boss World VFX (Worst-Case Archon P3)** | | | | | | |
| • Boss Hull + Hit-Flash + `4` Live Satellites + `1` Grabbed Flash | `0` | `0` | `0` | `7` | `2` | `RebornGfx.drawSprite` (or `1+1+2` clones = `4` for Nightshade) |
| • Directional Thruster Plumes (`2` nozzles × `2` nested cones) | `0` | `4` | `0` | `0` | `0` | Batched inside Boss additive block |
| • `4` Crackling Plasma Tethers (`4 × (10 Line + 2 Tri)`) | `40` | `8` | `0` | `0` | `0` | `5`-seg connected `GL_LINE_STRIP` × 2 layers per tether |
| • `4` Grabbable Tactical Corner Brackets (`4 × 8 Line`) | `32` | `0` | `0` | `0` | `0` | Only drawn when grabbable/in-range |
| • Glitching Double Defense Ring (`16 + 12 Line`) | `28` | `0` | `0` | `0` | `0` | Skips 3 arcs when `hp <= 30%` |
| • Solar Beam (`10 Tri + 16 Line`) **OR** Telegraph (`4 Tri + 27 Line`) | `27` | `10` | `0` | `0` | `0` | Mutually exclusive — counted upper envelope of BOTH! |
| • Expanding Double-Ring Shatter Shockwave (`16 + 12 + 4 Line`) | `32` | `0` | `0` | `0` | `0` | Active `0.45 s` on shatter/stagger |
| • Critical `<30%` Hull Red Arcs (`2 × 3 Line`) | `6` | `0` | `0` | `0` | `0` | `Effects` smoke/sparks throttled (`<= 22 / 400` slots) |
| **Player Ship Flight Identity & Active Modules (`SOLARIS-0` Peak)** | | | | | | |
| • `SOLARIS-0` Hull + Heal/Shield Glow + 2-State Claw | `0` | `0` | `0` | `4` | `2` | `ship6_hull` + `ship6_claw_open`/`closed` |
| • Ship Flight Accents (Solar Halo + Chain Conduit + Shimmer + Clamp) | `20` | `10` | `0` | `0` | `2` | Max across all 6 ships (only 1 ship piloted!) |
| • Active Module (`EMP`/`Pulse` max `32 Line` vs `Beam`/`Swarm` max `10 Tri`) | `32` | `10` | `0` | `0` | `0` | Counted upper envelope across all 6 modules! |
| • Active `Aegis Reflect` Shield + `Solar Parry` Ring | `32` | `0` | `0` | `0` | `0` | Dual additive faceted rings |
| **Sector Containment Barrier** *(only if within `28 m` of locked gate)* | `14` | `2` | `0` | `0` | `0` | Ribbon + framing rails + chevrons + crackle |
| **Beveled Glossy Arcade HUDs (ALL Active Simultaneously)** | | | | | | |
| • `CommsBox` (Hero Panel + Portrait Socket + 3-Bar Equalizer + Text) | `24` | `30` | `71` | `0` | `0` | `1` portrait `Sprite` + `~70` glyph `Sprite`s |
| • `WorldRadar` (Compact Panel + Track + Diamond/Chevron Blips + Text) | `12` | `26` | `35` | `0` | `0` | Zero square-wave blink |
| • `Boss.HPBar` + Glossy Fill + Offscreen Edge Chevron Badge + Text | `16` | `30` | `38` | `0` | `0` | Glossy 2-tone fill + directional arrow tri |
| • `ModulePill` + `CooldownBar` + `3 BoostPills` + `PhaseFocus` Frame | `32` | `76` | `55` | `0` | `0` | Compact `cut=2` panels + twin-step frame |
| **ABSOLUTE WORST-CASE FRAME TOTAL** | **`363`** | **`238`** | **`454`** | **`231`** | **`126`** | **ZERO `Triangle2DVertexColoured` (`0 / 1024`)!** |
| **ENGINE HARD POOL LIMIT** | **`1,024`** | **`1,024`** | **`2,048`** | **`2,048`** | **`1,024`** | **All 5 pools verified in `glGraphics.java`** |
| **WORST-CASE UTILIZATION (%)** | **`35.4%`** | **`23.2%`** | **`22.2%`** | **`11.3%`** | **`12.3%`** | **ALL STRICTLY `< 50%`! (`>= 661` slots headroom!)** |

**Hard Safety Guarantee:** Even under an artificial "everything firing simultaneously on the same millisecond" ceiling, peak utilization hits only **`35.4%` `Line2D`**, **`23.2%` `Triangle2D`**, **`22.2%` `Sprite`**, **`11.3%` `SpriteEx`**, **`12.3%` `BlendMode`**, and **`0.0%` `Triangle2DVertexColoured`** — leaving **65%–88% unused pool headroom** and **zero possibility of half-drawn wedges or black-square blend exhaustion**. Even adding `@playtester-hardcore`'s (`#134`) proposed Archon Dual Scissor Beams (`+10 Tri, +16 Line`) and Boss Hyper-Armor/Poise rim pulse (`+12 Line`) keeps absolute peak totals at **`391 / 1,024` `Line2D` (`38.2%`)** and **`248 / 1,024` `Triangle2D` (`24.2%`)** — still strictly **`< 50%`** across every pool!

---

## 6. PHASED IMPLEMENTATION CHECKLIST (READY FOR EXECUTION)

1. **Step 1 — Asset Generation (`@coordinator` -> `scratch/reborn/assets/generated/`):**
   - Generate the `14` new/redesigned/restyled raw PNGs using Section 2.2's copy-ready lineless prompts (pair `ship6_hull` -> `ship6_hangar_icon` and `ship6_claw_open` -> `ship6_claw_closed` for 1:1 geometric & pivot parity!).
2. **Step 2 — Packer Upgrade & Visual QA (`pack_assets.py` -> `scratch/reborn/assets/packed/`):**
   - Upgrade `pack_assets.py` to the 16-asset v3 manifest with Passes 1–6 (`erode_and_defringe`, `grade_to_vanilla_hd`, shared claw pivot lock, 6-pass edge-bleed, `hitbox_bounds.json` export, Dual-Sky `#6FAEE0`/`#172235` + `pitch_black_edge_pct <= 32%` fail-loud gates).
   - Run visual QA board (`BOARD_REBORN_V3_ASSETS.png`) over split day/night sky and verify `0` thick black outlines, `0` white/green/magenta halos, and `100%` Hangar-to-Flight `SOLARIS-0` unity!
3. **Step 3 — Engine & VFX Polish (`RebornGfx`, `RebornUiPanel`, `ShipBridge`, `RebornShipSystems`, `RebornBosses`, `CampaignHud`, `CommsDialogUI`):**
   - Register 16 canonical keys + `"ship6_claw"` alias in `RebornGfx`.
   - Implement `RebornUiPanel.drawArcadePanel()` and swap flat rects across all 5 HUD panels.
   - Implement true 2-state claw swap + `#55FFA8` Row-1 Tab additive rim glow + 6-ship flight/chain accents + ability-unique module VFX (zero pixel squares, zero railroad beams!).
   - Wire boss satellite rendering, crackling plasma tethers, progressive `<65%`/`<30%` damage VFX, thruster cones, expanding double-ring shockwaves, and optional Sector Containment Barrier curtain.
