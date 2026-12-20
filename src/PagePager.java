package com.local.mangareader;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.util.LruCache;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import java.util.HashSet;
import java.util.List;
import java.util.function.IntConsumer;

final class PagePager extends View {
    PinMenu pins;
    private final List<Page> pages;
    private final boolean rtl;
    private final IntConsumer onPage;
    private final IntConsumer load;
    private final Runnable onChrome;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF bounds = new RectF();
    private final LruCache<Integer, Bitmap> bitmaps = new LruCache<Integer, Bitmap>(bitmapBudget()) {
        @Override protected int sizeOf(Integer key, Bitmap bitmap) {
            return bitmap.getAllocationByteCount();
        }
    };
    private final HashSet<Integer> pending = new HashSet<>();
    private final HashSet<Integer> failed = new HashSet<>();
    private final GestureDetector taps;
    private final ScaleGestureDetector pinch;
    private final int touchSlop;
    private int page;
    private float zoom = 1, panX, panY, shift;
    private float downX, downY, lastX, lastY, focusX, focusY;
    private boolean multiTouch, dragged;
    private VelocityTracker velocity;
    private ValueAnimator animation;

    PagePager(Context context, List<Page> pages, int page, boolean rtl, IntConsumer load,
              IntConsumer onPage, Runnable onChrome) {
        super(context);
        this.pages = pages;
        this.page = page;
        this.rtl = rtl;
        this.load = load;
        this.onPage = onPage;
        this.onChrome = onChrome;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setFocusable(true);
        describePage();
        setClickable(true);
        taps = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) { return true; }
            @Override public void onLongPress(MotionEvent event) {
                if (isAttachedToWindow() && bounds.contains(event.getX(), event.getY()))
                    pinAt(event.getX(), event.getY(), true);
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent event) {
                if (!isAttachedToWindow()) return true;
                float fraction = event.getX() / getWidth();
                if (zoom > 1 || fraction >= .28f && fraction <= .72f) return performClick();
                step((fraction < .28f ? -1 : 1) * spatialOrder());
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent event) {
                setZoom(zoom != 1 ? 1 : 2.5f, event.getX(), event.getY(), event.getX(), event.getY());
                return true;
            }
        });
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector detector) {
                focusX = detector.getFocusX();
                focusY = detector.getFocusY();
                return true;
            }
            @Override public boolean onScale(ScaleGestureDetector detector) {
                setZoom(zoom * detector.getScaleFactor(), focusX, focusY,
                    detector.getFocusX(), detector.getFocusY());
                focusX = detector.getFocusX();
                focusY = detector.getFocusY();
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
    }

    private static int bitmapBudget() {
        return (int) Math.min(64L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 5);
    }

    void prefetch() {
        request(page);
        request(page + 1);
        request(page - 1);
    }

    private void request(int index) {
        if (index >= 0 && index < pages.size() && bitmaps.get(index) == null
                && !failed.contains(index) && pending.add(index)) load.accept(index);
    }

    void deliver(int index, Bitmap bitmap) {
        pending.remove(index);
        if (bitmap != null) bitmaps.put(index, bitmap);
        else failed.add(index);
        invalidate();
    }

    private int spatialOrder() { return rtl ? -1 : 1; }

    void step(int direction) {
        if (animation != null) return;
        int target = page + direction;
        if (target < 0 || target >= pages.size()) {
            settle(0, page);
            return;
        }
        if (zoom > 1) setZoom(1, 0, 0, 0, 0);
        settle(-direction * spatialOrder() * getWidth(), target);
    }

    void jump(int target) {
        if (animation != null) {
            animation.removeAllListeners();
            animation.cancel();
            animation = null;
        }
        shift = 0;
        if (zoom > 1) setZoom(1, 0, 0, 0, 0);
        select(target);
    }

    private void settle(float end, int target) {
        if (shift == end) {
            select(target);
            return;
        }
        animation = ValueAnimator.ofFloat(shift, end);
        animation.setInterpolator(new DecelerateInterpolator());
        animation.setDuration(220);
        animation.addUpdateListener(value -> {
            shift = (float) value.getAnimatedValue();
            invalidate();
        });
        animation.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animator) {
                animation = null;
                shift = 0;
                select(target);
            }
        });
        animation.start();
    }

    private void select(int target) {
        if (page != target) {
            page = target;
            describePage();
            onPage.accept(page);
        }
        prefetch();
        invalidate();
    }

    private void describePage() {
        setContentDescription("Страница " + (page + 1) + " из " + pages.size());
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setScrollable(true);
        if (page + 1 < pages.size()) info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
        if (page > 0) info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
    }

    @Override public boolean performAccessibilityAction(int action, android.os.Bundle arguments) {
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) { step(1); return true; }
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) { step(-1); return true; }
        return super.performAccessibilityAction(action, arguments);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int side = shift > 0 ? -1 : 1;
        if (shift != 0) drawPage(canvas, page + side * spatialOrder(), shift + side * getWidth(), false);
        drawPage(canvas, page, shift, true);
    }

    private void drawPage(Canvas canvas, int index, float offset, boolean active) {
        if (index < 0 || index >= pages.size()) return;
        Bitmap bitmap = bitmaps.get(index);
        if (bitmap == null) {
            paint.setColor(ReaderStyle.MUTED);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(14 * getResources().getDisplayMetrics().scaledDensity);
            canvas.drawText(failed.contains(index) ? "Не удалось открыть страницу" : "Загрузка страницы…",
                getWidth() / 2f + offset, getHeight() / 2f, paint);
            return;
        }
        Page entry = pages.get(index);
        float scale = fit(entry) * (active ? zoom : Math.min(zoom, 1));
        float width = entry.width * scale, height = entry.height * scale;
        float left = (getWidth() - width) / 2 + offset + (active ? panX : 0);
        float top = (getHeight() - height) / 2 + (active ? panY : 0);
        bounds.set(left, top, left + width, top + height);
        canvas.drawBitmap(bitmap, null, bounds, paint);
    }

    void pinCenter(boolean configure) {
        pinAt(getWidth() / 2f, getHeight() / 2f, configure);
    }

    private void pinAt(float x, float y, boolean configure) {
        if (animation != null || bitmaps.get(page) == null || bounds.isEmpty()) return;
        pins.place(page, (x - bounds.left) / bounds.width(), (y - bounds.top) / bounds.height(), configure);
    }

    private float fit(Page entry) {
        return Math.min((float) getWidth() / entry.width, (float) getHeight() / entry.height);
    }

    private void setZoom(float target, float fromX, float fromY, float toX, float toY) {
        float next = clamp(target, .5f, 4);
        float ratio = next / zoom;
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        panX = toX - cx - (fromX - cx - panX) * ratio;
        panY = toY - cy - (fromY - cy - panY) * ratio;
        zoom = next;
        clampPan();
        invalidate();
    }

    private void clampPan() {
        Page entry = pages.get(page);
        float scale = fit(entry) * zoom;
        float x = Math.max(0, (entry.width * scale - getWidth()) / 2);
        float y = Math.max(0, (entry.height * scale - getHeight()) / 2);
        panX = clamp(panX, -x, x);
        panY = clamp(panY, -y, y);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        clampPan();
    }

    @Override public boolean performClick() {
        super.performClick();
        onChrome.run();
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (animation != null) return false;
            multiTouch = dragged = false;
            downX = lastX = event.getX();
            downY = lastY = event.getY();
            velocity = VelocityTracker.obtain();
        }
        if (velocity == null) return false;
        velocity.addMovement(event);
        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            multiTouch = true;
            shift = 0;
            cancelTap(event);
        }
        pinch.onTouchEvent(event);
        if (!multiTouch && action == MotionEvent.ACTION_MOVE) {
            float dx = event.getX() - downX, dy = event.getY() - downY;
            if (!dragged && Math.hypot(dx, dy) > touchSlop) {
                dragged = true;
                cancelTap(event);
            }
            if (dragged && zoom > 1) {
                panX += event.getX() - lastX;
                panY += event.getY() - lastY;
                clampPan();
            } else if (dragged && (shift != 0 || Math.abs(dx) > Math.abs(dy))) {
                int adjacent = page + (dx > 0 ? -1 : 1) * spatialOrder();
                shift = clamp(dx, -getWidth(), getWidth());
                if (adjacent < 0 || adjacent >= pages.size()) shift *= .2f;
            }
            lastX = event.getX();
            lastY = event.getY();
            invalidate();
        }
        if (!multiTouch && !dragged) taps.onTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            velocity.computeCurrentVelocity(1000);
            float speed = velocity.getXVelocity();
            if (action == MotionEvent.ACTION_UP && shift != 0 && (Math.abs(shift) > getWidth() * .25f
                    || Math.abs(shift) > touchSlop * 2 && speed * Math.signum(shift) > 650)) {
                step((shift < 0 ? 1 : -1) * spatialOrder());
            } else if (shift != 0) settle(0, page);
            velocity.recycle();
            velocity = null;
        }
        return true;
    }

    private void cancelTap(MotionEvent event) {
        MotionEvent cancel = MotionEvent.obtain(event);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        taps.onTouchEvent(cancel);
        cancel.recycle();
    }

    @Override protected void onDetachedFromWindow() {
        if (animation != null) {
            animation.removeAllListeners();
            animation.cancel();
            animation = null;
        }
        if (velocity != null) {
            velocity.recycle();
            velocity = null;
        }
        super.onDetachedFromWindow();
    }
}
