package net.realisticdismemberment.client.combat;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.integration.CombatAdapters;
import net.realisticdismemberment.combat.network.AttackReleasePayload;
import net.realisticdismemberment.combat.network.AttackResultPayload;
import net.realisticdismemberment.combat.network.AttackStartPayload;
import net.realisticdismemberment.combat.network.SwingPayload;
import net.realisticdismemberment.combat.server.ServerAttackController;
import net.realisticdismemberment.combat.weapons.WeaponCombatProfile;
import net.realisticdismemberment.combat.weapons.WeaponProfileRegistry;
import net.realisticdismemberment.config.ClientConfig;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.core.BodyStates;
import net.realisticdismemberment.hit.BodyFrame;
import org.jetbrains.annotations.Nullable;

/**
 * Client half of directional combat: the local attack's phases (IDLE → WINDUP → RELEASE → ACTIVE → RECOVERY), the
 * target chosen when the wind-up starts, and the swing animations of every player in view (the own swing is
 * predicted locally from the release, other players' come from the server). Only start and release are sent; the
 * server simulates the blade and reports the result.
 */
public final class ClientAttackController {
    public enum Phase { IDLE, WINDUP, RELEASE, ACTIVE, RECOVERY, RECOIL }

    /** Animation of one player's attack. Times are client milliseconds. */
    public static final class Anim {
        public int attackId;
        public WeaponCombatProfile profile;
        public AttackDirection direction;
        public long windupStart;
        public long release = -1;
        public int activeMs;
        public int recoveryMs;
        /** Centre of the swing (aim at release), degrees. */
        public float yaw;
        public float pitch;
        public boolean predicted;
        /** When the swing was stopped mid-blow (parried, staggered): the blade bounces back. -1 if not. */
        public long recoilStart = -1;
    }

    /** How long a stopped swing takes to bounce back and return to rest. */
    public static final long RECOIL_MS = 520;

    /** What the player aimed at when the wind-up started. */
    public record Aim(int targetId, @Nullable BodyPart part, float right, float up, float forward) {}

    public static final long RELEASE_MS = 50;

    private static final Map<Integer, Anim> ANIMS = new HashMap<>();
    private static final MouseMotionTracker TRACKER = new MouseMotionTracker();
    private static int nextAttackId = 1;
    @Nullable
    private static Anim local;
    @Nullable
    private static Aim aim;
    private static ItemStack startItem = ItemStack.EMPTY;
    private static boolean stabRequested;
    @Nullable
    private static AttackResultPayload lastResult;
    private static int results;

    /** Development/testing: delays this client's outgoing attack packets (simulated network latency). */
    private static final int SIMULATED_LATENCY_MS = Integer.getInteger("realisticdismemberment.simulatedLatencyMs", 0);
    private static final java.util.List<Object[]> OUTGOING = new java.util.ArrayList<>();

    private ClientAttackController() {}

    private static void send(net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        if (SIMULATED_LATENCY_MS <= 0) {
            PacketDistributor.sendToServer(payload);
        } else {
            OUTGOING.add(new Object[] {Util.getMillis() + SIMULATED_LATENCY_MS, payload});
        }
    }

    /** Sends a payload exactly as given (testing only: lets a test client send forged or repeated packets). */
    public static void sendRaw(net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        PacketDistributor.sendToServer(payload);
    }

    private static void flushOutgoing() {
        long now = AnimClock.now();
        OUTGOING.removeIf(o -> {
            if ((long) o[0] <= now) {
                PacketDistributor.sendToServer((net.minecraft.network.protocol.common.custom.CustomPacketPayload) o[1]);
                return true;
            }
            return false;
        });
    }

    // ------------------------------------------------------------------ state

