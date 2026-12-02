package net.realisticdismemberment.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.model.AgeableListModel;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.behavior.LimbFunction;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.config.ClientConfig;
import net.realisticdismemberment.core.BodyStates;
import org.jetbrains.annotations.Nullable;

/**
 * Hooks called from {@code LivingEntityRendererMixin} around the vanilla model render, plus the drawing code used
 * by {@link DismembermentLayer}. Render thread only.
 */
public final class LivingBodyRenderer {
    public static final ResourceLocation FLESH = RealisticDismemberment.id("textures/entity/flesh.png");
    public static final ResourceLocation WOUNDS = RealisticDismemberment.id("textures/entity/wounds.png");
    private static final int FLESH_COLOR = 0xFFFFFFFF;

    private static final Map<LivingEntity, LimbRenderPlan> PLANS = new IdentityHashMap<>();
    @Nullable
    private static LivingEntity current;

    private LivingBodyRenderer() {}

    @Nullable
    public static LivingEntity currentEntity() {
        return current;
    }

    @Nullable
    public static BodyState currentState() {
        return current == null ? null : BodyStates.peek(current);
    }

    @Nullable
    public static LimbRenderPlan plan(LivingEntity entity) {
        return PLANS.get(entity);
    }

    public static void beginRender(LivingEntity entity) {
        current = entity;
    }

    /** Set when a model animation mod animates the current creature's model after {@code setupAnim}. */
    @Nullable
    private static java.util.function.Predicate<EntityModel<?>> externalAnimator;
    @Nullable
    private static Deferred deferred;

    private record Deferred(LivingEntity entity, EntityModel<?> model, float partialTick) {}

    /**
     * Lets an integration (Entity Model Features) declare which models it animates itself during rendering: for those,
     * the changes below are applied when it reports its animation finished, or they would be overwritten.
     */
    public static void setExternalAnimator(java.util.function.Predicate<EntityModel<?>> animator) {
        externalAnimator = animator;
    }

    /** True when another mod (Entity Model Features) animates this model while it renders, after {@code setupAnim}. */
    public static boolean isExternallyAnimated(EntityModel<?> model) {
        return externalAnimator != null && externalAnimator.test(model);
    }

    /** After {@code setupAnim}: hide severed parts and apply injury animation tweaks. */
    public static void afterSetupAnim(LivingEntity entity, EntityModel<?> model, float partialTick) {
        BodyState state = BodyStates.peek(entity);
        if (state == null || state.isPristine() || !ClientConfig.SPEC.isLoaded()) {
            return;
        }
        if (externalAnimator != null && externalAnimator.test(model)) {
            if (DEBUG_EXTERNAL && debugLines++ < 400) {
                net.realisticdismemberment.RealisticDismemberment.LOGGER.info("[external animation] defer {}", entity);
            }
            deferred = new Deferred(entity, model, partialTick);
            return;
        }
        apply(entity, model, state, partialTick);
    }

    /** The external animation of {@code entity}'s model has finished: now hide parts and adjust the pose. */
    private static boolean DEBUG_EXTERNAL = Boolean.getBoolean("realisticdismemberment.debugExternalAnimation");
    private static int debugLines;

    public static void afterExternalAnimation(Object animatedEntity) {
        Deferred d = deferred;
        if (DEBUG_EXTERNAL && debugLines++ < 400) {
            net.realisticdismemberment.RealisticDismemberment.LOGGER.info("[external animation] end for {} deferred {} same {}",
                    animatedEntity, d == null ? null : d.entity(), d != null && d.entity() == animatedEntity);
        }
        if (d == null || d.entity() != animatedEntity) {
            return;
        }
        // EMF animates from inside the model's render and may do so more than once per creature (its reset restores
        // every part's visibility): keep re-applying until the creature's render ends (endRender clears it)
        LimbRenderPlan previous = PLANS.remove(d.entity());
        if (previous != null) {
            for (LimbRenderPlan.Entry entry : previous.entries.values()) {
                entry.part.visible = entry.ownVisible;
            }
        }
        BodyState state = BodyStates.peek(d.entity());
        if (state != null) {
            apply(d.entity(), d.model(), state, d.partialTick());
        }
    }

