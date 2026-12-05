package dev.pixelmod.network;

import dev.pixelmod.PixelMod;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryByteBuf;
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

	/** Form ids used by {@link PowerState} (mirror of the server-side Form enum). */
	public static final int FORM_HUMAN = 0;
	public static final int FORM_BLOCK = 1;
	public static final int FORM_WATER = 2;
	public static final int FORM_MOB = 3;
	public static final int FORM_BOAT = 4;

	/** C2S: the local player pressed the transform key. Carries the sender's animation durations. */
	public record ToggleRequest(int toBlockMs, int toHumanMs) implements CustomPayload {

		public static final CustomPayload.Id<ToggleRequest> ID =
			new CustomPayload.Id<>(Identifier.of(PixelMod.MOD_ID, "toggle_request"));

		public static final PacketCodec<RegistryByteBuf, ToggleRequest> CODEC = CustomPayload.codecOf(
			(value, buf) -> {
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

		public static final PacketCodec<RegistryByteBuf, TransformState> CODEC = CustomPayload.codecOf(
			(value, buf) -> {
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

		public static final PacketCodec<RegistryByteBuf, FallDisintegrate> CODEC = CustomPayload.codecOf(
			(value, buf) -> {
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

	/** C2S: the local player pressed the power key (V). Empty payload. */
	public record TogglePower() implements CustomPayload {

		public static final CustomPayload.Id<TogglePower> ID =
			new CustomPayload.Id<>(Identifier.of(PixelMod.MOD_ID, "toggle_power"));

		public static final PacketCodec<RegistryByteBuf, TogglePower> CODEC = CustomPayload.codecOf(
			(value, buf) -> {
			},
			buf -> new TogglePower()
		);

		@Override
		public CustomPayload.Id<? extends TogglePower> getId() {
			return ID;
		}
	}

	/** C2S: the local player pressed the water-form key (B). Empty payload. */
	public record ToggleWater() implements CustomPayload {

		public static final CustomPayload.Id<ToggleWater> ID =
			new CustomPayload.Id<>(Identifier.of(PixelMod.MOD_ID, "toggle_water"));

		public static final PacketCodec<RegistryByteBuf, ToggleWater> CODEC = CustomPayload.codecOf(
			(value, buf) -> {
			},
			buf -> new ToggleWater()
		);

		@Override
		public CustomPayload.Id<? extends ToggleWater> getId() {
			return ID;
		}
	}

	/** C2S: the local player pressed the teleport key. Empty payload. */
	public record TeleportRequest() implements CustomPayload {

		public static final CustomPayload.Id<TeleportRequest> ID =
			new CustomPayload.Id<>(Identifier.of(PixelMod.MOD_ID, "teleport_request"));

		public static final PacketCodec<RegistryByteBuf, TeleportRequest> CODEC = CustomPayload.codecOf(
			(value, buf) -> {
			},
			buf -> new TeleportRequest()
		);

		@Override
		public CustomPayload.Id<? extends TeleportRequest> getId() {
			return ID;
		}
	}

	/**
	 * S2C: authoritative voxel-power state for one player.
	 *
	 * @param player     UUID of the affected player
	 * @param eventId    monotonically increasing per-player id (deduplication)
	 * @param powerOn    whether the voxel power is enabled at all
	 * @param form       one of the {@code FORM_*} constants
	 * @param mobTypeId  entity type id for {@code FORM_MOB} (empty otherwise)
	 * @param mobNbt     SNBT snapshot of the copied mob for {@code FORM_MOB} (empty otherwise)
	 * @param seed       seed for the local form animation (water spread, boat layout)
	 */
	public record PowerState(
		UUID player,
		long eventId,
		boolean powerOn,
		int form,
		String mobTypeId,
		String mobNbt,
		long seed
	) implements CustomPayload {

		public static final CustomPayload.Id<PowerState> ID =
			new CustomPayload.Id<>(Identifier.of(PixelMod.MOD_ID, "power_state"));

		public static final PacketCodec<RegistryByteBuf, PowerState> CODEC = CustomPayload.codecOf(
			(value, buf) -> {
				buf.writeUuid(value.player);
				buf.writeLong(value.eventId);
				buf.writeBoolean(value.powerOn);
				buf.writeVarInt(value.form);
				buf.writeString(value.mobTypeId, 256);
				buf.writeString(value.mobNbt, 131072);
				buf.writeLong(value.seed);
			},
			buf -> new PowerState(
				buf.readUuid(),
				buf.readLong(),
				buf.readBoolean(),
				buf.readVarInt(),
				buf.readString(256),
				buf.readString(131072),
				buf.readLong()
			)
		);

		@Override
		public CustomPayload.Id<? extends PowerState> getId() {
			return ID;
		}
	}

	/** Registers all payload types. Must be called during common init on both sides. */
	public static void register() {
		PayloadTypeRegistry.playC2S().register(ToggleRequest.ID, ToggleRequest.CODEC);
		PayloadTypeRegistry.playS2C().register(TransformState.ID, TransformState.CODEC);
		PayloadTypeRegistry.playS2C().register(FallDisintegrate.ID, FallDisintegrate.CODEC);
		PayloadTypeRegistry.playC2S().register(TogglePower.ID, TogglePower.CODEC);
		PayloadTypeRegistry.playC2S().register(ToggleWater.ID, ToggleWater.CODEC);
		PayloadTypeRegistry.playC2S().register(TeleportRequest.ID, TeleportRequest.CODEC);
		PayloadTypeRegistry.playS2C().register(PowerState.ID, PowerState.CODEC);
	}
}
