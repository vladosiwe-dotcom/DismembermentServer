package net.realisticdismemberment.core;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.behavior.BehaviorController;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.hit.HitInfo;
import net.realisticdismemberment.hit.HitResolver;
import net.realisticdismemberment.network.ModNetwork;
import net.realisticdismemberment.registry.ModRegistries;
import org.jetbrains.annotations.Nullable;

/**
 * DismembermentCore: wires vanilla/NeoForge damage events to the body-part system.
 * <ol>
 *     <li>{@link LivingIncomingDamageEvent}: the hit is located (by the directional blade, vanilla geometry or another provider)
 *     and the health damage is scaled by the struck zone.</li>
 *     <li>{@link LivingDamageEvent.Post}: the damage actually taken is applied to the struck part(s).</li>
 * </ol>
 * Everything runs on the logical server; clients only receive results.
 */
public final class DismembermentCore {
    /** One located hit waiting for its damage to be applied; bound to the exact damage source object. */
    private record PendingHit(HitInfo hit, CreatureAdapter adapter, long gameTime, @Nullable Entity projectile, DamageSource source) {}

    private record PendingFatal(LivingEntity target, @Nullable Entity attacker, boolean held) {}

    private static final Map<LivingEntity, PendingHit> PENDING = new WeakHashMap<>();
    private static final List<PendingFatal> FATAL_QUEUE = new ArrayList<>();
    /** Entities whose state changed this tick; value: true if the change must be sent immediately. */
    private static final Map<LivingEntity, Boolean> DIRTY = new WeakHashMap<>();
    private static final Map<LivingEntity, Long> LAST_REGEN_SYNC = new WeakHashMap<>();

