#!/usr/bin/env python3
"""
Grabatron: REBORN v5 — Original Character & Landmark Asset Crafter
Produces all 7 high-res 4x-supersampled Chromium Skia RGBA/RGB source PNGs for
RADIO DALE 51.9 & PARANOIA RADIO SHACK (RebornGfx slots 322..328):
  1. npc_dale_walk1.png        (512x512 RGBA -> 128x128 POT, feet locked y=118)
  2. npc_dale_walk2.png        (512x512 RGBA -> 128x128 POT, feet locked y=118, waving bullhorn)
  3. npc_dale_flail.png        (512x512 RGBA -> 128x128 POT, centered (64,64) airborne flail)
  4. bldg_radio_shack.png      (2048x1024 RGBA -> 512x256 POT, base y=242, roof hub (256,56))
  5. bldg_radio_shack_ruin.png (2048x1024 RGBA -> 512x256 POT, base y=242, 0px jump on collapse)
  6. bldg_radio_dish.png       (1024x1024 RGBA -> 256x256 POT, centered (128,128), >=26px spin margin)
  7. portrait_dale.png         (1024x1024 RGB  -> 256x256 POT opaque comms portrait)

Style Lock: 100% lineless 2.5D painterly digital rendering matching Grabatron HD
(buildings_00/02/03 & common4444_01) — warm Nevada sunset top-left rim highlights,
cool twilight-indigo shadowed undersides, ZERO thick black comic ink outlines!
"""

from __future__ import annotations

import argparse
import sys
import time
from pathlib import Path
from typing import List

from PIL import Image

SCRIPT_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPT_DIR))
from craft_v3_assets import OUT_DIR, render_svg_via_edge  # noqa: E402


# ===========================================================================
# SHARED SVG DEFS FOR RADIO DALE SPRITES (100% palette & shading consistency!)
# ===========================================================================
DALE_SPRITE_DEFS = """
      <defs>
        <filter id="daleLimeGlow" x="-40%" y="-40%" width="180%" height="180%">
          <feGaussianBlur stdDeviation="4.5" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="daleAmberGlow" x="-50%" y="-50%" width="200%" height="200%">
          <feGaussianBlur stdDeviation="4" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <!-- Crinkled Aluminum Tin-Foil Pyramid Hat gradients -->
        <linearGradient id="foilBright" x1="0.1" y1="0.05" x2="0.9" y2="0.95">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="32%" stop-color="#E4ECF4"/>
          <stop offset="72%" stop-color="#A6B6C6"/>
          <stop offset="100%" stop-color="#76889B"/>
        </linearGradient>
        <linearGradient id="foilMid" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#DDE6F0"/>
          <stop offset="48%" stop-color="#98A9BC"/>
          <stop offset="100%" stop-color="#5A6A7E"/>
        </linearGradient>
        <linearGradient id="foilShadow" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#8C9DB2"/>
          <stop offset="55%" stop-color="#516075"/>
          <stop offset="100%" stop-color="#313C4E"/>
        </linearGradient>
        <!-- Weathered Sun-Tanned Desert Skin -->
        <linearGradient id="daleSkin" x1="0.15" y1="0.1" x2="0.85" y2="0.95">
          <stop offset="0%" stop-color="#F7CCA2"/>
          <stop offset="45%" stop-color="#DF9E6E"/>
          <stop offset="85%" stop-color="#B06C46"/>
          <stop offset="100%" stop-color="#7E462C"/>
        </linearGradient>
        <linearGradient id="daleSkinDark" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#D49264"/>
          <stop offset="100%" stop-color="#7C472D"/>
        </linearGradient>
        <!-- Glowing Phosphor-Lime Night-Vision Goggles -->
        <radialGradient id="limeLens" cx="38%" cy="35%" r="65%">
          <stop offset="0%" stop-color="#E8FFF2"/>
          <stop offset="28%" stop-color="#5BFF9E"/>
          <stop offset="72%" stop-color="#1FE072"/>
          <stop offset="100%" stop-color="#0B7A40"/>
        </radialGradient>
        <linearGradient id="goggleFrame" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#606E80"/>
          <stop offset="50%" stop-color="#36404F"/>
          <stop offset="100%" stop-color="#222A36"/>
        </linearGradient>
        <!-- High-Visibility Safety-Orange Desert Utility Vest -->
        <linearGradient id="vestOrange" x1="0.1" y1="0.05" x2="0.9" y2="0.95">
          <stop offset="0%" stop-color="#FFB444"/>
          <stop offset="28%" stop-color="#FF7A1C"/>
          <stop offset="74%" stop-color="#D64F0C"/>
          <stop offset="100%" stop-color="#8C2E08"/>
        </linearGradient>
        <linearGradient id="vestStripe" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#FFF8BA"/>
          <stop offset="55%" stop-color="#F6DC52"/>
          <stop offset="100%" stop-color="#C49C22"/>
        </linearGradient>
        <!-- Charcoal-Slate Rolled Flannel Shirt -->
        <linearGradient id="flannelShirt" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#6D7A8A"/>
          <stop offset="48%" stop-color="#434E5D"/>
          <stop offset="100%" stop-color="#28303D"/>
        </linearGradient>
        <!-- Dusty CB Battery Backpack -->
        <linearGradient id="packMetal" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#9CA89A"/>
          <stop offset="45%" stop-color="#626E62"/>
          <stop offset="100%" stop-color="#353E38"/>
        </linearGradient>
        <!-- Dark Desert Denim Jeans -->
        <linearGradient id="denimFront" x1="0.1" y1="0" x2="0.9" y2="1">
          <stop offset="0%" stop-color="#587498"/>
          <stop offset="48%" stop-color="#354C6B"/>
          <stop offset="100%" stop-color="#203048"/>
        </linearGradient>
        <linearGradient id="denimBack" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#3D5372"/>
          <stop offset="100%" stop-color="#1E2C42"/>
        </linearGradient>
        <!-- Dusty Brown Leather Work Boots -->
        <linearGradient id="workBoot" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#A8744A"/>
          <stop offset="45%" stop-color="#6E4628"/>
          <stop offset="100%" stop-color="#3A2416"/>
        </linearGradient>
        <!-- Chrome & Crimson Pirate Radio Bullhorn -->
        <linearGradient id="hornChrome" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="30%" stop-color="#D2DCE6"/>
          <stop offset="68%" stop-color="#7B8C9E"/>
          <stop offset="100%" stop-color="#485666"/>
        </linearGradient>
        <linearGradient id="hornRed" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#FF785A"/>
          <stop offset="35%" stop-color="#E03224"/>
          <stop offset="85%" stop-color="#941812"/>
          <stop offset="100%" stop-color="#5C100E"/>
        </linearGradient>
      </defs>
"""


def _dale_head_svg(cx: float, cy: float, tilt_deg: float = 0.0, hat_tilt_deg: float = 0.0) -> str:
    """Reusable sculpted Radio Dale head: wide manic grin, phosphor-lime goggles, crinkled tin-foil pyramid cone."""
    return f"""
      <g transform="translate({cx}, {cy}) rotate({tilt_deg})">
        <!-- Wild sandy-gray hair tufts sticking out behind neck/ear -->
        <path d="M -38,-8 C -56,-14 -58,4 -44,12 C -54,18 -46,28 -30,24 Z" fill="#8C8272"/>
        <path d="M -36,-10 C -48,-12 -50,2 -38,6 Z" fill="#C4B89E" opacity="0.65"/>

        <!-- Sculpted Head & Jaw (facing RIGHT) -->
        <path d="M -30,-22 C -26,-42 18,-44 34,-26 C 44,-14 46,8 40,26 C 34,42 14,48 -6,44 C -24,40 -34,24 -34,2 Z"
              fill="url(#daleSkin)"/>
        <!-- Sunlit left cheekbone / nose highlight -->
        <path d="M 10,-6 C 28,-4 44,4 48,14 C 46,22 32,20 14,18 Z" fill="#F8D2AA" opacity="0.55"/>
        <!-- Scruffy graying desert stubble along jaw & chin -->
        <path d="M -22,18 C -10,28 18,30 38,24 C 36,38 18,48 -4,44 C -22,40 -30,28 -22,18 Z"
              fill="#5D554E" opacity="0.58"/>
        <!-- Expressive Manic Open Grin with bright teeth -->
        <path d="M 8,16 C 20,16 34,15 39,19 C 37,31 24,36 10,32 C 6,28 6,20 8,16 Z" fill="#46181A"/>
        <path d="M 10,17 C 20,17 32,17 37,20 L 35,25 C 26,24 16,24 10,23 Z" fill="#FFF8EC"/>
        <path d="M 14,29 C 22,31 30,30 34,27 C 30,33 20,34 14,29 Z" fill="#D95248"/>
        <!-- Ear on left side -->
        <ellipse cx="-26" cy="8" rx="9" ry="13" fill="url(#daleSkin)"/>
        <ellipse cx="-25" cy="9" rx="4" ry="7" fill="#9A5C3C" opacity="0.65"/>

        <!-- Rugged Dark Goggle Strap wrapping around head -->
        <path d="M -36,-10 C -14,-14 14,-16 38,-14 L 38,4 C 14,4 -14,2 -36,4 Z" fill="url(#goggleFrame)"/>
        <!-- Twin Oversized Glowing Phosphor-Lime Night-Vision Goggles -->
        <g transform="translate(20, -6)">
          <!-- Far right lens rim -->
          <ellipse cx="18" cy="-1" rx="13" ry="17" fill="#2A3342"/>
          <ellipse cx="20" cy="-1" rx="10" ry="13" fill="url(#limeLens)" filter="url(#daleLimeGlow)"/>
          <ellipse cx="18" cy="-6" rx="4" ry="5" fill="#FFFFFF" opacity="0.78"/>
          <!-- Near prominent lens rim -->
          <ellipse cx="-4" cy="0" rx="16" ry="19" fill="url(#goggleFrame)"/>
          <ellipse cx="-2" cy="0" rx="12" ry="15" fill="url(#limeLens)" filter="url(#daleLimeGlow)"/>
          <!-- Inner oscilloscope glint & specular highlight -->
          <path d="M -10,1 L -5,1 L -2,-5 L 2,5 L 5,0 L 8,0" fill="none" stroke="#FFFFFF" stroke-width="2.2" opacity="0.72"/>
          <ellipse cx="-6" cy="-7" rx="4.5" ry="3.2" transform="rotate(-24 -6 -7)" fill="#FFFFFF" opacity="0.88"/>
        </g>

        <!-- ICONIC TALL CRINKLED SILVER ALUMINUM TIN-FOIL PYRAMID CONE HAT -->
        <g transform="translate(0, -24) rotate({hat_tilt_deg})">
          <!-- Crooked copper/steel antenna spire + blinking warm amber LED bead at top -->
          <path d="M 0,-96 L -5,-112 L 4,-124" fill="none" stroke="#C89458" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
          <circle cx="4" cy="-126" r="8" fill="#FFB038" filter="url(#daleAmberGlow)"/>
          <circle cx="2" cy="-128" r="3.5" fill="#FFF9D6"/>
          <!-- Back/Right shaded facet of foil pyramid -->
          <polygon points="0,-102 48,4 16,12 -4,-44" fill="url(#foilShadow)"/>
          <!-- Center bright crinkled metallic pyramid plane -->
          <polygon points="0,-102 22,10 -18,10" fill="url(#foilMid)"/>
          <!-- Sunlit left razor-crisp specular pyramid facet -->
          <polygon points="0,-102 -18,10 -46,2" fill="url(#foilBright)"/>
          <!-- Subtle crinkled geometric foil fold highlights -->
          <polygon points="0,-102 -8,-44 -26,-34" fill="#FFFFFF" opacity="0.58"/>
          <polygon points="-24,-32 -12,-38 -18,8 -38,2" fill="#E8F2FA" opacity="0.48"/>
          <polygon points="2,-62 22,-22 10,8 -4,-30" fill="#BBD0E4" opacity="0.45"/>
          <polygon points="14,-54 38,-10 22,8 14,-24" fill="#3B475C" opacity="0.42"/>
          <!-- Folded crinkled foil brim band hugging forehead -->
          <path d="M -49,0 C -20,12 24,14 50,2 C 48,14 22,20 -4,18 C -28,16 -46,12 -49,0 Z" fill="url(#foilBright)"/>
          <path d="M -44,4 C -18,13 18,14 44,5" fill="none" stroke="#FFFFFF" stroke-width="3" opacity="0.72"/>
        </g>
      </g>
    """


