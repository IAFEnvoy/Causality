package com.iafenvoy.causality.data;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;

import java.util.function.Function;

public final class DataCodecs {
    public static final Codec<String> DURATION = Codec.either(Codec.STRING, Codec.LONG).xmap(v -> v.map(Function.identity(), Object::toString), Either::left);
}
