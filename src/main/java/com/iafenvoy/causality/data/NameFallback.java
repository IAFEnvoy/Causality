package com.iafenvoy.causality.data;

import java.util.UUID;

/** Deterministic credit for an actor without a chosen name, including offline actors. */
@FunctionalInterface
public interface NameFallback {
    NameFallback PROFILE = (id, name) -> name;
    NameFallback ANONYMOUS = (id, name) -> "佚名";

    String resolve(UUID id, String profileName);
}
