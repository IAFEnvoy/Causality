package com.iafenvoy.causality.network.payload;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.data.history.BookIndex;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.NonNull;

import java.util.List;

/**
 * One-way: the server reads the actual held stack, never an arbitrary client query.
 */
public record ReadingS2CPayload(List<String> pages) implements CustomPacketPayload {
    public static final Type<ReadingS2CPayload> TYPE = new Type<>(Causality.id("reading"));
    public static final StreamCodec<ByteBuf, ReadingS2CPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(1024).apply(ByteBufCodecs.list(BookIndex.VOLUME_SIZE + 1)), ReadingS2CPayload::pages,
            ReadingS2CPayload::new);

    @Override
    public @NonNull Type<ReadingS2CPayload> type() {
        return TYPE;
    }
}
