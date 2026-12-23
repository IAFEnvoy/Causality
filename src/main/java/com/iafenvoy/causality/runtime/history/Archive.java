package com.iafenvoy.causality.runtime.history;

import com.google.common.collect.LinkedListMultimap;
import com.google.common.collect.ListMultimap;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.data.history.BookIndex;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Rebuilt only from published passages. Per-author ranges are ordered by (logical tick, event
 * serial).
 */
public final class Archive {
    private final ListMultimap<String, Passage> shelves = LinkedListMultimap.create();

    public void append(long id, JournalRecord record, String primary) {
        if (record instanceof JournalRecord.Chapter chapter && !chapter.views().containsKey(primary))
            this.add(primary, chapter.tick(), id, chapter.text(), Map.of());
        Map<String, String> views = switch (record) {
            case JournalEntry event -> event.views().orElse(Map.of());
            case JournalRecord.Chapter chapter -> chapter.views();
        };
        views.forEach((author, text) -> {
            Map<String, String> localized = new HashMap<>();
            if (record instanceof JournalEntry event) event.variants().forEach((code, translations) -> {
                if (translations.containsKey(author)) localized.put(code, translations.get(author));
            });
            this.add(author, record.tick(), id, text, Map.copyOf(localized));
        });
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

    public List<String> read(BookIndex index, long now, WorldCalendar calendar, String language) {
        if (!index.valid() || now >= index.expires()) return List.of();
        List<Passage> rows = this.shelves.get(index.author().toString());
        int start = bound(rows, index.from(), Long.MAX_VALUE, true);
        int end = bound(rows, Math.min(now, index.to()), index.edition(), false);
        long offset = start + (index.volume() - 1L) * BookIndex.VOLUME_SIZE;
        if (offset >= end) return List.of();
        return rows.subList((int) offset, (int) Math.min(end, offset + BookIndex.VOLUME_SIZE)).stream()
                .map(p -> (calendar == null ? "" : calendar.label(p.tick, p.serial, language) + "\n") + (language == null ? p.text : p.localized.getOrDefault(language, p.text))).toList();
    }

    private record Passage(long tick, long serial, String text, Map<String, String> localized) {
    }
}
