package net.realisticdismemberment.client.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.direction.SwingTrajectory;
import net.realisticdismemberment.combat.guard.GuardEffectPayload;
import net.realisticdismemberment.combat.weapons.WeaponCombatProfile;
import net.realisticdismemberment.combat.weapons.WeaponType;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Body animation of the mod's own melee combat: swings, guard, block/parry/guard-break reactions and the recoil of a
 * parried blow, for the third-person model and for first person (where the real arm and the held item are drawn).
 * <p>
 * How it is built (after studying Epic Fight's keyframes, e.g. {@code sword_auto1}: a short anticipation, the strike
 * pose reached within ~0.1 s, a held follow-through and a long recovery; the whole body works — chest twist, a step of
 * the legs, weight lowered; blocks are short braces of 0.05–0.08 s):
 * <ul>
 * <li>The blade follows {@link SwingTrajectory} — the same function the server hit-tests — during the active phase. Before
 * it, the wind-up pulls the weapon back past the start of the arc (anticipation; further the longer it is charged); the
 * release accelerates it into the arc; after it, the follow-through carries it past the end with the speed it had and
 * brakes it, then it returns to rest. Only the active phase is hit-tested.</li>
 * <li>The arm is placed by inverse kinematics: in Minecraft the item sits in the fist at a fixed angle to the arm
 * (the vanilla "handheld" transform), so the arm is turned so that the <i>item</i> points along the blade direction
 * and the fist reaches towards the trajectory's hand point. The item geometry is computed from the vanilla
 * transforms, so what is drawn is the blade the server tests.</li>
 * <li>The body drives the blow: the torso twists with the blade (coiled in the wind-up, unwinding through the strike,
 * over-rotating in the follow-through), leans into it, and the legs step into a lunge; the off arm balances or, for
 * two-handed weapons, holds the shaft.</li>
 * </ul>
 */
public final class WeaponAnimationController {
    // ------------------------------------------------------------------ the held item in the arm's local space

    /** Arm-local down axis (an arm hangs along +y in model space). */
    private static final Vector3f ARM_DOWN = new Vector3f(0.0F, 1.0F, 0.0F);
    /**
     * Geometry of the item being animated (render thread only): set from the entity's main-hand item at each entry
     * point, so a trident, a mace or another mod's weapon is turned by its own grip and axis.
     */
    private static ItemGeometry geo = ItemGeometry.HANDHELD;

    private static void useItem(LivingEntity entity) {
        geo = ItemGeometry.of(entity.getMainHandItem());
    }

    private WeaponAnimationController() {}

    // ------------------------------------------------------------------ poses

    /**
     * A full-body pose in the body frame: x right, y up, z forward, blocks, relative to the eye. {@code offTarget}:
     * where the off hand reaches (two-handed grip, bracing the guard), or null to let it balance.
     */
    public record BodyPose(Vector3f grip, Vector3f blade, float twist, float lean, float lunge, @Nullable Vector3f offTarget, float blend) {
        BodyPose withBlend(float b) {
            return new BodyPose(this.grip, this.blade, this.twist, this.lean, this.lunge, this.offTarget, b);
        }
    }

    /** Where a swing is at a moment: arc fraction (or thrust), blend with rest, weight shift (-1 back .. +1 committed). */
    private record Beat(float fraction, float thrust, float blend, float commit) {}

    private static float easeOutCubic(float t) {
        float u = 1.0F - Mth.clamp(t, 0.0F, 1.0F);
        return 1.0F - u * u * u;
    }

