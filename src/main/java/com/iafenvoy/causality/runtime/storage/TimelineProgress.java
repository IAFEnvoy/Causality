package com.iafenvoy.causality.runtime.storage;

import com.iafenvoy.causality.data.simulation.TimeScale;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * A pending deadline may outlive a cancelled skip while the current tick drains.
 */
public final class TimelineProgress {
    public static final Codec<TimelineProgress> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.BOOL.fieldOf("initialized").forGetter(p -> p.initialized),
            Codec.BOOL.fieldOf("started").forGetter(p -> p.started),
            Codec.BOOL.fieldOf("fence").forGetter(p -> p.fence),
            Codec.LONG.fieldOf("fraction").forGetter(p -> p.fraction),
            Codec.LONG.fieldOf("inputSeq").forGetter(p -> p.inputSeq),
            Codec.LONG.optionalFieldOf("advanceTo").forGetter(p -> Optional.ofNullable(p.advanceTo)),
            Codec.LONG.optionalFieldOf("skipStart").forGetter(p -> Optional.ofNullable(p.skipStart)),
            Codec.unboundedMap(Identifier.CODEC, Codec.LONG).optionalFieldOf("participants", Map.of()).forGetter(p -> p.participants)
    ).apply(i, TimelineProgress::new));
    private boolean initialized, started, fence;
    private long fraction, inputSeq;
    private final Map<Identifier, Long> participants = new TreeMap<>();
    private Long advanceTo, skipStart;

    public TimelineProgress() {
    }

    private TimelineProgress(boolean initialized, boolean started, boolean fence, long fraction, long inputSeq, Optional<Long> advanceTo, Optional<Long> skipStart, Map<Identifier, Long> participants) {
        this.participants.putAll(participants);
        this.initialized = initialized;
        this.started = started;
        this.fence = fence;
        this.fraction = fraction;
        this.inputSeq = inputSeq;
        this.advanceTo = advanceTo.orElse(null);
        this.skipStart = skipStart.orElse(null);
    }

    public boolean started() {
        return this.started;
    }

    public boolean initialized() {
        return this.initialized;
    }

    public boolean fenced() {
        return this.fence;
    }

    public boolean skipping() {
        return this.skipStart != null;
    }

    public boolean advancing() {
        return this.advanceTo != null;
    }

    public long target(long now) {
        return this.advanceTo == null ? now : this.advanceTo;
    }

    public long skipStart(long now) {
        return this.skipStart == null ? now : this.skipStart;
    }

    public long nextInput() {
        return ++this.inputSeq;
    }

    public void begin() {
        this.started = true;
    }

    public void markInitialized() {
        this.initialized = true;
    }

    public void fence(boolean value) {
        this.fence = value;
    }

    public void advanceTo(long end) {
        this.advanceTo = end;
    }

    public void skip(long now, long end) {
        this.advanceTo = end;
        this.skipStart = now;
    }

    public Map<Identifier, Long> participants() {
        return this.participants;
    }

    public void finish(long now) {
        this.participants.clear();
        this.skipStart = null;
        this.advanceTo = this.fence ? now + 1 : null;
    }

    public long nextTarget(long now, TimeScale scale) {
        if (this.advanceTo != null) return this.advanceTo;
        long total = this.fraction + scale.rate();
        this.fraction = total % scale.divisor();
        return Math.addExact(now, total / scale.divisor());
    }
}
