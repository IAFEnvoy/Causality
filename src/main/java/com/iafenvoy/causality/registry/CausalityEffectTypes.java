package com.iafenvoy.causality.registry;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.api.RuleApi;
import com.iafenvoy.causality.data.event.effect.*;
import com.mojang.serialization.MapCodec;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@SuppressWarnings("unused")
public final class CausalityEffectTypes {
    public static final DeferredRegister<MapCodec<? extends RuleApi.Effect>> REGISTRY = DeferredRegister.create(CausalityResourceKeys.EFFECT_TYPE, Causality.MOD_ID);

    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<InstanceEffect>> INSTANCE = REGISTRY.register("instance", () -> InstanceEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<LinkEffect>> LINK = REGISTRY.register("link", () -> LinkEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<SetEffect>> SET = REGISTRY.register("set", () -> SetEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<AddEffect>> ADD = REGISTRY.register("add", () -> AddEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<JoinEffect>> JOIN = REGISTRY.register("join", () -> JoinEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<WithdrawEffect>> WITHDRAW = REGISTRY.register("withdraw", () -> WithdrawEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<ClaimEffect>> CLAIM = REGISTRY.register("claim", () -> ClaimEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<StandingsEffect>> STANDINGS = REGISTRY.register("standings", () -> StandingsEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<AttendanceEffect>> ATTENDANCE = REGISTRY.register("attendance", () -> AttendanceEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<ChangeEraEffect>> CHANGE_ERA = REGISTRY.register("change_era", () -> ChangeEraEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<ChronicleEffect>> CHRONICLE = REGISTRY.register("chronicle", () -> ChronicleEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<AddFactEffect>> ADD_FACT = REGISTRY.register("add_fact", () -> AddFactEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<EmitEffect>> EMIT = REGISTRY.register("emit", () -> EmitEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<ScheduleEffect>> SCHEDULE = REGISTRY.register("schedule", () -> ScheduleEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<CancelEffect>> CANCEL = REGISTRY.register("cancel", () -> CancelEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<RollEffect>> ROLL = REGISTRY.register("roll", () -> RollEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<RankEffect>> RANK = REGISTRY.register("rank", () -> RankEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<SaturnEffect>> SATURN = REGISTRY.register("saturn", () -> SaturnEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<DepositEffect>> DEPOSIT = REGISTRY.register("deposit", () -> DepositEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<RefundEffect>> REFUND = REGISTRY.register("refund", () -> RefundEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<RefundAllEffect>> REFUND_ALL = REGISTRY.register("refund_all", () -> RefundAllEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<CollectEffect>> COLLECT = REGISTRY.register("collect", () -> CollectEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<CostEffect>> COST = REGISTRY.register("cost", () -> CostEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<SpawnEffect>> SPAWN = REGISTRY.register("spawn", () -> SpawnEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<EventNameEffect>> EVENT_NAME = REGISTRY.register("event_name", () -> EventNameEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<StatAddEffect>> STAT_ADD = REGISTRY.register("stat_add", () -> StatAddEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<StatSetEffect>> STAT_SET = REGISTRY.register("stat_set", () -> StatSetEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<TargetAddEffect>> TARGET_ADD = REGISTRY.register("target_add", () -> TargetAddEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<RelateEffect>> RELATE = REGISTRY.register("relate", () -> RelateEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<SucceedSectEffect>> SUCCEED_SECT = REGISTRY.register("succeed_sect", () -> SucceedSectEffect.CODEC);
    public static final DeferredHolder<MapCodec<? extends RuleApi.Effect>, MapCodec<RetireEffect>> RETIRE = REGISTRY.register("retire", () -> RetireEffect.CODEC);
}
