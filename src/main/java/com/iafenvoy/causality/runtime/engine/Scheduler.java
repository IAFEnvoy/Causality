package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.runtime.engine.LedgerSnapshot.Scheduled;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.*;

/**
 * Single writer. Only authoritative rows are serialized; the ordered queue is rebuilt on load.
 */
final class Scheduler {
    record Job(long due, String key) implements Comparable<Job> {
        @Override
        public int compareTo(Job other) {
            int n = Long.compare(this.due, other.due);
            return n == 0 ? this.key.compareTo(other.key) : n;
        }
    }

    record Failure(long id, String key, Scheduled original, long tick, String reason, int retries, boolean stale) {
        static final Codec<Failure> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("id").forGetter(Failure::id), Codec.STRING.fieldOf("key").forGetter(Failure::key),
                Scheduled.CODEC.fieldOf("original").forGetter(Failure::original), Codec.LONG.fieldOf("tick").forGetter(Failure::tick),
                Codec.STRING.fieldOf("reason").forGetter(Failure::reason), Codec.INT.fieldOf("retries").forGetter(Failure::retries),
                Codec.BOOL.optionalFieldOf("stale", false).forGetter(Failure::stale)
        ).apply(i, Failure::new));

        Failure supersede() {
            return new Failure(this.id, this.key, this.original, this.tick, this.reason, this.retries, true);
        }
    }

    record Change(long tick, String key, String action, long source, long previous, String signal, long due) {
        static final Codec<Change> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("tick").forGetter(Change::tick), Codec.STRING.fieldOf("key").forGetter(Change::key),
                Codec.STRING.fieldOf("action").forGetter(Change::action), Codec.LONG.fieldOf("source").forGetter(Change::source),
                Codec.LONG.fieldOf("previous").forGetter(Change::previous), Codec.STRING.fieldOf("signal").forGetter(Change::signal),
                Codec.LONG.fieldOf("due").forGetter(Change::due)
        ).apply(i, Change::new));
    }

    static final MapCodec<Scheduler> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.unboundedMap(Codec.STRING, Scheduled.CODEC).optionalFieldOf("jobs", Map.of()).forGetter(s -> s.jobs),
            Failure.CODEC.listOf().optionalFieldOf("failedJobs", List.of()).forGetter(s -> List.copyOf(s.failures.values())),
            Codec.LONG.optionalFieldOf("lastFailure", 0L).forGetter(s -> s.lastFailure),
            Change.CODEC.listOf().optionalFieldOf("timerHistory", List.of()).forGetter(s -> s.history)
    ).apply(i, Scheduler::new));
    final NavigableSet<Job> queue = new TreeSet<>();
    final Map<String, Scheduled> jobs = new HashMap<>();
    final NavigableMap<Long, Failure> failures = new TreeMap<>();
    final List<Change> history = new ArrayList<>();
    private final Map<String, Long> retryable = new HashMap<>();
    private long lastFailure;

    Scheduler() {
    }

    private Scheduler(Map<String, Scheduled> jobs, List<Failure> failed, long last, List<Change> history) {
        this.lastFailure = last;
        jobs.forEach(this::put);
        for (Failure f : failed) {
            if (!f.stale && this.retryable.put(f.key, f.id) != null)
                throw new IllegalArgumentException("Duplicate retryable job");
            if (this.failures.put(f.id, f) != null || f.id <= 0 || f.id > last)
                throw new IllegalArgumentException("Invalid failed job id");
        }
        this.history.addAll(history);
    }

    private void put(String key, Scheduled timer) {
        this.jobs.put(key, timer);
        this.queue.add(new Job(timer.due(), key));
    }

    Scheduled pop(Job job) {
        this.queue.remove(job);
        return this.jobs.remove(job.key);
    }

    void replace(long tick, Turn.Timer next, Ledger.Origin origin) {
        String key = next.key();
        Scheduled prior = this.jobs.remove(key);
        if (prior != null) this.queue.remove(new Job(prior.due(), key));
        Long failed = this.retryable.remove(key);
        if (failed != null) this.failures.computeIfPresent(failed, (id, f) -> f.supersede());
        Scheduled timer = next.signal() == null ? null : new Scheduled(next.due(), next.parent(), next.signal(), origin);
        if (timer != null) this.put(key, timer);
        if (timer != null || prior != null)
            this.log(tick, key, timer == null ? "cancel" : prior == null ? "schedule" : "replace",
                    next.parent(), prior == null ? 0 : prior.parent(), timer == null ? prior : timer);
    }

    void log(long tick, String key, String action, long source, long previous, Scheduled timer) {
        if (!key.startsWith("~area/") && (source > 0 || previous > 0 || action.equals("fail")))
            this.history.add(new Change(tick, key, action, source, previous, timer.signal(), timer.due()));
    }

    void removeFailure(Failure failure) {
        this.failures.remove(failure.id);
        this.retryable.remove(failure.key, failure.id);
    }

    void fail(long tick, String key, Scheduled timer, RuntimeException ex, Failure retry) {
        long id = retry == null ? ++this.lastFailure : retry.id;
        String reason = ex.getClass().getSimpleName() + ": " + ex.getMessage();
        this.failures.put(id, new Failure(id, key, timer, tick, reason.substring(0, Math.min(reason.length(), 512)),
                retry == null ? 0 : retry.retries + 1, this.jobs.containsKey(key)));
        if (!this.jobs.containsKey(key)) this.retryable.put(key, id);
        this.log(tick, key, "fail", 0, timer.parent(), timer);
    }
}
