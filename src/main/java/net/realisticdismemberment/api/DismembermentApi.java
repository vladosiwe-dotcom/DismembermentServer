package net.realisticdismemberment.api;

import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.hit.HitContextProvider;
import net.realisticdismemberment.hit.HitResolver;
import net.realisticdismemberment.integration.CombatIntegration;
import org.jetbrains.annotations.Nullable;

/**
 * Stable entry points for other mods.
 * <ul>
 *     <li>{@link #registerAdapter}: teach the mod how a new creature is built (server + client logic).</li>
 *     <li>{@link #registerHitProvider}: locate hits for another combat mod's damage sources.</li>
 *     <li>{@link #registerIntegration}: replace hit reactions with a combat mod's own animations.</li>
 * </ul>
 * Client model geometry for new creatures is registered with
 * {@link net.realisticdismemberment.client.render.ClientModelMappings#register}.
 */
public final class DismembermentApi {
    private DismembermentApi() {}

    public static void registerAdapter(CreatureAdapter adapter) {
        AdapterRegistry.register(adapter);
    }

    public static void registerHitProvider(HitContextProvider provider) {
        HitResolver.register(provider);
    }

    public static void registerIntegration(CombatIntegration integration) {
        CombatIntegration.register(integration);
    }

    /** The creature's body state, or {@code null} when it was never injured. */
    @Nullable
    public static BodyState peekBodyState(LivingEntity entity) {
        return BodyStates.peek(entity);
    }

    @Nullable
    public static CreatureAdapter adapterFor(LivingEntity entity) {
        return AdapterRegistry.find(entity);
    }

    /**
     * Cuts off a body part as if struck by a slashing blow from {@code cause} (server side). Drops held items,
     * spawns the detached piece, updates behaviour, plays effects and kills the creature if the part is vital.
     * @return false when the creature or part cannot be severed
     */
    public static boolean sever(LivingEntity entity, net.realisticdismemberment.bodypart.BodyPart part, @Nullable net.minecraft.world.entity.Entity cause) {
        if (entity.level().isClientSide || !net.realisticdismemberment.core.ParticipationPolicy.maySever(entity)) {
            return false;
        }
        CreatureAdapter adapter = AdapterRegistry.find(entity);
        if (adapter == null || !adapter.supportsDismemberment() || !adapter.canSever(entity, part)) {
            return false;
        }
        BodyState state = BodyStates.get(entity);
        if (state.isMissing(part)) {
            return false;
        }
        var frame = net.realisticdismemberment.hit.BodyFrame.of(entity, adapter.layout(entity),
                net.realisticdismemberment.behavior.BehaviorController.isProne(entity));
        net.minecraft.world.phys.Vec3 dir = cause != null
                ? entity.position().subtract(cause.position()).normalize()
                : entity.getLookAngle().scale(-1.0);
        var hit = new net.realisticdismemberment.hit.HitInfo(part, frame.zoneCenter(part), dir,
                net.realisticdismemberment.hit.AttackType.SLASH, 1.5F, net.minecraft.world.item.ItemStack.EMPTY, cause, "api",
                net.realisticdismemberment.hit.HitShape.POINT);
        var outcome = new net.realisticdismemberment.core.InjuryOutcome();
        net.realisticdismemberment.core.DamageProcessor.sever(entity, adapter, state, part, hit, frame, outcome);
        net.realisticdismemberment.behavior.BehaviorController.refresh(entity, adapter, state);
        net.realisticdismemberment.core.EffectDispatcher.send(entity, adapter, hit, outcome);
        net.realisticdismemberment.core.DismembermentCore.markDirty(entity, true);
        if (adapter.isVital(part) && net.realisticdismemberment.config.DismembermentConfig.HEAD_DESTRUCTION_KILLS.get()) {
            net.realisticdismemberment.core.DismembermentCore.scheduleFatal(entity, cause,
                    net.realisticdismemberment.core.Decapitation.isSeparating(entity));
        }
        return true;
    }
}
