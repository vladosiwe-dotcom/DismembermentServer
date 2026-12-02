package net.realisticdismemberment.combat.guard;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.realisticdismemberment.combat.CombatState;
import net.realisticdismemberment.combat.CombatStates;
import net.realisticdismemberment.combat.server.DirectionalHits;
import net.realisticdismemberment.combat.server.ServerAttackController;
import net.realisticdismemberment.combat.weapons.WeaponCombatProfile;
import net.realisticdismemberment.combat.weapons.WeaponProfileRegistry;
import net.realisticdismemberment.combat.weapons.WeaponType;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.hit.HitInfo;
import org.jetbrains.annotations.Nullable;

/**
 * Blocking, parrying and stamina, server side (the mod's own combat; off when Epic Fight is installed).
 * <ul>
 * <li>A defender holding a weapon raises its guard (players: the use key; mobs: {@link MobGuard}). The guard covers a
 * horizontal cone around where its head faces ({@code blockAngle}): a melee blow from an attacker inside that cone is
 * guarded, one from the side or behind is not.</li>
 * <li><b>Parry</b>: the guard was raised at most {@code parryWindowMs} before the blow lands. The blow is cancelled,
 * the attacker is staggered and its swing stops, the defender gets a riposte (its next attack winds up twice as
 * fast).</li>
 * <li><b>Block</b>: the weapon absorbs a share of the damage depending on its type; that costs stamina in proportion
 * to the blocked damage (more for heavy attacks). Without enough stamina the guard breaks: the rest of the blow comes
 * through, the defender is staggered and cannot guard for a moment.</li>
 * <li><b>Stamina</b> is also spent by attacks ({@link ServerAttackController}) and recovers after a short delay.</li>
 * </ul>
 */
public final class Guard {
    /** Guard and stamina of one creature. */
    static final class State {
        boolean blocking;
        long blockStart;
        float stamina = -1.0F;
        long lastSpend;
        long brokenUntil;
        long riposteUntil;
        Stance stance = Stance.NEUTRAL;
        int sentFlags = -1;
        int sentStamina = -1;
        long sentAt;
    }

    private static final Map<LivingEntity, State> STATES = new WeakHashMap<>();
    /** Observers of guard results (tests, logs): defender, kind (GuardEffectPayload kinds), attacker. */
    private static final java.util.List<GuardListener> LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    @FunctionalInterface
    public interface GuardListener {
        void onGuard(LivingEntity defender, int kind, LivingEntity attacker, float before, float after);
    }

    private Guard() {}

    public static void addListener(GuardListener listener) {
        LISTENERS.add(listener);
    }

    /** True when blocking, parrying and stamina are in play (never next to Epic Fight). */
    public static boolean active() {
        return DismembermentConfig.active() && DismembermentConfig.GUARD_ENABLED.get() && DismembermentConfig.DIRECTIONAL_ENABLED.get()
                && !net.neoforged.fml.ModList.get().isLoaded("epicfight");
    }

    private static State state(LivingEntity entity) {
        State s = STATES.computeIfAbsent(entity, e -> new State());
        if (s.stamina < 0.0F) {
            s.stamina = maxStamina(entity);
        }
        return s;
    }

    public static float maxStamina(LivingEntity entity) {
        return (entity instanceof Player ? DismembermentConfig.MAX_STAMINA.get() : DismembermentConfig.MOB_MAX_STAMINA.get()).floatValue();
    }

    public static float stamina(LivingEntity entity) {
        return state(entity).stamina;
    }

    /** Spends stamina; false (and nothing spent) when there is not enough. */
    public static boolean spend(LivingEntity entity, float amount) {
        if (!active() || amount <= 0.0F) {
            return true;
        }
        State s = state(entity);
        if (s.stamina + 1.0E-3F < amount) {
            return false;
        }
        s.stamina -= amount;
        s.lastSpend = entity.level().getGameTime();
        return true;
    }

    public static void setStamina(LivingEntity entity, float value) {
        state(entity).stamina = Mth.clamp(value, 0.0F, maxStamina(entity));
    }

    // ------------------------------------------------------------------ stances

