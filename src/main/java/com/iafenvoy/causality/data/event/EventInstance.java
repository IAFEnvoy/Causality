package com.iafenvoy.causality.data.event;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * A series can be reopened only after a terminal transition. Each edition has its own identity.
 */
public record EventInstance(Identifier series, long edition, String host, String stage, long due,
                            String signal, long source, long updated, boolean claimed, String scope,
                            Map<String, String> results, Set<String> claims) {
    public static final MapCodec<EventInstance> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Identifier.CODEC.fieldOf("series").forGetter(EventInstance::series),
            Codec.LONG.fieldOf("edition").forGetter(EventInstance::edition),
            Codec.STRING.fieldOf("host").forGetter(EventInstance::host),
            Codec.STRING.fieldOf("stage").forGetter(EventInstance::stage),
            Codec.LONG.fieldOf("due").forGetter(EventInstance::due),
            Codec.STRING.fieldOf("signal").forGetter(EventInstance::signal),
            Codec.LONG.fieldOf("source").forGetter(EventInstance::source),
            Codec.LONG.fieldOf("updated").forGetter(EventInstance::updated),
            Codec.BOOL.fieldOf("claimed").forGetter(EventInstance::claimed),
            Codec.STRING.optionalFieldOf("scope", "").forGetter(EventInstance::scope),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("results", Map.of()).forGetter(EventInstance::results),
            Codec.STRING.listOf().xmap(v -> (Set<String>) new TreeSet<>(v), v -> v.stream().sorted().toList()).optionalFieldOf("claims", Set.of()).forGetter(EventInstance::claims)
    ).apply(i, EventInstance::new));

    public static final Codec<EventInstance> CODEC = MAP_CODEC.codec();

    public EventInstance {
        Objects.requireNonNull(series);
        Objects.requireNonNull(scope);
        if (edition < 1) throw new IllegalArgumentException("Invalid edition");
        results = Map.copyOf(results);
        claims = Set.copyOf(claims);
        if (!results.keySet().containsAll(claims)) throw new IllegalArgumentException("Claim without participant");
    }

    public EventInstance(Identifier series, long edition, String host, String stage, long due,
                         String signal, long source, long updated, boolean claimed) {
        this(series, edition, host, stage, due, signal, source, updated, claimed, "", Map.of(), Set.of());
    }

    public static String lane(Identifier series, String scope) {
        return series + (scope.isEmpty() ? "" : "/@" + scope.length() + ":" + scope);
    }

    public String lane() {
        return lane(this.series, this.scope);
    }

    public boolean claimedBy(String participant) {
        return this.claimed || this.claims.contains(participant);
    }

    public boolean active() {
        return !this.stage.equals("finished") && !this.stage.equals("cancelled");
    }

    public String key() {
        return this.lane() + "/" + this.edition;
    }
}
