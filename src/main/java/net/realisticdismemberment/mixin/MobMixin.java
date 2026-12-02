package net.realisticdismemberment.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.realisticdismemberment.combat.server.MobAttackController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Armed humanoid mobs swing their weapon instead of hitting instantly: their melee goal's {@code doHurtTarget} starts a
 * directional blow ({@link MobAttackController}); the blow's blade later calls {@code doHurtTarget} itself for each
 * creature it touches, and that call goes through. Subclass overrides (zombie fire, wither skeleton's wither) call this
 * method first, so they follow the same rule.
 */
@Mixin(Mob.class)
public abstract class MobMixin {
    @Inject(method = "doHurtTarget", at = @At("HEAD"), cancellable = true)
    private void realisticdismemberment$swingInstead(Entity target, CallbackInfoReturnable<Boolean> cir) {
        if (MobAttackController.intercept((Mob) (Object) this, target)) {
            cir.setReturnValue(false);
        }
    }
}
