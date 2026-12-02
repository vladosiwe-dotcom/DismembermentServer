package net.realisticdismemberment.config;

import java.util.List;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-side (per world) settings. Stored in {@code serverconfig/realisticdismemberment-server.toml} and
 * synchronised to every client by NeoForge, so gameplay rules are always decided by the server.
 */
public final class DismembermentConfig {
    public static final ModConfigSpec SPEC;

    // general
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.BooleanValue SEVERING_ENABLED;
    public static final ModConfigSpec.BooleanValue ALLOW_PLAYER_DISMEMBERMENT;
    public static final ModConfigSpec.BooleanValue PLAYER_LIMB_DAMAGE;
    public static final ModConfigSpec.BooleanValue PLAYER_SEVERING;
    public static final ModConfigSpec.BooleanValue FALLBACK_ZONES;

    // damage
    public static final ModConfigSpec.DoubleValue SEVER_CHANCE;
    public static final ModConfigSpec.DoubleValue SEVER_THRESHOLD;
    public static final ModConfigSpec.DoubleValue PART_HEALTH_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue PART_DAMAGE_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue ZONE_DAMAGE_MULTIPLIERS;
    public static final ModConfigSpec.DoubleValue HEAD_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue NECK_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue TORSO_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue ARM_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue LEG_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue HEAD_DESTRUCTION_KILLS;
    public static final ModConfigSpec.BooleanValue TORSO_DESTRUCTION_KILLS;
    public static final ModConfigSpec.DoubleValue PART_REGEN_PER_SECOND;
    public static final ModConfigSpec.DoubleValue HEAL_TRANSFER;
    public static final ModConfigSpec.DoubleValue CRITICAL_THRESHOLD_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue CUTTING_EFFICIENCY_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue KILLING_BLOW_DISMEMBERMENT;
    public static final ModConfigSpec.DoubleValue KILLING_BLOW_CHANCE;
    public static final ModConfigSpec.BooleanValue CRAWLING_ENABLED;
    public static final ModConfigSpec.DoubleValue ACCUMULATION_SEVER_BONUS;
    public static final ModConfigSpec.DoubleValue LOW_HEALTH_DECAPITATION_BONUS;
    public static final ModConfigSpec.IntValue DECAPITATION_SEPARATION_TICKS;
    public static final ModConfigSpec.BooleanValue DIRECTIONAL_ENABLED;
    public static final ModConfigSpec.IntValue ATTACK_WINDUP_TIME;
    public static final ModConfigSpec.IntValue MAXIMUM_WINDUP_TIME;
    public static final ModConfigSpec.IntValue ACTIVE_ATTACK_TIME;
    public static final ModConfigSpec.IntValue ATTACK_RECOVERY_TIME;
    public static final ModConfigSpec.DoubleValue QUICK_ATTACK_DAMAGE;
    public static final ModConfigSpec.DoubleValue CHARGED_ATTACK_DAMAGE;
    public static final ModConfigSpec.DoubleValue EXTRA_PART_DAMAGE_SHARE;
    public static final ModConfigSpec.DoubleValue MAX_TARGET_LOCK_ANGLE;
    public static final ModConfigSpec.IntValue LATENCY_TOLERANCE_MS;
    public static final ModConfigSpec.BooleanValue GUARD_ENABLED;
    public static final ModConfigSpec.IntValue PARRY_WINDOW_MS;
    public static final ModConfigSpec.DoubleValue BLOCK_ANGLE;
    public static final ModConfigSpec.DoubleValue MAX_STAMINA;
    public static final ModConfigSpec.DoubleValue MOB_MAX_STAMINA;
    public static final ModConfigSpec.DoubleValue STAMINA_REGEN;
    public static final ModConfigSpec.IntValue STAMINA_REGEN_DELAY_MS;
    public static final ModConfigSpec.DoubleValue LIGHT_ATTACK_STAMINA;
    public static final ModConfigSpec.DoubleValue HEAVY_ATTACK_STAMINA;
    public static final ModConfigSpec.DoubleValue BLOCK_STAMINA_PER_DAMAGE;
    public static final ModConfigSpec.DoubleValue PARRY_STAMINA;
    public static final ModConfigSpec.IntValue PARRY_STAGGER_TICKS;
    public static final ModConfigSpec.IntValue GUARD_BREAK_TICKS;
    public static final ModConfigSpec.IntValue RIPOSTE_WINDOW_TICKS;
    public static final ModConfigSpec.IntValue COMBO_MAX;
    public static final ModConfigSpec.DoubleValue HEAVY_CHARGE;
    public static final ModConfigSpec.DoubleValue HEAVY_DAMAGE;
    public static final ModConfigSpec.BooleanValue MOBS_GUARD;
    public static final ModConfigSpec.DoubleValue MOB_BLOCK_CHANCE;
    public static final ModConfigSpec.DoubleValue MOB_PARRY_CHANCE;
    public static final ModConfigSpec.BooleanValue STANCES_ENABLED;
    public static final ModConfigSpec.BooleanValue MOB_DIRECTIONAL_ATTACKS;
    public static final ModConfigSpec.DoubleValue MOB_WINDUP_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue MOB_SPAWN_WEAPONS;
    public static final ModConfigSpec.DoubleValue ZOMBIE_WEAPON_CHANCE;
    public static final ModConfigSpec.DoubleValue SKELETON_MELEE_CHANCE;
    public static final ModConfigSpec.DoubleValue MOB_STANCE_CHANCE;
    public static final ModConfigSpec.DoubleValue MOB_BLOW_DAMAGE;
    public static final ModConfigSpec.BooleanValue MATCH_VANILLA_PACE;
    public static final ModConfigSpec.DoubleValue COMBO_DAMAGE_FALLOFF;
    public static final ModConfigSpec.DoubleValue DIRECTIONAL_CRIT_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue BOW_SEVER_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue CROSSBOW_SEVER_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue PENETRATE_UNSEVERED;
    public static final ModConfigSpec.IntValue MAX_PENETRATIONS;
    public static final ModConfigSpec.BooleanValue DEBUG_LOGGING;
    public static final ModConfigSpec.BooleanValue PART_PHYSICS;
    public static final ModConfigSpec.BooleanValue PROJECTILES_ENABLED;
    public static final ModConfigSpec.BooleanValue PENETRATION_ENABLED;
    public static final ModConfigSpec.DoubleValue PENETRATION_MIN_SPEED;
    public static final ModConfigSpec.DoubleValue PENETRATION_ENERGY_LOSS;

