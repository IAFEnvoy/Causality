package com.iafenvoy.causality.network;

import com.iafenvoy.causality.network.payload.ReadingS2CPayload;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

@EventBusSubscriber
public final class NetworkManager {
    @SubscribeEvent
    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
                .playToClient(ReadingS2CPayload.TYPE, ReadingS2CPayload.STREAM_CODEC);
    }
}
