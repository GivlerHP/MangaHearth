package com.local.mangareader;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.SeekBar;
import java.util.Collections;
import java.util.List;

final class ChapterProgress extends SeekBar {
    private final ReaderActivity host;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int touchSlop;
    private List<Pin> pins = Collections.emptyList();
    private List<PinGroup> groups = Collections.emptyList();
    private PinGroup pressedGroup;
    private MotionEvent down;

    ChapterProgress(ReaderActivity host) {
        super(host);
        this.host = host;
        touchSlop = ViewConfiguration.get(host).getScaledTouchSlop();
        setPadding(host.style.dp(16), host.style.dp(16), host.style.dp(16), 0);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setFakeBoldText(true);
    }

    void setPins(List<Pin> pins) {
        this.pins = pins;
        layoutPins();
        invalidate();
    }

    private void layoutPins() {
        int width = Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
        groups = PinGroup.layout(pins, getMax(), width, host.style.dp(26));
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        layoutPins();
    }

    private float center(PinGroup group) {
        return isLayoutRtl() ? getWidth() - getPaddingRight() - group.position
            : getPaddingLeft() + group.position;
    }

    private boolean isLayoutRtl() {
        return getLayoutDirection() == LAYOUT_DIRECTION_RTL;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float y = host.style.dp(11);
        for (PinGroup group : groups) {
            float x = center(group);
            int count = group.pins.size();
            paint.setColor(Pin.COLORS[group.pins.get(0).category]);
            if (count == 1) {
                canvas.drawCircle(x, y, host.style.dp(4), paint);
            } else {
                float radius = host.style.dp(9);
                float halfWidth = host.style.dp(count > 9 ? 12 : 9);
                canvas.drawRoundRect(x - halfWidth, y - radius, x + halfWidth, y + radius,
                    radius, radius, paint);
                paint.setColor(ReaderStyle.BG);
                paint.setTextSize(host.style.dp(10));
                canvas.drawText(count > 99 ? "99+" : Integer.toString(count), x,
                    y - (paint.ascent() + paint.descent()) / 2, paint);
            }
        }
    }

    private PinGroup hit(MotionEvent event) {
        if (event.getY() > host.style.dp(22)) return null;
        PinGroup nearest = null;
        float distance = host.style.dp(18);
        for (PinGroup group : groups) {
            float dx = Math.abs(event.getX() - center(group));
            if (dx < distance) {
                distance = dx;
                nearest = group;
            }
        }
        return nearest;
    }

    // Delay seeking only for a possible marker tap. Dragging still uses the native slider.
    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            resetTouch();
            pressedGroup = hit(event);
            if (pressedGroup != null) {
                down = MotionEvent.obtain(event);
                return true;
            }
        }
        if (down != null) {
            if (action == MotionEvent.ACTION_CANCEL) {
                resetTouch();
                return true;
            }
            if (Math.hypot(event.getX() - down.getX(), event.getY() - down.getY()) <= touchSlop) {
                if (action == MotionEvent.ACTION_UP) {
                    PinGroup selected = pressedGroup;
                    resetTouch();
                    host.pins.showGroup(selected);
                }
                return true;
            }
            super.onTouchEvent(down);
            resetTouch();
        }
        return super.onTouchEvent(event);
    }

    private void resetTouch() {
        if (down != null) down.recycle();
        down = null;
        pressedGroup = null;
    }

    @Override protected void onDetachedFromWindow() {
        resetTouch();
        super.onDetachedFromWindow();
    }
}
