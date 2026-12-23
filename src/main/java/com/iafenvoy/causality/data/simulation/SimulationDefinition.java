package com.iafenvoy.causality.data.simulation;

import com.iafenvoy.causality.data.world.ObjectDefinition;
import com.iafenvoy.causality.registry.CausalityRegistries;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.resources.RegistryFixedCodec;
import net.minecraft.util.ExtraCodecs;

import java.util.Map;
import java.util.Optional;

public record SimulationDefinition(RegionProvider provider, int regionChunks, int sampleTicks, int worldTicks,
                                   int localRadius, String language, Optional<Holder<ObjectDefinition>> sectType,
                                   TimeScale timeScale, Map<String, Tier> tiers,
                                   Optional<RegionalPolicy> regionalHistory, int offlineTicks) {
    public static final Codec<SimulationDefinition> CODEC = RecordCodecBuilder.create(i -> i.group(
            CausalityRegistries.REGION_PROVIDER.byNameCodec().optionalFieldOf("provider", RegionProvider.GRID).forGetter(SimulationDefinition::provider),
            Codec.intRange(1, 65536).optionalFieldOf("region_chunks", 32).forGetter(SimulationDefinition::regionChunks),
            Codec.intRange(1, 72000).optionalFieldOf("sample_ticks", 20).forGetter(SimulationDefinition::sampleTicks),
            ExtraCodecs.NON_NEGATIVE_INT.optionalFieldOf("world_ticks", 0).forGetter(SimulationDefinition::worldTicks),
            Codec.intRange(0, 8).optionalFieldOf("local_radius", 0).forGetter(SimulationDefinition::localRadius),
            Codec.string(2, 16).optionalFieldOf("language", "en_us").forGetter(SimulationDefinition::language),
            RegistryFixedCodec.create(CausalityResourceKeys.OBJECT).optionalFieldOf("sect_type").forGetter(SimulationDefinition::sectType),
            TimeScale.CODEC.optionalFieldOf("time_scale", TimeScale.DEFAULT).forGetter(SimulationDefinition::timeScale),
            Codec.unboundedMap(Codec.STRING, Tier.CODEC).optionalFieldOf("tiers", Map.of()).forGetter(SimulationDefinition::tiers),
            RegionalPolicy.CODEC.optionalFieldOf("regional_history").forGetter(SimulationDefinition::regionalHistory),
            ExtraCodecs.NON_NEGATIVE_INT.optionalFieldOf("offline_ticks", 0).forGetter(SimulationDefinition::offlineTicks)
    ).apply(i, SimulationDefinition::new));

    public Simulation resolve() {
        boolean sect = this.provider.requiresAtlas();
        if (sect && !Simulation.sectInstalled())
            throw new IllegalArgumentException("sect:atlas requires Sect 1.1+");
        if (!this.language.matches("[a-z0-9_]{2,16}"))
            throw new IllegalArgumentException("Invalid atlas language");
        if (!sect && this.sectType.isPresent())
            throw new IllegalArgumentException("sect_type requires sect:atlas");
        return new Simulation(this.regionChunks, this.sampleTicks, this.worldTicks, this.localRadius, this.provider, this.language, this.sectType.map(Holder::getRegisteredName).orElse(null), this.timeScale, this.tiers, this.regionalHistory, this.offlineTicks);
    }
}
