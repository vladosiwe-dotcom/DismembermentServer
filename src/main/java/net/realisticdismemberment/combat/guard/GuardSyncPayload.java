package net.realisticdismemberment.combat.guard;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.realisticdismemberment.RealisticDismemberment;

/**
 * Server to client: guard state of an entity — {@code flags} bit 0 blocking, bit 1 guard broken, bits 2-3 stance — and its stamina as a
 * fraction of the maximum (0..255).
 */
public record GuardSyncPayload(int entityId, int flags, int stamina) implements CustomPacketPayload {
    public static final int BLOCKING = 1;
    public static final int BROKEN = 2;
    /** Bits 2-3: the stance ({@link Stance} ordinal). */
    public static final int STANCE_SHIFT = 2;

    public static final Type<GuardSyncPayload> TYPE = new Type<>(RealisticDismemberment.id("guard_sync"));
    public static final StreamCodec<ByteBuf, GuardSyncPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, GuardSyncPayload::entityId,
            ByteBufCodecs.VAR_INT, GuardSyncPayload::flags,
            ByteBufCodecs.VAR_INT, GuardSyncPayload::stamina,
            GuardSyncPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
