package com.iafenvoy.causality.data.event.selector;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

final class SelectorDraw {
    private SelectorDraw() {}

    static List<String> pick(List<String> candidates, long seed, int count) {
        if (candidates.size() < count) return List.of();
        List<String> remaining = new ArrayList<>(candidates), selected = new ArrayList<>();
        SplittableRandom random = new SplittableRandom(seed);
        for (int i = 0; i < count; i++) selected.add(remaining.remove(random.nextInt(remaining.size())));
        return List.copyOf(selected);
    }
}
