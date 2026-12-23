package com.iafenvoy.causality;

import java.util.List;
import com.google.gson.JsonObject;
import com.iafenvoy.causality.data.DataCodecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

/** Extensions must be deterministic. Only the effect context may stage writes. */
public final class RuleApi {
    private RuleApi() {}

    /** Wire format shared by built-ins and extensions. Legacy single-key nodes are rejected. */
    public static final Codec<JsonObject> NODE_CODEC = DataCodecs.OBJECT.validate(node -> {
        try {
            com.iafenvoy.causality.data.DefinitionFields.signal(node.get("type"));
            return DataResult.success(node);
        } catch (RuntimeException ex) {
            return DataResult.error(() -> "Rule operation requires a valid type: " + node);
        }
    });

    /** Extensions report references during compilation, before any transaction runs. */
    public interface References {
        void signal(String id);
        void fact(String local);
        void objectType(String id);
        void namePool(String id);
    }

    public interface Validated {
        default void validate(References references) {}
    }

    public interface Read {
        long tick();
        String owner();
        Object fact(String local);
    }

    public interface Write extends Read {
        void set(String local, Object value);
        void signal(String id);
    }

    @FunctionalInterface public interface Condition extends Validated { boolean test(Read context); }
    @FunctionalInterface public interface Effect extends Validated { void apply(Write context); }
    @FunctionalInterface public interface Selector extends Validated { List<String> select(List<String> candidates, long seed); }
}
