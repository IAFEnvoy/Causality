package com.iafenvoy.causality.runtime;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iafenvoy.causality.RuleApi;
import com.iafenvoy.causality.WorldCalendar;
import com.iafenvoy.causality.data.*;
import com.iafenvoy.causality.registry.CausalityRegistries;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;

import java.util.*;

import static com.iafenvoy.causality.data.DefinitionFields.*;

/** Collect all independently diagnosable rule references before building the executable index. */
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

    static void validate(ProfileDefinition profile, ObjectCatalog catalog, HolderLookup.Provider lookup,
                         Almanac history, WorldCalendar calendar, Simulation simulation) {
        RuleDiagnostics diagnostics = new RuleDiagnostics(catalog, calendar);
        diagnostics.run(profile, lookup, history, simulation);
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
            public void signal(String id) { RuleDiagnostics.this.signal(path, id); }
            public void fact(String key) {
                check(path, () -> compiler.key(new com.google.gson.JsonPrimitive(key)));
            }
            public void objectType(String id) {
                check(path, () -> catalog.type(Identifier.parse(id).toString()));
            }
            public void namePool(String id) {
                check(path, () -> {
                    if (!catalog.pools().containsKey(Identifier.parse(id)))
                        throw new IllegalArgumentException("Unknown name pool " + id);
                });
            }
        };
    }

    private void run(ProfileDefinition profile, HolderLookup.Provider lookup, Almanac history, Simulation simulation) {
        // Discover targets first so forward references and event order are immaterial.
        for (var ref : profile.entries()) {
            String prefix = ref.getRegisteredName() + "#";
            ref.value().facts().forEach((key, value) -> this.check("Event " + prefix + "facts." + key,
                    () -> this.defaults.put(prefix + local(key), scalar(value))));
            for (var rule : ref.value().rules()) rule.on().ifPresent(id -> this.signals.add(id.toString()));
        }
        simulation.regionalHistory().ifPresent(policy -> {
            Set<Identifier> global = new HashSet<>();
            for (var ref : profile.entries()) if (ref.value().scope().kind().equals("world"))
                for (var rule : ref.value().rules()) rule.on().ifPresent(global::add);
            Set<Identifier> required = new TreeSet<>(policy.milestones().keySet());
            for (var entity : policy.entities()) {
                required.addAll(entity.requires());
                required.addAll(entity.forbids());
                this.check("regional_history.entities." + entity.id(), () -> this.calendar.interval(entity.lifespan()).delay(0));
            }
            required.removeAll(global);
            for (Identifier id : required) this.errors.add("regional_history: missing world rule for " + id);
        });
        for (Identifier choice : profile.choices()) this.signal("choices[" + choice + "]", choice.toString());
        for (Identifier trigger : profile.triggers().keySet()) this.signal("triggers[" + trigger + "]", trigger.toString());
        for (ObjectCatalog.Type type : this.catalog.types().values())
            type.growth().forEach((stat, growth) -> {
                if (growth.signal() != null)
                    this.signal("Object " + type.id() + ".growth." + stat + ".signal", growth.signal());
            });
        for (var ref : profile.entries()) {
            String prefix = ref.getRegisteredName() + "#";
            EventDefinition event = ref.value();
            Rules compiler = new Rules(prefix, this.defaults, lookup, history, this.calendar);
            String kind = event.scope().kind();
            String selection = "one";
            if (kind.equals("object")) {
                kind = event.scope().type().map(holder -> holder.getRegisteredName()).orElse("");
                String objectKind = kind;
                this.check("Event " + ref.getRegisteredName() + ".scope.type", () -> this.catalog.type(objectKind));
                if (event.scope().select().isJsonObject()) {
                    this.check("Event " + ref.getRegisteredName() + ".scope.select", () -> {
                        RuleApi.Selector selector = compiler.extension(CausalityRegistries.SELECTOR_TYPE, event.scope().select());
                        selector.validate(this.references("Event " + ref.getRegisteredName() + ".scope.select", compiler));
                    });
                    if ("causality:pair".equals(text(event.scope().select().getAsJsonObject().get("type")))) selection = "pair";
                    if ("causality:all".equals(text(event.scope().select().getAsJsonObject().get("type")))) selection = "all";
                }
            }
            for (EventDefinition.Rule rule : event.rules()) {
                String at = "Event " + prefix + rule.id();
                String scope = kind, select = selection;
                rule.changed().ifPresent(key -> this.check(at + ".changed", () -> compiler.key(key)));
                rule.every().ifPresent(value -> this.check(at + ".every", () -> this.calendar.interval(value).delay(0)));
                rule.when().ifPresent(node -> this.condition(node, compiler, scope, select, at + ".when", 0));
                for (int i = 0; i < rule.then().size(); i++) {
                    JsonObject node = rule.then().get(i);
                    String path = at + ".then[" + i + "]";
                    this.check(path, () -> {
                        RuleApi.Effect decoded = compiler.extension(CausalityRegistries.EFFECT_TYPE, node);
                        decoded.validate(this.references(path, compiler));
                        if (decoded instanceof Rules.BoundEffect<?> bound) {
                            for (Rules.SignalReference reference : bound.signals())
                                this.signal(path + reference.path(), reference.signal());
                            if (bound.sectOnly() && !scope.equals(simulation.sectType()))
                                throw new IllegalArgumentException("succeed_sect requires the configured sect_type");
                        }
                        if (decoded instanceof WorldRules.Transition transition) {
                            transition.onDue().ifPresent(id -> this.signal(path + ".on_due", id.toString()));
                            transition.delay().ifPresent(value -> this.check(path + ".delay", () -> this.calendar.interval(value).delay(0)));
                        }
                        if (decoded instanceof WorldRules.Link link)
                            link.duration().ifPresent(value -> this.check(path + ".duration", () -> this.calendar.interval(value).delay(0)));
                        compiler.effect(node, this.catalog, scope, select);
                    });
                }
            }
        }
    }

    private void condition(JsonObject node, Rules compiler, String kind, String selection, String path, int depth) {
        this.check(path, () -> {
            if (depth > 32) throw new IllegalArgumentException("Condition too deep");
            RuleApi.Condition decoded = compiler.extension(CausalityRegistries.CONDITION_TYPE, node);
            decoded.validate(this.references(path, compiler));
            if (decoded instanceof Rules.BoundCondition<?> bound && !bound.children().isEmpty()) {
                for (int i = 0; i < bound.children().size(); i++) {
                    String childPath = path + ".value" + (bound.singleChild() ? "" : "[" + i + "]");
                    this.condition(bound.children().get(i), compiler, kind, selection, childPath, depth + 1);
                }
                return;
            }
            compiler.condition(node, depth);
            compiler.validateCondition(node, this.catalog, kind, selection, depth);
        });
    }
}
