package net.realisticdismemberment.integration.epicfight;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.hit.HitResolver;
import net.realisticdismemberment.integration.CombatIntegration;

/**
 * EpicFightIntegration entry point. Only referenced when the {@code epicfight} mod is loaded, so none of the
 * Epic Fight classes are touched otherwise. Nothing in Epic Fight is modified: the mod only reads its public API
 * (damage sources, animation players, armatures) and subscribes to its event hooks.
 */
public final class EpicFightIntegration {
    private EpicFightIntegration() {}

    public static void init(IEventBus modBus) {
        HitResolver.register(new EpicFightHitProvider());
        net.realisticdismemberment.combat.integration.CombatAdapters.register(EpicFightCombatAdapter.INSTANCE);
        CombatIntegration.register(new EpicFightReactions());
        yesman.epicfight.api.event.EpicFightEventHooks.Entity.APPLY_STUN.registerEvent(EpicFightReactions::onEpicFightStun);
        if (FMLEnvironment.dist.isClient()) {
            net.realisticdismemberment.integration.epicfight.client.EpicFightRenderHooks.init();
        }
        RealisticDismemberment.LOGGER.info("Epic Fight detected: hits are resolved from attack animations and weapon colliders");
    }
}
