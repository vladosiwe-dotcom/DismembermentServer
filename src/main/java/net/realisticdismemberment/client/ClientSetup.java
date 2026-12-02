package net.realisticdismemberment.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.realisticdismemberment.behavior.LimbFunction;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.client.fx.BloodEffects;
import net.realisticdismemberment.client.fx.BloodParticles;
import net.realisticdismemberment.client.render.DetachedPartRenderer;
import net.realisticdismemberment.client.render.DismembermentLayer;
import net.realisticdismemberment.client.render.SourceModels;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.detached.DetachedPartEntity;
import net.realisticdismemberment.registry.ModRegistries;

/** Client-only registration. Called from the mod constructor on the physical client. */
public final class ClientSetup {
    private ClientSetup() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(ClientSetup::registerRenderers);
        modBus.addListener(ClientSetup::addLayers);
        modBus.addListener(ClientSetup::registerParticles);
        modBus.addListener(ClientSetup::clientSetup);
        modBus.addListener((net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent event) ->
                event.register(net.realisticdismemberment.client.combat.ClientGuard.STANCE_KEY));
        modBus.addListener((net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent event) -> event.registerReloadListener(
                (net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager -> {
                    net.realisticdismemberment.client.render.TissueTextures.clear();
                    net.realisticdismemberment.client.combat.ItemGeometry.clear();
                }));
        NeoForge.EVENT_BUS.addListener(ClientSetup::clientTick);
        NeoForge.EVENT_BUS.addListener(ClientSetup::renderHand);
        NeoForge.EVENT_BUS.addListener(ClientSetup::loggingOut);
        net.realisticdismemberment.client.combat.CombatInputHandler.register();
    }

    private static void clientSetup(FMLClientSetupEvent event) {
        if (net.neoforged.fml.ModList.get().isLoaded("entity_model_features")) {
            event.enqueueWork(net.realisticdismemberment.integration.emf.EmfIntegration::init);
        }
        DetachedPartEntity.setClientFx(new DetachedPartEntity.ClientFx() {
            @Override
            public void trail(DetachedPartEntity part) {
                BloodEffects.trail(part);
            }

            @Override
            public void impact(DetachedPartEntity part, float speed) {
                BloodEffects.impact(part, speed);
            }
        });
    }

    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModRegistries.DETACHED_PART.get(), DetachedPartRenderer::new);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void addLayers(EntityRenderersEvent.AddLayers event) {
        for (EntityType<?> type : event.getEntityTypes()) {
            EntityRenderer<?> renderer = event.getRenderer(type);
            if (renderer instanceof LivingEntityRenderer living) {
                living.addLayer(new DismembermentLayer<>(living));
            }
        }
        for (PlayerSkin.Model skin : event.getSkins()) {
            EntityRenderer<?> renderer = event.getSkin(skin);
            if (renderer instanceof LivingEntityRenderer living) {
                living.addLayer(new DismembermentLayer<>(living));
            }
        }
    }

    private static void registerParticles(RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(ModRegistries.BLOOD_DROP.get(), BloodParticles.DropProvider::new);
        event.registerSpriteSet(ModRegistries.BLOOD_MIST.get(), BloodParticles.MistProvider::new);
        event.registerSpriteSet(ModRegistries.BLOOD_STAIN.get(), BloodParticles.StainProvider::new);
        event.registerSpriteSet(ModRegistries.BONE_CHIP.get(), BloodParticles.BoneProvider::new);
    }

    private static void clientTick(ClientTickEvent.Post event) {
        BloodEffects.tick();
    }

    /** First person: a missing hand shows neither arm nor item. */
    private static void renderHand(RenderHandEvent event) {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        BodyState state = BodyStates.peek(player);
        if (state == null || state.isPristine()) {
            return;
        }
        HumanoidArm arm = event.getHand() == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        if (!LimbFunction.handPresent(state, arm == HumanoidArm.LEFT ? BodyPart.Side.LEFT : BodyPart.Side.RIGHT)) {
            event.setCanceled(true);
        }
    }

    private static void loggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        SourceModels.clear();
    }
}
