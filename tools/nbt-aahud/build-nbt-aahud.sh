#!/bin/sh
# Build libaahud.so (the Android-Auto-HUD shim) with clang+lld, freestanding for QNX ARMv7 — the same way the
# carplay-advanced plugin builds. No QNX SDP, no libc headers: libc/dl/openssl symbols resolve at run time inside
# nbt-aad (linked against a stub libc.so.3 soname, --allow-shlib-undefined).
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
OUT=${1:-"$HERE/out"}
LLD=${LLD:-$(command -v ld.lld || true)}
[ -n "$LLD" ] || { echo "ld.lld not found (set LLD=)"; exit 1; }
CF="-target armv7-none-eabi -march=armv7-a -mfloat-abi=soft -ffreestanding -fPIC -Os -mno-unaligned-access -fno-exceptions -fno-rtti -nostdlib -Wno-everything"
LDF="$LLD -shared -z max-page-size=4096 -z common-page-size=4096 -z norelro -z noseparate-code --no-rosegment --hash-style=sysv --no-eh-frame-hdr -z nognustack --allow-shlib-undefined"
rm -rf "$OUT"; mkdir -p "$OUT/stubs"
printf 'void _s(void){}\n' > "$OUT/empty.c"
clang $CF -x c -c "$OUT/empty.c" -o "$OUT/empty.o"
$LDF -soname libc.so.3 -o "$OUT/stubs/libc.so.3" "$OUT/empty.o"
clang $CF -I"$HERE" -Wno-incompatible-library-redeclaration -Wno-builtin-requires-header -c "$HERE/aa_hud_shim.c" -o "$OUT/aahud.o"
$LDF -soname libaahud.so -o "$OUT/libaahud.so" "$OUT/aahud.o" -L"$OUT/stubs" -l:libc.so.3
# a variable division would emit __aeabi_idiv and the loader/HMI would reject the library: fail the build if present
if nm -u "$OUT/libaahud.so" | grep -iE 'aeabi.*div|__divsi|__udivsi' >/dev/null 2>&1; then echo "FAIL: aeabi division in libaahud.so"; exit 1; fi
echo "built: $OUT/libaahud.so"
