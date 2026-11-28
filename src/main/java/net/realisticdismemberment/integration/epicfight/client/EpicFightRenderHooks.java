package net.realisticdismemberment.integration.epicfight.client;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.bodypart.PartCondition;
import net.realisticdismemberment.client.render.LivingBodyRenderer;
import net.realisticdismemberment.config.ClientConfig;
import net.realisticdismemberment.core.BodyStates;
import yesman.epicfight.api.client.event.EpicFightClientEventHooks;
import yesman.epicfight.api.client.event.types.render.PrepareModelEvent;
import yesman.epicfight.api.client.model.MeshPart;
import yesman.epicfight.api.client.model.SkinnedMesh;
import yesman.epicfight.api.model.Armature;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import yesman.epicfight.client.mesh.HumanoidMesh;

/**
 * Epic Fight replaces vanilla entity rendering with skinned meshes. Before each mesh is drawn, Epic Fight posts
 * {@link PrepareModelEvent}; this hook hides the mesh parts of severed limbs and draws wound overlays with the
 * same armature pose. Meshes are shared between entities, so every part this hook hid is restored on the next
 * event before the new entity's state is applied.
 */
public final class EpicFightRenderHooks {
    private static final Map<SkinnedMesh, List<MeshPart>> HIDDEN_BY_US = new IdentityHashMap<>();

    private EpicFightRenderHooks() {}

    public static void init() {
        EpicFightClientEventHooks.Render.PREPARE_MODEL_TO_RENDER.registerEvent(EpicFightRenderHooks::onPrepareModel);
    }

    private static void onPrepareModel(PrepareModelEvent event) {
        SkinnedMesh mesh = event.getMesh();
        List<MeshPart> previouslyHidden = HIDDEN_BY_US.remove(mesh);
        if (previouslyHidden != null) {
            previouslyHidden.forEach(part -> part.setHidden(false));
        }
        if (!(mesh instanceof HumanoidMesh humanoid) || !(event.getEntityPatch().getOriginal() instanceof LivingEntity entity)) {
            return;
        }
        BodyState state = BodyStates.peek(entity);
        if (state == null || state.isPristine() || !ClientConfig.SPEC.isLoaded()) {
            return;
        }
        if (ClientConfig.INJURY_ANIMATIONS.get() && entity.deathTime == 0) {
            applyPosture(event, entity, state);
        }
        if (ClientConfig.WOUND_OVERLAYS.get()) {
            drawWounds(event, humanoid, state);
        }
        if (ClientConfig.HIDE_SEVERED_PARTS.get()) {
            hideAndCap(event, mesh, humanoid, entity, state);
        }
        float separation = net.realisticdismemberment.client.fx.DecapitationAnimations.progress(entity, event.getPartialTicks());
        if (separation >= 0.0F) {
            tiltHead(event, entity, separation);
        }
        if (state.totalStuck() > 0) {
            drawStuckArrows(event, entity, state);
        }
    }

    /** Armature segment (from joint, to joint) carrying each body part, with the part's half thickness in blocks. */
    private record Segment(String from, String to, float radius) {}

    private static Segment segment(BodyPart part) {
        return switch (part) {
            case HEAD -> new Segment("Head", null, 0.25F);
            case TORSO -> new Segment("Torso", "Head", 0.16F);
            case RIGHT_ARM -> new Segment("Arm_R", "Elbow_R", 0.13F);
            case RIGHT_FOREARM -> new Segment("Elbow_R", "Hand_R", 0.13F);
            case LEFT_ARM -> new Segment("Arm_L", "Elbow_L", 0.13F);
            case LEFT_FOREARM -> new Segment("Elbow_L", "Hand_L", 0.13F);
            case RIGHT_THIGH -> new Segment("Thigh_R", "Leg_R", 0.13F);
            case RIGHT_LEG -> new Segment("Leg_R", "Thigh_R", -0.13F); // runs on past the knee, away from the hip
            case LEFT_THIGH -> new Segment("Thigh_L", "Leg_L", 0.13F);
            case LEFT_LEG -> new Segment("Leg_L", "Thigh_L", -0.13F);
            default -> null;
        };
    }

