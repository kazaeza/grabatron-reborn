# Grabatron: REBORN v8 — Fresh-Eyes Revision v9: Lens 4 (Visual Grid Seams & HUD Readability)

**Authors:** `visual-playtest-qa` (Visual Frame Forensics, User Screenshot Analysis, Hardware-Accurate Font Proof & Merge) + `vfx-renderer-auditor` (OpenGL ES 1.1 Renderer, Binary HDPV Atlas & HUD Code Audit)
**Audit Basis:** Strictly read-only against shipped `scratch/Grabatron_Reborn_v8.apk` (`42,371,175 B`, SHA-256 `57c6064a...6520`), `scratch/Grabatron_Reborn_v3.apk` / `v4.apk` (screenshot fingerprinting), `scratch/verify_reborn_v8_jadx/`, `scratch/reborn/src/`, and user screenshots `media_1796674049505_531ffd7b.jpg` & `media_1796674050738_ef925fe3.jpg`. **Zero game code/asset edits, zero live device/emulator claims.**
**Visual Proof Artifacts:**
- `scratch/reborn/design/REVISION_V9/crops_v9_lens4.png` — 4x crops of both user Pixel 10 Pro screenshots + decoded `smallfont` glyph strip
- `scratch/reborn/design/REVISION_V9/v8_hud_seams_audit.png` — Exact hardware `BitmapFont.java:237` (`iOffsetTop=-1`) v8 vs proposed v9 HUD comparison + 4x `v4` vs `v8` tile sky-edge proof
- `scratch/reborn/qa/frames_v8/QA_SCENE_*.png` — Full 6-scene v8 APK visual regression set

---

## Executive Forensic Verdict on User Screenshots (`v3` vs Live `v8`)

Fingerprinting `classes2.dex` and `res/raw/*.gif` SHA-256 hashes across `v1..v8` proves both user screenshots (`1024x458`, aspect `2.236:1` matching Pixel 10 Pro `2856x1280` -> virtual `714x320`) were captured on **Reborn v3** (`UPGRADE SCOUT TO PWR 20` + `T4 TALONATOR` + unpatched vanilla HDPV tile atlases `env=ce96677e23` / `par=a3db22f03f`).

| Symptom Visible in User Screenshots | Root Cause (Exact Proof) | Status in Shipped `v8` |
|---|---|---|
| **Black H/V grid lines across open sky & hills** (`184px` pitch on `1024x458` = `128.3` logical px = `1` tile) | Vanilla HD upscaling of `environmenttile1_16b.gif` & `level1parallax_16b.gif` (`1024->2048`) bled opaque dirt Row `255` (`a=199`) across cell edges into transparent sky Row `0` (**`a=56`, `RGB=(36,22,4)`**) on `50/64` env & `43/64` parallax tiles (`v8_hud_seams_audit.png` Panel 2). | **FIXED IN v5–v8** — Clean tile-by-tile HDPV overrides (`env=bc3f9dee00`, `par=c4ffd3b20f`: **`0/64`** sky-edge leaks) + `CompatGL.java:119-126` Patch D `0.5f` (`1.0` HD px) UV inset + `GL_NEAREST`. *(Remaining `v8` atlas-bleed bug moved to `common4444` upright sprites — see `[P1-03]`!)* |
| **`LOCKED / T4 TALONATOR` ghost wall in Pastures** (player cyan triangle at `tx≈382..385`) | `TiledLevel.worldToScreenPos()` (`TiledLevel.java:2119-2125`) truncates `(dx * fpGameCameraScaleX) >> 16` to 32-bit `int`, wrapping modulo `512` tiles (`2^32 -> 0`). `B4` (`tx=896`, `+511..514t` east) wrapped onto screen center! | **FIXED IN v4–v8** — `CampaignHud.java:260-265` (`\|dxTiles\| <= 24`) blocks wrap & updates tag to `T4 PWR 82`. *(Hardening gap: guards player `ptx`, not camera `fpGameCameraX` — see `[P1-06]`.)* |
| **Red/orange top stripe slicing through `LOCKED` & radar header** | `RebornUiPanel.drawArcadePanel()` (`L176-180`) draws `2px` accent stripe at `y+1..y+2` while `fontSmall.iOffsetTop = -1` (`FrontEnd.java:173`) shifts scaled glyphs up `1–2px` (`glyphTopY = y0 - 1`). | **STILL LIVE IN v8** across **`9` compact HUD panels** (`[P0-01]`, proven at 4x in `v8_hud_seams_audit.png` Panel 1). |
| **Bottom radar reads `[ ]B:` instead of `[ 1B:`** | Virtual `320p` (`isHD=false`) forces `iSpacing=0`, `0.575x` micro scale (`'1'` = `3px` wide mimics `']'`), outer `"[ "` / `" ]"` brackets, and orange text fused into orange top bar. | **STILL LIVE IN v8** (`CampaignManager.java:3891`: `"[ 1B: PWR 18 OR SMASH WEST WALL 3X ]"`, `[P0-02]`). |
| **Vertical laser wall slices across Top Crystal HUD & Bottom WorldRadar** | `CampaignHud.java:290` draws curtain full-height `0..displayHeight` (`0..320`), passing straight behind crystal digits (`y=0..36`) & translucent WorldRadar (`alpha=224`). | **STILL LIVE IN v8** (`[P1-05]`). |

