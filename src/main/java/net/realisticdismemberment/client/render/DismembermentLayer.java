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
        LimbRenderPlan plan = LivingBodyRenderer.plan(entity);
        if (plan == null || entity.isInvisible()) {
            return;
        }
        int overlay = LivingEntityRenderer.getOverlayCoords(entity, 0.0F);
        LivingBodyRenderer.drawPlan(entity, this.getParentModel(), plan, this.getTextureLocation(entity), poseStack, buffers, light, overlay);
    }
}
