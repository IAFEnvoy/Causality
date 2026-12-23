package com.iafenvoy.causality.registry;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.data.calendar.CalendarSystem;
import com.iafenvoy.causality.data.calendar.builtin.FixedCalendar;
import com.iafenvoy.causality.data.calendar.builtin.GregorianCalendar;
import com.mojang.serialization.MapCodec;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@SuppressWarnings("unused")
public final class CausalityCalendarSystems {
    public static final DeferredRegister<MapCodec<? extends CalendarSystem>> REGISTRY = DeferredRegister.create(CausalityResourceKeys.CALENDAR_SYSTEM, Causality.MOD_ID);

    public static final DeferredHolder<MapCodec<? extends CalendarSystem>, MapCodec<FixedCalendar>> FIXED = REGISTRY.register("fixed", () -> FixedCalendar.CODEC);
    public static final DeferredHolder<MapCodec<? extends CalendarSystem>, MapCodec<GregorianCalendar>> GREGORIAN = REGISTRY.register("gregorian", () -> GregorianCalendar.CODEC);
}
