package net.realisticdismemberment.client.combat;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.realisticdismemberment.combat.guard.GuardEffectPayload;
import net.realisticdismemberment.combat.guard.GuardInputPayload;
import net.realisticdismemberment.combat.guard.GuardSyncPayload;
import net.realisticdismemberment.registry.ModRegistries;

/**
 * Client side of guarding: the use key held with a weapon raises the guard (predicted locally, confirmed by the
 * server, which also times the parry window), the guard state of every visible creature for the block pose, the
 * stamina bar, and the sparks and sounds of blocks, parries and broken guards.
 */
public final class ClientGuard {
    private record Remote(int flags, int stamina) {}

    private static final Map<Integer, Remote> STATES = new HashMap<>();
    private static boolean sentBlocking;
    private static boolean localBlocking;
    /** Per entity: whether its guard is up and since when (client ms), for the raise/lower transition. */
    private record Change(boolean up, long at) {}
    private static final Map<Integer, Change> CHANGES = new HashMap<>();
    /** Per entity: the last block/parry/break it made and when (client ms), for the reaction animation. */
    public record Impact(int kind, long at) {}
    private static final Map<Integer, Impact> IMPACTS = new HashMap<>();
    private static final long RAISE_MS = 120;
    /** The stance key (default R): cycles neutral, offensive, defensive. */
    public static final net.minecraft.client.KeyMapping STANCE_KEY = new net.minecraft.client.KeyMapping("key.realisticdismemberment.stance",
            com.mojang.blaze3d.platform.InputConstants.KEY_R, "key.categories.realisticdismemberment");
    /** Per entity: the stance it had before the last change and when it changed, for the transition. */
    private record StanceChange(net.realisticdismemberment.combat.guard.Stance from, long at) {}
    private static final Map<Integer, StanceChange> STANCE_CHANGES = new HashMap<>();
    private static final Map<Integer, net.realisticdismemberment.combat.guard.Stance> DEBUG_STANCE = new HashMap<>();
    private static final long STANCE_MS = 260;
    private static int pruneTimer;
    private static final long LOWER_MS = 170;

    private ClientGuard() {}

