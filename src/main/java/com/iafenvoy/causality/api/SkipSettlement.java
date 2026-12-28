package com.iafenvoy.causality.api;

import com.iafenvoy.causality.runtime.engine.Ledger;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Register once per server after profile binding. Callbacks run synchronously on the server thread.
 */
public final class SkipSettlement {
    public static void register(MinecraftServer server, Identifier id, Participant participant) {
        CausalityEvents.session(server).orElseThrow();
        Ledger.get().registerParticipant(id, participant);
    }

    /**
     * Dependencies must finish the same skip first. Registration order is immaterial.
     */
    public static void register(MinecraftServer server, Identifier id, Set<Identifier> after, Participant participant) {
        CausalityEvents.session(server).orElseThrow();
        Ledger.get().registerParticipant(id, after, participant);
    }

    /**
     * Next pending handler, including a missing dependency after a restart.
     */
    public static Optional<Identifier> pending(MinecraftServer server) {
        CausalityEvents.session(server).orElseThrow();
        return Ledger.get().pendingSettlement();
    }

    public static State state(MinecraftServer server) {
        CausalityEvents.session(server).orElseThrow();
        return Ledger.get().settlement();
    }

    @FunctionalInterface
    public interface Participant {
        /**
         * Perform one bounded, replay-safe batch and return its inclusive durable watermark.
         */
        long advance(long fromTick, long settledThrough, long targetTick);
    }

    public record State(long targetTick, long settledThrough, Map<Identifier, Long> participants,
                        Optional<Identifier> blocked) {
        public State {
            participants = Map.copyOf(participants);
        }
    }
}