    /**
     * Stuck arrows on the skinned mesh: each is placed on the segment between the part's joint and the next one, at
     * a stable random point and angle around it, so it follows every animation Epic Fight plays.
     */
    private static void drawStuckArrows(PrepareModelEvent event, LivingEntity entity, BodyState state) {
        Armature armature = event.getEntityPatch().getArmature();
        if (armature == null) {
            return;
        }
        Pose pose = event.getEntityPatch().getAnimator().getPose(event.getPartialTicks());
        VertexConsumer consumer = event.getBuffer().getBuffer(net.realisticdismemberment.client.render.StuckProjectileRenderer.renderType());
        PoseStack.Pose last = event.getPoseStack().last();
        for (BodyPart part : BodyPart.values()) {
            int count = state.stuck(part);
            Segment segment = count == 0 || state.isMissing(part) ? null : segment(part);
            if (segment == null) {
                continue;
            }
            Joint fromJoint = armature.searchJointByName(segment.from());
            if (fromJoint == null) {
                continue;
            }
            OpenMatrix4f fromMatrix = armature.getBoundTransformFor(pose, fromJoint);
            Vec3 a = OpenMatrix4f.transform(fromMatrix, Vec3.ZERO);
            Vec3 b;
            if (segment.to() == null) {
                b = OpenMatrix4f.transform(fromMatrix, new Vec3(0.0, 0.5, 0.0)); // the head rises half a block from the neck
            } else {
                Joint toJoint = armature.searchJointByName(segment.to());
                if (toJoint == null) {
                    continue;
                }
                b = OpenMatrix4f.transform(armature.getBoundTransformFor(pose, toJoint), Vec3.ZERO);
                if (segment.radius() < 0.0F) {
                    b = a.add(a.subtract(b)); // lower leg: as long as the thigh, continuing away from it
                }
            }
            Vec3 axis = b.subtract(a);
            if (axis.lengthSqr() < 1.0E-6) {
                continue;
            }
            Vec3 dir = axis.normalize();
            Vec3 u = dir.cross(Math.abs(dir.y) < 0.9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize();
            Vec3 w = dir.cross(u);
            float radius = Math.abs(segment.radius());
            for (int k = 0; k < count; k++) {
                net.minecraft.util.RandomSource random = net.minecraft.util.RandomSource.create(entity.getId() * 9973L + part.ordinal() * 131L + k);
                double along = 0.2 + random.nextDouble() * 0.6;
                double angle = random.nextDouble() * Math.PI * 2.0;
                Vec3 out = u.scale(Math.cos(angle)).add(w.scale(Math.sin(angle)));
                Vec3 point = a.add(axis.scale(along)).add(out.scale(radius));
                out = out.add(dir.scale((random.nextDouble() - 0.5) * 0.6)).normalize();
                net.realisticdismemberment.client.render.StuckProjectileRenderer.drawShaft(last, consumer,
                        new org.joml.Vector3f((float) point.x * 16.0F, (float) point.y * 16.0F, (float) point.z * 16.0F),
                        new org.joml.Vector3f((float) out.x, (float) out.y, (float) out.z), event.getPackedLight(), OverlayTexture.NO_OVERLAY);
            }
        }
    }

    /**
     * Decapitation under Epic Fight: the renderer has already computed the armature's pose matrices when this event
     * fires and skins the mesh with them afterwards, so turning the head joint's matrices about the neck tilts the
     * head (and everything parented to it) off the body. Model space: +Y up, +Z the way the creature faces, -X its
     * right. The matrices are recomputed every frame, so nothing has to be undone.
     */
    private static void tiltHead(PrepareModelEvent event, LivingEntity entity, float progress) {
        Armature armature = event.getEntityPatch().getArmature();
        if (armature == null) {
            return;
        }
        Joint head = armature.searchJointByName("Head");
        if (head == null) {
            return;
        }
        Pose pose = event.getEntityPatch().getAnimator().getPose(event.getPartialTicks());
        Vec3 neck = OpenMatrix4f.transform(armature.getBoundTransformFor(pose, head), Vec3.ZERO);
        Vec3 dir = net.realisticdismemberment.client.fx.DecapitationAnimations.direction(entity);
        float yaw = entity.yBodyRot * net.minecraft.util.Mth.DEG_TO_RAD;
        float forward = (float) (dir.x * -net.minecraft.util.Mth.sin(yaw) + dir.z * net.minecraft.util.Mth.cos(yaw));
        float right = (float) (dir.x * -net.minecraft.util.Mth.cos(yaw) + dir.z * -net.minecraft.util.Mth.sin(yaw));
        float eased = progress * progress;
        float angle = eased * 70.0F;
        OpenMatrix4f tilt = OpenMatrix4f.createTranslation((float) neck.x - right * eased * 0.15F, (float) neck.y - eased * 0.1F,
                (float) neck.z + forward * eased * 0.15F);
        tilt = OpenMatrix4f.mul(tilt, OpenMatrix4f.createRotatorDeg(forward * angle, yesman.epicfight.api.utils.math.Vec3f.X_AXIS), null);
        tilt = OpenMatrix4f.mul(tilt, OpenMatrix4f.createRotatorDeg(right * angle, yesman.epicfight.api.utils.math.Vec3f.Z_AXIS), null);
        tilt = OpenMatrix4f.mul(tilt, OpenMatrix4f.createTranslation((float) -neck.x, (float) -neck.y, (float) -neck.z), null);
        OpenMatrix4f[] matrices = armature.getPoseMatrices();
        List<Joint> subtree = new ArrayList<>();
        subtree.add(head);
        for (int i = 0; i < subtree.size(); i++) {
            subtree.addAll(subtree.get(i).getSubJoints());
        }
        for (Joint joint : subtree) {
            int id = joint.getId();
            if (id >= 0 && id < matrices.length) {
                matrices[id] = OpenMatrix4f.mul(tilt, matrices[id], null);
            }
        }
    }

    /**
     * Epic Fight animates stagger and knock-down itself (they are its own stun animations). It has no crawling or
     * limping animation, so those postures are applied to its model space here.
     */
    private static void applyPosture(PrepareModelEvent event, LivingEntity entity, BodyState state) {
        PoseStack poseStack = event.getPoseStack();
        if (!(entity instanceof net.minecraft.world.entity.player.Player)
                && net.realisticdismemberment.combat.CombatStates.has(entity, net.realisticdismemberment.combat.CombatState.CRAWLING)
                && !entity.isInWater()) {
            // Epic Fight animations know nothing about crawling: lay the whole mesh face down, head forward.
            // The pose stack is Epic Fight's own (already in model space), so the change applies to this draw only.
            poseStack.translate(0.0F, 0.15F, 1.25F * entity.getScale());
            poseStack.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-90.0F));
            return;
        }
        if (net.realisticdismemberment.behavior.LimbFunction.workingLegs(state) == 1) {
            float partialTick = event.getPartialTicks();
            float walk = entity.walkAnimation.position(partialTick);
            float speed = Math.min(1.0F, entity.walkAnimation.speed(partialTick));
            boolean leftMissing = state.isDisabled(BodyPart.LEFT_LEG);
            float lean = (leftMissing ? 1.0F : -1.0F) * (4.0F + 6.0F * speed);
            poseStack.translate(0.0F, -Math.abs(net.minecraft.util.Mth.sin(walk * 0.6662F)) * 0.12F * speed, 0.0F);
            poseStack.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(lean));
        }
    }

    private static void hideAndCap(PrepareModelEvent event, SkinnedMesh mesh, HumanoidMesh humanoid, LivingEntity entity, BodyState state) {
        // a mesh limb is a single skinned part: it disappears as soon as any segment of it is cut off
        List<MeshPart> hide = new ArrayList<>();
        boolean headSeparating = net.realisticdismemberment.client.fx.DecapitationAnimations.progress(entity, event.getPartialTicks()) >= 0.0F;
        if (state.isMissing(BodyPart.HEAD) && !headSeparating) {
            hide.add(humanoid.head);
            hide.add(humanoid.hat);
        }
        if (state.isMissing(BodyPart.RIGHT_FOREARM)) {
            hide.add(humanoid.rightArm);
            hide.add(humanoid.rightSleeve);
        }
        if (state.isMissing(BodyPart.LEFT_FOREARM)) {
            hide.add(humanoid.leftArm);
            hide.add(humanoid.leftSleeve);
        }
        if (state.isMissing(BodyPart.RIGHT_LEG)) {
            hide.add(humanoid.rightLeg);
            hide.add(humanoid.rightPants);
        }
        if (state.isMissing(BodyPart.LEFT_LEG)) {
            hide.add(humanoid.leftLeg);
            hide.add(humanoid.leftPants);
        }
        List<MeshPart> hiddenNow = new ArrayList<>();
        for (MeshPart part : hide) {
            if (part != null && !part.isHidden()) {
                part.setHidden(true);
                hiddenNow.add(part);
            }
        }
        if (!hiddenNow.isEmpty()) {
            HIDDEN_BY_US.put(mesh, hiddenNow);
            drawStumps(event, state);
        }
    }

    /**
     * A skinned mesh limb is one piece, so the hidden limb leaves the body closed but unmarked. A flesh stump is drawn
     * at the joint where the limb was attached (shoulder, hip, neck), positioned from the current armature pose.
     */
    private static void drawStumps(PrepareModelEvent event, BodyState state) {
        Armature armature = event.getEntityPatch().getArmature();
        if (armature == null) {
            return;
        }
        Pose pose = event.getEntityPatch().getAnimator().getPose(event.getPartialTicks());
        VertexConsumer flesh = event.getBuffer().getBuffer(RenderType.entityCutoutNoCull(net.realisticdismemberment.client.render.TissueTextures.cap(net.realisticdismemberment.client.render.TissueTextures.of((LivingEntity) event.getEntityPatch().getOriginal()))));
        int light = event.getPackedLight();
        stump(event, armature, pose, flesh, light, state.isMissing(BodyPart.HEAD)
                && net.realisticdismemberment.client.fx.DecapitationAnimations.progress(
                (LivingEntity) event.getEntityPatch().getOriginal(), event.getPartialTicks()) < 0.0F, "Head", 0.30F, 0.10F);
        // the whole limb gone: a cut cap at the shoulder or hip
        stump(event, armature, pose, flesh, light, state.isMissing(BodyPart.RIGHT_ARM), "Arm_R", 0.26F, 0.16F);
        stump(event, armature, pose, flesh, light, state.isMissing(BodyPart.LEFT_ARM), "Arm_L", 0.26F, 0.16F);
        stump(event, armature, pose, flesh, light, state.isMissing(BodyPart.RIGHT_THIGH), "Thigh_R", 0.26F, 0.14F);
        stump(event, armature, pose, flesh, light, state.isMissing(BodyPart.LEFT_THIGH), "Thigh_L", 0.26F, 0.14F);
        // only the lower segment gone: Epic Fight's arm/leg is one mesh part, hidden as a whole, so the upper segment
        // that remains (the stump) is drawn along its bone, following the animation
        boneStump(event, armature, pose, flesh, light, state.isMissing(BodyPart.RIGHT_FOREARM) && !state.isMissing(BodyPart.RIGHT_ARM), "Arm_R", "Elbow_R", 0.24F);
        boneStump(event, armature, pose, flesh, light, state.isMissing(BodyPart.LEFT_FOREARM) && !state.isMissing(BodyPart.LEFT_ARM), "Arm_L", "Elbow_L", 0.24F);
        boneStump(event, armature, pose, flesh, light, state.isMissing(BodyPart.RIGHT_LEG) && !state.isMissing(BodyPart.RIGHT_THIGH), "Thigh_R", "Leg_R", 0.24F);
        boneStump(event, armature, pose, flesh, light, state.isMissing(BodyPart.LEFT_LEG) && !state.isMissing(BodyPart.LEFT_THIGH), "Thigh_L", "Leg_L", 0.24F);
    }

    /** A box along the bone between two joints (current pose): the remaining upper segment of a cut limb. */
    private static void boneStump(PrepareModelEvent event, Armature armature, Pose pose, VertexConsumer flesh, int light,
                                  boolean show, String fromJoint, String toJoint, float width) {
        if (!show) {
            return;
        }
        Joint from = armature.searchJointByName(fromJoint);
        Joint to = armature.searchJointByName(toJoint);
        if (from == null || to == null) {
            return;
        }
        Vec3 a = OpenMatrix4f.transform(armature.getBoundTransformFor(pose, from), Vec3.ZERO);
        Vec3 b = OpenMatrix4f.transform(armature.getBoundTransformFor(pose, to), Vec3.ZERO);
        Vec3 axis = b.subtract(a);
        double length = axis.length();
        if (length < 1.0E-3) {
            return;
        }
        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        Vec3 mid = a.add(b).scale(0.5);
        poseStack.translate(mid.x, mid.y, mid.z);
        poseStack.mulPose(new org.joml.Quaternionf().rotationTo(new org.joml.Vector3f(0, 1, 0),
                new org.joml.Vector3f((float) axis.x, (float) axis.y, (float) axis.z).normalize()));
        box(poseStack.last(), flesh, width, (float) length, light);
        poseStack.popPose();
    }

    private static void stump(PrepareModelEvent event, Armature armature, Pose pose, VertexConsumer flesh, int light,
                              boolean missing, String jointName, float width, float height) {
        if (!missing) {
            return;
        }
        Joint joint = armature.searchJointByName(jointName);
        if (joint == null) {
            return;
        }
        Vec3 origin = OpenMatrix4f.transform(armature.getBoundTransformFor(pose, joint), Vec3.ZERO);
        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.translate(origin.x, origin.y - height * 0.5, origin.z);
        box(poseStack.last(), flesh, width, height, light);
        poseStack.popPose();
    }

    /** Axis-aligned flesh box centred on the current origin. */
    private static void box(PoseStack.Pose pose, VertexConsumer consumer, float width, float height, int light) {
        float w = width * 0.5F;
        float h = height * 0.5F;
        float[][][] faces = {
                {{-w, h, -w}, {-w, h, w}, {w, h, w}, {w, h, -w}, {0, 1, 0}},
                {{-w, -h, w}, {-w, -h, -w}, {w, -h, -w}, {w, -h, w}, {0, -1, 0}},
                {{-w, -h, -w}, {-w, h, -w}, {w, h, -w}, {w, -h, -w}, {0, 0, -1}},
                {{w, -h, w}, {w, h, w}, {-w, h, w}, {-w, -h, w}, {0, 0, 1}},
                {{-w, -h, w}, {-w, h, w}, {-w, h, -w}, {-w, -h, -w}, {-1, 0, 0}},
                {{w, -h, -w}, {w, h, -w}, {w, h, w}, {w, -h, w}, {1, 0, 0}}};
        float[][] uv = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        org.joml.Vector3f normal = new org.joml.Vector3f();
        org.joml.Vector3f position = new org.joml.Vector3f();
        for (float[][] face : faces) {
            pose.transformNormal(face[4][0], face[4][1], face[4][2], normal);
            for (int i = 0; i < 4; i++) {
                pose.pose().transformPosition(face[i][0], face[i][1], face[i][2], position);
                consumer.addVertex(position.x(), position.y(), position.z(), -1, uv[i][0], uv[i][1],
                        OverlayTexture.NO_OVERLAY, light, normal.x(), normal.y(), normal.z());
            }
        }
    }

    /** Draws only the damaged mesh parts again with the translucent wound texture. */
    private static void drawWounds(PrepareModelEvent event, HumanoidMesh mesh, BodyState state) {
        float alpha = 0.0F;
        List<MeshPart> wounded = new ArrayList<>();
        addIfDamaged(state, BodyPart.HEAD, mesh.head, wounded);
        addIfDamaged(state, BodyPart.TORSO, mesh.torso, wounded);
        addIfDamaged(state, BodyPart.RIGHT_ARM, mesh.rightArm, wounded);
        addIfDamaged(state, BodyPart.RIGHT_FOREARM, mesh.rightArm, wounded);
        addIfDamaged(state, BodyPart.LEFT_ARM, mesh.leftArm, wounded);
        addIfDamaged(state, BodyPart.LEFT_FOREARM, mesh.leftArm, wounded);
        addIfDamaged(state, BodyPart.RIGHT_THIGH, mesh.rightLeg, wounded);
        addIfDamaged(state, BodyPart.RIGHT_LEG, mesh.rightLeg, wounded);
        addIfDamaged(state, BodyPart.LEFT_THIGH, mesh.leftLeg, wounded);
        addIfDamaged(state, BodyPart.LEFT_LEG, mesh.leftLeg, wounded);
        if (wounded.isEmpty()) {
            return;
        }
        for (BodyPart part : BodyPart.values()) {
            alpha = Math.max(alpha, switch (state.condition(part)) {
                case BRUISED -> 0.35F;
                case WOUNDED -> 0.65F;
                case BROKEN -> 0.9F;
                default -> 0.0F;
            });
        }
        // temporarily show only the wounded parts
        Map<MeshPart, Boolean> saved = new IdentityHashMap<>();
        for (MeshPart part : mesh.getAllParts()) {
            saved.put(part, part.isHidden());
            part.setHidden(!wounded.contains(part) || part.isHidden());
        }
        PoseStack poseStack = event.getPoseStack();
        Armature armature = event.getEntityPatch().getArmature();
        mesh.draw(poseStack, event.getBuffer(), RenderType.entityTranslucent(net.realisticdismemberment.client.render.TissueTextures.wounds(net.realisticdismemberment.client.render.TissueTextures.of((LivingEntity) event.getEntityPatch().getOriginal()))), event.getPackedLight(),
                1.0F, 1.0F, 1.0F, alpha, OverlayTexture.NO_OVERLAY, armature, armature.getPoseMatrices());
        saved.forEach(MeshPart::setHidden);
    }

    private static void addIfDamaged(BodyState state, BodyPart part, MeshPart meshPart, List<MeshPart> out) {
        if (meshPart == null || state.isMissing(part) || out.contains(meshPart)) {
            return;
        }
        PartCondition condition = state.condition(part);
        if (condition == PartCondition.BRUISED || condition == PartCondition.WOUNDED || condition == PartCondition.BROKEN) {
            out.add(meshPart);
        }
    }
}