    public static void register() {
        NeoForge.EVENT_BUS.addListener(ClientGuard::onUse);
        NeoForge.EVENT_BUS.addListener(ClientGuard::onTick);
        NeoForge.EVENT_BUS.addListener(ClientGuard::onHud);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            STATES.clear();
            CHANGES.clear();
            IMPACTS.clear();
            STANCE_CHANGES.clear();
            sentBlocking = false;
            localBlocking = false;
        });
    }

    /** True when the guard is the use key's job for this item (weapons without a use action of their own). */
    private static boolean guardItem(Minecraft mc) {
        return mc.player != null && ClientAttackController.directionalWanted(mc.player)
                && mc.player.getMainHandItem().getUseAnimation() == UseAnim.NONE;
    }

    private static void onUse(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isUseItem() || event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND || !guardItem(mc)) {
            return;
        }
        if (mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK && mc.player.getMainHandItem().getItem() instanceof net.minecraft.world.item.DiggerItem) {
            return; // using a tool on a block (an axe stripping a log) stays vanilla
        }
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    private static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) {
            return;
        }
        // looking at a block only matters for tools that do something to it (an axe strips a log); a sword guards anyway
        while (STANCE_KEY.consumeClick()) {
            if (guardItem(mc) && mc.getConnection().hasChannel(net.realisticdismemberment.combat.guard.StancePayload.TYPE)) {
                PacketDistributor.sendToServer(new net.realisticdismemberment.combat.guard.StancePayload(stance(mc.player).next().ordinal()));
            }
        }
        if (++pruneTimer >= 100) {
            // forget creatures that are gone and reactions long over
            pruneTimer = 0;
            long now = AnimClock.now();
            IMPACTS.values().removeIf(i -> now - i.at() > 5000);
            CHANGES.values().removeIf(c -> now - c.at() > 5000);
            STANCE_CHANGES.values().removeIf(c -> now - c.at() > 5000);
            STATES.keySet().removeIf(id -> mc.level != null && mc.level.getEntity(id) == null);
        }
        boolean blockLooked = mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK
                && mc.player.getMainHandItem().getItem() instanceof net.minecraft.world.item.DiggerItem;
        boolean want = guardItem(mc) && mc.screen == null && mc.options.keyUse.isDown() && !blockLooked
                && (STATES.getOrDefault(mc.player.getId(), new Remote(0, 255)).flags() & GuardSyncPayload.BROKEN) == 0;
        if (want && ClientAttackController.windingUp()) {
            ClientAttackController.cancel(mc.player, "feint into guard"); // raising the guard drops the wind-up
        }
        if (ClientAttackController.busy()) {
            want = false; // attacking lowers the guard
        }
        if (want != localBlocking) {
            CHANGES.put(mc.player.getId(), new Change(want, AnimClock.now()));
        }
        localBlocking = want;
        if (want != sentBlocking && mc.getConnection().hasChannel(GuardInputPayload.TYPE)) {
            PacketDistributor.sendToServer(new GuardInputPayload(want));
            sentBlocking = want;
        }
    }

    public static void onSync(GuardSyncPayload payload) {
        Remote before = STATES.put(payload.entityId(), new Remote(payload.flags(), payload.stamina()));
        int oldStance = before == null ? 0 : (before.flags() >> GuardSyncPayload.STANCE_SHIFT) & 3;
        int newStance = (payload.flags() >> GuardSyncPayload.STANCE_SHIFT) & 3;
        if (oldStance != newStance) {
            STANCE_CHANGES.put(payload.entityId(), new StanceChange(net.realisticdismemberment.combat.guard.Stance.byIndex(oldStance), AnimClock.now()));
        }
        boolean up = (payload.flags() & GuardSyncPayload.BLOCKING) != 0;
        boolean wasUp = before != null && (before.flags() & GuardSyncPayload.BLOCKING) != 0;
        Minecraft mc = Minecraft.getInstance();
        if (up != wasUp && (mc.player == null || payload.entityId() != mc.player.getId())) {
            CHANGES.put(payload.entityId(), new Change(up, AnimClock.now()));
        }
    }

    /**
     * How far the entity's guard is raised, 0..1, eased: it snaps up (with a small overshoot, like a weapon brought
     * up hard and stopped) and sinks down more slowly.
     */
    public static float guardBlend(Entity entity) {
        boolean up = isBlocking(entity);
        Change c = CHANGES.get(entity.getId());
        if (c == null || c.up() != up) {
            return up ? 1.0F : 0.0F;
        }
        long since = AnimClock.now() - c.at();
        if (up) {
            float t = Math.min(1.0F, since / (float) RAISE_MS);
            float back = 1.4F;
            float u = t - 1.0F;
            return 1.0F + (back + 1.0F) * u * u * u + back * u * u; // ease-out-back
        }
        float t = Math.min(1.0F, since / (float) LOWER_MS);
        return 1.0F - t * t * (3.0F - 2.0F * t);
    }

    /** The entity's latest guard reaction, or null. */
    @org.jetbrains.annotations.Nullable
    public static Impact impact(Entity entity) {
        return IMPACTS.get(entity.getId());
    }

    /** Visual checks: forced guard states (entity id to raised), taking precedence over the real ones. */
    private static final Map<Integer, Boolean> DEBUG_GUARD = new HashMap<>();

    /** Visual checks: raises or lowers an entity's drawn guard at a given animation time. */
    public static void debugGuard(int entityId, boolean up, long at) {
        DEBUG_GUARD.put(entityId, up);
        CHANGES.put(entityId, new Change(up, at));
    }

    /** Visual checks: a guard reaction (GuardEffectPayload kind) at a given animation time; kind &lt; 0 clears it. */
    public static void debugImpact(int entityId, int kind, long at) {
        if (kind < 0) {
            IMPACTS.remove(entityId);
        } else {
            IMPACTS.put(entityId, new Impact(kind, at));
        }
    }

    /** Visual checks: forces an entity's drawn stance (null clears), changed at a given animation time. */
    public static void debugStance(int entityId, @org.jetbrains.annotations.Nullable net.realisticdismemberment.combat.guard.Stance stance, long at) {
        if (stance == null) {
            DEBUG_STANCE.remove(entityId);
            STANCE_CHANGES.remove(entityId);
        } else {
            DEBUG_STANCE.put(entityId, stance);
            STANCE_CHANGES.put(entityId, new StanceChange(net.realisticdismemberment.combat.guard.Stance.NEUTRAL, at));
        }
    }

    /** The entity's stance as the server last sent it. */
    public static net.realisticdismemberment.combat.guard.Stance stance(Entity entity) {
        var forced = DEBUG_STANCE.get(entity.getId());
        if (forced != null) {
            return forced;
        }
        Remote r = STATES.get(entity.getId());
        return r == null ? net.realisticdismemberment.combat.guard.Stance.NEUTRAL
                : net.realisticdismemberment.combat.guard.Stance.byIndex((r.flags() >> GuardSyncPayload.STANCE_SHIFT) & 3);
    }

    /** The stance just left and how far the change to the current one has gone (0..1, eased). */
    public static float stanceProgress(Entity entity) {
        StanceChange c = STANCE_CHANGES.get(entity.getId());
        if (c == null) {
            return 1.0F;
        }
        float t = Math.min(1.0F, (AnimClock.now() - c.at()) / (float) STANCE_MS);
        return t * t * (3.0F - 2.0F * t);
    }

    public static net.realisticdismemberment.combat.guard.Stance previousStance(Entity entity) {
        StanceChange c = STANCE_CHANGES.get(entity.getId());
        return c == null ? stance(entity) : c.from();
    }

    public static void debugClear() {
        DEBUG_GUARD.clear();
        IMPACTS.clear();
        CHANGES.clear();
    }

    public static boolean isBlocking(Entity entity) {
        Boolean forced = DEBUG_GUARD.get(entity.getId());
        if (forced != null) {
            return forced;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && entity == mc.player) {
            return localBlocking;
        }
        Remote r = STATES.get(entity.getId());
        return r != null && (r.flags() & GuardSyncPayload.BLOCKING) != 0;
    }

    public static void onEffect(GuardEffectPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        CombatCamera.onGuardEffect(payload);
        IMPACTS.put(payload.entityId(), new Impact(payload.kind(), AnimClock.now()));
        var level = mc.level;
        double x = payload.x();
        double y = payload.y();
        double z = payload.z();
        var random = level.getRandom();
        switch (payload.kind()) {
            case GuardEffectPayload.PARRY -> {
                level.playLocalSound(x, y, z, ModRegistries.SOUND_PARRY.get(), SoundSource.PLAYERS, 1.0F, 0.95F + random.nextFloat() * 0.1F, false);
                // a burst of sparks thrown out in a ring, a flash and the clash of the blades
                for (int i = 0; i < 28; i++) {
                    double a = random.nextDouble() * Math.PI * 2.0;
                    double speed = 0.25 + random.nextDouble() * 0.3;
                    level.addParticle(ParticleTypes.ELECTRIC_SPARK, x, y, z, Math.cos(a) * speed, random.nextGaussian() * 0.15 + 0.12, Math.sin(a) * speed);
                }
                for (int i = 0; i < 8; i++) {
                    level.addParticle(ParticleTypes.CRIT, x, y, z, random.nextGaussian() * 0.4, random.nextGaussian() * 0.3 + 0.2, random.nextGaussian() * 0.4);
                }
                level.addParticle(ParticleTypes.FLASH, x, y, z, 0, 0, 0);
                level.addParticle(ParticleTypes.SWEEP_ATTACK, x, y, z, 0, 0, 0);
                // vanilla layers: the shield's clang (the parry event) and a light anvil ring on top of it
                level.playLocalSound(x, y, z, net.minecraft.sounds.SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.2F, 2.0F, false);
            }
            case GuardEffectPayload.BLOCK -> {
                level.playLocalSound(x, y, z, ModRegistries.SOUND_BLOCK.get(), SoundSource.PLAYERS, 0.9F, 0.9F + random.nextFloat() * 0.2F, false);
                for (int i = 0; i < 6; i++) {
                    level.addParticle(ParticleTypes.CRIT, x, y, z, random.nextGaussian() * 0.2, random.nextGaussian() * 0.2, random.nextGaussian() * 0.2);
                }
            }
            default -> {
                level.playLocalSound(x, y, z, ModRegistries.SOUND_GUARD_BREAK.get(), SoundSource.PLAYERS, 1.0F, 0.9F, false);
                for (int i = 0; i < 10; i++) {
                    level.addParticle(ParticleTypes.CRIT, x, y, z, random.nextGaussian() * 0.3, random.nextGaussian() * 0.3, random.nextGaussian() * 0.3);
                    level.addParticle(ParticleTypes.SMOKE, x, y, z, random.nextGaussian() * 0.05, 0.05, random.nextGaussian() * 0.05);
                }
            }
        }
    }

    /** Stamina bar above the hotbar while it is not full or the guard is up; red when the guard is broken. */
    private static void onHud(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || !ClientAttackController.directionalWanted(mc.player)) {
            return;
        }
        Remote r = STATES.get(mc.player.getId());
        var stance = stance(mc.player);
        if (r == null || (r.stamina() >= 255 && !localBlocking && stance == net.realisticdismemberment.combat.guard.Stance.NEUTRAL)) {
            return;
        }
        GuiGraphics g = event.getGuiGraphics();
        int width = 80;
        int x = g.guiWidth() / 2 - width / 2;
        int y = g.guiHeight() - 60;
        boolean broken = (r.flags() & GuardSyncPayload.BROKEN) != 0;
        g.fill(x - 1, y - 1, x + width + 1, y + 4, 0xA0000000);
        g.fill(x, y, x + Math.round(width * r.stamina() / 255.0F), y + 3, broken ? 0xFFD03030 : localBlocking ? 0xFF7FB0FF : 0xFFE0C040);
        if (stance != net.realisticdismemberment.combat.guard.Stance.NEUTRAL) {
            var label = net.minecraft.network.chat.Component.translatable("stance.realisticdismemberment." + stance.name().toLowerCase());
            int color = stance == net.realisticdismemberment.combat.guard.Stance.OFFENSIVE ? 0xFFFF7050 : 0xFF70B0FF;
            g.drawString(mc.font, label, x + width + 5, y - 3, color);
        }
    }
}
