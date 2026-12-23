package com.iafenvoy.causality.runtime.engine;

import java.util.*;

/**
 * A bounded score table; canonical UUID order breaks ties, never arrival order or display name.
 */
final class Roster {
    private record Row(UUID id, int score, boolean claimed) {
    }

    private final Map<UUID, Row> rows = new TreeMap<>();
    private boolean ranked;

    static Roster parse(String value) {
        Roster roster = new Roster();
        roster.ranked = value.startsWith("!");
        if (roster.ranked) value = value.substring(1);
        if (!value.isEmpty())
            for (String entry : value.split(";")) {
                String[] fields = entry.split(":");
                UUID id = UUID.fromString(fields[0]);
                roster.rows.put(id, new Row(id, Integer.parseInt(fields[1]), fields[2].equals("1")));
            }
        return roster;
    }

    int size() {
        return this.rows.size();
    }

    private List<Row> order() {
        return this.rows.values().stream().sorted(Comparator.comparingInt(Row::score).reversed().thenComparing(Row::id)).toList();
    }

    boolean test(UUID id, String check) {
        Row row = this.rows.get(id);
        return row != null && switch (check) {
            case "member" -> true;
            case "winner" -> this.ranked && this.order().getFirst().id.equals(id);
            case "claimed" -> row.claimed;
            default -> throw new IllegalArgumentException(check);
        };
    }

    String update(UUID id, String operation) {
        Objects.requireNonNull(id, "Missing actor");
        switch (operation) {
            case "join" -> {
                if (this.ranked || this.rows.size() >= 64 || this.rows.containsKey(id))
                    throw new IllegalStateException("Registration closed, full or duplicate");
                this.rows.put(id, new Row(id, 0, false));
            }
            case "withdraw" -> {
                if (this.ranked || this.rows.remove(id) == null)
                    throw new IllegalStateException("Cannot withdraw");
            }
            case "claim" -> {
                if (!this.rows.containsKey(id) || this.rows.get(id).claimed)
                    throw new IllegalStateException("No unclaimed entry");
                this.rows.put(id, new Row(id, this.rows.get(id).score, true));
            }
            default -> throw new IllegalArgumentException(operation);
        }
        return this.encode();
    }

    String score(Turn turn, int round, int bound) {
        this.ranked = true;
        this.rows.replaceAll((id, row) -> new Row(id, Math.addExact(row.score, turn.roll(round + "/" + id, bound)), row.claimed));
        return this.encode();
    }

    private String encode() {
        StringJoiner out = new StringJoiner(";", this.ranked ? "!" : "", "");
        for (Row row : this.order()) out.add(row.id + ":" + row.score + ":" + (row.claimed ? 1 : 0));
        return out.toString();
    }
}
