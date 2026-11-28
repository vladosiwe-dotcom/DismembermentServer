package net.realisticdismemberment.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;
import net.realisticdismemberment.RealisticDismemberment;

/**
 * Server to client: something visible happened to an entity's body. The client decides, according to its own
 * settings, how many particles and which sounds to play; the server never sends particles directly.
 */
public record HitEffectPayload(int entityId, int part, Vec3 point, Vec3 direction, int attackType, int bloodType,
                               float intensity, int flags) implements CustomPacketPayload {
    public static final int FLAG_SEVERED = 1;
    public static final int FLAG_BROKEN = 2;
    public static final int FLAG_FATAL = 4;
    public static final int FLAG_HEAVY = 8;
    /** The neck was cut: start the head separation animation. */
    public static final int FLAG_DECAPITATION = 16;
    /** Delivered by a projectile. */
    public static final int FLAG_PROJECTILE = 32;
    /** The projectile passed through and kept flying. */
    public static final int FLAG_PENETRATED = 64;
    /** The head has just left the body (end of the decapitation sequence). */
    public static final int FLAG_SEPARATED = 128;

    public static final Type<HitEffectPayload> TYPE = new Type<>(RealisticDismemberment.id("hit_effect"));
    public static final StreamCodec<ByteBuf, HitEffectPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public HitEffectPayload decode(ByteBuf buf) {
            int id = buf.readInt();
            int part = buf.readByte();
            Vec3 point = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
            Vec3 dir = new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat());
            int type = buf.readByte();
            int blood = buf.readByte();
            float intensity = buf.readFloat();
            int flags = buf.readUnsignedByte();
            return new HitEffectPayload(id, part, point, dir, type, blood, intensity, flags);
        }

        @Override
        public void encode(ByteBuf buf, HitEffectPayload p) {
            buf.writeInt(p.entityId);
            buf.writeByte(p.part);
            buf.writeDouble(p.point.x);
            buf.writeDouble(p.point.y);
            buf.writeDouble(p.point.z);
            buf.writeFloat((float) p.direction.x);
            buf.writeFloat((float) p.direction.y);
            buf.writeFloat((float) p.direction.z);
            buf.writeByte(p.attackType);
            buf.writeByte(p.bloodType);
            buf.writeFloat(p.intensity);
            buf.writeByte(p.flags);
        }
    };

    public boolean has(int flag) {
        return (this.flags & flag) != 0;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
