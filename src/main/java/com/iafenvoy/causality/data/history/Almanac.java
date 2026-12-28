package com.iafenvoy.causality.data.history;

import com.iafenvoy.causality.util.SeededDraw;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;


/**
 * Immutable chapter inputs; workers never receive registry or game objects.
 */
public record Almanac(String title, String author, int price, List<Chapter> chapters, String primary,
                      Map<String, Author> authors) {
    public static volatile int progress = -1;
    public static volatile boolean showProgress;
    public static volatile int simulationProgress = -1;
    public static volatile long completedAt;

    public List<Page> generate(long seed, int threads, int limit) {
        if (threads < 1 || limit < 1) throw new IllegalArgumentException("Invalid worker budget");
        progress = 0;
        try (ExecutorService pool = Executors.newFixedThreadPool(Math.min(threads, limit), Thread.ofPlatform().name("causality-history-", 0).factory())) {
            List<Page> pages = new ArrayList<>();
            for (int i = 0; i < this.chapters.size(); i += limit) {
                List<Future<Page>> futures = new ArrayList<>();
                for (Chapter chapter : this.chapters.subList(i, Math.min(i + limit, this.chapters.size())))
                    futures.add(pool.submit(() -> {
                        int pick = SeededDraw.draw(seed, "history/v1/" + chapter.id, chapter.choices.size());
                        return new Page(chapter.id, chapter.before, chapter.choices.get(pick));
                    }));
                for (Future<Page> task : futures) {
                    pages.add(task.get());
                    progress = 100 * pages.size() / this.chapters.size();
                }
            }
            return List.copyOf(pages);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        } finally {
            progress = -1;
        }
    }

    public record Chapter(String id, long before, List<Choice> choices) {
    }

    public record Author(String name, String title, int price, int loanTicks) {
    }

    public record Choice(String text, String signal, Map<String, String> views) {
    }

    public record Page(String id, long before, Choice choice) {
    }
}
