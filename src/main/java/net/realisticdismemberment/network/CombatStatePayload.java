package net.realisticdismemberment.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.realisticdismemberment.RealisticDismemberment;

/** Server to client: combat-state flags of one entity plus the remaining ticks of the timed states. */
public record CombatStatePayload(int entityId, int flags, int staggerTicks, int knockdownTicks) implements CustomPacketPayload {
    public static final Type<CombatStatePayload> TYPE = new Type<>(RealisticDismemberment.id("combat_state"));
    public static final StreamCodec<ByteBuf, CombatStatePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, CombatStatePayload::entityId,
            ByteBufCodecs.VAR_INT, CombatStatePayload::flags,
            ByteBufCodecs.VAR_INT, CombatStatePayload::staggerTicks,
            ByteBufCodecs.VAR_INT, CombatStatePayload::knockdownTicks,
            CombatStatePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
