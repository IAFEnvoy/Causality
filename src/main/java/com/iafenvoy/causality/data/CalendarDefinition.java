package com.iafenvoy.causality.data;

import com.iafenvoy.causality.WorldCalendar.Era;
import com.iafenvoy.causality.WorldCalendar;
import com.iafenvoy.causality.calendar.CalendarSystem;
import com.iafenvoy.causality.calendar.Epoch;
import com.iafenvoy.causality.calendar.EraReform;
import com.iafenvoy.causality.calendar.FixedCalendar;
import com.iafenvoy.saturn.data.naming.NamePool;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;

import java.util.List;
import java.util.Optional;

public record CalendarDefinition(CalendarSystem system, Epoch epoch, List<Era> eras,
                                 Optional<EraReform<Holder<NamePool>>> reform) {
    public static final Codec<CalendarDefinition> CODEC = RecordCodecBuilder.create(i -> i.group(
            CalendarSystem.CODEC.optionalFieldOf("system", FixedCalendar.DEFAULT).forGetter(CalendarDefinition::system),
            Epoch.CODEC.optionalFieldOf("epoch", Epoch.DEFAULT).forGetter(CalendarDefinition::epoch),
            Era.CODEC.listOf().optionalFieldOf("eras", List.of()).forGetter(CalendarDefinition::eras),
            EraReform.codec(NamePool.HOLDER_CODEC).optionalFieldOf("reform").forGetter(CalendarDefinition::reform)
    ).apply(i, CalendarDefinition::new));

    public WorldCalendar resolve() {
        return new WorldCalendar(this.system, this.epoch, this.eras, this.reform.map(r -> new EraReform<>(r.minYears(), r.names().value())), List.of());
    }
}
