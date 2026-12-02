package net.realisticdismemberment.gametest;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.config.DismembermentConfig;

/**
 * Test worlds must be deterministic: mobs spawned by tests do not get random weapons or stances (the arming itself is
 * tested by calling it directly).
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID)
public final class TestWorldSetup {
    private TestWorldSetup() {}

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        if (Boolean.getBoolean("realisticdismemberment.randomMobArming")) {
            return; // a visual check that wants the real game behaviour
        }
        DismembermentConfig.MOB_SPAWN_WEAPONS.set(false);
        DismembermentConfig.MOB_STANCE_CHANCE.set(0.0);
    }
}
