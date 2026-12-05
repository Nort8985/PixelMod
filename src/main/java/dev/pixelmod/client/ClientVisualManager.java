package dev.pixelmod.client;

import dev.pixelmod.PixelMod;
import dev.pixelmod.client.render.ArmorCubeFactory;
import dev.pixelmod.client.render.CubeAnimation;
import dev.pixelmod.client.render.CubeField;
import dev.pixelmod.client.render.CubeRenderer;
import dev.pixelmod.client.render.SkinCubeFactory;
import dev.pixelmod.client.render.WaterFlow;
import dev.pixelmod.config.PixelModConfig;
import dev.pixelmod.features.power.Form;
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
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.storage.NbtReadView;
import net.minecraft.util.ErrorReporter;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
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
		// Voxel-power state (mirrored from Payloads.PowerState).
		boolean powerOn;
		Form form = Form.HUMAN;
		long formSeed;
		long lastPowerEvent = -1L;
		@Nullable CubeAnimation swarmAnim;
		@Nullable CubeAnimation waterAnim;
		@Nullable CubeAnimation boatAnim;
		@Nullable Entity mobFake;
		@Nullable CubeField swarmField;
		@Nullable String armorSignature;
		@Nullable List<WaterFlow.Cell> waterCells;
		@Nullable Vec3d waterAnchorPos;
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

	/** Applies an authoritative power-state event (form change, mob copy, ...). */
	public void onPowerState(Payloads.PowerState packet) {
		Visual visual = this.visuals.computeIfAbsent(packet.player(), id -> new Visual());
		if (packet.eventId() <= visual.lastPowerEvent) {
			return;
		}
		visual.lastPowerEvent = packet.eventId();
		Form oldForm = visual.form;
		visual.powerOn = packet.powerOn();
		visual.form = Form.fromId(packet.form());
		visual.formSeed = packet.seed();

		MinecraftClient client = MinecraftClient.getInstance();
		AbstractClientPlayerEntity player = playerByUuid(packet.player());
		switch (visual.form) {
			case HUMAN -> {
				removeMobFake(visual, client);
				visual.boatAnim = null;
				if (oldForm == Form.WATER && player != null && visual.waterCells != null && visual.waterAnchorPos != null) {
					// Puddle reforms into the body.
					visual.waterAnim = CubeAnimation.waterOut(
						swarmFieldFor(visual, player), visual.waterCells, visual.waterAnchorPos, packet.seed());
				}
				if (!visual.powerOn) {
					visual.swarmAnim = null;
					visual.waterAnim = null;
				}
			}
			case WATER -> {
				removeMobFake(visual, client);
				visual.boatAnim = null;
				visual.swarmAnim = null;
				if (player != null && client.world != null) {
					startWaterIn(visual, player, client, packet.seed());
				}
			}
			case MOB -> {
				visual.waterAnim = null;
				visual.boatAnim = null;
				visual.swarmAnim = null;
				if (player != null) {
					setupMobFake(visual, packet, client, player);
				}
			}
			case BOAT -> {
				removeMobFake(visual, client);
				visual.waterAnim = null;
				visual.swarmAnim = null;
				if (player != null && visual.boatAnim == null) {
					visual.boatAnim = CubeAnimation.boat(swarmFieldFor(visual, player), packet.seed());
				}
			}
			case BLOCK -> {
				removeMobFake(visual, client);
				visual.waterAnim = null;
				visual.boatAnim = null;
				visual.swarmAnim = null;
			}
		}
	}

	private void startWaterIn(Visual visual, AbstractClientPlayerEntity player, MinecraftClient client, long seed) {
		Vec3d anchor = player.getLerpedPos(1.0F);
		visual.waterAnchorPos = anchor;
		visual.waterCells = WaterFlow.simulate(client.world, anchor, 90);
		visual.waterAnim = CubeAnimation.waterIn(swarmFieldFor(visual, player), visual.waterCells, anchor, seed);
	}

	/** Creates the client-only fake mob entity that mirrors the morphed player. */
	private void setupMobFake(Visual visual, Payloads.PowerState packet, MinecraftClient client, AbstractClientPlayerEntity player) {
		removeMobFake(visual, client);
		if (client.world == null || packet.mobTypeId().isEmpty()) {
			return;
		}
		try {
			Identifier typeId = Identifier.tryParse(packet.mobTypeId());
			if (typeId == null) {
				return;
			}
			var type = Registries.ENTITY_TYPE.get(typeId);
			if (type == null) {
				return;
			}
			Entity created = type.create(client.world, SpawnReason.LOAD);
			if (created == null) {
				return;
			}
			if (!packet.mobNbt().isEmpty()) {
				try {
					NbtCompound compound = StringNbtReader.readCompound(packet.mobNbt());
					try (ErrorReporter.Logging logging =
							new ErrorReporter.Logging(created.getErrorReporterContext(), PixelMod.LOGGER)) {
						created.readData(NbtReadView.create(logging, created.getRegistryManager(), compound));
					}
				} catch (Throwable failure) {
					PixelMod.LOGGER.warn("Failed to restore morphed mob data", failure);
				}
			}
			if (created instanceof MobEntity mob) {
				mob.setAiDisabled(true);
			}
			created.noClip = true;
			created.setPosition(player.getX(), player.getY(), player.getZ());
			client.world.addEntity(created);
			visual.mobFake = created;
		} catch (Throwable failure) {
			PixelMod.LOGGER.warn("Failed to create mob morph for {}", packet.mobTypeId(), failure);
		}
	}

	private void removeMobFake(Visual visual, MinecraftClient client) {
		if (visual.mobFake != null) {
			if (client.world != null) {
				client.world.removeEntity(visual.mobFake.getId(), Entity.RemovalReason.DISCARDED);
			}
			visual.mobFake = null;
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
		// Water, mob and boat forms have their own silhouettes — no scatter.
		if (visual.form == Form.WATER || visual.form == Form.MOB || visual.form == Form.BOAT) {
			return;
		}
		finalizeAnimations(visual, player);

		CubeField field = visual.powerOn && visual.form == Form.HUMAN
			? swarmFieldFor(visual, player)
			: fieldFor(player);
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

	/** Power key (V): ask the server, or toggle locally in cosmetic mode. */
	public void tryPowerToggle(MinecraftClient client) {
		if (client.player == null) {
			return;
		}
		if (ClientPlayNetworking.canSend(Payloads.TogglePower.ID)) {
			ClientPlayNetworking.send(new Payloads.TogglePower());
		} else {
			Visual visual = this.visuals.computeIfAbsent(client.player.getUuid(), id -> new Visual());
			visual.powerOn = !visual.powerOn;
			visual.form = Form.HUMAN;
			if (!visual.powerOn) {
				visual.swarmAnim = null;
				visual.waterAnim = null;
				visual.boatAnim = null;
				removeMobFake(visual, client);
			}
		}
	}

	/** Water key (B): ask the server, or pour locally in cosmetic mode. */
	public void tryWaterToggle(MinecraftClient client) {
		if (client.player == null) {
			return;
		}
		if (ClientPlayNetworking.canSend(Payloads.ToggleWater.ID)) {
			ClientPlayNetworking.send(new Payloads.ToggleWater());
		} else {
			localWaterToggle(client);
		}
	}

	/** Teleport key: ask the server (authoritative raycast), or hop locally. */
	public void tryTeleport(MinecraftClient client) {
		if (client.player == null) {
			return;
		}
		if (ClientPlayNetworking.canSend(Payloads.TeleportRequest.ID)) {
			ClientPlayNetworking.send(new Payloads.TeleportRequest());
		} else {
			localTeleport(client);
		}
	}

	private void localWaterToggle(MinecraftClient client) {
		ClientPlayerEntity player = client.player;
		if (player == null || client.world == null) {
			return;
		}
		Visual visual = this.visuals.computeIfAbsent(player.getUuid(), id -> new Visual());
		if (!visual.powerOn) {
			player.sendMessage(Text.translatable("message.pixelmod.power_needed"), true);
			return;
		}
		if (visual.form == Form.WATER) {
			visual.form = Form.HUMAN;
			if (visual.waterCells != null && visual.waterAnchorPos != null) {
				visual.waterAnim = CubeAnimation.waterOut(
					swarmFieldFor(visual, player), visual.waterCells, visual.waterAnchorPos, this.random.nextLong());
			}
			return;
		}
		if (visual.form != Form.HUMAN) {
			return;
		}
		if (client.world.getRegistryKey() == World.NETHER) {
			player.sendMessage(Text.translatable("message.pixelmod.water_nether"), true);
			return;
		}
		if (!player.getMainHandStack().isOf(Items.WATER_BUCKET)) {
			player.sendMessage(Text.translatable("message.pixelmod.need_water_bucket"), true);
			return;
		}
		visual.form = Form.WATER;
		visual.formSeed = this.random.nextLong();
		startWaterIn(visual, player, client, visual.formSeed);
	}

	private void localTeleport(MinecraftClient client) {
		ClientPlayerEntity player = client.player;
		if (player == null || client.world == null) {
			return;
		}
		Vec3d eye = player.getEyePos();
		Vec3d end = eye.add(player.getRotationVec(1.0F).multiply(48.0));
		BlockHitResult hit = client.world.raycast(new RaycastContext(
			eye, end, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, player));
		if (hit.getType() == HitResult.Type.MISS) {
			return;
		}
		BlockPos feet = hit.getBlockPos().offset(hit.getSide());
		player.setPosition(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
		player.setVelocity(Vec3d.ZERO);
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
		visual.powerOn = true;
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

			// Morphed mob: mirror the player's transform every tick so the
			// fake entity (added to the client world) walks exactly with them.
			if (visual.mobFake != null) {
				Entity fake = visual.mobFake;
				if (fake.isRemoved()) {
					visual.mobFake = null;
				} else {
					fake.setPosition(player.getX(), player.getY(), player.getZ());
					fake.setVelocity(player.getVelocity());
					fake.setYaw(player.getYaw(1.0F));
					fake.setPitch(player.getPitch(1.0F));
					if (fake instanceof LivingEntity living) {
						living.headYaw = player.headYaw;
					}
					boolean localFirstPerson = player == client.player
						&& client.options.getPerspective().isFirstPerson();
					fake.setInvisible(localFirstPerson);
				}
			}

			// Lazy-create form visuals if their packet arrived before the entity.
			if (visual.form == Form.WATER && visual.waterAnim == null && client.world != null) {
				startWaterIn(visual, player, client, visual.formSeed);
			}
			if (visual.form == Form.BOAT && visual.boatAnim == null) {
				visual.boatAnim = CubeAnimation.boat(swarmFieldFor(visual, player), visual.formSeed);
			}

			// Armor equip/unequip while powered: rebuild the swarm shell.
			if (visual.powerOn) {
				swarmFieldFor(visual, player);
			}

			updateVisibility(visual, player, client);
		}
	}

	public void clearAll() {
		MinecraftClient client = MinecraftClient.getInstance();
		for (Visual visual : this.visuals.values()) {
			removeMobFake(visual, client);
		}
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
			boolean swarmActive = visual.powerOn && visual.form == Form.HUMAN && visual.blockState == null;
			if (visual.transformAnim == null && visual.fallAnim == null && visual.blockState == null
				&& visual.waterAnim == null && visual.boatAnim == null && !swarmActive) {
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
			} else if (visual.waterAnim != null) {
				this.renderer.renderAnimation(context, visual.waterAnim, pos, cameraPos, yaw, light);
			} else if (visual.boatAnim != null) {
				Vec3d velocity = player.getVelocity();
				visual.boatAnim.setFrameSpeed((float) Math.hypot(velocity.x, velocity.z));
				this.renderer.renderAnimation(context, visual.boatAnim, pos, cameraPos, yaw, light);
			} else if (visual.blockState != null) {
				this.renderer.renderBlockForm(context, visual.blockState, pos, cameraPos, yaw, player.isSneaking(), light);
			} else if (swarmActive) {
				if (visual.swarmAnim == null) {
					visual.swarmAnim = CubeAnimation.swarm(swarmFieldFor(visual, player));
				}
				this.renderer.renderAnimation(context, visual.swarmAnim, pos, cameraPos, yaw, light);
			}
			// MOB form: the fake entity in the client world renders itself.
		}
	}

	private void renderFirstPerson(WorldRenderContext context, Visual visual, Vec3d pos, Vec3d cameraPos, float yaw, int light, float tickDelta) {
		// During animations the cubes would surround the camera; the own body is
		// not rendered in first person anyway, so the effect is skipped here.
		if (visual.transformAnim != null || visual.fallAnim != null || visual.waterAnim != null
			|| visual.boatAnim != null || (visual.powerOn && visual.form == Form.HUMAN)) {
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
		// A finished pour-in stays as the settled puddle (form == WATER);
		// only the reform-out animation is discarded when done.
		if (visual.waterAnim != null && visual.waterAnim.kind == CubeAnimation.Kind.WATER_OUT
			&& visual.waterAnim.isFinished()) {
			visual.waterAnim = null;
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
			&& (visual.powerOn || visual.blockState != null || visual.transformAnim != null || visual.fallAnim != null);
	}

	/**
	 * The swarm field (skin + armor shell), rebuilt whenever the worn armor
	 * changes so equipping/unequipping swaps only the affected voxels.
	 */
	private CubeField swarmFieldFor(Visual visual, AbstractClientPlayerEntity player) {
		String signature = ArmorCubeFactory.signature(player);
		if (visual.swarmField == null || !signature.equals(visual.armorSignature)) {
			visual.armorSignature = signature;
			visual.swarmField = ArmorCubeFactory.withArmor(fieldFor(player), player);
			if (visual.swarmAnim != null) {
				visual.swarmAnim = CubeAnimation.swarm(visual.swarmField);
			}
		}
		return visual.swarmField;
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
