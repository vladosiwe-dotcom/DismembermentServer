package net.realisticdismemberment.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.api.DismembermentApi;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.core.BodyStates;

/**
 * Development-only restart and late-join scenario on a dedicated server, in two runs of the same world:
 * <ul>
 * <li>{@code realisticdismemberment.mpcheck=restart1}: when player RD_A is in, two zombies near spawn are injured
 * (one loses its right arm, the other both legs and crawls), their state is logged, the world is saved and the
 * server stops;</li>
 * <li>{@code realisticdismemberment.mpcheck=restart2}: the server starts on that world; when player RD_B (who never
 * saw the injuries) joins, the server logs the loaded state and stops a little later. RD_B's client logs what it
 * received ({@link MultiplayerClientCheck}).</li>
 * </ul>
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID)
public final class RestartCheck {
    private static final String MODE = System.getProperty("realisticdismemberment.mpcheck", "");
    private static int ticks = -1;

    private RestartCheck() {}

    private static void log(String format, Object... args) {
        RealisticDismemberment.LOGGER.info("MP-RESTART " + format, args);
    }

    private static String describe(LivingEntity entity) {
        BodyState state = BodyStates.get(entity);
        StringBuilder sb = new StringBuilder();
        for (BodyPart part : BodyPart.values()) {
            if (state.healthRatio(part) < 1.0F || state.condition(part).ordinal() > 0) {
                sb.append(part.id()).append('=').append(state.condition(part)).append(' ');
            }
        }
        return entity.getUUID() + " tags=" + entity.getTags() + " parts=[" + sb.toString().trim() + "] pose=" + entity.getPose()
                + " prone=" + net.realisticdismemberment.behavior.BehaviorController.isProne(entity)
                + " speed=" + String.format("%.4f", entity.getAttributeValue(Attributes.MOVEMENT_SPEED));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!server.isDedicatedServer() || !MODE.startsWith("restart")) {
            return;
        }
        ServerLevel level = server.overworld();
        String waitFor = MODE.equals("restart1") ? "RD_A" : "RD_B";
        ServerPlayer player = server.getPlayerList().getPlayerByName(waitFor);
        if (ticks < 0) {
            if (player == null) {
                return;
            }
            ticks = 0;
            log("{} connected ({})", waitFor, MODE);
        }
        ticks++;
        if (MODE.equals("restart1")) {
            BlockPos spawn = level.getSharedSpawnPos();
            if (ticks == 40) {
                Zombie armless = spawn(level, spawn.getX() + 3.5, spawn.getZ() + 3.5, "rd_armless");
                Zombie legless = spawn(level, spawn.getX() - 3.5, spawn.getZ() + 3.5, "rd_legless");
                DismembermentApi.sever(armless, BodyPart.RIGHT_ARM, player);
                DismembermentApi.sever(legless, BodyPart.RIGHT_THIGH, player);
                DismembermentApi.sever(legless, BodyPart.LEFT_THIGH, player);
            } else if (ticks == 100) {
                for (Zombie z : level.getEntitiesOfClass(Zombie.class, player.getBoundingBox().inflate(64))) {
                    log("before restart: {}", describe(z));
                }
                log("saving and stopping");
                server.halt(false);
            }
        } else {
            if (ticks == 20) {
                int found = 0;
                for (Zombie z : level.getEntitiesOfClass(Zombie.class, player.getBoundingBox().inflate(64))) {
                    found++;
                    log("after restart: {}", describe(z));
                }
                log("after restart: {} zombies loaded", found);
            } else if (ticks == 200) {
                log("scenario finished");
                server.halt(false);
            }
        }
    }

    private static Zombie spawn(ServerLevel level, double x, double z, String tag) {
        Zombie zombie = EntityType.ZOMBIE.create(level);
        int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
        zombie.moveTo(x, y, z, 0.0F, 0.0F);
        zombie.setNoAi(true);
        zombie.setPersistenceRequired();
        // a helmet so that daylight does not burn the zombies between the two runs
        zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LEATHER_HELMET));
        zombie.addTag(tag);
        level.addFreshEntity(zombie);
        return zombie;
    }
}