def _dale_bullhorn_svg(x: float, y: float, rot_deg: float = -24.0) -> str:
    """Chunky chrome-and-crimson pirate radio megaphone bullhorn."""
    return f"""
      <g transform="translate({x}, {y}) rotate({rot_deg})">
        <!-- Pistol grip handle -->
        <path d="M -18,8 L -28,36 L -12,38 L -4,12 Z" fill="#343E4C"/>
        <!-- Rear radio mic housing -->
        <rect x="-34" y="-14" width="30" height="28" rx="8" fill="url(#hornRed)"/>
        <rect x="-30" y="-11" width="22" height="7" rx="3" fill="#FFA48E" opacity="0.55"/>
        <!-- Flared chrome megaphone bell -->
        <polygon points="-6,-13 54,-34 54,34 -6,13" fill="url(#hornChrome)"/>
        <polygon points="-4,-11 50,-29 50,-8 -4,-2" fill="#FFFFFF" opacity="0.52"/>
        <polygon points="-4,4 50,14 50,31 -4,11" fill="#445262" opacity="0.48"/>
        <!-- Crimson mouth rim collar -->
        <ellipse cx="54" cy="0" rx="11" ry="35" fill="url(#hornRed)"/>
        <ellipse cx="55" cy="0" rx="6.5" ry="26" fill="#28323E"/>
        <!-- Inner acoustic cone dome -->
        <ellipse cx="52" cy="0" rx="4" ry="12" fill="#D4E0EC"/>
      </g>
    """


# ===========================================================================
# 1. npc_dale_walk1.png (512x512 RGBA -> 128x128 POT, feet locked y=472 -> 118)
# ===========================================================================
def build_npc_dale_walk1() -> Image.Image:
    w, h = 512, 512
    # Scale 0.90 anchored around (256, 472) -> exact feet locked at y=472 (y=118) with >=10px margin on all 4 sides!
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 512 512">
      {DALE_SPRITE_DEFS}
      <g transform="translate(256, 472) scale(0.90) translate(-256, -472)">
      <!-- Back Leg (Right leg pushing off behind, boot heel locked at y=472!) -->
      <g>
        <path d="M 244,322 L 194,394 L 166,442 L 204,454 L 240,404 L 278,334 Z" fill="url(#denimBack)"/>
        <!-- Back Work Boot (sole locked at y=472!) -->
        <path d="M 164,436 L 206,442 L 216,466 C 214,472 204,472 196,472 L 146,472 C 142,462 148,448 164,436 Z" fill="url(#workBoot)"/>
        <rect x="146" y="464" width="68" height="8" rx="3" fill="#261A12"/>
      </g>

      <!-- Back Left Arm swinging behind -->
      <g>
        <path d="M 218,242 L 166,288 L 148,324 L 176,334 L 202,296 L 238,262 Z" fill="url(#flannelShirt)"/>
        <circle cx="158" cy="332" r="15" fill="url(#daleSkinDark)"/>
      </g>

      <!-- Compact Dusty CB Battery Pack + Whip Antenna strapped to back -->
      <g transform="translate(174, 242) rotate(-8)">
        <line x1="-8" y1="-26" x2="-24" y2="-88" stroke="#9AA8B8" stroke-width="5" stroke-linecap="round"/>
        <circle cx="-24" cy="-90" r="5.5" fill="#39FF88" filter="url(#daleLimeGlow)"/>
        <rect x="-26" y="-26" width="54" height="82" rx="10" fill="url(#packMetal)"/>
        <rect x="-22" y="-22" width="16" height="72" rx="6" fill="#C6D2C2" opacity="0.42"/>
        <rect x="-14" y="-8" width="30" height="14" rx="4" fill="#2A333C"/>
        <circle cx="-6" cy="-1" r="4" fill="#39FF88"/>
        <circle cx="8" cy="-1" r="4" fill="#FFB038"/>
        <!-- Coiled wire from pack -->
        <path d="M 22,12 C 34,18 32,34 22,40" fill="none" stroke="#E08A38" stroke-width="4.5" stroke-linecap="round"/>
      </g>

      <!-- Front Leg (Left leg striding boldly forward RIGHT, sole locked strictly at y=472!) -->
      <g>
        <path d="M 244,322 L 288,324 L 320,396 L 336,442 L 292,446 L 274,398 L 244,344 Z" fill="url(#denimFront)"/>
        <!-- Sunlit denim thigh highlight -->
        <path d="M 254,326 L 280,328 L 306,396 L 286,398 Z" fill="#7C9AC0" opacity="0.38"/>
        <!-- Front Work Boot (flat sole strictly at y=472!) -->
        <path d="M 290,434 L 338,434 L 364,454 C 368,464 364,472 354,472 L 286,472 C 282,462 284,444 290,434 Z" fill="url(#workBoot)"/>
        <path d="M 302,440 L 348,452 L 340,460 L 298,448 Z" fill="#CFA072" opacity="0.45"/>
        <rect x="286" y="464" width="76" height="8" rx="3" fill="#261A12"/>
      </g>

      <!-- Torso: Charcoal Flannel + High-Vis Safety-Orange Desert Utility Vest -->
      <g transform="translate(252, 276) rotate(7)">
        <!-- Flannel torso base -->
        <path d="M -44,-54 L 46,-54 L 42,64 L -42,64 Z" fill="url(#flannelShirt)"/>
        <!-- Safety-Orange Utility Vest -->
        <path d="M -48,-58 C -20,-64 24,-64 50,-54 L 54,56 C 24,64 -22,64 -48,54 Z" fill="url(#vestOrange)"/>
        <!-- Sunlit left shoulder vest highlight -->
        <path d="M -44,-54 L -12,-58 L -14,48 L -44,44 Z" fill="#FFD278" opacity="0.38"/>
        <!-- High-Vis Horizontal Yellow Reflective Strips -->
        <rect x="-46" y="16" width="96" height="14" rx="4" fill="url(#vestStripe)"/>
        <rect x="-44" y="-22" width="92" height="11" rx="3" fill="url(#vestStripe)" opacity="0.9"/>
        <!-- Utility Pockets + Clipped Radio Mic -->
        <rect x="8" y="-4" width="32" height="24" rx="5" fill="#B83E0A"/>
        <rect x="10" y="-2" width="28" height="7" rx="3" fill="#FF9238"/>
        <!-- Dark Utility Belt -->
        <rect x="-44" y="48" width="90" height="16" rx="4" fill="#2A303B"/>
        <rect x="6" y="50" width="18" height="12" rx="2" fill="#D4AA4A"/>
      </g>

      <!-- Head (tilted excitedly forward-up at saucer!) -->
      {_dale_head_svg(264, 180, tilt_deg=-6.0, hat_tilt_deg=-4.0)}

      <!-- Front Right Arm Holding Chunky Chrome & Crimson Pirate Bullhorn Forward-Upward -->
      <g>
        <path d="M 248,246 L 298,274 L 348,250 L 336,226 L 296,244 L 266,226 Z" fill="url(#flannelShirt)"/>
        <path d="M 294,244 L 334,226 L 342,240 L 298,258 Z" fill="url(#daleSkin)"/>
        <!-- Hand gripping bullhorn -->
        <circle cx="348" cy="236" r="15" fill="url(#daleSkin)"/>
        {_dale_bullhorn_svg(370, 214, rot_deg=-26.0)}
      </g>
      </g>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


# ===========================================================================
# 2. npc_dale_walk2.png (512x512 RGBA -> 128x128 POT, feet locked y=472 -> 118, waving bullhorn HIGH!)
# ===========================================================================
def build_npc_dale_walk2() -> Image.Image:
    w, h = 512, 512
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 512 512">
      {DALE_SPRITE_DEFS}
      <g transform="translate(256, 472) scale(0.90) translate(-256, -472)">
      <!-- Back Leg (Left leg striding forward RIGHT, sole locked strictly at y=472!) -->
      <g>
        <path d="M 252,320 L 296,326 L 332,394 L 344,442 L 304,448 L 284,398 L 250,342 Z" fill="url(#denimBack)"/>
        <path d="M 302,434 L 348,434 L 372,454 C 376,464 372,472 362,472 L 298,472 C 294,462 296,444 302,434 Z" fill="url(#workBoot)"/>
        <rect x="298" y="464" width="72" height="8" rx="3" fill="#261A12"/>
      </g>

      <!-- Back Left Arm Waving Enthusiastically Out-Upward Behind! -->
      <g>
        <path d="M 222,238 L 166,214 L 128,170 L 152,152 L 184,192 L 234,214 Z" fill="url(#flannelShirt)"/>
        <path d="M 130,170 L 152,154 L 170,180 L 152,196 Z" fill="url(#daleSkinDark)"/>
        <circle cx="134" cy="154" r="15" fill="url(#daleSkin)"/>
      </g>

      <!-- Compact Dusty CB Battery Pack strapped to back -->
      <g transform="translate(176, 236) rotate(-4)">
        <line x1="-6" y1="-26" x2="-18" y2="-90" stroke="#9AA8B8" stroke-width="5" stroke-linecap="round"/>
        <circle cx="-18" cy="-92" r="5.5" fill="#39FF88" filter="url(#daleLimeGlow)"/>
        <rect x="-26" y="-26" width="54" height="82" rx="10" fill="url(#packMetal)"/>
        <rect x="-22" y="-22" width="16" height="72" rx="6" fill="#C6D2C2" opacity="0.42"/>
        <rect x="-14" y="-8" width="30" height="14" rx="4" fill="#2A333C"/>
        <circle cx="-6" cy="-1" r="4" fill="#39FF88"/>
        <circle cx="8" cy="-1" r="4" fill="#FFB038"/>
        <path d="M 22,12 C 34,18 32,34 22,40" fill="none" stroke="#E08A38" stroke-width="4.5" stroke-linecap="round"/>
      </g>

      <!-- Front Leg (Right leg planted strongly mid-stride, sole locked strictly at y=472!) -->
      <g>
        <path d="M 232,318 L 274,322 L 248,396 L 234,444 L 194,442 L 208,392 L 222,334 Z" fill="url(#denimFront)"/>
        <path d="M 236,324 L 258,326 L 238,394 L 220,392 Z" fill="#7C9AC0" opacity="0.38"/>
        <path d="M 192,434 L 238,434 L 266,454 C 270,464 266,472 256,472 L 188,472 C 184,462 186,444 192,434 Z" fill="url(#workBoot)"/>
        <path d="M 204,440 L 250,452 L 242,460 L 200,448 Z" fill="#CFA072" opacity="0.45"/>
        <rect x="188" y="464" width="76" height="8" rx="3" fill="#261A12"/>
      </g>

      <!-- Torso (bouncy +6px excited lift, leaning eagerly toward sky!) -->
      <g transform="translate(256, 268) rotate(11)">
        <path d="M -44,-54 L 46,-54 L 42,64 L -42,64 Z" fill="url(#flannelShirt)"/>
        <path d="M -48,-58 C -20,-64 24,-64 50,-54 L 54,56 C 24,64 -22,64 -48,54 Z" fill="url(#vestOrange)"/>
        <path d="M -44,-54 L -12,-58 L -14,48 L -44,44 Z" fill="#FFD278" opacity="0.38"/>
        <rect x="-46" y="16" width="96" height="14" rx="4" fill="url(#vestStripe)"/>
        <rect x="-44" y="-22" width="92" height="11" rx="3" fill="url(#vestStripe)" opacity="0.9"/>
        <rect x="8" y="-4" width="32" height="24" rx="5" fill="#B83E0A"/>
        <rect x="10" y="-2" width="28" height="7" rx="3" fill="#FF9238"/>
        <rect x="-44" y="48" width="90" height="16" rx="4" fill="#2A303B"/>
        <rect x="6" y="50" width="18" height="12" rx="2" fill="#D4AA4A"/>
      </g>

      <!-- Head (craning up joyfully at your UFO!) -->
      {_dale_head_svg(264, 174, tilt_deg=-13.0, hat_tilt_deg=-6.0)}

      <!-- Front Right Arm Thrusting Pirate Bullhorn HIGH Overhead Toward the Sky! -->
      <g>
        <path d="M 262,234 L 318,208 L 352,158 L 326,144 L 296,188 L 252,212 Z" fill="url(#flannelShirt)"/>
        <path d="M 304,176 L 328,144 L 348,156 L 322,192 Z" fill="url(#daleSkin)"/>
        <circle cx="344" cy="146" r="15" fill="url(#daleSkin)"/>
        {_dale_bullhorn_svg(368, 118, rot_deg=-48.0)}
      </g>
      </g>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


