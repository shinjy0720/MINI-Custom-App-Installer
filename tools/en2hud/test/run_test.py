#!/usr/bin/env python3
"""Host test of mini_hud (EntryNav2 HUD 고급설정) against fake_vmost.c: a pretend vmostd + HUDTerminal in the same process.

  run_test.py <mini_hud built with EN2_FAKE_VMOST> <switch dir> <tmp dir>

What a car would show is checked on the MOST calls mini_hud sends (FAKE_LOG):
  1. a CarPlay route (iAP2 0x5201 + 0x5202 on carplay_rgd.sock) → the 8 instances created by name, put in the frame, an arrow drawn
     (AddPolygon on a picture buffer), the street and distance texts set, the frame shown — all through the packetizer;
  2. the factory navigation shows something (apnl6 shim event) → our frame hidden at once, then drawn again after it left;
  3. the route ends → the HUD cleared, ~12 s later the instances released (the factory navigation gets the terminal back);
     3b. the test switch hud_en2_idle → the session held without a route: the MINI picture and the drive time; off → released;
  4. SIGTERM → a clean exit (0) with the shadows deregistered.
"""
import os
import signal
import re
import socket
import struct
import subprocess
import sys
import time

BIN, SW, TMP = sys.argv[1:4]
LOG = os.path.join(TMP, "fake-most.log")


def tlv(i, d):
    return struct.pack(">HH", len(d) + 4, i) + d


def s(x):
    return x.encode() + b"\0"


def iap2(mid, params):
    body = b"".join(params)
    return struct.pack(">BBHH", 0x40, 0x40, len(body) + 6, mid) + body


def send_rgd(pkt):
    c = socket.socket(socket.AF_UNIX, socket.SOCK_DGRAM)
    c.sendto(pkt, os.path.join(TMP, "carplay_rgd.sock"))
    c.close()


def send_oem(kind, val, inst, fkt=0x204):
    c = socket.socket(socket.AF_UNIX, socket.SOCK_DGRAM)
    c.sendto(struct.pack("<2sBBHHHH", b"OM", kind, val, fkt, inst, 0, 0x08), os.path.join(TMP, "hud_oem_obs.sock"))
    c.close()


def tx():
    out = []
    with open(LOG) as f:
        for ln in f:
            p = ln.split()
            if p and p[0] == "TX" and len(p) >= 8:
                out.append(dict(dev=p[1], fb=p[2], fkt=int(p[4], 16), op=int(p[5], 16), pack=p[6], data=p[8] if len(p) > 8 else ""))
    return out


def lines():
    with open(LOG) as f:
        return f.read().splitlines()


def wait_for(pred, secs, what):
    t0 = time.time()
    while time.time() - t0 < secs:
        if pred():
            return
        time.sleep(0.2)
    print("FAIL:", what)
    print("--- mini_hud log (tail)")
    os.system(f"tail -n 60 {TMP}/minihud.log")
    print("--- MOST (tail)")
    os.system(f"tail -n 40 {LOG}")
    proc.kill()
    sys.exit(1)


fails = 0


def check(cond, what):
    global fails
    print(("ok   " if cond else "FAIL ") + what)
    if not cond:
        fails += 1


os.makedirs(SW, exist_ok=True)
for name, val in {"hud_guidance": "", "hud_car": "mini_hud", "hud_layout": "6wa", "hud_tx": "0"}.items():
    with open(os.path.join(SW, name), "w") as f:
        f.write(val)

