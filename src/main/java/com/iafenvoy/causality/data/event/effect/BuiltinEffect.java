package com.iafenvoy.causality.data.event.effect;

import com.iafenvoy.causality.api.RuleApi;

public sealed interface BuiltinEffect extends RuleApi.Effect permits
        AddEffect, AddFactEffect, AttendanceEffect, CancelEffect, ChangeEraEffect, ChronicleEffect,
        ClaimEffect, CollectEffect, CostEffect, DepositEffect, EmitEffect, EventNameEffect,
        InstanceEffect, JoinEffect, LinkEffect, RankEffect, RefundAllEffect, RefundEffect, RelateEffect,
        RetireEffect, RollEffect, SaturnEffect, ScheduleEffect, SetEffect, SpawnEffect, StandingsEffect,
        StatAddEffect, StatSetEffect, SucceedSectEffect, TargetAddEffect, WithdrawEffect {
    @Override
    default void apply(RuleApi.Write context) {
        ((Executor) context).execute(this);
    }

    interface Executor extends RuleApi.Write {
        void execute(BuiltinEffect effect);
    }
}
