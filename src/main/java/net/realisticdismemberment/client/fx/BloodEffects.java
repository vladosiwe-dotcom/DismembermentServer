package net.realisticdismemberment.client.fx;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.realisticdismemberment.adapter.AdapterRegistry;
import net.realisticdismemberment.adapter.BloodType;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.behavior.BehaviorController;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.config.ClientConfig;
import net.realisticdismemberment.detached.DetachedPartEntity;
import net.realisticdismemberment.hit.AttackType;
import net.realisticdismemberment.hit.BodyFrame;
import net.realisticdismemberment.network.HitEffectPayload;
import net.realisticdismemberment.registry.ModRegistries;

/**
 * VisualEffects: turns server hit reports into particles and sounds, scaled by the local client settings.
 */
public final class BloodEffects {
    private record Bleed(BodyPart part, BloodType blood, int ticksLeft) {}

    /** Stumps keep spurting for a while after a cut (entity id -> wound). */
    private static final Map<Integer, Bleed> BLEEDING = new HashMap<>();
    private static int particleBudget;

    private BloodEffects() {}

    public static void onHit(HitEffectPayload payload) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        RandomSource random = level.random;
        BloodType blood = BloodType.byIndex(payload.bloodType());
        AttackType type = AttackType.values()[Math.floorMod(payload.attackType(), AttackType.values().length)];
        Vec3 point = payload.point();
        Vec3 dir = payload.direction();
        boolean severed = payload.has(HitEffectPayload.FLAG_SEVERED);
        boolean heavy = payload.has(HitEffectPayload.FLAG_HEAVY);
        boolean fatal = payload.has(HitEffectPayload.FLAG_FATAL);
        boolean broken = payload.has(HitEffectPayload.FLAG_BROKEN);

        boolean separated = payload.has(HitEffectPayload.FLAG_SEPARATED);
        if (separated) {
            // the head leaves the body: its own sound and a fountain from the neck
            float volume = ClientConfig.SOUND_VOLUME.get().floatValue();
            if (volume > 0.0F) {
                play(level, point, ModRegistries.SOUND_DECAPITATION.get(), volume, 0.95F + random.nextFloat() * 0.1F);
            }
        } else {
            playSounds(level, point, blood, type, severed, broken, heavy, fatal, payload.intensity(), random);
            if (payload.has(HitEffectPayload.FLAG_PROJECTILE) && ClientConfig.SOUND_VOLUME.get() > 0.0) {
                play(level, point, payload.has(HitEffectPayload.FLAG_PENETRATED) ? ModRegistries.SOUND_ARROW_PIERCE.get() : ModRegistries.SOUND_ARROW_STUCK.get(),
                        ClientConfig.SOUND_VOLUME.get().floatValue(), 0.9F + random.nextFloat() * 0.2F);
            }
        }

        double scale = ClientConfig.bloodScale();
        if (scale <= 0.0 || blood == BloodType.NONE) {
            return;
        }
        particleBudget = ClientConfig.MAX_PARTICLES_PER_HIT.get();
        int drops = (int) Math.round((6 + payload.intensity() * 8 + (severed ? 22 : 0) + (fatal ? 14 : 0)) * scale);

