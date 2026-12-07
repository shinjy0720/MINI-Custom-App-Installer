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
 * 드래그로 옮기는 것: 거리·다음턴(둥근 숫자, 캔버스)·화살표(오프셋)·차선 스트립.
 * 고정 참고(옮길 수 없음, 클러스터 폰트): 도로명·도착시간·남은거리 — 레이아웃 확인용으로 흐리게 표시.
 * "차에 적용"을 누르면 {@link HudLayoutEngine} 가 스위치를 써서 플러그인이 ~2초 안에 반영한다.
 */
public final class HudLayoutDialog extends JDialog {
    private static final int SC = 3, MARGIN = 16;
    private static final int AW = HudLayout.PLANE_W, AH = HudLayout.PLANE_H;
    private static final int ARROW_X = 30, ARROW_Y = 52;

    // 드래그 요소
    private static final int DIST = 0, NEXT = 1, ARROW = 2, LANE = 3, NDRAG = 4;
    private static final String[] NAMES = {"거리", "다음턴", "화살표(오프셋)", "차선"};
    private static final String[] SAMPLE = {"165m", "← 1.4km", "▲", ""};

    private final transient ShellExec hu;
    private final transient Consumer<String> logf;
    private final HudLayout model = new HudLayout();
    private int sel = 0;
    private int grabDx, grabDy;

    private final Canvas canvas = new Canvas();
    private final JLabel selLabel = new JLabel();

    public HudLayoutDialog(Window owner, ShellExec hu, Consumer<String> logf) {
        super(owner, hu == null ? "HUD 레이아웃 편집 (테스트 미리보기)" : "HUD 레이아웃 편집 (드래그)", ModalityType.MODELESS);
        this.hu = hu;
        this.logf = logf != null ? logf : s -> {};
        model.canvas = true;
        model.zoned = true;          // 도로명·도착시간·남은거리(라벨)는 클러스터 텍스트로
        model.eta[2] = 0;            // 그것들은 캔버스로 그리지 않음(클러스터 폰트 고정)
        model.rem[2] = 0;
        buildUi();
        setSize(AW * SC + 60, AH * SC + 150);
        setLocationRelativeTo(owner);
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
        bottom.add(sizeRow, BorderLayout.NORTH);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        JButton load = new JButton("현재값 불러오기");
        JButton apply = new JButton("차에 적용");
        JButton close = new JButton("닫기");
        load.addActionListener(e -> doLoad());
        apply.addActionListener(e -> doApply());
        close.addActionListener(e -> dispose());
        btns.add(load);
        btns.add(apply);
        btns.add(close);
        bottom.add(btns, BorderLayout.SOUTH);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);
        updateSelLabel();
    }

    private int[] place(int idx) {
        if (idx == DIST) return model.dist;
        if (idx == NEXT) return model.next;
        return null;  // 화살표/차선은 특수
    }

    private void bump(int d) {
        int[] p = place(sel);
        if (p == null) return;
        p[2] += d;
        HudLayout.clampPlace(p);
        canvas.repaint();
        updateSelLabel();
    }

    private void updateSelLabel() {
        if (sel == ARROW) selLabel.setText("선택: 화살표(오프셋 " + model.boxDx + "," + model.boxDy + ")");
        else if (sel == LANE) selLabel.setText("선택: 차선 (top " + model.lane[0] + " left " + model.lane[2] + ")");
        else {
            int[] p = place(sel);
            selLabel.setText("선택: " + NAMES[sel] + "  (x=" + p[0] + " y=" + p[1] + " 크기=" + p[2] + ")");
        }
    }

    private Rectangle rectOf(int idx) {
        if (idx == ARROW) {
            int x = ARROW_X + model.boxDx, y = ARROW_Y + model.boxDy;
            return new Rectangle(MARGIN + x * SC, MARGIN + y * SC, 13 * SC, 13 * SC);
        }
        if (idx == LANE) {
            int l = model.lane[2], t = model.lane[0], w = model.lane[3] - model.lane[2], h = model.lane[1] - model.lane[0];
            return new Rectangle(MARGIN + l * SC, MARGIN + t * SC, Math.max(20, w * SC), Math.max(10, h * SC));
        }
        int[] p = place(idx);
        int w = (int) (SAMPLE[idx].length() * p[2] * 0.52);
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
                    System.arraycopy(m.next, 0, model.next, 0, 3);
                    System.arraycopy(m.lane, 0, model.lane, 0, 5);
                    model.boxDx = m.boxDx;
                    model.boxDy = m.boxDy;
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

            // 고정 참고(클러스터 폰트, 옮길 수 없음): 흐리게
            g2.setColor(new Color(0x6a, 0x72, 0x7a));
            g2.setFont(getFont().deriveFont(16f));
            g2.drawString("성석삼거리 / 고봉동", MARGIN + 150, MARGIN + 150);
            g2.drawString("도착시간 16:32", MARGIN + 300 * SC / 3, MARGIN + 60);
            g2.drawString("남은거리 4.3km", MARGIN + 300 * SC / 3, MARGIN + 90);
            g2.setColor(new Color(0x55, 0x5c, 0x63));
            g2.setFont(getFont().deriveFont(11f));
            g2.drawString("(고정 · 클러스터 폰트)", MARGIN + 300 * SC / 3, MARGIN + 40);

            // 드래그 요소
            for (int i = 0; i < NDRAG; i++) {
                Rectangle r = rectOf(i);
                Color c = i == sel ? new Color(0xF2, 0xB2, 0x3A) : new Color(0xE6, 0xE6, 0xE6);
                g2.setColor(c);
                if (i == LANE) {
                    g2.drawRect(r.x, r.y, r.width, r.height);
                    g2.setFont(getFont().deriveFont(12f));
                    g2.drawString("차선", r.x + 4, r.y + 14);
                } else {
                    int fs = i == ARROW ? 20 : place(i)[2] * SC * 2 / 3;
                    g2.setFont(getFont().deriveFont((float) Math.max(11, fs)));
                    g2.drawString(SAMPLE[i], r.x, r.y + r.height);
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
