package net.realisticdismemberment.client.combat;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.guard.GuardEffectPayload;
import net.realisticdismemberment.config.ClientConfig;

/**
 * The camera's part in a fight (first person): it sways with the player's own swing (rolls with a horizontal cut, dips
 * with an overhead one), shakes on blocks, parries and broken guards, and a parry flashes the screen and freezes the
 * combat animations for a moment ({@link AnimClock#hitStop}). Switched off with {@code cameraMotion}.
 */
public final class CombatCamera {
    private static float trauma;
    private static long lastUpdate;
    private static float flash;

    private CombatCamera() {}

    public static void register() {
        NeoForge.EVENT_BUS.addListener(CombatCamera::onCamera);
        NeoForge.EVENT_BUS.addListener(CombatCamera::onHud);
    }

    private static boolean enabled() {
        return ClientConfig.CAMERA_MOTION.get();
    }

    /** A guard effect happened: shake, flash and hit-stop if the local player took part in it. */
    public static void onGuardEffect(GuardEffectPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        boolean defender = payload.entityId() == mc.player.getId();
        boolean near = mc.player.getEyePosition().distanceTo(new Vec3(payload.x(), payload.y(), payload.z())) < 3.5;
        if (!defender && !near) {
            return;
        }
        switch (payload.kind()) {
            case GuardEffectPayload.PARRY -> {
                AnimClock.hitStop(defender ? 90 : 110);
                add(defender ? 0.5F : 0.75F);
                flash = Math.max(flash, defender ? 1.0F : 0.6F);
            }
            case GuardEffectPayload.BLOCK -> add(defender ? 0.3F : 0.15F);
            default -> {
                AnimClock.hitStop(60);
                add(defender ? 0.85F : 0.3F);
            }
        }
    }

    private static void add(float amount) {
        decay();
        trauma = Math.min(1.0F, trauma + amount);
    }

    private static void decay() {
        long now = Util.getMillis();
        float dt = Math.min(0.2F, (now - lastUpdate) / 1000.0F);
        lastUpdate = now;
        trauma = Math.max(0.0F, trauma - dt * 2.2F);
        flash = Math.max(0.0F, flash - dt * 6.0F);
    }

    private static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !enabled() || !mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        decay();
        float roll = 0.0F;
        float pitch = 0.0F;
        float yaw = 0.0F;
        // shake: smooth noise scaled by trauma squared (small hits barely move, big ones a lot)
        if (trauma > 0.0F) {
            float s = trauma * trauma;
            double t = Util.getMillis() / 1000.0;
            roll += s * 4.0F * (float) Math.sin(t * 47.0);
            pitch += s * 2.5F * (float) Math.sin(t * 39.0 + 1.3);
            yaw += s * 2.5F * (float) Math.sin(t * 43.0 + 2.1);
        }
        // sway with the own swing: the view leans into the blow
        ClientAttackController.Anim a = ClientAttackController.anim(mc.player);
        if (a != null && a.direction != null) {
            long now = AnimClock.now();
            ClientAttackController.Phase phase = ClientAttackController.phase(a, now);
            float amount = 0.0F;
            if (phase == ClientAttackController.Phase.ACTIVE || phase == ClientAttackController.Phase.RELEASE) {
                float t = (now - a.release) / (float) Math.max(1, ClientAttackController.RELEASE_MS + a.activeMs);
                amount = Mth.sin(Mth.clamp(t, 0.0F, 1.0F) * Mth.PI);
            } else if (phase == ClientAttackController.Phase.WINDUP && a.release < 0) {
                amount = -0.35F * Math.min(1.0F, (now - a.windupStart) / 200.0F); // drawn back the other way
            }
            AttackDirection d = a.direction;
            if (d.isStab()) {
                pitch += 1.2F * amount;
            } else {
                roll += -d.sx() * 2.6F * amount;
                pitch += d.sy() * 1.8F * amount;
                yaw += d.sx() * 0.8F * amount;
            }
        }
        event.setRoll(event.getRoll() + roll);
        event.setPitch(event.getPitch() + pitch);
        event.setYaw(event.getYaw() + yaw);
    }

    /** The flash of a parry: a brief white veil over the view. */
    private static void onHud(RenderGuiEvent.Post event) {
        if (flash <= 0.01F || !enabled()) {
            return;
        }
        var g = event.getGuiGraphics();
        int alpha = Math.round(Mth.clamp(flash, 0.0F, 1.0F) * 70.0F);
        g.fill(0, 0, g.guiWidth(), g.guiHeight(), (alpha << 24) | 0xFFFFFF);
    }
}
