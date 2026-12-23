package com.iafenvoy.causality.data.event.selector;

import com.iafenvoy.causality.api.RuleApi;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import java.util.Comparator;
import java.util.List;

public record FirstSelector(int count) implements RuleApi.Selector {
    public static final MapCodec<FirstSelector> CODEC = Codec.intRange(1, 4096).optionalFieldOf("count", 1).xmap(FirstSelector::new, FirstSelector::count);

    @Override
    public MapCodec<FirstSelector> codec() { return CODEC; }

    @Override
    public List<String> select(List<String> ids, long seed) {
        return ids.stream().sorted(Comparator.comparingLong(Long::parseLong)).limit(this.count).toList();
    }
}
