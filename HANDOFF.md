# HANDOFF — MINI/BMW NBT EVO CarPlay HUD & Android Auto Installer

This document hands the project off to a new maintainer. It explains what the project is,
how it is built, the hard constraints you must respect, what is finished, and what is open.

- **Repo:** `shinjy0720/MINI_Custom_Installer` (branch `main`).
- **Audience:** community tool for BMW/MINI NBT EVO (ID5/ID6) head-unit modding. Free, non-commercial.
- **Owner's car:** the maintainer does **not** own a MINI; features targeting the MINI/NBT EVO are
  tested on a loaner "test car", so anything that needs the car is gated on captures from that car.

---

## 1. What this project is

An **installer app** (Android + desktop/PC + shared Java core) that pushes a set of **payloads**
(plugins/binaries) onto a BMW/MINI head unit over SSH, plus the **build pipelines** (GitHub Actions)
that compile those payloads from source.

Main user-facing features:
- **CarPlay HUD turn-by-turn** on the instrument-cluster / windshield HUD (renderer plugin).
- **Android Auto HUD** (two variants: NBT EVO and EntryNav2/Linux).
- **Gauge collectors** (boost/warmup/engine-codes) read over HSFZ/UDS.
- **ADAS** overlay: speed cameras + speed-limit sign + section control (v1–v3, see §6).
- **HUD layout editor** (in-app drag) + a standalone **browser emulator** (see §7).
- **NBT EVO SSH enable** (documented; clean-room OSS references).

---

## 2. Repository layout

```
installer/            Gradle project (the installer app)
  app/                Android app (MainActivity.java is the whole UI)
  desktop/            Swing desktop app (DesktopMain.java, HudLayoutDialog.java)
  core/               Shared Java (no Android/Swing deps): engines + payload parsers
    .../core/*.java   InstallEngine, HudLayoutEngine, GaugeInstallEngine, AdasDb,
                      AdasCaptureEngine, Ota, HuShell (SSH via jsch), ShellExec, ...
patch/                Python patch scripts applied to the upstream HUD renderer source
plugin-src/           Vendored upstream renderer source (nbtevo-carplay-advanced) for reference
upstream/             Upstream source zips consumed by the build workflows
tools/                Helper scripts + ADAS core + the HUD emulator
  adas/               adas_query.h, build_camera_db.py, test_adas.c, adas-feed.sh, adas-capture.sh
  hud-emulator/       index.html  (the browser HUD emulator; also published as a claude.ai artifact)
  hud-layout.sh       numbered CLI menu: open emulator / build with values / build status
.github/workflows/    All build/release pipelines (see §5)
release-notes/        Per-version notes consumed by the release workflows
server/               (misc server-side helper, if present)
```

