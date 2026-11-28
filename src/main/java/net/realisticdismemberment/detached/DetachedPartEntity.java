package net.realisticdismemberment.detached;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.IEntityWithComplexSpawn;
import net.realisticdismemberment.adapter.CreatureAdapter;
import net.realisticdismemberment.bodypart.BodyPart;
import net.realisticdismemberment.config.DismembermentConfig;
import net.realisticdismemberment.hit.HitInfo;
import net.realisticdismemberment.registry.ModRegistries;

/**
 * A body part that has been cut off. Not an item: it is a physics object with its own collision, bounce, spin and
 * lifetime, rendered on the client from the source creature's own model geometry and texture.
 * <p>
 * Both sides integrate the same physics from the same spawn data (sent once through
 * {@link IEntityWithComplexSpawn}); the server stays authoritative through regular position updates.
 */
public class DetachedPartEntity extends Entity implements IEntityWithComplexSpawn {
    private static final double GRAVITY = 0.045;
    private static final double AIR_DRAG = 0.985;
    private static final double GROUND_FRICTION = 0.72;
    private static final double RESTITUTION = 0.38;
    public static final int FADE_TICKS = 40;

    private BodyPart rootPart = BodyPart.RIGHT_ARM;
    private int segmentMask;
    private ResourceLocation sourceType = BuiltInRegistries.ENTITY_TYPE.getKey(EntityType.ZOMBIE);
    private ResourceLocation adapterId = net.realisticdismemberment.adapter.AdapterRegistry.ZOMBIE;
    private Optional<UUID> sourceUuid = Optional.empty();
    private int sourceEntityId = -1;
    private float sourceScale = 1.0F;
    private boolean sourceBaby;
    private int bloodType;
    private int lifetime = 1200;
    private int age;

    // orientation (degrees) and angular velocity (degrees per tick); purely visual but simulated on both sides
    public float pitch;
    public float yaw;
    public float roll;
    public float prevPitch;
    public float prevYaw;
    public float prevRoll;
    private float spinPitch;
    private float spinYaw;
    private float spinRoll;
    private boolean resting;
    private int bloodTrailTicks = 30;

    /** Client-side effect hooks, installed by the client setup; no-ops on a dedicated server. */
    public interface ClientFx {
        void trail(DetachedPartEntity part);

        void impact(DetachedPartEntity part, float speed);
    }

    private static ClientFx clientFx = new ClientFx() {
        @Override
        public void trail(DetachedPartEntity part) {}

        @Override
        public void impact(DetachedPartEntity part, float speed) {}
    };

    public static void setClientFx(ClientFx fx) {
        clientFx = fx;
    }

    public DetachedPartEntity(EntityType<? extends DetachedPartEntity> type, Level level) {
        super(type, level);
    }