    // behaviour
    public static final ModConfigSpec.BooleanValue BEHAVIOUR_CHANGES;
    public static final ModConfigSpec.DoubleValue ONE_LEG_SPEED;
    public static final ModConfigSpec.DoubleValue CRAWL_SPEED;
    public static final ModConfigSpec.DoubleValue WOUNDED_LEG_SPEED;
    public static final ModConfigSpec.DoubleValue ARMLESS_DAMAGE;
    public static final ModConfigSpec.DoubleValue WOUNDED_ARM_DAMAGE;
    public static final ModConfigSpec.BooleanValue HIT_REACTIONS;
    public static final ModConfigSpec.DoubleValue KNOCKBACK_SCALE;
    public static final ModConfigSpec.DoubleValue STAGGER_FORCE;

    // detached parts
    public static final ModConfigSpec.BooleanValue SPAWN_DETACHED_PARTS;
    public static final ModConfigSpec.IntValue DETACHED_LIFETIME_SECONDS;
    public static final ModConfigSpec.IntValue MAX_DETACHED_PARTS;
    public static final ModConfigSpec.DoubleValue DETACHED_IMPULSE;

    // creatures
    public static final ModConfigSpec.BooleanValue SUPPORT_ZOMBIES;
    public static final ModConfigSpec.BooleanValue SUPPORT_SKELETONS;
    public static final ModConfigSpec.BooleanValue SUPPORT_ILLAGERS;
    public static final ModConfigSpec.BooleanValue SUPPORT_VILLAGERS;
    public static final ModConfigSpec.BooleanValue SUPPORT_PIGLINS;
    public static final ModConfigSpec.BooleanValue SUPPORT_WITCHES;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> ENTITY_BLACKLIST;

