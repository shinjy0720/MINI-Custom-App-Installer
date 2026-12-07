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
 * CarPlay HUD 캔버스 숫자 배치를 드래그로 맞추는 편집기(PC).
 * 평면(221×158)을 키워 그리고, 거리·도착시간·남은거리·다음턴·화살표(오프셋)를 끌어 옮긴다.
 * "차에 적용"을 누르면 {@link HudLayoutEngine} 가 헤드유닛 스위치를 써서 플러그인이 ~2초 안에 반영한다.
 */
public final class HudLayoutDialog extends JDialog {
    private static final int SC = 3, MARGIN = 16;            // 평면 1px → 화면 3px
    private static final int AW = HudLayout.PLANE_W, AH = HudLayout.PLANE_H;
    private static final int ARROW_X = 30, ARROW_Y = 52;     // 화살표 기준점(오프셋 0,0일 때 표시 위치)

    private static final String[] NAMES = {"거리", "도착시간", "남은거리", "다음턴", "화살표(오프셋)"};
    private static final String[] SAMPLE = {"165m", "16:32", "4.3km", "← 1.4km", "▲"};

    private final transient ShellExec hu;
    private final transient Consumer<String> logf;
    private final HudLayout model = new HudLayout();
    private int sel = 0;
    private int grabDx, grabDy;

    private final Canvas canvas = new Canvas();
    private final JCheckBox cbCanvas = new JCheckBox("캔버스 켜기 (hud_canvas)", true);
    private final JLabel selLabel = new JLabel();

    public HudLayoutDialog(Window owner, ShellExec hu, Consumer<String> logf) {
        super(owner, "HUD 레이아웃 편집 (드래그)", ModalityType.MODELESS);
        this.hu = hu;
        this.logf = logf != null ? logf : s -> {};
        model.canvas = true;
        buildUi();
        setSize(AW * SC + 60, AH * SC + 150);
        setLocationRelativeTo(owner);
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        top.add(cbCanvas);
        cbCanvas.addActionListener(e -> { model.canvas = cbCanvas.isSelected(); canvas.repaint(); });
        root.add(top, BorderLayout.NORTH);

        root.add(canvas, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(6, 6));
        JPanel sizeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        sizeRow.add(selLabel);
        JButton minus = new JButton("글자 작게 −");
        JButton plus = new JButton("글자 크게 +");
        minus.addActionListener(e -> bumpSize(-3));
        plus.addActionListener(e -> bumpSize(+3));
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
        switch (idx) {
            case 0: return model.dist;
            case 1: return model.eta;
            case 2: return model.rem;
            case 3: return model.next;
            default: return null;  // 화살표: 오프셋
        }
    }

    private void bumpSize(int d) {
        int[] p = place(sel);
        if (p == null) return;            // 화살표는 크기 없음
        p[2] += d;
        HudLayout.clampPlace(p);
        canvas.repaint();
    }

    private void updateSelLabel() {
        int[] p = place(sel);
        selLabel.setText(p == null
                ? "선택: 화살표(오프셋 " + model.boxDx + "," + model.boxDy + ")"
                : "선택: " + NAMES[sel] + "  (x=" + p[0] + " y=" + p[1] + " 크기=" + p[2] + ")");
    }

    // 화면 좌표에서 각 요소의 사각형(히트테스트/그리기)
    private Rectangle rectOf(int idx) {
        int x, y, size;
        if (idx == 4) {
            x = ARROW_X + model.boxDx;
            y = ARROW_Y + model.boxDy;
            size = 26;
            int w = size, h = size;
            return new Rectangle(MARGIN + x * SC, MARGIN + y * SC, w * SC / 2, h * SC / 2);
        }
        int[] p = place(idx);
        x = p[0]; y = p[1]; size = p[2];
        int w = (int) (SAMPLE[idx].length() * size * 0.52);
        int h = size;
        return new Rectangle(MARGIN + x * SC, MARGIN + y * SC, Math.max(10, w * SC / 2), h * SC / 2);
    }

    private void doLoad() {
        logf.accept("· HUD 레이아웃: 현재값 불러오는 중…");
        new Thread(() -> {
            try {
                HudLayout m = new HudLayoutEngine(hu).read();
                SwingUtilities.invokeLater(() -> {
                    model.canvas = m.canvas;
                    model.zoned = m.zoned;
                    System.arraycopy(m.dist, 0, model.dist, 0, 3);
                    System.arraycopy(m.eta, 0, model.eta, 0, 3);
                    System.arraycopy(m.rem, 0, model.rem, 0, 3);
                    System.arraycopy(m.next, 0, model.next, 0, 3);
                    model.boxDx = m.boxDx;
                    model.boxDy = m.boxDy;
                    cbCanvas.setSelected(model.canvas);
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
                    for (int i = 4; i >= 0; i--) {   // 위에 그린 것부터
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
                    if (sel == 4) {
                        model.boxDx = clamp(px - ARROW_X, -80, 80);
                        model.boxDy = clamp(py - ARROW_Y, -80, 80);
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
            // 평면 경계
            g2.setColor(new Color(0x20, 0x26, 0x2c));
            g2.fillRect(MARGIN, MARGIN, AW * SC, AH * SC);
            g2.setColor(new Color(0x3a, 0x40, 0x48));
            g2.drawRect(MARGIN, MARGIN, AW * SC, AH * SC);

            boolean on = model.canvas;
            for (int i = 0; i < 5; i++) {
                Rectangle r = rectOf(i);
                boolean drawn = i == 4 || place(i)[2] > 0;
                Color c = i == sel ? new Color(0xF2, 0xB2, 0x3A)
                        : drawn && on ? new Color(0xE6, 0xE6, 0xE6) : new Color(0x7a, 0x82, 0x8a);
                g2.setColor(c);
                int fs = i == 4 ? 20 : place(i)[2] * SC * 2 / 3;
                g2.setFont(getFont().deriveFont((float) Math.max(11, fs)));
                g2.drawString(SAMPLE[i], r.x, r.y + r.height);
                if (i == sel) {
                    g2.setColor(new Color(0xF2, 0xB2, 0x3A, 90));
                    g2.drawRect(r.x - 2, r.y - 2, r.width + 4, r.height + 4);
                }
            }
        }
    }

    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : v > hi ? hi : v; }
}
