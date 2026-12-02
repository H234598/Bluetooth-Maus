package de.teladi.btmaus;

import java.util.Random;

final class Motion {
    private final Random random;
    Motion(Random random) { this.random = random; }

    int intervalMs() { return 120_000 + random.nextInt(180_001); }
    int pauseMs() { return 5 + random.nextInt(96); }

    // Closest representable integer vector whose length remains in [2, 4].
    private int[] step() {
        double angle = random.nextDouble() * 2 * Math.PI;
        double length = 2 + random.nextDouble() * 2;
        double x = Math.cos(angle) * length;
        double y = Math.sin(angle) * length;
        double best = Double.POSITIVE_INFINITY;
        int[] delta = new int[2];
        for (int dx = -4; dx <= 4; dx++) {
            for (int dy = -4; dy <= 4; dy++) {
                int squared = dx * dx + dy * dy;
                if (squared < 4 || squared > 16) continue;
                double error = (dx-x)*(dx-x) + (dy-y)*(dy-y);
                if (error < best) {
                    best = error;
                    delta[0] = dx;
                    delta[1] = dy;
                }
            }
        }
        return delta;
    }

    int[][] path() {
        int[] a = step();
        int[] b = step();
        return new int[][] {a, b, {-b[0], -b[1]}, {-a[0], -a[1]}};
    }
}
