package com.iafenvoy.causality.data;

import com.google.gson.JsonObject;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import net.minecraft.util.ExtraCodecs;

import java.util.function.Function;

public final class DataCodecs {
    public static final Codec<String> DURATION = Codec.either(Codec.STRING, Codec.LONG).xmap(v -> v.map(Function.identity(), Object::toString), Either::left);
    public static final Codec<JsonObject> OBJECT = ExtraCodecs.JSON.comapFlatMap(e -> e.isJsonObject()
            ? DataResult.success(e.getAsJsonObject()) : DataResult.error(() -> "Expected object"), v -> v);

}
