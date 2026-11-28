package net.realisticdismemberment.combat.aim;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.realisticdismemberment.RealisticDismemberment;

/**
 * Client to server: the creature and body part under the player's crosshair ({@code targetId} -1 for none). Only a
 * wish (desiredTargetZone): the server checks it against its own view ray and uses it only when the real attack's
 * collider crosses that part anyway.
 */
public record AimPayload(int targetId, int part) implements CustomPacketPayload {
    public static final Type<AimPayload> TYPE = new Type<>(RealisticDismemberment.id("aim"));
    public static final StreamCodec<ByteBuf, AimPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, p -> p.targetId() + 1,
            ByteBufCodecs.VAR_INT, AimPayload::part,
            (target, part) -> new AimPayload(target - 1, part));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
