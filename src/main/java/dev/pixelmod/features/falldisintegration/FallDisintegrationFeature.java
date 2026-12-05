package dev.pixelmod.features.falldisintegration;

import dev.pixelmod.PixelMod;
import dev.pixelmod.core.Feature;
import dev.pixelmod.network.Payloads;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Server-side fall detection.
 *
 * <p>Every server tick the tracker remembers each player's peak
 * {@code fallDistance} while airborne — the height comes from real Minecraft
 * physics, not from velocity sampling. When the player touches the ground
 * again after a qualifying fall, a compact {@link Payloads.FallDisintegrate}
 * event is broadcast; every client rebuilds the same cube scatter from the
 * seed. The effect is purely visual: it never touches damage, velocity or
 * any other gameplay state.</p>
 */
public final class FallDisintegrationFeature implements Feature {

	private static final class Track {
		double peakFall;
		boolean wasOnGround = true;
		long eventCounter;
	}

	private final Map<UUID, Track> tracks = new HashMap<>();
	private final Random random = new Random();

	@Override
	public String id() {
		return "fall_disintegration";
	}

	@Override
	public void onInitialize() {
		ServerTickEvents.END_WORLD_TICK.register(world -> {
			if (world instanceof ServerWorld serverWorld) {
				for (ServerPlayerEntity player : serverWorld.getPlayers()) {
					tickPlayer(serverWorld, player);
				}
			}
		});
	}

	private void tickPlayer(ServerWorld world, ServerPlayerEntity player) {
		UUID uuid = player.getUuid();
		if (!PixelMod.config.fallDisintegrationEnabled || !player.isAlive()) {
			this.tracks.remove(uuid);
			return;
		}
		Track track = this.tracks.computeIfAbsent(uuid, id -> new Track());

		// Water and gliding absorb falls without the usual ground impact.
		if (player.isTouchingWater() || player.isGliding()) {
			track.peakFall = 0.0;
			track.wasOnGround = player.isOnGround();
			return;
		}

		boolean onGround = player.isOnGround();
		if (!onGround) {
			track.peakFall = Math.max(track.peakFall, player.fallDistance);
		} else if (!track.wasOnGround) {
			if (track.peakFall >= PixelMod.config.minFallHeight) {
				Payloads.FallDisintegrate packet = new Payloads.FallDisintegrate(
					uuid,
					++track.eventCounter,
					(float) track.peakFall,
					this.random.nextLong()
				);
				for (ServerPlayerEntity other : world.getPlayers()) {
					if (ServerPlayNetworking.canSend(other, new net.minecraft.network.packet.CustomPayload.Type<>(Payloads.FallDisintegrate.ID))) {
						ServerPlayNetworking.send(other, packet);
					}
				}
			}
			track.peakFall = 0.0;
		}
		track.wasOnGround = onGround;
	}
}
