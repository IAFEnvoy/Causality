package com.iafenvoy.causality.data;

public final class DefinitionFields {
    private DefinitionFields() {}

    public static String local(String id) {
        if (!id.matches("[a-z0-9_.-]+"))
            throw new IllegalArgumentException("Invalid local key: " + id);
        return id;
    }
}
