package com.iafenvoy.causality.api;

import com.iafenvoy.causality.data.world.Geography;

import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

public record HistoryPage<T>(List<T> entries, long nextCursor, long highWater, boolean gap) {
    public HistoryPage {
        entries = List.copyOf(entries);
    }

    public record Fact(long eventId, long occurredTick, long committedTick, String requestId,
                       Map<String, Object> facts) {
        public Fact {
            facts = Map.copyOf(facts);
        }
    }

    public record Life(String id, String type, long tick, long eventId, boolean born) {
    }

    public record Address(String sect, String site, long tick, long eventId, boolean arrived, boolean firstVisible) {
    }

    public record Location(String dimension, int blockX, int blockZ, Geography geography) {
    }

    public record Calibration(long revision, String site, long tick, Location before, Location after) {
    }

    public record Stay(String site, long fromTick, long fromEvent, OptionalLong toTick, OptionalLong toEvent) {
    }
}