        // the blow drives blood out of the exit side and back towards the attacker
        for (int i = 0; i < drops; i++) {
            boolean forward = random.nextFloat() < 0.65F;
            double speed = 0.08 + random.nextDouble() * (0.16 + payload.intensity() * 0.06);
            Vec3 base = forward ? dir : dir.scale(-0.6);
            Vec3 v = base.scale(speed).add(gaussian(random, 0.06)).add(0.0, 0.06 + random.nextDouble() * 0.1, 0.0);
            spawnColored(level, blood.isLiquid() ? ModRegistries.BLOOD_DROP.get() : ModRegistries.BONE_CHIP.get(), point, v, blood, random);
        }
        int mist = (int) Math.round((2 + payload.intensity() * 2 + (heavy ? 4 : 0)) * scale);
        for (int i = 0; i < mist && blood.isLiquid(); i++) {
            Vec3 v = dir.scale(0.05 + random.nextDouble() * 0.08).add(gaussian(random, 0.03));
            spawnColored(level, ModRegistries.BLOOD_MIST.get(), point, v, blood, random);
        }
        if (!blood.isLiquid()) {
            // bone dust puff for skeletons
            for (int i = 0; i < mist; i++) {
                spawnColored(level, ModRegistries.BLOOD_MIST.get(), point, gaussian(random, 0.04), blood, random);
            }
        }
        if (heavy && ClientConfig.HEAVY_HIT_EFFECTS.get()) {
            // radial burst on heavy impacts
            for (int i = 0; i < 10 * scale; i++) {
                double a = random.nextDouble() * Math.PI * 2.0;
                Vec3 v = new Vec3(Math.cos(a) * 0.22, random.nextDouble() * 0.12, Math.sin(a) * 0.22);
                spawnColored(level, blood.isLiquid() ? ModRegistries.BLOOD_DROP.get() : ModRegistries.BONE_CHIP.get(), point, v, blood, random);
            }
        }
        if (severed || fatal) {
            BodyPart part = BodyPart.byIndex(payload.part());
            BLEEDING.put(payload.entityId(), new Bleed(part, blood, severed ? 60 : 30));
        }
    }

    private static void playSounds(ClientLevel level, Vec3 p, BloodType blood, AttackType type, boolean severed, boolean broken,
                                   boolean heavy, boolean fatal, float intensity, RandomSource random) {
        float volume = ClientConfig.SOUND_VOLUME.get().floatValue();
        if (volume <= 0.0F) {
            return;
        }
        float pitch = 0.9F + random.nextFloat() * 0.2F;
        if (blood == BloodType.METAL) {
            play(level, p, net.minecraft.sounds.SoundEvents.CHAIN_HIT, volume, pitch);
            return;
        }
        if (blood == BloodType.SNOW) {
            play(level, p, net.minecraft.sounds.SoundEvents.SNOW_HIT, volume, pitch);
            return;
        }
        if (blood == BloodType.BONE || blood == BloodType.ASH) {
            play(level, p, ModRegistries.SOUND_BONE_HIT.get(), volume, pitch);
        } else {
            play(level, p, ModRegistries.SOUND_FLESH_HIT.get(), volume * Math.min(1.0F, 0.5F + intensity * 0.25F), pitch);
        }
        if (heavy) {
            play(level, p, ModRegistries.SOUND_HEAVY_HIT.get(), volume, 0.85F + random.nextFloat() * 0.15F);
        }
        if (broken || (!blood.isLiquid() && type == AttackType.BLUNT)) {
            play(level, p, ModRegistries.SOUND_BONE_BREAK.get(), volume, 0.9F + random.nextFloat() * 0.25F);
        }
        if (severed) {
            play(level, p, ModRegistries.SOUND_SEVER.get(), volume, 0.9F + random.nextFloat() * 0.2F);
        }
        if ((severed || fatal) && blood.isLiquid()) {
            play(level, p, ModRegistries.SOUND_SPLATTER.get(), volume * 0.8F, 0.9F + random.nextFloat() * 0.2F);
        }
    }

    private static void play(ClientLevel level, Vec3 p, SoundEvent sound, float volume, float pitch) {
        level.playLocalSound(p.x, p.y, p.z, sound, SoundSource.HOSTILE, volume, pitch, false);
    }

    /** Called every client tick: stumps keep bleeding. */
    public static void tick() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            BLEEDING.clear();
            return;
        }
        double scale = ClientConfig.bloodScale();
        Iterator<Map.Entry<Integer, Bleed>> it = BLEEDING.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Bleed> entry = it.next();
            Bleed bleed = entry.getValue();
            Entity entity = level.getEntity(entry.getKey());
            if (bleed.ticksLeft() <= 0 || !(entity instanceof LivingEntity living) || entity.isRemoved()) {
                it.remove();
                continue;
            }
            entry.setValue(new Bleed(bleed.part(), bleed.blood(), bleed.ticksLeft() - 1));
            if (scale <= 0.0 || !bleed.blood().isLiquid() || level.random.nextFloat() > 0.6F * scale) {
                continue;
            }
            CreatureAdapter adapter = AdapterRegistry.find(living);
            if (adapter == null) {
                continue;
            }
            BodyFrame frame = BodyFrame.of(living, adapter.layout(living), BehaviorController.isProne(living));
            BodyPart stump = bleed.part().parent() != null ? bleed.part().parent() : BodyPart.TORSO;
            if (bleed.part() == BodyPart.NECK || bleed.part() == BodyPart.HEAD) {
                stump = BodyPart.NECK;
            }
            Vec3 at = frame.zoneCenter(stump);
            float pulse = (float) Math.max(0.0, Math.sin(bleed.ticksLeft() * 0.5));
            Vec3 v = new Vec3(0.0, 0.05 + pulse * 0.12, 0.0).add(gaussian(level.random, 0.05));
            particleBudget = 4;
            spawnColored(level, ModRegistries.BLOOD_DROP.get(), at, v, bleed.blood(), level.random);
        }
    }

    /** A freshly cut part drips while it flies. */
    public static void trail(DetachedPartEntity part) {
        double scale = ClientConfig.bloodScale();
        if (scale <= 0.0 || part.level().random.nextFloat() > 0.5F * scale) {
            return;
        }
        BloodType blood = part.bloodType();
        if (!blood.isLiquid()) {
            return;
        }
        particleBudget = 2;
        spawnColored((ClientLevel) part.level(), ModRegistries.BLOOD_DROP.get(), part.position().add(0.0, 0.1, 0.0),
                gaussian(part.level().random, 0.02), blood, part.level().random);
    }

    /** Thud and splash when a part lands. */
    public static void impact(DetachedPartEntity part, float speed) {
        ClientLevel level = (ClientLevel) part.level();
        float volume = ClientConfig.SOUND_VOLUME.get().floatValue() * Math.min(1.0F, speed * 2.5F);
        if (volume > 0.05F) {
            play(level, part.position(), ModRegistries.SOUND_PART_LAND.get(), volume, 0.8F + level.random.nextFloat() * 0.3F);
        }
        double scale = part.bloodType().isLiquid() ? ClientConfig.bloodScale() : 0.0;
        int n = (int) Math.round(3 * scale * Math.min(1.0F, speed * 3.0F));
        particleBudget = n;
        for (int i = 0; i < n; i++) {
            spawnColored(level, ModRegistries.BLOOD_DROP.get(), part.position().add(0.0, 0.05, 0.0),
                    gaussian(level.random, 0.05).add(0.0, 0.08, 0.0), part.bloodType(), level.random);
        }
    }

    private static void spawnColored(ClientLevel level, ParticleOptions type, Vec3 at, Vec3 v, BloodType blood, RandomSource random) {
        if (particleBudget-- <= 0) {
            return;
        }
        Particle particle = Minecraft.getInstance().particleEngine.createParticle(type, at.x, at.y, at.z, v.x, v.y, v.z);
        if (particle != null) {
            float shade = 0.8F + random.nextFloat() * 0.35F;
            particle.setColor(Math.min(1.0F, blood.r * shade), Math.min(1.0F, blood.g * shade), Math.min(1.0F, blood.b * shade));
        }
    }

    private static Vec3 gaussian(RandomSource random, double sigma) {
        return new Vec3(random.nextGaussian() * sigma, random.nextGaussian() * sigma, random.nextGaussian() * sigma);
    }
}