    // network / performance
    public static final ModConfigSpec.IntValue EFFECT_RANGE;
    public static final ModConfigSpec.IntValue SYNC_INTERVAL_TICKS;

    // integrations

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();

        b.push("general");
        ENABLED = b.comment("Master switch. When false the mod does nothing.").define("enabled", true);
        SEVERING_ENABLED = b.comment("Allow body parts to be cut off. When false, parts can still be damaged and broken.").define("severing", true);
        FALLBACK_ZONES = b.comment("Unsupported creatures still get head/torso/leg hit zones (damage multipliers and blood only, never severing).")
                .define("fallbackZones", true);
        b.pop();
        b.comment("Players are excluded from the body-part system by default. Nothing below has any effect unless",
                "allowPlayerDismemberment is set to true deliberately.").push("players");
        ALLOW_PLAYER_DISMEMBERMENT = b.comment("Master switch for players. When false (default) players never get body-part state,",
                        "never lose limbs or heads and their model is never changed, whatever the options below say.")
                .define("allowPlayerDismemberment", false);
        PLAYER_LIMB_DAMAGE = b.comment("With the master switch on: track body-part damage on players.").define("playerLimbDamage", false);
        PLAYER_SEVERING = b.comment("With the master switch on: players can lose limbs (restored on respawn).").define("playerSevering", false);
        b.pop();

        b.push("damage");
        SEVER_CHANCE = b.comment("Base chance that a destroyed part is cut off by a slashing blow (scaled by attack type and force).")
                .defineInRange("severChance", 0.85, 0.0, 1.0);
        SEVER_THRESHOLD = b.comment("A single blow must deal at least this fraction of the part's max health to sever it.")
                .defineInRange("severThreshold", 0.30, 0.0, 1.0);
        PART_HEALTH_MULTIPLIER = b.comment("Scales the health pool of every body part.").defineInRange("partHealthMultiplier", 1.0, 0.05, 20.0);
        PART_DAMAGE_MULTIPLIER = b.comment("Scales the damage dealt to body parts (not to the creature's health).")
                .defineInRange("partDamageMultiplier", 1.0, 0.0, 20.0);
        ZONE_DAMAGE_MULTIPLIERS = b.comment("Modify the creature's health damage depending on the struck zone.").define("zoneDamageMultipliers", true);
        HEAD_MULTIPLIER = b.defineInRange("headMultiplier", 1.4, 0.0, 10.0);
        NECK_MULTIPLIER = b.defineInRange("neckMultiplier", 1.25, 0.0, 10.0);
        TORSO_MULTIPLIER = b.defineInRange("torsoMultiplier", 1.0, 0.0, 10.0);
        ARM_MULTIPLIER = b.defineInRange("armMultiplier", 0.85, 0.0, 10.0);
        LEG_MULTIPLIER = b.defineInRange("legMultiplier", 0.9, 0.0, 10.0);
        HEAD_DESTRUCTION_KILLS = b.comment("Destroying the head (or cutting the neck) kills creatures whose head is vital.").define("headDestructionKills", true);
        TORSO_DESTRUCTION_KILLS = b.comment("Destroying the torso kills the creature.").define("torsoDestructionKills", true);
        PART_REGEN_PER_SECOND = b.comment("Fraction of max health every attached part regenerates per second.")
                .defineInRange("partRegenPerSecond", 0.004, 0.0, 1.0);
        HEAL_TRANSFER = b.comment("When the creature heals N health, damaged parts recover N * this, spread over the parts.")
                .defineInRange("healTransfer", 1.5, 0.0, 20.0);
        CRITICAL_THRESHOLD_MULTIPLIER = b.comment("Scales every part's critical threshold (the health ratio below which a part is critically damaged and can be cut off).")
                .defineInRange("criticalThresholdMultiplier", 1.0, 0.0, 4.0);
        CUTTING_EFFICIENCY_MULTIPLIER = b.comment("Scales the cutting efficiency of every weapon and projectile.")
                .defineInRange("cuttingEfficiencyMultiplier", 1.0, 0.0, 10.0);
        KILLING_BLOW_DISMEMBERMENT = b.comment("A killing blow with a cutting weapon can take the struck limb or head off (decapitation),",
                        "a crushing killing blow to the head can shatter it.")
                .define("killingBlowDismemberment", true);
        KILLING_BLOW_CHANCE = b.comment("Chance of a killing-blow dismemberment at cutting efficiency 1 (scaled by the weapon).")
                .defineInRange("killingBlowChance", 0.6, 0.0, 1.0);
        ACCUMULATION_SEVER_BONUS = b.comment("Accumulated damage of a part raises the sever chance by up to this fraction (1.5x the part's health = full bonus).")
                .defineInRange("accumulationSeverBonus", 0.3, 0.0, 2.0);
        LOW_HEALTH_DECAPITATION_BONUS = b.comment("Low overall health of the creature raises the chance to cut the neck by up to this fraction.",
                        "Only for the neck, and only as a modifier: it never decapitates on its own.")
                .defineInRange("lowHealthDecapitationBonus", 0.5, 0.0, 2.0);
        DECAPITATION_SEPARATION_TICKS = b.comment("Ticks between the decapitating blow and the head leaving the body (the head tilts off the neck meanwhile).",
                        "0 separates instantly.")
                .defineInRange("decapitationSeparationTicks", 6, 0, 20);
        DEBUG_LOGGING = b.comment("Log every sever decision with all its factors (weapon, part, accumulation, health, chance).")
                .define("debugLogging", false);
        b.pop();

