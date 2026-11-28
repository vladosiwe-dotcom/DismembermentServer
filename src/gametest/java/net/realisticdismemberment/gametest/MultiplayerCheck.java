package net.realisticdismemberment.gametest;

import java.util.List;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.detached.DetachedPartEntity;

/**
 * Development-only multiplayer scenario on a dedicated server (system property
 * {@code realisticdismemberment.mpcheck=server}). Once two players are connected: player A cuts a zombie's arm and
 * player B's forearm with real sword attacks ({@link ServerPlayer#attack}). The server logs the authoritative state;
 * the clients ({@link MultiplayerClientCheck}) log what they see, so the logs can be compared.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID)
public final class MultiplayerCheck {
    private static final boolean ENABLED = "server".equals(System.getProperty("realisticdismemberment.mpcheck"));
    private static int ticks = -1;
    private static Zombie zombie;

    private MultiplayerCheck() {}

    private static void log(String format, Object... args) {
        RealisticDismemberment.LOGGER.info("MP-SERVER " + format, args);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!ENABLED || !server.isDedicatedServer()) {
            return;
        }
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (ticks < 0) {
            if (players.size() < 2) {
                return;
            }
            ticks = 0;
            log("both players connected: {}", players.stream().map(p -> p.getGameProfile().getName()).toList());
        }
        ticks++;
        ServerLevel level = server.overworld();
        ServerPlayer a = server.getPlayerList().getPlayerByName("RD_A");
        ServerPlayer b = server.getPlayerList().getPlayerByName("RD_B");
        if (a == null || b == null) {
            log("a player left at tick {}", ticks);
            server.halt(false);
            return;
        }
        switch (ticks) {
            case 60 -> {
                DismembermentConfig.SEVER_CHANCE.set(1.0);
                DismembermentConfig.SEVER_THRESHOLD.set(0.0);
                level.setDayTime(6000);
                level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, server);
                level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, server);
                a.setGameMode(GameType.SURVIVAL);
                b.setGameMode(GameType.SURVIVAL);
                zombie = EntityType.ZOMBIE.create(level);
                zombie.moveTo(0.5, -60, 4.5, 0.0F, 0.0F);
                zombie.setYBodyRot(0.0F);
                zombie.setYHeadRot(0.0F);
                zombie.setNoAi(true);
                zombie.setPersistenceRequired();
                level.addFreshEntity(zombie);
                // A stands at the zombie's right side (the zombie faces +Z, so its right is -X)
                a.teleportTo(level, -1.1, -60, 4.5, -90.0F, 0.0F);
                // B stands beside, facing +Z as well, and watches
                b.teleportTo(level, 4.5, -60, 4.5, 0.0F, 0.0F);
                a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_SWORD));
                log("scene set up");
            }
            case 100 -> {
                a.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(zombie.getX() - 0.37, zombie.getY() + 1.3, zombie.getZ()));
                a.attack(zombie);
                report("after A hits the zombie", zombie, level);
            }
            case 125 -> {
                a.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(zombie.getX() - 0.37, zombie.getY() + 1.3, zombie.getZ()));
                a.attack(zombie);
                report("after A hits the zombie again", zombie, level);
            }
            case 140 -> {
                // A moves to B's right side and strikes B's right forearm
                a.teleportTo(level, 4.5 - 1.6, -60, 4.5, -90.0F, 0.0F);
            }
            case 145 -> {
                a.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(b.getX() - 0.37, b.getY() + 0.8, b.getZ()));
                a.resetAttackStrengthTicker();
            }
            case 170 -> {
                a.attack(b);
                report("after A hits B", b, level);
            }
            case 260 -> {
                report("final zombie", zombie, level);
                report("final B", b, level);
                log("final A sees {} players, B health {}", server.getPlayerCount(), b.getHealth());
            }
            case 300 -> {
                log("scenario finished");
                server.halt(false);
            }
            default -> {
            }
        }
    }

    private static void report(String label, LivingEntity entity, ServerLevel level) {
        BodyState state = BodyStates.peek(entity);
        StringBuilder sb = new StringBuilder();
        if (state != null) {
            for (BodyPart part : BodyPart.values()) {
                if (!state.isPristine() && (state.healthRatio(part) < 1.0F || state.condition(part).ordinal() > 0)) {
                    sb.append(part.id()).append('=').append(state.condition(part)).append(' ');
                }
            }
        }
        int parts = level.getEntitiesOfClass(DetachedPartEntity.class, entity.getBoundingBox().inflate(32)).size();
        log("{}: {} id={} parts=[{}] detached={} states={} pose={}", label, entity.getName().getString(), entity.getId(), sb.toString().trim(), parts,
                net.realisticdismemberment.combat.CombatStates.states(entity), entity.getPose());
    }
}
