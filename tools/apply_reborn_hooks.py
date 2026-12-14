#!/usr/bin/env python3
"""
Grabatron: REBORN — Clean-Room Build Integrator, Patcher, Packager & Verifier.

CRITICAL CLEAN-ROOM GUARANTEES:
  1. Always starts strictly from pristine `scratch/apktool_out_backup_pre_dlc/`
     (NEVER modifies that backup directory!).
  2. Verifies & restores all 237/237 pristine 4x HD `res/raw/*` textures directly
     from `scratch/Grabatron_1.5.5_HD_Android16_Pixel10Pro.apk` (bit-for-bit CRC parity).
  3. Zero legacy `com.fgol.dlc.*` classes carried over — wipes `smali_classes2` cleanly
     and compiles only `scratch/reborn/src/**/*.java` (`com.fgol.reborn.*` + thin
     `com.fgol.game.*Bridge` classes).
  4. Packs all custom HD assets from `scratch/reborn/assets/packed/*.webp` into
     `apktool_out/assets/reborn/` (stored via `doNotCompress: webp`, total APK < 50 MB).
  5. Signs with the identical `scratch/grabatron_debug.jks` keystore so Pixel 10 Pro
     upgrades seamlessly while preserving user data.
  6. Runs full verification suite: size < 50 MB, apksigner v2+v3 & cert match,
     zipalign, aapt2 badging, 237/237 HD raw parity, assets/reborn/*.webp parity,
     zero legacy dlc classes, cross-DEX static linker (0 unresolved), dexdump -d,
     jadx decompilation audit, and BitmapFont universal ASCII charset audit.

Usage:
  python apply_reborn_hooks.py --dry-check     # Validate backup, HD raw parity & toolchain (no writes)
  python apply_reborn_hooks.py --patch         # Restore clean base + assets + manifest/resources + smali hooks
  python apply_reborn_hooks.py --compile       # Compile scratch/reborn/src -> smali_classes2
  python apply_reborn_hooks.py --build         # apktool b + zipalign + apksigner -> Grabatron_Reborn_v9.apk
  python apply_reborn_hooks.py --verify        # Run full verification suite on Grabatron_Reborn_v9.apk
  python apply_reborn_hooks.py --all           # Full clean-room end-to-end build + verify
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
import zipfile
import zlib

# ---------------------------------------------------------------------------
# Paths & Toolchain Configuration
# ---------------------------------------------------------------------------
ROOT = os.environ.get(
    "GRABATRON_SCRATCH_DIR",
    os.path.abspath(os.path.join(os.path.dirname(__file__), "..")),
)
BACKUP = os.path.join(ROOT, "apktool_out_backup_pre_dlc")
HD_BASELINE_APK = os.path.join(ROOT, "Grabatron_1.5.5_HD_Android16_Pixel10Pro.apk")
OUT = os.path.join(ROOT, "apktool_out")
SMALI = os.path.join(OUT, "smali", "com", "fgol")
SMALI_CLASSES2 = os.path.join(OUT, "smali_classes2")

REBORN_DIR = os.path.join(ROOT, "reborn")
REBORN_SRC = os.path.join(REBORN_DIR, "src")
REBORN_ASSETS_PACKED = os.path.join(REBORN_DIR, "assets", "packed")
REBORN_RAW_OVERRIDES = os.path.join(REBORN_DIR, "assets", "raw_overrides")
REBORN_CLASSES = os.path.join(ROOT, "reborn_classes")
REBORN_DEX = os.path.join(ROOT, "reborn_dex")
REBORN_SMALI_TMP = os.path.join(ROOT, "reborn_smali_tmp")
VERIFY_JADX_DIR = os.path.join(ROOT, "verify_reborn_v9_jadx")

TOOLS = os.path.join(ROOT, "tools")
APKTOOL_JAR = os.path.join(TOOLS, "apktool.jar")
CLASSPATH_JAR = os.path.join(TOOLS, "grabatron_classpath.jar")
JADX_BAT = os.path.join(TOOLS, "jadx", "bin", "jadx.bat")
KEYSTORE = os.path.join(ROOT, "grabatron_debug.jks")

ANDROID_SDK = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or ""
ANDROID_JAR = os.path.join(ANDROID_SDK, "platforms", "android-37.0", "android.jar")
BUILD_TOOLS = os.path.join(ANDROID_SDK, "build-tools", "36.0.0")
D8_BAT = os.path.join(BUILD_TOOLS, "d8.bat")
ZIPALIGN_EXE = os.path.join(BUILD_TOOLS, "zipalign.exe")
APKSIGNER_BAT = os.path.join(BUILD_TOOLS, "apksigner.bat")
AAPT2_EXE = os.path.join(BUILD_TOOLS, "aapt2.exe")
DEXDUMP_EXE = os.path.join(BUILD_TOOLS, "dexdump.exe")

UNSIGNED_APK = os.path.join(ROOT, "grabatron_reborn_unsigned.apk")
ALIGNED_APK = os.path.join(ROOT, "grabatron_reborn_aligned.apk")
FINAL_APK = os.path.join(ROOT, "Grabatron_Reborn_v9.apk")

MAX_APK_BYTES = 50_000_000  # Strictly < 50 MB for Telegram delivery
EXPECTED_HD_RAW_COUNT = 237

# Exact universal BitmapFont ASCII charset verified from smallfont.idx / mediumfont.idx / largefont.idx
# mediumfont & largefont auto-uppercase lowercase a-z via BitmapFont.slgToUpperCase().
UNIVERSAL_SAFE_CHARS = set(
    " \n\r\t!#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[]_abcdefghijklmnopqrstuvwxyz"
)

patch_count = 0


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------
def run_cmd(cmd, label, check=True, capture=False):
    print(f"  [RUN] {label}")
    res = subprocess.run(
        cmd,
        capture_output=capture,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    if check and res.returncode != 0:
        if capture:
            if res.stdout:
                print(res.stdout[-4000:])
            if res.stderr:
                print(res.stderr[-4000:])
        raise RuntimeError(f"Command failed [{label}] with exit code {res.returncode}")
    return res


def read_text(path):
    with open(path, "r", encoding="utf-8") as f:
        return f.read()


def write_text(path, content):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(content)


def crc32_file(path):
    crc = 0
    with open(path, "rb") as f:
        while True:
            chunk = f.read(65536)
            if not chunk:
                break
            crc = zlib.crc32(chunk, crc)
    return crc & 0xFFFFFFFF


def replace_exact(path, old, new, label):
    global patch_count
    txt_norm = read_text(path).replace("\r\n", "\n")
    old_norm = old.replace("\r\n", "\n")
    new_norm = new.replace("\r\n", "\n")
    cnt = txt_norm.count(old_norm)
    if cnt != 1:
        raise RuntimeError(f"PATCH FAILED [{label}] in {path}: expected 1 match, found {cnt}")
    txt_norm = txt_norm.replace(old_norm, new_norm, 1)
    write_text(path, txt_norm)
    patch_count += 1
    print(f"  [OK] {label}")


def replace_method(path, method_header, new_method_text, label):
    global patch_count
    txt = read_text(path).replace("\r\n", "\n")
    idx = txt.find(method_header)
    if idx == -1:
        raise RuntimeError(f"METHOD NOT FOUND [{label}] in {path}: {method_header}")
    if txt.find(method_header, idx + 1) != -1:
        raise RuntimeError(f"DUPLICATE METHOD [{label}] in {path}: {method_header}")
    end_marker = "\n.end method"
    end_idx = txt.find(end_marker, idx)
    if end_idx == -1:
        raise RuntimeError(f"END METHOD NOT FOUND [{label}] in {path}")
    end_idx += len(end_marker)
    txt = txt[:idx] + new_method_text.replace("\r\n", "\n").strip("\n") + txt[end_idx:]
    write_text(path, txt)
    patch_count += 1
    print(f"  [OK] {label}")


def append_methods(path, methods_text, guard_signatures, label):
    global patch_count
    txt = read_text(path).replace("\r\n", "\n")
    for sig in guard_signatures:
        if sig in txt:
            raise RuntimeError(f"APPEND GUARD FAILED [{label}] in {path}: already contains {sig}")
    txt = txt.rstrip("\n") + "\n\n" + methods_text.replace("\r\n", "\n").strip("\n") + "\n"
    write_text(path, txt)
    patch_count += 1
    print(f"  [OK] {label}")


# ---------------------------------------------------------------------------
# Phase A: Clean-Room Base Restore & HD Texture Parity
# ---------------------------------------------------------------------------
def verify_backup_and_toolchain():
    print("\n=== [CHECK] Verifying Pristine Backup, HD Baseline APK & Toolchain ===")
    for p in [BACKUP, HD_BASELINE_APK, APKTOOL_JAR, CLASSPATH_JAR, ANDROID_JAR,
              D8_BAT, ZIPALIGN_EXE, APKSIGNER_BAT, AAPT2_EXE, DEXDUMP_EXE, JADX_BAT, KEYSTORE]:
        if not os.path.exists(p):
            raise RuntimeError(f"Missing required path: {p}")

    # Verify backup has zero legacy dlc/reborn references
    smali_cnt = 0
    for dp, _, fns in os.walk(os.path.join(BACKUP, "smali")):
        for fn in fns:
            if fn.endswith(".smali"):
                smali_cnt += 1
                txt = read_text(os.path.join(dp, fn))
                if "com/fgol/dlc" in txt or "com/fgol/reborn" in txt:
                    raise RuntimeError(f"Backup contaminated: {os.path.join(dp, fn)}")
    print(f"  [OK] Pristine backup verified: {smali_cnt} vanilla smali files, 0 dlc/reborn refs")

    with zipfile.ZipFile(HD_BASELINE_APK, "r") as zf:
        raws = [zi for zi in zf.infolist() if zi.filename.startswith("res/raw/")]
        if len(raws) != EXPECTED_HD_RAW_COUNT:
            raise RuntimeError(f"Expected {EXPECTED_HD_RAW_COUNT} HD res/raw entries, found {len(raws)}")
    print(f"  [OK] HD baseline APK verified: {EXPECTED_HD_RAW_COUNT} res/raw entries")
    print("  [OK] Full Android SDK + apktool + jadx + keystore toolchain present")


def restore_clean_base():
    """Restore pristine pre-DLC smali, manifest, apktool.yml, res/layout, res/values.
    Wipes stale build/, smali_classes2/, assets/reborn/, values-v28/v30, and enforces
    237/237 bit-for-bit HD res/raw parity from Grabatron_1.5.5_HD_Android16_Pixel10Pro.apk."""
    print("\n=== [STEP 1] Restoring Clean-Room Baseline (NEVER modifies backup) ===")

    # 1. Restore pristine smali
    dst_smali = os.path.join(OUT, "smali")
    if os.path.exists(dst_smali):
        shutil.rmtree(dst_smali)
    shutil.copytree(os.path.join(BACKUP, "smali"), dst_smali)

    # 2. Wipe legacy smali_classes2, build, and stale assets/reborn
    for stale_rel in ["smali_classes2", "build", r"assets\reborn", r"res\values-v28", r"res\values-v30"]:
        p = os.path.join(OUT, stale_rel)
        if os.path.exists(p):
            shutil.rmtree(p)

    # 3. Restore manifest & apktool.yml
    shutil.copy2(os.path.join(BACKUP, "AndroidManifest.xml"), os.path.join(OUT, "AndroidManifest.xml"))
    shutil.copy2(os.path.join(BACKUP, "apktool.yml"), os.path.join(OUT, "apktool.yml"))

    # 4. Restore res/layout & res/values
    for src_name, dst_rel in [("res_layout", r"res\layout"), ("res_values", r"res\values")]:
        dst = os.path.join(OUT, dst_rel)
        if os.path.exists(dst):
            shutil.rmtree(dst)
        shutil.copytree(os.path.join(BACKUP, src_name), dst)

    # 5. Enforce 237/237 pristine HD res/raw/* bit-for-bit parity against HD_BASELINE_APK
    raw_dir = os.path.join(OUT, "res", "raw")
    os.makedirs(raw_dir, exist_ok=True)
    restored = 0
    expected_names = set()
    with zipfile.ZipFile(HD_BASELINE_APK, "r") as zf:
        for zi in zf.infolist():
            if not zi.filename.startswith("res/raw/"):
                continue
            fname = os.path.basename(zi.filename)
            expected_names.add(fname)
            dst_file = os.path.join(raw_dir, fname)
            needs_extract = (
                not os.path.exists(dst_file)
                or os.path.getsize(dst_file) != zi.file_size
                or crc32_file(dst_file) != zi.CRC
            )
            if needs_extract:
                with zf.open(zi, "r") as src_f, open(dst_file, "wb") as out_f:
                    shutil.copyfileobj(src_f, out_f)
                restored += 1

    # Remove any stray files in res/raw not in pristine 237 set
    removed = 0
    for fn in os.listdir(raw_dir):
        if fn not in expected_names:
            os.remove(os.path.join(raw_dir, fn))
            removed += 1

    if len(expected_names) != EXPECTED_HD_RAW_COUNT:
        raise RuntimeError(f"Expected {EXPECTED_HD_RAW_COUNT} HD raw files, got {len(expected_names)}")

    # 6. Apply intentional v5 clean tile-by-tile HD res/raw overrides (e.g. V4-VIS-01 tile atlases)
    overrides_applied = []
    if os.path.isdir(REBORN_RAW_OVERRIDES):
        for fn in sorted(os.listdir(REBORN_RAW_OVERRIDES)):
            src_ov = os.path.join(REBORN_RAW_OVERRIDES, fn)
            if not os.path.isfile(src_ov):
                continue
            if fn not in expected_names:
                raise RuntimeError(f"Unexpected res/raw override not in vanilla 237 set: {fn}")
            shutil.copy2(src_ov, os.path.join(raw_dir, fn))
            overrides_applied.append(fn)

    print(f"  [OK] Clean base restored from apktool_out_backup_pre_dlc (legacy smali_classes2 wiped)")
    print(f"  [OK] HD res/raw parity enforced: {len(expected_names) - len(overrides_applied)}/{EXPECTED_HD_RAW_COUNT} baseline + {len(overrides_applied)} v5 clean overrides ({', '.join(overrides_applied) if overrides_applied else 'none'}) [restored={restored}, removed_stray={removed}]")


def stage_reborn_assets():
    """Copy all packed custom HD .webp assets into apktool_out/assets/reborn/."""
    print("\n=== [STEP 2] Staging Custom HD Assets (assets/reborn/*.webp) ===")
    dst_dir = os.path.join(OUT, "assets", "reborn")
    if os.path.exists(dst_dir):
        shutil.rmtree(dst_dir)

    if not os.path.isdir(REBORN_ASSETS_PACKED):
        print("  [WARN] scratch/reborn/assets/packed does not exist yet (skipping asset copy)")
        return 0

    webps = sorted(f for f in os.listdir(REBORN_ASSETS_PACKED) if f.lower().endswith(".webp"))
    if not webps:
        print("  [WARN] No *.webp files found in scratch/reborn/assets/packed yet")
        return 0

    os.makedirs(dst_dir, exist_ok=True)
    total_bytes = 0
    for fn in webps:
        src = os.path.join(REBORN_ASSETS_PACKED, fn)
        dst = os.path.join(dst_dir, fn)
        shutil.copy2(src, dst)
        sz = os.path.getsize(dst)
        total_bytes += sz
        print(f"  [ASSET] assets/reborn/{fn} ({sz:,} B)")

    if total_bytes > 5_000_000:
        raise RuntimeError(f"Packed assets too large ({total_bytes:,} B > 5 MB safety cap)")
    print(f"  [OK] Staged {len(webps)} custom HD WebP assets ({total_bytes / 1024:.1f} KiB total)")
    return len(webps)


# ---------------------------------------------------------------------------
# Phase B: Manifest, apktool.yml & Fullscreen Android 16 Resources
# ---------------------------------------------------------------------------
def patch_manifest_and_resources():
    print("\n=== [STEP 3] Applying Manifest, apktool.yml, Fullscreen Styles & Layouts ===")

    apktool_yml = os.path.join(OUT, "apktool.yml")
    replace_exact(
        apktool_yml,
        "sdkInfo:\n  minSdkVersion: 24\n  targetSdkVersion: 26",
        "sdkInfo:\n  minSdkVersion: 24\n  targetSdkVersion: 34",
        "apktool.yml targetSdkVersion 26 -> 34",
    )
    replace_exact(
        apktool_yml,
        "doNotCompress:\n- arsc\n- gif\n- ogg\n- png\n- pvr",
        "doNotCompress:\n- arsc\n- gif\n- ogg\n- png\n- pvr\n- webp",
        "apktool.yml doNotCompress + webp",
    )

    manifest = os.path.join(OUT, "AndroidManifest.xml")
    replace_exact(
        manifest,
        '<supports-screens android:anyDensity="true" android:largeScreens="true" android:normalScreens="true" android:smallScreens="true"/>',
        '<supports-screens android:anyDensity="true" android:largeScreens="true" android:normalScreens="true" android:smallScreens="true" android:xlargeScreens="true"/>',
        "Manifest supports-screens xlargeScreens",
    )
    replace_exact(
        manifest,
        '<application android:debuggable="true" android:icon="@drawable/ic" android:label="@string/app_name" android:usesCleartextTraffic="true">',
        '<application android:debuggable="true" android:icon="@drawable/ic" android:label="@string/app_name" android:resizeableActivity="true" android:usesCleartextTraffic="true">\n        <meta-data android:name="android.max_aspect" android:value="3.0"/>',
        "Manifest application resizeableActivity + max_aspect 3.0",
    )
    replace_exact(
        manifest,
        '<activity android:configChanges="keyboardHidden|orientation|screenLayout|screenSize|smallestScreenSize" android:exported="true" android:name="com.fgol.grabatron1.Grabatron" android:screenOrientation="landscape" android:theme="@style/Theme.Logo">',
        '<activity android:configChanges="keyboardHidden|orientation|screenLayout|screenSize|smallestScreenSize|uiMode" android:exported="true" android:maxAspectRatio="3.0" android:name="com.fgol.grabatron1.Grabatron" android:resizeableActivity="true" android:screenOrientation="sensorLandscape" android:theme="@style/Theme.Logo">',
        "Manifest Grabatron activity sensorLandscape + maxAspectRatio + resizeableActivity",
    )

    write_text(
        os.path.join(OUT, r"res\values\styles.xml"),
        """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.Logo" parent="@android:style/Theme.NoTitleBar.Fullscreen">
        <item name="android:windowBackground">@drawable/black</item>
        <item name="android:windowNoTitle">true</item>
        <item name="android:windowFullscreen">true</item>
        <item name="android:windowContentOverlay">@null</item>
    </style>
    <style name="Theme.None" parent="@android:style/Theme.NoTitleBar.Fullscreen">
        <item name="android:windowBackground">@null</item>
        <item name="android:windowNoTitle">true</item>
        <item name="android:windowFullscreen">true</item>
        <item name="android:windowContentOverlay">@null</item>
    </style>
</resources>
""",
    )
    write_text(
        os.path.join(OUT, r"res\values-v28\styles.xml"),
        """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.Logo" parent="@android:style/Theme.NoTitleBar.Fullscreen">
        <item name="android:windowBackground">@drawable/black</item>
        <item name="android:windowNoTitle">true</item>
        <item name="android:windowFullscreen">true</item>
        <item name="android:windowContentOverlay">@null</item>
        <item name="android:windowLayoutInDisplayCutoutMode">shortEdges</item>
    </style>
</resources>
""",
    )
    write_text(
        os.path.join(OUT, r"res\values-v30\styles.xml"),
        """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.Logo" parent="@android:style/Theme.NoTitleBar.Fullscreen">
        <item name="android:windowBackground">@drawable/black</item>
        <item name="android:windowNoTitle">true</item>
        <item name="android:windowFullscreen">true</item>
        <item name="android:windowContentOverlay">@null</item>
        <item name="android:windowLayoutInDisplayCutoutMode">always</item>
        <item name="android:windowDrawsSystemBarBackgrounds">true</item>
        <item name="android:statusBarColor">@android:color/transparent</item>
        <item name="android:navigationBarColor">@android:color/transparent</item>
        <item name="android:enforceStatusBarContrast">false</item>
        <item name="android:enforceNavigationBarContrast">false</item>
    </style>
</resources>
""",
    )
    write_text(
        os.path.join(OUT, r"res\layout\game_layout.xml"),
        """<?xml version="1.0" encoding="utf-8"?>
<FrameLayout android:id="@id/game_root_layout" android:background="#ff000000" android:fitsSystemWindows="false" android:layout_width="match_parent" android:layout_height="match_parent"
  xmlns:android="http://schemas.android.com/apk/res/android">
    <com.fgol.platform.display.GLGameView android:id="@id/gameview" android:layout_width="match_parent" android:layout_height="match_parent" />
</FrameLayout>
""",
    )
    write_text(
        os.path.join(OUT, r"res\layout\query_layout.xml"),
        """<?xml version="1.0" encoding="utf-8"?>
<FrameLayout android:background="#ff000000" android:fitsSystemWindows="false" android:layout_width="match_parent" android:layout_height="match_parent"
  xmlns:android="http://schemas.android.com/apk/res/android">
    <com.fgol.platform.display.GLQueryView android:id="@id/queryview" android:layout_width="match_parent" android:layout_height="match_parent" />
</FrameLayout>
""",
    )
    print("  [OK] styles.xml, values-v28, values-v30, game_layout.xml, query_layout.xml written")


# ---------------------------------------------------------------------------
# Phase C: Clean-Room REBORN Smali Hooks (wired from verified Phase 1/2 HOOKS.md)
# ---------------------------------------------------------------------------
def patch_renderer_hooks():
    """Black-square renderer fixes & RebornGfx GL surface-recreate hooks (@vfx-renderer-auditor)."""
    print("\n=== [STEP 4A] Renderer & Black-Square Extermination Hooks ===")

    # ------------------------------------------------------------------
    # Patch 1: glGraphics.smali
    # ------------------------------------------------------------------
    glg = os.path.join(SMALI, r"platform\graphics\glGraphics.smali")

    # 1A. Static fields + lastQueuedBlendMode
    replace_exact(
        glg,
        """.field private static blend_color:I = 0x0

.field public static final cMaxBlendModes:I = 0x40

.field public static final cMaxLines:I = 0x200

.field public static final cMaxSpriteExs:I = 0x400

.field public static final cMaxSprites:I = 0x400

.field public static final cMaxTriangles:I = 0x80

.field public static final cMaxTrianglesVertexColoured:I = 0x80""",
        """.field private static blend_color:I = 0x0

.field public static final cMaxBlendModes:I = 0x400

.field public static final cMaxLines:I = 0x400

.field public static final cMaxSpriteExs:I = 0x800

.field public static final cMaxSprites:I = 0x800

.field public static final cMaxTriangles:I = 0x400

.field public static final cMaxTrianglesVertexColoured:I = 0x400

