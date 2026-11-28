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
    private static Zombie zombie2;
    private static Zombie zombie3;
    private static java.util.UUID id1;
    private static java.util.UUID id2;
    private static String before1;
    private static String before2;
    private static final java.util.Map<String, Integer> EF_HITS = new java.util.concurrent.ConcurrentHashMap<>();
    private static int efDamageEvents;
    private static boolean listening;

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
                level.setWeatherParameters(6000, 0, false, false);
                DismembermentConfig.SEVER_CHANCE.set(1.0);
                DismembermentConfig.SEVER_THRESHOLD.set(0.0);
                level.setDayTime(6000);
                level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, server);
                level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, server);
                a.setGameMode(GameType.SURVIVAL);
                b.setGameMode(GameType.SURVIVAL);
                zombie = spawnZombie(level, 0.5, 4.5, 0.0F);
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
                log("player B after A's sword hit: health {} has body state {} (players are excluded: must be false)",
                        b.getHealth(), b.hasData(net.realisticdismemberment.registry.ModRegistries.BODY_STATE.get()));
            }
            case 200 -> {
                // two players strike the same arm of the same zombie in the same tick
                zombie2 = spawnZombie(level, 8.5, 4.5, 0.0F);
                a.teleportTo(level, 8.5 + 1.6, -60, 4.5, 90.0F, 0.0F);
                b.teleportTo(level, 8.5 + 1.2, -60, 5.9, 135.0F, 0.0F);
                a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_AXE));
                b.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.NETHERITE_AXE));
            }
            case 230, 260 -> {
                Vec3 arm = armOf(zombie2, net.realisticdismemberment.bodypart.BodyPart.LEFT_ARM);
                a.lookAt(EntityAnchorArgument.Anchor.EYES, arm);
                b.lookAt(EntityAnchorArgument.Anchor.EYES, arm);
                a.attack(zombie2);
                b.attack(zombie2); // same server tick
                report("after A and B hit the same arm in the same tick (" + ticks + ")", zombie2, level);
            }
            case 300 -> {
                // a zombie far from the always-loaded spawn chunks, injured by real attacks
                a.teleportTo(level, 600.5 - 1.6, -60, 604.5, -90.0F, 0.0F);
                b.teleportTo(level, 603.5, -60, 600.5, 0.0F, 0.0F);
                a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_AXE));
            }
            case 320 -> zombie2 = spawnZombie(level, 600.5, 604.5, 0.0F);
            case 340, 360 -> {
                a.lookAt(EntityAnchorArgument.Anchor.EYES, armOf(zombie2, net.realisticdismemberment.bodypart.BodyPart.RIGHT_ARM));
                a.attack(zombie2);
                report("far zombie after A's attack (" + ticks + ")", zombie2, level);
            }
            case 380 -> {
                // both players leave: the chunk unloads and the zombie is saved to disk
                id2 = zombie2.getUUID();
                before2 = describe(zombie2);
                log("before unload: far zombie {}", before2);
                a.teleportTo(level, 3000.5, -60, 3000.5, 0.0F, 0.0F);
                b.teleportTo(level, 3002.5, -60, 3000.5, 0.0F, 0.0F);
            }
            case 500 -> log("while away: far zombie loaded={} (must be false)", level.getEntity(id2) != null);
            case 510 -> {
                a.teleportTo(level, 600.5, -60, 598.5, 0.0F, 20.0F);
                b.teleportTo(level, 602.5, -60, 598.5, 0.0F, 20.0F);
            }
            case 580 -> {
                LivingEntity z2 = level.getEntity(id2) instanceof LivingEntity l ? l : null;
                String after2 = z2 == null ? "missing" : describe(z2);
                log("after reload: far zombie {}", after2);
                // conditions must match exactly; health ratios may have regenerated slightly while loaded
                log("persistence {}", conditions(after2).equals(conditions(before2)) ? "OK" : "MISMATCH");
                if (z2 != null) {
                    report("reloaded far zombie", z2, level);
                }
            }
            case 600 -> {
                if (net.neoforged.fml.ModList.get().isLoaded("epicfight")) {
                    listenEpicFight();
                    zombie3 = spawnZombie(level, -6.5, 4.5, 0.0F);
                    zombie3.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(400.0);
                    zombie3.setHealth(400.0F);
                    a.teleportTo(level, -6.5, -60, 6.3, 180.0F, 10.0F);
                    b.teleportTo(level, -3.5, -60, 7.5, 135.0F, 10.0F);
                    a.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_SWORD));
                    EpicFightTestSupport.battleMode(a);
                    a.sendSystemMessage(net.minecraft.network.chat.Component.literal("RD_EF_ATTACK"));
                    log("Epic Fight: A switched to battle mode and asked to attack");
                } else {
                    log("Epic Fight not loaded: player combo check skipped");
                }
            }
            case 840 -> {
                if (zombie3 != null) {
                    log("Epic Fight player attacks on zombie3: located hits by source {} damage events {}", EF_HITS, efDamageEvents);
                    report("zombie3 after Epic Fight attacks", zombie3, level);
                }
                report("final B", b, level);
                log("final players online {}, B health {}", server.getPlayerCount(), b.getHealth());
            }
            case 860 -> {
                log("scenario finished");
                server.halt(false);
            }
            default -> {
            }
        }
    }

    private static Zombie spawnZombie(ServerLevel level, double x, double z, float yaw) {
        Zombie created = EntityType.ZOMBIE.create(level);
        created.moveTo(x, -60, z, yaw, 0.0F);
        created.setYBodyRot(yaw);
        created.setYHeadRot(yaw);
        created.setNoAi(true);
        created.setPersistenceRequired();
        // never burn in the daylight during the scenario
        created.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        level.addFreshEntity(created);
        return created;
    }

    private static Vec3 armOf(LivingEntity entity, net.realisticdismemberment.bodypart.BodyPart part) {
        var adapter = net.realisticdismemberment.adapter.AdapterRegistry.find(entity);
        return net.realisticdismemberment.hit.BodyFrame.of(entity, adapter.layout(entity), false).zoneCenter(part);
    }

    private static String describe(LivingEntity entity) {
        BodyState state = BodyStates.peek(entity);
        if (state == null) {
            return "pristine";
        }
        StringBuilder sb = new StringBuilder();
        for (BodyPart part : BodyPart.values()) {
            if (state.healthRatio(part) < 1.0F || state.condition(part).ordinal() > 0) {
                sb.append(part.id()).append('=').append(state.condition(part)).append(String.format("(%.3f)", state.healthRatio(part))).append(' ');
            }
        }
        return sb.toString().trim();
    }

    private static String conditions(String described) {
        return described.replaceAll("\\([0-9.]+\\)", "");
    }

    private static void listenEpicFight() {
        if (listening) {
            return;
        }
        listening = true;
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.realisticdismemberment.api.BodyPartHitEvent e) -> {
            if (e.getEntity() == zombie3) {
                String key = e.getHit().source() + ":" + e.getHit().type() + ":" + e.getHit().part();
                EF_HITS.merge(key, 1, Integer::sum);
            }
        });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post e) -> {
            if (e.getEntity() == zombie3) {
                efDamageEvents++;
            }
        });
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
