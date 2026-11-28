package net.realisticdismemberment.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.LivingEntity;

/**
 * Draws partial limbs, stumps, cut surfaces and wounds over a creature whose severed parts were hidden by
 * {@link LivingBodyRenderer#afterSetupAnim}. Added to every living-entity renderer.
 */
public class DismembermentLayer<T extends LivingEntity, M extends EntityModel<T>> extends RenderLayer<T, M> {
    public DismembermentLayer(RenderLayerParent<T, M> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffers, int light, T entity, float limbSwing, float limbSwingAmount,
                       float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        if (entity.isInvisible()) {
            return;
        }
        LimbRenderPlan plan = LivingBodyRenderer.plan(entity);
        int overlay = LivingEntityRenderer.getOverlayCoords(entity, 0.0F);
        if (plan != null) {
            LivingBodyRenderer.drawPlan(entity, this.getParentModel(), plan, this.getTextureLocation(entity), poseStack, buffers, light, overlay);
        }
        var state = net.realisticdismemberment.core.BodyStates.peek(entity);
        if (state != null && !state.isPristine()) {
            var resolved = ClientModelMappings.resolve(this.getParentModel());
            if (resolved != null) {
                if (state.totalStuck() > 0) {
                    StuckProjectileRenderer.render(entity, this.getParentModel(), state, resolved, plan, poseStack, buffers, light, overlay);
                }
                if (net.realisticdismemberment.config.ClientConfig.WOUND_OVERLAYS.get()) {
                    WoundMarkRenderer.render(entity, this.getParentModel(), state, resolved, plan, poseStack, buffers, light, overlay);
                }
            }
        }
    }
}
