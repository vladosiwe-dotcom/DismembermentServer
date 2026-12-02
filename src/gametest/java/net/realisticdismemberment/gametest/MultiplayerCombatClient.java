package net.realisticdismemberment.gametest;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.client.combat.ClientAttackController;
import net.realisticdismemberment.combat.direction.AimFrame;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.network.AttackReleasePayload;
import net.realisticdismemberment.combat.network.AttackStartPayload;

/**
 * Multiplayer client half of the directional combat scenario: on a chat order from the server ({@code RD_DIR <part>
 * <direction>}) this client really attacks, through the attack key and raw mouse counts, like {@link CombatInputCheck};
 * {@code RD_FORGE} makes it send forged and repeated packets the server must refuse.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID, value = Dist.CLIENT)
public final class MultiplayerCombatClient {
    private static final boolean ENABLED = "client".equals(System.getProperty("realisticdismemberment.mpcheck"));
    private static BodyPart aim;
    private static AttackDirection direction;
    private static int step = -1;
    private static int efStep = -1;
    private static int efClicks;
    /** Attacks go at the other player instead of the zombie (guard scenario). */
    private static boolean pvp;
    /** Ticks left to hold the use key (the guard). */
    private static int guardTicks;

    private MultiplayerCombatClient() {}

    @SubscribeEvent
    public static void onChat(ClientChatReceivedEvent event) {
        if (!ENABLED) {
            return;
        }
        String text = event.getMessage().getString();
        Minecraft mc = Minecraft.getInstance();
        if (text.contains("RD_EFHIT ")) {
            String[] parts = text.substring(text.indexOf("RD_EFHIT ")).split(" ");
            aim = BodyPart.valueOf(parts[1]);
            efClicks = Integer.parseInt(parts[2]);
            efStep = 0;
            RealisticDismemberment.LOGGER.info("MP-CLIENT {} attacks with Epic Fight aiming at {}", mc.getUser().getName(), aim);
        } else if (text.contains("RD_FORGE_AIM")) {
            Zombie zombie = target(mc);
            if (zombie != null) {
                // the player looks at the zombie's legs but claims its head, then claims an arm that is already cut off
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(new net.realisticdismemberment.combat.aim.AimPayload(zombie.getId(), BodyPart.HEAD.ordinal()));
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(new net.realisticdismemberment.combat.aim.AimPayload(zombie.getId(), BodyPart.LEFT_FOREARM.ordinal()));
                RealisticDismemberment.LOGGER.info("MP-CLIENT {} sent forged aim reports", mc.getUser().getName());
            }
        } else if (text.contains("RD_GUARD ")) {
            guardTicks = Integer.parseInt(text.substring(text.indexOf("RD_GUARD ")).split(" ")[1]);
            KeyMapping.set(mc.options.keyUse.getKey(), true);
            RealisticDismemberment.LOGGER.info("MP-CLIENT {} raises its guard for {} ticks", mc.getUser().getName(), guardTicks);
        } else if (text.contains("RD_PVP ")) {
            String[] parts = text.substring(text.indexOf("RD_PVP ")).split(" ");
            pvp = true;
            aim = BodyPart.valueOf(parts[1]);
            direction = AttackDirection.valueOf(parts[2]);
            step = 0;
            RealisticDismemberment.LOGGER.info("MP-CLIENT {} attacks the other player's {} with {}", mc.getUser().getName(), aim, direction);
        } else if (text.contains("RD_DIR ")) {
            String[] parts = text.substring(text.indexOf("RD_DIR ")).split(" ");
            aim = BodyPart.valueOf(parts[1]);
            direction = AttackDirection.valueOf(parts[2]);
            step = 0;
            RealisticDismemberment.LOGGER.info("MP-CLIENT {} attacks {} with {}", mc.getUser().getName(), aim, direction);
        } else if (text.contains("RD_FORGE_EF")) {
            // in Epic Fight battle mode: a directional start the server must refuse
            ClientAttackController.sendRaw(new AttackStartPayload(900000));
            RealisticDismemberment.LOGGER.info("MP-CLIENT {} sent a directional start while in Epic Fight mode", mc.getUser().getName());
        } else if (text.contains("RD_FORGE")) {
            Zombie zombie = target(mc);
            int id = zombie == null ? -1 : zombie.getId();
            // a repeated (old) attack id, a release that was never started, an absurd wind-up for a fresh attack
            ClientAttackController.sendRaw(new AttackStartPayload(1));
            ClientAttackController.sendRaw(new AttackReleasePayload(777777, AttackDirection.OVERHEAD.ordinal(), 300, id, 0, 1, 0));
            ClientAttackController.sendRaw(new AttackStartPayload(800000));
            ClientAttackController.sendRaw(new AttackReleasePayload(800000, AttackDirection.STAB.ordinal(), 600000, id, 0, 1.2F, 0));
            RealisticDismemberment.LOGGER.info("MP-CLIENT {} sent forged packets", mc.getUser().getName());
        }
    }

    private static Zombie target(Minecraft mc) {
        return mc.level.getEntitiesOfClass(Zombie.class, mc.player.getBoundingBox().inflate(8)).stream().findFirst().orElse(null);
    }

    private static LivingEntity victim(Minecraft mc) {
        if (pvp) {
            return mc.level.players().stream().filter(p -> p != mc.player).findFirst().orElse(null);
        }
        return target(mc);
    }

    private static void aimAt(Minecraft mc) {
        LivingEntity zombie = target(mc);
        if (zombie != null) {
            var point = CombatInputCheck.AimTargets.zone(zombie, aim);
            float[] rotation = AimFrame.rotation(point.subtract(mc.player.getEyePosition()));
            mc.player.setYRot(rotation[0]);
            mc.player.setXRot(rotation[1]);
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (ENABLED && efStep >= 0 && mc.player != null) {
            // Epic Fight battle mode: aim, then a real click on the attack key (Epic Fight plays its own attack)
            efStep++;
            if (efStep % 14 == 2) {
                aimAt(mc);
            }
            if (efStep % 14 == 5) {
                KeyMapping.click(mc.options.keyAttack.getKey());
            }
            if (efStep > efClicks * 14) {
                efStep = -1;
            }
        }
        if (ENABLED && guardTicks > 0 && mc.player != null && --guardTicks == 0) {
            KeyMapping.set(mc.options.keyUse.getKey(), false);
            RealisticDismemberment.LOGGER.info("MP-CLIENT {} lowers its guard", mc.getUser().getName());
        }
        if (!ENABLED || step < 0 || mc.player == null) {
            return;
        }
        step++;
        LivingEntity zombie = victim(mc);
        if (step == 2 && zombie != null) {
            var point = CombatInputCheck.AimTargets.zone(zombie, aim);
            float[] rotation = AimFrame.rotation(point.subtract(mc.player.getEyePosition()));
            mc.player.setYRot(rotation[0]);
            mc.player.setXRot(rotation[1]);
        }
        if (step == 5) {
            KeyMapping.click(mc.options.keyAttack.getKey());
            KeyMapping.set(mc.options.keyAttack.getKey(), true);
        }
        if (step > 6 && step <= 14) {
            mc.mouseHandler.accumulatedDX += direction.sx() * 9.0;
            mc.mouseHandler.accumulatedDY += direction.sy() * 9.0;
        }
        if (step == 18) {
            KeyMapping.set(mc.options.keyAttack.getKey(), false);
            step = -1;
        }
    }
}
