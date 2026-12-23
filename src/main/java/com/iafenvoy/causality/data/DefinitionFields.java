package com.iafenvoy.causality.data;

import com.google.gson.*;
import net.minecraft.resources.Identifier;

import java.util.*;

/** Strict scalar validation for rule operands before compilation. */
public final class DefinitionFields {
    private DefinitionFields() {
    }

    public static int integer(JsonElement e, int min, int max) {
        if (!(scalar(e) instanceof Integer n) || n < min || n > max)
            throw new IllegalArgumentException("Expected " + min + ".." + max + ": " + e);
        return n;
    }

    public static Object scalar(JsonElement e) {
        if (!(e instanceof JsonPrimitive p)) throw new IllegalArgumentException("Expected a string, boolean or integer");
        if (p.isNumber()) {
            try {
                return p.getAsBigDecimal().intValueExact();
            } catch (ArithmeticException | NumberFormatException ex) {
                throw new IllegalArgumentException("Expected a 32-bit integer: " + p, ex);
            }
        }
        if (p.isBoolean()) return p.getAsBoolean();
        if (p.getAsString().length() > 512) throw new IllegalArgumentException("Text too long");
        return p.getAsString();
    }

    public static String text(JsonElement e) {
        if (scalar(e) instanceof String s) return s;
        throw new IllegalArgumentException("Expected string: " + e);
    }

    public static String signal(JsonElement e) {
        return Identifier.parse(text(e)).toString();
    }

    public static String local(String id) {
        if (!id.matches("[a-z0-9_.-]+"))
            throw new IllegalArgumentException("Invalid local key: " + id);
        return id;
    }

    public static boolean bool(JsonElement value) {
        if (!(value instanceof JsonPrimitive p) || !p.isBoolean())
            throw new IllegalArgumentException("Boolean expected: " + value);
        return p.getAsBoolean();
    }

    public static void fields(JsonObject obj, String... allowed) {
        for (String key : obj.keySet())
            if (!Arrays.asList(allowed).contains(key))
                throw new IllegalArgumentException("Unsupported field: " + key);
    }

    public static void require(JsonObject obj, String key, String expected) {
        if (!new JsonPrimitive(expected).equals(obj.get(key)))
            throw new IllegalArgumentException("Unsupported " + key + ": " + obj.get(key));
    }
}
