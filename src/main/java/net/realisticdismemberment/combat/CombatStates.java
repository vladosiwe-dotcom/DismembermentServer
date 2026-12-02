package net.realisticdismemberment.combat;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.behavior.LimbFunction;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.bodypart.PartCondition;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.integration.CombatIntegration;
import net.realisticdismemberment.network.CombatStatePayload;
import net.realisticdismemberment.network.ModNetwork;
import org.jetbrains.annotations.Nullable;

/**
 * The combat-state system. The server owns the timers and derives the injury states from {@link BodyState};
 * every change is sent to tracking clients ({@link CombatStatePayload}) which keep a mirror for rendering and for
 * locating hits on prone bodies. Integrations are told about new timed states so they can play their own
 * animations ({@link CombatIntegration#onCombatState}).
 */
public final class CombatStates {
    public static final ResourceLocation STAGGER_MODIFIER = RealisticDismemberment.id("stagger");
    public static final ResourceLocation CRITICAL_MODIFIER = RealisticDismemberment.id("critical_injury");
    public static final float CRITICAL_HEALTH = 0.25F;

    /** Per-entity timers. Server: authoritative. Client: mirror from packets, counted down locally. */
    private static final class Timers {
        long staggerUntil;
        long knockdownUntil;
        int lastSentFlags = -1;
    }

    private static final Map<LivingEntity, Timers> SERVER = new WeakHashMap<>();
    private static final Map<LivingEntity, Timers> CLIENT = new WeakHashMap<>();

    private CombatStates() {}

    private static Map<LivingEntity, Timers> side(LivingEntity entity) {
        return entity.level().isClientSide ? CLIENT : SERVER;
    }

    @Nullable
    private static Timers timers(LivingEntity entity) {
        return side(entity).get(entity);
    }

    // ------------------------------------------------------------------ queries (both sides)

    public static boolean has(LivingEntity entity, CombatState state) {
        return states(entity).contains(state);
    }

    public static Set<CombatState> states(LivingEntity entity) {
        EnumSet<CombatState> set = EnumSet.noneOf(CombatState.class);
        long now = entity.level().getGameTime();
        Timers timers = timers(entity);
        if (timers != null) {
            if (now < timers.staggerUntil) {
                set.add(CombatState.STAGGER);
            }
            if (now < timers.knockdownUntil) {
                set.add(CombatState.KNOCKDOWN);
            }
        }
        BodyState body = BodyStates.peek(entity);
        if (body != null && !body.isPristine()) {
            CreatureAdapter adapter = AdapterRegistry.find(entity);
            boolean dismemberable = adapter != null && adapter.supportsDismemberment();
            if (dismemberable && adapter.canCrawl() && LimbFunction.workingLegs(body) == 0 && DismembermentConfig.CRAWLING_ENABLED.get()) {
                set.add(CombatState.CRAWLING);
            }
            if (dismemberable && hasDisabledLimb(body)) {
                set.add(CombatState.DISABLED_LIMB);
            }
            if (dismemberable && vitalBadlyHurt(body)) {
                set.add(CombatState.CRITICAL_INJURY);
            }
        }
        if (!set.contains(CombatState.CRITICAL_INJURY) && body != null && entity.isAlive()
                && entity.getHealth() < entity.getMaxHealth() * CRITICAL_HEALTH) {
            set.add(CombatState.CRITICAL_INJURY);
        }
        return set;
    }

    /** Lying on the ground: knocked down or crawling. */
    public static boolean isProne(LivingEntity entity) {
        Set<CombatState> states = states(entity);
        return states.contains(CombatState.KNOCKDOWN) || states.contains(CombatState.CRAWLING);
    }

    /** States that forbid attacking. */
    public static boolean preventsAttack(LivingEntity entity) {
        Set<CombatState> states = states(entity);
        return states.contains(CombatState.STAGGER) || states.contains(CombatState.KNOCKDOWN);
    }

    public static int remainingTicks(LivingEntity entity, CombatState state) {
        Timers timers = timers(entity);
        if (timers == null) {
            return 0;
        }
        long now = entity.level().getGameTime();
        return (int) Math.max(0, switch (state) {
            case STAGGER -> timers.staggerUntil - now;
            case KNOCKDOWN -> timers.knockdownUntil - now;
            default -> 0;
        });
    }

