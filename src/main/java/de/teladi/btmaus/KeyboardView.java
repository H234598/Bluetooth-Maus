package de.teladi.btmaus;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ToggleButton;
import java.util.ArrayList;

final class KeyboardView extends LinearLayout {
    private final ArrayList<ToggleButton> modifiers = new ArrayList<>();
    private int activeModifiers;
    private Button pressed;
    private int pressedPointer = -1;
    private MouseService pressedSession;

    KeyboardView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        LinearLayout row = row();
        for (int i = 0; i < 10; i++) addKey(row, Integer.toString((i + 1) % 10), 0x1e + i, 0);
        letters("QWERTZUIOP");
        row = letters("ASDFGHJKL");
        addKey(row, "Ö", 0x33, 0);
        addKey(row, "Ä", 0x34, 0);
        row = letters("YXCVBNM");
        addKey(row, "Ü", 0x2f, 0);
        addKey(row, "ß", 0x2d, 0);
        addKey(row, "@", 0x14, 0x40);
        row = row();
        addModifier(row, "Strg", 1);
        addModifier(row, "Umschalt", 2);
        addModifier(row, "Alt", 4);
        addModifier(row, "AltGr", 0x40);
        addKey(row, "Leer", 0x2c, 0);
        addKey(row, "Eingabe", 0x28, 0);
        row = row();
        addKey(row, "Esc", 0x29, 0);
        addKey(row, "Tab", 0x2b, 0);
        addKey(row, "←", 0x50, 0);
        addKey(row, "↑", 0x52, 0);
        addKey(row, "↓", 0x51, 0);
        addKey(row, "→", 0x4f, 0);
        addKey(row, "⌫", 0x2a, 0);
    }

    void reset() {
        if (pressed != null) pressed.setPressed(false);
        pressed = null;
        pressedPointer = -1;
        pressedSession = null;
        for (ToggleButton modifier : modifiers) modifier.setChecked(false);
        activeModifiers = 0;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(getContext());
        addView(row);
        return row;
    }

    private LinearLayout letters(String labels) {
        LinearLayout row = row();
        for (char letter : labels.toCharArray()) {
            char usage = letter == 'Y' ? 'Z' : letter == 'Z' ? 'Y' : letter;
            addKey(row, String.valueOf(letter), 4 + usage - 'A', 0);
        }
        return row;
    }

    private void configure(LinearLayout row, Button button) {
        button.setPadding(0, 0, 0, 0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setTextSize(13);
        button.setAllCaps(false);
        row.addView(button, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
    }

    private void addModifier(LinearLayout row, String label, int bit) {
        ToggleButton button = new ToggleButton(getContext());
        button.setTextOn(label);
        button.setTextOff(label);
        button.setChecked(false);
        button.setOnCheckedChangeListener((view, checked) -> {
            activeModifiers = checked ? activeModifiers | bit : activeModifiers & ~bit;
        });
        modifiers.add(button);
        configure(row, button);
    }

    private void addKey(LinearLayout row, String label, int usage, int extraModifiers) {
        Button button = new Button(getContext());
        button.setText(label);
        button.setOnClickListener(v -> {
            MouseService session = MouseService.session;
            if (session != null) {
                session.key(activeModifiers | extraModifiers, usage);
                session.key(0, 0);
            }
            reset();
        });
        button.setOnTouchListener((v, event) -> touchKey(button, usage, extraModifiers, event));
        configure(row, button);
    }

    private boolean touchKey(Button button, int usage, int extraModifiers, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                MouseService session = MouseService.session;
                if (session == null) return false;
                if (pressed != null) break;
                pressed = button;
                pressedPointer = event.getPointerId(0);
                pressedSession = session;
                button.setPressed(true);
                button.getParent().requestDisallowInterceptTouchEvent(true);
                session.key(activeModifiers | extraModifiers, usage);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (pressedPointer == event.getPointerId(event.getActionIndex())) releaseKey(button);
                break;
            case MotionEvent.ACTION_CANCEL:
                releaseKey(button);
                break;
            default:
                break;
        }
        return true;
    }

    private void releaseKey(Button button) {
        if (pressed != button) return;
        MouseService session = pressedSession;
        reset();
        if (session != null && session == MouseService.session) session.key(0, 0);
    }
}
