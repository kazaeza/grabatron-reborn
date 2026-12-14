# Grabatron: REBORN v4 — 3 Independent Save Slots Smali Patch Spec (`SMALI_PATCHES_SLOTS_V4.md`)

**Author:** `input-physics-dev`
**Integrator:** `@reborn-integrator` (`scratch/tools/apply_reborn_hooks.py`)
**Verified Against:** Pristine `scratch/apktool_out_backup_pre_dlc/smali/com/fgol/game/GameApp.smali` (4/4 anchors verified `matches == 1`, zero overlap with existing `loadOptions`/`saveOptions`/`autoLoad`/`autoSave` hooks).

## Overview

Routes all vanilla save/load calls for `missions.bin` and `savegame.bin` in `GameApp.smali` through `PlatformBridge.getActiveSlotFileName(String)`:
- **Slot 0 (`SLOT 1`):** `"missions.bin"`, `"savegame.bin"` (100% backwards-compatible with existing v1/v2/v3 saves).
- **Slot 1 (`SLOT 2`):** `"slot2_missions.bin"`, `"slot2_savegame.bin"`.
- **Slot 2 (`SLOT 3`):** `"slot3_missions.bin"`, `"slot3_savegame.bin"`.

*(Note: `options.bin` already routes through `PlatformBridge.loadOptionsSafe()` / `saveOptionsAtomic()`, which delegate to the active slot in v4. `reborn_campaign.bin` and `reborn_runstate.bin` route through `PlatformBridge.getActiveSlotFileName(...)` inside `CampaignManager.java`.)*

---

## Patch 1A — `GameApp.loadGame(Z)Z` (pristine lines 257–261)

**Register Audit:** `.locals 7`; `v6` is loaded with `"savegame.bin"` and consumed exclusively by `openFileInput(String)`. Zero `.locals` increase.

**Old (exact 1-match anchor in pristine `GameApp.smali`):**
```smali
    sget-object v5, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v6, "savegame.bin"

    invoke-virtual {v5, v6}, Lcom/fgol/platform/system/Host;->openFileInput(Ljava/lang/String;)Ljava/io/FileInputStream;
```

**New:**
```smali
    sget-object v5, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v6, "savegame.bin"

    invoke-static {v6}, Lcom/fgol/game/PlatformBridge;->getActiveSlotFileName(Ljava/lang/String;)Ljava/lang/String;

    move-result-object v6

    invoke-virtual {v5, v6}, Lcom/fgol/platform/system/Host;->openFileInput(Ljava/lang/String;)Ljava/io/FileInputStream;
```

---

## Patch 1B — `GameApp.loadMissions()V` (pristine lines 359–363)

**Register Audit:** `.locals 5`; `v4` is loaded with `"missions.bin"` and consumed exclusively by `openFileInput(String)`. Zero `.locals` increase.

**Old (exact 1-match anchor in pristine `GameApp.smali`):**
```smali
    sget-object v3, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v4, "missions.bin"

    invoke-virtual {v3, v4}, Lcom/fgol/platform/system/Host;->openFileInput(Ljava/lang/String;)Ljava/io/FileInputStream;
```

**New:**
```smali
    sget-object v3, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v4, "missions.bin"

    invoke-static {v4}, Lcom/fgol/game/PlatformBridge;->getActiveSlotFileName(Ljava/lang/String;)Ljava/lang/String;

    move-result-object v4

    invoke-virtual {v3, v4}, Lcom/fgol/platform/system/Host;->openFileInput(Ljava/lang/String;)Ljava/io/FileInputStream;
```

---

## Patch 1C — `GameApp.saveGame()V` (pristine lines 527–533)

**Register Audit:** `.locals 8`; `v6` is loaded with `"savegame.bin"` and consumed exclusively by `openFileOutput(String, int)`. Zero `.locals` increase.

**Old (exact 1-match anchor in pristine `GameApp.smali`):**
```smali
    sget-object v5, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v6, "savegame.bin"

    const/4 v7, 0x0

    invoke-virtual {v5, v6, v7}, Lcom/fgol/platform/system/Host;->openFileOutput(Ljava/lang/String;I)Ljava/io/FileOutputStream;
```

**New:**
```smali
    sget-object v5, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v6, "savegame.bin"

    invoke-static {v6}, Lcom/fgol/game/PlatformBridge;->getActiveSlotFileName(Ljava/lang/String;)Ljava/lang/String;

    move-result-object v6

    const/4 v7, 0x0

    invoke-virtual {v5, v6, v7}, Lcom/fgol/platform/system/Host;->openFileOutput(Ljava/lang/String;I)Ljava/io/FileOutputStream;
```

---

## Patch 1D — `GameApp.saveMissions()V` (pristine lines 612–618)

**Register Audit:** `.locals 5`; `v3` is loaded with `"missions.bin"` and consumed exclusively by `openFileOutput(String, int)`. Zero `.locals` increase.

**Old (exact 1-match anchor in pristine `GameApp.smali`):**
```smali
    sget-object v2, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v3, "missions.bin"

    const/4 v4, 0x0

    invoke-virtual {v2, v3, v4}, Lcom/fgol/platform/system/Host;->openFileOutput(Ljava/lang/String;I)Ljava/io/FileOutputStream;
```

**New:**
```smali
    sget-object v2, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v3, "missions.bin"

    invoke-static {v3}, Lcom/fgol/game/PlatformBridge;->getActiveSlotFileName(Ljava/lang/String;)Ljava/lang/String;

    move-result-object v3

    const/4 v4, 0x0

    invoke-virtual {v2, v3, v4}, Lcom/fgol/platform/system/Host;->openFileOutput(Ljava/lang/String;I)Ljava/io/FileOutputStream;
```
