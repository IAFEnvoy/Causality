package com.iafenvoy.causality.registry;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.api.RuleApi;
import com.iafenvoy.causality.data.event.selector.AllSelector;
import com.iafenvoy.causality.data.event.selector.FirstSelector;
import com.iafenvoy.causality.data.event.selector.OneSelector;
import com.iafenvoy.causality.data.event.selector.PairSelector;
import com.mojang.serialization.MapCodec;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@SuppressWarnings("unused")
public final class CausalitySelectorTypes {
    public static final DeferredRegister<MapCodec<? extends RuleApi.Selector>> REGISTRY = DeferredRegister.create(CausalityResourceKeys.SELECTOR_TYPE, Causality.MOD_ID);

    public static final DeferredHolder<MapCodec<? extends RuleApi.Selector>, MapCodec<FirstSelector>> FIRST = REGISTRY.register("first", () -> FirstSelector.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Selector>, MapCodec<OneSelector>> ONE = REGISTRY.register("one", () -> OneSelector.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Selector>, MapCodec<PairSelector>> PAIR = REGISTRY.register("pair", () -> PairSelector.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Selector>, MapCodec<AllSelector>> ALL = REGISTRY.register("all", () -> AllSelector.CODEC);
}