        b.push("behaviour");
        BEHAVIOUR_CHANGES = b.comment("Injuries change movement, weapon use and attacks.").define("enabled", true);
        ONE_LEG_SPEED = b.comment("Movement speed factor with one working leg (limping).").defineInRange("oneLegSpeed", 0.45, 0.0, 1.0);
        CRAWL_SPEED = b.comment("Movement speed factor when crawling without legs.").defineInRange("crawlSpeed", 0.25, 0.0, 1.0);
        WOUNDED_LEG_SPEED = b.comment("Movement speed contribution of a wounded leg.").defineInRange("woundedLegSpeed", 0.8, 0.0, 1.0);
        ARMLESS_DAMAGE = b.comment("Attack damage factor for creatures attacking without arms (bites).").defineInRange("armlessDamage", 0.5, 0.0, 1.0);
        WOUNDED_ARM_DAMAGE = b.comment("Attack damage factor with a wounded weapon arm.").defineInRange("woundedArmDamage", 0.75, 0.0, 1.0);
        HIT_REACTIONS = b.comment("Stagger, attack interruption and force-scaled knockback.").define("hitReactions", true);
        CRAWLING_ENABLED = b.comment("Creatures without working legs fall and crawl. When false they stay standing at crawl speed.")
                .define("crawling", true);
        KNOCKBACK_SCALE = b.comment("How much hit force amplifies knockback.").defineInRange("knockbackScale", 0.6, 0.0, 5.0);
        STAGGER_FORCE = b.comment("Hits at or above this force stagger and interrupt the target.").defineInRange("staggerForce", 1.6, 0.0, 100.0);
        b.pop();

