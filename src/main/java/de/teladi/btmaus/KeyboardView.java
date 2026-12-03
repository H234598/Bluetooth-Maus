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
        button.setOnTouchListener((v, event) -> {
            MouseService session = MouseService.session;
            if (session == null) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (pressed == null) {
                        pressed = button;
                        button.setPressed(true);
                        button.getParent().requestDisallowInterceptTouchEvent(true);
                        session.key(activeModifiers | extraModifiers, usage);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (pressed == button) {
                        button.setPressed(false);
                        session.key(0, 0);
                        reset();
                    }
                    break;
                default:
                    break;
            }
            return true;
        });
        configure(row, button);
    }
}
