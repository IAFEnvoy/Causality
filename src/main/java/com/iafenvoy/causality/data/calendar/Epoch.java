package com.iafenvoy.causality.data.calendar;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.ExtraCodecs;

public record Epoch(int month, int day) {
    public static final Epoch DEFAULT = new Epoch(1, 1);
    public static final Codec<Epoch> CODEC = RecordCodecBuilder.create(i -> i.group(
            ExtraCodecs.POSITIVE_INT.optionalFieldOf("month", 1).forGetter(Epoch::month),
            ExtraCodecs.POSITIVE_INT.optionalFieldOf("day", 1).forGetter(Epoch::day)
    ).apply(i, Epoch::new));

    public long offset(CalendarSystem system) {
        return system.day(new CalendarSystem.Civil(0, this.month, this.day));
    }
}
