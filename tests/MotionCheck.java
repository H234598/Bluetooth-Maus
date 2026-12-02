package de.teladi.btmaus;

import java.util.Random;

public final class MotionCheck {
    public static void main(String[] args) {
        Motion motion = new Motion(new Random(190));
        for (int i = 0; i < 100000; i++) {
            int wait = motion.intervalMs(), pause = motion.pauseMs();
            assert wait >= 120000 && wait <= 300000 && pause >= 5 && pause <= 100;
            int[][] path = motion.path();
            for (int j = 0; j < 2; j++) {
                int x = path[j][0], y = path[j][1];
                assert x*x+y*y >= 4 && x*x+y*y <= 16;
                assert path[3-j][0] == -x && path[3-j][1] == -y;
            }
        }
        System.out.println("100000 Bewegungszyklen geprüft.");
    }
}
