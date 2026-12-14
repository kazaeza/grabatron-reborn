# Grabatron: REBORN — Aerial Duel Boss Smali Hooks (`bosses/HOOKS.md`)

**Owner:** `@boss-ai-dev`  
**Target Baseline:** Pristine `scratch\apktool_out_backup_pre_dlc\smali\com\fgol\game\` (line-verified, ZERO legacy `com.fgol.dlc` references)  
**Java Sources:**
- `scratch\reborn\src\bosses\com\fgol\reborn\RebornBosses.java`
- `scratch\reborn\src\bosses\com\fgol\game\BossBridge.java`

> **Zero Smali Overlap Guarantee:** Every hook below touches only `GameLogic.smali`, `GameScreen.smali`, `ObjBlastRadius.smali`, and `ObjBullet.smali`. No edits to `ShipStats.smali`, `ScreenUpgrades.smali`, `ObjHelicopter.smali`, or renderer files. All 4 bosses are 100% custom mobile aerial duelists rendered via `RebornGfx` (zero vanilla helicopter boss hijacks, zero static towers).

---

## 1. `com/fgol/game/GameLogic.smali`

### Hook 1A — Reset Boss State on New Run (`newGame()V`)
- **Pristine Anchor (`GameLogic.smali` L4542–L4545):**
  ```smali
      invoke-virtual {v4, v5}, Lcom/fgol/game/MissionManager;->setStartPoint(I)V

      .line 335
      return-void
  ```
- **Insert right after L4542 (before `return-void`):**
  ```smali
      invoke-static {}, Lcom/fgol/reborn/RebornBosses;->reset()V
  ```

### Hook 1B — Respawn Grace & Safe Reposition on Player Death (`nextGameState(I)V`)
- **Pristine Anchor (`GameLogic.smali` L4629–L4635, inside `:pswitch_2` state `3`):**
  ```smali
      invoke-static {}, Lcom/fgol/game/MissionManager;->get()Lcom/fgol/game/MissionManager;

      move-result-object v0

      invoke-virtual {v0}, Lcom/fgol/game/MissionManager;->onPlayerDeath()V

      goto :goto_0
  ```
- **Insert right after L4633 (before `goto :goto_0`):**
  ```smali
      invoke-static {}, Lcom/fgol/reborn/RebornBosses;->onPlayerDeath()V
  ```

### Hook 1C — Per-Frame Boss AI, Physics, Collisions & Telegraph Update (`process()V`)
- **Pristine Anchor (`GameLogic.smali` L4719–L4726):**
  ```smali
      invoke-static {}, Lcom/fgol/game/MissionManager;->get()Lcom/fgol/game/MissionManager;

      move-result-object v0

      invoke-virtual {v0}, Lcom/fgol/game/MissionManager;->process()V

      .line 381
      sget v0, Lcom/fgol/game/GameApp;->fp_deltatime:I
  ```
- **Insert right after L4723 (and right after `CampaignManager.process(p0)` if both hook here, before `sget v0, GameApp->fp_deltatime`):**
  ```smali
      invoke-static {p0}, Lcom/fgol/reborn/RebornBosses;->process(Lcom/fgol/game/GameLogic;)V
  ```
  *(Register check: `.locals 4`, so `p0 = v4 < 16`; `invoke-static {p0}` is valid 4-bit register syntax.)*

---

## 2. `com/fgol/game/GameScreen.smali`

### Hook 2A — World Boss HD Sprite, Telegraph, Shield Rings & Solar Beam (`paint(fgolGraphics)V`)
- **Pristine Anchor (`GameScreen.smali` L5667–L5676):**
  ```smali
      const/4 v0, 0x4

      const/16 v1, 0x9

      invoke-virtual {p0, p1, v0, v1}, Lcom/fgol/game/GameScreen;->drawGameObjects(Lcom/fgol/platform/graphics/fgolGraphics;II)V

      .line 800
      sget-boolean v0, Lcom/fgol/game/GameScreen;->reducedBackgroundFX:Z
  ```
- **Insert right after L5671 (before `sget-boolean v0, GameScreen->reducedBackgroundFX`):**
  ```smali
      invoke-static {p1}, Lcom/fgol/reborn/RebornBosses;->paintWorld(Lcom/fgol/platform/graphics/fgolGraphics;)V
  ```
  *(Register check: `.locals 4`, so `p1 = v5 < 16`. Draws cleanly in world space over gameplay layers 4..9 and beneath front clouds / HUD / screen fades. Ends with `RebornGfx.resetGraphicsState(g)`.)*

### Hook 2B — Boss HP Bar, Phase Tag & Offscreen Edge Badge (`paint(fgolGraphics)V`)
- **Pristine Anchor (`GameScreen.smali` L5735–L5740):**
  ```smali
      :cond_5
      invoke-virtual {p0, p1}, Lcom/fgol/game/GameScreen;->drawWorldText(Lcom/fgol/platform/graphics/fgolGraphics;)V

      .line 820
      :cond_6
  ```
- **Insert right after L5736 (before `:cond_6`, cleanly sequenced with `RebornShipSystems` / `CampaignHud` / `CommsDialogUI`):**
  ```smali
      invoke-static {p1}, Lcom/fgol/reborn/RebornBosses;->paintHud(Lcom/fgol/platform/graphics/fgolGraphics;)V
  ```

---

## 3. `com/fgol/game/ObjBlastRadius.smali`

### Hook 3A — Boss Missile Damage Normalization (`<= 1.25x` Progress Cap) & `0.38s` Player i-Frames (`aiUpdateStateIdle()V`)
- **Pristine Anchor (`ObjBlastRadius.smali` L815–L838, inside `if-nez v4, :cond_d` where `obj.objClass == 0` is guaranteed to be `ObjPlayer`):**
  ```smali
      iget v4, v2, Lcom/fgol/game/GameObj;->objClass:I

      if-nez v4, :cond_d

      .line 187
      int-to-long v4, v3

      sget v6, Lcom/fgol/game/ObjBlastRadius;->cfpGlobalPlayerDamageScale:I

      int-to-long v6, v6

      mul-long/2addr v4, v6

      const/16 v6, 0x10

      shr-long/2addr v4, v6

      long-to-int v3, v4

      .line 190
      :goto_6
      move-object/from16 v0, p0

      iget v4, v0, Lcom/fgol/game/ObjBlastRadius;->subType:I
  ```
- **Insert right after L832 (`long-to-int v3, v4`) and before `:goto_6` (L835):**
  ```smali
      move-object/from16 v4, p0

      invoke-static {v4, v3}, Lcom/fgol/game/BossBridge;->adjustPlayerBlastDamage(Lcom/fgol/game/ObjBlastRadius;I)I

      move-result v3
  ```
  *(Register check: `.locals 24` -> `p0 = v24 >= 16`. Copying `p0` into dead register `v4` — immediately clobbered at L838 — keeps both `v4` and `v3` in 4-bit range `< 16` with ZERO `.locals` change. Vanilla blasts return `v3` untouched.)*

### Hook 3B — Player Explosion & Smart Bomb Damage Detection (`aiUpdateStateIdle()V`)
- **Pristine Anchor (`ObjBlastRadius.smali` L1010–L1015):**
  ```smali
      :cond_10
      sget-object v4, Lcom/fgol/game/ObjBlastRadius;->game:Lcom/fgol/game/GameLogic;

      const/high16 v5, 0x10000

      invoke-virtual {v4, v5}, Lcom/fgol/game/GameLogic;->requestScreenShake(I)V
  ```
- **Insert right after `:cond_10` (L1010) and before L1011:**
  ```smali
      invoke-static/range {p0 .. p0}, Lcom/fgol/reborn/RebornBosses;->onBlastRadius(Lcom/fgol/game/ObjBlastRadius;)V
  ```
  *(Register check: `invoke-static/range {p0 .. p0}` safely handles `p0 = v24 >= 16`.)*

---

## 4. `com/fgol/game/ObjBullet.smali`

### Hook 4A — Boss Bolt Damage Normalization & `0.38s` Multi-Hit Player i-Frames (`aiUpdateStateIdle()V`)
- **Pristine Anchor (`ObjBullet.smali` L311–L334, inside `if-nez v2, :cond_4` where `obj.objClass == 0` is guaranteed to be `ObjPlayer`):**
  ```smali
      iget v2, v0, Lcom/fgol/game/GameObj;->objClass:I

      if-nez v2, :cond_4

      iget v2, p0, Lcom/fgol/game/ObjBullet;->fpDamage:I

      int-to-long v2, v2

      sget v4, Lcom/fgol/game/ObjBullet;->cfpGlobalPlayerDamageScale:I

      int-to-long v4, v4

      mul-long/2addr v2, v4

      const/16 v4, 0x10

      shr-long/2addr v2, v4

      long-to-int v1, v2

      .line 159
      .local v1, "damage":I
      :goto_2
  ```
- **Insert right after L329 (`long-to-int v1, v2`) and before `:goto_2` (L333):**
  ```smali
      invoke-static {p0, v1}, Lcom/fgol/game/BossBridge;->adjustPlayerBulletDamage(Lcom/fgol/game/ObjBullet;I)I

      move-result v1
  ```
  *(Register check: `.locals 14` -> `p0 = v14 < 16` and `v1 < 16`; valid 4-bit register invoke with ZERO `.locals` change. Vanilla enemy bullets return `v1` untouched.)*
