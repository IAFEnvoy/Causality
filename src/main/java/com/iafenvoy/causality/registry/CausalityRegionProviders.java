package com.iafenvoy.causality.registry;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.data.simulation.RegionProvider;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@SuppressWarnings("unused")
public final class CausalityRegionProviders {
    public static final DeferredRegister<RegionProvider> REGISTRY = DeferredRegister.create(CausalityResourceKeys.REGION_PROVIDER, Causality.MOD_ID);

    public static final DeferredHolder<RegionProvider, RegionProvider> DIMENSION = REGISTRY.register("dimension", () -> RegionProvider.GRID);
    public static final DeferredHolder<RegionProvider, RegionProvider> WHOLE_DIMENSION = REGISTRY.register("whole_dimension", () -> RegionProvider.WHOLE_DIMENSION);

    // Preserve the existing datapack ID without taking a hard dependency on Sect.
    public static final DeferredRegister<RegionProvider> SECT_REGISTRY = DeferredRegister.create(CausalityResourceKeys.REGION_PROVIDER, "sect");
    public static final DeferredHolder<RegionProvider, RegionProvider> ATLAS = SECT_REGISTRY.register("atlas", () -> RegionProvider.ATLAS);
}