    /** Spawns the piece cut from {@code source} and registers it with the per-dimension limit. */
    public static void spawn(LivingEntity source, CreatureAdapter adapter, BodyPart root, Set<BodyPart> segments, Vec3 origin, HitInfo hit) {
        if (!(source.level() instanceof ServerLevel level) || DismembermentConfig.MAX_DETACHED_PARTS.get() <= 0) {
            return;
        }
        DetachedPartEntity part = new DetachedPartEntity(ModRegistries.DETACHED_PART.get(), level);
        part.rootPart = root;
        part.segmentMask = maskOf(segments);
        part.sourceType = BuiltInRegistries.ENTITY_TYPE.getKey(source.getType());
        part.adapterId = adapter.id();
        part.sourceUuid = source instanceof Player ? Optional.of(source.getUUID()) : Optional.empty();
        part.sourceEntityId = source.getId();
        part.sourceScale = source.getScale();
        part.sourceBaby = source.isBaby();
        part.bloodType = adapter.bloodType(source).ordinal();
        part.lifetime = DismembermentConfig.DETACHED_LIFETIME_SECONDS.get() * 20;

        // starts aligned with the body it came from
        part.yaw = source.yBodyRot;
        part.pitch = 0.0F;
        part.roll = 0.0F;
        part.setPos(origin.x, origin.y - 0.1, origin.z);

        double impulse = DismembermentConfig.DETACHED_IMPULSE.get();
        Vec3 dir = hit.direction().lengthSqr() > 1.0E-4 ? hit.direction().normalize() : new Vec3(0, 0, 0);
        double speed = (0.07 + 0.05 * Math.min(hit.force(), 4.0F)) * impulse;
        var random = level.getRandom();
        Vec3 velocity = new Vec3(
                dir.x * speed + (random.nextDouble() - 0.5) * 0.08,
                0.16 * impulse + Math.max(0.0, dir.y) * speed + random.nextDouble() * 0.06,
                dir.z * speed + (random.nextDouble() - 0.5) * 0.08);
        // a falling body adds its own motion
        part.setDeltaMovement(velocity.add(source.getDeltaMovement().scale(0.5)));

        // the blow sets the piece spinning around the axis perpendicular to its direction
        float spin = (float) (18.0 + 10.0 * Math.min(hit.force(), 4.0F)) * (float) impulse;
        part.spinPitch = spin * (random.nextBoolean() ? 1 : -1);
        part.spinYaw = (random.nextFloat() - 0.5F) * spin * 0.6F;
        part.spinRoll = (random.nextFloat() - 0.5F) * spin;
        if (!DismembermentConfig.PART_PHYSICS.get()) {
            // no physics: the piece just drops and lies down
            part.setDeltaMovement(0.0, 0.0, 0.0);
            part.spinPitch = 0.0F;
            part.spinYaw = 0.0F;
            part.spinRoll = 0.0F;
            part.pitch = 90.0F;
        }
        part.syncPrev();

        level.addFreshEntity(part);
        DetachedPartTracker.register(level, part);
    }

    private void syncPrev() {
        this.prevPitch = this.pitch;
        this.prevYaw = this.yaw;
        this.prevRoll = this.roll;
    }

    public static int maskOf(Set<BodyPart> parts) {
        int mask = 0;
        for (BodyPart part : parts) {
            mask |= 1 << part.ordinal();
        }
        return mask;
    }

    public Set<BodyPart> segments() {
        EnumSet<BodyPart> set = EnumSet.noneOf(BodyPart.class);
        for (BodyPart part : BodyPart.values()) {
            if ((this.segmentMask & (1 << part.ordinal())) != 0) {
                set.add(part);
            }
        }
        return set;
    }

    public BodyPart rootPart() {
        return this.rootPart;
    }

    public ResourceLocation sourceType() {
        return this.sourceType;
    }

    public ResourceLocation adapterId() {
        return this.adapterId;
    }

    public Optional<UUID> sourceUuid() {
        return this.sourceUuid;
    }

    public int sourceEntityId() {
        return this.sourceEntityId;
    }

    public float sourceScale() {
        return this.sourceScale;
    }

    public boolean sourceBaby() {
        return this.sourceBaby;
    }

    public net.realisticdismemberment.adapter.BloodType bloodType() {
        return net.realisticdismemberment.adapter.BloodType.byIndex(this.bloodType);
    }

    public int age() {
        return this.age;
    }

    public int lifetime() {
        return this.lifetime;
    }

    public boolean isResting() {
        return this.resting;
    }

    @Override
    public void tick() {
        super.tick();
        this.age++;
        if (!this.level().isClientSide && this.age >= this.lifetime) {
            this.discard();
            return;
        }
        this.syncPrev();
        this.simulate();
        if (this.level().isClientSide && this.bloodTrailTicks > 0) {
            this.bloodTrailTicks--;
            clientFx.trail(this);
        }
    }