# ===========================================================================
# 3. npc_dale_flail.png (512x512 RGBA -> 128x128 POT, centered (256,256) airborne flail!)
# ===========================================================================
def build_npc_dale_flail() -> Image.Image:
    w, h = 512, 512
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 512 512">
      {DALE_SPRITE_DEFS}
      <!-- Centered around (256, 256) at 0.88 scale for >=11px clean ±18 deg dangling rotation margin! -->
      <g transform="translate(256, 266) scale(0.88)">
        <!-- Back Battery Pack tilted with dangling body -->
        <g transform="translate(-72, -16) rotate(-18)">
          <line x1="-6" y1="-26" x2="-24" y2="-84" stroke="#9AA8B8" stroke-width="5" stroke-linecap="round"/>
          <circle cx="-24" cy="-86" r="5.5" fill="#39FF88" filter="url(#daleLimeGlow)"/>
          <rect x="-24" y="-26" width="52" height="78" rx="10" fill="url(#packMetal)"/>
          <rect x="-20" y="-22" width="14" height="68" rx="5" fill="#C6D2C2" opacity="0.4"/>
          <circle cx="-4" cy="-2" r="4" fill="#39FF88"/>
          <circle cx="10" cy="-2" r="4" fill="#FFB038"/>
        </g>

        <!-- Left Arm Flailing Wildly Outward-Up -->
        <g>
          <path d="M -32,-26 L -102,-62 L -144,-92 L -126,-116 L -84,-86 L -22,-50 Z" fill="url(#flannelShirt)"/>
          <path d="M -102,-64 L -140,-90 L -126,-112 L -88,-86 Z" fill="url(#daleSkin)"/>
          <circle cx="-142" cy="-106" r="16" fill="url(#daleSkin)"/>
        </g>

        <!-- Back Leg Kicking Wildly Backward-Up -->
        <g>
          <path d="M -18,48 L -78,94 L -126,110 L -114,144 L -56,126 L 6,72 Z" fill="url(#denimBack)"/>
          <g transform="translate(-134, 128) rotate(32)">
            <path d="M -28,-16 L 18,-18 L 36,2 C 38,12 32,20 20,20 L -32,18 Z" fill="url(#workBoot)"/>
            <rect x="-32" y="12" width="66" height="8" rx="3" fill="#261A12"/>
          </g>
        </g>

        <!-- Front Leg Kicking Wildly Forward-Right -->
        <g>
          <path d="M 6,46 L 68,88 L 118,128 L 88,152 L 38,112 L -18,68 Z" fill="url(#denimFront)"/>
          <path d="M 10,54 L 62,92 L 96,126 L 80,136 L 44,104 L 0,68 Z" fill="#7C9AC0" opacity="0.38"/>
          <g transform="translate(114, 146) rotate(-26)">
            <path d="M -22,-18 L 24,-18 L 48,0 C 52,10 48,18 36,18 L -26,18 Z" fill="url(#workBoot)"/>
            <rect x="-26" y="11" width="72" height="8" rx="3" fill="#261A12"/>
          </g>
        </g>

        <!-- Flapping Safety-Orange Utility Vest & Torso -->
        <g transform="rotate(-6)">
          <path d="M -44,-54 L 46,-54 L 48,60 L -48,60 Z" fill="url(#flannelShirt)"/>
          <!-- Flared open vest silhouette for airborne motion -->
          <path d="M -52,-56 C -18,-64 26,-62 52,-52 L 64,54 C 24,64 -26,64 -62,54 Z" fill="url(#vestOrange)"/>
          <path d="M -46,-52 L -12,-56 L -20,46 L -54,44 Z" fill="#FFD278" opacity="0.38"/>
          <rect x="-54" y="14" width="110" height="14" rx="4" fill="url(#vestStripe)"/>
          <rect x="-48" y="-22" width="96" height="11" rx="3" fill="url(#vestStripe)" opacity="0.9"/>
          <rect x="8" y="-4" width="32" height="22" rx="5" fill="#B83E0A"/>
          <rect x="-48" y="46" width="98" height="16" rx="4" fill="#2A303B"/>
          <rect x="6" y="48" width="18" height="12" rx="2" fill="#D4AA4A"/>
        </g>

        <!-- Head with Tin-Foil Hat Tilted Comically Askew! -->
        {_dale_head_svg(10, -96, tilt_deg=-8.0, hat_tilt_deg=-15.0)}

        <!-- Right Arm Clinging Desperately to Bullhorn Outward-Right -->
        <g>
          <path d="M 32,-34 L 92,-48 L 122,-84 L 96,-102 L 72,-70 L 22,-54 Z" fill="url(#flannelShirt)"/>
          <path d="M 74,-70 L 96,-100 L 116,-84 L 94,-56 Z" fill="url(#daleSkin)"/>
          <circle cx="114" cy="-94" r="15" fill="url(#daleSkin)"/>
          {_dale_bullhorn_svg(142, -108, rot_deg=-18.0)}
        </g>
      </g>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


# ===========================================================================
# SHARED BUILDING DEFS (Matching Grabatron HD buildings_00/02/03 sunset-amber left + cool-indigo right!)
# ===========================================================================
SHACK_DEFS = """
      <defs>
        <!-- Warm brushed corrugated metal texture (STRICTLY clipped inside solid hull!) -->
        <filter id="metalWeather">
          <feTurbulence type="fractalNoise" baseFrequency="0.032" numOctaves="4" seed="51"/>
          <feColorMatrix type="matrix" values="0 0 0 0 0.85  0 0 0 0 0.72  0 0 0 0 0.56  0 0 0 0.14 0"/>
        </filter>
        <filter id="limeWindowGlow" x="-20%" y="-20%" width="140%" height="140%">
          <feGaussianBlur stdDeviation="8" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="emberGlow" x="-25%" y="-25%" width="150%" height="150%">
          <feGaussianBlur stdDeviation="10" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <!-- Corrugated Galvanized Aluminum Wall (warm Nevada sunset left -> cool slate right!) -->
        <linearGradient id="galvWall" x1="0" y1="0.1" x2="1" y2="0.9">
          <stop offset="0%" stop-color="#D6AD84"/>
          <stop offset="16%" stop-color="#9A9BA2"/>
          <stop offset="56%" stop-color="#5B6678"/>
          <stop offset="100%" stop-color="#2E3648"/>
        </linearGradient>
        <linearGradient id="galvWallCharred" x1="0" y1="0.1" x2="1" y2="0.9">
          <stop offset="0%" stop-color="#8A6E56"/>
          <stop offset="28%" stop-color="#4A4E58"/>
          <stop offset="68%" stop-color="#2D323E"/>
          <stop offset="100%" stop-color="#1D222E"/>
        </linearGradient>
        <!-- Sun-Bleached Timber Trim -->
        <linearGradient id="desertTimber" x1="0" y1="0" x2="1" y2="0.8">
          <stop offset="0%" stop-color="#C88B54"/>
          <stop offset="35%" stop-color="#8A5C38"/>
          <stop offset="100%" stop-color="#422E22"/>
        </linearGradient>
        <!-- Steel Roof Beam / Tripod Mast -->
        <linearGradient id="roofSteel" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#DFC4A2"/>
          <stop offset="28%" stop-color="#8D99A8"/>
          <stop offset="72%" stop-color="#495466"/>
          <stop offset="100%" stop-color="#262E3C"/>
        </linearGradient>
        <!-- Hazard Ochre-Yellow Fascia -->
        <linearGradient id="hazardOchre" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#FFD266"/>
          <stop offset="45%" stop-color="#E4A028"/>
          <stop offset="100%" stop-color="#986418"/>
        </linearGradient>
        <!-- Reinforced Bunkhouse Door -->
        <linearGradient id="bunkerDoor" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#8A7662"/>
          <stop offset="35%" stop-color="#4C5868"/>
          <stop offset="100%" stop-color="#252E3B"/>
        </linearGradient>
        <!-- Olive-Drab Stacked Sandbags -->
        <linearGradient id="sandbag" x1="0.1" y1="0" x2="0.9" y2="1">
          <stop offset="0%" stop-color="#C8B480"/>
          <stop offset="38%" stop-color="#8E7E52"/>
          <stop offset="82%" stop-color="#564C34"/>
          <stop offset="100%" stop-color="#342E22"/>
        </linearGradient>
        <linearGradient id="sandbagDark" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#948458"/>
          <stop offset="60%" stop-color="#584E36"/>
          <stop offset="100%" stop-color="#302B20"/>
        </linearGradient>
        <!-- Copper Tesla Coil -->
        <linearGradient id="copperCoil" x1="0" y1="0" x2="1" y2="0">
          <stop offset="0%" stop-color="#FFD49A"/>
          <stop offset="38%" stop-color="#D87A34"/>
          <stop offset="78%" stop-color="#8C4218"/>
          <stop offset="100%" stop-color="#4E240E"/>
        </linearGradient>
        <!-- Glowing Phosphor-Lime CRT Oscilloscope Window -->
        <linearGradient id="crtWindowBg" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#144432"/>
          <stop offset="50%" stop-color="#1A7A50"/>
          <stop offset="100%" stop-color="#0E3428"/>
        </linearGradient>
        <!-- Glowing Interior Rubble Embers -->
        <radialGradient id="rubbleEmber" cx="50%" cy="62%" r="55%">
          <stop offset="0%" stop-color="#FFF2B8"/>
          <stop offset="34%" stop-color="#FF962A"/>
          <stop offset="72%" stop-color="#B83214"/>
          <stop offset="100%" stop-color="#281214"/>
        </radialGradient>
        <!-- Diagonal Hazard Stripe Pattern -->
        <pattern id="hazardPattern" width="64" height="64" patternUnits="userSpaceOnUse" patternTransform="rotate(32)">
          <rect width="64" height="64" fill="url(#hazardOchre)"/>
          <rect x="0" y="0" width="28" height="64" fill="#2A303C"/>
        </pattern>
        <pattern id="hazardPatternCharred" width="64" height="64" patternUnits="userSpaceOnUse" patternTransform="rotate(32)">
          <rect width="64" height="64" fill="#A67428"/>
          <rect x="0" y="0" width="32" height="64" fill="#232832"/>
        </pattern>
      </defs>
"""


