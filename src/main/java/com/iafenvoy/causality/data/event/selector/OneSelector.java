package com.iafenvoy.causality.data.event.selector;

import com.iafenvoy.causality.api.RuleApi;
import com.mojang.serialization.MapCodec;
import java.util.List;

public record OneSelector() implements RuleApi.Selector {
    public static final OneSelector INSTANCE = new OneSelector();
    public static final MapCodec<OneSelector> CODEC = MapCodec.unit(INSTANCE);

    @Override
    public MapCodec<OneSelector> codec() { return CODEC; }

    @Override
    public List<String> select(List<String> candidates, long seed) { return SelectorDraw.pick(candidates, seed, 1); }
}
