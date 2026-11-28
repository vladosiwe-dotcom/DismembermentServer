package net.realisticdismemberment.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.behavior.BehaviorController;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.combat.CombatStates;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.detached.DetachedPartEntity;
import net.realisticdismemberment.hit.BodyFrame;
import net.realisticdismemberment.hit.HitInfo;
import net.realisticdismemberment.network.HitEffectPayload;
import net.realisticdismemberment.network.ModNetwork;

/**
 * Decapitation as a short sequence instead of an instant disappearance:
 * <ol>
 *     <li>the blow: the neck is cut in the body state at once (server authority), the creature is staggered and
 *     clients start the separation animation (the head tilts off the neck along the blow);</li>
 *     <li>after {@code decapitationSeparationTicks}: the physical head is spawned where the head is at that moment,
 *     with the impulse of the blow, and clients stop drawing the head on the body;</li>
 *     <li>then the creature dies if its anatomy says losing the head is fatal.</li>
 * </ol>
 */
public final class Decapitation {
    private record Pending(LivingEntity target, CreatureAdapter adapter, Set<BodyPart> segments, HitInfo hit, long dueTick) {}

    private static final List<Pending> PENDING = new ArrayList<>();

    private Decapitation() {}

    public static int separationTicks() {
        return DismembermentConfig.DECAPITATION_SEPARATION_TICKS.get();
    }

    /** Starts the sequence; the head entity is spawned later by {@link #onServerTick}. */
    static void begin(LivingEntity target, CreatureAdapter adapter, Set<BodyPart> segments, HitInfo hit) {
        for (Pending pending : PENDING) {
            if (pending.target() == target) {
                return; // one head per creature
            }
        }
        int ticks = separationTicks();
        PENDING.add(new Pending(target, adapter, Set.copyOf(segments), hit, target.level().getGameTime() + ticks));
        if (target.isAlive() && !target.isDeadOrDying()) {
            CombatStates.stagger(target, ticks + 4);
        }
    }

    public static boolean isSeparating(LivingEntity target) {
        for (Pending pending : PENDING) {
            if (pending.target() == target) {
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) {
            return;
        }
        List<Pending> due = new ArrayList<>();
        PENDING.removeIf(p -> {
            if (p.target().isRemoved()) {
                return true;
            }
            if (p.target().level().getGameTime() >= p.dueTick()) {
                due.add(p);
                return true;
            }
            return false;
        });
        for (Pending p : due) {
            LivingEntity target = p.target();
            BodyFrame frame = BodyFrame.of(target, p.adapter().layout(target), BehaviorController.isProne(target));
            Vec3 head = frame.zoneCenter(BodyPart.HEAD);
            if (DismembermentConfig.SPAWN_DETACHED_PARTS.get()) {
                DetachedPartEntity.spawn(target, p.adapter(), BodyPart.NECK, p.segments(), head, p.hit());
            }
            ModNetwork.sendEffect(target, new HitEffectPayload(target.getId(), BodyPart.NECK.ordinal(), frame.zoneCenter(BodyPart.NECK),
                    p.hit().direction(), p.hit().type().ordinal(), p.adapter().bloodType(target).ordinal(), 2.5F,
                    HitEffectPayload.FLAG_SEPARATED | HitEffectPayload.FLAG_SEVERED));
            DismembermentCore.releaseFatal(target);
        }
    }
}
