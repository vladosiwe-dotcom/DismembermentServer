package net.realisticdismemberment.client.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.direction.SwingTrajectory;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jetbrains.annotations.Nullable;

/**
 * Draws directional attacks along the same {@link SwingTrajectory} the server uses for collision: the wind-up raises
 * the weapon to the start of the chosen path (it follows the gesture while the mouse moves), the active phase moves
 * it along the path, the recovery returns it to rest. First person: the held item is drawn along the blade direction
 * instead of the vanilla hand pose. Third person: the right arm is turned so the held weapon points along the blade.
 */
public final class WeaponAnimationController {
    private static final float IDLE_PITCH = 35.0F;

    /** Blade state at a moment: direction (world), thrust offset (blocks) and how much the swing overrides the rest pose. */
    public record Pose(Vec3 blade, float thrust, float blend, ClientAttackController.Phase phase) {}

    private WeaponAnimationController() {}

    @Nullable
    public static Pose pose(LivingEntity entity, ClientAttackController.Anim anim, float partialTick) {
        long now = Util.getMillis();
        ClientAttackController.Phase phase = ClientAttackController.phase(anim, now);
        float t;
        float blend;
        float yaw = anim.yaw;
        float pitch = anim.pitch;
        switch (phase) {
            case WINDUP -> {
                t = 0.0F;
                blend = Mth.clamp((now - anim.windupStart) / 120.0F, 0.0F, 1.0F);
                if (entity == Minecraft.getInstance().player) {
                    // the wind-up follows the view (and the current gesture) until the release fixes the centre
                    yaw = entity.getViewYRot(partialTick);
                    pitch = entity.getViewXRot(partialTick);
                }
            }
            case RELEASE -> {
                t = 0.0F;
                blend = 1.0F;
            }
            case ACTIVE -> {
                t = (now - anim.release - ClientAttackController.RELEASE_MS) / (float) Math.max(1, anim.activeMs);
                blend = 1.0F;
            }
            case RECOVERY -> {
                t = 1.0F;
                float r = (now - anim.release - ClientAttackController.RELEASE_MS - anim.activeMs) / (float) Math.max(1, anim.recoveryMs);
                blend = 1.0F - SwingTrajectory.ease(r);
            }
            default -> {
                return null;
            }
        }
        AttackDirection direction = phase == ClientAttackController.Phase.WINDUP && entity == Minecraft.getInstance().player
                ? ClientAttackController.pendingDirection(anim.profile) : anim.direction;
        Vec3 centre = Vec3.directionFromRotation(pitch, yaw);
        SwingTrajectory trajectory = new SwingTrajectory(Vec3.ZERO, centre, direction, anim.profile);
        return new Pose(trajectory.bladeDirection(t), SwingTrajectory.thrust(direction, t), blend, phase);
    }

    /** World direction to the camera's space (x right, y up, z towards the viewer). */
    private static Vector3f toCamera(Vec3 world, float yawDeg, float pitchDeg) {
        Vector3f v = new Vector3f((float) world.x, (float) world.y, (float) world.z);
        new Quaternionf().rotateX(pitchDeg * Mth.DEG_TO_RAD).rotateY((yawDeg + 180.0F) * Mth.DEG_TO_RAD).transform(v);
        return v;
    }

