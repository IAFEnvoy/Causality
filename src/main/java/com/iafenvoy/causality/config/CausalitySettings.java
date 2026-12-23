package com.iafenvoy.causality.config;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.jupiter.config.container.AutoInitConfigContainer;
import com.iafenvoy.jupiter.config.entry.IntegerEntry;
import com.iafenvoy.jupiter.config.entry.StringEntry;

public final class CausalitySettings {
    public static final Server SERVER = new Server();
    public static final Common COMMON = new Common();

    public static final class Server extends AutoInitConfigContainer {
        public final Content content = new Content();

        Server() {
            super(Causality.id("server"), "config.causality.server", "./config/causality-server.json");
        }
    }

    public static final class Content extends AutoInitConfigContainer.AutoInitConfigCategoryBase {
        public final StringEntry profile = StringEntry.builder("config.causality.profile", "causality:default").key("profile").build();

        public final StringEntry updatePolicy = StringEntry.builder("config.causality.updatePolicy", "compatible").key("updatePolicy").build();

        Content() {
            super("content", "config.causality.content");
        }
    }

    public static final class Common extends AutoInitConfigContainer {
        public final Scheduler scheduler = new Scheduler();
        public final Workers workers = new Workers();

        Common() {
            super(Causality.id("common"), "config.causality.common", "./config/causality-common.json");
        }
    }

    private static IntegerEntry number(String key, int value, int min, int max) {
        return IntegerEntry.builder("config.causality." + key, value).key(key).min(min).max(max).build();
    }

    public static final class Scheduler extends AutoInitConfigContainer.AutoInitConfigCategoryBase {
        public final IntegerEntry historyLimit = number("historyLimit", 500000, 1000, 5000000);
        public final IntegerEntry softBudgetUs = number("softBudgetUs", 1000, 1, 50000);
        public final IntegerEntry maxWorkUnitsPerTick = number("maxWorkUnitsPerTick", 128, 1, 65536);

        Scheduler() {
            super("scheduler", "config.causality.scheduler");
        }
    }

    public static final class Workers extends AutoInitConfigContainer.AutoInitConfigCategoryBase {
        public final IntegerEntry bootstrapParallelismCap = number("bootstrapParallelismCap", 4, 1, 64);
        public final IntegerEntry runtimeParallelismCap = number("runtimeParallelismCap", 2, 1, 64);
        public final IntegerEntry maxUncommittedTasks = number("maxUncommittedTasks", 32, 1, 4096);
        public final IntegerEntry maxPrefetchTasks = number("maxPrefetchTasks", 8, 0, 4095);

        Workers() {
            super("workers", "config.causality.workers");
        }
    }
}
