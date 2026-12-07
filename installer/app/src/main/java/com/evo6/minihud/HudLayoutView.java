package com.evo6.minihud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

import com.evo6.minihud.core.HudLayout;

/**
 * CarPlay HUD 캔버스 숫자 배치를 드래그로 맞추는 커스텀 뷰(안드로이드).
 * 평면(221×158)을 화면 폭에 맞춰 키우고, 거리·도착시간·남은거리·다음턴·화살표(오프셋)를 끌어 옮긴다.
 * 값은 {@link HudLayout} 에 반영되고, 상위 다이얼로그가 {@code HudLayoutEngine} 로 헤드유닛에 적용한다.
 */
public final class HudLayoutView extends View {
    private static final int AW = HudLayout.PLANE_W, AH = HudLayout.PLANE_H;
    private static final int ARROW_X = 30, ARROW_Y = 52;
    private static final String[] NAMES = {"거리", "도착시간", "남은거리", "다음턴", "화살표(오프셋)"};
    private static final String[] SAMPLE = {"165m", "16:32", "4.3km", "← 1.4km", "▲"};

    private HudLayout model = new HudLayout();
    private int sel = 0;
    private float grabDx, grabDy;
    private Runnable onChange;

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selP = new Paint(Paint.ANTI_ALIAS_FLAG);

    public HudLayoutView(Context c) {
        super(c);
        model.canvas = true;
        bg.setColor(Color.rgb(0x10, 0x14, 0x18));
        border.setColor(Color.rgb(0x3a, 0x40, 0x48));
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(2f);
        selP.setColor(Color.argb(140, 0xF2, 0xB2, 0x3A));
        selP.setStyle(Paint.Style.STROKE);
        selP.setStrokeWidth(2f);
        text.setColor(Color.rgb(0xE6, 0xE6, 0xE6));
    }

    public void setOnChange(Runnable r) { onChange = r; }
    public HudLayout getModel() { return model; }

    public void setModel(HudLayout m) {
        model = m;
        invalidate();
        notifyChange();
    }

    public int getSel() { return sel; }

    public String selInfo() {
        int[] p = place(sel);
        if (p == null) return "선택: 화살표(오프셋 " + model.boxDx + "," + model.boxDy + ")";
        return "선택: " + NAMES[sel] + "  (x=" + p[0] + " y=" + p[1] + " 크기=" + p[2] + ")";
    }

    public void bumpSize(int d) {
        int[] p = place(sel);
        if (p == null) return;
        p[2] += d;
        HudLayout.clampPlace(p);
        invalidate();
        notifyChange();
    }

    private void notifyChange() { if (onChange != null) onChange.run(); }

    private int[] place(int idx) {
        switch (idx) {
            case 0: return model.dist;
            case 1: return model.eta;
            case 2: return model.rem;
            case 3: return model.next;
            default: return null;
        }
    }

    // 평면 1px → 화면 px (폭/높이에 맞춰 균일 스케일)
    private float scale() {
        int m = margin();
        float sx = (getWidth() - 2f * m) / AW;
        float sy = (getHeight() - 2f * m) / AH;
        return Math.max(1f, Math.min(sx, sy));
    }
    private int margin() { return (int) (10 * getResources().getDisplayMetrics().density); }

    // 요소의 화면 사각형 [l, t, r, b]
    private float[] rectOf(int idx, float sc, int m) {
        int x, y, size;
        float w, h;
        if (idx == 4) {
            x = ARROW_X + model.boxDx; y = ARROW_Y + model.boxDy; size = 26;
            w = size * sc * 0.5f; h = size * sc * 0.5f;
        } else {
            int[] p = place(idx);
            x = p[0]; y = p[1]; size = p[2];
            w = Math.max(14f, SAMPLE[idx].length() * size * sc * 0.28f);
            h = size * sc * 0.5f;
        }
        float l = m + x * sc, t = m + y * sc;
        return new float[]{l, t, l + w, t + h};
    }

    @Override protected void onDraw(Canvas cv) {
        float sc = scale();
        int m = margin();
        cv.drawRect(m, m, m + AW * sc, m + AH * sc, bg);
        cv.drawRect(m, m, m + AW * sc, m + AH * sc, border);
        boolean on = model.canvas;
        for (int i = 0; i < 5; i++) {
            float[] r = rectOf(i, sc, m);
            boolean drawn = i == 4 || place(i)[2] > 0;
            text.setColor(i == sel ? Color.rgb(0xF2, 0xB2, 0x3A)
                    : drawn && on ? Color.rgb(0xE6, 0xE6, 0xE6) : Color.rgb(0x7a, 0x82, 0x8a));
            float fs = i == 4 ? 20 * sc / 3 : place(i)[2] * sc * 0.6f;
            text.setTextSize(Math.max(14f, fs));
            cv.drawText(SAMPLE[i], r[0], r[3], text);
            if (i == sel) cv.drawRect(r[0] - 3, r[1] - 3, r[2] + 3, r[3] + 3, selP);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float sc = scale();
        int m = margin();
        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            for (int i = 4; i >= 0; i--) {
                float[] r = rectOf(i, sc, m);
                if (e.getX() >= r[0] - 12 && e.getX() <= r[2] + 12 && e.getY() >= r[1] - 12 && e.getY() <= r[3] + 12) {
                    sel = i;
                    grabDx = e.getX() - r[0];
                    grabDy = e.getY() - r[1];
                    invalidate();
                    notifyChange();
                    return true;
                }
            }
            return true;
        }
        if (e.getAction() == MotionEvent.ACTION_MOVE) {
            int px = Math.round((e.getX() - grabDx - m) / sc);
            int py = Math.round((e.getY() - grabDy - m) / sc);
            if (sel == 4) {
                model.boxDx = clamp(px - ARROW_X, -80, 80);
                model.boxDy = clamp(py - ARROW_Y, -80, 80);
            } else {
                int[] p = place(sel);
                p[0] = px; p[1] = py;
                HudLayout.clampPlace(p);
            }
            invalidate();
            notifyChange();
            return true;
        }
        return super.onTouchEvent(e);
    }

    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : v > hi ? hi : v; }
}
