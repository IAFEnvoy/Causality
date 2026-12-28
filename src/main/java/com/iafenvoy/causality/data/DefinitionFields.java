package com.iafenvoy.causality.data;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;

import java.util.function.Function;

public final class DefinitionFields {
    public static final Codec<String> DURATION = Codec.either(Codec.STRING, Codec.LONG).xmap(v -> v.map(Function.identity(), Object::toString), Either::left);

    public static String local(String id) {
        if (!id.matches("[a-z0-9_.-]+"))
            throw new IllegalArgumentException("Invalid local key: " + id);
        return id;
    }
}
