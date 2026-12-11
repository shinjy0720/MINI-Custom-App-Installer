#!/bin/bash
# apply-hud-patches.sh <ROOT>
# Applies to the unpacked upstream tree exactly the MINI patches build-hud-release.yml applies, in the same order: the single-line
# "run: python3 patch/..." / "run: python3 tools/qa/..." steps of that workflow are read and run here, so the Android Auto copy
# (build-aa-variant.sh) always draws like the CarPlay HUD 고급설정 of the same commit. Skipped: the menu move (menu_location.py acts on
# the CarPlay menu XMLs; the AA menu is placed by build-aa-variant.sh). Run from the repository root.
set -euo pipefail
export ROOT=$(cd "$1" && pwd)
WF=.github/workflows/build-hud-release.yml
[ -f "$WF" ] || { echo "run from the repository root ($WF not found)"; exit 1; }
mapfile -t CMDS < <(grep -E '^\s*run: python3 (patch|tools/qa)/' "$WF" | sed -E 's/^\s*run: //' | grep -v 'menu_location.py')
[ "${#CMDS[@]}" -ge 30 ] || { echo "only ${#CMDS[@]} patch steps found in $WF: format changed?"; exit 1; }
for c in "${CMDS[@]}"; do
  echo "· $c"
  eval "$c"
done
echo "applied ${#CMDS[@]} steps"