def _sandbag_row_svg(y_base: int = 968, charred: bool = False) -> str:
    """Stacked olive-drab sandbag foundation flush along exact y_base=968 (242*4) for 0px jump on collapse!"""
    bags = []
    # Bottom flush course (exact bottom edge at y_base=968!)
    bottom_xs = [
        (170, 160), (318, 168), (476, 158), (626, 166),
        (782, 160), (934, 174), (1098, 164), (1254, 168),
        (1414, 162), (1566, 168), (1724, 158),
    ]
    for i, (bx, bw) in enumerate(bottom_xs):
        fill = "url(#sandbagDark)" if (charred or i % 2 == 1) else "url(#sandbag)"
        bags.append(f'<rect x="{bx}" y="{y_base - 66}" width="{bw}" height="66" rx="26" fill="{fill}"/>')
        if not charred:
            bags.append(f'<rect x="{bx + 18}" y="{y_base - 58}" width="{bw - 36}" height="14" rx="7" fill="#E6D2A2" opacity="0.34"/>')
        bags.append(f'<rect x="{bx + 10}" y="{y_base - 14}" width="{bw - 20}" height="14" rx="6" fill="#201C16" opacity="0.58"/>')
    # Second upper stacked course (left bunker barricade + right corner barricade, leaving door threshold open!)
    top_xs = [
        (188, 146), (620, 148), (762, 152), (908, 156),
        (1058, 150), (1552, 156), (1698, 152),
    ]
    for i, (bx, bw) in enumerate(top_xs):
        fill = "url(#sandbagDark)" if charred else ("url(#sandbag)" if i % 2 == 0 else "url(#sandbagDark)")
        bags.append(f'<rect x="{bx}" y="{y_base - 122}" width="{bw}" height="62" rx="24" fill="{fill}"/>')
        bags.append(f'<rect x="{bx + 16}" y="{y_base - 114}" width="{bw - 34}" height="12" rx="6" fill="#EAD8A8" opacity="{0.18 if charred else 0.36}"/>')
    # Third corner sandbag cap on far-left & far-right
    for bx in (198, 1712):
        bags.append(f'<rect x="{bx}" y="{y_base - 172}" width="132" height="56" rx="22" fill="url(#sandbagDark)"/>')
    return "\n      ".join(bags)


# ===========================================================================
# 4. bldg_radio_shack.png (2048x1024 RGBA -> 512x256 POT, base y=968 -> 242, roof hub (1024,224) -> (256,56)!)
# ===========================================================================
def build_bldg_radio_shack() -> Image.Image:
    w, h = 2048, 1024
    # Corrugated vertical aluminum ribs across the main cabin walls (x=250..1780)
    ribs = []
    for rx in range(272, 1770, 44):
        ribs.append(f'<rect x="{rx}" y="476" width="14" height="440" fill="#1E2532" opacity="0.34"/>')
        ribs.append(f'<rect x="{rx + 14}" y="476" width="10" height="440" fill="#E8D8C2" opacity="0.16"/>')
    ribs_svg = "\n        ".join(ribs)

    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 2048 1024">
      {SHACK_DEFS}
      <defs>
        <!-- Strictly interior wall clip so texture NEVER spills onto transparent sky! -->
        <clipPath id="shackBodyClip">
          <rect x="256" y="472" width="1536" height="444" rx="12"/>
        </clipPath>
      </defs>

      <!-- 1. CENTRAL STEEL ROOFTOP DISH-MOUNT TRIPOD PEDESTAL (exact hub center at (1024, 224) -> (256, 56)!) -->
      <!-- STRICTLY OPEN SKY ABOVE y=224 so bldg_radio_dish bolts cleanly right onto (256, 56)! -->
      <g>
        <!-- Diagonal steel tripod legs anchored into shack roof -->
        <polygon points="844,398 978,242 1010,256 892,404" fill="url(#roofSteel)"/>
        <polygon points="1204,398 1070,242 1038,256 1156,404" fill="url(#roofSteel)"/>
        <!-- Cross-brace trusses -->
        <rect x="912" y="330" width="224" height="18" rx="4" fill="#364050"/>
        <polygon points="932,334 1024,254 1038,266 952,344" fill="#525E70"/>
        <polygon points="1116,334 1024,254 1010,266 1096,344" fill="#3B4554"/>
        <!-- Heavy central vertical torque mast -->
        <rect x="996" y="230" width="56" height="170" rx="8" fill="url(#roofSteel)"/>
        <rect x="1002" y="234" width="14" height="160" rx="4" fill="#EFE0C6" opacity="0.48"/>
        <!-- Rotary Azimuth Mounting Collar centered at exact (1024, 224)! -->
        <rect x="966" y="220" width="116" height="32" rx="8" fill="url(#roofSteel)"/>
        <rect x="976" y="224" width="96" height="9" rx="3" fill="#FFF0D2" opacity="0.58"/>
        <circle cx="1024" cy="224" r="14" fill="#2A3442"/>
        <circle cx="1024" cy="224" r="7" fill="#39FF88"/>
        <!-- Bolted roof anchor baseplate -->
        <rect x="810" y="384" width="428" height="24" rx="6" fill="url(#roofSteel)"/>
      </g>

      <!-- Side Auxiliary Stovepipe & Grounding Rod (stay well below y=270 so center mount stays clean!) -->
      <g>
        <rect x="380" y="286" width="38" height="118" rx="6" fill="url(#roofSteel)"/>
        <rect x="370" y="276" width="58" height="16" rx="5" fill="#7C8794"/>
        <!-- Right-side short lightning rod + copper coil cap -->
        <rect x="1660" y="294" width="18" height="106" rx="4" fill="url(#copperCoil)"/>
        <circle cx="1669" cy="292" r="14" fill="url(#copperCoil)"/>
        <circle cx="1665" cy="288" r="5" fill="#FFF2CE" opacity="0.72"/>
      </g>

      <!-- 2. MAIN CORRUGATED GALVANIZED BUNKER-TRAILER CABIN -->
      <rect x="248" y="464" width="1552" height="464" rx="14" fill="url(#galvWall)"/>
      <!-- Corrugated aluminum ribs + weathered painterly noise strictly inside body -->
      <g clip-path="url(#shackBodyClip)">
        {ribs_svg}
        <rect x="256" y="472" width="1536" height="444" filter="url(#metalWeather)"/>
      </g>
      <!-- Warm Nevada sunset left wall rim light (matches vanilla buildings_00/02!) -->
      <rect x="248" y="464" width="44" height="458" rx="8" fill="#F2B87A" opacity="0.52"/>
      <!-- Deep grounded shadow under roof overhang -->
      <rect x="248" y="464" width="1552" height="34" fill="#1C2230" opacity="0.56"/>

      <!-- 3. SLOPED INDUSTRIAL ROOF + DIAGONAL HAZARD-YELLOW FASCIA -->
      <polygon points="196,464 252,394 1796,394 1852,464" fill="url(#roofSteel)"/>
      <!-- Sunlit upper left roof bevel -->
      <polygon points="204,458 256,398 1120,398 1090,418 242,458" fill="#FFE2B8" opacity="0.46"/>
      <!-- Bold Diagonal Ochre-Yellow & Charcoal Hazard Warning Fascia Band -->
      <rect x="218" y="438" width="1612" height="42" rx="6" fill="url(#hazardPattern)"/>
      <rect x="218" y="438" width="1612" height="8" rx="3" fill="#FFF2B8" opacity="0.42"/>
      <rect x="218" y="472" width="1612" height="8" fill="#1A202B" opacity="0.62"/>

      <!-- Sun-bleached desert timber corner reinforcement posts -->
      <rect x="242" y="476" width="44" height="420" rx="6" fill="url(#desertTimber)"/>
      <rect x="1762" y="476" width="44" height="420" rx="6" fill="url(#desertTimber)"/>
      <rect x="756" y="476" width="38" height="420" rx="5" fill="url(#desertTimber)"/>

      <!-- 4. REINFORCED RIVETED STEEL BUNKER DOOR (Left bay x=356..636) -->
      <g>
        <rect x="344" y="556" width="304" height="352" rx="10" fill="#232B38"/>
        <rect x="360" y="572" width="272" height="334" rx="8" fill="url(#bunkerDoor)"/>
        <rect x="364" y="576" width="22" height="324" rx="4" fill="#C4AE94" opacity="0.32"/>
        <!-- Door porthole window with warm cozy amber bulb glow -->
        <circle cx="496" cy="662" r="54" fill="#2A3342"/>
        <circle cx="496" cy="662" r="40" fill="#FFBE54"/>
        <circle cx="488" cy="654" r="22" fill="#FFF2B8" opacity="0.82"/>
        <line x1="458" y1="662" x2="534" y2="662" stroke="#36404E" stroke-width="7"/>
        <line x1="496" y1="624" x2="496" y2="700" stroke="#36404E" stroke-width="7"/>
        <!-- Heavy latch bar + rivets -->
        <rect x="572" y="738" width="44" height="18" rx="6" fill="#C8D2DC"/>
        <rect x="356" y="618" width="20" height="36" rx="4" fill="#3B4554"/>
        <rect x="356" y="810" width="20" height="36" rx="4" fill="#3B4554"/>
        <!-- Bulkhead warm amber porch lamp above door -->
        <rect x="466" y="510" width="60" height="30" rx="10" fill="#465060"/>
        <ellipse cx="496" cy="534" rx="22" ry="12" fill="#FFC858"/>
      </g>

      <!-- 5. GLOWING PHOSPHOR-LIME CRT OSCILLOSCOPE CONTROL WINDOW (Right-center bay x=886..1496) -->
      <g>
        <!-- Heavy steel armored shutter frame -->
        <rect x="868" y="544" width="644" height="248" rx="14" fill="#262E3C"/>
        <rect x="886" y="562" width="608" height="212" rx="8" fill="url(#crtWindowBg)"/>
        <!-- Oscilloscope phosphor grid lines inside window -->
        <g stroke="#2CE684" stroke-width="3" opacity="0.26">
          <line x1="890" y1="615" x2="1490" y2="615"/>
          <line x1="890" y1="668" x2="1490" y2="668"/>
          <line x1="890" y1="721" x2="1490" y2="721"/>
          <line x1="1010" y1="564" x2="1010" y2="772"/>
          <line x1="1130" y1="564" x2="1130" y2="772"/>
          <line x1="1250" y1="564" x2="1250" y2="772"/>
          <line x1="1370" y1="564" x2="1370" y2="772"/>
        </g>
        <!-- Vivid glowing phosphor-lime alien carrier sine waveform! -->
        <path d="M 896,670 C 930,670 950,594 988,594 C 1026,594 1044,740 1082,740 C 1120,740 1138,582 1176,582 C 1214,582 1236,748 1274,748 C 1312,748 1334,606 1372,606 C 1410,606 1438,672 1486,672"
              fill="none" stroke="#39FF88" stroke-width="11" stroke-linecap="round" filter="url(#limeWindowGlow)"/>
        <path d="M 896,670 C 930,670 950,594 988,594 C 1026,594 1044,740 1082,740 C 1120,740 1138,582 1176,582 C 1214,582 1236,748 1274,748 C 1312,748 1334,606 1372,606 C 1410,606 1438,672 1486,672"
              fill="none" stroke="#E4FFF0" stroke-width="4" stroke-linecap="round"/>
        <!-- Diagonal glass reflections & steel mullions -->
        <polygon points="906,566 992,566 936,770 890,770" fill="#B8FFD8" opacity="0.18"/>
        <polygon points="1220,566 1284,566 1230,770 1184,770" fill="#B8FFD8" opacity="0.14"/>
        <rect x="1182" y="556" width="18" height="224" fill="#2A3442"/>
        <rect x="880" y="772" width="620" height="22" rx="6" fill="url(#roofSteel)"/>
        <!-- Interior console LED indicators beneath glass -->
        <circle cx="934" cy="756" r="7" fill="#FFB038"/>
        <circle cx="962" cy="756" r="7" fill="#39FF88"/>
        <circle cx="1430" cy="756" r="7" fill="#FF4838"/>
      </g>

      <!-- 6. EXTERIOR COPPER TESLA COIL & JURY-RIGGED CAR BATTERY BANK (Right exterior wall x=1544..1744) -->
      <g>
        <!-- Braided orange-copper power conduit from roof to coil -->
        <path d="M 1669,478 C 1669,534 1624,548 1624,588" fill="none" stroke="#E68A38" stroke-width="14" stroke-linecap="round"/>
        <!-- Copper Tesla Grounding Coil stack -->
        <rect x="1576" y="582" width="96" height="142" rx="14" fill="url(#copperCoil)"/>
        <rect x="1570" y="600" width="108" height="14" rx="5" fill="#F2B878"/>
        <rect x="1570" y="628" width="108" height="14" rx="5" fill="#D87E36"/>
        <rect x="1570" y="656" width="108" height="14" rx="5" fill="#F2B878"/>
        <rect x="1570" y="684" width="108" height="14" rx="5" fill="#C46A28"/>
        <!-- Stacked 12V Car Battery Bank wired to coil -->
        <rect x="1552" y="742" width="144" height="114" rx="10" fill="#2A3240"/>
        <rect x="1564" y="756" width="120" height="22" rx="5" fill="#D43B28"/>
        <rect x="1572" y="730" width="20" height="16" rx="3" fill="#E8C258"/>
        <rect x="1656" y="730" width="20" height="16" rx="3" fill="#8C99A8"/>
        <path d="M 1582,732 C 1554,704 1552,664 1574,648" fill="none" stroke="#FF4E38" stroke-width="7" stroke-linecap="round"/>
        <path d="M 1666,732 C 1702,702 1708,654 1676,634" fill="none" stroke="#39FF88" stroke-width="7" stroke-linecap="round"/>
      </g>

      <!-- 7. STACKED OLIVE SANDBAG FOUNDATION (Exact bottom flush at y=968 -> y=242 on 512x256!) -->
      {_sandbag_row_svg(y_base=968, charred=False)}
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