    private void simulate() {
        Vec3 motion = this.getDeltaMovement();
        // gravity always applies (also on the ground), otherwise Entity.move reports onGround only every other tick
        if (this.isInWater()) {
            motion = motion.scale(0.8).add(0.0, -0.01, 0.0);
        } else {
            motion = motion.add(0.0, -GRAVITY, 0.0);
        }
        Vec3 intended = motion;
        // Entity.move only zeroes colliding components of the stored velocity, so store the new velocity first
        this.setDeltaMovement(motion);
        this.move(MoverType.SELF, motion);
        Vec3 actual = this.getDeltaMovement();

        boolean bounced = false;
        double vx = actual.x;
        double vy = actual.y;
        double vz = actual.z;
        // Entity.move zeroes the colliding component; reflect it instead so the piece bounces off blocks
        if (this.horizontalCollision) {
            if (Math.abs(intended.x) > 1.0E-3 && Math.abs(vx) < Math.abs(intended.x) * 0.5) {
                vx = -intended.x * RESTITUTION;
                bounced = true;
            }
            if (Math.abs(intended.z) > 1.0E-3 && Math.abs(vz) < Math.abs(intended.z) * 0.5) {
                vz = -intended.z * RESTITUTION;
                bounced = true;
            }
        }
        if (this.verticalCollision && intended.y < 0.0) {
            if (intended.y < -0.12) {
                vy = -intended.y * RESTITUTION;
                bounced = true;
                if (this.level().isClientSide) {
                    clientFx.impact(this, (float) -intended.y);
                }
            } else {
                vy = 0.0;
            }
            vx *= GROUND_FRICTION;
            vz *= GROUND_FRICTION;
        }
        if (!DismembermentConfig.PART_PHYSICS.get()) {
            bounced = false;
            vx = 0.0;
            vz = 0.0;
            vy = Math.min(vy, 0.0);
        }
        this.setDeltaMovement(vx * AIR_DRAG, vy * AIR_DRAG, vz * AIR_DRAG);

        if (bounced) {
            // impacts bleed off spin and randomise it a little
            this.spinPitch = -this.spinPitch * 0.55F + (this.random.nextFloat() - 0.5F) * 6.0F;
            this.spinRoll = this.spinRoll * 0.55F + (this.random.nextFloat() - 0.5F) * 6.0F;
            this.spinYaw *= 0.6F;
        }

        boolean slow = this.getDeltaMovement().lengthSqr() < 0.0025;
        if (this.onGround() && slow) {
            this.resting = true;
            // settle lying on the ground: rotate towards the nearest flat orientation
            this.spinPitch *= 0.5F;
            this.spinYaw *= 0.5F;
            this.spinRoll *= 0.5F;
            this.roll = approachFlat(this.roll);
            if (this.rootPart == BodyPart.NECK || this.rootPart == BodyPart.HEAD) {
                // a head (a cube) may rest on any face
                this.pitch = approachFlat(this.pitch);
            } else {
                // a limb is long: it ends up lying along the ground, never standing on its cut end
                this.pitch = Mth.approachDegrees(this.pitch, Math.round((this.pitch - 90.0F) / 180.0F) * 180.0F + 90.0F, 8.0F);
            }
        } else {
            this.resting = false;
            if (this.onGround()) {
                this.spinPitch *= 0.85F;
                this.spinRoll *= 0.85F;
                this.spinYaw *= 0.85F;
            }
        }
        this.pitch += this.spinPitch;
        this.yaw += this.spinYaw;
        this.roll += this.spinRoll;
    }