---

## Ranked Findings (`12` Total: `2 P0` | `7 P1` | `3 P2`)

### `[P0-01]` LIVE IN v8 — `drawArcadePanel` Top Accent Stripe + `36%` White Sheen Collides With Scaled Text on `9` Compact HUD Panels
- **Evidence:** `RebornUiPanel.java:133-180` draws a `0x1AFFFFFF` white sheen over the top `36%` (`y+1..y+8`) AND a `2px` solid `accentArgb` stripe at `y+1..y+2` (`h >= 16`; `1px` at `y+1` for `h < 16`). Simultaneously, `FrontEnd.java:173` sets `fontSmall.iOffsetTop = -1`, so `BitmapFont.drawText()` (`BitmapFont.java:232-238`) + `ImageSequence.drawImageScaledClipped()` (`ImageSequence.java:313-320`) positions scaled glyphs at **`glyphTopY = y0 - 1`** (or `y0 - 2` at `scale=52429`). Direct `v8` call-site audit (rendered 1:1 in `v8_hud_seams_audit.png` Panel 1):
  1. **B1–B4 Barrier Pill** (`CampaignHud.java:370-376`, `h=22`): Line 1 (`LOCKED`, `PWR 30`, `OVERLOAD 2/3`) at `by+2` -> **`glyphTopY = by+1`** (2px full collision: 25% of `8px` text buried inside same-color stripe — exact match to `crops_v9_lens4.png`!).
  2. **Boss HP Header** (`RebornBosses.java:6170-6208`, `h=24`): Title at `boxY+2` -> **`glyphTopY = boxY+0..1`** (collides with top stripe while `3.5px` sits empty above HP bar).
  3. **Offscreen Boss Edge Badge** (`RebornBosses.java:6260-6265`, `h=14`): `panelTop = ey-2`, text at `ey` -> **`glyphTopY = panelTop+0`**.
  4. **Module Cooldown Badge** (`RebornShipSystems.java:5126-5129`, `h=14`): `panelTop = ty-2`, text at `ty` (`scale=52429`) -> **`glyphTopY = panelTop+0`**.
  5. **Module Pill** (`RebornShipSystems.java:5064-5068`, `h=18`): `GRAVITY WELL` in `modCol` at `py+3` (`0.65x`) -> **`glyphTopY = py+1`** (2px collision in identical hue!).
  6. **Boost Pills** (`RebornShipSystems.java:5156,5183`, `h=18`): `TITAN CLAW` at `py+3` (`0.70x`) -> **`glyphTopY = py+2`** (1px collision).
  7. **Sector Danger Pill** (`CampaignHud.java:544-545`, `h=12`, `y+2` -> `y+1`), **Map `TARGET` Pill** (`CampaignHud.java:1182,1213`, `h=13`, `y+2` -> `y+1`), **Hangar `CH.6 LOCK` Pill** (`ShipBridge.java:547`), **Pause Compact Bars** (`CampaignHud.java:932-950`, `480x320` `y+3` -> `y+2`).
- **Impact:** Crushes and washes out the top line of almost every custom v8 HUD panel on real phones, directly reproducing the `LOCKED` defect from the user's screenshot across v8's new `OVERLOAD 1/3` / `OVERLOAD 2/3` badges and Boss HP headers.
- **Proposed Fix:**
  1. In `RebornUiPanel.drawArcadePanel(..., heroStyle=false)` (`L142, 176-180`), reduce compact top stripe to `1px` at `y+1` (or shift to a `2px` left accent rail) and soften glass sheen alpha `0x1A -> 0x0C`.
  2. Raise top text offset `+2px` (`by+5` with `h=25` on barrier pills, `boxY+5` on boss bar, `py+5` with `h=20` on module/boost pills) and render text in crisp `0xFFF4F8FF` with a `1px` `0xAA000000` drop shadow (`v8_hud_seams_audit.png` Panel 1 right column).

