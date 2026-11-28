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
    /** The layout's zones, moved to where the limbs are in the current walking animation. */
    private final java.util.List<PartZone> zones;

    private BodyFrame(Vec3 origin, Vec3 right, Vec3 forward, float blocksPerPixel, boolean prone, BodyLayout layout, java.util.List<PartZone> zones) {
        this.origin = origin;
        this.right = right;
        this.forward = forward;
        this.blocksPerPixel = blocksPerPixel;
        this.prone = prone;
        this.layout = layout;
        this.zones = zones;
    }

    public static BodyFrame of(LivingEntity entity, BodyLayout layout, boolean prone) {
        float yaw = entity.yBodyRot * Mth.DEG_TO_RAD;
        Vec3 forward = new Vec3(-Mth.sin(yaw), 0.0, Mth.cos(yaw));
        Vec3 right = new Vec3(-Mth.cos(yaw), 0.0, -Mth.sin(yaw));
        float standingHeight = entity.getType().getDimensions().height() * entity.getScale();
        float blocksPerPixel = standingHeight / layout.modelHeight();
        java.util.List<PartZone> zones = prone ? layout.zones()
                : animate(layout, entity.walkAnimation.position(), Math.min(1.0F, entity.walkAnimation.speed()));
        return new BodyFrame(entity.position(), right, forward, blocksPerPixel, prone, layout, zones);
    }

    /**
     * Moves limb zones the way the vanilla models swing the limbs while walking (HumanoidModel/VillagerModel:
     * {@code xRot = cos(position * 0.6662 [+ PI]) * amplitude * speed}). A positive angle moves the far end backwards.
     */
    static java.util.List<PartZone> animate(BodyLayout layout, float position, float speed) {
        if (speed < 0.01F || (layout.legSwing() <= 0.0F && layout.armSwing() <= 0.0F)) {
            return layout.zones();
        }
        java.util.List<PartZone> moved = new java.util.ArrayList<>(layout.zones().size());
        for (PartZone zone : layout.zones()) {
            BodyPart part = zone.part();
            boolean leg = part.kind() == BodyPart.Kind.LEG;
            boolean arm = part.kind() == BodyPart.Kind.ARM;
            float amplitude = leg ? layout.legSwing() : arm ? layout.armSwing() : 0.0F;
            if (amplitude <= 0.0F) {
                moved.add(zone);
                continue;
            }
            float phase = part.side() == BodyPart.Side.RIGHT ? 0.0F : Mth.PI;
            if (arm) {
                phase += Mth.PI; // arms swing against the legs on the same side
            }
            float angle = Mth.cos(position * 0.6662F + phase) * amplitude * speed;
            float pivotY = leg ? 12.0F : 22.0F;
            float distance = pivotY - zone.centerY();
            float newCenterY = pivotY - distance * Mth.cos(angle);
            float newCenterZ = zone.centerZ() - distance * Mth.sin(angle);
            float dy = newCenterY - zone.centerY();
            float dz = newCenterZ - zone.centerZ();
            moved.add(new PartZone(part, zone.minX(), zone.minY() + dy, zone.minZ() + dz, zone.maxX(), zone.maxY() + dy, zone.maxZ() + dz));
        }
        return java.util.List.copyOf(moved);
    }

    private PartZone zoneOf(BodyPart part) {
        for (PartZone zone : this.zones) {
            if (zone.part() == part) {
                return zone;
            }
        }
        return null;
    }

    /**
     * True when a world point lies at the height of the neck zone (with a small tolerance) and within the outline of the
     * head or torso: a blade crossing the body there cuts the neck, even if it first touched the side of the wider head
     * or torso box.
     */
    public boolean atNeckLevel(Vec3 point) {
        PartZone neck = this.zoneOf(BodyPart.NECK);
        if (neck == null) {
            return false;
        }
        float[] p = this.toModel(point);
        return p[1] >= neck.minY() - 0.75F && p[1] <= neck.maxY() + 0.75F
                && p[0] >= neck.minX() - 2.5F && p[0] <= neck.maxX() + 2.5F && p[2] >= neck.minZ() - 2.5F && p[2] <= neck.maxZ() + 2.5F;
    }

    /** Where along a part (0 at its top, 1 at its bottom) a world point lies, from the zone's height. */
    public float heightFraction(BodyPart part, Vec3 point) {
        PartZone zone = this.zoneOf(part);
        if (zone == null || zone.maxY() - zone.minY() < 1.0E-3F) {
            return 0.5F;
        }
        float[] p = this.toModel(point);
        return Mth.clamp((zone.maxY() - p[1]) / (zone.maxY() - zone.minY()), 0.0F, 1.0F);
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
        PartZone zone = this.zoneOf(part);
        if (zone == null) {
            zone = this.zoneOf(BodyPart.TORSO);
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
        for (PartZone zone : this.zones) {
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
            for (PartZone zone : this.zones) {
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
        for (PartZone zone : this.zones) {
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

    /**
     * Every zone the segment {@code from -> to} enters, each with the fraction of the segment where it is entered,
     * nearest first. Missing parts have no zone.
     */
    public java.util.List<SegmentHit> segmentAll(Vec3 from, Vec3 to, Set<BodyPart> missing) {
        java.util.List<SegmentHit> hits = new java.util.ArrayList<>();
        Vec3 delta = to.subtract(from);
        double length = delta.length();
        if (length < 1.0E-6) {
            SegmentHit single = this.segment(from, to, missing);
            if (single != null) {
                hits.add(single);
            }
            return hits;
        }
        float[] o = this.toModel(from);
        float[] d = this.toModelDirection(delta.scale(1.0 / length));
        float maxT = (float) (length / this.blocksPerPixel);
        for (PartZone zone : this.zones) {
            if (missing.contains(zone.part())) {
                continue;
            }
            float t = zone.inflate(ZONE_TOLERANCE_PX).intersect(o[0], o[1], o[2], d[0], d[1], d[2]);
            if (!Float.isNaN(t) && t <= maxT) {
                hits.add(new SegmentHit(zone.part(), Math.max(0.0F, t) / maxT));
            }
        }
        hits.sort(java.util.Comparator.comparingDouble(SegmentHit::fraction));
        return hits;
    }

    /** Zone closest to a world point. */
    public BodyPart nearest(Vec3 point, Set<BodyPart> missing) {
        float[] p = this.toModel(point);
        BodyPart best = BodyPart.TORSO;
        float bestDist = Float.POSITIVE_INFINITY;
        for (PartZone zone : this.zones) {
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
        PartZone zone = this.zoneOf(part);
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
