package com.iafenvoy.causality.api;

import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.engine.ServerRuntime;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

public final class CausalityEvents {
    public static Optional<Session> session(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Server thread required");
        if (ServerRuntime.active() == null || server != ServerRuntime.server())
            return Optional.empty();
        return Optional.of(Ledger.get().session());
    }

    public static Response relocate(MinecraftServer server, String sect, String destination, long sourceVersion, long targetVersion) {
        if (session(server).isEmpty()) return new Response(Status.BUSY, "inactive");
        return Ledger.get().relocate(ServerRuntime.active(), sect, destination, sourceVersion, targetVersion);
    }

    public static Response submit(MinecraftServer server, Request request) {
        if (session(server).isEmpty()) return new Response(Status.BUSY, "inactive");
        ServerPlayer player = request.actorId().startsWith("player:") ? server.getPlayerList().getPlayers().stream()
                .filter(p -> request.actorId().equals("player:" + p.getUUID()))
                .findFirst().orElse(null) : null;
        return Ledger.get().submit(ServerRuntime.active(), request, player);
    }

    public static Page committed(MinecraftServer server, Identifier profileId, long afterCursor, int limit, Set<Identifier> filter) {
        if (!session(server).orElseThrow().profileId().equals(profileId))
            throw new IllegalArgumentException("Wrong profile");
        return Ledger.get().committed(afterCursor, limit, filter);
    }

    public static OptionalLong effectiveTick(MinecraftServer server, Identifier series, String scope, long edition, String stage) {
        session(server).orElseThrow();
        return Ledger.get().effectiveTick(series, scope, edition, stage);
    }

    public enum Status {
        ACCEPTED, DUPLICATE, STALE, REJECTED, BUSY
    }

    public record Receipt(long eventId, long tick) {
    }

    public record Response(Status status, Optional<Receipt> receipt, String reason) {
        public Response(Status status, String reason) {
            this(status, Optional.empty(), reason);
        }
    }

    public record Request(Identifier profileId, Identifier series, String scope, Identifier signalId, String actorId,
                          long expectedEdition, String expectedStage, String requestId, Map<String, Object> facts) {
        public Request {
            Objects.requireNonNull(profileId);
            Objects.requireNonNull(series);
            Objects.requireNonNull(signalId);
            Objects.requireNonNull(scope);
            Objects.requireNonNull(actorId);
            Objects.requireNonNull(expectedStage);
            Objects.requireNonNull(requestId);
            facts = Map.copyOf(facts);
        }
    }

    public record Entry(long cursor, long eventId, long tick, Identifier series, String scope, long edition,
                        String stage, Set<String> actors, Map<String, String> results, Set<Long> causes) {
        public Entry {
            actors = Set.copyOf(actors);
            results = Map.copyOf(results);
            causes = Set.copyOf(causes);
        }
    }

    public record Page(List<Entry> entries, long nextCursor, boolean gap) {
        public Page {
            entries = List.copyOf(entries);
        }
    }

    public record Session(Identifier profileId, boolean ready, long committedTick, long entryTick, boolean skipping,
                          long settledThrough) {
    }
}