env = dict(os.environ, FAKE_LOG=LOG)
proc = subprocess.Popen([BIN, "-v"], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
wait_for(lambda: os.path.exists(os.path.join(TMP, "carplay_rgd.sock")), 5, "carplay_rgd.sock bound")
check(not any(m["fkt"] == 0x200 for m in tx()), "no instances before a route")

# 1. a route: turn right in 450 m onto 테헤란로
send_rgd(iap2(0x5202, [tlv(1, b"\x00\x00"), tlv(2, s("Turn right onto 테헤란로")), tlv(3, b"\x02"), tlv(4, s("테헤란로")),
                       tlv(5, struct.pack(">I", 450)), tlv(8, b"\x00"), tlv(9, b"\x00"), tlv(11, struct.pack(">h", 90))]))
send_rgd(iap2(0x5201, [tlv(1, b"\x01"), tlv(3, s("강남대로")), tlv(10, struct.pack(">I", 450)), tlv(11, s("450 m")),
                       tlv(12, b"\x01"), tlv(13, b"\x00\x00")]))
wait_for(lambda: any(m["fkt"] == 0x21D for m in tx()), 15, "an arrow drawn (AddPolygon)")
time.sleep(2.5)
T = tx()
creates = [m for m in T if m["fkt"] == 0x200]
names = [bytes.fromhex(m["data"][10:]).rstrip(b"\0").decode() for m in creates]
check(names == ["TopFrame", "Distance", "Unit", "ComingStreet", "1.GuidingIcon", "2.GuidingIcon", "1.LaneGuidance",
                "2.LaneGuidance"], f"instances created by name: {names}")
check(sum(1 for m in T if m["fkt"] == 0x22B) == 7, "7 items put in the frame (FrameAddItem)")
polys = [m for m in T if m["fkt"] == 0x21D]
check(all(m["data"][:4] in ("0015", "0016") for m in polys), "the arrow on the picture buffers 0x15/0x16")
check(all(m["op"] == 8 for m in polys), "AddPolygon with EntryNav2's OpType 8")
check(all(m["pack"] == "2" for m in T if m["fb"] == "82"), "every HUD call through the packetizer")
texts = {m["data"][:4]: bytes.fromhex(m["data"][4:]) for m in T if m["fkt"] == 0x210}
street = texts.get("0014", b"")
check("테헤란로".encode("utf-16-be") in street or "테헤란로".encode() in street, f"street text on 0x14: {street[:40]!r}")
check(b"450" in texts.get("0012", b"") or "450".encode("utf-16-be") in texts.get("0012", b""), "distance 450 on 0x12")
check(any(m["fkt"] == 0x204 and m["data"] == "001101" for m in T), "the frame shown")
check(any(m["fkt"] == 0xC04 and m["data"].startswith("0015") for m in T), "the picture size asked (box fitted)")
check(not any(m["data"].startswith("0000") for m in T if m["fb"] == "82" and m["fkt"] not in (0x300,)), "no call to instance 0")

# 2. the factory navigation shows a speed camera warning, then leaves
n0 = len(tx())
send_oem(1, 1, 0x0042)
wait_for(lambda: any(m["fkt"] == 0x204 and m["data"] == "001100" for m in tx()[n0:]), 5, "our frame hidden for the factory navigation")
time.sleep(1.5)
n1 = len(tx())
send_oem(1, 0, 0x0042)
wait_for(lambda: any(m["fkt"] == 0x204 and m["data"] == "001101" for m in tx()[n1:]), 8, "drawn again after the factory navigation")
check(True, "yields to the factory navigation and comes back")

# the menu switch "HUD 길안내 표시" off: the HUD is cleared; on again: drawn again
n3 = len(tx())
os.remove(os.path.join(SW, "hud_guidance"))
wait_for(lambda: any(m["fkt"] == 0x204 and m["data"] == "001100" for m in tx()[n3:]), 8, "cleared when hud_guidance is off")
n4 = len(tx())
open(os.path.join(SW, "hud_guidance"), "w").close()
send_rgd(iap2(0x5201, [tlv(1, b"\x01"), tlv(10, struct.pack(">I", 440)), tlv(11, s("440 m")), tlv(12, b"\x01"), tlv(13, b"\x00\x00")]))
wait_for(lambda: any(m["fkt"] == 0x204 and m["data"] == "001101" for m in tx()[n4:]), 10, "drawn again when hud_guidance is on")
check(True, "the menu switch hud_guidance turns the HUD off and on")

# 3. the route ends
n2 = len(tx())
send_rgd(iap2(0x5201, [tlv(1, b"\x00")]))
wait_for(lambda: sum(1 for m in tx() if m["fkt"] == 0x203) >= 8, 30, "the instances released after the route")
check(True, "instances released after the route (the terminal back to the factory navigation)")
check(not any(m["fkt"] in (0x21D, 0x21E) for m in tx()[n2:]), "nothing drawn without a route (no position screen / compass)")

# 3b. 시험 스위치 hud_en2_idle: 경로 없어도 HUD 를 잡고 경로 없을 때 화면(주행 시간, hud_offart 그림); 끄면 돌려줌
n5 = len(tx())
open(os.path.join(SW, "hud_offart"), "w").write("1\n")
open(os.path.join(SW, "hud_en2_idle"), "w").close()
wait_for(lambda: sum(1 for m in tx()[n5:] if m["fkt"] in (0x21D, 0x21E)) >= 4, 20, "the MINI picture drawn without a route")  # v1.6.69: 글자마다 다각형 하나(4개)
T5 = tx()[n5:]
check(any(m["fkt"] == 0x204 and m["data"] == "001101" for m in T5), "idle: the frame shown without a route")
# 주행 시간(시:분) — 시동 신호가 없는 시험에선 기준이 시스템 가동 시간이라 '0:0' 으로 시작한다는 보장이 없음(오래 켜 둔 PC·러너에서 실패)
check(any(m["fkt"] == 0x210 and re.search(r"003[0-9]003a003[0-9]003[0-9]", m["data"]) for m in T5),  # "숫자:숫자숫자" (UTF-16)
      "idle: the drive time on the distance text")
check("hud_en2_idle" in open(os.path.join(TMP, "minihud.log")).read(), "idle: logged")
n6 = len(tx())
os.remove(os.path.join(SW, "hud_en2_idle"))
wait_for(lambda: sum(1 for m in tx()[n6:] if m["fkt"] == 0x203) >= 8, 40, "idle off: the instances released")
check(True, "hud_en2_idle off: the terminal back to the factory navigation")
n7 = len(tx())
open(os.path.join(SW, "hud_en2_idle"), "w").close()
wait_for(lambda: sum(1 for m in tx()[n7:] if m["fkt"] in (0x21D, 0x21E)) >= 4, 30, "idle on again: the MINI picture drawn again")
check(any(m["fkt"] == 0x204 and m["data"] == "001101" for m in tx()[n7:]), "idle on again: the frame shown again (state reset on detach)")
n8 = len(tx())
os.remove(os.path.join(SW, "hud_en2_idle"))
wait_for(lambda: sum(1 for m in tx()[n8:] if m["fkt"] == 0x203) >= 8, 40, "idle off again: released")
os.remove(os.path.join(SW, "hud_offart"))

# carplay-shim's log lines go into mini_hud's log
c = socket.socket(socket.AF_UNIX, socket.SOCK_DGRAM)
c.sendto(b"shim says hello\n", os.path.join(TMP, "hud_log_ingest.sock"))
c.close()
time.sleep(0.5)
check("[SHIM] shim says hello" in open(os.path.join(TMP, "minihud.log")).read(), "carplay-shim log lines kept in minihud.log")

# 4. stop
proc.send_signal(signal.SIGTERM)
rc = proc.wait(10)
check(rc == 0, f"clean exit on SIGTERM (rc {rc})")
check("UNSHADOW 82 00" in lines(), "shadows deregistered")
check(not os.path.exists(os.path.join(TMP, "carplay_rgd.sock")), "socket removed")
print("passed" if not fails else f"{fails} failed")
sys.exit(1 if fails else 0)
