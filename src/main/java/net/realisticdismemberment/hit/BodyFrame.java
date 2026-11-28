package net.realisticdismemberment.hit;

import java.util.Set;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.realisticdismemberment.bodypart.BodyLayout;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.PartZone;
import org.jetbrains.annotations.Nullable;

/**
 * Local coordinate frame of a creature's model at the moment of a hit. Converts world positions into model
 * pixels (see {@link PartZone}) using the creature's body yaw, standing height and scale, and finds which zone
 * a ray or point touches.
 * <p>
 * When the creature lies prone (crawling after losing its legs) the standing layout is rotated so that the
 * head points forward along the ground.
 */
public final class BodyFrame {
    /** Neck wins over head/torso if its entry point is this close (pixels) to the nearest hit. */
    private static final float NECK_PRIORITY_PX = 1.5F;
    private static final float ZONE_TOLERANCE_PX = 0.75F;

    private final Vec3 origin;
    private final Vec3 right;
    private final Vec3 forward;
    private final float blocksPerPixel;
    private final boolean prone;
    private final BodyLayout layout;

    private BodyFrame(Vec3 origin, Vec3 right, Vec3 forward, float blocksPerPixel, boolean prone, BodyLayout layout) {
        this.origin = origin;
        this.right = right;
        this.forward = forward;
        this.blocksPerPixel = blocksPerPixel;
        this.prone = prone;
        this.layout = layout;
    }

    public static BodyFrame of(LivingEntity entity, BodyLayout layout, boolean prone) {
        float yaw = entity.yBodyRot * Mth.DEG_TO_RAD;
        Vec3 forward = new Vec3(-Mth.sin(yaw), 0.0, Mth.cos(yaw));
        Vec3 right = new Vec3(-Mth.cos(yaw), 0.0, -Mth.sin(yaw));
        float standingHeight = entity.getType().getDimensions().height() * entity.getScale();
        float blocksPerPixel = standingHeight / layout.modelHeight();
        return new BodyFrame(entity.position(), right, forward, blocksPerPixel, prone, layout);
    }

    public float blocksPerPixel() {
        return this.blocksPerPixel;
    }

    /** World position to standing-model pixel coordinates {x, y, z}. */
    public float[] toModel(Vec3 world) {
        Vec3 d = world.subtract(this.origin);
        float x = (float) (d.dot(this.right) / this.blocksPerPixel);
        float y = (float) (d.y / this.blocksPerPixel);
        float z = (float) (d.dot(this.forward) / this.blocksPerPixel);
        if (this.prone) {
            // lying face down, head forward: standing height runs along the forward axis
            return new float[]{x, z + 20.0F, y - 2.5F};
        }
        return new float[]{x, y, z};
    }

    /** World direction to standing-model direction (unit length not required). */
    public float[] toModelDirection(Vec3 dir) {
        float x = (float) dir.dot(this.right);
        float y = (float) dir.y;
        float z = (float) dir.dot(this.forward);
        return this.prone ? new float[]{x, z, y} : new float[]{x, y, z};
    }

    /** Model pixel coordinates back to world space. */
    public Vec3 toWorld(float x, float y, float z) {
        float lx = x;
        float ly = y;
        float lz = z;
        if (this.prone) {
            ly = z + 2.5F;
            lz = y - 20.0F;
        }
        return this.origin
                .add(this.right.scale(lx * this.blocksPerPixel))
                .add(0.0, ly * this.blocksPerPixel, 0.0)
                .add(this.forward.scale(lz * this.blocksPerPixel));
    }

    public Vec3 zoneCenter(BodyPart part) {
        PartZone zone = this.layout.zone(part);
        if (zone == null) {
            zone = this.layout.zone(BodyPart.TORSO);
        }
        return this.toWorld(zone.centerX(), zone.centerY(), zone.centerZ());
    }

    /**
     * Casts a ray through the body and returns the first zone it enters. Zones listed in {@code missing}
     * (already cut off) are ignored so blows pass through the empty space.
     */
    @Nullable
    public BodyPart raycast(Vec3 rayOrigin, Vec3 rayDir, Set<BodyPart> missing) {
        float[] o = this.toModel(rayOrigin);
        float[] d = this.toModelDirection(rayDir.normalize());
        BodyPart best = null;
        float bestT = Float.POSITIVE_INFINITY;
        float neckT = Float.NaN;
        for (PartZone zone : this.layout.zones()) {
            if (missing.contains(zone.part())) {
                continue;
            }
            float t = zone.inflate(ZONE_TOLERANCE_PX).intersect(o[0], o[1], o[2], d[0], d[1], d[2]);
            if (Float.isNaN(t)) {
                continue;
            }
            if (zone.part() == BodyPart.NECK) {
                neckT = t;
            }
            if (t < bestT) {
                bestT = t;
                best = zone.part();
            }
        }
        if (!Float.isNaN(neckT) && (best == BodyPart.HEAD || best == BodyPart.TORSO) && neckT - bestT <= NECK_PRIORITY_PX) {
            return BodyPart.NECK;
        }
        return best;
    }

