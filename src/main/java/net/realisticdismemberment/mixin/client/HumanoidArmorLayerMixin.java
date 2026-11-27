package net.realisticdismemberment.mixin.client;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.client.render.LivingBodyRenderer;
import net.realisticdismemberment.config.ClientConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Armour pieces are not drawn over limbs that no longer exist. */
@Mixin(HumanoidArmorLayer.class)
public abstract class HumanoidArmorLayerMixin {
    @Inject(method = "setPartVisibility(Lnet/minecraft/client/model/HumanoidModel;Lnet/minecraft/world/entity/EquipmentSlot;)V", at = @At("RETURN"))
    private void realisticdismemberment$hideSevered(HumanoidModel<?> model, EquipmentSlot slot, CallbackInfo ci) {
        BodyState state = LivingBodyRenderer.currentState();
        if (state == null || state.isPristine() || !ClientConfig.HIDE_SEVERED_PARTS.get()) {
            return;
        }
        if (state.isMissing(BodyPart.HEAD)) {
            model.head.visible = false;
            model.hat.visible = false;
        }
        if (state.isMissing(BodyPart.RIGHT_FOREARM)) {
            model.rightArm.visible = false;
        }
        if (state.isMissing(BodyPart.LEFT_FOREARM)) {
            model.leftArm.visible = false;
        }
        if (state.isMissing(BodyPart.RIGHT_LEG)) {
            model.rightLeg.visible = false;
        }
        if (state.isMissing(BodyPart.LEFT_LEG)) {
            model.leftLeg.visible = false;
        }
    }
}
