package net.realisticdismemberment.combat.server;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.combat.CombatStates;
import net.realisticdismemberment.combat.collision.WeaponCollisionSystem;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.direction.SwingTrajectory;
import net.realisticdismemberment.combat.guard.Guard;
import net.realisticdismemberment.combat.network.SwingPayload;
import net.realisticdismemberment.combat.weapons.WeaponCombatProfile;
import net.realisticdismemberment.combat.weapons.WeaponProfileRegistry;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.hit.AttackType;
import net.realisticdismemberment.hit.HitInfo;
import net.realisticdismemberment.hit.HitShape;
import org.jetbrains.annotations.Nullable;

/**
 * Directional melee for armed humanoid mobs: the same kind of blow players make, so players can read, dodge, block and
 * parry it.
 * <p>
 * When the mob's AI decides to hit (vanilla {@code Mob#doHurtTarget}, called by its melee goal), the instant hit is
 * replaced by a swing: a visible wind-up (longer than a player's, {@code mobCombat.windupMultiplier}) during which the
 * mob keeps facing its target, a release aimed at where the target is then, and an active phase whose blade is swept
 * with {@link WeaponCollisionSystem} like a player's. Only a creature the blade really touches is hit, by the mob's own
 * vanilla {@code doHurtTarget} (its damage, enchantments, fire, wither...) inside {@link DirectionalHits#strike}, so the
 * contact point decides the body part and the guard system sees the blow. A parry or a stagger stops the swing.
 * Mobs of the same kind (all hostile mobs) are not hit by each other's blades unless one is the other's target.
 */
public final class MobAttackController {
    /** Mob types that fight with directional blows when they hold a weapon with a combat profile. */
    public static final TagKey<EntityType<?>> DIRECTIONAL_MOBS = TagKey.create(Registries.ENTITY_TYPE, RealisticDismemberment.id("directional_melee"));

    private static final class Swing {
        final int id;
        final AttackDirection direction;
        final WeaponCombatProfile profile;
        final LivingEntity target;
        final long releaseTick;
        long activeStart = Long.MAX_VALUE;
        int activeTicks;
        long endTick = Long.MAX_VALUE;
        Vec3 centre;
        double focus;
        final Set<Integer> struck = new HashSet<>();
        final Set<Integer> stopped = new HashSet<>();

        Swing(int id, AttackDirection direction, WeaponCombatProfile profile, LivingEntity target, long releaseTick) {
            this.id = id;
            this.direction = direction;
            this.profile = profile;
            this.target = target;
            this.releaseTick = releaseTick;
        }
    }

    private static final Map<Mob, Swing> SWINGS = new WeakHashMap<>();
    private static int nextId = 2_000_000;
    /** The mob whose blade is hitting right now: its doHurtTarget is let through. */
    @Nullable
    private static Mob striking;
    /** Statistics for tests: started, struck, stopped (parried or interrupted). */
    public static final int[] STATS = new int[3];

    private MobAttackController() {}

    /** True when this mob attacks with directional blows. */
    public static boolean eligible(Mob mob) {
        return DismembermentConfig.active() && DismembermentConfig.MOB_DIRECTIONAL_ATTACKS.get() && DismembermentConfig.DIRECTIONAL_ENABLED.get()
                && !net.neoforged.fml.ModList.get().isLoaded("epicfight") && mob.getType().is(DIRECTIONAL_MOBS)
                && WeaponProfileRegistry.of(mob.getMainHandItem()) != null;
    }

    /** True for a mob type that fights with directional blows once armed (the type tag; stays false next to Epic Fight). */
    public static boolean eligibleType(Mob mob) {
        return DismembermentConfig.active() && DismembermentConfig.MOB_DIRECTIONAL_ATTACKS.get()
                && !net.neoforged.fml.ModList.get().isLoaded("epicfight") && mob.getType().is(DIRECTIONAL_MOBS);
    }

    /** Tick of the release of the mob's current blow, or -1 (tests). */
    public static long releaseTick(Mob mob) {
        Swing swing = SWINGS.get(mob);
        return swing == null ? -1 : swing.releaseTick;
    }

    public static boolean swinging(LivingEntity mob) {
        return mob instanceof Mob m && SWINGS.containsKey(m);
    }

