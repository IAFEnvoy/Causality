package com.iafenvoy.causality.registry;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.data.history.NameFallback;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@SuppressWarnings("unused")
public final class CausalityNameFallbacks {
    public static final DeferredRegister<NameFallback> REGISTRY = DeferredRegister.create(CausalityResourceKeys.NAME_FALLBACK, Causality.MOD_ID);

    public static final DeferredHolder<NameFallback, NameFallback> PROFILE_NAME = REGISTRY.register("profile_name", () -> NameFallback.PROFILE);
    public static final DeferredHolder<NameFallback, NameFallback> ANONYMOUS = REGISTRY.register("anonymous", () -> NameFallback.ANONYMOUS);
}
