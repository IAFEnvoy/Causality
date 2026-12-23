package com.iafenvoy.causality.runtime.engine;

import com.iafenvoy.causality.data.calendar.CalendarInterval;
import com.iafenvoy.causality.data.event.FactValue;
import com.iafenvoy.causality.data.event.effect.*;
import com.iafenvoy.saturn.data.naming.CompiledNamePool;
import net.minecraft.resources.Identifier;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

import static com.iafenvoy.causality.data.DefinitionFields.local;

final class EffectCompiler {
    private EffectCompiler() {}

    static Consumer<Turn> compile(BuiltinEffect node, Rules rules, ObjectCatalog catalog, String kind, String selection) {
        return switch (node) {
            case AddEffect op -> {
                String k = rules.number(op.fact());
                int value = op.amount();
                yield t -> t.write(k, Math.addExact((int) t.read(k), value));
            }
            case AddFactEffect op -> {
                String dest = rules.number(op.fact()), src = rules.number(op.source());
                yield t -> t.write(dest, Math.addExact((int) t.read(dest), (int) t.read(src)));
            }
            case AttendanceEffect op -> {
                String k = rules.roster(op.roster()), n = rules.number(op.fact());
                yield t -> t.write(n, t.roster(k).size());
            }
            case CancelEffect op -> {
                String k = rules.prefix() + local(op.value());
                yield t -> t.timer(k, 0, null);
            }
            case ChangeEraEffect op -> {
                if (rules.calendar().reform().isEmpty())
                    throw new IllegalArgumentException("change_era requires calendar.reform");
                String id = local(op.value());
                yield t -> t.renameEra(id);
            }
            case ChronicleEffect op -> {
                if (rules.history() == null) throw new IllegalArgumentException("chronicle requires history");
                Map<String, String> passages = op.value().resolve(rules.history());
                yield t -> t.publish(passages);
            }
            case ClaimEffect op -> roster(rules.roster(op.roster()), "claim");
            case CollectEffect op -> {
                String k = rules.prefix() + local(op.value());
                yield t -> t.payment("collect", k, 0);
            }
            case CostEffect op -> t -> t.costs.add(op.value());
            case DepositEffect op -> {
                String k = rules.prefix() + local(op.key());
                int amount = op.amount();
                yield t -> t.payment("deposit", k, amount);
            }
            case EmitEffect op -> {
                String s = op.signal().toString();
                yield t -> t.emit(s);
            }
            case EventNameEffect op -> {
                EventNameEffect.Title title = op.value();
                Identifier id = title.pool();
                CompiledNamePool pool = catalog.pools().get(id);
                if (pool == null) throw new IllegalArgumentException("Unknown name pool: " + id);
                yield t -> t.objects.title(pool, title);
            }
            case InstanceEffect op -> t -> t.world.transition(op);
            case JoinEffect op -> roster(rules.roster(op.roster()), "join");
            case LinkEffect op -> t -> t.world.link(op);
            case RankEffect op -> {
                String k = rules.key(op.fact());
                rules.typed(k, new FactValue.Text(""));
                List<String> scores = op.scores().stream().map(rules::number).toList();
                if (scores.isEmpty() || new HashSet<>(scores).size() != scores.size())
                    throw new IllegalArgumentException("Invalid roster");
                yield t -> {
                    Map<String, Integer> points = new TreeMap<>();
                    for (String s : scores)
                        points.put(s.substring(rules.prefix().length()), (int) t.read(s));
                    String order = String.join(",", points.keySet().stream().sorted(Comparator.<String>comparingInt(points::get)
                            .reversed().thenComparing(String::compareTo)).toList());
                    if (order.length() > 512) throw new IllegalStateException("Ranking too large");
                    t.write(k, order);
                };
            }
            case RefundAllEffect op -> {
                String k = rules.prefix() + local(op.value());
                yield t -> t.payment("refund_all", k, 0);
            }
            case RefundEffect op -> {
                String k = rules.prefix() + local(op.value());
                yield t -> t.payment("refund", k, 0);
            }
            case RelateEffect op -> {
                if (!selection.equals("pair"))
                    throw new IllegalArgumentException("relate requires pair");
                String relation = local(op.value());
                yield t -> t.objects.relate(relation);
            }
            case RetireEffect op -> {
                catalog.type(kind);
                String who = op.value();
                if (!who.equals("self") && !(who.equals("target") && selection.equals("pair")))
                    throw new IllegalArgumentException("Invalid retirement target");
                yield t -> t.objects.retire(who.equals("target"));
            }
            case RollEffect op -> {
                String k = rules.number(op.fact()), slot = local(op.slot()), round = rules.number(op.round());
                int bound = op.bound();
                yield t -> t.write(k, t.roll(slot + "/" + t.read(round), bound));
            }
            case SaturnEffect op -> t -> t.action(op.value());
            case ScheduleEffect op -> {
                String name = rules.prefix() + local(op.key());
                CalendarInterval delay = rules.calendar().interval(op.delay());
                String s = op.signal().toString();
                yield t -> t.timer(name, delay.delay(t.time), s);
            }
            case SetEffect op -> {
                String k = rules.key(op.fact());
                Object value = rules.typed(k, op.value());
                yield t -> t.write(k, value);
            }
            case SpawnEffect op -> {
                ObjectCatalog.Type type = catalog.type(op.objectType().toString());
                int count = op.count();
                yield t -> {
                    for (int i = 0; i < count; i++) {
                        t.step();
                        t.objects.spawn(type);
                    }
                };
            }
            case StandingsEffect op -> {
                String k = rules.roster(op.roster()), round = rules.number(op.round());
                int bound = op.bound();
                yield t -> t.write(k, t.roster(k).score(t, (int) t.read(round), bound));
            }
            case StatAddEffect op -> {
                String key = ObjectCatalog.stat(catalog.type(kind), op.stat());
                int n = op.amount();
                yield t -> t.objects.write(key, n, "stat_add");
            }
            case StatSetEffect op -> {
                String key = ObjectCatalog.stat(catalog.type(kind), op.stat());
                int n = op.amount();
                yield t -> t.objects.write(key, n, "stat_set");
            }
            case SucceedSectEffect op -> {
                ObjectCatalog.Type type = catalog.type(kind);
                if (!op.value().equals("self"))
                    throw new IllegalArgumentException("succeed_sect requires self");
                yield t -> t.objects.succeed(type);
            }
            case TargetAddEffect op -> {
                String key = ObjectCatalog.stat(catalog.type(kind), op.stat());
                int n = op.amount();
                if (!selection.equals("pair"))
                    throw new IllegalArgumentException("target_add requires pair");
                yield t -> t.objects.write(key, n, "target_add");
            }
            case WithdrawEffect op -> roster(rules.roster(op.roster()), "withdraw");
        };
    }

    private static Consumer<Turn> roster(String key, String action) {
        return turn -> turn.write(key, turn.roster(key).update(turn.origin.actor(), action));
    }
}