    private static void apply(LivingEntity entity, EntityModel<?> model, BodyState state, float partialTick) {
        ClientModelMappings.ResolvedModel resolved = ClientModelMappings.resolve(model);
        if (DEBUG_EXTERNAL && debugLines++ < 400) {
            net.realisticdismemberment.RealisticDismemberment.LOGGER.info("[external animation] apply {} model {} resolved {} hat {} head {}",
                    entity.getId(), model.getClass().getSimpleName(), resolved != null,
                    resolved == null ? null : resolved.part("hat"), resolved == null ? null : resolved.part("head"));
        }
        if (resolved == null) {
            return;
        }
        if (ClientConfig.DEATH_CONVULSIONS.get() && entity.deathTime > 0) {
            convulse(entity, resolved, partialTick);
        }
        if (ClientConfig.INJURY_ANIMATIONS.get() && entity.deathTime == 0 && !(entity instanceof Player)
                && entity.getPose() == Pose.SWIMMING && !entity.isInWater()) {
            crawl(entity, resolved, partialTick);
        }
        float separation = net.realisticdismemberment.client.fx.DecapitationAnimations.progress(entity, partialTick);
        if (separation >= 0.0F) {
            tiltHead(entity, resolved, separation);
        }
        LimbRenderPlan plan = LimbRenderPlan.build(resolved, state, ClientConfig.HIDE_SEVERED_PARTS.get(), ClientConfig.WOUND_OVERLAYS.get(),
                separation >= 0.0F);
        if (plan == null) {
            return;
        }
        for (LimbRenderPlan.Entry entry : plan.entries.values()) {
            entry.originallyVisible = isVisible(entry.chain);
            entry.ownVisible = entry.part.visible;
            entry.part.visible = false;
        }
        PLANS.put(entity, plan);
    }

    private static boolean isVisible(List<ModelPart> chain) {
        for (ModelPart part : chain) {
            if (!part.visible) {
                return false;
            }
        }
        return true;
    }

    /** After {@code setupRotations}: whole-body posture (crawling, limping, death twitches). */
    public static void afterSetupRotations(LivingEntity entity, PoseStack poseStack, float partialTick) {
        BodyState state = BodyStates.peek(entity);
        if (state == null || state.isPristine() || !ClientConfig.SPEC.isLoaded() || !ClientConfig.INJURY_ANIMATIONS.get()) {
            return;
        }
        if (!(entity instanceof Player) && entity.getPose() == Pose.SWIMMING && !entity.isInWater() && entity.deathTime == 0) {
            // lying face down, head forward, the torso centred on the creature's position
            poseStack.translate(0.0F, 0.15F, 1.25F * entity.getScale());
            poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
            return;
        }
        float stagger = net.realisticdismemberment.combat.CombatStates.clientStaggerProgress(entity, partialTick);
        if (stagger > 0.0F && entity.deathTime == 0) {
            // rocked back by the blow, recovering over the stagger time
            float amount = Math.min(1.0F, stagger / 8.0F);
            poseStack.mulPose(Axis.XP.rotationDegrees(-14.0F * amount));
            poseStack.mulPose(Axis.ZP.rotationDegrees(Mth.sin(stagger * 1.3F) * 4.0F * amount));
        }
        int legs = LimbFunction.workingLegs(state);
        if (legs == 1 && entity.deathTime == 0) {
            float walk = entity.walkAnimation.position(partialTick);
            float speed = Math.min(1.0F, entity.walkAnimation.speed(partialTick));
            boolean leftMissing = state.isDisabled(BodyPart.LEFT_LEG);
            // the body drops onto the good leg every step and leans towards it
            float lean = (leftMissing ? -1.0F : 1.0F) * (4.0F + 6.0F * speed);
            float hop = Math.abs(Mth.sin(walk * 0.6662F)) * 0.12F * speed;
            poseStack.translate(0.0F, -hop, 0.0F);
            poseStack.mulPose(Axis.ZP.rotationDegrees(lean));
        }
    }

    /**
     * The head, cut through the neck, tips off along the blow and sinks: accelerating rotation about the neck pivot
     * plus a short slide. Directions are the blow in the creature's own frame (model space: +X is the creature's
     * left, -Z its front).
     */
    private static void tiltHead(LivingEntity entity, ClientModelMappings.ResolvedModel resolved, float progress) {
        ModelPart head = resolved.part("head");
        if (head == null) {
            return;
        }
        net.minecraft.world.phys.Vec3 dir = net.realisticdismemberment.client.fx.DecapitationAnimations.direction(entity);
        float yaw = entity.yBodyRot * Mth.DEG_TO_RAD;
        float forward = (float) (dir.x * -Mth.sin(yaw) + dir.z * Mth.cos(yaw));
        float right = (float) (dir.x * -Mth.cos(yaw) + dir.z * -Mth.sin(yaw));
        float eased = progress * progress;
        float angle = eased * 1.2F;
        head.xRot += forward * angle;
        head.zRot += right * angle;
        head.x += -right * eased * 2.5F;
        head.z += -forward * eased * 2.5F;
        head.y += eased * 1.5F;
        ModelPart hat = resolved.part("hat");
        if (hat != null && hat != head) {
            hat.copyFrom(head);
        }
    }

