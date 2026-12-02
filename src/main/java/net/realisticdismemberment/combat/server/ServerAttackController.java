package net.realisticdismemberment.combat.server;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.combat.collision.WeaponCollisionSystem;
import net.realisticdismemberment.combat.direction.AttackDirection;
import net.realisticdismemberment.combat.direction.SwingTrajectory;
import net.realisticdismemberment.combat.integration.CombatAdapters;
import net.realisticdismemberment.combat.network.AttackReleasePayload;
import net.realisticdismemberment.combat.network.AttackResultPayload;
import net.realisticdismemberment.combat.network.AttackStartPayload;
import net.realisticdismemberment.combat.network.SwingPayload;
import net.realisticdismemberment.combat.weapons.WeaponCombatProfile;
import net.realisticdismemberment.combat.weapons.WeaponProfileRegistry;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.combat.CombatStates;
import net.realisticdismemberment.combat.guard.Guard;
import net.realisticdismemberment.combat.guard.Stance;
import net.realisticdismemberment.core.DamageProcessor;
import net.realisticdismemberment.hit.AttackType;
import net.realisticdismemberment.hit.HitInfo;
import net.realisticdismemberment.hit.HitShape;
import org.jetbrains.annotations.Nullable;

/**
 * Server side of directional attacks. Clients only report intent (start of a wind-up, then release with a direction,
 * the wind-up time and the aimed point). The server checks every packet (sequence, weapon, timing, distance, combat
 * system), then swings the blade itself along {@link SwingTrajectory} during the active phase, tick by tick, and
 * damages exactly what {@link WeaponCollisionSystem} finds: each creature once per swing through vanilla
 * {@link Player#attack} (so enchantments, crits, knockback and durability stay vanilla), further body parts crossed by
 * the same blade through {@link DamageProcessor} as part damage only.
 */
public final class ServerAttackController {
    public static final int SUBSTEPS_PER_TICK = 6;

    /** Validation state per player (per player object: a respawned player starts fresh). */
    private static final class PlayerCombat {
        int lastAttackId = Integer.MIN_VALUE;
        int startedId = Integer.MIN_VALUE;
        long startTick;
        ItemStack startItem = ItemStack.EMPTY;
        @Nullable Swing swing;
        long readyTick;
        int rejected;
        String lastRefusal = "";
        /** Position in the current combo (0 = first attack). */
        int combo;
        /** From this tick (end of the active phase) the next attack may chain as a combo. */
        long comboOpenTick = Long.MIN_VALUE;
        /** Wind-up time multiplier of the attack being wound up (combo, riposte). */
        float windupScale = 1.0F;
        String kind = "";
    }

    /** A released swing being simulated. */
    static final class Swing {
        final int attackId;
        final AttackDirection direction;
        final Vec3 centre;
        /** Distance of the locked aim point, or -1. */
        double focus = -1.0;
        final WeaponCombatProfile profile;
        final float charge;
        final long activeStart;
        final int activeTicks;
        final ItemStack weapon;
        boolean heavy;
        /** Position of this blow in its combo (0 = first). */
        int combo;
        final Set<Integer> struck = new HashSet<>();
        /** Creatures in which the blade got stuck (torso, head, uncut neck): nothing behind is reached in them. */
        final Set<Integer> stopped = new HashSet<>();
        final Map<Integer, EnumSet<BodyPart>> parts = new HashMap<>();
        final Map<Integer, Float> dealt = new HashMap<>();
        final List<String> log = new ArrayList<>();

        Swing(int attackId, AttackDirection direction, Vec3 centre, WeaponCombatProfile profile, float charge, long activeStart, int activeTicks, ItemStack weapon) {
            this.attackId = attackId;
            this.direction = direction;
            this.centre = centre;
            this.profile = profile;
            this.charge = charge;
            this.activeStart = activeStart;
            this.activeTicks = activeTicks;
            this.weapon = weapon;
        }
    }

    private static final Map<Player, PlayerCombat> PLAYERS = new java.util.WeakHashMap<>();
    private static final Map<Player, String> LAST_DETAIL = new java.util.WeakHashMap<>();

