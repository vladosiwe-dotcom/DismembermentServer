package net.realisticdismemberment.client.combat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.realisticdismemberment.combat.aim.AimPayload;
import org.jetbrains.annotations.Nullable;

/**
 * With Epic Fight, the crosshair chooses the body part the player wants to hit (desiredTargetZone): the client reports
 * the creature and part under the crosshair (only parts that still exist) when it changes, every half second while
 * aiming, and when the attack key is pressed. The server validates the report and uses it only if Epic Fight's real
 * attack crosses that part. The part's name is shown under the crosshair.
 */
public final class AimSender {
    private static int lastTarget = -2;
    private static int lastPart = -2;
    private static int sinceSent;
    @Nullable
    private static ClientAttackController.Aim current;

    private AimSender() {}

    public static void register() {
        NeoForge.EVENT_BUS.addListener(AimSender::onTick);
        NeoForge.EVENT_BUS.addListener(AimSender::onClick);
        NeoForge.EVENT_BUS.addListener(AimSender::onHud);
    }

    private static boolean active() {
        return net.neoforged.fml.ModList.get().isLoaded("epicfight");
    }

    private static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!active() || mc.player == null || mc.getConnection() == null) {
            return;
        }
        current = mc.player.isAlive() ? ClientAttackController.findAim(mc, mc.player) : null;
        sinceSent++;
        int target = current == null || current.part() == null ? -1 : current.targetId();
        int part = current == null || current.part() == null ? -1 : current.part().ordinal();
        if (target != lastTarget || part != lastPart || (target >= 0 && sinceSent >= 10)) {
            send(target, part);
        }
    }

    /** Right when an attack starts, the server gets the freshest aim (the click is left to Epic Fight). */
    private static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (active() && event.isAttack() && mc.player != null && current != null && current.part() != null && sinceSent > 0) {
            send(current.targetId(), current.part().ordinal());
        }
    }

    private static void send(int target, int part) {
        if (Minecraft.getInstance().getConnection() != null && Minecraft.getInstance().getConnection().hasChannel(AimPayload.TYPE)) {
            PacketDistributor.sendToServer(new AimPayload(target, part));
        }
        lastTarget = target;
        lastPart = part;
        sinceSent = 0;
    }

    private static void onHud(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!active() || mc.options.hideGui || current == null || current.part() == null) {
            return;
        }
        GuiGraphics g = event.getGuiGraphics();
        g.drawCenteredString(mc.font, Component.literal(current.part().id()), g.guiWidth() / 2, g.guiHeight() / 2 + 10, 0xFFE0E0E0);
    }
}
