package net.realisticdismemberment.combat.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.realisticdismemberment.RealisticDismemberment;

/** Client to server: the player started winding up attack {@code attackId} with the weapon in the main hand. */
public record AttackStartPayload(int attackId) implements CustomPacketPayload {
    public static final Type<AttackStartPayload> TYPE = new Type<>(RealisticDismemberment.id("attack_start"));
    public static final StreamCodec<ByteBuf, AttackStartPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, AttackStartPayload::attackId, AttackStartPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
