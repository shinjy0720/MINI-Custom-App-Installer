package com.evo6.minihud.desktop;

import com.evo6.minihud.core.HudLayout;
import com.evo6.minihud.core.HudLayoutEngine;
import com.evo6.minihud.core.ShellExec;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Consumer;

/**
 * CarPlay HUD 레이아웃 드래그 편집기(PC).
 * 드래그: 거리 · 도착시간(🕐) · 남은거리(⚑) · 다음턴 · 화살표(오프셋) · 차선. (모두 캔버스/폴리곤이라 자유 이동)
 * 고정 참고(옮길 수 없음, 클러스터 폰트): 도로명 — 흐리게 표시.
 */
public final class HudLayoutDialog extends JDialog {
    private static final int SC = 3, MARGIN = 16;
    private static final int AW = HudLayout.PLANE_W, AH = HudLayout.PLANE_H;
    private static final int ARROW_X = 30, ARROW_Y = 52;

    private static final int DIST = 0, ETA = 1, REM = 2, NEXT = 3, ARROW = 4, LANE = 5, DIV = 6, DIVR = 7,
            LIMIT = 8, CAM = 9, SEC = 10, NDRAG = 11;
    private static final String[] NAMES = {"거리", "도착시간", "남은거리", "다음턴", "화살표(오프셋)", "차선", "구분선", "구분선 끝",
            "제한속도", "카메라", "구간단속"};
    private static final String[] SAMPLE = {"165m", "16:32", "4.3km", "← 1.4km", "▲", "", "", "", "60", "320m", "구간"};

    private final transient ShellExec hu;
    private final transient Consumer<String> logf;
    private final HudLayout model = new HudLayout();
    private int sel = 0;
    private int grabDx, grabDy;

    private final Canvas canvas = new Canvas();
    private final JLabel selLabel = new JLabel();
    private final JCheckBox yieldChk = new JCheckBox("차선 뜰 때 겹치는 요소 숨김");
    private final JCheckBox adasChk = new JCheckBox("과속카메라/제한속도(실험)");

    public HudLayoutDialog(Window owner, ShellExec hu, Consumer<String> logf) {
        super(owner, hu == null ? "HUD 레이아웃 편집 (테스트 미리보기)" : "HUD 레이아웃 편집 (드래그)", ModalityType.MODELESS);
        this.hu = hu;
        this.logf = logf != null ? logf : s -> {};
        model.canvas = true;
        model.zoned = true;  // 도로명(한글)은 클러스터 텍스트로 상시 표시; ETA/남은거리는 아이콘+숫자 캔버스로
        buildUi();
        setSize(AW * SC + 60, AH * SC + 150);
        setLocationRelativeTo(owner);
        if (hu != null) doLoad();  // 연결돼 있으면 차의 현재값에서 시작(설치 상태 반영)
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(canvas, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(6, 6));
        JPanel sizeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        sizeRow.add(selLabel);
        JButton minus = new JButton("작게 −");
        JButton plus = new JButton("크게 +");
        minus.addActionListener(e -> bump(-3));
        plus.addActionListener(e -> bump(+3));
        sizeRow.add(minus);
        sizeRow.add(plus);
        yieldChk.setSelected(model.lanesYield);
        yieldChk.addActionListener(e -> model.lanesYield = yieldChk.isSelected());
        sizeRow.add(yieldChk);
        adasChk.setSelected(model.adas);
        adasChk.setToolTipText("켜면 과속카메라/제한속도 표지를 그립니다. 처음 적용 시 데모 좌표(서울)로 표지가 한 번 떠 그리기 동작을 확인할 수 있습니다.");
        adasChk.addActionListener(e -> model.adas = adasChk.isSelected());
        sizeRow.add(adasChk);
        bottom.add(sizeRow, BorderLayout.NORTH);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        JButton load = new JButton("현재값 불러오기");
        JButton apply = new JButton("차에 적용");
        JButton dbUpd = new JButton("과속카메라 DB 업데이트");
        JButton capScan = new JButton("신호 스캔");
        JButton capStart = new JButton("캡쳐 시작");
        JButton capFetch = new JButton("캡쳐 로그 받기");
        JButton secShow = new JButton("구간단속 표시 시험");
        JButton secHide = new JButton("표시 끄기");
        JButton secPlay = new JButton("구간단속 재생 시험");
        JButton secStop = new JButton("재생 중지");
        secShow.setToolTipText("CarPlay 길안내 중에: 고정값(평균 88/제한 80, 남은 1.2km)으로 순정식 구간단속 표시");
        secPlay.setToolTipText("CarPlay 길안내 중에: 데모 지도 위 가짜 GPS 로 구간 진입→평균속도→남은 거리→종료(약 80초). 진짜 DB 는 안 건드림");
        JButton close = new JButton("닫기");
        load.addActionListener(e -> doLoad());
        apply.addActionListener(e -> doApply());
        dbUpd.addActionListener(e -> doUpdateDb());
        capScan.addActionListener(e -> doCapScan());
        capStart.addActionListener(e -> doCapStart());
        capFetch.addActionListener(e -> doCapFetch());
        secShow.addActionListener(e -> doSec(0));
        secHide.addActionListener(e -> doSec(1));
        secPlay.addActionListener(e -> doSec(2));
        secStop.addActionListener(e -> doSec(3));
        close.addActionListener(e -> dispose());
        btns.add(load);
        btns.add(apply);
        btns.add(dbUpd);
        btns.add(capScan);
        btns.add(capStart);
        btns.add(capFetch);
        btns.add(secShow);
        btns.add(secHide);
        btns.add(secPlay);
        btns.add(secStop);
        btns.add(close);
        bottom.add(btns, BorderLayout.SOUTH);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
        updateSelLabel();
    }

