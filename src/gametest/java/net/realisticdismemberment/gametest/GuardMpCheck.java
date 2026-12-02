package net.realisticdismemberment.gametest;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.combat.CombatState;
import net.realisticdismemberment.combat.CombatStates;
import net.realisticdismemberment.combat.guard.Guard;
import net.realisticdismemberment.combat.guard.GuardEffectPayload;
import net.realisticdismemberment.combat.server.ServerAttackController;

/**
 * Dedicated-server scenario for the guard ({@code realisticdismemberment.mpcheck=guard}), two real clients: B holds its
 * guard with the use key while A attacks it (block); B raises its guard just before A's blade arrives (parry, A is
 * staggered and its swing stops); A attacks B with no guard (full blow). Everything goes through the clients' own input
 * and the network; the server logs each guard result, health and stamina.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID)
public final class GuardMpCheck {
    private static final boolean ENABLED = "guard".equals(System.getProperty("realisticdismemberment.mpcheck"));
    private static int ticks = -1;
    private static boolean listening;
    private static float healthMark;

    private GuardMpCheck() {}

    private static void log(String format, Object... args) {
        RealisticDismemberment.LOGGER.info("MP-GUARD " + format, args);
    }

    private static String name(net.minecraft.world.entity.Entity e) {
        return e instanceof ServerPlayer p ? p.getGameProfile().getName() : e.getType().toShortString();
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
                Guard.addListener((defender, kind, attacker, before, after) -> log("{} {} {}'s blow: {} -> {} damage, stamina now {}", name(defender),
                        kind == GuardEffectPayload.PARRY ? "PARRIED" : kind == GuardEffectPayload.BLOCK ? "BLOCKED" : "GUARD BROKEN by", name(attacker),
                        String.format("%.2f", before), String.format("%.2f", after), String.format("%.1f", Guard.stamina(defender))));
                ServerAttackController.addListener((player, result) -> log("{} attack {} accepted={} {}", name(player), result.attackId(), result.accepted(), result.detail()));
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
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "kill @e[type=!player]");
                for (ServerPlayer p : List.of(a, b)) {
                    p.setGameMode(GameType.SURVIVAL);
                    if (net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
                        EpicFightTestSupport.vanillaMode(p);
                    }
                    p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                    p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100000, 1, false, false));
                    p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100000, 1, false, false));
                }
                a.teleportTo(level, x, y, z - 2.1, 0.0F, 0.0F);
                b.teleportTo(level, x, y, z, 180.0F, 0.0F);
                log("guard active: {}", Guard.active());
            }
            case 60 -> {
                restore(a, b);
                b.sendSystemMessage(Component.literal("RD_GUARD 70"));
            }
            case 90 -> a.sendSystemMessage(Component.literal("RD_PVP TORSO STAB"));
            case 140 -> log("held guard: B health {} -> {}, B stamina {}", healthMark, b.getHealth(), Guard.stamina(b));
            case 160 -> {
                restore(a, b);
                a.sendSystemMessage(Component.literal("RD_PVP TORSO STAB"));
            }
            // A's client releases 18 ticks after the order; B raises its guard just before the blade arrives
            case 177 -> b.sendSystemMessage(Component.literal("RD_GUARD 25"));
            case 181, 183, 185 -> log("tick {}: A staggered {} swinging {} | B guard {} health {}", ticks, CombatStates.has(a, CombatState.STAGGER),
                    ServerAttackController.swinging(a), Guard.isBlocking(b), b.getHealth());
            case 230 -> log("late-raised guard: B health {} -> {}, A was staggered by a parry: see above", healthMark, b.getHealth());
            case 260 -> {
                restore(a, b);
                a.sendSystemMessage(Component.literal("RD_PVP TORSO STAB"));
            }
            case 320 -> {
                log("no guard: B health {} -> {}", healthMark, b.getHealth());
                log("scenario finished");
                server.halt(false);
            }
            default -> { }
        }
    }

    private static void restore(ServerPlayer a, ServerPlayer b) {
        for (ServerPlayer p : List.of(a, b)) {
            p.setHealth(p.getMaxHealth());
            Guard.setStamina(p, Guard.maxStamina(p));
            p.invulnerableTime = 0;
        }
        healthMark = b.getHealth();
        a.teleportTo(a.serverLevel(), b.getX(), b.getY(), b.getZ() - 2.1, 0.0F, 0.0F);
        b.teleportTo(b.serverLevel(), b.getX(), b.getY(), b.getZ(), 180.0F, 0.0F);
    }
}
