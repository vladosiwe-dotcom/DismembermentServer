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
        if (ClientConfig.INJURY_ANIMATIONS.get() && !(entity instanceof net.minecraft.world.entity.player.Player)
                && entity.getPose() == net.minecraft.world.entity.Pose.SWIMMING && !entity.isInWater() && entity.deathTime == 0) {
            // Epic Fight animations know nothing about crawling: lay the whole mesh face down, head forward.
            // The pose stack is Epic Fight's own (already in model space), so the change applies to this draw only.
            event.getPoseStack().translate(0.0F, 0.15F, 1.25F * entity.getScale());
            event.getPoseStack().mulPose(com.mojang.math.Axis.XP.rotationDegrees(-90.0F));
        }
        if (ClientConfig.WOUND_OVERLAYS.get()) {
            drawWounds(event, humanoid, state);
        }
        if (!ClientConfig.HIDE_SEVERED_PARTS.get()) {
            return;
        }
        // a mesh limb is a single skinned part: it disappears as soon as any segment of it is cut off
        List<MeshPart> hide = new ArrayList<>();
        if (state.isMissing(BodyPart.HEAD)) {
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
        mesh.draw(poseStack, event.getBuffer(), RenderType.entityTranslucent(LivingBodyRenderer.WOUNDS), event.getPackedLight(),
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
