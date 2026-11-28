package net.realisticdismemberment.combat.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.realisticdismemberment.RealisticDismemberment;

/**
 * Client to server: release of attack {@code attackId}. Only the player's intent: the direction, how long the
 * client held the wind-up, and the target point it aimed at when the attack started ({@code targetId} -1 when
 * nothing was locked; the aim point is relative to the target's feet, in the target's body frame: right, up,
 * forward). The server decides what the blade actually hits.
 */
public record AttackReleasePayload(int attackId, int direction, int windupMs, int targetId, float aimRight, float aimUp,
                                   float aimForward) implements CustomPacketPayload {
    public static final Type<AttackReleasePayload> TYPE = new Type<>(RealisticDismemberment.id("attack_release"));
    public static final StreamCodec<ByteBuf, AttackReleasePayload> STREAM_CODEC = StreamCodec.of((buf, p) -> {
        ByteBufCodecs.VAR_INT.encode(buf, p.attackId());
        ByteBufCodecs.VAR_INT.encode(buf, p.direction());
        ByteBufCodecs.VAR_INT.encode(buf, p.windupMs());
        ByteBufCodecs.VAR_INT.encode(buf, p.targetId() + 1);
        buf.writeFloat(p.aimRight());
        buf.writeFloat(p.aimUp());
        buf.writeFloat(p.aimForward());
    }, buf -> new AttackReleasePayload(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
            ByteBufCodecs.VAR_INT.decode(buf) - 1, buf.readFloat(), buf.readFloat(), buf.readFloat()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
