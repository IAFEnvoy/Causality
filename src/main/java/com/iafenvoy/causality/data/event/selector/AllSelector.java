package com.iafenvoy.causality.data.event.selector;

import com.iafenvoy.causality.api.RuleApi;
import com.mojang.serialization.MapCodec;
import java.util.List;

public record AllSelector() implements RuleApi.Selector {
    public static final AllSelector INSTANCE = new AllSelector();
    public static final MapCodec<AllSelector> CODEC = MapCodec.unit(INSTANCE);

    @Override
    public MapCodec<AllSelector> codec() { return CODEC; }

    @Override
    public List<String> select(List<String> candidates, long seed) { return List.copyOf(candidates); }
}
