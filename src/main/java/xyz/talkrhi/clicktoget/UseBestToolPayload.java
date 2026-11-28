package xyz.talkrhi.clicktoget;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record UseBestToolPayload(Aim aim, BlockPos pos, int entityId) implements CustomPacketPayload {
	public enum Aim {
		NOTHING, BLOCK, ENTITY;

		private static Aim byId(int id) {
			Aim[] values = values();
			return id >= 0 && id < values.length ? values[id] : NOTHING;
		}
	}

	public static final Type<UseBestToolPayload> TYPE = new Type<>(ClickToGet.id("use_best_tool"));
	public static final StreamCodec<RegistryFriendlyByteBuf, UseBestToolPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT.map(Aim::byId, Aim::ordinal), UseBestToolPayload::aim,
			BlockPos.STREAM_CODEC, UseBestToolPayload::pos,
			ByteBufCodecs.VAR_INT, UseBestToolPayload::entityId,
			UseBestToolPayload::new);

	public static UseBestToolPayload block(BlockPos pos) {
		return new UseBestToolPayload(Aim.BLOCK, pos.immutable(), -1);
	}

	public static UseBestToolPayload entity(int entityId) {
		return new UseBestToolPayload(Aim.ENTITY, BlockPos.ZERO, entityId);
	}

	public static UseBestToolPayload nothing() {
		return new UseBestToolPayload(Aim.NOTHING, BlockPos.ZERO, -1);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
