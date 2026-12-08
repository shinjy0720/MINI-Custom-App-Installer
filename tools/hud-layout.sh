#!/usr/bin/env bash
# hud-layout.sh — HUD 레이아웃: 에뮬레이터 값으로 빌드까지 "번호만 누르면" 되는 메뉴.
#
# 흐름:
#   1) 에뮬레이터를 연다(브라우저). 요소를 드래그/슬라이더로 맞추고 "값 만들기/복사".
#   2) 복사한 값을 파일로 저장(예: my-layout.txt)하거나 경로를 입력.
#   3) 이 메뉴에서 "내 값으로 빌드"를 고르면 그 값을 기본으로 구운 HUD 설치본이 빌드된다.
#      (설치하면 InstallEngine 이 각 줄을 스위치로 적용 → 그 레이아웃이 기본값)
#
# 참고: HUD 레이아웃 값은 전부 런타임 스위치라, 빌드 없이 앱의 "레이아웃 편집 → 차에 적용"으로도
#       즉시 반영된다. 이 스크립트는 "내 값이 기본으로 들어간 설치본"을 만들 때 쓴다.
#
# 필요: gh(깃허브 CLI)가 설치·로그인돼 있어야 빌드 실행 가능.  설치: https://cli.github.com

set -u
REPO="shinjy0720/MINI-Custom-App-Installer"
EMU_URL="https://claude.ai/artifact/7148gCXE861eBujAn56KZm"
WF="build-hud-release.yml"

open_url() {  # 크로스플랫폼 브라우저 열기
  if command -v open >/dev/null; then open "$1"
  elif command -v xdg-open >/dev/null; then xdg-open "$1"
  elif command -v cmd.exe >/dev/null; then cmd.exe /c start "" "$1"
  else echo "브라우저를 못 열었습니다. 주소를 직접 여세요:"; echo "  $1"; fi
}

need_gh() {
  command -v gh >/dev/null || { echo "gh(GitHub CLI)가 없습니다 → https://cli.github.com 설치 후 'gh auth login'."; return 1; }
  gh auth status >/dev/null 2>&1 || { echo "gh 로그인 필요: 'gh auth login' 먼저 하세요."; return 1; }
}

build_with_values() {
  need_gh || return
  read -r -p "레이아웃 값 파일 경로 (에뮬레이터에서 저장/붙여넣은 txt): " f
  [ -f "$f" ] || { echo "파일이 없습니다: $f"; return; }
  echo "── 값 미리보기 ──"; sed -n '1,40p' "$f"; echo "────────────────"
  read -r -p "빌드 버전 (예: 1.6.22): " ver
  [ -n "$ver" ] || { echo "버전을 입력하세요."; return; }
  read -r -p "이 값으로 빌드할까요? (y/N): " yn
  [ "$yn" = y ] || [ "$yn" = Y ] || { echo "취소."; return; }
  gh workflow run "$WF" -R "$REPO" \
     -f version="$ver" -f mini_menu=true -f korean=true -f debug_caps=false \
     -f layout_values="$(cat "$f")" \
  && echo "빌드 시작됨. 상태는 메뉴 3번 또는: gh run list -R $REPO --workflow $WF"
}

status() {
  need_gh || return
  gh run list -R "$REPO" --workflow "$WF" -L 5
}

while :; do
  cat <<MENU

=== MINI HUD 레이아웃 ===
  1) 에뮬레이터 열기 (값 조정 → "값 만들기/복사")
  2) 내 값으로 HUD 빌드 (값 파일 → 설치 기본값으로 구움)
  3) 최근 빌드 상태
  4) 종료
MENU
  read -r -p "번호: " c
  case "$c" in
    1) open_url "$EMU_URL" ;;
    2) build_with_values ;;
    3) status ;;
    4|q|Q) echo "끝."; exit 0 ;;
    *) echo "1~4 중에서 고르세요." ;;
  esac
done
