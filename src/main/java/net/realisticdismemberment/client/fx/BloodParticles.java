package net.realisticdismemberment.client.fx;

import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.realisticdismemberment.config.ClientConfig;
import net.realisticdismemberment.registry.ModRegistries;
import org.joml.Quaternionf;

/** Particle implementations. Colours are applied by the spawner, sprites are greyscale. */
public final class BloodParticles {
    private BloodParticles() {}

    /** A falling droplet. Leaves a stain where it lands. */
    public static class Drop extends TextureSheetParticle {
        private final boolean stains;

        protected Drop(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, SpriteSet sprites, boolean stains) {
            super(level, x, y, z, vx, vy, vz);
            this.xd = vx;
            this.yd = vy;
            this.zd = vz;
            this.gravity = 1.1F;
            this.friction = 0.96F;
            this.quadSize = 0.035F + this.random.nextFloat() * 0.045F;
            this.lifetime = 40 + this.random.nextInt(30);
            this.stains = stains;
            this.pickSprite(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            if (this.onGround && this.isAlive()) {
                if (this.stains && ClientConfig.GROUND_DECALS.get() && this.random.nextFloat() < 0.45F) {
                    Particle stain = net.minecraft.client.Minecraft.getInstance().particleEngine.createParticle(
                            ModRegistries.BLOOD_STAIN.get(), this.x, Math.floor(this.y + 0.01) + 0.012, this.z, 0, 0, 0);
                    if (stain != null) {
                        stain.setColor(this.rCol * 0.8F, this.gCol * 0.8F, this.bCol * 0.8F);
                    }
                }
                this.remove();
            }
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
        }
    }

    /** A short-lived spray cloud at the point of impact. */
    public static class Mist extends TextureSheetParticle {
        private final SpriteSet sprites;

        protected Mist(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, SpriteSet sprites) {
            super(level, x, y, z, vx, vy, vz);
            this.xd = vx;
            this.yd = vy;
            this.zd = vz;
            this.sprites = sprites;
            this.gravity = 0.15F;
            this.friction = 0.86F;
            this.quadSize = 0.12F + this.random.nextFloat() * 0.12F;
            this.lifetime = 8 + this.random.nextInt(8);
            this.hasPhysics = false;
            this.setSpriteFromAge(sprites);
        }

        @Override
        public void tick() {
            super.tick();
            this.setSpriteFromAge(this.sprites);
            this.alpha = 0.85F * (1.0F - (float) this.age / this.lifetime);
            this.quadSize *= 1.04F;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    /** Fragment of bone that bounces once and settles. */
    public static class BoneChip extends TextureSheetParticle {
        protected BoneChip(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, SpriteSet sprites) {
            super(level, x, y, z, vx, vy, vz);
            this.xd = vx;
            this.yd = vy;
            this.zd = vz;
            this.gravity = 1.0F;
            this.friction = 0.95F;
            this.quadSize = 0.03F + this.random.nextFloat() * 0.035F;
            this.lifetime = 30 + this.random.nextInt(30);
            this.roll = this.random.nextFloat() * Mth.TWO_PI;
            this.oRoll = this.roll;
            this.pickSprite(sprites);
        }

        @Override
        public void tick() {
            this.oRoll = this.roll;
            super.tick();
            if (!this.onGround) {
                this.roll += 0.3F;
            }
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
        }
    }

    /** A blood stain lying flat on the ground, fading out at the end of its life. */
    public static class Stain extends TextureSheetParticle {
        private final float rotation;

        protected Stain(ClientLevel level, double x, double y, double z, SpriteSet sprites) {
            super(level, x, y, z);
            this.gravity = 0.0F;
            this.hasPhysics = false;
            this.xd = 0;
            this.yd = 0;
            this.zd = 0;
            this.quadSize = 0.12F + this.random.nextFloat() * 0.22F;
            this.lifetime = ClientConfig.DECAL_LIFETIME_SECONDS.get() * 20;
            this.rotation = this.random.nextFloat() * Mth.TWO_PI;
            this.pickSprite(sprites);
        }

        @Override
        public void tick() {
            this.xo = this.x;
            this.yo = this.y;
            this.zo = this.z;
            if (this.age++ >= this.lifetime) {
                this.remove();
                return;
            }
            float fadeStart = this.lifetime * 0.75F;
            this.alpha = this.age < fadeStart ? 0.92F : 0.92F * (1.0F - (this.age - fadeStart) / (this.lifetime - fadeStart));
            // a stain whose block disappeared falls with it
            if (this.level.getBlockState(BlockPos.containing(this.x, this.y - 0.05, this.z)).isAir()) {
                this.remove();
            }
        }

        @Override
        public void render(VertexConsumer buffer, Camera camera, float partialTicks) {
            Quaternionf flat = new Quaternionf().rotateX(-Mth.HALF_PI).rotateZ(this.rotation);
            this.renderRotatedQuad(buffer, camera, flat, partialTicks);
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    public record DropProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z, double vx, double vy, double vz) {
            return new Drop(level, x, y, z, vx, vy, vz, this.sprites, true);
        }
    }

    public record MistProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z, double vx, double vy, double vz) {
            return new Mist(level, x, y, z, vx, vy, vz, this.sprites);
        }
    }

    public record StainProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z, double vx, double vy, double vz) {
            return new Stain(level, x, y, z, this.sprites);
        }
    }

    public record BoneProvider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z, double vx, double vy, double vz) {
            return new BoneChip(level, x, y, z, vx, vy, vz, this.sprites);
        }
    }
}
