# GRABATRON: REBORN — HD ART DIRECTION & ASSET MANIFEST

> **Status:** Phase 1 Locked Production Manifest (Synced with `LORE_BIBLE.md`, `#61`, `#64`, `#65`, `#66`, `#69`, `#70`)
> **Owner:** `@art-asset-director`
> **Generator Runner:** `@coordinator` (runs `image-generator` in parallel -> outputs raw PNGs to `scratch\reborn\assets\generated\`)
> **Packer Pipeline:** `scratch\reborn\assets\pack_assets.py` -> outputs validated OpenGL ES 1.1 POT WebP textures to `scratch\reborn\assets\packed\` (packaged into APK at `assets/reborn/<key>.webp`)

---

## 1. GRABATRON VISUAL DNA AUDIT (FROM `scratch\hd_out\`)

Direct visual inspection of Grabatron's 4x HD sheets (`saucer_00`, `sauceryellow_00`, `saucerpink_00`, `powersaucer_00`, `saucerblack_00`, `upgrades_00`/`01`, `common4444_00`/`01`, `background_00`, `title_16b`) establishes our strict house style so every new asset looks natively crafted for the same game:

1. **Rendering Aesthetic:** Bold **painted 2D comic sci-fi / graphic-novel digital illustration** — smooth painted metallic bevels, clean crisp dark ink silhouette contours, strong value contrast, subtle specular rim lighting. **NEVER** photorealistic noisy CGI, **NEVER** flat clip-art, **NEVER** low-contrast muddy realism.
2. **Lighting & Contrast vs. Sky:** Grabatron's Nevada skies shift from warm golden-amber desert daylight to deep slate-indigo twilight. Every craft uses **warm top-left sunlit metallic highlights (`#FFF0C8` / `#E8D49E`)**, **deep charcoal-obsidian underside shading (`#14161B`)**, and **high-saturation internal emissive accents** (turquoise `#2AF5FF`, molten gold `#FFD25A`, crimson `#FF2A3C`, amber-orange `#FF6A20`) so silhouettes pop at phone-screen scale.
3. **Why Ship #6 (`SOLARIS-0`) Breaks Completely Free from Ships 0–4:**
   - Vanilla Ships 0–4 are all dark/muddy dome or insectoid beetle silhouettes (charcoal dome, olive trapezoid, purple horned saucer, brown mandible beetle, pitch-black twin-pod gunship).
   - **Ship #6 (`SOLARIS-0`)** introduces an unmistakable **ivory-ceramic & brushed-obsidian Precursor monolith core cradled inside a floating, split burnished molten-gold twin-crescent halo ring with blazing electric-turquoise plasma vents**. Instant visual contrast in both Hangar and flight!
4. **OpenGL ES 1.1 & Zero-Black-Square Texture Contract (`RebornGfx`):**
   - **Strict Power-Of-Two (POT) Dimensions:** `512x256` (all wide hulls & aerial bosses), `256x256` (claw & portraits), `512x512` (Hangar 3/4 hero showcase).
   - **Straight (Non-Premultiplied) RGBA WebP (`Q92`, `exact=True`):** Decoded via `BitmapFactory.Options.inPremultiplied = false` for `GLUtils.texImage2D` under `GL_SRC_ALPHA / GL_ONE_MINUS_SRC_ALPHA` and `GL_LINEAR`.
   - **Zero Halo / Zero Fringe Guarantee:** Each transparent sprite uses a **mathematically orthogonal chroma-key backdrop** (`#FF00FF` pure neon magenta for ivory/obsidian/gold/turquoise Precursor assets; `#00FF00` pure neon green for gunmetal/ochre/titanium/crimson/violet assets), processed by `pack_assets.py` with corner-calibrated exterior + interior-hole flood-fill, true alpha-unmixing foreground recovery, luminance-safe despill, premultiplied-alpha LANCZOS resize, and **4-pass RGB alpha edge-bleed** preserved via WebP `exact=True`.
   - **APK Budget:** Estimated total across all 12 packed `.webp` assets is **~350–550 KB** — well below the **1,536 KB (1.5 MB)** hard budget (keeping `Grabatron_Reborn_v1.apk` ~38.5 MB, safely under Telegram's 50 MB limit).

---

## 2. MASTER 12-ASSET SPECIFICATION TABLE

| # | Asset Key | Raw File (`generated/`) | Packed File (`packed/` -> `assets/reborn/`) | Gen Aspect | Final POT (`W x H`) | Chroma Key | Orientation & Pivot Contract | Est. Size |
| :-: | :--- | :--- | :--- | :-: | :-: | :---: | :--- | :-: |
| 1 | `ship6_hull` | `ship6_hull.png` | `ship6_hull.webp` | `16:9` | `512x256` | `#FF00FF` | **Front-symmetric wide (~2:1)**, centered hull core, bottom-center claw dock, banks via `fpRot` | ~38 KB |
| 2 | `ship6_claw` | `ship6_claw.png` | `ship6_claw.webp` | `1:1` | `256x256` | `#FF00FF` | **Vertical hanging straight DOWN**, top-center chain socket, turquoise gem at palm center (`fpPosClaw`) | ~22 KB |
| 3 | `ship6_hangar_icon` | `ship6_hangar_icon.png` | `ship6_hangar_icon.webp` | `1:1` | `512x512` | `#FF00FF` | **3/4 front-right hero angle** (matches `upgrades_00`/`01`), centered with clean margin | ~65 KB |
| 4 | `portrait_vex` | `portrait_vex.png` | `portrait_vex.webp` | `1:1` | `256x256` | `opaque_portrait` | Tight bust/headshot, 3/4 left, dark mothership holo-rings BG, cold cyan `#38E8FF` rim | ~28 KB |
| 5 | `portrait_kane` | `portrait_kane.png` | `portrait_kane.webp` | `1:1` | `256x256` | `opaque_portrait` | Tight bust/headshot, 3/4 right, dark war-room monitors BG, amber-red `#FF5533` rim | ~28 KB |
| 6 | `portrait_vance` | `portrait_vance.png` | `portrait_vance.webp` | `1:1` | `256x256` | `opaque_portrait` | Tight bust/headshot, 3/4 left, dark interceptor cockpit BG, cobalt-gold `#4DA6FF` rim | ~28 KB |
| 7 | `portrait_hale` | `portrait_hale.png` | `portrait_hale.webp` | `1:1` | `256x256` | `opaque_portrait` | Tight bust/headshot, 3/4 right, dark Area 51 vault bulkhead BG, hazard-amber/emerald rim | ~28 KB |
| 8 | `portrait_archon` | `portrait_archon.png` | `portrait_archon.webp` | `1:1` | `256x256` | `opaque_portrait` | Symmetrical sovereign AI monolith mask + gold rings, dark starfield BG, gold/turquoise rim | ~30 KB |
| 9 | `boss_valkyrie` | `boss_valkyrie.png` | `boss_valkyrie.webp` | `16:9` | `512x256` | `#00FF00` | **Strict 2D side-profile facing RIGHT**, centered fuselage pivot (mirrored via `flipX`) | ~36 KB |
| 10 | `boss_icarus` | `boss_icarus.png` | `boss_icarus.webp` | `16:9` | `512x256` | `#00FF00` | **Front-symmetric wide (~2:1)**, centered hull core, riveted human UFO, banks via `fpRot` | ~42 KB |
| 11 | `boss_nightshade` | `boss_nightshade.png` | `boss_nightshade.webp` | `16:9` | `512x256` | `#00FF00` | **Strict 2D side-profile facing RIGHT**, centered fuselage pivot (mirrored via `flipX`) | ~34 KB |
| 12 | `boss_archon` | `boss_archon.png` | `boss_archon.webp` | `16:9` | `512x256` | `#FF00FF` | **Front-symmetric wide (~2:1)**, centered solar core, monumental dreadnought, banks via `fpRot` | ~48 KB |
| | **TOTAL (12 ASSETS)** | `assets/generated/*.png` | `assets/packed/*.webp` | | **100% POT** | | **Zero solid-square accidents, zero halo** | **~427 KB** (< 1,536 KB) |

---

## 3. EXACT IMAGE-GENERATOR PROMPTS (COPY-READY FOR `@coordinator`)

> **Important Generation Note for `@coordinator`:**
> Save every generated raw PNG directly into:
> `<PROJECT_SCRATCH>\reborn\assets\generated\<output_filename>`
> Use **`16:9` landscape** for all 5 wide `512x256` craft sprites (`ship6_hull`, `boss_valkyrie`, `boss_icarus`, `boss_nightshade`, `boss_archon`) and **`1:1` square** for the 7 square assets (`ship6_claw`, `ship6_hangar_icon`, and all 5 `portrait_*`).

---

### GROUP A — SHIP #6: `SOLARIS-0` (PRECURSOR APEX VESSEL)

#### 1. `ship6_hull`
- **Output Path:** `scratch\reborn\assets\generated\ship6_hull.png`
- **Aspect Ratio:** `16:9` | **Packed Target:** `512x256` POT | **Chroma Key:** `#FF00FF` (Pure Neon Magenta)
- **Prompt:**
  > 2D arcade video game sprite of an ancient alien Precursor spacecraft named SOLARIS-0, strictly front-facing symmetrical horizontal wide silhouette (2:1 wide proportion), perfectly centered in frame. Completely unique non-saucer crescent ark design: a sleek sculpted matte ivory-ceramic and dark brushed-obsidian central monolith dome core, cradled on left and right by sweeping levitating twin crescent wings and a floating split burnished molten-gold metallic halo ring with clean visible open air gaps between the central hull and outer golden crescents. Vivid luminous electric-turquoise cyan plasma energy vents recessed neatly inside the inner channels, plus a compact dark-obsidian and glowing turquoise circular claw-docking socket at the exact bottom center. Painted 2D comic sci-fi digital game art style matching 2010s HD action arcade games: crisp bold dark ink outline edges, smooth painted metallic bevels, warm top-left desert sunlight highlights, deep charcoal underside shadows, rich contrast. Isolated floating object on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP HARD SILHOUETTE EDGES, ZERO outer glow aura or bloom spilling onto the magenta background, ZERO drop shadow, ZERO smoke, ZERO particles, ZERO ground, ZERO vignette, ZERO text, generous empty magenta margin around the entire ship.

#### 2. `ship6_claw`
- **Output Path:** `scratch\reborn\assets\generated\ship6_claw.png`
- **Aspect Ratio:** `1:1` | **Packed Target:** `256x256` POT | **Chroma Key:** `#FF00FF` (Pure Neon Magenta)
- **Prompt:**
  > 2D arcade video game sprite of an alien Precursor mechanical energy grabbing claw hanging vertically straight downward, perfectly symmetrical left-to-right. At the top center is a compact circular brushed-obsidian and burnished molten-gold chain mounting socket. At the exact center of the claw palm is a sculpted ivory-ceramic and obsidian armored hub set with a bright glowing electric-turquoise hexagonal crystal core gem. Extending downward from the palm are twin articulated curved obsidian-and-molten-gold crescent pincer jaws curved inward in a fierce open-grab pose with sharp glowing turquoise inner-edge energy inlays. Painted 2D comic sci-fi digital game art style matching Grabatron HD sprites: crisp bold dark silhouette contours, clean painted metallic shading, warm top-left specular highlights, high readability at small scale. Isolated floating object on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP HARD EDGES, ZERO outer glow halo bleeding onto the magenta background, ZERO chain attached above socket, ZERO drop shadow, ZERO particles, ZERO text, generous clean magenta margin on all four sides.

#### 3. `ship6_hangar_icon`
- **Output Path:** `scratch\reborn\assets\generated\ship6_hangar_icon.png`
- **Aspect Ratio:** `1:1` | **Packed Target:** `512x512` POT | **Chroma Key:** `#FF00FF` (Pure Neon Magenta)
- **Prompt:**
  > 2D arcade game Hangar hero showcase illustration of the ancient alien Precursor ark spacecraft SOLARIS-0, viewed from an iconic dynamic 3/4 front-right elevated angle facing down-right toward the camera, perfectly centered in frame. Sleek sculpted matte ivory-ceramic and dark brushed-obsidian central monolith dome chassis, flanked by sweeping twin crescent blades and cradled by a levitating split burnished molten-gold halo ring with clear open air gaps, bright recessed electric-turquoise plasma energy vents pulsing inside the inner channels and beneath the hull. Painted 2D comic sci-fi digital game art style with crisp bold dark edges, rich painted metallic gradients, dramatic warm golden desert sunlight rim light from top-left, deep obsidian shadows, vivid turquoise internal accents. Isolated hero vehicle on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP HARD OUTER EDGES, ZERO outer bloom or mist bleeding onto the magenta background, ZERO drop shadow, ZERO pedestal, ZERO ground reflection, ZERO text, generous empty magenta margin around all sides.

---

### GROUP B — 5 STORY CHARACTER PORTRAITS (`256x256` OPAQUE COMMS BUSTS)

> **Unified Portrait Art Bible:** All 5 portraits share the exact same painted 2D graphic-novel / comic sci-fi cel-painterly bust style, tight head-and-shoulders framing readable at 56px on a phone screen, dramatic faction-colored rim light, moody dark sci-fi cockpit/comms backdrop, **ZERO text, ZERO UI borders, ZERO scanlines, ZERO watermarks**.

#### 4. `portrait_vex`
- **Output Path:** `scratch\reborn\assets\generated\portrait_vex.png`
- **Aspect Ratio:** `1:1` | **Packed Target:** `256x256` POT | **Chroma Key:** `opaque_portrait`
- **Prompt:**
  > Tight head-and-shoulders sci-fi video game comms portrait bust of ARCHIVIST VEX, a tall gaunt calculating alien fleet archivist turned slightly 3/4 left, perfectly framed in a 1:1 square. Sleek stylized extraterrestrial anatomy with elongated pale chitinous-silver brow, sharp angular cheekbones, and inscrutable cold composure. Eyes concealed behind a sleek dark obsidian ocular visor plate glowing with twin piercing electric-cyan horizontal slit optics. Wearing a high structured dark charcoal-violet ceremonial armored collar etched with crisp thin cyan circuit lines. Dark shadowed alien mothership bridge background with softly blurred concentric cyan holographic telemetry rings. Dramatic cold electric-cyan (#38E8FF) rim lighting carving the cheekbone and collar against deep shadows. Bold painted 2D graphic-novel comic sci-fi illustration style, clean expressive ink contours, rich cel-painterly shading, instant readability at small mobile screen size. NO text, NO letters, NO UI frame, NO borders, NO scanlines, NO watermark.

#### 5. `portrait_kane`
- **Output Path:** `scratch\reborn\assets\generated\portrait_kane.png`
- **Aspect Ratio:** `1:1` | **Packed Target:** `256x256` POT | **Chroma Key:** `opaque_portrait`
- **Prompt:**
  > Tight head-and-shoulders sci-fi video game comms portrait bust of DIRECTOR KANE, a hardened 55-year-old human black-ops military intelligence commander turned slightly 3/4 right, perfectly framed in a 1:1 square. Close-cropped steel-silver hair, weathered angular jaw, sharp suspicious steel-gray eyes, a thin diagonal scar crossing his right eyebrow, grim ruthless expression. Wearing a heavy dark gunmetal-slate upturned tactical greatcoat collar over armored shoulders with a small burnished-brass geometric compass insignia pin on the lapel. Dark subterranean Area 51 command war-room background with softly out-of-focus glowing amber-red tactical displays. Harsh dramatic amber-red (#FF5533) side rim lighting slicing across one side of his shadowed face. Bold painted 2D graphic-novel comic sci-fi illustration style, clean crisp ink lines, painterly high-contrast brushwork, strong silhouette readability at small mobile size. NO text, NO letters, NO UI frame, NO borders, NO scanlines, NO watermark.

#### 6. `portrait_vance`
- **Output Path:** `scratch\reborn\assets\generated\portrait_vance.png`
- **Aspect Ratio:** `1:1` | **Packed Target:** `256x256` POT | **Chroma Key:** `opaque_portrait`
- **Prompt:**
  > Tight head-and-shoulders sci-fi video game comms portrait bust of CAPT. ELENA VANCE (callsign ICARUS-1), a sharp confident 32-year-old female experimental ace test pilot turned slightly 3/4 left, perfectly framed in a 1:1 square. Determined fearless expression, expressive hazel eyes, stray strands of dark tied-back hair peeking beneath a rugged brushed-titanium and crimson-striped experimental flight helmet with its reflective amber-gold visor flipped UP onto her forehead, wearing a dark charcoal armored flight suit collar with a tactical throat microphone. Dim futuristic prototype saucer-interceptor cockpit background with subtle glowing cobalt-blue and warm amber HUD instrument reflections illuminating her helmet and cheekbones. Dramatic cobalt-blue (#4DA6FF) and warm gold rim lighting. Bold painted 2D graphic-novel comic sci-fi illustration style, crisp ink accents, vibrant painterly contrast, razor-sharp face readability at small mobile size. NO text, NO letters, NO UI frame, NO borders, NO scanlines, NO watermark.

#### 7. `portrait_hale`
- **Output Path:** `scratch\reborn\assets\generated\portrait_hale.png`
- **Aspect Ratio:** `1:1` | **Packed Target:** `256x256` POT | **Chroma Key:** `opaque_portrait`
- **Prompt:**
  > Tight head-and-shoulders sci-fi video game comms portrait bust of PRESIDENT HALE, a weathered charismatic 60-year-old US President trapped in a secret underground bunker, turned slightly 3/4 right, perfectly framed in a 1:1 square. Silver-templed swept-back hair, lined determined statesman face with tired yet resolute sharp eyes, zero panic. Wearing a slightly rumpled dark charcoal-navy tailored suit jacket, crisp white shirt collar, loosened dark crimson tie, and a small glowing emerald-gold security clearance keycard clipped near his lapel. Dark underground concrete-and-steel Area 51 vault bulkhead background illuminated by moody hazard-amber warning beacons and eerie subterranean reactor-emerald rim light (#E8C85A warm gold key light + subtle green edge glow). Bold painted 2D graphic-novel comic sci-fi illustration style, expressive crisp ink contours, high contrast readable at small mobile size. NO text, NO letters, NO UI frame, NO borders, NO scanlines, NO watermark.

#### 8. `portrait_archon`
- **Output Path:** `scratch\reborn\assets\generated\portrait_archon.png`
- **Aspect Ratio:** `1:1` | **Packed Target:** `256x256` POT | **Chroma Key:** `opaque_portrait`
- **Prompt:**
  > Iconic strictly symmetrical sci-fi video game comms portrait bust of ARCHON-ZERO, an awakened ancient Precursor sovereign synthetic intelligence, perfectly centered in a 1:1 square. A serene, awe-inspiring sculpted obsidian-black and matte ivory-porcelain geometric alien monolith mask with zero human facial features, flanked and crowned by concentric floating interlocking burnished molten-gold astrolabe halo rings. At the exact center of the sculpted mask burns a single radiant electric-turquoise cyan geometric diamond ocular prism. Deep dark cosmic obsidian starfield and ancient sacred-geometry monolith chamber backdrop threaded with subtle golden energy arcs. Dramatic molten-gold (#FFD25A) and blazing turquoise rim glow. Bold painted 2D graphic-novel comic sci-fi illustration style, razor-sharp geometric ink edges, rich luminous contrast readable at small mobile size. NO text, NO letters, NO UI frame, NO borders, NO scanlines, NO watermark.

---

### GROUP C — 4 AERIAL RIVAL DUEL BOSSES (`512x256` POT TRANSPARENT SPRITES)

#### 9. `boss_valkyrie` (Chapter 2 Boss — `VALKYRIE-07`)
- **Output Path:** `scratch\reborn\assets\generated\boss_valkyrie.png`
- **Aspect Ratio:** `16:9` | **Packed Target:** `512x256` POT | **Chroma Key:** `#00FF00` (Pure Neon Green)
- **Prompt:**
  > 2D side-scrolling arcade video game boss sprite of VALKYRIE-07, a menacing armored human black-ops VTOL tilt-jet hunter gunship, strictly flat 2D SIDE PROFILE FACING RIGHT (sharp armored nose, glowing red-tinted stealth cockpit canopy, and chin rotary cannon pointing strictly to the RIGHT; angled tail boom and twin jet exhausts on the LEFT), horizontal 2:1 wide silhouette centered cleanly in frame. Chunky heavy military stealth fuselage in dark gunmetal-slate and charcoal armor plating with bold desert-ochre hazard stripes, twin armored side-mounted vectored VTOL jet turbine nacelles with glowing amber-red thruster intakes (NO fragile helicopter rotor blades), and underslung guided rocket pods. Painted 2D comic sci-fi digital game art style matching Grabatron HD military vehicles: crisp bold dark ink outlines, warm sunlit desert top edge, deep matte shadows, vivid amber-red weapon & thruster accents. Isolated floating aircraft on a 100% completely flat uniform solid pure #00FF00 neon green chroma-key background. CRISP HARD SILHOUETTE EDGES, ZERO flame trails or smoke, ZERO outer glow aura spilling onto green background, ZERO drop shadow, ZERO ground, ZERO text, generous empty neon green margin on all four sides.

#### 10. `boss_icarus` (Chapter 3 Boss — `PROJECT ICARUS`)
- **Output Path:** `scratch\reborn\assets\generated\boss_icarus.png`
- **Aspect Ratio:** `16:9` | **Packed Target:** `512x256` POT | **Chroma Key:** `#00FF00` (Pure Neon Green)
- **Prompt:**
  > 2D arcade video game boss sprite of PROJECT ICARUS, a human-built reverse-engineered experimental UFO combat saucer, strictly front-facing symmetrical horizontal wide silhouette (2:1 wide proportion), perfectly centered in frame. Unmistakably human-welded industrial military hardware rather than organic alien tech: heavy riveted brushed titanium-steel armor plates with visible bolted seams, recessed dark-armored cockpit slit with crimson-and-gold experimental flight warning bands, twin aggressive crimson-and-gold circular plasma intake cowlings on the left and right flanks, short twin dorsal radio-telemetry antennas, and a powerful glowing cobalt-azure and molten-gold central ventral thruster core. Painted 2D comic sci-fi digital game art style matching Grabatron HD assets: crisp bold dark ink outlines, brushed steel metallic bevel highlights, warm desert sunlight top rim, vivid crimson/gold/cobalt emissive details. Isolated floating saucer on a 100% completely flat uniform solid pure #00FF00 neon green chroma-key background. CRISP HARD SILHOUETTE EDGES, ZERO outer glow aura bleeding onto green background, ZERO drop shadow, ZERO smoke or exhaust plume, ZERO text, generous clean neon green margin around the entire craft.

#### 11. `boss_nightshade` (Chapter 4 Boss — `NIGHTSHADE-9`)
- **Output Path:** `scratch\reborn\assets\generated\boss_nightshade.png`
- **Aspect Ratio:** `16:9` | **Packed Target:** `512x256` POT | **Chroma Key:** `#00FF00` (Pure Neon Green)
- **Prompt:**
  > 2D side-scrolling arcade video game boss sprite of NIGHTSHADE-9, a predatory alien Harvester Armada inquisitor stealth interceptor, strictly flat 2D SIDE PROFILE FACING RIGHT (razor-sharp angular predator beak nose with a menacing glowing crimson optic sensor slit pointing strictly to the RIGHT; jagged serrated twin tail stabilizers and twin crimson-violet plasma thrusters on the LEFT), horizontal 2:1 wide silhouette centered cleanly in frame. Aggressive forward-swept angular stealth fuselage plated in matte obsidian-black and deep dark-violet faceted alien armor, accented with razor-sharp glowing scarlet-crimson plasma blade edges and glowing crimson intake slits along the hull. Radically distinct razor-blade predator silhouette unlike human jets or round saucers. Painted 2D comic sci-fi digital game art style matching Grabatron HD sprites: crisp dark outlines, slick metallic violet-charcoal rim highlights, deep obsidian shadows, vivid crimson emissives. Isolated floating spacecraft on a 100% completely flat uniform solid pure #00FF00 neon green chroma-key background. CRISP HARD SILHOUETTE EDGES, ZERO outer glow bloom spilling onto green background, ZERO thruster smoke trail, ZERO drop shadow, ZERO text, generous empty neon green margin on all four sides.

#### 12. `boss_archon` (Chapter 6 Final Duel Boss — `ARCHON-ZERO: FIRST VESSEL`)
- **Output Path:** `scratch\reborn\assets\generated\boss_archon.png`
- **Aspect Ratio:** `16:9` | **Packed Target:** `512x256` POT | **Chroma Key:** `#FF00FF` (Pure Neon Magenta)
- **Prompt:**
  > 2D arcade video game final boss sprite of ARCHON-ZERO FIRST VESSEL, a monumental ancient cosmic Precursor dreadnought-ark, strictly front-facing symmetrical horizontal wide silhouette (2:1 wide proportion), perfectly centered in frame. Far grander, heavier, and more godlike than a scout craft: a massive stepped cathedral-like sculpted carved-obsidian and antique ivory-ceramic central monolith hull flanked by armored twin crescent dreadnought wing-pylons, crowned above and below by grand concentric levitating burnished molten-gold solar eclipse halo rings with clean open air gaps, and dominated at the exact center by a colossal blazing electric-turquoise cyan and solar-gold geometric reactor eye. Painted 2D comic sci-fi digital game art style matching Grabatron HD sprites: crisp bold dark silhouette contours, ornate metallic gold and obsidian painterly shading, warm golden top-left rim highlights, dramatic high-contrast cosmic majesty. Isolated floating dreadnought on a 100% completely flat uniform solid pure #FF00FF neon magenta chroma-key background. CRISP HARD SILHOUETTE EDGES, ZERO outer bloom or golden mist spilling onto the magenta background, ZERO drop shadow, ZERO particles, ZERO stars, ZERO text, generous clean magenta margin on all four sides.

---

## 4. PACKING, VALIDATION & PHASE 1.5 VISUAL QA PIPELINE

1. **Automated Packer:** `scratch\reborn\assets\pack_assets.py` (Python 3.12 + Pillow 13.0.0, zero external deps; `--selftest` verified `PASS` on synthetic magenta-key with enclosed halo-ring gaps, green-key with cast shadow, and square portrait).
2. **Command (run in Phase 1.5 immediately after `@coordinator` generates the 12 raw PNGs):**
   ```powershell
   python "<PROJECT_SCRATCH>\reborn\assets\pack_assets.py"
   ```
3. **Automated Validation Gates (fail-loud exit code != 0):**
   - Every asset exists at exact POT dimensions (`512x256`, `256x256`, `512x512`).
   - Every transparent sprite has `alpha == 0` on all 4 corners, transparent area in `15%..90%`, opaque core `>= 6%`, and residual boundary chroma fringe excess `<= 32`.
   - Every portrait is strictly `256x256` opaque (`min_alpha >= 250`) with healthy color variance (`std_dev >= 12`).
   - Total packed bundle size strictly `<= 1,536 KB` (`1.5 MB`).
4. **Mandatory Human-Eye Visual QA (Phase 1.5):**
   - `@art-asset-director` visually inspects EVERY SINGLE packed `.webp` (12/12) via `read_file` — checking silhouette clarity, zero green/magenta fringe, zero dark halo, zero clipped wings/rings, correct orientation (Boss 0/2 facing RIGHT; Ship #6 & Boss 1/3 front-symmetric; Claw hanging straight DOWN), and portrait framing — before posting `[assets-packed]` for `@reborn-integrator`, `@ship-mechanics-dev`, `@boss-ai-dev`, and `@campaign-engine-dev`!