    public static Stance stance(LivingEntity entity) {
        State s = STATES.get(entity);
        return s == null ? Stance.NEUTRAL : s.stance;
    }

    /** The stance's modifiers with the weapon the entity holds now (none without a weapon or with stances off). */
    public static Stance.Mods mods(LivingEntity entity) {
        if (!active() || !DismembermentConfig.STANCES_ENABLED.get()) {
            return Stance.NEUTRAL.mods(null);
        }
        return stance(entity).mods(WeaponProfileRegistry.of(entity.getMainHandItem()));
    }

    public static void setStance(LivingEntity entity, Stance stance) {
        if (!active() || !DismembermentConfig.STANCES_ENABLED.get()) {
            stance = Stance.NEUTRAL;
        }
        State s = state(entity);
        if (s.stance != stance) {
            s.stance = stance;
            applySpeed(entity);
            sync(entity, s, true);
        }
    }

    public static void handleStance(StancePayload payload, IPayloadContext context) {
        setStance(context.player(), Stance.byIndex(payload.stance()));
    }

    private static final net.minecraft.resources.ResourceLocation STANCE_SPEED = net.realisticdismemberment.RealisticDismemberment.id("stance_speed");

    private static void applySpeed(LivingEntity entity) {
        var attribute = entity.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        if (attribute == null) {
            return;
        }
        float speed = mods(entity).speed();
        if (speed >= 0.999F && speed <= 1.001F) {
            attribute.removeModifier(STANCE_SPEED);
        } else {
            attribute.addOrUpdateTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(STANCE_SPEED, speed - 1.0,
                    net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    public static boolean isBlocking(LivingEntity entity) {
        State s = STATES.get(entity);
        return s != null && s.blocking;
    }

    public static boolean guardBroken(LivingEntity entity) {
        State s = STATES.get(entity);
        return s != null && entity.level().getGameTime() < s.brokenUntil;
    }

    /** True within the riposte window after a parry (consumed by the next attack). */
    public static boolean consumeRiposte(LivingEntity entity) {
        State s = STATES.get(entity);
        if (s != null && entity.level().getGameTime() <= s.riposteUntil) {
            s.riposteUntil = 0;
            return true;
        }
        return false;
    }

    /** How much of a blow this weapon's guard absorbs. */
    public static float blockEfficiency(@Nullable WeaponCombatProfile profile) {
        if (profile == null) {
            return 0.0F;
        }
        return switch (profile.type()) {
            case SWORD -> 0.8F;
            case HALBERD -> 0.75F;
            case TRIDENT -> 0.7F;
            case AXE -> 0.65F;
            case MACE -> 0.6F;
            case DAGGER -> 0.5F;
        };
    }

    /** Why the entity cannot raise its guard now, or null. */
    @Nullable
    public static String guardRefusal(LivingEntity entity) {
        if (!active()) {
            return "guard disabled";
        }
        if (!entity.isAlive() || CombatStates.preventsAttack(entity) || CombatStates.has(entity, CombatState.CRAWLING)) {
            return "cannot guard now";
        }
        if (guardBroken(entity)) {
            return "guard broken";
        }
        if (net.realisticdismemberment.combat.server.MobAttackController.swinging(entity)) {
            return "attacking";
        }
        if (WeaponProfileRegistry.of(entity.getMainHandItem()) == null) {
            return "no weapon to guard with";
        }
        return null;
    }

    /** Raises or lowers the guard. Raising it cancels the entity's own attack wind-up (a feint). */
    public static boolean setBlocking(LivingEntity entity, boolean blocking) {
        State s = state(entity);
        if (blocking) {
            if (s.blocking) {
                return true;
            }
            if (guardRefusal(entity) != null) {
                return false;
            }
            if (entity instanceof Player player) {
                ServerAttackController.interrupt(player, "guard raised");
            }
            s.blocking = true;
            s.blockStart = entity.level().getGameTime();
        } else {
            s.blocking = false;
        }
        sync(entity, s, true);
        return true;
    }

    public static void handleInput(GuardInputPayload payload, IPayloadContext context) {
        setBlocking(context.player(), payload.blocking());
    }

    // ------------------------------------------------------------------ blows

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onIncoming(LivingIncomingDamageEvent event) {
        LivingEntity defender = event.getEntity();
        DamageSource source = event.getSource();
        if (defender.level().isClientSide || !active() || !(source.getEntity() instanceof LivingEntity attacker)
                || source.getDirectEntity() != attacker || source.getDirectEntity() instanceof Projectile) {
            return;
        }
        if (isBlocking(attacker) && !(attacker instanceof Player)) {
            event.setCanceled(true); // a guarding mob holds its weapon up instead of striking
            return;
        }
        State s = STATES.get(defender);
        if (s == null || !s.blocking) {
            float vulnerable = mods(defender).incomingDamage();
            if (vulnerable != 1.0F) {
                event.setAmount(event.getAmount() * vulnerable); // an offensive stance leaves the body open
            }
            return;
        }
        HitInfo hit = DirectionalHits.currentHit(defender, source);
        Vec3 point = hit != null ? hit.point() : attacker.position().add(0.0, attacker.getBbHeight() * 0.7, 0.0);
        // the guard covers a horizontal cone in front of the defender: where does the blow come from?
        Vec3 from = attacker.position().subtract(defender.position());
        Vec3 flat = new Vec3(from.x, 0.0, from.z);
        float yaw = defender.getYHeadRot();
        Vec3 facing = new Vec3(-Mth.sin(yaw * Mth.DEG_TO_RAD), 0.0, Mth.cos(yaw * Mth.DEG_TO_RAD));
        double angle = flat.lengthSqr() < 1.0E-4 ? 0.0 : Math.toDegrees(Math.acos(Mth.clamp(flat.normalize().dot(facing), -1.0, 1.0)));
        if (Boolean.getBoolean("realisticdismemberment.traceCombat")) {
            net.realisticdismemberment.RealisticDismemberment.LOGGER.info("[trace] guard {} blow from {} deg ({})", defender, Math.round(angle), hit);
        }
        if (angle > DismembermentConfig.BLOCK_ANGLE.get()) {
            return; // the blow comes from where the guard is not
        }
        long now = defender.level().getGameTime();
        float amount = event.getAmount();
        boolean heavy = DirectionalHits.currentHeavy(defender, source);
        Stance.Mods defence = mods(defender);
        Stance.Mods offence = mods(attacker);
        int parryTicks = Math.round(DismembermentConfig.PARRY_WINDOW_MS.get() * defence.parryWindow() / 50.0F);
        if (now - s.blockStart <= parryTicks) {
            // parry: the blow is turned aside, the attacker is thrown off balance
            event.setCanceled(true);
            spend(defender, DismembermentConfig.PARRY_STAMINA.get().floatValue());
            s.riposteUntil = now + DismembermentConfig.RIPOSTE_WINDOW_TICKS.get();
            CombatStates.combatStagger(attacker, DismembermentConfig.PARRY_STAGGER_TICKS.get());
            if (attacker instanceof Player player) {
                ServerAttackController.interrupt(player, "parried");
            } else if (attacker instanceof Mob mob) {
                net.realisticdismemberment.combat.server.MobAttackController.interrupt(mob, "parried");
            }
            DirectionalHits.reportGuard("parried");
            effect(defender, GuardEffectPayload.PARRY, point);
            notify(defender, GuardEffectPayload.PARRY, attacker, amount, 0.0F);
            return;
        }
        float blocked = amount * Math.min(0.95F, blockEfficiency(WeaponProfileRegistry.of(defender.getMainHandItem())) * defence.block());
        float cost = blocked * DismembermentConfig.BLOCK_STAMINA_PER_DAMAGE.get().floatValue() * (heavy ? 1.5F : 1.0F) * offence.guardDamage();
        if (s.stamina >= cost) {
            spend(defender, cost);
            event.setAmount(amount - blocked);
            DirectionalHits.reportGuard("blocked");
            effect(defender, GuardEffectPayload.BLOCK, point);
            notify(defender, GuardEffectPayload.BLOCK, attacker, amount, amount - blocked);
        } else {
            // guard break: the stamina left absorbs what it can, the rest comes through
            float absorbed = cost > 0.0F ? blocked * (s.stamina / cost) : 0.0F;
            s.stamina = 0.0F;
            s.lastSpend = now;
            s.blocking = false;
            s.brokenUntil = now + DismembermentConfig.GUARD_BREAK_TICKS.get();
            CombatStates.combatStagger(defender, DismembermentConfig.GUARD_BREAK_TICKS.get());
            event.setAmount(amount - absorbed);
            DirectionalHits.reportGuard("broke");
            effect(defender, GuardEffectPayload.BREAK, point);
            notify(defender, GuardEffectPayload.BREAK, attacker, amount, amount - absorbed);
        }
        sync(defender, s, true);
    }

    private static void notify(LivingEntity defender, int kind, LivingEntity attacker, float before, float after) {
        LISTENERS.forEach(l -> l.onGuard(defender, kind, attacker, before, after));
    }

    // ------------------------------------------------------------------ recovery and sync

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (STATES.isEmpty()) {
            return;
        }
        double perTick = DismembermentConfig.STAMINA_REGEN.get() / 20.0;
        int delay = Math.round(DismembermentConfig.STAMINA_REGEN_DELAY_MS.get() / 50.0F);
        for (Map.Entry<LivingEntity, State> e : STATES.entrySet()) {
            LivingEntity entity = e.getKey();
            State s = e.getValue();
            if (entity.level().isClientSide || !entity.isAlive()) {
                continue;
            }
            long now = entity.level().getGameTime();
            if (s.blocking && guardRefusal(entity) != null) {
                s.blocking = false; // staggered, disarmed, crawling: the guard drops
            }
            float max = maxStamina(entity);
            if (s.stamina < max && now - s.lastSpend >= delay) {
                s.stamina = (float) Math.min(max, s.stamina + perTick * (s.blocking ? 0.25 : 1.0));
            }
            sync(entity, s, false);
        }
    }

    private static int flags(LivingEntity entity, State s) {
        return (s.blocking ? GuardSyncPayload.BLOCKING : 0) | (entity.level().getGameTime() < s.brokenUntil ? GuardSyncPayload.BROKEN : 0)
                | (s.stance.ordinal() << GuardSyncPayload.STANCE_SHIFT);
    }

    /** Guard changes go to everyone who sees the entity at once; stamina to the player itself when it changes. */
    private static void sync(LivingEntity entity, State s, boolean urgent) {
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }
        int flags = flags(entity, s);
        int stamina = Math.round(255.0F * s.stamina / maxStamina(entity));
        long now = level.getGameTime();
        boolean flagsChanged = flags != s.sentFlags;
        boolean staminaChanged = stamina != s.sentStamina && (urgent || now - s.sentAt >= 2);
        if (!flagsChanged && !staminaChanged) {
            return;
        }
        s.sentFlags = flags;
        s.sentStamina = stamina;
        s.sentAt = now;
        GuardSyncPayload payload = new GuardSyncPayload(entity.getId(), flags, stamina);
        for (ServerPlayer player : level.players()) {
            boolean self = player == entity;
            if ((self || (flagsChanged && player.distanceToSqr(entity) <= 64 * 64)) && canSend(player, payload)) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }

    private static void effect(LivingEntity defender, int kind, Vec3 point) {
        if (defender.level() instanceof ServerLevel level) {
            GuardEffectPayload payload = new GuardEffectPayload(defender.getId(), kind, (float) point.x, (float) point.y, (float) point.z);
            for (ServerPlayer player : level.players()) {
                if (player.distanceToSqr(point) <= 48 * 48 && canSend(player, payload)) {
                    PacketDistributor.sendToPlayer(player, payload);
                }
            }
        }
    }

    private static boolean canSend(ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        return !(player instanceof net.neoforged.neoforge.common.util.FakePlayer) && player.connection != null && player.connection.hasChannel(payload);
    }

    /** Test helper: forget all guard state. */
    public static void clear(LivingEntity entity) {
        STATES.remove(entity);
    }

    /** True for a mob that can guard with the weapon it holds. */
    public static boolean canGuard(Mob mob) {
        WeaponCombatProfile profile = WeaponProfileRegistry.of(mob.getMainHandItem());
        return profile != null && profile.type() != WeaponType.DAGGER;
    }
}