    /** First person: the main-hand item drawn along the blade (swing) or across the view (guard) instead of the vanilla pose. */
    public static void renderFirstPerson(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND) {
            return;
        }
        ClientAttackController.Anim anim = ClientAttackController.anim(mc.player);
        Pose pose = anim == null ? null : pose(mc.player, anim, event.getPartialTick());
        if (pose == null || pose.blend() < 0.02F) {
            if (ClientGuard.isBlocking(mc.player)) {
                // guard: the blade held across the view, a little raised, edge towards the enemy
                event.setCanceled(true);
                drawBlade(event, mc, new Vector3f(-1.0F, 0.35F, -0.25F).normalize(), new Vector3f(0.28F, -0.32F, -0.62F));
            }
            return;
        }
        event.setCanceled(true);
        float yaw = mc.player.getViewYRot(event.getPartialTick());
        float pitch = mc.player.getViewXRot(event.getPartialTick());
        Vector3f swing = toCamera(pose.blade(), yaw, pitch);
        Vector3f idle = new Vector3f(0.0F, Mth.sin(IDLE_PITCH * Mth.DEG_TO_RAD), -Mth.cos(IDLE_PITCH * Mth.DEG_TO_RAD));
        Vector3f blade = new Vector3f(idle).lerp(swing, pose.blend()).normalize();
        // the hand: lower right of the view, moving with the blade like the server's hand point
        Vector3f hand = new Vector3f((float) SwingTrajectory.HAND_RIGHT * 2.2F, -(float) SwingTrajectory.HAND_DOWN * 1.9F, -0.75F)
                .add(new Vector3f(blade).mul(0.2F * pose.blend()))
                .add(0.0F, 0.0F, -pose.thrust() * pose.blend());
        drawBlade(event, mc, blade, hand);
    }

    private static void drawBlade(RenderHandEvent event, Minecraft mc, Vector3f blade, Vector3f hand) {
        ItemStack stack = event.getItemStack();
        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.translate(hand.x, hand.y, hand.z);
        poseStack.mulPose(spriteOrientation(blade));
        poseStack.scale(0.62F, 0.62F, 0.62F);
        poseStack.translate(0.38F, 0.38F, 0.0F);
        mc.getItemRenderer().renderStatic(mc.player, stack, ItemDisplayContext.NONE, false, poseStack, event.getMultiBufferSource(),
                mc.level, event.getPackedLight(), net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, mc.player.getId());
        poseStack.popPose();
    }

    /**
     * Rotation that lays the flat item sprite along the blade: the sprite's handle-to-tip diagonal onto the blade
     * direction, and the sprite's face turned as much as possible towards the camera (+z), so the weapon never shows
     * edge-on whatever the direction of the swing.
     */
    static Quaternionf spriteOrientation(Vector3f blade) {
        Vector3f x = new Vector3f(blade).normalize();
        Vector3f z = new Vector3f(0.0F, 0.0F, 1.0F).sub(new Vector3f(x).mul(x.z()));
        if (z.lengthSquared() < 1.0E-4F) {
            z.set(0.0F, 1.0F, 0.0F).sub(new Vector3f(x).mul(x.y()));
        }
        z.normalize();
        Vector3f y = new Vector3f(z).cross(x).normalize();
        // sprite basis: diagonal u, in-plane perpendicular v, normal n
        Vector3f u = new Vector3f(1.0F, 1.0F, 0.0F).normalize();
        Vector3f n = new Vector3f(0.0F, 0.0F, 1.0F);
        Vector3f v = new Vector3f(n).cross(u).normalize();
        org.joml.Matrix3f target = new org.joml.Matrix3f(x, y, z);
        org.joml.Matrix3f source = new org.joml.Matrix3f(u, v, n);
        org.joml.Matrix3f rotation = target.mul(source.transpose(new org.joml.Matrix3f()), new org.joml.Matrix3f());
        return new Quaternionf().setFromNormalized(rotation);
    }

    /** Third person: right arm aimed so that the held weapon points along the blade. Call after {@code setupAnim}. */
    public static void applyThirdPerson(LivingEntity entity, EntityModel<?> model, float partialTick) {
        if (ClientGuard.isBlocking(entity)) {
            guardPose(entity, model);
            return;
        }
        if (!(entity instanceof Player) || !(model instanceof HumanoidModel<?> humanoid)) {
            return;
        }
        ClientAttackController.Anim anim = ClientAttackController.anim(entity);
        if (anim == null) {
            return;
        }
        Pose pose = pose(entity, anim, partialTick);
        if (pose == null || pose.blend() < 0.02F) {
            return;
        }
        float bodyYaw = Mth.rotLerp(partialTick, entity.yBodyRotO, entity.yBodyRot) * Mth.DEG_TO_RAD;
        Vec3 forward = new Vec3(-Mth.sin(bodyYaw), 0.0, Mth.cos(bodyYaw));
        Vec3 right = new Vec3(-Mth.cos(bodyYaw), 0.0, -Mth.sin(bodyYaw));
        Vec3 d = pose.blade();
        double f = d.dot(forward);
        double r = d.dot(right);
        double u = d.y;
        // the arm reaches along the blade, so it sweeps the same path the blade does: an arm hanging down has
        // xRot 0, pointing forward -PI/2, pointing up -PI; the yaw turns it around the vertical
        float elevation = (float) Math.atan2(u, Math.sqrt(f * f + r * r));
        float azimuth = (float) Math.atan2(r, f);
        ModelPart arm = entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT ? humanoid.rightArm : humanoid.leftArm;
        float b = pose.blend();
        arm.xRot = Mth.lerp(b, arm.xRot, -Mth.HALF_PI - elevation);
        arm.yRot = Mth.lerp(b, arm.yRot, azimuth);
        arm.zRot = Mth.lerp(b, arm.zRot, 0.0F);
        if (pose.thrust() != 0.0F) {
            arm.z += -pose.thrust() * 6.0F * b;
        }
        // the whole body follows the swing: the torso turns into it, the head keeps looking at the target
        float twist = Mth.clamp(azimuth, -1.2F, 1.2F) * 0.35F * b;
        humanoid.body.yRot += twist;
        humanoid.head.yRot -= twist * 0.5F;
        humanoid.hat.yRot = humanoid.head.yRot;
        float lean = Mth.clamp(-elevation, -0.8F, 0.8F) * 0.12F * b;
        humanoid.body.xRot += lean;
    }

    /**
     * Guard: the weapon arm raised across the body, blade forward and up, the other arm bracing it. Players and
     * humanoid mobs (zombies, skeletons, piglins), and illagers (their crossed arms replaced by the two attack arms).
     */
    private static void guardPose(LivingEntity entity, EntityModel<?> model) {
        boolean rightHanded = entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT;
        float side = rightHanded ? 1.0F : -1.0F;
        ModelPart main = null;
        ModelPart off = null;
        if (model instanceof HumanoidModel<?> humanoid) {
            main = rightHanded ? humanoid.rightArm : humanoid.leftArm;
            off = rightHanded ? humanoid.leftArm : humanoid.rightArm;
        } else if (model instanceof net.minecraft.client.model.HierarchicalModel<?> hierarchical) {
            ModelPart root = hierarchical.root();
            if (root.hasChild("arms") && root.hasChild("right_arm") && root.hasChild("left_arm")) {
                root.getChild("arms").visible = false;
                ModelPart right = root.getChild("right_arm");
                ModelPart left = root.getChild("left_arm");
                right.visible = true;
                left.visible = true;
                main = rightHanded ? right : left;
                off = rightHanded ? left : right;
            }
        }
        if (main == null) {
            return;
        }
        main.xRot = -1.35F;
        main.yRot = -0.55F * side;
        main.zRot = 0.0F;
        off.xRot = -1.05F;
        off.yRot = 0.6F * side;
        off.zRot = 0.0F;
    }
}
