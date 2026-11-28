package net.realisticdismemberment.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.realisticdismemberment.client.render.ClientModelMappings;
import net.realisticdismemberment.client.render.LimbRenderPlan;
import net.realisticdismemberment.client.render.LivingBodyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Outer layers drawn with a copy of the body model (drowned outer layer, stray and bogged clothing) copy the pose
 * but not the visibility, so they would keep drawing a shell around severed limbs. The parts hidden on the body are
 * hidden on the copy for that draw.
 */
@Mixin(RenderLayer.class)
public abstract class RenderLayerMixin {
    @Unique
    private static final List<ModelPart> realisticdismemberment$hidden = new ArrayList<>();

    @Inject(method = "coloredCutoutModelCopyLayerRender", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;renderColoredCutoutModel(Lnet/minecraft/client/model/EntityModel;Lnet/minecraft/resources/ResourceLocation;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;I)V"))
    private static <T extends LivingEntity> void realisticdismemberment$hideOnCopy(EntityModel<T> parent, EntityModel<T> copy, ResourceLocation texture,
                                                                                PoseStack poseStack, MultiBufferSource buffers, int light, T entity,
                                                                                float a, float b, float c, float d, float e, float f, int color, CallbackInfo ci) {
        realisticdismemberment$hidden.clear();
        LimbRenderPlan plan = LivingBodyRenderer.plan(entity);
        ClientModelMappings.ResolvedModel resolved = plan == null ? null : ClientModelMappings.resolve(copy);
        if (resolved == null) {
            return;
        }
        for (String name : plan.entries.keySet()) {
            ModelPart part = resolved.part(name);
            if (part != null && part.visible) {
                part.visible = false;
                realisticdismemberment$hidden.add(part);
            }
        }
    }

    @Inject(method = "coloredCutoutModelCopyLayerRender", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;renderColoredCutoutModel(Lnet/minecraft/client/model/EntityModel;Lnet/minecraft/resources/ResourceLocation;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;I)V"))
    private static <T extends LivingEntity> void realisticdismemberment$restoreCopy(EntityModel<T> parent, EntityModel<T> copy, ResourceLocation texture,
                                                                                 PoseStack poseStack, MultiBufferSource buffers, int light, T entity,
                                                                                 float a, float b, float c, float d, float e, float f, int color, CallbackInfo ci) {
        for (ModelPart part : realisticdismemberment$hidden) {
            part.visible = true;
        }
        realisticdismemberment$hidden.clear();
    }
}
