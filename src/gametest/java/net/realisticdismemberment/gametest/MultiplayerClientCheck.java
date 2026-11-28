package net.realisticdismemberment.gametest;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.detached.DetachedPartEntity;

/**
 * Client half of the multiplayer scenario (system property {@code realisticdismemberment.mpcheck=client}): logs
 * every change in the injuries this client sees and how many detached parts it renders, takes screenshots, and
 * quits once the server is gone.
 */
@EventBusSubscriber(modid = RealisticDismemberment.MOD_ID, value = Dist.CLIENT)
public final class MultiplayerClientCheck {
    private static final boolean ENABLED = "client".equals(System.getProperty("realisticdismemberment.mpcheck"));
    private static final Map<Integer, String> SEEN = new HashMap<>();
    private static final Map<Integer, String> PENDING = new HashMap<>();
    private static boolean joined;
    private static int ticks;
    private static int lastParts = -1;
    private static int attackClicksLeft;
    private static int nextClick;

    /** The server asks this client to attack with Epic Fight's own controls (a real click on the attack key). */
    @SubscribeEvent
    public static void onChat(net.neoforged.neoforge.client.event.ClientChatReceivedEvent event) {
        if (ENABLED && event.getMessage().getString().contains("RD_EF_ATTACK")) {
            attackClicksLeft = 10;
            nextClick = ticks + 20;
            RealisticDismemberment.LOGGER.info("MP-CLIENT {} starts Epic Fight attacks", Minecraft.getInstance().getUser().getName());
        }
    }

    private MultiplayerClientCheck() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ENABLED) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        String me = mc.getUser().getName();
        if (mc.level == null || mc.player == null) {
            if (joined && ++ticks > 40) {
                RealisticDismemberment.LOGGER.info("MP-CLIENT {} disconnected, stopping", me);
                mc.stop();
            }
            return;
        }
        if (!joined) {
            joined = true;
            RealisticDismemberment.LOGGER.info("MP-CLIENT {} joined", me);
        }
        ticks++;
        if (attackClicksLeft > 0 && ticks >= nextClick) {
            net.minecraft.client.KeyMapping.click(mc.options.keyAttack.getKey());
            attackClicksLeft--;
            nextClick = ticks + 12;
        }
        int parts = 0;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity instanceof DetachedPartEntity) {
                parts++;
            }
            if (entity instanceof LivingEntity living) {
                BodyState state = BodyStates.peek(living);
                if (state == null) {
                    continue;
                }
                StringBuilder sb = new StringBuilder();
                for (BodyPart part : BodyPart.values()) {
                    if (state.healthRatio(part) < 1.0F || state.condition(part).ordinal() > 0) {
                        sb.append(part.id()).append('=').append(state.condition(part)).append(' ');
                    }
                }
                String now = sb.toString().trim();
                if (!now.equals(SEEN.getOrDefault(living.getId(), ""))) {
                    SEEN.put(living.getId(), now);
                    RealisticDismemberment.LOGGER.info("MP-CLIENT {} sees {} id={} parts=[{}] states={} pose={}", me, living.getName().getString(),
                            living.getId(), now, net.realisticdismemberment.combat.CombatStates.states(living), living.getPose());
                    if (now.contains("SEVERED")) {
                        // a screenshot half a second after each new cut (frames rendered with the new state)
                        PENDING.put(ticks + 10, "mp_" + me + "_" + living.getName().getString() + "_" + ticks + ".png");
                    }
                }
            }
        }
        String file = PENDING.remove(ticks);
        if (file != null) {
            Screenshot.grab(mc.gameDirectory, file, mc.getMainRenderTarget(),
                    message -> RealisticDismemberment.LOGGER.info("MP-CLIENT {} screenshot {}", me, file));
        }
        if (parts != lastParts) {
            lastParts = parts;
            RealisticDismemberment.LOGGER.info("MP-CLIENT {} renders {} detached parts", me, parts);
        }
    }
}