### `[P0-02]` LIVE IN v8 — Virtual `320p` (`isHD=false`) Crushes Radar Typography (`[ 1B:` -> `[ ]B:`, `!` -> `I`, Orange-on-Orange Washout)
- **Evidence:** `SimpleGLRenderer.onSurfaceChanged()` (`SimpleGLRenderer.java:111`) fixes virtual `viewHeight = 320` even on `2856x1280` Pixel 10 Pro, causing BOTH `FrontEnd.java:164` (`displayHeight > 320`) and `CampaignHud.java:516` (`dh > 360`) to evaluate `false`:
  - `fontSmall.iSpacing = 0` (`FrontEnd.java:172` vs `3` in HD) jams adjacent narrow glyphs (`1B:`, `T4`, `3X`).
  - `CampaignHud.java:517,563-571` locks the WorldRadar strip to `24px` tall, `baseScale = 37683` (`0.575x`, `fh = 9px`), `y0 = ry + 4` (`glyphTopY = ry + 3`, `0px` below the `ry+1..ry+2` orange stripe!), and tints text in the same `radarObjectiveColor` (`0xFFFF8844`).
  - Decoded `res/raw/smallfont.idx` + `smallfont_00_16b.pvr` (`512x512` 4x HDPV, `crops_v9_lens4.png` bottom-right): `'1'` (`w=6`, top-left hook + wide bottom foot) shrinks to `3px` wide and visually fuses with `']'` (`w=5`), so v8's `CampaignManager.java:3891` `"[ 1B: PWR 18 OR SMASH WEST WALL 3X ]"` still reads **`[ ]B:`** despite `~112px` of unused horizontal width on `714x320`! Furthermore, `'!'` at `0.50x` visually reads as capital **`I`** (`1 MORE HITI`, `SEAL OVERLOAD 2/3I`, `HIGH-ALT AA FLAKI` in `v8_hud_seams_audit.png`).
- **Impact:** The primary objective bar — the player's main navigational anchor — is squint-small, low-contrast orange-on-orange, and visibly garbled on every modern phone.
- **Proposed Fix:**
  1. Remove outer `"[ "` / `" ]"` brackets and replace noisy `!` tails in `CampaignManager.java:3891-3972` & `CampaignHud.java:21-34`.
  2. Set `fontSmall.iSpacing = 1` on `320p` (`FrontEnd.java:172`), bump WorldRadar strip height `24 -> 27px`, raise `baseScale` `37683 -> 44236` (`0.675x`, auto-fitted on `480x320`), set `y0 = ry + 5`, and draw radar text in `0xFFF5F8FF` white with a `1px` `0xAA000000` shadow.

### `[P1-03]` LIVE IN v8 — `common4444` HDPV Sprite Atlases Bleed Neighbor-Sprite Sliver Bars on `288` Upright `1.0x`-Zoom Entities (`27` High-Contrast)
- **Evidence:** Exhaustive `ImageSet.java`-exact (`flags=0x2`) binary pixel audit across all `21` HDPV `.idx` atlases in `Grabatron_Reborn_v8.apk`:
  - `common4444_00..04_16b.pvr` (`1,547` rects, `4x` Real-ESRGAN): **`288` rects** exhibit `alpha=41..255` cross-sprite border bleed at `off=0` HD px (**`27` high-contrast** with `alpha > 80` beside `0`-alpha interior — verified on `kempy-commando-shoot` fr0 top brown bar `85px, a=86`, `MrPredident` fr0 top `71px, a=93`, `farmer2-shoot` fr10 bottom `67px, a=255`, `cow-fall` fr4 top `62px, a=107`, `tank-debris-body` fr0 right `116px, a=93`), while **`0` rects** bleed at `off=1` logical px (`4` HD px)! Also `iap` `Loading` (`8` frames, `a=160..195`) and `saucer*` (`4` frames, `a=86..88`).
  - Code path: `AnimSprite.java:115-134` routes upright `1.0x`-zoom entities (`fpRot==0 && fpScale==65536`, ~95% of ground play!) through `ImageSequence.drawImageTrans()` (`ImageSequence.java:270` -> `g.drawRegion` with **`0px` UV inset** + `GL_LINEAR`), whereas `drawImageScaled()` (`L356`) and `drawSpriteRotated()` (`glGraphics.java:186-189`) already apply `u+1, v+1, w-2, h-2`!
