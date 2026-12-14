# Grabatron: REBORN v5 — Minimal Smali Patch Spec (`RebornNpcWorld` Depth Pass)

> **Owner:** `@boss-ai-dev`
> **Target Integrator:** `@reborn-integrator`
> **Pristine Base Audited:** `scratch\apktool_out_backup_pre_dlc\smali\com\fgol\game\GameScreen.smali`
> **Delta Summary:** **1 single line** inserted in `GameScreen.paint(fgolGraphics)` (`0` extra `.locals`, `0` register shifts, `0` conflicts with v1–v4 patches).
> All other `RebornNpcWorld` lifecycle hooks (`reset`, `process`, `paintWorldForeground`, `paintHudOverlay`, `saveRunState`/`loadRunState`, `onModuleExplosion`, and `BossBridge.isBossProxyObj`/`clearAllSatelliteProxies`) piggyback 100% inside Java with **ZERO** additional smali edits!

---

## Patch 1A — `GameScreen.smali`: `paint(Lcom/fgol/platform/graphics/fgolGraphics;)V`

**Purpose:** Renders `PARANOIA RADIO SHACK` (`tx = 231`), its rotating rooftop `Signal Dish`, and grounded/dizzy `RADIO DALE 51.9` strictly **ON TOP OF** the foreground grass tile layer (`tiledLevel.drawTiles(g, 0)`) and strictly **BEHIND** the player saucer (`drawLayer = 7`), chain, and claw (`drawGameObjects(g, 4, 9)`) — matching vanilla Nevada buildings 1:1.

**Register Safety Proof:**
- Method `GameScreen.paint(Lcom/fgol/platform/graphics/fgolGraphics;)V` has `.locals 4`, so `p0 = v4`, `p1 = v5 < 16` (`invoke-static {p1}` is 100% legal without `/range` or `.locals` change).
- `RebornNpcWorld.paintWorldBehindPlayer(g)` calls `RebornGfx.resetGraphicsState(g)` at both entry and exit, leaving `fgolGraphics` color/tint/blend state spotless for `drawGameObjects(g, 4, 9)`.

**Exact Pristine Anchor (`GameScreen.smali`, lines 5661–5672 — verified `matches == 1`):**
```smali
    .line 798
    sget-object v0, Lcom/fgol/game/GameScreen;->tiledLevel:Lcom/fgol/game/TiledLevel;

    invoke-virtual {v0, p1, v2}, Lcom/fgol/game/TiledLevel;->drawTiles(Lcom/fgol/platform/graphics/fgolGraphics;I)V

    .line 799
    const/4 v0, 0x4

    const/16 v1, 0x9

    invoke-virtual {p0, p1, v0, v1}, Lcom/fgol/game/GameScreen;->drawGameObjects(Lcom/fgol/platform/graphics/fgolGraphics;II)V
```

**Replacement:**
```smali
    .line 798
    sget-object v0, Lcom/fgol/game/GameScreen;->tiledLevel:Lcom/fgol/game/TiledLevel;

    invoke-virtual {v0, p1, v2}, Lcom/fgol/game/TiledLevel;->drawTiles(Lcom/fgol/platform/graphics/fgolGraphics;I)V

    invoke-static {p1}, Lcom/fgol/reborn/RebornNpcWorld;->paintWorldBehindPlayer(Lcom/fgol/platform/graphics/fgolGraphics;)V

    .line 799
    const/4 v0, 0x4

    const/16 v1, 0x9

    invoke-virtual {p0, p1, v0, v1}, Lcom/fgol/game/GameScreen;->drawGameObjects(Lcom/fgol/platform/graphics/fgolGraphics;II)V
```

---

## Integrator Packaging Reminder
Package the 2 new clean-room classes in `scratch\reborn\src\bosses\` into `smali_classes2\` alongside all existing 14 studio classes (`16` studio Java files total):
- `com/fgol/game/NpcBridge.smali`
- `com/fgol/reborn/RebornNpcWorld.smali`