        b.push("detachedParts");
        SPAWN_DETACHED_PARTS = b.comment("Spawn physical body parts when something is cut off.").define("enabled", true);
        DETACHED_LIFETIME_SECONDS = b.comment("Seconds a detached part stays in the world.").defineInRange("lifetimeSeconds", 60, 2, 3600);
        MAX_DETACHED_PARTS = b.comment("Maximum detached parts per dimension; the oldest disappear first.").defineInRange("maxParts", 48, 0, 1024);
        DETACHED_IMPULSE = b.comment("Scales the launch velocity of detached parts.").defineInRange("impulse", 1.0, 0.0, 10.0);
        PART_PHYSICS = b.comment("Detached parts bounce and tumble. When false they simply drop and lie still.").define("physics", true);
        b.pop();

        b.push("projectiles");
        PROJECTILES_ENABLED = b.comment("Arrows, bolts and tridents damage and sever the body part they hit.").define("enabled", true);
        PENETRATION_ENABLED = b.comment("A projectile that cuts a limb off keeps flying (the same projectile) if it has energy left.")
                .define("penetration", true);
        PENETRATION_MIN_SPEED = b.comment("Minimum remaining speed (blocks per tick) for a projectile to keep flying after passing through.")
                .defineInRange("minimumSpeed", 0.6, 0.0, 10.0);
        PENETRATION_ENERGY_LOSS = b.comment("Scales the energy a projectile loses passing through a part (part penetration resistance).")
                .defineInRange("energyLoss", 1.0, 0.0, 10.0);
        PENETRATE_UNSEVERED = b.comment("A projectile with enough energy may pass through a limb without cutting it off (never through the skull).")
                .define("penetrateUnsevered", true);
        MAX_PENETRATIONS = b.comment("Maximum number of creatures one projectile may pass through.").defineInRange("maxPenetrations", 3, 0, 16);
        BOW_SEVER_MULTIPLIER = b.comment("Sever chance multiplier for arrows shot from a bow.").defineInRange("bowSeverMultiplier", 1.0, 0.0, 5.0);
        CROSSBOW_SEVER_MULTIPLIER = b.comment("Sever chance multiplier for bolts shot from a crossbow.").defineInRange("crossbowSeverMultiplier", 1.35, 0.0, 5.0);
        b.pop();

        b.push("creatures");
        SUPPORT_ZOMBIES = b.define("zombies", true);
        SUPPORT_SKELETONS = b.define("skeletons", true);
        SUPPORT_ILLAGERS = b.comment("Pillagers, vindicators, evokers, illusioners.").define("illagers", true);
        SUPPORT_VILLAGERS = b.comment("Villagers and wandering traders.").define("villagers", true);
        SUPPORT_PIGLINS = b.define("piglins", true);
        SUPPORT_WITCHES = b.define("witches", true);
        ENTITY_BLACKLIST = b.comment("Entity ids that are never handled, e.g. [\"minecraft:husk\"].")
                .defineListAllowEmpty("blacklist", List.of(), () -> "minecraft:husk", o -> o instanceof String);
        b.pop();

