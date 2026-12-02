package net.realisticdismemberment.combat.direction;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.realisticdismemberment.combat.weapons.WeaponCombatProfile;

/**
 * Where the weapon is at each moment of a directional attack. The same function drives the first and third person
 * animation and the server's blade collision, so the weapon is hit-tested exactly where it is drawn.
 * <p>
 * Frame: the attack's <i>centre direction</i> (the aim at release, or the locked target point) with its right and up
 * vectors. A slash rotates the blade in that frame from {@code -arc} to {@code +arc} along the attack direction
 * (an overhead blow starts above the aim and ends below it); a thrust extends the hand forward along the centre.
 * Progress {@code t} runs 0..1 over the active phase. The client also draws poses outside it (the wind-up pulled
 * back past the start of the arc, the follow-through past its end); those are never hit-tested.
 */
public final class SwingTrajectory {
    /** Hand position relative to the eye in the attack frame: right, up, plus the forearm length along the blade. */
    public static final double HAND_RIGHT = 0.22;
    public static final double HAND_DOWN = 0.28;
    public static final double ARM_LENGTH = 0.45;

    private final Vec3 eye;
    /** Hand at rest (start of the arm), the pivot of the blade's rotation. */
    private final Vec3 hand;
    private final Vec3 forward;
    private final Vec3 right;
    private final Vec3 up;
    private final AttackDirection direction;
    private final WeaponCombatProfile profile;

    public SwingTrajectory(Vec3 eye, Vec3 centre, AttackDirection direction, WeaponCombatProfile profile) {
        this(eye, centre, -1.0, direction, profile);
    }

    /**
     * @param focus distance from the eye of the aimed point (the locked target point); the blade is pivoted at the
     *              hand, so its path is turned to pass through the aimed point and not beside it (hand offset).
     *              Values below 0 use 80% of the weapon's reach.
     */
    public SwingTrajectory(Vec3 eye, Vec3 centre, double focus, AttackDirection direction, WeaponCombatProfile profile) {
        this.eye = eye;
        Vec3 view = centre.normalize();
        Vec3 r0 = view.cross(new Vec3(0, 1, 0));
        if (r0.lengthSqr() < 1.0E-6) {
            r0 = new Vec3(1, 0, 0);
        }
        r0 = r0.normalize();
        Vec3 u0 = r0.cross(view).normalize();
        this.hand = eye.add(r0.scale(HAND_RIGHT)).subtract(u0.scale(HAND_DOWN));
        double distance = focus > 0.0 ? Mth.clamp(focus, 0.8, profile.reach() + 1.0) : profile.reach() * 0.8;
        Vec3 aimed = eye.add(view.scale(distance));
        this.forward = aimed.subtract(this.hand).normalize();
        Vec3 r = this.forward.cross(new Vec3(0, 1, 0));
        if (r.lengthSqr() < 1.0E-6) {
            r = r0;
        }
        this.right = r.normalize();
        this.up = this.right.cross(this.forward).normalize();
        this.direction = direction;
        this.profile = profile;
    }

    /**
     * Eased progress of the active phase. A real blow does not start from rest: the blade already moves when the
     * active phase begins (it was accelerated by the release), is fastest in the middle and still moving at the end,
     * where the follow-through (drawn only, after the active phase) brakes it. So: a smoothstep mixed with a linear
     * part, which gives a start/end speed of 40% of the average and a peak of 130%.
     */
    public static float ease(float t) {
        t = Mth.clamp(t, 0.0F, 1.0F);
        return 0.6F * t * t * (3.0F - 2.0F * t) + 0.4F * t;
    }

    /** Speed of {@link #ease} (d ease / dt) at t. */
    public static float easeSpeed(float t) {
        t = Mth.clamp(t, 0.0F, 1.0F);
        return 0.6F * 6.0F * t * (1.0F - t) + 0.4F;
    }

    /** Arc fraction of the blade at progress t: -1 at the start of the arc, +1 at its end. */
    public static float arcFraction(float t) {
        return Mth.lerp(ease(t), -1.0F, 1.0F);
    }

    /** Blade angles at progress t: {yaw to the right, pitch up}, degrees, in the attack frame. */
    public static float[] angles(AttackDirection direction, float arc, float t) {
        return anglesAt(direction, arc, arcFraction(t));
    }

    /** Blade angles at an arc fraction (may lie beyond -1..1: the drawn wind-up and follow-through). */
    public static float[] anglesAt(AttackDirection direction, float arc, float fraction) {
        if (direction.isStab()) {
            return new float[] {0.0F, 0.0F};
        }
        float s = fraction * arc;
        return new float[] {direction.sx() * s, -direction.sy() * s};
    }

    /** Hand extension forward along the centre for thrusts (0 for slashes), blocks. */
    public static float thrust(AttackDirection direction, float t) {
        return direction.isStab() ? Mth.lerp(ease(t), -0.25F, 0.55F) : 0.0F;
    }

    /**
     * Blade direction (unit) at progress t, world space: the arc's centre turned by the blade angles in yaw (around the
     * vertical) and pitch, so horizontal slashes stay level and vertical ones stay upright whatever the aim's height.
     */
    public Vec3 bladeDirection(float t) {
        return this.bladeDirectionAt(arcFraction(t));
    }

    /** Blade direction at an arc fraction (see {@link #anglesAt}); used for the drawn wind-up and follow-through. */
    public Vec3 bladeDirectionAt(float fraction) {
        float[] a = anglesAt(this.direction, this.profile.arc(), fraction);
        double centreYaw = Math.atan2(-this.forward.x, this.forward.z);
        double centrePitch = Math.asin(Mth.clamp(this.forward.y, -1.0, 1.0));
        // Minecraft yaw grows clockwise seen from above: towards the right of the view
        double yaw = centreYaw + Math.toRadians(a[0]);
        double pitch = Mth.clamp(centrePitch + Math.toRadians(a[1]), -Math.PI / 2 + 0.01, Math.PI / 2 - 0.01);
        return new Vec3(-Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch)).normalize();
    }

    /** Where the blade starts (the hand), world space. */
    public Vec3 base(float t) {
        Vec3 dir = this.bladeDirection(t);
        return this.hand.add(dir.scale(ARM_LENGTH)).add(this.forward.scale(thrust(this.direction, t)));
    }

    /** The hand for a blade at an arc fraction with a given thrust (drawn poses outside the active phase). */
    public Vec3 baseAt(float fraction, float thrust) {
        return this.hand.add(this.bladeDirectionAt(fraction).scale(ARM_LENGTH)).add(this.forward.scale(thrust));
    }

    /** Centre direction of the arc (from the hand to the aimed point). */
    public Vec3 forward() {
        return this.forward;
    }

    /** Point of the blade at fraction {@code along} (0 = hand, 1 = tip), world space. */
    public Vec3 point(float t, float along) {
        return this.base(t).add(this.bladeDirection(t).scale(this.profile.bladeLength() * along));
    }

    public AttackDirection direction() {
        return this.direction;
    }

    public WeaponCombatProfile profile() {
        return this.profile;
    }
}
