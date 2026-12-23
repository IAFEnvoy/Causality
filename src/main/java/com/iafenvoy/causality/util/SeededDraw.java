package com.iafenvoy.causality.util;

import java.util.SplittableRandom;

public final class SeededDraw {
    private SeededDraw() {
    }

    public static int draw(long seed, String key, int bound) {
        long state = seed ^ 0xcbf29ce484222325L;
        for (int i = 0; i < key.length(); i++) state = (state ^ key.charAt(i)) * 0x100000001b3L;
        return new SplittableRandom(state).nextInt(bound);
    }
}
