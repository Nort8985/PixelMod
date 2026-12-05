package dev.pixelmod.client;

import dev.pixelmod.PixelMod;
import dev.pixelmod.client.render.CubeAnimation;
import dev.pixelmod.client.render.CubeField;
import dev.pixelmod.client.render.CubeRenderer;
import dev.pixelmod.client.render.SkinCubeFactory;
import dev.pixelmod.config.PixelModConfig;
import dev.pixelmod.network.Payloads;
import dev.pixelmod.util.BlockFormHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Client-side owner of every player's visual state: settled block form,
 * running transform/fall cube animations, and vanilla-model hiding.
 *
 * <p>The server decides <em>what</em> happens (see {@code Payloads}); this
 * class decides <em>how it looks</em> locally. Cube fields are cached per
 * player and regenerated whenever the skin texture, model type or quality
 * setting changes, so a mid-game skin swap is picked up by the next
 * animation.</p>
 */
public final class ClientVisualManager {

	public static final ClientVisualManager INSTANCE = new ClientVisualManager();

	private static final class Visual {
		@Nullable BlockState blockState;
		@Nullable CubeAnimation transformAnim;
		@Nullable CubeAnimation fallAnim;
		long lastTransformEvent = -1L;
		long lastFallEvent = -1L;
		boolean hidByUs;
		@Nullable Vec3d lastEntityPos;
		// Deferred transform for a player whose entity has not spawned yet.
		@Nullable BlockState pendingBlock;
		boolean pendingToBlock;
		int pendingDurationMs;
		long pendingSeed;
		boolean hasPending;
	}

	private record FieldKey(Identifier skinTexture, boolean slim, int cellPx) {
	}

	private final Map<UUID, Visual> visuals = new HashMap<>();
	private final Map<UUID, CubeField> fieldCache = new HashMap<>();
	private final Map<UUID, FieldKey> fieldKeys = new HashMap<>();
	private final CubeRenderer renderer = new CubeRenderer();
	private final Random random = new Random();
	private long lastFrameNanos = System.nanoTime();

	private ClientVisualManager() {
	}

	// ---------------------------------------------------------------- events

	public void onTransformState(Payloads.TransformState packet) {
		Visual visual = this.visuals.computeIfAbsent(packet.player(), id -> new Visual());
		if (packet.eventId() <= visual.lastTransformEvent) {
			return;
		}
		visual.lastTransformEvent = packet.eventId();

		switch (packet.kind()) {
			case Payloads.KIND_TO_BLOCK -> startTransform(packet.player(), blockStateOf(packet.blockId()), true, packet.durationMs(), packet.seed());
			case Payloads.KIND_TO_HUMAN -> startTransform(packet.player(), visual.blockState != null ? visual.blockState : blockStateOf(packet.blockId()), false, packet.durationMs(), packet.seed());
			case Payloads.KIND_SYNC_BLOCK -> {
				visual.blockState = blockStateOf(packet.blockId());
				visual.transformAnim = null;
				visual.fallAnim = null;
				visual.hasPending = false;
			}
			case Payloads.KIND_SYNC_HUMAN -> {
				visual.blockState = null;
				visual.transformAnim = null;
				visual.fallAnim = null;
				visual.hasPending = false;
			}
			default -> {
			}
		}
	}

	public void onFallDisintegrate(Payloads.FallDisintegrate packet) {
		PixelModConfig config = PixelMod.config;
		if (!config.fallDisintegrationEnabled) {
			return;
		}
		Visual visual = this.visuals.computeIfAbsent(packet.player(), id -> new Visual());
		if (packet.eventId() <= visual.lastFallEvent) {
			return;
		}
		visual.lastFallEvent = packet.eventId();

		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world == null) {
			return;
		}
		AbstractClientPlayerEntity player = playerByUuid(packet.player());
		if (player == null || player.isSpectator()) {
			return;
		}
		boolean isLocal = player == client.player;
		if (!isLocal && !config.showOtherPlayersEffects) {
			return;
		}
		// Never run a fall scatter on top of a running transformation.
		if (visual.transformAnim != null && !visual.transformAnim.isFinished()) {
			return;
		}
		finalizeAnimations(visual, player);

