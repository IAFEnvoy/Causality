package com.iafenvoy.causality.data.event.selector;

import com.iafenvoy.causality.api.RuleApi;
import com.mojang.serialization.MapCodec;
import java.util.List;

public record PairSelector() implements RuleApi.Selector {
    public static final PairSelector INSTANCE = new PairSelector();
    public static final MapCodec<PairSelector> CODEC = MapCodec.unit(INSTANCE);

    @Override
    public MapCodec<PairSelector> codec() { return CODEC; }

    @Override
    public List<String> select(List<String> candidates, long seed) { return SelectorDraw.pick(candidates, seed, 2); }
}
