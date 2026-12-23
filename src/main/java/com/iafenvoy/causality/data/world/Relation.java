package com.iafenvoy.causality.data.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;

/**
 * Half-open interval [start,end). A zero closing event denotes natural expiry or an open end.
 */
public record Relation(Identifier kind, String from, String to, boolean mutual, int strength,
                       long start, long end, long openedBy, long closedBy) {
    public static final MapCodec<Relation> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Identifier.CODEC.fieldOf("kind").forGetter(Relation::kind),
            Codec.STRING.fieldOf("from").forGetter(Relation::from),
            Codec.STRING.fieldOf("to").forGetter(Relation::to),
            Codec.BOOL.fieldOf("mutual").forGetter(Relation::mutual),
            Codec.INT.fieldOf("strength").forGetter(Relation::strength),
            Codec.LONG.fieldOf("start").forGetter(Relation::start),
            Codec.LONG.fieldOf("end").forGetter(Relation::end),
            Codec.LONG.fieldOf("openedBy").forGetter(Relation::openedBy),
            Codec.LONG.fieldOf("closedBy").forGetter(Relation::closedBy)
    ).apply(i, Relation::new));

    public static final Codec<Relation> CODEC = MAP_CODEC.codec();

    public boolean active(long tick) {
        return this.start <= tick && tick < this.end;
    }

    public boolean connects(String a, String b) {
        return this.from.equals(a) && this.to.equals(b) || this.mutual && this.from.equals(b) && this.to.equals(a);
    }
}
