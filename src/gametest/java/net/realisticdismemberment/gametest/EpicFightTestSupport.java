package net.realisticdismemberment.gametest;

import net.minecraft.world.entity.LivingEntity;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.damagesource.StunType;

/** Epic Fight calls used by the tests; only loaded when Epic Fight is present. */
final class EpicFightTestSupport {
    private EpicFightTestSupport() {}

    static boolean hasPatch(LivingEntity entity) {
        return EpicFightCapabilities.getEntityPatch(entity, LivingEntityPatch.class) != null;
    }

    static void knockDown(LivingEntity entity) {
        EpicFightCapabilities.getEntityPatch(entity, LivingEntityPatch.class).applyStun(StunType.KNOCKDOWN, 1.0F);
    }

    static boolean isPlayingStun(LivingEntity entity) {
        LivingEntityPatch<?> patch = EpicFightCapabilities.getEntityPatch(entity, LivingEntityPatch.class);
        return patch.isStunned() || patch.getEntityState().hurt();
    }

    /** Switches a server player to Epic Fight's battle mode (synchronised to the client by Epic Fight). */
    static void battleMode(net.minecraft.server.level.ServerPlayer player) {
        yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch patch =
                EpicFightCapabilities.getEntityPatch(player, yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch.class);
        if (patch != null) {
            patch.toEpicFightMode(true);
        }
    }
}