    private static float smooth(float t) {
        t = Mth.clamp(t, 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }

    /** Quick rise to 1 and slower fall back to 0 (a hit reaction). */
    private static float pulse(long sinceMs, float riseMs, float fallMs) {
        if (sinceMs < 0) {
            return 0.0F;
        }
        if (sinceMs < riseMs) {
            return easeOutCubic(sinceMs / riseMs);
        }
        return 1.0F - smooth((sinceMs - riseMs) / fallMs);
    }

    /** How far back the wind-up pulls (arc fraction), growing a little while it is held (charging). */
    private static float coil(long heldMs) {
        return -(1.2F + 0.15F * Mth.clamp(heldMs / 700.0F, 0.0F, 1.0F));
    }

    private static float coilThrust(long heldMs) {
        return -0.38F - 0.1F * Mth.clamp(heldMs / 700.0F, 0.0F, 1.0F);
    }

    /** The swing's timeline (see the class comment); {@code ignoreRecoil} gives where the blade was when stopped. */
    @Nullable
    private static Beat beat(ClientAttackController.Anim a, long now, boolean ignoreRecoil) {
        boolean stab = a.direction != null && a.direction.isStab();
        if (!ignoreRecoil && a.recoilStart >= 0) {
            Beat at = beat(a, a.recoilStart, true);
            if (at == null) {
                return null;
            }
            long since = now - a.recoilStart;
            float back = easeOutCubic(since / 110.0F);
            float out = smooth((since - 170.0F) / (ClientAttackController.RECOIL_MS - 170.0F));
            // the blade bounces back the way it came, the body is thrown back, then everything settles
            return new Beat(at.fraction() - 0.75F * back, at.thrust() - 0.4F * back, at.blend() * (1.0F - out), -1.0F * back * (1.0F - out));
        }
        if (a.release < 0 || now < a.release) {
            long held = now - a.windupStart;
            float w = easeOutCubic(held / 190.0F);
            return new Beat(coil(held), coilThrust(held), w, -0.5F * w);
        }
        long held = a.release - a.windupStart;
        long since = now - a.release;
        if (since < ClientAttackController.RELEASE_MS) {
            float u = since / (float) ClientAttackController.RELEASE_MS;
            float acc = u * u;
            return new Beat(Mth.lerp(acc, coil(held), -1.0F), Mth.lerp(acc, coilThrust(held), -0.25F), 1.0F, Mth.lerp(u, -0.5F, 0.15F));
        }
        since -= ClientAttackController.RELEASE_MS;
        int activeMs = Math.max(1, a.activeMs);
        if (since < activeMs) {
            float t = since / (float) activeMs;
            return new Beat(SwingTrajectory.arcFraction(t), SwingTrajectory.thrust(stab ? AttackDirection.STAB : AttackDirection.OVERHEAD, t),
                    1.0F, Mth.lerp(t, 0.15F, 1.0F));
        }
        since -= activeMs;
        int recoveryMs = Math.max(1, a.recoveryMs);
        if (since >= recoveryMs) {
            return null;
        }
        // follow-through: leaves the arc with its end speed and brakes to a stop
        float endSpeed = SwingTrajectory.easeSpeed(1.0F) * 2.0F / activeMs; // arc fraction per ms
        float followMs = Math.min(0.85F * activeMs, 0.45F * recoveryMs);
        float distance = endSpeed * followMs / 2.0F;
        float f = Math.min(1.0F, since / followMs);
        float over = distance * (1.0F - (1.0F - f) * (1.0F - f));
        float holdMs = 50.0F;
        float back = smooth((since - followMs - holdMs) / Math.max(1.0F, recoveryMs - followMs - holdMs));
        return new Beat(1.0F + over, 0.55F + 0.1F * over, 1.0F - back, 1.0F - back);
    }

    /** Frame of the body: world unit vectors of its right, up and forward. */
    private record Basis(Vec3 right, Vec3 up, Vec3 forward) {
        Vector3f toBody(Vec3 v) {
            return new Vector3f((float) v.dot(this.right), (float) v.dot(this.up), (float) v.dot(this.forward));
        }

        static Basis yaw(float yawDeg) {
            float y = yawDeg * Mth.DEG_TO_RAD;
            return new Basis(new Vec3(-Mth.cos(y), 0.0, -Mth.sin(y)), new Vec3(0.0, 1.0, 0.0), new Vec3(-Mth.sin(y), 0.0, Mth.cos(y)));
        }

        static Basis view(float yawDeg, float pitchDeg) {
            Vec3 f = Vec3.directionFromRotation(pitchDeg, yawDeg);
            Vec3 r = Basis.yaw(yawDeg).right();
            return new Basis(r, r.cross(f).normalize(), f);
        }
    }

    private static boolean twoHanded(WeaponCombatProfile profile) {
        return profile.type() == WeaponType.HALBERD || profile.type() == WeaponType.TRIDENT;
    }

    /** The swing pose at {@code now} in the given body frame, or null when the entity is not attacking. */
    @Nullable
    private static BodyPose swingPose(LivingEntity entity, ClientAttackController.Anim a, long now, float partialTick, Basis basis) {
        Beat beat = beat(a, now, false);
        if (beat == null || a.profile == null) {
            return null;
        }
        float yaw = a.yaw;
        float pitch = a.pitch;
        AttackDirection direction = a.direction;
        boolean local = entity == Minecraft.getInstance().player;
        if (a.release < 0 && a.recoilStart < 0) {
            if (local) {
                // the wind-up follows the view (and the current gesture) until the release fixes the centre
                yaw = entity.getViewYRot(partialTick);
                pitch = entity.getViewXRot(partialTick);
                direction = ClientAttackController.pendingDirection(a.profile);
            }
        }
        if (direction == null) {
            direction = AttackDirection.OVERHEAD;
        }
        boolean stab = direction.isStab();
        SwingTrajectory trajectory = new SwingTrajectory(Vec3.ZERO, Vec3.directionFromRotation(pitch, yaw), direction, a.profile);
        float fraction = stab ? 0.0F : beat.fraction();
        float thrust = stab ? beat.thrust() : 0.0F;
        Vector3f grip = basis.toBody(trajectory.baseAt(fraction, thrust));
        Vector3f blade = basis.toBody(trajectory.bladeDirectionAt(fraction)).normalize();
        if (stab && thrust < 0.0F) {
            // a thrust is drawn back with the point a little raised, then driven level
            blade.add(0.0F, -thrust * 0.45F, 0.0F).normalize();
        }
        float horizontal = (float) Math.sqrt(blade.x * blade.x + blade.z * blade.z);
        float azimuth = (float) Math.atan2(blade.x, blade.z);
        float elevation = (float) Math.asin(Mth.clamp(blade.y, -1.0F, 1.0F));
        float commit = beat.commit();
        // the torso turns with where the blade is round the body (not for a blade held up or down)
        float twist = stab ? -thrust * 1.1F : Mth.clamp(azimuth * 0.5F, -0.85F, 0.85F) * smooth((horizontal - 0.25F) / 0.5F);
        float lean = 0.24F * Math.max(commit, 0.0F) - 0.14F * Math.max(-commit, 0.0F)
                + (stab ? 0.0F : Mth.clamp(-elevation, -0.6F, 0.9F) * 0.12F * Math.max(commit, 0.0F));
        float lunge = commit > 0.0F ? commit * (stab ? 1.0F : 0.65F) : commit * 0.35F;
        Vector3f off = twoHanded(a.profile) ? new Vector3f(blade).mul(-0.42F).add(grip) : null;
        return new BodyPose(grip, blade, twist, lean, lunge, off, beat.blend());
    }

    private static final Vector3f GUARD_GRIP = new Vector3f(0.1F, -0.4F, 0.42F);
    private static final Vector3f GUARD_BLADE = new Vector3f(-0.75F, 0.62F, 0.24F).normalize();

    /**
     * Guard and the reactions of a guarding defender (after Epic Fight's {@code guard_sword_hit}: a 0.08 s brace — chest
     * thrown back, knees bent — then a slow settle; and {@code guard_break2}: the guard knocked open, the body bent).
     */
    @Nullable
    private static BodyPose guardPose(LivingEntity entity, long now) {
        float raised = ClientGuard.guardBlend(entity);
        ClientGuard.Impact impact = ClientGuard.impact(entity);
        long since = impact == null ? Long.MAX_VALUE : now - impact.at();
        float broken = 0.0F;
        if (impact != null && impact.kind() == GuardEffectPayload.BREAK) {
            broken = since < 80 ? easeOutCubic(since / 80.0F) : 1.0F - smooth((since - 1100.0F) / 400.0F);
        }
        if (raised <= 0.001F && broken <= 0.001F) {
            return null;
        }
        Vector3f grip = new Vector3f(GUARD_GRIP);
        Vector3f blade = new Vector3f(GUARD_BLADE);
        float twist = 0.12F;
        float lean = -0.04F;
        float lunge = 0.25F;
        if (impact != null && impact.kind() == GuardEffectPayload.BLOCK) {
            float k = pulse(since, 55.0F, 260.0F);
            grip.add(0.0F, -0.03F * k, -0.15F * k);
            blade.add(0.0F, 0.25F * k, -0.45F * k).normalize();
            lean -= 0.28F * k;
            lunge += 0.4F * k;
            twist -= 0.12F * k;
        } else if (impact != null && impact.kind() == GuardEffectPayload.PARRY) {
            // 1. the beat (0-70 ms): the blade knocks the blow aside, out and up, the whole body turning into it
            float beat = pulse(since, 70.0F, 190.0F);
            blade.add(1.25F * beat, 0.35F * beat, 0.5F * beat).normalize();
            grip.add(0.14F * beat, 0.08F * beat, 0.14F * beat);
            twist -= 0.5F * beat;
            lean += 0.12F * beat;
            lunge += 0.3F * beat;
            // 2. the threat (120-520 ms): the point comes back onto the attacker, hand forward — the riposte is ready
            float threat = since < 120 ? 0.0F : since < 220 ? easeOutCubic((since - 120.0F) / 100.0F) : 1.0F - smooth((since - 220.0F) / 300.0F);
            grip.lerp(new Vector3f(0.1F, -0.42F, 0.55F), threat * 0.8F);
            blade.lerp(new Vector3f(-0.05F, 0.22F, 0.97F).normalize(), threat * 0.8F).normalize();
            lunge += 0.25F * threat;
        }
        Vector3f off = new Vector3f(blade).mul(0.3F).add(grip);
        if (broken > 0.0F) {
            // knocked open: weapon flung out and back, chest bent, off arm thrown wide
            Vector3f g = new Vector3f(0.4F, -0.2F, 0.08F);
            Vector3f b = new Vector3f(0.7F, 0.45F, -0.5F).normalize();
            grip.lerp(g, broken);
            blade.lerp(b, broken).normalize();
            twist = Mth.lerp(broken, twist, -0.35F);
            lean = Mth.lerp(broken, lean, 0.3F);
            lunge = Mth.lerp(broken, lunge, 0.6F);
            off = broken > 0.5F ? new Vector3f(-0.75F, -0.45F, 0.05F) : off;
        }
        return new BodyPose(grip, blade, twist, lean, lunge, off, Math.max(raised, broken));
    }

    /** What the entity is doing now: a swing has priority over the guard. Null when neither. */
    @Nullable
    private static BodyPose actionPose(LivingEntity entity, float partialTick, Basis basis) {
        long now = AnimClock.now();
        ClientAttackController.Anim anim = ClientAttackController.anim(entity);
        if (anim != null) {
            BodyPose swing = swingPose(entity, anim, now, partialTick, basis);
            if (swing != null && swing.blend() > 0.001F) {
                return swing;
            }
        }
        return guardPose(entity, now);
    }

    /** True while the entity's swing (not its guard) drives the pose. */
    private static boolean swinging(LivingEntity entity, float partialTick, Basis basis) {
        ClientAttackController.Anim anim = ClientAttackController.anim(entity);
        return anim != null && swingPose(entity, anim, AnimClock.now(), partialTick, basis) != null;
    }

    // ------------------------------------------------------------------ stances

    /**
     * How the weapon is held between blows in a stance (body frame, relative to the eye):
     * <ul>
     * <li>offensive, blade weapons: raised by the head, point up and a little back ("vom Tag" of the German longsword
     * school) — ready for a blow from above or the side; axes and maces: on the shoulder;</li>
     * <li>defensive: the point towards the enemy's face, the hilt low in front of the belly ("Pflug"); axes: haft across
     * the body; polearms: point forward, held low with both hands.</li>
     * </ul>
     * The body follows: twisted and weight forward for the offensive stance, square and low for the defensive one.
     */
    @Nullable
    private static BodyPose stanceShape(net.realisticdismemberment.combat.guard.Stance stance, WeaponCombatProfile profile) {
        WeaponType type = profile.type();
        boolean heavy = type == WeaponType.AXE || type == WeaponType.MACE;
        boolean pole = type == WeaponType.HALBERD || type == WeaponType.TRIDENT;
        return switch (stance) {
            case NEUTRAL -> null;
            case OFFENSIVE -> heavy
                    ? new BodyPose(new Vector3f(0.27F, -0.2F, 0.06F), new Vector3f(0.12F, 0.55F, -0.83F).normalize(), 0.32F, 0.08F, 0.3F, null, 1.0F)
                    : pole
                    ? new BodyPose(new Vector3f(0.22F, -0.25F, 0.15F), new Vector3f(-0.1F, 0.3F, 0.95F).normalize(), 0.35F, 0.05F, 0.35F,
                            new Vector3f(0.05F, -0.45F, -0.1F), 1.0F)
                    : new BodyPose(new Vector3f(0.24F, -0.16F, 0.12F), new Vector3f(0.1F, 0.93F, -0.35F).normalize(), 0.28F, 0.06F, 0.25F, null, 1.0F);
            case DEFENSIVE -> heavy
                    ? new BodyPose(new Vector3f(0.12F, -0.5F, 0.34F), new Vector3f(-0.55F, 0.62F, 0.55F).normalize(), -0.1F, 0.0F, 0.35F,
                            new Vector3f(-0.12F, -0.32F, 0.4F), 1.0F)
                    : pole
                    ? new BodyPose(new Vector3f(0.14F, -0.62F, 0.22F), new Vector3f(-0.05F, 0.22F, 0.97F).normalize(), -0.05F, 0.02F, 0.4F,
                            new Vector3f(-0.02F, -0.7F, -0.12F), 1.0F)
                    : new BodyPose(new Vector3f(0.08F, -0.56F, 0.36F), new Vector3f(-0.1F, 0.42F, 0.9F).normalize(), -0.1F, 0.04F, 0.38F, null, 1.0F);
        };
    }

    /** The stance pose with a small breathing motion, faded in from the stance just left; null for neutral. */
    @Nullable
    private static BodyPose stancePose(LivingEntity entity, long now) {
        WeaponCombatProfile profile = net.realisticdismemberment.combat.weapons.WeaponProfileRegistry.of(entity.getMainHandItem());
        if (profile == null) {
            return null;
        }
        BodyPose to = stanceShape(ClientGuard.stance(entity), profile);
        BodyPose from = stanceShape(ClientGuard.previousStance(entity), profile);
        float t = ClientGuard.stanceProgress(entity);
        if (to == null && from == null) {
            return null;
        }
        BodyPose pose;
        if (to == null) {
            pose = from.withBlend(1.0F - t);
        } else if (from == null || t >= 1.0F) {
            pose = to.withBlend(from == null ? t : 1.0F);
        } else {
            pose = mix(from, to, t);
        }
        // breathing: the weapon rises and falls a little (entities out of step with each other)
        float breath = Mth.sin((now + entity.getId() * 337L) / 520.0F) * 0.012F;
        // on the move the stance loosens: no wide stance of the legs while walking, and when sprinting the arms swing
        // freely (the weapon is carried, not held on guard)
        float moving = moving(entity);
        float blend = pose.blend() * (entity.isSprinting() ? 0.15F : 1.0F - 0.35F * moving);
        return new BodyPose(new Vector3f(pose.grip()).add(0.0F, breath, 0.0F), pose.blade(), pose.twist() * (1.0F - 0.5F * moving), pose.lean(),
                pose.lunge() * (1.0F - moving), pose.offTarget(), blend);
    }

    /** How much the entity is walking (0 standing .. 1 walking briskly), from its walk animation. */
    private static float moving(LivingEntity entity) {
        return Mth.clamp(entity.walkAnimation.speed() * 2.2F, 0.0F, 1.0F);
    }

    /**
     * Pose {@code a} turned into {@code p} by {@code t}: hand and blade (round the body), body values; the result's blend
     * (weight over the vanilla pose) grows from {@code a}'s to 1.
     */
    private static BodyPose mix(BodyPose a, BodyPose p, float t) {
        Vector3f off = null;
        if (a.offTarget() != null || p.offTarget() != null) {
            Vector3f ao = a.offTarget() != null ? a.offTarget() : hangingOff(a);
            Vector3f po = p.offTarget() != null ? p.offTarget() : hangingOff(p);
            off = lerp(ao, po, t);
        }
        return new BodyPose(lerp(a.grip(), p.grip(), t), lerpDir(a.blade(), p.blade(), t), Mth.lerp(t, a.twist(), p.twist()),
                Mth.lerp(t, a.lean(), p.lean()), Mth.lerp(t, a.lunge(), p.lunge()), off, a.blend() + (1.0F - a.blend()) * t);
    }

    /** Where a free off hand hangs (body frame), on the side opposite the weapon hand of the pose. */
    private static Vector3f hangingOff(BodyPose pose) {
        return new Vector3f(pose.grip().x >= 0.0F ? -0.33F : 0.33F, -1.05F, 0.05F);
    }

    // ------------------------------------------------------------------ inverse kinematics

    /** Euler angles (x, y, z) of a ModelPart rotation (R = Rz·Ry·Rx) that maps s1→e1 and s2→e2 (unit, orthogonal pairs). */
    private static Vector3f eulerFrom(Vector3f s1, Vector3f s2, Vector3f e1, Vector3f e2) {
        Matrix3f source = new Matrix3f(s1, s2, new Vector3f(s1).cross(s2));
        Matrix3f target = new Matrix3f(e1, e2, new Vector3f(e1).cross(e2));
        Matrix3f r = target.mul(source.transpose(new Matrix3f()), new Matrix3f());
        float y = (float) Math.asin(Mth.clamp(-r.m02, -1.0F, 1.0F));
        float x = (float) Math.atan2(r.m12, r.m22);
        float z = (float) Math.atan2(r.m01, r.m00);
        return new Vector3f(x, y, z);
    }

    private static Vector3f perpendicular(Vector3f v, Vector3f to, Vector3f fallback) {
        Vector3f p = new Vector3f(v).sub(new Vector3f(to).mul(v.dot(to)));
        if (p.lengthSquared() < 1.0E-6F) {
            p = new Vector3f(fallback).sub(new Vector3f(to).mul(fallback.dot(to)));
        }
        return p.normalize();
    }

    /**
     * Rotation of a right weapon arm (model space) whose fist reaches from {@code shoulder} towards {@code grip} and whose
     * held item points along {@code blade}. The item keeps its fixed angle to the arm, so the arm is turned in the plane
     * of the reach and the blade until that angle is met: the blade direction is exact, the reach as close as possible.
     */
    private static Vector3f solveWeaponArm(Vector3f shoulder, Vector3f grip, Vector3f blade) {
        Vector3f reach = new Vector3f(grip).sub(shoulder);
        reach = reach.lengthSquared() < 1.0E-6F ? new Vector3f(ARM_DOWN) : reach.normalize();
        Vector3f d = new Vector3f(blade).normalize();
        Vector3f p = perpendicular(reach, d, ARM_DOWN);
        Vector3f arm = new Vector3f(d).mul(Mth.cos(geo.wristAngle())).add(p.mul(Mth.sin(geo.wristAngle()))).normalize();
        Vector3f e2 = perpendicular(d, arm, new Vector3f(0.0F, 0.0F, -1.0F));
        Vector3f s2 = perpendicular(geo.axis(), ARM_DOWN, new Vector3f(0.0F, 0.0F, -1.0F));
        return eulerFrom(ARM_DOWN, s2, arm, e2);
    }

    /** Rotation of an arm pointing from {@code shoulder} at {@code target}, palm side turned towards {@code facing}. */
    private static Vector3f solveFreeArm(Vector3f shoulder, Vector3f target, Vector3f facing) {
        Vector3f a = new Vector3f(target).sub(shoulder);
        a = a.lengthSquared() < 1.0E-6F ? new Vector3f(ARM_DOWN) : a.normalize();
        Vector3f e2 = perpendicular(facing, a, new Vector3f(0.0F, 0.0F, -1.0F));
        return eulerFrom(ARM_DOWN, new Vector3f(0.0F, 0.0F, -1.0F), a, e2);
    }

    /** Shoulder to grip of a model arm held out (about 10 pixels), blocks. */
    private static final float ARM_REACH = 0.62F;

    private static Vector3f mirror(Vector3f v) {
        return new Vector3f(-v.x, v.y, v.z);
    }

    /** Model scale of an entity relative to the world (players are drawn at 15/16). */
    private static float modelScale(LivingEntity entity) {
        return entity.getScale() * (entity instanceof Player ? 0.9375F : 1.0F);
    }

    /** A body-frame point (relative to the eye) in model space. */
    private static Vector3f toModel(Vector3f body, float eyeHeight, float k) {
        return new Vector3f(-body.x / k, 1.501F - (body.y + eyeHeight) / k, -body.z / k);
    }

    private static Vector3f dirToModel(Vector3f body) {
        return new Vector3f(-body.x, -body.y, -body.z);
    }

    /** The parts of a model the animation moves. */
    private record Rig(ModelPart body, @Nullable ModelPart head, ModelPart mainArm, ModelPart offArm, @Nullable ModelPart mainLeg,
                       @Nullable ModelPart offLeg, boolean right, boolean fullBody) {}

    @Nullable
    private static Rig rig(LivingEntity entity, EntityModel<?> model) {
        boolean right = entity.getMainArm() == HumanoidArm.RIGHT;
        if (model instanceof HumanoidModel<?> h) {
            return new Rig(h.body, h.head, right ? h.rightArm : h.leftArm, right ? h.leftArm : h.rightArm,
                    right ? h.rightLeg : h.leftLeg, right ? h.leftLeg : h.rightLeg, right, true);
        }
        if (model instanceof HierarchicalModel<?> hierarchical) {
            ModelPart root = hierarchical.root();
            if (root.hasChild("arms") && root.hasChild("right_arm") && root.hasChild("left_arm") && root.hasChild("body")) {
                // illagers: their crossed arms are replaced by the two arms that hold weapons
                root.getChild("arms").visible = false;
                ModelPart r = root.getChild("right_arm");
                ModelPart l = root.getChild("left_arm");
                r.visible = true;
                l.visible = true;
                return new Rig(root.getChild("body"), null, right ? r : l, right ? l : r, null, null, right, false);
            }
        }
        return null;
    }

    /** Solved arm angles and shoulder positions of a pose (model space). */
    private record Solution(Vector3f mainShoulder, Vector3f mainRot, Vector3f offShoulder, @Nullable Vector3f offRot, float twist, float drop) {}

    private static Solution solve(BodyPose pose, boolean right, float eyeHeight, float k, float baseTwist, float armY) {
        float twist = baseTwist + pose.twist();
        float drop = pose.lunge() > 0.0F ? 1.6F * pose.lunge() : -0.4F * pose.lunge();
        float side = right ? 1.0F : -1.0F;
        // shoulders turn with the torso (vanilla's attack animation places the arms the same way)
        Vector3f mainShoulder = new Vector3f(-side * Mth.cos(twist) * 5.0F, armY + drop, side * Mth.sin(twist) * 5.0F).div(16.0F);
        Vector3f offShoulder = new Vector3f(side * Mth.cos(twist) * 5.0F, armY + drop, -side * Mth.sin(twist) * 5.0F).div(16.0F);
        Vector3f grip = toModel(pose.grip(), eyeHeight, k);
        Vector3f blade = dirToModel(pose.blade());
        // the shoulder reaches towards the hand (or draws back) when the hand is farther (nearer) than the arm is long:
        // without an elbow this is what makes a thrust or a drawn-back blade visible
        Vector3f reach = new Vector3f(grip).sub(mainShoulder);
        float mismatch = reach.length() - ARM_REACH;
        if (reach.lengthSquared() > 1.0E-6F) {
            mainShoulder.add(reach.normalize().mul(Mth.clamp(mismatch * 0.6F, -0.16F, 0.2F) * pose.blend()));
        }
        Vector3f mainRot;
        if (right) {
            mainRot = solveWeaponArm(mainShoulder, grip, blade);
        } else {
            Vector3f r = solveWeaponArm(mirror(mainShoulder), mirror(grip), mirror(blade));
            mainRot = new Vector3f(r.x, -r.y, -r.z);
        }
        Vector3f offRot = null;
        if (pose.offTarget() != null) {
            Vector3f target = toModel(pose.offTarget(), eyeHeight, k);
            Vector3f inward = new Vector3f(-offShoulder.x, 0.0F, -0.5F);
            offRot = solveFreeArm(offShoulder, target, inward);
        }
        return new Solution(mainShoulder, mainRot, offShoulder, offRot, twist, drop);
    }

    private static float lerpAngle(float t, float from, float to) {
        return from + Mth.wrapDegrees((to - from) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD * t;
    }

    private static void setArm(ModelPart arm, Vector3f shoulder, Vector3f rot, float b) {
        arm.x = Mth.lerp(b, arm.x, shoulder.x * 16.0F);
        arm.y = Mth.lerp(b, arm.y, shoulder.y * 16.0F);
        arm.z = Mth.lerp(b, arm.z, shoulder.z * 16.0F);
        arm.xRot = lerpAngle(b, arm.xRot, rot.x);
        arm.yRot = lerpAngle(b, arm.yRot, rot.y);
        arm.zRot = lerpAngle(b, arm.zRot, rot.z);
    }

    // ------------------------------------------------------------------ third person

    /** The vanilla rest pose (arm hanging, item in the fist) in the body frame: what a blend starts from and returns to. */
    private static BodyPose restPose(boolean right, float eyeHeight, float k) {
        Vector3f shoulder = new Vector3f(right ? -5.0F : 5.0F, 2.0F, 0.0F).div(16.0F);
        Vector3f gripModel = new Vector3f(right ? geo.grip() : mirror(geo.grip())).add(shoulder);
        Vector3f bladeModel = right ? new Vector3f(geo.axis()) : mirror(geo.axis());
        Vector3f grip = new Vector3f(-gripModel.x * k, (1.501F - gripModel.y) * k - eyeHeight, -gripModel.z * k);
        Vector3f blade = new Vector3f(-bladeModel.x, -bladeModel.y, -bladeModel.z);
        return new BodyPose(grip, blade, 0.0F, 0.0F, 0.0F, null, 1.0F);
    }

    /**
     * The full pose of an entity now, in pose space over the vanilla rest pose: vanilla → stance (by the stance's
     * blend) → action (swing or guard, by its blend). Its blend is the weight over the vanilla model; null when 0.
     */
    @Nullable
    private static BodyPose composedPose(LivingEntity entity, float partialTick, Basis basis, boolean right, float k) {
        long now = AnimClock.now();
        BodyPose base = restPose(right, entity.getEyeHeight(), k).withBlend(0.0F);
        BodyPose stance = stancePose(entity, now);
        if (stance != null) {
            base = mix(base, stance, stance.blend());
        }
        BodyPose action = actionPose(entity, partialTick, basis);
        BodyPose pose = action == null ? base : mix(base, action, action.blend());
        return pose.blend() < 0.002F ? null : pose;
    }

    /** Visual checks: the third-person pose of an entity now (blend, grip, blade in the body frame, arm angles). */
    public static String debugPose(LivingEntity entity, float partialTick) {
        useItem(entity);
        float bodyYaw = Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot);
        boolean right = entity.getMainArm() == HumanoidArm.RIGHT;
        float k = modelScale(entity);
        BodyPose pose = composedPose(entity, partialTick, Basis.yaw(bodyYaw), right, k);
        if (pose == null) {
            return "none";
        }
        BodyPose raw = pose;
        Solution s = solve(pose, right, entity.getEyeHeight(), k, 0.0F, 2.0F);
        Vector3f drawn = new Quaternionf().rotationZYX(s.mainRot().z, s.mainRot().y, s.mainRot().x).transform(new Vector3f(geo.axis()));
        return String.format("blend %.2f blade %s wanted(model) %s drawn(model) %s arm %s", raw.blend(), pose.blade(),
                dirToModel(pose.blade()), drawn, s.mainRot());
    }

    /** A model whose pose another mod sets while rendering: our pose is applied when that animation ends. */
    private record Deferred(LivingEntity entity, EntityModel<?> model, float partialTick) {}
    @Nullable
    private static Deferred deferred;

    /**
     * Entity Model Features (Fresh Animations and other model packs) finished animating {@code entity}'s model: apply
     * the combat pose on top of it, or the pack's animation would hide every block, parry and blow.
     */
    public static void afterExternalAnimation(Object entity) {
        Deferred d = deferred;
        if (d != null && d.entity() == entity) {
            apply(d.entity(), d.model(), d.partialTick());
        }
    }

    /** The entity's render ended: forget a deferred pose. */
    public static void endRender(LivingEntity entity) {
        if (deferred != null && deferred.entity() == entity) {
            deferred = null;
        }
    }

    /** Third person: called after {@code setupAnim}, before the model is drawn. */
    public static void applyThirdPerson(LivingEntity entity, EntityModel<?> model, float partialTick) {
        if (net.realisticdismemberment.client.render.LivingBodyRenderer.isExternallyAnimated(model)) {
            deferred = new Deferred(entity, model, partialTick);
            return;
        }
        apply(entity, model, partialTick);
    }

    private static void apply(LivingEntity entity, EntityModel<?> model, float partialTick) {
        if (!(entity instanceof Player) && ClientAttackController.anim(entity) == null && !ClientGuard.isBlocking(entity)
                && ClientGuard.impact(entity) == null && ClientGuard.stance(entity) == net.realisticdismemberment.combat.guard.Stance.NEUTRAL
                && ClientGuard.previousStance(entity) == net.realisticdismemberment.combat.guard.Stance.NEUTRAL) {
            return;
        }
        var mode = net.realisticdismemberment.config.ClientConfig.ANIMATION_MODE.get();
        if (mode == net.realisticdismemberment.config.ClientConfig.AnimationMode.OFF) {
            return;
        }
        if (entity.isSleeping() || entity.isPassenger() || entity.isFallFlying() || entity.isSwimming() || entity.isAutoSpinAttack()) {
            return;
        }
        Rig rig = rig(entity, model);
        if (rig == null) {
            return;
        }
        useItem(entity);
        float bodyYaw = Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot);
        float k = modelScale(entity);
        BodyPose pose = composedPose(entity, partialTick, Basis.yaw(bodyYaw), rig.right(), k);
        if (pose == null) {
            return;
        }
        float b = pose.blend();
        if (mode != net.realisticdismemberment.config.ClientConfig.AnimationMode.FULL) {
            // arms only: the torso and legs belong to whatever else animates the model, so the shoulders stay put too
            pose = new BodyPose(pose.grip(), pose.blade(), 0.0F, 0.0F, 0.0F, pose.offTarget(), pose.blend());
        }
        float baseTwist = rig.fullBody() ? rig.body().yRot : 0.0F;
        Solution s = solve(pose, rig.right(), entity.getEyeHeight(), k, baseTwist, rig.mainArm().y);
        float armWeight = Math.min(1.0F, b * 3.0F);
        if (rig.fullBody() && mode == net.realisticdismemberment.config.ClientConfig.AnimationMode.FULL) {
            rig.body().yRot = s.twist();
            rig.body().xRot += pose.lean();
            rig.body().y += s.drop();
            if (rig.head() != null) {
                rig.head().y += s.drop();
            }
            if (rig.mainLeg() != null && rig.offLeg() != null) {
                // step into the blow: the weapon-side leg forward, the other back; weight back during the wind-up
                // the step is less pronounced while walking: the legs are already moving
                float lunge = pose.lunge() * (1.0F - 0.6F * moving(entity));
                rig.mainLeg().xRot += lunge > 0.0F ? -0.62F * lunge : 0.25F * lunge;
                rig.offLeg().xRot += lunge > 0.0F ? 0.4F * lunge : -0.2F * lunge;
                rig.mainLeg().y += s.drop() * 0.15F;
                rig.offLeg().y += s.drop() * 0.15F;
            }
        }
        setArm(rig.mainArm(), s.mainShoulder(), s.mainRot(), armWeight);
        ModelPart off = rig.offArm();
        if (s.offRot() != null) {
            setArm(off, s.offShoulder(), s.offRot(), armWeight);
        } else {
            // the free arm balances the blow: swung opposite to the twist and a little out
            float side = rig.right() ? 1.0F : -1.0F;
            off.x = Mth.lerp(b, off.x, s.offShoulder().x * 16.0F);
            off.z = Mth.lerp(b, off.z, s.offShoulder().z * 16.0F);
            off.y += s.drop();
            off.xRot = Mth.lerp(b, off.xRot, -0.25F - 0.6F * Math.abs(pose.twist()) - 0.3F * Math.max(pose.lunge(), 0.0F));
            off.yRot = Mth.lerp(b, off.yRot, -side * 0.3F * pose.twist());
            off.zRot = Mth.lerp(b, off.zRot, side * (0.25F + 0.35F * Math.abs(pose.twist())));
        }
        if (model instanceof PlayerModel<?> player) {
            player.jacket.copyFrom(player.body);
            player.rightSleeve.copyFrom(player.rightArm);
            player.leftSleeve.copyFrom(player.leftArm);
            player.rightPants.copyFrom(player.rightLeg);
            player.leftPants.copyFrom(player.leftLeg);
            player.hat.copyFrom(player.head);
        } else if (model instanceof HumanoidModel<?> humanoid) {
            humanoid.hat.copyFrom(humanoid.head);
        }
    }

