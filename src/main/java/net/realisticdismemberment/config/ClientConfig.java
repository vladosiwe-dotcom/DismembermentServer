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
        SPEC = b.build();
    }

    private ClientConfig() {}

    public static double bloodScale() {
        return SPEC.isLoaded() && EFFECTS_ENABLED.get() ? BLOOD_INTENSITY.get() : 0.0;
    }
}
