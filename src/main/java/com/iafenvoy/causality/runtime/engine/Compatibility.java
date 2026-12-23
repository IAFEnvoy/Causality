package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.config.CausalitySettings;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.*;

/**
 * Only future rules may change. Never reinterpret stored facts, calendar ticks or geography.
 */
public final class Compatibility {
    static final int STORAGE = 2, SEMANTICS = 1;

    record Binding(String profile, String version, Manifest manifest) {
        static final Codec<Binding> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("profile").forGetter(Binding::profile),
                Codec.STRING.fieldOf("version").forGetter(Binding::version),
                Manifest.CODEC.fieldOf("manifest").forGetter(Binding::manifest)
        ).apply(i, Binding::new));
    }

    static Binding bind(Binding data, String id, Program plan, Collection<LedgerSnapshot.Scheduled> jobs) {
        String mode = CausalitySettings.SERVER.content.updatePolicy.getValue();
        if (!Set.of("compatible", "strict").contains(mode))
            throw new IllegalStateException("Unknown content.updatePolicy: " + mode);
        Manifest next = plan.manifest();
        if (data != null) {
            if (!id.equals(data.profile)) throw mismatch(id, "different profile");
            String oldVersion = data.version;
            boolean changed = !oldVersion.equals(plan.version());
            if (changed && mode.equals("strict"))
                throw mismatch(id, "strict policy: " + oldVersion + " -> " + plan.version());
            Manifest prior = data.manifest;
            if (prior.storage != STORAGE || prior.semantics != SEMANTICS || !prior.layout.equals(next.layout))
                throw mismatch(id, "storage, simulation, calendar or geography changed");
            for (Map.Entry<String, String> entry : prior.fields.entrySet())
                if (!entry.getValue().equals(next.fields.get(entry.getKey()))) throw mismatch(id, entry.getKey());
            if (!new HashSet<>(next.signals).containsAll(prior.signals))
                throw mismatch(id, "removed subscriptions");
            if (changed) for (LedgerSnapshot.Scheduled job : jobs)
                if (!plan.subscriptions().containsKey(job.signal()))
                    throw mismatch(id, "unresolved timer: " + job.signal());
        }
        return new Binding(id, plan.version(), next);
    }

    private static IllegalStateException mismatch(String id, String detail) {
        return new IllegalStateException("Restore original datapack: " + id + " (" + detail + "). No history was regenerated.");
    }

    public record Manifest(int storage, int semantics, String layout, Map<String, String> fields, List<String> signals,
                           String presentation) {
        static final Codec<Manifest> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("storage").forGetter(Manifest::storage),
                Codec.INT.fieldOf("semantics").forGetter(Manifest::semantics),
                Codec.STRING.fieldOf("layout").forGetter(Manifest::layout),
                Codec.unboundedMap(Codec.STRING, Codec.STRING).fieldOf("fields").forGetter(Manifest::fields),
                Codec.STRING.listOf().fieldOf("signals").forGetter(Manifest::signals),
                Codec.STRING.fieldOf("presentation").forGetter(Manifest::presentation)
        ).apply(i, Manifest::new));
    }
}