    // ------------------------------------------------------------------ first person

    /** Rest pose of the first-person arm, matching the vanilla first-person sword closely so the switch is not seen. */
    private static final BodyPose FP_REST = new BodyPose(new Vector3f(0.34F, -0.5F, 0.42F), new Vector3f(-0.22F, 0.55F, 0.8F).normalize(),
            0.0F, 0.0F, 0.0F, null, 1.0F);
    /**
     * First person draws a reduced copy of the body (a "view model", as first-person games do: a real-size sword a few
     * centimetres from the eye would fill the screen), with its eye at this point in front of the camera.
     */
    private static final Vector3f FP_ANCHOR = new Vector3f(0.07F, -0.05F, -0.3F);
    private static final float FP_SCALE = 0.5F;

    private static Vector3f lerp(Vector3f a, Vector3f b, float t) {
        return new Vector3f(a).lerp(b, t);
    }

    /**
     * Direction between two directions, interpolated round the body (angle round the vertical and height separately),
     * so a blade drawn from the front to behind passes by the side instead of through the body.
     */
    private static Vector3f lerpDir(Vector3f a, Vector3f b, float t) {
        float az0 = (float) Math.atan2(a.x, a.z);
        float az1 = (float) Math.atan2(b.x, b.z);
        float el0 = (float) Math.asin(Mth.clamp(a.y / Math.max(1.0E-4F, a.length()), -1.0F, 1.0F));
        float el1 = (float) Math.asin(Mth.clamp(b.y / Math.max(1.0E-4F, b.length()), -1.0F, 1.0F));
        float az = az0 + Mth.wrapDegrees((az1 - az0) * Mth.RAD_TO_DEG) * Mth.DEG_TO_RAD * t;
        float el = Mth.lerp(t, el0, el1);
        return new Vector3f(Mth.sin(az) * Mth.cos(el), Mth.sin(el), Mth.cos(az) * Mth.cos(el));
    }