> Note: most code comments are in Korean (the maintainer's language). This handoff is in English.
> The HUD renderer itself is the upstream project `nbtevo-carplay-advanced`; we do **not** fork it —
> we apply a **patch chain** (`patch/*.py`) to its source at build time.

---

## 3. Hard constraints (read before touching the renderer)

These are the rules that shape every renderer-side decision:

1. **No QNX SDP.** We cannot build new QNX ARM binaries with the official toolchain. Anything that
   must run on the NBT EVO (QNX) head unit is either (a) built **freestanding** with clang+lld, or
   (b) a **ksh shell script**, or (c) done from the **installer app** over SSH.

2. **Freestanding renderer.** The HUD renderer (`libCarPlayMenu-hud.so`) is compiled:
   ```
   clang -target armv7-none-eabi -march=armv7-a -mfloat-abi=soft -ffreestanding -fPIC -Os \
         -mno-unaligned-access -fno-exceptions -nostdlib
   ```
   It **must not emit** `__aeabi_idiv` / `__aeabi_ldivmod` / soft-float helpers — the HMI rejects the
   plugin otherwise. So: **integer only, no libm, no variable division** (use shift-based division and
   precomputed tables). Verify every renderer change with `nm -u` on the object (see ADAS checks).

3. **HUDTerminal protocol (FBlock 0x82).** The only drawing commands that exist are:
   `kSetVisibility 0x204`, `kSwitchVisibility 0x20E`, `kSetText 0x210`, `kSetLineWidth 0x219`,
   `kSetFillColor 0x21B`, `kAddPolygon 0x21D`, `kRemoveAll 0x220` (+ `ImageGetSize 0xC04`).
   - **Text instances** (road name, distance, unit) are **created and positioned by the BMW nav at
     HMI startup**. We can only `SetText` (content) — **there is NO command to move/resize text.**
     This is a protocol limitation, not a choice. `hud_text_handles` only *selects* which existing
     surface to write to; `tools/hud_probe.sh` finds the handles on a given car.
   - **Picture/plane surface** (handle `0x1F`, a 221×158 plane) accepts `kAddPolygon`, so **anything we
     draw ourselves (arrow, lanes, canvas numbers, divider, ADAS) is freely positioned.**
   - Polygon budget is ~**256 per picture**, shared across all our drawing. More polygons = more MOST
     bus traffic and more contention with the OEM nav (which has priority on 0x82).

4. **Cluster colour palette is fixed and indexed.** `kSetFillColor` takes a palette index, not RGB.
   Measured on an F54 at night: 4 = white, 5 = orange, 3 = grey, 10/0x0A = transparent. **No red** in
   the measured palette; indices differ by cluster model and day/night. So ADAS colours are
   configurable by index (`hud_adas_colour`) and confirmed on the car.

5. **Runtime switches.** HUD layout/behaviour is driven by **switch files** in
   `/var/opt/hmi/data/rw/carplaymenu/` (e.g. `hud_canvas`, `hud_canvas_dist`, `hud_divider`,
   `hud_adas`, ...). The renderer re-reads them every ~2 s, so values can be changed live with **no
   rebuild**. "Build with my values" just means baking a defaults file into the payload (see §7).

---

## 4. The renderer patch chain

`build-hud-release.yml` unpacks the upstream source and applies `patch/*.py` in this order, then
compiles with the upstream `build.sh`:

```
hud_eta → hud_mini → hud_layout → hud_canvas → hud_labels → hud_arrow → hud_divider →
hud_lanes_yield → hud_target → hud_adas        (then CI runs tools/qa/hud-target-test.py on the patched tree)
```

Each patch injects C into `src/hud.h` via unique-anchor string replacement (they fail loudly if an
anchor is missing). Highlights:
- `hud_mini` — MINI drawing box, green recommended lane, bigger lanes, next-turn arrow glyphs.
- `hud_layout` — `hud_zoned` mode: route ETA/remaining and next-turn to **separate cluster surfaces**
  (`hud_eta_handles`, `hud_next_handles`) instead of cramming one street line.
- `hud_canvas` — draw **numbers** (current dist / ETA / remaining / next dist) as rounded-stroke
  polygons at **free positions** (`hud_canvas_dist/eta/rem/next "x y size"`). **Korean road names are
  excluded** (stay as cluster text) — see §8 open item. Glyph set = digits, `.`, `:`, `k`, `m`, arrows.
- `hud_divider` — horizontal split line (`hud_divider "x0 y x1 thickness"`), reserved item 192.
- `hud_lanes_yield` — hide overlapping elements while lanes are shown (`hud_lanes_yield`). Rectangle test (x and y,
  with `hud_box_nudge`), not just the y band.
- `hud_target` — target-layout helpers (§12): `hud_lanes_free` (lanes elsewhere → arrow not shrunk),
  `hud_oem_dist_off` (hide the fixed OEM distance text when the canvas draws it), `hud_glyph_lite` (no stroke-end
  diamonds, ~35 % fewer polygons), `g_canvasEnd` (ADAS continues numbering after the canvas).
- `hud_adas` — the ADAS overlay (§6). Injects `tools/adas/adas_query.h` + a glyph drawer + `adasRing` (circular
  speed-limit sign) + `drawAdas`. Runs **last** so it can reuse canvas primitives. Items: from `g_canvasEnd`, skipping
  190..199, up to 254 (was 200..254 only = 55, overflowed silently). Redraws when the ADAS state changes (`adasHash`).

**Golden rule for any renderer patch:** keep it integer-only and re-run the freestanding compile +
`nm` scan for `__aeabi_*`/`__div*`/`fmod`/float helpers. The ADAS build steps show the exact check.

---

## 5. Build & release (GitHub Actions)

All builds are `workflow_dispatch` (manual). Key ones:
- `build-hud-release.yml` — **CarPlay HUD** payload. Inputs: `version`, `upstream_zip`, `mini_menu`,
  `korean`, `debug_caps`, **`layout_values`** (emulator output baked as `carplaymenu-defaults`).
  Also bundles `cameras.bin` (ADAS DB; demo by default).
- `nbt-aahud-release.yml` / `aahud-release.yml` — Android Auto HUD payloads (NBT EVO / EntryNav2).
- `cphud-release.yml`, `payload.yml`, `repack-*.yml` — other payloads.
- `installer-apk.yml` / `installer-exe.yml` — build the **app** (Android APK / desktop EXE).
- `adas-db-release.yml` — build `cameras.bin` from a data.go.kr CSV, publish as the `adas-db` release.

The installer app downloads these release assets (`Ota.java`), verifies SHA-256, and pushes them to
the unit. The on-unit install scripts are in each payload; `InstallEngine` (CarPlay HUD) also pushes
`cameras.bin` and applies `carplaymenu-defaults` after install.

**To build with emulator values without touching CI by hand:** `tools/hud-layout.sh` (needs `gh`
CLI): menu → open emulator → "build with my values" (`gh workflow run build-hud-release.yml -f
layout_values=...`) → check status.

---

## 6. ADAS (speed cameras + speed limit + section control)

Architecture is **renderer-integrated + shell feed** (because no QNX SDP for a collector daemon):

- `tools/adas/adas_query.h` — freestanding, integer-only query core shared by the renderer and the
  host test. Korea flat-earth approximation (lat 1.1132 m, lon 0.9007 m per 1e-5°), integer sin/cos
  table, shift division, bit isqrt, dot-product cone + bearing filter. **No div/float helpers.**
- `tools/adas/build_camera_db.py` — data.go.kr "전국무인교통단속카메라표준데이터" CSV → `cameras.bin`
  (64-byte header `ACDB` + grid spatial index + 16-byte camera records). `--demo` builds a tiny
  Seoul test DB; the real CSV goes via `--csv`.
- `tools/adas/test_adas.c` — host cross-check (passes).
- `patch/hud_adas.py` — renderer draw: circular speed-limit sign (`adasRing`), overspeed = same sign
  thicker + warning colour (merged current-limit + overspeed), camera icon + distance (m / X.Ykm),
  section control (average/limit + remaining). Per-element positions:
  `hud_adas_limit/cam/sec "x y size"`; colours `hud_adas_colour "<ring> <num> <warn>"`.
- `tools/adas/adas-feed.sh` — **the real-time seam.** A ksh loop (~2 Hz) that writes the switches
  `hud_adas_gps`, `hud_adas_sli`, `hud_adas_section`. It computes section average speed by integrating
  speed over the timed window. **Two STUB functions, `read_gps` and `read_sli`, are the ONLY thing
  left: fill them once a car capture reveals where GPS / KAFAS(SLI) signals live.** Everything else
  works.
- `tools/adas/adas-capture.sh` + `AdasCaptureEngine.java` — capture tooling (also exposed as app
  buttons "ADAS 신호 스캔 / 캡쳐 시작 / 캡쳐 로그 받기"): dump PPS (`/pps`, `/var/iap/pps`) and
  `/dev/shmem` candidates with timestamps while driving, so the capturer can identify the signal
  sources and then fill the two STUBs.
- `AdasDb.java` + `adas-db-release.yml` + app "과속카메라 DB 업데이트" — DB auto-update path.

Status: **v1/v2/v3 code is written and verified** (host tests + freestanding clean). The ONLY open
piece is the on-car GPS/KAFAS signal source → captured via the tools above, then dropped into the two
STUBs. Design doc (Korean): the project doc `claude/hud-adas-cameras-signs.md` (in the owner's
claude.ai Project, not in the repo).

---

## 7. HUD emulator + layout values

- `tools/hud-emulator/index.html` — a self-contained browser page (also a claude.ai artifact) that
  mirrors the real HUD plane (221×158). It shows the **fixed OEM text blocks** (🔒 current/next turn
  road names — position NOT movable) and the **movable elements** (canvas numbers, turn arrow, lanes,
  divider, ADAS) with drag + sliders + colour indices + toggles. "값 만들기/복사" exports the exact
  switch values. It reflects the real car layout (left: current turn centre, next turn bottom; right:
  ETA/remaining). Verified against a real car photo.
- The emulator output is a plain list of `switch value` lines. Feed it to the car live (app editor
  writes the same switches) or bake it into a build via `layout_values` (§5).
- The **in-app layout editor** (`HudLayout`/`HudLayoutEngine` + `HudLayoutView` (app) /
  `HudLayoutDialog` (desktop)) is the original simpler drag tool; it writes the same switch files.
  It and the emulator currently diverge in look (editor is simpler, no fixed-block rendering). Open
  decision: unify them or keep the split (owner leaned toward keeping the editor as-is).

---

## 8. Open items / next steps

1. **ADAS real data** — capture GPS + KAFAS(SLI) signal sources on the test car (use the capture
   tools), then fill `read_gps` / `read_sli` in `tools/adas/adas-feed.sh`. v2/v3 then run on real data.
   Also find a "red-ish" palette index for `hud_adas_colour` overspeed on the actual cluster.

2. **Free-positioned Korean road names (requested feature).** Road-name text is stuck in the fixed
   cluster field (protocol limit — see §3.3). To draw road names anywhere, render them ourselves on
   the plane as polygons. The renderer cannot host a Hangul font rasterizer cheaply (freestanding),
   so the recommended design is:
   - **Precompute a compact Hangul→polygon vector table at build time (on PC)** — ideally per-jamo
     (초성/중성/종성) components composed at runtime, or only the syllables that occur in road names.
   - Ship the table; at runtime just look up + place polygons (no rasterization on phone or unit).
   - Mind the **~256 polygon budget** and keep names short (like `hud_street_max`).
   - This was discussed and agreed as the next PoC (start with a few short names such as "교차로").

3. **Editor/emulator unification** (see §7) — decide and, if unifying, port the fixed-block rendering
   and toggles into `HudLayoutView`/`HudLayoutDialog`.

4. **L5 units / SSH enable** — documented in the project doc `claude/nbt-evo-ssh-enable.md`. Clean-room
   references only (FreZZZeR/evocode Apache-2.0, etc.). Bootloader L3 flash sidesteps the L5 wall.

---

## 9. How to verify a renderer change locally (no car)

```bash
# Apply the full patch chain to a copy of the upstream src, then freestanding-compile a stub TU
# that includes the injected code, and scan for forbidden helpers:
clang++ -target armv7-none-eabi -march=armv7-a -mfloat-abi=soft -ffreestanding -fPIC -Os \
        -mno-unaligned-access -fno-exceptions -nostdlib -std=c++17 -c tu.cpp -o tu.o
nm tu.o | grep -iE '__aeabi_|__div|__mod|fmod|__float|__fix'   # must be empty
```
For ADAS specifically, `tools/adas/test_adas.c` is a host cross-check:
```bash
python3 tools/adas/build_camera_db.py --demo --out /tmp/c.bin
gcc -std=c11 -O2 -I tools/adas tools/adas/test_adas.c -o /tmp/t && /tmp/t /tmp/c.bin   # ALL OK
```
Core Java compiles with a small jsch stub (the real dep is `com.jcraft.jsch`). The app/desktop need
the Android SDK / JDK Swing respectively (built in CI via `installer-apk.yml` / `installer-exe.yml`).

---

## 10. Glossary

- **NBT EVO** — BMW/MINI head unit on QNX (ID5/ID6). **EntryNav2** — the Linux head unit (MINI F56).
- **6WA / 6WB** — instrument-cluster HUD layouts; differ in surfaces and box geometry.
- **KAFAS** — BMW front camera (traffic-sign / speed-limit recognition). **SLI** — speed-limit info.
- **HSFZ/UDS** — diagnostic transport used by the gauge collectors (ECU 0x12 = DME).
- **PPS** — QNX Persistent Publish/Subscribe (`/pps`), a likely source for GPS/position on the unit.
- **Switch files** — `hud_*` files in `/var/opt/hmi/data/rw/carplaymenu/` that drive the renderer.

---

## 11. Cleanup pass (2026-12-08)

Engine code:
- New `core/HuEngine.java`: one base for all install engines (log, run/ok, quoting, UTF-8 output, NBT Evo node
  detection, running a whole command on hu-omap with `on -f hu-omap /bin/sh -c '…'`, verified upload, atomic put,
  HMI app reset, EntryNav2 reboot). Each engine had its own copy of these before.
- `tools/qa/engine-transcript.sh` + `core/src/test/java/.../EngineTranscript.java`: runs every engine against a fake
  head unit and compares the exact command/byte/log transcript with `core/src/test/resources/engine-transcript.golden.txt`.
  CI (`installer-apk.yml`) runs it before building. After an intended change: `--update`.

Bugs fixed:
- `patch/hud_adas.py`: `(s32)` cast — type does not exist in the renderer → the HUD release build failed to compile.
- `HudLayoutEngine` (layout editor, ADAS buttons): switches were read/written on the SSH node; on cars where SSH lands
  on hu-jacinto the switch folder (hu-omap) was "missing". Now routed through hu-omap like the install engine.
- `GaugeInstallEngine`: size check parsed the first 2+ digit number of `ls -l` (could be the day "08"); now every
  upload is read back and compared byte for byte. EntryNav2 HUD engines (cphud/aahud) now verify uploads too.
- `AdasCaptureEngine`: `sleep 0.5` fails on QNX → the logger spun without pause; stop could not find the logger
  (`ps | grep adas_cap` never matched). Now `sleep 0.5 || sleep 1`, PID file, 8 MB log cap.
- `tools/adas/adas-feed.sh`: section average lost up to 7 % (metres truncated every 0.5 s → showed 93 at 100 km/h);
  `date +%N` unsupported fallback missing; stale GPS/SLI switches kept after signal loss.
- `AppUpdate`: self-update now refuses a file without SHA-256 (was: warn and install). `Ota.download` falls back to
  the GitHub asset digest when SHA256SUMS has no entry.
- `AccessGate.num`: a nickname equal to a key name ("exp") was read as the key → approval treated as expired.
- Workflows: `${{ github.event.inputs.* }}` moved out of `run:` scripts into `env:` (quotes/newlines in
  `layout_values` broke the script; script injection).
- `patch/ko_texts.py`: an existing ko-KR.txt was kept unchanged (Korean texts not applied).
- PC updater batch: `%` in folder names was expanded by cmd.

UI: `Ota.pickOrLatest` replaces 14 copies of "selected release or latest"; one `huTask` runner replaces the
Entry/CarPlay-HUD/AA-HUD/Gauge task wrappers in both apps; `cacheDir()` in both apps. Remaining duplication: the chat
flow (`conv*`) and pane builders exist twice (Swing/Android) — next step is moving the flow logic into core.

---

## 12. Target layout (reference photo) — 2026-12-08

Goal: the owner's reference HUD photo — lanes top right, arrow in the middle with the turn distance and the camera
warning (distance + shrinking bar) under it, speed-limit / section signs bottom right, overspeed highlighted.
Full write-up in Korean for the original author: `HANDOFF_TARGET_LAYOUT.md`.

Why it "did not work" before (all reproduced on the host harness or in the emulator):
1. **Off switches turned features on.** The emulator exported `hud_adas 0`, `hud_canvas 0`, `hud_lanes_yield 0`;
   `InstallEngine` wrote them as files and the renderer's `readSwitch` means "file exists = on". Fixed in
   `InstallEngine` (`FLAG_SWITCHES`: value `0` → `rm -f`).
2. **ADAS items overflowed.** ADAS had items 200..254 (55); limit sign + camera alone need ~60, with section ~145
   → camera distance / section silently cut. Now ADAS continues after the canvas, and `hud_glyph_lite` saves ~35 %.
3. **ADAS never refreshed without a new maneuver** (only when the canvas numbers changed). Now `adasHash()` (distances
   rounded to 50 m / 0.1 km) triggers a redraw.
4. **Lanes moved away still shrank the arrow** to half (upstream `shrinkPicture`). `hud_lanes_free`.
5. **OEM distance text stayed** next to the canvas distance (shown twice). `hud_oem_dist_off`.
6. **Emulator geometry was wrong**: canvas text drawn at ~40 % of real size, lanes drawn in box coordinates as if
   plane, arrow position/scale guessed, ring diameter off. The emulator now uses the renderer's glyph table, widths,
   `wideOne` mapping and nudge, and checks overlaps (incl. 🔒 OEM blocks) and the polygon budget.

New switches: `hud_lanes_free`, `hud_oem_dist_off`, `hud_glyph_lite`, `hud_adas_cam_follow`,
`hud_adas_cam_bar "<width> [range_m]"`, `hud_adas_over_fill`. Emulator button "목표 사진 배치" = the preset.

Verification: freestanding build clean (no `__aeabi_*`, 0 warnings); `tools/qa/hud-target-test.py` (11 checks, CI);
upstream `tests/` unchanged result; emulator in headless Chromium (no JS errors, preset: no overlaps, ~190 polygons);
engine transcript updated (`hud_adas 0` → `rm -f`). **Not tested on a car.**

- iDrive gauges (gauge-* releases, tools/gauge, gauge-release.yml) moved to shinjy0720/MINI_iDrive_Custom_Apps on 2026-12-19.