# ===========================================================================
# 5. bldg_radio_shack_ruin.png (2048x1024 RGBA -> 512x256 POT, exact base y=968 -> 242!)
# ===========================================================================
def build_bldg_radio_shack_ruin() -> Image.Image:
    w, h = 2048, 1024
    ribs = []
    for rx in range(276, 1756, 44):
        ribs.append(f'<rect x="{rx}" y="530" width="14" height="380" fill="#181D28" opacity="0.42"/>')
    ribs_svg = "\n        ".join(ribs)

    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 2048 1024">
      {SHACK_DEFS}
      <defs>
        <clipPath id="ruinBodyClip">
          <polygon points="256,568 588,524 850,628 1190,642 1480,534 1784,590 1784,918 256,918"/>
        </clipPath>
        <clipPath id="ruinWindowClip">
          <rect x="886" y="636" width="608" height="160" rx="6"/>
        </clipPath>
      </defs>

      <!-- 1. SNAPPED TWISTED ROOF TRIPOD STRUTS (Jagged torn steel ends — center dish mount GONE!) -->
      <g>
        <!-- Left snapped tripod leg w/ torn jagged steel notch -->
        <polygon points="750,564 868,392 878,412 890,384 906,406 894,418 794,574" fill="url(#roofSteel)"/>
        <!-- Right snapped tripod leg w/ torn jagged steel notch -->
        <polygon points="1282,570 1168,424 1158,444 1144,416 1132,440 1146,452 1244,580" fill="url(#roofSteel)"/>
        <!-- Bent snapped stovepipe on left w/ ragged torn rim -->
        <polygon points="366,536 336,372 348,388 358,362 370,380 380,364 406,532" fill="#3B4452"/>
        <!-- Bent copper grounding rod leaning right w/ snapped kink -->
        <polygon points="1658,544 1716,408 1726,420 1738,398 1738,416 1676,550" fill="url(#copperCoil)"/>
      </g>

      <!-- 2. CAVED-IN SCORCHED CORRUGATED CABIN SHELL (Exact same horizontal footprint x=248..1800!) -->
      <polygon points="248,566 594,518 852,626 1194,644 1484,528 1800,586 1800,928 248,928" fill="url(#galvWallCharred)"/>
      <g clip-path="url(#ruinBodyClip)">
        {ribs_svg}
        <rect x="256" y="520" width="1536" height="400" filter="url(#metalWeather)"/>
      </g>
      <!-- Warm desert sunset left rim on broken wall -->
      <polygon points="248,566 286,560 286,920 248,920" fill="#D49A64" opacity="0.42"/>

      <!-- 3. COLLAPSED V-BUCKLED CORRUGATED ROOF PANELS + SCORCHED HAZARD STRIPES -->
      <!-- Left buckled roof slab sagging inward -->
      <polygon points="196,554 576,482 958,644 926,690 562,542 216,598" fill="url(#roofSteel)"/>
      <polygon points="214,554 568,494 940,650 924,678 560,528 228,582" fill="url(#hazardPatternCharred)"/>
      <!-- Right buckled roof slab collapsed diagonally inward -->
      <polygon points="1848,578 1486,496 1054,662 1084,704 1496,552 1824,622" fill="url(#roofSteel)"/>
      <polygon points="1830,580 1490,508 1072,668 1090,694 1496,542 1812,608" fill="url(#hazardPatternCharred)"/>

      <!-- Snapped timber posts -->
      <polygon points="242,584 286,574 286,900 242,900" fill="#463224"/>
      <polygon points="1758,602 1802,612 1802,900 1758,900" fill="#32241C"/>

      <!-- 4. BLOWN-AJAR CROOKED BUNKER DOOR HANGING ON ONE HINGE -->
      <g>
        <!-- Dark charred doorway interior cavity -->
        <rect x="352" y="576" width="286" height="328" rx="8" fill="#18141A"/>
        <!-- Warm smoldering interior glow visible inside doorway -->
        <ellipse cx="484" cy="828" rx="92" ry="64" fill="url(#rubbleEmber)" opacity="0.72"/>
        <!-- Bent crooked door hanging off left hinge -->
        <g transform="translate(362, 608) rotate(14)">
          <rect x="0" y="0" width="248" height="292" rx="8" fill="#323A48"/>
          <circle cx="122" cy="84" r="40" fill="#181E28"/>
          <!-- Jagged broken glass shard in porthole -->
          <polygon points="94,64 120,76 102,94" fill="#88A4B4" opacity="0.55"/>
          <rect x="192" y="156" width="38" height="14" rx="4" fill="#8A96A4"/>
        </g>
      </g>

      <!-- 5. SHATTERED DARKENED CRT OSCILLOSCOPE WINDOW WITH GLOWING RUBBLE EMBERS (strictly clipped!) -->
      <g>
        <rect x="868" y="618" width="644" height="196" rx="12" fill="#1E2430"/>
        <rect x="886" y="636" width="608" height="160" rx="6" fill="#141418"/>
        <g clip-path="url(#ruinWindowClip)">
          <!-- Warm glowing orange-amber embers deep inside collapsed interior (zero bleed over sill!) -->
          <ellipse cx="1186" cy="776" rx="230" ry="84" fill="url(#rubbleEmber)" filter="url(#emberGlow)"/>
          <!-- Broken silhouette beam rubble inside cavity -->
          <polygon points="940,640 1120,768 1084,792 912,672" fill="#222832"/>
          <polygon points="1380,644 1236,784 1272,794 1424,664" fill="#2A303B"/>
          <!-- Jagged shattered phosphor-glass corner shards -->
          <polygon points="886,636 968,636 922,684 886,698" fill="#52C488" opacity="0.45"/>
          <polygon points="1494,636 1420,636 1460,688 1494,704" fill="#52C488" opacity="0.38"/>
          <!-- Dangling sparking exposed copper wires -->
          <path d="M 1080,642 C 1094,686 1068,712 1096,736" fill="none" stroke="#E07E34" stroke-width="7" stroke-linecap="round"/>
          <path d="M 1310,646 C 1292,690 1326,718 1304,744" fill="none" stroke="#39FF88" stroke-width="6" stroke-linecap="round"/>
          <circle cx="1096" cy="738" r="9" fill="#FFF0A8"/>
          <circle cx="1304" cy="746" r="8" fill="#A6FFE0"/>
        </g>
        <!-- Crisp bottom steel sill highlight -->
        <rect x="880" y="796" width="620" height="14" rx="4" fill="#323C4B"/>
      </g>

      <!-- 6. CRUSHED COPPER COIL & OVERTURNED CAR BATTERY ON RIGHT -->
      <g>
        <g transform="translate(1612, 706) rotate(22)">
          <rect x="-46" y="-54" width="92" height="108" rx="12" fill="url(#copperCoil)"/>
          <rect x="-52" y="-34" width="104" height="12" rx="4" fill="#B86428"/>
          <rect x="-52" y="2" width="104" height="12" rx="4" fill="#8C481C"/>
        </g>
        <!-- Overturned car battery tilted into rubble -->
        <g transform="translate(1636, 822) rotate(-28)">
          <rect x="-66" y="-44" width="132" height="88" rx="10" fill="#242C38"/>
          <rect x="-56" y="-34" width="112" height="18" rx="4" fill="#8E2A20"/>
        </g>
      </g>

      <!-- 7. SCORCHED SANDBAG FOUNDATION (100% IDENTICAL BASE AT y=968 -> y=242 -> 0px JUMP!) -->
      {_sandbag_row_svg(y_base=968, charred=True)}
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


