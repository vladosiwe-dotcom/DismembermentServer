package net.realisticdismemberment.combat.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.realisticdismemberment.RealisticDismemberment;

/**
 * Server to client: a player's attack for animation. {@code phase} 0 = wind-up started, 1 = released (the swing
 * runs along {@code direction} around the centre direction {@code yaw}/{@code pitch}), 2 = cancelled.
 */
public record SwingPayload(int entityId, int attackId, int phase, int direction, float yaw, float pitch, int activeMs,
                           int recoveryMs) implements CustomPacketPayload {
    public static final int WINDUP = 0;
    public static final int RELEASE = 1;
    public static final int CANCEL = 2;

    public static final Type<SwingPayload> TYPE = new Type<>(RealisticDismemberment.id("swing"));
    public static final StreamCodec<ByteBuf, SwingPayload> STREAM_CODEC = StreamCodec.of((buf, p) -> {
        ByteBufCodecs.VAR_INT.encode(buf, p.entityId());
        ByteBufCodecs.VAR_INT.encode(buf, p.attackId());
        ByteBufCodecs.VAR_INT.encode(buf, p.phase());
        ByteBufCodecs.VAR_INT.encode(buf, p.direction());
        buf.writeFloat(p.yaw());
        buf.writeFloat(p.pitch());
        ByteBufCodecs.VAR_INT.encode(buf, p.activeMs());
        ByteBufCodecs.VAR_INT.encode(buf, p.recoveryMs());
    }, buf -> new SwingPayload(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
            ByteBufCodecs.VAR_INT.decode(buf), buf.readFloat(), buf.readFloat(), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
