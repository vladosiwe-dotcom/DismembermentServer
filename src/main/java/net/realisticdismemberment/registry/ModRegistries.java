package net.realisticdismemberment.registry;

import java.util.function.Supplier;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.realisticdismemberment.RealisticDismemberment;
import net.realisticdismemberment.bodypart.BodyState;
import net.realisticdismemberment.detached.DetachedPartEntity;

public final class ModRegistries {
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, RealisticDismemberment.MOD_ID);
    private static final DeferredRegister<ParticleType<?>> PARTICLES = DeferredRegister.create(Registries.PARTICLE_TYPE, RealisticDismemberment.MOD_ID);
    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, RealisticDismemberment.MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, RealisticDismemberment.MOD_ID);

    /** Body-part state. Serialised with the entity; not copied on death, so players respawn whole. */
    public static final Supplier<AttachmentType<BodyState>> BODY_STATE = ATTACHMENTS.register("body_state",
            () -> AttachmentType.builder(BodyState::new).serialize(BodyState.CODEC).build());

    public static final DeferredHolder<EntityType<?>, EntityType<DetachedPartEntity>> DETACHED_PART = ENTITIES.register("detached_part",
            () -> EntityType.Builder.<DetachedPartEntity>of(DetachedPartEntity::new, MobCategory.MISC)
                    .sized(0.35F, 0.35F)
                    .clientTrackingRange(8)
                    .updateInterval(2)
                    .noSummon()
                    .build(RealisticDismemberment.id("detached_part").toString()));

    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> BLOOD_DROP = PARTICLES.register("blood_drop", () -> new SimpleParticleType(false));
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> BLOOD_MIST = PARTICLES.register("blood_mist", () -> new SimpleParticleType(false));
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> BLOOD_STAIN = PARTICLES.register("blood_stain", () -> new SimpleParticleType(false));
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> BONE_CHIP = PARTICLES.register("bone_chip", () -> new SimpleParticleType(false));

    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND_FLESH_HIT = sound("flesh_hit");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND_HEAVY_HIT = sound("heavy_hit");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND_SEVER = sound("sever");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND_BONE_BREAK = sound("bone_break");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND_SPLATTER = sound("splatter");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND_PART_LAND = sound("part_land");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND_DECAPITATION = sound("decapitation");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND_ARROW_PIERCE = sound("arrow_pierce");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND_ARROW_STUCK = sound("arrow_stuck");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND_BONE_HIT = sound("bone_hit");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND_BLOCK = sound("block");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND_PARRY = sound("parry");
    public static final DeferredHolder<SoundEvent, SoundEvent> SOUND_GUARD_BREAK = sound("guard_break");

    /** Data-pack damage type used when an injury, not the blow itself, finishes a creature (decapitation, crushed skull). */
    public static final ResourceKey<DamageType> FATAL_INJURY = ResourceKey.create(Registries.DAMAGE_TYPE, RealisticDismemberment.id("fatal_injury"));

    private ModRegistries() {}

    private static DeferredHolder<SoundEvent, SoundEvent> sound(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(RealisticDismemberment.id(name)));
    }

    public static void register(IEventBus modBus) {
        ENTITIES.register(modBus);
        PARTICLES.register(modBus);
        SOUNDS.register(modBus);
        ATTACHMENTS.register(modBus);
    }
}
