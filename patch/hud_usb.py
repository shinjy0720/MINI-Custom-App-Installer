#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MINI: 차 메뉴 "USB에서 업데이트" — 최신 릴리즈(푼 폴더)나 cameras.bin 을 USB 에 넣고 꽂은 뒤 누르면 설치. hud_menu_opts 다음.
(PirouetteFlip/bmw-evo-id6-carplay-advanced-6wb 의 "Install update from USB" 방식. PolyForm Noncommercial 1.0.0)

- tools/usb/usb.sh 를 플러그인 안에 문자열로 넣는다(src/hudusb.h). 설치 스크립트의 파일 목록(FILES_HUD)·앱은 그대로.
- cpm.cpp(메뉴, HMI): 누르면 스크립트를 /dev/shmem/carplaymenu-usb.sh 에 쓰고 요청 /dev/shmem/carplaymenu-usbreq
  ("USB1 <ms> update") 를 쓴다. 3초 안에 결과("run ...")가 없으면 직접 ksh 로 실행(HMI 는 막힐 수 있음 → 로그에 카플레이 연결 안내).
  결과 "ok ..." 면 체크 표시 5초. 모든 줄은 /dev/shmem/carplaymenu.log.
- hud.h(그리기 워커, HUD 전용 설치에서는 mm-ipod = root): 루프마다 요청 파일을 보고 10초 안의 요청이면 지우고(먼저 지운 쪽만)
  LD_PRELOAD 없는 환경으로 ksh 를 띄움(P_NOWAITO: mm-ipod 가 끝나도 계속).
- 메뉴: 첫 화면(state 20) "적용하려면 재시작" 위에 체크 줄. ids action 246, model 247, textModel 248, checkbox 249, 텍스트 41.
  HUD 전용 메뉴(build.sh keep_rows)에도.
- v1.6.47 "로그 USB에 옮기기"(바로 아래 줄): 같은 길로 usb.sh logs — HUD 그리기 로그·카플레이 데이터 로그를 앱 '로그 가져오기'와 같은
  모양(carplay-hud-<시각>.log.txt)으로 USB 맨 위 mini_hud_logs/ 에. ids action 258, model 259, textModel 260, checkbox 261, 텍스트 44.

