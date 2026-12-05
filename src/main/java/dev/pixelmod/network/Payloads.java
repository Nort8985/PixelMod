package dev.pixelmod.network;

import dev.pixelmod.PixelMod;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

import java.util.UUID;

/**
 * All PixelMod network payloads.
 *
 * <p>Design rule: the server is authoritative for <em>state</em> (who is
 * transformed into what, and when a fall happened). The wire carries only
 * compact event descriptions — target player, event id, block, duration and a
 * random seed. Every client then reconstructs the exact same cube field and
 * animation locally from the seed, so no per-cube state is ever sent.</p>
 */
public final class Payloads {

	private Payloads() {
	}

	/** Kinds of {@link TransformState} packets. */
	public static final int KIND_TO_BLOCK = 0;
	public static final int KIND_TO_HUMAN = 1;
	/** Instant state for a player who joined late — no animation. */
	public static final int KIND_SYNC_BLOCK = 2;
	/** Instant clear, e.g. after respawn. */
	public static final int KIND_SYNC_HUMAN = 3;

	/** C2S: the local player pressed the transform key. Carries the sender's animation durations. */
	public record ToggleRequest(int toBlockMs, int toHumanMs) implements CustomPayload {

		public static final CustomPayload.Id<ToggleRequest> ID =
			new CustomPayload.Id<>(Identifier.of(PixelMod.MOD_ID, "toggle_request"));

		public static final PacketCodec<PacketByteBuf, ToggleRequest> CODEC = PacketCodec.of(
			(buf, value) -> {
				buf.writeVarInt(value.toBlockMs);
				buf.writeVarInt(value.toHumanMs);
			},
			buf -> new ToggleRequest(buf.readVarInt(), buf.readVarInt())
		);

		@Override
		public CustomPayload.Id<? extends ToggleRequest> getId() {
			return ID;
		}
	}

	/**
	 * S2C: authoritative transformation event (or instant sync) for one player.
	 *
	 * @param player     UUID of the affected player
	 * @param eventId    monotonically increasing per-player id (deduplication)
	 * @param kind       one of the {@code KIND_*} constants
	 * @param blockId    block the player transforms into/from, {@code null} for human syncs
	 * @param durationMs animation duration chosen by the transforming client
	 * @param seed       seed every client uses to rebuild the identical cube field
	 */
	public record TransformState(
		UUID player,
		long eventId,
		int kind,
		Identifier blockId,
		int durationMs,
		long seed
	) implements CustomPayload {

		public static final CustomPayload.Id<TransformState> ID =
			new CustomPayload.Id<>(Identifier.of(PixelMod.MOD_ID, "transform_state"));

		public static final PacketCodec<PacketByteBuf, TransformState> CODEC = PacketCodec.of(
			(buf, value) -> {
				buf.writeUuid(value.player);
				buf.writeLong(value.eventId);
				buf.writeVarInt(value.kind);
				buf.writeBoolean(value.blockId != null);
				if (value.blockId != null) {
					buf.writeIdentifier(value.blockId);
				}
				buf.writeVarInt(value.durationMs);
				buf.writeLong(value.seed);
			},
			buf -> new TransformState(
				buf.readUuid(),
				buf.readLong(),
				buf.readVarInt(),
				buf.readBoolean() ? buf.readIdentifier() : null,
				buf.readVarInt(),
				buf.readLong()
			)
		);

		@Override
		public CustomPayload.Id<? extends TransformState> getId() {
			return ID;
		}
	}

	/**
	 * S2C: authoritative "this player just landed after falling N blocks" event.
	 *
	 * @param player   UUID of the affected player
	 * @param eventId  monotonically increasing per-player id (deduplication)
	 * @param peakFall peak fall distance in blocks measured by real server physics
	 * @param seed     seed for the identical local cube scatter on every client
	 */
	public record FallDisintegrate(
		UUID player,
		long eventId,
		float peakFall,
		long seed
	) implements CustomPayload {

		public static final CustomPayload.Id<FallDisintegrate> ID =
			new CustomPayload.Id<>(Identifier.of(PixelMod.MOD_ID, "fall_disintegrate"));

		public static final PacketCodec<PacketByteBuf, FallDisintegrate> CODEC = PacketCodec.of(
			(buf, value) -> {
				buf.writeUuid(value.player);
				buf.writeLong(value.eventId);
				buf.writeFloat(value.peakFall);
				buf.writeLong(value.seed);
			},
			buf -> new FallDisintegrate(
				buf.readUuid(),
				buf.readLong(),
				buf.readFloat(),
				buf.readLong()
			)
		);

		@Override
		public CustomPayload.Id<? extends FallDisintegrate> getId() {
			return ID;
		}
	}

	/** Registers all payload types. Must be called during common init on both sides. */
	public static void register() {
		PayloadTypeRegistry.playC2S().register(new CustomPayload.Type<>(ToggleRequest.ID), ToggleRequest.CODEC);
		PayloadTypeRegistry.playS2C().register(new CustomPayload.Type<>(TransformState.ID), TransformState.CODEC);
		PayloadTypeRegistry.playS2C().register(new CustomPayload.Type<>(FallDisintegrate.ID), FallDisintegrate.CODEC);
	}
}
