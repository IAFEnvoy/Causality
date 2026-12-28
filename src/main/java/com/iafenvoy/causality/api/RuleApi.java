package com.iafenvoy.causality.api;

import com.iafenvoy.causality.registry.CausalityRegistries;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Extensions must be deterministic. Only the effect context may stage writes.
 */
public final class RuleApi {
    private RuleApi() {
    }

    /**
     * Extensions report references during compilation, before any transaction runs.
     */
    public interface References {
        void signal(String id);

        void fact(String local);

        void objectType(String id);

        void namePool(String id);
    }

    public interface Validated {
        default void validate(References references) {
        }
    }

    public interface Read {
        long tick();

        String owner();

        Object fact(String local);

        /**
         * Transaction-local external parameters, never writes to world facts.
         */
        default Map<String, Object> inputs() {
            return Map.of();
        }

        default String actorId() {
            return "";
        }
    }

    public interface Write extends Read {
        void set(String local, Object value);

        void signal(String id);
    }

    public interface Condition extends Validated {
        Codec<Condition> CODEC = CausalityRegistries.CONDITION_TYPE.byNameCodec().dispatch("type", Condition::codec, Function.identity());

        MapCodec<? extends Condition> codec();

        boolean test(Read context);
    }

    public interface Effect extends Validated {
        Codec<Effect> CODEC = CausalityRegistries.EFFECT_TYPE.byNameCodec().dispatch("type", Effect::codec, Function.identity());

        MapCodec<? extends Effect> codec();

        void apply(Write context);
    }

    public interface Selector extends Validated {
        Codec<Selector> CODEC = CausalityRegistries.SELECTOR_TYPE.byNameCodec().dispatch("type", Selector::codec, Function.identity());

        MapCodec<? extends Selector> codec();

        List<String> select(List<String> candidates, long seed);
    }
}
