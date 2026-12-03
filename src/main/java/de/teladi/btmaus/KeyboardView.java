package de.teladi.btmaus;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ToggleButton;
import java.util.ArrayList;
import static de.teladi.btmaus.HidReports.CAPS_LOCK_USAGE;

final class KeyboardView extends LinearLayout {
    private final ArrayList<ToggleButton> modifiers = new ArrayList<>();
    private final Button capsLock;
    private int activeModifiers;
    private Button pressed;
    private int pressedPointer = -1;
    private MouseService pressedSession;

    KeyboardView(Context context, boolean compact) {
        super(context);
        setOrientation(compact ? HORIZONTAL : VERTICAL);
        setBaselineAligned(false);
        LinearLayout typing = compact ? column(3) : this;
        LinearLayout controls = compact ? column(2) : this;
        if (compact) typing.setPaddingRelative(0, 0, Math.round(8 * getResources().getDisplayMetrics().density), 0);

        LinearLayout row = row(typing);
        for (int i = 0; i < 10; i++) addKey(row, Integer.toString((i + 1) % 10), 0x1e + i, 0);
        letters(typing, "QWERTZUIOP");
        row = letters(typing, "ASDFGHJKL");
        addKey(row, "Ö", 0x33, 0);
        addKey(row, "Ä", 0x34, 0);
        row = letters(typing, "YXCVBNM");
        addKey(row, "Ü", 0x2f, 0);
        addKey(row, "ß", 0x2d, 0);
        addKey(row, "@", 0x14, 0x40);

        LinearLayout modifiersRow = row(controls);
        addModifier(modifiersRow, "Strg", 1);
        addModifier(modifiersRow, "Umschalt", 2);
        addModifier(modifiersRow, "Alt", 4);
        addModifier(modifiersRow, "AltGr", 0x40);
        LinearLayout editing = row(typing);
        capsLock = addKey(editing, "⇪", CAPS_LOCK_USAGE, 0);
        showCapsLock(null);
        addKey(editing, ",", 0x36, 0).setContentDescription("Komma");
        addKey(editing, ".", 0x37, 0).setContentDescription("Punkt");
        addKey(editing, "-", 0x38, 0).setContentDescription("Bindestrich");
        addKey(editing, "Leer", 0x2c, 0);
        addKey(editing, "Eingabe", 0x28, 0);

        LinearLayout shortcut = row(controls);
        LinearLayout arrows = compact ? row(controls) : shortcut;
        addKey(shortcut, "Esc", 0x29, 0);
        addKey(shortcut, "Tab", 0x2b, 0);
        addKey(arrows, "←", 0x50, 0);
        addKey(arrows, "↑", 0x52, 0);
        addKey(arrows, "↓", 0x51, 0);
        addKey(arrows, "→", 0x4f, 0);
        addKey(shortcut, "⌫", 0x2a, 0);
    }

    void showCapsLock(Boolean enabled) {
        boolean on = Boolean.TRUE.equals(enabled);
        String label = on ? "⇪ an" : "⇪";
        if (!label.contentEquals(capsLock.getText())) capsLock.setText(label);
        String description = "Feststelltaste, " + (enabled == null ? "Status unbekannt" : on ? "an" : "aus");
        if (!description.equals(capsLock.getContentDescription())) capsLock.setContentDescription(description);
    }

    private LinearLayout column(int weight) {
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(VERTICAL);
        addView(column, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, weight));
        return column;
    }

    void reset() {
        clearPressedKey();
        consumeModifiers();
    }

    private void clearPressedKey() {
        if (pressed != null) pressed.setPressed(false);
        pressed = null;
        pressedPointer = -1;
        pressedSession = null;
    }

    private int consumeModifiers() {
        int selected = activeModifiers;
        for (ToggleButton modifier : modifiers) modifier.setChecked(false);
        activeModifiers = 0;
        return selected;
    }

    private LinearLayout row(LinearLayout column) {
        LinearLayout row = new LinearLayout(getContext());
        column.addView(row);
        return row;
    }

    private LinearLayout letters(LinearLayout column, String labels) {
        LinearLayout row = row(column);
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

    private Button addKey(LinearLayout row, String label, int usage, int extraModifiers) {
        Button button = new Button(getContext());
        button.setText(label);
        button.setOnClickListener(v -> {
            if (pressed != null) return;
            int selected = consumeModifiers() | extraModifiers;
            MouseService session = MouseService.session;
            if (session != null) {
                session.key(selected, usage);
                session.key(0, 0);
            }
        });
        button.setOnTouchListener((v, event) -> touchKey(button, usage, extraModifiers, event));
        configure(row, button);
        return button;
    }

    private boolean touchKey(Button button, int usage, int extraModifiers, MotionEvent event) {
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (pressed == button && action == MotionEvent.ACTION_POINTER_DOWN) break;
                MouseService session = MouseService.session;
                if (session == null) return false;
                if (pressed != null) releaseKey(pressed);
                // Sending the release can end the session and reset the keyboard synchronously.
                if (!session.acceptsInput()) return true;
                pressed = button;
                pressedPointer = event.getPointerId(event.getActionIndex());
                pressedSession = session;
                button.setPressed(true);
                button.getParent().requestDisallowInterceptTouchEvent(true);
                session.key(consumeModifiers() | extraModifiers, usage);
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
        clearPressedKey();
        if (session != null && session == MouseService.session) session.key(0, 0);
    }
}