사용법: python3 hud_usb.py <upstream_root> <repo_root>
"""
import os
import sys


def repl(text, old, new, label, count=1):
    n = text.count(old)
    if n != count:
        raise SystemExit(f"[hud_usb] 앵커 '{label}' {n}회 매칭({count}회여야 함)")
    return text.replace(old, new)


def c_string(s):
    out = []
    for line in s.splitlines(True):
        e = line.replace("\\", "\\\\").replace('"', '\\"').replace("\n", "\\n").replace("\t", "\\t")
        out.append('"%s"' % e)
    return "\n".join(out)


CPM_USB = r'''
// MINI: hud_usb — "USB에서 업데이트" (PirouetteFlip CPA_own usb::): usb.sh(hudusb.h 의 문자열) 를 /dev/shmem 에 쓰고, 요청 파일로
// mm-ipod 의 HUD 워커에게(root: 설치 가능) 맡긴다. 3초 안에 아무도 안 가져가면 여기서 실행. 결과 파일 "ok" 면 체크 5초.
namespace usbup {
const unsigned kAct = 246, kModel = 247;
const unsigned kActLogs = 258, kModelLogs = 259;  // v1.6.47: 로그 USB에 옮기기
const char *volatile g_act = "update";            // 이번 실행: "update" / "logs"
volatile unsigned g_model = kModel;
const char *const kScript = "/dev/shmem/carplaymenu-usb.sh";
const char *const kReq = "/dev/shmem/carplaymenu-usbreq";
const char *const kRes = "/dev/shmem/carplaymenu-usb.result";
volatile int g_busy;
volatile unsigned g_runs;
int result(char *line, unsigned cap) {  // 0 아직, 1 실행 중, 2 ok, 3 fail
  int fd = open(kRes, 0);
  if (fd < 0)
    return 0;
  long n = read(fd, line, cap - 1);
  close(fd);
  if (n <= 0)
    return 0;
  line[n] = 0;
  for (long i = 0; i < n; i++)
    if (line[i] == '\n')
      line[i] = 0;
  return line[0] == 'r' ? 1 : line[0] == 'o' ? 2 : line[0] == 'f' ? 3 : 0;
}
bool writeScript() {
  int fd = open(kScript, O_WRONLY | O_CREAT | O_TRUNC, 0755);
  if (fd < 0)
    return false;
  long n = (long)sizeof kUsbSh - 1;
  bool ok = write(fd, kUsbSh, (unsigned long)n) == n;
  close(fd);
  chmod(kScript, 0755);
  return ok;
}
void *thread(void *) {
  unsigned run = __atomic_add_fetch(&g_runs, 1, __ATOMIC_ACQ_REL);
  char m[220], line[180];
  unlink(kRes);
  if (!writeScript()) {
    logLine("CarPlayMenu: USB update: the script could not be written to /dev/shmem");
    g_busy = 0;
    return 0;
  }
  char r[40];
  int k = snprintf(r, sizeof r, "USB1 %u %s\n", hud::nowMs(), g_act);
  int fd = open(kReq, O_WRONLY | O_CREAT | O_TRUNC, 0666);
  if (fd >= 0) {
    write(fd, r, (unsigned long)k);
    close(fd);
  }
  int st = 0;
  for (int t = 0; t < 15 && !(st = result(line, sizeof line)); t++)
    usleep(200000);
  if (!st) {
    unlink(kReq);
    usleep(400000);  // 방금 가져갔으면 usb.sh 가 먼저 "run" 을 씀
    st = result(line, sizeof line);
  }
  if (!st) {
    int pid = spawnl(3 /* P_NOWAITO */, "/bin/ksh", "ksh", kScript, g_act, "hmi", (char *)0);
    snprintf(m, sizeof m, "CarPlayMenu: USB update: not taken by the HUD in mm-ipod (no CarPlay connection?): usb.sh started here (pid %d)", pid);
    logLine(m);
    if (pid == -1) {
      logLine("CarPlayMenu: USB update: the menu may not start it: connect CarPlay and press it again");
      g_busy = 0;
      return 0;
    }
  } else
    logLine("CarPlayMenu: USB update: usb.sh started by the HUD in mm-ipod");
  for (unsigned t = 0; t < 1800u; t++) {  // 3분(설치는 보통 1분 안)
    st = result(line, sizeof line);
    if (st >= 2)
      break;
    usleep(100000);
  }
  snprintf(m, sizeof m, "CarPlayMenu: USB update: %s", st >= 2 ? line : "no answer from usb.sh in 3 min (see /dev/shmem/carplaymenu-usb.log)");
  logLine(m);
  g_busy = 0;
  if (st == 2 && g_app) {
    unsigned md = g_model;
    g_app->updateModel(md, true);
    usleep(5000000);
    if (g_runs == run)
      g_app->updateModel(md, false);
  }
  return 0;
}
bool start(const char *act, unsigned model) {
  if (g_app)
    g_app->updateModel(model, false);
  if (__atomic_exchange_n(&g_busy, 1, __ATOMIC_ACQ_REL)) {
    logLine("CarPlayMenu: USB update: busy with the last one");
    return true;
  }
  g_act = act;
  g_model = model;
  logLine(act[0] == 'l' ? "CarPlayMenu: USB logs: pressed" : "CarPlayMenu: USB update: pressed");
  int t;
  if (pthread_create(&t, 0, thread, 0) != 0) {
    g_busy = 0;
    logLine("CarPlayMenu: USB update: thread failed");
  }
  return true;
}
bool onUpdate(void *, const bmw::Parcel &) { return start("update", kModel); }
bool onLogs(void *, const bmw::Parcel &) { return start("logs", kModelLogs); }  // v1.6.47
}  // namespace usbup

// own vtable: a copy of bmw::PluginApp's vtable with onInit replaced.'''

HUD_WATCH = r'''// MINI: hud_usb — 메뉴의 "USB에서 업데이트" 요청(/dev/shmem/carplaymenu-usbreq, "USB1 <ms> update"): 10초 안의 것이면 먼저
// 지운 쪽이 usb.sh 를 띄움. HUD 전용 설치에서는 이 워커가 mm-ipod(root) 안: 설치·USB 쓰기가 됨. LD_PRELOAD 없는 환경으로.
void usbWatchStep() {
  static const char kReq[] = "/dev/shmem/carplaymenu-usbreq";
  int fd = open(kReq, 0);
  if (fd < 0)
    return;
  char b[48];
  long n = read(fd, b, sizeof b - 1);
  close(fd);
  if (n <= 5)
    return;
  b[n] = 0;
  if (b[0] != 'U' || b[1] != 'S' || b[2] != 'B' || b[3] != '1' || b[4] != ' ')
    return;
  u32 ms = 0;
  const char *q = b + 5;
  for (int k = 0; *q >= '0' && *q <= '9' && k < 10; q++, k++)
    ms = ms * 10 + (u32)(*q - '0');
  int age = (int)(nowMs() - ms);
  if (age < 0 || age >= 10000) {
    unlink(kReq);  // 오래된 요청
    return;
  }
  if (*q != ' ' || !((q[1] == 'u' && q[2] == 'p') || (q[1] == 'l' && q[2] == 'o')))  // update / logs(v1.6.47)
    return;
  const char *act = q[1] == 'l' ? "logs" : "update";
  if (unlink(kReq) != 0)
    return;  // 다른 쪽이 가져감
  typedef int (*SpawnLE)(int, const char *, const char *, ...);
  static SpawnLE sp;
  if (!sp)
    sp = (SpawnLE)dlsym(dlopen("libc.so.3", 2), "spawnle");
  static char *const envp[] = { (char *)"PATH=/bin:/usr/bin:/sbin:/usr/sbin:/proc/boot", 0 };
  int pid = sp ? sp(3 /* P_NOWAITO */, "/bin/ksh", "ksh", "/dev/shmem/carplaymenu-usb.sh", act, "mm-ipod", (char *)0, envp) : -1;
  logf1(act[0] == 'l' ? "CarPlayMenu: HUD: USB logs asked by the menu: usb.sh started (pid %d)"
                      : "CarPlayMenu: HUD: USB update asked by the menu: usb.sh started (pid %d)", (u32)pid);
}
'''


def main():
    if len(sys.argv) != 3:
        raise SystemExit("usage: python3 hud_usb.py <upstream_root> <repo_root>")
    root, repo = sys.argv[1], sys.argv[2]
    sh = open(os.path.join(repo, "tools", "usb", "usb.sh"), encoding="utf-8").read()
    with open(os.path.join(root, "src", "hudusb.h"), "w", encoding="utf-8") as f:
        f.write("// MINI: hud_usb — tools/usb/usb.sh (patch/hud_usb.py 가 만듦; 고치려면 usb.sh 를)\n#pragma once\n"
                "static const char kUsbSh[] =\n" + c_string(sh) + ";\n")

    p = os.path.join(root, "src", "cpm.cpp")
    t = open(p, encoding="utf-8").read()
    if "namespace usbup" not in t:
        t = repl(t, "\n// own vtable: a copy of bmw::PluginApp's vtable with onInit replaced.",
                 '\n#include "hudusb.h"' + CPM_USB, "vtable")
        t = repl(t, "    self->addHandler(kActRestart, r);\n  }\n",
                 "    self->addHandler(kActRestart, r);\n  }\n"
                 "  {  // MINI: hud_usb\n    bmw::ActionDelegate u;\n    u.object = self;\n    u.stub = usbup::onUpdate;\n"
                 "    self->addHandler(usbup::kAct, u);\n"
                 "    u.stub = usbup::onLogs;\n    self->addHandler(usbup::kActLogs, u);  // v1.6.47\n  }\n", "addHandler")
        t = repl(t, "  int cl = colourLevel();", "  self->updateModel(usbup::kModel, false);  // MINI: hud_usb\n  self->updateModel(usbup::kModelLogs, false);\n  int cl = colourLevel();", "updateModel")
        open(p, "w", encoding="utf-8").write(t)

    p = os.path.join(root, "src", "hud.h")
    t = open(p, encoding="utf-8").read()
    if "usbWatchStep" not in t:
        anchor = "  for (;;) {\n    // without a route every 1 s"
        t = repl(t, anchor, "  for (;;) {\n    usbWatchStep();  // MINI: hud_usb\n    // without a route every 1 s", "worker loop")
        # 워커 함수 앞에(같은 namespace, nowMs/logf1 뒤)
        t = repl(t, "void offOptRead() {\n", HUD_WATCH + "void offOptRead() {\n", "before offOptRead")
        if "int unlink(const char *);" not in t.split("namespace hud")[0]:
            t = repl(t, "int pthread_create(int *, const void *, void *(*)(void *), void *);\n",
                     "int pthread_create(int *, const void *, void *(*)(void *), void *);\nint unlink(const char *);\n", "extern unlink")
        open(p, "w", encoding="utf-8").write(t)

    p = os.path.join(root, "plugin", "CarPlayMenu.xml")
    t = open(p, encoding="utf-8").read()
    if 'raAction id="246"' not in t:
        t = repl(t, '      <raAction id="242"/>\n', '      <raAction id="242"/>\n      <raAction id="246"/>\n      <raAction id="258"/>\n',
                 "actions (after hud_menu_opts)")
        t = repl(t, '      <textIdModel id="244" textId="40"><synonyms/></textIdModel>\n',
                 '      <textIdModel id="244" textId="40"><synonyms/></textIdModel>\n'
                 '      <raBoolModel id="247"/>\n      <textIdModel id="248" textId="41"><synonyms/></textIdModel>\n'
                 '      <raBoolModel id="259"/>\n      <textIdModel id="260" textId="44"><synonyms/></textIdModel>\n', "models (after hud_menu_opts)")
        t = repl(t, '          <button action="9" id="25" model="16" text=""/>\n',
                 '          <checkbox action="246" id="249" model="247" text="" textModel="248"/>\n'
                 '          <checkbox action="258" id="261" model="259" text="" textModel="260"/>\n'
                 '          <button action="9" id="25" model="16" text=""/>\n', "state 20")
        open(p, "w", encoding="utf-8").write(t)

    p = os.path.join(root, "build.sh")
    t = open(p, encoding="utf-8").read()
    if "40, 246, 258, 9}" not in t:
        t = repl(t, "keep_rows = {20: {8, 80, 120, 40, 9},", "keep_rows = {20: {8, 80, 120, 40, 246, 258, 9},", "keep_rows")
        open(p, "w", encoding="utf-8").write(t)

    p = os.path.join(root, "src", "texts.py")
    t = open(p, encoding="utf-8").read()
    if "    41: " not in t:
        t = repl(t, "    6: 'Restart to apply',\n}", "    41: 'Update from USB',\n    44: 'Copy logs to USB',\n    6: 'Restart to apply',\n}",
                 "texts", count=1)
        open(p, "w", encoding="utf-8").write(t)
    print("[hud_usb] 적용: 메뉴 'USB에서 업데이트' (usb.sh %d 바이트)" % len(sh.encode()))


if __name__ == "__main__":
    main()
