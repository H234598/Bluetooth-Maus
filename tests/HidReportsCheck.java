package de.teladi.btmaus;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class HidReportsCheck {
    private static List<Integer> reportIds(byte[] descriptor) {
        List<Integer> ids = new ArrayList<>();
        int index = 0;
        while (index < descriptor.length) {
            int header = descriptor[index++] & 0xff;
            int size = header & 3;
            if (size == 3) size = 4;
            if (header == 0x85) ids.add(descriptor[index] & 0xff);
            index += size;
        }
        assert index == descriptor.length;
        return ids;
    }

    private static void checkReportBuffer() {
        byte[] report = {1, -127, 127, -1};
        assert Arrays.equals(HidReports.limitReportData(report, 0), report);
        assert HidReports.limitReportData(report, 1).length == 0;
        assert Arrays.equals(HidReports.limitReportData(report, 2), new byte[]{1});
        assert Arrays.equals(HidReports.limitReportData(report, 4), new byte[]{1, -127, 127});
        assert Arrays.equals(HidReports.limitReportData(report, 5), report);
        assert Arrays.equals(HidReports.limitReportData(report, 256), report);
    }

    public static void main(String[] args) {
        assert reportIds(HidReports.Role.MOUSE.descriptor()).equals(Arrays.asList(1));
        assert reportIds(HidReports.Role.KEYBOARD.descriptor()).equals(Arrays.asList(2));
        assert reportIds(HidReports.Role.COMBO.descriptor()).equals(Arrays.asList(1, 2));
        assert Arrays.equals(HidReports.mouse(false, 1, -127, 127, -1), new byte[]{1, -127, 127, -1});
        assert Arrays.equals(HidReports.mouse(true, 0, 7, -4, 3), new byte[]{0, 7, -4});
        assert Arrays.equals(HidReports.keyboard(64, 20), new byte[]{64, 0, 20, 0, 0, 0, 0, 0});
        assert Arrays.equals(HidReports.keyboard(0, 0), new byte[8]);
        checkReportBuffer();
        System.out.println("Drei HID-Rollen, Berichtsformate und Puffergrenzen geprüft.");
    }
}
