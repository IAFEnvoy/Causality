package com.iafenvoy.causality.registry;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.data.history.BookIndex;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class CausalityDataComponents {
    @SuppressWarnings("NullableProblems")
    public static final DeferredRegister.DataComponents REGISTRY = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, Causality.MOD_ID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<BookIndex>> BOOK_INDEX = REGISTRY.registerComponentType("book_index", b -> b.persistent(BookIndex.CODEC).networkSynchronized(ByteBufCodecs.fromCodecWithRegistries(BookIndex.CODEC)));
}