    public static Phase phase(@Nullable Anim anim, long now) {
        if (anim == null) {
            return Phase.IDLE;
        }
        if (anim.recoilStart >= 0) {
            return now - anim.recoilStart < RECOIL_MS ? Phase.RECOIL : Phase.IDLE;
        }
        if (anim.release < 0) {
            return Phase.WINDUP;
        }
        long since = now - anim.release;
        if (since < RELEASE_MS) {
            return Phase.RELEASE;
        }
        if (since < RELEASE_MS + anim.activeMs) {
            return Phase.ACTIVE;
        }
        if (since < RELEASE_MS + anim.activeMs + anim.recoveryMs) {
            return Phase.RECOVERY;
        }
        return Phase.IDLE;
    }

    public static Phase localPhase() {
        return phase(local, AnimClock.now());
    }

    @Nullable
    public static Anim anim(Entity entity) {
        return ANIMS.get(entity.getId());
    }

    /** Visual checks: shows a prepared attack animation on an entity (null removes it). */
    public static void debugAnim(int entityId, @Nullable Anim anim) {
        if (anim == null) {
            ANIMS.remove(entityId);
        } else {
            ANIMS.put(entityId, anim);
        }
    }

    @Nullable
    public static Aim aim() {
        return aim;
    }

    public static MouseMotionTracker tracker() {
        return TRACKER;
    }

    @Nullable
    public static AttackResultPayload lastResult() {
        return lastResult;
    }

    public static int resultCount() {
        return results;
    }

    /** The direction the current gesture would release, for the HUD and the wind-up pose. */
    public static AttackDirection pendingDirection(WeaponCombatProfile profile) {
        if (stabRequested && profile.canStab()) {
            return AttackDirection.STAB;
        }
        AttackDirection gesture = TRACKER.direction(Util.getMillis(), ClientConfig.MINIMUM_MOUSE_GESTURE.get());
        AttackDirection chosen = gesture != null ? gesture : ClientConfig.DEFAULT_ATTACK_DIRECTION.get();
        if (chosen.isStab() && !profile.canStab()) {
            chosen = AttackDirection.LEFT_TO_RIGHT;
        }
        if (!chosen.isStab() && !profile.canSlash()) {
            chosen = AttackDirection.STAB;
        }
        return chosen;
    }

    public static void requestStab() {
        stabRequested = true;
    }

    private static int windupMin(WeaponCombatProfile p) {
        return DismembermentConfig.SPEC.isLoaded() ? ServerAttackController.windupMinMs(p) : Math.round(150 * p.windupScale());
    }

    private static int windupMax(WeaponCombatProfile p) {
        return DismembermentConfig.SPEC.isLoaded() ? ServerAttackController.windupMaxMs(p) : Math.round(700 * p.windupScale());
    }

    private static int activeMs(WeaponCombatProfile p) {
        return DismembermentConfig.SPEC.isLoaded() ? ServerAttackController.activeMs(p) : Math.round(180 * p.activeScale());
    }

    private static int recoveryMs(WeaponCombatProfile p) {
        return DismembermentConfig.SPEC.isLoaded() ? ServerAttackController.recoveryMs(p) : Math.round(350 * p.recoveryScale());
    }

    /** Whether a click with this item should start a directional attack for the local player. */
    public static boolean directionalWanted(LocalPlayer player) {
        return ClientConfig.SPEC.isLoaded() && ClientConfig.DIRECTIONAL_ATTACKS.get() && ClientConfig.COMBAT_MODE.get() != ClientConfig.CombatMode.CLASSIC
                && WeaponProfileRegistry.of(player.getMainHandItem()) != null && CombatAdapters.owner(player).directional()
                && (!DismembermentConfig.SPEC.isLoaded() || DismembermentConfig.DIRECTIONAL_ENABLED.get());
    }

    // ------------------------------------------------------------------ local attack

