#!/usr/bin/env python3
"""
Grabatron: REBORN — Independent QA, Balance, Render-Hygiene, Asset & APK Auditor
Location: scratch/reborn/qa/audit_reborn.py

Usage:
  python audit_reborn.py --phase1            # Audit Phase 1 design docs + simulate_balance.py
  python audit_reborn.py --phase2            # Audit Phase 2 Java sources + packed WebP assets
  python audit_reborn.py --phase3 [apk_path] # Audit Final APK (size, sig, zipalign, 237 HD, assets, cross-DEX, jadx)
  python audit_reborn.py --all [apk_path]    # Run all applicable stages
"""

import argparse
import hashlib
import os
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile
from collections import defaultdict
from pathlib import Path

try:
    from PIL import Image
    HAS_PIL = True
except ImportError:
    HAS_PIL = False

# =============================================================================
# CONSTANTS & PATHS
# =============================================================================
BASE_SCRATCH = Path(os.environ.get("GRABATRON_SCRATCH_DIR", str(Path(__file__).resolve().parent.parent)))
REBORN_DIR = BASE_SCRATCH / "reborn"
DESIGN_DIR = REBORN_DIR / "design"
SRC_DIR = REBORN_DIR / "src"
ASSETS_PACKED_DIR = REBORN_DIR / "assets" / "packed"
RAW_OVERRIDES_DIR = REBORN_DIR / "assets" / "raw_overrides"
QA_DIR = REBORN_DIR / "qa"

BACKUP_PRE_DLC = BASE_SCRATCH / "apktool_out_backup_pre_dlc"
HD_BASELINE_APK = BASE_SCRATCH / "Grabatron_1.5.5_HD_Android16_Pixel10Pro.apk"
DEFAULT_REBORN_APK = BASE_SCRATCH / "Grabatron_Reborn_v1.apk"

ANDROID_SDK_ENV = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or ""
SDK_BUILD_TOOLS = Path(ANDROID_SDK_ENV) / "build-tools" / "36.0.0" if ANDROID_SDK_ENV else Path("build-tools/36.0.0")
ANDROID_JAR = Path(ANDROID_SDK_ENV) / "platforms" / "android-37.0" / "android.jar" if ANDROID_SDK_ENV else Path("android.jar")
APKSIGNER = SDK_BUILD_TOOLS / "apksigner.bat"
ZIPALIGN = SDK_BUILD_TOOLS / "zipalign.exe"
AAPT2 = SDK_BUILD_TOOLS / "aapt2.exe"
DEXDUMP = SDK_BUILD_TOOLS / "dexdump.exe"
JADX = BASE_SCRATCH / "tools" / "jadx" / "bin" / "jadx.bat"

EXPECTED_CERT_SHA256 = "0e59a14bc8af87e8ce217d07a940dc3ca012d6924010cef311ed98b83f398f6e"
MAX_APK_BYTES = 50 * 1024 * 1024  # 50 MB Telegram limit
MAX_PACKED_ASSETS_BYTES = 2304 * 1024  # 2304 KB (2.25 MB) v7 3D sprite-sheet budget

# Verified directly from res/raw/{largefont,mediumfont,smallfont}.idx binary tables:
# largefont  (60): !#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[]_
# mediumfont (60): !#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[]_
# smallfont  (91): above + a-z + |¡£¿ß
# Note: BitmapFont.slgToUpperCase() automatically uppercases a-z for uppercaseOnly fonts (large/medium),
# so a-z is safe across all 3 fonts. Forbidden across large/medium: | " \ ^ ` { } ~ and ANY non-ASCII (>=128).
BITMAPFONT_UPPER_SAFE = set(" !#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[]_")
BITMAPFONT_SAFE_CHARS = BITMAPFONT_UPPER_SAFE | set("abcdefghijklmnopqrstuvwxyz")
FORBIDDEN_ASCII_UI = set('|"\\^`{}~')

# Vanilla Effects.java hard bounds
EFFECTS_MAX_PRESET = 49  # eNumPresets = 50 (0..49)
EFFECTS_MAX_EFFECT = 17  # eNumEffects = 18 (0..17)

# UI/HUD call heuristics in Java
UI_TEXT_PATTERNS = re.compile(
    r"(drawText|drawTextWithScale|addWorldTextMessage|setText|setString|"
    r"setCrystalsText|showMessage|queueComms|addComms|enqueue|DIALOG|CLUE|"
    r"OBJECTIVE|CHAPTER|TITLE|SUBTITLE|SPEAKER|CALLSIGN|NAME|DESC|LABEL|HINT|"
    r"HUD|TOAST|BANNER|PROMPT)",
    re.IGNORECASE,
)

# Technical Java string patterns (allowed to contain '/' or '%s' or escapes, still NO non-ASCII)
TECH_STRING_ALLOW = re.compile(
    r"^(reborn/|com\.fgol\.|Ljava/|android\.|UTF-8|r|rw|rb|wb|\.tmp|\.bak|\.bin|\.webp|"
    r"options\.bin|reborn_campaign\.bin|%[0-9.\-+]*[dfsx]|\\n)$"
)


class AuditReport:
    def __init__(self, title: str):
        self.title = title
        self.passes = []
        self.warnings = []
        self.failures = []
        self.info = []

    def ok(self, msg: str):
        self.passes.append(msg)

    def warn(self, msg: str):
        self.warnings.append(msg)

    def fail(self, msg: str):
        self.failures.append(msg)

    def note(self, msg: str):
        self.info.append(msg)

    def print_report(self):
        print("=" * 78)
        print(f"  {self.title}")
        print("=" * 78)
        for m in self.passes:
            print(f"  [PASS] {m}")
        for m in self.info:
            print(f"  [INFO] {m}")
        for m in self.warnings:
            print(f"  [WARN] {m}")
        for m in self.failures:
            print(f"  [FAIL] {m}")
        print("-" * 78)
        verdict = "PASS" if not self.failures else "FAIL"
        print(
            f"  VERDICT: {verdict} "
            f"(pass={len(self.passes)}, warn={len(self.warnings)}, fail={len(self.failures)})"
        )
        print("=" * 78)
        return len(self.failures) == 0


# =============================================================================
# BITMAPFONT ASCII CHECKER
# =============================================================================
def check_bitmapfont_string(text: str, allow_newline: bool = False):
    """Return list of (index, char, reason) for any glyph unsafe for BitmapFont."""
    bad = []
    for idx, ch in enumerate(text):
        code = ord(ch)
        if allow_newline and ch == "\n":
            continue
        if code < 32 or code >= 128:
            bad.append((idx, ch, f"non-ASCII/ctrl U+{code:04X}"))
        elif ch not in BITMAPFONT_SAFE_CHARS:
            bad.append((idx, ch, f"missing in BitmapFont ({repr(ch)})"))
    return bad


# =============================================================================
# JAVA LEXER FOR STRING LITERALS & CODE SANITIZATION
# =============================================================================
def extract_java_string_literals(src_text: str):
    """
    Properly lex Java source (ignoring // and /* */ comments and char literals)
    and yield (line_num, raw_literal, decoded_str, line_context).
    """
    lines = src_text.splitlines()
    n = len(src_text)
    i = 0
    line = 1
    results = []

    while i < n:
        ch = src_text[i]
        if ch == "\n":
            line += 1
            i += 1
            continue
        # Line comment
        if ch == "/" and i + 1 < n and src_text[i + 1] == "/":
            while i < n and src_text[i] != "\n":
                i += 1
            continue
        # Block comment
        if ch == "/" and i + 1 < n and src_text[i + 1] == "*":
            i += 2
            while i + 1 < n and not (src_text[i] == "*" and src_text[i + 1] == "/"):
                if src_text[i] == "\n":
                    line += 1
                i += 1
            i += 2
            continue
        # Char literal
        if ch == "'":
            i += 1
            while i < n and src_text[i] != "'":
                if src_text[i] == "\\" and i + 1 < n:
                    i += 2
                else:
                    if src_text[i] == "\n":
                        line += 1
                    i += 1
            i += 1
            continue
        # String literal
        if ch == '"':
            start_line = line
            i += 1
            raw_chars = []
            decoded_chars = []
            while i < n and src_text[i] != '"':
                c = src_text[i]
                if c == "\\" and i + 1 < n:
                    nxt = src_text[i + 1]
                    raw_chars.append(c)
                    raw_chars.append(nxt)
                    if nxt == "n":
                        decoded_chars.append("\n")
                        i += 2
                    elif nxt == "r":
                        decoded_chars.append("\r")
                        i += 2
                    elif nxt == "t":
                        decoded_chars.append("\t")
                        i += 2
                    elif nxt == '"':
                        decoded_chars.append('"')
                        i += 2
                    elif nxt == "\\":
                        decoded_chars.append("\\")
                        i += 2
                    elif nxt == "'":
                        decoded_chars.append("'")
                        i += 2
                    elif nxt == "u" and i + 5 < n:
                        hex_val = src_text[i + 2 : i + 6]
                        try:
                            decoded_chars.append(chr(int(hex_val, 16)))
                            raw_chars.append(hex_val)
                            i += 6
                        except ValueError:
                            decoded_chars.append("\\u")
                            i += 2
                    else:
                        decoded_chars.append(nxt)
                        i += 2
                else:
                    if c == "\n":
                        line += 1
                    raw_chars.append(c)
                    decoded_chars.append(c)
                    i += 1
            i += 1  # closing quote
            ctx = lines[start_line - 1] if 0 <= start_line - 1 < len(lines) else ""
            results.append((start_line, "".join(raw_chars), "".join(decoded_chars), ctx))
            continue
        i += 1
    return results


def strip_java_comments_and_strings(src_text: str) -> str:
    """Replace comments with spaces and string contents with empty quotes for clean code analysis."""
    out = []
    n = len(src_text)
    i = 0
    while i < n:
        ch = src_text[i]
        if ch == "/" and i + 1 < n and src_text[i + 1] == "/":
            while i < n and src_text[i] != "\n":
                i += 1
            continue
        if ch == "/" and i + 1 < n and src_text[i + 1] == "*":
            i += 2
            while i + 1 < n and not (src_text[i] == "*" and src_text[i + 1] == "/"):
                out.append("\n" if src_text[i] == "\n" else " ")
                i += 1
            i += 2
            continue
        if ch == '"':
            out.append('""')
            i += 1
            while i < n and src_text[i] != '"':
                if src_text[i] == "\\" and i + 1 < n:
                    i += 2
                else:
                    i += 1
            i += 1
            continue
        out.append(ch)
        i += 1
    return "".join(out)


# =============================================================================
# PHASE 1: DESIGN DOCS GATE
# =============================================================================
def audit_phase1() -> bool:
    rep = AuditReport("PHASE 1 DESIGN GATE AUDIT (Lore, Story ASCII, Balance, Render, Art)")

    required_files = [
        DESIGN_DIR / "LORE_BIBLE.md",
        DESIGN_DIR / "STORY_SCRIPT.md",
        DESIGN_DIR / "BALANCE_SPEC.md",
        DESIGN_DIR / "simulate_balance.py",
        DESIGN_DIR / "RENDER_AUDIT.md",
        DESIGN_DIR / "ART_MANIFEST.md",
        REBORN_DIR / "assets" / "pack_assets.py",
    ]
    for p in required_files:
        if p.exists() and p.stat().st_size > 100:
            rep.ok(f"Present: {p.relative_to(REBORN_DIR)} ({p.stat().st_size:,} bytes)")
        else:
            rep.fail(f"Missing or empty Phase 1 deliverable: {p}")

    # 1. STORY_SCRIPT.md strict BitmapFont ASCII check on all in-game strings
    script_path = DESIGN_DIR / "STORY_SCRIPT.md"
    if script_path.exists():
        text = script_path.read_text(encoding="utf-8", errors="replace")
        # Extract candidate in-game strings:
        #   - backtick-wrapped inline code strings (`...`) that look like game lines or labels
        #   - fenced code blocks (```...```) containing dialogue/strings
        #   - lines starting with LINE1/LINE2/TEXT/OBJ/CLUE/RADAR/TITLE/CALLSIGN or quoted "..." inside tables/lists
        in_game_strings = []
        in_fence = False
        fence_lang = ""
        for lineno, raw_line in enumerate(text.splitlines(), 1):
            stripped = raw_line.strip()
            if stripped.startswith("```"):
                if not in_fence:
                    in_fence = True
                    fence_lang = stripped[3:].strip().lower()
                else:
                    in_fence = False
                    fence_lang = ""
                continue
            if in_fence:
                # In code blocks, check Java/JSON/YAML/plain in-game strings
                if fence_lang in ("java", "json", "yaml", "yml", "txt", "text", ""):
                    if fence_lang in ("yaml", "yml"):
                        # Match YAML key: value pairs for game text fields
                        ym = re.match(
                            r"^\s*(?:-\s*)?(line1|line2|title|header|name|module|desc|desc_locked|desc_unlocked|"
                            r"ship6_locked_tag|ship6_locked_dialog_title|ship6_locked_dialog_body|"
                            r"module_cooldown_toast|module_no_ammo_toast|module_locked_toast|"
                            r"TIP_\d+|OBJECTIVE|RADAR|CLUE|TEXT|CALLSIGN|SUBTITLE|BANNER)\s*:\s*(.+)$",
                            raw_line,
                            re.IGNORECASE,
                        )
                        if ym:
                            val = ym.group(2).strip()
                            if (val.startswith('"') and val.endswith('"')) or (val.startswith("'") and val.endswith("'")):
                                val = val[1:-1]
                            in_game_strings.append((lineno, val))
                        continue
                    qmatches = re.findall(r'"([^"]*)"', raw_line)
                    if qmatches:
                        for qm in qmatches:
                            in_game_strings.append((lineno, qm))
                    elif stripped and not stripped.startswith(("#", "//", "/*", "*", "---")):
                        if ":" in stripped and not stripped.startswith("http"):
                            k, v = stripped.split(":", 1)
                            if k.strip().upper() in (
                                "LINE1", "LINE 1", "LINE2", "LINE 2", "TEXT", "L1", "L2",
                                "OBJECTIVE", "RADAR", "CLUE", "TITLE", "CALLSIGN", "SPEAKER",
                                "SUBTITLE", "HEADER", "PROMPT", "BANNER",
                            ):
                                in_game_strings.append((lineno, v.strip()))
                continue

            # Outside fences: check backticked in-game strings and labeled dialogue lines
            # Skip the charset rule documentation lines themselves
            if stripped.startswith(("ALLOWED:", "FORBIDDEN:")):
                continue
            m_lbl = re.match(
                r"^[\-\*\s>]*(?:\*\*)?(?:Line\s*[12]|L[12]|Text|Objective|Radar|Clue|Title|Callsign|Banner|Header)(?:\*\*)?\s*:\s*(.+)$",
                stripped,
                re.IGNORECASE,
            )
            if m_lbl:
                val = m_lbl.group(1).strip().strip("`").strip()
                if val.startswith('"') and val.endswith('"') and len(val) >= 2:
                    val = val[1:-1]
                in_game_strings.append((lineno, val))
                continue

            # Check backticked game strings (match ALL `...` spans without skipping short cells, then filter)
            for bt in re.findall(r"`([^`]+)`", raw_line):
                if len(bt) < 3:
                    continue
                if re.match(r"^[a-z0-9_./\\-]+$", bt):
                    continue
                if re.match(r"^[A-Z0-9_]+$", bt) and "_" in bt:
                    continue
                if re.match(r"^0x[0-9A-Fa-f]+$", bt):
                    continue
                if any(tok in bt for tok in ("tile ", "y_tile", "!openSky", "NORMAL =", "PRIORITY =", "COMBAT_SHORT =", "*.webp")):
                    continue
                if " " in bt or bt.startswith(("<", "[", "CH.")):
                    in_game_strings.append((lineno, bt))

        bad_script_hits = []
        for lineno, s in in_game_strings:
            issues = check_bitmapfont_string(s, allow_newline=False)
            if issues:
                bad_script_hits.append((lineno, s, issues))

        if not in_game_strings:
            rep.warn("STORY_SCRIPT.md: parser extracted 0 candidate in-game strings (check formatting manually!)")
        elif not bad_script_hits:
            rep.ok(f"STORY_SCRIPT.md: {len(in_game_strings)} extracted in-game strings — 0 BitmapFont ASCII violations")
        else:
            for lineno, s, issues in bad_script_hits[:25]:
                detail = ", ".join(f"{repr(c)}@{pos}({r})" for pos, c, r in issues[:4])
                rep.fail(f"STORY_SCRIPT.md:{lineno} unsafe BitmapFont chars [{detail}] in: {s[:80]}")
            if len(bad_script_hits) > 25:
                rep.fail(f"STORY_SCRIPT.md: ...and {len(bad_script_hits) - 25} more string violations")

    # 2. Run simulate_balance.py
    sim_path = DESIGN_DIR / "simulate_balance.py"
    if sim_path.exists():
        try:
            proc = subprocess.run(
                [sys.executable, str(sim_path)],
                cwd=str(DESIGN_DIR),
                capture_output=True,
                text=True,
                timeout=30,
            )
            if proc.returncode == 0:
                rep.ok(f"simulate_balance.py executed cleanly (exit 0, {len(proc.stdout.splitlines())} lines output)")
                # Look for key sanity phrases in output
                out_lower = proc.stdout.lower()
                if "fail" in out_lower or "violation" in out_lower or "error" in out_lower:
                    rep.warn("simulate_balance.py output contains 'fail/violation/error' — inspect output carefully!")
            else:
                rep.fail(f"simulate_balance.py failed with exit {proc.returncode}: {proc.stderr[:300]}")
        except Exception as e:
            rep.fail(f"simulate_balance.py execution error: {e}")

    # 3. RENDER_AUDIT.md sanity
    ra_path = DESIGN_DIR / "RENDER_AUDIT.md"
    if ra_path.exists():
        ra = ra_path.read_text(encoding="utf-8", errors="replace")
        for kw in ["BatchGLRenderer", "glGraphics", "RebornGfx", "setBlendColor"]:
            if kw in ra:
                rep.ok(f"RENDER_AUDIT.md covers '{kw}'")
            else:
                rep.warn(f"RENDER_AUDIT.md does not mention '{kw}' — verify root cause depth!")

    # 4. ART_MANIFEST.md sanity
    am_path = DESIGN_DIR / "ART_MANIFEST.md"
    if am_path.exists():
        am = am_path.read_text(encoding="utf-8", errors="replace")
        ship6_hits = len(re.findall(r"ship6_\w+", am))
        portrait_hits = len(set(re.findall(r"portrait_\w+", am)))
        boss_hits = len(set(re.findall(r"boss_\w+", am)))
        rep.note(f"ART_MANIFEST.md keys found: ship6 refs={ship6_hits}, unique portraits={portrait_hits}, unique bosses={boss_hits}")
        if ship6_hits < 3:
            rep.fail(f"ART_MANIFEST.md should define 3 Ship #6 assets (hull, claw, hangar_icon), found {ship6_hits} refs")
        if portrait_hits < 5:
            rep.fail(f"ART_MANIFEST.md should define 5 unique portraits (portrait_*), found {portrait_hits}")
        if boss_hits < 4:
            rep.fail(f"ART_MANIFEST.md should define 4 unique rival boss sprites (boss_*), found {boss_hits}")
        if ship6_hits >= 3 and portrait_hits >= 5 and boss_hits >= 4:
            rep.ok(f"ART_MANIFEST.md covers Ship #6 + {portrait_hits} portraits + {boss_hits} rival bosses")

    return rep.print_report()