        b.comment("Directional melee combat: the client chooses the swing direction with the mouse, the server swings the",
                "blade along that path and damages only what the blade really crosses. Times are authoritative (server).").push("directionalCombat");
        DIRECTIONAL_ENABLED = b.comment("Accept directional attacks from clients. When false every attack is a vanilla attack.").define("enabled", true);
        ATTACK_WINDUP_TIME = b.comment("Shortest wind-up (ms) of a sword; quicker releases are quick attacks with no charge.")
                .defineInRange("attackWindupTime", 150, 50, 2000);
        MAXIMUM_WINDUP_TIME = b.comment("Wind-up (ms) at which a sword swing is fully charged; holding longer releases automatically.")
                .defineInRange("maximumWindupTime", 700, 100, 5000);
        ACTIVE_ATTACK_TIME = b.comment("Active phase (ms) of a sword swing: the only time the blade deals damage.")
                .defineInRange("activeAttackTime", 180, 50, 1000);
        ATTACK_RECOVERY_TIME = b.comment("Recovery (ms) of a sword swing before the next attack.").defineInRange("attackRecoveryTime", 350, 0, 3000);
        QUICK_ATTACK_DAMAGE = b.comment("Damage multiplier of an uncharged swing (vanilla attack damage x this).")
                .defineInRange("quickAttackDamage", 0.75, 0.0, 5.0);
        CHARGED_ATTACK_DAMAGE = b.comment("Damage multiplier of a fully charged swing.").defineInRange("chargedAttackDamage", 1.1, 0.0, 5.0);
        EXTRA_PART_DAMAGE_SHARE = b.comment("Share of the swing's damage a further body part takes when the same blade crosses several parts",
                "of one creature (part damage only; the creature is damaged once per swing).").defineInRange("extraPartDamageShare", 0.5, 0.0, 1.0);
        MAX_TARGET_LOCK_ANGLE = b.comment("Largest angle (degrees) between the view and a locked target point that still centres the swing on it.")
                .defineInRange("maxTargetLockAngle", 30.0, 0.0, 90.0);
        LATENCY_TOLERANCE_MS = b.comment("Allowance (ms) for network delay when the server checks wind-up times and attack rates.")
                .defineInRange("latencyToleranceMs", 150, 0, 2000);
        COMBO_MAX = b.comment("Attacks that can be chained: a new attack started early in the recovery of the previous one skips the rest of",
                "the recovery and winds up faster.").defineInRange("comboMax", 3, 1, 10);
        HEAVY_CHARGE = b.comment("Wind-up charge (0..1) from which a swing is a heavy attack (more damage, more stamina, hard to block).")
                .defineInRange("heavyCharge", 0.85, 0.0, 1.0);
        HEAVY_DAMAGE = b.comment("Damage multiplier of a heavy attack (replaces the charge multiplier, does not stack with it;",
                "a heavy blow is never a vanilla critical hit as well).").defineInRange("heavyDamage", 1.3, 1.0, 5.0);
        MATCH_VANILLA_PACE = b.comment("Balance: scale the damage of quick blows by the weapon's vanilla attack speed, so that the damage per second",
                "of fast swings stays close to vanilla for every weapon (an axe or mace swung as fast as a sword hits softer).").define("matchVanillaPace", true);
        COMBO_DAMAGE_FALLOFF = b.comment("Each further blow of a combo deals this much less (0.15: 100%, 85%, 70%...).")
                .defineInRange("comboDamageFalloff", 0.15, 0.0, 0.5);
        DIRECTIONAL_CRIT_MULTIPLIER = b.comment("Damage multiplier of a vanilla critical hit (jumping) made with a directional blow (vanilla 1.5).")
                .defineInRange("criticalHitMultiplier", 1.25, 1.0, 3.0);
        b.pop();