# ===========================================================================
# 6. bldg_radio_dish.png (1024x1024 RGBA -> 256x256 POT, exact hub (512,512) -> (128,128), >=26px spin margin!)
# ===========================================================================
def build_bldg_radio_dish() -> Image.Image:
    w, h = 1024, 1024
    # Geometry kept strictly inside radius <= 404 from (512,512) -> min margin >= 108 SVG px = 27px on 256x256!
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <filter id="dishGlow" x="-45%" y="-45%" width="190%" height="190%">
          <feGaussianBlur stdDeviation="14" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="dishRedGlow" x="-50%" y="-50%" width="200%" height="200%">
          <feGaussianBlur stdDeviation="8" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <!-- Weathered white & brushed-titanium parabolic dish inner concave gradient -->
        <radialGradient id="dishConcave" cx="38%" cy="32%" r="68%">
          <stop offset="0%" stop-color="#FFF8EC"/>
          <stop offset="36%" stop-color="#DCE4EC"/>
          <stop offset="72%" stop-color="#8FA0B2"/>
          <stop offset="100%" stop-color="#4A586B"/>
        </radialGradient>
        <!-- Heavy riveted gunmetal outer shell & backing struts -->
        <linearGradient id="dishBackSteel" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#B8C4CE"/>
          <stop offset="38%" stop-color="#627082"/>
          <stop offset="78%" stop-color="#35404E"/>
          <stop offset="100%" stop-color="#202834"/>
        </linearGradient>
        <!-- Hazard-Yellow Salvage Rim Trim -->
        <linearGradient id="dishHazard" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#FFE684"/>
          <stop offset="45%" stop-color="#EBA426"/>
          <stop offset="100%" stop-color="#8C5210"/>
        </linearGradient>
        <!-- Electric-Cyan & Phosphor-Lime Crystal Transceiver Emitter -->
        <radialGradient id="dishCrystal" cx="44%" cy="42%" r="56%">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="28%" stop-color="#8CFFE4"/>
          <stop offset="62%" stop-color="#32F5C8"/>
          <stop offset="100%" stop-color="#128A78"/>
        </radialGradient>
        <linearGradient id="dishCopper" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#FFD49A"/>
          <stop offset="50%" stop-color="#D4742E"/>
          <stop offset="100%" stop-color="#6B3012"/>
        </linearGradient>
      </defs>

      <!-- Entire Dish Assembly Balanced Around EXACT Canvas Center (512, 512), Aimed UP-RIGHT at +35 deg! -->
      <g transform="translate(512, 512)">
        <!-- 1. PARABOLIC SATELLITE DISH BOWL (Rotated +35 deg -> aims boldly UP-RIGHT at 35 deg!) -->
        <g transform="rotate(35)">
          <!-- Sculpted rounded heavy gunmetal outer parabolic shell (tucked cleanly behind bowl, ZERO horns!) -->
          <path d="M -292,-38 C -256,118 -136,196 0,196 C 136,196 256,118 292,-38 C 176,12 -176,12 -292,-38 Z"
                fill="url(#dishBackSteel)"/>
          <!-- Clean curved exterior structural reinforcement ribs along rear dome -->
          <path d="M -178,108 C -114,162 -46,184 0,186 C 46,184 114,162 178,108" fill="none" stroke="#242C38" stroke-width="14" opacity="0.65"/>
          <path d="M -258,28 C -174,108 -68,142 0,144 C 68,142 174,108 258,28" fill="none" stroke="#8FA0B2" stroke-width="8" opacity="0.32"/>

          <!-- Coiled copper feed conduit wrapping underside of dish into swivel hub -->
          <path d="M -94,162 C -144,194 -128,236 -66,222" fill="none" stroke="url(#dishCopper)" stroke-width="18" stroke-linecap="round"/>

          <!-- Thick hazard-yellow military salvage rim collar -->
          <ellipse cx="0" cy="-36" rx="306" ry="98" fill="url(#dishHazard)"/>
          <!-- Sculpted inner concave weathered-white & titanium parabolic dish bowl -->
          <ellipse cx="0" cy="-38" rx="280" ry="84" fill="url(#dishConcave)"/>
          <!-- Concentric radar mesh rings inside parabolic bowl -->
          <ellipse cx="0" cy="-34" rx="206" ry="56" fill="none" stroke="#647488" stroke-width="6" opacity="0.52"/>
          <ellipse cx="0" cy="-30" rx="126" ry="34" fill="none" stroke="#526274" stroke-width="5" opacity="0.58"/>
          <!-- Central transceiver dish emitter mirror core -->
          <ellipse cx="0" cy="-26" rx="54" ry="18" fill="#283442"/>
          <ellipse cx="0" cy="-26" rx="36" ry="12" fill="#39FF88" opacity="0.78"/>
          <!-- Radial salvage sector seams & warm desert left rim highlight -->
          <line x1="-264" y1="-38" x2="264" y2="-38" stroke="#4C5C6E" stroke-width="4" opacity="0.38"/>
          <line x1="0" y1="-116" x2="0" y2="40" stroke="#4C5C6E" stroke-width="4" opacity="0.38"/>
          <path d="M -286,-46 C -234,-98 -108,-122 20,-120" fill="none" stroke="#FFF9DE" stroke-width="10" opacity="0.68" stroke-linecap="round"/>

          <!-- Red Aviation Warning LED Module bolted to upper-right rim! -->
          <g transform="translate(268, -62)">
            <rect x="-18" y="-14" width="36" height="28" rx="8" fill="#323C4B"/>
            <circle cx="0" cy="-14" r="16" fill="#FF3828" filter="url(#dishRedGlow)"/>
            <circle cx="-4" cy="-18" r="6" fill="#FFE6D6"/>
          </g>

          <!-- 2. THREE CONVERGING STEEL TRIPOD FEED-HORN ARMS + GLOWING CRYSTAL EMITTER TIP -->
          <line x1="-226" y1="-34" x2="0" y2="-234" stroke="url(#dishBackSteel)" stroke-width="18" stroke-linecap="round"/>
          <line x1="226" y1="-34" x2="0" y2="-234" stroke="url(#dishBackSteel)" stroke-width="18" stroke-linecap="round"/>
          <line x1="0" y1="-102" x2="0" y2="-234" stroke="#8C9CAD" stroke-width="14" stroke-linecap="round"/>
          <!-- Copper wire coiled up center feed strut -->
          <path d="M -10,-112 C 16,-132 -16,-154 14,-174 C -14,-192 12,-208 0,-220"
                fill="none" stroke="url(#dishCopper)" stroke-width="7" stroke-linecap="round"/>
          <!-- Emitter Focus Housing -->
          <rect x="-34" y="-250" width="68" height="36" rx="10" fill="url(#dishBackSteel)"/>
          <rect x="-24" y="-244" width="48" height="10" rx="4" fill="#FFF0C8" opacity="0.52"/>
          <!-- Blazing Electric-Cyan & Phosphor-Lime Crystal Transceiver Emitter Tip -->
          <polygon points="0,-292 28,-246 0,-212 -28,-246" fill="url(#dishCrystal)" filter="url(#dishGlow)"/>
          <polygon points="0,-276 13,-246 0,-228 -13,-246" fill="#FFFFFF"/>
        </g>

        <!-- 3. HEAVY GEARED SWIVEL MOUNTING YOKE RIGHT AT (0, +138) / CENTER AXIS (bolting cleanly onto roof!) -->
        <g transform="translate(-54, 118)">
          <circle cx="0" cy="0" r="62" fill="url(#dishBackSteel)"/>
          <circle cx="-8" cy="-8" r="44" fill="#D2DCE6" opacity="0.25"/>
          <circle cx="0" cy="0" r="38" fill="#2A3442"/>
          <circle cx="0" cy="0" r="24" fill="url(#dishHazard)"/>
          <circle cx="0" cy="0" r="11" fill="#222B36"/>
        </g>
      </g>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=True)