    /**
     * First person sees only a cone in front of the eye, while a real swing goes round the body. As first-person views
     * of melee games do, the pose is drawn compressed towards the view: the blade's angle round the body and its
     * height are reduced and the hand is kept in front, so a swing crosses the screen in its true direction.
     */
    private static BodyPose firstPersonGuard(BodyPose target) {
        Vector3f grip = new Vector3f(target.grip()).add(0.06F, 0.06F, 0.1F);
        Vector3f blade = new Vector3f(target.blade()).add(-0.25F, -0.1F, -0.1F).normalize();
        Vector3f off = target.offTarget() == null ? null : new Vector3f(target.offTarget()).add(0.0F, -0.05F, 0.1F);
        return new BodyPose(grip, blade, target.twist() * 0.3F, 0.0F, 0.0F, off, 1.0F);
    }

    private static BodyPose firstPersonPose(BodyPose target) {
        Vector3f blade = target.blade();
        float horizontal = (float) Math.sqrt(blade.x * blade.x + blade.z * blade.z);
        float azimuth = (float) Math.atan2(blade.x, blade.z) * 0.5F;
        float elevation = (float) Math.atan2(blade.y, horizontal) * 0.85F;
        Vector3f fpBlade = new Vector3f(Mth.sin(azimuth) * Mth.cos(elevation), Mth.sin(elevation), Mth.cos(azimuth) * Mth.cos(elevation));
        Vector3f g = target.grip();
        Vector3f fpGrip = new Vector3f(g.x * 0.5F + 0.08F, Mth.clamp(g.y, -0.62F, 0.1F) * 0.9F, Math.max(g.z, 0.3F) + 0.12F);
        Vector3f off = target.offTarget() == null ? null
                : new Vector3f(target.offTarget().x * 0.6F, target.offTarget().y * 0.9F, Math.max(target.offTarget().z, 0.3F) + 0.12F);
        return new BodyPose(fpGrip, fpBlade, target.twist() * 0.35F, 0.0F, 0.0F, off, 1.0F);
    }

