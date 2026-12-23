package com.iafenvoy.causality.runtime;

import com.google.common.collect.LinkedListMultimap;
import com.google.common.collect.ListMultimap;
import com.iafenvoy.causality.BookIndex;
import com.iafenvoy.causality.WorldCalendar;
import net.minecraft.nbt.CompoundTag;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Rebuilt only from published passages. Per-author ranges are ordered by (logical tick, event
 * serial).
 */
public final class Archive {
    private final ListMultimap<String, Passage> shelves = LinkedListMultimap.create();

    void append(long id, CompoundTag record, String primary) {
        long tick = record.getLongOr("tick", 0);
        CompoundTag views = record.getCompoundOrEmpty("views");
        if (record.contains("text") && !views.contains(primary))
            this.add(primary, tick, id, record.getStringOr("text", ""), Map.of());
        CompoundTag variants = record.getCompoundOrEmpty("variants");
        for (String author : views.keySet()) {
            Map<String, String> localized = new HashMap<>();
            for (String code : variants.keySet()) variants.getCompoundOrEmpty(code).getString(author).ifPresent(text -> localized.put(code, text));
            this.add(author, tick, id, views.getStringOr(author, ""), Map.copyOf(localized));
        }
    }

    private void add(String author, long tick, long id, String text, Map<String, String> localized) {
        if (!text.isBlank())
            this.shelves.put(author, new Passage(tick, id, text, localized));
    }

    private static int bound(List<Passage> rows, long tick, long edition, boolean lower) {
        int left = 0, right = rows.size();
        while (left < right) {
            int mid = (left + right) >>> 1;
            Passage row = rows.get(mid);
            if (row.serial > edition || (lower ? row.tick >= tick : row.tick > tick)) right = mid;
            else left = mid + 1;
        }
        return left;
    }

    List<String> read(BookIndex index, long now, WorldCalendar calendar, String language) {
        if (!index.valid() || now >= index.expires()) return List.of();
        List<Passage> rows = this.shelves.get(index.author().toString());
        int start = bound(rows, index.from(), Long.MAX_VALUE, true);
        int end = bound(rows, Math.min(now, index.to()), index.edition(), false);
        long offset = start + (index.volume() - 1L) * BookIndex.VOLUME_SIZE;
        if (offset >= end) return List.of();
        return rows.subList((int) offset, (int) Math.min(end, offset + BookIndex.VOLUME_SIZE)).stream()
                .map(p -> (calendar == null ? "" : calendar.label(p.tick, p.serial, language) + "\n")
                        + (language == null ? p.text : p.localized.getOrDefault(language, p.text))).toList();
    }

    private record Passage(long tick, long serial, String text, Map<String, String> localized) {
    }
}
