package com.evo6.minihud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

import com.evo6.minihud.core.HudLayout;

/**
 * CarPlay HUD 레이아웃 드래그 편집기 뷰(안드로이드).
 * 드래그: 거리 · 도착시간(시계) · 남은거리(깃발) · 다음턴 · 화살표(오프셋) · 차선.
 * 고정 참고(옮길 수 없음, 클러스터 폰트): 도로명 — 흐리게.
 */
public final class HudLayoutView extends View {
    private static final int AW = HudLayout.PLANE_W, AH = HudLayout.PLANE_H;
    private static final int ARROW_X = 30, ARROW_Y = 52;
    private static final int DIST = 0, ETA = 1, REM = 2, NEXT = 3, ARROW = 4, LANE = 5, DIV = 6, DIVR = 7,
            LIMIT = 8, CAM = 9, SEC = 10, NDRAG = 11;
    private static final String[] NAMES = {"거리", "도착시간", "남은거리", "다음턴", "화살표(오프셋)", "차선", "구분선", "구분선 끝",
            "제한속도", "카메라", "구간단속"};
    private static final String[] SAMPLE = {"165m", "16:32", "4.3km", "← 1.4km", "▲", "", "", "", "60", "320m", "구간"};

    private HudLayout model = new HudLayout();
    private int sel = 0;
    private float grabDx, grabDy;
    private Runnable onChange;

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ref = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selP = new Paint(Paint.ANTI_ALIAS_FLAG);

    public HudLayoutView(Context c) {
        super(c);
        model.canvas = true;
        model.zoned = true;
        bg.setColor(Color.rgb(0x10, 0x14, 0x18));
        border.setColor(Color.rgb(0x3a, 0x40, 0x48));
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(2f);
        ref.setColor(Color.rgb(0x6a, 0x72, 0x7a));
        icon.setStyle(Paint.Style.STROKE);
        icon.setStrokeWidth(2.5f);
        selP.setColor(Color.argb(140, 0xF2, 0xB2, 0x3A));
        selP.setStyle(Paint.Style.STROKE);
        selP.setStrokeWidth(2f);
        text.setColor(Color.rgb(0xE6, 0xE6, 0xE6));
    }

    public void setOnChange(Runnable r) { onChange = r; }
    public HudLayout getModel() { return model; }

    public void setModel(HudLayout m) {
        model = m;
        model.canvas = true;
        model.zoned = true;
        invalidate();
        notifyChange();
    }

    public String selInfo() {
        if (sel == ARROW) return "선택: 화살표(오프셋 " + model.boxDx + "," + model.boxDy + " · 크기 " + model.arrowScale + "%)";
        if (sel == DIV || sel == DIVR) return "선택: 구분선 (y=" + model.divider[1] + " · 길이 " + (model.divider[2] - model.divider[0]) + " · 두께 " + model.divider[3] + ")  [＋/－ 두께, 끝점 드래그=길이]";
        if (sel == LANE) return "선택: 차선 (top " + model.lane[0] + " left " + model.lane[2] + ")";
        int[] p = place(sel);
        return "선택: " + NAMES[sel] + "  (x=" + p[0] + " y=" + p[1] + " 크기=" + p[2] + ")";
    }

    public void bumpSize(int d) {
        if (sel == ARROW) {
            model.arrowScale = clamp(model.arrowScale + (d > 0 ? 10 : -10), 40, 250);
        } else if (sel == DIV || sel == DIVR) {
            model.divider[3] = clamp(model.divider[3] + (d > 0 ? 1 : -1), 1, 20);  // 두께
        } else if (sel == LANE) {
            int g = d > 0 ? 6 : -6;
            model.lane[1] = clamp(model.lane[1] + g, model.lane[0] + 10, AH);
            model.lane[3] = clamp(model.lane[3] + g * 2, model.lane[2] + 20, AW);
            model.lane[4] = Math.max(10, model.lane[4] + (d > 0 ? 3 : -3));
        } else {
            int[] p = place(sel);
            if (p == null) return;
            p[2] += d;
            HudLayout.clampPlace(p);
        }
        invalidate();
        notifyChange();
    }

    private void notifyChange() { if (onChange != null) onChange.run(); }

    private int[] place(int idx) {
        if (idx == DIST) return model.dist;
        if (idx == ETA) return model.eta;
        if (idx == REM) return model.rem;
        if (idx == NEXT) return model.next;
        if (idx == LIMIT) return model.adasLimit;
        if (idx == CAM) return model.adasCam;
        if (idx == SEC) return model.adasSec;
        return null;
    }

    private float scale() {
        int m = margin();
        float sx = (getWidth() - 2f * m) / AW;
        float sy = (getHeight() - 2f * m) / AH;
        return Math.max(1f, Math.min(sx, sy));
    }
    private int margin() { return (int) (10 * getResources().getDisplayMetrics().density); }