    /**
     * Crawling: lying face down (see {@link #afterSetupRotations}), the arms reach forward in turn and pull the body,
     * the head is raised to look ahead. In model space "forward along the ground" is the arm pointing up (-PI).
     */
    private static void crawl(LivingEntity entity, ClientModelMappings.ResolvedModel resolved, float partialTick) {
        float pos = entity.walkAnimation.position(partialTick) * 0.6F;
        float speed = Math.min(1.0F, entity.walkAnimation.speed(partialTick) * 2.5F);
        float idle = (entity.tickCount + partialTick) * 0.05F;
        float stroke = Mth.sin(pos) * speed + Mth.sin(idle) * 0.08F;
        ModelPart right = resolved.part("right_arm");
        ModelPart left = resolved.part("left_arm");
        if (right != null) {
            right.xRot = -2.7F + stroke * 0.7F;
            right.yRot = 0.0F;
            right.zRot = 0.25F + Math.max(0.0F, -stroke) * 0.3F;
        }
        if (left != null) {
            left.xRot = -2.7F - stroke * 0.7F;
            left.yRot = 0.0F;
            left.zRot = -0.25F - Math.max(0.0F, stroke) * 0.3F;
        }
        ModelPart arms = resolved.part("arms");
        if (arms != null) {
            arms.xRot = -2.4F + stroke * 0.3F;
        }
        ModelPart head = resolved.part("head");
        if (head != null) {
            head.xRot = -0.9F;
        }
        // what is left of the legs drags behind
        for (String name : new String[]{"right_leg", "left_leg", "right_pants", "left_pants"}) {
            ModelPart leg = resolved.part(name);
            if (leg != null) {
                leg.xRot = 0.1F + Mth.sin(pos + (name.startsWith("right") ? 0.0F : Mth.PI)) * 0.15F * speed;
            }
        }
        ModelPart hat = resolved.part("hat");
        if (hat != null && head != null) {
            hat.copyFrom(head);
        }
        for (String sleeve : new String[]{"right_sleeve", "left_sleeve"}) {
            ModelPart part = resolved.part(sleeve);
            ModelPart arm = sleeve.startsWith("right") ? right : left;
            if (part != null && arm != null) {
                part.copyFrom(arm);
            }
        }
    }

    private static void convulse(LivingEntity entity, ClientModelMappings.ResolvedModel resolved, float partialTick) {
        float t = entity.tickCount + partialTick;
        float strength = Mth.clamp(1.0F - (entity.deathTime + partialTick) / 20.0F, 0.0F, 1.0F) * 0.35F;
        int i = 0;
        for (String name : new String[]{"right_arm", "left_arm", "right_leg", "left_leg", "head", "arms"}) {
            ModelPart part = resolved.part(name);
            if (part != null) {
                float seed = entity.getId() * 1.7F + i * 2.3F;
                part.xRot += Mth.sin(t * 2.9F + seed) * strength * (1.0F + Mth.sin(t * 0.7F + seed));
                part.zRot += Mth.cos(t * 3.7F + seed) * strength * 0.5F;
            }
            i++;
        }
    }

    /** End of the vanilla render: restore the shared model. */
    public static void endRender(LivingEntity entity) {
        LimbRenderPlan plan = PLANS.remove(entity);
        if (plan != null) {
            for (LimbRenderPlan.Entry entry : plan.entries.values()) {
                entry.part.visible = entry.ownVisible;
            }
        }
        current = null;
        deferred = null;
    }

    // ------------------------------------------------------------------ drawing (called from the layer)