    private int[] place(int idx) {
        if (idx == DIST) return model.dist;
        if (idx == ETA) return model.eta;
        if (idx == REM) return model.rem;
        if (idx == NEXT) return model.next;
        if (idx == LIMIT) return model.adasLimit;
        if (idx == CAM) return model.adasCam;
        if (idx == SEC) return model.adasSec;
        return null;  // 화살표/차선은 특수
    }

    private void bump(int d) {
        if (sel == ARROW) {
            model.arrowScale = clamp(model.arrowScale + (d > 0 ? 10 : -10), 40, 250);
        } else if (sel == DIV || sel == DIVR) {
            model.divider[3] = clamp(model.divider[3] + (d > 0 ? 1 : -1), 1, 20);  // 두께
        } else if (sel == LANE) {
            int g = d > 0 ? 6 : -6;
            model.lane[1] = clamp(model.lane[1] + g, model.lane[0] + 10, AH);      // bottom
            model.lane[3] = clamp(model.lane[3] + g * 2, model.lane[2] + 20, AW);  // right
            model.lane[4] = Math.max(10, model.lane[4] + (d > 0 ? 3 : -3));        // maxW
        } else {
            int[] p = place(sel);
            if (p == null) return;
            p[2] += d;
            HudLayout.clampPlace(p);
        }
        canvas.repaint();
        updateSelLabel();
    }

    private void updateSelLabel() {
        if (sel == ARROW) selLabel.setText("선택: 화살표(오프셋 " + model.boxDx + "," + model.boxDy + " · 크기 " + model.arrowScale + "%)");
        else if (sel == DIV || sel == DIVR) selLabel.setText("선택: 구분선 (y=" + model.divider[1] + " · 길이 " + (model.divider[2] - model.divider[0]) + " · 두께 " + model.divider[3] + ")  [+/− 두께, 끝점 드래그=길이]");
        else if (sel == LANE) selLabel.setText("선택: 차선 (top " + model.lane[0] + " left " + model.lane[2] + ")");
        else {
            int[] p = place(sel);
            selLabel.setText("선택: " + NAMES[sel] + "  (x=" + p[0] + " y=" + p[1] + " 크기=" + p[2] + ")");
        }
    }

