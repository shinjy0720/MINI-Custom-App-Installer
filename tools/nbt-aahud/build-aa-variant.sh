#!/bin/bash
# build-aa-variant.sh <ROOT> <OUT>
# From the CarPlay HUD 고급설정 source AFTER every MINI patch and its own build (ROOT = the patched nbtevo-carplay-advanced tree,
# with plugin/ built, MINI menu + Korean texts applied — the same tree build-hud-release.yml publishes), make the Android Auto copy:
#   OUT/AaHudMenu/   the iDrive plugin "AA HUD 고급설정" (ConnectedDrive menu): the HUD-only menu (cpm.cpp CPM_HUD_ONLY) with its own
#                    name, connector id, switch folder and texts. Menu only — it never draws and never touches mm-ipod.
#   OUT/libaahud.so  the nbt-aad shim (aa_hud_shim.c) + the HUD drawing (aa_draw.cpp: the same hud.h) for inside nbt-aad.
# Nothing is shared with CarPlay: every CarPlay path/name in the copied source is renamed (below), so the two installs never read or
# write each other's files.
set -euo pipefail
ROOT=$(cd "$1" && pwd)
OUT=$(mkdir -p "$2" && cd "$2" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
LLD=${LLD:-$(command -v ld.lld)}
[ -x "$LLD" ] || { echo "ld.lld not found (set LLD=)"; exit 1; }
[ -f "$ROOT/plugin/CarPlayMenu-hud.xml" ] && [ -f "$ROOT/plugin/CarPlayMenu_ALL_Texts.zip" ] && [ -f "$ROOT/out/tilt.inc" ] \
  || { echo "ROOT is not a built tree (run its build.sh first)"; exit 1; }

W="$OUT/work"
rm -rf "$W" "$OUT/AaHudMenu" "$OUT/libaahud.so"
mkdir -p "$W/out/stubs" "$OUT/AaHudMenu"
cp -r "$ROOT/src" "$W/src"
cp "$ROOT/out/tilt.inc" "$W/out/"

# ---- 1. rename every CarPlay path / name in the copy -------------------------------------------------------------------------------
find "$W/src" -type f \( -name '*.cpp' -o -name '*.h' -o -name '*.c' \) -print0 | xargs -0 sed -i \
  -e 's#/var/opt/hmi/data/rw/carplaymenu#/var/opt/hmi/data/rw/aahudmenu#g' \
  -e 's#/fs/sda1/opt/hmi/data/ID5/carplaymenu#/fs/sda1/opt/hmi/data/ID5/aahudmenu#g' \
  -e 's#/dev/shmem/carplaymenu#/dev/shmem/aahud#g' \
  -e 's#Plugins/CarPlayMenu#Plugins/AaHudMenu#g' \
  -e 's#CarPlayMenu_create#AaHudMenu_create#g' -e 's#CarPlayMenu_destroy#AaHudMenu_destroy#g' \
  -e 's#"CarPlayHudSetup"#"AaHudSetup"#g' -e 's#"CarPlayHud"#"AaHud"#g'
# what must be gone now (a later upstream path we did not rename fails the build here, not on the car)
left=$(grep -rn 'rw/carplaymenu\|shmem/carplaymenu\|Plugins/CarPlayMenu\|CarPlayMenu_create' "$W/src" --include=*.h --include=*.cpp --include=*.c \
       | grep -cv '^\S*:[0-9]*:\s*//' || true)
if [ "$left" != 0 ]; then
  echo "unrenamed CarPlay path left in the AA copy:"; grep -rn 'rw/carplaymenu\|shmem/carplaymenu\|Plugins/CarPlayMenu' "$W/src" | head; exit 1
fi

# ---- 2. the AA menu never shadows mm-ipod (CarPlay's "directions in HUD" swaps mm-ipod for a wrapper: not ours to touch) -------------
python3 - "$W/src/cpm.cpp" <<'PY'
import sys
p = sys.argv[1]; s = open(p).read()
old_on = "bool routeGuidanceOn() {\n  return shadowOn(kRouteGuidanceShadow);"
old_off = "void routeGuidanceOff() {\n  shadowOff(kRouteGuidanceShadow);"
assert old_on in s and old_off in s, "routeGuidanceOn/Off not found (upstream changed): update build-aa-variant.sh"
old_pai = '1, "CarPlay Advanced Settings", "CarPlay Advanced", 1, (void *)AaHudMenu_create'
assert old_pai in s, "pluginAppInfo not found (upstream changed): update build-aa-variant.sh"
s = s.replace(old_pai, '1, "AA HUD Advanced Settings", "MINI Custom App Installer", 1, (void *)AaHudMenu_create')
s = s.replace(old_on, "bool routeGuidanceOn() {\n#ifdef CPM_AA_MENU\n  return true;  // AA HUD 고급설정: nbt-aad draws; mm-ipod is CarPlay's\n#endif\n  return shadowOn(kRouteGuidanceShadow);")
s = s.replace(old_off, "void routeGuidanceOff() {\n#ifdef CPM_AA_MENU\n  return;\n#endif\n  shadowOff(kRouteGuidanceShadow);")
open(p, "w").write(s)
PY

# ---- 2b. Android Auto gives no distance between turns: the lanes strip's "next turn" (no lanes) shows the arrow without it ---------
python3 - "$W/src/hud.h" <<'PY'
import sys
p = sys.argv[1]; s = open(p).read()
old = "if (!cal && !g.nl && g_stripInfoOff && g_stripNext && g.hasNext && g.nStr[0]) {"
assert s.count(old) == 1, "drawStrip's next-turn condition not found (upstream/MINI patch changed): update build-aa-variant.sh"
s = s.replace(old, "if (!cal && !g.nl && g_stripInfoOff && g_stripNext && g.hasNext) {  // AA: no step distance -> the arrow alone")
open(p, "w").write(s)
PY

# ---- 3. build: the menu plugin and the nbt-aad library ------------------------------------------------------------------------------
CF=(-target armv7-none-eabi -march=armv7-a -mfloat-abi=soft -ffreestanding -fPIC -Os -mno-unaligned-access -fno-exceptions -fno-rtti -nostdlib -Wno-everything)
# -Bsymbolic: the HMI loads this plugin next to CarPlayMenu, built from the same code with the same symbol names; each library must call
# its own copies (its own switch folder), never the other's.
LD=("$LLD" -shared -Bsymbolic -z max-page-size=4096 -z common-page-size=4096 -z norelro -z noseparate-code --no-rosegment --hash-style=sysv --no-eh-frame-hdr -z nognustack --allow-shlib-undefined)
cd "$W"
clang "${CF[@]}" -I. -DCPM_HUD_ONLY -DCPM_AA_MENU -c src/cpm.cpp -o out/cpm-aa.o
printf '.data\n.globl __exidx_end, __bss_start, _end, _edata, __exidx_start\n__exidx_end: __bss_start: _end: _edata: __exidx_start: .word 0\n.text\n' > out/stubs/fw.s
for s in $(nm -u out/cpm-aa.o | awk '{print $NF}' | grep '^_ZN3bmw'); do printf '.globl %s\n.type %s,%%function\n%s: bx lr\n' $s $s $s >> out/stubs/fw.s; done
clang "${CF[@]}" -c out/stubs/fw.s -o out/stubs/fw.o
echo > out/stubs/empty.c
clang "${CF[@]}" -x c -c out/stubs/empty.c -o out/stubs/empty.o
"${LD[@]}" -soname libc.so.3 -o out/stubs/libc.so.3 out/stubs/empty.o
"${LD[@]}" -soname libAppFramework.A.so -o out/stubs/libAppFramework.A.so out/stubs/fw.o
"${LD[@]}" -soname libCoreFramework.A.so -o out/stubs/libCoreFramework.A.so out/stubs/empty.o
"${LD[@]}" -soname libAaHudMenu.so -o "$OUT/AaHudMenu/libAaHudMenu.so" out/cpm-aa.o -Lout/stubs -l:libAppFramework.A.so -l:libCoreFramework.A.so -l:libc.so.3
syms=$(nm -D "$OUT/AaHudMenu/libAaHudMenu.so")
for f in AaHudMenu_create AaHudMenu_destroy pluginAppInfo; do grep -qw "$f" <<<"$syms" || { echo "libAaHudMenu.so: $f not exported"; exit 1; }; done

clang "${CF[@]}" -I src -c "$HERE/aa_draw.cpp" -o out/aa_draw.o
clang -target armv7-none-eabi -march=armv7-a -mfloat-abi=soft -ffreestanding -fPIC -Os -mno-unaligned-access -fno-exceptions -fno-rtti \
      -nostdlib -Wno-everything -I"$HERE" -c "$HERE/aa_hud_shim.c" -o out/aa_shim.o
"${LD[@]}" --allow-multiple-definition -soname libaahud.so -o "$OUT/libaahud.so" out/aa_shim.o out/aa_draw.o -Lout/stubs -l:libc.so.3
syms=$(nm -D "$OUT/libaahud.so")
for f in SSL_read SSL_new SSL_free aa_draw_kick; do grep -qw "T $f" <<<"$syms" || { echo "libaahud.so: $f missing"; exit 1; }; done
for f in "$OUT/libaahud.so" "$OUT/AaHudMenu/libAaHudMenu.so"; do
  if nm -u "$f" | grep -ciE 'aeabi.*div|__divsi|__udivsi' >/dev/null; then echo "FAIL: aeabi division in $f"; exit 1; fi
done

# ---- 4. menu description, texts, manifest ------------------------------------------------------------------------------------------
python3 - "$ROOT/plugin/CarPlayMenu-hud.xml" "$OUT/AaHudMenu/AaHudMenu.xml" "$ROOT/plugin/CarPlayMenu_ALL_Texts.zip" "$OUT/AaHudMenu/AaHudMenu_ALL_Texts.zip" <<'PY'
import sys, re, io, zipfile
import xml.etree.ElementTree as ET
src, dst, tsrc, tdst = sys.argv[1:5]
root = ET.parse(src).getroot()
app = root.find('pluginApp')
NAME = "AA HUD Advanced Settings"
# ConnectedDrive menu (state 50), after "Vehicle Apps" (focus 7514) — the same place as the CarPlay HUD 고급설정 (patch/menu_location.py)
app.set('insertStateID', '50'); app.set('insertAfterFocusID', '7514'); app.set('text', NAME)
for eb in app.iter('entryButton'): eb.set('text', NAME)
# rows that belong to CarPlay only: iDrive control (touchpad), Update from USB, Copy logs to USB, Restart to apply
DROP_ACTIONS = {'40', '246', '258', '9'}
DROP_STATES = {'41', '44', '50'}
states = app.find('hmiStates')
for st in list(states):
    if st.get('id') in DROP_STATES:
        states.remove(st); continue
    for parent in st.iter():
        for c in list(parent):
            if c.get('action') in DROP_ACTIONS:
                parent.remove(c)
    if st.get('id') == '20': st.set('text', NAME)
# prune actions / models nothing refers to any more (as build.sh does for the HUD-only menu)
used = set()
def refs(e):
    for k, v in e.attrib.items():
        if k in ('action', 'model', 'textModel', 'target', 'id') and v.isdigit(): used.add(v)
refs(app)
for e in app.iter('entryButton'): refs(e)
for st in states.iter(): refs(st)
acts = app.find('actions')
for a in acts.iter():
    if a.tag == 'combinedAction' and a.get('id') in used:
        for c in a.iter(): refs(c)
for a in list(acts):
    if a.tag != 'combinedAction' and a.get('id') not in used: acts.remove(a)
for a in acts.iter():
    if a.tag == 'hmiAction' and a.get('target') not in {s.get('id') for s in states}:
        raise SystemExit("hmiAction %s points at a dropped state %s" % (a.get('id'), a.get('target')))
models = app.find('models')
for m in list(models):
    if m.get('id') not in used: models.remove(m)
ET.indent(app, '  ')
head = ('<?xml version="1.0" encoding="UTF-8"?>\n<!-- AA HUD 고급설정 (nbt-aahud): the HUD-only menu of the CarPlay HUD 고급설정, '
        'built as AaHudMenu (switches in /var/opt/hmi/data/rw/aahudmenu) by tools/nbt-aahud/build-aa-variant.sh. ConnectedDrive menu. -->\n')
open(dst, 'w').write(head + '<pluginApps>\n  ' + ET.tostring(app, encoding='unicode').rstrip() + '\n</pluginApps>\n')

KO = {1: "AA HUD 고급설정", 5: "HUD에 Android Auto 길안내 표시"}
EN = {1: "AA HUD Advanced Settings", 5: "Android Auto directions in HUD"}
zin = zipfile.ZipFile(tsrc)
buf = io.BytesIO()
with zipfile.ZipFile(buf, 'w') as z:
    for n in zin.namelist():
        data = zin.read(n)
        if n.lower().endswith('.txt'):
            t = data.decode('utf-8')
            tab = KO if n.lower().startswith('ko') else EN
            lines = t.split('\n'); seen = set()
            for i, l in enumerate(lines):
                m = re.match(r'^(\d+)=', l)
                if m and int(m.group(1)) in tab:
                    lines[i] = '%s=%s' % (m.group(1), tab[int(m.group(1))]); seen.add(int(m.group(1)))
            for k in tab:
                if k not in seen: lines.insert(1, '%d=%s' % (k, tab[k]))
            data = '\n'.join(lines).encode('utf-8')
        z.writestr(zipfile.ZipInfo(n, (2026, 12, 11, 0, 0, 0)), data, zipfile.ZIP_DEFLATED)
open(tdst, 'wb').write(buf.getvalue())
PY
cat > "$OUT/AaHudMenu/AaHudMenu.manifest" <<'XML'
<?xml version="1.0" encoding="utf-8"?>
<plugin>
	<name>AaHudMenu</name>
	<type>App</type>
	<file>{pluginDir}/AaHudMenu</file>
	<config>
		<autoStart>yes</autoStart>
		<dependencies>
			<pluginAppConnector>
				<type>Etch</type>
				<id>205</id>
				<asyncCallbacks>yes</asyncCallbacks>
			</pluginAppConnector>
		</dependencies>
		<parameters>
			<DescFile>{pluginDir}/AaHudMenu.xml</DescFile>
			<TextDBFile>{pluginDir}/AaHudMenu_ALL_Texts.zip</TextDBFile>
		</parameters>
	</config>
</plugin>
XML
[ -n "${KEEP_WORK:-}" ] || rm -rf "$W"
echo "built: $OUT/libaahud.so, $OUT/AaHudMenu/ ($(ls "$OUT/AaHudMenu" | tr '\n' ' '))"
