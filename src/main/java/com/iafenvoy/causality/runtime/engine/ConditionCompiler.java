package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.iafenvoy.causality.data.event.EventInstance;
import com.iafenvoy.causality.data.event.condition.*;
import com.iafenvoy.causality.data.world.Geography;

import java.util.List;
import java.util.function.IntPredicate;
import java.util.function.Predicate;

import static com.iafenvoy.causality.data.DefinitionFields.local;

final class ConditionCompiler {
    private ConditionCompiler() {}

    static Predicate<Turn> compile(BuiltinCondition node, Rules rules, int depth) {
        return switch (node) {
            case AllCondition op -> combine(op, rules, depth, true);
            case AnyCondition op -> combine(op, rules, depth, false);
            case CapacityCondition op -> {
                String id = op.objectType().toString();
                yield t -> t.objects.capacity(t.plan.catalog().type(id));
            }
            case ClaimedCondition op -> roster(rules.roster(op.roster()), "claimed");
            case EraCondition op -> {
                String id = local(op.value());
                if (rules.calendar().reform().isEmpty() && rules.calendar().eras().stream().noneMatch(era -> era.id().equals(id)))
                    throw new IllegalArgumentException("Unknown era " + id);
                yield t -> {
                    WorldCalendar.Date date = t.date();
                    t.note("era=" + (date.era() == null ? "-" : date.era().id()));
                    return date.era() != null && id.equals(date.era().id());
                };
            }
            case FactCondition op -> {
                String k = rules.key(op.fact());
                Object value = rules.typed(k, op.value());
                yield t -> value.equals(t.read(k));
            }
            case GeCondition op -> {
                String k = rules.number(op.fact());
                yield t -> (int) t.read(k) >= op.amount();
            }
            case GtCondition op -> {
                String k = rules.number(op.fact());
                yield t -> (int) t.read(k) > op.amount();
            }
            case LeCondition op -> {
                String k = rules.number(op.fact());
                yield t -> (int) t.read(k) <= op.amount();
            }
            case LinkedCondition op -> t -> t.world.linked(op);
            case LtCondition op -> {
                String k = rules.number(op.fact());
                yield t -> (int) t.read(k) < op.amount();
            }
            case MemberCondition op -> roster(rules.roster(op.roster()), "member");
            case NeCondition op -> {
                String k = rules.key(op.fact());
                Object value = rules.typed(k, op.value());
                yield t -> !value.equals(t.read(k));
            }
            case NotCondition op -> rules.condition(op.value(), depth + 1).negate();
            case OnlineCondition op -> {
                boolean expected = op.value();
                yield t -> (t.player != null) == expected;
            }
            case RelationCondition op -> {
                String value = local(op.value());
                yield t -> value.equals(t.objects.relation());
            }
            case SaturnCondition op -> t -> t.player != null && op.value().test(t.player, t.formula("condition"));
            case StageCondition op -> turn -> {
                if (op.key().equals("$due") && !turn.world.matchesDue(op.series())) return false;
                EventInstance old = turn.world.current(op.series(), turn.world.scope(op.key()), op.edition());
                return switch (op.stage()) {
                    case "absent" -> old == null;
                    case "active" -> old != null && old.active();
                    case "unclaimed" -> old != null && old.stage().equals("finished") && (op.participant().isPresent()
                            ? eligible(old, turn.world.participant(op.participant().get())) : !old.claimed() && old.claims().isEmpty());
                    default -> old != null && op.stage().equals(old.stage());
                };
            };
            case StatCondition op -> {
                String key = local(op.stat()), cmp = op.comparison();
                int n = op.amount();
                IntPredicate compare = switch (cmp) {
                    case "lt" -> x -> x < n;
                    case "le" -> x -> x <= n;
                    case "gt" -> x -> x > n;
                    case "ge" -> x -> x >= n;
                    case "eq" -> x -> x == n;
                    case "ne" -> x -> x != n;
                    default -> throw new IllegalArgumentException("Unknown stat comparison");
                };
                yield t -> compare.test(t.objects.stat(key));
            }
            case ThemeCondition op -> {
                String expected = op.value();
                yield t -> {
                    Geography geo = t.origin.geography();
                    return geo != null && expected.equals(geo.theme());
                };
            }
            case WinnerCondition op -> roster(rules.roster(op.roster()), "winner");
            case ZoneCondition op -> {
                String expected = op.value();
                yield t -> {
                    Geography geo = t.origin.geography();
                    return geo != null && expected.equals(geo.zone());
                };
            }
        };
    }

    private static Predicate<Turn> combine(BuiltinCondition group, Rules rules, int depth, boolean all) {
        List<Predicate<Turn>> children = group.children().stream().map(child -> rules.condition(child, depth + 1)).toList();
        return turn -> {
            for (Predicate<Turn> child : children) {
                turn.step();
                if (child.test(turn) != all) return !all;
            }
            return all;
        };
    }

    private static Predicate<Turn> roster(String key, String test) {
        return turn -> turn.origin.actor() != null && turn.roster(key).test(turn.origin.actor(), test);
    }

    private static boolean eligible(EventInstance row, String participant) {
        return !row.claimedBy(participant) && !row.results().getOrDefault(participant, "").isEmpty();
    }

    static void validateScope(BuiltinCondition node, ObjectCatalog catalog, String kind, String selection) {
        switch (node) {
            case CapacityCondition op -> catalog.type(op.objectType().toString());
            case RelationCondition op -> {
                if (!selection.equals("pair")) throw new IllegalArgumentException("relation requires pair");
            }
            case StatCondition op -> {
                ObjectCatalog.Type type = catalog.types().get(kind);
                if (type == null) throw new IllegalArgumentException("stat requires object scope");
                ObjectCatalog.stat(type, op.stat());
            }
            default -> {}
        }
    }
}