# ===========================================================================
# 7. portrait_dale.png (1024x1024 RGB -> 256x256 POT opaque comms portrait matching KANE/VANCE/HALE!)
# ===========================================================================
def build_portrait_dale() -> Image.Image:
    # Prefer the approved AI-painted graphic-novel master portrait matching VEX/KANE/VANCE/HALE!
    ai_master = OUT_DIR / "portrait_dale_ai_master.png"
    if ai_master.exists():
        return Image.open(ai_master).convert("RGB")
    w, h = 1024, 1024
    svg = f"""
    <svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 1024 1024">
      <defs>
        <!-- Gritty painted canvas & skin tooth -->
        <filter id="paintGrain">
          <feTurbulence type="fractalNoise" baseFrequency="0.062" numOctaves="4" seed="71"/>
          <feColorMatrix type="matrix" values="0 0 0 0 0.80  0 0 0 0 0.74  0 0 0 0 0.66  0 0 0 0.08 0"/>
        </filter>
        <filter id="bgBlur"><feGaussianBlur stdDeviation="12"/></filter>
        <filter id="softGlow" x="-40%" y="-40%" width="180%" height="180%">
          <feGaussianBlur stdDeviation="16" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="goggleBloom" x="-40%" y="-40%" width="180%" height="180%">
          <feGaussianBlur stdDeviation="11" result="b"/>
          <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
        </filter>
        <filter id="rimBlur" x="-30%" y="-30%" width="160%" height="160%">
          <feGaussianBlur stdDeviation="6"/>
        </filter>

        <!-- Deep Cinematic Radio Bunker Backdrop (matching Kane/Vance dark moody #080C14 floor!) -->
        <radialGradient id="cabinBg" cx="48%" cy="46%" r="72%">
          <stop offset="0%" stop-color="#1C2E34"/>
          <stop offset="46%" stop-color="#0F1722"/>
          <stop offset="100%" stop-color="#070A11"/>
        </radialGradient>
        <!-- Gritty Weathered Desert Skin (warm sculpted ochre-sienna + deep shadow planes like Kane!) -->
        <linearGradient id="pSkinKey" x1="0.08" y1="0.08" x2="0.92" y2="0.95">
          <stop offset="0%" stop-color="#9C6A4A"/>
          <stop offset="30%" stop-color="#D49266"/>
          <stop offset="62%" stop-color="#F0B482"/>
          <stop offset="86%" stop-color="#B86B42"/>
          <stop offset="100%" stop-color="#6A3822"/>
        </linearGradient>
        <linearGradient id="pSkinDeep" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#8A4F34"/>
          <stop offset="55%" stop-color="#583020"/>
          <stop offset="100%" stop-color="#2D1812"/>
        </linearGradient>
        <!-- Crumpled Reynolds Aluminum Foil (high-contrast real metallic reflections!) -->
        <linearGradient id="foilFaceA" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#E4FFF0"/>
          <stop offset="38%" stop-color="#A8C4CE"/>
          <stop offset="100%" stop-color="#3C5262"/>
        </linearGradient>
        <linearGradient id="foilFaceB" x1="0.1" y1="0" x2="0.9" y2="1">
          <stop offset="0%" stop-color="#FFFFFF"/>
          <stop offset="34%" stop-color="#CEDBE6"/>
          <stop offset="76%" stop-color="#6A7C90"/>
          <stop offset="100%" stop-color="#2B3544"/>
        </linearGradient>
        <linearGradient id="foilFaceC" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#FFD898"/>
          <stop offset="32%" stop-color="#9A8E84"/>
          <stop offset="74%" stop-color="#444C5C"/>
          <stop offset="100%" stop-color="#1E2430"/>
        </linearGradient>
        <!-- Scratched Gunmetal & Translucent Phosphor-Lime Goggles -->
        <linearGradient id="pMetalDark" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#748496"/>
          <stop offset="42%" stop-color="#364250"/>
          <stop offset="82%" stop-color="#1C232E"/>
          <stop offset="100%" stop-color="#0E1218"/>
        </linearGradient>
        <radialGradient id="pLensGlow" cx="42%" cy="38%" r="62%">
          <stop offset="0%" stop-color="#D8FFE8" stop-opacity="0.72"/>
          <stop offset="44%" stop-color="#32F588" stop-opacity="0.58"/>
          <stop offset="82%" stop-color="#128E4C" stop-opacity="0.78"/>
          <stop offset="100%" stop-color="#083820" stop-opacity="0.92"/>
        </radialGradient>
        <!-- Weathered Safety-Orange Utility Vest & Tactical Flannel -->
        <linearGradient id="pVest" x1="0.05" y1="0.05" x2="0.95" y2="0.95">
          <stop offset="0%" stop-color="#F29434"/>
          <stop offset="34%" stop-color="#CA5612"/>
          <stop offset="74%" stop-color="#86300C"/>
          <stop offset="100%" stop-color="#3D1608"/>
        </linearGradient>
        <linearGradient id="pVestRight" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#E47E26"/>
          <stop offset="48%" stop-color="#983A0E"/>
          <stop offset="100%" stop-color="#44180A"/>
        </linearGradient>
        <linearGradient id="pFlannel" x1="0" y1="0" x2="1" y2="1">
          <stop offset="0%" stop-color="#4D5A6A"/>
          <stop offset="52%" stop-color="#29323E"/>
          <stop offset="100%" stop-color="#131820"/>
        </linearGradient>
      </defs>

      <!-- 1. DARK MOODY RADIO BUNKER BACKDROP (cinematic Kane/Vance depth-of-field bokeh!) -->
      <rect width="1024" height="1024" fill="url(#cabinBg)"/>
      <g filter="url(#bgBlur)">
        <!-- Left blurred CRT radar/oscilloscope monitor bank -->
        <rect x="18" y="340" width="286" height="230" rx="16" fill="#122428"/>
        <rect x="38" y="362" width="246" height="184" rx="10" fill="#104430"/>
        <path d="M 48,456 C 84,388 118,520 158,446 C 198,374 234,514 274,452"
              fill="none" stroke="#39FF88" stroke-width="12" opacity="0.88"/>
        <rect x="42" y="250" width="220" height="64" rx="8" fill="#18222E"/>
        <circle cx="80" cy="282" r="14" fill="#39FF88" opacity="0.7"/>
        <circle cx="130" cy="282" r="14" fill="#FF9830" opacity="0.7"/>
        <!-- Right blurred warm amber radio tuner rack & vacuum tubes -->
        <rect x="742" y="352" width="268" height="270" rx="16" fill="#221914"/>
        <rect x="768" y="380" width="218" height="72" rx="8" fill="#9E561A"/>
        <rect x="786" y="396" width="182" height="36" rx="5" fill="#FFBE56"/>
        <circle cx="818" cy="524" r="32" fill="#E68428" opacity="0.72"/>
        <circle cx="916" cy="524" r="32" fill="#FF9E38" opacity="0.62"/>
        <!-- Overhead cables & bunkhouse beams -->
        <rect x="0" y="0" width="1024" height="92" fill="#0A1018"/>
        <path d="M 70,84 C 150,240 240,210 310,84" fill="none" stroke="#182230" stroke-width="16"/>
        <path d="M 710,84 C 800,230 910,220 980,84" fill="none" stroke="#1A2028" stroke-width="14"/>
      </g>
      <!-- Subtle atmospheric dual backlight behind silhouette -->
      <ellipse cx="220" cy="520" rx="220" ry="260" fill="#39FF88" opacity="0.11" filter="url(#softGlow)"/>
      <ellipse cx="830" cy="510" rx="200" ry="250" fill="#FF9A2E" opacity="0.13" filter="url(#softGlow)"/>

      <!-- 2. DYNAMIC 3/4-RIGHT SHOULDERS, TACTICAL FLANNEL COLLAR & WEATHERED SAFETY VEST -->
      <g>
        <!-- Dark comic-arcade silhouette anchor under shoulders -->
        <path d="M 38,1024 C 66,808 194,724 356,704 L 642,718 C 786,746 894,826 936,1024 Z" fill="#10151E"/>
        <!-- Left foreground & right receded dusty flannel shoulders -->
        <path d="M 52,1024 C 78,818 202,734 362,714 L 638,728 C 776,756 882,832 922,1024 Z" fill="url(#pFlannel)"/>
        <!-- Subtle flannel shadow folds -->
        <path d="M 118,864 L 284,812 L 260,1024 L 84,1024 Z" fill="#1A222C" opacity="0.52"/>
        <path d="M 672,804 L 836,862 L 882,1024 L 664,1024 Z" fill="#151C26" opacity="0.58"/>

        <!-- Heavy Weathered High-Vis Safety-Orange Utility Vest (Asymmetric 3/4 right perspective!) -->
        <!-- Left (nearer, broader) vest chest panel -->
        <path d="M 122,1024 C 142,838 228,742 364,716 L 456,758 L 496,1024 Z" fill="url(#pVest)"/>
        <!-- Creased fabric folds & dark pocket seam shadows -->
        <path d="M 184,798 C 254,826 352,824 446,796 L 454,844 C 350,868 248,870 174,846 Z" fill="#521C08" opacity="0.48"/>
        <polygon points="168,856 446,826 456,874 156,906" fill="#E8BE4A" opacity="0.86"/>
        <polygon points="168,856 446,826 448,838 164,868" fill="#FFF2B2" opacity="0.48"/>
        <!-- Stitched tactical radio chest pocket + clipped walkie mic cord -->
        <path d="M 196,914 L 392,896 L 404,1004 L 188,1016 Z" fill="#5E2008"/>
        <path d="M 204,922 L 384,906 L 392,996 L 196,1006 Z" fill="#9E3A0E"/>
        <path d="M 204,922 L 384,906 L 386,936 L 202,952 Z" fill="#D86418"/>
        <rect x="278" y="936" width="38" height="22" rx="4" fill="#2A323E"/>
        <path d="M 122,1024 C 142,838 228,742 364,716 L 456,758 L 496,1024" fill="none" stroke="#181214" stroke-width="7"/>

        <!-- Right (far, foreshortened) vest panel -->
        <path d="M 852,1024 C 830,852 754,764 636,728 L 598,772 L 604,1024 Z" fill="url(#pVestRight)"/>
        <polygon points="604,832 802,866 814,912 604,880" fill="#CCA03A" opacity="0.78"/>
        <path d="M 636,728 L 598,772 L 604,1024" fill="none" stroke="#181214" stroke-width="7"/>

        <!-- High Sculpted Turned-Up Dark Collar (exact gritty armor-collar framing like Kane!) -->
        <path d="M 276,726 C 314,686 378,686 432,732 L 542,876 L 620,828 L 656,718 C 696,724 720,746 720,782 L 636,894 L 528,948 L 368,856 Z"
              fill="#1E2530" stroke="#0E1218" stroke-width="6"/>
        <path d="M 294,724 C 330,698 378,700 422,740 L 518,864 L 400,824 Z" fill="#3D4B5C" opacity="0.65"/>
        <!-- Collar brass lapel rivet / pirate lightning pin -->
        <polygon points="366,766 392,756 382,780 402,776 368,808 378,784 358,788" fill="#39FF88"/>

        <!-- Crisp Dual Rim Lighting Carving Shoulders off Dark Cabin -->
        <path d="M 66,1018 C 92,832 200,746 348,718" fill="none" stroke="#4EFF98" stroke-width="8" opacity="0.82" stroke-linecap="round"/>
        <path d="M 656,734 C 776,764 872,838 914,1018" fill="none" stroke="#FFB64A" stroke-width="8" opacity="0.86" stroke-linecap="round"/>
      </g>

      <!-- 3. NECK & RUGGED 3/4-RIGHT SCULPTED HEAD OF RADIO DALE (Matching Kane/Vance anatomy!) -->
      <g>
        <!-- Rugged Weathered Neck with Sternocleidomastoid Sinews -->
        <path d="M 382,642 L 602,654 L 622,824 C 562,882 472,876 388,798 Z" fill="url(#pSkinDeep)"/>
        <path d="M 468,690 L 578,694 L 594,824 C 546,856 492,842 456,796 Z" fill="url(#pSkinKey)" opacity="0.72"/>
        <!-- Deep sculptural neck sinew & cast jaw shadow -->
        <path d="M 392,664 C 464,742 574,752 622,704 L 614,768 C 542,800 444,778 386,718 Z" fill="#2A1410" opacity="0.74"/>
        <path d="M 454,748 L 512,846" stroke="#3D1E14" stroke-width="9" opacity="0.58" stroke-linecap="round"/>

        <!-- Wild Swept Graying Hair Locks & Sideburns (Individual shaded strands like Kane!) -->
        <path d="M 326,418 C 242,418 228,494 278,526 C 236,554 252,616 324,616 L 360,572 Z" fill="#645D54" stroke="#1A1818" stroke-width="5"/>
        <path d="M 318,434 C 266,442 254,488 294,514 C 266,544 276,584 326,586 Z" fill="#9E9484" opacity="0.65"/>
        <path d="M 272,462 L 320,454 M 262,502 L 312,494 M 266,562 L 322,554" stroke="#36322E" stroke-width="5" stroke-linecap="round"/>
        <!-- Far-right temple hair tuft peeking behind goggles -->
        <path d="M 702,420 C 756,422 768,476 734,512 L 692,496 Z" fill="#4C4640" stroke="#181618" stroke-width="4"/>

        <!-- Sculpted Left Ear (3/4 right view — prominent ear on left catching green CRT rim!) -->
        <path d="M 340,486 C 296,488 288,588 338,614 C 362,618 378,588 372,538 Z" fill="url(#pSkinKey)" stroke="#241612" stroke-width="5"/>
        <path d="M 342,508 C 314,518 314,574 344,592" fill="none" stroke="#6E3A24" stroke-width="10" stroke-linecap="round"/>
        <path d="M 328,536 C 322,552 326,570 342,576" fill="none" stroke="#3B1D14" stroke-width="7" stroke-linecap="round"/>
        <path d="M 312,496 C 296,528 302,578 326,604" fill="none" stroke="#4EFF98" stroke-width="5" opacity="0.82" stroke-linecap="round"/>

        <!-- MAIN ANGULAR 3/4-RIGHT HEAD CONTOUR (Strong cheekbone, prominent chin toward x=615!) -->
        <path d="M 346,386 C 368,308 634,306 692,384 C 722,424 726,488 730,544 C 734,588 724,638 698,684 C 668,738 614,768 548,764 C 454,758 374,696 350,596 Z"
              fill="url(#pSkinKey)" stroke="#1C1414" stroke-width="6"/>

        <!-- Gritty Volumetric Facial Shading Planes (exact sculpted comic-painterly anatomy!) -->
        <!-- Left cheek & temple shadow plane -->
        <path d="M 354,518 C 384,562 436,612 486,646 L 456,722 C 392,684 358,616 352,552 Z" fill="#5A2E1E" opacity="0.46"/>
        <!-- Sunlit amber right cheekbone highlight -->
        <path d="M 594,494 C 662,494 714,522 722,566 C 708,598 652,606 594,584 Z" fill="#FFD29E" opacity="0.54"/>
        <!-- Phosphor-lime goggle light bounce onto upper cheekbones & nose bridge! -->
        <ellipse cx="484" cy="544" rx="76" ry="32" fill="#39FF88" opacity="0.22" filter="url(#rimBlur)"/>
        <ellipse cx="668" cy="536" rx="52" ry="26" fill="#39FF88" opacity="0.20" filter="url(#rimBlur)"/>

        <!-- Deep Weathered Laugh Folds, Cheekbone Creases & Furrowed Forehead Lines -->
        <path d="M 432,572 C 454,598 468,638 464,678" fill="none" stroke="#5E301E" stroke-width="7" stroke-linecap="round"/>
        <path d="M 678,568 C 696,594 696,626 680,656" fill="none" stroke="#5E301E" stroke-width="6" stroke-linecap="round"/>
        <path d="M 398,554 C 424,566 446,574 470,574" fill="none" stroke="#6E3A24" stroke-width="5" opacity="0.72" stroke-linecap="round"/>

        <!-- Scruffy Salt-and-Pepper Desert Stubble Beard & Jaw Shadow -->
        <path d="M 366,576 C 406,626 488,654 584,650 C 656,648 704,616 722,584 C 718,668 656,764 548,762 C 440,760 370,676 366,576 Z"
              fill="#35343C" opacity="0.56"/>
        <!-- Gritty bristle hatching along jaw & chin -->
        <g stroke="#B8BCC4" stroke-width="3.5" opacity="0.48" stroke-linecap="round">
          <line x1="428" y1="684" x2="438" y2="698"/>
          <line x1="454" y1="704" x2="466" y2="716"/>
          <line x1="486" y1="720" x2="500" y2="730"/>
          <line x1="524" y1="732" x2="540" y2="738"/>
          <line x1="566" y1="734" x2="582" y2="736"/>
          <line x1="608" y1="726" x2="622" y2="722"/>
          <line x1="646" y1="708" x2="658" y2="700"/>
          <line x1="678" y1="682" x2="688" y2="670"/>
        </g>

        <!-- Prominent Bony 3/4-Right Desert Nose with Crisp Shadow Underside -->
        <path d="M 594,474 L 664,552 C 674,568 660,590 626,594 L 568,588 C 556,570 568,536 594,474 Z" fill="#DA9466"/>
        <path d="M 602,484 L 656,554 C 660,564 646,574 624,572 L 596,542 Z" fill="#FFDCAC" opacity="0.68"/>
        <path d="M 566,574 C 586,594 634,598 658,582 C 638,604 584,606 566,574 Z" fill="#522618" opacity="0.86"/>
        <ellipse cx="598" cy="582" rx="14" ry="7" fill="#32140E" opacity="0.78"/>

        <!-- WILD MANIC GRIN (Asymmetric 3/4 right, sculpted lips & gleaming teeth!) -->
        <path d="M 482,626 C 546,640 634,634 684,608 C 680,672 632,710 562,708 C 504,706 476,672 482,626 Z"
              fill="#2C0E12" stroke="#1E0C0E" stroke-width="4"/>
        <!-- Upper gleaming clenched grin teeth -->
        <path d="M 492,632 C 550,644 628,638 674,616 L 664,654 C 618,668 544,670 496,656 Z" fill="#F8F0DF"/>
        <path d="M 492,632 C 550,644 628,638 674,616 L 672,626 C 626,646 548,652 494,640 Z" fill="#C4B09A" opacity="0.52"/>
        <path d="M 538,642 L 536,662 M 580,644 L 580,664 M 622,638 L 624,658 M 652,628 L 654,648" stroke="#9A846E" stroke-width="3" opacity="0.62"/>
        <!-- Lower teeth edge & warm shaded lower lip -->
        <path d="M 514,686 C 558,698 614,694 648,674 C 622,704 554,710 514,686 Z" fill="#B84440"/>
        <path d="M 508,712 C 560,728 622,722 666,692" fill="none" stroke="#E4A276" stroke-width="8" opacity="0.62" stroke-linecap="round"/>

        <!-- Dramatic Facial Rim Highlights (Phosphor-Lime Left / Warm Amber Right Profile!) -->
        <path d="M 358,504 C 362,588 396,662 454,716" fill="none" stroke="#4EFF98" stroke-width="6" opacity="0.76" stroke-linecap="round"/>
        <path d="M 712,442 C 734,512 728,602 688,674" fill="none" stroke="#FFC058" stroke-width="7" opacity="0.86" stroke-linecap="round"/>
      </g>

      <!-- 4. HEAVY SCRATCHED GUNMETAL OSCILLOSCOPE GOGGLES (3/4 RIGHT ASYMMETRY + READABLE EYES!) -->
      <g>
        <!-- Rugged riveted strap wrapping cranium -->
        <path d="M 326,442 C 446,418 620,418 726,440 L 728,506 C 618,500 444,504 328,510 Z" fill="url(#pMetalDark)" stroke="#0E1218" stroke-width="5"/>
        <!-- Expressive bushy graying eyebrows arched excitedly ABOVE the goggle rims -->
        <path d="M 426,396 C 464,376 520,382 558,402" fill="none" stroke="#5A5248" stroke-width="20" stroke-linecap="round"/>
        <path d="M 432,394 C 468,378 518,384 552,400" fill="none" stroke="#9C9282" stroke-width="7" stroke-linecap="round"/>
        <path d="M 618,402 C 656,382 698,386 720,406" fill="none" stroke="#524A42" stroke-width="18" stroke-linecap="round"/>

        <!-- Near Left Goggle Cylinder (3/4 perspective: bigger, angled) -->
        <g transform="translate(502, 474)">
          <ellipse cx="-6" cy="4" rx="92" ry="86" fill="#0E1218"/>
          <ellipse cx="0" cy="0" rx="88" ry="82" fill="url(#pMetalDark)" stroke="#141A22" stroke-width="5"/>
          <ellipse cx="-8" cy="-8" rx="76" ry="70" fill="#647488" opacity="0.34"/>
          <!-- Recessed dark socket + intense manic wide-open eye clearly readable! -->
          <ellipse cx="4" cy="2" rx="68" ry="64" fill="#0B1E18"/>
          <ellipse cx="8" cy="4" rx="46" ry="34" fill="#DFF2E4"/>
          <circle cx="20" cy="4" r="20" fill="#22684C"/>
          <circle cx="22" cy="4" r="10" fill="#07120E"/>
          <circle cx="14" cy="-4" r="6" fill="#FFFFFF"/>
          <!-- Translucent Glowing Phosphor-Lime Lens + Crisp Oscilloscope Reflection -->
          <ellipse cx="4" cy="2" rx="68" ry="64" fill="url(#pLensGlow)" filter="url(#goggleBloom)"/>
          <path d="M -46,12 L -18,12 L -6,-14 L 12,24 L 26,2 L 50,2" fill="none" stroke="#D8FFE8" stroke-width="3.8" opacity="0.58"/>
          <ellipse cx="-20" cy="-28" rx="22" ry="11" transform="rotate(-26 -20 -28)" fill="#FFFFFF" opacity="0.82"/>
          <ellipse cx="4" cy="2" rx="70" ry="66" fill="none" stroke="#8FA4B8" stroke-width="4.5" opacity="0.62"/>
        </g>

        <!-- Far Right Goggle Cylinder (3/4 foreshortened narrow ellipse!) -->
        <g transform="translate(674, 468)">
          <ellipse cx="0" cy="0" rx="66" ry="78" fill="url(#pMetalDark)" stroke="#141A22" stroke-width="5"/>
          <ellipse cx="4" cy="2" rx="50" ry="60" fill="#0B1E18"/>
          <ellipse cx="10" cy="4" rx="34" ry="30" fill="#DFF2E4"/>
          <circle cx="18" cy="4" r="17" fill="#22684C"/>
          <circle cx="20" cy="4" r="9" fill="#07120E"/>
          <circle cx="13" cy="-4" r="5" fill="#FFFFFF"/>
          <ellipse cx="4" cy="2" rx="50" ry="60" fill="url(#pLensGlow)" filter="url(#goggleBloom)"/>
          <ellipse cx="-10" cy="-26" rx="15" ry="9" transform="rotate(-18 -10 -26)" fill="#FFFFFF" opacity="0.80"/>
          <ellipse cx="4" cy="2" rx="52" ry="62" fill="none" stroke="#FFC868" stroke-width="4" opacity="0.62"/>
        </g>

        <!-- Heavy bolted nose bridge clamp -->
        <rect x="572" y="452" width="44" height="34" rx="8" fill="#323C4B" stroke="#12161E" stroke-width="4"/>
        <circle cx="594" cy="469" r="7" fill="#9AAABB"/>
      </g>

      <!-- 5. REAL HAND-CRUMPLED REYNOLDS TIN-FOIL PYRAMID HAT (Asymmetric multi-faceted metallic foil!) -->
      <g>
        <!-- Crooked Hand-Twisted Copper Coat-Hanger Antenna + Glowing Amber Beacon Tip -->
        <path d="M 488,130 C 462,92 522,82 486,52 C 466,36 512,24 522,42"
              fill="none" stroke="#E08C42" stroke-width="10" stroke-linecap="round"/>
        <circle cx="522" cy="42" r="18" fill="#FFA42C" filter="url(#softGlow)"/>
        <circle cx="518" cy="38" r="7" fill="#FFF8D2"/>

        <!-- Hand-crumpled irregular aluminum pyramid body with dark metallic crease anchor -->
        <polygon points="488,120 356,244 252,374 374,404 596,400 744,368 656,248"
                 fill="#202834" stroke="#10151E" stroke-width="6" stroke-linejoin="round"/>
        <!-- Sculpted High-Contrast Crumpled Metallic Planes -->
        <polygon points="488,124 362,248 456,262" fill="url(#foilFaceA)"/>
        <polygon points="362,248 258,370 392,390 456,262" fill="url(#foilFaceA)"/>
        <polygon points="488,124 456,262 562,250" fill="url(#foilFaceB)"/>
        <polygon points="456,262 392,390 544,394 562,250" fill="url(#foilFaceB)"/>
        <polygon points="488,124 562,250 652,252" fill="url(#foilFaceC)"/>
        <polygon points="562,250 544,394 738,366 652,252" fill="url(#foilFaceC)"/>
        <!-- Sharp Metallic Origami Crinkle Valleys & Mirror Highlights -->
        <polygon points="488,124 422,208 456,262" fill="#FFFFFF" opacity="0.65"/>
        <polygon points="362,248 418,312 392,390 326,356" fill="#2A3A48" opacity="0.54"/>
        <polygon points="456,262 522,318 468,392 426,348" fill="#E8F4FF" opacity="0.46"/>
        <polygon points="562,250 624,312 544,394 554,320" fill="#242C3A" opacity="0.62"/>
        <polygon points="652,252 738,366 648,342 612,286" fill="#FFBE56" opacity="0.34"/>
        <polygon points="318,312 372,340 318,378 260,368" fill="#4EFF98" opacity="0.26"/>

        <!-- Uneven Hand-Folded Double-Ply Aluminum Foil Brim Cuff -->
        <path d="M 248,368 C 344,394 426,412 524,408 C 618,404 688,386 748,362 C 742,400 668,424 532,428 C 392,432 292,412 248,368 Z"
              fill="url(#foilFaceB)" stroke="#141A24" stroke-width="5"/>
        <path d="M 264,378 C 386,416 616,414 732,374" fill="none" stroke="#FFFFFF" stroke-width="5" opacity="0.72" stroke-linecap="round"/>
        <!-- Razor Dual Rim Speculars along crumpled silhouette -->
        <path d="M 488,124 L 362,248 L 258,370" fill="none" stroke="#5BFF9E" stroke-width="6" opacity="0.82" stroke-linecap="round"/>
        <path d="M 488,124 L 652,252 L 738,366" fill="none" stroke="#FFC864" stroke-width="6" opacity="0.84" stroke-linecap="round"/>
      </g>

      <!-- 6. RUGGED CB HEADSET & COILED GOOSENECK BOOM MIC NEAR JAW -->
      <g>
        <rect x="296" y="510" width="48" height="92" rx="14" fill="url(#pMetalDark)" stroke="#0E1218" stroke-width="5"/>
        <circle cx="320" cy="542" r="9" fill="#39FF88"/>
        <path d="M 320,592 C 336,698 424,734 522,714" fill="none" stroke="#161C24" stroke-width="22" stroke-linecap="round"/>
        <path d="M 320,592 C 336,698 424,734 522,714" fill="none" stroke="#6E7E90" stroke-width="7" stroke-dasharray="9 9" stroke-linecap="round"/>
        <ellipse cx="538" cy="708" rx="34" ry="22" transform="rotate(-12 538 708)" fill="#181F28" stroke="#0C1016" stroke-width="4"/>
        <ellipse cx="532" cy="702" rx="18" ry="8" transform="rotate(-12 532 702)" fill="#4C5866" opacity="0.65"/>
        <circle cx="514" cy="712" r="6" fill="#39FF88" filter="url(#softGlow)"/>
      </g>

      <!-- Subtle painterly canvas tooth pass -->
      <rect width="1024" height="1024" filter="url(#paintGrain)"/>
    </svg>
    """
    return render_svg_via_edge(svg, w, h, transparent=False)