    public static void drawPlan(LivingEntity entity, EntityModel<?> model, LimbRenderPlan plan, ResourceLocation texture,
                                PoseStack poseStack, MultiBufferSource buffers, int light, int overlay) {
        // pass 1: what is left of hidden parts, in the creature's own texture
        VertexConsumer skin = buffers.getBuffer(RenderType.entityCutoutNoCull(texture));
        for (LimbRenderPlan.Entry entry : plan.entries.values()) {
            if (!entry.originallyVisible) {
                continue;
            }
            poseStack.pushPose();
            applyTransform(poseStack, model, entry, plan);
            List<PartGeometry.Piece> geometry = plan.model.geometry(entry.name);
            for (int i = 0; i < geometry.size(); i++) {
                PartGeometry.Piece piece = geometry.get(i);
                if (piece == null) {
                    continue;
                }
                poseStack.pushPose();
                piece.transform(poseStack);
                for (float[] range : entry.visible.get(i)) {
                    CubeSlicer.render(poseStack.last(), skin, piece.cube(), range[0], range[1], light, overlay, -1);
                }
                poseStack.popPose();
            }
            // children of a hidden part that are not cut off themselves are still drawn in full
            for (Map.Entry<String, ModelPart> child : entry.part.children.entrySet()) {
                if (!entry.childrenRemoved && !plan.entries.containsKey(child.getKey())
                        && !PartGeometry.isGeometryChild(entry.part, child.getValue())) {
                    child.getValue().render(poseStack, skin, light, overlay);
                }
            }
            poseStack.popPose();
        }

        // pass 2: flesh at every cut
        VertexConsumer flesh = buffers.getBuffer(RenderType.entityCutoutNoCull(TissueTextures.cap(TissueTextures.of(entity))));
        for (LimbRenderPlan.Entry entry : plan.entries.values()) {
            if (!entry.originallyVisible) {
                continue;
            }
            poseStack.pushPose();
            applyTransform(poseStack, model, entry, plan);
            List<PartGeometry.Piece> geometry = plan.model.geometry(entry.name);
            for (int i = 0; i < geometry.size(); i++) {
                PartGeometry.Piece piece = geometry.get(i);
                if (piece == null) {
                    continue;
                }
                poseStack.pushPose();
                piece.transform(poseStack);
                for (float[] range : entry.visible.get(i)) {
                    CubeSlicer.caps(poseStack.last(), flesh, piece.cube(), range[0], range[1], light, overlay, FLESH_COLOR);
                }
                poseStack.popPose();
            }
            poseStack.popPose();
        }
        if (plan.neckWound) {
            List<ModelPart> chain = plan.model.chain("head");
            List<PartGeometry.Piece> headGeometry = chain == null ? List.of() : plan.model.geometry("head");
            if (!headGeometry.isEmpty() && headGeometry.get(0) != null) {
                poseStack.pushPose();
                applyAge(poseStack, model, true);
                chain.forEach(p -> p.translateAndRotate(poseStack));
                headGeometry.get(0).transform(poseStack);
                ModelPart.Cube head = headGeometry.get(0).cube();
                CubeSlicer.cap(poseStack.last(), flesh, head, CubeSlicer.yRange(head)[1], true, light, overlay, FLESH_COLOR, 0.55F);
                poseStack.popPose();
            }
        }

        // pass 3: wounds on damaged parts
        if (!plan.overlays.isEmpty()) {
            VertexConsumer wounds = buffers.getBuffer(RenderType.entityTranslucent(TissueTextures.wounds(TissueTextures.of(entity))));
            for (LimbRenderPlan.Overlay o : plan.overlays) {
                List<ModelPart> chain = plan.model.chain(o.partName());
                if (chain == null) {
                    continue;
                }
                ModelPart part = chain.get(chain.size() - 1);
                LimbRenderPlan.Entry entry = plan.entries.get(o.partName());
                if (entry == null && !isVisible(chain)) {
                    continue;
                }
                int color = ((int) (o.alpha() * 255.0F) << 24) | 0xFFFFFF;
                poseStack.pushPose();
                applyAge(poseStack, model, o.head());
                chain.forEach(p -> p.translateAndRotate(poseStack));
                List<PartGeometry.Piece> geometry = plan.model.geometry(o.partName());
                for (int i = 0; i < geometry.size(); i++) {
                    if (o.cube() >= 0 && o.cube() != i || geometry.get(i) == null) {
                        continue;
                    }
                    poseStack.pushPose();
                    geometry.get(i).transform(poseStack);
                    for (float[] range : plan.visibleWithin(o.partName(), i, o.from(), o.to())) {
                        CubeSlicer.render(poseStack.last(), wounds, geometry.get(i).cube(), range[0], range[1], light, overlay, color);
                    }
                    poseStack.popPose();
                }
                poseStack.popPose();
            }
        }
    }

    private static void applyTransform(PoseStack poseStack, EntityModel<?> model, LimbRenderPlan.Entry entry, LimbRenderPlan plan) {
        applyAge(poseStack, model, entry.name.equals("head") || entry.name.equals("hat"));
        for (ModelPart part : entry.chain) {
            part.translateAndRotate(poseStack);
        }
    }

    /** Reproduces {@link AgeableListModel#renderToBuffer}'s baby scaling. */
    public static void applyAge(PoseStack poseStack, EntityModel<?> model, boolean headPart) {
        if (model instanceof AgeableListModel<?> ageable && ageable.young) {
            if (headPart) {
                if (ageable.scaleHead) {
                    float f = 1.5F / ageable.babyHeadScale;
                    poseStack.scale(f, f, f);
                }
                poseStack.translate(0.0F, ageable.babyYHeadOffset / 16.0F, ageable.babyZHeadOffset / 16.0F);
            } else {
                float f = 1.0F / ageable.babyBodyScale;
                poseStack.scale(f, f, f);
                poseStack.translate(0.0F, ageable.bodyYOffset / 16.0F, 0.0F);
            }
        }
    }
}
