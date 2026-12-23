package com.iafenvoy.causality.data.event;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

/** Scalar used by event definitions; the ledger keeps its existing NBT value format. */
public sealed interface FactValue {
    Codec<FactValue> CODEC = new Codec<>() {
        @Override
        public <T> DataResult<Pair<FactValue, T>> decode(DynamicOps<T> ops, T input) {
            DataResult<FactValue> scalar;
            if (ops.getStringValue(input).result().isPresent()) {
                scalar = TEXT.parse(ops, input).map(Text::new);
            } else if (ops.getNumberValue(input).result().isPresent()) {
                // Facts persist their kind. Never truncate a fractional fact or reinterpret 0/1 as flags.
                scalar = ops.getNumberValue(input).flatMap(number -> {
                    double value = number.doubleValue();
                    return value == number.intValue() ? DataResult.success(new Number(number.intValue()))
                            : DataResult.error(() -> "Expected a 32-bit fact integer");
                });
            } else {
                scalar = ops.getBooleanValue(input).map(Flag::new);
            }
            return scalar.map(value -> Pair.of(value, ops.empty()));
        }

        @Override
        public <T> DataResult<T> encode(FactValue input, DynamicOps<T> ops, T prefix) {
            return switch (input) {
                case Text text -> TEXT.encode(text.value(), ops, prefix);
                case Flag flag -> BOOL.encode(flag.value(), ops, prefix);
                case Number number -> INT.encode(number.value(), ops, prefix);
            };
        }
    };
    Codec<String> TEXT = Codec.string(0, 512);

    Object raw();
    record Text(String value) implements FactValue { @Override
    public String raw() { return this.value; } }
    record Flag(boolean value) implements FactValue { @Override
    public Boolean raw() { return this.value; } }
    record Number(int value) implements FactValue { @Override
    public Integer raw() { return this.value; } }
}
