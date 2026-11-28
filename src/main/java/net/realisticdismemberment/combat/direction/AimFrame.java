package net.realisticdismemberment.combat.direction;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * An aimed point expressed in the target's own body frame (right, up, forward from its feet), so a locked aim stays on
 * the same body part while the target moves and turns between the start of the wind-up and the release.
 */
public final class AimFrame {
    private AimFrame() {}

    private static Vec3 forward(LivingEntity target) {
        float yaw = target.yBodyRot * Mth.DEG_TO_RAD;
        return new Vec3(-Mth.sin(yaw), 0.0, Mth.cos(yaw));
    }

    private static Vec3 right(LivingEntity target) {
        float yaw = target.yBodyRot * Mth.DEG_TO_RAD;
        return new Vec3(-Mth.cos(yaw), 0.0, -Mth.sin(yaw));
    }

    /** {right, up, forward} of a world point relative to the target. */
    public static float[] toLocal(LivingEntity target, Vec3 point) {
        Vec3 rel = point.subtract(target.position());
        return new float[] {(float) rel.dot(right(target)), (float) rel.y, (float) rel.dot(forward(target))};
    }

    public static Vec3 toWorld(LivingEntity target, float right, float up, float forward) {
        return target.position().add(right(target).scale(right)).add(0.0, up, 0.0).add(forward(target).scale(forward));
    }

    /** Yaw and pitch (degrees, Minecraft convention) of a direction. */
    public static float[] rotation(Vec3 direction) {
        Vec3 d = direction.normalize();
        return new float[] {(float) Math.toDegrees(Math.atan2(-d.x, d.z)), (float) Math.toDegrees(-Math.asin(Mth.clamp(d.y, -1.0, 1.0)))};
    }
}