    /** Result of a bounded ray cast: the zone and the fraction (0..1) of the segment where it was entered. */
    public record SegmentHit(BodyPart part, float fraction) {}

    /**
     * Finds the first zone that the segment {@code from -> to} enters, or {@code null}. Unlike {@link #raycast} the
     * segment has an end, so it answers "did this point of the blade cross the body during this step".
     */
    @Nullable
    public SegmentHit segment(Vec3 from, Vec3 to, Set<BodyPart> missing) {
        Vec3 delta = to.subtract(from);
        double length = delta.length();
        if (length < 1.0E-6) {
            float[] p = this.toModel(from);
            for (PartZone zone : this.layout.zones()) {
                if (!missing.contains(zone.part()) && zone.inflate(ZONE_TOLERANCE_PX).distanceSq(p[0], p[1], p[2]) <= 0.0F) {
                    return new SegmentHit(zone.part(), 0.0F);
                }
            }
            return null;
        }
        float[] o = this.toModel(from);
        float[] d = this.toModelDirection(delta.scale(1.0 / length));
        float maxT = (float) (length / this.blocksPerPixel);
        BodyPart best = null;
        float bestT = Float.POSITIVE_INFINITY;
        float neckT = Float.NaN;
        for (PartZone zone : this.layout.zones()) {
            if (missing.contains(zone.part())) {
                continue;
            }
            float t = zone.inflate(ZONE_TOLERANCE_PX).intersect(o[0], o[1], o[2], d[0], d[1], d[2]);
            if (Float.isNaN(t) || t > maxT) {
                continue;
            }
            if (zone.part() == BodyPart.NECK) {
                neckT = t;
            }
            if (t < bestT) {
                bestT = t;
                best = zone.part();
            }
        }
        if (best == null) {
            return null;
        }
        if (!Float.isNaN(neckT) && (best == BodyPart.HEAD || best == BodyPart.TORSO) && neckT - bestT <= NECK_PRIORITY_PX) {
            return new SegmentHit(BodyPart.NECK, neckT / maxT);
        }
        return new SegmentHit(best, bestT / maxT);
    }

    /** Zone closest to a world point. */
    public BodyPart nearest(Vec3 point, Set<BodyPart> missing) {
        float[] p = this.toModel(point);
        BodyPart best = BodyPart.TORSO;
        float bestDist = Float.POSITIVE_INFINITY;
        for (PartZone zone : this.layout.zones()) {
            if (missing.contains(zone.part())) {
                continue;
            }
            float dist = zone.distanceSq(p[0], p[1], p[2]);
            // the tiny neck zone should not attract everything near the shoulders
            if (zone.part() == BodyPart.NECK) {
                dist += 1.0F;
            }
            if (dist < bestDist) {
                bestDist = dist;
                best = zone.part();
            }
        }
        return best;
    }

    /** Ray-cast first, nearest zone to {@code fallbackPoint} if the ray slips between zones. */
    public BodyPart locate(Vec3 rayOrigin, Vec3 rayDir, Vec3 fallbackPoint, Set<BodyPart> missing) {
        BodyPart hit = this.raycast(rayOrigin, rayDir, missing);
        return hit != null ? hit : this.nearest(fallbackPoint, missing);
    }

    /** Point where the ray enters the given zone, or the zone centre. */
    public Vec3 entryPoint(BodyPart part, Vec3 rayOrigin, Vec3 rayDir) {
        PartZone zone = this.layout.zone(part);
        if (zone == null) {
            return this.zoneCenter(BodyPart.TORSO);
        }
        float[] o = this.toModel(rayOrigin);
        Vec3 n = rayDir.normalize();
        float[] d = this.toModelDirection(n);
        float t = zone.inflate(ZONE_TOLERANCE_PX).intersect(o[0], o[1], o[2], d[0], d[1], d[2]);
        if (Float.isNaN(t)) {
            return this.zoneCenter(part);
        }
        return rayOrigin.add(n.scale(t * this.blocksPerPixel));
    }
}
