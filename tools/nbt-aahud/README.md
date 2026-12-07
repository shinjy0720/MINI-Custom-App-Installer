# nbt-aahud — Android Auto turn-by-turn on the NBT EVO HUD/cluster (independent build)

Draws **Android Auto** guidance on the MINI/BMW NBT EVO cluster/HUD (incl. 6WB digital) by reusing the
car-proven CarPlay-HUD renderer — **without rebuilding NBT-AAD and without the QNX SDP**.

## How it works
```
nbt-aad (prebuilt)  --LD_PRELOAD libaahud.so-->  SSL_read hook: decode AA ch10 nav
      (shadow HUD: NBT_HUDTERM=log)              -> /dev/shmem/carplaymenu-routeguidance
CarPlayMenu HUD renderer (hud.h, 6WA/6WB)        -> draws it on the HUDTerminal
```
- `aa_nav.h` parses AA channel-10 NavigationStatus/State/Position (maneuver, distance, road, lanes).
- `aa_hud_shim.c` interposes `SSL_read` in nbt-aad, recognizes nav messages, and publishes the carplay-advanced
  routeguidance record. `aa_to_rg.h` maps androidx maneuver types -> iAP2 types (mirrors NBT-AAD's grouping).
- `aa_tap.h` is the stricter recv()+SSL_read correlation path (used if content-matching proves insufficient).
- Built freestanding with clang+lld (`build-nbt-aahud.sh`), like librghook.

## Install (tester)
1. Install the **CarPlay HUD renderer** (CarPlayMenu) as usual — it is the renderer.
2. Stage `libaahud.so` and `wrapper/nbt-aad`, then run `install.sh install` on the HU.
3. Restart the head unit. Start Android Auto navigation.

## What to check on the car (open items)
- Does the CarPlay renderer draw from the routeguidance record **without a CarPlay session active**? If it is gated
  on a CarPlay session, that gate needs relaxing.
- Does `SSL_read` content-matching catch channel-10 nav cleanly (no false positives from other channels)? If not,
  switch to the `aa_tap` recv-correlation path (needs the AA socket fd).
- Tune the maneuver map (roundabouts / destinations are a first cut) against the real arrows.

## Restore
`install.sh uninstall` (or create `/opt/aa/aa-hud-off`) puts the stock nbt-aad back.
