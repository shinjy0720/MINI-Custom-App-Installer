[한국어](README.md) · **English**

# MINI Custom App Installer

An app that installs custom features — CarPlay HUD guidance, Android Auto, iDrive gauges and more — on BMW / MINI head units (NBT Evo · EntryNav2 · older NBT)
**in one go over a wired ENET cable or a wireless Wi-Fi OBD adapter**. The Android app and the Windows PC program share the same install code.

- The app does not carry the install files. At install time it downloads the latest from each feature's GitHub release, checks SHA-256, and puts it on the car.
  So a new release of a feature is installed next time without changing the app.
- The app updates itself from this repo's public releases.
- Free. No commercial use (much of the bundled original code is PolyForm Noncommercial 1.0.0).
- **No redistribution.** "Free" means I hand it out myself, through this repository's releases. You may not re-upload my code or my builds (the app, the install payloads) elsewhere, or distribute modified versions, including builds published from a fork. Get it only from this repository's releases. The bundled original code stays under each author's own licence (see "Licence and credits" below).
- Current version: Android 3.2.54, PC 3.2.49 (2026-12-22).
- The app's screens are in Korean.

> ⚠️ Use only on your own car, at your own risk. Do not operate it while driving. No warranty.

## Download

From [Releases](https://github.com/shinjy0720/MINI-Custom-App-Installer/releases):

- **Android**: the APK in `app-android-v…`
- **PC (Windows)**: the zip in `app-pc-v…` — unpack it into a writable folder and run the exe (or the single portable exe)

Once installed, the app tells you about new versions and updates right away.

## Screens

### PC (Windows)

| Choose the car | Beginner (guided) |
|---|---|
| ![PC choose the car](docs/screenshots/pc-home.png) | ![PC beginner](docs/screenshots/pc-beginner.png) |

**Expert** — connection, feature tabs and release choice on one screen, a live log on the right.

![PC expert](docs/screenshots/pc-expert.png)

## Supported cars and features

The app first asks for the car (head unit) and then shows only what works on it.

| Car | Feature | Install files come from |
|---|---|---|
| **NBT Evo** (iDrive 5 / 6) | CarPlay HUD guidance — Wide View | [Carplay-Hud-Wide-View](https://github.com/shinjy0720/Carplay-Hud-Wide-View) |
| | Android Auto (NBT-AAD) — MINI custom | [AA-Custom](https://github.com/shinjy0720/AA-Custom) |
| | Android Auto HUD guidance — Wide View | [AA_HUD_WIDE_VIEW](https://github.com/shinjy0720/AA_HUD_WIDE_VIEW) |
| | iDrive gauges — MINI Korean custom | [MINI_iDrive_Deck](https://github.com/shinjy0720/MINI_iDrive_Deck) |
| | CarPlay safe-driving voice patch (guidance voice without a destination) | done inside the app |
| **EntryNav2** (Linux) | Android Auto | [Jiraiya43/EntryNav2-Android-Auto](https://github.com/Jiraiya43/EntryNav2-Android-Auto) |
| | CarPlay HUD guidance — Wide View | [Entrynav2_Carplay_Hud_Wide_View](https://github.com/shinjy0720/Entrynav2_Carplay_Hud_Wide_View) |
| | Android Auto HUD guidance — Wide View | [Entrynav2_AA_HUD_Wide_View](https://github.com/shinjy0720/Entrynav2_AA_HUD_Wide_View) |
| | (development) factory CarPlay engine probe · screen capture test — read-only, results saved as files | in the app |
| **NBT** (older iDrive) | Android Auto · CarPlay | [JayJay3071/nbt-android-auto](https://github.com/JayJay3071/nbt-android-auto) |

Every feature has install, undo (remove), status and reboot; some add diagnostic log download, HUD settings and more.

### Made easy

- **Beginner / expert**: beginner asks one step at a time like a conversation. Expert shows every button on one screen (unlimited-approval devices only). EntryNav2, older NBT and the iDrive gauges are also for unlimited-approval devices only.
- **Download every latest build ahead**: a wireless OBD adapter can cut the internet, so download at home and install from the saved files in the car.
- **Auto connect**: leave the IP empty and it finds the head unit; the password is remembered after the first time.
  On Android, internet traffic (release downloads, approval) goes over mobile data even while the phone is on the OBD Wi-Fi.
- **Old HUD leftovers**: when files from an older CarPlay HUD (including ones installed by other apps) get into the picture, they are found and moved to a backup folder. Also done automatically when Wide View is installed or the HUD is removed.
- **Pick an install file (zip)**: install a payload zip you have instead of a release (test or private builds). Unpacked files are cleaned up when you pick another or clear the choice. Works in beginner mode too.
- **Read BDC and head unit** (iDrive gauges tab): for the ambient-light research, read only (UDS 22).
- **Speed-camera DB update**: puts the national camera list from the latest Wide View release on the head unit.
- **Stays connected**: on Android the connection is kept while working or connected, even if the screen turns off or you switch apps.

## Access approval (Telegram)

On start the app asks for approval with a nickname; the admin approves it in Telegram for a period (1 hour – unlimited) and only that device opens.
The approval is signed by the server and checked with the app's built-in public key, so after approval the app works for the period without internet (wireless OBD).

- `/list` — approvals and revoking
- **⛔ Block** in the request message, `/ban <device code>`, `/unban <device code>`, `/bans` — block a device.
  A blocked device cannot request approval, run jobs or update the app, even after reinstalling (checked by the phone's Widevine ID / the PC's mainboard UUID).

Setting up and changing the server (Cloudflare Worker): [server/telegram-access/README.md](server/telegram-access/README.md).
Without the repo variables `AUTH_URL` / `AUTH_PUBKEY` the app is built without the lock.

## Repository layout

| Path | Contents |
|---|---|
| `installer/core/` | Shared Java (no Android or Swing): release download (`Ota`), SSH (`HuShell`), per-feature install engines (`*InstallEngine`), approval (`AccessGate`), app update (`AppUpdate`) |
| `installer/app/` | Android app (`MainActivity` is the whole screen) |
| `installer/desktop/` | Windows PC program (Swing, `DesktopMain`) |
| `installer/core/src/test/` | Install-engine regression test (`EngineTranscript` + golden file) |
| `server/telegram-access/` | Access-approval server (Cloudflare Worker `worker.js`) |
| `tools/` | Tools the HUD builds share: `adas/` (camera DB), `art_pf/`, `qa/`, `usb/`, `hudfont/`, `hud-sim/`, `hud-emulator/` and more. **The Carplay_Hud_Custom and AA_HUD_CUSTOM builds check out this repo** — deleting or moving these breaks them. |
| `third_party/` | Shared outside code (`nbt-aa-tile`) |
| `HANDOFF.md` | Hand-over notes for a new maintainer (English, partly outdated) |

The install files themselves (HUD renderer, Android Auto packages) are **built in each feature's repo** (table above). This repo builds only the app.

## Build and release

When `installer/**` lands on `main`, the workflows build the app and publish public releases (only the latest 3 of each are kept).

| Workflow | What it does |
|---|---|
| `installer-apk.yml` | Install-engine regression test → APK build (fixed signing key) → `app-android-v3.2.<patch>-<build>` |
| `installer-exe.yml` | Windows executable (jpackage) → `app-pc-v3.2.<patch>-<build>` zip + portable exe |
| `delete-release.yml` · `delete-moved-releases.yml` | Release clean-up (manual) |

**On a pull request both workflows only build and test, nothing is published** — merge when green. A manual APK run with `publish` = `false` also only builds (a manual EXE run on main always publishes).
Versions are compared by the build number at the end of the tag, so a bigger build number is newer even with the same display version (3.2.x).

Repository secrets / variables:

- `SIGNING_KEYSTORE_BASE64`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`, `SIGNING_STORE_PASSWORD` — fixed APK signing (a different key breaks updates)
- `AUTH_URL`, `AUTH_PUBKEY` (variables) — access-approval server

### Local checks

```sh
# PC compile + engine regression test (before a pull request)
sh tools/preflight.sh
# engine regression test only (needs the JSch jar)
tools/qa/engine-transcript.sh path/to/jsch-0.2.16.jar
# after an intended engine change, update the golden file
tools/qa/engine-transcript.sh path/to/jsch-0.2.16.jar --update
```

## Licence and credits

- Installer: made by 'I Love Mini' Musthav. Copyright stays with the author; redistribution and modified versions are not allowed (see "No redistribution" above).
- Every feature the app installs follows its author's licence:
  CarPlay HUD renderer `nbtevo-carplay-advanced` · NBT-AAD (c) nanaisu · nbt-android-auto (c) Valentin Radu ·
  EntryNav2-Android-Auto (Jiraiya43) — PolyForm Noncommercial 1.0.0 / original iDrive gauges inotbarnacle ID6 Apps (MIT).
- Former name: MINI Carplay HUD & Android Auto (repo `MINI-CarplayHUD-AndroidAuto` → `MINI-Custom-App-Installer`).
