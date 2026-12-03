package de.teladi.btmaus;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

final class Touchpad extends TextView {
    private final float scale;
    private float lastX, lastY, remainderX, remainderY, scroll;
    private int fingers;

    Touchpad(Context context) {
        super(context);
        scale = 1 / getResources().getDisplayMetrics().density;
        setText("Touchpad\nEin Finger bewegt den Zeiger\nZwei Finger scrollen");
        setGravity(android.view.Gravity.CENTER);
        setTextSize(17);
        setTextColor(0xff143c47);
        setBackgroundColor(0xffdaedf2);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (fingers == 0 && action != MotionEvent.ACTION_DOWN) return true;
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                reset(event, -1);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                move(event, event.getActionIndex());
                reset(event, -1);
                break;
            case MotionEvent.ACTION_POINTER_UP:
                move(event, -1);
                reset(event, event.getActionIndex());
                break;
            case MotionEvent.ACTION_MOVE:
                move(event, -1);
                break;
            case MotionEvent.ACTION_UP:
                move(event, -1);
                endGesture();
                break;
            case MotionEvent.ACTION_CANCEL:
                endGesture();
                break;
            default:
                break;
        }
        return true;
    }

    void endGesture() {
        if (fingers == 0) return;
        fingers = 0;
        getParent().requestDisallowInterceptTouchEvent(false);
    }

    private float y(MotionEvent event, int excluded) {
        float total = 0;
        for (int i = 0; i < event.getPointerCount(); i++)
            if (i != excluded) total += event.getY(i);
        return total / fingers;
    }

    private void reset(MotionEvent event, int excluded) {
        fingers = event.getPointerCount() - (excluded < 0 ? 0 : 1);
        lastX = event.getX(excluded == 0 ? 1 : 0);
        lastY = y(event, excluded);
        remainderX = remainderY = scroll = 0;
    }

    private void move(MotionEvent event, int excluded) {
        MouseService session = MouseService.session;
        int activePointers = event.getPointerCount() - (excluded < 0 ? 0 : 1);
        if (fingers != activePointers || session == null) return;
        float x = event.getX(excluded == 0 ? 1 : 0), y = y(event, excluded);
        if (fingers == 1) {
            remainderX += (x - lastX) * scale;
            remainderY += (y - lastY) * scale;
            int dx = (int) remainderX, dy = (int) remainderY;
            session.move(dx, dy, 0);
            remainderX -= dx;
            remainderY -= dy;
        } else if (fingers == 2) {
            scroll += (lastY - y) * scale / 24;
            int wheel = (int) scroll;
            session.move(0, 0, wheel);
            scroll -= wheel;
        }
        lastX = x;
        lastY = y;
    }
}
