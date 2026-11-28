package net.realisticdismemberment.combat.aim;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.behavior.BehaviorController;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.hit.BodyFrame;
import org.jetbrains.annotations.Nullable;

/**
 * Server side of aiming (desiredTargetZone). A player's report of the part under the crosshair is accepted only if the
 * creature is alive and within reach, the part exists on it and is not severed, and the server's own view ray of that
 * player points at that part (or within {@link #TOLERANCE_DEGREES} of its zone, for network delay). An accepted aim
 * stays valid for {@link #VALID_TICKS}. It never creates a hit: a hit provider asks for it only after the real attack
 * already crossed the creature, and uses it only if that part is among the parts the attack crossed.
 */
public final class AimRegistry {
    public static final int VALID_TICKS = 20;
    public static final double TOLERANCE_DEGREES = 15.0;
    public static final double MAX_DISTANCE = 7.0;

    public record DesiredAim(int targetId, BodyPart part, long gameTime) {}

    private static final Map<Player, DesiredAim> AIMS = new WeakHashMap<>();
    private static final Map<Player, long[]> LAST_PACKET = new WeakHashMap<>();
    /** More reports than this in one tick are refused (flooding); a periodic report and a click report may coincide. */
    public static final int MAX_REPORTS_PER_TICK = 3;
    private static final Map<Player, Integer> REFUSED = new WeakHashMap<>();
    private static final Map<Player, String> LAST_REFUSAL = new WeakHashMap<>();

    private AimRegistry() {}

    public static void handle(AimPayload payload, IPayloadContext context) {
        receive(context.player(), payload);
    }

    /** Validates and stores an aim report; returns null when accepted, else the reason. */
    @Nullable
    public static String receive(Player player, AimPayload payload) {
        long now = player.level().getGameTime();
        long[] last = LAST_PACKET.computeIfAbsent(player, p -> new long[] {-1, 0});
        if (last[0] != now) {
            last[0] = now;
            last[1] = 0;
        }
        if (++last[1] > MAX_REPORTS_PER_TICK) {
            return refuse(player, "too many aim reports in a tick");
        }
        if (payload.targetId() < 0) {
            AIMS.remove(player);
            return null;
        }
        Entity entity = player.level().getEntity(payload.targetId());
        BodyPart part = BodyPart.byIndex(payload.part());
        if (!(entity instanceof LivingEntity target) || !target.isAlive() || part == null) {
            return refuse(player, "no such creature or part");
        }
        Vec3 eye = player.getEyePosition();
        if (eye.distanceTo(target.getBoundingBox().getCenter()) > MAX_DISTANCE) {
            return refuse(player, "creature out of reach");
        }
        CreatureAdapter adapter = AdapterRegistry.find(target);
        if (adapter == null || !adapter.layout(target).has(part)) {
            return refuse(player, part + " does not exist on " + target.getType().toShortString());
        }
        BodyState state = BodyStates.get(target);
        if (state.isMissing(part)) {
            return refuse(player, part + " is severed");
        }
        BodyFrame frame = BodyFrame.of(target, adapter.layout(target), BehaviorController.isProne(target));
        Vec3 look = player.getViewVector(1.0F);
        BodyFrame.SegmentHit seen = frame.segment(eye, eye.add(look.scale(MAX_DISTANCE)), state.severedParts());
        if (seen == null || seen.part() != part) {
            Vec3 toZone = frame.zoneCenter(part).subtract(eye).normalize();
            double angle = Math.toDegrees(Math.acos(Mth.clamp(toZone.dot(look), -1.0, 1.0)));
            if (angle > TOLERANCE_DEGREES) {
                return refuse(player, String.format("the player does not look at %s (%.0f° off, sees %s)", part, angle, seen == null ? "nothing" : seen.part()));
            }
        }
        AIMS.put(player, new DesiredAim(target.getId(), part, now));
        return null;
    }

    private static String refuse(Player player, String reason) {
        REFUSED.merge(player, 1, Integer::sum);
        LAST_REFUSAL.put(player, reason);
        return reason;
    }

    /** The part the attacker currently wants to hit on this target, if a fresh, still valid aim exists. */
    @Nullable
    public static BodyPart desired(Entity attacker, LivingEntity target) {
        if (!(attacker instanceof Player player)) {
            return null;
        }
        DesiredAim aim = AIMS.get(player);
        if (aim == null || aim.targetId() != target.getId() || target.level().getGameTime() - aim.gameTime() > VALID_TICKS) {
            return null;
        }
        BodyState state = BodyStates.peek(target);
        return state != null && state.isMissing(aim.part()) ? null : aim.part();
    }

    public static int refused(Player player) {
        return REFUSED.getOrDefault(player, 0);
    }

    public static String lastRefusal(Player player) {
        return LAST_REFUSAL.getOrDefault(player, "");
    }
}