    private float[] rectOf(int idx, float sc, int m) {
        if (idx == ARROW) {
            float x = ARROW_X + model.boxDx, y = ARROW_Y + model.boxDy;
            float sz = Math.max(6f, 13 * model.arrowScale / 100f);
            return new float[]{m + x * sc, m + y * sc, m + x * sc + sz * sc, m + y * sc + sz * sc};
        }
        if (idx == LANE) {
            float l = model.lane[2], t = model.lane[0], w = model.lane[3] - model.lane[2], h = model.lane[1] - model.lane[0];
            return new float[]{m + l * sc, m + t * sc, m + (l + w) * sc, m + (t + h) * sc};
        }
        if (idx == DIV) {
            float x0 = model.divider[0], y = model.divider[1], x1 = model.divider[2];
            float th = Math.max(4f, model.divider[3] * sc);
            return new float[]{m + x0 * sc, m + y * sc - th / 2, m + x1 * sc, m + y * sc + th / 2};
        }
        if (idx == DIVR) {
            float x1 = model.divider[2], y = model.divider[1];
            return new float[]{m + x1 * sc - 7, m + y * sc - 7, m + x1 * sc + 7, m + y * sc + 7};
        }
        int[] p = place(idx);
        float ic = (idx == ETA || idx == REM) ? p[2] * sc * 0.5f : 0;
        float w = Math.max(14f, SAMPLE[idx].length() * p[2] * sc * 0.28f) + ic;
        float h = p[2] * sc * 0.5f;
        return new float[]{m + p[0] * sc, m + p[1] * sc, m + p[0] * sc + w, m + p[1] * sc + h};
    }

    private void drawClock(Canvas cv, float x, float yBase, float s, int col) {
        icon.setColor(col);
        float d = s * 0.9f, cx = x + d / 2, cy = yBase - d / 2;
        cv.drawCircle(cx, cy, d / 2, icon);
        cv.drawLine(cx, cy, cx, cy - d / 3, icon);
        cv.drawLine(cx, cy, cx + d / 4, cy, icon);
    }
    private void drawFlag(Canvas cv, float x, float yBase, float s, int col) {
        icon.setColor(col);
        float pole = x + 1;
        cv.drawLine(pole, yBase, pole, yBase - s, icon);
        cv.drawLine(pole, yBase - s, pole + s * 0.75f, yBase - s + s * 0.25f, icon);
        cv.drawLine(pole + s * 0.75f, yBase - s + s * 0.25f, pole, yBase - s + s * 0.5f, icon);
    }

    @Override protected void onDraw(Canvas cv) {
        float sc = scale();
        int m = margin();
        cv.drawRect(m, m, m + AW * sc, m + AH * sc, bg);
        cv.drawRect(m, m, m + AW * sc, m + AH * sc, border);

        ref.setTextSize(Math.max(14f, 16 * sc / 3));
        cv.drawText("성석삼거리 / 고봉동", m + 150 * sc / 3, m + 150 * sc / 3, ref);       // 현재 도로명
        cv.drawText("↳ 성현로138", m + 150 * sc / 3, m + 320 * sc / 3, ref);          // 다음턴 도로명
        ref.setTextSize(Math.max(11f, 11 * sc / 3));
        cv.drawText("(현재·다음 도로명 고정 · 클러스터 폰트)", m + 150 * sc / 3, m + 132 * sc / 3, ref);

        for (int i = 0; i < NDRAG; i++) {
            float[] r = rectOf(i, sc, m);
            int col = i == sel ? Color.rgb(0xF2, 0xB2, 0x3A) : Color.rgb(0xE6, 0xE6, 0xE6);
            text.setColor(col);
            if (i == DIV) {
                float yc = m + model.divider[1] * sc;
                float th = Math.max(2f, model.divider[3] * sc);
                text.setStyle(Paint.Style.FILL);
                cv.drawRect(m + model.divider[0] * sc, yc - th / 2, m + model.divider[2] * sc, yc + th / 2, text);
                text.setTextSize(Math.max(11f, 11 * sc / 3));
                cv.drawText("구분선", m + model.divider[0] * sc, yc - th / 2 - 4, text);
            } else if (i == DIVR) {
                text.setStyle(Paint.Style.FILL);
                cv.drawRect(r[0], r[1], r[2], r[3], text);  // 우측 끝점 핸들(길이)
            } else if (i == LANE) {
                text.setStyle(Paint.Style.STROKE);
                cv.drawRect(r[0], r[1], r[2], r[3], text);
                text.setStyle(Paint.Style.FILL);
                text.setTextSize(Math.max(12f, 12 * sc / 3));
                cv.drawText("차선", r[0] + 4, r[1] + 16, text);
            } else if (i == ARROW) {
                text.setTextSize(Math.max(12f, 20 * sc / 3 * model.arrowScale / 100f));
                cv.drawText(SAMPLE[i], r[0], r[3], text);
            } else {
                float fs = place(i)[2] * sc * 0.6f;
                float tx = r[0];
                if (i == ETA) { drawClock(cv, r[0], r[3], fs, col); tx = r[0] + fs + 4; }
                else if (i == REM) { drawFlag(cv, r[0], r[3], fs, col); tx = r[0] + fs + 4; }
                text.setTextSize(Math.max(14f, fs));
                cv.drawText(SAMPLE[i], tx, r[3], text);
            }
            if (i == sel) cv.drawRect(r[0] - 3, r[1] - 3, r[2] + 3, r[3] + 3, selP);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float sc = scale();
        int m = margin();
        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            for (int i = NDRAG - 1; i >= 0; i--) {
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
                model.divider[2] = clamp(Math.round((e.getX() - m) / sc), model.divider[0] + 8, AW);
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
            invalidate();
            notifyChange();
            return true;
        }
        return super.onTouchEvent(e);
    }

    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : v > hi ? hi : v; }
}