        b.comment("Blocking, parrying and stamina (directional combat).",
                "Hold the use key with a weapon to block the blows coming from where you look; raise the block just before a blow",
                "lands to parry it.").push("guard");
        GUARD_ENABLED = b.comment("Blocking, parrying and stamina.").define("enabled", true);
        PARRY_WINDOW_MS = b.comment("A blow that lands within this time after the block was raised is parried.").defineInRange("parryWindowMs", 250, 0, 2000);
        BLOCK_ANGLE = b.comment("Half angle (degrees) of the cone around the defender's view that a block covers.").defineInRange("blockAngle", 70.0, 10.0, 180.0);
        MAX_STAMINA = b.comment("Stamina of players.").defineInRange("maxStamina", 20.0, 1.0, 1000.0);
        MOB_MAX_STAMINA = b.comment("Stamina of guarding mobs.").defineInRange("mobMaxStamina", 14.0, 1.0, 1000.0);
        STAMINA_REGEN = b.comment("Stamina recovered per second (a quarter of it while blocking).").defineInRange("staminaRegen", 5.0, 0.0, 100.0);
        STAMINA_REGEN_DELAY_MS = b.comment("No recovery for this long after stamina was spent.").defineInRange("staminaRegenDelayMs", 900, 0, 10000);
        LIGHT_ATTACK_STAMINA = b.comment("Stamina of a light attack (combo attacks cost three quarters).").defineInRange("lightAttackStamina", 2.0, 0.0, 100.0);
        HEAVY_ATTACK_STAMINA = b.comment("Stamina of a heavy attack.").defineInRange("heavyAttackStamina", 5.0, 0.0, 100.0);
        BLOCK_STAMINA_PER_DAMAGE = b.comment("Stamina a block costs per point of damage of the blocked blow (heavy attacks x1.5).")
                .defineInRange("blockStaminaPerDamage", 0.9, 0.0, 100.0);
        PARRY_STAMINA = b.comment("Stamina a successful parry costs.").defineInRange("parryStamina", 1.0, 0.0, 100.0);
        PARRY_STAGGER_TICKS = b.comment("How long a parried attacker is staggered.").defineInRange("parryStaggerTicks", 22, 0, 200);
        GUARD_BREAK_TICKS = b.comment("How long a defender whose stamina ran out under a blow is staggered (cannot block again).")
                .defineInRange("guardBreakTicks", 30, 0, 200);
        RIPOSTE_WINDOW_TICKS = b.comment("After a parry, an attack started within this time winds up twice as fast.").defineInRange("riposteWindowTicks", 20, 0, 200);
        MOBS_GUARD = b.comment("Armed melee mobs block and parry players' directional attacks.").define("mobsGuard", true);
        MOB_BLOCK_CHANCE = b.comment("Chance an armed mob raises its guard against an attack it sees coming.").defineInRange("mobBlockChance", 0.45, 0.0, 1.0);
        MOB_PARRY_CHANCE = b.comment("Chance an armed mob times its guard to parry (included in the block chance).").defineInRange("mobParryChance", 0.2, 0.0, 1.0);
        STANCES_ENABLED = b.comment("Weapon stances (offensive / defensive), switched with the stance key.").define("stances", true);
        b.pop();

        b.comment("Armed humanoid mobs (zombies, skeletons with a melee weapon, piglins, vindicators...) fight with the same",
                "directional blows as players: wound up, visible, swept against bodies, blockable and parryable.").push("mobCombat");
        MOB_DIRECTIONAL_ATTACKS = b.comment("Armed mobs attack with directional blows instead of vanilla instant hits.").define("directionalAttacks", true);
        MOB_WINDUP_MULTIPLIER = b.comment("Mob wind-ups are this much longer than a player's quickest one (time to react).")
                .defineInRange("windupMultiplier", 1.6, 1.0, 5.0);
        MOB_SPAWN_WEAPONS = b.comment("Some zombies spawn with a melee weapon, some skeletons with a sword or axe instead of a bow.").define("spawnWithWeapons", true);
        ZOMBIE_WEAPON_CHANCE = b.comment("Chance a zombie (husk, zombie villager) spawns with a melee weapon.").defineInRange("zombieWeaponChance", 0.25, 0.0, 1.0);
        SKELETON_MELEE_CHANCE = b.comment("Chance a skeleton (stray, bogged) spawns with a sword or axe instead of a bow.").defineInRange("skeletonMeleeChance", 0.12, 0.0, 1.0);
        MOB_STANCE_CHANCE = b.comment("Chance an armed mob takes an offensive or defensive stance.").defineInRange("mobStanceChance", 0.5, 0.0, 1.0);
        MOB_BLOW_DAMAGE = b.comment("Damage multiplier of armed mobs' directional blows (their vanilla damage x this).")
                .defineInRange("mobBlowDamage", 0.8, 0.0, 5.0);
        b.pop();

        b.push("network");
        EFFECT_RANGE = b.comment("Players further than this (blocks) do not receive hit effects.").defineInRange("effectRange", 64, 8, 512);
        SYNC_INTERVAL_TICKS = b.comment("Minimum ticks between body-state syncs of one entity caused by regeneration (damage syncs immediately).")
                .defineInRange("regenSyncInterval", 40, 1, 1200);
        b.pop();

        SPEC = b.build();
    }

    private DismembermentConfig() {}

    public static boolean active() {
        return SPEC.isLoaded() && ENABLED.get();
    }
}