    /** Starts a wind-up. Returns false when the previous attack has not recovered yet. */
    public static boolean begin(Minecraft mc) {
        LocalPlayer player = mc.player;
        long now = AnimClock.now();
        if (player == null || (localPhase() != Phase.IDLE && localPhase() != Phase.RECOVERY)) {
            return false; // a new attack may chain in the recovery of the last one (a combo; the server decides)
        }
        WeaponCombatProfile profile = WeaponProfileRegistry.of(player.getMainHandItem());
        if (profile == null) {
            return false;
        }
        Anim anim = new Anim();
        anim.attackId = nextAttackId++;
        anim.profile = profile;
        anim.direction = ClientConfig.DEFAULT_ATTACK_DIRECTION.get();
        anim.windupStart = now;
        anim.yaw = player.getYRot();
        anim.pitch = player.getXRot();
        anim.predicted = true;
        local = anim;
        ANIMS.put(player.getId(), anim);
        TRACKER.reset();
        stabRequested = false;
        startItem = player.getMainHandItem().copy();
        aim = ClientConfig.COMBAT_MODE.get() == ClientConfig.CombatMode.HYBRID && ClientConfig.TARGET_LOCK.get() ? findAim(mc, player) : null;
        send(new AttackStartPayload(anim.attackId));
        return true;
    }

