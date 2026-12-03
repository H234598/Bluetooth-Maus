package de.teladi.btmaus;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.Button;

final class MouseButton extends Button {
    private final int mask;
    private MouseService pressedSession;
    private int pointer = -1;

    MouseButton(Context context, String label, int mask) {
        super(context);
        this.mask = mask;
        setText(label);
        setAllCaps(false);
        setOnClickListener(view -> {
            MouseService session = MouseService.session;
            if (session != null && session != pressedSession) {
                session.button(mask, true);
                session.button(mask, false);
            }
        });
    }

    void setPaw(boolean enabled) {
        setCompoundDrawablesWithIntrinsicBounds(0, enabled ? R.drawable.cat_paw : 0, 0, 0);
    }

    void clearPress() {
        pointer = -1;
        pressedSession = null;
        setPressed(false);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        int index = event.getActionIndex();
        if (action == MotionEvent.ACTION_DOWN) {
            pressedSession = MouseService.session;
            if (pressedSession == null) return false;
            pointer = event.getPointerId(index);
            getParent().requestDisallowInterceptTouchEvent(true);
            setPressed(true);
            pressedSession.button(mask, true);
        } else if (action == MotionEvent.ACTION_CANCEL
                || ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
                    && pointer == event.getPointerId(index))) {
            MouseService session = pressedSession;
            clearPress();
            if (session != null && session == MouseService.session) session.button(mask, false);
        }
        return true;
    }
}
