package de.teladi.btmaus;

import java.util.Arrays;
import java.util.Random;

public final class MotionCheck {
    private static void checkTimingEndpoints() {
        Motion earliest = new Motion(new Random() {
            @Override public int nextInt(int bound) { return 0; }
        });
        Motion latest = new Motion(new Random() {
            @Override public int nextInt(int bound) { return bound - 1; }
        });
        assert earliest.intervalMs() == 120_000 : "Minimum interval";
        assert latest.intervalMs() == 300_000 : "Maximum interval";
        assert earliest.pauseMs() == 5 : "Minimum return pause";
        assert latest.pauseMs() == 100 : "Maximum return pause";
    }

    private static void checkIndependentSteps() {
        Motion motion = new Motion(new Random() {
            private final double[] draws = {0, 0, 0.25, Math.nextDown(1.0)};
            private int next;

            @Override public double nextDouble() { return draws[next++]; }
        });
        int[][] expected = {{2, 0}, {0, 4}, {0, -4}, {-2, 0}};
        assert Arrays.deepEquals(motion.path(), expected) : "Independent steps and reverse path";
    }

    public static void main(String[] args) {
        checkTimingEndpoints();
        checkIndependentSteps();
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
