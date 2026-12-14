# Grabatron: Reborn · Dead Air

Ветка разработки **reborn/dead-air**. Клешня ловит радиосигналы, Дейла можно взять в экипаж, а цели кампании зависят от того, что вы подняли, куда донесли и как бросили.

**[Как пройти Dead Air и проверить изменения](docs/DEAD_AIR.md)** · [Проверки на JVM](qa/headless/README.md) · [Симуляция интерфейса](qa/frames_dead_air/README.md)

```sh
python3 qa/headless/run.py
```

APK этой ветки пока не собран. Ниже сохранено описание **предыдущего релиза v9.1**. Его APK, скриншоты, баланс и протокол испытаний относятся к прежней версии.

---

## Архив релиза v9.1

Полная сюжетная, балансная, графическая и системная переработка классической аркады **Grabatron** для Android (ориентир — современные устройства с широкими OLED-дисплеями и Android 17, включая Pixel 10 Pro, с полной поддержкой тач-управления и геймпада).

> **Скачать готовую сборку:** [**GitHub Release `v9.1` — `Grabatron_Reborn_v9_1.apk`**](https://github.com/kazaeza/grabatron-reborn/releases/tag/v9.1) (`40.42 MB`, SHA-256 `451AD0F8FE0974D33D3804401BE068306A940421048CC92D14C4EBDD625E3FF0`)

---

## Визуальное превью

| Защитный барьер `THROW/ULT 3X`, HUD и HUD-радар | `Talonator` `Gravity Well`, сбиваемый `Fighter Jet` |
| :---: | :---: |
| ![HUD & Barriers](qa/frames_v9/QA_SCENE_V9_HUD_BARRIERS.png) | ![Flight & Gravity Well](qa/frames_v9/QA_SCENE_SOLARIS6_HANGAR_FLIGHT.png) |

| Карта кампании, секторов и секретов (`v9`) | 3D-лист корабля №6 `SOLARIS-0` (`Solar Scarab`) |
| :---: | :---: |
| ![World Map](design/REVISION_V9/world_map_v9.png) | ![SOLARIS-0 Sheet](design/BOARD_REBORN_V8_SHIP6.png) |

![3D Bosses & NPC Sheets](design/BOARD_REBORN_V7_3D_SHEETS.png)

---

## Что сделано в `Grabatron: Reborn` (`v1 -> v9.1`)

### 1. Сюжетная кампания на 6 глав + 5 уровней мастерства (`Apex I–V`)
- **22 этапа** (`STAGE 1A..6C` + стычки у ворот `2A / 3A / 4A`) и **5 сюжетных твистов** (`TWIST Ch.2..Ch.6`).
- **4 многофазных 3D-босса** со своими миньонами, телеграфированными атаками и рематчами (`1x/run` внутри кампании):
  - **`VALKYRIE-07`** (Ch.2)
  - **`PROJECT ICARUS`** (Ch.3)
  - **`NIGHTSHADE-9`** (Ch.4)
  - **`ARCHON-ZERO`** (Ch.6)
- **Неигровой союзник `Radio Dale 51.9 FM`**: разрушаемая радиостанция, пиратский глушитель (`Pirate Jammer`: замедление ракет ×0.82 и −18% ПВО / +10% кристаллов), озвученная сюжетная ветка через [CommsDialogUI.java](src/campaign/com/fgol/reborn/CommsDialogUI.java).

### 2. Наполненный контент `v9 / v9.1` без пустого гринда (~3.7ч Typical)
- **12 Side Ops (`OP 1.1..6.2`)** в изолированной подсистеме [RebornOps.java](src/campaign/com/fgol/reborn/RebornOps.java):
  - `OP 1.1 ROADBLOCK BOWLING` (бросками тарань препятствия или сбей вертолёт с размаха), `OP 1.2 SIPHON SABOTAGE`, `OP 2.1 CANYON RUNNER` (3-вратный блиц на время), `OP 2.2 HVT RED-1`, `OP 3.1 HOT EXTRACTION` (эвакуация с перехватом и бонусом за преследователей), `OP 3.2 RELAY HOLD`, `OP 4.1 IRON CONSPIRACY`, `OP 4.2 ORBITAL ARRAY SMASH`, `OP 5.1 VAULT JAILBREAK`, `OP 5.2 CORE OVERLOAD`, `OP 6.1 SKY CATAPULT`, `OP 6.2 AERIAL ACE HUNT`.
- **4 подземных секрета (`SEC 1..4`)**, честно закрытых тирами клешни / модулями / разрушением препятствий (без dwell-обходов).
- **15 Blueprint Fragments** (по 3 на корабль T2–T6 -> постоянная скидка `-25%`, перемножаемая с Trade-In до общего капа `-48%`) и **6 постоянных реликвий (`RELIC 0..5`)**.
- Подробный расчёт баланса и таймлайн-симуляция — в [`design/V9_CONTENT_SPEC.md`](design/V9_CONTENT_SPEC.md) и [`design/REVISION_V9/sim_progression_v9b.py`](design/REVISION_V9/sim_progression_v9b.py) (Typical: `223.2 мин / 3.72 ч`, макс. пауза без события `9.1 мин`).

### 3. Шесть кораблей и переработанный бой
- Линейка корпусов с привязкой к `PWR` и последовательной разблокировкой: `SCOUT (T1)` → `MUSTAX (T2)` → `HORNET (T3)` → `TALONATOR (T4)` → `XENOCLAW (T5)` → **`SOLARIS-0 (T6, Solar Scarab)`**.
- Уникальные модули (`EMP Disrupter`, `Kinetic Pulse`, `Precision Lance`, `Gravity Well`, `Micro-Swarm`, `Singularity Beam`).
- **Пробой барьеров `THROW/ULT 3X`**: позволяет пробить стену при наличии нужного тира корабля, но нехватке `PWR`-апгрейдов (не даёт перепрыгнуть тиры).
- **Сбиваемые `Fighter Jets` (`+65 CR`)**, рельеф-зависимое ПВО (`Flak / Planes`), ребаланс `Gravity Well` (удалены пассивное притяжение к клешне, лишние линии и «усики» эффектов).

### 4. Платформа, графика, звук и UX
- **3 независимых слота сохранения** с атомарным резервированием `.bak` ([PlatformBridge.java](src/platform/com/fgol/game/PlatformBridge.java), `reborn_ops.bin` изолирован от `reborn_campaign.bin`).
- **Кастомный 32-битный RGBA WebP-пайплайн** ([RebornGfx.java](src/gfx/com/fgol/reborn/RebornGfx.java)): 41 ассет (`assets/packed/*.webp`, 1.74 MB) с `pointSampling` UV-инсетом (без чёрных швов между тайлами) и сведением сырых `setBlendMode`.
- **1:1 физика правого стика / тачпада** ([RebornGamepad.java](src/platform/com/fgol/reborn/RebornGamepad.java)) с корректной обработкой смерти, покупки дополнительной жизни и возврата фокуса.
- **Live Pixel 10 Pro (Android 17) QA (`v9.1`)**: увеличен масштаб превью `SOLARIS-0` в ангаре, устранена протечка пещерных световых пилонов на поверхность, увеличено время показа `CommsDialogUI` (`6.8–13.5 с`), сдвинут конфликт с `GRAVITY WELL CAP` и добавлена плавная отрисовка колец.

---

## Структура репозитория

```text
.
├── src/                        # Исходный код на Java (17 классов + HOOKS.md по 5 модулям)
│   ├── bosses/                 # 4 3D-босса, NPC Radio Dale и мост к ванильным врагам
│   ├── campaign/               # Кампания, Story/Comms UI, HUD/радар, 12 Side Ops и секреты
│   ├── gfx/                    # OpenGL/RGBA декодер WebP, 3D-спрайтшиты и RebornUiPanel
│   ├── platform/               # 3 слота сохранения, аудио/экран (API 30+), геймпад 1:1
│   └── ships/                  # Баланс 6 кораблей, Gravity Well, апгрейды, SOLARIS-0
├── tools/
│   └── apply_reborn_hooks.py   # Патчер smali-хуков + сборка d8 / zipalign / apksigner
├── assets/
│   ├── packed/                 # 41 финальный WebP-спрайт (3D-шиты, портреты, UI) + hitbox_bounds.json
│   └── *.py                    # Скрипты генерации, нарезки 3D-листов и упаковки HDPV-атласов
├── design/                     # Лор, сценарий (ASCII), арт-манифест, артборды и эконом. модели
│   └── REVISION_V9/            # 5-линзовый аудит v9, world_map_v9.png и sim_progression_v9b.py
├── tests/                      # 5 автономных JVM-наборов автотестов (v8 + v9/v9.1: 647/647 PASS)
├── qa/                         # Скрипт 11-фазного DEX-аудита, рендер-проверки, Red-Team и Playtest отчёты
│   └── frames_v9/              # Финальные программные рендер-проверки сцен HUD/UI/боссов
└── docs/
    └── CHANGELOG.md            # История изменений v1 → v9.1
```

---

## Ключевые документы

| Раздел | Файл | Содержание |
| :--- | :--- | :--- |
| **Лор и сценарий** | [`design/LORE_BIBLE.md`](design/LORE_BIBLE.md), [`design/STORY_SCRIPT.md`](design/STORY_SCRIPT.md) | Мифология Harvester Armada, Meridian, Radio Dale и 226 внутриигровых реплик |
| **Контент и баланс `v9`** | [`design/V9_CONTENT_SPEC.md`](design/V9_CONTENT_SPEC.md), [`design/REVISION_V9/REVISION_V9_SUMMARY.md`](design/REVISION_V9/REVISION_V9_SUMMARY.md) | 12 Ops, 4 Secrets, 15 Blueprints, 6 Relics, 5 Twists, таблица цен §8 |
| **Экономика v1–v8** | [`design/BALANCE_SPEC.md`](design/BALANCE_SPEC.md), [`design/V5_ECONOMY_COMBAT_OVERHAUL.md`](design/V5_ECONOMY_COMBAT_OVERHAUL.md) | Кривая `PWR`, Trade-In, ребаланс апгрейдов и модулей |
| **Арт и рендер** | [`design/ART_MANIFEST.md`](design/ART_MANIFEST.md), [`design/RENDER_AUDIT.md`](design/RENDER_AUDIT.md) | Контракты 3D-спрайтшитов и OpenGL-гигиена без утечек/чёрных квадратов |
| **QA и Red-Team** | [`qa/REDTEAM_GAMEPLAY.md`](qa/REDTEAM_GAMEPLAY.md), [`qa/REDTEAM_GFX_AUDIO.md`](qa/REDTEAM_GFX_AUDIO.md), [`qa/REDTEAM_INPUT_GAMEPAD.md`](qa/REDTEAM_INPUT_GAMEPAD.md), [`qa/PLAYTEST_PROGRESSION_GATING.md`](qa/PLAYTEST_PROGRESSION_GATING.md) | Отчёты тестировщиков, аудит геймпада, звука, прогрессии и софтлоков |
| **Чейнджлог** | [`docs/CHANGELOG.md`](docs/CHANGELOG.md) | Полная история релизов `v1`–`v9.1` включая живой прогон на Pixel 10 Pro |

---

## Примечание о сборке и тестировании

Репозиторий содержит только оригинальный код, документацию, инструменты и кастомные ассеты проекта **Reborn**. Проприетарные ресурсы оригинальной игры FGOL (исходный APK, `apktool`-дампы, keystores и пользовательские сохранения) намеренно исключены.

Для локальной пересборки или запуска автотестов при наличии локального workspace с `GRABATRON_SCRATCH_DIR` и `ANDROID_HOME`:

```powershell
# Экономическая симуляция v9
python design/REVISION_V9/sim_progression_v9b.py

# Полный 11-фазный статический и DEX-аудит (при наличии собранного APK)
$env:GRABATRON_SCRATCH_DIR = "<путь_к_локальному_scratch>"
$env:ANDROID_HOME = "<путь_к_Android_Sdk>"
python qa/audit_reborn.py --all --apk "<путь_к_Grabatron_Reborn_v9_1.apk>"
```

**Результаты проверок финальной версии `v9.1`:**
- **JVM Test Suites:** `647 PASS / 0 FAIL` ([`V9RebornOpsTest`](tests/V9RebornOpsTest.java) `273/273`, [`V9ShipFixesTest`](tests/V9ShipFixesTest.java) `215/215`, [`V9BossesAndJammerTest`](tests/V9BossesAndJammerTest.java) `74/74`, [`V9CampaignSuite`](tests/V9CampaignSuite.java) `85/85`).
- **`qa/audit_reborn.py --all`:** 11/11 фаз PASS (`0 warn`, `0 fail`, `1442` строковых литерала без нарушений кодировки `BitmapFont`).
- **`apksigner verify` & `zipalign`:** схемы `v2 + v3` и 4-байтовое выравнивание всех 41 WebP подтверждены.
