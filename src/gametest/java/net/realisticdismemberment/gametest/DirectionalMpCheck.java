package net.realisticdismemberment.gametest;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.combat.server.ServerAttackController;
import net.realisticdismemberment.core.BodyStates;

/**
 * Dedicated-server scenario for directional combat ({@code realisticdismemberment.mpcheck=directional}): two real
 * clients attack one zombie at the same moment, A from the front at its right forearm with an overhead blow, B from its
 * side at its left leg with a horizontal blow (B's client adds 300 ms of simulated latency); then B sends forged and
 * repeated packets; then B is put in Epic Fight battle mode and tries a directional attack. The server logs every
 * result and refusal, the clients log what they see (MultiplayerClientCheck, swing broadcasts).
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID)
public final class DirectionalMpCheck {
    private static final boolean ENABLED = "directional".equals(System.getProperty("realisticdismemberment.mpcheck"));
    private static int ticks = -1;
    private static Zombie zombie;
    private static final Map<String, List<String>> RESULTS = new ConcurrentHashMap<>();
    private static boolean listening;

    private DirectionalMpCheck() {}

    private static void log(String format, Object... args) {
        RealisticDismemberment.LOGGER.info("MP-DIR " + format, args);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!ENABLED || !server.isDedicatedServer()) {
            return;
        }
        ServerPlayer a = server.getPlayerList().getPlayerByName("RD_A");
        ServerPlayer b = server.getPlayerList().getPlayerByName("RD_B");
        if (ticks < 0) {
            if (a == null || b == null) {
                return;
            }
            ticks = 0;
            if (!listening) {
                listening = true;
                ServerAttackController.addListener((player, result) -> {
                    String line = String.format("attack %d accepted=%s creatures=%d parts=%d %s", result.attackId(), result.accepted(),
                            result.creatures(), result.parts(), result.detail());
                    RESULTS.computeIfAbsent(player.getGameProfile().getName(), k -> new CopyOnWriteArrayList<>()).add(line);
                    log("{} {}", player.getGameProfile().getName(), line);
                });
            }
            log("both players connected");
        }
        ticks++;
        if (a == null || b == null) {
            log("a player left at tick {}", ticks);
            server.halt(false);
            return;
        }
        ServerLevel level = server.overworld();
        double x = level.getSharedSpawnPos().getX() + 0.5;
        double z = level.getSharedSpawnPos().getZ() + 0.5;
        int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
        switch (ticks) {
            case 20 -> {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set midnight");
                for (ServerPlayer p : List.of(a, b)) {
                    p.setGameMode(GameType.SURVIVAL);
                    if (net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
                        EpicFightTestSupport.vanillaMode(p); // Epic Fight's battle mode would own the attacks
                    }
                    p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
                }
                zombie = EntityType.ZOMBIE.create(level);
                zombie.moveTo(x, y, z, 180.0F, 0.0F);
                zombie.setYBodyRot(180.0F);
                zombie.setYHeadRot(180.0F);
                zombie.setNoAi(true);
                zombie.setPersistenceRequired();
                zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
                zombie.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400.0);
                zombie.setHealth(400.0F);
                zombie.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1.0);
                level.addFreshEntity(zombie);
                // A in front of the zombie, B at its left side
                a.teleportTo(level, x, y, z - 2.2, 0.0F, 20.0F);
                b.teleportTo(level, x - 2.2, y, z, -90.0F, 20.0F);
            }
            case 80 -> {
                // both attack in the same tick
                a.sendSystemMessage(Component.literal("RD_DIR RIGHT_FOREARM OVERHEAD"));
                b.sendSystemMessage(Component.literal("RD_DIR LEFT_LEG LEFT_TO_RIGHT"));
                log("ordered simultaneous attacks at tick {}", ticks);
            }
            case 200 -> log("zombie after both attacks: {} health {}", describe(BodyStates.get(zombie)), zombie.getHealth());
            case 220 -> b.sendSystemMessage(Component.literal("RD_FORGE"));
            case 300 -> {
                log("refused attacks so far: A {} B {}", ServerAttackController.rejectedCount(a), ServerAttackController.rejectedCount(b));
                if (net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
                    EpicFightTestSupport.battleMode(b);
                    log("B switched to Epic Fight battle mode");
                }
            }
            case 340 -> {
                if (net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
                    b.sendSystemMessage(Component.literal("RD_FORGE_EF"));
                }
            }
            case 400 -> {
                log("final: zombie {} health {}; refused A {} B {}", describe(BodyStates.get(zombie)), zombie.getHealth(),
                        ServerAttackController.rejectedCount(a), ServerAttackController.rejectedCount(b));
                log("scenario finished");
                server.halt(false);
            }
            default -> { }
        }
    }

    private static String describe(BodyState state) {
        StringBuilder sb = new StringBuilder();
        for (BodyPart part : BodyPart.values()) {
            if (state.healthRatio(part) < 1.0F || state.condition(part).ordinal() > 0) {
                sb.append(part.id()).append('=').append(state.condition(part)).append(String.format("(%.0f%%) ", state.healthRatio(part) * 100));
            }
        }
        return "[" + sb.toString().trim() + "]";
    }
}
