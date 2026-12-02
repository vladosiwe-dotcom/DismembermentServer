package net.realisticdismemberment;

import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.behavior.BehaviorController;
import net.realisticdismemberment.command.DismembermentCommand;
import net.realisticdismemberment.config.ClientConfig;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.core.DismembermentCore;
import net.realisticdismemberment.detached.DetachedPartTracker;
import net.realisticdismemberment.network.ModNetwork;
import net.realisticdismemberment.registry.ModRegistries;
import org.slf4j.Logger;

@Mod(RealisticDismemberment.MOD_ID)
public final class RealisticDismemberment {
    public static final String MOD_ID = "realisticdismemberment";
    public static final Logger LOGGER = LogUtils.getLogger();

    public RealisticDismemberment(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, DismembermentConfig.SPEC);
        container.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);

        ModRegistries.register(modBus);
        modBus.addListener(ModNetwork::register);
        modBus.addListener(this::commonSetup);

        NeoForge.EVENT_BUS.register(DismembermentCore.class);
        NeoForge.EVENT_BUS.register(BehaviorController.class);
        NeoForge.EVENT_BUS.register(net.realisticdismemberment.behavior.HitReactions.class);
        NeoForge.EVENT_BUS.register(DetachedPartTracker.class);
        NeoForge.EVENT_BUS.register(net.realisticdismemberment.combat.CombatStates.class);
        NeoForge.EVENT_BUS.register(net.realisticdismemberment.core.ProjectilePenetration.class);
        NeoForge.EVENT_BUS.register(net.realisticdismemberment.core.Decapitation.class);
        NeoForge.EVENT_BUS.register(net.realisticdismemberment.anatomy.AnatomyProfiles.class);
        NeoForge.EVENT_BUS.register(net.realisticdismemberment.weapon.WeaponStatsRegistry.class);
        NeoForge.EVENT_BUS.addListener(DismembermentCommand::register);
        // directional melee combat (server side; the client half is registered by ClientSetup)
        NeoForge.EVENT_BUS.register(net.realisticdismemberment.combat.server.ServerAttackController.class);
        NeoForge.EVENT_BUS.register(net.realisticdismemberment.combat.server.DirectionalHits.class);
        NeoForge.EVENT_BUS.register(net.realisticdismemberment.combat.guard.Guard.class);
        NeoForge.EVENT_BUS.register(net.realisticdismemberment.combat.guard.MobGuard.class);
        NeoForge.EVENT_BUS.register(net.realisticdismemberment.combat.server.MobAttackController.class);
        NeoForge.EVENT_BUS.register(net.realisticdismemberment.combat.server.MobArmory.class);
        net.realisticdismemberment.hit.HitResolver.register(net.realisticdismemberment.combat.server.DirectionalHits.INSTANCE);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.AddReloadListenerEvent event) ->
                event.addListener(new net.realisticdismemberment.combat.weapons.WeaponProfileRegistry()));

        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            net.realisticdismemberment.client.ClientSetup.init(modBus);
        }
        if (ModList.get().isLoaded("epicfight")) {
            // the integration class is only loaded when Epic Fight is present, so its imports never resolve otherwise
            net.realisticdismemberment.integration.epicfight.EpicFightIntegration.init(modBus);
        }
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(AdapterRegistry::registerBuiltins);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