    /** Full log line of the player's last finished swing (direction, charge, lock, every contact). */
    public static String lastDetail(Player player) {
        return LAST_DETAIL.getOrDefault(player, "");
    }

    /** The parts each creature took from the player's last finished swing (entity id to parts). */
    public static Map<Integer, java.util.Set<BodyPart>> lastParts(Player player) {
        return LAST_PARTS.getOrDefault(player, Map.of());
    }

    private static final Map<Player, Map<Integer, java.util.Set<BodyPart>>> LAST_PARTS = new java.util.WeakHashMap<>();
    /** Observers of resolved swings (tests, debug); called on the server thread. */
    private static final List<java.util.function.BiConsumer<Player, AttackResultPayload>> LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    private ServerAttackController() {}

    public static void addListener(java.util.function.BiConsumer<Player, AttackResultPayload> listener) {
        LISTENERS.add(listener);
    }

    @Nullable
    private static PlayerCombat c(Player player) {
        return PLAYERS.get(player);
    }

    private static PlayerCombat combat(Player player) {
        return PLAYERS.computeIfAbsent(player, p -> new PlayerCombat());
    }

    // ------------------------------------------------------------------ balance

    /**
     * The multiplier on the player's vanilla attack damage for one directional blow:
     * <ul>
     * <li>charge: a quick blow {@code quickAttackDamage}, a charged one up to {@code chargedAttackDamage}; a heavy blow
     * {@code heavyDamage} instead (not on top of it);</li>
     * <li>combo: each further blow of a combo {@code comboDamageFalloff} less;</li>
     * <li>weapon ({@link WeaponCombatProfile#damageScale}) and stance;</li>
     * <li>pace ({@link #vanillaPace}): quick blows of weapons that are slow in vanilla hit softer, so that the damage
     * per second of fast swinging stays near vanilla's; the fuller the charge, the less it applies (a fully charged
     * blow takes about as long as a vanilla swing of the weapon).</li>
     * </ul>
     */
    public static float damageMultiplier(Player player, WeaponCombatProfile profile, float charge, boolean heavy, int comboIndex) {
        double base = heavy ? DismembermentConfig.HEAVY_DAMAGE.get()
                : Mth.lerp(charge, DismembermentConfig.QUICK_ATTACK_DAMAGE.get(), DismembermentConfig.CHARGED_ATTACK_DAMAGE.get());
        double combo = Math.max(0.3, 1.0 - DismembermentConfig.COMBO_DAMAGE_FALLOFF.get() * Math.max(0, comboIndex));
        double pace = heavy ? 1.0 : Mth.lerp(charge, vanillaPace(player, profile), 1.0F);
        double weapon = base * profile.damageScale() * pace;
        if (heavy && DismembermentConfig.MATCH_VANILLA_PACE.get()) {
            // heavy blows one after another: no more than ~1.1x vanilla's damage per second for this weapon
            // (a mace is slow in vanilla: its heavy blow is about one vanilla mace swing)
            double cycle = (windupMaxMs(profile) + 50 + activeMs(profile) + recoveryMs(profile)) / 1000.0;
            weapon = Math.min(weapon, 1.1 * cycle * player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED));
        }
        return (float) (weapon * combo * Guard.mods(player).damage());
    }

    /** Average time (ms) per blow of a full combo of quick blows with this weapon, recovery included. */
    public static float comboMsPerBlow(WeaponCombatProfile p) {
        int n = Math.max(1, DismembermentConfig.COMBO_MAX.get());
        float first = windupMinMs(p) + 50 + activeMs(p);
        float chained = windupMinMs(p) * 0.7F + 50 + activeMs(p);
        return (first + (n - 1) * chained + recoveryMs(p)) / n;
    }

    /**
     * How fast this weapon is swung here compared with vanilla, relative to the sword (where the damage values are
     * calibrated): (our time per quick blow x the weapon's vanilla attacks per second), divided by the same for a sword
     * at vanilla's 1.6 attacks per second. 1 for a sword, below 1 for weapons slow in vanilla (axe, mace).
     */
    public static float vanillaPace(Player player, WeaponCombatProfile profile) {
        if (!DismembermentConfig.MATCH_VANILLA_PACE.get()) {
            return 1.0F;
        }
        double speed = player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED);
        float ours = comboMsPerBlow(profile) / 1000.0F * (float) speed;
        float sword = comboMsPerBlow(WeaponCombatProfile.defaults(net.realisticdismemberment.combat.weapons.WeaponType.SWORD)) / 1000.0F * 1.6F;
        return Mth.clamp(ours / sword, 0.4F, 1.25F);
    }

    public static int windupMinMs(WeaponCombatProfile p) {
        return Math.round(DismembermentConfig.ATTACK_WINDUP_TIME.get() * p.windupScale());
    }

    public static int windupMaxMs(WeaponCombatProfile p) {
        return Math.max(windupMinMs(p) + 50, Math.round(DismembermentConfig.MAXIMUM_WINDUP_TIME.get() * p.windupScale()));
    }

    public static int activeMs(WeaponCombatProfile p) {
        return Math.round(DismembermentConfig.ACTIVE_ATTACK_TIME.get() * p.activeScale());
    }

    public static int recoveryMs(WeaponCombatProfile p) {
        return Math.round(DismembermentConfig.ATTACK_RECOVERY_TIME.get() * p.recoveryScale());
    }

    // ------------------------------------------------------------------ packets

    public static void handleStart(AttackStartPayload payload, IPayloadContext context) {
        start(context.player(), payload);
    }

    public static void handleRelease(AttackReleasePayload payload, IPayloadContext context) {
        release(context.player(), payload);
    }

    /** Why a player may not attack directionally right now, or null. */
    @Nullable
    private static String refusal(Player player) {
        if (!DismembermentConfig.active() || !DismembermentConfig.DIRECTIONAL_ENABLED.get()) {
            return "directional combat disabled on the server";
        }
        if (!player.isAlive() || player.isSpectator() || player.isSleeping()) {
            return "player cannot attack";
        }
        if (!CombatAdapters.owner(player).directional()) {
            return "attacks are owned by " + CombatAdapters.owner(player).name();
        }
        if (WeaponProfileRegistry.of(player.getMainHandItem()) == null) {
            return "no directional weapon in the main hand";
        }
        return null;
    }

    public static boolean start(Player player, AttackStartPayload payload) {
        PlayerCombat c = combat(player);
        long now = player.level().getGameTime();
        String refusal = refusal(player);
        int toleranceTicks = DismembermentConfig.LATENCY_TOLERANCE_MS.get() / 50 + 1;
        if (refusal == null && payload.attackId() <= c.lastAttackId) {
            refusal = "attack id " + payload.attackId() + " is not newer than " + c.lastAttackId + " (repeated packet)";
        }
        if (refusal == null && CombatStates.preventsAttack(player)) {
            refusal = "staggered";
        }
        // a new attack early in the recovery of the previous one chains into a combo; later it starts a new series
        boolean recovering = now + toleranceTicks < c.readyTick;
        boolean combo = recovering && c.swing == null && now + toleranceTicks >= c.comboOpenTick && c.combo + 1 < DismembermentConfig.COMBO_MAX.get();
        if (refusal == null && recovering && !combo && (c.swing != null || now + toleranceTicks < c.comboOpenTick)) {
            refusal = "previous attack not recovered (" + (c.readyTick - now) + " ticks left)";
        }
        if (refusal == null && recovering && !combo) {
            refusal = "combo limit reached (" + (c.combo + 1) + " attacks)";
        }
        Stance.Mods stance = Guard.mods(player);
        float cost = DismembermentConfig.LIGHT_ATTACK_STAMINA.get().floatValue() * (combo ? 0.75F : 1.0F) * stance.attackStamina();
        if (refusal == null && !Guard.spend(player, cost)) {
            refusal = String.format("out of stamina (%.1f, needs %.1f)", Guard.stamina(player), cost);
        }
        if (refusal != null) {
            reject(player, payload.attackId(), refusal);
            return false;
        }
        Guard.setBlocking(player, false); // attacking lowers the guard
        boolean riposte = Guard.consumeRiposte(player);
        c.combo = combo ? c.combo + 1 : 0;
        c.windupScale = (riposte ? 0.5F : combo ? 0.7F : 1.0F) * stance.windup();
        c.kind = (riposte ? "riposte " : "") + (combo ? "combo " + (c.combo + 1) : "");
        c.lastAttackId = payload.attackId();
        c.startedId = payload.attackId();
        c.startTick = now;
        c.startItem = player.getMainHandItem().copy();
        broadcast(player, new SwingPayload(player.getId(), payload.attackId(), SwingPayload.WINDUP, 0, player.getYRot(), player.getXRot(), 0, 0));
        net.realisticdismemberment.combat.guard.MobGuard.onWindup(player);
        return true;
    }

    /**
     * Stops whatever the player's attack is doing: a wind-up is dropped (feint into a guard), a running swing is
     * stopped (parried, staggered). Its recovery still applies.
     */
    public static void interrupt(Player player, String reason) {
        PlayerCombat c = PLAYERS.get(player);
        if (c == null) {
            return;
        }
        if (c.startedId != Integer.MIN_VALUE) {
            broadcast(player, new SwingPayload(player.getId(), c.startedId, SwingPayload.CANCEL, 0, 0, 0, 0, 0));
            c.startedId = Integer.MIN_VALUE;
        }
        if (c.swing != null) {
            Swing swing = c.swing;
            c.swing = null;
            c.comboOpenTick = Long.MAX_VALUE; // no combo out of an interrupted swing
            broadcast(player, new SwingPayload(player.getId(), swing.attackId, SwingPayload.CANCEL, 0, 0, 0, 0, 0));
            finish(player, swing, reason);
        }
    }

    public static boolean release(Player player, AttackReleasePayload payload) {
        PlayerCombat c = combat(player);
        if (Boolean.getBoolean("realisticdismemberment.traceCombat")) {
            RealisticDismemberment.LOGGER.info("[trace] release {} player {} started {} tick {}", payload.attackId(), player.getId(), c.startedId, player.level().getGameTime());
        }
        long now = player.level().getGameTime();
        String refusal = refusal(player);
        AttackDirection direction = AttackDirection.byIndex(payload.direction());
        WeaponCombatProfile profile = WeaponProfileRegistry.of(player.getMainHandItem());
        if (refusal == null && payload.attackId() != c.startedId) {
            refusal = "release of attack " + payload.attackId() + " without a matching start (started " + c.startedId + ", last " + c.lastAttackId + ", player " + player.getId() + ")";
        }
        if (refusal == null && !ItemStack.isSameItem(c.startItem, player.getMainHandItem())) {
            refusal = "weapon changed during the wind-up";
        }
        if (refusal == null && direction == null) {
            refusal = "unknown direction " + payload.direction();
        }
        if (refusal == null && (direction.isStab() ? !profile.canStab() : !profile.canSlash())) {
            refusal = profile.type() + " cannot " + (direction.isStab() ? "thrust" : "slash");
        }
        if (refusal != null) {
            c.startedId = Integer.MIN_VALUE;
            reject(player, payload.attackId(), refusal);
            return false;
        }
        c.startedId = Integer.MIN_VALUE;
        // charge from the wind-up the server itself measured; the client's figure can only lower it
        int serverMs = (int) ((now - c.startTick) * 50);
        int heldMs = Math.min(Math.max(0, payload.windupMs()), serverMs + DismembermentConfig.LATENCY_TOLERANCE_MS.get());
        float minMs = windupMinMs(profile) * c.windupScale;
        float maxMs = windupMaxMs(profile) * c.windupScale;
        float charge = Mth.clamp((heldMs - minMs) / Math.max(1.0F, maxMs - minMs), 0.0F, 1.0F);
        // a fully charged swing is a heavy attack if there is stamina for it
        boolean heavy = charge >= DismembermentConfig.HEAVY_CHARGE.get()
                && Guard.spend(player, (float) (DismembermentConfig.HEAVY_ATTACK_STAMINA.get() - DismembermentConfig.LIGHT_ATTACK_STAMINA.get()));

        Vec3 eye = player.getEyePosition();
        Vec3 centre = player.getViewVector(1.0F);
        String lock = "none";
        double focus = -1.0;
        Entity locked = payload.targetId() >= 0 ? player.level().getEntity(payload.targetId()) : null;
        if (locked instanceof LivingEntity target && target.isAlive() && eye.distanceTo(target.getBoundingBox().getCenter()) <= profile.reach() + 2.0) {
            Vec3 aim = net.realisticdismemberment.combat.direction.AimFrame.toWorld(target, Mth.clamp(payload.aimRight(), -2, 2),
                    Mth.clamp(payload.aimUp(), 0, 4), Mth.clamp(payload.aimForward(), -2, 2));
            Vec3 toAim = aim.subtract(eye).normalize();
            double angle = Math.toDegrees(Math.acos(Mth.clamp(toAim.dot(centre), -1.0, 1.0)));
            if (angle <= DismembermentConfig.MAX_TARGET_LOCK_ANGLE.get()) {
                centre = toAim;
                focus = aim.distanceTo(eye);
                lock = target.getType().toShortString() + "#" + target.getId() + String.format(" (%.0f°)", angle);
            } else {
                lock = String.format("ignored (%.0f° off)", angle);
            }
        }
        int activeTicks = Math.max(1, Math.round(activeMs(profile) / 50.0F));
        long activeStart = now + 1; // release: the blade starts moving next tick
        Swing swing = new Swing(payload.attackId(), direction, centre, profile, charge, activeStart, activeTicks, player.getMainHandItem().copy());
        swing.heavy = heavy;
        swing.combo = c.combo;
        swing.focus = focus;
        swing.log.add(String.format("dir=%s charge=%.2f held=%dms lock=%s%s%s", direction, charge, heldMs, lock, heavy ? " HEAVY" : "",
                c.kind.isEmpty() ? "" : " " + c.kind.trim()));
        c.swing = swing;
        net.realisticdismemberment.combat.guard.MobGuard.onRelease(player, activeStart + activeTicks);
        c.readyTick = activeStart + activeTicks + Math.round(recoveryMs(profile) / 50.0F);
        // the recovery is the combo window: an attack started in it chains on (up to comboMax)
        c.comboOpenTick = activeStart + activeTicks;
        c.readyTick = Math.max(c.readyTick, c.comboOpenTick);
        float[] rotation = net.realisticdismemberment.combat.direction.AimFrame.rotation(centre);
        broadcast(player, new SwingPayload(player.getId(), payload.attackId(), SwingPayload.RELEASE, direction.ordinal(), rotation[0], rotation[1],
                activeMs(profile), recoveryMs(profile)));
        return true;
    }

    private static void reject(Player player, int attackId, String reason) {
        combat(player).rejected++;
        combat(player).lastRefusal = reason;
        if (DismembermentConfig.DEBUG_LOGGING.get()) {
            RealisticDismemberment.LOGGER.info("[combat] {} attack {} refused: {}", player.getGameProfile().getName(), attackId, reason);
        }
        AttackResultPayload result = new AttackResultPayload(attackId, false, reason, 0, 0);
        LISTENERS.forEach(l -> l.accept(player, result));
        send(player, result);
    }

    // ------------------------------------------------------------------ simulation

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity().level().isClientSide || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        tickPlayer(player);
    }

    /** Advances the player's swing by one server tick (called from the player tick; tests call it for mock players). */
    public static void tickPlayer(Player player) {
        PlayerCombat c = PLAYERS.get(player);
        if (c != null && c.swing != null) {
            tick(player, c);
        }
    }

    private static void tick(Player player, PlayerCombat c) {
        Swing swing = c.swing;
        long now = player.level().getGameTime();
        if (CombatStates.preventsAttack(player)) {
            interrupt(player, "staggered");
            return;
        }
        if (!player.isAlive() || !ItemStack.isSameItem(swing.weapon, player.getMainHandItem()) || !CombatAdapters.owner(player).directional()) {
            c.swing = null;
            broadcast(player, new SwingPayload(player.getId(), swing.attackId, SwingPayload.CANCEL, 0, 0, 0, 0, 0));
            finish(player, swing, "cancelled");
            return;
        }
        long k = now - swing.activeStart;
        if (k < 0) {
            return;
        }
        if (k >= swing.activeTicks) {
            c.swing = null;
            finish(player, swing, null);
            return;
        }
        float t0 = (float) k / swing.activeTicks;
        float t1 = (float) (k + 1) / swing.activeTicks;
        SwingTrajectory trajectory = new SwingTrajectory(player.getEyePosition(), swing.centre, swing.focus, swing.direction, swing.profile);
        List<LivingEntity> candidates = WeaponCollisionSystem.candidates(player, swing.profile.reach() + 0.5);
        if (candidates.isEmpty()) {
            return;
        }
        double seconds = activeMs(swing.profile) / 1000.0 / swing.activeTicks;
        long sweepStart = System.nanoTime();
        List<WeaponCollisionSystem.Contact> contacts = WeaponCollisionSystem.sweep(trajectory, t0, t1, SUBSTEPS_PER_TICK, candidates, seconds);
        long applyStart = System.nanoTime();
        for (WeaponCollisionSystem.Contact contact : contacts) {
            if (c.swing != swing) {
                break; // parried or interrupted by one of these contacts
            }
            apply(player, swing, contact);
        }
        STATS[0] += applyStart - sweepStart;
        STATS[1] += System.nanoTime() - applyStart;
        STATS[2] += candidates.size();
        STATS[3]++;
    }

    private static void apply(Player player, Swing swing, WeaponCollisionSystem.Contact contact) {
        LivingEntity target = contact.target();
        int id = target.getId();
        if (!target.isAlive()) {
            return;
        }
        if (swing.stopped.contains(id)) {
            return;
        }
        HitInfo hit = contact.part() == null ? null : hitInfo(player, swing, contact);
        if (swing.struck.add(id)) {
            // first contact with this creature: the one real attack of this swing
            float damageScale = damageMultiplier(player, swing.profile, swing.charge, swing.heavy, swing.combo);
            player.attackStrengthTicker = 10000; // the swing's own timing replaces the vanilla cooldown
            target.invulnerableTime = 0; // and the hurt cooldown: a combo's next blow lands in full (one strike per creature per swing)
            float dealt = DirectionalHits.strike(player, target, hit, damageScale, swing.heavy, () -> player.attack(target));
            String guarded = DirectionalHits.lastGuardOutcome();
            if (guarded != null) {
                // the blade met the defender's weapon: it goes no further into this creature
                swing.stopped.add(id);
                swing.log.add(String.format("%s#%d %s by its guard t=%.2f dealt=%.2f", target.getType().toShortString(), id, guarded, contact.progress(), dealt));
                return;
            }
            swing.dealt.put(id, dealt);
            if (contact.part() != null) {
                swing.parts.computeIfAbsent(id, i -> EnumSet.noneOf(BodyPart.class)).add(contact.part());
            }
            swing.log.add(String.format("%s#%d %s first t=%.2f dealt=%.2f force=%.2f", target.getType().toShortString(), id,
                    contact.part(), contact.progress(), dealt, hit == null ? 0.0F : hit.force()));
            stopIfLodged(swing, target, contact.part());
            return;
        }
        if (contact.part() == null) {
            return;
        }
        EnumSet<BodyPart> parts = swing.parts.computeIfAbsent(id, i -> EnumSet.noneOf(BodyPart.class));
        float dealt = swing.dealt.getOrDefault(id, 0.0F);
        if (!parts.add(contact.part()) || dealt <= 0.0F) {
            return;
        }
        CreatureAdapter adapter = AdapterRegistry.find(target);
        if (adapter != null) {
            // the same blade continued through another part: part damage only, the creature was damaged once already
            DamageProcessor.apply(target, adapter, hit, dealt * DismembermentConfig.EXTRA_PART_DAMAGE_SHARE.get().floatValue());
            swing.log.add(String.format("%s#%d %s also t=%.2f", target.getType().toShortString(), id, contact.part(), contact.progress()));
            stopIfLodged(swing, target, contact.part());
        }
    }

    /**
     * A blade passes through limbs (and through a neck it has just cut), but the trunk and the skull stop it: what lies
     * behind them in the same creature is not reached by this swing.
     */
    private static void stopIfLodged(Swing swing, LivingEntity target, @Nullable BodyPart part) {
        if (part == null) {
            swing.stopped.add(target.getId());
            return;
        }
        boolean cutThrough = net.realisticdismemberment.core.BodyStates.get(target).isSevered(part);
        if (part == BodyPart.TORSO || part == BodyPart.HEAD || (part == BodyPart.NECK && !cutThrough)) {
            swing.stopped.add(target.getId());
            swing.log.add("blade stopped in " + part);
        }
    }

    static HitInfo hitInfo(Player player, Swing swing, WeaponCollisionSystem.Contact contact) {
        WeaponCombatProfile p = swing.profile;
        double tipTravel = swing.direction.isStab() ? 0.8 : Math.toRadians(p.arc() * 2.0) * p.reach();
        double nominal = tipTravel / (activeMs(p) / 1000.0);
        float speedRatio = (float) Mth.clamp(contact.velocity().length() / Math.max(0.1, nominal), 0.0, 1.5);
        float force = p.force() * (0.7F + 0.5F * swing.charge) * (0.6F + 0.4F * speedRatio);
        AttackType type = swing.direction.isStab() ? AttackType.PIERCE : p.slashType();
        Vec3 motion = contact.velocity().lengthSqr() > 1.0E-6 ? contact.velocity().normalize() : swing.centre;
        return new HitInfo(contact.part(), contact.point(), motion, type, force, swing.weapon, player, "directional", HitShape.POINT);
    }

    private static void finish(Player player, Swing swing, @Nullable String cancelled) {
        int parts = swing.parts.values().stream().mapToInt(Set::size).sum();
        Map<Integer, java.util.Set<BodyPart>> copy = new HashMap<>();
        swing.parts.forEach((id, set) -> copy.put(id, java.util.Set.copyOf(set)));
        LAST_PARTS.put(player, copy);
        String detail = (cancelled != null ? cancelled + "; " : "") + String.join("; ", swing.log);
        LAST_DETAIL.put(player, detail);
        if (detail.length() > 250) {
            detail = detail.substring(0, 250);
        }
        AttackResultPayload result = new AttackResultPayload(swing.attackId, cancelled == null, detail, swing.struck.size(), parts);
        if (DismembermentConfig.DEBUG_LOGGING.get()) {
            RealisticDismemberment.LOGGER.info("[combat] {} attack {}: {}", player.getGameProfile().getName(), swing.attackId, String.join("; ", swing.log));
        }
        LISTENERS.forEach(l -> l.accept(player, result));
        send(player, result);
    }

    /** True while the player has a released swing that has not finished its active phase. */
    public static boolean swinging(Player player) {
        PlayerCombat c = PLAYERS.get(player);
        return c != null && c.swing != null;
    }

    /** Reason of the player's last refused attack packet, or "". */
    public static String lastRefusal(Player player) {
        PlayerCombat c = PLAYERS.get(player);
        return c == null ? "" : c.lastRefusal;
    }

    /** Profiling counters: nanoseconds in blade sweeps, nanoseconds applying hits, candidates tested, swing ticks. */
    public static final long[] STATS = new long[4];

    public static int rejectedCount(Player player) {
        PlayerCombat c = PLAYERS.get(player);
        return c == null ? 0 : c.rejected;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PLAYERS.remove(event.getEntity());
    }

    private static void send(Player p, AttackResultPayload payload) {
        if (p instanceof ServerPlayer player && !(player instanceof net.neoforged.neoforge.common.util.FakePlayer)
                && player.connection != null && player.connection.hasChannel(payload)) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    /** Animation for everyone who sees the player (the attacker animates its own swing locally). */
    private static void broadcast(Player player, SwingPayload payload) {
        if (player.level() instanceof ServerLevel level) {
            for (ServerPlayer other : level.players()) {
                if (other != player && !(other instanceof net.neoforged.neoforge.common.util.FakePlayer) && other.distanceToSqr(player) <= 64 * 64
                        && other.connection != null && other.connection.hasChannel(payload)) {
                    PacketDistributor.sendToPlayer(other, payload);
                }
            }
        }
    }
}
