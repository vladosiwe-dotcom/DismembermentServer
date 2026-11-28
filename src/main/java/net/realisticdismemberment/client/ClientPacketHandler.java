package net.realisticdismemberment.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.client.fx.BloodEffects;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.network.BodyStateSyncPayload;
import net.realisticdismemberment.network.HitEffectPayload;

/** Applies server packets on the client main thread. */
public final class ClientPacketHandler {
    private ClientPacketHandler() {}

    public static void onBodyState(BodyStateSyncPayload payload) {
        if (Minecraft.getInstance().level == null) {
            return;
        }
        Entity entity = Minecraft.getInstance().level.getEntity(payload.entityId());
        if (entity instanceof LivingEntity living) {
            BodyStates.get(living).decode(payload.data());
            // the crawling hitbox depends on the body state
            living.refreshDimensions();
        }
    }

    public static void onCombatState(net.realisticdismemberment.network.CombatStatePayload payload) {
        if (Minecraft.getInstance().level != null
                && Minecraft.getInstance().level.getEntity(payload.entityId()) instanceof LivingEntity living) {
            net.realisticdismemberment.combat.CombatStates.applyClient(living, payload.flags(), payload.staggerTicks(), payload.knockdownTicks());
        }
    }

    public static void onHitEffect(HitEffectPayload payload) {
        if (payload.has(HitEffectPayload.FLAG_DECAPITATION)) {
            net.realisticdismemberment.client.fx.DecapitationAnimations.start(payload.entityId(), payload.direction(),
                    net.realisticdismemberment.core.Decapitation.separationTicks());
        }
        if (payload.has(HitEffectPayload.FLAG_SEPARATED)) {
            net.realisticdismemberment.client.fx.DecapitationAnimations.separated(payload.entityId());
        }
        BloodEffects.onHit(payload);
    }
}
