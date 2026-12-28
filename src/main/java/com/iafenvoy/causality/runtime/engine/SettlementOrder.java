package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.api.SkipSettlement.Participant;
import net.minecraft.resources.Identifier;

import java.util.*;

/**
 * Runtime wiring only. Durable watermarks belong to TimelineProgress.
 */
final class SettlementOrder {
    private final NavigableMap<Identifier, Step> steps = new TreeMap<>();
    private List<Identifier> order = List.of();

    void register(Identifier id, Set<Identifier> after, Participant handler) {
        Step step = new Step(Set.copyOf(after), Objects.requireNonNull(handler));
        if (this.steps.putIfAbsent(id, step) != null)
            throw new IllegalStateException("Duplicate participant " + id);
        Set<Identifier> remaining = new TreeSet<>(this.steps.keySet());
        List<Identifier> sorted = new ArrayList<>();
        while (!remaining.isEmpty()) {
            Optional<Identifier> next = remaining.stream().filter(key -> Collections.disjoint(this.steps.get(key).after(), remaining)).findFirst();
            if (next.isEmpty()) {
                this.steps.remove(id);
                throw new IllegalArgumentException("Cyclic settlement dependencies involving " + remaining);
            }
            sorted.add(next.get());
            remaining.remove(next.get());
        }
        this.order = List.copyOf(sorted);
    }

    List<Identifier> order() {
        return this.order;
    }

    Participant get(Identifier id) {
        Step step = this.steps.get(id);
        return step == null ? null : step.handler();
    }

    private Optional<Identifier> missing() {
        return this.steps.values().stream().flatMap(step -> step.after().stream()).filter(id -> !this.steps.containsKey(id)).min(Comparator.naturalOrder());
    }

    void validate() {
        this.missing().ifPresent(id -> {
            throw new IllegalStateException("Missing settlement dependency " + id);
        });
    }

    Optional<Identifier> pending(Map<Identifier, Long> watermarks, long target) {
        // A restored world may still need a provider whose mod is absent.
        for (Map.Entry<Identifier, Long> entry : watermarks.entrySet())
            if (entry.getValue() != target && !this.steps.containsKey(entry.getKey()))
                return Optional.of(entry.getKey());
        return this.missing().or(() -> this.order.stream().filter(id -> watermarks.get(id) != target).findFirst());
    }

    private record Step(Set<Identifier> after, Participant handler) {
    }
}
