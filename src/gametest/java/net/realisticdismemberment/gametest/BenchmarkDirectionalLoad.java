package net.realisticdismemberment.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.combat.direction.AimFrame;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.network.AttackReleasePayload;
import net.realisticdismemberment.combat.network.AttackStartPayload;
import net.realisticdismemberment.combat.server.ServerAttackController;

/**
 * 0.5.0 load phase of {@link BenchmarkCheck}: 20 fake players stand among the 200 zombies and swing directional
 * attacks without pause (start, release after 300 ms, next start when the recovery ends), so the server simulates up to
 * 20 blades at once against the creatures around them.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID)
public final class BenchmarkDirectionalLoad {
    private static final List<Player> ATTACKERS = new ArrayList<>();
    private static int ids = 1;
    private static final int[] TIMER = new int[20];
    private static final int[] CURRENT = new int[20];

    private BenchmarkDirectionalLoad() {}

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        if (!"benchmark".equals(System.getProperty("realisticdismemberment.mpcheck"))) {
            return;
        }
        BenchmarkCheck.extraName = "20 players swinging directional attacks";
        BenchmarkCheck.extraLoad = BenchmarkDirectionalLoad::tick;
    }

    private static long swingNanos;
    private static int swingTicks;
    private static int swings;

    private static void tick(MinecraftServer server) {
        ServerLevel level = server.overworld();
        if (ATTACKERS.isEmpty()) {
            for (Zombie z : BenchmarkCheck.ZOMBIES) {
                // the zombies must survive the whole phase, or fewer creatures would be ticked
                z.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100000.0);
                z.setHealth(100000.0F);
            }
            for (int i = 0; i < 20; i++) {
                Player player = FakePlayerFactory.get(level, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "bench" + i));
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_SWORD));
                if (net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
                    EpicFightTestSupport.setMode(player, false); // Epic Fight's battle mode would own the attacks
                }
                ATTACKERS.add(player);
            }
        }
        List<Zombie> zombies = BenchmarkCheck.ZOMBIES;
        long start = System.nanoTime();
        for (int i = 0; i < ATTACKERS.size(); i++) {
            Player player = ATTACKERS.get(i);
            Zombie target = zombies.get((i * 9) % zombies.size());
            if (!target.isAlive()) {
                continue;
            }
            ServerAttackController.tickPlayer(player);
            TIMER[i]--;
            if (TIMER[i] == 6) {
                // in front of its zombie, aiming at the torso
                var aim = target.getBoundingBox().getCenter();
                player.moveTo(target.getX() + 1.8, target.getY(), target.getZ(), 0.0F, 0.0F);
                float[] r = AimFrame.rotation(aim.subtract(player.getEyePosition()));
                player.setYRot(r[0]);
                player.setXRot(r[1]);
                CURRENT[i] = ids++;
                // the same non-stop load as in 0.5.0: stamina would make the attackers pause (0.6.0)
                net.realisticdismemberment.combat.guard.Guard.setStamina(player, 1000.0F);
                ServerAttackController.start(player, new AttackStartPayload(CURRENT[i]));
            } else if (TIMER[i] == 0) {
                float[] local = AimFrame.toLocal(target, target.getBoundingBox().getCenter());
                AttackDirection direction = AttackDirection.values()[CURRENT[i] % 8];
                if (ServerAttackController.release(player, new AttackReleasePayload(CURRENT[i], direction.ordinal(), 300, target.getId(), local[0], local[1], local[2]))) {
                    swings++;
                }
            } else if (TIMER[i] < -14) {
                TIMER[i] = 7;
            }
        }
        swingNanos += System.nanoTime() - start;
        if (++swingTicks % 200 == 0) {
            RealisticDismemberment.LOGGER.info(String.format("BENCH directional work: %.3f ms per tick on average for 20 attackers (%d swings released, all their blade sweeps and hits; %d refused)",
                    swingNanos / 1.0E6 / swingTicks, swings, ATTACKERS.stream().mapToInt(ServerAttackController::rejectedCount).sum())
                    + " last refusal: " + ServerAttackController.lastRefusal(ATTACKERS.get(0)));
            long[] st = ServerAttackController.STATS;
            RealisticDismemberment.LOGGER.info(String.format("BENCH split: blade sweeps %.4f ms per swing tick (%.1f creatures tested), applying hits (vanilla attack + damage pipeline) %.4f ms per swing tick, %d swing ticks",
                    st[0] / 1.0E6 / Math.max(1, st[3]), st[2] / (double) Math.max(1, st[3]), st[1] / 1.0E6 / Math.max(1, st[3]), st[3]));
        }
    }
}
