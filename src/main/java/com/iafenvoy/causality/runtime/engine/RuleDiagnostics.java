package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.api.RuleApi;
import com.iafenvoy.causality.data.ProfileDefinition;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.data.event.EventDefinition;
import com.iafenvoy.causality.data.event.condition.BuiltinCondition;
import com.iafenvoy.causality.data.event.condition.NotCondition;
import com.iafenvoy.causality.data.event.effect.InstanceEffect;
import com.iafenvoy.causality.data.event.effect.LinkEffect;
import com.iafenvoy.causality.data.event.effect.SucceedSectEffect;
import com.iafenvoy.causality.data.history.Almanac;
import com.iafenvoy.causality.data.simulation.RegionalPolicy;
import com.iafenvoy.causality.data.simulation.Simulation;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;

import java.util.*;

import static com.iafenvoy.causality.data.DefinitionFields.*;

/**
 * Collect all independently diagnosable rule references before building the executable index.
 */
final class RuleDiagnostics {
    private final List<String> errors = new ArrayList<>();
    private final Set<String> signals = new TreeSet<>();
    private final Map<String, Object> defaults = new TreeMap<>();
    private final ObjectCatalog catalog;
    private final WorldCalendar calendar;

    private RuleDiagnostics(ObjectCatalog catalog, WorldCalendar calendar) {
        this.catalog = catalog;
        this.calendar = calendar;
    }

    static void validate(ProfileDefinition profile, ObjectCatalog catalog,
                         Almanac history, WorldCalendar calendar, Simulation simulation) {
        RuleDiagnostics diagnostics = new RuleDiagnostics(catalog, calendar);
        diagnostics.run(profile, history, simulation);
        if (!diagnostics.errors.isEmpty())
            throw new IllegalArgumentException("Invalid rule references (" + diagnostics.errors.size() + "):\n"
                    + String.join("\n", diagnostics.errors));
    }

