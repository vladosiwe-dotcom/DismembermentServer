package net.realisticdismemberment.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.realisticdismemberment.behavior.LimbFunction;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.core.BodyStates;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No item floats where a hand used to be (players keep the item in their inventory). */
@Mixin(ItemInHandLayer.class)
public abstract class ItemInHandLayerMixin {
    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void realisticdismemberment$skipMissingHand(LivingEntity entity, ItemStack stack, ItemDisplayContext context, HumanoidArm arm,
                                                       PoseStack poseStack, MultiBufferSource buffers, int light, CallbackInfo ci) {
        BodyState state = BodyStates.peek(entity);
        if (state != null && !state.isPristine()
                && !LimbFunction.handPresent(state, arm == HumanoidArm.LEFT ? BodyPart.Side.LEFT : BodyPart.Side.RIGHT)) {
            ci.cancel();
        }
    }
}
