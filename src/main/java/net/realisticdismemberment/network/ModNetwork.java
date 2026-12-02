package net.realisticdismemberment.network;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.config.DismembermentConfig;

/**
 * Server to client: body state, hit effects, combat states, swing animations, attack results. Client to server:
 * only the intent of a directional attack (start, release); the server validates it and decides every hit itself,
 * so clients cannot forge hits, damage or injuries.
 */
public final class ModNetwork {
    private static final String VERSION = "7";

    private ModNetwork() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(VERSION);
        registrar.playToClient(BodyStateSyncPayload.TYPE, BodyStateSyncPayload.STREAM_CODEC, ModNetwork::handleBodyState);
        registrar.playToClient(HitEffectPayload.TYPE, HitEffectPayload.STREAM_CODEC, ModNetwork::handleHitEffect);
        registrar.playToClient(CombatStatePayload.TYPE, CombatStatePayload.STREAM_CODEC, ModNetwork::handleCombatState);
        registrar.playToServer(net.realisticdismemberment.combat.guard.GuardInputPayload.TYPE, net.realisticdismemberment.combat.guard.GuardInputPayload.STREAM_CODEC,
                net.realisticdismemberment.combat.guard.Guard::handleInput);
        registrar.playToServer(net.realisticdismemberment.combat.guard.StancePayload.TYPE, net.realisticdismemberment.combat.guard.StancePayload.STREAM_CODEC,
                net.realisticdismemberment.combat.guard.Guard::handleStance);
        registrar.playToClient(net.realisticdismemberment.combat.guard.GuardSyncPayload.TYPE, net.realisticdismemberment.combat.guard.GuardSyncPayload.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist.isClient()) {
                net.realisticdismemberment.client.combat.ClientGuard.onSync(payload);
            }
        });
        registrar.playToClient(net.realisticdismemberment.combat.guard.GuardEffectPayload.TYPE, net.realisticdismemberment.combat.guard.GuardEffectPayload.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist.isClient()) {
                net.realisticdismemberment.client.combat.ClientGuard.onEffect(payload);
            }
        });
        registrar.playToServer(net.realisticdismemberment.combat.aim.AimPayload.TYPE, net.realisticdismemberment.combat.aim.AimPayload.STREAM_CODEC,
                net.realisticdismemberment.combat.aim.AimRegistry::handle);
        registrar.playToServer(net.realisticdismemberment.combat.network.AttackStartPayload.TYPE, net.realisticdismemberment.combat.network.AttackStartPayload.STREAM_CODEC,
                net.realisticdismemberment.combat.server.ServerAttackController::handleStart);
        registrar.playToServer(net.realisticdismemberment.combat.network.AttackReleasePayload.TYPE, net.realisticdismemberment.combat.network.AttackReleasePayload.STREAM_CODEC,
                net.realisticdismemberment.combat.server.ServerAttackController::handleRelease);
        registrar.playToClient(net.realisticdismemberment.combat.network.SwingPayload.TYPE, net.realisticdismemberment.combat.network.SwingPayload.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist.isClient()) {
                net.realisticdismemberment.client.combat.ClientAttackController.onSwing(payload);
            }
        });
        registrar.playToClient(net.realisticdismemberment.combat.network.AttackResultPayload.TYPE, net.realisticdismemberment.combat.network.AttackResultPayload.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist.isClient()) {
                net.realisticdismemberment.client.combat.ClientAttackController.onResult(payload);
            }
        });
    }

    private static void handleCombatState(CombatStatePayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient()) {
            net.realisticdismemberment.client.ClientPacketHandler.onCombatState(payload);
        }
    }

    /** Combat states go to everyone tracking the entity (and the entity itself when it is a player). */
    public static void sendCombatState(LivingEntity entity, CombatStatePayload payload) {
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        double range = Math.max(32, entity.getType().clientTrackingRange() * 16);
        for (ServerPlayer player : level.players()) {
            if (player == entity || (player.distanceToSqr(entity) <= range * range && entity.broadcastToPlayer(player))) {
                sendSafe(player, payload);
            }
        }
    }

    public static void sendCombatStateTo(ServerPlayer player, CombatStatePayload payload) {
        sendSafe(player, payload);
    }

    private static void handleBodyState(BodyStateSyncPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient()) {
            net.realisticdismemberment.client.ClientPacketHandler.onBodyState(payload);
        }
    }

    private static void handleHitEffect(HitEffectPayload payload, IPayloadContext context) {
        if (FMLEnvironment.dist.isClient()) {
            net.realisticdismemberment.client.ClientPacketHandler.onHitEffect(payload);
        }
    }

    public static void syncToTracking(LivingEntity entity, BodyState state) {
        BodyStateSyncPayload payload = new BodyStateSyncPayload(entity.getId(), state.encode());
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        double range = Math.max(32, entity.getType().clientTrackingRange() * 16);
        for (ServerPlayer player : level.players()) {
            if (player == entity || (player.distanceToSqr(entity) <= range * range && entity.broadcastToPlayer(player))) {
                sendSafe(player, payload);
            }
        }
    }

    public static void syncTo(ServerPlayer player, LivingEntity entity, BodyState state) {
        sendSafe(player, new BodyStateSyncPayload(entity.getId(), state.encode()));
    }

    public static void sendEffect(LivingEntity entity, HitEffectPayload payload) {
        if (entity.level() instanceof ServerLevel level) {
            double range = DismembermentConfig.EFFECT_RANGE.get();
            for (ServerPlayer player : level.players()) {
                if (player.distanceToSqr(payload.point()) <= range * range) {
                    sendSafe(player, payload);
                }
            }
        }
    }

    /** Only players whose client negotiated this mod's channel receive packets (fake players and bots never do). */
    private static void sendSafe(ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        if (!(player instanceof net.neoforged.neoforge.common.util.FakePlayer) && player.connection != null && player.connection.hasChannel(payload)) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }
}
