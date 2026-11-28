package net.realisticdismemberment.gametest;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.api.BodyPartHitEvent;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.combat.aim.AimRegistry;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.detached.DetachedPartEntity;

/**
 * Dedicated server, Epic Fight installed ({@code realisticdismemberment.mpcheck=efmp}): two real clients in Epic
 * Fight's battle mode attack one zombie at the same time by clicking (Epic Fight's own attack animations), A aiming at
 * its right leg, B at its head. The server logs every located hit (attacker, provider, desired and actual part), counts
 * the damage events per attacker to show each Epic Fight contact is damage once, then B's client sends forged aim
 * reports (a part it does not look at, an arm already cut off) which must be refused.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID)
public final class EpicFightMpCheck {
    private static final boolean ENABLED = "efmp".equals(System.getProperty("realisticdismemberment.mpcheck"));
    private static int ticks = -1;
    private static Zombie zombie;
    private static final Map<String, AtomicInteger> DAMAGE = new ConcurrentHashMap<>();
    private static final Map<String, AtomicInteger> LOCATED = new ConcurrentHashMap<>();
    private static boolean listening;

    private EpicFightMpCheck() {}

    private static void log(String format, Object... args) {
        RealisticDismemberment.LOGGER.info("MP-EF " + format, args);
    }

    private static void listen() {
        if (listening) {
            return;
        }
        listening = true;
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (LivingDamageEvent.Post e) -> {
            if (e.getEntity() == zombie && e.getSource().getEntity() instanceof Player p) {
                DAMAGE.computeIfAbsent(p.getGameProfile().getName(), k -> new AtomicInteger()).incrementAndGet();
            }
        });
        NeoForge.EVENT_BUS.addListener((BodyPartHitEvent e) -> {
            if (e.getEntity() == zombie && e.getHit().attacker() instanceof Player p) {
                LOCATED.computeIfAbsent(p.getGameProfile().getName(), k -> new AtomicInteger()).incrementAndGet();
                var d = net.realisticdismemberment.integration.epicfight.EpicFightHitProvider.lastDecision();
                log("{} hit: source={} part={} damage={} desired={} crossed={} animation={}", p.getGameProfile().getName(), e.getHit().source(),
                        e.getHit().part(), String.format("%.2f", e.getDamage()), d == null ? "-" : d.desired(), d == null ? "-" : d.crossed(),
                        d == null ? "-" : d.animation());
            }
        });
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
            listen();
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
                    p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
                    EpicFightTestSupport.battleMode(p);
                }
                zombie = EntityType.ZOMBIE.create(level);
                zombie.moveTo(x, y, z, 180.0F, 0.0F);
                zombie.setYBodyRot(180.0F);
                zombie.setNoAi(true);
                zombie.setPersistenceRequired();
                zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
                zombie.getAttribute(Attributes.MAX_HEALTH).setBaseValue(600.0);
                zombie.setHealth(600.0F);
                zombie.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1.0);
                level.addFreshEntity(zombie);
                a.teleportTo(level, x, y, z - 2.3, 0.0F, 20.0F);
                b.teleportTo(level, x - 2.3, y, z, -90.0F, 20.0F);
            }
            case 80 -> {
                a.sendSystemMessage(Component.literal("RD_EFHIT RIGHT_LEG 4"));
                b.sendSystemMessage(Component.literal("RD_EFHIT HEAD 4"));
                log("ordered simultaneous Epic Fight attacks");
            }
            case 200 -> {
                log("after the attacks: zombie {} | damage events A {} B {} | located hits A {} B {}", describe(), count(DAMAGE, "RD_A"), count(DAMAGE, "RD_B"),
                        count(LOCATED, "RD_A"), count(LOCATED, "RD_B"));
                net.realisticdismemberment.api.DismembermentApi.sever(zombie, BodyPart.LEFT_FOREARM, null);
                // B now looks at the zombie's legs
                b.teleportTo(level, x - 2.3, y, z, -90.0F, 50.0F);
            }
            case 230 -> b.sendSystemMessage(Component.literal("RD_FORGE_AIM"));
            case 260 -> log("forged aim reports refused for B: {} (last: {}); desired part kept for B: {}", AimRegistry.refused(b), AimRegistry.lastRefusal(b),
                    AimRegistry.desired(b, zombie));
            case 280 -> {
                log("final: zombie {} | pieces {}", describe(), level.getEntitiesOfClass(DetachedPartEntity.class, zombie.getBoundingBox().inflate(16),
                        p -> p.sourceEntityId() == zombie.getId()).size());
                log("scenario finished");
                server.halt(false);
            }
            default -> { }
        }
    }

    private static int count(Map<String, AtomicInteger> map, String name) {
        return map.getOrDefault(name, new AtomicInteger()).get();
    }

    private static String describe() {
        BodyState state = BodyStates.get(zombie);
        StringBuilder sb = new StringBuilder();
        for (BodyPart part : BodyPart.values()) {
            if (state.healthRatio(part) < 1.0F || state.condition(part).ordinal() > 0) {
                sb.append(part.id()).append('=').append(state.condition(part)).append(String.format("(%.0f%%) ", state.healthRatio(part) * 100));
            }
        }
        return "[" + sb.toString().trim() + "] health " + zombie.getHealth();
    }
}
