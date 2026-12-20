package com.local.mangareader;

import android.content.Context;
import android.graphics.*;
import android.util.LruCache;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.OverScroller;
import java.util.HashSet;
import java.util.List;
import java.util.function.IntConsumer;

final class StripReader extends View {
    interface PositionListener {
        void moved(int page, int offset);
    }

    PinMenu pins;
    private Pin initialPin;
    private final List<Page> pages;
    private final float[] tops;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final OverScroller fling;
    private final ScaleGestureDetector pinch;
    private final GestureDetector drag;
    private final LruCache<Integer, Bitmap> cache = new LruCache<Integer, Bitmap>(
            (int) Math.min(52L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 5)) {
        @Override protected int sizeOf(Integer key, Bitmap bitmap) {
            return bitmap.getAllocationByteCount();
        }
    };
    private final HashSet<Integer> pending = new HashSet<>();
    private final HashSet<Integer> failed = new HashSet<>();
    private final IntConsumer load;
    private final PositionListener position;
    private final Runnable chrome;
    private final Runnable finish;
    private final String finishText;
    private final float density;
    private int initialPage, initialOffset;
    private float zoom = 1, x, y, lastFocusX, lastFocusY;
    private boolean multitouch;

    StripReader(Context context, List<Page> pages, int page, int offset, Pin initialPin, IntConsumer load,
                PositionListener position, Runnable chrome, String finishText, Runnable finish) {
        super(context);
        this.pages = pages;
        this.load = load;
        this.position = position;
        this.chrome = chrome;
        this.finish = finish;
        this.finishText = finishText;
        initialPage = page;
        initialOffset = offset;
        this.initialPin = initialPin;
        density = getResources().getDisplayMetrics().density;
        tops = new float[pages.size() + 1];
        fling = new OverScroller(context);
        setClickable(true);
        setFocusable(true);
        drag = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) {
                fling.forceFinished(true);
                return true;
            }
            @Override public boolean onScroll(MotionEvent down, MotionEvent now, float dx, float dy) {
                move(x + dx, y + dy);
                return true;
            }
            @Override public boolean onFling(MotionEvent down, MotionEvent up, float vx, float vy) {
                fling.fling(Math.round(x), Math.round(y), (int) -vx, (int) -vy, 0, Math.round(maxX()),
                    0, Math.round(maxY()));
                postInvalidateOnAnimation();
                return true;
            }
            @Override public void onLongPress(MotionEvent event) {
                if (isAttachedToWindow()) pinAt(event.getX(), event.getY(), true);
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent event) {
                if (!isAttachedToWindow()) return true;
                float top = endButtonTop();
                if (event.getY() >= top && event.getY() <= top + dp(48)) {
                    finish.run();
                    return true;
                }
                return performClick();
            }
            @Override public boolean onDoubleTap(MotionEvent event) {
                scaleAt(zoom != 1 ? 1 : 2.5f, event.getX(), event.getY(), event.getX(), event.getY());
                return true;
            }
        });

        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector detector) {
                lastFocusX = detector.getFocusX();
                lastFocusY = detector.getFocusY();
                return true;
            }
            @Override public boolean onScale(ScaleGestureDetector detector) {
                scaleAt(zoom * detector.getScaleFactor(), lastFocusX, lastFocusY,
                    detector.getFocusX(), detector.getFocusY());
                lastFocusX = detector.getFocusX();
                lastFocusY = detector.getFocusY();
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
    }

    private float dp(float value) { return density * value; }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        if (width <= 0 || height <= 0) return;
        if (oldWidth == width && oldWidth > 0) {
            move(x, y);
            return;
        }
        fling.forceFinished(true);
        int anchor = oldWidth > 0 ? pageAt(y / zoom) : initialPage;
        float offset = oldWidth > 0 ? (y / zoom - tops[anchor]) * width / oldWidth : initialOffset;
        if (initialPin != null) {
            offset = initialPin.scrollOffset(pages.get(anchor), width, height);
            initialPin = null;
        }
        for (int index = 0; index < pages.size(); index++) {
            Page page = pages.get(index);
            tops[index + 1] = tops[index] + Math.max(1, (float) width * page.height / page.width);
        }
        float start = (tops[anchor] + Math.min(offset, tops[anchor + 1] - tops[anchor] - 1)) * zoom;
        move(0, start);
    }

    void pinCenter(boolean configure) {
        float bottom = Math.min(getHeight(), tops[pages.size()] * zoom - y);
        pinAt(getWidth() / 2f, bottom / 2, configure);
    }

    private void pinAt(float px, float py, boolean configure) {
        fling.forceFinished(true);
        float left = Math.max(0, getWidth() * (1 - zoom) / 2) - x;
        float localX = (px - left) / (getWidth() * zoom);
        float position = (py + y) / zoom;
        if (localX < 0 || localX > 1 || position >= tops[pages.size()]) return;
        int index = pageAt(position);
        pins.place(index, localX, (position - tops[index]) / (tops[index + 1] - tops[index]), configure);
    }

    void jump(int page) {
        fling.forceFinished(true);
        move(x, tops[page] * zoom);
    }

    void deliver(int index, Bitmap bitmap) {
        pending.remove(index);
        if (bitmap == null) failed.add(index);
        else cache.put(index, bitmap);
        invalidate();
    }

    private int pageAt(float position) {
        int low = 0, high = pages.size() - 1;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (tops[mid + 1] <= position) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    private float endButtonTop() { return tops[pages.size()] * zoom - y + dp(12); }

    private float maxX() { return Math.max(0, getWidth() * (zoom - 1)); }

    private float maxY() {
        return Math.max(tops[pages.size() - 1] * zoom,
            tops[pages.size()] * zoom + dp(72) - getHeight());
    }

    private void move(float targetX, float targetY) {
        x = Math.max(0, Math.min(maxX(), targetX));
        y = Math.max(0, Math.min(maxY(), targetY));
        int page = pageAt(y / zoom);
        int offset = Math.round(Math.min(tops[page + 1] - tops[page] - 1, y / zoom - tops[page]));
        String description = "Страница " + (page + 1) + " из " + pages.size();
        if (!description.contentEquals(getContentDescription() == null ? "" : getContentDescription()))
            setContentDescription(description);
        position.moved(page, offset);
        invalidate();
    }

    private void scaleAt(float target, float fromX, float fromY, float toX, float toY) {
        fling.forceFinished(true);
        float next = Math.max(.5f, Math.min(4, target));
        float ratio = next / zoom;
        float margin = Math.max(0, getWidth() * (1 - zoom) / 2);
        zoom = next;
        move((x + fromX - margin) * ratio - toX, (y + fromY) * ratio - toY);
    }

    @Override public void computeScroll() {
        if (fling.computeScrollOffset()) {
            move(fling.getCurrX(), fling.getCurrY());
            postInvalidateOnAnimation();
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int first = pageAt(y / zoom), last = pageAt((y + getHeight()) / zoom);
        for (int index = first; index <= last; index++) {
            float top = tops[index] * zoom - y;
            float bottom = tops[index + 1] * zoom - y;
            Bitmap bitmap = cache.get(index);
            if (bitmap != null) {
                float left = Math.max(0, getWidth() * (1 - zoom) / 2) - x;
                rect.set(left, top, left + getWidth() * zoom, bottom);
                canvas.drawBitmap(bitmap, null, rect, paint);
            } else {
                request(index);
                drawLabel(canvas, failed.contains(index) ? "Не удалось открыть страницу" : "Загрузка…",
                    (Math.max(0, top) + Math.min(getHeight(), bottom)) / 2, ReaderStyle.MUTED);
            }
        }
        request(last + 1);
        request(first - 1);
        float top = endButtonTop();
        if (top < getHeight()) {
            rect.set(dp(16), top, getWidth() - dp(16), top + dp(48));
            paint.setColor(ReaderStyle.ACCENT);
            canvas.drawRoundRect(rect, dp(12), dp(12), paint);
            drawLabel(canvas, finishText, top + dp(28), ReaderStyle.DARK);
        }
    }

    private void request(int index) {
        if (index >= 0 && index < pages.size() && cache.get(index) == null
                && !failed.contains(index) && pending.size() < 3 && pending.add(index)) load.accept(index);
    }

    private void drawLabel(Canvas canvas, String text, float baseline, int color) {
        paint.setTextSize(14 * getResources().getDisplayMetrics().scaledDensity);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(color);
        canvas.drawText(text, getWidth() / 2f, baseline, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) multitouch = false;
        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            multitouch = true;
            fling.forceFinished(true);
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            drag.onTouchEvent(cancel);
            cancel.recycle();
        }
        pinch.onTouchEvent(event);
        if (!multitouch) drag.onTouchEvent(event);
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        chrome.run();
        return true;
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setScrollable(true);
        if (y < maxY()) info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
        if (y > 0) info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
        if (endButtonTop() < getHeight())
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.button1, finishText));
    }

    @Override public boolean performAccessibilityAction(int action, android.os.Bundle arguments) {
        if (action == android.R.id.button1 && endButtonTop() < getHeight()) { finish.run(); return true; }
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
            fling.forceFinished(true);
            move(x, y + getHeight() * (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? .85f : -.85f));
            return true;
        }
        return super.performAccessibilityAction(action, arguments);
    }
}