    private static boolean hasDisabledLimb(BodyState body) {
        for (BodyPart part : BodyPart.values()) {
            if ((part.kind() == BodyPart.Kind.ARM || part.kind() == BodyPart.Kind.LEG) && body.condition(part).isLost()) {
                return true;
            }
        }
        return false;
    }

    private static boolean vitalBadlyHurt(BodyState body) {
        for (BodyPart part : new BodyPart[]{BodyPart.HEAD, BodyPart.NECK, BodyPart.TORSO}) {
            PartCondition condition = body.condition(part);
            if (condition == PartCondition.WOUNDED || condition == PartCondition.BROKEN) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ server: starting timed states

    /** Staggers the entity for {@code ticks}; longer staggers replace shorter ones. Server side. */
    public static void stagger(LivingEntity entity, int ticks) {
        startTimed(entity, CombatState.STAGGER, ticks, false);
    }

    /**
     * A stagger from the fight itself (parried, guard broken): it applies to players too, even where player injuries
     * are switched off, since it is part of how blocking and parrying work rather than a wound.
     */
    public static void combatStagger(LivingEntity entity, int ticks) {
        startTimed(entity, CombatState.STAGGER, ticks, true);
    }

    /** Knocks the entity down for {@code ticks}. Server side. */
    public static void knockDown(LivingEntity entity, int ticks) {
        startTimed(entity, CombatState.KNOCKDOWN, ticks, false);
    }

    private static void startTimed(LivingEntity entity, CombatState state, int ticks, boolean combat) {
        if (entity.level().isClientSide || ticks <= 0 || (!combat && !net.realisticdismemberment.core.ParticipationPolicy.participates(entity))) {
            return;
        }
        Timers timers = SERVER.computeIfAbsent(entity, e -> new Timers());
        long until = entity.level().getGameTime() + ticks;
        boolean started = !has(entity, state);
        if (state == CombatState.STAGGER) {
            timers.staggerUntil = Math.max(timers.staggerUntil, until);
            entity.stopUsingItem();
            if (entity instanceof Player player) {
                player.resetAttackStrengthTicker();
            }
            if (entity instanceof Mob mob) {
                mob.getNavigation().stop();
            }
        } else if (state == CombatState.KNOCKDOWN) {
            timers.knockdownUntil = Math.max(timers.knockdownUntil, until);
            timers.staggerUntil = 0; // lying on the ground supersedes staggering
            entity.stopUsingItem();
            if (entity instanceof Mob mob) {
                mob.getNavigation().stop();
            }
        }
        if (started) {
            for (CombatIntegration integration : CombatIntegration.REGISTERED) {
                integration.onCombatState(entity, state, ticks);
            }
        }
        refresh(entity);
    }

    /** Lets an integration record a state it started itself (e.g. another mod's own knock-down animation). */
    public static void mirrorIntegrationState(LivingEntity entity, CombatState state, int ticks) {
        if (entity.level().isClientSide || ticks <= 0 || !net.realisticdismemberment.core.ParticipationPolicy.participates(entity)) {
            return;
        }
        Timers timers = SERVER.computeIfAbsent(entity, e -> new Timers());
        long until = entity.level().getGameTime() + ticks;
        if (state == CombatState.STAGGER) {
            timers.staggerUntil = Math.max(timers.staggerUntil, until);
        } else if (state == CombatState.KNOCKDOWN) {
            timers.knockdownUntil = Math.max(timers.knockdownUntil, until);
        }
        refresh(entity);
    }

    public static void clear(LivingEntity entity) {
        side(entity).remove(entity);
        if (!entity.level().isClientSide) {
            refresh(entity);
        }
    }

    // ------------------------------------------------------------------ server: applying and syncing

    /** Re-applies attribute effects and pose, and syncs the flags when they changed. Server side. */
    public static void refresh(LivingEntity entity) {
        if (entity.level().isClientSide) {
            return;
        }
        if (!net.realisticdismemberment.core.ParticipationPolicy.participates(entity)) {
            // only fight staggers (parry, guard break) reach a player without injuries: no slowdown, just the state
            if (SERVER.containsKey(entity)) {
                sync(entity, states(entity), false);
            }
            return;
        }
        Set<CombatState> states = states(entity);
        boolean behaviour = DismembermentConfig.BEHAVIOUR_CHANGES.get();
        setMultiplier(entity.getAttribute(Attributes.MOVEMENT_SPEED), STAGGER_MODIFIER,
                behaviour && states.contains(CombatState.KNOCKDOWN) ? 0.0F
                        : behaviour && states.contains(CombatState.STAGGER)
                        ? net.realisticdismemberment.behavior.BehaviorController.movementFactor(entity, 0.15F) : 1.0F);
        setMultiplier(entity.getAttribute(Attributes.MOVEMENT_SPEED), CRITICAL_MODIFIER,
                behaviour && states.contains(CombatState.CRITICAL_INJURY)
                        ? net.realisticdismemberment.behavior.BehaviorController.movementFactor(entity, 0.8F) : 1.0F);
        net.realisticdismemberment.behavior.BehaviorController.applyPose(entity, isProne(entity));
        sync(entity, states, false);
    }

    private static void sync(LivingEntity entity, Set<CombatState> states, boolean force) {
        int flags = 0;
        for (CombatState state : states) {
            flags |= state.bit();
        }
        Timers timers = SERVER.computeIfAbsent(entity, e -> new Timers());
        if (!force && flags == timers.lastSentFlags) {
            return;
        }
        timers.lastSentFlags = flags;
        ModNetwork.sendCombatState(entity, new CombatStatePayload(entity.getId(), flags,
                remainingTicks(entity, CombatState.STAGGER), remainingTicks(entity, CombatState.KNOCKDOWN)));
    }

    /** Full state for a player that just started tracking the entity. */
    public static CombatStatePayload snapshot(LivingEntity entity) {
        int flags = 0;
        for (CombatState state : states(entity)) {
            flags |= state.bit();
        }
        return new CombatStatePayload(entity.getId(), flags,
                remainingTicks(entity, CombatState.STAGGER), remainingTicks(entity, CombatState.KNOCKDOWN));
    }

    private static void setMultiplier(@Nullable AttributeInstance attribute, ResourceLocation id, float factor) {
        if (attribute == null) {
            return;
        }
        if (factor >= 0.999F) {
            attribute.removeModifier(id);
        } else {
            attribute.addOrUpdateTransientModifier(new AttributeModifier(id, factor - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    /** Timers expire on their own; this notices it (once a tick for entities with timers, every second otherwise). */
    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof LivingEntity living) || living.level().isClientSide) {
            return;
        }
        Timers timers = SERVER.get(living);
        boolean timed = timers != null && (timers.staggerUntil > 0 || timers.knockdownUntil > 0);
        if (timed) {
            long now = living.level().getGameTime();
            if (timers.staggerUntil > 0 && now >= timers.staggerUntil) {
                timers.staggerUntil = 0;
                refresh(living);
            }
            if (timers.knockdownUntil > 0 && now >= timers.knockdownUntil) {
                timers.knockdownUntil = 0;
                refresh(living);
            }
        } else if ((living.tickCount + living.getId()) % 20 == 0 && (timers != null || BodyStates.peek(living) != null)) {
            refresh(living);
        }
    }

    // ------------------------------------------------------------------ client mirror

    /** Applies a server packet to the client mirror. */
    public static void applyClient(LivingEntity entity, int flags, int staggerTicks, int knockdownTicks) {
        Timers timers = CLIENT.computeIfAbsent(entity, e -> new Timers());
        long now = entity.level().getGameTime();
        timers.staggerUntil = (flags & CombatState.STAGGER.bit()) != 0 ? now + staggerTicks : 0;
        timers.knockdownUntil = (flags & CombatState.KNOCKDOWN.bit()) != 0 ? now + knockdownTicks : 0;
        timers.lastSentFlags = flags;
    }

    /** Ticks since the client saw the entity staggered last (for the flinch animation), or -1. */
    public static float clientStaggerProgress(LivingEntity entity, float partialTick) {
        Timers timers = CLIENT.get(entity);
        if (timers == null || timers.staggerUntil == 0) {
            return -1.0F;
        }
        float left = timers.staggerUntil - entity.level().getGameTime() - partialTick;
        return left > 0 ? left : -1.0F;
    }
}