    /** The first-person pose: rest → stance → action, each turned into the first-person view; null for vanilla. */
    @Nullable
    private static BodyPose firstPersonComposed(LivingEntity player, float partial, Basis basis) {
        BodyPose pose = FP_REST.withBlend(0.0F);
        BodyPose stance = stancePose(player, AnimClock.now());
        if (stance != null) {
            pose = mix(pose, firstPersonGuard(stance), stance.blend());
        }
        BodyPose action = actionPose(player, partial, basis);
        if (action != null) {
            BodyPose fp = swinging(player, partial, basis) ? firstPersonPose(action) : firstPersonGuard(action);
            pose = mix(pose, fp, action.blend());
        }
        return pose.blend() < 0.002F ? null : pose;
    }

    /** First person: the real arm (and off arm when it holds the weapon) with the held item, drawn by the same IK. */
    public static void renderFirstPerson(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.player instanceof AbstractClientPlayer player)) {
            return;
        }
        float partial = event.getPartialTick();
        useItem(player);
        Basis basis = Basis.view(player.getViewYRot(partial), player.getViewXRot(partial));
        if (net.realisticdismemberment.config.ClientConfig.ANIMATION_MODE.get() == net.realisticdismemberment.config.ClientConfig.AnimationMode.OFF) {
            return;
        }
        BodyPose pose = firstPersonComposed(player, partial, basis);
        if (pose == null) {
            return;
        }
        event.setCanceled(true); // both hands: ours draws the arms itself
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        float k = modelScale(player);
        float eye = player.getEyeHeight();
        Solution s = solve(pose, right, eye, k, 0.0F, 2.0F);
        PlayerRenderer renderer = (PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(player);
        PlayerModel<AbstractClientPlayer> model = renderer.getModel();
        ModelPart mainArm = right ? model.rightArm : model.leftArm;
        ModelPart mainSleeve = right ? model.rightSleeve : model.leftSleeve;
        ModelPart offArm = right ? model.leftArm : model.rightArm;
        ModelPart offSleeve = right ? model.leftSleeve : model.rightSleeve;
        var mainPose = mainArm.storePose();
        var offPose = offArm.storePose();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource buffers = event.getMultiBufferSource();
        int light = event.getPackedLight();
        ps.pushPose();
        // place the model as the entity renderer does, with the eye at the camera
        ps.translate(FP_ANCHOR.x, FP_ANCHOR.y - eye * FP_SCALE, FP_ANCHOR.z);
        ps.scale(k * FP_SCALE, k * FP_SCALE, k * FP_SCALE);
        ps.scale(-1.0F, -1.0F, 1.0F);
        ps.translate(0.0F, -1.501F, 0.0F);
        var skin = player.getSkin().texture();
        setArm(mainArm, s.mainShoulder(), s.mainRot(), 1.0F);
        mainSleeve.copyFrom(mainArm);
        mainArm.render(ps, buffers.getBuffer(RenderType.entitySolid(skin)), light, OverlayTexture.NO_OVERLAY);
        if (mainSleeve.visible) {
            mainSleeve.render(ps, buffers.getBuffer(RenderType.entityTranslucent(skin)), light, OverlayTexture.NO_OVERLAY);
        }
        if (s.offRot() != null) {
            setArm(offArm, s.offShoulder(), s.offRot(), 1.0F);
            offSleeve.copyFrom(offArm);
            offArm.render(ps, buffers.getBuffer(RenderType.entitySolid(skin)), light, OverlayTexture.NO_OVERLAY);
            if (offSleeve.visible) {
                offSleeve.render(ps, buffers.getBuffer(RenderType.entityTranslucent(skin)), light, OverlayTexture.NO_OVERLAY);
            }
        }
        // the held item exactly as the third-person item layer places it
        ps.pushPose();
        mainArm.translateAndRotate(ps);
        ps.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-90.0F));
        ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180.0F));
        ps.translate((right ? 1.0F : -1.0F) / 16.0F, 0.125F, -0.625F);
        mc.getEntityRenderDispatcher().getItemInHandRenderer().renderItem(player, player.getMainHandItem(),
                right ? ItemDisplayContext.THIRD_PERSON_RIGHT_HAND : ItemDisplayContext.THIRD_PERSON_LEFT_HAND, !right, ps, buffers, light);
        ps.popPose();
        // the blade's trail, in the same model space
        ClientAttackController.Anim anim = ClientAttackController.anim(player);
        if (anim != null) {
            drawTrail(ps, buffers, player, anim, partial, basis, right, eye, k, 0.0F, true);
        }
        ps.popPose();
        mainArm.loadPose(mainPose);
        offArm.loadPose(offPose);
        mainSleeve.copyFrom(mainArm);
        offSleeve.copyFrom(offArm);
    }

    // ------------------------------------------------------------------ blade trail

    /** Third person: the trail of a swinging player's blade, drawn at the end of the entity's render (entity origin). */
    public static void renderTrail(LivingEntity entity, float partialTick, PoseStack poseStack, MultiBufferSource buffers) {
        LivingEntity player = entity;
        Minecraft mc = Minecraft.getInstance();
        if (player == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) {
            return; // drawn with the first-person arm
        }
        ClientAttackController.Anim anim = ClientAttackController.anim(player);
        if (anim == null || anim.release < 0) {
            return;
        }
        useItem(player);
        float bodyYaw = Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot);
        float k = modelScale(player);
        poseStack.pushPose();
        poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180.0F - bodyYaw));
        poseStack.scale(k, k, k);
        poseStack.scale(-1.0F, -1.0F, 1.0F);
        poseStack.translate(0.0F, -1.501F, 0.0F);
        drawTrail(poseStack, buffers, player, anim, partialTick, Basis.yaw(bodyYaw), player.getMainArm() == HumanoidArm.RIGHT,
                player.getEyeHeight(), k, 0.0F, false);
        poseStack.popPose();
    }

    /**
     * A fading ribbon over the blade's last ~110 ms (only while it moves fast: release, active phase, the start of the
     * follow-through). Samples are the drawn blade at earlier moments, solved with the same IK; pose stack in model space.
     */
    private static void drawTrail(PoseStack ps, MultiBufferSource buffers, LivingEntity entity, ClientAttackController.Anim anim, float partial,
                                  Basis basis, boolean right, float eye, float k, float baseTwist, boolean firstPerson) {
        if (anim.release < 0 || anim.recoilStart >= 0 || !net.realisticdismemberment.config.ClientConfig.WEAPON_TRAILS.get()) {
            return;
        }
        long now = AnimClock.now();
        long start = anim.release;
        long end = anim.release + ClientAttackController.RELEASE_MS + anim.activeMs + Math.round(0.5F * anim.activeMs);
        if (now < start || now > end + 120) {
            return;
        }
        int samples = 9;
        long step = 14;
        Vector3f[] inner = new Vector3f[samples];
        Vector3f[] outer = new Vector3f[samples];
        int n = 0;
        for (int i = 0; i < samples; i++) {
            long t = Math.min(now, end) - i * step;
            if (t < start) {
                break;
            }
            BodyPose p = swingPose(entity, anim, t, partial, basis);
            if (p == null) {
                break;
            }
            if (firstPerson) {
                p = firstPersonPose(p);
            }
            Solution s = solve(p.withBlend(1.0F), right, eye, k, baseTwist, 2.0F);
            Quaternionf q = new Quaternionf().rotationZYX(s.mainRot().z, s.mainRot().y, s.mainRot().x);
            Vector3f grip = right ? new Vector3f(geo.grip()) : mirror(geo.grip());
            Vector3f tip = right ? new Vector3f(geo.tip()) : mirror(geo.tip());
            Vector3f g = q.transform(grip).add(s.mainShoulder());
            Vector3f tt = q.transform(tip).add(s.mainShoulder());
            inner[n] = new Vector3f(g).lerp(tt, firstPerson ? 0.62F : 0.45F);
            outer[n] = tt;
            n++;
        }
        if (n < 2) {
            return;
        }
        float fade = (now > end ? 1.0F - (now - end) / 120.0F : 1.0F) * (firstPerson ? 0.55F : 1.0F);
        VertexConsumer vc = buffers.getBuffer(RenderType.lightning());
        Matrix4f m = ps.last().pose();
        for (int i = 0; i < n - 1; i++) {
            float a0 = 0.42F * fade * (1.0F - i / (float) (n - 1));
            float a1 = 0.42F * fade * (1.0F - (i + 1) / (float) (n - 1));
            quad(vc, m, inner[i], outer[i], outer[i + 1], inner[i + 1], a0, a1);
        }
    }

    private static void quad(VertexConsumer vc, Matrix4f m, Vector3f a, Vector3f b, Vector3f c, Vector3f d, float alphaAB, float alphaCD) {
        float r = 0.92F;
        float g = 0.95F;
        float bl = 1.0F;
        // both windings: the ribbon is seen from either side
        vc.addVertex(m, a.x, a.y, a.z).setColor(r, g, bl, alphaAB);
        vc.addVertex(m, b.x, b.y, b.z).setColor(r, g, bl, alphaAB);
        vc.addVertex(m, c.x, c.y, c.z).setColor(r, g, bl, alphaCD);
        vc.addVertex(m, d.x, d.y, d.z).setColor(r, g, bl, alphaCD);
        vc.addVertex(m, d.x, d.y, d.z).setColor(r, g, bl, alphaCD);
        vc.addVertex(m, c.x, c.y, c.z).setColor(r, g, bl, alphaCD);
        vc.addVertex(m, b.x, b.y, b.z).setColor(r, g, bl, alphaAB);
        vc.addVertex(m, a.x, a.y, a.z).setColor(r, g, bl, alphaAB);
    }
}
