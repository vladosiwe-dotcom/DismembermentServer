package net.realisticdismemberment.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.api.DismembermentApi;
import net.realisticdismemberment.bodypart.BodyPart;

/**
 * Server tick benchmark ({@code realisticdismemberment.mpcheck=benchmark}, dedicated server, no players needed): for
 * 0, 50, 100 and 200 zombies (half of them injured: an arm cut off, a leg cut off so they limp, some crawling), it
 * measures the average and 95th percentile server tick time over 200 ticks after a warm-up. The same class runs on
 * 0.4.0 and 0.5.0 so the numbers compare like for like. {@link #extraLoad} lets a version add its own load phase.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID)
public final class BenchmarkCheck {
    private static final boolean ENABLED = "benchmark".equals(System.getProperty("realisticdismemberment.mpcheck"));
    static final int[] COUNTS = {0, 50, 100, 200};
    static final int WARMUP = 100;
    static final int MEASURE = 200;
    private static int phase = -1;
    private static int tick;
    private static long tickStart;
    private static final List<Long> SAMPLES = new ArrayList<>();
    static final List<Zombie> ZOMBIES = new ArrayList<>();
    /** Optional per-tick load added by a version-specific class, and its name for the log. */
    static java.util.function.Consumer<MinecraftServer> extraLoad;
    static String extraName = "";
    static boolean extraPhase;

    private BenchmarkCheck() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTickStart(ServerTickEvent.Pre event) {
        if (ENABLED) {
            tickStart = System.nanoTime();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTickEnd(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!ENABLED || !server.isDedicatedServer()) {
            return;
        }
        long duration = System.nanoTime() - tickStart;
        ServerLevel level = server.overworld();
        level.resetEmptyTime(); // a level without players stops ticking entities after 300 ticks
        if (phase < 0) {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "gamerule doMobSpawning false");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set midnight");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "gamerule doDaylightCycle false");
            phase = 0;
            tick = 0;
            setup(level, COUNTS[0]);
            return;
        }
        if (extraPhase && extraLoad != null) {
            extraLoad.accept(server);
        }
        tick++;
        if (tick > WARMUP) {
            SAMPLES.add(duration);
        }
        if (tick >= WARMUP + MEASURE) {
            report(phase < COUNTS.length ? COUNTS[phase] + " zombies" : COUNTS[COUNTS.length - 1] + " zombies + " + extraName);
            phase++;
            tick = 0;
            SAMPLES.clear();
            if (phase < COUNTS.length) {
                setup(level, COUNTS[phase]);
            } else if (phase == COUNTS.length && extraLoad != null) {
                extraPhase = true; // same 200 zombies, plus the version's own load
            } else {
                RealisticDismemberment.LOGGER.info("BENCH finished");
                server.halt(false);
            }
        }
    }

    private static void setup(ServerLevel level, int count) {
        ZOMBIES.forEach(Zombie::discard);
        ZOMBIES.clear();
        double cx = level.getSharedSpawnPos().getX() + 0.5;
        double cz = level.getSharedSpawnPos().getZ() + 0.5;
        int side = (int) Math.ceil(Math.sqrt(count));
        for (int i = 0; i < count; i++) {
            double x = cx + (i % side - side / 2.0) * 2.0;
            double z = cz + (i / side - side / 2.0) * 2.0;
            int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
            Zombie zombie = EntityType.ZOMBIE.create(level);
            zombie.moveTo(x, y, z, level.random.nextFloat() * 360.0F, 0.0F);
            zombie.setPersistenceRequired();
            zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
            level.addFreshEntity(zombie);
            ZOMBIES.add(zombie);
            switch (i % 4) {
                case 1 -> DismembermentApi.sever(zombie, BodyPart.RIGHT_FOREARM, null);
                case 2 -> DismembermentApi.sever(zombie, BodyPart.LEFT_LEG, null);
                case 3 -> {
                    if (i % 8 == 3) {
                        DismembermentApi.sever(zombie, BodyPart.LEFT_THIGH, null);
                        DismembermentApi.sever(zombie, BodyPart.RIGHT_THIGH, null);
                    }
                }
                default -> { }
            }
        }
    }

    private static void report(String label) {
        List<Long> sorted = new ArrayList<>(SAMPLES);
        sorted.sort(Long::compare);
        double avg = sorted.stream().mapToLong(Long::longValue).average().orElse(0) / 1.0E6;
        double p95 = sorted.isEmpty() ? 0 : sorted.get((int) (sorted.size() * 0.95)) / 1.0E6;
        double max = sorted.isEmpty() ? 0 : sorted.get(sorted.size() - 1) / 1.0E6;
        RealisticDismemberment.LOGGER.info(String.format("BENCH %-40s avg %.3f ms  p95 %.3f ms  max %.3f ms  (%d ticks)", label, avg, p95, max, sorted.size()));
    }
}