- **Impact:** This is the **one remaining live atlas-seam bug in v8** — floating 1px horizontal/vertical dark or colored sliver lines appear above/beside upright soldiers, farmers, cows, President Hale, and tank debris whenever camera zoom is `1.0x`.
- **Proposed Fix:** In `CompatGL.drawSpriteQuad()` (`CompatGL.java:119`), apply a `0.25f` logical-px (`1.0` HD px) UV inset for `!pointSampling` sub-atlas quads (`w >= 16 && h >= 16 && (u > 0 || v > 0 || w < origWidth || h < origHeight)`), OR apply `+1/-2` inset inside `ImageSequence.drawImageTrans()` (`L270`) matching `drawImageScaled` & `drawSpriteRotated` (zero art rebuild needed).

### `[P1-04]` LIVE IN v8 — `TiledLevel` `GL_NEAREST` (`pointSampling=true`) Forces Blocky `2x2` Physical Pixelation on `1280p` Phones Despite Clean `v8` Tiles
- **Evidence:** `TiledLevel.java:445,456` sets `imgTiles.pointSampling = true` and `imgTiles2.pointSampling = true` -> `SimpleGLRenderer.java:489-490` binds `GL_NEAREST` (`9728.0f`) on `environmenttile1_16b.gif` and `level1parallax_16b.gif` (`2048x2048` HDPV, `256x256` per tile cell). On Pixel 10 Pro (`2856x1280`, `4x` logical `714x320`), each `128x128` logical tile maps to `512x512` physical pixels (`2.0x` magnification), rendering every hill silhouette and tree canopy as chunky `2x2` nearest-neighbor blocks.
- **Impact:** Visually degrades Nevada terrain and parallax art next to the razor-sharp `GL_LINEAR` 3D bosses, `SOLARIS-0`, and Radio Shack sprites — even though v8's clean `0/64`-bleed HDPV tiles + `CompatGL` `0.5f` (`1.0` actual texel) inset already prevent neighbor-tile sampling under `GL_LINEAR`! *(Note: `0.5f` inset puts `u0 = 1.0/2048`, so `GL_LINEAR` blends at most `25%` of same-tile texel `0` + `75%` of texel `1`, never touching neighbor texel `-0.5/2048`; bumping inset to `0.75f` logical px keeps `GL_LINEAR` strictly inside `[1..254]`.)*
- **Proposed Fix:** Set `pointSampling = false` (`GL_LINEAR`) for `HDPV` tile sheets (`compressedFormat == 0`) while applying a `0.75f * ooWidth` (`1.5` HD texel) UV inset inside `CompatGL.drawSpriteQuad()` for `origWidth == 1024 && origHeight == 1024` tile atlases (or explicit `isTileAtlas` boolean on `fgolImage`), verified on both `zoom=1.0` and `zoom=0.72` renders.

### `[P1-05]` LIVE IN v8 — Vertical Laser Barrier Curtain (`y=0..320`) Slices Behind Top Crystal HUD & Semi-Transparent Bottom WorldRadar
- **Evidence:** `CampaignHud.java:290` calls `RebornUiPanel.drawSectorBarrierCurtain(g, x, 0, displayHeight, ...)` across the full screen height `[0 .. 320]`. Although `GameScreen.paint()` (`GameScreen.java:706`) executes before vanilla HUD (`:717`) and `paintHudAndComms` (`:726`), the bright glowing white/crimson laser column still cuts straight behind the top Crystal Counter (`y=0..36`) and bleeds right through the translucent (`alpha=224`) bottom WorldRadar bar (`crops_v9_lens4.png` top-right & middle; `frames_v8/QA_SCENE_V8_TALONATOR_BARRIERS.png` Panel 6B).
- **Impact:** Visually clutters the top crystal readout and breaks HUD depth separation whenever the player fights or maneuvers near a locked barrier.
- **Proposed Fix:** Clamp vertical barrier curtains in `CampaignHud.java:290` to `[safeTop + 34 .. displayHeight - safeBottom - 32]` (or add an `8px` top/bottom alpha fade cap) so laser walls frame the playfield cleanly between the Top HUD and Bottom WorldRadar.

