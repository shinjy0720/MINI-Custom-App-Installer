#!/usr/bin/env python3
# menu_location.py — move the plugin's iDrive menu entry row from the Media/Radio list (ST_Ent_Selection, state 20)
# to the ConnectedDrive menu (ST_CDr_Selection, state 50), inserted after the "Vehicle Apps" section label (focus 7514).
#
# The entry point is the HMI's "entry button everywhere" rule: a <pluginApp applicationType="Custom" ...> whose
# insertStateID picks the screen and insertAfterFocusID picks the row it goes after. State 50 / focus 7514 are the
# ConnectedDrive values used by the NBT-AAD community (e.g. josephworks/ID6Term, car-tested on ID6; nbt-companion's
# "menu position" toggle moves AA between 20 and 50). Alternate focus if 7514 does not land on a given car: 4475.
#
# Rewrites insertStateID / insertAfterFocusID on every <pluginApp ...> opening tag of the known menu XMLs in the dir:
#   CarPlayMenu.xml, CarPlayMenu-hud.xml (CarPlay HUD plugin), NbtAad.xml (NBT-AAD Android Auto plugin).
#
#   python3 patch/menu_location.py <plugin-dir>              # patch whatever menu XML is present
#   python3 patch/menu_location.py <plugin-dir> --carplay    # also fail unless CarPlayMenu-hud.xml was moved
#   python3 patch/menu_location.py <plugin-dir> --aa         # also fail unless NbtAad.xml was moved
import re
import sys
import pathlib

STATE = "50"    # ST_CDr_Selection (the ConnectedDrive / MINI Connected menu)
FOCUS = "7514"  # the "Vehicle Apps" section label inside it
TARGETS = ["CarPlayMenu.xml", "CarPlayMenu-hud.xml", "NbtAad.xml"]


def patch_text(text):
    changed = [0]

    def repl(m):
        tag = m.group(0)
        new = re.sub(r'insertStateID="\d+"', 'insertStateID="%s"' % STATE, tag)
        new = re.sub(r'insertAfterFocusID="\d+"', 'insertAfterFocusID="%s"' % FOCUS, new)
        if new != tag:
            changed[0] += 1
        return new

    out = re.sub(r'<pluginApp\b[^>]*>', repl, text)
    return out, changed[0]


def main():
    flags = {a for a in sys.argv[1:] if a.startswith("--")}
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    if not args:
        sys.exit("usage: menu_location.py <plugin-dir> [--carplay] [--aa]")
    root = pathlib.Path(args[0])

    require = set()
    if "--aa" in flags:
        require.add("NbtAad.xml")
    if "--carplay" in flags:
        require.add("CarPlayMenu-hud.xml")

    changed_files = set()
    total = 0
    for name in TARGETS:
        f = root / name
        if not f.is_file():
            continue
        text = f.read_text(encoding="utf-8")
        out, n = patch_text(text)
        if n:
            f.write_text(out, encoding="utf-8")
            changed_files.add(name)
            total += n
            print("menu_location: %s -> state %s, focus %s (%d entr%s)"
                  % (name, STATE, FOCUS, n, "y" if n == 1 else "ies"))
        else:
            print("menu_location: %s — no <pluginApp> insert attributes to change" % name)

    missing = [r for r in require if r not in changed_files]
    if missing:
        sys.exit("menu_location: expected to move %s but found no insertStateID there "
                 "(file missing or upstream format changed)" % ", ".join(sorted(missing)))
    if total == 0:
        print("menu_location: nothing to patch in %s" % root)


if __name__ == "__main__":
    main()
