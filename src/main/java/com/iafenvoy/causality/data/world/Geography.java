package com.iafenvoy.causality.data.world;

import com.mojang.serialization.*;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.CompoundTag;

import java.util.Optional;
import java.util.stream.Stream;

/**
 * Pure geographical snapshot. Stable keys never contain translated names.
 */
public record Geography(String continent, String domain, String continentName, String domainName, String theme,
                        String zone) {
    public static final MapCodec<Geography> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.fieldOf("continent").forGetter(Geography::continent),
            Codec.STRING.fieldOf("domain").forGetter(Geography::domain),
            Codec.STRING.fieldOf("continentName").forGetter(Geography::continentName),
            Codec.STRING.fieldOf("domainName").forGetter(Geography::domainName),
            Codec.STRING.fieldOf("theme").forGetter(Geography::theme),
            Codec.STRING.fieldOf("zone").forGetter(Geography::zone)
    ).apply(i, Geography::new));
    public static final Codec<Geography> CODEC = MAP_CODEC.codec();
    public static final MapCodec<Optional<Geography>> OPTIONAL = new MapCodec<>() {
        @Override
        public <T> Stream<T> keys(DynamicOps<T> ops) {
            return MAP_CODEC.keys(ops);
        }

        @Override
        public <T> DataResult<Optional<Geography>> decode(DynamicOps<T> ops, MapLike<T> input) {
            return input.get("continent") == null ? DataResult.success(Optional.empty())
                    : MAP_CODEC.decode(ops, input).map(Optional::of);
        }

        @Override
        public <T> RecordBuilder<T> encode(Optional<Geography> place, DynamicOps<T> ops, RecordBuilder<T> prefix) {
            return place.isEmpty() ? prefix : MAP_CODEC.encode(place.get(), ops, prefix);
        }
    };

    public void save(CompoundTag row) {
        row.store(MAP_CODEC, this);
    }

    public static Geography read(CompoundTag row) {
        return row.contains("continent") ? row.read(MAP_CODEC).orElseThrow() : null;
    }

    public String format(String value) {
        return value.replace("{continent}", this.continentName).replace("{domain}", this.domainName).replace("{theme}", this.theme)
                .replace("{zone}", this.zone);
    }
}