    private void check(String path, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ex) {
            this.errors.add(path + ": " + ex.getMessage());
        }
    }

    private void signal(String path, String signal) {
        this.check(path, () -> {
            String id = Identifier.parse(signal).toString();
            if (!this.signals.contains(id)) throw new IllegalArgumentException("Unbound signal " + id);
        });
    }

    private RuleApi.References references(String path, Rules compiler) {
        return new RuleApi.References() {
            @Override
            public void signal(String id) {
                RuleDiagnostics.this.signal(path, id);
            }

            @Override
            public void fact(String key) {
                RuleDiagnostics.this.check(path, () -> compiler.key(key));
            }

            @Override
            public void objectType(String id) {
                RuleDiagnostics.this.check(path, () -> RuleDiagnostics.this.catalog.type(Identifier.parse(id).toString()));
            }

            @Override
            public void namePool(String id) {
                RuleDiagnostics.this.check(path, () -> {
                    if (!RuleDiagnostics.this.catalog.pools().containsKey(Identifier.parse(id)))
                        throw new IllegalArgumentException("Unknown name pool " + id);
                });
            }
        };
    }

    private void run(ProfileDefinition profile, Almanac history, Simulation simulation) {
        // Discover targets first so forward references and event order are immaterial.
        for (Holder<EventDefinition> ref : profile.entries()) {
            String prefix = ref.getRegisteredName() + "#";
            ref.value().facts().forEach((key, value) -> this.check("Event " + prefix + "facts." + key,
                    () -> this.defaults.put(prefix + local(key), value.raw())));
            for (EventDefinition.Rule rule : ref.value().rules()) rule.on().ifPresent(id -> this.signals.add(id.toString()));
        }
        simulation.regionalHistory().ifPresent(policy -> {
            Set<Identifier> global = new HashSet<>();
            for (Holder<EventDefinition> ref : profile.entries())
                if (ref.value().scope().kind().equals("world"))
                    for (EventDefinition.Rule rule : ref.value().rules()) rule.on().ifPresent(global::add);
            Set<Identifier> required = new TreeSet<>(policy.milestones().keySet());
            for (RegionalPolicy.Entity entity : policy.entities()) {
                required.addAll(entity.requires());
                required.addAll(entity.forbids());
                this.check("regional_history.entities." + entity.id(), () -> this.calendar.interval(entity.lifespan()).delay(0));
            }
            required.removeAll(global);
            for (Identifier id : required) this.errors.add("regional_history: missing world rule for " + id);
        });
        for (Identifier choice : profile.choices()) this.signal("choices[" + choice + "]", choice.toString());
        for (Identifier trigger : profile.triggers().keySet())
            this.signal("triggers[" + trigger + "]", trigger.toString());
        for (ObjectCatalog.Type type : this.catalog.types().values())
            type.growth().forEach((stat, growth) -> {
                if (growth.signal() != null)
                    this.signal("Object " + type.id() + ".growth." + stat + ".signal", growth.signal());
            });
        for (Holder<EventDefinition> ref : profile.entries()) {
            String prefix = ref.getRegisteredName() + "#";
            EventDefinition event = ref.value();
            Rules compiler = new Rules(prefix, this.defaults, history, this.calendar);
            String kind = event.scope().kind();
            String selection = "one";
            if (kind.equals("object")) {
                kind = event.scope().type().map(Holder::getRegisteredName).orElse("");
                String objectKind = kind;
                this.check("Event " + ref.getRegisteredName() + ".scope.type", () -> this.catalog.type(objectKind));
                String at = "Event " + ref.getRegisteredName() + ".scope.select";
                this.check(at, () -> event.scope().select().validate(this.references(at, compiler)));
                selection = event.scope().selection();
            }
            for (EventDefinition.Rule rule : event.rules()) {
                String at = "Event " + prefix + rule.id();
                String scope = kind, select = selection;
                rule.changed().ifPresent(key -> this.check(at + ".changed", () -> compiler.key(key)));
                rule.every().ifPresent(value -> this.check(at + ".every", () -> this.calendar.interval(value).delay(0)));
                rule.when().ifPresent(node -> this.condition(node, compiler, scope, select, at + ".when", 0));
                for (int i = 0; i < rule.then().size(); i++) {
                    RuleApi.Effect node = rule.then().get(i);
                    String path = at + ".then[" + i + "]";
                    this.check(path, () -> {
                        node.validate(this.references(path, compiler));
                        if (node instanceof SucceedSectEffect && !scope.equals(simulation.sectType()))
                            throw new IllegalArgumentException("succeed_sect requires the configured sect_type");
                        if (node instanceof InstanceEffect transition) {
                            transition.onDue().ifPresent(id -> this.signal(path + ".on_due", id.toString()));
                            transition.delay().ifPresent(value -> this.check(path + ".delay", () -> this.calendar.interval(value).delay(0)));
                        }
                        if (node instanceof LinkEffect link)
                            link.duration().ifPresent(value -> this.check(path + ".duration", () -> this.calendar.interval(value).delay(0)));
                        compiler.effect(node, this.catalog, scope, select);
                    });
                }
            }
        }
    }

    private void condition(RuleApi.Condition node, Rules compiler, String kind, String selection, String path, int depth) {
        this.check(path, () -> {
            if (depth > 32) throw new IllegalArgumentException("Condition too deep");
            node.validate(this.references(path, compiler));
            if (node instanceof BuiltinCondition builtin) ConditionCompiler.validateScope(builtin, this.catalog, kind, selection);
            if (node instanceof BuiltinCondition bound && !bound.children().isEmpty()) {
                for (int i = 0; i < bound.children().size(); i++) {
                    String childPath = path + ".value" + (node instanceof NotCondition ? "" : "[" + i + "]");
                    this.condition(bound.children().get(i), compiler, kind, selection, childPath, depth + 1);
                }
                return;
            }
            compiler.condition(node, depth);
        });
    }
}