    /** The creature and body part under the crosshair, as an aim point in the creature's own frame. */
    @Nullable
    public static Aim findAim(Minecraft mc, LocalPlayer player) {
        double distance = ClientConfig.TARGET_LOCK_DISTANCE.get();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F);
        Vec3 end = eye.add(look.scale(distance));
        LivingEntity target = null;
        HitResult hit = mc.hitResult;
        if (hit instanceof EntityHitResult entityHit && entityHit.getEntity() instanceof LivingEntity living) {
            target = living;
        } else {
            EntityHitResult pick = net.minecraft.world.entity.projectile.ProjectileUtil.getEntityHitResult(player, eye, end,
                    player.getBoundingBox().expandTowards(look.scale(distance)).inflate(1.0), e -> e instanceof LivingEntity && e.isPickable() && !e.isSpectator(),
                    distance * distance);
            if (pick != null && pick.getEntity() instanceof LivingEntity living) {
                target = living;
            }
        }
        if (target == null || eye.distanceTo(target.getBoundingBox().getCenter()) > distance + 1.0) {
            return null;
        }
        Vec3 point = target.getBoundingBox().clip(eye, end).orElse(target.getBoundingBox().getCenter());
        BodyPart part = null;
        CreatureAdapter adapter = AdapterRegistry.find(target);
        if (adapter != null) {
            BodyState state = BodyStates.peek(target);
            BodyFrame frame = BodyFrame.of(target, adapter.layout(target), net.realisticdismemberment.behavior.BehaviorController.isProne(target));
            java.util.Set<BodyPart> missing = state == null ? java.util.Set.of() : state.severedParts();
            BodyFrame.SegmentHit h = frame.segment(eye, end, missing);
            if (h != null) {
                part = h.part();
                point = eye.add(end.subtract(eye).scale(h.fraction()));
                // aim at the middle of the part's thickness, not its surface
                point = point.add(look.scale(0.12));
            }
        }
        float[] local = net.realisticdismemberment.combat.direction.AimFrame.toLocal(target, point);
        return new Aim(target.getId(), part, local[0], local[1], local[2]);
    }

    /** Called every client tick: releases or cancels the wind-up. */
    public static void tick(Minecraft mc) {
        flushOutgoing();
        LocalPlayer player = mc.player;
        long now = AnimClock.now();
        ANIMS.entrySet().removeIf(e -> phase(e.getValue(), now) == Phase.IDLE && e.getValue().release >= 0);
        if (player == null || local == null) {
            return;
        }
        if (localPhase() == Phase.IDLE) {
            local = null;
            return;
        }
        if (localPhase() != Phase.WINDUP) {
            return;
        }
        if (!player.isAlive() || mc.screen != null || !ItemStack.isSameItem(startItem, player.getMainHandItem()) || !CombatAdapters.owner(player).directional()) {
            cancel(player, "interrupted");
            return;
        }
        long held = now - local.windupStart;
        local.direction = pendingDirection(local.profile);
        if (!mc.options.keyAttack.isDown() || held >= windupMax(local.profile)) {
            release(player, now);
        }
    }

    private static void release(LocalPlayer player, long now) {
        Anim anim = local;
        anim.direction = pendingDirection(anim.profile);
        anim.release = now;
        anim.activeMs = activeMs(anim.profile);
        anim.recoveryMs = recoveryMs(anim.profile);
        whoosh(player, anim.profile);
        Aim a = aim;
        Vec3 centre = player.getViewVector(1.0F);
        if (a != null && player.level().getEntity(a.targetId()) instanceof LivingEntity target && target.isAlive()) {
            Vec3 point = net.realisticdismemberment.combat.direction.AimFrame.toWorld(target, a.right(), a.up(), a.forward());
            Vec3 toAim = point.subtract(player.getEyePosition()).normalize();
            double angle = Math.toDegrees(Math.acos(Mth.clamp(toAim.dot(centre), -1.0, 1.0)));
            if (angle <= ClientConfig.TARGET_LOCK_ANGLE.get()) {
                centre = toAim;
            } else {
                a = null; // the view moved too far away from the locked point: release without a lock
            }
        } else {
            a = null;
        }
        float[] rotation = net.realisticdismemberment.combat.direction.AimFrame.rotation(centre);
        anim.yaw = rotation[0];
        anim.pitch = rotation[1];
        int windupMs = (int) (now - anim.windupStart);
        send(new AttackReleasePayload(anim.attackId, anim.direction.ordinal(), windupMs,
                a == null ? -1 : a.targetId(), a == null ? 0 : a.right(), a == null ? 0 : a.up(), a == null ? 0 : a.forward()));
        if (!ClientConfig.LOCAL_ANIMATION_PREDICTION.get()) {
            anim.predicted = false;
        }
    }

    public static void cancel(LocalPlayer player, String reason) {
        if (local != null) {
            stop(player.getId(), local);
            local = null;
            aim = null;
        }
    }

    /** Ends an attack's animation: a blade stopped while moving bounces back (recoil), a wind-up is just dropped. */
    private static void stop(int entityId, @Nullable Anim anim) {
        long now = AnimClock.now();
        Phase phase = phase(anim, now);
        if (anim != null && (phase == Phase.RELEASE || phase == Phase.ACTIVE)) {
            anim.recoilStart = now;
        } else {
            ANIMS.remove(entityId);
        }
    }

    /** True while the local player's attack is in a non-idle phase. */
    public static boolean busy() {
        return local != null && localPhase() != Phase.IDLE;
    }

    public static boolean windingUp() {
        return local != null && localPhase() == Phase.WINDUP;
    }

    @Nullable
    public static Anim local() {
        return local;
    }

    public static float charge() {
        if (local == null) {
            return 0.0F;
        }
        long held = (local.release >= 0 ? local.release : AnimClock.now()) - local.windupStart;
        return Mth.clamp((held - windupMin(local.profile)) / (float) (windupMax(local.profile) - windupMin(local.profile)), 0.0F, 1.0F);
    }

    // ------------------------------------------------------------------ server messages

    public static void onSwing(SwingPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.level.getEntity(payload.entityId()) instanceof LivingEntity player)) {
            return;
        }
        if (mc.player != null && player == mc.player && local != null && local.attackId == payload.attackId() && ClientConfig.LOCAL_ANIMATION_PREDICTION.get()) {
            return; // already animated locally
        }
        long now = AnimClock.now();
        if (Boolean.getBoolean("realisticdismemberment.logSwings")) {
            RealisticDismemberment.LOGGER.info("MP-CLIENT {} sees swing of {}: attack {} phase {} direction {}", mc.getUser().getName(),
                    player.getName().getString(), payload.attackId(), payload.phase(), AttackDirection.byIndex(payload.direction()));
        }
        switch (payload.phase()) {
            case SwingPayload.WINDUP -> {
                WeaponCombatProfile profile = WeaponProfileRegistry.of(player.getMainHandItem());
                if (profile == null) {
                    return;
                }
                Anim anim = new Anim();
                anim.attackId = payload.attackId();
                anim.profile = profile;
                // a player's direction is only known at the release (it is chosen during the wind-up); a mob's is chosen at once
                anim.direction = player instanceof Player || AttackDirection.byIndex(payload.direction()) == null
                        ? AttackDirection.OVERHEAD : AttackDirection.byIndex(payload.direction());
                anim.windupStart = now;
                anim.yaw = payload.yaw();
                anim.pitch = payload.pitch();
                ANIMS.put(player.getId(), anim);
            }
            case SwingPayload.RELEASE -> {
                Anim anim = ANIMS.get(player.getId());
                WeaponCombatProfile profile = WeaponProfileRegistry.of(player.getMainHandItem());
                if (anim == null || anim.attackId != payload.attackId()) {
                    if (profile == null) {
                        return;
                    }
                    anim = new Anim();
                    anim.attackId = payload.attackId();
                    anim.profile = profile;
                    anim.windupStart = now;
                    ANIMS.put(player.getId(), anim);
                }
                anim.direction = AttackDirection.byIndex(payload.direction());
                anim.yaw = payload.yaw();
                anim.pitch = payload.pitch();
                anim.activeMs = payload.activeMs();
                anim.recoveryMs = payload.recoveryMs();
                anim.release = now;
                if (!(mc.player != null && player == mc.player && local != null)) {
                    whoosh(player, anim.profile);
                }
            }
            default -> stop(player.getId(), ANIMS.get(player.getId()));
        }
    }

    /**
     * The blade cutting the air at the release: vanilla's own swing sound (the one of an attack that hits nothing),
     * lower for heavy weapons, higher for light ones.
     */
    private static void whoosh(net.minecraft.world.entity.LivingEntity entity, @Nullable WeaponCombatProfile profile) {
        if (entity.level() == null || profile == null) {
            return;
        }
        float pitch = switch (profile.type()) {
            case DAGGER -> 1.3F;
            case SWORD -> 1.1F;
            case TRIDENT -> 1.0F;
            case HALBERD -> 0.85F;
            case AXE -> 0.9F;
            case MACE -> 0.8F;
        };
        pitch *= 0.95F + entity.getRandom().nextFloat() * 0.1F;
        entity.level().playLocalSound(entity.getX(), entity.getEyeY() - 0.3, entity.getZ(), net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_NODAMAGE,
                entity instanceof Player ? net.minecraft.sounds.SoundSource.PLAYERS : net.minecraft.sounds.SoundSource.HOSTILE, 0.9F, pitch, false);
    }

    public static void onResult(AttackResultPayload payload) {
        lastResult = payload;
        results++;
        if (!payload.accepted() && local != null && local.attackId == payload.attackId() && Minecraft.getInstance().player != null) {
            cancel(Minecraft.getInstance().player, payload.detail()); // refused (no stamina, combo limit): stop the predicted swing
        }
        if (Boolean.getBoolean("realisticdismemberment.logSwings")) {
            RealisticDismemberment.LOGGER.info("MP-CLIENT {} attack {} result: accepted={} creatures={} parts={} {}", Minecraft.getInstance().getUser().getName(),
                    payload.attackId(), payload.accepted(), payload.creatures(), payload.parts(), payload.detail());
        }
        RealisticDismemberment.LOGGER.debug("Attack {} result: accepted={} creatures={} parts={} {}", payload.attackId(), payload.accepted(),
                payload.creatures(), payload.parts(), payload.detail());
    }

    public static void onLogout() {
        ANIMS.clear();
        local = null;
        aim = null;
        nextAttackId = 1;
        lastResult = null;
    }
}
