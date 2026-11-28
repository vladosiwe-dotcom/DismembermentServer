package net.realisticdismemberment.core;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.hit.AttackType;
import net.realisticdismemberment.hit.BodyFrame;
import net.realisticdismemberment.hit.HitInfo;
import net.realisticdismemberment.hit.HitShape;

/**
 * Records the visible wound a blow leaves on the struck part: a cut oriented like the blade's movement across the
 * face of the part that was turned to the attacker (a horizontal slash leaves a horizontal cut, an overhead blow a
 * vertical one, a diagonal blow a diagonal one), or a puncture for thrusts and arrows, at the height where the blow
 * landed. Blunt blows leave none (they bruise and break, see the wound overlays).
 */
public final class WoundMarks {
    private WoundMarks() {}

    public static void record(LivingEntity target, BodyState state, BodyFrame frame, HitInfo hit) {
        if (hit.shape() != HitShape.POINT || !hit.type().isPhysical() || hit.type() == AttackType.BLUNT || hit.type() == AttackType.EXPLOSIVE
                || state.isMissing(hit.part())) {
            return;
        }
        float yaw = target.yBodyRot * Mth.DEG_TO_RAD;
        Vec3 forward = new Vec3(-Mth.sin(yaw), 0.0, Mth.cos(yaw));
        Vec3 right = new Vec3(-Mth.cos(yaw), 0.0, -Mth.sin(yaw));
        Vec3 from = hit.attacker() != null ? hit.attacker().position() : hit.point().subtract(hit.direction());
        Vec3 toAttacker = from.subtract(target.position());
        double f = toAttacker.dot(forward);
        double r = toAttacker.dot(right);
        int face = Math.abs(f) >= Math.abs(r) ? (f >= 0.0 ? 0 : 1) : (r >= 0.0 ? 2 : 3);
        int kind;
        if (hit.type() == AttackType.PIERCE) {
            kind = BodyState.WOUND_PUNCTURE;
        } else {
            Vec3 d = hit.direction();
            // the blade's movement within the face's plane: across (right or forward) and up
            double across = face <= 1 ? d.dot(right) : d.dot(forward);
            double up = d.y;
            double angle = Math.toDegrees(Math.atan2(up, across));
            if (angle < 0.0) {
                angle += 180.0;
            }
            kind = (int) Math.round(angle / 22.5) % 8 + 1;
        }
        int height = Math.round(frame.heightFraction(hit.part(), hit.point()) * 255.0F);
        state.setWound(hit.part(), kind, face, height);
    }
}
