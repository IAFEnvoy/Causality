package com.iafenvoy.causality.data.history;

import java.util.UUID;

/**
 * Deterministic credit for an actor without a chosen name, including offline actors.
 */
@FunctionalInterface
public interface NameFallback {
    NameFallback PROFILE = (_, name) -> name;
    NameFallback ANONYMOUS = (_, _) -> "佚名";//FIXME::Translate

    String resolve(UUID id, String profileName);
}