.field private static lastQueuedBlendMode:I = 0x0""",
        "glGraphics static pool caps + lastQueuedBlendMode",
    )

    # 1B. allocateObjectPools() pool sizes
    replace_exact(
        glg,
        """.method private static allocateObjectPools()V
    .locals 7

    .prologue
    const/16 v6, 0x200

    const/16 v5, 0x40

    const/16 v4, 0x400

    const/16 v3, 0x80""",
        """.method private static allocateObjectPools()V
    .locals 7

    .prologue
    const/16 v6, 0x400

    const/16 v5, 0x400

    const/16 v4, 0x800

    const/16 v3, 0x400""",
        "glGraphics.allocateObjectPools bumped capacities",
    )

    # 1C. Pool bounds in helper & draw methods
    replace_exact(
        glg,
        "    sget v0, Lcom/fgol/platform/graphics/glGraphics;->nextBlendMode:I\n\n    const/16 v1, 0x40",
        "    sget v0, Lcom/fgol/platform/graphics/glGraphics;->nextBlendMode:I\n\n    const/16 v1, 0x400",
        "glGraphics.getNextBlendMode cap 0x400",
    )
    replace_exact(
        glg,
        "    sget v0, Lcom/fgol/platform/graphics/glGraphics;->nextLine:I\n\n    const/16 v1, 0x200",
        "    sget v0, Lcom/fgol/platform/graphics/glGraphics;->nextLine:I\n\n    const/16 v1, 0x400",
        "glGraphics.getNextLine2D cap 0x400",
    )
    replace_exact(
        glg,
        "    sget v0, Lcom/fgol/platform/graphics/glGraphics;->nextSprite:I\n\n    const/16 v1, 0x400",
        "    sget v0, Lcom/fgol/platform/graphics/glGraphics;->nextSprite:I\n\n    const/16 v1, 0x800",
        "glGraphics.getNextSprite cap 0x800",
    )
    replace_exact(
        glg,
        "    sget v0, Lcom/fgol/platform/graphics/glGraphics;->nextSpriteEx:I\n\n    const/16 v1, 0x400",
        "    sget v0, Lcom/fgol/platform/graphics/glGraphics;->nextSpriteEx:I\n\n    const/16 v1, 0x800",
        "glGraphics.getNextSpriteEx cap 0x800",
    )
    replace_exact(
        glg,
        "    sget v0, Lcom/fgol/platform/graphics/glGraphics;->nextTriangle:I\n\n    const/16 v1, 0x80",
        "    sget v0, Lcom/fgol/platform/graphics/glGraphics;->nextTriangle:I\n\n    const/16 v1, 0x400",
        "glGraphics.getNextTriangle2D cap 0x400",
    )
    replace_exact(
        glg,
        "    sget v0, Lcom/fgol/platform/graphics/glGraphics;->nextTriangleVertexColoured:I\n\n    const/16 v1, 0x80",
        "    sget v0, Lcom/fgol/platform/graphics/glGraphics;->nextTriangleVertexColoured:I\n\n    const/16 v1, 0x400",
        "glGraphics.getNextTriangle2DVertexColoured cap 0x400",
    )
    replace_exact(
        glg,
        "    .line 78\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextLine:I\n\n    const/16 v2, 0x200",
        "    .line 78\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextLine:I\n\n    const/16 v2, 0x400",
        "glGraphics.drawLine cap 0x400",
    )
    replace_exact(
        glg,
        "    .line 189\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextTriangle:I\n\n    const/16 v2, 0x80",
        "    .line 189\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextTriangle:I\n\n    const/16 v2, 0x400",
        "glGraphics.fillTriangle cap 0x400",
    )
    replace_exact(
        glg,
        "    .line 202\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextTriangleVertexColoured:I\n\n    const/16 v2, 0x80",
        "    .line 202\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextTriangleVertexColoured:I\n\n    const/16 v2, 0x400",
        "glGraphics.fillTriangleVertexColoured cap 0x400",
    )

    # 1D. setCanvas() reset blend_color, color, lastQueuedBlendMode + GfxBridge.onFrameBegin()
    replace_exact(
        glg,
        "    .line 57\n    sput v2, Lcom/fgol/platform/graphics/glGraphics;->nextBlendMode:I\n\n    .line 58\n    return-void",
        """    .line 57
    sput v2, Lcom/fgol/platform/graphics/glGraphics;->nextBlendMode:I

    const/4 v0, -0x1

    sput v0, Lcom/fgol/platform/graphics/glGraphics;->blend_color:I

    sput v0, Lcom/fgol/platform/graphics/glGraphics;->color:I

    sput v2, Lcom/fgol/platform/graphics/glGraphics;->lastQueuedBlendMode:I

    invoke-static {}, Lcom/fgol/game/GfxBridge;->onFrameBegin()V

    .line 58
    return-void""",
        "glGraphics.setCanvas per-frame state reset + GfxBridge.onFrameBegin",
    )

    # 1E. drawImage() null guard, cap 0x800, reset stale spr.trans = 0
    replace_exact(
        glg,
        "    .prologue\n    const/4 v4, 0x0\n\n    .line 63\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextSprite:I\n\n    const/16 v2, 0x400",
        "    .prologue\n    const/4 v4, 0x0\n\n    if-eqz p1, :cond_0\n\n    .line 63\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextSprite:I\n\n    const/16 v2, 0x800",
        "glGraphics.drawImage null guard + cap 0x800",
    )
    replace_exact(
        glg,
        "    iput v1, v0, Lcom/fgol/platform/graphics/primitives/Sprite;->h:I\n\n    .line 72\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->blend_color:I",
        "    iput v1, v0, Lcom/fgol/platform/graphics/primitives/Sprite;->h:I\n\n    iput v4, v0, Lcom/fgol/platform/graphics/primitives/Sprite;->trans:I\n\n    .line 72\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->blend_color:I",
        "glGraphics.drawImage reset spr.trans = 0",
    )

    # 1F. Null-image guards + cap 0x800 in drawRegion, drawRegionStretched, drawSpriteRotated
    replace_exact(
        glg,
        "    .prologue\n    .line 97\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextSprite:I\n\n    const/16 v2, 0x400",
        "    .prologue\n    if-eqz p1, :cond_0\n\n    .line 97\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextSprite:I\n\n    const/16 v2, 0x800",
        "glGraphics.drawRegion null guard + cap 0x800",
    )
    replace_exact(
        glg,
        "    .prologue\n    .line 113\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextSprite:I\n\n    const/16 v2, 0x400",
        "    .prologue\n    if-eqz p1, :cond_0\n\n    .line 113\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextSprite:I\n\n    const/16 v2, 0x800",
        "glGraphics.drawRegionStretched null guard + cap 0x800",
    )
    replace_exact(
        glg,
        "    .prologue\n    .line 134\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextSpriteEx:I\n\n    const/16 v2, 0x400",
        "    .prologue\n    if-eqz p1, :cond_0\n\n    .line 134\n    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextSpriteEx:I\n\n    const/16 v2, 0x800",
        "glGraphics.drawSpriteRotated null guard + cap 0x800",
    )

    # 1G. Deduplicate setBlendMode(I)V + cap 0x400
    replace_method(
        glg,
        ".method public setBlendMode(I)V",
        """.method public setBlendMode(I)V
    .locals 4
    .param p1, "blend_mode"    # I

    .prologue
    sget v1, Lcom/fgol/platform/graphics/glGraphics;->lastQueuedBlendMode:I

    if-eq p1, v1, :cond_0

    sget v1, Lcom/fgol/platform/graphics/glGraphics;->nextBlendMode:I

    const/16 v2, 0x400

    if-ge v1, v2, :cond_0

    sget-object v1, Lcom/fgol/platform/graphics/glGraphics;->poolBlendModes:[Lcom/fgol/platform/graphics/primitives/BlendMode;

    sget v2, Lcom/fgol/platform/graphics/glGraphics;->nextBlendMode:I

    add-int/lit8 v3, v2, 0x1

    sput v3, Lcom/fgol/platform/graphics/glGraphics;->nextBlendMode:I

    aget-object v0, v1, v2

    .local v0, "mode":Lcom/fgol/platform/graphics/primitives/BlendMode;
    iput p1, v0, Lcom/fgol/platform/graphics/primitives/BlendMode;->blendMode:I

    sget-object v1, Lcom/fgol/platform/graphics/glGraphics;->drawList:Ljava/util/Vector;

    invoke-virtual {v1, v0}, Ljava/util/Vector;->add(Ljava/lang/Object;)Z

    sput p1, Lcom/fgol/platform/graphics/glGraphics;->lastQueuedBlendMode:I

    .end local v0    # "mode":Lcom/fgol/platform/graphics/primitives/BlendMode;
    :cond_0
    return-void
.end method""",
        "glGraphics.setBlendMode deduplicated + cap 0x400",
    )

    # ------------------------------------------------------------------
    # Patch 2: SimpleGLRenderer.smali
    # ------------------------------------------------------------------
    sgl = os.path.join(SMALI, r"platform\display\SimpleGLRenderer.smali")

    # 2A. deleteTexureFromCache bounds check
    replace_exact(
        sgl,
        "    .line 653\n    const v2, 0xffff\n\n    and-int v0, p2, v2\n\n    .line 655",
        """    .line 653
    const v2, 0xffff

    and-int v0, p2, v2

    if-ltz v0, :cond_0

    const/16 v2, 0x200

    if-ge v0, v2, :cond_0

    .line 655""",
        "SimpleGLRenderer.deleteTexureFromCache bounds check",
    )

    # 2B. initGLState disable GL_COLOR_ARRAY
    replace_exact(
        sgl,
        "    .line 613\n    const/16 v0, 0xde1\n\n    invoke-interface {p1, v0}, Ljavax/microedition/khronos/opengles/GL10;->glEnable(I)V\n\n    .line 614\n    return-void",
        """    .line 613
    const/16 v0, 0xde1

    invoke-interface {p1, v0}, Ljavax/microedition/khronos/opengles/GL10;->glEnable(I)V

    const v0, 0x8076

    invoke-interface {p1, v0}, Ljavax/microedition/khronos/opengles/GL10;->glDisableClientState(I)V

    .line 614
    return-void""",
        "SimpleGLRenderer.initGLState disable GL_COLOR_ARRAY",
    )

    # 2C. loadTexureFromImage: drain stale glGetError, guard !isRecycled, null bitmap after recycle
    replace_exact(
        sgl,
        "    if-eqz p1, :cond_5\n\n    if-eqz p2, :cond_5\n\n    .line 703",
        """    if-eqz p1, :cond_5

    if-eqz p2, :cond_5

    const/4 v1, 0x0

    :goto_drain_glerr
    invoke-interface/range {p2 .. p2}, Ljavax/microedition/khronos/opengles/GL10;->glGetError()I

    move-result v2

    if-eqz v2, :cond_drain_done

    add-int/lit8 v1, v1, 0x1

    const/16 v2, 0x8

    if-ge v1, v2, :cond_drain_done

    goto :goto_drain_glerr

    :cond_drain_done
    .line 703""",
        "SimpleGLRenderer.loadTexureFromImage drain stale glGetError",
    )
    replace_exact(
        sgl,
        "    .line 725\n    :cond_2\n    move-object/from16 v0, p3\n\n    iget-object v1, v0, Lcom/fgol/platform/graphics/fgolImage;->bitmap:Landroid/graphics/Bitmap;\n\n    if-eqz v1, :cond_9",
        """    .line 725
    :cond_2
    move-object/from16 v0, p3

    iget-object v1, v0, Lcom/fgol/platform/graphics/fgolImage;->bitmap:Landroid/graphics/Bitmap;

    if-eqz v1, :cond_9

    invoke-virtual {v1}, Landroid/graphics/Bitmap;->isRecycled()Z

    move-result v1

    if-nez v1, :cond_9""",
        "SimpleGLRenderer.loadTexureFromImage guard !isRecycled",
    )
    replace_exact(
        sgl,
        "    .line 730\n    move-object/from16 v0, p3\n\n    iget-object v1, v0, Lcom/fgol/platform/graphics/fgolImage;->bitmap:Landroid/graphics/Bitmap;\n\n    invoke-virtual {v1}, Landroid/graphics/Bitmap;->recycle()V",
        """    .line 730
    move-object/from16 v0, p3

    iget-object v1, v0, Lcom/fgol/platform/graphics/fgolImage;->bitmap:Landroid/graphics/Bitmap;

    invoke-virtual {v1}, Landroid/graphics/Bitmap;->recycle()V

    const/4 v1, 0x0

    move-object/from16 v0, p3

    iput-object v1, v0, Lcom/fgol/platform/graphics/fgolImage;->bitmap:Landroid/graphics/Bitmap;""",
        "SimpleGLRenderer.loadTexureFromImage null bitmap after recycle",
    )

    # 2D. onSurfaceCreated -> RebornGfx.onGlSurfaceCreated()
    replace_exact(
        sgl,
        "    .line 631\n    invoke-static {}, Lcom/fgol/platform/display/SimpleGLRenderer;->invalidateCachedTextures()V\n\n    .line 633\n    return-void",
        """    .line 631
    invoke-static {}, Lcom/fgol/platform/display/SimpleGLRenderer;->invalidateCachedTextures()V

    invoke-static {}, Lcom/fgol/reborn/RebornGfx;->onGlSurfaceCreated()V

    .line 633
    return-void""",
        "SimpleGLRenderer.onSurfaceCreated -> RebornGfx.onGlSurfaceCreated",
    )

    # 2E. setGLState: disable GL_COLOR_ARRAY in :pswitch_4 + GL_MODULATE in :pswitch_8
    replace_exact(
        sgl,
        """    .line 819
    :pswitch_4
    invoke-interface {p1, v4}, Ljavax/microedition/khronos/opengles/GL10;->glDisable(I)V

    .line 820
    invoke-interface {p1, v2}, Ljavax/microedition/khronos/opengles/GL10;->glDisableClientState(I)V

    .line 821
    invoke-interface {p1, v5}, Ljavax/microedition/khronos/opengles/GL10;->glDisableClientState(I)V

    goto :goto_0""",
        """    .line 819
    :pswitch_4
    invoke-interface {p1, v4}, Ljavax/microedition/khronos/opengles/GL10;->glDisable(I)V

    .line 820
    invoke-interface {p1, v2}, Ljavax/microedition/khronos/opengles/GL10;->glDisableClientState(I)V

    .line 821
    invoke-interface {p1, v5}, Ljavax/microedition/khronos/opengles/GL10;->glDisableClientState(I)V

    const v0, 0x8076

    invoke-interface {p1, v0}, Ljavax/microedition/khronos/opengles/GL10;->glDisableClientState(I)V

    goto :goto_0""",
        "SimpleGLRenderer.setGLState :pswitch_4 disable GL_COLOR_ARRAY",
    )
    replace_exact(
        sgl,
        """    .line 857
    invoke-interface {p1, v5}, Ljavax/microedition/khronos/opengles/GL10;->glEnableClientState(I)V

    goto :goto_1""",
        """    .line 857
    invoke-interface {p1, v5}, Ljavax/microedition/khronos/opengles/GL10;->glEnableClientState(I)V

    const/16 v0, 0x2300

    const/16 v1, 0x2200

    const/high16 v2, 0x46040000    # 8448.0f

    invoke-interface {p1, v0, v1, v2}, Ljavax/microedition/khronos/opengles/GL10;->glTexEnvf(IIF)V

    goto :goto_1""",
        "SimpleGLRenderer.setGLState :pswitch_8 explicit GL_MODULATE",
    )

    replace_exact(
        sgl,
        "    .line 705\n    const/16 v1, 0xde1\n\n    move-object/from16 v0, p2\n\n    invoke-interface {v0, v1, v15}, Ljavax/microedition/khronos/opengles/GL10;->glBindTexture(II)V\n\n    .line 706",
        "    .line 705\n    const/16 v1, 0xde1\n\n    move-object/from16 v0, p2\n\n    invoke-interface {v0, v1, v15}, Ljavax/microedition/khronos/opengles/GL10;->glBindTexture(II)V\n\n    const/4 v1, -0x1\n\n    sput v1, Lcom/fgol/platform/display/SimpleGLRenderer;->last_texture:I\n\n    .line 706",
        "SimpleGLRenderer.loadTexureFromImage invalidate last_texture [P1-GL-01]",
    )
    replace_exact(
        sgl,
        "    .line 658\n    invoke-interface {p1, v5, v1, v4}, Ljavax/microedition/khronos/opengles/GL10;->glDeleteTextures(I[II)V\n\n    .line 659\n    sget-object v2, Lcom/fgol/platform/display/SimpleGLRenderer;->textureCache:[I",
        "    .line 658\n    invoke-interface {p1, v5, v1, v4}, Ljavax/microedition/khronos/opengles/GL10;->glDeleteTextures(I[II)V\n\n    sput v3, Lcom/fgol/platform/display/SimpleGLRenderer;->last_texture:I\n\n    .line 659\n    sget-object v2, Lcom/fgol/platform/display/SimpleGLRenderer;->textureCache:[I",
        "SimpleGLRenderer.deleteTexureFromCache invalidate last_texture [P1-GL-01]",
    )

    # 2F. setGLTexture null guard
    replace_exact(
        sgl,
        "    const/4 v3, -0x1\n\n    .line 887\n    iget-boolean v2, p2, Lcom/fgol/platform/graphics/fgolImage;->invalidated:Z",
        """    const/4 v3, -0x1

    if-nez p2, :cond_img_nonnull

    return v1

    :cond_img_nonnull
    .line 887
    iget-boolean v2, p2, Lcom/fgol/platform/graphics/fgolImage;->invalidated:Z""",
        "SimpleGLRenderer.setGLTexture null image guard",
    )
    replace_exact(
        sgl,
        """    .line 545
    invoke-virtual {p0, p1}, Lcom/fgol/platform/display/SimpleGLRenderer;->processImageUploadAndDeletions(Ljavax/microedition/khronos/opengles/GL10;)V

    .line 546
    iget-object v2, p0, Lcom/fgol/platform/display/SimpleGLRenderer;->vecPending:Ljava/util/Vector;""",
        """    .line 545
    invoke-virtual {p0, p1}, Lcom/fgol/platform/display/SimpleGLRenderer;->processImageUploadAndDeletions(Ljavax/microedition/khronos/opengles/GL10;)V

    # V6-TOPBAR-01: Clear backbuffer to opaque black every frame
    const/4 v0, 0x0

    const/high16 v1, 0x3f800000    # 1.0f

    invoke-interface {p1, v0, v0, v0, v1}, Ljavax/microedition/khronos/opengles/GL10;->glClearColor(FFFF)V

    const/16 v0, 0x4000

    invoke-interface {p1, v0}, Ljavax/microedition/khronos/opengles/GL10;->glClear(I)V

    .line 546
    iget-object v2, p0, Lcom/fgol/platform/display/SimpleGLRenderer;->vecPending:Ljava/util/Vector;""",
        "SimpleGLRenderer.onDrawFrame black backbuffer clear [V6-1B]",
    )
    replace_exact(
        sgl,
        """    .prologue
    const/high16 v2, 0x3f000000    # 0.5f

    .line 624
    const/16 v0, 0xc50

    const/16 v1, 0x1101

    invoke-interface {p1, v0, v1}, Ljavax/microedition/khronos/opengles/GL10;->glHint(II)V

    .line 625
    const/high16 v0, 0x3f800000    # 1.0f

    invoke-interface {p1, v2, v2, v2, v0}, Ljavax/microedition/khronos/opengles/GL10;->glClearColor(FFFF)V""",
        """    .prologue
    const/4 v2, 0x0

    .line 624
    const/16 v0, 0xc50

    const/16 v1, 0x1101

    invoke-interface {p1, v0, v1}, Ljavax/microedition/khronos/opengles/GL10;->glHint(II)V

    .line 625
    const/high16 v0, 0x3f800000    # 1.0f

    invoke-interface {p1, v2, v2, v2, v0}, Ljavax/microedition/khronos/opengles/GL10;->glClearColor(FFFF)V""",
        "SimpleGLRenderer.onSurfaceCreated clearColor 0.5f -> 0.0f black [V6-1C]",
    )

    # ------------------------------------------------------------------
    # Patch 3: BatchGLRenderer.smali
    # ------------------------------------------------------------------
    bgr = os.path.join(SMALI, r"platform\display\BatchGLRenderer.smali")

    replace_exact(
        bgr,
        "    .local v4, \"spr\":Lcom/fgol/platform/graphics/primitives/Sprite;\n    iget-object v6, v4, Lcom/fgol/platform/graphics/primitives/Sprite;->image:Lcom/fgol/platform/graphics/fgolImage;\n\n    iget v5, v6, Lcom/fgol/platform/graphics/fgolImage;->resourceID:I",
        """    .local v4, "spr":Lcom/fgol/platform/graphics/primitives/Sprite;
    iget-object v6, v4, Lcom/fgol/platform/graphics/primitives/Sprite;->image:Lcom/fgol/platform/graphics/fgolImage;

    if-nez v6, :cond_sbl_head_ok

    const/4 v6, 0x1

    return v6

    :cond_sbl_head_ok
    iget v5, v6, Lcom/fgol/platform/graphics/fgolImage;->resourceID:I""",
        "BatchGLRenderer.getSpriteBatchLength head null guard",
    )
    replace_exact(
        bgr,
        "    .line 301\n    iget-object v6, v4, Lcom/fgol/platform/graphics/primitives/Sprite;->image:Lcom/fgol/platform/graphics/fgolImage;\n\n    iget v6, v6, Lcom/fgol/platform/graphics/fgolImage;->resourceID:I",
        """    .line 301
    iget-object v6, v4, Lcom/fgol/platform/graphics/primitives/Sprite;->image:Lcom/fgol/platform/graphics/fgolImage;

    if-eqz v6, :cond_0

    iget v6, v6, Lcom/fgol/platform/graphics/fgolImage;->resourceID:I""",
        "BatchGLRenderer.getSpriteBatchLength loop null guard",
    )
    replace_exact(
        bgr,
        "    .local v4, \"spr\":Lcom/fgol/platform/graphics/primitives/SpriteEx;\n    iget-object v6, v4, Lcom/fgol/platform/graphics/primitives/SpriteEx;->image:Lcom/fgol/platform/graphics/fgolImage;\n\n    iget v5, v6, Lcom/fgol/platform/graphics/fgolImage;->resourceID:I",
        """    .local v4, "spr":Lcom/fgol/platform/graphics/primitives/SpriteEx;
    iget-object v6, v4, Lcom/fgol/platform/graphics/primitives/SpriteEx;->image:Lcom/fgol/platform/graphics/fgolImage;

    if-nez v6, :cond_sebl_head_ok

    const/4 v6, 0x1

    return v6

    :cond_sebl_head_ok
    iget v5, v6, Lcom/fgol/platform/graphics/fgolImage;->resourceID:I""",
        "BatchGLRenderer.getSpriteExBatchLength head null guard",
    )
    replace_exact(
        bgr,
        "    .line 322\n    iget-object v6, v4, Lcom/fgol/platform/graphics/primitives/SpriteEx;->image:Lcom/fgol/platform/graphics/fgolImage;\n\n    iget v6, v6, Lcom/fgol/platform/graphics/fgolImage;->resourceID:I",
        """    .line 322
    iget-object v6, v4, Lcom/fgol/platform/graphics/primitives/SpriteEx;->image:Lcom/fgol/platform/graphics/fgolImage;

    if-eqz v6, :cond_0

    iget v6, v6, Lcom/fgol/platform/graphics/fgolImage;->resourceID:I""",
        "BatchGLRenderer.getSpriteExBatchLength loop null guard",
    )
    replace_exact(
        bgr,
        """    .line 342
    add-int/lit8 v5, p3, 0x1

    sget v6, Lcom/fgol/platform/display/BatchGLRenderer;->cMaxPolygonsPerDraw:I

    mul-int/lit8 v6, v6, 0x3

    if-le v5, v6, :cond_1

    .line 343
    sget v5, Lcom/fgol/platform/display/BatchGLRenderer;->cMaxPolygonsPerDraw:I

    mul-int/lit8 v5, v5, 0x3

    add-int/lit8 p3, v5, -0x1

    .line 345
    :cond_1""",
        """    .line 342
    add-int/lit8 v5, p3, 0x1

    sget v6, Lcom/fgol/platform/display/BatchGLRenderer;->cMaxPolygonsPerDraw:I

    mul-int/lit8 v6, v6, 0x2

    if-le v5, v6, :cond_1

    .line 343
    sget v5, Lcom/fgol/platform/display/BatchGLRenderer;->cMaxPolygonsPerDraw:I

    mul-int/lit8 v5, v5, 0x2

    add-int/lit8 p3, v5, -0x1

    .line 345
    :cond_1""",
        "BatchGLRenderer.drawLines2D cap batch_length at 511 [P2-GL-01]",
    )
    replace_exact(
        bgr,
        """    .line 156
    invoke-virtual {p0, p1}, Lcom/fgol/platform/display/BatchGLRenderer;->processImageUploadAndDeletions(Ljavax/microedition/khronos/opengles/GL10;)V

    .line 157
    iget-object v3, p0, Lcom/fgol/platform/display/BatchGLRenderer;->vecPending:Ljava/util/Vector;""",
        """    .line 156
    invoke-virtual {p0, p1}, Lcom/fgol/platform/display/BatchGLRenderer;->processImageUploadAndDeletions(Ljavax/microedition/khronos/opengles/GL10;)V

    # V6-TOPBAR-01: Clear backbuffer to opaque black every frame (eliminates ANGLE/Vulkan triple-buffer top-edge garbage)
    const/4 v0, 0x0

    const/high16 v1, 0x3f800000    # 1.0f

    invoke-interface {p1, v0, v0, v0, v1}, Ljavax/microedition/khronos/opengles/GL10;->glClearColor(FFFF)V

    const/16 v0, 0x4000

    invoke-interface {p1, v0}, Ljavax/microedition/khronos/opengles/GL10;->glClear(I)V

    .line 157
    iget-object v3, p0, Lcom/fgol/platform/display/BatchGLRenderer;->vecPending:Ljava/util/Vector;""",
        "BatchGLRenderer.onDrawFrame black backbuffer clear [V6-1A]",
    )

    # ------------------------------------------------------------------
    # Patch 4: BitmapFont.smali (scaled drawTextWithScale ClipRect [P1-HUD-06])
    # ------------------------------------------------------------------
    bf = os.path.join(SMALI, r"lib\gui\BitmapFont.smali")
    replace_method(
        bf,
        ".method public drawTextWithScale(Lcom/fgol/platform/graphics/fgolGraphics;Ljava/lang/String;IILcom/fgol/lib/gfx/ClipRect;I)V",
        """.method public drawTextWithScale(Lcom/fgol/platform/graphics/fgolGraphics;Ljava/lang/String;IILcom/fgol/lib/gfx/ClipRect;I)V
    .locals 2
    .param p1, "g"    # Lcom/fgol/platform/graphics/fgolGraphics;
    .param p2, "text"    # Ljava/lang/String;
    .param p3, "x0"    # I
    .param p4, "y0"    # I
    .param p5, "cliprect"    # Lcom/fgol/lib/gfx/ClipRect;
    .param p6, "scale"    # I

    .prologue
    .line 242
    iget v0, p0, Lcom/fgol/lib/gui/BitmapFont;->fpScale:I

    .line 243
    .local v0, "saveScale":I
    iput p6, p0, Lcom/fgol/lib/gui/BitmapFont;->fpScale:I

    const/high16 v1, 0x10000

    if-eq p6, v1, :cond_no_push

    invoke-static {p5}, Lcom/fgol/game/GfxBridge;->pushFontClipRect(Lcom/fgol/lib/gfx/ClipRect;)Z

    move-result v1

    goto :goto_draw

    :cond_no_push
    const/4 v1, 0x0

    :goto_draw
    :try_start_0
    .line 244
    invoke-virtual/range {p0 .. p5}, Lcom/fgol/lib/gui/BitmapFont;->drawText(Lcom/fgol/platform/graphics/fgolGraphics;Ljava/lang/String;IILcom/fgol/lib/gfx/ClipRect;)V
    :try_end_0
    .catchall {:try_start_0 .. :try_end_0} :catchall_0

    if-eqz v1, :cond_done

    invoke-static {}, Lcom/fgol/game/GfxBridge;->popFontClipRect()V

    :cond_done
    .line 245
    iput v0, p0, Lcom/fgol/lib/gui/BitmapFont;->fpScale:I

    .line 246
    return-void

    :catchall_0
    move-exception p1

    if-eqz v1, :cond_rethrow

    invoke-static {}, Lcom/fgol/game/GfxBridge;->popFontClipRect()V

    :cond_rethrow
    iput v0, p0, Lcom/fgol/lib/gui/BitmapFont;->fpScale:I

    throw p1
.end method""",
        "BitmapFont.drawTextWithScale push/pop ClipRect [P1-HUD-06]",
    )

    # ------------------------------------------------------------------
    # Patch 5: CompatGL.smali (Seamless HD Tile 0.5f + HDPV Sub-Atlas 0.375f Inset [V9-B / V-03])
    # ------------------------------------------------------------------
    cgl = os.path.join(SMALI, r"platform\display\CompatGL.smali")
    replace_exact(
        cgl,
        """    .line 111
    iget v7, v1, Lcom/fgol/platform/graphics/primitives/Sprite;->v:I

    iget v12, v1, Lcom/fgol/platform/graphics/primitives/Sprite;->h:I

    add-int/2addr v7, v12

    int-to-float v7, v7

    mul-float/2addr v7, v8

    .line 112
    iget v8, v6, Lcom/fgol/platform/graphics/fgolImage;->compressedFormat:I""",
        """    .line 111
    iget v7, v1, Lcom/fgol/platform/graphics/primitives/Sprite;->v:I

    iget v12, v1, Lcom/fgol/platform/graphics/primitives/Sprite;->h:I

    add-int/2addr v7, v12

    int-to-float v7, v7

    mul-float/2addr v7, v8

    # V9-B [V-03]: 0.5f UV inset on pointSampled tiles + 0.375f (1.5 HD texels) on 4x HDPV sub-atlas quads
    const/16 v13, 0x10

    if-lt v12, v13, :cond_no_tile_inset

    iget v14, v1, Lcom/fgol/platform/graphics/primitives/Sprite;->w:I

    if-lt v14, v13, :cond_no_tile_inset

    iget-boolean v13, v6, Lcom/fgol/platform/graphics/fgolImage;->pointSampling:Z

    if-eqz v13, :cond_check_atlas_inset

    const/high16 v13, 0x3f000000    # 0.5f

    goto :goto_apply_uv_inset

    :cond_check_atlas_inset
    iget v13, v6, Lcom/fgol/platform/graphics/fgolImage;->compressedFormat:I

    if-nez v13, :cond_no_tile_inset

    iget v13, v1, Lcom/fgol/platform/graphics/primitives/Sprite;->u:I

    if-nez v13, :cond_use_atlas_inset

    iget v13, v1, Lcom/fgol/platform/graphics/primitives/Sprite;->v:I

    if-nez v13, :cond_use_atlas_inset

    iget v13, v6, Lcom/fgol/platform/graphics/fgolImage;->origWidth:I

    if-lt v14, v13, :cond_use_atlas_inset

    iget v13, v6, Lcom/fgol/platform/graphics/fgolImage;->origHeight:I

    if-ge v12, v13, :cond_no_tile_inset

    :cond_use_atlas_inset
    const/high16 v13, 0x3ec00000    # 0.375f

    :goto_apply_uv_inset
    iget v12, v6, Lcom/fgol/platform/graphics/fgolImage;->ooWidth:F

    mul-float/2addr v12, v13

    mul-float/2addr v8, v13

    add-float/2addr v9, v12

    sub-float/2addr v11, v12

    add-float/2addr v10, v8

    sub-float/2addr v7, v8

    :cond_no_tile_inset
    .line 112
    iget v8, v6, Lcom/fgol/platform/graphics/fgolImage;->compressedFormat:I""",
        "CompatGL.drawSpriteQuad 0.5f tile + 0.375f sub-atlas UV inset [V9-B]",
    )

    # ------------------------------------------------------------------
    # Patch 6: FrontEnd.drawEmptyBackground + Background.paint overscan [V6-4A/4B]
    # ------------------------------------------------------------------
    fe_ov = os.path.join(SMALI, r"game\FrontEnd.smali")
    replace_exact(
        fe_ov,
        """    .line 1154
    .local v3, "y0":I
    invoke-virtual {p2}, Lcom/fgol/platform/graphics/fgolImage;->getWidth()I

    move-result v4

    sget v9, Lcom/fgol/game/FrontEnd;->displayWidth:I

    sget v10, Lcom/fgol/game/FrontEnd;->displayHeight:I

    move-object v0, p1

    move-object v1, p2

    move v6, v2

    move v7, v2

    move v8, v2

    invoke-virtual/range {v0 .. v10}, Lcom/fgol/platform/graphics/fgolGraphics;->drawRegionStretched(Lcom/fgol/platform/graphics/fgolImage;IIIIIIIII)V

    goto :goto_0

    .line 1159
    .end local v3    # "y0":I
    .end local v5    # "height":I
    :cond_1
    sget v0, Lcom/fgol/game/FrontEnd;->colFade:I

    invoke-virtual {p1, v0}, Lcom/fgol/platform/graphics/fgolGraphics;->setColor(I)V

    .line 1160
    sget v0, Lcom/fgol/lib/gfx/BaseScreen;->displayWidth:I

    sget v1, Lcom/fgol/lib/gfx/BaseScreen;->displayHeight:I

    invoke-virtual {p1, v2, v2, v0, v1}, Lcom/fgol/platform/graphics/fgolGraphics;->fillRect(IIII)V

    goto :goto_0""",
        """    .line 1154
    .local v3, "y0":I
    invoke-virtual {p2}, Lcom/fgol/platform/graphics/fgolImage;->getWidth()I

    move-result v4

    sget v9, Lcom/fgol/game/FrontEnd;->displayWidth:I

    add-int/lit8 v9, v9, 0x4

    sget v10, Lcom/fgol/game/FrontEnd;->displayHeight:I

    add-int/lit8 v10, v10, 0x4

    move-object v0, p1

    move-object v1, p2

    move v6, v2

    const/4 v7, -0x2

    const/4 v8, -0x2

    invoke-virtual/range {v0 .. v10}, Lcom/fgol/platform/graphics/fgolGraphics;->drawRegionStretched(Lcom/fgol/platform/graphics/fgolImage;IIIIIIIII)V

    goto :goto_0

    .line 1159
    .end local v3    # "y0":I
    .end local v5    # "height":I
    :cond_1
    sget v0, Lcom/fgol/game/FrontEnd;->colFade:I

    invoke-virtual {p1, v0}, Lcom/fgol/platform/graphics/fgolGraphics;->setColor(I)V

    .line 1160
    const/4 v0, -0x2

    sget v1, Lcom/fgol/lib/gfx/BaseScreen;->displayWidth:I

    add-int/lit8 v1, v1, 0x4

    sget v2, Lcom/fgol/lib/gfx/BaseScreen;->displayHeight:I

    add-int/lit8 v2, v2, 0x4

    invoke-virtual {p1, v0, v0, v1, v2}, Lcom/fgol/platform/graphics/fgolGraphics;->fillRect(IIII)V

    goto :goto_0""",
        "FrontEnd.drawEmptyBackground +2px full-screen overscan [V6-4A]",
    )
    bg_ov = os.path.join(SMALI, r"game\Background.smali")
    replace_exact(
        bg_ov,
        """    .local v3, "skyY":I
    if-lez v3, :cond_0

    .line 118
    const v1, -0xe3d7ca

    move-object/from16 v0, p1

    invoke-virtual {v0, v1}, Lcom/fgol/platform/graphics/fgolGraphics;->setColor(I)V

    .line 119
    const/4 v1, 0x0

    const/4 v2, 0x0

    move-object/from16 v0, p1

    invoke-virtual {v0, v1, v2, v4, v3}, Lcom/fgol/platform/graphics/fgolGraphics;->fillRect(IIII)V

    .line 121
    :cond_0""",
        """    .local v3, "skyY":I
    const/4 v1, -0x4

    if-le v3, v1, :cond_0

    .line 118
    const v1, -0xe3d7ca

    move-object/from16 v0, p1

    invoke-virtual {v0, v1}, Lcom/fgol/platform/graphics/fgolGraphics;->setColor(I)V

    .line 119
    const/4 v1, -0x2

    const/4 v2, -0x4

    add-int/lit8 v5, v4, 0x4

    add-int/lit8 v6, v3, 0x5

    move-object/from16 v0, p1

    invoke-virtual {v0, v1, v2, v5, v6}, Lcom/fgol/platform/graphics/fgolGraphics;->fillRect(IIII)V

    .line 121
    :cond_0""",
        "Background.paint top solid sky cap overscan from y=-4 [V6-4B]",
    )

    # ------------------------------------------------------------------
    # Patch 7: FrontEnd.initFonts iSpacing=1 on 320p [V9-A / V-02] & ImageSequence horiz UV crop [V9-C / V-04]
    # ------------------------------------------------------------------
    replace_exact(
        fe_ov,
        """    :cond_1
    sget-object v7, Lcom/fgol/game/FrontEnd;->fontSmall:Lcom/fgol/lib/gui/BitmapFont;

    iput v6, v7, Lcom/fgol/lib/gui/BitmapFont;->iSpacing:I

    .line 182
    sget-object v6, Lcom/fgol/game/FrontEnd;->fontSmall:Lcom/fgol/lib/gui/BitmapFont;""",
        """    :cond_1
    sget-object v7, Lcom/fgol/game/FrontEnd;->fontSmall:Lcom/fgol/lib/gui/BitmapFont;

    # V9-A [V-02]: fontSmall.iSpacing = 1 on 320p (v5 is guaranteed 0x1 from prologue)
    iput v5, v7, Lcom/fgol/lib/gui/BitmapFont;->iSpacing:I

    .line 182
    sget-object v6, Lcom/fgol/game/FrontEnd;->fontSmall:Lcom/fgol/lib/gui/BitmapFont;""",
        "FrontEnd.initFonts fontSmall.iSpacing = 1 on 320p [V9-A]",
    )
    imgseq = os.path.join(SMALI, r"lib\gfx\ImageSequence.smali")
    replace_exact(
        imgseq,
        """    .line 445
    sget-object v2, Lcom/fgol/lib/gfx/ImageSequence;->clip:[I

    const/4 v3, 0x2

    aget v2, v2, v3

    if-lez v2, :cond_0

    sget-object v2, Lcom/fgol/lib/gfx/ImageSequence;->clip:[I

    const/4 v3, 0x3

    aget v2, v2, v3

    if-lez v2, :cond_0

    .line 446
    move-object/from16 v0, p0

    move/from16 v1, p2

    invoke-virtual {v0, v1}, Lcom/fgol/lib/gfx/ImageSequence;->getImage(I)Lcom/fgol/platform/graphics/fgolImage;

    move-result-object v3

    move-object/from16 v0, p0

    move/from16 v1, p2

    invoke-virtual {v0, v1}, Lcom/fgol/lib/gfx/ImageSequence;->getClipRectX(I)S

    move-result v4

    move-object/from16 v0, p0

    move/from16 v1, p2

    invoke-virtual {v0, v1}, Lcom/fgol/lib/gfx/ImageSequence;->getClipRectY(I)S

    move-result v2

    add-int v5, v2, v14

    sub-int v7, v13, v15""",
        """    .line 445
    sget-object v2, Lcom/fgol/lib/gfx/ImageSequence;->clip:[I

    const/4 v3, 0x2

    aget v2, v2, v3

    if-lez v2, :cond_0

    sget-object v2, Lcom/fgol/lib/gfx/ImageSequence;->clip:[I

    const/4 v3, 0x3

    aget v2, v2, v3

    if-lez v2, :cond_0

    # V9-C [V-04]: Symmetric horizontal UV crop (dx2/dx3) matching vertical dy2/dy3
    sget-object v2, Lcom/fgol/lib/gfx/ImageSequence;->clip:[I

    const/4 v3, 0x0

    aget v2, v2, v3

    sub-int v2, v2, v22

    shl-int/lit8 v2, v2, 0x10

    int-to-long v2, v2

    const/16 v4, 0x10

    shl-long/2addr v2, v4

    move/from16 v0, p5

    int-to-long v4, v0

    div-long/2addr v2, v4

    long-to-int v2, v2

    shr-int/lit8 v16, v2, 0x10

    if-gez v16, :cond_dx2_ok

    const/16 v16, 0x0

    :cond_dx2_ok
    sget-object v2, Lcom/fgol/lib/gfx/ImageSequence;->clip:[I

    const/4 v3, 0x2

    aget v2, v2, v3

    sub-int v2, v20, v2

    shl-int/lit8 v2, v2, 0x10

    int-to-long v2, v2

    const/16 v4, 0x10

    shl-long/2addr v2, v4

    move/from16 v0, p5

    int-to-long v4, v0

    div-long/2addr v2, v4

    long-to-int v2, v2

    shr-int/lit8 v17, v2, 0x10

    if-gez v17, :cond_dx3_ok

    const/16 v17, 0x0

    :cond_dx3_ok
    .line 446
    move-object/from16 v0, p0

    move/from16 v1, p2

    invoke-virtual {v0, v1}, Lcom/fgol/lib/gfx/ImageSequence;->getImage(I)Lcom/fgol/platform/graphics/fgolImage;

    move-result-object v3

    move-object/from16 v0, p0

    move/from16 v1, p2

    invoke-virtual {v0, v1}, Lcom/fgol/lib/gfx/ImageSequence;->getClipRectX(I)S

    move-result v4

    add-int v4, v4, v16

    move-object/from16 v0, p0

    move/from16 v1, p2

    invoke-virtual {v0, v1}, Lcom/fgol/lib/gfx/ImageSequence;->getClipRectY(I)S

    move-result v2

    add-int v5, v2, v14

    sub-int v6, v6, v17

    if-gtz v6, :cond_srcw_ok

    const/4 v6, 0x1

    :cond_srcw_ok
    sub-int v7, v13, v15

    if-gtz v7, :cond_srch_ok

    const/4 v7, 0x1

    :cond_srch_ok""",
        "ImageSequence.drawImageScaledClipped symmetric dx2/dx3 horizontal UV crop [V9-C]",
    )


def patch_platform_hooks():
    """Display, Audio, Gamepad, Inertia Whip-Throw & Atomic Save hooks (@input-physics-dev)."""
    print("\n=== [STEP 4B] Platform, Display/Audio & Claw Physics Hooks ===")

    # 1. Host.smali
    host = os.path.join(SMALI, r"platform\system\Host.smali")
    replace_exact(
        host,
        "    invoke-static {p0}, Lcom/fgol/platform/display/CompatGL;->applyImmersive(Landroid/app/Activity;)V\n\n    .line 358",
        "    invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostCreate(Landroid/app/Activity;)V\n\n    .line 358",
        "Host.onCreate -> RebornDisplayAudio.onHostCreate",
    )
    replace_exact(
        host,
        "    const v1, 0x7f030004\n\n    invoke-virtual {p0, v1}, Lcom/fgol/platform/system/Host;->setContentView(I)V",
        "    const v1, 0x7f030004\n\n    invoke-virtual {p0, v1}, Lcom/fgol/platform/system/Host;->setContentView(I)V\n\n    invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostContentSet(Landroid/app/Activity;)V",
        "Host.onStart -> RebornDisplayAudio.onHostContentSet",
    )
    replace_exact(
        host,
        "    const v1, 0x7f030001\n\n    invoke-virtual {p0, v1}, Lcom/fgol/platform/system/Host;->setContentView(I)V",
        "    const v1, 0x7f030001\n\n    invoke-virtual {p0, v1}, Lcom/fgol/platform/system/Host;->setContentView(I)V\n\n    invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostContentSet(Landroid/app/Activity;)V",
        "Host.finishedLoading -> RebornDisplayAudio.onHostContentSet",
    )
    replace_exact(
        host,
        """    .line 740
    invoke-virtual {p0}, Lcom/fgol/platform/system/Host;->getResources()Landroid/content/res/Resources;

    move-result-object v1

    const-string v2, "@style/Theme.None"

    invoke-virtual {v1, v2, v3, v3}, Landroid/content/res/Resources;->getIdentifier(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)I

    move-result v0

    .line 741
    .local v0, "resID":I
    iget-object v1, p0, Lcom/fgol/platform/system/Host;->view:Lcom/fgol/platform/display/GLGameView;

    invoke-virtual {v1, v0}, Lcom/fgol/platform/display/GLGameView;->setBackgroundResource(I)V""",
        """    .line 740
    const/4 v0, 0x0

    .line 741
    .local v0, "resID":I
    iget-object v1, p0, Lcom/fgol/platform/system/Host;->view:Lcom/fgol/platform/display/GLGameView;

    invoke-virtual {v1, v3}, Lcom/fgol/platform/display/GLGameView;->setBackgroundDrawable(Landroid/graphics/drawable/Drawable;)V""",
        "Host.finishedLoading clear GLGameView background [V6-2A]",
    )
    replace_exact(
        host,
        """    .line 590
    invoke-virtual {p0}, Lcom/fgol/platform/system/Host;->getResources()Landroid/content/res/Resources;

    move-result-object v1

    const-string v2, "@style/Theme.None"

    invoke-virtual {v1, v2, v3, v3}, Landroid/content/res/Resources;->getIdentifier(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)I

    move-result v0

    .line 591
    .local v0, "resID":I
    iget-object v1, p0, Lcom/fgol/platform/system/Host;->qview:Lcom/fgol/platform/display/GLQueryView;

    invoke-virtual {v1, v0}, Lcom/fgol/platform/display/GLQueryView;->setBackgroundResource(I)V""",
        """    .line 590
    const/4 v0, 0x0

    .line 591
    .local v0, "resID":I
    iget-object v1, p0, Lcom/fgol/platform/system/Host;->qview:Lcom/fgol/platform/display/GLQueryView;

    invoke-virtual {v1, v3}, Lcom/fgol/platform/display/GLQueryView;->setBackgroundDrawable(Landroid/graphics/drawable/Drawable;)V""",
        "Host.onStart clear GLQueryView background [V6-2B]",
    )
    replace_method(
        host,
        ".method protected onPause()V",
        """.method protected onPause()V
    .locals 2

    .prologue
    invoke-super {p0}, Landroid/app/Activity;->onPause()V

    invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostPauseBegin(Landroid/app/Activity;)V

    const-string v1, "sensor"

    invoke-virtual {p0, v1}, Lcom/fgol/platform/system/Host;->getSystemService(Ljava/lang/String;)Ljava/lang/Object;

    move-result-object v0

    check-cast v0, Landroid/hardware/SensorManager;

    iget-object v1, p0, Lcom/fgol/platform/system/Host;->sensorListener:Landroid/hardware/SensorEventListener;

    invoke-virtual {v0, v1}, Landroid/hardware/SensorManager;->unregisterListener(Landroid/hardware/SensorEventListener;)V

    iget-object v1, p0, Lcom/fgol/platform/system/Host;->mWakeLock:Landroid/os/PowerManager$WakeLock;

    if-eqz v1, :cond_1

    iget-object v1, p0, Lcom/fgol/platform/system/Host;->mWakeLock:Landroid/os/PowerManager$WakeLock;

    invoke-virtual {v1}, Landroid/os/PowerManager$WakeLock;->isHeld()Z

    move-result v1

    if-eqz v1, :cond_0

    iget-object v1, p0, Lcom/fgol/platform/system/Host;->mWakeLock:Landroid/os/PowerManager$WakeLock;

    invoke-virtual {v1}, Landroid/os/PowerManager$WakeLock;->release()V

    :cond_0
    const/4 v1, 0x0

    iput-object v1, p0, Lcom/fgol/platform/system/Host;->mWakeLock:Landroid/os/PowerManager$WakeLock;

    :cond_1
    iget-object v1, p0, Lcom/fgol/platform/system/Host;->view:Lcom/fgol/platform/display/GLGameView;

    if-eqz v1, :cond_2

    iget-object v1, p0, Lcom/fgol/platform/system/Host;->view:Lcom/fgol/platform/display/GLGameView;

    invoke-virtual {v1}, Lcom/fgol/platform/display/GLGameView;->onPause()V

    :cond_2
    iget-object v1, p0, Lcom/fgol/platform/system/Host;->qview:Lcom/fgol/platform/display/GLQueryView;

    if-eqz v1, :cond_3

    iget-object v1, p0, Lcom/fgol/platform/system/Host;->qview:Lcom/fgol/platform/display/GLQueryView;

    invoke-virtual {v1}, Lcom/fgol/platform/display/GLQueryView;->onPause()V

    :cond_3
    invoke-virtual {p0}, Lcom/fgol/platform/system/Host;->pause()V

    const/4 v1, 0x1

    sput-boolean v1, Lcom/fgol/platform/system/Host;->applicationPaused:Z

    const/4 v1, 0x0

    sput-boolean v1, Lcom/fgol/platform/system/Host;->hasFocus:Z

    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostPauseEnd()V

    return-void
.end method""",
        "Host.onPause race-free audio+GL suspend",
    )
    replace_method(
        host,
        ".method protected onStop()V",
        """.method protected onStop()V
    .locals 0

    .prologue
    invoke-super {p0}, Landroid/app/Activity;->onStop()V

    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostStop()V

    return-void
.end method""",
        "Host.onStop -> RebornDisplayAudio.onHostStop",
    )
    replace_exact(
        host,
        "    :cond_1\n    invoke-super {p0}, Landroid/app/Activity;->onDestroy()V",
        "    :cond_1\n    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostDestroy()V\n\n    invoke-super {p0}, Landroid/app/Activity;->onDestroy()V",
        "Host.onDestroy -> RebornDisplayAudio.onHostDestroy",
    )
    replace_exact(
        host,
        "    :cond_2\n    invoke-static {}, Lcom/fgol/platform/system/Host;->gc()V\n\n    .line 664\n    const/4 v2, 0x0\n\n    sput-boolean v2, Lcom/fgol/platform/system/Host;->applicationPaused:Z\n\n    .line 665\n    sput-boolean v4, Lcom/fgol/platform/system/Host;->hasFocus:Z",
        "    :cond_2\n    invoke-static {}, Lcom/fgol/platform/system/Host;->gc()V\n\n    .line 664\n    invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostResumeEnd(Landroid/app/Activity;)V",
        "Host.onResume -> RebornDisplayAudio.onHostResumeEnd",
    )
    replace_method(
        host,
        ".method public onWindowFocusChanged(Z)V",
        """.method public onWindowFocusChanged(Z)V
    .locals 0
    .param p1, "hasFocus"    # Z

    .prologue
    invoke-static {p0, p1}, Lcom/fgol/reborn/RebornDisplayAudio;->onHostWindowFocusChanged(Landroid/app/Activity;Z)V

    invoke-super {p0, p1}, Landroid/app/Activity;->onWindowFocusChanged(Z)V

    return-void
.end method""",
        "Host.onWindowFocusChanged -> RebornDisplayAudio",
    )
    append_methods(
        host,
        """.method public dispatchGenericMotionEvent(Landroid/view/MotionEvent;)Z
    .locals 1
    .param p1, "ev"    # Landroid/view/MotionEvent;

    .prologue
    invoke-static {p1}, Lcom/fgol/reborn/RebornGamepad;->onGenericMotionEvent(Landroid/view/MotionEvent;)Z

    move-result v0

    if-eqz v0, :cond_super_gme

    const/4 v0, 0x1

    return v0

    :cond_super_gme
    invoke-super {p0, p1}, Landroid/app/Activity;->dispatchGenericMotionEvent(Landroid/view/MotionEvent;)Z

    move-result v0

    return v0
.end method

.method public dispatchKeyEvent(Landroid/view/KeyEvent;)Z
    .locals 1
    .param p1, "ev"    # Landroid/view/KeyEvent;

    .prologue
    invoke-static {p1}, Lcom/fgol/reborn/RebornGamepad;->onKeyEvent(Landroid/view/KeyEvent;)Z

    move-result v0

    if-eqz v0, :cond_super_ke

    const/4 v0, 0x1

    return v0

    :cond_super_ke
    invoke-super {p0, p1}, Landroid/app/Activity;->dispatchKeyEvent(Landroid/view/KeyEvent;)Z

    move-result v0

    return v0
.end method""",
        ["dispatchGenericMotionEvent(", "dispatchKeyEvent("],
        "Host.dispatchGenericMotionEvent + Host.dispatchKeyEvent",
    )

    # 2. GLGameView.smali
    glv = os.path.join(SMALI, r"platform\display\GLGameView.smali")
    replace_exact(
        glv,
        ".method public onTouchEvent(Landroid/view/MotionEvent;)Z\n    .locals 12\n    .param p1, \"e\"    # Landroid/view/MotionEvent;\n\n    .prologue\n    const v11, 0xff00",
        ".method public onTouchEvent(Landroid/view/MotionEvent;)Z\n    .locals 12\n    .param p1, \"e\"    # Landroid/view/MotionEvent;\n\n    .prologue\n    invoke-static {p1}, Lcom/fgol/reborn/RebornGamepad;->onTouchEvent(Landroid/view/MotionEvent;)V\n\n    const v11, 0xff00",
        "GLGameView.onTouchEvent -> RebornGamepad.onTouchEvent",
    )
    append_methods(
        glv,
        """.method public onGenericMotionEvent(Landroid/view/MotionEvent;)Z
    .locals 1
    .param p1, "ev"    # Landroid/view/MotionEvent;

    .prologue
    invoke-static {p1}, Lcom/fgol/reborn/RebornGamepad;->onGenericMotionEvent(Landroid/view/MotionEvent;)Z

    move-result v0

    if-eqz v0, :cond_super_view_gme

    const/4 v0, 0x1

    return v0

    :cond_super_view_gme
    invoke-super {p0, p1}, Landroid/opengl/GLSurfaceView;->onGenericMotionEvent(Landroid/view/MotionEvent;)Z

    move-result v0

    return v0
.end method""",
        ["onGenericMotionEvent("],
        "GLGameView.onGenericMotionEvent",
    )

    # 3. SimpleGLRenderer.smali (onSurfaceChanged)
    sgl = os.path.join(SMALI, r"platform\display\SimpleGLRenderer.smali")
    replace_method(
        sgl,
        ".method public onSurfaceChanged(Ljavax/microedition/khronos/opengles/GL10;II)V",
        """.method public onSurfaceChanged(Ljavax/microedition/khronos/opengles/GL10;II)V
    .locals 4
    .param p1, "gl"    # Ljavax/microedition/khronos/opengles/GL10;
    .param p2, "width"    # I
    .param p3, "height"    # I

    .prologue
    invoke-static {p2, p3}, Lcom/fgol/reborn/RebornDisplayAudio;->computeViewWidth(II)I

    move-result v0

    if-gtz v0, :cond_valid

    return-void

    :cond_valid
    const/4 v1, 0x0

    invoke-interface {p1, v1, v1, p2, p3}, Ljavax/microedition/khronos/opengles/GL10;->glViewport(IIII)V

    iput v0, p0, Lcom/fgol/platform/display/SimpleGLRenderer;->viewWidth:I

    const/16 v1, 0x140

    iput v1, p0, Lcom/fgol/platform/display/SimpleGLRenderer;->viewHeight:I

    int-to-float v2, p2

    int-to-float v3, v0

    div-float/2addr v2, v3

    sput v2, Lcom/fgol/platform/display/SimpleGLRenderer;->scaleX:F

    int-to-float v2, p3

    int-to-float v3, v1

    div-float/2addr v2, v3

    sput v2, Lcom/fgol/platform/display/SimpleGLRenderer;->scaleY:F

    invoke-static {p2, p3, v0, v1}, Lcom/fgol/reborn/RebornDisplayAudio;->onSurfaceChanged(IIII)V

    sget-object v2, Lcom/fgol/platform/graphics/fgolCanvas;->instance:Lcom/fgol/platform/graphics/fgolCanvas;

    if-eqz v2, :cond_nocanvas

    invoke-virtual {v2, v0, v1}, Lcom/fgol/platform/graphics/fgolCanvas;->sizeChanged(II)V

    :cond_nocanvas
    invoke-virtual {p0, p1}, Lcom/fgol/platform/display/SimpleGLRenderer;->initGLState(Ljavax/microedition/khronos/opengles/GL10;)V

    return-void
.end method""",
        "SimpleGLRenderer.onSurfaceChanged -> RebornDisplayAudio",
    )

    # 4. GLQueryRenderer.smali
    gqr = os.path.join(SMALI, r"platform\display\GLQueryRenderer.smali")
    replace_exact(
        gqr,
        "    invoke-interface/range {v0 .. v6}, Ljavax/microedition/khronos/opengles/GL10;->glOrthof(FFFFFF)V\n\n    .line 177",
        "    invoke-interface/range {v0 .. v6}, Ljavax/microedition/khronos/opengles/GL10;->glOrthof(FFFFFF)V\n\n    const/16 v0, 0x1700\n\n    invoke-interface {p1, v0}, Ljavax/microedition/khronos/opengles/GL10;->glMatrixMode(I)V\n\n    invoke-interface {p1}, Ljavax/microedition/khronos/opengles/GL10;->glLoadIdentity()V\n\n    .line 177",
        "GLQueryRenderer.onSurfaceChanged modelview reset",
    )

    # 5. SoundBank.smali
    sb = os.path.join(SMALI, r"platform\system\SoundBank.smali")
    replace_exact(
        sb,
        "    .line 92\n    :cond_1\n    return-void\n.end method\n\n.method public static musicSetVolume(I)V",
        "    .line 92\n    :cond_1\n    invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->musicSetFiles([I)V\n\n    return-void\n.end method\n\n.method public static musicSetVolume(I)V",
        "SoundBank.musicSetFiles -> RebornDisplayAudio",
    )
    replace_method(
        sb,
        ".method public static musicGetCurrent()I",
        """.method public static musicGetCurrent()I
    .locals 1

    .prologue
    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->musicGetCurrent()I

    move-result v0

    return v0
.end method""",
        "SoundBank.musicGetCurrent -> RebornDisplayAudio",
    )
    replace_method(
        sb,
        ".method public static musicGetVolume()I",
        """.method public static musicGetVolume()I
    .locals 1

    .prologue
    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->musicGetVolume()I

    move-result v0

    return v0
.end method""",
        "SoundBank.musicGetVolume -> RebornDisplayAudio",
    )
    replace_method(
        sb,
        ".method public static musicLoad(I)Z",
        """.method public static musicLoad(I)Z
    .locals 1
    .param p0, "idx"    # I

    .prologue
    invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->musicLoad(I)Z

    move-result v0

    return v0
.end method""",
        "SoundBank.musicLoad -> RebornDisplayAudio",
    )
    replace_method(
        sb,
        ".method public static musicPlay(IZI)V",
        """.method public static musicPlay(IZI)V
    .locals 0
    .param p0, "idx"    # I
    .param p1, "_looping"    # Z
    .param p2, "volume"    # I

    .prologue
    invoke-static {p0, p1, p2}, Lcom/fgol/reborn/RebornDisplayAudio;->musicPlay(IZI)V

    return-void
.end method""",
        "SoundBank.musicPlay -> RebornDisplayAudio",
    )
    replace_method(
        sb,
        ".method public static musicStop()V",
        """.method public static musicStop()V
    .locals 0

    .prologue
    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->musicStop()V

    return-void
.end method""",
        "SoundBank.musicStop -> RebornDisplayAudio",
    )
    replace_method(
        sb,
        ".method public static musicSetVolume(I)V",
        """.method public static musicSetVolume(I)V
    .locals 0
    .param p0, "vol"    # I

    .prologue
    invoke-static {p0}, Lcom/fgol/reborn/RebornDisplayAudio;->musicSetVolume(I)V

    return-void
.end method""",
        "SoundBank.musicSetVolume -> RebornDisplayAudio",
    )
    replace_exact(
        sb,
        "    sput-object v1, Lcom/fgol/platform/system/SoundBank;->sfxPlaying:[Z\n\n    .line 120",
        "    sput-object v1, Lcom/fgol/platform/system/SoundBank;->sfxPlaying:[Z\n\n    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;\n\n    sget-object v2, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I\n\n    invoke-static {v0, v2, v1}, Lcom/fgol/reborn/RebornDisplayAudio;->registerSoundPool(Landroid/media/SoundPool;[I[Z)V\n\n    .line 120",
        "SoundBank.sfxSetFiles -> registerSoundPool",
    )
    replace_exact(
        sb,
        ".method public static sfxPlay(IZII)V\n    .locals 1\n    .param p0, \"idx\"    # I\n    .param p1, \"_looping\"    # Z\n    .param p2, \"volume\"    # I\n    .param p3, \"fpFadeInTime\"    # I\n\n    .prologue\n    .line 265",
        ".method public static sfxPlay(IZII)V\n    .locals 1\n    .param p0, \"idx\"    # I\n    .param p1, \"_looping\"    # Z\n    .param p2, \"volume\"    # I\n    .param p3, \"fpFadeInTime\"    # I\n\n    .prologue\n    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->isAudioAllowed()Z\n\n    move-result v0\n\n    if-nez v0, :cond_sfx_ok\n\n    return-void\n\n    :cond_sfx_ok\n    .line 265",
        "SoundBank.sfxPlay lifecycle gate",
    )
    replace_exact(
        sb,
        ".method public static sfxPlayStereo(IZIII)V\n    .locals 11\n    .param p0, \"idx\"    # I\n    .param p1, \"_looping\"    # Z\n    .param p2, \"volumeLeft\"    # I\n    .param p3, \"volumeRight\"    # I\n    .param p4, \"fpFadeInTime\"    # I\n\n    .prologue\n    const v10, 0x3c23d70a",
        ".method public static sfxPlayStereo(IZIII)V\n    .locals 11\n    .param p0, \"idx\"    # I\n    .param p1, \"_looping\"    # Z\n    .param p2, \"volumeLeft\"    # I\n    .param p3, \"volumeRight\"    # I\n    .param p4, \"fpFadeInTime\"    # I\n\n    .prologue\n    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->isAudioAllowed()Z\n\n    move-result v6\n\n    if-nez v6, :cond_sfx_stereo_ok\n\n    return-void\n\n    :cond_sfx_stereo_ok\n    const v10, 0x3c23d70a",
        "SoundBank.sfxPlayStereo lifecycle gate",
    )
    replace_exact(
        sb,
        "    .line 336\n    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;\n\n    sget-object v1, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I\n\n    aget v1, v1, p0\n\n    invoke-virtual {v0, v1, v2}, Landroid/media/SoundPool;->setLoop(II)V\n\n    .line 337\n    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;\n\n    sget-object v1, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I\n\n    aget v1, v1, p0\n\n    invoke-virtual {v0, v1, v3, v3}, Landroid/media/SoundPool;->setVolume(IFF)V",
        "    .line 336\n    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;\n\n    sget-object v1, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I\n\n    aget v1, v1, p0\n\n    invoke-static {v0, v1}, Lcom/fgol/reborn/RebornDisplayAudio;->stopSfxStream(Landroid/media/SoundPool;I)V",
        "SoundBank.sfxStop -> stopSfxStream",
    )
    replace_method(
        sb,
        ".method public static sfxStopAll()V",
        """.method public static sfxStopAll()V
    .locals 0

    .prologue
    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->stopAllSfx()V

    return-void
.end method""",
        "SoundBank.sfxStopAll -> stopAllSfx",
    )
    replace_exact(
        sb,
        """    .line 284
    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxLooping:[Z

    aget-boolean v0, v0, p0

    if-eqz v0, :cond_4

    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I

    aget v0, v0, p0

    if-eqz v0, :cond_4

    .line 285
    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;

    sget-object v6, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I

    aget v6, v6, p0

    invoke-virtual {v0, v6, v7}, Landroid/media/SoundPool;->setLoop(II)V

    .line 286
    :cond_4
    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;

    sget-object v6, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I

    aget v6, v6, p0

    invoke-virtual {v0, v6, v9, v9}, Landroid/media/SoundPool;->setVolume(IFF)V""",
        "    # Previous stream teardown handled atomically inside RebornDisplayAudio.playSfxSynchronized",
        "SoundBank.sfxPlayStereo remove ghost setVolume(0,0) leak [P1-AUD-01]",
    )
    replace_exact(
        sb,
        """    .line 301
    .local v4, "priority":I
    :goto_4
    sget-object v9, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I

    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;

    const/high16 v6, 0x3f800000    # 1.0f

    invoke-virtual/range {v0 .. v6}, Landroid/media/SoundPool;->play(IFFIIF)I

    move-result v0

    aput v0, v9, p0""",
        """    .line 301
    .local v4, "priority":I
    :goto_4
    sget-object v9, Lcom/fgol/platform/system/SoundBank;->sfxStreamID:[I

    sget-object v0, Lcom/fgol/platform/system/SoundBank;->sfxPool:Landroid/media/SoundPool;

    aget v6, v9, p0

    invoke-static/range {v0 .. v6}, Lcom/fgol/reborn/RebornDisplayAudio;->playSfxSynchronized(Landroid/media/SoundPool;IFFIII)I

    move-result v0

    aput v0, v9, p0

    if-eqz v0, :goto_0""",
        "SoundBank.sfxPlayStereo -> RebornDisplayAudio.playSfxSynchronized [P1-AUD-01/03]",
    )
    replace_exact(
        sb,
        ".method public static shutdown()V\n    .locals 6\n\n    .prologue\n    const/4 v5, 0x0",
        ".method public static shutdown()V\n    .locals 6\n\n    .prologue\n    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->shutdownAudio()V\n\n    const/4 v5, 0x0",
        "SoundBank.shutdown -> shutdownAudio",
    )

    # 5b. GameSoundManager.smali (external stop loop tracker reset [P1-AUD-03])
    gsm = os.path.join(SMALI, r"game\GameSoundManager.smali")
    append_methods(
        gsm,
        """.method public static onExternalSfxStopped()V
    .locals 5

    .prologue
    sget-object v0, Lcom/fgol/game/GameSoundManager;->sfxLooping:[Z

    sget-object v1, Lcom/fgol/game/GameSoundManager;->objectTrackers:[Lcom/fgol/game/GameObj;

    sget-object v2, Lcom/fgol/game/GameSoundManager;->sfxJustTriggered:[Z

    if-eqz v0, :cond_chk_trk

    const/4 v3, 0x0

    :goto_loop
    array-length v4, v0

    if-ge v3, v4, :cond_chk_trk

    const/4 v4, 0x0

    aput-boolean v4, v0, v3

    add-int/lit8 v3, v3, 0x1

    goto :goto_loop

    :cond_chk_trk
    if-eqz v1, :cond_chk_trig

    const/4 v3, 0x0

    :goto_trk
    array-length v4, v1

    if-ge v3, v4, :cond_chk_trig

    const/4 v4, 0x0

    aput-object v4, v1, v3

    add-int/lit8 v3, v3, 0x1

    goto :goto_trk

    :cond_chk_trig
    if-eqz v2, :cond_done

    const/4 v3, 0x0

    :goto_trig
    array-length v4, v2

    if-ge v3, v4, :cond_done

    const/4 v4, 0x0

    aput-boolean v4, v2, v3

    add-int/lit8 v3, v3, 0x1

    goto :goto_trig

    :cond_done
    return-void
.end method""",
        ["onExternalSfxStopped()V"],
        "GameSoundManager.onExternalSfxStopped [P1-AUD-03]",
    )

    # 6. BaseScreen.smali
    bs = os.path.join(SMALI, r"lib\gfx\BaseScreen.smali")
    replace_exact(
        bs,
        "    invoke-static {v0, v1}, Lcom/fgol/lib/gfx/BaseScreen;->setDefaultRes(II)V\n\n    .line 149\n    return-void",
        "    invoke-static {v0, v1}, Lcom/fgol/lib/gfx/BaseScreen;->setDefaultRes(II)V\n\n    invoke-static {}, Lcom/fgol/game/PlatformBridge;->onDisplaySizeChanged()V\n\n    .line 149\n    return-void",
        "BaseScreen.sizeChanged -> PlatformBridge.onDisplaySizeChanged",
    )

    # 7. FrontEnd.smali
    fe = os.path.join(SMALI, r"game\FrontEnd.smali")
    replace_exact(
        fe,
        ".method public process()V\n    .locals 10\n\n    .prologue\n    const/16 v9, 0x10",
        ".method public process()V\n    .locals 10\n\n    .prologue\n    invoke-static {}, Lcom/fgol/game/PlatformBridge;->syncSafeLayoutIfNeeded()V\n\n    const/16 v9, 0x10",
        "FrontEnd.process -> PlatformBridge.syncSafeLayoutIfNeeded",
    )
    replace_exact(
        fe,
        "    .line 611\n    invoke-virtual {p1}, Lcom/fgol/lib/gui/layout/ScreenLayout;->layout()V\n\n    .line 684\n    :cond_1\n    :goto_2\n    return-void",
        "    .line 611\n    invoke-virtual {p1}, Lcom/fgol/lib/gui/layout/ScreenLayout;->layout()V\n\n    .line 684\n    :cond_1\n    :goto_2\n    sget-object v0, Lcom/fgol/game/FrontEnd;->mainLayout:Lcom/fgol/lib/gui/layout/CellLayout;\n\n    invoke-static {v0, p1}, Lcom/fgol/game/PlatformBridge;->afterFrontEndScreenOpen(Lcom/fgol/lib/gui/layout/CellLayout;Lcom/fgol/lib/gui/layout/ScreenLayout;)V\n\n    return-void",
        "FrontEnd.onScreenOpen -> PlatformBridge.afterFrontEndScreenOpen",
    )
    replace_exact(
        fe,
        "    .line 1011\n    :cond_2\n    invoke-virtual {p0, p1}, Lcom/fgol/game/FrontEnd;->drawForeground(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 1014\n    return-void",
        "    .line 1011\n    :cond_2\n    invoke-virtual {p0, p1}, Lcom/fgol/game/FrontEnd;->drawForeground(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    invoke-static {p1}, Lcom/fgol/game/PlatformBridge;->paintGamepadOverlay(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 1014\n    return-void",
        "FrontEnd.paintScreen -> PlatformBridge.paintGamepadOverlay",
    )
    replace_method(
        fe,
        ".method public loadOptions(Ljava/io/DataInputStream;)V",
        """.method public loadOptions(Ljava/io/DataInputStream;)V
    .locals 0
    .param p1, "inputStream"    # Ljava/io/DataInputStream;

    .prologue
    invoke-static {p0, p1}, Lcom/fgol/game/PlatformBridge;->loadOptionsFromStream(Lcom/fgol/game/FrontEnd;Ljava/io/DataInputStream;)V

    return-void
.end method""",
        "FrontEnd.loadOptions -> PlatformBridge.loadOptionsFromStream",
    )
    replace_method(
        fe,
        ".method public saveOptions(Ljava/io/DataOutputStream;)V",
        """.method public saveOptions(Ljava/io/DataOutputStream;)V
    .locals 0
    .param p1, "dataStream"    # Ljava/io/DataOutputStream;

    .prologue
    invoke-static {p0, p1}, Lcom/fgol/game/PlatformBridge;->saveOptionsToStream(Lcom/fgol/game/FrontEnd;Ljava/io/DataOutputStream;)V

    return-void
.end method""",
        "FrontEnd.saveOptions -> PlatformBridge.saveOptionsToStream",
    )

    # 8. GameApp.smali (atomic options save/load)
    ga = os.path.join(SMALI, r"game\GameApp.smali")
    replace_method(
        ga,
        ".method public static loadOptions()V",
        """.method public static loadOptions()V
    .locals 0

    .prologue
    invoke-static {}, Lcom/fgol/game/PlatformBridge;->loadOptionsSafe()V

    return-void
.end method""",
        "GameApp.loadOptions -> PlatformBridge.loadOptionsSafe",
    )
    replace_method(
        ga,
        ".method public static saveOptions()V",
        """.method public static saveOptions()V
    .locals 0

    .prologue
    invoke-static {}, Lcom/fgol/game/PlatformBridge;->saveOptionsAtomic()V

    return-void
.end method""",
        "GameApp.saveOptions -> PlatformBridge.saveOptionsAtomic",
    )
    replace_exact(
        ga,
        """    sget-object v5, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v6, "savegame.bin"

    invoke-virtual {v5, v6}, Lcom/fgol/platform/system/Host;->openFileInput(Ljava/lang/String;)Ljava/io/FileInputStream;""",
        """    sget-object v5, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v6, "savegame.bin"

    invoke-static {v6}, Lcom/fgol/game/PlatformBridge;->getActiveSlotFileName(Ljava/lang/String;)Ljava/lang/String;

    move-result-object v6

    invoke-virtual {v5, v6}, Lcom/fgol/platform/system/Host;->openFileInput(Ljava/lang/String;)Ljava/io/FileInputStream;""",
        "GameApp.loadGame -> PlatformBridge.getActiveSlotFileName [v4 Slots 1A]",
    )
    replace_exact(
        ga,
        """    sget-object v3, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v4, "missions.bin"

    invoke-virtual {v3, v4}, Lcom/fgol/platform/system/Host;->openFileInput(Ljava/lang/String;)Ljava/io/FileInputStream;""",
        """    sget-object v3, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v4, "missions.bin"

    invoke-static {v4}, Lcom/fgol/game/PlatformBridge;->getActiveSlotFileName(Ljava/lang/String;)Ljava/lang/String;

    move-result-object v4

    invoke-virtual {v3, v4}, Lcom/fgol/platform/system/Host;->openFileInput(Ljava/lang/String;)Ljava/io/FileInputStream;""",
        "GameApp.loadMissions -> PlatformBridge.getActiveSlotFileName [v4 Slots 1B]",
    )
    replace_exact(
        ga,
        """    sget-object v5, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v6, "savegame.bin"

    const/4 v7, 0x0

    invoke-virtual {v5, v6, v7}, Lcom/fgol/platform/system/Host;->openFileOutput(Ljava/lang/String;I)Ljava/io/FileOutputStream;""",
        """    sget-object v5, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v6, "savegame.bin"

    invoke-static {v6}, Lcom/fgol/game/PlatformBridge;->getActiveSlotFileName(Ljava/lang/String;)Ljava/lang/String;

    move-result-object v6

    const/4 v7, 0x0

    invoke-virtual {v5, v6, v7}, Lcom/fgol/platform/system/Host;->openFileOutput(Ljava/lang/String;I)Ljava/io/FileOutputStream;""",
        "GameApp.saveGame -> PlatformBridge.getActiveSlotFileName [v4 Slots 1C]",
    )
    replace_exact(
        ga,
        """    sget-object v2, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v3, "missions.bin"

    const/4 v4, 0x0

    invoke-virtual {v2, v3, v4}, Lcom/fgol/platform/system/Host;->openFileOutput(Ljava/lang/String;I)Ljava/io/FileOutputStream;""",
        """    sget-object v2, Lcom/fgol/game/GameApp;->instance:Lcom/fgol/platform/system/Host;

    const-string v3, "missions.bin"

    invoke-static {v3}, Lcom/fgol/game/PlatformBridge;->getActiveSlotFileName(Ljava/lang/String;)Ljava/lang/String;

    move-result-object v3

    const/4 v4, 0x0

    invoke-virtual {v2, v3, v4}, Lcom/fgol/platform/system/Host;->openFileOutput(Ljava/lang/String;I)Ljava/io/FileOutputStream;""",
        "GameApp.saveMissions -> PlatformBridge.getActiveSlotFileName [v4 Slots 1D]",
    )

    # 9. GameLogic.smali (gamepad tilt & touch + notifyEndGame [P2-05])
    gl = os.path.join(SMALI, r"game\GameLogic.smali")
    replace_exact(
        gl,
        "    .line 416\n    iput v3, p0, Lcom/fgol/game/GameLogic;->fpControlTiltY:I\n\n    .line 419\n    :cond_3\n    :goto_4\n    return-void",
        "    .line 416\n    iput v3, p0, Lcom/fgol/game/GameLogic;->fpControlTiltY:I\n\n    .line 419\n    :cond_3\n    :goto_4\n    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterRefreshControlTilt(Lcom/fgol/game/GameLogic;)V\n\n    return-void",
        "GameLogic.refreshControlTilt -> PlatformBridge.afterRefreshControlTilt",
    )
    replace_exact(
        gl,
        "    if-ne v1, v5, :cond_1\n\n    .line 485\n    :cond_0\n    :goto_0\n    return-void",
        "    if-ne v1, v5, :cond_1\n\n    .line 485\n    :cond_0\n    :goto_0\n    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterRefreshControlTouch(Lcom/fgol/game/GameLogic;)V\n\n    return-void",
        "GameLogic.refreshControlTouch -> PlatformBridge.afterRefreshControlTouch",
    )
    replace_exact(
        gl,
        "    .line 339\n    const/4 v0, 0x0\n\n    iput v0, p0, Lcom/fgol/game/GameLogic;->gameState:I\n\n    .line 340\n    return-void",
        "    .line 339\n    const/4 v0, 0x0\n\n    iput v0, p0, Lcom/fgol/game/GameLogic;->gameState:I\n\n    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onEndGame()V\n\n    .line 340\n    return-void",
        "GameLogic.notifyEndGame -> CampaignBridge.onEndGame [P2-05]",
    )

    # 10. ObjPlayer.smali (gamepad claw & inertia whip-throw + 0-damage guard [P1-04])
    op = os.path.join(SMALI, r"game\ObjPlayer.smali")
    replace_exact(
        op,
        ".method public inflictDamage(I)V\n    .locals 6\n    .param p1, \"fpHealthDec\"    # I\n\n    .prologue\n    const/4 v1, 0x0",
        ".method public inflictDamage(I)V\n    .locals 6\n    .param p1, \"fpHealthDec\"    # I\n\n    .prologue\n    if-gtz p1, :cond_inflict_pos\n\n    return-void\n\n    :cond_inflict_pos\n    const/4 v1, 0x0",
        "ObjPlayer.inflictDamage <= 0 guard [P1-04]",
    )
    replace_exact(
        op,
        "    .line 1106\n    :cond_6\n    :goto_3\n    sget-boolean v1, Lcom/fgol/game/ObjPlayer;->firstRelease:Z",
        """    .line 1106
    :cond_6
    :goto_3
    move-object/from16 v0, p0

    move v1, v13

    move/from16 v2, v16

    invoke-static {v0, v1, v2}, Lcom/fgol/game/PlatformBridge;->applyGamepadClaw(Lcom/fgol/game/ObjPlayer;ZZ)I

    move-result v1

    and-int/lit8 v13, v1, 0x1

    ushr-int/lit8 v1, v1, 0x1

    move/from16 v16, v1

    sget-boolean v1, Lcom/fgol/game/ObjPlayer;->firstRelease:Z""",
        "ObjPlayer.updateClawControl -> PlatformBridge.applyGamepadClaw",
    )
    replace_exact(
        op,
        ".method public isTouchPosUsable()Z\n    .locals 1\n\n    .prologue\n    .line 1319",
        """.method public isTouchPosUsable()Z
    .locals 1

    .prologue
    invoke-static {}, Lcom/fgol/reborn/RebornGamepad;->isClawHeld()Z

    move-result v0

    if-eqz v0, :cond_gp_claw_not_held

    const/4 v0, 0x1

    return v0

    :cond_gp_claw_not_held
    .line 1319""",
        "ObjPlayer.isTouchPosUsable -> RebornGamepad.isClawHeld",
    )

    # 11. GameScreen.smali (safe-area layout + touch helper)
    gs = os.path.join(SMALI, r"game\GameScreen.smali")
    replace_exact(
        gs,
        "    .line 403\n    invoke-super {p0}, Lcom/fgol/lib/gui/layout/CellLayout;->layout()V",
        "    .line 403\n    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->beforeGameScreenLayout(Lcom/fgol/game/GameScreen;)V\n\n    invoke-super {p0}, Lcom/fgol/lib/gui/layout/CellLayout;->layout()V",
        "GameScreen.layout before -> PlatformBridge.beforeGameScreenLayout",
    )
    replace_exact(
        gs,
        "    iput-short v3, v2, Lcom/fgol/lib/gfx/ClipRect;->y0:S\n\n    .line 418\n    return-void",
        "    iput-short v3, v2, Lcom/fgol/lib/gfx/ClipRect;->y0:S\n\n    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterGameScreenLayout(Lcom/fgol/game/GameScreen;)V\n\n    .line 418\n    return-void",
        "GameScreen.layout after -> PlatformBridge.afterGameScreenLayout",
    )
    replace_method(
        gs,
        ".method public static isControlBeingTouched(Lcom/fgol/lib/gui/control/GuiControl;)Z",
        """.method public static isControlBeingTouched(Lcom/fgol/lib/gui/control/GuiControl;)Z
    .locals 1
    .param p0, "ctrl"    # Lcom/fgol/lib/gui/control/GuiControl;

    .prologue
    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->isControlBeingTouched(Lcom/fgol/lib/gui/control/GuiControl;)Z

    move-result v0

    return v0
.end method""",
        "GameScreen.isControlBeingTouched -> PlatformBridge",
    )
    replace_exact(
        gs,
        "    .line 602\n    sget-object v0, Lcom/fgol/game/GameScreen;->menuPause:Lcom/fgol/lib/gui/layout/MenuLayout;\n\n    invoke-virtual {p0, v0, v2}, Lcom/fgol/game/GameScreen;->pushScreen(Lcom/fgol/lib/gui/layout/ScreenLayout;Z)V\n\n    .line 603\n    iput v3, p0, Lcom/fgol/game/GameScreen;->fp_pausefade:I\n\n    .line 604\n    iput-boolean v2, p0, Lcom/fgol/game/GameScreen;->pauseFadeIn:Z",
        "    .line 602\n    sget-object v0, Lcom/fgol/game/GameScreen;->menuPause:Lcom/fgol/lib/gui/layout/MenuLayout;\n\n    invoke-virtual {p0, v0, v2}, Lcom/fgol/game/GameScreen;->pushScreen(Lcom/fgol/lib/gui/layout/ScreenLayout;Z)V\n\n    .line 603\n    iput v3, p0, Lcom/fgol/game/GameScreen;->fp_pausefade:I\n\n    .line 604\n    iput-boolean v2, p0, Lcom/fgol/game/GameScreen;->pauseFadeIn:Z\n\n    invoke-static {v2}, Lcom/fgol/reborn/RebornDisplayAudio;->onPauseMenuChanged(Z)V",
        "GameScreen.controlExecuted pause open -> onPauseMenuChanged(true) [P2-AUD-01]",
    )
    replace_exact(
        gs,
        "    .line 471\n    sget-object v1, Lcom/fgol/game/GameScreen;->menuPause:Lcom/fgol/lib/gui/layout/MenuLayout;\n\n    invoke-virtual {p0, v1, v3}, Lcom/fgol/game/GameScreen;->pushScreen(Lcom/fgol/lib/gui/layout/ScreenLayout;Z)V\n\n    .line 472\n    iput v2, p0, Lcom/fgol/game/GameScreen;->fp_pausefade:I\n\n    .line 473\n    iput-boolean v3, p0, Lcom/fgol/game/GameScreen;->pauseFadeIn:Z",
        "    .line 471\n    sget-object v1, Lcom/fgol/game/GameScreen;->menuPause:Lcom/fgol/lib/gui/layout/MenuLayout;\n\n    invoke-virtual {p0, v1, v3}, Lcom/fgol/game/GameScreen;->pushScreen(Lcom/fgol/lib/gui/layout/ScreenLayout;Z)V\n\n    .line 472\n    iput v2, p0, Lcom/fgol/game/GameScreen;->fp_pausefade:I\n\n    .line 473\n    iput-boolean v3, p0, Lcom/fgol/game/GameScreen;->pauseFadeIn:Z\n\n    invoke-static {v3}, Lcom/fgol/reborn/RebornDisplayAudio;->onPauseMenuChanged(Z)V",
        "GameScreen.open continue pause -> onPauseMenuChanged(true) [P2-AUD-01]",
    )
    replace_exact(
        gs,
        "    .line 976\n    const/4 v4, 0x0\n\n    sput-object v4, Lcom/fgol/game/GameScreen;->currentDialog:Lcom/fgol/lib/gui/layout/ScreenLayout;\n\n    .line 977\n    iput-boolean v2, p0, Lcom/fgol/game/GameScreen;->pauseFadeOut:Z",
        "    .line 976\n    const/4 v4, 0x0\n\n    sput-object v4, Lcom/fgol/game/GameScreen;->currentDialog:Lcom/fgol/lib/gui/layout/ScreenLayout;\n\n    .line 977\n    iput-boolean v2, p0, Lcom/fgol/game/GameScreen;->pauseFadeOut:Z\n\n    invoke-static {v2}, Lcom/fgol/reborn/RebornDisplayAudio;->onPauseMenuChanged(Z)V",
        "GameScreen.drawDialog pause resume -> onPauseMenuChanged(false) [P2-AUD-01]",
    )
    replace_exact(
        gs,
        "    .line 632\n    sget-object v0, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;\n\n    invoke-virtual {v0}, Lcom/fgol/game/GameLogic;->notifyEndGame()V",
        "    .line 632\n    invoke-static {v3}, Lcom/fgol/reborn/RebornDisplayAudio;->onPauseMenuChanged(Z)V\n\n    sget-object v0, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;\n\n    invoke-virtual {v0}, Lcom/fgol/game/GameLogic;->notifyEndGame()V",
        "GameScreen.controlExecuted end game -> onPauseMenuChanged(false) [P2-AUD-01]",
    )
    replace_exact(
        gs,
        "    .line 485\n    sget-object v1, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;\n\n    invoke-virtual {v1}, Lcom/fgol/game/FrontEnd;->reload()V\n\n    .line 486\n    return-void",
        "    .line 485\n    const/4 v1, 0x0\n\n    invoke-static {v1}, Lcom/fgol/reborn/RebornDisplayAudio;->onPauseMenuChanged(Z)V\n\n    sget-object v1, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;\n\n    invoke-virtual {v1}, Lcom/fgol/game/FrontEnd;->reload()V\n\n    .line 486\n    return-void",
        "GameScreen.close safety clear -> onPauseMenuChanged(false) [P2-AUD-01]",
    )
    replace_exact(
        gs,
        "    .line 327\n    sget-object v0, Lcom/fgol/game/GameScreen;->cellMissionInfo:Lcom/fgol/game/CellMissionInfo;\n\n    iget-object v0, v0, Lcom/fgol/game/CellMissionInfo;->clipRect:Lcom/fgol/lib/gfx/ClipRect;\n\n    const/16 v1, 0x8c\n\n    invoke-static {v1}, Lcom/fgol/game/GameScreen;->getScaledX(I)I\n\n    move-result v1\n\n    int-to-short v1, v1\n\n    iput-short v1, v0, Lcom/fgol/lib/gfx/ClipRect;->w:S",
        "    .line 327\n    sget-object v0, Lcom/fgol/game/GameScreen;->cellMissionInfo:Lcom/fgol/game/CellMissionInfo;\n\n    iget-object v0, v0, Lcom/fgol/game/CellMissionInfo;->clipRect:Lcom/fgol/lib/gfx/ClipRect;\n\n    const/16 v1, 0x8c\n\n    int-to-short v1, v1\n\n    iput-short v1, v0, Lcom/fgol/lib/gfx/ClipRect;->w:S",
        "GameScreen.showMissionInfo unscaled width 140 [P1-HUD-05]",
    )
    replace_exact(
        gs,
        "    .line 1175\n    sget-object v0, Lcom/fgol/game/GameScreen;->fontGame:Lcom/fgol/lib/gui/BitmapFont;\n\n    sget v1, Lcom/fgol/game/GameScreen;->displayWidth:I\n\n    div-int/lit8 v3, v1, 0x2\n\n    sget v1, Lcom/fgol/game/GameScreen;->displayHeight:I\n\n    div-int/lit8 v1, v1, 0x4",
        "    .line 1175\n    sget-object v0, Lcom/fgol/game/GameScreen;->fontGame:Lcom/fgol/lib/gui/BitmapFont;\n\n    sget v1, Lcom/fgol/game/GameScreen;->displayWidth:I\n\n    div-int/lit8 v3, v1, 0x2\n\n    invoke-static {}, Lcom/fgol/reborn/RebornDisplayAudio;->getSafeTop()I\n\n    move-result v1\n\n    add-int/lit8 v1, v1, 0x68",
        "GameScreen.addWorldTextMessageFixed base Y -> safeTop + 104 [P1-HUD-05]",
    )

    # 12. ScreenUpgrades.smali (atomic crystal saves + safe-area Row 1 margins/layout/open)
    su = os.path.join(SMALI, r"game\ScreenUpgrades.smali")
    replace_exact(
        su,
        "    .line 891\n    invoke-direct {p0}, Lcom/fgol/game/ScreenUpgrades;->onShipUnlockJazzStart()V",
        "    .line 891\n    invoke-direct {p0}, Lcom/fgol/game/ScreenUpgrades;->onShipUnlockJazzStart()V\n\n    invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V",
        "ScreenUpgrades.controlExecuted ship buy -> saveOptions",
    )
    replace_exact(
        su,
        "    .line 917\n    invoke-static {v1}, Lcom/fgol/game/ScreenUpgrades;->incUpgrade(I)V",
        "    .line 917\n    invoke-static {v1}, Lcom/fgol/game/ScreenUpgrades;->incUpgrade(I)V\n\n    invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V",
        "ScreenUpgrades.controlExecuted upgrade buy -> saveOptions",
    )
    replace_exact(
        su,
        "    .line 929\n    invoke-static {v1}, Lcom/fgol/game/ScreenUpgrades;->incPowerup(I)V",
        "    .line 929\n    invoke-static {v1}, Lcom/fgol/game/ScreenUpgrades;->incPowerup(I)V\n\n    invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V",
        "ScreenUpgrades.controlExecuted powerup buy -> saveOptions",
    )
    replace_exact(
        su,
        "    const v7, -0x50000001\n\n    iput v7, v6, Lcom/fgol/lib/gui/control/ScrollBar;->colBar:I\n\n    .line 643\n    return-void",
        "    const v7, -0x50000001\n\n    iput v7, v6, Lcom/fgol/lib/gui/control/ScrollBar;->colBar:I\n\n    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterScreenUpgradesLayout(Lcom/fgol/game/ScreenUpgrades;)V\n\n    .line 643\n    return-void",
        "ScreenUpgrades.layout end -> PlatformBridge.afterScreenUpgradesLayout",
    )
    replace_exact(
        su,
        "    .line 674\n    iget-object v0, p0, Lcom/fgol/game/ScreenUpgrades;->cellItems:Lcom/fgol/lib/gui/layout/CellLayout;\n\n    iget-object v0, v0, Lcom/fgol/lib/gui/layout/CellLayout;->clipRect:Lcom/fgol/lib/gfx/ClipRect;\n\n    iput-short v2, v0, Lcom/fgol/lib/gfx/ClipRect;->y0:S\n\n    .line 675\n    return-void",
        "    .line 674\n    iget-object v0, p0, Lcom/fgol/game/ScreenUpgrades;->cellItems:Lcom/fgol/lib/gui/layout/CellLayout;\n\n    iget-object v0, v0, Lcom/fgol/lib/gui/layout/CellLayout;->clipRect:Lcom/fgol/lib/gfx/ClipRect;\n\n    iput-short v2, v0, Lcom/fgol/lib/gfx/ClipRect;->y0:S\n\n    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterScreenUpgradesOpen(Lcom/fgol/game/ScreenUpgrades;)V\n\n    .line 675\n    return-void",
        "ScreenUpgrades.open -> PlatformBridge.afterScreenUpgradesOpen",
    )
    replace_exact(
        su,
        "    invoke-virtual {p1, v9, v4, v5, v6}, Lcom/fgol/platform/graphics/fgolGraphics;->fillRect(IIII)V\n\n    .line 770\n    const/4 v1, 0x0",
        "    invoke-virtual {p1, v9, v4, v5, v6}, Lcom/fgol/platform/graphics/fgolGraphics;->fillRect(IIII)V\n\n    invoke-static {p1, p0}, Lcom/fgol/game/PlatformBridge;->paintScreenUpgradesRow1Margins(Lcom/fgol/platform/graphics/fgolGraphics;Lcom/fgol/game/ScreenUpgrades;)V\n\n    .line 770\n    const/4 v1, 0x0",
        "ScreenUpgrades.paint -> PlatformBridge.paintScreenUpgradesRow1Margins",
    )

    # 13. GameOverScreen.smali
    gos = os.path.join(SMALI, r"game\GameOverScreen.smali")
    replace_method(
        gos,
        ".method private drawBackground(Lcom/fgol/platform/graphics/fgolGraphics;)V",
        """.method private drawBackground(Lcom/fgol/platform/graphics/fgolGraphics;)V
    .locals 0
    .param p1, "g"    # Lcom/fgol/platform/graphics/fgolGraphics;

    .prologue
    invoke-static {p1}, Lcom/fgol/game/PlatformBridge;->drawGameOverBackground(Lcom/fgol/platform/graphics/fgolGraphics;)V

    return-void
.end method""",
        "GameOverScreen.drawBackground -> PlatformBridge.drawGameOverBackground",
    )
    replace_method(
        gos,
        ".method public layout()V",
        """.method public layout()V
    .locals 0

    .prologue
    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->beforeGameOverLayout(Lcom/fgol/game/GameOverScreen;)V

    invoke-super {p0}, Lcom/fgol/lib/gui/layout/CellLayout;->layout()V

    return-void
.end method""",
        "GameOverScreen.layout -> PlatformBridge.beforeGameOverLayout",
    )
    replace_exact(
        gos,
        "    .line 247\n    :cond_4\n    invoke-virtual {p0}, Lcom/fgol/game/GameOverScreen;->layout()V",
        "    .line 247\n    :cond_4\n    invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V\n\n    invoke-virtual {p0}, Lcom/fgol/game/GameOverScreen;->layout()V",
        "GameOverScreen.open -> immediate saveOptions",
    )

    # 14. MapScreen.smali
    ms = os.path.join(SMALI, r"game\MapScreen.smali")
    replace_exact(
        ms,
        "    .line 215\n    sget-object v3, Lcom/fgol/game/MapScreen;->startPointLocked:[Z\n\n    sget v4, Lcom/fgol/game/MapScreen;->startPointId:I\n\n    aput-boolean v9, v3, v4\n\n    .line 216\n    invoke-virtual {p0}, Lcom/fgol/game/MapScreen;->layout()V",
        "    .line 215\n    sget-object v3, Lcom/fgol/game/MapScreen;->startPointLocked:[Z\n\n    sget v4, Lcom/fgol/game/MapScreen;->startPointId:I\n\n    aput-boolean v9, v3, v4\n\n    invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V\n\n    .line 216\n    invoke-virtual {p0}, Lcom/fgol/game/MapScreen;->layout()V",
        "MapScreen.controlExecuted sector unlock -> saveOptions",
    )
    replace_exact(
        ms,
        "    iput-short v4, v3, Lcom/fgol/lib/gfx/ClipRect;->y0:S\n\n    .line 129\n    return-void",
        "    iput-short v4, v3, Lcom/fgol/lib/gfx/ClipRect;->y0:S\n\n    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterMapScreenLayout(Lcom/fgol/game/MapScreen;)V\n\n    .line 129\n    return-void",
        "MapScreen.layout -> PlatformBridge.afterMapScreenLayout",
    )
    replace_exact(
        ms,
        "    iget-object v1, p0, Lcom/fgol/game/MapScreen;->fp_pos:[I\n\n    const/4 v3, 0x0\n\n    aget v1, v1, v3\n\n    shr-int/lit8 v1, v1, 0x10\n\n    add-int v3, v10, v1\n\n    iget-object v1, p0, Lcom/fgol/game/MapScreen;->fp_pos:[I\n\n    const/4 v4, 0x1\n\n    aget v1, v1, v4\n\n    shr-int/lit8 v1, v1, 0x10\n\n    add-int v4, v11, v1",
        "    iget-object v1, p0, Lcom/fgol/game/MapScreen;->fp_pos:[I\n\n    const/4 v3, 0x0\n\n    aget v1, v1, v3\n\n    shr-int/lit8 v1, v1, 0x10\n\n    invoke-static {v1}, Lcom/fgol/game/PlatformBridge;->mapPointToScreenX(I)I\n\n    move-result v3\n\n    iget-object v1, p0, Lcom/fgol/game/MapScreen;->fp_pos:[I\n\n    const/4 v4, 0x1\n\n    aget v1, v1, v4\n\n    shr-int/lit8 v1, v1, 0x10\n\n    invoke-static {v1}, Lcom/fgol/game/PlatformBridge;->mapPointToScreenY(I)I\n\n    move-result v4",
        "MapScreen.paint reticule widescreen mapping",
    )

    # 15. TipScreen.smali
    ts = os.path.join(SMALI, r"game\TipScreen.smali")
    replace_exact(
        ts,
        "    iget-object v1, p0, Lcom/fgol/game/TipScreen;->clipRect:Lcom/fgol/lib/gfx/ClipRect;\n\n    iget-short v1, v1, Lcom/fgol/lib/gfx/ClipRect;->h:S\n\n    iput-short v1, v0, Lcom/fgol/lib/gfx/ClipRect;->y0:S\n\n    .line 98\n    return-void",
        "    iget-object v1, p0, Lcom/fgol/game/TipScreen;->clipRect:Lcom/fgol/lib/gfx/ClipRect;\n\n    iget-short v1, v1, Lcom/fgol/lib/gfx/ClipRect;->h:S\n\n    iput-short v1, v0, Lcom/fgol/lib/gfx/ClipRect;->y0:S\n\n    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterTipScreenOpen(Lcom/fgol/game/TipScreen;)V\n\n    .line 98\n    return-void",
        "TipScreen.open -> PlatformBridge.afterTipScreenOpen",
    )

    # 16. ExtraLifeScreen.smali (saveOptions + double-tap/bounds guard + dead screenIAP removal [P0-06])
    els = os.path.join(SMALI, r"game\ExtraLifeScreen.smali")
    replace_exact(
        els,
        '    const-string v3, "Not enough crystals!\\nGet more crystals?"',
        '    const-string v3, "NOT ENOUGH CRYSTALS!\\nEARN CRYSTALS IN BATTLE."',
        "ExtraLifeScreen.<init> remove dead IAP prompt [P0-06]",
    )
    replace_exact(
        els,
        """    .line 153
    invoke-static {}, Lcom/fgol/game/FrontEnd;->clearTasks()V

    .line 154
    sget-object v2, Lcom/fgol/game/ExtraLifeScreen;->saveMeCosts:[I

    iget v3, p0, Lcom/fgol/game/ExtraLifeScreen;->numSaveMes:I

    aget v1, v2, v3""",
        """    if-eqz v0, :cond_saveme_abort

    iget v2, v0, Lcom/fgol/game/GameLogic;->gameState:I

    const/4 v3, 0x2

    if-ne v2, v3, :cond_saveme_not_live

    return-void

    :cond_saveme_not_live
    sget-object v2, Lcom/fgol/game/ExtraLifeScreen;->saveMeCosts:[I

    iget v3, p0, Lcom/fgol/game/ExtraLifeScreen;->numSaveMes:I

    if-ltz v3, :cond_saveme_abort

    array-length v1, v2

    if-lt v3, v1, :cond_saveme_ok

    :cond_saveme_abort
    invoke-static {}, Lcom/fgol/game/GameScreen;->popExtraLifeDialog()V

    return-void

    :cond_saveme_ok
    .line 153
    invoke-static {}, Lcom/fgol/game/FrontEnd;->clearTasks()V

    .line 154
    aget v1, v2, v3""",
        "ExtraLifeScreen.controlExecuted gameState==2 + bounds guard [P0-06]",
    )
    replace_exact(
        els,
        """    .line 175
    sget-object v2, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    invoke-virtual {v2}, Lcom/fgol/game/FrontEnd;->popDialog()V

    .line 176
    sget-object v2, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    sget-object v3, Lcom/fgol/game/FrontEnd;->screenIAP:Lcom/fgol/game/IAPScreen;

    invoke-virtual {v2, v3, v5}, Lcom/fgol/game/FrontEnd;->pushScreen(Lcom/fgol/lib/gui/layout/ScreenLayout;Z)V

    .line 177
    iput-boolean v5, p0, Lcom/fgol/game/ExtraLifeScreen;->autoDetectOnOpen:Z""",
        """    .line 175
    sget-object v2, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    invoke-virtual {v2}, Lcom/fgol/game/FrontEnd;->popDialog()V

    invoke-static {}, Lcom/fgol/game/GameScreen;->popExtraLifeDialog()V""",
        "ExtraLifeScreen.controlExecuted remove dead screenIAP push [P0-06]",
    )
    replace_exact(
        els,
        """    .line 94
    iput-boolean v4, p0, Lcom/fgol/game/ExtraLifeScreen;->autoDetectOnOpen:Z

    .line 95
    sget-object v2, Lcom/fgol/game/ExtraLifeScreen;->saveMeCosts:[I

    iget v3, p0, Lcom/fgol/game/ExtraLifeScreen;->numSaveMes:I

    aget v1, v2, v3""",
        """    .line 94
    iput-boolean v4, p0, Lcom/fgol/game/ExtraLifeScreen;->autoDetectOnOpen:Z

    .line 95
    sget-object v2, Lcom/fgol/game/ExtraLifeScreen;->saveMeCosts:[I

    iget v3, p0, Lcom/fgol/game/ExtraLifeScreen;->numSaveMes:I

    if-ltz v3, :cond_open_oob

    array-length v1, v2

    if-lt v3, v1, :cond_open_ok

    :cond_open_oob
    invoke-static {}, Lcom/fgol/game/GameScreen;->popExtraLifeDialog()V

    goto :goto_0

    :cond_open_ok
    aget v1, v2, v3""",
        "ExtraLifeScreen.open saveMeCosts bounds guard [P0-06]",
    )
    replace_exact(
        els,
        "    .line 159\n    sget v2, Lcom/fgol/game/FrontEnd;->totalCrystals:I\n\n    sub-int/2addr v2, v1\n\n    sput v2, Lcom/fgol/game/FrontEnd;->totalCrystals:I",
        "    .line 159\n    sget v2, Lcom/fgol/game/FrontEnd;->totalCrystals:I\n\n    sub-int/2addr v2, v1\n\n    sput v2, Lcom/fgol/game/FrontEnd;->totalCrystals:I\n\n    invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V",
        "ExtraLifeScreen.controlExecuted -> immediate saveOptions",
    )
    replace_exact(
        els,
        "    .line 100\n    sget v2, Lcom/fgol/game/FrontEnd;->totalCrystals:I\n\n    sub-int/2addr v2, v1\n\n    sput v2, Lcom/fgol/game/FrontEnd;->totalCrystals:I",
        "    .line 100\n    sget v2, Lcom/fgol/game/FrontEnd;->totalCrystals:I\n\n    sub-int/2addr v2, v1\n\n    sput v2, Lcom/fgol/game/FrontEnd;->totalCrystals:I\n\n    invoke-static {}, Lcom/fgol/game/GameApp;->saveOptions()V",
        "ExtraLifeScreen.open -> immediate saveOptions",
    )

    # 17. OptionsScreen.smali -> Superseded by Campaign v3 Patches 6A/6B/6C (LIVE-BUG-4) in patch_campaign_hooks()


def patch_ship_hooks():
    """6-Ship Archetypes, ART-safe <clinit> builders, Custom Ship #6 & Balanced Modules (@ship-mechanics-dev)."""
    print("\n=== [STEP 4C] 6-Ship Archetypes & Balanced Tactical Module Hooks ===")
    global patch_count

    # 1. ShipStats.smali (ART-safe <clinit> 6-ship + Level 9 tables + 340 HP max)
    ss = os.path.join(SMALI, r"game\ShipStats.smali")
    replace_exact(
        ss,
        "    sput-object v0, Lcom/fgol/game/ShipStats;->cMagnetLevels:[I\n\n    return-void",
        """    sput-object v0, Lcom/fgol/game/ShipStats;->cMagnetLevels:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipData()[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ShipStats;->cShipData:[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipAnimSetData()[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ShipStats;->cShipAnimSetData:[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildSpeedLevels()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ShipStats;->cSpeedLevels:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShieldLevels()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ShipStats;->cShieldLevels:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildMagnetLevels()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ShipStats;->cMagnetLevels:[I

    return-void""",
        "ShipStats.<clinit> -> 6-ship + Level 9 arrays",
    )
    replace_method(
        ss,
        ".method public static getMaxPossibleShipHealth()I",
        """.method public static getMaxPossibleShipHealth()I
    .locals 1

    .prologue
    invoke-static {}, Lcom/fgol/game/ShipBridge;->getMaxPossibleShipHealth()I

    move-result v0

    return v0
.end method""",
        "ShipStats.getMaxPossibleShipHealth -> ShipBridge (458 HP)",
    )
    replace_exact(
        ss,
        """    .line 155
    aget v2, v1, v6

    shl-int/lit8 v2, v2, 0x10

    iput v2, p0, Lcom/fgol/game/ShipStats;->fpMaxHealth:I

    .line 156
    sget-object v2, Lcom/fgol/game/ShipStats;->cSpeedLevels:[I""",
        """    .line 155
    aget v2, v1, v6

    invoke-static {v3}, Lcom/fgol/game/ShipBridge;->getBonusMaxHpForShip(I)I

    move-result v3

    add-int/2addr v2, v3

    shl-int/lit8 v2, v2, 0x10

    iput v2, p0, Lcom/fgol/game/ShipStats;->fpMaxHealth:I

    .line 156
    sget-object v2, Lcom/fgol/game/ShipStats;->cSpeedLevels:[I""",
        "ShipStats.updateStats -> ShipBridge.getBonusMaxHpForShip (+22 HP/Shield pip v5)",
    )
    replace_exact(
        ss,
        """    .line 91
    :array_c
    .array-data 4
        0x28
        0x2f
        0x36
        0x3d
        0x44
        0x4c
        0x54
        0x5c
        0x64
    .end array-data""",
        """    .line 91
    :array_c
    .array-data 4
        0x41
        0x46
        0x4b
        0x50
        0x55
        0x5a
        0x5e
        0x61
        0x64
    .end array-data""",
        "ShipStats.cCrystalLevels world crystal drop bump 65..100% [V6-5]",
    )

    # 1c. MissileWeapon.smali (ART-safe <clinit> 6-ship cNumMissiles — prevents AIOOBE on Ship #6 SOLARIS-0)
    mw = os.path.join(SMALI, r"game\MissileWeapon.smali")
    replace_exact(
        mw,
        "    sput-object v0, Lcom/fgol/game/MissileWeapon;->cNumMissiles:[I\n\n    return-void",
        """    sput-object v0, Lcom/fgol/game/MissileWeapon;->cNumMissiles:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildNumMissiles()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/MissileWeapon;->cNumMissiles:[I

    return-void""",
        "MissileWeapon.<clinit> -> 6-ship cNumMissiles [Ship #6 AIOOBE fix]",
    )

    # 2. ScreenUpgrades.smali (100% ship-owned per #85)
    su = os.path.join(SMALI, r"game\ScreenUpgrades.smali")

    # 2a. <clinit> 6-ship arrays + Reborn economy tables
    replace_exact(
        su,
        "    .line 644\n    const/4 v0, -0x1\n\n    sput v0, Lcom/fgol/game/ScreenUpgrades;->last_ship:I\n\n    return-void",
        """    .line 644
    const/4 v0, -0x1

    sput v0, Lcom/fgol/game/ScreenUpgrades;->last_ship:I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipUnlocked()[Z

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->shipUnlocked:[Z

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildWeaponUnlocked()[Z

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->weaponUnlocked:[Z

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipUpgrades()[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->shipUpgrades:[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildMaxShipAmmo()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cMaxShipAmmo:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildMaxEnergy()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cMaxEnergy:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildMinUpgrades()[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cMinUpgrades:[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildMaxUpgrades()[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cMaxUpgrades:[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipCosts()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cShipCosts:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildWeaponCosts()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cWeaponCosts:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildPowerupCosts()[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cPowerupCosts:[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildUpgradeCosts()[[[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cUpgradeCosts:[[[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipIcons()[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strShipIcons:[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildWeaponNames()[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strWeaponNames:[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipNames()[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strShipNames:[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildShipDescriptions()[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strShipDescritions:[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildSectionTitles()[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strTitles:[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildMaxPowerups()[I

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->cMaxPowerups:[I

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildItemIcons()[[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strItemIcons:[[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildPowerupNames()[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strPowerupNames:[Ljava/lang/String;

    invoke-static {}, Lcom/fgol/game/ShipBridge;->buildItemDescs()[[Ljava/lang/String;

    move-result-object v0

    sput-object v0, Lcom/fgol/game/ScreenUpgrades;->strItemDescs:[[Ljava/lang/String;

    return-void""",
        "ScreenUpgrades.<clinit> -> 6-ship + Reborn v5 economy + REACTOR CORE arrays",
    )

    # 2b. <init> 6-ship tabs + afterUpgradesInit
    replace_exact(
        su,
        "    .line 196\n    const/4 v0, 0x5\n\n    new-array v0, v0, [Lcom/fgol/lib/gui/control/GuiControl;\n\n    iput-object v0, p0, Lcom/fgol/game/ScreenUpgrades;->ctrlShips:[Lcom/fgol/lib/gui/control/GuiControl;\n\n    .line 197\n    const/4 v0, 0x5\n\n    new-array v0, v0, [Lcom/fgol/game/MenuImage;\n\n    iput-object v0, p0, Lcom/fgol/game/ScreenUpgrades;->ctrlShipsImg:[Lcom/fgol/game/MenuImage;",
        "    .line 196\n    const/4 v0, 0x6\n\n    new-array v0, v0, [Lcom/fgol/lib/gui/control/GuiControl;\n\n    iput-object v0, p0, Lcom/fgol/game/ScreenUpgrades;->ctrlShips:[Lcom/fgol/lib/gui/control/GuiControl;\n\n    .line 197\n    const/4 v0, 0x6\n\n    new-array v0, v0, [Lcom/fgol/game/MenuImage;\n\n    iput-object v0, p0, Lcom/fgol/game/ScreenUpgrades;->ctrlShipsImg:[Lcom/fgol/game/MenuImage;",
        "ScreenUpgrades.<init> ctrlShips/ctrlShipsImg[6]",
    )
    replace_exact(
        su,
        "    .line 305\n    const/4 v0, 0x1\n\n    const/4 v1, 0x5\n\n    const/4 v3, 0x2\n\n    invoke-virtual {p0, v0, v1, v3}, Lcom/fgol/game/ScreenUpgrades;->setRow(III)V",
        "    .line 305\n    const/4 v0, 0x1\n\n    const/4 v1, 0x6\n\n    const/4 v3, 0x2\n\n    invoke-virtual {p0, v0, v1, v3}, Lcom/fgol/game/ScreenUpgrades;->setRow(III)V",
        "ScreenUpgrades.<init> setRow(1, 6, 2)",
    )
    replace_exact(
        su,
        "    .line 507\n    iget-object v0, p0, Lcom/fgol/game/ScreenUpgrades;->cellItems:Lcom/fgol/lib/gui/layout/CellLayout;\n\n    invoke-virtual {v0}, Lcom/fgol/lib/gui/layout/CellLayout;->layout()V\n\n    .line 508\n    return-void",
        "    .line 507\n    iget-object v0, p0, Lcom/fgol/game/ScreenUpgrades;->cellItems:Lcom/fgol/lib/gui/layout/CellLayout;\n\n    invoke-virtual {v0}, Lcom/fgol/lib/gui/layout/CellLayout;->layout()V\n\n    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->afterUpgradesInit(Lcom/fgol/game/ScreenUpgrades;)V\n\n    .line 508\n    return-void",
        "ScreenUpgrades.<init> -> ShipBridge.afterUpgradesInit",
    )

    # 2c. open() -> ShipBridge.onUpgradesOpen
    replace_exact(
        su,
        "    .line 671\n    :goto_1\n    sget v0, Lcom/fgol/game/ScreenUpgrades;->ship:I",
        "    .line 671\n    :goto_1\n    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->onUpgradesOpen(Lcom/fgol/game/ScreenUpgrades;)V\n\n    sget v0, Lcom/fgol/game/ScreenUpgrades;->ship:I",
        "ScreenUpgrades.open -> ShipBridge.onUpgradesOpen",
    )

    # 2d. layout() start + weapon row replacement + dead branch cleanup + end
    replace_exact(
        su,
        ".method public layout()V\n    .locals 13\n\n    .prologue\n    .line 512",
        ".method public layout()V\n    .locals 13\n\n    .prologue\n    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->onUpgradesLayoutStart(Lcom/fgol/game/ScreenUpgrades;)V\n\n    .line 512",
        "ScreenUpgrades.layout start -> ShipBridge.onUpgradesLayoutStart",
    )
    txt = read_text(su).replace("\r\n", "\n")
    w_start_marker = "    sget v6, Lcom/fgol/game/ScreenUpgrades;->eSectionWeapons:I\n\n    if-ne v4, v6, :cond_19\n\n    .line 583"
    w_end_marker = "\n    .line 561\n    :goto_12"
    i1 = txt.find(w_start_marker)
    assert i1 != -1 and txt.find(w_start_marker, i1 + 1) == -1, "ScreenUpgrades weapon block start mismatch"
    i2 = txt.find(w_end_marker, i1)
    assert i2 != -1, "ScreenUpgrades weapon block end mismatch"
    new_weapon_block = """    sget v6, Lcom/fgol/game/ScreenUpgrades;->eSectionWeapons:I

    if-ne v4, v6, :cond_19

    invoke-static {p0, v4, v5}, Lcom/fgol/game/ShipBridge;->layoutWeaponRow(Lcom/fgol/game/ScreenUpgrades;II)V

    goto :goto_12"""
    txt = txt[:i1] + new_weapon_block + txt[i2:]

    d_start_marker = "\n    .line 589\n    :cond_13\n"
    d_end_marker = "\n    .line 613\n    :cond_19\n"
    j1 = txt.find(d_start_marker)
    assert j1 != -1 and txt.find(d_start_marker, j1 + 1) == -1, "ScreenUpgrades :cond_13 start mismatch"
    j2 = txt.find(d_end_marker, j1)
    assert j2 != -1, "ScreenUpgrades :cond_19 end mismatch"
    txt = txt[:j1] + txt[j2:]
    write_text(su, txt)
    patch_count += 1
    print("  [OK] ScreenUpgrades.layout weapon row -> ShipBridge.layoutWeaponRow (dead branches cleaned)")

    replace_exact(
        su,
        "    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterScreenUpgradesLayout(Lcom/fgol/game/ScreenUpgrades;)V\n\n    .line 643\n    return-void",
        "    invoke-static {p0}, Lcom/fgol/game/PlatformBridge;->afterScreenUpgradesLayout(Lcom/fgol/game/ScreenUpgrades;)V\n\n    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->styleShip6HangarLayout(Lcom/fgol/game/ScreenUpgrades;)V\n\n    .line 643\n    return-void",
        "ScreenUpgrades.layout end -> ShipBridge.styleShip6HangarLayout",
    )

    # 2e. setShipActive() -> styleShip6HangarLayout
    replace_exact(
        su,
        "    .line 1069\n    iget-object v0, p0, Lcom/fgol/game/ScreenUpgrades;->iconShip:Lcom/fgol/game/MovingIconImage;\n\n    const/4 v1, -0x1\n\n    iput v1, v0, Lcom/fgol/game/MovingIconImage;->colour:I\n\n    .line 1070\n    return-void",
        "    .line 1069\n    iget-object v0, p0, Lcom/fgol/game/ScreenUpgrades;->iconShip:Lcom/fgol/game/MovingIconImage;\n\n    const/4 v1, -0x1\n\n    iput v1, v0, Lcom/fgol/game/MovingIconImage;->colour:I\n\n    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->styleShip6HangarLayout(Lcom/fgol/game/ScreenUpgrades;)V\n\n    .line 1070\n    return-void",
        "ScreenUpgrades.setShipActive -> ShipBridge.styleShip6HangarLayout",
    )

    # 2f. paint() -> 6-tab highlight loop + Ship #6 HD preview + Ship #6 HD tab
    replace_exact(
        su,
        "    .line 770\n    const/4 v1, 0x0\n\n    .local v1, \"i\":I\n    :goto_0\n    const/4 v4, 0x5",
        "    .line 770\n    const/4 v1, 0x0\n\n    .local v1, \"i\":I\n    :goto_0\n    const/4 v4, 0x6",
        "ScreenUpgrades.paint 6-ship tab highlight loop",
    )
    replace_exact(
        su,
        "    .line 802\n    iget-object v4, p0, Lcom/fgol/game/ScreenUpgrades;->cellItems:Lcom/fgol/lib/gui/layout/CellLayout;\n\n    invoke-virtual {v4, p1}, Lcom/fgol/lib/gui/layout/CellLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V",
        "    .line 802\n    iget-object v4, p0, Lcom/fgol/game/ScreenUpgrades;->cellItems:Lcom/fgol/lib/gui/layout/CellLayout;\n\n    invoke-virtual {v4, p1}, Lcom/fgol/lib/gui/layout/CellLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    invoke-static {p0, p1}, Lcom/fgol/game/ShipBridge;->paintShip6HangarPreview(Lcom/fgol/game/ScreenUpgrades;Lcom/fgol/platform/graphics/fgolGraphics;)V",
        "ScreenUpgrades.paint -> ShipBridge.paintShip6HangarPreview",
    )
    replace_exact(
        su,
        "    .line 821\n    invoke-super {p0, p1}, Lcom/fgol/lib/gui/layout/CellLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 822\n    return-void",
        "    .line 821\n    invoke-super {p0, p1}, Lcom/fgol/lib/gui/layout/CellLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    invoke-static {p0, p1}, Lcom/fgol/game/ShipBridge;->paintShip6HangarTab(Lcom/fgol/game/ScreenUpgrades;Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 822\n    return-void",
        "ScreenUpgrades.paint -> ShipBridge.paintShip6HangarTab",
    )

    # 2g. controlExecuted() -> ship < 5 bound + interceptUpgradesControl + remove dead IAP + weapon/ammo buy
    replace_exact(
        su,
        ".method public controlExecuted(Lcom/fgol/lib/gui/layout/ScreenLayout;Lcom/fgol/lib/gui/control/GuiControl;)V\n    .locals 11\n    .param p1, \"container\"    # Lcom/fgol/lib/gui/layout/ScreenLayout;\n    .param p2, \"control\"    # Lcom/fgol/lib/gui/control/GuiControl;\n\n    .prologue\n    const/4 v10, 0x4",
        ".method public controlExecuted(Lcom/fgol/lib/gui/layout/ScreenLayout;Lcom/fgol/lib/gui/control/GuiControl;)V\n    .locals 11\n    .param p1, \"container\"    # Lcom/fgol/lib/gui/layout/ScreenLayout;\n    .param p2, \"control\"    # Lcom/fgol/lib/gui/control/GuiControl;\n\n    .prologue\n    const/4 v10, 0x5",
        "ScreenUpgrades.controlExecuted ship < 5 bound",
    )
    replace_exact(
        su,
        "    const/16 v4, 0x64\n\n    invoke-static {v8, v8, v4, v8}, Lcom/fgol/platform/system/SoundBank;->sfxPlay(IZII)V\n\n    .line 828",
        """    const/16 v4, 0x64

    invoke-static {v8, v8, v4, v8}, Lcom/fgol/platform/system/SoundBank;->sfxPlay(IZII)V

    invoke-static {p0, p2}, Lcom/fgol/game/ShipBridge;->interceptUpgradesControl(Lcom/fgol/game/ScreenUpgrades;Lcom/fgol/lib/gui/control/GuiControl;)Z

    move-result v4

    if-eqz v4, :cond_reborn_ctrl_continue

    return-void

    :cond_reborn_ctrl_continue
    .line 828""",
        "ScreenUpgrades.controlExecuted -> ShipBridge.interceptUpgradesControl",
    )
    replace_exact(
        su,
        "    .line 863\n    sget-object v4, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;\n\n    invoke-virtual {v4}, Lcom/fgol/game/FrontEnd;->popDialog()V\n\n    .line 864\n    sget-object v4, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;\n\n    sget-object v5, Lcom/fgol/game/FrontEnd;->screenIAP:Lcom/fgol/game/IAPScreen;\n\n    invoke-virtual {v4, v5, v9}, Lcom/fgol/game/FrontEnd;->pushScreen(Lcom/fgol/lib/gui/layout/ScreenLayout;Z)V\n\n    goto/16 :goto_0",
        "    .line 863\n    sget-object v4, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;\n\n    invoke-virtual {v4}, Lcom/fgol/game/FrontEnd;->popDialog()V\n\n    goto/16 :goto_0",
        "ScreenUpgrades.controlExecuted remove dead screenIAP fallback",
    )
    txt = read_text(su).replace("\r\n", "\n")
    c_start = "    .line 938\n    :cond_17\n    sget v4, Lcom/fgol/game/ScreenUpgrades;->eSectionWeapons:I"
    c_end = "\n    .line 910\n    :cond_1c\n"
    k1 = txt.find(c_start)
    assert k1 != -1 and txt.find(c_start, k1 + 1) == -1, "ScreenUpgrades :cond_17 start mismatch"
    k2 = txt.find(c_end, k1)
    assert k2 != -1, "ScreenUpgrades :cond_1c end mismatch"
    new_c17 = """    .line 938
    :cond_17
    sget v4, Lcom/fgol/game/ScreenUpgrades;->eSectionWeapons:I

    if-ne v0, v4, :cond_10

    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->handleWeaponOrAmmoPurchase(Lcom/fgol/game/ScreenUpgrades;)V

    goto/16 :goto_7"""
    txt = txt[:k1] + new_c17 + txt[k2:]
    write_text(su, txt)
    patch_count += 1
    print("  [OK] ScreenUpgrades.controlExecuted :cond_17 -> ShipBridge.handleWeaponOrAmmoPurchase")

    # 2h-2j. loadData, loadWeaponData, resetData
    replace_method(
        su,
        ".method public static loadData(Ljava/io/DataInputStream;)V",
        """.method public static loadData(Ljava/io/DataInputStream;)V
    .locals 2
    .param p0, "inputStream"    # Ljava/io/DataInputStream;
    .annotation system Ldalvik/annotation/Throws;
        value = {
            Ljava/io/IOException;
        }
    .end annotation

    .prologue
    sget-object v0, Lcom/fgol/game/ScreenUpgrades;->shipUpgrades:[[I

    sget-object v1, Lcom/fgol/game/ScreenUpgrades;->shipPowerups:[I

    invoke-static {p0, v0, v1}, Lcom/fgol/game/ShipBridge;->loadDataSafe(Ljava/io/DataInputStream;[[I[I)V

    return-void
.end method""",
        "ScreenUpgrades.loadData -> ShipBridge.loadDataSafe",
    )
    replace_method(
        su,
        ".method public static loadWeaponData(Ljava/io/DataInputStream;)V",
        """.method public static loadWeaponData(Ljava/io/DataInputStream;)V
    .locals 1
    .param p0, "inputStream"    # Ljava/io/DataInputStream;
    .annotation system Ldalvik/annotation/Throws;
        value = {
            Ljava/io/IOException;
        }
    .end annotation

    .prologue
    invoke-static {p0}, Lcom/fgol/game/ShipBridge;->loadWeaponDataSafe(Ljava/io/DataInputStream;)I

    move-result v0

    sput v0, Lcom/fgol/game/ScreenUpgrades;->shipAmmo:I

    return-void
.end method""",
        "ScreenUpgrades.loadWeaponData -> ShipBridge.loadWeaponDataSafe",
    )
    replace_exact(
        su,
        "    .line 1167\n    :cond_7\n    sput v4, Lcom/fgol/game/ScreenUpgrades;->shipAmmo:I\n\n    .line 1168\n    return-void",
        "    .line 1167\n    :cond_7\n    sput v4, Lcom/fgol/game/ScreenUpgrades;->shipAmmo:I\n\n    invoke-static {}, Lcom/fgol/game/ShipBridge;->onResetData()V\n\n    .line 1168\n    return-void",
        "ScreenUpgrades.resetData -> ShipBridge.onResetData",
    )
    replace_exact(
        su,
        "    .line 681\n    sget v0, Lcom/fgol/game/ScreenUpgrades;->last_ship:I\n\n    sput v0, Lcom/fgol/game/ScreenUpgrades;->ship:I\n\n    .line 683\n    :cond_0\n    sget-object v0, Lcom/fgol/game/ScreenUpgrades;->effects:Lcom/fgol/game/Effects;",
        "    .line 681\n    sget v0, Lcom/fgol/game/ScreenUpgrades;->last_ship:I\n\n    sput v0, Lcom/fgol/game/ScreenUpgrades;->ship:I\n\n    .line 683\n    :cond_0\n    invoke-static {}, Lcom/fgol/game/ShipBridge;->syncScreenAmmoToActiveShip()V\n\n    sget-object v0, Lcom/fgol/game/ScreenUpgrades;->effects:Lcom/fgol/game/Effects;",
        "ScreenUpgrades.close -> ShipBridge.syncScreenAmmoToActiveShip [P0-02]",
    )
    replace_exact(
        su,
        '    const-string v6, "Unlocked"\n\n    invoke-static {v4, v5, v6}, Lcom/fgol/platform/system/Host;->flurryLog(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V\n\n    .line 855\n    invoke-direct {p0}, Lcom/fgol/game/ScreenUpgrades;->setShipActive()V\n\n    goto :goto_2',
        '    const-string v6, "Unlocked"\n\n    invoke-static {v4, v5, v6}, Lcom/fgol/platform/system/Host;->flurryLog(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V\n\n    .line 855\n    invoke-direct {p0}, Lcom/fgol/game/ScreenUpgrades;->setShipActive()V\n\n    sget v4, Lcom/fgol/game/ScreenUpgrades;->ship:I\n\n    sput v4, Lcom/fgol/game/ScreenUpgrades;->last_ship:I\n\n    invoke-static {}, Lcom/fgol/game/ShipBridge;->syncScreenAmmoToActiveShip()V\n\n    goto :goto_2',
        "ScreenUpgrades.controlExecuted unlocked tab -> last_ship + syncScreenAmmoToActiveShip [P0-02/P2-04]",
    )
    replace_exact(
        su,
        "    .line 889\n    sget-object v4, Lcom/fgol/game/ScreenUpgrades;->shipUnlocked:[Z\n\n    sget v5, Lcom/fgol/game/ScreenUpgrades;->ship:I\n\n    aput-boolean v9, v4, v5\n\n    .line 890\n    sget v4, Lcom/fgol/game/FrontEnd;->totalCrystals:I",
        "    .line 889\n    sget-object v4, Lcom/fgol/game/ScreenUpgrades;->shipUnlocked:[Z\n\n    sget v5, Lcom/fgol/game/ScreenUpgrades;->ship:I\n\n    aput-boolean v9, v4, v5\n\n    sput v5, Lcom/fgol/game/ScreenUpgrades;->last_ship:I\n\n    invoke-static {}, Lcom/fgol/game/ShipBridge;->syncScreenAmmoToActiveShip()V\n\n    .line 890\n    sget v4, Lcom/fgol/game/FrontEnd;->totalCrystals:I",
        "ScreenUpgrades.controlExecuted ship buy -> last_ship + syncScreenAmmoToActiveShip [P0-02/P2-04]",
    )

    # 3. ObjPlayer.smali (archetype physics, passives & custom HD Ship #6 flight art)
    op = os.path.join(SMALI, r"game\ObjPlayer.smali")
    replace_exact(
        op,
        """    .line 386
    sget v0, Lcom/fgol/game/ScreenUpgrades;->ship:I

    packed-switch v0, :pswitch_data_0

    .line 402
    :cond_2
    :goto_1
    return-void

    .line 395
    :pswitch_0
    sget-object v0, Lcom/fgol/game/ScreenUpgrades;->weaponUnlocked:[Z

    const/4 v1, 0x0

    aget-boolean v0, v0, v1

    if-eqz v0, :cond_2

    .line 397
    new-instance v0, Lcom/fgol/game/MissileWeapon;

    invoke-direct {v0}, Lcom/fgol/game/MissileWeapon;-><init>()V

    iput-object v0, p0, Lcom/fgol/game/ObjPlayer;->weapon:Lcom/fgol/game/Weapon;

    goto :goto_1

    .line 386
    nop

    :pswitch_data_0
    .packed-switch 0x0
        :pswitch_0
        :pswitch_0
        :pswitch_0
        :pswitch_0
        :pswitch_0
    .end packed-switch
.end method""",
        """    .line 386
    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->attachToPlayer(Lcom/fgol/game/ObjPlayer;)V

    .line 402
    return-void
.end method""",
        "ObjPlayer.initNewObj -> RebornShipSystems.attachToPlayer",
    )
    replace_exact(
        op,
        """    .line 439
    iput v2, v12, Lcom/fgol/game/AnimSprite;->fpScale:I

    .line 440
    const/4 v14, -0x1

    iput v14, v12, Lcom/fgol/game/AnimSprite;->tintColor:I

    .line 441
    const/4 v14, 0x0

    iput v14, v12, Lcom/fgol/game/AnimSprite;->blendMode:I""",
        """    .line 439
    iput v2, v12, Lcom/fgol/game/AnimSprite;->fpScale:I

    .line 440
    invoke-static {}, Lcom/fgol/game/ShipBridge;->getChainLinkTint()I

    move-result v14

    iput v14, v12, Lcom/fgol/game/AnimSprite;->tintColor:I

    .line 441
    const/4 v14, 0x0

    iput v14, v12, Lcom/fgol/game/AnimSprite;->blendMode:I""",
        "ObjPlayer.paint -> ShipBridge.getChainLinkTint (SOLARIS-0 gold chain v3)",
    )
    replace_exact(
        op,
        """    .line 458
    move-object/from16 v0, p0

    iget-object v14, v0, Lcom/fgol/game/ObjPlayer;->animSpriteClaw:Lcom/fgol/game/AnimSprite;

    sget-object v15, Lcom/fgol/game/ObjPlayer;->tempPos2:[I

    const/16 v16, 0x0

    aget v15, v15, v16

    sget-object v16, Lcom/fgol/game/ObjPlayer;->tempPos2:[I

    const/16 v17, 0x1

    aget v16, v16, v17

    move-object/from16 v0, p1

    move/from16 v1, v16

    invoke-virtual {v14, v0, v15, v1}, Lcom/fgol/game/AnimSprite;->paint(Lcom/fgol/platform/graphics/fgolGraphics;II)V

    .line 460""",
        """    .line 458
    invoke-static/range {p0 .. p1}, Lcom/fgol/game/ShipBridge;->paintCustomShipClaw(Lcom/fgol/game/ObjPlayer;Lcom/fgol/platform/graphics/fgolGraphics;)Z

    move-result v14

    if-nez v14, :cond_reborn_skip_claw

    move-object/from16 v0, p0

    iget-object v14, v0, Lcom/fgol/game/ObjPlayer;->animSpriteClaw:Lcom/fgol/game/AnimSprite;

    sget-object v15, Lcom/fgol/game/ObjPlayer;->tempPos2:[I

    const/16 v16, 0x0

    aget v15, v15, v16

    sget-object v16, Lcom/fgol/game/ObjPlayer;->tempPos2:[I

    const/16 v17, 0x1

    aget v16, v16, v17

    move-object/from16 v0, p1

    move/from16 v1, v16

    invoke-virtual {v14, v0, v15, v1}, Lcom/fgol/game/AnimSprite;->paint(Lcom/fgol/platform/graphics/fgolGraphics;II)V

    :cond_reborn_skip_claw
    .line 460""",
        "ObjPlayer.paint -> ShipBridge.paintCustomShipClaw (hides vanilla claw for Ship #6)",
    )
    replace_exact(
        op,
        "    .line 465\n    move-object/from16 v0, p0\n\n    iget-object v14, v0, Lcom/fgol/game/ObjPlayer;->animSprite:Lcom/fgol/game/AnimSprite;",
        """    .line 465
    invoke-static/range {p0 .. p1}, Lcom/fgol/game/ShipBridge;->paintCustomShipHull(Lcom/fgol/game/ObjPlayer;Lcom/fgol/platform/graphics/fgolGraphics;)Z

    move-result v14

    if-eqz v14, :cond_reborn_vanilla_hull

    goto/16 :cond_e

    :cond_reborn_vanilla_hull
    move-object/from16 v0, p0

    iget-object v14, v0, Lcom/fgol/game/ObjPlayer;->animSprite:Lcom/fgol/game/AnimSprite;""",
        "ObjPlayer.paint -> ShipBridge.paintCustomShipHull (goto/16 :cond_e hides vanilla Ship 5)",
    )
    replace_exact(
        op,
        "    .line 980\n    :cond_0\n    const/high16 v21, 0x10000",
        """    .line 980
    :cond_0
    move-object/from16 v0, p0

    iget-object v0, v0, Lcom/fgol/game/ObjPlayer;->grabbedObj:Lcom/fgol/game/GameObj;

    if-eqz v0, :cond_reborn_not_carrying

    const/4 v0, 0x1

    goto :goto_reborn_inertia

    :cond_reborn_not_carrying
    const/4 v0, 0x0

    :goto_reborn_inertia
    invoke-static {v10, v0}, Lcom/fgol/reborn/RebornShipSystems;->getInertiaBlend(IZ)I

    move-result v10

    const/high16 v21, 0x10000""",
        "ObjPlayer.updateMovementControl -> RebornShipSystems.getInertiaBlend",
    )
    replace_exact(
        op,
        "    sget v7, Lcom/fgol/game/ObjPlayer;->cfpClawGrabSize:I\n\n    shr-int/lit8 v7, v7, 0x1\n\n    const/4 v8, -0x1",
        "    sget v7, Lcom/fgol/game/ObjPlayer;->cfpClawGrabSize:I\n\n    shr-int/lit8 v7, v7, 0x1\n\n    invoke-static {v7}, Lcom/fgol/reborn/RebornShipSystems;->getClawGrabRadius(I)I\n\n    move-result v7\n\n    const/4 v8, -0x1",
        "ObjPlayer.checkClawGrab -> RebornShipSystems.getClawGrabRadius",
    )
    replace_exact(
        op,
        """    .local v3, "obj":Lcom/fgol/game/GameObj;
    invoke-virtual {v3}, Lcom/fgol/game/GameObj;->canBeGrabbed()Z

    move-result v4

    if-nez v4, :cond_3

    .line 1389
    :cond_2
    :goto_2
    add-int/lit8 v1, v1, 0x1

    goto :goto_1

    .line 1396
    :cond_3
    if-eqz v0, :cond_4

    .line 1398
    iget v4, v3, Lcom/fgol/game/GameObj;->grabPriority:I""",
        """    .local v3, "obj":Lcom/fgol/game/GameObj;
    invoke-virtual {v3}, Lcom/fgol/game/GameObj;->canBeGrabbed()Z

    move-result v4

    if-nez v4, :cond_3

    .line 1389
    :cond_2
    :goto_2
    add-int/lit8 v1, v1, 0x1

    goto :goto_1

    .line 1396
    :cond_3
    invoke-static {v3}, Lcom/fgol/game/ShipBridge;->canClawLiftObj(Lcom/fgol/game/GameObj;)Z

    move-result v4

    if-eqz v4, :cond_2

    if-eqz v0, :cond_4

    .line 1398
    iget v4, v3, Lcom/fgol/game/GameObj;->grabPriority:I""",
        "ObjPlayer.checkClawGrab -> ShipBridge.canClawLiftObj (Progressive Claw Lift Tiers v3)",
    )
    replace_exact(
        op,
        "    .line 1413\n    iput-object v3, p0, Lcom/fgol/game/ObjPlayer;->grabbedObj:Lcom/fgol/game/GameObj;",
        "    .line 1413\n    iput-object v3, p0, Lcom/fgol/game/ObjPlayer;->grabbedObj:Lcom/fgol/game/GameObj;\n\n    invoke-static {v3}, Lcom/fgol/reborn/RebornShipSystems;->onClawGrab(Lcom/fgol/game/GameObj;)V",
        "ObjPlayer.checkClawGrab -> RebornShipSystems.onClawGrab",
    )
    replace_exact(
        op,
        "    .line 1442\n    const/4 v0, 0x0\n\n    iput-object v0, p0, Lcom/fgol/game/ObjPlayer;->grabbedObj:Lcom/fgol/game/GameObj;\n\n    .line 1444\n    :cond_0\n    return-void",
        "    .line 1442\n    const/4 v0, 0x0\n\n    iput-object v0, p0, Lcom/fgol/game/ObjPlayer;->grabbedObj:Lcom/fgol/game/GameObj;\n\n    iget-object v0, p0, Lcom/fgol/game/ObjPlayer;->lastGrabbedObj:Lcom/fgol/game/GameObj;\n\n    invoke-static {v0}, Lcom/fgol/reborn/RebornShipSystems;->onClawRelease(Lcom/fgol/game/GameObj;)V\n\n    .line 1444\n    :cond_0\n    return-void",
        "ObjPlayer.releaseGrabbedObj -> RebornShipSystems.onClawRelease",
    )
    replace_exact(
        op,
        "    .line 1330\n    const/high16 v0, 0x10000\n\n    iput v0, p0, Lcom/fgol/game/ObjPlayer;->fpAbductPauseTimer:I",
        "    .line 1330\n    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->getAbductPauseTime()I\n\n    move-result v0\n\n    iput v0, p0, Lcom/fgol/game/ObjPlayer;->fpAbductPauseTimer:I",
        "ObjPlayer.abductPauseStart -> RebornShipSystems.getAbductPauseTime",
    )
    replace_exact(
        op,
        "    .line 1352\n    iget-object v0, p0, Lcom/fgol/game/ObjPlayer;->grabbedObj:Lcom/fgol/game/GameObj;\n\n    invoke-virtual {v0}, Lcom/fgol/game/GameObj;->notifyAbductKill()V",
        "    .line 1352\n    iget-object v0, p0, Lcom/fgol/game/ObjPlayer;->grabbedObj:Lcom/fgol/game/GameObj;\n\n    invoke-virtual {v0}, Lcom/fgol/game/GameObj;->notifyAbductKill()V\n\n    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onAbductionComplete(Lcom/fgol/game/ObjPlayer;)V",
        "ObjPlayer.abductPauseFinish -> RebornShipSystems.onAbductionComplete",
    )
    replace_exact(
        op,
        "    .line 1942\n    invoke-virtual {p0, p1}, Lcom/fgol/game/ObjPlayer;->inflictDamage(I)V",
        "    .line 1942\n    invoke-static {p1}, Lcom/fgol/reborn/RebornShipSystems;->scalePlayerCollisionDamage(I)I\n\n    move-result p1\n\n    invoke-virtual {p0, p1}, Lcom/fgol/game/ObjPlayer;->inflictDamage(I)V",
        "ObjPlayer.inflictCollDamage -> RebornShipSystems.scalePlayerCollisionDamage",
    )
    replace_exact(
        op,
        "    .line 1955\n    :cond_1\n    invoke-virtual {p0, p1}, Lcom/fgol/game/ObjPlayer;->inflictDamage(I)V",
        "    .line 1955\n    :cond_1\n    invoke-static {p0, p1, p2, p4}, Lcom/fgol/reborn/RebornShipSystems;->scalePlayerPointDamage(Lcom/fgol/game/ObjPlayer;IZZ)I\n\n    move-result p1\n\n    if-gtz p1, :cond_point_dmg_pos\n\n    return-void\n\n    :cond_point_dmg_pos\n    invoke-virtual {p0, p1}, Lcom/fgol/game/ObjPlayer;->inflictDamage(I)V",
        "ObjPlayer.inflictPointDamage -> scalePlayerPointDamage + <= 0 guard [P1-04]",
    )

    # 4. ChainLink.smali (per-ship chain reach & snap speed)
    cl = os.path.join(SMALI, r"game\ChainLink.smali")
    replace_exact(
        cl,
        "    .line 131\n    sget v0, Lcom/fgol/game/ObjPlayer;->cfpLinkLength:I\n\n    iput v0, p0, Lcom/fgol/game/ChainLink;->fpFullLinkLen:I",
        "    .line 131\n    sget v0, Lcom/fgol/game/ObjPlayer;->cfpLinkLength:I\n\n    invoke-static {v0}, Lcom/fgol/reborn/RebornShipSystems;->getChainLinkLength(I)I\n\n    move-result v0\n\n    iput v0, p0, Lcom/fgol/game/ChainLink;->fpFullLinkLen:I",
        "ChainLink.init -> RebornShipSystems.getChainLinkLength",
    )
    replace_exact(
        cl,
        "    .line 168\n    iget v5, p0, Lcom/fgol/game/ChainLink;->fpCollapseScale:I\n\n    const-wide/32 v9, 0x400000",
        "    .line 168\n    iget v5, p0, Lcom/fgol/game/ChainLink;->fpCollapseScale:I\n\n    const/high16 v9, 0x400000\n\n    invoke-static {v9}, Lcom/fgol/reborn/RebornShipSystems;->getChainSnapRate(I)I\n\n    move-result v9\n\n    int-to-long v9, v9",
        "ChainLink.updateMovementFirstPass collapse snap rate",
    )
    replace_exact(
        cl,
        "    .local v2, \"fpExpandRate\":I\n    :goto_6\n    iget v5, p0, Lcom/fgol/game/ChainLink;->fpCollapseScale:I\n\n    int-to-long v9, v2",
        "    .local v2, \"fpExpandRate\":I\n    :goto_6\n    invoke-static {v2}, Lcom/fgol/reborn/RebornShipSystems;->getChainSnapRate(I)I\n\n    move-result v2\n\n    iget v5, p0, Lcom/fgol/game/ChainLink;->fpCollapseScale:I\n\n    int-to-long v9, v2",
        "ChainLink.updateMovementFirstPass expand snap rate",
    )

    # 5. ObjPowerUp.smali (earned boost field orbs subType 10/11/12)
    opu = os.path.join(SMALI, r"game\ObjPowerUp.smali")
    replace_exact(
        opu,
        "    .line 176\n    :cond_0\n    :goto_0\n    return-void",
        "    .line 176\n    :cond_0\n    :goto_0\n    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onPowerUpInit(Lcom/fgol/game/ObjPowerUp;)V\n\n    return-void",
        "ObjPowerUp.initNewObj -> RebornShipSystems.onPowerUpInit",
    )
    replace_exact(
        opu,
        ".method public paint(Lcom/fgol/platform/graphics/fgolGraphics;)V\n    .locals 10\n    .param p1, \"g\"    # Lcom/fgol/platform/graphics/fgolGraphics;\n\n    .prologue\n    .line 193",
        ".method public paint(Lcom/fgol/platform/graphics/fgolGraphics;)V\n    .locals 10\n    .param p1, \"g\"    # Lcom/fgol/platform/graphics/fgolGraphics;\n\n    .prologue\n    invoke-static {p0, p1}, Lcom/fgol/reborn/RebornShipSystems;->onPowerUpPaint(Lcom/fgol/game/ObjPowerUp;Lcom/fgol/platform/graphics/fgolGraphics;)Z\n\n    move-result v0\n\n    if-eqz v0, :cond_reborn_powerup_vanilla\n\n    return-void\n\n    :cond_reborn_powerup_vanilla\n    .line 193",
        "ObjPowerUp.paint -> RebornShipSystems.onPowerUpPaint",
    )
    replace_exact(
        opu,
        "    .line 306\n    const/4 v0, 0x1\n\n    iput-boolean v0, p0, Lcom/fgol/game/ObjPowerUp;->collected:Z\n\n    .line 307\n    iget v0, p0, Lcom/fgol/game/ObjPowerUp;->subType:I",
        "    .line 306\n    const/4 v0, 0x1\n\n    iput-boolean v0, p0, Lcom/fgol/game/ObjPowerUp;->collected:Z\n\n    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onPowerUpCollected(Lcom/fgol/game/ObjPowerUp;)Z\n\n    move-result v0\n\n    if-eqz v0, :cond_reborn_collect_vanilla\n\n    goto :goto_3\n\n    :cond_reborn_collect_vanilla\n    .line 307\n    iget v0, p0, Lcom/fgol/game/ObjPowerUp;->subType:I",
        "ObjPowerUp.aiUpdateStateIdle -> RebornShipSystems.onPowerUpCollected",
    )

    # 6. World.smali (Phase Focus time-slow per-object dt split)
    wld = os.path.join(SMALI, r"game\World.smali")
    replace_exact(
        wld,
        "    .line 762\n    :cond_2\n    invoke-virtual {v5}, Lcom/fgol/game/GameObj;->updateMovement()V\n\n    goto :goto_1",
        "    .line 762\n    :cond_2\n    invoke-static {v5}, Lcom/fgol/reborn/RebornShipSystems;->beginObjDt(Lcom/fgol/game/GameObj;)V\n\n    invoke-virtual {v5}, Lcom/fgol/game/GameObj;->updateMovement()V\n\n    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->endObjDt()V\n\n    goto :goto_1",
        "World.updateObjectMovementAndCollision -> RebornShipSystems dt split",
    )

    # 7. GameLogic.smali (newGame, loadState, process, updateGameObjects, updateKillChain)
    gl = os.path.join(SMALI, r"game\GameLogic.smali")
    replace_exact(
        gl,
        "    sget v5, Lcom/fgol/game/FrontEnd;->startArea:I\n\n    invoke-virtual {v4, v5}, Lcom/fgol/game/MissionManager;->setStartPoint(I)V\n\n    .line 335\n    return-void",
        "    sget v5, Lcom/fgol/game/FrontEnd;->startArea:I\n\n    invoke-virtual {v4, v5}, Lcom/fgol/game/MissionManager;->setStartPoint(I)V\n\n    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->resetAll()V\n\n    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->ensurePlayerWeapon()V\n\n    .line 335\n    return-void",
        "GameLogic.newGame -> RebornShipSystems reset + ensurePlayerWeapon",
    )
    replace_exact(
        gl,
        "    .line 1372\n    .end local v0    # \"i\":I\n    :goto_3\n    return-void",
        "    .line 1372\n    .end local v0    # \"i\":I\n    :goto_3\n    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->resetAll()V\n\n    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->ensurePlayerWeapon()V\n\n    invoke-static {}, Lcom/fgol/reborn/RebornBosses;->reset()V\n\n    return-void",
        "GameLogic.loadState -> RebornShipSystems + RebornBosses reset",
    )
    replace_exact(
        gl,
        "    sput v0, Lcom/fgol/game/GameLogic;->fpInvDeltaTime:I\n\n    .line 372",
        "    sput v0, Lcom/fgol/game/GameLogic;->fpInvDeltaTime:I\n\n    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->process(Lcom/fgol/game/GameLogic;)V\n\n    .line 372",
        "GameLogic.process top -> RebornShipSystems.process",
    )
    replace_exact(
        gl,
        "    .line 374\n    invoke-virtual {p0}, Lcom/fgol/game/GameLogic;->updateGameState()V\n\n    .line 375\n    invoke-direct {p0}, Lcom/fgol/game/GameLogic;->checkDeletedObjs()V",
        "    .line 374\n    invoke-virtual {p0}, Lcom/fgol/game/GameLogic;->updateGameState()V\n\n    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->postWorldProcess(Lcom/fgol/game/GameLogic;)V\n\n    .line 375\n    invoke-direct {p0}, Lcom/fgol/game/GameLogic;->checkDeletedObjs()V",
        "GameLogic.process post-world -> RebornShipSystems.postWorldProcess [V9-S1]",
    )
    replace_exact(
        gl,
        "    invoke-virtual {v0}, Lcom/fgol/game/MissionManager;->process()V\n\n    .line 381\n    sget v0, Lcom/fgol/game/GameApp;->fp_deltatime:I",
        "    invoke-virtual {v0}, Lcom/fgol/game/MissionManager;->process()V\n\n    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->ensureDtRestored()V\n\n    .line 381\n    sget v0, Lcom/fgol/game/GameApp;->fp_deltatime:I",
        "GameLogic.process bottom -> RebornShipSystems.ensureDtRestored",
    )
    replace_exact(
        gl,
        "    .line 507\n    invoke-virtual {v2}, Lcom/fgol/game/GameObj;->process()V\n\n    .line 503",
        "    .line 507\n    invoke-static {v2}, Lcom/fgol/reborn/RebornShipSystems;->beginObjDt(Lcom/fgol/game/GameObj;)V\n\n    invoke-virtual {v2}, Lcom/fgol/game/GameObj;->process()V\n\n    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->endObjDt()V\n\n    .line 503",
        "GameLogic.updateGameObjects -> RebornShipSystems dt split",
    )
    replace_exact(
        gl,
        "    invoke-virtual {v5, v3, v6, v9}, Lcom/fgol/game/GameScreen;->addWorldTextMessageFixed(Ljava/lang/String;IZ)V\n\n    .line 815",
        "    invoke-virtual {v5, v3, v6, v9}, Lcom/fgol/game/GameScreen;->addWorldTextMessageFixed(Ljava/lang/String;IZ)V\n\n    iget v5, p0, Lcom/fgol/game/GameLogic;->scoreMultiplier:I\n\n    invoke-static {v5}, Lcom/fgol/reborn/RebornShipSystems;->onKillStreak(I)V\n\n    .line 815",
        "GameLogic.updateKillChain -> RebornShipSystems.onKillStreak",
    )

    # 8. GameScreen.smali (HUD sync, world overlay, HUD overlay)
    gs = os.path.join(SMALI, r"game\GameScreen.smali")
    replace_exact(
        gs,
        "    .line 694\n    :cond_2\n    sget-boolean v1, Lcom/fgol/game/FrontEnd;->dpad_enabled:Z",
        "    .line 694\n    :cond_2\n    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->syncHud()V\n\n    sget-boolean v1, Lcom/fgol/game/FrontEnd;->dpad_enabled:Z",
        "GameScreen.process -> RebornShipSystems.syncHud",
    )
    replace_exact(
        gs,
        "    .line 804\n    invoke-static {p1}, Lcom/fgol/game/AnimSprite;->resetTintColor(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 805",
        "    .line 804\n    invoke-static {p1}, Lcom/fgol/game/AnimSprite;->resetTintColor(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    invoke-static {p1}, Lcom/fgol/reborn/RebornShipSystems;->drawWorldOverlay(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 805",
        "GameScreen.paint -> RebornShipSystems.drawWorldOverlay",
    )
    replace_exact(
        gs,
        "\n    .line 820\n    :cond_6\n    sget-boolean v0, Lcom/fgol/game/GameScreen;->showExtraLifeDialog:Z",
        "\n    invoke-static {p1}, Lcom/fgol/reborn/RebornShipSystems;->drawHud(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 820\n    :cond_6\n    sget-boolean v0, Lcom/fgol/game/GameScreen;->showExtraLifeDialog:Z",
        "GameScreen.paint -> RebornShipSystems.drawHud",
    )

    # 9. Claw-kill attribution hooks (ObjInteractive, ObjObstacle, ObjHelicopter, ObjHuman [P1-05])
    oi = os.path.join(SMALI, r"game\ObjInteractive.smali")
    replace_exact(
        oi,
        "    .line 1046\n    :cond_5\n    invoke-virtual {p0}, Lcom/fgol/game/ObjInteractive;->requestDelete()V",
        "    .line 1046\n    :cond_5\n    iget-object v0, p0, Lcom/fgol/game/ObjInteractive;->fpPos:[I\n\n    iget v1, p0, Lcom/fgol/game/ObjInteractive;->objClass:I\n\n    iget v2, p0, Lcom/fgol/game/ObjInteractive;->subType:I\n\n    iget v3, p0, Lcom/fgol/game/ObjInteractive;->uid:I\n\n    invoke-static {v0, v1, v2, v3}, Lcom/fgol/reborn/RebornShipSystems;->onEnemyDestroyed([IIII)V\n\n    invoke-virtual {p0}, Lcom/fgol/game/ObjInteractive;->requestDelete()V",
        "ObjInteractive.onDamageStateChanged -> RebornShipSystems.onEnemyDestroyed(uid) [P1-05]",
    )
    obs = os.path.join(SMALI, r"game\ObjObstacle.smali")
    replace_exact(
        obs,
        "    .line 736\n    .end local v13    # \"w\":I\n    :cond_2\n    invoke-virtual {p0}, Lcom/fgol/game/ObjObstacle;->requestDelete()V",
        "    .line 736\n    .end local v13    # \"w\":I\n    :cond_2\n    iget-object v0, p0, Lcom/fgol/game/ObjObstacle;->fpPos:[I\n\n    iget v1, p0, Lcom/fgol/game/ObjObstacle;->objClass:I\n\n    iget v2, p0, Lcom/fgol/game/ObjObstacle;->subType:I\n\n    iget v3, p0, Lcom/fgol/game/ObjObstacle;->uid:I\n\n    invoke-static {v0, v1, v2, v3}, Lcom/fgol/reborn/RebornShipSystems;->onEnemyDestroyed([IIII)V\n\n    invoke-virtual {p0}, Lcom/fgol/game/ObjObstacle;->requestDelete()V",
        "ObjObstacle.onDamageStateChanged -> RebornShipSystems.onEnemyDestroyed(uid) [P1-05]",
    )
    oh = os.path.join(SMALI, r"game\ObjHelicopter.smali")
    replace_exact(
        oh,
        "    .line 599\n    const/4 v0, 0x6\n\n    invoke-virtual {p0, v0}, Lcom/fgol/game/ObjHelicopter;->setAIState(I)V\n\n    .line 600\n    return-void",
        "    .line 599\n    const/4 v0, 0x6\n\n    invoke-virtual {p0, v0}, Lcom/fgol/game/ObjHelicopter;->setAIState(I)V\n\n    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onHelicopterStartDying(Lcom/fgol/game/GameObj;)V\n\n    .line 600\n    return-void",
        "ObjHelicopter.startDying -> RebornShipSystems.onHelicopterStartDying [P1-05]",
    )
    replace_exact(
        oh,
        "    .line 627\n    :cond_0\n    invoke-virtual {p0}, Lcom/fgol/game/ObjHelicopter;->requestDelete()V",
        "    .line 627\n    :cond_0\n    iget-object v1, p0, Lcom/fgol/game/ObjHelicopter;->fpPos:[I\n\n    iget v2, p0, Lcom/fgol/game/ObjHelicopter;->objClass:I\n\n    iget v5, p0, Lcom/fgol/game/ObjHelicopter;->subType:I\n\n    iget v6, p0, Lcom/fgol/game/ObjHelicopter;->uid:I\n\n    invoke-static {v1, v2, v5, v6}, Lcom/fgol/reborn/RebornShipSystems;->onEnemyDestroyed([IIII)V\n\n    invoke-virtual {p0}, Lcom/fgol/game/ObjHelicopter;->requestDelete()V",
        "ObjHelicopter.explode -> RebornShipSystems.onEnemyDestroyed(uid) [P1-05]",
    )
    ohu = os.path.join(SMALI, r"game\ObjHuman.smali")
    replace_exact(
        ohu,
        "    invoke-virtual {v0, v2, p0, v1, v3}, Lcom/fgol/game/MissionManager;->onAction(ILcom/fgol/game/GameObj;II)V\n\n    .line 924\n    sget-object v0, Lcom/fgol/game/ObjHuman;->game:Lcom/fgol/game/GameLogic;",
        "    invoke-virtual {v0, v2, p0, v1, v3}, Lcom/fgol/game/MissionManager;->onAction(ILcom/fgol/game/GameObj;II)V\n\n    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onHumanKilled(Lcom/fgol/game/GameObj;)V\n\n    .line 924\n    sget-object v0, Lcom/fgol/game/ObjHuman;->game:Lcom/fgol/game/GameLogic;",
        "ObjHuman.inflictCollDamage -> RebornShipSystems.onHumanKilled [P1-05]",
    )
    replace_exact(
        ohu,
        "    invoke-virtual {v0, v2, p0, v1, v3}, Lcom/fgol/game/MissionManager;->onAction(ILcom/fgol/game/GameObj;II)V\n\n    .line 946\n    sget-object v0, Lcom/fgol/game/ObjHuman;->game:Lcom/fgol/game/GameLogic;",
        "    invoke-virtual {v0, v2, p0, v1, v3}, Lcom/fgol/game/MissionManager;->onAction(ILcom/fgol/game/GameObj;II)V\n\n    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onHumanKilled(Lcom/fgol/game/GameObj;)V\n\n    .line 946\n    sget-object v0, Lcom/fgol/game/ObjHuman;->game:Lcom/fgol/game/GameLogic;",
        "ObjHuman.inflictPointDamage -> RebornShipSystems.onHumanKilled [P1-05]",
    )
    replace_exact(
        ohu,
        "    invoke-virtual {v0, v2, p0, v1, v3}, Lcom/fgol/game/MissionManager;->onAction(ILcom/fgol/game/GameObj;II)V\n\n    .line 859\n    sget-object v0, Lcom/fgol/game/ObjHuman;->game:Lcom/fgol/game/GameLogic;",
        "    invoke-virtual {v0, v2, p0, v1, v3}, Lcom/fgol/game/MissionManager;->onAction(ILcom/fgol/game/GameObj;II)V\n\n    invoke-static {p0}, Lcom/fgol/reborn/RebornShipSystems;->onHumanKilled(Lcom/fgol/game/GameObj;)V\n\n    .line 859\n    sget-object v0, Lcom/fgol/game/ObjHuman;->game:Lcom/fgol/game/GameLogic;",
        "ObjHuman.processCollDamage -> RebornShipSystems.onHumanKilled [P1-05]",
    )


def patch_boss_hooks():
    """4 Mobile Aerial Rival Duel Bosses hooks (@boss-ai-dev)."""
    print("\n=== [STEP 4D] Rival Duel Bosses Hooks ===")

    # 1. GameLogic.smali (newGame reset, onPlayerDeath, process right before ensureDtRestored)
    gl = os.path.join(SMALI, r"game\GameLogic.smali")
    replace_exact(
        gl,
        "    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->ensurePlayerWeapon()V\n\n    .line 335\n    return-void",
        "    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->ensurePlayerWeapon()V\n\n    invoke-static {}, Lcom/fgol/reborn/RebornBosses;->reset()V\n\n    .line 335\n    return-void",
        "GameLogic.newGame -> RebornBosses.reset",
    )
    replace_exact(
        gl,
        "    invoke-virtual {v0}, Lcom/fgol/game/MissionManager;->onPlayerDeath()V\n\n    goto :goto_0",
        "    invoke-virtual {v0}, Lcom/fgol/game/MissionManager;->onPlayerDeath()V\n\n    invoke-static {}, Lcom/fgol/reborn/RebornBosses;->onPlayerDeath()V\n\n    goto :goto_0",
        "GameLogic.nextGameState -> RebornBosses.onPlayerDeath",
    )
    replace_exact(
        gl,
        "    invoke-virtual {v0}, Lcom/fgol/game/MissionManager;->process()V\n\n    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->ensureDtRestored()V",
        "    invoke-virtual {v0}, Lcom/fgol/game/MissionManager;->process()V\n\n    invoke-static {p0}, Lcom/fgol/reborn/RebornBosses;->process(Lcom/fgol/game/GameLogic;)V\n\n    invoke-static {}, Lcom/fgol/reborn/RebornShipSystems;->ensureDtRestored()V",
        "GameLogic.process -> RebornBosses.process",
    )

    # 2. GameScreen.smali (paintWorldBehindPlayer + paintWorld + paintHud)
    gs = os.path.join(SMALI, r"game\GameScreen.smali")
    replace_exact(
        gs,
        """    .line 798
    sget-object v0, Lcom/fgol/game/GameScreen;->tiledLevel:Lcom/fgol/game/TiledLevel;

    invoke-virtual {v0, p1, v2}, Lcom/fgol/game/TiledLevel;->drawTiles(Lcom/fgol/platform/graphics/fgolGraphics;I)V

    .line 799
    const/4 v0, 0x4

    const/16 v1, 0x9

    invoke-virtual {p0, p1, v0, v1}, Lcom/fgol/game/GameScreen;->drawGameObjects(Lcom/fgol/platform/graphics/fgolGraphics;II)V""",
        """    .line 798
    sget-object v0, Lcom/fgol/game/GameScreen;->tiledLevel:Lcom/fgol/game/TiledLevel;

    invoke-virtual {v0, p1, v2}, Lcom/fgol/game/TiledLevel;->drawTiles(Lcom/fgol/platform/graphics/fgolGraphics;I)V

    invoke-static {p1}, Lcom/fgol/reborn/RebornNpcWorld;->paintWorldBehindPlayer(Lcom/fgol/platform/graphics/fgolGraphics;)V

    .line 799
    const/4 v0, 0x4

    const/16 v1, 0x9

    invoke-virtual {p0, p1, v0, v1}, Lcom/fgol/game/GameScreen;->drawGameObjects(Lcom/fgol/platform/graphics/fgolGraphics;II)V""",
        "GameScreen.paint -> RebornNpcWorld.paintWorldBehindPlayer [v5 NPC Patch 1A]",
    )
    replace_exact(
        gs,
        "    invoke-virtual {p0, p1, v0, v1}, Lcom/fgol/game/GameScreen;->drawGameObjects(Lcom/fgol/platform/graphics/fgolGraphics;II)V\n\n    .line 800",
        "    invoke-virtual {p0, p1, v0, v1}, Lcom/fgol/game/GameScreen;->drawGameObjects(Lcom/fgol/platform/graphics/fgolGraphics;II)V\n\n    invoke-static {p1}, Lcom/fgol/reborn/RebornBosses;->paintWorld(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 800",
        "GameScreen.paint -> RebornBosses.paintWorld",
    )
    replace_exact(
        gs,
        "\n    .line 820\n    :cond_6\n    sget-boolean v0, Lcom/fgol/game/GameScreen;->showExtraLifeDialog:Z",
        "\n    invoke-static {p1}, Lcom/fgol/reborn/RebornBosses;->paintHud(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 820\n    :cond_6\n    sget-boolean v0, Lcom/fgol/game/GameScreen;->showExtraLifeDialog:Z",
        "GameScreen.paint -> RebornBosses.paintHud",
    )

    # 3. ObjBlastRadius.smali (adjustPlayerBlastDamage + onBlastRadius)
    obr = os.path.join(SMALI, r"game\ObjBlastRadius.smali")
    replace_exact(
        obr,
        "    shr-long/2addr v4, v6\n\n    long-to-int v3, v4\n\n    .line 190\n    :goto_6",
        "    shr-long/2addr v4, v6\n\n    long-to-int v3, v4\n\n    move-object/from16 v4, p0\n\n    invoke-static {v4, v3}, Lcom/fgol/game/BossBridge;->adjustPlayerBlastDamage(Lcom/fgol/game/ObjBlastRadius;I)I\n\n    move-result v3\n\n    .line 190\n    :goto_6",
        "ObjBlastRadius.aiUpdateStateIdle -> BossBridge.adjustPlayerBlastDamage",
    )
    replace_exact(
        obr,
        "    .end local v19    # \"r\":I\n    :cond_10\n    sget-object v4, Lcom/fgol/game/ObjBlastRadius;->game:Lcom/fgol/game/GameLogic;",
        "    .end local v19    # \"r\":I\n    :cond_10\n    invoke-static/range {p0 .. p0}, Lcom/fgol/reborn/RebornBosses;->onBlastRadius(Lcom/fgol/game/ObjBlastRadius;)V\n\n    sget-object v4, Lcom/fgol/game/ObjBlastRadius;->game:Lcom/fgol/game/GameLogic;",
        "ObjBlastRadius.aiUpdateStateIdle -> RebornBosses.onBlastRadius",
    )

    # 4. ObjBullet.smali (adjustPlayerBulletDamage)
    ob = os.path.join(SMALI, r"game\ObjBullet.smali")
    replace_exact(
        ob,
        "    shr-long/2addr v2, v4\n\n    long-to-int v1, v2\n\n    .line 159\n    .local v1, \"damage\":I\n    :goto_2",
        "    shr-long/2addr v2, v4\n\n    long-to-int v1, v2\n\n    invoke-static {p0, v1}, Lcom/fgol/game/BossBridge;->adjustPlayerBulletDamage(Lcom/fgol/game/ObjBullet;I)I\n\n    move-result v1\n\n    .line 159\n    .local v1, \"damage\":I\n    :goto_2",
        "ObjBullet.aiUpdateStateIdle -> BossBridge.adjustPlayerBulletDamage",
    )

    # 5. ObjRocket.smali (v9 Radio Dale Pirate Jammer 0.82x turn-rate multiplier [V9-B1])
    ork = os.path.join(SMALI, r"game\ObjRocket.smali")
    replace_exact(
        ork,
        """    long-to-int v9, v14

    .line 427
    .local v9, "step":I
    move-object/from16 v0, p0

    iget v14, v0, Lcom/fgol/game/ObjRocket;->fpRot:I""",
        """    long-to-int v9, v14

    .line 427
    .local v9, "step":I
    move-object/from16 v0, p0

    invoke-static {v0, v9}, Lcom/fgol/game/NpcBridge;->scaleRocketTurnStepForJammer(Lcom/fgol/game/ObjRocket;I)I

    move-result v9

    iget v14, v0, Lcom/fgol/game/ObjRocket;->fpRot:I""",
        "ObjRocket.updateHeatSeeking -> NpcBridge.scaleRocketTurnStepForJammer [V9-B1]",
    )


def patch_campaign_hooks():
    """6-Chapter Mystery Campaign, Portrait Comms UI & Clean HUD hooks (@campaign-engine-dev)."""
    print("\n=== [STEP 4E] Unified Campaign, Portrait Comms & Clean HUD Hooks ===")

    # 1. GameApp.smali (autoLoad + autoSave)
    ga = os.path.join(SMALI, r"game\GameApp.smali")
    replace_exact(
        ga,
        "    .line 235\n    invoke-static {}, Lcom/fgol/game/GameApp;->loadMissions()V\n\n    .line 236\n    return-void",
        "    .line 235\n    invoke-static {}, Lcom/fgol/game/GameApp;->loadMissions()V\n\n    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onAutoLoad()V\n\n    .line 236\n    return-void",
        "GameApp.autoLoad -> CampaignBridge.onAutoLoad",
    )
    replace_exact(
        ga,
        "    .line 247\n    invoke-static {}, Lcom/fgol/game/GameApp;->saveGame()V\n\n    .line 248\n    return-void",
        "    .line 247\n    invoke-static {}, Lcom/fgol/game/GameApp;->saveGame()V\n\n    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onAutoSave()V\n\n    .line 248\n    return-void",
        "GameApp.autoSave -> CampaignBridge.onAutoSave",
    )

    # 1b. GameLogic.smali (Continue Game atomic reborn_runstate.bin [P0-03])
    gl = os.path.join(SMALI, r"game\GameLogic.smali")
    replace_exact(
        gl,
        "    .line 1312\n    .end local v0    # \"i\":I\n    :goto_3\n    return-void",
        "    .line 1312\n    .end local v0    # \"i\":I\n    :goto_3\n    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onSaveRunState()V\n\n    return-void",
        "GameLogic.saveState -> CampaignBridge.onSaveRunState [P0-03]",
    )
    replace_exact(
        gl,
        "    invoke-static {}, Lcom/fgol/reborn/RebornBosses;->reset()V\n\n    return-void",
        "    invoke-static {}, Lcom/fgol/reborn/RebornBosses;->reset()V\n\n    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onLoadRunState()V\n\n    return-void",
        "GameLogic.loadState -> CampaignBridge.onLoadRunState [P0-03]",
    )

    # 2. GameScreen.smali (newGame, process, paint HUD+Comms on top before :cond_6, drawDialog Pause Dossier)
    gs = os.path.join(SMALI, r"game\GameScreen.smali")
    replace_exact(
        gs,
        "    .line 676\n    sput-boolean v3, Lcom/fgol/game/GameScreen;->isGameOverSeq:Z\n\n    .line 677\n    return-void",
        "    .line 676\n    sput-boolean v3, Lcom/fgol/game/GameScreen;->isGameOverSeq:Z\n\n    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onNewGame()V\n\n    .line 677\n    return-void",
        "GameScreen.newGame -> CampaignBridge.onNewGame",
    )
    replace_exact(
        gs,
        "    .line 720\n    invoke-virtual {p0}, Lcom/fgol/game/GameScreen;->updateFlashing()V\n\n    goto/16 :goto_0",
        "    .line 720\n    invoke-virtual {p0}, Lcom/fgol/game/GameScreen;->updateFlashing()V\n\n    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onGameProcess()V\n\n    goto/16 :goto_0",
        "GameScreen.process -> CampaignBridge.onGameProcess",
    )
    replace_exact(
        gs,
        "\n    .line 820\n    :cond_6\n    sget-boolean v0, Lcom/fgol/game/GameScreen;->showExtraLifeDialog:Z",
        "\n    invoke-static {p1}, Lcom/fgol/game/CampaignBridge;->paintHudAndComms(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 820\n    :cond_6\n    sget-boolean v0, Lcom/fgol/game/GameScreen;->showExtraLifeDialog:Z",
        "GameScreen.paint -> CampaignBridge.paintHudAndComms (top HUD layer)",
    )
    replace_exact(
        gs,
        "    sget-object v2, Lcom/fgol/game/GameScreen;->currentDialog:Lcom/fgol/lib/gui/layout/ScreenLayout;\n\n    invoke-virtual {v2, p1}, Lcom/fgol/lib/gui/layout/ScreenLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 1009\n    :cond_5",
        "    sget-object v2, Lcom/fgol/game/GameScreen;->currentDialog:Lcom/fgol/lib/gui/layout/ScreenLayout;\n\n    invoke-virtual {v2, p1}, Lcom/fgol/lib/gui/layout/ScreenLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    invoke-static {p1}, Lcom/fgol/game/CampaignBridge;->paintPauseDossier(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 1009\n    :cond_5",
        "GameScreen.drawDialog -> CampaignBridge.paintPauseDossier",
    )
    replace_exact(
        gs,
        """    sget v1, Lcom/fgol/game/GameScreen;->displayHeight:I

    mul-int/lit8 v1, v1, 0x2

    div-int/lit8 v1, v1, 0x3

    sget v4, Lcom/fgol/game/GameScreen;->numAbductText:I

    rem-int/lit8 v4, v4, 0x3

    const/16 v5, 0x10

    invoke-static {v5}, Lcom/fgol/game/GameScreen;->getScaledY(I)I

    move-result v5

    mul-int/2addr v4, v5

    add-int/2addr v4, v1""",
        """    sget v4, Lcom/fgol/game/GameScreen;->numAbductText:I

    invoke-static {v4}, Lcom/fgol/game/CampaignBridge;->getAbductTextY(I)I

    move-result v4""",
        "GameScreen.addAbductText -> CampaignBridge.getAbductTextY [v3 Patch 5A]",
    )
    replace_exact(
        gs,
        """    sget v1, Lcom/fgol/game/GameScreen;->displayHeight:I

    mul-int/lit8 v1, v1, 0x7

    div-int/lit8 v1, v1, 0x8

    iget v2, p0, Lcom/fgol/game/GameScreen;->numMissionText:I

    rem-int/lit8 v2, v2, 0x2

    const/16 v4, 0x10

    invoke-static {v4}, Lcom/fgol/game/GameScreen;->getScaledY(I)I

    move-result v4

    mul-int/2addr v2, v4

    add-int v4, v1, v2""",
        """    iget v4, p0, Lcom/fgol/game/GameScreen;->numMissionText:I

    invoke-static {v4}, Lcom/fgol/game/CampaignBridge;->getMissionMessageY(I)I

    move-result v4""",
        "GameScreen.addMissionMessage -> CampaignBridge.getMissionMessageY [v3 Patch 5B]",
    )
    replace_exact(
        gs,
        "    invoke-static {p1}, Lcom/fgol/reborn/RebornBosses;->paintWorld(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 800",
        "    invoke-static {p1}, Lcom/fgol/reborn/RebornBosses;->paintWorld(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    invoke-static {p1}, Lcom/fgol/game/CampaignBridge;->paintWorldBarriers(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 800",
        "GameScreen.paint -> CampaignBridge.paintWorldBarriers [v3 Patch 5C]",
    )

    # 3. GameOverScreen.smali (linear alien bonus + progress card + flush atomic reborn_campaign.bin)
    gos = os.path.join(SMALI, r"game\GameOverScreen.smali")
    replace_exact(
        gos,
        """    :cond_3
    sget-object v2, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;

    iget v2, v2, Lcom/fgol/game/GameLogic;->numRescuedAliens:I

    mul-int/lit8 v0, v2, 0xa

    .line 227
    .local v0, "alien_mult":I
    iget-object v2, p0, Lcom/fgol/game/GameOverScreen;->textAliens:Lcom/fgol/lib/gui/image/TextImage;

    new-instance v3, Ljava/lang/StringBuilder;

    invoke-direct {v3}, Ljava/lang/StringBuilder;-><init>()V

    const-string v4, ""

    invoke-virtual {v3, v4}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;

    move-result-object v3

    sget-object v4, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;

    iget v4, v4, Lcom/fgol/game/GameLogic;->numRescuedAliens:I

    invoke-virtual {v3, v4}, Ljava/lang/StringBuilder;->append(I)Ljava/lang/StringBuilder;

    move-result-object v3

    const-string v4, " X "

    invoke-virtual {v3, v4}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;

    move-result-object v3

    invoke-virtual {v3, v0}, Ljava/lang/StringBuilder;->append(I)Ljava/lang/StringBuilder;

    move-result-object v3

    invoke-virtual {v3}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;

    move-result-object v3

    invoke-virtual {v2, v3}, Lcom/fgol/lib/gui/image/TextImage;->setText(Ljava/lang/String;)V

    .line 228
    iget-object v2, p0, Lcom/fgol/game/GameOverScreen;->textAliensTotal:Lcom/fgol/lib/gui/image/TextImage;

    new-instance v3, Ljava/lang/StringBuilder;

    invoke-direct {v3}, Ljava/lang/StringBuilder;-><init>()V

    const-string v4, ""

    invoke-virtual {v3, v4}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;

    move-result-object v3

    sget-object v4, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;

    iget v4, v4, Lcom/fgol/game/GameLogic;->numRescuedAliens:I

    mul-int/2addr v4, v0

    invoke-virtual {v3, v4}, Ljava/lang/StringBuilder;->append(I)Ljava/lang/StringBuilder;

    move-result-object v3

    invoke-virtual {v3}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;

    move-result-object v3

    invoke-virtual {v2, v3}, Lcom/fgol/lib/gui/image/TextImage;->setText(Ljava/lang/String;)V

    .line 229
    iget v2, p0, Lcom/fgol/game/GameOverScreen;->bonusTotal:I

    sget-object v3, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;

    iget v3, v3, Lcom/fgol/game/GameLogic;->numRescuedAliens:I

    mul-int/2addr v3, v0

    add-int/2addr v2, v3

    iput v2, p0, Lcom/fgol/game/GameOverScreen;->bonusTotal:I""",
        """    :cond_3
    sget-object v2, Lcom/fgol/game/GameScreen;->game:Lcom/fgol/game/GameLogic;

    iget v2, v2, Lcom/fgol/game/GameLogic;->numRescuedAliens:I

    invoke-static {v2}, Lcom/fgol/game/CampaignBridge;->computeLinearAlienBonus(I)I

    move-result v0

    .line 227
    .local v0, "alien_bonus":I
    iget-object v3, p0, Lcom/fgol/game/GameOverScreen;->textAliens:Lcom/fgol/lib/gui/image/TextImage;

    invoke-static {v2}, Lcom/fgol/game/CampaignBridge;->getLinearAlienBonusLabel(I)Ljava/lang/String;

    move-result-object v4

    invoke-virtual {v3, v4}, Lcom/fgol/lib/gui/image/TextImage;->setText(Ljava/lang/String;)V

    .line 228
    iget-object v2, p0, Lcom/fgol/game/GameOverScreen;->textAliensTotal:Lcom/fgol/lib/gui/image/TextImage;

    invoke-static {v0}, Ljava/lang/Integer;->toString(I)Ljava/lang/String;

    move-result-object v3

    invoke-virtual {v2, v3}, Lcom/fgol/lib/gui/image/TextImage;->setText(Ljava/lang/String;)V

    .line 229
    iget v2, p0, Lcom/fgol/game/GameOverScreen;->bonusTotal:I

    add-int/2addr v2, v0

    iput v2, p0, Lcom/fgol/game/GameOverScreen;->bonusTotal:I""",
        "GameOverScreen.open -> CampaignBridge.computeLinearAlienBonus [v3 Patch 1A]",
    )
    replace_exact(
        gos,
        """    .line 292
    invoke-super {p0, p1}, Lcom/fgol/lib/gui/layout/CellLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V

    .line 293
    return-void
.end method""",
        """    .line 292
    invoke-super {p0, p1}, Lcom/fgol/lib/gui/layout/CellLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V

    invoke-static {p0, p1}, Lcom/fgol/game/CampaignBridge;->paintGameOverProgressCard(Lcom/fgol/game/GameOverScreen;Lcom/fgol/platform/graphics/fgolGraphics;)V

    .line 293
    return-void
.end method""",
        "GameOverScreen.paint -> CampaignBridge.paintGameOverProgressCard [v3 Patch 1B]",
    )
    replace_exact(
        gos,
        "    invoke-virtual {p0}, Lcom/fgol/game/GameOverScreen;->layout()V\n\n    .line 248\n    return-void",
        "    invoke-virtual {p0}, Lcom/fgol/game/GameOverScreen;->layout()V\n\n    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onGameOver()V\n\n    .line 248\n    return-void",
        "GameOverScreen.open -> CampaignBridge.onGameOver",
    )

    # 4. MapScreen.smali (balanced drop-zone costs, clearance gate, dossier paint, remove dead screenIAP)
    ms = os.path.join(SMALI, r"game\MapScreen.smali")
    replace_exact(
        ms,
        """    :cond_2
    sget-object v3, Lcom/fgol/game/MapScreen;->ctrlEngage:Lcom/fgol/lib/gui/control/GuiControl;

    if-ne p2, v3, :cond_3

    .line 169
    sget-object v3, Lcom/fgol/game/MapScreen;->startPointLocked:[Z""",
        """    :cond_2
    sget-object v3, Lcom/fgol/game/MapScreen;->ctrlEngage:Lcom/fgol/lib/gui/control/GuiControl;

    if-ne p2, v3, :cond_3

    sget v4, Lcom/fgol/game/MapScreen;->startPointId:I

    invoke-static {p0, v4}, Lcom/fgol/game/CampaignBridge;->checkMapDropZoneEngageAllowed(Lcom/fgol/game/MapScreen;I)Z

    move-result v3

    if-eqz v3, :cond_3

    .line 169
    sget-object v3, Lcom/fgol/game/MapScreen;->startPointLocked:[Z""",
        "MapScreen.controlExecuted -> CampaignBridge.checkMapDropZoneEngageAllowed [v3 Patch 4]",
    )
    replace_exact(
        ms,
        ".method public open()V\n    .locals 6\n\n    .prologue\n    const/4 v5, 0x1",
        ".method public open()V\n    .locals 6\n\n    .prologue\n    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onMapOpen()V\n\n    const/4 v5, 0x1",
        "MapScreen.open -> CampaignBridge.onMapOpen",
    )
    replace_exact(
        ms,
        "    const/4 v0, -0x1\n\n    invoke-virtual {p1, v0}, Lcom/fgol/platform/graphics/fgolGraphics;->setBlendColor(I)V\n\n    .line 150\n    return-void",
        "    const/4 v0, -0x1\n\n    invoke-virtual {p1, v0}, Lcom/fgol/platform/graphics/fgolGraphics;->setBlendColor(I)V\n\n    invoke-static {p1}, Lcom/fgol/game/CampaignBridge;->paintMapDossier(Lcom/fgol/platform/graphics/fgolGraphics;)V\n\n    .line 150\n    return-void",
        "MapScreen.paint -> CampaignBridge.paintMapDossier",
    )
    replace_exact(
        ms,
        """    .line 189
    sget-object v3, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    invoke-virtual {v3}, Lcom/fgol/game/FrontEnd;->popDialog()V

    .line 190
    sget-object v3, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    sget-object v4, Lcom/fgol/game/FrontEnd;->screenIAP:Lcom/fgol/game/IAPScreen;

    invoke-virtual {v3, v4, v8}, Lcom/fgol/game/FrontEnd;->pushScreen(Lcom/fgol/lib/gui/layout/ScreenLayout;Z)V""",
        """    .line 189
    invoke-static {}, Lcom/fgol/game/CampaignBridge;->onMapNotEnoughCrystalsConfirm()V""",
        "MapScreen.controlExecuted remove dead screenIAP push",
    )
    replace_exact(
        ms,
        """    :cond_5
    new-instance v3, Lcom/fgol/game/ConfirmScreen;

    const-string v4, "ALERT"

    new-instance v5, Ljava/lang/StringBuilder;

    invoke-direct {v5}, Ljava/lang/StringBuilder;-><init>()V

    const-string v6, "Unlock will cost\\n"

    invoke-virtual {v5, v6}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;

    move-result-object v5

    sget-object v6, Lcom/fgol/game/MapScreen;->cStartPointCost:[I

    sget v7, Lcom/fgol/game/MapScreen;->startPointId:I

    aget v6, v6, v7

    invoke-virtual {v5, v6}, Ljava/lang/StringBuilder;->append(I)Ljava/lang/StringBuilder;

    move-result-object v5

    const-string v6, " crystals.\\nNot enough crystals!\\nGet more crystals?"

    invoke-virtual {v5, v6}, Ljava/lang/StringBuilder;->append(Ljava/lang/String;)Ljava/lang/StringBuilder;

    move-result-object v5

    invoke-virtual {v5}, Ljava/lang/StringBuilder;->toString()Ljava/lang/String;

    move-result-object v5

    sget-object v6, Lcom/fgol/game/FrontEnd;->gfxMenuYes:Lcom/fgol/lib/gfx/ImageSequence;

    sget-object v7, Lcom/fgol/game/FrontEnd;->gfxMenuNo:Lcom/fgol/lib/gfx/ImageSequence;

    invoke-direct {v3, v4, v5, v6, v7}, Lcom/fgol/game/ConfirmScreen;-><init>(Ljava/lang/String;Ljava/lang/String;Lcom/fgol/lib/gfx/ImageSequence;Lcom/fgol/lib/gfx/ImageSequence;)V

    sput-object v3, Lcom/fgol/game/MapScreen;->dialogNotEnoughCrystals:Lcom/fgol/game/ConfirmScreen;

    .line 176
    sget-object v3, Lcom/fgol/game/MapScreen;->dialogNotEnoughCrystals:Lcom/fgol/game/ConfirmScreen;

    iput-object p0, v3, Lcom/fgol/game/ConfirmScreen;->controlHandler:Lcom/fgol/lib/gui/control/ControlHandler;

    .line 177
    sget-object v3, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    sget-object v4, Lcom/fgol/game/MapScreen;->dialogNotEnoughCrystals:Lcom/fgol/game/ConfirmScreen;

    invoke-virtual {v3, v4}, Lcom/fgol/game/FrontEnd;->pushDialog(Lcom/fgol/lib/gui/layout/ScreenLayout;)V""",
        """    :cond_5
    sget-object v3, Lcom/fgol/game/MapScreen;->cStartPointCost:[I

    sget v4, Lcom/fgol/game/MapScreen;->startPointId:I

    aget v3, v3, v4

    invoke-static {p0, v3}, Lcom/fgol/game/CampaignBridge;->showMapNotEnoughCrystalsDialog(Lcom/fgol/game/MapScreen;I)V""",
        "MapScreen.controlExecuted :cond_5 -> CampaignBridge.showMapNotEnoughCrystalsDialog",
    )

    # 5. MissionManager.smali (drop-zone guard, repeat payout cap, onMissionSuccess + onAction)
    mm = os.path.join(SMALI, r"game\MissionManager.smali")
    replace_exact(
        mm,
        """    const/4 v2, 0x2

    if-lt p1, v2, :cond_0

    .line 1872
    const/16 v2, 0xd

    invoke-virtual {p0, v2}, Lcom/fgol/game/MissionManager;->getMissionByEnum(I)Lcom/fgol/game/Mission;

    move-result-object v0

    .line 1874
    .local v0, "powerplantMission":Lcom/fgol/game/Mission;
    invoke-virtual {v0}, Lcom/fgol/game/Mission;->stopSuccess()V

    .line 1876
    .end local v0    # "powerplantMission":Lcom/fgol/game/Mission;
    :cond_0
    const/4 v2, 0x3

    if-lt p1, v2, :cond_1

    .line 1878
    const/16 v2, 0x1d

    invoke-virtual {p0, v2}, Lcom/fgol/game/MissionManager;->getMissionByEnum(I)Lcom/fgol/game/Mission;

    move-result-object v1

    .line 1880
    .local v1, "radarMission":Lcom/fgol/game/Mission;
    invoke-virtual {v1}, Lcom/fgol/game/Mission;->stopSuccess()V

    .line 1882
    .end local v1    # "radarMission":Lcom/fgol/game/Mission;
    :cond_1""",
        """    const/4 v2, 0x2

    if-lt p1, v2, :cond_0

    const/16 v2, 0xd

    invoke-static {v2}, Lcom/fgol/game/CampaignBridge;->allowDropZoneAutoComplete(I)Z

    move-result v2

    if-eqz v2, :cond_0

    .line 1872
    const/16 v2, 0xd

    invoke-virtual {p0, v2}, Lcom/fgol/game/MissionManager;->getMissionByEnum(I)Lcom/fgol/game/Mission;

    move-result-object v0

    .line 1874
    .local v0, "powerplantMission":Lcom/fgol/game/Mission;
    invoke-virtual {v0}, Lcom/fgol/game/Mission;->stopSuccess()V

    .line 1876
    .end local v0    # "powerplantMission":Lcom/fgol/game/Mission;
    :cond_0
    const/4 v2, 0x3

    if-lt p1, v2, :cond_1

    const/16 v2, 0x1d

    invoke-static {v2}, Lcom/fgol/game/CampaignBridge;->allowDropZoneAutoComplete(I)Z

    move-result v2

    if-eqz v2, :cond_1

    .line 1878
    const/16 v2, 0x1d

    invoke-virtual {p0, v2}, Lcom/fgol/game/MissionManager;->getMissionByEnum(I)Lcom/fgol/game/Mission;

    move-result-object v1

    .line 1880
    .local v1, "radarMission":Lcom/fgol/game/Mission;
    invoke-virtual {v1}, Lcom/fgol/game/Mission;->stopSuccess()V

    .line 1882
    .end local v1    # "radarMission":Lcom/fgol/game/Mission;
    :cond_1""",
        "MissionManager.setStartPoint -> CampaignBridge.allowDropZoneAutoComplete [v3 Patch 2A]",
    )
    replace_exact(
        mm,
        """.method public spawnSuccessCrystals(Lcom/fgol/game/Mission;)V
    .locals 6
    .param p1, "m"    # Lcom/fgol/game/Mission;

    .prologue
    .line 2114
    iget v0, p1, Lcom/fgol/game/Mission;->mSuccessCrystalType:I

    .line 2115
    .local v0, "crystalType":I
    iget v2, p1, Lcom/fgol/game/Mission;->mSuccessCrystalNum:I

    .line 2116
    .local v2, "num":I
    const/high16 v4, 0x20000

    .line 2117
    .local v4, "randomRadius":I
    sget-object v5, Lcom/fgol/game/GameLogic;->player:Lcom/fgol/game/ObjPlayer;

    iget-object v3, v5, Lcom/fgol/game/ObjPlayer;->fpPos:[I

    .line 2118
    .local v3, "playerPos":[I
    const/4 v1, 0x0

    .local v1, "i":I
    :goto_0
    if-ge v1, v2, :cond_0

    .line 2120
    const/4 v5, 0x1

    invoke-static {v3, v0, v4, v4, v5}, Lcom/fgol/game/ObjCrystal;->spawnAtSafeRandomPos([IIIIZ)Lcom/fgol/game/ObjCrystal;

    .line 2118
    add-int/lit8 v1, v1, 0x1

    goto :goto_0

    .line 2122
    :cond_0
    return-void
.end method""",
        """.method public spawnSuccessCrystals(Lcom/fgol/game/Mission;)V
    .locals 0
    .param p1, "m"    # Lcom/fgol/game/Mission;

    .prologue
    invoke-static {p1}, Lcom/fgol/game/CampaignBridge;->spawnMissionSuccessCrystals(Lcom/fgol/game/Mission;)V

    return-void
.end method""",
        "MissionManager.spawnSuccessCrystals -> CampaignBridge.spawnMissionSuccessCrystals [v3 Patch 2B]",
    )
    replace_exact(
        mm,
        "    .line 2040\n    invoke-virtual {p0, p1}, Lcom/fgol/game/MissionManager;->spawnSuccessCrystals(Lcom/fgol/game/Mission;)V",
        "    .line 2040\n    invoke-virtual {p0, p1}, Lcom/fgol/game/MissionManager;->spawnSuccessCrystals(Lcom/fgol/game/Mission;)V\n\n    invoke-static {p1}, Lcom/fgol/game/CampaignBridge;->onVanillaMissionSuccess(Lcom/fgol/game/Mission;)V",
        "MissionManager.onMissionSuccess -> CampaignBridge.onVanillaMissionSuccess",
    )
    replace_exact(
        mm,
        "    .line 2250\n    :cond_0\n    move-object/from16 v0, p0\n\n    move/from16 v1, p3",
        "    .line 2250\n    :cond_0\n    move/from16 v0, p1\n\n    move-object/from16 v1, p2\n\n    invoke-static {v0, v1}, Lcom/fgol/game/CampaignBridge;->onWorldAction(ILcom/fgol/game/GameObj;)V\n\n    move-object/from16 v0, p0\n\n    move/from16 v1, p3",
        "MissionManager.onAction -> CampaignBridge.onWorldAction",
    )

    # 5b. ObjCrystal.smali (one-time static Black Relic filter + claim tracker [v3 Patches 3A/3B])
    oc = os.path.join(SMALI, r"game\ObjCrystal.smali")
    replace_exact(
        oc,
        """    .line 159
    iput v4, p0, Lcom/fgol/game/ObjCrystal;->animState:I

    .line 160
    sget-object v0, Lcom/fgol/game/ObjCrystal;->cfpSize:[I

    iget v5, p0, Lcom/fgol/game/ObjCrystal;->subType:I""",
        """    .line 159
    iput v4, p0, Lcom/fgol/game/ObjCrystal;->animState:I

    invoke-static {p0}, Lcom/fgol/game/CampaignBridge;->filterCrystalSubType(Lcom/fgol/game/ObjCrystal;)I

    move-result v0

    iput v0, p0, Lcom/fgol/game/ObjCrystal;->subType:I

    .line 160
    sget-object v0, Lcom/fgol/game/ObjCrystal;->cfpSize:[I

    iget v5, p0, Lcom/fgol/game/ObjCrystal;->subType:I""",
        "ObjCrystal.initNewObj -> CampaignBridge.filterCrystalSubType [v3 Patch 3A]",
    )
    replace_exact(
        oc,
        """    iget v1, p0, Lcom/fgol/game/ObjCrystal;->subType:I

    aget v2, v0, v1

    add-int/lit8 v2, v2, 0x1

    aput v2, v0, v1

    .line 407
    return-void
.end method""",
        """    iget v1, p0, Lcom/fgol/game/ObjCrystal;->subType:I

    aget v2, v0, v1

    add-int/lit8 v2, v2, 0x1

    aput v2, v0, v1

    invoke-static {p0}, Lcom/fgol/game/CampaignBridge;->onCrystalAwarded(Lcom/fgol/game/ObjCrystal;)V

    .line 407
    return-void
.end method""",
        "ObjCrystal.awardToPlayer -> CampaignBridge.onCrystalAwarded [v3 Patch 3B]",
    )

    # 6. TipScreen.smali (updateControl + wrapTipIndex)
    ts = os.path.join(SMALI, r"game\TipScreen.smali")
    replace_method(
        ts,
        ".method public updateControl()V",
        """.method public updateControl()V
    .locals 0

    .prologue
    invoke-static {p0}, Lcom/fgol/game/CampaignBridge;->updateTipScreen(Lcom/fgol/game/TipScreen;)V

    return-void
.end method""",
        "TipScreen.updateControl -> CampaignBridge.updateTipScreen",
    )
    replace_method(
        ts,
        ".method public controlExecuted(Lcom/fgol/lib/gui/layout/ScreenLayout;Lcom/fgol/lib/gui/control/GuiControl;)V",
        """.method public controlExecuted(Lcom/fgol/lib/gui/layout/ScreenLayout;Lcom/fgol/lib/gui/control/GuiControl;)V
    .locals 1
    .param p1, "container"    # Lcom/fgol/lib/gui/layout/ScreenLayout;
    .param p2, "control"    # Lcom/fgol/lib/gui/control/GuiControl;

    .prologue
    iget-object v0, p0, Lcom/fgol/game/TipScreen;->ctrlNext:Lcom/fgol/lib/gui/control/GuiControl;

    if-ne p2, v0, :cond_0

    iget v0, p0, Lcom/fgol/game/TipScreen;->index:I

    add-int/lit8 v0, v0, 0x1

    iput v0, p0, Lcom/fgol/game/TipScreen;->index:I

    :cond_0
    invoke-static {p0}, Lcom/fgol/game/CampaignBridge;->wrapTipIndex(Lcom/fgol/game/TipScreen;)V

    invoke-virtual {p0}, Lcom/fgol/game/TipScreen;->updateControl()V

    return-void
.end method""",
        "TipScreen.controlExecuted -> CampaignBridge.wrapTipIndex",
    )

    # 7. OptionsScreen.smali (Visible RESET PROGRESS button, native confirm dialog & live save status [v3 Patches 6A/6B/6C])
    opts = os.path.join(SMALI, r"game\OptionsScreen.smali")
    replace_exact(
        opts,
        """    .line 80
    sget-object v0, Lcom/fgol/game/OptionsScreen;->menuButtons:Lcom/fgol/lib/gui/layout/MenuLayout;

    sget-object v1, Lcom/fgol/game/OptionsScreen;->ctrlVibrate:Lcom/fgol/lib/gui/control/GuiControl;

    invoke-virtual {v0, v1}, Lcom/fgol/lib/gui/layout/MenuLayout;->addControl(Lcom/fgol/lib/gui/control/GuiContainer;)V

    .line 81
    invoke-virtual {p0}, Lcom/fgol/game/OptionsScreen;->layout()V""",
        """    .line 80
    sget-object v0, Lcom/fgol/game/OptionsScreen;->menuButtons:Lcom/fgol/lib/gui/layout/MenuLayout;

    sget-object v1, Lcom/fgol/game/OptionsScreen;->ctrlVibrate:Lcom/fgol/lib/gui/control/GuiControl;

    invoke-virtual {v0, v1}, Lcom/fgol/lib/gui/layout/MenuLayout;->addControl(Lcom/fgol/lib/gui/control/GuiContainer;)V

    invoke-static {p0}, Lcom/fgol/game/CampaignBridge;->initOptionsResetButton(Lcom/fgol/game/OptionsScreen;)V

    .line 81
    invoke-virtual {p0}, Lcom/fgol/game/OptionsScreen;->layout()V""",
        "OptionsScreen.<init> -> CampaignBridge.initOptionsResetButton [v3 Patch 6A]",
    )
    replace_exact(
        opts,
        """    .line 109
    :cond_2
    sget-object v0, Lcom/fgol/game/OptionsScreen;->ctrlResetAll:Lcom/fgol/lib/gui/control/GuiControl;

    if-ne p2, v0, :cond_3

    .line 110
    sget-object v0, Lcom/fgol/game/FrontEnd;->instance:Lcom/fgol/game/FrontEnd;

    invoke-virtual {v0}, Lcom/fgol/game/FrontEnd;->defaultOptions()V

    .line 112
    :cond_3
    return-void""",
        """    .line 109
    :cond_2
    invoke-static {p0, p2}, Lcom/fgol/game/CampaignBridge;->handleOptionsControl(Lcom/fgol/game/OptionsScreen;Lcom/fgol/lib/gui/control/GuiControl;)V

    return-void""",
        "OptionsScreen.controlExecuted -> CampaignBridge.handleOptionsControl [v3 Patch 6B]",
    )
    replace_exact(
        opts,
        """.method public open()V
    .locals 1

    .prologue
    .line 85
    const-string v0, "UIFlow-Options"

    invoke-static {v0}, Lcom/fgol/platform/system/Host;->flurryLog(Ljava/lang/String;)V

    .line 86
    invoke-super {p0}, Lcom/fgol/lib/gui/layout/CellLayout;->open()V

    .line 87
    iget-object v0, p0, Lcom/fgol/game/OptionsScreen;->isOptions:Lcom/fgol/lib/gfx/ImageSet;

    invoke-virtual {v0}, Lcom/fgol/lib/gfx/ImageSet;->reloadImages()V

    .line 88
    return-void
.end method""",
        """.method public open()V
    .locals 1

    .prologue
    .line 85
    const-string v0, "UIFlow-Options"

    invoke-static {v0}, Lcom/fgol/platform/system/Host;->flurryLog(Ljava/lang/String;)V

    .line 86
    invoke-super {p0}, Lcom/fgol/lib/gui/layout/CellLayout;->open()V

    .line 87
    iget-object v0, p0, Lcom/fgol/game/OptionsScreen;->isOptions:Lcom/fgol/lib/gfx/ImageSet;

    invoke-virtual {v0}, Lcom/fgol/lib/gfx/ImageSet;->reloadImages()V

    .line 88
    return-void
.end method

.method public paint(Lcom/fgol/platform/graphics/fgolGraphics;)V
    .locals 0
    .param p1, "g"    # Lcom/fgol/platform/graphics/fgolGraphics;

    .prologue
    invoke-super {p0, p1}, Lcom/fgol/lib/gui/layout/CellLayout;->paint(Lcom/fgol/platform/graphics/fgolGraphics;)V

    invoke-static {p0, p1}, Lcom/fgol/game/CampaignBridge;->paintOptionsSaveStatus(Lcom/fgol/game/OptionsScreen;Lcom/fgol/platform/graphics/fgolGraphics;)V

    return-void
.end method""",
        "OptionsScreen.paint -> CampaignBridge.paintOptionsSaveStatus [v3 Patch 6C]",
    )

    # 8. FrontEnd.smali (v4 3 Save Slots Main Menu Button & SaveSlotsScreen [v4 Patches 7A/7B/7C])
    fe = os.path.join(SMALI, r"game\FrontEnd.smali")
    replace_exact(
        fe,
        """    sget-object v0, Lcom/fgol/game/FrontEnd;->mi2:Lcom/fgol/game/MenuImage;

    :goto_1
    iput-object v0, v1, Lcom/fgol/lib/gui/control/GuiControl;->controlImage:Lcom/fgol/lib/gui/control/GuiContainer;

    .line 359
    sget-object v0, Lcom/fgol/game/FrontEnd;->controlAbout:Lcom/fgol/lib/gui/control/GuiControl;""",
        """    sget-object v0, Lcom/fgol/game/FrontEnd;->mi2:Lcom/fgol/game/MenuImage;

    :goto_1
    iput-object v0, v1, Lcom/fgol/lib/gui/control/GuiControl;->controlImage:Lcom/fgol/lib/gui/control/GuiContainer;

    invoke-static {v1}, Lcom/fgol/game/CampaignBridge;->installSaveSlotsMainButton(Lcom/fgol/lib/gui/control/GuiControl;)V

    .line 359
    sget-object v0, Lcom/fgol/game/FrontEnd;->controlAbout:Lcom/fgol/lib/gui/control/GuiControl;""",
        "FrontEnd.setupMenuText -> CampaignBridge.installSaveSlotsMainButton [v4 Patch 7A]",
    )
    replace_exact(
        fe,
        """    sget-object v0, Lcom/fgol/game/FrontEnd;->mi2:Lcom/fgol/game/MenuImage;

    :goto_0
    iput-object v0, v2, Lcom/fgol/lib/gui/control/GuiControl;->controlImage:Lcom/fgol/lib/gui/control/GuiContainer;

    .line 605
    sget-object v2, Lcom/fgol/game/FrontEnd;->controlAchievements:Lcom/fgol/lib/gui/control/GuiControl;""",
        """    sget-object v0, Lcom/fgol/game/FrontEnd;->mi2:Lcom/fgol/game/MenuImage;

    :goto_0
    iput-object v0, v2, Lcom/fgol/lib/gui/control/GuiControl;->controlImage:Lcom/fgol/lib/gui/control/GuiContainer;

    invoke-static {v2}, Lcom/fgol/game/CampaignBridge;->installSaveSlotsMainButton(Lcom/fgol/lib/gui/control/GuiControl;)V

    .line 605
    sget-object v2, Lcom/fgol/game/FrontEnd;->controlAchievements:Lcom/fgol/lib/gui/control/GuiControl;""",
        "FrontEnd.onScreenOpen -> CampaignBridge.installSaveSlotsMainButton [v4 Patch 7B]",
    )
    replace_exact(
        fe,
        """    :cond_5
    sget-object v1, Lcom/fgol/game/FrontEnd;->controlHiScores:Lcom/fgol/lib/gui/control/GuiControl;

    if-ne p2, v1, :cond_6

    .line 719
    sget-object v0, Lcom/fgol/platform/system/Host;->instance:Lcom/fgol/platform/system/Host;

    invoke-virtual {v0}, Lcom/fgol/platform/system/Host;->showFacebookLogin()V

    goto :goto_0""",
        """    :cond_5
    sget-object v1, Lcom/fgol/game/FrontEnd;->controlHiScores:Lcom/fgol/lib/gui/control/GuiControl;

    if-ne p2, v1, :cond_6

    .line 719
    invoke-static {}, Lcom/fgol/game/CampaignBridge;->openSaveSlotsScreen()V

    goto :goto_0""",
        "FrontEnd.controlExecuted -> CampaignBridge.openSaveSlotsScreen [v4 Patch 7C]",
    )

    # 9. v9 Campaign Hooks: Sector Damage Scale, PlaneManager Suppression, Protected NPC (President Hale) & DZ Sanitizer [V9-C1..C4]
    op_v9 = os.path.join(SMALI, r"game\ObjPlayer.smali")
    replace_exact(
        op_v9,
        """    .line 1726
    :cond_1
    sget-object v0, Lcom/fgol/game/ObjPlayer;->game:Lcom/fgol/game/GameLogic;

    iget-boolean v0, v0, Lcom/fgol/game/GameLogic;->scoringLocked:Z

    if-nez v0, :cond_0

    .line 1729
    int-to-long v2, p1""",
        """    .line 1726
    :cond_1
    sget-object v0, Lcom/fgol/game/ObjPlayer;->game:Lcom/fgol/game/GameLogic;

    iget-boolean v0, v0, Lcom/fgol/game/GameLogic;->scoringLocked:Z

    if-nez v0, :cond_0

    invoke-static {p0, p1}, Lcom/fgol/game/CampaignBridge;->scaleIncomingSectorDamage(Lcom/fgol/game/ObjPlayer;I)I

    move-result p1

    if-gtz p1, :cond_v9_sector_dmg_pos

    return-void

    :cond_v9_sector_dmg_pos
    .line 1729
    int-to-long v2, p1""",
        "ObjPlayer.inflictDamage -> CampaignBridge.scaleIncomingSectorDamage [V9-C1]",
    )

    pm_v9 = os.path.join(SMALI, r"game\PlaneManager.smali")
    replace_exact(
        pm_v9,
        """    .line 108
    :cond_1
    sget-object v13, Lcom/fgol/game/PlaneManager;->game:Lcom/fgol/game/GameLogic;

    iget v13, v13, Lcom/fgol/game/GameLogic;->gameState:I

    const/4 v14, 0x2

    if-ne v13, v14, :cond_0

    .line 110
    sget v13, Lcom/fgol/game/TiledLevel;->fpGameCameraY:I""",
        """    .line 108
    :cond_1
    sget-object v13, Lcom/fgol/game/PlaneManager;->game:Lcom/fgol/game/GameLogic;

    iget v13, v13, Lcom/fgol/game/GameLogic;->gameState:I

    const/4 v14, 0x2

    if-ne v13, v14, :cond_0

    invoke-static {}, Lcom/fgol/game/CampaignBridge;->isPlaneSpawnAllowed()Z

    move-result v13

    if-eqz v13, :cond_0

    .line 110
    sget v13, Lcom/fgol/game/TiledLevel;->fpGameCameraY:I""",
        "PlaneManager.process -> CampaignBridge.isPlaneSpawnAllowed [V9-C2]",
    )

    oh_v9 = os.path.join(SMALI, r"game\ObjHuman.smali")
    replace_exact(
        oh_v9,
        """    .line 914
    invoke-virtual {p0}, Lcom/fgol/game/ObjHuman;->isBeingAbducted()Z""",
        """    invoke-static {p0}, Lcom/fgol/game/CampaignBridge;->isProtectedNpc(Lcom/fgol/game/ObjHuman;)Z

    move-result v0

    if-eqz v0, :cond_v9_coll_npc_ok

    return-void

    :cond_v9_coll_npc_ok
    .line 914
    invoke-virtual {p0}, Lcom/fgol/game/ObjHuman;->isBeingAbducted()Z""",
        "ObjHuman.inflictCollDamage -> CampaignBridge.isProtectedNpc [V9-C3A]",
    )
    replace_exact(
        oh_v9,
        """    .line 936
    iget v0, p0, Lcom/fgol/game/ObjHuman;->aiState:I""",
        """    invoke-static {p0}, Lcom/fgol/game/CampaignBridge;->isProtectedNpc(Lcom/fgol/game/ObjHuman;)Z

    move-result v0

    if-eqz v0, :cond_v9_pt_npc_ok

    return-void

    :cond_v9_pt_npc_ok
    .line 936
    iget v0, p0, Lcom/fgol/game/ObjHuman;->aiState:I""",
        "ObjHuman.inflictPointDamage -> CampaignBridge.isProtectedNpc [V9-C3B]",
    )
    replace_exact(
        oh_v9,
        """    .line 856
    .restart local v7    # "horizSquash":Z
    :cond_5
    if-nez v8, :cond_6""",
        """    .line 856
    .restart local v7    # "horizSquash":Z
    :cond_5
    invoke-static {p0}, Lcom/fgol/game/CampaignBridge;->isProtectedNpc(Lcom/fgol/game/ObjHuman;)Z

    move-result v0

    if-nez v0, :cond_2

    if-nez v8, :cond_6""",
        "ObjHuman.processCollDamage -> CampaignBridge.isProtectedNpc [V9-C3C]",
    )

    replace_exact(
        gl,
        """    .local v2, "tl":Lcom/fgol/game/TiledLevel;
    invoke-virtual {v2}, Lcom/fgol/game/TiledLevel;->createSpawners()V

    .line 309""",
        """    .local v2, "tl":Lcom/fgol/game/TiledLevel;
    invoke-virtual {v2}, Lcom/fgol/game/TiledLevel;->createSpawners()V

    invoke-static {}, Lcom/fgol/game/CampaignBridge;->sanitizeDropZoneSpawns()V

    .line 309""",
        "GameLogic.initNewGame -> CampaignBridge.sanitizeDropZoneSpawns [V9-C4]",
    )

    sm_v9 = os.path.join(SMALI, r"game\SpawnerManager.smali")
    replace_exact(
        sm_v9,
        """    sput-object v0, Lcom/fgol/game/SpawnerManager;->crystalSpawnTable:[[I

    .line 723""",
        """    sput-object v0, Lcom/fgol/game/SpawnerManager;->crystalSpawnTable:[[I

    invoke-static {}, Lcom/fgol/game/CampaignBridge;->patchCrystalSpawnTable()V

    .line 723""",
        "SpawnerManager.<clinit> -> CampaignBridge.patchCrystalSpawnTable [V9-C5]",
    )


# ---------------------------------------------------------------------------
# Phase D: Compile Reborn Java Sources -> classes2.dex -> smali_classes2
# ---------------------------------------------------------------------------
def collect_reborn_java_files():
    java_files = []
    if not os.path.isdir(REBORN_SRC):
        return java_files
    for dp, _, fns in os.walk(REBORN_SRC):
        for fn in sorted(fns):
            if fn.endswith(".java"):
                java_files.append(os.path.join(dp, fn))
    return sorted(java_files)


def compile_reborn_java():
    print("\n=== [STEP 5] Compiling Grabatron: REBORN Java -> DEX -> smali_classes2 ===")
    java_files = collect_reborn_java_files()
    if not java_files:
        raise RuntimeError(f"No .java files found under {REBORN_SRC}")
    print(f"  Found {len(java_files)} Reborn Java sources:")
    for jf in java_files:
        rel = os.path.relpath(jf, REBORN_SRC)
        print(f"    - {rel}")

    for tmp_dir in [REBORN_CLASSES, REBORN_DEX, REBORN_SMALI_TMP, SMALI_CLASSES2]:
        if os.path.exists(tmp_dir):
            shutil.rmtree(tmp_dir)
    os.makedirs(REBORN_CLASSES, exist_ok=True)
    os.makedirs(REBORN_DEX, exist_ok=True)

    # 1. javac --release 8
    cp = f"{CLASSPATH_JAR};{ANDROID_JAR}"
    javac_cmd = [
        "javac",
        "--release", "8",
        "-encoding", "UTF-8",
        "-Xlint:all,-options",
        "-cp", cp,
        "-d", REBORN_CLASSES,
    ] + java_files
    run_cmd(javac_cmd, "javac --release 8 (Reborn sources)")

    class_files = []
    for dp, _, fns in os.walk(REBORN_CLASSES):
        for fn in sorted(fns):
            if fn.endswith(".class"):
                p = os.path.join(dp, fn)
                if os.sep + "dlc" + os.sep in p:
                    raise RuntimeError(f"CLEAN-ROOM VIOLATION: legacy dlc class compiled: {p}")
                class_files.append(p)
    print(f"  [OK] Compiled {len(class_files)} .class files (0 legacy com.fgol.dlc classes)")

    # 2. d8 --min-api 24
    d8_cmd = [
        D8_BAT,
        "--min-api", "24",
        "--lib", ANDROID_JAR,
        "--lib", CLASSPATH_JAR,
        "--output", REBORN_DEX,
    ] + class_files
    run_cmd(d8_cmd, "d8 --min-api 24 -> classes.dex")

    dex_path = os.path.join(REBORN_DEX, "classes.dex")
    if not os.path.exists(dex_path):
        raise RuntimeError("d8 did not emit classes.dex")
    print(f"  [OK] classes2.dex built: {os.path.getsize(dex_path):,} bytes")

    # 3. Wrap classes.dex in minimal zip and disassemble cleanly via apktool d -f -r
    dex_zip = os.path.join(REBORN_DEX, "reborn_classes2.zip")
    with zipfile.ZipFile(dex_zip, "w", zipfile.ZIP_STORED) as zf:
        zf.write(dex_path, "classes.dex")

    run_cmd(
        ["java", "-jar", APKTOOL_JAR, "d", "-f", "-r", dex_zip, "-o", REBORN_SMALI_TMP],
        "apktool d -f -r -> smali_classes2",
    )

    src_smali2 = os.path.join(REBORN_SMALI_TMP, "smali")
    if not os.path.isdir(src_smali2):
        raise RuntimeError(f"Expected disassembled smali dir at {src_smali2}")
    shutil.copytree(src_smali2, SMALI_CLASSES2)

    # Confirm zero com/fgol/dlc smali in smali_classes2
    smali2_count = 0
    for dp, _, fns in os.walk(SMALI_CLASSES2):
        for fn in fns:
            if fn.endswith(".smali"):
                smali2_count += 1
                full = os.path.join(dp, fn)
                if os.sep + "dlc" + os.sep in full:
                    raise RuntimeError(f"CLEAN-ROOM VIOLATION: legacy dlc smali found: {full}")
    print(f"  [OK] Populated apktool_out/smali_classes2 ({smali2_count} smali files, 0 legacy dlc)")


# ---------------------------------------------------------------------------
# Phase E: Build, Zipalign & Sign APK
# ---------------------------------------------------------------------------
def build_and_sign_apk():
    print("\n=== [STEP 6] Building, Aligning & Signing Grabatron_Reborn_v9.apk ===")

    # Always delete apktool_out/build before apktool b!
    build_dir = os.path.join(OUT, "build")
    if os.path.exists(build_dir):
        shutil.rmtree(build_dir)
        print("  [OK] Deleted stale apktool_out/build")

    for old_apk in [UNSIGNED_APK, ALIGNED_APK, FINAL_APK, FINAL_APK + ".idsig"]:
        if os.path.exists(old_apk):
            os.remove(old_apk)

    run_cmd(
        ["java", "-jar", APKTOOL_JAR, "b", OUT, "-o", UNSIGNED_APK],
        "apktool b -> grabatron_reborn_unsigned.apk",
    )
    run_cmd(
        [ZIPALIGN_EXE, "-f", "-p", "4", UNSIGNED_APK, ALIGNED_APK],
        "zipalign -f -p 4 -> grabatron_reborn_aligned.apk",
    )
    run_cmd(
        [
            APKSIGNER_BAT, "sign",
            "--ks", KEYSTORE,
            "--ks-pass", "pass:" + os.environ.get("GRABATRON_KS_PASS", "grabatron"),
            "--key-pass", "pass:" + os.environ.get("GRABATRON_KS_PASS", "grabatron"),
            "--ks-key-alias", "grabatron",
            "--out", FINAL_APK,
            ALIGNED_APK,
        ],
        "apksigner sign -> Grabatron_Reborn_v9.apk",
    )

    sz = os.path.getsize(FINAL_APK)
    print(f"  [OK] Signed APK: {FINAL_APK} ({sz:,} bytes / {sz / (1024*1024):.2f} MiB)")


# ---------------------------------------------------------------------------
# Phase F: Complete Verification Suite
# ---------------------------------------------------------------------------
def audit_cross_dex_linker():
    """Verify every Lcom/fgol/... method & field reference across smali + smali_classes2 resolves."""
    print("\n  [AUDIT] Cross-DEX Static Linker (smali + smali_classes2)...")
    class_super = {}
    class_ifaces = {}
    class_methods = {}
    class_fields = {}
    all_classes = set()

    def scan_dir(root_dir):
        if not os.path.isdir(root_dir):
            return []
        files = []
        for dp, _, fns in os.walk(root_dir):
            for fn in fns:
                if fn.endswith(".smali"):
                    files.append(os.path.join(dp, fn))
        return files

    smali_files = scan_dir(os.path.join(OUT, "smali")) + scan_dir(SMALI_CLASSES2)
    cls_re = re.compile(r"^\.class\s+.*?(L[^;\s]+;)")
    sup_re = re.compile(r"^\.super\s+(L[^;\s]+;)")
    imp_re = re.compile(r"^\.implements\s+(L[^;\s]+;)")
    mth_re = re.compile(r"^\.method\s+.*?([^\s(]+\([^\)]*\)[^\s]+)\s*$")
    fld_re = re.compile(r"^\.field\s+.*?([^\s:]+:[^\s=]+)")

    for sf in smali_files:
        cur_cls = None
        methods = set()
        fields = set()
        ifaces = []
        sup = None
        for line in read_text(sf).splitlines():
            if line.startswith(".class "):
                m = cls_re.match(line)
                if m:
                    cur_cls = m.group(1)
            elif line.startswith(".super "):
                m = sup_re.match(line)
                if m:
                    sup = m.group(1)
            elif line.startswith(".implements "):
                m = imp_re.match(line)
                if m:
                    ifaces.append(m.group(1))
            elif line.startswith(".method "):
                m = mth_re.match(line)
                if m:
                    methods.add(m.group(1))
            elif line.startswith(".field "):
                m = fld_re.match(line)
                if m:
                    fields.add(m.group(1))
        if cur_cls:
            all_classes.add(cur_cls)
            class_super[cur_cls] = sup
            class_ifaces[cur_cls] = ifaces
            class_methods[cur_cls] = methods
            class_fields[cur_cls] = fields

    # Resolve external Android/JDK root superclasses cleanly via javap against android.jar
    ext_roots = set()
    for c in all_classes:
        cur = c
        while cur in all_classes:
            cur = class_super.get(cur)
        if cur:
            ext_roots.add(cur)

    ext_methods = {}  # Lcls; -> set of "name(args)ret"
    ext_fields = {}
    ext_super = {}
    ext_ifaces = {}
    ext_queue = list(ext_roots)
    ext_visited = set()

    def load_external_class(desc):
        if desc in ext_visited or not (desc.startswith("L") and desc.endswith(";")):
            return
        ext_visited.add(desc)
        fqcn = desc[1:-1].replace("/", ".")
        res = subprocess.run(
            ["javap", "-p", "-s", "-cp", ANDROID_JAR, fqcn],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
        )
        if res.returncode != 0:
            return
        methods = set()
        fields = set()
        lines = res.stdout.splitlines()
        # Parse superclass & interfaces from header line
        for ln in lines[:4]:
            m_ext = re.search(r"\bextends\s+([^\s{<,]+)", ln)
            if m_ext:
                sup_desc = "L" + m_ext.group(1).replace(".", "/") + ";"
                ext_super[desc] = sup_desc
                if sup_desc not in ext_visited:
                    ext_queue.append(sup_desc)
            m_imp = re.search(r"\bimplements\s+([^{]+)", ln)
            if m_imp:
                ifs = []
                for part in m_imp.group(1).split(","):
                    name = re.sub(r"<.*>", "", part).strip()
                    if name:
                        idsc = "L" + name.replace(".", "/") + ";"
                        ifs.append(idsc)
                        if idsc not in ext_visited:
                            ext_queue.append(idsc)
                ext_ifaces[desc] = ifs
        if desc != "Ljava/lang/Object;" and desc not in ext_super:
            ext_super[desc] = "Ljava/lang/Object;"
            if "Ljava/lang/Object;" not in ext_visited:
                ext_queue.append("Ljava/lang/Object;")
        prev_decl = ""
        for ln in lines:
            s = ln.strip()
            if s.startswith("descriptor:"):
                sig = s.split("descriptor:", 1)[1].strip()
                if "(" in sig:
                    # Method or constructor
                    if "(" in prev_decl:
                        head = prev_decl.split("(", 1)[0].strip()
                        mname = head.split()[-1]
                        if mname == fqcn or mname == fqcn.split(".")[-1]:
                            mname = "<init>"
                        methods.add(f"{mname}{sig}")
                else:
                    # Field
                    head = prev_decl.rstrip(";").split("=")[0].strip()
                    if head:
                        fname = head.split()[-1]
                        fields.add(f"{fname}:{sig}")
            elif s and not s.startswith(("{", "}", "Compiled from", "public class ", "public abstract class ", "public final class ", "public interface ", "class ", "interface ")):
                prev_decl = s
        ext_methods[desc] = methods
        ext_fields[desc] = fields

    while ext_queue:
        load_external_class(ext_queue.pop(0))

    def resolve_member(cls, member, table, ext_table, visited=None):
        if visited is None:
            visited = set()
        if cls in visited:
            return False
        visited.add(cls)
        if cls in all_classes:
            if member in table.get(cls, ()):
                return True
            sup = class_super.get(cls)
            if sup and resolve_member(sup, member, table, ext_table, visited):
                return True
            for iface in class_ifaces.get(cls, ()):
                if resolve_member(iface, member, table, ext_table, visited):
                    return True
            return False
        if cls in ext_visited:
            if member in ext_table.get(cls, ()):
                return True
            sup = ext_super.get(cls)
            if sup and resolve_member(sup, member, table, ext_table, visited):
                return True
            for iface in ext_ifaces.get(cls, ()):
                if resolve_member(iface, member, table, ext_table, visited):
                    return True
            return False
        return False

    invoke_re = re.compile(r"\binvoke-\S+\s+\{[^}]*\},\s*(Lcom/fgol/[^;\s]+;)->([^\s]+)")
    field_ref_re = re.compile(r"\b(?:iget|iput|sget|sput)\S*\s+[^,]+,\s*(?:[^,]+,\s*)?(Lcom/fgol/[^;\s]+;)->([^\s]+)")

    checked_refs = 0
    unresolved = []
    for sf in smali_files:
        rel = os.path.relpath(sf, OUT)
        for lineno, line in enumerate(read_text(sf).splitlines(), 1):
            m = invoke_re.search(line)
            if m:
                tgt_cls, sig = m.group(1), m.group(2)
                checked_refs += 1
                if tgt_cls not in all_classes or not resolve_member(tgt_cls, sig, class_methods, ext_methods):
                    unresolved.append(f"{rel}:{lineno}: METHOD {tgt_cls}->{sig}")
                continue
            mf = field_ref_re.search(line)
            if mf:
                tgt_cls, fld = mf.group(1), mf.group(2)
                checked_refs += 1
                if tgt_cls not in all_classes or not resolve_member(tgt_cls, fld, class_fields, ext_fields):
                    unresolved.append(f"{rel}:{lineno}: FIELD {tgt_cls}->{fld}")

    if unresolved:
        print(f"  [FAIL] {len(unresolved)} unresolved cross-DEX references:")
        for u in unresolved[:30]:
            print("   ", u)
        raise RuntimeError(f"Cross-DEX static linker found {len(unresolved)} unresolved references")
    print(f"  [OK] Cross-DEX static linker: {checked_refs:,} Lcom/fgol/* refs verified across {len(all_classes)} classes (0 unresolved)")


def audit_bitmap_font_ascii():
    """Verify every string literal in scratch/reborn/src/**/*.java obeys universal BitmapFont ASCII."""
    print("\n  [AUDIT] BitmapFont Universal ASCII Charset...")
    java_files = collect_reborn_java_files()
    # Simple Java string-literal parser handling escapes and skipping comments
    violations = []
    total_literals = 0

    for jf in java_files:
        src = read_text(jf)
        rel = os.path.relpath(jf, REBORN_SRC)
        i = 0
        n = len(src)
        line = 1
        while i < n:
            ch = src[i]
            if ch == "\n":
                line += 1
                i += 1
            elif ch == "/" and i + 1 < n and src[i + 1] == "/":
                while i < n and src[i] != "\n":
                    i += 1
            elif ch == "/" and i + 1 < n and src[i + 1] == "*":
                i += 2
                while i + 1 < n and not (src[i] == "*" and src[i + 1] == "/"):
                    if src[i] == "\n":
                        line += 1
                    i += 1
                i += 2
            elif ch == '"':
                start_line = line
                i += 1
                buf = []
                while i < n and src[i] != '"':
                    if src[i] == "\\" and i + 1 < n:
                        nxt = src[i + 1]
                        if nxt == "n":
                            buf.append("\n")
                        elif nxt == "r":
                            buf.append("\r")
                        elif nxt == "t":
                            buf.append("\t")
                        elif nxt == '"':
                            buf.append('"')
                        elif nxt == "\\":
                            buf.append("\\")
                        elif nxt == "u" and i + 5 < n:
                            try:
                                buf.append(chr(int(src[i + 2 : i + 6], 16)))
                                i += 4
                            except ValueError:
                                buf.append(nxt)
                        else:
                            buf.append(nxt)
                        i += 2
                    else:
                        if src[i] == "\n":
                            line += 1
                        buf.append(src[i])
                        i += 1
                i += 1
                lit = "".join(buf)
                total_literals += 1
                bad = sorted(set(c for c in lit if c not in UNIVERSAL_SAFE_CHARS))
                if bad:
                    violations.append((rel, start_line, lit, bad))
            elif ch == "'":
                i += 1
                while i < n and src[i] != "'":
                    if src[i] == "\\" and i + 1 < n:
                        i += 2
                    else:
                        i += 1
                i += 1
            else:
                i += 1

    if violations:
        print(f"  [FAIL] {len(violations)} BitmapFont ASCII violations found:")
        for rel, ln, lit, bad in violations[:30]:
            print(f"    {rel}:{ln}: bad={bad!r} in {lit!r}")
        raise RuntimeError(f"BitmapFont ASCII audit failed with {len(violations)} violations")
    print(f"  [OK] BitmapFont ASCII audit: {total_literals} string literals across {len(java_files)} files (0 violations)")


def verify_apk():
    print("\n=== [STEP 7] Full Grabatron_Reborn_v9.apk Verification Suite ===")
    if not os.path.exists(FINAL_APK):
        raise RuntimeError(f"Final APK not found: {FINAL_APK}")

    # 1. Size strictly < 50 MB
    sz = os.path.getsize(FINAL_APK)
    if sz >= MAX_APK_BYTES:
        raise RuntimeError(f"APK exceeds 50 MB Telegram cap: {sz:,} >= {MAX_APK_BYTES:,}")
    print(f"  [OK] APK size: {sz:,} bytes ({sz / (1024*1024):.2f} MiB) < 50 MB")

    # 2. apksigner verify --verbose --print-certs & cert match vs HD baseline
    res_sig = run_cmd([APKSIGNER_BAT, "verify", "--verbose", "--print-certs", FINAL_APK], "apksigner verify", capture=True)
    if "Verified using v2 scheme (APK Signature Scheme v2): true" not in res_sig.stdout:
        raise RuntimeError("APK Signature Scheme v2 not verified")
    if "Verified using v3 scheme (APK Signature Scheme v3): true" not in res_sig.stdout:
        raise RuntimeError("APK Signature Scheme v3 not verified")
    m_new = re.search(r"Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]+)", res_sig.stdout)
    res_base = run_cmd([APKSIGNER_BAT, "verify", "--print-certs", HD_BASELINE_APK], "apksigner cert baseline", capture=True)
    m_base = re.search(r"Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]+)", res_base.stdout)
    if not m_new or not m_base or m_new.group(1).lower() != m_base.group(1).lower():
        raise RuntimeError(f"Certificate mismatch! new={m_new and m_new.group(1)} base={m_base and m_base.group(1)}")
    print(f"  [OK] apksigner v2+v3 verified, cert SHA-256 matches baseline ({m_new.group(1)[:16]}...)")

    # 3. zipalign -c -v 4
    run_cmd([ZIPALIGN_EXE, "-c", "-v", "4", FINAL_APK], "zipalign -c -v 4", capture=True)
    print("  [OK] zipalign 4-byte alignment verified")

    # 4. aapt2 dump badging
    res_badg = run_cmd([AAPT2_EXE, "dump", "badging", FINAL_APK], "aapt2 dump badging", capture=True)
    for token in ["package: name='com.fgol.grabatron1'", "minSdkVersion:'24'", "targetSdkVersion:'34'", "xlarge"]:
        if token not in res_badg.stdout:
            raise RuntimeError(f"aapt2 badging missing expected token: {token}")
    print("  [OK] aapt2 badging verified (com.fgol.grabatron1, minSdk=24, targetSdk=34, xlargeScreens)")

    # 5. 237/237 vanilla HD res/raw/* parity (baseline + intentional v5 raw_overrides) + assets/reborn/*.webp parity
    base_raws = {}
    with zipfile.ZipFile(HD_BASELINE_APK, "r") as zb:
        for zi in zb.infolist():
            if zi.filename.startswith("res/raw/"):
                base_raws[zi.filename] = (zi.file_size, zi.CRC)

    override_raws = {}
    if os.path.isdir(REBORN_RAW_OVERRIDES):
        for fn in sorted(os.listdir(REBORN_RAW_OVERRIDES)):
            p = os.path.join(REBORN_RAW_OVERRIDES, fn)
            if os.path.isfile(p):
                key = f"res/raw/{fn}"
                if key not in base_raws:
                    raise RuntimeError(f"Unknown raw_override not in baseline: {key}")
                override_raws[key] = (os.path.getsize(p), crc32_file(p))
    expected_raws = dict(base_raws)
    expected_raws.update(override_raws)

    packed_webps = {}
    if os.path.isdir(REBORN_ASSETS_PACKED):
        for fn in sorted(os.listdir(REBORN_ASSETS_PACKED)):
            if fn.lower().endswith(".webp"):
                p = os.path.join(REBORN_ASSETS_PACKED, fn)
                packed_webps[f"assets/reborn/{fn}"] = (os.path.getsize(p), crc32_file(p))

    with zipfile.ZipFile(FINAL_APK, "r") as zf:
        apk_entries = {zi.filename: (zi.file_size, zi.CRC) for zi in zf.infolist()}

        # Check HD raw parity (baseline + intentional v5 raw_overrides)
        apk_raws = {k: v for k, v in apk_entries.items() if k.startswith("res/raw/")}
        if apk_raws != expected_raws:
            missing = set(expected_raws) - set(apk_raws)
            extra = set(apk_raws) - set(expected_raws)
            diff = [k for k in expected_raws if k in apk_raws and apk_raws[k] != expected_raws[k]]
            raise RuntimeError(f"HD raw mismatch! missing={len(missing)} extra={len(extra)} diff={diff}")
        print(f"  [OK] Vanilla HD texture parity: {len(apk_raws) - len(override_raws)}/{EXPECTED_HD_RAW_COUNT} baseline + {len(override_raws)}/{len(override_raws)} v5 clean raw_overrides bit-for-bit CRC+size match")

        # Check packed assets/reborn/*.webp parity + uncompressed STORED (method=0)
        apk_reborn_assets = {k: v for k, v in apk_entries.items() if k.startswith("assets/reborn/")}
        if apk_reborn_assets != packed_webps:
            missing = set(packed_webps) - set(apk_reborn_assets)
            extra = set(apk_reborn_assets) - set(packed_webps)
            diff = [k for k in packed_webps if k in apk_reborn_assets and apk_reborn_assets[k] != packed_webps[k]]
            raise RuntimeError(f"assets/reborn mismatch! missing={missing} extra={extra} diff={diff}")
        compressed_webps = [
            zi.filename for zi in zf.infolist()
            if zi.filename.startswith("assets/reborn/") and zi.compress_type != zipfile.ZIP_STORED
        ]
        if compressed_webps:
            raise RuntimeError(f"assets/reborn/*.webp not STORED (method=0): {compressed_webps}")
        print(f"  [OK] Custom HD WebP assets parity: {len(apk_reborn_assets)}/{len(packed_webps)} present, CRC-verified & STORED (method=0)")

        # Extract classes.dex & classes2.dex for dexdump + clean-room check
        dex_tmp = os.path.join(REBORN_DEX, "verify_extracted")
        if os.path.exists(dex_tmp):
            shutil.rmtree(dex_tmp)
        os.makedirs(dex_tmp, exist_ok=True)
        dex_names = [n for n in ["classes.dex", "classes2.dex"] if n in apk_entries]
        if len(dex_names) != 2:
            raise RuntimeError(f"Expected classes.dex + classes2.dex, found {dex_names}")
        for dn in dex_names:
            out_dex = os.path.join(dex_tmp, dn)
            with zf.open(dn, "r") as src_f, open(out_dex, "wb") as out_f:
                shutil.copyfileobj(src_f, out_f)
            res_dd = run_cmd([DEXDUMP_EXE, "-d", out_dex], f"dexdump -d {dn}", capture=True)
            if "Lcom/fgol/dlc/" in res_dd.stdout:
                raise RuntimeError(f"CLEAN-ROOM VIOLATION: {dn} contains legacy Lcom/fgol/dlc/ classes!")
            lines = res_dd.stdout.count("\n")
            print(f"  [OK] {dn}: {os.path.getsize(out_dex):,} B, dexdump exit 0 ({lines:,} lines), 0 legacy dlc refs")

    # 6. Cross-DEX static linker audit
    audit_cross_dex_linker()

    # 7. BitmapFont universal ASCII charset audit
    audit_bitmap_font_ascii()

    # 8. JADX decompilation audit
    if os.path.exists(VERIFY_JADX_DIR):
        shutil.rmtree(VERIFY_JADX_DIR)
    res_jadx = run_cmd(
        [JADX_BAT, "-d", VERIFY_JADX_DIR, "--no-res", FINAL_APK],
        "jadx decompile -> verify_reborn_v9_jadx",
        check=False,
        capture=True,
    )
    jadx_out = (res_jadx.stdout or "") + "\n" + (res_jadx.stderr or "")
    m_err = re.search(r"finished with errors, count:\s*(\d+)", jadx_out)
    err_cnt = int(m_err.group(1)) if m_err else 0
    print(f"  [INFO] JADX finished (exit={res_jadx.returncode}, error_count={err_cnt}) -> {VERIFY_JADX_DIR}")
    if err_cnt > 0:
        for line in jadx_out.splitlines():
            if "ERROR" in line or "WARN" in line:
                print("   ", line)

    print("\n============================================================")
    print("  ALL GRABATRON: REBORN VERIFICATION GATES PASSED!")
    print("============================================================")


# ---------------------------------------------------------------------------
# Entrypoint
# ---------------------------------------------------------------------------
def main():
    parser = argparse.ArgumentParser(description="Grabatron: REBORN Clean-Room Build Integrator")
    parser.add_argument("--dry-check", action="store_true", help="Verify pristine backup, HD baseline & toolchain only")
    parser.add_argument("--patch", action="store_true", help="Restore clean base, stage assets & apply smali/manifest patches")
    parser.add_argument("--compile", action="store_true", help="Compile scratch/reborn/src/**/*.java into smali_classes2")
    parser.add_argument("--build", action="store_true", help="Run apktool b + zipalign + apksigner")
    parser.add_argument("--verify", action="store_true", help="Run full verification suite on Grabatron_Reborn_v9.apk")
    parser.add_argument("--all", action="store_true", help="Run full clean-room build + verification end-to-end")
    args = parser.parse_args()

    if not any([args.dry_check, args.patch, args.compile, args.build, args.verify, args.all]):
        parser.print_help()
        sys.exit(1)

    verify_backup_and_toolchain()

    if args.dry_check:
        print("\n[DONE] Dry-check passed cleanly.")
        return

    if args.patch or args.all:
        restore_clean_base()
        stage_reborn_assets()
        patch_manifest_and_resources()
        patch_renderer_hooks()
        patch_platform_hooks()
        patch_ship_hooks()
        patch_boss_hooks()
        patch_campaign_hooks()
        print(f"\n[OK] Patch stage complete ({patch_count} verified text/method patches applied)")

    if args.compile or args.all:
        compile_reborn_java()

    if args.build or args.all:
        build_and_sign_apk()

    if args.verify or args.all:
        verify_apk()


if __name__ == "__main__":
    main()
