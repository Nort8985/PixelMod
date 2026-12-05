package dev.pixelmod.features.blocktransformation;

import dev.pixelmod.PixelMod;
import dev.pixelmod.core.Feature;
import dev.pixelmod.features.power.PowerFeature;
import dev.pixelmod.network.Payloads;
import dev.pixelmod.util.BlockFormHelper;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Server-authoritative block transformation state.
 *
 * <p>The server owns the truth about who is transformed into which block.
 * Clients request a toggle with {@link Payloads.ToggleRequest}; the server
 * validates the held block, updates its state map and broadcasts a compact
 * {@link Payloads.TransformState} event. Late joiners receive instant sync
 * packets. Death/respawn and disconnect clear the state.</p>
 */
public final class BlockTransformationFeature implements Feature {

	private final Map<UUID, BlockState> transformed = new HashMap<>();
	private final Map<UUID, Long> eventCounters = new HashMap<>();
	private final Random random = new Random();

	@Override
	public String id() {
		return "block_transformation";
	}

	@Override
	public void onInitialize() {
		ServerPlayNetworking.registerGlobalReceiver(
			Payloads.ToggleRequest.ID,
			(payload, context) -> toggle(context.player(), payload)
		);

		// Late join: send instant sync of every currently transformed player.
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayerEntity joiner = handler.getPlayer();
			for (Map.Entry<UUID, BlockState> entry : this.transformed.entrySet()) {
				send(joiner, new Payloads.TransformState(
					entry.getKey(),
					this.eventCounters.getOrDefault(entry.getKey(), 0L),
					Payloads.KIND_SYNC_BLOCK,
					Registries.BLOCK.getId(entry.getValue().getBlock()),
					0,
					0L
				));
			}
		});

		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			UUID uuid = handler.getPlayer().getUuid();
			this.transformed.remove(uuid);
			this.eventCounters.remove(uuid);
		});

		// Respawn (death, /kill, End return, ...): the new body is human again.
		ServerPlayerEvents.COPY_FROM.register((oldPlayer, newPlayer, alive) -> {
			UUID uuid = oldPlayer.getUuid();
			if (this.transformed.remove(uuid) != null) {
				broadcast((ServerWorld) newPlayer.getEntityWorld(), new Payloads.TransformState(
					uuid,
					nextEventId(uuid),
					Payloads.KIND_SYNC_HUMAN,
					null,
					0,
					0L
				));
			}
		});
	}

	/** Handles a toggle request. Runs on the server thread (Fabric guarantee). */
	private void toggle(ServerPlayerEntity player, Payloads.ToggleRequest request) {
		if (!player.isAlive() || player.isSpectator()) {
			return;
		}
		UUID uuid = player.getUuid();
		// Block disguise is one face of the voxel power: pressing G with the
		// power off switches the power on first, then transforms.
		PowerFeature power = PixelMod.core().find(PowerFeature.class);
		if (power != null && !power.isPowerOn(uuid)) {
			power.setPower(player, true);
		}
		BlockState current = this.transformed.get(uuid);
		long eventId = nextEventId(uuid);

		if (current != null) {
			this.transformed.remove(uuid);
			broadcast((ServerWorld) player.getEntityWorld(), new Payloads.TransformState(
				uuid,
				eventId,
				Payloads.KIND_TO_HUMAN,
				Registries.BLOCK.getId(current.getBlock()),
				request.toHumanMs(),
				this.random.nextLong()
			));
			return;
		}

		BlockState target = BlockFormHelper.getFullCubeBlockState(
			player.getMainHandStack(), player.getEntityWorld(), player.getBlockPos()
		);
		if (target == null) {
			player.sendMessage(Text.translatable("message.pixelmod.need_block"), true);
			return;
		}
		this.transformed.put(uuid, target);
		broadcast((ServerWorld) player.getEntityWorld(), new Payloads.TransformState(
			uuid,
			eventId,
			Payloads.KIND_TO_BLOCK,
			Registries.BLOCK.getId(target.getBlock()),
			request.toBlockMs(),
			this.random.nextLong()
		));
	}

	private long nextEventId(UUID uuid) {
		long next = this.eventCounters.getOrDefault(uuid, 0L) + 1;
		this.eventCounters.put(uuid, next);
		return next;
	}

	private void broadcast(ServerWorld world, Payloads.TransformState packet) {
		for (ServerPlayerEntity other : world.getPlayers()) {
			send(other, packet);
		}
	}

	private void send(ServerPlayerEntity player, Payloads.TransformState packet) {
		if (ServerPlayNetworking.canSend(player, Payloads.TransformState.ID)) {
			ServerPlayNetworking.send(player, packet);
		}
	}

	/**
	 * Forces the player back to human form (used when the voxel power is
	 * switched off). Broadcasts a normal reverse-transformation event.
	 */
	public void forceHuman(ServerPlayerEntity player) {
		UUID uuid = player.getUuid();
		BlockState current = this.transformed.remove(uuid);
		if (current == null) {
			return;
		}
		broadcast((ServerWorld) player.getEntityWorld(), new Payloads.TransformState(
			uuid,
			nextEventId(uuid),
			Payloads.KIND_TO_HUMAN,
			Registries.BLOCK.getId(current.getBlock()),
			1200,
			this.random.nextLong()
		));
	}

	/** Whether the given player is currently transformed (server truth). */
	public boolean isTransformed(UUID uuid) {
		return this.transformed.containsKey(uuid);
	}

	/** The block the player is transformed into, or {@code null} when human. */
	@org.jetbrains.annotations.Nullable
	public BlockState getBlockState(UUID uuid) {
		return this.transformed.get(uuid);
	}
}