    private Rectangle rectOf(int idx) {
        if (idx == ARROW) {
            int x = ARROW_X + model.boxDx, y = ARROW_Y + model.boxDy;
            int sz = Math.max(6, 13 * model.arrowScale / 100);
            return new Rectangle(MARGIN + x * SC, MARGIN + y * SC, sz * SC, sz * SC);
        }
        if (idx == LANE) {
            int l = model.lane[2], t = model.lane[0], w = model.lane[3] - model.lane[2], h = model.lane[1] - model.lane[0];
            return new Rectangle(MARGIN + l * SC, MARGIN + t * SC, Math.max(20, w * SC), Math.max(10, h * SC));
        }
        if (idx == DIV) {
            int x0 = model.divider[0], y = model.divider[1], x1 = model.divider[2], th = model.divider[3];
            int h = Math.max(10, th * SC);
            return new Rectangle(MARGIN + x0 * SC, MARGIN + y * SC - h / 2, Math.max(12, (x1 - x0) * SC), h);
        }
        if (idx == DIVR) {
            int x1 = model.divider[2], y = model.divider[1];
            return new Rectangle(MARGIN + x1 * SC - 6, MARGIN + y * SC - 6, 12, 12);
        }
        int[] p = place(idx);
        int icon = (idx == ETA || idx == REM) ? p[2] : 0;  // 아이콘 폭 여유
        int w = (int) ((SAMPLE[idx].length() * p[2] * 0.52) + icon);
        return new Rectangle(MARGIN + p[0] * SC, MARGIN + p[1] * SC, Math.max(10, w * SC / 2), p[2] * SC / 2);
    }

    private void doLoad() {
        if (hu == null) { logf.accept("· (테스트) 미리보기 전용 — 불러오기는 헤드유닛 연결 후 됩니다."); return; }
        logf.accept("· HUD 레이아웃: 현재값 불러오는 중…");
        new Thread(() -> {
            try {
                HudLayout m = new HudLayoutEngine(hu).read();
                SwingUtilities.invokeLater(() -> {
                    System.arraycopy(m.dist, 0, model.dist, 0, 3);
                    System.arraycopy(m.eta, 0, model.eta, 0, 3);
                    System.arraycopy(m.rem, 0, model.rem, 0, 3);
                    System.arraycopy(m.next, 0, model.next, 0, 3);
                    System.arraycopy(m.lane, 0, model.lane, 0, 5);
                    System.arraycopy(m.divider, 0, model.divider, 0, 4);
                    model.boxDx = m.boxDx;
                    model.boxDy = m.boxDy;
                    model.arrowScale = m.arrowScale;
                    model.lanesYield = m.lanesYield;
                    yieldChk.setSelected(model.lanesYield);
                    model.adas = m.adas;
                    adasChk.setSelected(model.adas);
                    updateSelLabel();
                    canvas.repaint();
                    logf.accept("· HUD 레이아웃: 현재값 반영됨");
                });
            } catch (Exception ex) {
                logf.accept("· HUD 레이아웃 불러오기 실패: " + ex.getMessage());
            }
        }, "hud-layout-load").start();
    }

    private void doApply() {
        if (hu == null) { logf.accept("· (테스트) 미리보기 전용 — 적용은 헤드유닛 연결 후 됩니다."); return; }
        logf.accept("· HUD 레이아웃: 차에 적용 중…");
        final HudLayout snap = model.copy();
        new Thread(() -> {
            try {
                new HudLayoutEngine(hu, logf::accept).apply(snap);
            } catch (Exception ex) {
                logf.accept("· HUD 레이아웃 적용 실패: " + ex.getMessage());
            }
        }, "hud-layout-apply").start();
    }

    private void doUpdateDb() {
        if (hu == null) { logf.accept("· (테스트) 미리보기 전용 — DB 업데이트는 헤드유닛 연결 후 됩니다."); return; }
        logf.accept("· 과속카메라 DB: 최신본 받는 중… (인터넷 필요)");
        new Thread(() -> {
            try {
                com.evo6.minihud.core.AdasDb.update(hu, logf::accept);
            } catch (Exception ex) {
                logf.accept("· 과속카메라 DB 업데이트 실패: " + ex.getMessage());
            }
        }, "adas-db-update").start();
    }

    /** 0 표시 시험, 1 표시 끄기, 2 재생 시작, 3 재생 중지 */
    private void doSec(int what) {
        if (hu == null) { logf.accept("· (테스트) 구간단속 시험은 헤드유닛 연결 후 됩니다."); return; }
        new Thread(() -> {
            try {
                com.evo6.minihud.core.AdasTestEngine e = new com.evo6.minihud.core.AdasTestEngine(hu, logf::accept);
                if (what == 0) e.sectionShow(88, 1200, 80);
                else if (what == 1) e.sectionHide();
                else if (what == 2) e.replayStart();
                else e.replayStop();
            } catch (Exception ex) { logf.accept("· 구간단속 시험 실패: " + ex.getMessage()); }
        }, "adas-sec-test").start();
    }