    private DismembermentCore() {}

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide || !DismembermentConfig.active() || event.getSource().is(ModRegistries.FATAL_INJURY)) {
            return; // the finishing damage of a fatal injury is not a new hit
        }

        // the attacker's own injuries limit what it can do
        if (DismembermentConfig.BEHAVIOUR_CHANGES.get()) {
            float attackerFactor = BehaviorController.attackDamageFactor(event.getSource());
            if (attackerFactor <= 0.0F) {
                event.setCanceled(true);
                return;
            }
            if (attackerFactor < 1.0F) {
                event.setAmount(event.getAmount() * attackerFactor);
            }
        }

        CreatureAdapter adapter = AdapterRegistry.find(target);
        if (adapter == null) {
            return;
        }
        BodyState state = BodyStates.get(target);
        HitInfo hit = HitResolver.resolve(target, event.getSource(), event.getAmount(), adapter, state, BehaviorController.isProne(target));
        if (hit == null) {
            return;
        }
        if (DismembermentConfig.ZONE_DAMAGE_MULTIPLIERS.get() && hit.shape() == net.realisticdismemberment.hit.HitShape.POINT) {
            event.setAmount(event.getAmount() * zoneMultiplier(hit.part()));
        }
        Entity direct = event.getSource().getDirectEntity();
        Entity projectile = direct instanceof net.minecraft.world.entity.projectile.Projectile ? direct : null;
        PENDING.put(target, new PendingHit(hit, adapter, target.level().getGameTime(), projectile, event.getSource()));
    }

    @SubscribeEvent
    public static void onDamageTaken(LivingDamageEvent.Post event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide) {
            return;
        }
        PendingHit pending = PENDING.remove(target);
        // only the damage that was located: a rejected or cancelled hit must never be applied to another damage
        if (pending == null || pending.gameTime() != target.level().getGameTime() || pending.source() != event.getSource()) {
            return;
        }
        DamageProcessor.apply(target, pending.adapter(), pending.hit(), event.getNewDamage(), pending.projectile());
    }

    public static float zoneMultiplier(BodyPart part) {
        double multiplier = switch (part.kind()) {
            case HEAD -> DismembermentConfig.HEAD_MULTIPLIER.get();
            case NECK -> DismembermentConfig.NECK_MULTIPLIER.get();
            case TORSO -> DismembermentConfig.TORSO_MULTIPLIER.get();
            case ARM -> DismembermentConfig.ARM_MULTIPLIER.get();
            case LEG -> DismembermentConfig.LEG_MULTIPLIER.get();
        };
        return (float) multiplier;
    }

    /** Kills the creature at the end of the tick (outside the damage call that caused the injury). */
    public static void scheduleFatal(LivingEntity target, @Nullable Entity attacker) {
        scheduleFatal(target, attacker, false);
    }

    /** @param held true to wait for {@link #releaseFatal} (the end of a decapitation sequence) */
    public static void scheduleFatal(LivingEntity target, @Nullable Entity attacker, boolean held) {
        FATAL_QUEUE.removeIf(f -> f.target() == target);
        FATAL_QUEUE.add(new PendingFatal(target, attacker, held));
    }

    /** The decapitation sequence finished: a held fatal injury may now take effect. */
    public static void releaseFatal(LivingEntity target) {
        for (int i = 0; i < FATAL_QUEUE.size(); i++) {
            PendingFatal fatal = FATAL_QUEUE.get(i);
            if (fatal.target() == target && fatal.held()) {
                FATAL_QUEUE.set(i, new PendingFatal(target, fatal.attacker(), false));
            }
        }
    }

    public static void markDirty(LivingEntity entity, boolean urgent) {
        DIRTY.merge(entity, urgent, Boolean::logicalOr);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!FATAL_QUEUE.isEmpty()) {
            List<PendingFatal> queue = new ArrayList<>();
            FATAL_QUEUE.removeIf(f -> {
                if (f.target().isRemoved()) {
                    return true;
                }
                if (!f.held()) {
                    queue.add(f);
                    return true;
                }
                return false;
            });
            for (PendingFatal fatal : queue) {
                LivingEntity target = fatal.target();
                if (target.isAlive() && !target.isDeadOrDying()) {
                    DamageSource source = new DamageSource(
                            target.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ModRegistries.FATAL_INJURY),
                            fatal.attacker());
                    target.invulnerableTime = 0;
                    // a large but finite amount: Float.MAX_VALUE turns into infinity under damage multipliers and
                    // leaves NaN health, an entity that is neither alive nor dying
                    float lethal = (target.getMaxHealth() + target.getAbsorptionAmount()) * 100.0F + 1000.0F;
                    target.hurt(source, lethal);
                    if (target.isAlive() && !target.isDeadOrDying() && !(target instanceof net.minecraft.world.entity.player.Player player && player.isCreative())) {
                        // something cancelled the damage (another mod, a totem is fine and handled by vanilla)
                        net.realisticdismemberment.RealisticDismemberment.LOGGER.debug("Fatal injury on {} was prevented", target);
                    }
                }
            }
        }
        if (!DIRTY.isEmpty()) {
            Iterator<Map.Entry<LivingEntity, Boolean>> it = DIRTY.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<LivingEntity, Boolean> entry = it.next();
                LivingEntity entity = entry.getKey();
                BodyState state = BodyStates.peek(entity);
                if (state != null && !entity.isRemoved()) {
                    long now = entity.level().getGameTime();
                    if (!entry.getValue()) {
                        Long last = LAST_REGEN_SYNC.get(entity);
                        if (last != null && now - last < DismembermentConfig.SYNC_INTERVAL_TICKS.get()) {
                            continue; // keep it dirty until the interval passes
                        }
                    }
                    LAST_REGEN_SYNC.put(entity, now);
                    ModNetwork.syncToTracking(entity, state);
                }
                it.remove();
            }
        }
        PENDING.clear();
    }

    /** Slow regeneration of attached parts, once a second per entity (staggered by entity id). */
    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof LivingEntity living) || living.level().isClientSide) {
            return;
        }
        if ((living.tickCount + living.getId()) % 20 != 0) {
            return;
        }
        BodyState state = BodyStates.peek(living);
        if (state == null || state.isPristine() || !living.isAlive()) {
            return;
        }
        // stuck arrows fall out over time (vanilla lowers the arrow count): follow it
        if (state.totalStuck() > living.getArrowCount()) {
            state.trimStuck(living.getArrowCount());
            markDirty(living, true);
        }
        double regen = DismembermentConfig.PART_REGEN_PER_SECOND.get();
        if (regen > 0.0) {
            int before = state.revision();
            for (BodyPart part : BodyPart.values()) {
                if (!state.isSevered(part) && state.healthRatio(part) < 1.0F) {
                    state.setHealthRatio(part, state.healthRatio(part) + (float) regen);
                }
            }
            if (state.revision() != before) {
                onStateChangedPassively(living, state);
            }
        }
    }

    @SubscribeEvent
    public static void onHeal(LivingHealEvent event) {
        LivingEntity living = event.getEntity();
        if (living.level().isClientSide || event.getAmount() <= 0.0F) {
            return;
        }
        BodyState state = BodyStates.peek(living);
        if (state == null || state.isPristine()) {
            return;
        }
        float pool = event.getAmount() * DismembermentConfig.HEAL_TRANSFER.get().floatValue();
        List<BodyPart> damaged = new ArrayList<>();
        for (BodyPart part : BodyPart.values()) {
            if (!state.isSevered(part) && state.healthRatio(part) < 1.0F) {
                damaged.add(part);
            }
        }
        if (damaged.isEmpty()) {
            return;
        }
        float multiplier = DismembermentConfig.PART_HEALTH_MULTIPLIER.get().floatValue();
        CreatureAdapter healAdapter = AdapterRegistry.find(living);
        if (healAdapter == null) {
            return;
        }
        var anatomy = healAdapter.anatomy(living);
        int before = state.revision();
        for (BodyPart part : damaged) {
            float partMax = anatomy.partMaxHealth(living, part, multiplier);
            state.setHealthRatio(part, state.healthRatio(part) + pool / damaged.size() / partMax);
        }
        if (state.revision() != before) {
            onStateChangedPassively(living, state);
        }
    }

    /** A change not caused by a hit (regeneration, healing): parts may become usable again. */
    private static void onStateChangedPassively(LivingEntity living, BodyState state) {
        CreatureAdapter adapter = AdapterRegistry.find(living);
        if (adapter != null) {
            BehaviorController.refresh(living, adapter, state);
        }
        markDirty(living, false);
    }

    /**
     * Behaviour modifiers (speed, jump) are transient attribute modifiers and are not saved with the creature: when a
     * creature with injuries is loaded (chunk load, server restart), they are derived again from its saved body state.
     */
    @SubscribeEvent
    public static void onJoinLevel(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof LivingEntity living)) {
            return;
        }
        BodyState state = BodyStates.peek(living);
        if (state == null || state.isPristine()) {
            return;
        }
        net.realisticdismemberment.adapter.CreatureAdapter adapter = net.realisticdismemberment.adapter.AdapterRegistry.find(living);
        if (adapter != null) {
            net.realisticdismemberment.behavior.BehaviorController.refresh(living, adapter, state);
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof LivingEntity living && event.getEntity() instanceof ServerPlayer player) {
            BodyState state = BodyStates.peek(living);
            if (state != null && !state.isPristine()) {
                ModNetwork.syncTo(player, living, state);
                ModNetwork.sendCombatStateTo(player, net.realisticdismemberment.combat.CombatStates.snapshot(living));
            }
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        syncSelf(event.getEntity());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        // the attachment is not copied on death: the new player entity starts whole
        syncSelf(event.getEntity());
    }

    @SubscribeEvent
    public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        syncSelf(event.getEntity());
    }

    private static void syncSelf(net.minecraft.world.entity.player.Player player) {
        if (player instanceof ServerPlayer serverPlayer && !ParticipationPolicy.participates(serverPlayer)) {
            // migration: body-part data saved by older versions (players took part by default) is removed, and
            // anything it changed on the player is undone
            if (serverPlayer.hasData(ModRegistries.BODY_STATE.get())) {
                serverPlayer.removeData(ModRegistries.BODY_STATE.get());
                net.realisticdismemberment.behavior.BehaviorController.clearPlayer(serverPlayer);
                net.realisticdismemberment.RealisticDismemberment.LOGGER.info("Removed body-part data from player {} (players are excluded)",
                        serverPlayer.getGameProfile().getName());
            }
            return;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            BodyState state = BodyStates.get(serverPlayer);
            ModNetwork.syncTo(serverPlayer, serverPlayer, state);
            CreatureAdapter adapter = AdapterRegistry.find(serverPlayer);
            if (adapter != null) {
                BehaviorController.refresh(serverPlayer, adapter, state);
            }
        }
    }
}