# ===========================================================================
# DISPATCH & CLI
# ===========================================================================
BUILDERS = [
    ("npc_dale_walk1", "npc_dale_walk1.png", build_npc_dale_walk1, "Stride A facing RIGHT, feet locked y=118"),
    ("npc_dale_walk2", "npc_dale_walk2.png", build_npc_dale_walk2, "Stride B waving bullhorn HIGH, feet locked y=118"),
    ("npc_dale_flail", "npc_dale_flail.png", build_npc_dale_flail, "Airborne comic flail centered (64,64)"),
    ("bldg_radio_shack", "bldg_radio_shack.png", build_bldg_radio_shack, "Intact Paranoia Radio Shack, base y=242, hub (256,56)"),
    ("bldg_radio_shack_ruin", "bldg_radio_shack_ruin.png", build_bldg_radio_shack_ruin, "Collapsed scorched ruin, base y=242 (0px jump)"),
    ("bldg_radio_dish", "bldg_radio_dish.png", build_bldg_radio_dish, "Rotating parabolic dish hub (128,128), >=26px margin"),
    ("portrait_dale", "portrait_dale.png", build_portrait_dale, "Radio Dale 51.9 painted comms portrait"),
]


def main() -> int:
    parser = argparse.ArgumentParser(description="Produce all 7 Grabatron: REBORN v5 Radio Dale & Shack 4x Skia PNGs")
    parser.add_argument("--only", nargs="*", default=None, help="Produce only specific asset keys")
    args = parser.parse_args()

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    wanted = set(args.only) if args.only else None

    t0 = time.perf_counter()
    produced: List[str] = []
    for idx, (key, filename, fn, desc) in enumerate(BUILDERS, start=1):
        if wanted is not None and key not in wanted:
            continue
        print(f"  [{idx}/7] Crafting {filename} ({desc})...")
        im = fn()
        im.save(OUT_DIR / filename)
        produced.append(key)

    dt = time.perf_counter() - t0
    print(f"\nProduced {len(produced)} v5 Radio Dale source PNGs in {dt:.2f}s -> {OUT_DIR}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