### `[P1-06]` LIVE IN v8 — Barrier Pill `"SMASH 3X"` Is Ambiguous, Chapter-Only Locks Mislabel as PWR Lock, & `dxTiles` Guards Player Instead of Camera
- **Evidence:**
  - `CampaignHud.java:331,337,461` displays `"SMASH 3X"` on overloadable barriers (`B1..B5`) without clarifying that hull-ramming repulses the player for `-28 HP`, while only fast thrown props (`>= 18 m/s`) or weapon/module hits trigger overload (`CampaignManager.java:1101, 2406`).
  - `CampaignHud.java:335-344` falls through to `"LOCKED / T2 PWR 30"` even when the player already satisfies PWR/Tier and is blocked strictly by `chapter < BARRIER_REQ_CHAPTER[i]`.
  - `CampaignHud.java:260,393` guards `|BARRIER_TILE_X[i] - ptx| <= 24` against player tile `ptx`, whereas `TiledLevel.worldToScreenPos()` (`TiledLevel.java:2119`) subtracts `TiledLevel.fpGameCameraX` (vulnerable to 32-bit wrap during detached camera pans).
- **Impact:** Players ram laser walls losing HP wondering why `"SMASH 3X"` failed, or grind unnecessary PWR on chapter-locked walls.
- **Proposed Fix:**
  1. Rename `"SMASH 3X"` -> `"THROW/HIT 3X"` (or `"HIT WALL 3X"`) and check `chapter < BARRIER_REQ_CHAPTER[i]` first to display `"CH." + reqCh + " GOAL"` instead of a PWR tag.
  2. Guard `dxTiles` against BOTH `ptx` and `TiledLevel.fpGameCameraX >> 20` (or widen `TiledLevel.worldToScreenPos()` to clamp `long x2` before `(int)`).

### `[P1-07]` LIVE IN v8 — `ImageSequence.drawImageScaledClipped()` Omits Horizontal UV Crop & `RebornShipSystems` Uses Full-Screen `hudClip`
- **Evidence:** `ImageSequence.java:331-337` adjusts `srcY`/`srcH` (`dy2`/`dy3`) when vertically clipped against `BaseScreen.visibleRect`, but narrows destination `clip[2]` while passing **uncropped** `getClipRectX(frame), _w` to `drawRegionStretched()` — horizontally squashing any edge-clipped glyph into a thin needle. Meanwhile `RebornShipSystems.java:5068,5129,5183` sets `hudClip` to full screen `(0, 0, displayWidth, displayHeight)` and omits `fitScale` (on `480x320`, `SINGULARITY BEAM` + `CAP +3` grows `pillW` to `134px` crowding the Comms area; any Boost label > `82px` overflows its `92px` badge unclipped).
- **Impact:** Edge-clipped HUD text squashes instead of clipping cleanly, and module/boost pills lack overflow protection.
- **Proposed Fix:** Add symmetric `dx2`/`dx3` horizontal UV crop math in `ImageSequence.drawImageScaledClipped()` (`L331-337`, 4 lines) and pass per-pill clip rects + `fitScale` in `RebornShipSystems.drawHud()`.

### `[P1-08]` LIVE IN v8 — `smallfont` Atlas (`72/91` Glyphs Adjacent to Non-Zero Alpha) Sampled With `0px` UV Inset + `GL_LINEAR`
- **Evidence:** Direct binary scan of `smallfont_00_16b.pvr` (`512x512` 4x HDPV, `orig=128x128`) against `smallfont.idx` shows **`72 / 91` glyphs** have non-transparent (`alpha > 20`) pixels immediately outside their clip rectangle (`1px` outside `x0/y0/x1/y1`). Because `smallfont.pointSampling == false` (`GL_LINEAR`) and `ImageSequence.drawImageScaledClipped()` (`ImageSequence.java:336`) passes exact un-inset UVs, GPU bilinear filtering at fractional scales (`0.50x..0.70x`) samples adjacent glyph silhouettes along top/bottom/side edges.
- **Impact:** Adds subtle vertical/horizontal haze and ghost ticks around small HUD glyphs (`[ 1B:`, `OVERLOAD 2/3`, `T4 PWR 82`) on Pixel 10 Pro's PowerVR/ANGLE GPU.
- **Proposed Fix:** Apply a `0.15f`–`0.25f` logical-px (`0.6`–`1.0` HD px) UV inset in `CompatGL.drawSpriteQuad()` for `smallfont` (or inside `ImageSequence.drawImageScaledClipped()` when `w >= 4 && h >= 8`), tested on `v8_hud_seams_audit.png` to confirm zero serif clipping.