    private void doCapScan() {
        if (hu == null) { logf.accept("· (테스트) 신호 스캔은 헤드유닛 연결 후 됩니다."); return; }
        logf.accept("· ADAS 신호 후보 스캔 중…");
        new Thread(() -> {
            try {
                String s = new com.evo6.minihud.core.AdasCaptureEngine(hu, logf::accept).scan();
                for (String ln : s.split("\n")) logf.accept("  │ " + ln);
            } catch (Exception ex) { logf.accept("· 신호 스캔 실패: " + ex.getMessage()); }
        }, "adas-cap-scan").start();
    }

    private void doCapStart() {
        if (hu == null) { logf.accept("· (테스트) 캡쳐는 헤드유닛 연결 후 됩니다."); return; }
        logf.accept("· ADAS 캡쳐 시작(180초) — 지금부터 주행하세요.");
        new Thread(() -> {
            try { new com.evo6.minihud.core.AdasCaptureEngine(hu, logf::accept).startLog(180); }
            catch (Exception ex) { logf.accept("· 캡쳐 시작 실패: " + ex.getMessage()); }
        }, "adas-cap-start").start();
    }

    private void doCapFetch() {
        if (hu == null) { logf.accept("· (테스트) 캡쳐 로그 받기는 헤드유닛 연결 후 됩니다."); return; }
        logf.accept("· ADAS 캡쳐 로그 받는 중…");
        new Thread(() -> {
            try {
                String s = new com.evo6.minihud.core.AdasCaptureEngine(hu, logf::accept).fetchLog();
                SwingUtilities.invokeLater(() -> {
                    JFileChooser fc = new JFileChooser();
                    fc.setSelectedFile(new java.io.File("adas-capture-" + System.currentTimeMillis() + ".log"));
                    if (fc.showSaveDialog(HudLayoutDialog.this) != JFileChooser.APPROVE_OPTION) return;
                    try {
                        java.nio.file.Files.write(fc.getSelectedFile().toPath(), s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        logf.accept("· 캡쳐 로그 저장: " + fc.getSelectedFile().getAbsolutePath());
                    } catch (Exception w) { logf.accept("· 저장 실패: " + w.getMessage()); }
                });
            } catch (Exception ex) { logf.accept("· 캡쳐 로그 받기 실패: " + ex.getMessage()); }
        }, "adas-cap-fetch").start();
    }

    // 작은 시계/깃발 아이콘(편집기 미리보기용) — HUD 폴리곤 아이콘과 같은 개념
    private void drawClock(Graphics2D g2, int x, int yBase, int s) {
        int d = s * 9 / 10, cx = x + d / 2, cy = yBase - d / 2;
        g2.drawOval(x, yBase - d, d, d);
        g2.drawLine(cx, cy, cx, cy - d / 3);
        g2.drawLine(cx, cy, cx + d / 4, cy);
    }
    private void drawFlag(Graphics2D g2, int x, int yBase, int s) {
        int h = s, pole = x + 1;
        g2.drawLine(pole, yBase, pole, yBase - h);
        int[] xs = {pole, pole + s * 3 / 4, pole};
        int[] ys = {yBase - h, yBase - h + s / 4, yBase - h + s / 2};
        g2.drawPolyline(xs, ys, 3);
    }

    private final class Canvas extends JPanel {
        Canvas() {
            setBackground(new Color(0x10, 0x14, 0x18));
            MouseAdapter ma = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    for (int i = NDRAG - 1; i >= 0; i--) {
                        Rectangle r = rectOf(i);
                        if (r.contains(e.getPoint())) {
                            sel = i;
                            grabDx = e.getX() - r.x;
                            grabDy = e.getY() - r.y;
                            updateSelLabel();
                            repaint();
                            return;
                        }
                    }
                }
                @Override public void mouseDragged(MouseEvent e) {
                    int px = (e.getX() - grabDx - MARGIN) / SC;
                    int py = (e.getY() - grabDy - MARGIN) / SC;
                    if (sel == ARROW) {
                        model.boxDx = clamp(px - ARROW_X, -80, 80);
                        model.boxDy = clamp(py - ARROW_Y, -80, 80);
                    } else if (sel == DIV) {
                        int len = model.divider[2] - model.divider[0];
                        int x0 = clamp(px, 0, AW - len);
                        model.divider[0] = x0;
                        model.divider[2] = x0 + len;
                        model.divider[1] = clamp(py, 0, AH);
                    } else if (sel == DIVR) {
                        model.divider[2] = clamp((e.getX() - MARGIN) / SC, model.divider[0] + 8, AW);
                    } else if (sel == LANE) {
                        int w = model.lane[3] - model.lane[2], h = model.lane[1] - model.lane[0];
                        int l = clamp(px, 0, AW - w), t = clamp(py, 0, AH - h);
                        model.lane[2] = l; model.lane[3] = l + w;
                        model.lane[0] = t; model.lane[1] = t + h;
                    } else {
                        int[] p = place(sel);
                        p[0] = px; p[1] = py;
                        HudLayout.clampPlace(p);
                    }
                    updateSelLabel();
                    repaint();
                }
            };
            addMouseListener(ma);
            addMouseMotionListener(ma);
        }

