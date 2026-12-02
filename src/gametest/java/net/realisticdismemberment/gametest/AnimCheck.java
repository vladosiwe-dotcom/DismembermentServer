package net.realisticdismemberment.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.client.combat.AnimClock;
import net.realisticdismemberment.client.combat.ClientAttackController;
import net.realisticdismemberment.client.combat.ClientGuard;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.guard.GuardEffectPayload;
import net.realisticdismemberment.combat.server.ServerAttackController;
import net.realisticdismemberment.combat.weapons.WeaponCombatProfile;
import net.realisticdismemberment.combat.weapons.WeaponProfileRegistry;

/**
 * Pose sheets of the combat animations ({@code -PvisualMode=anim}): the animation clock is stopped at chosen moments of a
 * swing (wind-up, release, active phase, follow-through, recovery), of the guard (raise, block, parry, guard break) and
 * of a parried blow's recoil, and each moment is captured from a three-quarter view of the player and in first person.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID, value = Dist.CLIENT)
public final class AnimCheck {
    private static final boolean ENABLED = "anim".equals(System.getProperty("realisticdismemberment.visualcheck"));
    private static final long T0 = 10_000_000L;

    private record Frame(String file, Runnable setup) {}

    private static final List<Frame> FRAMES = new ArrayList<>();
    private static int ticks;
    private static int frame = -1;
    private static int wait;
    private static ArmorStand camera;

    private AnimCheck() {}

    private static void command(Minecraft mc, String command) {
        MinecraftServer server = mc.getSingleplayerServer();
        server.execute(() -> {
            var player = server.getPlayerList().getPlayers().get(0);
            var source = server.createCommandSourceStack().withPermission(4).withEntity(player).withPosition(player.position()).withLevel(player.serverLevel());
            server.getCommands().performPrefixedCommand(source, command);
        });
    }

    private static void view(Minecraft mc, boolean firstPerson) {
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.setCameraEntity(firstPerson || camera == null ? mc.player : camera);
        mc.options.hideGui = !firstPerson; // F1 would also hide the first-person hand
    }

    private static ClientAttackController.Anim anim(Minecraft mc, AttackDirection direction, WeaponCombatProfile profile) {
        ClientAttackController.Anim a = new ClientAttackController.Anim();
        a.attackId = 999;
        a.profile = profile;
        a.direction = direction;
        a.windupStart = T0;
        a.release = T0 + 500;
        a.activeMs = ServerAttackController.activeMs(profile);
        a.recoveryMs = ServerAttackController.recoveryMs(profile);
        a.yaw = mc.player.getYRot();
        a.pitch = mc.player.getXRot();
        return a;
    }

    private static void plan(Minecraft mc) {
        WeaponCombatProfile sword = WeaponProfileRegistry.of(new ItemStack(Items.IRON_SWORD));
        int id = mc.player.getId();
        net.minecraft.world.item.Item[] weapons = {Items.IRON_SWORD, Items.IRON_AXE, Items.MACE, Items.TRIDENT};
        for (net.minecraft.world.item.Item weapon : weapons) {
            WeaponCombatProfile profile = WeaponProfileRegistry.of(new ItemStack(weapon));
            String wname = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(weapon).getPath();
            for (AttackDirection direction : new AttackDirection[] {AttackDirection.RIGHT_TO_LEFT, AttackDirection.OVERHEAD, AttackDirection.STAB}) {
                if (direction.isStab() ? !profile.canStab() : !profile.canSlash()) {
                    continue;
                }
                ClientAttackController.Anim a = anim(mc, direction, profile);
                long active = a.release + ClientAttackController.RELEASE_MS;
                float follow = Math.min(0.85F * a.activeMs, 0.45F * a.recoveryMs);
                long[] times = {T0 + 70, T0 + 450, a.release + 30, active + Math.round(0.2 * a.activeMs), active + Math.round(0.5 * a.activeMs),
                        active + Math.round(0.85 * a.activeMs), active + a.activeMs + Math.round(0.6 * follow), active + a.activeMs + Math.round(0.75 * a.recoveryMs)};
                String[] names = {"1windup", "2coiled", "3release", "4active20", "5active50", "6active85", "7follow", "8recover"};
                boolean[] views = weapon == Items.IRON_SWORD ? new boolean[] {false, true} : new boolean[] {false};
                for (boolean fp : views) {
                    for (int i = 0; i < times.length; i++) {
                        long t = times[i];
                        String file = (weapon == Items.IRON_SWORD ? "anim_" : "weapon_" + wname + "_") + direction.name().toLowerCase() + (fp ? "_fp_" : "_3q_") + names[i] + ".png";
                        FRAMES.add(new Frame(file, () -> {
                            ClientGuard.debugClear();
                            mc.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(weapon));
                            ClientAttackController.debugAnim(id, a);
                            AnimClock.override = t;
                            view(mc, fp);
                        }));
                    }
                }
            }
        }
        FRAMES.add(new Frame("zz_reset_weapon.png", () -> mc.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD))));
        // the start of a wind-up, closely (rest to coil)
        ClientAttackController.Anim early = anim(mc, AttackDirection.RIGHT_TO_LEFT, sword);
        for (long dt : new long[] {10, 30, 50, 70, 110, 160}) {
            FRAMES.add(new Frame("anim_windup_3q_" + (1000 + dt) + ".png", () -> {
                ClientGuard.debugClear();
                ClientAttackController.debugAnim(id, early);
                AnimClock.override = T0 + dt;
                view(mc, false);
                RealisticDismemberment.LOGGER.info("ANIM-CHECK windup {} ms: {}", dt, net.realisticdismemberment.client.combat.WeaponAnimationController.debugPose(mc.player, 0.0F));
            }));
        }
        // stances: offensive and defensive, sword and axe, seen from the side and in first person
        for (net.minecraft.world.item.Item item : new net.minecraft.world.item.Item[] {Items.IRON_SWORD, Items.IRON_AXE}) {
            for (net.realisticdismemberment.combat.guard.Stance stance : new net.realisticdismemberment.combat.guard.Stance[] {
                    net.realisticdismemberment.combat.guard.Stance.OFFENSIVE, net.realisticdismemberment.combat.guard.Stance.DEFENSIVE}) {
                for (boolean fp : new boolean[] {false, true}) {
                    String name = "stance_" + (fp ? "fp_" : "3q_") + (item == Items.IRON_SWORD ? "sword_" : "axe_") + stance.name().toLowerCase() + ".png";
                    FRAMES.add(new Frame(name, () -> {
                        ClientGuard.debugClear();
                        ClientAttackController.debugAnim(id, null);
                        mc.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(item));
                        ClientGuard.debugStance(id, stance, T0);
                        AnimClock.override = T0 + 1000;
                        view(mc, fp);
                    }));
                }
            }
        }
        FRAMES.add(new Frame("stance_zz_reset.png", () -> {
            ClientGuard.debugStance(id, null, 0);
            mc.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
        }));
        // a zombie's overhead blow, seen by the player
        for (long dt : new long[] {150, 480, 560, 620, 760}) {
            FRAMES.add(new Frame("mob_swing_" + (1000 + dt) + ".png", () -> {
                ClientGuard.debugClear();
                ClientAttackController.debugAnim(id, null);
                Zombie z = mc.level.getEntitiesOfClass(Zombie.class, mc.player.getBoundingBox().inflate(6), Zombie::isAlive).stream().findFirst().orElse(null);
                if (z != null) {
                    ClientAttackController.Anim za = anim(mc, AttackDirection.OVERHEAD, sword);
                    za.yaw = 180.0F;
                    za.pitch = 15.0F;
                    ClientAttackController.debugAnim(z.getId(), za);
                }
                AnimClock.override = T0 + dt;
                view(mc, true);
            }));
        }
        // first person at rest: vanilla's own hand, and our pose just starting (the switch between them)
        ClientAttackController.Anim start = anim(mc, AttackDirection.RIGHT_TO_LEFT, sword);
        FRAMES.add(new Frame("anim_fp_rest_0vanilla.png", () -> {
            ClientGuard.debugClear();
            ClientAttackController.debugAnim(id, null);
            AnimClock.override = -1;
            view(mc, true);
        }));
        FRAMES.add(new Frame("anim_fp_rest_1start.png", () -> {
            ClientGuard.debugClear();
            ClientAttackController.debugAnim(id, start);
            AnimClock.override = T0 + 3;
            view(mc, true);
        }));
        // a parried blow: stopped in the middle of the active phase, bounces back
        ClientAttackController.Anim recoil = anim(mc, AttackDirection.RIGHT_TO_LEFT, sword);
        long stop = recoil.release + ClientAttackController.RELEASE_MS + recoil.activeMs / 2;
        recoil.recoilStart = stop;
        for (long dt : new long[] {0, 60, 140, 320}) {
            FRAMES.add(new Frame("anim_recoil_3q_" + dt + ".png", () -> {
                ClientGuard.debugClear();
                ClientAttackController.debugAnim(id, recoil);
                AnimClock.override = stop + dt;
                view(mc, false);
            }));
        }
        // guard: raised, then a block, a parry and a guard break
        long g0 = T0 + 50_000;
        Object[][] guard = {
                {"raise40", -1, 40L}, {"raise120", -1, 120L}, {"held", -1, 600L},
                {"block30", GuardEffectPayload.BLOCK, 30L}, {"block70", GuardEffectPayload.BLOCK, 70L}, {"block250", GuardEffectPayload.BLOCK, 250L},
                {"parry040", GuardEffectPayload.PARRY, 40L}, {"parry090", GuardEffectPayload.PARRY, 90L}, {"parry180", GuardEffectPayload.PARRY, 180L},
                {"parry300", GuardEffectPayload.PARRY, 300L}, {"parry550", GuardEffectPayload.PARRY, 550L},
                {"break60", GuardEffectPayload.BREAK, 60L}, {"break600", GuardEffectPayload.BREAK, 600L}};
        for (boolean fp : new boolean[] {false, true}) {
            for (Object[] g : guard) {
                int kind = (int) g[1];
                long dt = (long) g[2];
                FRAMES.add(new Frame("guard_" + (fp ? "fp_" : "3q_") + g[0] + ".png", () -> {
                    ClientAttackController.debugAnim(id, null);
                    ClientGuard.debugClear();
                    boolean up = kind != GuardEffectPayload.BREAK;
                    ClientGuard.debugGuard(id, up, g0);
                    long impactAt = g0 + 400;
                    if (kind >= 0) {
                        ClientGuard.debugImpact(id, kind, impactAt);
                        AnimClock.override = impactAt + dt;
                    } else {
                        AnimClock.override = g0 + dt;
                    }
                    view(mc, fp);
                }));
            }
        }
        // a zombie's guard and its parry, seen by the player
        for (Object[] g : new Object[][] {{"held", -1, 600L}, {"block40", GuardEffectPayload.BLOCK, 40L}, {"parry50", GuardEffectPayload.PARRY, 50L}}) {
            int kind = (int) g[1];
            long dt = (long) g[2];
            FRAMES.add(new Frame("guard_zombie_" + g[0] + ".png", () -> {
                ClientAttackController.debugAnim(id, null);
                ClientGuard.debugClear();
                Zombie z = mc.level.getEntitiesOfClass(Zombie.class, mc.player.getBoundingBox().inflate(6), Zombie::isAlive).stream().findFirst().orElse(null);
                if (z != null) {
                    ClientGuard.debugGuard(z.getId(), true, g0);
                    if (kind >= 0) {
                        ClientGuard.debugImpact(z.getId(), kind, g0 + 400);
                        AnimClock.override = g0 + 400 + dt;
                    } else {
                        AnimClock.override = g0 + dt;
                    }
                }
                view(mc, true);
            }));
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (!ENABLED || mc.player == null || mc.getSingleplayerServer() == null) {
            return;
        }
        ticks++;
        if (ticks == 40) {
            for (String c : new String[] {"gamerule doDaylightCycle false", "gamerule doMobSpawning false", "time set noon", "weather clear 100000",
                    "kill @e[type=!player]", "tp @s 0.5 -60 0.5 0 8", "item replace entity @s weapon.mainhand with minecraft:iron_sword",
                    "gamemode survival", "effect give @s resistance infinite 4 true",
                    "item replace entity @s armor.chest with minecraft:chainmail_chestplate", "item replace entity @s armor.legs with minecraft:iron_leggings",
                    "item replace entity @s armor.feet with minecraft:iron_boots"}) {
                command(mc, c);
            }
        }
        if (ticks == 50) {
            command(mc, "kill @e[type=!player]");
            command(mc, "summon zombie 0.5 -60 2.9 {NoAI:1b,Silent:1b,Rotation:[180f,0f],HandItems:[{id:\"minecraft:iron_sword\",count:1},{}],"
                    + "ArmorItems:[{},{},{},{id:\"leather_helmet\",count:1}]}");
            command(mc, "summon armor_stand -2.1 -60 1.1 {Invisible:1b,NoGravity:1b,Rotation:[-103f,15f]}");
        }
        if (ticks == 58) {
            command(mc, "item replace entity @e[type=zombie] weapon.mainhand with minecraft:iron_sword");
        }
        if (ticks == 70) {
            mc.player.setYRot(0.0F);
            mc.player.setXRot(8.0F);
            camera = mc.level.getEntitiesOfClass(ArmorStand.class, mc.player.getBoundingBox().inflate(6)).stream().findFirst().orElse(null);
            mc.options.chatVisibility().set(net.minecraft.world.entity.player.ChatVisiblity.HIDDEN);
            plan(mc);
            RealisticDismemberment.LOGGER.info("ANIM-CHECK {} frames, camera {}", FRAMES.size(), camera);
        }
        if (ticks < 75) {
            return;
        }
        mc.player.setYRot(0.0F);
        mc.player.setXRot(8.0F);
        if (wait > 0) {
            if (--wait == 0) {
                Frame f = FRAMES.get(frame);
                Screenshot.grab(mc.gameDirectory, f.file(), mc.getMainRenderTarget(), m -> { });
            }
            return;
        }
        frame++;
        if (frame >= FRAMES.size()) {
            AnimClock.override = -1;
            RealisticDismemberment.LOGGER.info("ANIM-CHECK done");
            mc.stop();
            frame = Integer.MAX_VALUE / 2;
            return;
        }
        FRAMES.get(frame).setup().run();
        wait = 3;
    }
}
