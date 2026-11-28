package net.realisticdismemberment.combat.collision;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.behavior.BehaviorController;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.combat.direction.SwingTrajectory;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.hit.BodyFrame;
import org.jetbrains.annotations.Nullable;

/**
 * Swept blade collision. Between two moments of the swing every tracked point of the blade (hand to tip) moves along a
 * segment; each segment is tested against the creature's anatomical zones (the {@link BodyFrame}: current walk pose,
 * crawling, missing parts removed), as is the whole blade at each moment. Sub-steps follow the rotation of the blade,
 * so a fast swing cannot pass through a limb between two server ticks. Creatures without an anatomy are tested
 * against their bounding box (they can still be hit, without a body part).
 */
public final class WeaponCollisionSystem {
    /** Points along the blade, from near the hand to the tip. */
    public static final float[] BLADE_POINTS = {0.1F, 0.35F, 0.6F, 0.8F, 1.0F};

    /**
     * One crossing of the blade with a creature: the body part (null for creatures without anatomy), the contact point,
     * the blade's movement there (world units per second), and when in the swing it happened (progress 0..1).
     */
    public record Contact(LivingEntity target, @Nullable BodyPart part, Vec3 point, Vec3 velocity, float progress) {}

    private WeaponCollisionSystem() {}

    /**
     * Sweeps the blade from progress {@code t0} to {@code t1} in {@code substeps} steps against the candidates.
     * Every creature/part is reported once, at its first contact in this interval, ordered by time.
     *
     * @param seconds real duration of the interval, for the blade speed
     */
    public static List<Contact> sweep(SwingTrajectory swing, float t0, float t1, int substeps, List<LivingEntity> candidates, double seconds) {
        List<Contact> contacts = new ArrayList<>();
        // broad phase: the box around every position of the blade in this interval; creatures outside are skipped
        // before any anatomy is built
        Vec3[][] points = new Vec3[substeps + 1][BLADE_POINTS.length + 1];
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int k = 0; k <= substeps; k++) {
            float t = t0 + (t1 - t0) * k / substeps;
            points[k][0] = swing.point(t, 0.0F);
            for (int j = 0; j < BLADE_POINTS.length; j++) {
                points[k][j + 1] = swing.point(t, BLADE_POINTS[j]);
            }
            for (Vec3 p : points[k]) {
                minX = Math.min(minX, p.x); minY = Math.min(minY, p.y); minZ = Math.min(minZ, p.z);
                maxX = Math.max(maxX, p.x); maxY = Math.max(maxY, p.y); maxZ = Math.max(maxZ, p.z);
            }
        }
        AABB swept = new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(0.3);
        for (LivingEntity target : candidates) {
            if (!target.getBoundingBox().inflate(0.5).intersects(swept)) {
                continue;
            }
            CreatureAdapter adapter = AdapterRegistry.find(target);
            BodyState state = adapter == null ? null : BodyStates.peek(target);
            Set<BodyPart> missing = state == null ? Set.of() : state.severedParts();
            BodyFrame frame = adapter == null ? null : BodyFrame.of(target, adapter.layout(target), BehaviorController.isProne(target));
            AABB box = target.getBoundingBox().inflate(0.05);
            Map<BodyPart, Contact> firstPerPart = new EnumMap<>(BodyPart.class);
            Contact boxContact = null;
            for (int k = 0; k < substeps; k++) {
                float ta = t0 + (t1 - t0) * k / substeps;
                float tb = t0 + (t1 - t0) * (k + 1) / substeps;
                double dt = seconds / substeps;
                for (int j = 0; j < BLADE_POINTS.length; j++) {
                    Vec3 from = points[k][j + 1];
                    Vec3 to = points[k + 1][j + 1];
                    Vec3 velocity = to.subtract(from).scale(1.0 / Math.max(1.0E-4, dt));
                    if (frame != null) {
                        BodyFrame.SegmentHit hit = frame.segment(from, to, missing);
                        if (hit != null) {
                            float progress = ta + (tb - ta) * hit.fraction();
                            Vec3 point = from.add(to.subtract(from).scale(hit.fraction()));
                            keepFirst(firstPerPart, new Contact(target, neckAware(frame, hit.part(), point, missing), point, velocity, progress));
                        }
                    } else if (boxContact == null) {
                        var clip = box.clip(from, to);
                        if (clip.isPresent() || box.contains(from)) {
                            boxContact = new Contact(target, null, clip.orElse(from), velocity, ta);
                        }
                    }
                }
                // the blade itself at the end of the step: catches limbs between two tracked points
                Vec3 base = points[k + 1][0];
                Vec3 tip = points[k + 1][BLADE_POINTS.length];
                if (frame != null) {
                    BodyFrame.SegmentHit hit = frame.segment(base, tip, missing);
                    if (hit != null) {
                        Vec3 point = base.add(tip.subtract(base).scale(hit.fraction()));
                        Vec3 velocity = swing.point(tb, hit.fraction()).subtract(swing.point(ta, hit.fraction())).scale(1.0 / Math.max(1.0E-4, dt));
                        keepFirst(firstPerPart, new Contact(target, neckAware(frame, hit.part(), point, missing), point, velocity, tb));
                    }
                } else if (boxContact == null && (box.clip(base, tip).isPresent() || box.contains(base))) {
                    boxContact = new Contact(target, null, box.clip(base, tip).orElse(base), tip.subtract(swing.point(ta, 1.0F)).scale(1.0 / Math.max(1.0E-4, dt)), tb);
                }
            }
            contacts.addAll(firstPerPart.values());
            if (boxContact != null) {
                contacts.add(boxContact);
            }
        }
        contacts.sort(java.util.Comparator.comparingDouble(Contact::progress));
        return contacts;
    }

    /** A blade entering the head or torso box at neck height is cutting the neck. */
    private static BodyPart neckAware(BodyFrame frame, BodyPart part, Vec3 point, Set<BodyPart> missing) {
        if ((part == BodyPart.HEAD || part == BodyPart.TORSO) && !missing.contains(BodyPart.NECK) && frame.atNeckLevel(point)) {
            return BodyPart.NECK;
        }
        return part;
    }

    private static void keepFirst(Map<BodyPart, Contact> map, Contact contact) {
        Contact existing = map.get(contact.part());
        if (existing == null || contact.progress() < existing.progress()) {
            map.put(contact.part(), contact);
        }
    }

    /** Living creatures the blade can reach during this swing (the attacker and spectators excluded). */
    public static List<LivingEntity> candidates(LivingEntity attacker, double reach) {
        AABB area = new AABB(attacker.getEyePosition(), attacker.getEyePosition()).inflate(reach + 1.0);
        return attacker.level().getEntitiesOfClass(LivingEntity.class, area,
                e -> e != attacker && e.isAlive() && !e.isSpectator() && e.isPickable() && !attacker.isPassengerOfSameVehicle(e));
    }
}