    /**
     * Called instead of the mob's instant melee hit. Returns true when the vanilla hit must not happen (a swing was
     * started or is already running), false to let it through (not a directional mob, or our own strike).
     */
    public static boolean intercept(Mob mob, Entity target) {
        if (mob.level().isClientSide || mob == striking || !eligible(mob) || !(target instanceof LivingEntity living)) {
            return false;
        }
        if (SWINGS.containsKey(mob) || CombatStates.preventsAttack(mob) || Guard.isBlocking(mob)) {
            return true;
        }
        WeaponCombatProfile profile = WeaponProfileRegistry.of(mob.getMainHandItem());
        if (!Guard.spend(mob, DismembermentConfig.LIGHT_ATTACK_STAMINA.get().floatValue())) {
            return true; // out of breath: no blow this time
        }
        start(mob, living, profile, chooseDirection(mob.getRandom(), profile));
        return true;
    }

    private static AttackDirection chooseDirection(RandomSource random, WeaponCombatProfile profile) {
        float r = random.nextFloat();
        if (profile.canStab() && (!profile.canSlash() || r < 0.18F)) {
            return AttackDirection.STAB;
        }
        AttackDirection[] slashes = {AttackDirection.RIGHT_TO_LEFT, AttackDirection.LEFT_TO_RIGHT, AttackDirection.OVERHEAD,
                AttackDirection.DIAGONAL_DOWN_LEFT, AttackDirection.DIAGONAL_DOWN_RIGHT, AttackDirection.RIGHT_TO_LEFT, AttackDirection.OVERHEAD};
        return slashes[random.nextInt(slashes.length)];
    }

    /** Starts a blow (public for tests). */
    public static void start(Mob mob, LivingEntity target, WeaponCombatProfile profile, AttackDirection direction) {
        long now = mob.level().getGameTime();
        Guard.setBlocking(mob, false);
        float windupMs = ServerAttackController.windupMinMs(profile) * DismembermentConfig.MOB_WINDUP_MULTIPLIER.get().floatValue()
                * Guard.mods(mob).windup() * (1.0F + 0.35F * mob.getRandom().nextFloat());
        int windupTicks = Math.max(7, Math.round(windupMs / 50.0F));
        Swing swing = new Swing(nextId++, direction, profile, target, now + windupTicks);
        SWINGS.put(mob, swing);
        STATS[0]++;
        face(mob, target);
        broadcast(mob, new SwingPayload(mob.getId(), swing.id, SwingPayload.WINDUP, direction.ordinal(), mob.getYHeadRot(), mob.getXRot(), 0, 0));
    }

    /** Stops the mob's blow (parried, staggered): a blade already moving bounces back on the clients. */
    public static void interrupt(Mob mob, String reason) {
        Swing swing = SWINGS.remove(mob);
        if (swing != null) {
            STATS[2]++;
            broadcast(mob, new SwingPayload(mob.getId(), swing.id, SwingPayload.CANCEL, 0, 0, 0, 0, 0));
        }
    }