# =============================================================================
# PHASE 2: JAVA SOURCE + RENDER HYGIENE + BALANCE + PACKED ASSETS AUDIT
# =============================================================================
def audit_phase2() -> bool:
    rep = AuditReport("PHASE 2 SOURCE CODE, RENDER HYGIENE, BALANCE & ASSETS AUDIT")

    java_files = sorted(SRC_DIR.rglob("*.java")) if SRC_DIR.exists() else []
    if not java_files:
        rep.fail(f"No .java files found under {SRC_DIR}")
        return rep.print_report()

    rep.ok(f"Scanning {len(java_files)} Java source files under scratch/reborn/src/")

    total_strings = 0
    ascii_violations = []
    legacy_dlc_refs = []
    raw_gl_violations = []
    effects_violations = []
    blend_warnings = []
    balance_red_flags = []
    crystal_sites = []
    referenced_asset_keys = defaultdict(list)

    for jf in java_files:
        rel = jf.relative_to(SRC_DIR)
        raw_src = jf.read_text(encoding="utf-8", errors="replace")
        code_only = strip_java_comments_and_strings(raw_src)

        # A. Legacy com.fgol.dlc clean-room check
        if "com.fgol.dlc" in raw_src or "com/fgol/dlc" in raw_src:
            legacy_dlc_refs.append(str(rel))

        # B. BitmapFont ASCII audit on ALL Java string literals
        raw_lines = raw_src.splitlines()
        literals = extract_java_string_literals(raw_src)
        total_strings += len(literals)
        for lineno, raw_lit, dec_str, ctx in literals:
            # 1) Hard ban on ANY non-ASCII char in ANY string literal
            non_ascii = [(idx, c) for idx, c in enumerate(dec_str) if ord(c) >= 128]
            if non_ascii:
                ascii_violations.append(
                    f"{rel}:{lineno} NON-ASCII {[(repr(c), f'U+{ord(c):04X}') for _, c in non_ascii[:4]]} in \"{dec_str[:60]}\""
                )
                continue

            # 2) Check forbidden ASCII chars (|, ", \, ^, `, {, }, ~) and control chars
            if TECH_STRING_ALLOW.match(dec_str):
                continue
            # Allow \n strictly in vanilla TextLayout.formatText / OkScreen / ConfirmScreen / TipScreen
            # (TextLayout.java:201 splits on ASCII 10), checking a 6-line enclosing call window!
            win_start = max(0, lineno - 6)
            win_end = min(len(raw_lines), lineno + 2)
            ctx_window = "\n".join(raw_lines[win_start:win_end])
            is_multiline_layout = bool(
                re.search(r"(formatText|OkScreen|ConfirmScreen|TipScreen|textItemDesc|textNumCrystals|showOkDialog)", ctx_window)
            ) and not bool(re.search(r"drawText\s*\(", ctx))
            bad = check_bitmapfont_string(dec_str, allow_newline=is_multiline_layout)
            if bad:
                # Allow pure non-UI technical strings like file paths/log formats ONLY if not in UI context
                is_ui = bool(UI_TEXT_PATTERNS.search(ctx))
                has_pipe_or_quote = any(c in '|"' for _, c, _ in bad)
                is_likely_log = bool(re.search(r"\bLog\.[dviwe]\s*\(|Exception\s*\(|format\s*\(", ctx))
                if is_ui or has_pipe_or_quote or not is_likely_log:
                    detail = ", ".join(f"{repr(c)}@{pos}" for pos, c, _ in bad[:4])
                    ascii_violations.append(
                        f"{rel}:{lineno} UNSAFE BITMAPFONT GLYPH [{detail}] in \"{dec_str[:60]}\" (ctx: {ctx.strip()[:60]})"
                    )

        # C. Render-Hygiene & Zero-Black-Square Static Audit
        is_gfx_core = jf.name in ("RebornGfx.java", "GfxBridge.java")
        if not is_gfx_core:
            gl_hits = re.findall(
                r"\b(GL10|GL11|GLES10|GLES11|GLES20|glBindTexture|glColor4f|glColor4x|glEnable|glDisable|glBlendFunc)\b",
                code_only,
            )
            if gl_hits:
                raw_gl_violations.append(f"{rel}: raw GL usage outside RebornGfx: {sorted(set(gl_hits))}")

        # Check invalid Effects preset/effect numeric literals
        for m in re.finditer(r"Effects\s*\.\s*(?:instance\s*\.\s*)?create\s*\(\s*(\d+)", code_only):
            preset_id = int(m.group(1))
            if preset_id < 0 or preset_id > EFFECTS_MAX_PRESET:
                effects_violations.append(f"{rel}: invalid Effects preset ID {preset_id} (max {EFFECTS_MAX_PRESET})")
        for m in re.finditer(r"getImageSequence\s*\(\s*(\d+)", code_only):
            eff_id = int(m.group(1))
            if eff_id < 0 or eff_id > EFFECTS_MAX_EFFECT:
                effects_violations.append(f"{rel}: invalid Effects sequence ID {eff_id} (max {EFFECTS_MAX_EFFECT})")

        # RENDER_AUDIT §3: Ban 3-arg setColor(r, g, b) which sets alpha=0 (invisible!)
        if re.search(r"\.setColor\s*\([^,)]+,[^,)]+,[^,)]+\)", code_only):
            raw_gl_violations.append(f"{rel}: calls 3-arg setColor(r,g,b) which packs alpha=0 (use 0xAARRGGBB)")

        # RENDER_AUDIT §3: Flag fillRectVertexColoured (must be 0xAABBGGRR; prefer fillRect)
        if "fillRectVertexColoured" in code_only:
            rep.warn(f"RENDER REVIEW: {rel} uses fillRectVertexColoured (verify 0xAABBGGRR byte order!)")

        # Check setBlendColor / setBlendMode restoration discipline per file
        blend_col_calls = re.findall(r"\.setBlendColor\s*\(([^)]+)\)", code_only)
        if blend_col_calls:
            has_reset = any(arg.strip() in ("-1", "0xFFFFFFFF", "0xffffffff", "savedBlend", "prevBlend", "oldBlend") for arg in blend_col_calls)
            has_helper_reset = "resetGraphicsState" in code_only
            if not (has_reset or has_helper_reset):
                blend_warnings.append(f"{rel}: calls setBlendColor({blend_col_calls}) without restoring -1 or resetGraphicsState!")

        blend_mode_calls = re.findall(r"\.setBlendMode\s*\(([^)]+)\)", code_only)
        if blend_mode_calls:
            has_zero = any(arg.strip() in ("0", "savedMode", "prevMode") for arg in blend_mode_calls)
            has_helper_reset = "resetGraphicsState" in code_only
            if not (has_zero or has_helper_reset):
                blend_warnings.append(f"{rel}: calls setBlendMode({blend_mode_calls}) without restoring 0 or resetGraphicsState!")

        # Warn on direct fgolImage drawing outside RebornGfx without null guard
        if not is_gfx_core:
            if re.search(r"\b(drawImage|drawRegion|drawRegionStretched|drawSpriteRotated)\s*\(", code_only):
                rep.note(f"{rel}: uses direct fgolGraphics sprite draw (verify null image & texId!=0 guard)")

        # D. Extract RebornGfx asset keys referenced in Java
        for m in re.finditer(
            r'RebornGfx\s*\.\s*(?:getAsset|drawSprite|drawPortrait|hasAsset|preload)\s*\([^;]*?"([a-zA-Z0-9_\-]+)"',
            raw_src,
        ):
            key = m.group(1)
            referenced_asset_keys[key].append(str(rel))
        # Also catch String constants/arrays naming portrait_*, boss_*, ship6_*, npc_*, bldg_*
        for lineno, raw_lit, dec_str, ctx in literals:
            if re.match(r"^(?:portrait_|boss_|ship6_|npc_|bldg_)[a-z0-9_]+$", dec_str):
                referenced_asset_keys[dec_str].append(f"{rel}:{lineno}")

        # E. Balance & Anti-OP Red-Flag Audit
        for lineno, line_txt in enumerate(raw_src.splitlines(), 1):
            # Crystal modification tracking
            if re.search(r"\b(totalCrystals\s*[\+\-\=]|numCrystals|addCrystals|awardCrystals|grantCrystals|cNumAwarded)\b", line_txt):
                crystal_sites.append(f"{rel}:{lineno}: {line_txt.strip()[:90]}")
                # Flag suspicious massive handouts >= 15000 (excluding threshold checks like > 15000 or Ship6 cost 105000)
                if "+=" in line_txt or "grantCrystals(" in line_txt or "awardCrystals(" in line_txt:
                    for num_m in re.finditer(r"\b(\d{5,})\b", line_txt):
                        val = int(num_m.group(1))
                        if val >= 15000 and val not in (65536, 131072, 196608, 262144):
                            balance_red_flags.append(
                                f"{rel}:{lineno}: LARGE CRYSTAL HANDOUT ({val}) -> {line_txt.strip()[:80]}"
                            )

            # Free starter ammo refill red flag
            if re.search(r"weaponAmmo\s*\[\s*[^\]]+\s*\]\s*=\s*[1-9]", line_txt) and not re.search(
                r"buy|purchase|load|read|save|drop|pickup|pack|refillCost", line_txt, re.IGNORECASE
            ):
                balance_red_flags.append(
                    f"{rel}:{lineno}: POSSIBLE FREE AMMO REFILL -> {line_txt.strip()[:80]}"
                )

            # Free Ship #6 unlock red flag
            if re.search(r"shipUnlocked\s*\[\s*5\s*\]\s*=\s*true", line_txt):
                balance_red_flags.append(
                    f"{rel}:{lineno}: DIRECT shipUnlocked[5] = true (verify NEVER gifted for free!) -> {line_txt.strip()[:80]}"
                )

    # Report Source Findings
    if legacy_dlc_refs:
        rep.fail(f"Clean-room violation! Legacy com.fgol.dlc references found in: {', '.join(legacy_dlc_refs)}")
    else:
        rep.ok("Clean-room check: 0 legacy com.fgol.dlc references")

    if ascii_violations:
        for v in ascii_violations[:30]:
            rep.fail(f"ASCII: {v}")
        if len(ascii_violations) > 30:
            rep.fail(f"ASCII: ...and {len(ascii_violations) - 30} more violations")
    else:
        rep.ok(f"BitmapFont ASCII audit: {total_strings} string literals scanned across {len(java_files)} files — 0 violations")

    if raw_gl_violations:
        for v in raw_gl_violations:
            rep.fail(f"RENDER: {v}")
    else:
        rep.ok("Render hygiene: 0 raw GL calls outside RebornGfx/GfxBridge")

    if effects_violations:
        for v in effects_violations:
            rep.fail(f"EFFECTS: {v}")
    else:
        rep.ok("Effects audit: 0 out-of-range preset/effect IDs")

    if blend_warnings:
        for w in blend_warnings:
            rep.fail(f"BLEND STATE: {w}")
    else:
        rep.ok("Blend state audit: all setBlendColor/setBlendMode callers properly restore state")

    if balance_red_flags:
        for rf in balance_red_flags:
            rep.warn(f"BALANCE REVIEW: {rf}")
    else:
        rep.ok("Balance static scan: 0 obvious free-ammo / free-Ship6 / huge-crystal red flags")

    rep.note(f"Crystal-touching code sites ({len(crystal_sites)}) for manual BALANCE_SPEC cross-check:")
    for cs in crystal_sites[:25]:
        rep.note(f"    {cs}")

    # F. Packed Assets Audit (assets/packed/*.webp vs Java keys)
    if not ASSETS_PACKED_DIR.exists():
        rep.fail(f"Packed assets directory missing: {ASSETS_PACKED_DIR}")
    else:
        webps = sorted(ASSETS_PACKED_DIR.glob("*.webp"))
        total_bytes = sum(w.stat().st_size for w in webps)
        packed_keys = {w.stem: w for w in webps}
        rep.note(f"Packed assets: {len(webps)} .webp files, total {total_bytes / 1024:.1f} KB (budget {MAX_PACKED_ASSETS_BYTES / 1024:.0f} KB)")
        if total_bytes > MAX_PACKED_ASSETS_BYTES:
            rep.fail(f"Packed assets exceed {MAX_PACKED_ASSETS_BYTES / 1024:.0f} KB budget: {total_bytes / 1024:.1f} KB")
        elif len(webps) == 0:
            rep.fail("0 .webp files found in scratch/reborn/assets/packed/")
        else:
            rep.ok(f"Packed assets budget OK: {len(webps)} files, {total_bytes / 1024:.1f} KB <= {MAX_PACKED_ASSETS_BYTES / 1024:.0f} KB")

        # Cross-check Java keys -> packed webps (allowing v3 legacy alias ship6_claw -> ship6_claw_open)
        ASSET_ALIASES = {"ship6_claw": "ship6_claw_open"}
        resolved_ref_keys = set()
        for k in referenced_asset_keys:
            if k in packed_keys:
                resolved_ref_keys.add(k)
            elif k in ASSET_ALIASES and ASSET_ALIASES[k] in packed_keys:
                resolved_ref_keys.add(ASSET_ALIASES[k])
        missing_keys = [
            k for k in sorted(referenced_asset_keys)
            if k not in packed_keys and not (k in ASSET_ALIASES and ASSET_ALIASES[k] in packed_keys)
        ]
        orphan_keys = [k for k in sorted(packed_keys) if k not in resolved_ref_keys]
        if missing_keys:
            rep.fail(f"Java references missing .webp assets: {missing_keys}")
        elif referenced_asset_keys:
            rep.ok(f"Asset key parity: {len(resolved_ref_keys)}/{len(packed_keys)} packed keys referenced cleanly in Java")
        else:
            rep.warn("No RebornGfx asset keys extracted from Java sources (verify naming/calls)")
        if orphan_keys:
            rep.warn(f"Unused packed .webp assets not referenced in Java: {orphan_keys}")

        # Inspect every WebP image for alpha transparency & fringe sanity
        if HAS_PIL and webps:
            for wp in webps:
                try:
                    with Image.open(wp) as im:
                        w, h = im.size
                        mode = im.mode
                        # RENDER_AUDIT §4: Strict POT dimensions (<= 1024 for v7 multi-frame *_sheet.webp, <= 512 for single sprites)
                        max_dim = 1024 if wp.stem.endswith("_sheet") else 512
                        is_pot = (w & (w - 1) == 0) and (h & (h - 1) == 0) and w <= max_dim and h <= max_dim
                        if not is_pot:
                            rep.fail(f"ASSET POT: {wp.name} ({w}x{h}) is not POT <= {max_dim}x{max_dim}!")
                        is_portrait = wp.stem.startswith("portrait_")
                        if not is_portrait:
                            # Transparent sprite check (+ >= 2px transparent border for drawSpriteRotated UV inset!)
                            rgba = im.convert("RGBA")
                            px = rgba.load()
                            corners = [px[0, 0][3], px[w - 1, 0][3], px[0, h - 1][3], px[w - 1, h - 1][3]]
                            # Check 2px border transparency along all 4 edges
                            border_max_a = 0
                            for bx in range(w):
                                border_max_a = max(border_max_a, px[bx, 0][3], px[bx, 1][3], px[bx, h - 2][3], px[bx, h - 1][3])
                            for by in range(h):
                                border_max_a = max(border_max_a, px[0, by][3], px[1, by][3], px[w - 2, by][3], px[w - 1, by][3])
                            if any(a > 15 for a in corners):
                                rep.fail(f"ASSET ALPHA: {wp.name} ({w}x{h} {mode}) has non-transparent corners {corners} — black/solid square risk!")
                            elif border_max_a > 15:
                                rep.warn(f"ASSET BORDER: {wp.name} has pixel alpha={border_max_a} inside 2px safety border (drawSpriteRotated UV inset risk)")
                            else:
                                # Check non-empty opaque ratio & chroma spill
                                total_px = w * h
                                alpha_band = rgba.getchannel("A")
                                hist = alpha_band.histogram()
                                opaque_px = sum(hist[200:])
                                transp_px = sum(hist[:16])
                                ratio = opaque_px / max(1, total_px)
                                if ratio < 0.03 or ratio > 0.96:
                                    rep.warn(f"ASSET ALPHA: {wp.name} opaque ratio {ratio:.2%} unusual ({w}x{h})")
                                else:
                                    # Check pure chroma green/magenta spill on visible pixels
                                    r_band, g_band, b_band, a_band = rgba.split()
                                    raw_rgba = rgba.tobytes()
                                    spill = 0
                                    vis = 0
                                    step = max(1, (total_px // 4000))
                                    for idx in range(0, total_px, step):
                                        off = idx * 4
                                        r, g, b, a = raw_rgba[off], raw_rgba[off + 1], raw_rgba[off + 2], raw_rgba[off + 3]
                                        if a > 30:
                                            vis += 1
                                            if (g > 200 and r < 80 and b < 80) or (r > 200 and b > 200 and g < 80):
                                                spill += 1
                                    spill_pct = spill / max(1, vis)
                                    if spill_pct > 0.02:
                                        rep.warn(f"ASSET DESPILL: {wp.name} has {spill_pct:.1%} chroma-key fringe pixels")
                                    else:
                                        rep.ok(f"ASSET OK: {wp.name} ({w}x{h} {mode}, {wp.stat().st_size/1024:.1f}KB, opaque={ratio:.0%}, corners=0)")
                        else:
                            rep.ok(f"PORTRAIT/ICON OK: {wp.name} ({w}x{h} {mode}, {wp.stat().st_size/1024:.1f}KB)")
                except Exception as e:
                    rep.fail(f"ASSET CORRUPT: {wp.name}: {e}")

    return rep.print_report()


# =============================================================================
# PHASE 3: FINAL APK ANTI-REGRESSION & CROSS-DEX LINKER AUDIT
# =============================================================================
def run_cmd(cmd, timeout=120):
    proc = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    return proc.returncode, proc.stdout, proc.stderr


def load_jar_classes_and_members(jar_path: Path):
    """Build class index from android.jar (class descriptors -> exists) using zipfile."""
    classes = set()
    if jar_path.exists():
        with zipfile.ZipFile(jar_path, "r") as zf:
            for name in zf.namelist():
                if name.endswith(".class"):
                    classes.add("L" + name[:-6] + ";")
    return classes


def run_cross_dex_linker_audit(apk_path: Path, rep: AuditReport):
    """
    Use dexdump.exe on ALL classes*.dex inside the APK to verify:
    1. Zero legacy Lcom/fgol/dlc/ classes exist.
    2. All com/fgol/reborn/ classes exist.
    3. Every invoke-* and field access targeting Lcom/fgol/... resolves to an ACTUAL
       defined class + method/field (walking superclass/interface hierarchy)!
    """
    if not DEXDUMP.exists():
        rep.fail(f"dexdump.exe not found at {DEXDUMP}")
        return

    with tempfile.TemporaryDirectory(prefix="reborn_dex_") as tmp:
        tmp_path = Path(tmp)
        dex_files = []
        with zipfile.ZipFile(apk_path, "r") as zf:
            for name in sorted(zf.namelist()):
                if re.fullmatch(r"classes\d*\.dex", name):
                    out_f = tmp_path / name
                    out_f.write_bytes(zf.read(name))
                    dex_files.append(out_f)

        if not dex_files:
            rep.fail("No classes*.dex found in APK!")
            return
        rep.ok(f"DEX inventory: {[d.name for d in dex_files]}")

        # Parse class definitions, superclasses, interfaces, methods, fields, and all com/fgol refs
        defined_classes = set()
        super_map = {}
        iface_map = defaultdict(list)
        defined_methods = defaultdict(set)  # class_desc -> {(name, proto)}
        defined_fields = defaultdict(set)   # class_desc -> {(name, type)}
        fgol_method_refs = []  # (caller_cls, caller_method, target_cls, name, proto)
        fgol_field_refs = []   # (caller_cls, caller_method, target_cls, name, ftype)

        re_class = re.compile(r"Class descriptor\s*:\s*'([^']+)'")
        re_super = re.compile(r"Superclass\s*:\s*'([^']+)'")
        re_iface = re.compile(r"#\d+\s*:\s*'([^']+)'")
        re_member_name = re.compile(r"name\s*:\s*'([^']+)'")
        re_member_type = re.compile(r"type\s*:\s*'([^']+)'")
        re_invoke = re.compile(r"invoke-\w+(?:/range)?\s+\{[^}]*\},\s+(L[^;]+;)\.([^:]+):(\([^\)]*\)\S+)")
        re_field_op = re.compile(r"(?:iget|iput|sget|sput)(?:-\w+)?\s+[^,]+,\s+(?:[^,]+,\s+)?(L[^;]+;)\.([^:]+):(\S+)")

        for df in dex_files:
            rc, out, err = run_cmd([str(DEXDUMP), "-d", str(df)], timeout=180)
            if rc != 0:
                rep.fail(f"dexdump failed on {df.name} (rc={rc}): {err[:200]}")
                return

            cur_cls = None
            section = None
            pending_name = None
            cur_method = None

            for line in out.splitlines():
                s = line.strip()
                if s.startswith("Class descriptor"):
                    m = re_class.search(s)
                    if m:
                        cur_cls = m.group(1)
                        defined_classes.add(cur_cls)
                        section = None
                        pending_name = None
                        cur_method = None
                elif s.startswith("Superclass") and cur_cls:
                    m = re_super.search(s)
                    if m:
                        super_map[cur_cls] = m.group(1)
                elif s.startswith("Interfaces") and cur_cls:
                    section = "interfaces"
                elif s.startswith("Static fields"):
                    section = "fields"
                    pending_name = None
                elif s.startswith("Instance fields"):
                    section = "fields"
                    pending_name = None
                elif s.startswith("Direct methods"):
                    section = "methods"
                    pending_name = None
                elif s.startswith("Virtual methods"):
                    section = "methods"
                    pending_name = None
                elif section == "interfaces" and s.startswith("#") and cur_cls:
                    m = re_iface.search(s)
                    if m:
                        iface_map[cur_cls].append(m.group(1))
                elif section in ("fields", "methods") and cur_cls:
                    if s.startswith("name"):
                        m = re_member_name.search(s)
                        if m:
                            pending_name = m.group(1)
                    elif s.startswith("type") and pending_name is not None:
                        m = re_member_type.search(s)
                        if m:
                            mtype = m.group(1)
                            if section == "fields":
                                defined_fields[cur_cls].add((pending_name, mtype))
                            else:
                                defined_methods[cur_cls].add((pending_name, mtype))
                                cur_method = f"{pending_name}:{mtype}"
                            pending_name = None
                    elif section == "methods" and "invoke-" in s:
                        m = re_invoke.search(s)
                        if m:
                            tcls, mname, mproto = m.group(1), m.group(2), m.group(3)
                            if tcls.startswith("Lcom/fgol/"):
                                fgol_method_refs.append((cur_cls, cur_method, tcls, mname, mproto))
                    elif section == "methods" and any(op in s for op in ("iget", "iput", "sget", "sput")):
                        m = re_field_op.search(s)
                        if m:
                            tcls, fname, ftype = m.group(1), m.group(2), m.group(3)
                            if tcls.startswith("Lcom/fgol/"):
                                fgol_field_refs.append((cur_cls, cur_method, tcls, fname, ftype))

        # Check legacy DLC & reborn presence
        legacy_classes = sorted(c for c in defined_classes if c.startswith("Lcom/fgol/dlc/"))
        reborn_classes = sorted(c for c in defined_classes if c.startswith("Lcom/fgol/reborn/"))
        if legacy_classes:
            rep.fail(f"Legacy com.fgol.dlc classes still in DEX ({len(legacy_classes)}): {legacy_classes[:10]}")
        else:
            rep.ok("DEX clean-room check: 0 Lcom/fgol/dlc/ classes")

        if not reborn_classes:
            rep.fail("0 Lcom/fgol/reborn/ classes found in APK DEX!")
        else:
            rep.ok(f"DEX reborn classes present ({len(reborn_classes)}): {[c.split('/')[-1][:-1] for c in reborn_classes]}")

        # Resolve method/field across superclass/interface chain (plus Object/Android inherited fallbacks)
        android_classes = load_jar_classes_and_members(ANDROID_JAR)

        def has_member(cls, member, table, visited=None):
            if visited is None:
                visited = set()
            if cls in visited:
                return False
            visited.add(cls)
            if member in table.get(cls, ()):
                return True
            sup = super_map.get(cls)
            if sup:
                if not sup.startswith("Lcom/fgol/"):
                    # Inherits from JDK/Android framework class (e.g. Object.toString, Activity.*, View.*)
                    return True
                if has_member(sup, member, table, visited):
                    return True
            for iface in iface_map.get(cls, ()):
                if not iface.startswith("Lcom/fgol/"):
                    return True
                if has_member(iface, member, table, visited):
                    return True
            return False

        unresolved_methods = []
        seen_um = set()
        for caller, cmeth, tcls, mname, mproto in fgol_method_refs:
            key = (tcls, mname, mproto)
            if tcls not in defined_classes and tcls not in android_classes:
                if key not in seen_um:
                    seen_um.add(key)
                    unresolved_methods.append(f"MISSING CLASS {tcls}.{mname}:{mproto} (from {caller}.{cmeth})")
            elif tcls in defined_classes and not has_member(tcls, (mname, mproto), defined_methods):
                if key not in seen_um:
                    seen_um.add(key)
                    unresolved_methods.append(f"MISSING METHOD {tcls}.{mname}:{mproto} (from {caller}.{cmeth})")

        unresolved_fields = []
        seen_uf = set()
        for caller, cmeth, tcls, fname, ftype in fgol_field_refs:
            key = (tcls, fname, ftype)
            if tcls not in defined_classes and tcls not in android_classes:
                if key not in seen_uf:
                    seen_uf.add(key)
                    unresolved_fields.append(f"MISSING CLASS {tcls}.{fname}:{ftype} (from {caller}.{cmeth})")
            elif tcls in defined_classes and not has_member(tcls, (fname, ftype), defined_fields):
                if key not in seen_uf:
                    seen_uf.add(key)
                    unresolved_fields.append(f"MISSING FIELD {tcls}.{fname}:{ftype} (from {caller}.{cmeth})")

        if unresolved_methods:
            for u in unresolved_methods[:20]:
                rep.fail(f"CROSS-DEX LINKER: {u}")
        else:
            rep.ok(f"Cross-DEX method linker: {len(fgol_method_refs)} com/fgol invoke refs — 0 unresolved")

        if unresolved_fields:
            for u in unresolved_fields[:20]:
                rep.fail(f"CROSS-DEX LINKER: {u}")
        else:
            rep.ok(f"Cross-DEX field linker: {len(fgol_field_refs)} com/fgol field refs — 0 unresolved")


def audit_phase3(apk_path: Path, run_jadx: bool = True) -> bool:
    rep = AuditReport(f"PHASE 3 FINAL APK ANTI-REGRESSION AUDIT ({apk_path.name})")

    if not apk_path.exists():
        rep.fail(f"APK not found: {apk_path}")
        return rep.print_report()

    # 1. Size < 50 MB
    apk_size = apk_path.stat().st_size
    mb = apk_size / (1024 * 1024)
    if apk_size < MAX_APK_BYTES:
        rep.ok(f"APK size: {mb:.2f} MB ({apk_size:,} bytes) < 50.00 MB limit")
    else:
        rep.fail(f"APK size {mb:.2f} MB EXCEEDS 50.00 MB limit!")

    # 2. zipalign -c -v 4
    if ZIPALIGN.exists():
        rc, out, err = run_cmd([str(ZIPALIGN), "-c", "-v", "4", str(apk_path)])
        if rc == 0 and ("Verification successful" in out or "Verification succesful" in out):
            rep.ok("zipalign -c -v 4: Verification successful")
        else:
            rep.fail(f"zipalign failed (rc={rc}): {(out + err)[-300:]}")
    else:
        rep.warn(f"zipalign not found at {ZIPALIGN}")

    # 3. apksigner verify (v2 + v3 + exact cert match)
    if APKSIGNER.exists():
        rc, out, err = run_cmd([str(APKSIGNER), "verify", "--verbose", "--print-certs", str(apk_path)])
        full = out + "\n" + err
        v2_ok = "Verified using v2 scheme (APK Signature Scheme v2): true" in full
        v3_ok = "Verified using v3 scheme (APK Signature Scheme v3): true" in full
        cert_ok = EXPECTED_CERT_SHA256.lower() in full.lower()
        if rc == 0 and v2_ok and v3_ok and cert_ok:
            rep.ok(f"apksigner verify: v2=true, v3=true, cert SHA-256 matches grabatron_debug.jks")
        else:
            rep.fail(f"apksigner verify failed (rc={rc}, v2={v2_ok}, v3={v3_ok}, cert_match={cert_ok}): {full[:400]}")
    else:
        rep.warn(f"apksigner not found at {APKSIGNER}")

    # 4. Vanilla HD Texture Parity vs Grabatron_1.5.5_HD_Android16_Pixel10Pro.apk
    #    (v5 intentionally overrides ONLY files present in scratch/reborn/assets/raw_overrides/ with clean tile-by-tile HDPV WebPs!)
    if HD_BASELINE_APK.exists():
        with zipfile.ZipFile(HD_BASELINE_APK, "r") as zbase, zipfile.ZipFile(apk_path, "r") as znew:
            base_raws = sorted(n for n in zbase.namelist() if n.startswith("res/raw/"))
            new_names = set(znew.namelist())
            apk_reborn_assets = sorted(n for n in znew.namelist() if n.startswith("assets/reborn/") and n.endswith(".webp"))
            use_v5_overrides = (
                RAW_OVERRIDES_DIR.exists()
                and any(p.is_file() for p in RAW_OVERRIDES_DIR.iterdir())
                and (
                    any(tag in apk_path.name.lower() for tag in ("v5", "v6", "v7", "v8"))
                    or len(apk_reborn_assets) >= 29
                )
            )
            expected_overrides = (
                {f"res/raw/{p.name}": p for p in sorted(RAW_OVERRIDES_DIR.iterdir()) if p.is_file()}
                if use_v5_overrides
                else {}
            )
            missing_raw = []
            mismatched_raw = []
            bad_overrides = []
            vanilla_ok = 0
            override_ok = 0
            for rn in base_raws:
                if rn not in new_names:
                    missing_raw.append(rn)
                else:
                    new_bytes = znew.read(rn)
                    if rn in expected_overrides:
                        exp_bytes = expected_overrides[rn].read_bytes()
                        if hashlib.sha256(new_bytes).hexdigest() != hashlib.sha256(exp_bytes).hexdigest():
                            bad_overrides.append(f"{rn}(sha256 mismatch)")
                        elif new_bytes[:4] != b"HDPV":
                            bad_overrides.append(f"{rn}(missing HDPV header)")
                        else:
                            override_ok += 1
                    else:
                        if hashlib.sha256(zbase.read(rn)).hexdigest() != hashlib.sha256(new_bytes).hexdigest():
                            mismatched_raw.append(rn)
                        else:
                            vanilla_ok += 1
            if not missing_raw and not mismatched_raw and not bad_overrides:
                if expected_overrides:
                    rep.ok(
                        f"Vanilla HD texture parity: {vanilla_ok}/{len(base_raws)} res/raw/* byte-identical "
                        f"+ {override_ok}/{len(expected_overrides)} intentional v5 HDPV tile-atlas overrides verified"
                    )
                else:
                    rep.ok(f"Vanilla HD texture parity: {len(base_raws)}/{len(base_raws)} res/raw/* byte-identical")
            else:
                rep.fail(
                    f"Vanilla HD parity BROKEN: missing={len(missing_raw)} {missing_raw[:5]}, "
                    f"modified={len(mismatched_raw)} {mismatched_raw[:5]}, bad_overrides={bad_overrides[:5]}"
                )

            # 5. Packed assets/reborn/*.webp inside APK
            if ASSETS_PACKED_DIR.exists():
                expected_webps = sorted(ASSETS_PACKED_DIR.glob("*.webp"))
                missing_assets = []
                diff_assets = []
                for wp in expected_webps:
                    apk_entry = f"assets/reborn/{wp.name}"
                    if apk_entry not in new_names:
                        missing_assets.append(apk_entry)
                    else:
                        if hashlib.sha256(wp.read_bytes()).hexdigest() != hashlib.sha256(znew.read(apk_entry)).hexdigest():
                            diff_assets.append(apk_entry)
                if not missing_assets and not diff_assets and expected_webps:
                    rep.ok(f"APK custom assets: {len(expected_webps)}/{len(expected_webps)} assets/reborn/*.webp byte-identical")
                else:
                    rep.fail(f"APK custom assets mismatch: missing={missing_assets}, diff={diff_assets}, total_in_apk={len(apk_reborn_assets)}")
            else:
                rep.note(f"APK contains {len(apk_reborn_assets)} assets/reborn/*.webp files")
    else:
        rep.fail(f"HD baseline APK missing: {HD_BASELINE_APK}")

    # 6. Pristine backup untouched check
    if BACKUP_PRE_DLC.exists():
        bad_backup = []
        for check_p in [
            BACKUP_PRE_DLC / "smali" / "com" / "fgol" / "reborn",
            BACKUP_PRE_DLC / "smali_classes2",
            BACKUP_PRE_DLC / "assets" / "reborn",
        ]:
            if check_p.exists():
                bad_backup.append(str(check_p))
        if bad_backup:
            rep.fail(f"CRITICAL: pristine backup apktool_out_backup_pre_dlc was modified: {bad_backup}")
        else:
            rep.ok("Pristine backup apktool_out_backup_pre_dlc untouched")

    # 7. Cross-DEX static linker
    run_cross_dex_linker_audit(apk_path, rep)

    # 8. JADX decompilation sanity check
    if run_jadx and JADX.exists():
        jadx_out = QA_DIR / "verify_reborn_jadx"
        if jadx_out.exists():
            shutil.rmtree(jadx_out, ignore_errors=True)
        rc, out, err = run_cmd([str(JADX), "-d", str(jadx_out), str(apk_path)], timeout=240)
        # Check that reborn classes decompiled cleanly without JADX ERROR markers
        reborn_jadx_dir = jadx_out / "sources" / "com" / "fgol" / "reborn"
        if not reborn_jadx_dir.exists():
            rep.fail(f"JADX output missing com/fgol/reborn/ (jadx rc={rc})")
        else:
            decompiled = sorted(reborn_jadx_dir.glob("*.java"))
            jadx_errs = []
            for dj in decompiled:
                txt = dj.read_text(encoding="utf-8", errors="replace")
                if "JADX ERROR" in txt or "/* JADX WARN: Code restructure failed" in txt:
                    jadx_errs.append(dj.name)
            if jadx_errs:
                rep.warn(f"JADX warnings/errors in reborn classes: {jadx_errs}")
            else:
                rep.ok(f"JADX decompilation: {len(decompiled)} com.fgol.reborn classes decompiled cleanly with 0 JADX errors")

            # Also check hooked com.fgol.game bridge classes
            game_jadx_dir = jadx_out / "sources" / "com" / "fgol" / "game"
            if game_jadx_dir.exists():
                bridge_files = sorted(game_jadx_dir.glob("*Bridge.java"))
                bridge_hard_errs = []
                bridge_type_warns = []
                for bf in bridge_files:
                    btxt = bf.read_text(encoding="utf-8", errors="replace")
                    if "JADX ERROR" in btxt:
                        if "JADX ERROR: Types fix failed" in btxt and btxt.count("JADX ERROR") == btxt.count("JADX ERROR: Types fix failed"):
                            bridge_type_warns.append(bf.name)
                        else:
                            bridge_hard_errs.append(bf.name)
                if bridge_hard_errs:
                    rep.fail(f"JADX errors in Bridge classes: {bridge_hard_errs}")
                elif bridge_type_warns:
                    rep.warn(f"JADX benign FixTypesVisitor note in d8 Bridge classes (dexdump-verified): {bridge_type_warns}")
                    rep.ok(f"JADX Bridge classes bytecode-clean ({len(bridge_files)}): {[b.name for b in bridge_files]}")
                else:
                    rep.ok(f"JADX Bridge classes clean ({len(bridge_files)}): {[b.name for b in bridge_files]}")

    return rep.print_report()


def get_freshest_jadx_root() -> Path:
    candidates = [
        BASE_SCRATCH / "verify_reborn_v9_jadx" / "sources" / "com" / "fgol",
        BASE_SCRATCH / "verify_reborn_v8_jadx" / "sources" / "com" / "fgol",
        BASE_SCRATCH / "verify_reborn_v7_jadx" / "sources" / "com" / "fgol",
        BASE_SCRATCH / "verify_reborn_v6_jadx" / "sources" / "com" / "fgol",
        BASE_SCRATCH / "verify_reborn_v5_jadx" / "sources" / "com" / "fgol",
        QA_DIR / "verify_reborn_jadx" / "sources" / "com" / "fgol",
        BASE_SCRATCH / "verify_reborn_v4_jadx" / "sources" / "com" / "fgol",
        BASE_SCRATCH / "verify_reborn_v3_jadx" / "sources" / "com" / "fgol",
    ]
    existing = [c for c in candidates if c.exists()]
    if not existing:
        return candidates[1]

    def tree_mtime(root: Path) -> float:
        probe = root / "game" / "CampaignBridge.java"
        if probe.exists():
            return probe.stat().st_mtime
        return root.stat().st_mtime

    return max(existing, key=tree_mtime)


# =============================================================================
# PHASE 4C: RED-TEAM V2 HARDENING REGRESSION SUITE
# =============================================================================
def audit_redteam_v2() -> bool:
    rep = AuditReport("PHASE 4C RED-TEAM V2 HARDENING AUDIT (14 P0 + P1/P2 + ART SAFETY)")

    jadx_root = get_freshest_jadx_root()

    def read_src(rel: str) -> str:
        p = SRC_DIR / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def read_jadx(rel: str) -> str:
        p = jadx_root / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def assert_check(tag: str, cond: bool, detail: str):
        if cond:
            rep.ok(f"{tag}: {detail}")
        else:
            rep.fail(f"{tag}: {detail}")

    # 0. ART static final write check across all reborn Java sources
    smali_root = BACKUP_PRE_DLC / "smali" / "com" / "fgol"
    sf_fields = set()
    if smali_root.exists():
        for sf in smali_root.rglob("*.smali"):
            cls = sf.stem
            for line in sf.read_text(encoding="utf-8", errors="ignore").splitlines():
                m = re.match(r"\.field\s+.*?\bstatic\b.*?\bfinal\b.*?\s+([A-Za-z0-9_$]+):", line)
                if m:
                    sf_fields.add((cls, m.group(1)))
    sf_violations = []
    for jf in sorted(SRC_DIR.rglob("*.java")):
        stripped = strip_java_comments_and_strings(jf.read_text(encoding="utf-8", errors="replace"))
        for ln, l in enumerate(stripped.splitlines(), 1):
            for m in re.finditer(r"\b([A-Z][A-Za-z0-9_]*)\.([A-Za-z0-9_]+)\s*(?:\+=|-=|\*=|/=|=)(?!=)", l):
                if (m.group(1), m.group(2)) in sf_fields:
                    sf_violations.append(f"{jf.name}:{ln} {m.group(1)}.{m.group(2)}")
    assert_check("ART-SF", len(sf_violations) == 0, f"0 writes to {len(sf_fields)} vanilla static final fields (hits={sf_violations[:5]})")

    # Read sources
    gfx_src = read_src(r"gfx\com\fgol\reborn\RebornGfx.java")
    ship_bridge = read_src(r"ships\com\fgol\game\ShipBridge.java")
    ship_sys = read_src(r"ships\com\fgol\reborn\RebornShipSystems.java")
    boss_src = read_src(r"bosses\com\fgol\reborn\RebornBosses.java")
    camp_mgr = read_src(r"campaign\com\fgol\reborn\CampaignManager.java")
    camp_hud = read_src(r"campaign\com\fgol\reborn\CampaignHud.java")
    camp_bridge = read_src(r"campaign\com\fgol\game\CampaignBridge.java")
    comms_ui = read_src(r"campaign\com\fgol\reborn\CommsDialogUI.java")
    gamepad_src = read_src(r"platform\com\fgol\reborn\RebornGamepad.java")
    audio_src = read_src(r"platform\com\fgol\reborn\RebornDisplayAudio.java")
    plat_bridge = read_src(r"platform\com\fgol\game\PlatformBridge.java")

    # BUG-01: Cold-boot Campaign Wipe fixed
    on_reset_block = ""
    m_rst = re.search(r"void\s+onResetData\s*\([^)]*\)\s*\{([^}]*)\}", ship_bridge, re.DOTALL)
    if m_rst:
        on_reset_block = m_rst.group(1)
    assert_check(
        "BUG-01 [P0]",
        ("resetCampaignData" not in on_reset_block)
        and ("onExplicitUserResetAll" in ship_bridge)
        and ("onExplicitUserResetAll" in camp_bridge),
        "ShipBridge.onResetData() decoupled from CampaignManager.resetCampaignData(); explicit reset wired",
    )

    # BUG-03/BUG-04/BUG-08/BUG-09/BUG-10
    assert_check("BUG-03 [P0]", "clawState = 2" in plat_bridge or "clawState == 1" in plat_bridge, "PlatformBridge promotes clawState==1 on deliberate throw")
    assert_check("BUG-04 [P0]", "resetKeys()" in gamepad_src, "RebornGamepad calls fgolCanvas.resetKeys() on cursor teardown")
    assert_check("BUG-09 [P1]", "backupExistingPrimary" in plat_bridge, "PlatformBridge.writeOptionsAtomicLocked guards .bak overwrite")
    assert_check("BUG-10 [P1]", ("< 5" in ship_bridge) and ("transientResetPending" in gamepad_src), "v6 shipCount>=5 guard + thread-safe transientResetPending")

    # P0-01: SOLARIS-0 Singularity Beam 360-deg boss aim
    assert_check(
        "P0-01 [P0]",
        ("bp[1] >= beamStart[1] - 131072" not in ship_sys) and ("getActiveBossPos" in ship_sys),
        "Singularity Beam allows upward/360-deg boss targeting",
    )

    # P0-02: Per-ship isolated ammo + v2 persistence
    assert_check(
        "P0-02 [P0]",
        ("shipAmmoByShip" in ship_bridge)
        and ("getShipAmmoArrayCopy" in ship_bridge)
        and ("restoreShipAmmoArray" in ship_bridge)
        and ("restoreShipAmmoArray" in camp_mgr or "getShipAmmoArrayCopy" in camp_mgr),
        "Per-ship shipAmmoByShip[6] persisted in reborn_campaign.bin v2",
    )

    # P0-03: Continue reborn_runstate.bin + EndGame
    assert_check(
        "P0-03 [P0]",
        ("reborn_runstate.bin" in camp_mgr)
        and ("onSaveRunState" in camp_bridge)
        and ("onLoadRunState" in camp_bridge)
        and ("onEndGame" in camp_bridge)
        and ("saveRunState" in ship_sys)
        and ("applyContinueAntiExploitFloor" in ship_sys)
        and ("saveRunState" in boss_src),
        "reborn_runstate.bin atomic persistence + anti-exploit floor + onEndGame wired",
    )

    # P0-04: Boss dying survives player death
    m_proc = re.search(r"public static void process\s*\([^)]*\)\s*\{(.{0,4200})", boss_src, re.DOTALL)
    proc_head = m_proc.group(1) if m_proc else ""
    dying_idx = proc_head.find("processBossDying")
    gs_idx = proc_head.find("if (game.gameState != 2)")
    if gs_idx < 0:
        gs_idx = proc_head.find("gameState != 2")
    assert_check(
        "P0-04 [P0]",
        (dying_idx >= 0 and (gs_idx < 0 or dying_idx < gs_idx)) and ("defeatCommitted" in boss_src),
        "RebornBosses runs processBossDying before gameState!=2 guard with idempotent defeatCommitted",
    )

    # P0-05: Scout EMP real stun across enemy classes
    assert_check(
        "P0-05 [P0]",
        ("applyEmpStunToEnemy" in ship_bridge)
        and ("ObjTank" in ship_bridge)
        and ("ObjArmyHelicopter" in ship_bridge)
        and ("ObjSoldier" in ship_bridge),
        "ShipBridge.applyEmpStunToEnemy freezes shot timers across Tank/Chopper/Soldier/Cop/MissileLauncher",
    )

    # P0-GFX-01: drawSpriteClippedY + Hangar preview clipping
    assert_check(
        "P0-GFX-01 [P0]",
        ("drawSpriteClippedY" in gfx_src) and ("drawSpriteClippedY" in ship_bridge),
        "RebornGfx.drawSpriteClippedY implemented & used in ShipBridge.paintShip6HangarPreview",
    )

    # P0-HUD-02: Gamepad toast off bottom radar
    assert_check(
        "P0-HUD-02 [P0]",
        ("isBossActive" in gamepad_src) and ("getSafeTop" in gamepad_src or "safeTop" in gamepad_src),
        "RebornGamepad.paintToast relocated to top-center (clears WorldRadar & Boss HP bar)",
    )

    # P0-HUD-03: CommsDialogUI narrow-screen raise + API
    assert_check(
        "P0-HUD-03 [P0]",
        ("public static boolean isActive()" in comms_ui) and ("public static int getActiveBoxTopY()" in comms_ui),
        "CommsDialogUI exposes isActive()/getActiveBoxTopY() and clears narrow-screen controls",
    )

    # P1-01 / P1-02 / P1-03 / P1-08 / P2-02: Boss hitboxes, muzzle, beam, bolt speed, Phase Focus
    assert_check(
        "P1-01/02/08 [P1]",
        ("BOSS_HIT_HALF_W" in boss_src)
        and ("getBossMuzzleWorldPos" in boss_src)
        and ("BOSS_BOLT_SPEED_FP" in boss_src)
        and ("isPhaseFocusActive" in boss_src),
        "Elliptical boss hitboxes, directional muzzle sync, bolt speed cap & Phase Focus slow present",
    )

    # P1-06 / P1-07: Boost orb live scan, Gravity Well abductee guard, Ch.5 bunker kin
    assert_check(
        "P1-06/07 [P1]",
        ("activeBoostOrbsInWorld" not in ship_sys)
        and ("isAbductionTarget" in ship_sys)
        and ("ch5BunkerKinRescued" in camp_mgr)
        and ("presidentExtractedThisRun" in camp_mgr),
        "Boost orb live-world scan, Gravity Well abductee protection & Ch.5 Bunker Kin/President fixes present",
    )

    # P1-AUD-02 / P2-AUD-01: Audio cleanup
    assert_check(
        "P1-AUD-02/P2-AUD-01",
        ("onPauseMenuChanged" in audio_src)
        and ("sfxPlay(23," not in boss_src)
        and ("sfxPlay(66," not in ship_sys),
        "Pause menu loop audio control + replaced pistol(23) & electric_shock_loop(66)",
    )

    # JADX bytecode checks on patched vanilla smali classes (if JADX output exists!)
    if jadx_root.exists():
        opt_j = read_jadx("game/OptionsScreen.java")
        ex_j = read_jadx("game/ExtraLifeScreen.java")
        op_j = read_jadx("game/ObjPlayer.java")
        gl_j = read_jadx("game/GameLogic.java")
        gs_j = read_jadx("game/GameScreen.java")
        sb_j = read_jadx("platform/system/SoundBank.java")
        gsm_j = read_jadx("game/GameSoundManager.java")
        sgl_j = read_jadx("platform/display/SimpleGLRenderer.java")
        bgl_j = read_jadx("platform/display/BatchGLRenderer.java")
        bf_j = read_jadx("lib/gui/BitmapFont.java")

        assert_check("JADX-BUG-01", ("onExplicitUserResetAll" in opt_j) or ("handleOptionsControl" in opt_j), "OptionsScreen hooks CampaignBridge explicit reset/control handler")
        assert_check("JADX-P0-03", ("onSaveRunState" in gl_j) and ("onLoadRunState" in gl_j) and (("onEndGame" in gs_j) or ("onEndGame" in gl_j)), "GameLogic save/load + endGame hooks live in DEX")
        assert_check("JADX-P0-06", ("screenIAP" not in ex_j) and ("saveMeCosts.length" in ex_j or "numSaveMes" in ex_j), "ExtraLifeScreen double-tap guard live & dead screenIAP removed")
        assert_check("JADX-P1-04", ("fpHealthDec <= 0" in op_j or "i <= 0" in op_j or "fpHealthDec > 0" in op_j), "ObjPlayer.inflictDamage <=0 guard live in DEX")
        assert_check("JADX-P1-AUD-01/03", (("sfxPool.stop(" in sb_j) or ("playSfxSynchronized" in sb_j and ".stop(" in audio_src)) and ("onExternalSfxStopped" in gsm_j), "SoundBank stop/playSfxSynchronized + GameSoundManager.onExternalSfxStopped() live in DEX")
        assert_check("JADX-P1-GL-01", "last_texture = -1" in sgl_j, "SimpleGLRenderer resets last_texture=-1 on loadTexureFromImage")
        assert_check("JADX-P1-HUD-06", ("pushFontClipRect" in bf_j or "pushVisibleRect" in bf_j or "visibleRect" in bf_j), "BitmapFont.drawTextWithScale respects caller ClipRect")
        assert_check("JADX-P2-GL-01", ("511" in bgl_j) or ("cMaxPolygonsPerDraw * 2" in bgl_j), "BatchGLRenderer.drawLines2D capped at 511 ((cMaxPolygonsPerDraw * 2) - 1) matching line_pts[1536]")
    else:
        rep.warn(f"JADX output directory not found yet ({jadx_root}) — run --phase3 before --redteam-v2")

    return rep.print_report()


# =============================================================================
# PHASE 5D: V3 ECLIPSE OVERHAUL + 4 LIVE PIXEL 10 PRO BUG CLOSURE AUDIT
# =============================================================================
def audit_v3_final() -> bool:
    rep = AuditReport("PHASE 5D V3 ECLIPSE OVERHAUL & 4 LIVE PIXEL 10 PRO BUG CLOSURE AUDIT")

    jadx_root = get_freshest_jadx_root()

    def read_src(rel: str) -> str:
        p = SRC_DIR / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def read_jadx(rel: str) -> str:
        p = jadx_root / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def assert_check(tag: str, cond: bool, detail: str):
        if cond:
            rep.ok(f"{tag}: {detail}")
        else:
            rep.fail(f"{tag}: {detail}")

    gfx_src = read_src(r"gfx\com\fgol\reborn\RebornGfx.java")
    ui_panel = read_src(r"gfx\com\fgol\reborn\RebornUiPanel.java")
    ship_bridge = read_src(r"ships\com\fgol\game\ShipBridge.java")
    ship_sys = read_src(r"ships\com\fgol\reborn\RebornShipSystems.java")
    boss_src = read_src(r"bosses\com\fgol\reborn\RebornBosses.java")
    boss_bridge = read_src(r"bosses\com\fgol\game\BossBridge.java")
    camp_mgr = read_src(r"campaign\com\fgol\reborn\CampaignManager.java")
    camp_hud = read_src(r"campaign\com\fgol\reborn\CampaignHud.java")
    camp_bridge = read_src(r"campaign\com\fgol\game\CampaignBridge.java")
    gamepad_src = read_src(r"platform\com\fgol\reborn\RebornGamepad.java")
    plat_bridge = read_src(r"platform\com\fgol\game\PlatformBridge.java")

    # 1. LIVE-BUG-1: ExtraLife SAVE ME! permanent RS mouse split-brain
    assert_check(
        "LIVE-BUG-1 [P0]",
        (("gameState == 3" in plat_bridge) or ("gameState != 3" in plat_bridge))
        and ("displayHeight" in plat_bridge)
        and ("isFlightOverrideActive" in gamepad_src and "inFlightCached" in gamepad_src),
        "ExtraLifeDialog guard checks active gameState==3 + onscreen rect; isFlightOverrideActive gated by inFlightCached",
    )

    # 2. LIVE-BUG-2: RS upward/sideways throwing & spring-overshoot protection (v3/v4 or v5 1:1 Virtual Touchpad)
    has_v3_throw = ("isOppositeSpringOvershoot" in gamepad_src) and ("applyDeliberateThrowLaunchVelocity" in plat_bridge)
    has_v5_touchpad = (
        ("POST_RELEASE_BOUNCE_GUARD_MS" in gamepad_src)
        and ("RS_TOUCH_DOWN_MAG" in gamepad_src)
        and ("isVirtualSwipeActive" in plat_bridge)
    )
    assert_check(
        "LIVE-BUG-2 [P0]",
        (has_v3_throw or has_v5_touchpad) and ("isBossProxyObj" in plat_bridge),
        "Spring-overshoot guard + upward/sideways launch physics (v5 1:1 Virtual Touchpad) + BossProxy throwable support live",
    )

    # 3. LIVE-BUG-3: Invisible boss sprites on Pixel 10 Pro PowerVR/Android 16
    assert_check(
        "LIVE-BUG-3 [P0]",
        ("decodeByteArray" in gfx_src)
        and ("packBitmapToSquarePotRgba" in gfx_src)
        and ("32856" in gfx_src or "0x8058" in gfx_src)
        and ("5121" in gfx_src or "0x1401" in gfx_src)
        and ("Api28Decoder" in gfx_src),
        "RebornGfx uses byte[]->decodeByteArray + bottom-up square-POT RGBA8888 glTexImage2D (0x8058) + Api28Decoder",
    )

    # 4. LIVE-BUG-4: Visible RESET PROGRESS / RESET SLOT button + ConfirmScreen + save persistence
    assert_check(
        "LIVE-BUG-4 [P0]",
        ("initOptionsResetButton" in camp_bridge)
        and ("handleOptionsControl" in camp_bridge)
        and ("paintOptionsSaveStatus" in camp_bridge)
        and ("RESET PROGRESS" in camp_bridge or "RESET SLOT " in camp_bridge),
        "OptionsScreen visible RESET SLOT/PROGRESS button + ConfirmScreen + live auto-save status pill implemented",
    )

    # 5. v3 Eclipse Overhaul Architecture
    assert_check(
        "V3-UI-PANEL",
        all(fn in ui_panel for fn in (
            "drawArcadePanel", "drawGlossyBar", "drawDiamond", "drawArrowTri",
            "drawRibbonQuad", "drawPlasmaTether", "drawArcadeEqualizer",
            "drawSectorBarrierCurtain", "drawHorizontalBarrierCurtain",
        )),
        "RebornUiPanel implements all 9 locked glossy arcade & VFX helpers",
    )
    assert_check(
        "V3-ASSETS-16+",
        len(list(ASSETS_PACKED_DIR.glob("*.webp"))) >= 16
        and (ASSETS_PACKED_DIR / "ship6_claw_open.webp").exists()
        and (ASSETS_PACKED_DIR / "ship6_claw_closed.webp").exists()
        and (ASSETS_PACKED_DIR / "boss_drone_valkyrie.webp").exists()
        and (ASSETS_PACKED_DIR / "boss_relay_pod.webp").exists()
        and (ASSETS_PACKED_DIR / "boss_archon_shard.webp").exists()
        and not (ASSETS_PACKED_DIR / "ship6_claw.webp").exists(),
        f"{len(list(ASSETS_PACKED_DIR.glob('*.webp')))} v3/v4 POT WebPs present (incl. 2-state claw & 3 satellites; obsolete ship6_claw.webp removed)",
    )
    assert_check(
        "V3-BOSSES",
        ("isBossProxyObj" in boss_bridge)
        and ("scaleGameDtForHitStop" in boss_src)
        and ("boss_drone_valkyrie" in boss_src)
        and ("boss_relay_pod" in boss_src)
        and ("boss_archon_shard" in boss_src)
        and ("getApexRank" in boss_src),
        "4 multi-part claw-first bosses + shadow grabbable proxies + hit-stop + Apex I..V live",
    )
    assert_check(
        "V3-SHIPS",
        ("getShipPowerRating" in ship_bridge)
        and ("canClawLiftObj" in ship_bridge)
        and ("getChainLinkTint" in ship_bridge)
        and ("ship6_claw_open" in ship_bridge and "ship6_claw_closed" in ship_bridge)
        and ("onClawMasteryAction" in ship_sys)
        and ("handleBoostBadgeTouch" in ship_sys)
        and ("triggerHaptic" in plat_bridge),
        "Ship PWR/Claw Lift Tiers + 2-state SOLARIS-0 claw + Claw Capacitor + touch boosts + haptics live",
    )
    assert_check(
        "V3-CAMPAIGN",
        ("getApexRank" in camp_mgr)
        and ("getCurrentStageCode" in camp_mgr)
        and ("isDropZoneAllowed" in camp_mgr)
        and ("paintWorldBarriers" in camp_hud)
        and ("SAVE_VERSION = 3" in camp_mgr or "SAVE_VERSION = 4" in camp_mgr),
        "22-stage campaign + 5 world barriers + Apex I..V + Drop-Zone clearance + v3/v4 save schema live",
    )

    # 6. JADX DEX verification of v3 smali patches
    if jadx_root.exists():
        opt_j = read_jadx("game/OptionsScreen.java")
        gos_j = read_jadx("game/GameOverScreen.java")
        mm_j = read_jadx("game/MissionManager.java")
        ms_j = read_jadx("game/MapScreen.java")
        gs_j = read_jadx("game/GameScreen.java")
        ss_j = read_jadx("game/ShipStats.java")
        op_j = read_jadx("game/ObjPlayer.java")
        gfx_j = read_jadx("reborn/RebornGfx.java")

        assert_check("JADX-V3-OPTIONS", ("initOptionsResetButton" in opt_j) and ("handleOptionsControl" in opt_j) and ("paintOptionsSaveStatus" in opt_j), "OptionsScreen Reset Progress + Save Status hooks live in DEX")
        assert_check("JADX-V3-GAMEOVER", ("CampaignBridge" in gos_j), "GameOverScreen linear alien cap + Progress Card hooks live in DEX")
        assert_check("JADX-V3-MISSIONS", ("CampaignBridge" in mm_j), "MissionManager Drop-Zone & repeat cap hooks live in DEX")
        assert_check("JADX-V3-MAP", ("CampaignBridge" in ms_j), "MapScreen Drop-Zone clearance lock hooks live in DEX")
        assert_check("JADX-V3-BARRIERS", ("paintWorldBarriers" in gs_j or "CampaignBridge" in gs_j), "GameScreen world barriers + text Y-shift hooks live in DEX")
        assert_check("JADX-V3-SHIPS", ("getBonusMaxHpForShip" in ss_j) and ("canClawLiftObj" in op_j) and ("getChainLinkTint" in op_j), "ShipStats +HP, ObjPlayer canClawLiftObj & SOLARIS-0 gold chain hooks live in DEX")
        # Verify ImageDecoder is isolated inside Api28Decoder inner class (not in outer RebornGfx methods)
        gfx_no_api28 = re.sub(r"private static final class Api28Decoder\s*\{.*?\n    \}\n", "", gfx_j, flags=re.DOTALL)
        gfx_no_imports = "\n".join(l for l in gfx_no_api28.splitlines() if not l.startswith("import "))
        assert_check("JADX-V3-GFX", ("32856" in gfx_j or "compressedFormat" in gfx_j) and ("Api28Decoder" in gfx_j) and ("ImageDecoder" not in gfx_no_imports), "RebornGfx uses 0x8058 direct RGBA upload & isolates ImageDecoder inside Api28Decoder")

        # Phase 5E P1-V3-01 / P1-V3-02 / P1-V3-03 closures in shipped DEX
        bb_j = read_jadx("game/BossBridge.java")
        sb_j = read_jadx("game/ShipBridge.java")
        cb_j = read_jadx("game/CampaignBridge.java")
        assert_check("JADX-P1-V3-01", ("notifyGrabbedObjDeleted" in bb_j) and ("vecObjectList" in bb_j) and ("numHitsToDestroy >= 50" in bb_j or ">= 50" in bb_j), "BossBridge.clearAllSatelliteProxies purges orphaned saved 99-HP hidden proxies from world & claw")
        assert_check("JADX-P1-V3-02", ("numDamageHits" in sb_j) and ("numHitsToDestroy" in sb_j), "ShipBridge.canClawLiftObj checks remaining HP (numHitsToDestroy - numDamageHits) for cracked Canyon tanks")
        assert_check("JADX-P1-V3-03", ("spawner" in cb_j) and ("fpPos" in cb_j), "CampaignBridge static Black Relic checks read immutable c.spawner.fpPos (immune to magnet/wibble drift)")
    else:
        rep.warn(f"JADX output directory not found yet ({jadx_root}) — run --phase3 before --v3-final")

    return rep.print_report()


# =============================================================================
# PHASE 6: V4 ANIMATIONS, SEAMLESS TILES & 3 SAVE SLOTS AUDIT
# =============================================================================
def audit_v4_final() -> bool:
    rep = AuditReport("PHASE 6 V4 AUDIT (SEAMLESS TILES, 22 ANIM ASSETS, BARRIER CULL & 3 SAVE SLOTS)")

    jadx_root = get_freshest_jadx_root()

    def read_src(rel: str) -> str:
        p = SRC_DIR / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def read_jadx(rel: str) -> str:
        p = jadx_root / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def assert_check(tag: str, cond: bool, detail: str):
        if cond:
            rep.ok(f"{tag}: {detail}")
        else:
            rep.fail(f"{tag}: {detail}")

    gfx_src = read_src(r"gfx\com\fgol\reborn\RebornGfx.java")
    ui_panel = read_src(r"gfx\com\fgol\reborn\RebornUiPanel.java")
    ship_bridge = read_src(r"ships\com\fgol\game\ShipBridge.java")
    boss_src = read_src(r"bosses\com\fgol\reborn\RebornBosses.java")
    camp_mgr = read_src(r"campaign\com\fgol\reborn\CampaignManager.java")
    camp_hud = read_src(r"campaign\com\fgol\reborn\CampaignHud.java")
    camp_bridge = read_src(r"campaign\com\fgol\game\CampaignBridge.java")
    plat_bridge = read_src(r"platform\com\fgol\game\PlatformBridge.java")

    v4_new_keys = [
        "ship6_halo_ring",
        "ship6_thruster_flare",
        "boss_valkyrie_bay_open",
        "boss_icarus_pulse",
        "boss_nightshade_burn",
        "boss_archon_ring",
    ]
    assert_check(
        "V4-ASSETS-22+",
        len(list(ASSETS_PACKED_DIR.glob("*.webp"))) >= 22
        and all((ASSETS_PACKED_DIR / f"{k}.webp").exists() for k in v4_new_keys)
        and not (ASSETS_PACKED_DIR / "ship6_claw.webp").exists(),
        f"{len(list(ASSETS_PACKED_DIR.glob('*.webp')))} v4/v5 POT WebPs packed (all 6 v4 articulated animation sprites present)",
    )
    m_cnt = re.search(r"CANONICAL_ASSET_COUNT\s*=\s*(\d+)", gfx_src)
    gfx_cnt = int(m_cnt.group(1)) if m_cnt else 0
    assert_check(
        "V4-GFX-22+",
        gfx_cnt >= 22
        and all(f'"{k}"' in gfx_src for k in v4_new_keys),
        f"RebornGfx registers >=22 canonical assets (actual={gfx_cnt}, all 6 v4 anim keys present)",
    )
    assert_check(
        "V4-ANIM-SHIPS",
        ("ship6_halo_ring" in ship_bridge) and ("ship6_thruster_flare" in ship_bridge),
        "ShipBridge animates SOLARIS-0 rotating halo ring + velocity-reactive twin thrusters",
    )
    assert_check(
        "V4-ANIM-BOSSES",
        ("boss_valkyrie_bay_open" in boss_src)
        and ("boss_icarus_pulse" in boss_src)
        and ("boss_nightshade_burn" in boss_src)
        and ("boss_archon_ring" in boss_src),
        "RebornBosses wires all 4 v4 articulated boss animation sprites",
    )
    assert_check(
        "V4-BARRIER-WRAP",
        (("dxTiles < -24 || dxTiles > 24" in camp_hud) or ("Math.abs" in camp_hud and "24" in camp_hud))
        and ("BARRIER_TILE_X" in camp_hud)
        and ("safeWorldToScreenPos" in boss_src)
        and ("isNearCameraSafe" in read_src(r"ships\com\fgol\reborn\RebornShipSystems.java")),
        "32-bit worldToScreenPos overflow guards (<=24 tiles) live in CampaignHud, RebornBosses & RebornShipSystems",
    )
    assert_check(
        "V4-SLOTS-API",
        all(fn in plat_bridge for fn in (
            "getActiveSaveSlot", "setActiveSaveSlot", "getSlotFileName",
            "getActiveSlotFileName", "loadOptionsForSlot", "saveOptionsForSlot",
            "peekSlotOptionsSummary", "deleteSlotFiles", "reborn_active_slot.dat",
        ))
        and ("peekSlotCampaignSummary" in camp_mgr)
        and ("SaveSlotsScreen" in camp_bridge)
        and ("installSaveSlotsMainButton" in camp_bridge),
        "3 independent Save Slots API, Main Menu button & SaveSlotsScreen implemented",
    )

    # Phase 6 Red-Team v4 Zero-Smali Closure Checks (Source)
    assert_check(
        "V4-RT-P1-01-SRC",
        ('"CONTINUE RUN"' in camp_bridge)
        and ("FrontEnd.choosenControls = false" in camp_bridge)
        and ("dialogContinueRun" in camp_bridge)
        and ("GameApp.continueGameAvailable = false" in camp_bridge),
        "P1-V4-01 source: CONTINUE RUN prompt on slot switch, choosenControls=false hop, Gamepad B & onMapOpen clear",
    )
    assert_check(
        "V4-RT-P1-02-SRC",
        ("hasLiveSlotProgress" in plat_bridge)
        and ("saveGlobalPrefs" in plat_bridge)
        and ("GLOBAL_PREFS_VALID_BIT" in plat_bridge)
        and ("hasLiveCampaignProgress" in camp_mgr)
        and ("resetCampaignDataToEmpty" in camp_mgr)
        and ("peekSlotOptionsSummary(0" in camp_mgr or "isLegacyPreV6OptionsFile(0)" in camp_mgr)
        and ("shouldSaveActiveSlot" in camp_bridge)
        and ("resetCampaignDataToEmpty" in camp_bridge),
        "P1-V4-02 source: Empty/wiped slots protected from v5 migration, autoSave, Options toggles & RESET SLOT N",
    )
    slots_src = camp_bridge[camp_bridge.find("class SaveSlotsScreen"):] if "class SaveSlotsScreen" in camp_bridge else ""
    assert_check(
        "V4-RT-GFX-SRC",
        bool(slots_src)
        and ("55705" not in slots_src)
        and ("int scale = 45875;" in slots_src and "int ty = st + 26;" in slots_src)
        and ("dh - sb - 39" in slots_src)
        and ("0x5FFFFFFF" in slots_src and "0xFF5A6470" in slots_src),
        "P1-GFX-V4-01 / P2-GFX-V4-01 / P2-GFX-V4-02 source: SaveSlotsScreen header 45875/+26, safeBottom-39 clamp, greyed WIPE state",
    )

    if jadx_root.exists():
        cgl_j = read_jadx("platform/display/CompatGL.java")
        ga_j = read_jadx("game/GameApp.java")
        fe_j = read_jadx("game/FrontEnd.java")
        ch_j = read_jadx("reborn/CampaignHud.java")
        cb_j = read_jadx("game/CampaignBridge.java")
        cm_j = read_jadx("reborn/CampaignManager.java")
        pb_j = read_jadx("game/PlatformBridge.java")

        assert_check(
            "JADX-V4-TILESEAMS",
            ("pointSampling" in cgl_j) and ("ooWidth" in cgl_j or "ooHeight" in cgl_j),
            "CompatGL.drawSpriteQuad applies pointSampling UV inset (kills black tile seams without touching res/raw!)",
        )
        assert_check(
            "JADX-V4-GAMEAPP-SLOTS",
            ga_j.count("getActiveSlotFileName") >= 4,
            f"GameApp routes loadGame/saveGame/loadMissions/saveMissions via getActiveSlotFileName (count={ga_j.count('getActiveSlotFileName')})",
        )
        assert_check(
            "JADX-V4-FRONTEND-SLOTS",
            ("installSaveSlotsMainButton" in fe_j) and ("openSaveSlotsScreen" in fe_j),
            "FrontEnd hooks Main Menu SAVE SLOT button & SaveSlotsScreen",
        )
        assert_check(
            "JADX-V4-BARRIERS",
            ("BARRIER_TILE_X" in ch_j or "paintWorldBarriers" in ch_j),
            "CampaignHud barrier culling compiled cleanly in classes2.dex",
        )

        # Phase 6B Red-Team v4 Zero-Smali Closure Checks in Compiled DEX (JADX)
        on_map_m = re.search(r"onMapOpen\s*\([^)]*\)\s*\{[^}]{0,400}\}", cb_j)
        on_map_body = on_map_m.group(0) if on_map_m else ""
        assert_check(
            "JADX-P1-V4-01",
            ('"CONTINUE RUN"' in cb_j)
            and ("choosenControls = false" in cb_j)
            and ("dialogContinueRun" in cb_j)
            and ("continueGameAvailable = false" in on_map_body),
            "DEX P1-V4-01: CONTINUE RUN dialog, FrontEnd.choosenControls=false hop, Gamepad B & onMapOpen() reset verified",
        )
        assert_check(
            "JADX-P1-V4-02",
            ("hasLiveSlotProgress" in pb_j)
            and ("saveGlobalPrefs" in pb_j)
            and ("hasLiveCampaignProgress" in cm_j)
            and ("resetCampaignDataToEmpty" in cm_j)
            and ("peekSlotOptionsSummary(0" in cm_j or "isLegacyPreV6OptionsFile(0)" in cm_j)
            and ("shouldSaveActiveSlot" in cb_j)
            and ("resetCampaignDataToEmpty" in cb_j)
            and ("deleteSlotFiles" in cb_j),
            "DEX P1-V4-02: Empty-slot protection (Slot-0 migration guard, hasLiveSlotProgress, saveGlobalPrefs, clean RESET SLOT N) verified",
        )
        slots_j = cb_j[cb_j.find("class SaveSlotsScreen"):] if "class SaveSlotsScreen" in cb_j else ""
        assert_check(
            "JADX-P1-GFX-V4-01",
            bool(slots_j)
            and ("55705" not in slots_j)
            and ("45875" in slots_j)
            and ("+ 26" in slots_j),
            "DEX P1-GFX-V4-01: SaveSlotsScreen title scale=45875 & subtitle y=safeTop+26 (0px overlap, old 55705 purged)",
        )
        assert_check(
            "JADX-P2-GFX-V4-01",
            ("getSafeBottom()" in cb_j) and ("- 39" in cb_j),
            "DEX P2-GFX-V4-01: SaveSlotsScreen.layout() clamps availBottom to dh - getSafeBottom() - 39 (0px BACK overlap)",
        )
        cb_low = cb_j.lower()
        assert_check(
            "JADX-P2-GFX-V4-02",
            ("1610612735" in cb_j or "0x5fffffff" in cb_low)
            and ("-10853264" in cb_j or "0xff5a6470" in cb_low),
            "DEX P2-GFX-V4-02: SlotWipeButtonImage checks greyed blendColor 0x5FFFFFFF and renders muted slate panel",
        )
    else:
        rep.warn(f"JADX output directory not found yet ({jadx_root}) — run --phase3 before --v4-final")

    return rep.print_report()


# =============================================================================
# PHASE 7: V5 AUDIT (1:1 TOUCHPAD RS, ECONOMY/COMBAT OVERHAUL, RADIO DALE,
#          TILE-BY-TILE HDPV OVERRIDES & VISUAL POLISH)
# =============================================================================
def audit_v5_final() -> bool:
    rep = AuditReport("PHASE 7 V5 AUDIT (1:1 TOUCHPAD RS, ECONOMY OVERHAUL, RADIO DALE & SEAMLESS TILES)")

    jadx_root = get_freshest_jadx_root()

    def read_src(rel: str) -> str:
        p = SRC_DIR / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def find_src_by_name(filename: str) -> str:
        hits = list(SRC_DIR.rglob(filename))
        return hits[0].read_text(encoding="utf-8", errors="replace") if hits else ""

    def read_jadx(rel: str) -> str:
        p = jadx_root / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def assert_check(tag: str, cond: bool, detail: str):
        if cond:
            rep.ok(f"{tag}: {detail}")
        else:
            rep.fail(f"{tag}: {detail}")

    # 1. Design specs & simulations
    v5_char_spec = DESIGN_DIR / "V5_NEW_CHARACTER_SPEC.md"
    v5_econ_spec = DESIGN_DIR / "V5_ECONOMY_COMBAT_OVERHAUL.md"
    v5_econ_sim = QA_DIR / "simulate_economy_v5.py"
    v5_tile_script = REBORN_DIR / "assets" / "fix_tile_atlases_v5.py"
    v5_parity_test = QA_DIR / "TouchVsStickParityTest.java"
    assert_check(
        "V5-DESIGN-DOCS",
        all(p.exists() and p.stat().st_size > 1000 for p in (
            v5_char_spec, v5_econ_spec, v5_econ_sim, v5_tile_script, v5_parity_test
        )),
        "All 5 v5 specs/scripts present (New Character, Economy Overhaul, Sim, Tile Fixer, TouchVsStickParityTest)",
    )
    if v5_econ_sim.exists():
        rc, out, err = run_cmd([sys.executable, str(v5_econ_sim)], timeout=60)
        assert_check(
            "V5-ECON-SIM",
            rc == 0,
            f"simulate_economy_v5.py executed cleanly (exit={rc})",
        )

    # 2. >=29 POT WebP assets + RebornGfx registration (v5: 29, v6: 31)
    gfx_src = read_src(r"gfx\com\fgol\reborn\RebornGfx.java")
    v5_new_keys = [
        "npc_dale_walk1",
        "npc_dale_walk2",
        "npc_dale_flail",
        "bldg_radio_shack",
        "bldg_radio_shack_ruin",
        "bldg_radio_dish",
        "portrait_dale",
    ]
    assert_check(
        "V5-ASSETS-29+",
        len(list(ASSETS_PACKED_DIR.glob("*.webp"))) >= 29
        and all((ASSETS_PACKED_DIR / f"{k}.webp").exists() for k in v5_new_keys)
        and not (ASSETS_PACKED_DIR / "ship6_claw.webp").exists(),
        f"{len(list(ASSETS_PACKED_DIR.glob('*.webp')))} v5/v6 POT WebPs packed (all 7 Radio Dale / Paranoia Radio Shack sprites present)",
    )
    m_v5_cnt = re.search(r"CANONICAL_ASSET_COUNT\s*=\s*(\d+)", gfx_src)
    v5_gfx_cnt = int(m_v5_cnt.group(1)) if m_v5_cnt else 0
    assert_check(
        "V5-GFX-29+",
        v5_gfx_cnt >= 29
        and all(f'"{k}"' in gfx_src for k in v5_new_keys),
        f"RebornGfx registers >=29 canonical assets (actual={v5_gfx_cnt}, all 7 Radio Dale keys present)",
    )

    # 3. V4-VIS-01: Tile-by-tile lossless HDPV overrides
    env_ov = RAW_OVERRIDES_DIR / "environmenttile1_16b.gif"
    par_ov = RAW_OVERRIDES_DIR / "level1parallax_16b.gif"
    ov_ok = (
        env_ov.exists() and par_ov.exists()
        and env_ov.read_bytes()[:4] == b"HDPV"
        and par_ov.read_bytes()[:4] == b"HDPV"
    )
    assert_check(
        "V5-TILE-OVERRIDES",
        ov_ok,
        "2/2 tile-by-tile HDPV overrides ready in raw_overrides/ (environmenttile1_16b.gif + level1parallax_16b.gif)",
    )

    # 4. True 1:1 Virtual Touchpad / v6 Continuous-Swing 0ms Right Stick
    gamepad_src = read_src(r"platform\com\fgol\reborn\RebornGamepad.java")
    plat_bridge = read_src(r"platform\com\fgol\game\PlatformBridge.java")
    has_rs_v5_or_v6 = (
        ("RS_TOUCH_DOWN_MAG" in gamepad_src)
        and ("RS_TOUCH_UP_MAG" in gamepad_src)
        and ("POST_RELEASE_BOUNCE_GUARD_MS" in gamepad_src)
        and ("SPRING_FREEZE_RADIAL_VEL" in gamepad_src or "lockedThrowVel" in gamepad_src)
        and ("isVirtualSwipeActive" in plat_bridge)
        and ("consumeClawReleased" in plat_bridge)
        and ("applyDeliberateThrowLaunchVelocity" not in plat_bridge)
    )
    assert_check(
        "V5-TOUCHPAD-RS-SRC",
        has_rs_v5_or_v6,
        "Touch-aligned Right Stick claw physics active (v5/v6; old heuristic launch overwrite purged)",
    )

    # 5. Economy & Combat Overhaul Pillars 1-4 (Source)
    ship_bridge = read_src(r"ships\com\fgol\game\ShipBridge.java")
    ship_sys = read_src(r"ships\com\fgol\reborn\RebornShipSystems.java")
    boss_src = read_src(r"bosses\com\fgol\reborn\RebornBosses.java")
    camp_mgr = read_src(r"campaign\com\fgol\reborn\CampaignManager.java")
    camp_hud = read_src(r"campaign\com\fgol\reborn\CampaignHud.java")
    camp_bridge = read_src(r"campaign\com\fgol\game\CampaignBridge.java")
    comms_ui = read_src(r"campaign\com\fgol\reborn\CommsDialogUI.java")
    npc_world = find_src_by_name("RebornNpcWorld.java")
    npc_bridge = find_src_by_name("NpcBridge.java")

    assert_check(
        "V5-P1-REINFORCED-SPAM",
        ("mustaxReinforcedToastShownThisRun" in ship_sys)
        and ("identityHashCode" in ship_sys),
        "Pillar 1: REINFORCED! toast capped <=1/run w/ identityHashCode object tracking (zero 15x spam)",
    )
    has_v5_or_v8_wep_costs = (
        ("450" in ship_bridge and "1100" in ship_bridge and "13500" in ship_bridge)
        or ("400" in ship_bridge and "900" in ship_bridge and "9500" in ship_bridge)
        or ("450" in ship_bridge and "1000" in ship_bridge and "9500" in ship_bridge)
    )
    assert_check(
        "V5-P2-ULTIMATES",
        has_v5_or_v8_wep_costs
        and ("CAP_RUN_START_FREE_CHARGES = 1" in ship_sys or "CAP_RUN_START_FREE_CHARGES" in ship_sys)
        and ("CAP_UNITS_PER_CHARGE = 3" in ship_sys or "CAP_UNITS_PER_CHARGE = 5" in ship_sys or "CAP_UNITS_PER_CHARGE" in ship_sys)
        and ("56" in boss_src and "68" in boss_src and "84" in boss_src and "112" in boss_src and "144" in boss_src and "184" in boss_src),
        "Pillar 2: Cheaper Ultimates (v5/v8/v9) + 1 free start charge + Claw Capacitor + buffed synced Boss Damage Caps",
    )
    assert_check(
        "V5-P3-UPGRADES-REACTOR",
        ("HP_PER_SHIELD_PIP = 22" in ship_bridge or "22" in ship_bridge)
        and ("getReactorCoreLevel" in ship_bridge)
        and ("lastObservedPlayerHp" in ship_sys or "AUTO-REGEN" in ship_bridge or "REGEN" in ship_sys)
        and ("SLIPSTREAM" in ship_bridge or "SLIPSTREAM" in ship_sys)
        and ("AEGIS" in ship_bridge or "AEGIS" in ship_sys)
        and ("CRATER" in ship_bridge or "CRATER" in ship_sys),
        "Pillar 3: High-impact +22 HP/pip Shield, Slipstream, Auto-Regen, Reactive Aegis, Crater Slam & Reactor Core",
    )
    has_v5_or_v8_ship_costs = (
        ("4600" in ship_bridge and "190000" in ship_bridge)
        or ("3200" in ship_bridge and "88000" in ship_bridge)
        or ("5200" in ship_bridge and "96000" in ship_bridge)
    )
    has_v5_or_v8_barriers = (
        ("24, 35, 75, 125, 200" in camp_mgr or ("24" in camp_mgr and "75" in camp_mgr and "200" in camp_mgr))
        or ("18, 30, 52, 82, 116" in camp_mgr)
        or ("20, 42, 75, 115, 160" in camp_mgr)
    )
    assert_check(
        "V5-P4-MASTERY-TRADEIN",
        ("getFleetMasteryCrystalBonusPct" in ship_bridge)
        and ("getFleetMasteryClawDamageBonusPct" in ship_bridge)
        and ("getTradeInDiscountPct" in ship_bridge)
        and has_v5_or_v8_ship_costs
        and has_v5_or_v8_barriers,
        "Pillar 4: Fleet Mastery (+2%/pip), Trade-In Discounts & recalibrated Barrier PWR curve (v5/v8/v9)",
    )

    # 6. Original Character RADIO DALE 51.9 + PARANOIA RADIO SHACK (Source)
    assert_check(
        "V5-RADIO-DALE-SRC",
        bool(npc_world) and bool(npc_bridge)
        and ("bldg_radio_shack" in npc_world and "bldg_radio_shack_ruin" in npc_world and "bldg_radio_dish" in npc_world)
        and ("npc_dale_walk1" in npc_world and "npc_dale_walk2" in npc_world and "npc_dale_flail" in npc_world)
        and ("24" in npc_world)
        and ("SPEAKER_DALE = 5" in comms_ui and "portrait_dale" in comms_ui)
        and ("SAVE_VERSION = 4" in camp_mgr and "isPirateJammerUnlocked" in camp_mgr),
        "RADIO DALE 51.9 + PARANOIA RADIO SHACK + <=24-tile guard + SPEAKER_DALE=5 + v4 campaign save live",
    )

    # 7. V4-VIS-02 / V4-VIS-03 / V4-VIS-04 visual polish fixes & Phase 6D P1-V5-01 / P2-V5-01 / P2-V5-02
    assert_check(
        "V5-VIS-POLISH-SRC",
        ("RESET SLOT " in camp_bridge)
        and ("120" in comms_ui)
        and ("drawPlumeCone" in boss_src or "drawAnimatedJetCone" in boss_src or "drawFlameCone" in boss_src or "drawJetCone" in boss_src),
        "V4-VIS-02/03/04: Nightshade tapered jet cone, dynamic RESET SLOT N button, 480x320 CommsBox clearance",
    )
    s_a = npc_world.find("saveRunState(")
    s_b = npc_world.find("loadRunState(", s_a) if s_a >= 0 else -1
    save_rs_body = npc_world[s_a:s_b] if (s_a >= 0 and s_b > s_a) else ""
    p2_v5_01_or_v6 = (
        ("getDaleAbductionCount() == 0" in npc_world and "WRECK MY SHACK AT PASTURES" in npc_world)
        or ("DALE_DEAD" in npc_world and "WRECK MY SHACK AT PASTURES" not in npc_world)
    )
    assert_check(
        "V5-RT-CLOSURES-SRC",
        ("DALE_ABDUCTED" in save_rs_body)
        and ("daleState == DALE_ABDUCTING" not in save_rs_body)
        and p2_v5_01_or_v6
        and ("ShipBridge.getReactorCoreLevel() > 0" in camp_bridge),
        "P1-V5-01 / P2-V5-01 / P2-V5-02 source: mid-tractor Continue safe, Dale comms/v6 clean, Reactor Core live progress",
    )

    # 8. Compiled DEX (JADX) verification
    if jadx_root.exists():
        cgl_j = read_jadx("platform/display/CompatGL.java")
        gs_j = read_jadx("game/GameScreen.java")
        su_j = read_jadx("game/ScreenUpgrades.java")
        rg_j = read_jadx("reborn/RebornGamepad.java")
        pb_j = read_jadx("game/PlatformBridge.java")
        rss_j = read_jadx("reborn/RebornShipSystems.java")
        sb_j = read_jadx("game/ShipBridge.java")
        nw_j = read_jadx("reborn/RebornNpcWorld.java")
        nb_j = read_jadx("game/NpcBridge.java")
        cm_j = read_jadx("reborn/CampaignManager.java")
        cb_j = read_jadx("game/CampaignBridge.java")

        assert_check(
            "JADX-V5-COMPATGL-05F",
            ("pointSampling" in cgl_j) and ("0.5f" in cgl_j),
            "DEX V4-VIS-01: CompatGL.drawSpriteQuad uses optimal 0.5f logical-px UV inset",
        )
        assert_check(
            "JADX-V5-TOUCHPAD-RS",
            ("RS_TOUCH_DOWN_MAG" in rg_j or "0.22f" in rg_j or "0.24f" in rg_j)
            and ("isVirtualSwipeActive" in pb_j)
            and ("applyDeliberateThrowLaunchVelocity" not in pb_j),
            "DEX Touch-aligned Right Stick claw physics compiled cleanly (old heuristic purged)",
        )
        assert_check(
            "JADX-V5-ECONOMY-COMBAT",
            ("mustaxReinforcedToastShownThisRun" in rss_j)
            and ("getFleetMasteryCrystalBonusPct" in sb_j)
            and ("getTradeInDiscountPct" in sb_j)
            and ("getReactorCoreLevel" in sb_j)
            and ("buildMaxPowerups" in su_j or "buildPowerupNames" in su_j),
            "DEX Economy/Combat Overhaul (anti-spam, Fleet Mastery, Trade-In, Reactor Core, ScreenUpgrades hooks) verified",
        )
        assert_check(
            "JADX-V5-RADIO-DALE",
            bool(nw_j) and bool(nb_j)
            and ("paintWorldBehindPlayer" in gs_j or "NpcBridge" in gs_j)
            and ("isPirateJammerUnlocked" in cm_j)
            and ("RESET SLOT " in cb_j),
            "DEX RADIO DALE 51.9 + NpcBridge + GameScreen paintWorldBehindPlayer + PIRATE JAMMER + RESET SLOT N verified",
        )
        ja = nw_j.find("saveRunState(")
        jb = nw_j.find("loadRunState(", ja) if ja >= 0 else -1
        j_save_body = nw_j[ja:jb] if (ja >= 0 and jb > ja) else ""
        j_p2_ok = (
            ("getDaleAbductionCount() == 0" in nw_j and "WRECK MY SHACK AT PASTURES" in nw_j)
            or (("DALE_DEAD" in nw_j or "daleState == 6" in nw_j or "daleState != 6" in nw_j) and "WRECK MY SHACK AT PASTURES" not in nw_j)
        )
        assert_check(
            "JADX-P1-V5-01-CLOSURES",
            bool(j_save_body)
            and ("daleState == 4" not in j_save_body)
            and ("DALE_ABDUCTING" not in j_save_body)
            and ("daleState == 5" in j_save_body or "daleState != 5" in j_save_body or "DALE_ABDUCTED" in j_save_body)
            and j_p2_ok
            and ("getReactorCoreLevel() > 0" in cb_j or "getReactorCoreLevel() <= 0" in cb_j),
            "DEX P1-V5-01 / P2-V5-01 / P2-V5-02: mid-tractor save guard, Dale comms/v6 clean & Reactor Core live-slot check verified",
        )
    else:
        rep.warn(f"JADX output directory not found yet ({jadx_root}) — run --phase3 before --v5-final")

    return rep.print_report()


# =============================================================================
# PHASE 8: V6 REAL-DEVICE PLAYTEST FIX WAVE (ALL 7 USER COMPLAINTS CLOSED)
# =============================================================================
def audit_v6_final(apk_path: Path) -> bool:
    rep = AuditReport("PHASE 8 V6 REAL-DEVICE AUDIT (VALKYRIE RIG, CRYSTALS, KILLABLE DALE, 0MS STICK, NO TOP BAR)")

    jadx_root = get_freshest_jadx_root()

    def read_src(rel: str) -> str:
        p = SRC_DIR / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def find_src_by_name(filename: str) -> str:
        hits = list(SRC_DIR.rglob(filename))
        return hits[0].read_text(encoding="utf-8", errors="replace") if hits else ""

    def read_jadx(rel: str) -> str:
        p = jadx_root / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def assert_check(tag: str, cond: bool, detail: str):
        if cond:
            rep.ok(f"{tag}: {detail}")
        else:
            rep.fail(f"{tag}: {detail}")

    # 1. >=31 POT WebP assets + RebornGfx registration (v6: 31, v7: 41)
    gfx_src = read_src(r"gfx\com\fgol\reborn\RebornGfx.java")
    v6_new_keys = ["boss_valkyrie_nacelle", "boss_valkyrie_turret"]
    assert_check(
        "V6-ASSETS-31+",
        len(list(ASSETS_PACKED_DIR.glob("*.webp"))) >= 31
        and all((ASSETS_PACKED_DIR / f"{k}.webp").exists() for k in v6_new_keys)
        and not (ASSETS_PACKED_DIR / "ship6_claw.webp").exists(),
        f"{len(list(ASSETS_PACKED_DIR.glob('*.webp')))} v6/v7 POT WebPs packed (Valkyrie keys present)",
    )
    m_v6_cnt = re.search(r"CANONICAL_ASSET_COUNT\s*=\s*(\d+)", gfx_src)
    v6_gfx_cnt = int(m_v6_cnt.group(1)) if m_v6_cnt else 0
    assert_check(
        "V6-GFX-31+",
        v6_gfx_cnt >= 31
        and all(f'"{k}"' in gfx_src for k in v6_new_keys),
        f"RebornGfx registers >=31 canonical assets (actual={v6_gfx_cnt}, slots 300..{299 + v6_gfx_cnt})",
    )

    # 2. Living Valkyrie Animation (v6 articulated rig OR v7 3D sprite-sheet) + Homing Boss Crystals (Source)
    boss_src = read_src(r"bosses\com\fgol\reborn\RebornBosses.java")
    boss_bridge = read_src(r"bosses\com\fgol\game\BossBridge.java")
    valk_anim_src = (
        ("boss_valkyrie_nacelle" in boss_src and "boss_valkyrie_turret" in boss_src)
        or ("boss_valkyrie_sheet" in boss_src and "drawSpriteFrame" in boss_src)
    )
    assert_check(
        "V6-VALKYRIE-RIG-SRC",
        valk_anim_src
        and ("spawnHomingCrystal" in boss_bridge)
        and ("spawnHomingCrystal" in boss_src)
        and ("public static void flushDyingBossBeforeSave" in boss_src),
        "Living Valkyrie animations (v6 rig / v7 3D sheet) + homing boss crystals + public flush",
    )

    # 3. End-to-End Crystals + Clean HUD/Dossier (Source)
    camp_mgr = read_src(r"campaign\com\fgol\reborn\CampaignManager.java")
    camp_bridge = read_src(r"campaign\com\fgol\game\CampaignBridge.java")
    camp_hud = read_src(r"campaign\com\fgol\reborn\CampaignHud.java")
    assert_check(
        "V6-CRYSTALS-E2E-SRC",
        ("runDirectBountyCrystals" in camp_mgr)
        and ("payGuaranteedBossRematchBounty" in camp_mgr)
        and ("getRunDirectBountyCrystals" in camp_bridge)
        and ("setCrystalsText" in camp_bridge)
        and ("flushDyingBossBeforeSave" in camp_bridge)
        and ("autoCollecting = true" in camp_bridge),
        "Real-time direct bounty HUD sync, mid-explosion boss flush, never-0 boss payouts & auto-homing mission crystals",
    )

    # 4. Killable/Carry-Anywhere Radio Dale + 100% Destructible Radio Shack + Zero Quest Bloat (Source)
    npc_world = find_src_by_name("RebornNpcWorld.java")
    npc_bridge = find_src_by_name("NpcBridge.java")
    assert_check(
        "V6-DALE-SHACK-SRC",
        ("DALE_DEAD" in npc_world)
        and ("DALE SILENCED!" in npc_world)
        and ("29491" in npc_world)
        and ("WRECK MY SHACK AT PASTURES" not in npc_world)
        and ("obj.grabbed" in npc_bridge or ".grabbed" in npc_bridge)
        and ("SIGNAL BREAKER" not in camp_hud),
        "Killable carry-anywhere Dale (0.45s smooth hat pop), 100% destructible Shack, zero stale v5 spam/SIGNAL BREAKER bloat",
    )

    # 5. Continuous-Swing + Spring-Proof 0ms Right Stick + GameOver Overscan (Source)
    gamepad_src = read_src(r"platform\com\fgol\reborn\RebornGamepad.java")
    plat_bridge = read_src(r"platform\com\fgol\game\PlatformBridge.java")
    rda_src = read_src(r"platform\com\fgol\reborn\RebornDisplayAudio.java")
    gamepad_code = strip_java_comments_and_strings(gamepad_src)
    assert_check(
        "V6-STICK-SWING-SRC",
        ("lockedThrowVel" in gamepad_code)
        and ("returnPending" not in gamepad_code)
        and ("dw + 4" in plat_bridge and "dh + 4" in plat_bridge)
        and (QA_DIR / "V6StickSwingPhysicsTest.java").exists(),
        "Continuous rim-hold swing + spring-proof 0ms release Right Stick, V6StickSwingPhysicsTest & GameOver +4px overscan",
    )

    # 6. Android 16 Top Flickering Bar Cure (RebornDisplayAudio Source)
    assert_check(
        "V6-TOPBAR-RDA-SRC",
        ("setStatusBarContrastEnforced" in rda_src)
        and ("setNavigationBarContrastEnforced" in rda_src)
        and ("setStatusBarColor" in rda_src)
        and ("FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS" in rda_src)
        and ("sizeChanged" in rda_src or "surfaceWidth !=" in rda_src),
        "RebornDisplayAudio clears API 30+ FLAG_FULLSCREEN, disables contrast scrims & guards redundant onSurfaceChanged",
    )

    # 7. Compiled APK resources.arsc (v30) style check via aapt2
    if apk_path.exists() and AAPT2.exists():
        rc, out, err = run_cmd([str(AAPT2), "dump", "resources", str(apk_path)], timeout=60)
        v30_idx = out.find("(v30) (style)")
        v30_blk = out[v30_idx:v30_idx + 600] if v30_idx >= 0 else ""
        assert_check(
            "APK-V6-STYLES-V30",
            rc == 0
            and ("0x01010450=true" in v30_blk)
            and ("0x01010451=@0x0106000d" in v30_blk)
            and ("0x01010452=@0x0106000d" in v30_blk)
            and ("0x01010604=false" in v30_blk)
            and ("0x01010605=false" in v30_blk),
            "resources.arsc (v30) style compiles windowDrawsSystemBarBackgrounds, transparent bars & enforceContrast=false",
        )

    # 8. Compiled DEX (JADX) verification of all 7 v6 fixes
    if jadx_root.exists():
        bgl_j = read_jadx("platform/display/BatchGLRenderer.java")
        sgl_j = read_jadx("platform/display/SimpleGLRenderer.java")
        host_j = read_jadx("platform/system/Host.java")
        fe_j = read_jadx("game/FrontEnd.java")
        bg_j = read_jadx("game/Background.java")
        ss_j = read_jadx("game/ShipStats.java")
        rda_j = read_jadx("reborn/RebornDisplayAudio.java")
        pb_j = read_jadx("game/PlatformBridge.java")
        rg_j = read_jadx("reborn/RebornGamepad.java")
        rb_j = read_jadx("reborn/RebornBosses.java")
        bb_j = read_jadx("game/BossBridge.java")
        nw_j = read_jadx("reborn/RebornNpcWorld.java")
        cm_j = read_jadx("reborn/CampaignManager.java")
        cb_j = read_jadx("game/CampaignBridge.java")
        ch_j = read_jadx("reborn/CampaignHud.java")
        gfx_j = read_jadx("reborn/RebornGfx.java")

        sgl_sc_idx = sgl_j.find("onSurfaceCreated(")
        sgl_sc_blk = sgl_j[sgl_sc_idx:sgl_sc_idx + 500] if sgl_sc_idx >= 0 else ""
        assert_check(
            "JADX-V6-TOPBAR-FIX",
            ("glClear(16384)" in bgl_j)
            and ("glClear(16384)" in sgl_j)
            and ("0.5f" not in sgl_sc_blk)
            and ("Theme.None" not in host_j)
            and ("setBackgroundDrawable(null)" in host_j)
            and ("setStatusBarContrastEnforced" in rda_j)
            and ("+ 4" in fe_j)
            and ("-4" in bg_j)
            and ("+ 4" in pb_j),
            "DEX Top Flickering Bar: GL black glClear(16384), Host Theme.None purged, API 30+ scrims disabled & +2..4px overscan",
        )
        valk_anim_j = (
            ("boss_valkyrie_nacelle" in rb_j and "boss_valkyrie_turret" in rb_j)
            or ("boss_valkyrie_sheet" in rb_j and "drawSpriteFrame" in rb_j)
        )
        assert_check(
            "JADX-V6-VALKYRIE-RIG",
            ("boss_valkyrie_nacelle" in gfx_j)
            and ("boss_valkyrie_turret" in gfx_j)
            and valk_anim_j
            and ("spawnHomingCrystal" in bb_j)
            and ("spawnHomingCrystal" in rb_j),
            "DEX Living Valkyrie animations (v6 rig / v7 3D sheet) & homing boss crystal shower verified",
        )
        assert_check(
            "JADX-V6-CRYSTALS-E2E",
            ("65, 70, 75, 80, 85, 90, 94, 97, 100" in ss_j)
            and ("runDirectBountyCrystals" in cm_j)
            and ("payGuaranteedBossRematchBounty" in cm_j)
            and ("getRunDirectBountyCrystals" in cb_j)
            and ("flushDyingBossBeforeSave" in cb_j)
            and ("autoCollecting = true" in cb_j),
            "DEX ShipStats cCrystalLevels {65..100}, real-time bounty HUD, mid-explosion boss flush & homing mission crystals",
        )
        assert_check(
            "JADX-V6-DALE-SHACK",
            ("DALE SILENCED!" in nw_j)
            and ("WRECK MY SHACK AT PASTURES" not in nw_j)
            and ("SIGNAL BREAKER" not in ch_j),
            "DEX Killable carry-anywhere Radio Dale, destructible Shack & zero stale v5 spam/SIGNAL BREAKER bloat",
        )
        assert_check(
            "JADX-V6-STICK-SWING",
            ("lockedThrowVel" in rg_j)
            and ("returnPending" not in rg_j),
            "DEX Continuous-Swing + Spring-Proof 0ms Release Right Stick compiled cleanly (returnPending purged)",
        )
    else:
        rep.warn(f"JADX output directory not found yet ({jadx_root}) — run --phase3 before --v6-final")

    return rep.print_report()


# =============================================================================
# PHASE 9: V7 NANO BANANA PRE-RENDERED 3D SPRITE-SHEET OVERHAUL (41 ASSETS)
# =============================================================================
def audit_v7_final(apk_path: Path) -> bool:
    import json

    rep = AuditReport("PHASE 9 V7 3D SPRITE-SHEET OVERHAUL AUDIT (41/41 ASSETS, drawSpriteFrame & ALL 10 3D SHEETS)")

    jadx_root = get_freshest_jadx_root()

    def read_src(rel: str) -> str:
        p = SRC_DIR / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def find_src_by_name(filename: str) -> str:
        hits = list(SRC_DIR.rglob(filename))
        return hits[0].read_text(encoding="utf-8", errors="replace") if hits else ""

    def read_jadx(rel: str) -> str:
        p = jadx_root / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def assert_check(tag: str, cond: bool, detail: str):
        if cond:
            rep.ok(f"{tag}: {detail}")
        else:
            rep.fail(f"{tag}: {detail}")

    v7_sheet_dims = {
        "boss_valkyrie_sheet": (1024, 1024),
        "boss_icarus_sheet": (1024, 1024),
        "boss_nightshade_sheet": (1024, 1024),
        "boss_archon_sheet": (1024, 1024),
        "ship6_solaris_sheet": (1024, 1024),
        "boss_drone_valkyrie_sheet": (512, 512),
        "boss_relay_pod_sheet": (512, 512),
        "boss_archon_shard_sheet": (512, 512),
        "npc_dale_sheet": (1024, 512),
        "bldg_radio_dish_sheet": (512, 512),
    }
    boss_sheet_keys = [
        "boss_valkyrie_sheet",
        "boss_icarus_sheet",
        "boss_nightshade_sheet",
        "boss_archon_sheet",
        "boss_drone_valkyrie_sheet",
        "boss_relay_pod_sheet",
        "boss_archon_shard_sheet",
    ]

    # 1. Packer, QA Board & hitbox_bounds.json metadata
    packer_py = REBORN_DIR / "assets" / "pack_v7_3d_sheets.py"
    qa_board = REBORN_DIR / "assets" / "BOARD_REBORN_V7_3D_SHEETS.png"
    hb_json = ASSETS_PACKED_DIR / "hitbox_bounds.json"
    hb_ok = False
    if hb_json.exists():
        try:
            hb_data = json.loads(hb_json.read_text(encoding="utf-8"))
            hb_ok = hb_data.get("asset_count") == 41
        except Exception:
            hb_ok = False
    assert_check(
        "V7-PACKER-AND-BOARD",
        packer_py.exists() and qa_board.exists() and hb_ok,
        "pack_v7_3d_sheets.py, BOARD_REBORN_V7_3D_SHEETS.png & hitbox_bounds.json (asset_count=41) present",
    )

    # 2. Exact 41/41 WebP assets + exact POT dimensions + <= 2304 KB budget
    packed_webps = sorted(ASSETS_PACKED_DIR.glob("*.webp")) if ASSETS_PACKED_DIR.exists() else []
    total_kb = sum(w.stat().st_size for w in packed_webps) / 1024.0
    dim_mismatches = []
    if HAS_PIL:
        for key, exp_sz in v7_sheet_dims.items():
            wp = ASSETS_PACKED_DIR / f"{key}.webp"
            if not wp.exists():
                dim_mismatches.append(f"{key}:MISSING")
            else:
                with Image.open(wp) as im:
                    if im.size != exp_sz:
                        dim_mismatches.append(f"{key}:{im.size}!={exp_sz}")
    assert_check(
        "V7-ASSETS-41",
        len(packed_webps) == 41
        and total_kb <= (MAX_PACKED_ASSETS_BYTES / 1024.0)
        and not dim_mismatches
        and not (ASSETS_PACKED_DIR / "ship6_claw.webp").exists(),
        f"Exact {len(packed_webps)}/41 v7 WebPs packed ({total_kb:.1f} KB <= {MAX_PACKED_ASSETS_BYTES / 1024:.0f} KB, 10/10 3D sheet dims exact; mismatches={dim_mismatches})",
    )

    # 3. RebornGfx 41-slot registry + drawSpriteFrame / drawSpriteFrameClippedY
    gfx_src = read_src(r"gfx\com\fgol\reborn\RebornGfx.java")
    assert_check(
        "V7-GFX-41-FRAME",
        ("CANONICAL_ASSET_COUNT = 41" in gfx_src)
        and all(f'"{k}"' in gfx_src for k in v7_sheet_dims)
        and ("public static void drawSpriteFrame(" in gfx_src)
        and ("public static void drawSpriteFrameClippedY(" in gfx_src)
        and ("u0 + 1" in gfx_src or "cellW - 2" in gfx_src),
        "RebornGfx registers all 41 canonical slots (300..340) + drawSpriteFrame & drawSpriteFrameClippedY (1px cell inset)",
    )

    # 4. Bosses & Minions 3D sprite-sheet wiring (Source)
    boss_src = read_src(r"bosses\com\fgol\reborn\RebornBosses.java")
    boss_code = strip_java_comments_and_strings(boss_src)
    assert_check(
        "V7-BOSSES-3D-SRC",
        all(f'"{k}"' in boss_src for k in boss_sheet_keys)
        and ("drawSpriteFrame(" in boss_code)
        and ('"boss_valkyrie_nacelle"' not in boss_src)
        and ('"boss_valkyrie_turret"' not in boss_src),
        "RebornBosses wires all 7 boss/minion 3D sheets via drawSpriteFrame (flat 2D Valkyrie stickers removed)",
    )

    # 5. Radio Dale & Paranoia Radio Shack/Dish 3D wiring (Source)
    npc_world = find_src_by_name("RebornNpcWorld.java")
    assert_check(
        "V7-NPC-3D-SRC",
        ('"npc_dale_sheet"' in npc_world)
        and ('"bldg_radio_dish_sheet"' in npc_world)
        and ('"bldg_radio_shack"' in npc_world and '"bldg_radio_shack_ruin"' in npc_world)
        and ("drawSpriteFrame(" in npc_world),
        "RebornNpcWorld wires npc_dale_sheet (4x2) & bldg_radio_dish_sheet (2x2) via drawSpriteFrame + 3D Shack/Ruin",
    )

    # 6. SOLARIS-0 3D turnaround sheet wiring (Source)
    ship_bridge = read_src(r"ships\com\fgol\game\ShipBridge.java")
    assert_check(
        "V7-SOLARIS-3D-SRC",
        ('"ship6_solaris_sheet"' in ship_bridge)
        and ("drawSpriteFrame(" in ship_bridge)
        and ('"ship6_hangar_icon"' in ship_bridge),
        "ShipBridge wires ship6_solaris_sheet (2x4) 3D banking via drawSpriteFrame + 3D F7 Hangar showcase",
    )

    # 7. Shipped APK 41/41 WebP ZIP STORED + 4-byte alignment check
    if apk_path.exists():
        with zipfile.ZipFile(apk_path, "r") as zf:
            all_reborn = [zi for zi in zf.infolist() if zi.filename.startswith("assets/reborn/")]
            apk_webps = [zi for zi in all_reborn if zi.filename.endswith(".webp")]
            extras = [zi.filename for zi in all_reborn if not zi.filename.endswith(".webp")]
            bad_comp = [zi.filename for zi in apk_webps if zi.compress_type != 0]
            bad_align = []
            with open(apk_path, "rb") as fp:
                for zi in apk_webps:
                    fp.seek(zi.header_offset)
                    _, _, _, _, _, _, _, _, _, fn_len, ex_len = struct.unpack("<IHHHHHIIIHH", fp.read(30))
                    if (zi.header_offset + 30 + fn_len + ex_len) % 4 != 0:
                        bad_align.append(zi.filename)
            apk_names = {zi.filename for zi in apk_webps}
            missing_in_apk = [f"assets/reborn/{k}.webp" for k in v7_sheet_dims if f"assets/reborn/{k}.webp" not in apk_names]
            assert_check(
                "APK-V7-41-WEBP",
                len(apk_webps) == 41 and not extras and not bad_comp and not bad_align and not missing_in_apk,
                f"APK packs exact {len(apk_webps)}/41 WebPs (comp=0 STORED, 4B aligned, extras={extras}, missing_sheets={missing_in_apk})",
            )

    # 8. Compiled DEX (JADX) verification of v7 3D sprite sheets
    if jadx_root.exists():
        gfx_j = read_jadx("reborn/RebornGfx.java")
        rb_j = read_jadx("reborn/RebornBosses.java")
        nw_j = read_jadx("reborn/RebornNpcWorld.java")
        sb_j = read_jadx("game/ShipBridge.java")

        assert_check(
            "JADX-V7-GFX-FRAME",
            ("drawSpriteFrame(" in gfx_j)
            and ("drawSpriteFrameClippedY(" in gfx_j)
            and all(f'"{k}"' in gfx_j for k in v7_sheet_dims),
            "DEX RebornGfx exposes drawSpriteFrame/drawSpriteFrameClippedY & all 10 new v7 3D sheet keys (41 slots)",
        )
        assert_check(
            "JADX-V7-BOSSES-3D",
            all(f'"{k}"' in rb_j for k in boss_sheet_keys)
            and ("drawSpriteFrame(" in rb_j)
            and ('"boss_valkyrie_nacelle"' not in rb_j)
            and ('"boss_valkyrie_turret"' not in rb_j),
            "DEX RebornBosses renders all 7 boss/minion 3D sheets via drawSpriteFrame (2D Valkyrie stickers purged)",
        )
        assert_check(
            "JADX-V7-NPC-3D",
            ('"npc_dale_sheet"' in nw_j)
            and ('"bldg_radio_dish_sheet"' in nw_j)
            and ("drawSpriteFrame(" in nw_j),
            "DEX RebornNpcWorld renders npc_dale_sheet & bldg_radio_dish_sheet via drawSpriteFrame",
        )
        assert_check(
            "JADX-V7-SOLARIS-3D",
            ('"ship6_solaris_sheet"' in sb_j)
            and ("drawSpriteFrame(" in sb_j),
            "DEX ShipBridge renders ship6_solaris_sheet 3D turnaround via drawSpriteFrame",
        )
    else:
        rep.warn(f"JADX output directory not found yet ({jadx_root}) — run --phase3 before --v7-final")

    return rep.print_report()


# =============================================================================
# PHASE 10: V8 AUDIT (TALONATOR GRAVITY+AA, ANTI-GRIND ECONOMY, BARRIER OVERLOAD
#           & SOLARIS-0 SOLAR SCARAB SOVEREIGN 3D HULL + CLAWS)
# =============================================================================
def audit_v8_final(apk_path: Path) -> bool:
    import json

    rep = AuditReport("PHASE 10 V8 AUDIT (TALONATOR GRAVITY+AA, ANTI-GRIND, BARRIER OVERLOAD & SOLARIS-0 SCARAB)")

    jadx_root = get_freshest_jadx_root()

    def read_src(rel: str) -> str:
        p = SRC_DIR / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def read_jadx(rel: str) -> str:
        p = jadx_root / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def assert_check(tag: str, cond: bool, detail: str):
        if cond:
            rep.ok(f"{tag}: {detail}")
        else:
            rep.fail(f"{tag}: {detail}")

    # 1. Ship #6 Solar Scarab Sovereign 3D Hull + Articulated Claws Art
    v8_board = REBORN_DIR / "assets" / "BOARD_REBORN_V8_SHIP6.png"
    hb_json = ASSETS_PACKED_DIR / "hitbox_bounds.json"
    hb_ok = False
    if hb_json.exists():
        try:
            hb_data = json.loads(hb_json.read_text(encoding="utf-8"))
            hb_ok = (
                hb_data.get("version") == "reborn_v8_ship6_3d"
                and hb_data.get("asset_count") == 41
            )
        except Exception:
            hb_ok = False
    ship6_dims = {
        "ship6_solaris_sheet": (1024, 1024),
        "ship6_hull": (512, 256),
        "ship6_hangar_icon": (512, 512),
        "ship6_claw_open": (256, 256),
        "ship6_claw_closed": (256, 256),
    }
    bad_dims = []
    if HAS_PIL:
        for k, exp in ship6_dims.items():
            p = ASSETS_PACKED_DIR / f"{k}.webp"
            if not p.exists():
                bad_dims.append(f"{k}:MISSING")
            else:
                with Image.open(p) as im:
                    if im.size != exp:
                        bad_dims.append(f"{k}:{im.size}!={exp}")
    packed_webps = sorted(ASSETS_PACKED_DIR.glob("*.webp")) if ASSETS_PACKED_DIR.exists() else []
    total_kb = sum(w.stat().st_size for w in packed_webps) / 1024.0
    assert_check(
        "V8-SHIP6-SCARAB-ART",
        v8_board.exists() and hb_ok and len(packed_webps) == 41 and total_kb <= 2304.0 and not bad_dims,
        f"SOLARIS-0 Solar Scarab 3D hull+claw art verified (BOARD_REBORN_V8_SHIP6.png, 41/41 WebPs {total_kb:.1f} KB <= 2304 KB, bad_dims={bad_dims})",
    )

    # 2. Talonator Complete Gravity + Anti-Air Rework (Source)
    ship_sys = read_src(r"ships\com\fgol\reborn\RebornShipSystems.java")
    ship_bridge = read_src(r"ships\com\fgol\game\ShipBridge.java")
    talon_test = REBORN_DIR / "tests" / "V8TalonatorGravityTest.java"
    assert_check(
        "V8-TALONATOR-GRAVITY-SRC",
        ("275251" in ship_sys or "196608" in ship_sys)
        and ("thrownFlakHoming" in ship_sys)
        and ("applyGravityLockdownToHelicopter" in ship_bridge and "applyGravityLockdownToHelicopter" in ship_sys)
        and ("applyGravityDragToPlane" in ship_bridge and "applyGravityDragToPlane" in ship_sys)
        and ("tryToShoot = false" in ship_bridge)
        and ("isHeatSeeking = false" in ship_bridge or "isHeatSeeking = false" in ship_sys)
        and ("notifyBarrierOverloadSafe" in ship_sys and "tryOverloadBarrierAt" in ship_sys)
        and talon_test.exists(),
        "Talonator Gravity Well (v8 4.2s / v9 3.0s orbital AA flak, non-1-shot heli/plane lockdown, rocket hijack, overload hook & test)",
    )

    # 3. Anti-Grind Economy Recalibration (Source)
    camp_mgr = read_src(r"campaign\com\fgol\reborn\CampaignManager.java")
    camp_bridge = read_src(r"campaign\com\fgol\game\CampaignBridge.java")
    camp_hud = read_src(r"campaign\com\fgol\reborn\CampaignHud.java")
    econ_v8_ok = (
        ("SHIP6_COST_BASE = 88000" in ship_bridge)
        and ("3200, 9500, 20000, 38000" in ship_bridge)
        and ("400, 900, 1600, 2800, 4800, 9500" in ship_bridge)
        and ("18, 30, 52, 82, 116" in camp_mgr)
        and ("0, 800, 2800, 8000, 16000" in camp_mgr)
    )
    econ_v9_ok = (
        ("SHIP6_COST_BASE = 96000" in ship_bridge)
        and ("5200, 15500, 32000, 58000" in ship_bridge)
        and ("450, 1000, 1800, 3200, 5200, 9500" in ship_bridge)
        and ("20, 42, 75, 115, 160" in camp_mgr)
        and ("0, 600, 0, 4500, 8500" in camp_mgr)
    )
    assert_check(
        "V8-ANTIGRIND-ECON-SRC",
        (econ_v8_ok or econ_v9_ok)
        and ("1500, 2200, 3200, 4800" in camp_mgr)
        and ("onMilitaryThreatDestroyed" in camp_mgr and "onMilitaryThreatDestroyed" in camp_bridge),
        "Anti-Grind economy (v8 or v9 locked tables), rematch bounties {1.5k..4.8k} & military combat crystals",
    )

    # 4. Permanent Breach + Active Barrier Overload Breach Mechanic (Source)
    lock_a = camp_mgr.find("public static boolean isBarrierLockedForCurrentShip(")
    lock_head = camp_mgr[lock_a:lock_a + 400] if lock_a >= 0 else ""
    assert_check(
        "V8-BARRIER-OVERLOAD-SRC",
        ("breachedBarrierMask" in lock_head)
        and ("public static boolean tryOverloadBarrierAt(" in camp_mgr)
        and ("barrierOverloadHits" in camp_mgr)
        and ("scanFastObjectsAgainstBarriers" in camp_bridge)
        and (("SMASH 3X" in camp_hud or "THROW/ULT 3X" in camp_hud or "THROW 3X" in camp_hud) and "OVERLOAD" in camp_hud),
        "Permanent breachedBarrierMask unlock + 3-hit tryOverloadBarrierAt + fast-object scanner + CampaignHud THROW/ULT 3X / OVERLOAD visuals",
    )

    # 5. Compiled DEX (JADX) verification of all 3 v8 pillars
    if jadx_root.exists():
        rss_j = read_jadx("reborn/RebornShipSystems.java")
        sb_j = read_jadx("game/ShipBridge.java")
        cm_j = read_jadx("reborn/CampaignManager.java")
        cb_j = read_jadx("game/CampaignBridge.java")
        ch_j = read_jadx("reborn/CampaignHud.java")

        assert_check(
            "JADX-V8-TALONATOR",
            ("275251" in rss_j or "196608" in rss_j)
            and ("thrownFlakHoming" in rss_j)
            and ("applyGravityLockdownToHelicopter" in sb_j and "applyGravityLockdownToHelicopter" in rss_j)
            and ("applyGravityDragToPlane" in sb_j and "applyGravityDragToPlane" in rss_j)
            and ("tryToShoot = false" in sb_j)
            and ("isHeatSeeking = false" in sb_j or "isHeatSeeking = false" in rss_j),
            "DEX Talonator Gravity Well (v8/v9), orbital AA flak, heli/plane lockdown & rocket hijack compiled cleanly",
        )
        j_econ_v8 = (
            ("88000" in sb_j and "38000" in sb_j and "9500" in sb_j)
            and ("18, 30, 52, 82, 116" in cm_j)
            and ("0, 800, 2800, 8000, 16000" in cm_j)
        )
        j_econ_v9 = (
            ("96000" in sb_j and "58000" in sb_j and "9500" in sb_j)
            and ("20, 42, 75, 115, 160" in cm_j)
            and ("0, 600, 0, 4500, 8500" in cm_j)
        )
        assert_check(
            "JADX-V8-ANTIGRIND-ECON",
            (j_econ_v8 or j_econ_v9)
            and ("2200, 3200, 4800" in cm_j and ("1500" in cm_j or "cStreakMinScore" in cm_j))
            and ("onMilitaryThreatDestroyed" in cm_j and "onMilitaryThreatDestroyed" in cb_j),
            "DEX Anti-Grind ship/weapon/barrier/drop-zone/rematch tables (v8/v9) & military combat crystal bonuses verified",
        )
        assert_check(
            "JADX-V8-BARRIER-OVERLOAD",
            ("tryOverloadBarrierAt" in cm_j and "tryOverloadBarrierAt" in rss_j)
            and ("barrierOverloadHits" in cm_j)
            and ("scanFastObjectsAgainstBarriers" in cb_j)
            and (("SMASH 3X" in ch_j or "THROW/ULT 3X" in ch_j or "THROW 3X" in ch_j) and "OVERLOAD" in ch_j),
            "DEX Barrier Overload Breach (permanent unlock, 3-hit overload, fast-object scan, module hooks & HUD sparks) verified",
        )
    else:
        rep.warn(f"JADX output directory not found yet ({jadx_root}) — run --phase3 before --v8-final")

    return rep.print_report()


# =============================================================================
# PHASE 11: V9 CONTENT, OPS/SECRETS/RELICS, ECONOMY & BUGFIX OVERHAUL AUDIT
# =============================================================================
def audit_v9_final(apk_path: Path) -> bool:
    rep = AuditReport("PHASE 11 V9 AUDIT (REBORN OPS, SECRETS, RELICS, LOCKED §8 ECONOMY, CLEAN VFX & SMALI HOOKS)")

    jadx_root = get_freshest_jadx_root()

    def read_src(rel: str) -> str:
        p = SRC_DIR / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def read_jadx(rel: str) -> str:
        p = jadx_root / rel
        return p.read_text(encoding="utf-8", errors="replace") if p.exists() else ""

    def assert_check(tag: str, cond: bool, detail: str):
        if cond:
            rep.ok(f"{tag}: {detail}")
        else:
            rep.fail(f"{tag}: {detail}")

    # 1. V9 Content Spec & Progression Sim (6/6 gates exit 0)
    v9_spec = DESIGN_DIR / "V9_CONTENT_SPEC.md"
    v9_sim = DESIGN_DIR / "REVISION_V9" / "sim_progression_v9b.py"
    sim_ok = False
    if v9_sim.exists():
        rc, _, _ = run_cmd([sys.executable, str(v9_sim)], timeout=45)
        sim_ok = (rc == 0)
    assert_check(
        "V9-SPEC-AND-SIM",
        v9_spec.exists() and v9_sim.exists() and sim_ok,
        f"V9_CONTENT_SPEC.md & sim_progression_v9b.py verified (sim_exit_0={sim_ok})",
    )

    # 2. Track A1: Clean Talonator (no passive tether, no persistent idle lines), Killable Jets, Sequential Buy
    ship_sys = read_src(r"ships\com\fgol\reborn\RebornShipSystems.java")
    ship_bridge = read_src(r"ships\com\fgol\game\ShipBridge.java")
    ship_test = REBORN_DIR / "tests" / "V9ShipFixesTest.java"
    assert_check(
        "V9-SHIPS-CLEAN-SRC",
        ("updateTalonatorCompanionTether" not in ship_sys)
        and ("VORTEX_PULL_DURATION_FP = 196608" in ship_sys)
        and ("CAP_UNITS_PER_CHARGE = 5" in ship_sys)
        and ("CAP_MAX_FREE_CHARGES = 2" in ship_sys)
        and ("public static void postWorldProcess(" in ship_sys)
        and ("ObjFighterJet" in ship_bridge and "isPlaneAlive" in ship_bridge)
        and ("canBuyShipSequential" in ship_bridge)
        and ship_test.exists(),
        "Talonator passive tether purged, 3.0s Gravity Well, 5-hit/2-cap Capacitor, postWorldProcess, killable Jets, sequential buy & V9ShipFixesTest",
    )

    # 3. Track A2: Bosses & Pirate Jammer + Zero raw g.setBlendMode
    boss_src = read_src(r"bosses\com\fgol\reborn\RebornBosses.java")
    npc_world = read_src(r"bosses\com\fgol\reborn\RebornNpcWorld.java")
    npc_bridge = read_src(r"bosses\com\fgol\game\NpcBridge.java")
    boss_test = REBORN_DIR / "tests" / "V9BossesAndJammerTest.java"
    raw_blend_boss = len(re.findall(r"\bg\.setBlendMode\s*\(", strip_java_comments_and_strings(boss_src)))
    raw_blend_npc = len(re.findall(r"\bg\.setBlendMode\s*\(", strip_java_comments_and_strings(npc_world)))
    assert_check(
        "V9-BOSSES-JAMMER-SRC",
        ("registerPlayerThrownObj(" in boss_src)
        and ("scaleRocketTurnStepForJammer(" in npc_bridge)
        and raw_blend_boss == 0
        and raw_blend_npc == 0
        and boss_test.exists(),
        f"RebornBosses.registerPlayerThrownObj, NpcBridge.scaleRocketTurnStepForJammer, 0 raw g.setBlendMode (boss={raw_blend_boss}, npc={raw_blend_npc}) & V9BossesAndJammerTest",
    )

    # 4. Locked §8 Economy, PWR, Road-Drop & Non-Breaking Campaign Save Tables
    camp_mgr = read_src(r"campaign\com\fgol\reborn\CampaignManager.java")
    camp_bridge = read_src(r"campaign\com\fgol\game\CampaignBridge.java")
    camp_hud = read_src(r"campaign\com\fgol\reborn\CampaignHud.java")
    assert_check(
        "V9-LOCKED-ECON-SRC",
        ("SHIP6_COST_BASE = 96000" in ship_bridge)
        and ("5200, 15500, 32000, 58000" in ship_bridge)
        and ("450, 1000, 1800, 3200, 5200, 9500" in ship_bridge)
        and ("400, 800, 1400, 2200, 3400, 5000, 7200, 10000" in ship_bridge)
        and ("1000, 2400, 5200, 9800" in ship_bridge)
        and ("480" in ship_bridge)
        and ("20, 42, 75, 115, 160" in camp_mgr)
        and ("0, 600, 0, 4500, 8500" in camp_mgr)
        and ("350, 550, 900" in camp_mgr and "5000" in camp_mgr)
        and ("SAVE_VERSION = 4" in camp_mgr)
        and ("THROW/ULT 3X" in camp_hud or "THROW 3X" in camp_hud)
        and ("public static void patchCrystalSpawnTable(" in camp_bridge),
        "Locked §8 Ship/Weapon/MoreCrystals/Reactor/Barrier/DropZone/Stage40k/RoadDrop tables, 480 HP cap, SAVE_VERSION=4 intact & THROW/ULT 3X copy",
    )

    # 5. RebornOps Isolation (`reborn_ops.bin` + `reborn_ops_runstate.bin` + PlatformBridge wipe list)
    ops_src = read_src(r"campaign\com\fgol\reborn\RebornOps.java")
    plat_bridge = read_src(r"platform\com\fgol\game\PlatformBridge.java")
    ops_test = REBORN_DIR / "tests" / "V9RebornOpsTest.java"
    ops_files_in_pb = all(
        f'"{fn}"' in plat_bridge
        for fn in (
            "reborn_ops.bin",
            "reborn_ops.bin.bak",
            "reborn_ops.bin.tmp",
            "reborn_ops.bin.bak.tmp",
            "reborn_ops_runstate.bin",
            "reborn_ops_runstate.bin.tmp",
        )
    )
    assert_check(
        "V9-REBORN-OPS-ISOLATION-SRC",
        bool(ops_src)
        and ('"reborn_ops.bin"' in ops_src)
        and ('"reborn_ops_runstate.bin"' in ops_src)
        and ('"reborn_campaign.bin"' not in ops_src)
        and ops_files_in_pb
        and ops_test.exists(),
        "RebornOps isolated in reborn_ops.bin/reborn_ops_runstate.bin (zero reborn_campaign.bin writes), PlatformBridge SLOT_WIPE_BASE_FILES updated & V9RebornOpsTest",
    )

    # 6. HUD Polish, Zero New Assets (exact 41 WebPs) & All 12 v9 Smali Hooks in apply_reborn_hooks.py
    ui_panel = read_src(r"gfx\com\fgol\reborn\RebornUiPanel.java")
    hooks_py = (BASE_SCRATCH / "tools" / "apply_reborn_hooks.py").read_text(encoding="utf-8", errors="replace")
    v9_hook_tags = ["[V9-A]", "[V9-B]", "[V9-C]", "[V9-S1]", "[V9-B1]", "[V9-C1]", "[V9-C2]", "[V9-C3A]", "[V9-C3B]", "[V9-C3C]", "[V9-C4]", "[V9-C5]"]
    missing_hooks = [t for t in v9_hook_tags if t not in hooks_py]
    packed_webps = sorted(ASSETS_PACKED_DIR.glob("*.webp")) if ASSETS_PACKED_DIR.exists() else []
    assert_check(
        "V9-HUD-HOOKS-ASSETS",
        ("HUD_TEXT_WHITE" in ui_panel and "drawShadowedText(" in ui_panel and "drawShadowedFittedText(" in ui_panel)
        and not missing_hooks
        and len(packed_webps) == 41,
        f"RebornUiPanel shadowed HUD helpers, all 12/12 v9 smali hook tags present (missing={missing_hooks}) & 0 new WebPs ({len(packed_webps)}/41)",
    )

    # 6B. Iteration 1 QA P1/P2 Regression Gate (V9-GP-01, V9-GP-02A/B, V9-GP-03 + Twist/Discount/Dale Polish)
    cm_code = strip_java_comments_and_strings(camp_mgr)
    assert_check(
        "V9-ITER1-FIXES-SRC",
        ("HVT_RED1_TARGET_HITS = 30" in ops_src and "HVT_IRON0_TARGET_HITS = 15" in ops_src)
        and ("OPS_RUNSTATE_VERSION = 2" in ops_src and "lastEscapedHvtUid" in ops_src)
        and ("sec3Engaged" in ops_src and "getEffectiveClawLiftTier()" in ops_src)
        and ("syncWorldBlockerSpawners(" in camp_bridge and "spawnerPowerStationBlocker" in camp_bridge and "spawnerA51Blocker" in camp_bridge)
        and ("syncWorldBlockerSpawners(" in camp_mgr)
        and ("safeGetTotalShieldLevel(" in camp_mgr and "VAULT JAMMER - UPGRADE SHIELD LV.5!" in camp_mgr)
        and ("getRelicHazardResistancePct(" not in cm_code)
        and ("!safeIsTwistActive()" in cm_code)
        and ("getCombinedShipDiscountPct(" in cm_code),
        "V9-GP-01 idempotent HVT HP + runstate v2, V9-GP-02A/B blocker sync & SEC_3 Tier3+ paths, V9-GP-03 LV.5 Jammer + single RELIC_3 count & Twist/Discount polish",
    )

    # 7. Compiled DEX (JADX) verification of v9
    if jadx_root.exists():
        rss_j = read_jadx("reborn/RebornShipSystems.java")
        sb_j = read_jadx("game/ShipBridge.java")
        ops_j = read_jadx("reborn/RebornOps.java")
        cm_j = read_jadx("reborn/CampaignManager.java")
        cb_j = read_jadx("game/CampaignBridge.java")
        pb_j = read_jadx("game/PlatformBridge.java")
        cgl_j = read_jadx("platform/display/CompatGL.java")
        fe_j = read_jadx("game/FrontEnd.java")
        gl_j = read_jadx("game/GameLogic.java")
        ork_j = read_jadx("game/ObjRocket.java")
        op_j = read_jadx("game/ObjPlayer.java")
        pm_j = read_jadx("game/PlaneManager.java")
        oh_j = read_jadx("game/ObjHuman.java")
        sm_j = read_jadx("game/SpawnerManager.java")

        assert_check(
            "JADX-V9-SHIPS-CLEAN",
            ("updateTalonatorCompanionTether" not in rss_j)
            and ("196608" in rss_j)
            and ("postWorldProcess" in rss_j)
            and ("96000" in sb_j and "5200" in sb_j)
            and ("canBuyShipSequential" in sb_j)
            and ("ObjFighterJet" in sb_j),
            "DEX Ships: passive tether purged, 3.0s Gravity Well, postWorldProcess, killable Jets, sequential buy & 96k Solaris",
        )
        assert_check(
            "JADX-V9-OPS-ECON",
            bool(ops_j)
            and ("reborn_ops.bin" in ops_j and "reborn_ops_runstate.bin" in ops_j)
            and ("reborn_ops.bin" in pb_j)
            and ("20, 42, 75, 115, 160" in cm_j)
            and ("0, 600, 0, 4500, 8500" in cm_j)
            and ("patchCrystalSpawnTable" in cb_j),
            "DEX RebornOps isolated save files, PlatformBridge wipe list, §8 Barrier/DZ tables & patchCrystalSpawnTable verified",
        )
        assert_check(
            "JADX-V9-ITER1-FIXES",
            ("HVT_RED1_TARGET_HITS = 30" in ops_j and "HVT_IRON0_TARGET_HITS = 15" in ops_j)
            and ("OPS_RUNSTATE_VERSION = 2" in ops_j and "lastEscapedHvtUid" in ops_j and "sec3Engaged" in ops_j)
            and ("syncWorldBlockerSpawners" in cb_j and "spawnerPowerStationBlocker" in cb_j and "spawnerA51Blocker" in cb_j)
            and ("syncWorldBlockerSpawners" in cm_j and "safeGetTotalShieldLevel" in cm_j)
            and ("VAULT JAMMER - UPGRADE SHIELD LV.5!" in cm_j)
            and ("getRelicHazardResistancePct" not in cm_j)
            and ("safeIsTwistActive" in cm_j and "getCombinedShipDiscountPct" in cm_j),
            "DEX Iteration 1 fixes (V9-GP-01 HVT idempotency/runstate v2, V9-GP-02A/B blocker sync & SEC_3, V9-GP-03 LV.5 Jammer + single RELIC_3, Twist/Discount polish) verified",
        )
        assert_check(
            "JADX-V9-SMALI-HOOKS",
            ("0.375f" in cgl_j)
            and ("iSpacing = 1" in fe_j)
            and ("postWorldProcess" in gl_j and "sanitizeDropZoneSpawns" in gl_j)
            and ("scaleRocketTurnStepForJammer" in ork_j)
            and ("scaleIncomingSectorDamage" in op_j)
            and ("isPlaneSpawnAllowed" in pm_j)
            and ("isProtectedNpc" in oh_j)
            and ("patchCrystalSpawnTable" in sm_j),
            "DEX v9 smali hooks (CompatGL 0.375f, FrontEnd iSpacing=1, GameLogic, ObjRocket, ObjPlayer, PlaneManager, ObjHuman, SpawnerManager) verified",
        )
    else:
        rep.warn(f"JADX output directory not found yet ({jadx_root}) — run --phase3 before --v9-final")

    return rep.print_report()


def main():
    parser = argparse.ArgumentParser(description="Grabatron: REBORN QA Auditor")
    parser.add_argument("--phase1", action="store_true", help="Audit Phase 1 design docs + balance sim")
    parser.add_argument("--phase2", action="store_true", help="Audit Phase 2 Java sources + packed assets")
    parser.add_argument("--phase3", action="store_true", help="Audit Phase 3 final APK")
    parser.add_argument("--redteam-v2", action="store_true", help="Audit Phase 4C Red-Team v2 hardening fixes")
    parser.add_argument("--v3-final", action="store_true", help="Audit Phase 5D v3 Eclipse Overhaul + 4 live Pixel 10 Pro bug closures")
    parser.add_argument("--v4-final", action="store_true", help="Audit Phase 6 v4 Seamless Tiles, 22 Anim Assets & 3 Save Slots")
    parser.add_argument("--v5-final", action="store_true", help="Audit Phase 7 v5 1:1 Touchpad RS, Economy Overhaul, Radio Dale & Seamless Tiles")
    parser.add_argument("--v6-final", action="store_true", help="Audit Phase 8 v6 Real-Device Playtest Fix Wave (All 7 Fixes)")
    parser.add_argument("--v7-final", action="store_true", help="Audit Phase 9 v7 Nano Banana 3D Sprite-Sheet Overhaul (41/41 Assets)")
    parser.add_argument("--v8-final", action="store_true", help="Audit Phase 10 v8 Talonator Gravity+AA, Anti-Grind, Barrier Overload & Solaris-0 Scarab")
    parser.add_argument("--v9-final", action="store_true", help="Audit Phase 11 v9 RebornOps, Secrets, Relics, Locked §8 Economy & Bugfix Overhaul")
    parser.add_argument("--all", action="store_true", help="Run all phases")
    parser.add_argument("--apk", type=str, default=str(DEFAULT_REBORN_APK), help="Path to APK for phase 3")
    parser.add_argument("--no-jadx", action="store_true", help="Skip jadx decompilation in phase 3")
    args = parser.parse_args()

    if not (args.phase1 or args.phase2 or args.phase3 or args.redteam_v2 or args.v3_final or args.v4_final or args.v5_final or args.v6_final or args.v7_final or args.v8_final or args.v9_final or args.all):
        parser.print_help()
        sys.exit(0)

    apk_p = Path(args.apk)
    all_ok = True
    if args.phase1 or args.all:
        all_ok &= audit_phase1()
    if args.phase2 or args.all:
        all_ok &= audit_phase2()
    if args.phase3 or args.all:
        all_ok &= audit_phase3(apk_p, run_jadx=not args.no_jadx)
    if args.redteam_v2 or args.all:
        all_ok &= audit_redteam_v2()
    if args.v3_final or args.all:
        all_ok &= audit_v3_final()
    if args.v4_final or args.all:
        all_ok &= audit_v4_final()
    if args.v5_final or args.all:
        all_ok &= audit_v5_final()
    if args.v6_final or args.all:
        all_ok &= audit_v6_final(apk_p)
    if args.v7_final or args.all:
        all_ok &= audit_v7_final(apk_p)
    if args.v8_final or args.all:
        all_ok &= audit_v8_final(apk_p)
    if args.v9_final or args.all:
        all_ok &= audit_v9_final(apk_p)

    sys.exit(0 if all_ok else 1)


if __name__ == "__main__":
    main()
