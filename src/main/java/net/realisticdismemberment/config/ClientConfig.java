package net.realisticdismemberment.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Client-only visual settings. Never affects gameplay. */
public final class ClientConfig {
    public static final ModConfigSpec SPEC;

    public static final ModConfigSpec.BooleanValue EFFECTS_ENABLED;
    public static final ModConfigSpec.DoubleValue BLOOD_INTENSITY;
    public static final ModConfigSpec.BooleanValue GROUND_DECALS;
    public static final ModConfigSpec.IntValue DECAL_LIFETIME_SECONDS;
    public static final ModConfigSpec.BooleanValue WOUND_OVERLAYS;
    public static final ModConfigSpec.BooleanValue HIDE_SEVERED_PARTS;
    public static final ModConfigSpec.BooleanValue DEATH_CONVULSIONS;
    public static final ModConfigSpec.BooleanValue INJURY_ANIMATIONS;
    public static final ModConfigSpec.BooleanValue HEAVY_HIT_EFFECTS;
    public static final ModConfigSpec.DoubleValue SOUND_VOLUME;
    public static final ModConfigSpec.IntValue MAX_PARTICLES_PER_HIT;

    public enum CombatMode { HYBRID, CLASSIC, DIRECTIONAL_ONLY }

    public static final ModConfigSpec.EnumValue<CombatMode> COMBAT_MODE;
    public static final ModConfigSpec.BooleanValue DIRECTIONAL_ATTACKS;
    public static final ModConfigSpec.DoubleValue MOUSE_SENSITIVITY;
    public static final ModConfigSpec.DoubleValue VERTICAL_MOUSE_SENSITIVITY;
    public static final ModConfigSpec.DoubleValue MINIMUM_MOUSE_GESTURE;
    public static final ModConfigSpec.DoubleValue CAMERA_DAMPING;
    public static final ModConfigSpec.BooleanValue TARGET_LOCK;
    public static final ModConfigSpec.DoubleValue TARGET_LOCK_ANGLE;
    public static final ModConfigSpec.DoubleValue TARGET_LOCK_DISTANCE;
    public static final ModConfigSpec.EnumValue<net.realisticdismemberment.combat.direction.AttackDirection> DEFAULT_ATTACK_DIRECTION;
    public static final ModConfigSpec.BooleanValue LOCAL_ANIMATION_PREDICTION;
    public static final ModConfigSpec.BooleanValue WEAPON_TRAILS;
    public static final ModConfigSpec.BooleanValue CAMERA_MOTION;
    public static final ModConfigSpec.EnumValue<AnimationMode> ANIMATION_MODE;

    /** How much of the body the combat animations may move (the fight itself never depends on it). */
    public enum AnimationMode {
        /** Arms, torso and legs. */
        FULL,
        /** Arms only: torso and legs are left to vanilla or to another animation mod / resource pack. */
        ARMS_ONLY,
        /** No combat poses at all (another mod animates everything); blows, blocks and parries still work. */
        OFF
    }

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("visuals");
        EFFECTS_ENABLED = b.comment("Master switch for blood and impact effects.").define("effects", true);
        BLOOD_INTENSITY = b.comment("Scales the amount of blood particles. 0 disables blood.").defineInRange("bloodIntensity", 1.0, 0.0, 4.0);
        GROUND_DECALS = b.comment("Blood stains on the ground.").define("groundDecals", true);
        DECAL_LIFETIME_SECONDS = b.defineInRange("decalLifetimeSeconds", 30, 1, 600);
        WOUND_OVERLAYS = b.comment("Draw wounds on damaged body parts.").define("woundOverlays", true);
        HIDE_SEVERED_PARTS = b.comment("Remove severed parts from creature models (disable only for debugging).").define("hideSeveredParts", true);
        DEATH_CONVULSIONS = b.comment("Twitching during death animations.").define("deathConvulsions", true);
        INJURY_ANIMATIONS = b.comment("Limping and crawling animation changes.").define("injuryAnimations", true);
        HEAVY_HIT_EFFECTS = b.comment("Extra impact burst on heavy blows.").define("heavyHitEffects", true);
        SOUND_VOLUME = b.comment("Volume of dismemberment sounds.").defineInRange("soundVolume", 1.0, 0.0, 2.0);
        MAX_PARTICLES_PER_HIT = b.comment("Hard cap of particles spawned by one hit.").defineInRange("maxParticlesPerHit", 80, 0, 1000);
        b.pop();
        b.comment("Directional melee combat (timings are in the server config).").push("combat");
        COMBAT_MODE = b.comment("HYBRID: aim at a body part and choose the swing direction with the mouse (default).",
                "CLASSIC: vanilla clicks; dismemberment still works from the crosshair.",
                "DIRECTIONAL_ONLY: the mouse chooses the direction; the swing is centred on the view, no target lock.")
                .defineEnum("combatMode", CombatMode.HYBRID);
        DIRECTIONAL_ATTACKS = b.comment("Master switch for directional attacks on this client.").define("directionalAttacksEnabled", true);
        MOUSE_SENSITIVITY = b.comment("Scale of horizontal mouse movement for attack gestures (independent of the camera sensitivity).")
                .defineInRange("mouseSensitivity", 1.0, 0.05, 10.0);
        VERTICAL_MOUSE_SENSITIVITY = b.comment("Scale of vertical mouse movement for attack gestures.").defineInRange("verticalMouseSensitivity", 1.0, 0.05, 10.0);
        MINIMUM_MOUSE_GESTURE = b.comment("Smallest gesture (raw mouse counts after scaling) that chooses a direction.")
                .defineInRange("minimumMouseGesture", 12.0, 0.0, 1000.0);
        CAMERA_DAMPING = b.comment("Camera turn speed while winding up an attack (1 = unchanged, 0 = frozen).").defineInRange("cameraDamping", 0.35, 0.0, 1.0);
        TARGET_LOCK = b.comment("Keep the swing centred on the body part aimed at when the attack started.").define("targetLockEnabled", true);
        TARGET_LOCK_ANGLE = b.comment("The lock holds while the view stays within this angle (degrees) of the locked point.")
                .defineInRange("targetLockAngle", 25.0, 0.0, 90.0);
        TARGET_LOCK_DISTANCE = b.comment("Farthest target (blocks) that can be locked.").defineInRange("targetLockDistance", 4.5, 1.0, 8.0);
        DEFAULT_ATTACK_DIRECTION = b.comment("Direction used when the mouse did not move enough during the wind-up.")
                .defineEnum("defaultAttackDirection", net.realisticdismemberment.combat.direction.AttackDirection.LEFT_TO_RIGHT);
        LOCAL_ANIMATION_PREDICTION = b.comment("Animate the own swing immediately instead of waiting for the server.").define("localAnimationPrediction", true);
        WEAPON_TRAILS = b.comment("Draw a fading trail behind a swinging blade.").define("weaponTrails", true);
        CAMERA_MOTION = b.comment("First person: the view sways with your swings and shakes on blocks and parries; a parry flashes and briefly freezes the fight.")
                .define("cameraMotion", true);
        ANIMATION_MODE = b.comment("Combat animations: FULL (arms, torso, legs), ARMS_ONLY (leave torso and legs to other animation mods or",
                "resource packs such as Fresh Animations) or OFF (no combat poses; the fight works the same, it is server-side).")
                .defineEnum("animationMode", AnimationMode.FULL);
        b.pop();
        SPEC = b.build();
    }

    private ClientConfig() {}

    public static double bloodScale() {
        return SPEC.isLoaded() && EFFECTS_ENABLED.get() ? BLOOD_INTENSITY.get() : 0.0;
    }
}