        @Override public Dimension getPreferredSize() {
            return new Dimension(MARGIN * 2 + AW * SC, MARGIN * 2 + AH * SC);
        }

        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g;
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(0x20, 0x26, 0x2c));
            g2.fillRect(MARGIN, MARGIN, AW * SC, AH * SC);
            g2.setColor(new Color(0x3a, 0x40, 0x48));
            g2.drawRect(MARGIN, MARGIN, AW * SC, AH * SC);

            // 고정 참고: 현재 도로명 + 다음 도로명(둘 다 클러스터 폰트, 옮길 수 없음)
            g2.setColor(new Color(0x6a, 0x72, 0x7a));
            g2.setFont(getFont().deriveFont(16f));
            g2.drawString("성석삼거리 / 고봉동", MARGIN + 150, MARGIN + 150);          // 현재 도로명
            g2.drawString("↳ 성현로138", MARGIN + 150, MARGIN + 320);              // 다음턴 도로명
            g2.setColor(new Color(0x55, 0x5c, 0x63));
            g2.setFont(getFont().deriveFont(11f));
            g2.drawString("(현재·다음 도로명 고정 · 클러스터 폰트)", MARGIN + 150, MARGIN + 132);

            for (int i = 0; i < NDRAG; i++) {
                Rectangle r = rectOf(i);
                Color c = i == sel ? new Color(0xF2, 0xB2, 0x3A) : new Color(0xE6, 0xE6, 0xE6);
                g2.setColor(c);
                if (i == DIV) {
                    int yc = MARGIN + model.divider[1] * SC;
                    int th = Math.max(2, model.divider[3] * SC);
                    g2.fillRect(MARGIN + model.divider[0] * SC, yc - th / 2, (model.divider[2] - model.divider[0]) * SC, th);
                    g2.setFont(getFont().deriveFont(11f));
                    g2.drawString("구분선", MARGIN + model.divider[0] * SC, yc - th / 2 - 3);
                } else if (i == DIVR) {
                    g2.fillRect(r.x, r.y, r.width, r.height);  // 우측 끝점 핸들(길이)
                } else if (i == LANE) {
                    g2.drawRect(r.x, r.y, r.width, r.height);
                    g2.setFont(getFont().deriveFont(12f));
                    g2.drawString("차선", r.x + 4, r.y + 14);
                } else if (i == ARROW) {
                    g2.setFont(getFont().deriveFont((float) Math.max(12, 20 * model.arrowScale / 100)));
                    g2.drawString(SAMPLE[i], r.x, r.y + r.height);
                } else {
                    int fs = place(i)[2] * SC * 2 / 3;
                    int tx = r.x;
                    if (i == ETA) { drawClock(g2, r.x, r.y + r.height, fs); tx = r.x + fs + 4; }
                    else if (i == REM) { drawFlag(g2, r.x, r.y + r.height, fs); tx = r.x + fs + 4; }
                    g2.setFont(getFont().deriveFont((float) Math.max(11, fs)));
                    g2.drawString(SAMPLE[i], tx, r.y + r.height);
                }
                if (i == sel) {
                    g2.setColor(new Color(0xF2, 0xB2, 0x3A, 90));
                    g2.drawRect(r.x - 2, r.y - 2, r.width + 4, r.height + 4);
                }
            }
        }
    }

    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : v > hi ? hi : v; }
}
