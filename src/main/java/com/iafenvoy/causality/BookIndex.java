package com.iafenvoy.causality;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Objects;

/**
 * Public item contract. Inclusive logical ticks, negative before T0. No ledger data travels with
 * the item.
 */
public record BookIndex(Identifier author, long from, long to, long edition, int volume, long expires) {
    public static final int VOLUME_SIZE = 64;
    public static final Codec<BookIndex> CODEC = RecordCodecBuilder.<BookIndex>create(b -> b.group(
            Identifier.CODEC.fieldOf("author").forGetter(BookIndex::author),
            Codec.LONG.optionalFieldOf("from", Long.MIN_VALUE).forGetter(BookIndex::from),
            Codec.LONG.optionalFieldOf("to", Long.MAX_VALUE).forGetter(BookIndex::to),
            Codec.LONG.optionalFieldOf("edition", Long.MAX_VALUE).forGetter(BookIndex::edition),
            Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("volume", 1).forGetter(BookIndex::volume),
            Codec.LONG.optionalFieldOf("expires", Long.MAX_VALUE).forGetter(BookIndex::expires)
    ).apply(b, BookIndex::new)).validate(i -> i.valid() ? DataResult.success(i) : DataResult.error(() -> "Invalid book interval"));
    static final DeferredRegister.DataComponents TYPES =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, Causality.MOD_ID);
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<BookIndex>> TYPE = TYPES.registerComponentType(
            "book_index", b -> b.persistent(CODEC).networkSynchronized(ByteBufCodecs.fromCodecWithRegistries(CODEC)));

    public BookIndex(Identifier author, long from, long to) {
        this(author, from, to, Long.MAX_VALUE, 1, Long.MAX_VALUE);
    }

    public boolean valid() {
        return this.author != null && this.from <= this.to && this.volume > 0 && this.edition >= 0;
    }

    public ItemStack apply(ItemStack stack) {
        if (!this.valid()) throw new IllegalArgumentException("Invalid book index");
        Objects.requireNonNull(stack).set(TYPE.get(), this);
        return stack;
    }
}