### `[P1-09]` LIVE IN v8 — Simultaneous Top-Center HUD Overlap Between Radio Dale Pills & Centered Vanilla Mission Messages
- **Evidence:** `RebornNpcWorld.java:1434-1470` positions `51.9 FM JAMMER` at `safeTop + 38` (or `safeTop + 64..78` when a Boss HP bar is active) and `< CRYSTAL 40M` directly beneath at `safeTop + 81..95`. Meanwhile `CampaignBridge.getMissionMessageY()` (`CampaignBridge.java:251`) centers vanilla mission banners at `safeTop + 74..90`.
- **Impact:** When a Boss fight, active Radio Dale Jammer, and vanilla Mission Message overlap, centered top HUD banners stack directly on top of each other.
- **Proposed Fix:** Query `RebornNpcWorld.getTopOverlayBottomY()` inside `CampaignBridge.getMissionMessageY()` (or move `< CRYSTAL 40M` to top-left below the Pause icon when a Boss bar or Mission banner is visible).

### `[P2-10]` LIVE IN v8 — `40` Raw `g.setBlendMode()` Calls Bypass `GfxBridge.syncBlendMode()`
- **Evidence:** `RebornBosses.java` (`26` calls) and `RebornNpcWorld.java` (`14` calls) call `fgolGraphics.setBlendMode(1/0)` directly instead of `GfxBridge.syncBlendMode(g, mode)`, leaving `AnimSprite.lastBlendMode` out of sync.
- **Impact:** Latent additive/normal blend carryover hazard on any future early return or interaction with `effects.paint(g, 1)` (`GameScreen.java:700-704`).
- **Proposed Fix:** Replace all `40` raw `g.setBlendMode(...)` calls in `RebornBosses.java` and `RebornNpcWorld.java` with `GfxBridge.syncBlendMode(g, ...)`.

### `[P2-11]` VERIFIED CLEAN IN v8 (Preventive Hardening) — `RebornGfx` `41/41` WebPs Pass, but `drawSprite(fpRot==0)` Omits `1px` Inset
- **Evidence:** Binary audit of all `41/41` `assets/reborn/*.webp` in `Grabatron_Reborn_v8.apk` confirms `0` outer-border alpha (`T=B=L=R=0`) on all `35` non-portrait sprites, clean `GL_CLAMP_TO_EDGE` + `1px` POT gutter on `6` portraits, exact `1px` cell inset in `drawSpriteFrame`/`drawSpriteFrameClippedY`, and `0` missing ASCII glyphs across all `1,025` studio strings. However, `RebornGfx.drawSprite()` (`L426`, `fpRot==0`) omits the `1px` UV inset that `fpRot!=0` (`L433`) applies.
- **Impact:** Zero visible defects today in v8, but any future sprite packed flush to its edge will bleed under `GL_LINEAR` when drawn unrotated.
- **Proposed Fix:** Apply the same `1px` UV inset on `RebornGfx.drawSprite()` (`fpRot==0`) or enforce `>= 2px` transparent outer padding as a mandatory WebP CI gate.

### `[P2-12]` QA PIPELINE GAP — `render_visual_qa.py` Masked `[P0-01]` & `[P0-02]` by Omitting Hardware `BitmapFont` Vertical Centering
- **Evidence:** In `scratch/reborn/qa/render_visual_qa.py`, `MockGLCanvas.draw_text()` draws scaled text starting at `y0` with `iOffsetTop = 0` and `iSpacing = 1`, whereas real Pixel 10 Pro hardware runs `FrontEnd.fontSmall.iOffsetTop = -1`, `iSpacing = 0`, and `BitmapFont.java:237` + `ImageSequence.java:314` half-height centering (`glyphTopY = y0 - 1`). Comparing `frames_v8/QA_SCENE_V8_TALONATOR_BARRIERS.png` against `v8_hud_seams_audit.png` Panel 1 proves this `1–2px` discrepancy completely hid `[P0-01]` across v5–v8 visual QA gates.
- **Impact:** Automated visual QA frames looked cleaner than real Pixel 10 Pro screenshots on compact `drawArcadePanel` badges.
- **Proposed Fix:** Port the exact `draw_text_exact_hw()` (`BitmapFont.java:232-238` + `ImageSequence.java:311-339` + `FrontEnd.java:172-173` `iOffsetTop=-1, iSpacing=0` + `GfxBridge.pushFontClipRect`) into `render_visual_qa.py` during the v9 implementation phase and add an automated pixel-collision check verifying `0` text pixels overlapping `drawArcadePanel`'s accent stripe.
