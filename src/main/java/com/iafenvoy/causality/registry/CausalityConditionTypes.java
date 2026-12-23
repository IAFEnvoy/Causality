package com.iafenvoy.causality.registry;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.api.RuleApi;
import com.iafenvoy.causality.data.event.condition.AllCondition;
import com.iafenvoy.causality.data.event.condition.AnyCondition;
import com.iafenvoy.causality.data.event.condition.CapacityCondition;
import com.iafenvoy.causality.data.event.condition.ClaimedCondition;
import com.iafenvoy.causality.data.event.condition.EraCondition;
import com.iafenvoy.causality.data.event.condition.FactCondition;
import com.iafenvoy.causality.data.event.condition.GeCondition;
import com.iafenvoy.causality.data.event.condition.GtCondition;
import com.iafenvoy.causality.data.event.condition.LeCondition;
import com.iafenvoy.causality.data.event.condition.LinkedCondition;
import com.iafenvoy.causality.data.event.condition.LtCondition;
import com.iafenvoy.causality.data.event.condition.MemberCondition;
import com.iafenvoy.causality.data.event.condition.NeCondition;
import com.iafenvoy.causality.data.event.condition.NotCondition;
import com.iafenvoy.causality.data.event.condition.OnlineCondition;
import com.iafenvoy.causality.data.event.condition.RelationCondition;
import com.iafenvoy.causality.data.event.condition.SaturnCondition;
import com.iafenvoy.causality.data.event.condition.StageCondition;
import com.iafenvoy.causality.data.event.condition.StatCondition;
import com.iafenvoy.causality.data.event.condition.ThemeCondition;
import com.iafenvoy.causality.data.event.condition.WinnerCondition;
import com.iafenvoy.causality.data.event.condition.ZoneCondition;
import com.mojang.serialization.MapCodec;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@SuppressWarnings("unused")
public final class CausalityConditionTypes {
    public static final DeferredRegister<MapCodec<? extends RuleApi.Condition>> REGISTRY = DeferredRegister.create(CausalityResourceKeys.CONDITION_TYPE, Causality.MOD_ID);

    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<StageCondition>> STAGE = REGISTRY.register("stage", () -> StageCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<LinkedCondition>> LINKED = REGISTRY.register("linked", () -> LinkedCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<CapacityCondition>> CAPACITY = REGISTRY.register("capacity", () -> CapacityCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<ThemeCondition>> THEME = REGISTRY.register("theme", () -> ThemeCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<ZoneCondition>> ZONE = REGISTRY.register("zone", () -> ZoneCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<RelationCondition>> RELATION = REGISTRY.register("relation", () -> RelationCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<StatCondition>> STAT = REGISTRY.register("stat", () -> StatCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<EraCondition>> ERA = REGISTRY.register("era", () -> EraCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<AllCondition>> ALL = REGISTRY.register("all", () -> AllCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<AnyCondition>> ANY = REGISTRY.register("any", () -> AnyCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<NotCondition>> NOT = REGISTRY.register("not", () -> NotCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<FactCondition>> FACT = REGISTRY.register("fact", () -> FactCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<NeCondition>> NE = REGISTRY.register("ne", () -> NeCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<LtCondition>> LT = REGISTRY.register("lt", () -> LtCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<LeCondition>> LE = REGISTRY.register("le", () -> LeCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<GtCondition>> GT = REGISTRY.register("gt", () -> GtCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<GeCondition>> GE = REGISTRY.register("ge", () -> GeCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<MemberCondition>> MEMBER = REGISTRY.register("member", () -> MemberCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<WinnerCondition>> WINNER = REGISTRY.register("winner", () -> WinnerCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<ClaimedCondition>> CLAIMED = REGISTRY.register("claimed", () -> ClaimedCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<OnlineCondition>> ONLINE = REGISTRY.register("online", () -> OnlineCondition.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Condition>, MapCodec<SaturnCondition>> SATURN = REGISTRY.register("saturn", () -> SaturnCondition.CODEC);
}
