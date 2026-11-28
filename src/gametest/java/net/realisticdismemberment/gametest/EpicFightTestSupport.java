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

    /** The Epic Fight adapter's actualHitZone choice (crossed parts in order, desired part). */
    static java.util.function.BiFunction<java.util.List<net.realisticdismemberment.bodypart.BodyPart>, net.realisticdismemberment.bodypart.BodyPart,
            net.realisticdismemberment.bodypart.BodyPart> chooser() {
        return net.realisticdismemberment.integration.epicfight.EpicFightHitProvider::choose;
    }

    /**
     * Resolves a melee hit whose damage source is an Epic Fight source without any attack animation (as Epic Fight
     * would never report, but an integration bug might): the hit must stay unlocated.
     */
    static net.realisticdismemberment.hit.HitInfo resolveWithoutAnimation(LivingEntity target, LivingEntity attacker) {
        var source = new yesman.epicfight.world.damagesource.EpicFightDamageSource(attacker.damageSources().mobAttack(attacker));
        var adapter = net.realisticdismemberment.adapter.AdapterRegistry.find(target);
        return net.realisticdismemberment.hit.HitResolver.resolve(target, source, 5.0F, adapter,
                net.realisticdismemberment.core.BodyStates.get(target), false);
    }

    /** Puts any player (mock players included) in Epic Fight or vanilla mode; false when it has no player patch. */
    static boolean setMode(net.minecraft.world.entity.player.Player player, boolean epicFight) {
        yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch<?> patch =
                EpicFightCapabilities.getEntityPatch(player, yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch.class);
        if (patch == null) {
            return false;
        }
        patch.toMode(epicFight ? yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch.PlayerMode.EPICFIGHT
                : yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch.PlayerMode.VANILLA, false);
        return true;
    }

    /** Switches a server player to Epic Fight's vanilla (non-battle) mode, synchronised to the client. */
    static void vanillaMode(net.minecraft.server.level.ServerPlayer player) {
        yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch patch =
                EpicFightCapabilities.getEntityPatch(player, yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch.class);
        if (patch != null) {
            patch.toVanillaMode(true);
        }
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
