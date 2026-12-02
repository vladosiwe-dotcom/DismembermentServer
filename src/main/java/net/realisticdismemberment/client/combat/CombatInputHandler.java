package net.realisticdismemberment.client.combat;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.CalculatePlayerTurnEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.weapons.WeaponCombatProfile;
import net.realisticdismemberment.combat.weapons.WeaponProfileRegistry;
import net.realisticdismemberment.config.ClientConfig;

/**
 * Client input for directional attacks. Pressing attack with a weapon starts a wind-up instead of the vanilla click
 * (mining a block under the crosshair stays vanilla); while it is held, mouse movement is recorded as the attack
 * gesture and the camera turns more slowly (it is never frozen); the scroll wheel asks for a thrust; releasing the
 * button (or reaching the maximum wind-up) releases the attack.
 */
public final class CombatInputHandler {
    private CombatInputHandler() {}

    public static void register() {
        NeoForge.EVENT_BUS.addListener(CombatInputHandler::onClick);
        NeoForge.EVENT_BUS.addListener(CombatInputHandler::onTurn);
        NeoForge.EVENT_BUS.addListener(CombatInputHandler::onScroll);
        NeoForge.EVENT_BUS.addListener(CombatInputHandler::onTick);
        NeoForge.EVENT_BUS.addListener(WeaponAnimationController::renderFirstPerson);
        NeoForge.EVENT_BUS.addListener(CombatInputHandler::onHud);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> ClientAttackController.onLogout());
        AimSender.register();
        ClientGuard.register();
        CombatCamera.register();
    }

    private static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isAttack() || mc.player == null || !ClientAttackController.directionalWanted(mc.player)) {
            return;
        }
        if (ClientAttackController.busy() && ClientAttackController.localPhase() != ClientAttackController.Phase.RECOVERY) {
            // no vanilla attacks or mining in the middle of an own attack
            event.setCanceled(true);
            event.setSwingHand(false);
            return;
        }
        if (mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK && ClientAttackController.findAim(mc, mc.player) == null) {
            return; // mining stays vanilla
        }
        if (ClientAttackController.begin(mc)) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    private static void onTurn(CalculatePlayerTurnEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!ClientAttackController.windingUp()) {
            return;
        }
        double dx = mc.mouseHandler.accumulatedDX * ClientConfig.MOUSE_SENSITIVITY.get();
        double dy = mc.mouseHandler.accumulatedDY * ClientConfig.VERTICAL_MOUSE_SENSITIVITY.get();
        ClientAttackController.tracker().add(dx, dy, Util.getMillis());
        // vanilla turns by (0.6 s + 0.2)^3 * 8 per count: scale that factor by the damping
        double s = event.getMouseSensitivity();
        double damping = ClientConfig.CAMERA_DAMPING.get();
        double scaled = (Math.cbrt(damping) * (0.6 * s + 0.2) - 0.2) / 0.6;
        event.setMouseSensitivity(Math.max(0.0, scaled));
    }

    private static void onScroll(InputEvent.MouseScrollingEvent event) {
        if (ClientAttackController.windingUp()) {
            ClientAttackController.requestStab();
            event.setCanceled(true);
        }
    }

    private static void onTick(ClientTickEvent.Post event) {
        ClientAttackController.tick(Minecraft.getInstance());
    }

    /** Small indicator under the crosshair: aimed part while holding a weapon, chosen direction during the wind-up. */
    private static void onHud(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || !ClientAttackController.directionalWanted(mc.player)) {
            return;
        }
        GuiGraphics g = event.getGuiGraphics();
        int x = g.guiWidth() / 2;
        int y = g.guiHeight() / 2 + 10;
        String text = null;
        if (ClientAttackController.windingUp()) {
            WeaponCombatProfile profile = WeaponProfileRegistry.of(mc.player.getMainHandItem());
            AttackDirection direction = profile == null ? null : ClientAttackController.pendingDirection(profile);
            ClientAttackController.Aim aim = ClientAttackController.aim();
            text = arrow(direction) + (aim != null && aim.part() != null ? " " + aim.part().id() : "")
                    + String.format(" %d%%", Math.round(ClientAttackController.charge() * 100));
        } else if (ClientConfig.COMBAT_MODE.get() == ClientConfig.CombatMode.HYBRID) {
            ClientAttackController.Aim aim = ClientAttackController.findAim(mc, mc.player);
            if (aim != null && aim.part() != null) {
                text = aim.part().id();
            }
        }
        if (text != null) {
            g.drawCenteredString(mc.font, Component.literal(text), x, y, 0xFFE0E0E0);
        }
    }

    private static String arrow(AttackDirection direction) {
        if (direction == null) {
            return "?";
        }
        return switch (direction) {
            case LEFT_TO_RIGHT -> "→";
            case RIGHT_TO_LEFT -> "←";
            case OVERHEAD -> "↓";
            case UPPERCUT -> "↑";
            case DIAGONAL_DOWN_RIGHT -> "↘";
            case DIAGONAL_DOWN_LEFT -> "↙";
            case DIAGONAL_UP_RIGHT -> "↗";
            case DIAGONAL_UP_LEFT -> "↖";
            case STAB -> "•";
        };
    }
}