    private static void face(Mob mob, LivingEntity target) {
        mob.getLookControl().setLookAt(target, 60.0F, 60.0F);
        Vec3 d = target.getEyePosition().subtract(mob.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        mob.setYHeadRot(yaw);
        mob.setYBodyRot(Mth.approachDegrees(mob.yBodyRot, yaw, 25.0F));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (SWINGS.isEmpty()) {
            return;
        }
        for (Mob mob : SWINGS.keySet().toArray(new Mob[0])) {
            tick(mob);
        }
    }

    /** One tick of a mob's swing (public for tests that tick by hand). */
    public static void tick(Mob mob) {
        Swing swing = SWINGS.get(mob);
        if (swing == null) {
            return;
        }
        long now = mob.level().getGameTime();
        if (!mob.isAlive() || mob.isRemoved()) {
            SWINGS.remove(mob);
            return;
        }
        if (CombatStates.preventsAttack(mob) || WeaponProfileRegistry.of(mob.getMainHandItem()) == null) {
            interrupt(mob, "staggered or disarmed");
            return;
        }
        if (now < swing.endTick - Math.round(ServerAttackController.recoveryMs(swing.profile) / 100.0F)) {
            // a blow is a commitment: the mob plants its feet from the wind-up until the blade has passed
            mob.getNavigation().stop();
            mob.setZza(0.0F);
            mob.setXxa(0.0F);
        }
        if (now < swing.releaseTick) {
            if (swing.target.isAlive()) {
                face(mob, swing.target);
            }
            return;
        }
        if (swing.centre == null) {
            // release: aimed at where the target is now (it may have stepped back or aside)
            Vec3 eye = mob.getEyePosition();
            Vec3 aim = swing.target.isAlive() ? swing.target.getBoundingBox().getCenter().add(0.0, swing.target.getBbHeight() * 0.15, 0.0)
                    : eye.add(mob.getLookAngle().scale(2.0));
            Vec3 toAim = aim.subtract(eye);
            double distance = toAim.length();
            swing.centre = toAim.normalize();
            swing.focus = Mth.clamp(distance, 0.8, swing.profile.reach() + 0.5);
            swing.activeTicks = Math.max(1, Math.round(ServerAttackController.activeMs(swing.profile) / 50.0F));
            swing.activeStart = now + 1;
            int recoveryTicks = Math.round(ServerAttackController.recoveryMs(swing.profile) / 50.0F);
            swing.endTick = swing.activeStart + swing.activeTicks + recoveryTicks;
            float[] rotation = net.realisticdismemberment.combat.direction.AimFrame.rotation(swing.centre);
            broadcast(mob, new SwingPayload(mob.getId(), swing.id, SwingPayload.RELEASE, swing.direction.ordinal(), rotation[0], rotation[1],
                    ServerAttackController.activeMs(swing.profile), ServerAttackController.recoveryMs(swing.profile)));
            return;
        }
        long k = now - swing.activeStart;
        if (k < 0) {
            return;
        }
        if (k >= swing.activeTicks) {
            if (now >= swing.endTick) {
                SWINGS.remove(mob);
            }
            return;
        }
        float t0 = (float) k / swing.activeTicks;
        float t1 = (float) (k + 1) / swing.activeTicks;
        SwingTrajectory trajectory = new SwingTrajectory(mob.getEyePosition(), swing.centre, swing.focus, swing.direction, swing.profile);
        java.util.List<LivingEntity> candidates = WeaponCollisionSystem.candidates(mob, swing.profile.reach() + 0.5);
        candidates.removeIf(e -> e != swing.target && e != mob.getTarget() && e instanceof Enemy && !(e instanceof Player));
        if (Boolean.getBoolean("realisticdismemberment.traceCombat")) {
            RealisticDismemberment.LOGGER.info("[trace] mob {} active k={} candidates {}", mob.getId(), k, candidates.size());
        }
        if (candidates.isEmpty()) {
            return;
        }
        double seconds = ServerAttackController.activeMs(swing.profile) / 1000.0 / swing.activeTicks;
        if (Boolean.getBoolean("realisticdismemberment.traceCombat")) {
            RealisticDismemberment.LOGGER.info("[trace] mob {} swing {} k={} {} candidates {} tip {} target {}", mob.getId(), swing.direction, k, swing.activeTicks,
                    candidates.size(), trajectory.point(t1, 1.0F), swing.target.position());
        }
        for (WeaponCollisionSystem.Contact contact : WeaponCollisionSystem.sweep(trajectory, t0, t1, ServerAttackController.SUBSTEPS_PER_TICK, candidates, seconds)) {
            if (SWINGS.get(mob) != swing) {
                return; // parried by one of these contacts
            }
            apply(mob, swing, contact);
        }
    }

    private static void apply(Mob mob, Swing swing, WeaponCollisionSystem.Contact contact) {
        LivingEntity target = contact.target();
        int id = target.getId();
        if (!target.isAlive() || swing.stopped.contains(id) || !swing.struck.add(id)) {
            return;
        }
        Vec3 motion = contact.velocity().lengthSqr() > 1.0E-6 ? contact.velocity().normalize() : swing.centre;
        HitInfo hit = contact.part() == null ? null : new HitInfo(contact.part(), contact.point(), motion,
                swing.direction.isStab() ? AttackType.PIERCE : swing.profile.slashType(), swing.profile.force(), mob.getMainHandItem().copy(), mob,
                "directional", HitShape.POINT);
        target.invulnerableTime = 0;
        Mob previous = striking;
        striking = mob;
        try {
            DirectionalHits.strike(mob, target, hit, Guard.mods(mob).damage(), false, () -> mob.doHurtTarget(target));
        } finally {
            striking = previous;
        }
        STATS[1]++;
        swing.stopped.add(id); // one blow per creature; the trunk or a guard stops the blade there
        if (contact.part() != null && EnumSet.of(BodyPart.TORSO, BodyPart.HEAD).contains(contact.part())) {
            swing.stopped.add(id);
        }
    }

    private static void broadcast(Mob mob, SwingPayload payload) {
        if (mob.level() instanceof ServerLevel level) {
            for (ServerPlayer player : level.players()) {
                if (player.distanceToSqr(mob) <= 64 * 64 && !(player instanceof net.neoforged.neoforge.common.util.FakePlayer)
                        && player.connection != null && player.connection.hasChannel(payload)) {
                    PacketDistributor.sendToPlayer(player, payload);
                }
            }
        }
    }
}
