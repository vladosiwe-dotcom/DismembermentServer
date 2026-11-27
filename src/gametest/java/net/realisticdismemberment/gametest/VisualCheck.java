package net.realisticdismemberment.gametest;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.realisticdismemberment.RealisticDismemberment;

/**
 * Development-only scripted scene for checking the client rendering headlessly (Xvfb). Enabled with the system
 * property {@code realisticdismemberment.visualcheck}; it sets up creatures with different injuries in front of
 * the player through server commands, takes screenshots and quits.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID, value = Dist.CLIENT)
public final class VisualCheck {
    private static final boolean ENABLED = System.getProperty("realisticdismemberment.visualcheck") != null;
    private static int ticks;

    private record Step(int tick, List<String> commands, String screenshot) {}

    private static final List<Step> SCRIPT = List.of(
            new Step(40, List.of(
                    "gamerule doDaylightCycle false", "gamerule doMobSpawning false", "gamerule doWeatherCycle false",
                    "time set noon", "weather rain", "kill @e[type=!player]", "tp @s 0.5 -60 0.5 0 12"), null),
            new Step(60, List.of(
                    "summon zombie -2.5 -60 5.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"rd1\"],HandItems:[{id:\"iron_sword\",count:1},{}]}",
                    "summon skeleton -0.8 -60 5.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"rd2\"],HandItems:[{id:\"bow\",count:1},{}]}",
                    "summon pillager 0.9 -60 5.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"rd3\"]}",
                    "summon zombie 2.8 -60 5.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"rd4\"]}",
                    "summon villager 0.5 -60 8.5 {NoAI:1b,Rotation:[180f,0f],Tags:[\"rd5\"]}",
                    "summon husk -3.5 -60 8.5 {NoAI:1b,Rotation:[150f,0f],Tags:[\"rd6\"]}"), null),
            new Step(70, List.of(
                    "dismemberment sever @e[tag=rd1,limit=1] right_forearm",
                    "dismemberment sever @e[tag=rd2,limit=1] left_arm",
                    "dismemberment sever @e[tag=rd3,limit=1] right_arm",
                    "dismemberment sever @e[tag=rd4,limit=1] right_thigh",
                    "dismemberment sever @e[tag=rd4,limit=1] left_leg",
                    "dismemberment sever @e[tag=rd6,limit=1] left_forearm",
                    "damage @e[tag=rd5,limit=1] 3 minecraft:player_attack by @s"), null),
            new Step(150, List.of(), "rd_front.png"),
            new Step(155, List.of("tp @s -3.5 -59 1.5 -35 25"), null),
            new Step(185, List.of(), "rd_close.png"),
            new Step(190, List.of("dismemberment sever @e[tag=rd5,limit=1] neck", "tp @s 4.5 -59 3 70 28"), null),
            new Step(215, List.of(), "rd_decapitation.png"),
            new Step(330, List.of(), "rd_parts_resting.png"));

    private VisualCheck() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!ENABLED || mc.level == null || mc.player == null || mc.getSingleplayerServer() == null) {
            return;
        }
        ticks++;
        for (Step step : SCRIPT) {
            if (step.tick() == ticks) {
                MinecraftServer server = mc.getSingleplayerServer();
                java.util.UUID id = mc.player.getUUID();
                for (String command : step.commands()) {
                    server.execute(() -> {
                        ServerPlayer player = server.getPlayerList().getPlayer(id);
                        CommandSourceStack source = server.createCommandSourceStack().withPermission(4);
                        if (player != null) {
                            source = source.withEntity(player).withPosition(player.position()).withLevel(player.serverLevel());
                        }
                        server.getCommands().performPrefixedCommand(source, command);
                    });
                }
                if (step.screenshot() != null) {
                    for (var entity : mc.level.entitiesForRendering()) {
                        if (entity instanceof net.realisticdismemberment.detached.DetachedPartEntity part) {
                            var serverEntity = mc.getSingleplayerServer().overworld().getEntity(part.getUUID());
                            RealisticDismemberment.LOGGER.info("Visual check part {} {} client pos={} v={} ground={} | server pos={}",
                                    part.getId(), part.rootPart(), part.position(), part.getDeltaMovement(), part.onGround(),
                                    serverEntity == null ? "none" : serverEntity.position());
                        }
                    }
                    Screenshot.grab(mc.gameDirectory, step.screenshot(), mc.getMainRenderTarget(),
                            message -> RealisticDismemberment.LOGGER.info("Visual check: {}", message.getString()));
                }
            }
        }
        if (ticks == SCRIPT.get(SCRIPT.size() - 1).tick() + 10) {
            mc.stop();
        }
    }
}
