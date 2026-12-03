package de.teladi.btmaus;
import java.util.Arrays;

final class HidReports {
    static final int MOUSE_ID = 1;
    static final int KEYBOARD_ID = 2;
    static final int BOOT_MOUSE_ID = 2;
    static final int BOOT_KEYBOARD_ID = 1;
    static final int CAPS_LOCK_USAGE = 0x39;
    static final int CAPS_LOCK_LED = 1 << 1;

    enum Role {
        MOUSE("Maus", true, false, 0x80),
        KEYBOARD("Tastatur", false, true, 0x40),
        COMBO("Maus und Tastatur", true, true, 0xc0);

        final String label;
        final boolean mouse, keyboard;
        final byte subclass;

        Role(String label, boolean mouse, boolean keyboard, int subclass) {
            this.label = label;
            this.mouse = mouse;
            this.keyboard = keyboard;
            this.subclass = (byte) subclass;
        }

        byte[] descriptor() {
            if (this == MOUSE) return MOUSE_DESCRIPTOR.clone();
            if (this == KEYBOARD) return KEYBOARD_DESCRIPTOR.clone();
            byte[] both = Arrays.copyOf(MOUSE_DESCRIPTOR, MOUSE_DESCRIPTOR.length + KEYBOARD_DESCRIPTOR.length);
            System.arraycopy(KEYBOARD_DESCRIPTOR, 0, both, MOUSE_DESCRIPTOR.length, KEYBOARD_DESCRIPTOR.length);
            return both;
        }

        @Override public String toString() { return label; }
    }

    static byte[] mouse(boolean boot, int buttons, int x, int y, int wheel) {
        return boot ? new byte[]{(byte) buttons, (byte) x, (byte) y}
            : new byte[]{(byte) buttons, (byte) x, (byte) y, (byte) wheel};
    }

    static byte[] keyboard(int modifiers, int usage) {
        return new byte[] {(byte) modifiers, 0, (byte) usage, 0, 0, 0, 0, 0};
    }

    static byte[] limitReportData(byte[] data, int bufferSize) {
        // Android passes 0 when the request has no size limit. Positive limits include the report ID.
        return bufferSize > 0 && bufferSize <= data.length ? Arrays.copyOf(data, bufferSize - 1) : data;
    }

    // Report ID 1, three buttons, relative X/Y and vertical wheel.
    private static final byte[] MOUSE_DESCRIPTOR = new byte[] {
        0x05, 0x01, 0x09, 0x02, (byte) 0xa1, 0x01, (byte) 0x85, 0x01,
        0x09, 0x01, (byte) 0xa1, 0x00, 0x05, 0x09, 0x19, 0x01, 0x29, 0x03,
        0x15, 0x00, 0x25, 0x01, (byte) 0x95, 0x03, 0x75, 0x01, (byte) 0x81, 0x02,
        (byte) 0x95, 0x01, 0x75, 0x05, (byte) 0x81, 0x01,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38,
        0x15, (byte) 0x81, 0x25, 0x7f, 0x75, 0x08, (byte) 0x95, 0x03,
        (byte) 0x81, 0x06, (byte) 0xc0, (byte) 0xc0
    };

    // Report ID 2, modifier bits, six key usages, and five LED output bits.
    private static final byte[] KEYBOARD_DESCRIPTOR = {
        0x05, 0x01, 0x09, 0x06, (byte) 0xa1, 0x01, (byte) 0x85, 0x02,
        0x05, 0x07, 0x19, (byte) 0xe0, 0x29, (byte) 0xe7,
        0x15, 0x00, 0x25, 0x01, 0x75, 0x01, (byte) 0x95, 0x08, (byte) 0x81, 0x02,
        0x75, 0x08, (byte) 0x95, 0x01, (byte) 0x81, 0x01,
        0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x75, 0x01, (byte) 0x95, 0x05, (byte) 0x91, 0x02,
        0x75, 0x03, (byte) 0x95, 0x01, (byte) 0x91, 0x01,
        0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x15, 0x00, 0x25, 0x65,
        0x75, 0x08, (byte) 0x95, 0x06, (byte) 0x81, 0x00, (byte) 0xc0
    };
}
