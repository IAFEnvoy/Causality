package com.iafenvoy.causality.runtime;

import com.iafenvoy.causality.*;
import com.iafenvoy.causality.data.DataCodecs;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.*;

/** Registered operations use the same transaction as ordinary facts, timers and publications. */
public final class WorldRules {
    private WorldRules() {}
    public static void register(RegisterEvent event) {
        event.register(CausalityResourceKeys.CONDITION_TYPE, r -> {
            r.register(Causality.id("stage"), Stage.CODEC);
            r.register(Causality.id("linked"), Linked.CODEC);
        });
        event.register(CausalityResourceKeys.EFFECT_TYPE, r -> {
            r.register(Causality.id("instance"), Transition.CODEC);
            r.register(Causality.id("link"), Link.CODEC);
        });
        event.register(CausalityResourceKeys.SELECTOR_TYPE, r -> r.register(Causality.id("first"), First.CODEC));
    }

    record First(int count) implements RuleApi.Selector {
        static final MapCodec<First> CODEC = Codec.intRange(1, 4096).optionalFieldOf("count", 1).xmap(First::new, First::count);
        public List<String> select(List<String> ids, long seed) {
            return ids.stream().sorted(Comparator.comparingLong(Long::parseLong)).limit(this.count).toList();
        }
    }

    record Stage(Identifier series, String stage, String key, long edition, Optional<String> participant) implements RuleApi.Condition {
        static final MapCodec<Stage> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Identifier.CODEC.fieldOf("series").forGetter(Stage::series),
                Codec.STRING.fieldOf("stage").forGetter(Stage::stage),
                Codec.STRING.optionalFieldOf("key", "").forGetter(Stage::key),
                Codec.LONG.optionalFieldOf("edition", 0L).forGetter(Stage::edition),
                Codec.STRING.optionalFieldOf("participant").forGetter(Stage::participant)
        ).apply(i, Stage::new));
        private static boolean eligible(EventInstance row, String participant) {
            return !row.claimedBy(participant) && !row.results().getOrDefault(participant, "").isEmpty();
        }
        Stage(Identifier series, String stage) { this(series, stage, "", 0, Optional.empty()); }
        Stage { if (edition < 0) throw new IllegalArgumentException("Negative edition"); }
        public boolean test(RuleApi.Read context) {
            Turn turn = ((Turn.ReadView) context).context().turn();
            if (this.key.equals("$due") && !turn.world.matchesDue(this.series)) return false;
            EventInstance old = turn.world.current(this.series, turn.world.scope(this.key), this.edition);
            return switch (this.stage) {
                case "absent" -> old == null;
                case "active" -> old != null && old.active();
                case "unclaimed" -> old != null && old.stage().equals("finished") && (this.participant.isPresent()
                        ? eligible(old, turn.world.participant(this.participant.get())) : !old.claimed() && old.claims().isEmpty());
                default -> old != null && this.stage.equals(old.stage());
            };
        }
    }

    record Transition(Identifier series, String action, String stage, Optional<String> host,
                      Optional<String> delay, Optional<Identifier> onDue, String key, long edition,
                      Optional<String> participant, Optional<String> result) implements RuleApi.Effect {
        static final MapCodec<Transition> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Identifier.CODEC.fieldOf("series").forGetter(Transition::series),
                Codec.STRING.fieldOf("action").forGetter(Transition::action),
                Codec.string(1, 64).optionalFieldOf("stage", "open").forGetter(Transition::stage),
                Codec.STRING.optionalFieldOf("host").forGetter(Transition::host),
                DataCodecs.DURATION.optionalFieldOf("delay").forGetter(Transition::delay),
                Identifier.CODEC.optionalFieldOf("on_due").forGetter(Transition::onDue),
                Codec.STRING.optionalFieldOf("key", "").forGetter(Transition::key),
                Codec.LONG.optionalFieldOf("edition", 0L).forGetter(Transition::edition),
                Codec.STRING.optionalFieldOf("participant").forGetter(Transition::participant),
                Codec.STRING.optionalFieldOf("result").forGetter(Transition::result)
        ).apply(i, Transition::new));
        Transition(Identifier series, String action, String stage, Optional<String> host,
                   Optional<String> delay, Optional<Identifier> onDue) {
            this(series, action, stage, host, delay, onDue, "", 0, Optional.empty(), Optional.empty());
        }
        Transition {
            if (!Set.of("open", "advance", "postpone", "cancel", "finish", "claim", "join", "result").contains(action)
                    || Set.of("absent", "active", "finished", "cancelled", "unclaimed").contains(stage)
                    || action.equals("open") && delay.isPresent() != onDue.isPresent()
                    || edition < 0 || action.equals("open") && edition != 0
                    || key.equals("$due") && (edition != 0 || action.equals("open"))
                    || !Set.of("open", "advance", "postpone").contains(action) && (delay.isPresent() || onDue.isPresent())
                    || action.equals("advance") && onDue.isPresent() && delay.isEmpty()
                    || Set.of("join", "result").contains(action) && participant.isEmpty()
                    || action.equals("result") && (result.isEmpty() || result.get().isEmpty())
                    || action.equals("postpone") && delay.isEmpty()) throw new IllegalArgumentException("Invalid instance transition " + series);
        }
        public void apply(RuleApi.Write context) { ((Turn.Context) context).turn().world.transition(this); }
    }

    record Link(Identifier kind, String from, String to, boolean mutual, int strength,
                Optional<String> duration, boolean remove) implements RuleApi.Effect {
        static final MapCodec<Link> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Identifier.CODEC.fieldOf("kind").forGetter(Link::kind),
                Codec.STRING.optionalFieldOf("from", "self").forGetter(Link::from),
                Codec.STRING.optionalFieldOf("to", "target").forGetter(Link::to),
                Codec.BOOL.optionalFieldOf("mutual", false).forGetter(Link::mutual),
                Codec.INT.optionalFieldOf("strength", 1).forGetter(Link::strength),
                DataCodecs.DURATION.optionalFieldOf("duration").forGetter(Link::duration),
                Codec.BOOL.optionalFieldOf("remove", false).forGetter(Link::remove)
        ).apply(i, Link::new));
        public void apply(RuleApi.Write context) { ((Turn.Context) context).turn().world.link(this); }
    }

    record Linked(Identifier kind, String from, String to, int minimum) implements RuleApi.Condition {
        static final MapCodec<Linked> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Identifier.CODEC.fieldOf("kind").forGetter(Linked::kind),
                Codec.STRING.optionalFieldOf("from", "self").forGetter(Linked::from),
                Codec.STRING.optionalFieldOf("to", "target").forGetter(Linked::to),
                Codec.INT.optionalFieldOf("minimum", Integer.MIN_VALUE).forGetter(Linked::minimum)
        ).apply(i, Linked::new));
        public boolean test(RuleApi.Read context) { return ((Turn.ReadView) context).context().turn().world.linked(this); }
    }
}