    /** Limbs lie flat: pitch/roll settle to a multiple of 90 degrees. */
    private static float approachFlat(float angle) {
        float target = Math.round(angle / 90.0F) * 90.0F;
        return Mth.approachDegrees(angle, target, 8.0F);
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public boolean isAttackable() {
        return true;
    }

    /**
     * Projectiles fly past cut-off pieces: a projectile that just cut an arm off must not stop on that same arm
     * tumbling in front of it.
     */
    @Override
    public boolean canBeHitByProjectile() {
        return false;
    }

    /** Hitting a lying part kicks it around. */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.isInvulnerableTo(source)) {
            return false;
        }
        Entity attacker = source.getEntity();
        if (attacker != null) {
            Vec3 push = this.position().subtract(attacker.position()).multiply(1.0, 0.0, 1.0).normalize().scale(0.35);
            this.setDeltaMovement(this.getDeltaMovement().add(push.x, 0.25, push.z));
            this.spinPitch += (this.random.nextFloat() - 0.5F) * 40.0F;
            this.spinRoll += (this.random.nextFloat() - 0.5F) * 40.0F;
            this.hurtMarked = true;
            this.resting = false;
        }
        return true;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 64.0 * 64.0;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        BodyPart root = BodyPart.byId(tag.getString("root"));
        if (root != null) {
            this.rootPart = root;
        }
        this.segmentMask = tag.getInt("segments");
        ResourceLocation type = ResourceLocation.tryParse(tag.getString("source"));
        if (type != null) {
            this.sourceType = type;
        }
        ResourceLocation adapter = ResourceLocation.tryParse(tag.getString("adapter"));
        if (adapter != null) {
            this.adapterId = adapter;
        }
        if (tag.hasUUID("sourceUuid")) {
            this.sourceUuid = Optional.of(tag.getUUID("sourceUuid"));
        }
        this.sourceScale = tag.contains("scale") ? tag.getFloat("scale") : 1.0F;
        this.sourceBaby = tag.getBoolean("baby");
        this.bloodType = tag.getInt("blood");
        this.lifetime = tag.getInt("lifetime");
        this.age = tag.getInt("age");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putString("root", this.rootPart.id());
        tag.putInt("segments", this.segmentMask);
        tag.putString("source", this.sourceType.toString());
        tag.putString("adapter", this.adapterId.toString());
        this.sourceUuid.ifPresent(uuid -> tag.putUUID("sourceUuid", uuid));
        tag.putFloat("scale", this.sourceScale);
        tag.putBoolean("baby", this.sourceBaby);
        tag.putInt("blood", this.bloodType);
        tag.putInt("lifetime", this.lifetime);
        tag.putInt("age", this.age);
    }

    @Override
    public void writeSpawnData(RegistryFriendlyByteBuf buf) {
        buf.writeByte(this.rootPart.ordinal());
        buf.writeVarInt(this.segmentMask);
        buf.writeResourceLocation(this.sourceType);
        buf.writeResourceLocation(this.adapterId);
        buf.writeOptional(this.sourceUuid, (b, uuid) -> UUIDUtil.STREAM_CODEC.encode(b, uuid));
        buf.writeVarInt(this.sourceEntityId);
        buf.writeFloat(this.sourceScale);
        buf.writeBoolean(this.sourceBaby);
        buf.writeByte(this.bloodType);
        buf.writeVarInt(this.lifetime);
        buf.writeVarInt(this.age);
        Vec3 motion = this.getDeltaMovement();
        buf.writeDouble(motion.x);
        buf.writeDouble(motion.y);
        buf.writeDouble(motion.z);
        buf.writeFloat(this.pitch);
        buf.writeFloat(this.yaw);
        buf.writeFloat(this.roll);
        buf.writeFloat(this.spinPitch);
        buf.writeFloat(this.spinYaw);
        buf.writeFloat(this.spinRoll);
    }

    @Override
    public void readSpawnData(RegistryFriendlyByteBuf buf) {
        this.rootPart = BodyPart.byIndex(buf.readByte());
        this.segmentMask = buf.readVarInt();
        this.sourceType = buf.readResourceLocation();
        this.adapterId = buf.readResourceLocation();
        this.sourceUuid = buf.readOptional(b -> UUIDUtil.STREAM_CODEC.decode(b));
        this.sourceEntityId = buf.readVarInt();
        this.sourceScale = buf.readFloat();
        this.sourceBaby = buf.readBoolean();
        this.bloodType = buf.readByte();
        this.lifetime = buf.readVarInt();
        this.age = buf.readVarInt();
        this.setDeltaMovement(buf.readDouble(), buf.readDouble(), buf.readDouble());
        this.pitch = buf.readFloat();
        this.yaw = buf.readFloat();
        this.roll = buf.readFloat();
        this.spinPitch = buf.readFloat();
        this.spinYaw = buf.readFloat();
        this.spinRoll = buf.readFloat();
        this.syncPrev();
    }
}