		CubeField field = fieldFor(player);
		BlockState form = visual.blockState;
		if (form != null) {
			field.applyBlockSprites(form);
		}
		float intensity = fallIntensity(packet.peakFall()) * (float) config.fallIntensity;
		Vec3d anchorPos = new Vec3d(player.getX(), player.getY(), player.getZ());
		visual.fallAnim = CubeAnimation.fall(field, form, intensity, packet.seed(), anchorPos, player.getYaw(1.0F));
	}

	// ---------------------------------------------------------------- toggle

	/** Keybind pressed: ask the server (authoritative), or fall back to local-only mode. */
	public void tryToggle(MinecraftClient client) {
		if (client.player == null) {
			return;
		}
		PixelModConfig config = PixelMod.config;
		if (ClientPlayNetworking.canSend(Payloads.ToggleRequest.ID)) {
			ClientPlayNetworking.send(new Payloads.ToggleRequest(config.transformDurationMs, config.untransformDurationMs));
		} else {
			localToggle(client);
		}
	}

	/** Single-player style fallback when the server has no PixelMod (e.g. vanilla server). */
	private void localToggle(MinecraftClient client) {
		ClientPlayerEntity player = client.player;
		if (player == null || client.world == null) {
			return;
		}
		UUID uuid = player.getUuid();
		Visual visual = this.visuals.computeIfAbsent(uuid, id -> new Visual());
		if (visual.transformAnim != null && !visual.transformAnim.isFinished()) {
			return;
		}
		PixelModConfig config = PixelMod.config;
		if (visual.blockState != null) {
			startTransform(uuid, visual.blockState, false, config.untransformDurationMs, this.random.nextLong());
			return;
		}
		BlockState target = BlockFormHelper.getFullCubeBlockState(player.getMainHandStack(), client.world, player.getBlockPos());
		if (target == null) {
			player.sendMessage(Text.translatable("message.pixelmod.need_block"), true);
			return;
		}
		startTransform(uuid, target, true, config.transformDurationMs, this.random.nextLong());
	}

	// ---------------------------------------------------------------- lifecycle

	public void tick(MinecraftClient client) {
		if (client.world == null) {
			return;
		}
		for (Map.Entry<UUID, Visual> entry : this.visuals.entrySet()) {
			UUID uuid = entry.getKey();
			Visual visual = entry.getValue();
			AbstractClientPlayerEntity player = playerByUuid(uuid);
			if (player == null) {
				continue;
			}
			if (visual.hasPending) {
				visual.hasPending = false;
				startTransform(uuid, visual.pendingBlock, visual.pendingToBlock, visual.pendingDurationMs, visual.pendingSeed);
			}
			finalizeAnimations(visual, player);

			// Teleport / dimension jump cancels a running fall scatter.
			Vec3d pos = player.getLerpedPos(1.0F);
			if (visual.fallAnim != null && visual.lastEntityPos != null && pos.squaredDistanceTo(visual.lastEntityPos) > 100.0) {
				visual.fallAnim = null;
			}
			visual.lastEntityPos = pos;

			updateVisibility(visual, player, client);
		}
	}

	public void clearAll() {
		this.visuals.clear();
		this.fieldCache.clear();
		this.fieldKeys.clear();
	}

	// ---------------------------------------------------------------- rendering

	public void render(WorldRenderContext context) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world == null || client.player == null) {
			return;
		}
		long now = System.nanoTime();
		float dt = Math.min(0.1F, (now - this.lastFrameNanos) / 1_000_000_000.0F);
		this.lastFrameNanos = now;

		float tickDelta = client.getRenderTickCounter().getTickProgress(false);
		// Real render-camera position (third person included). Using the player
		// eye position here would offset the cubes by the camera distance and
		// make them swim around the camera orbit in third person.
		Vec3d cameraPos = client.gameRenderer.getCamera().getCameraPos();
		boolean firstPerson = client.options.getPerspective().isFirstPerson();

		for (Map.Entry<UUID, Visual> entry : this.visuals.entrySet()) {
			Visual visual = entry.getValue();
			AbstractClientPlayerEntity player = playerByUuid(entry.getKey());
			if (player == null || player.isSpectator()) {
				continue;
			}
			if (shouldHideVisual(visual, player, client) && !player.isInvisible()) {
				player.setInvisible(true);
				visual.hidByUs = true;
			}
			finalizeAnimations(visual, player);
			if (visual.transformAnim == null && visual.fallAnim == null && visual.blockState == null) {
				continue;
			}

			boolean isLocal = player == client.player;
			if (!isLocal && !PixelMod.config.showOtherPlayersEffects) {
				continue;
			}

			Vec3d pos = player.getLerpedPos(tickDelta);
			float yaw = player.getYaw(tickDelta);
			int light = WorldRenderer.getLightmapCoordinates(client.world, BlockPos.ofFloored(pos));

			if (isLocal && firstPerson) {
				renderFirstPerson(context, visual, pos, cameraPos, yaw, light, tickDelta);
				continue;
			}

			if (visual.transformAnim != null) {
				this.renderer.renderAnimation(context, visual.transformAnim, pos, cameraPos, yaw, light);
			} else if (visual.fallAnim != null) {
				visual.fallAnim.update(dt);
				visual.fallAnim.captureReturnPositions();
				visual.fallAnim.setFrameContext(pos, yaw);
				this.renderer.renderAnimation(context, visual.fallAnim, pos, cameraPos, yaw, light);
			} else if (visual.blockState != null) {
				this.renderer.renderBlockForm(context, visual.blockState, pos, cameraPos, yaw, player.isSneaking(), light);
			}
		}
	}

	private void renderFirstPerson(WorldRenderContext context, Visual visual, Vec3d pos, Vec3d cameraPos, float yaw, int light, float tickDelta) {
		// During animations the cubes would surround the camera; the own body is
		// not rendered in first person anyway, so the effect is skipped here.
		if (visual.transformAnim != null || visual.fallAnim != null) {
			return;
		}
		if (visual.blockState != null && PixelMod.config.firstPersonMode == PixelModConfig.FirstPersonMode.BLOCK_IN_FRONT) {
			double rad = Math.toRadians(yaw);
			Vec3d ahead = new Vec3d(pos.x - Math.sin(rad) * 1.7, pos.y, pos.z + Math.cos(rad) * 1.7);
			this.renderer.renderBlockForm(context, visual.blockState, ahead, cameraPos, yaw, false, light);
		}
	}

	// ---------------------------------------------------------------- internals

	private void startTransform(UUID uuid, @Nullable BlockState blockState, boolean toBlock, int durationMs, long seed) {
		Visual visual = this.visuals.computeIfAbsent(uuid, id -> new Visual());
		if (blockState == null) {
			return;
		}
		AbstractClientPlayerEntity player = playerByUuid(uuid);
		if (player == null) {
			visual.pendingBlock = blockState;
			visual.pendingToBlock = toBlock;
			visual.pendingDurationMs = durationMs;
			visual.pendingSeed = seed;
			visual.hasPending = true;
			return;
		}
		CubeField field = fieldFor(player);
		field.applyBlockSprites(blockState);
		visual.transformAnim = toBlock
			? CubeAnimation.toBlock(field, blockState, durationMs, seed)
			: CubeAnimation.toHuman(field, blockState, durationMs, seed);
		visual.fallAnim = null;
		playEffectSound(player, toBlock);
	}

	private void finalizeAnimations(Visual visual, AbstractClientPlayerEntity player) {
		if (visual.transformAnim != null && visual.transformAnim.isFinished()) {
			boolean toBlock = visual.transformAnim.kind == CubeAnimation.Kind.TO_BLOCK;
			visual.blockState = toBlock ? visual.transformAnim.blockState : null;
			visual.transformAnim = null;
			spawnFinishParticles(player);
			playEffectSound(player, toBlock);
		}
		if (visual.fallAnim != null && visual.fallAnim.isFinished()) {
			visual.fallAnim = null;
		}
	}

	private void updateVisibility(Visual visual, AbstractClientPlayerEntity player, MinecraftClient client) {
		boolean shouldHide = shouldHideVisual(visual, player, client);
		if (shouldHide) {
			// Server metadata packets (pose changes from sneaking, sprint flag,
			// ...) overwrite the whole entity-flags byte on the client, clearing
			// our invisible flag. Re-apply it whenever it got cleared, otherwise
			// the vanilla model pops back in while sneaking/sprinting.
			if (!player.isInvisible()) {
				player.setInvisible(true);
			}
			visual.hidByUs = true;
		} else if (visual.hidByUs) {
			player.setInvisible(false);
			visual.hidByUs = false;
		}
	}

	private boolean shouldHideVisual(Visual visual, AbstractClientPlayerEntity player, MinecraftClient client) {
		boolean isLocal = player == client.player;
		boolean effectsEnabled = isLocal || PixelMod.config.showOtherPlayersEffects;
		return effectsEnabled && !player.isSpectator()
			&& (visual.blockState != null || visual.transformAnim != null || visual.fallAnim != null);
	}

	private CubeField fieldFor(AbstractClientPlayerEntity player) {
		UUID uuid = player.getUuid();
		FieldKey key = new FieldKey(
			player.getSkin().body().texturePath(),
			player.getSkin().model() == PlayerSkinType.SLIM,
			PixelMod.config.quality.cellPx
		);
		CubeField cached = this.fieldCache.get(uuid);
		if (cached != null && key.equals(this.fieldKeys.get(uuid))) {
			return cached;
		}
		CubeField generated = SkinCubeFactory.generate(player, key.cellPx());
		this.fieldCache.put(uuid, generated);
		this.fieldKeys.put(uuid, key);
		return generated;
	}

	private static float fallIntensity(float peakFall) {
		float normalized = Math.max(0.0F, Math.min(1.0F, (peakFall - 3.0F) / 20.0F));
		return 0.2F + 0.95F * normalized;
	}

	private void playEffectSound(AbstractClientPlayerEntity player, boolean toBlock) {
		if (!PixelMod.config.soundEnabled) {
			return;
		}
		player.playSound(toBlock ? SoundEvents.ENTITY_ENDERMAN_TELEPORT : SoundEvents.BLOCK_BEACON_DEACTIVATE,
			0.55F, toBlock ? 1.15F : 0.75F);
	}

	private void spawnFinishParticles(AbstractClientPlayerEntity player) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world == null) {
			return;
		}
		Vec3d pos = player.getLerpedPos(1.0F);
		for (int i = 0; i < 26; i++) {
			double angle = (i / 26.0) * Math.PI * 2.0;
			double y = 0.15 + (i % 5) * 0.22;
			client.particleManager.addParticle(
				ParticleTypes.END_ROD,
				pos.x + Math.cos(angle) * 0.55, pos.y + y, pos.z + Math.sin(angle) * 0.55,
				Math.cos(angle) * 0.35, 0.45, Math.sin(angle) * 0.35
			);
		}
	}

	@Nullable
	private AbstractClientPlayerEntity playerByUuid(UUID uuid) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world == null) {
			return null;
		}
		return client.world.getPlayerByUuid(uuid) instanceof AbstractClientPlayerEntity player ? player : null;
	}

	@Nullable
	private static BlockState blockStateOf(@Nullable Identifier blockId) {
		if (blockId == null) {
			return null;
		}
		Block block = Registries.BLOCK.get(blockId);
		if (block == null || block == Blocks.AIR) {
			return null;
		}
		return block.getDefaultState();
	}
}
