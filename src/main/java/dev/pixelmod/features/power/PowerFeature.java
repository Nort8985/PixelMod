package dev.pixelmod.features.power;

import dev.pixelmod.PixelMod;
import dev.pixelmod.core.Feature;
import dev.pixelmod.config.PixelModConfig;
import dev.pixelmod.features.blocktransformation.BlockTransformationFeature;
import dev.pixelmod.network.Payloads;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.boss.dragon.EnderDragonEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.storage.NbtWriteView;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.ErrorReporter;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Server-authoritative voxel power state (the {@code V} key).
 *
 * <p>While the power is on, the player's body is a swarm of skin cubes (the
 * client renders it). From that base state the server owns the current
 * <em>form</em>: block disguise (delegated to
 * {@link BlockTransformationFeature}), water puddle, mob morph and voxel
 * boat. Form changes are broadcast as compact {@link Payloads.PowerState}
 * events; the client rebuilds every cube locally, so no per-cube state ever
 * crosses the network. The server also owns the gameplay side-effects:
 * hitbox scaling, puddle immobility, mob-copy capture, boat driving,
 * teleport validation and cube-form climbing.</p>
 */
public final class PowerFeature implements Feature {

	private static final class State {
		boolean powerOn;
		Form form = Form.HUMAN;
		String mobTypeId = "";
		String mobNbt = "";
		long seed;
		long eventCounter;
		boolean boatSuppressed;
		boolean wasSneaking;
		boolean wasJump;
		Vec3d waterAnchor;
	}

	private final Map<UUID, State> states = new HashMap<>();
	private final Random random = new Random();
	private BlockTransformationFeature blockFeature;

	@Override
	public String id() {
		return "voxel_power";
	}

	@Override
	public void onInitialize() {
		ServerPlayNetworking.registerGlobalReceiver(
			Payloads.TogglePower.ID,
			(payload, context) -> setPower(context.player(), !isPowerOn(context.player().getUuid()))
		);
		ServerPlayNetworking.registerGlobalReceiver(
			Payloads.ToggleWater.ID,
			(payload, context) -> toggleWater(context.player())
		);
		ServerPlayNetworking.registerGlobalReceiver(
			Payloads.TeleportRequest.ID,
			(payload, context) -> teleport(context.player())
		);

		ServerTickEvents.END_WORLD_TICK.register(world -> {
			if (world instanceof ServerWorld serverWorld) {
				for (ServerPlayerEntity player : serverWorld.getPlayers()) {
					tickPlayer(serverWorld, player);
				}
			}
		});

		// Late join: sync every powered player's state instantly.
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayerEntity joiner = handler.getPlayer();
			for (Map.Entry<UUID, State> entry : this.states.entrySet()) {
				State state = entry.getValue();
				if (state.powerOn) {
					send(joiner, packet(entry.getKey(), state));
				}
			}
		});

		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			this.states.remove(handler.getPlayer().getUuid());
		});

		// Death/respawn: the new body starts unpowered and human.
		ServerPlayerEvents.COPY_FROM.register((oldPlayer, newPlayer, alive) -> {
			UUID uuid = oldPlayer.getUuid();
			State state = this.states.get(uuid);
			if (state != null && state.powerOn) {
				state.powerOn = false;
				state.form = Form.HUMAN;
				state.mobTypeId = "";
				state.mobNbt = "";
				state.boatSuppressed = false;
				broadcast((ServerWorld) newPlayer.getEntityWorld(), packet(uuid, state));
			}
		});

		// Right-click a mob with the power on: morph into a copy of it.
		UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
			if (world.isClient || hand != Hand.MAIN_HAND || !(player instanceof ServerPlayerEntity serverPlayer)) {
				return ActionResult.PASS;
			}
			State state = this.states.get(serverPlayer.getUuid());
			if (state == null || !state.powerOn || !PixelMod.config.mobMorphEnabled) {
				return ActionResult.PASS;
			}
			if (state.form != Form.HUMAN && state.form != Form.MOB) {
				return ActionResult.PASS;
			}
			if (entity instanceof PlayerEntity || entity instanceof EnderDragonEntity
				|| entity instanceof ArmorStandEntity || !(entity instanceof LivingEntity living)
				|| !living.isAlive() || living.isRemoved()) {
				return ActionResult.PASS;
			}
			state.form = Form.MOB;
			state.mobTypeId = Registries.ENTITY_TYPE.getId(entity.getType()).toString();
			state.mobNbt = captureNbt(living);
			state.seed = this.random.nextLong();
			double height = entity.getDimensions(entity.getPose()).height();
			applyScale(serverPlayer, Math.max(0.15, Math.min(2.4, height / 1.8)));
			broadcast((ServerWorld) world, packet(serverPlayer.getUuid(), state));
			serverPlayer.sendMessage(Text.translatable("message.pixelmod.morphed", living.getName()), true);
			return ActionResult.SUCCESS;
		});

		// Sneak + right-click while suppressed in water: bring the boat back.
		UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
			if (world.isClient || hand != Hand.MAIN_HAND || !(player instanceof ServerPlayerEntity serverPlayer)) {
				return ActionResult.PASS;
			}
			State state = this.states.get(serverPlayer.getUuid());
			if (state != null && state.powerOn && state.form == Form.HUMAN && state.boatSuppressed
				&& PixelMod.config.boatFormEnabled && serverPlayer.isTouchingWater() && serverPlayer.isSneaking()) {
				enterBoat(serverPlayer, state);
				return ActionResult.SUCCESS;
			}
			return ActionResult.PASS;
		});
	}

	// ------------------------------------------------------------------ state

	public boolean isPowerOn(UUID uuid) {
		State state = this.states.get(uuid);
		return state != null && state.powerOn;
	}

	/** Switches the voxel power on/off. Turning it off reverts every form to human. */
	public void setPower(ServerPlayerEntity player, boolean on) {
		if (!player.isAlive() || player.isSpectator()) {
			return;
		}
		UUID uuid = player.getUuid();
		State state = this.states.computeIfAbsent(uuid, id -> new State());
		if (state.powerOn == on) {
			return;
		}
		state.powerOn = on;
		if (!on) {
			if (state.form == Form.BLOCK) {
				blockFeature().forceHuman(player);
			}
			state.form = Form.HUMAN;
			state.mobTypeId = "";
			state.mobNbt = "";
			state.boatSuppressed = false;
			state.waterAnchor = null;
			applyScale(player, 1.0);
		}
		broadcast((ServerWorld) player.getEntityWorld(), packet(uuid, state));
		player.sendMessage(
			Text.translatable(on ? "message.pixelmod.power_on" : "message.pixelmod.power_off"), true);
	}

	private BlockTransformationFeature blockFeature() {
		if (this.blockFeature == null) {
			this.blockFeature = PixelMod.core().find(BlockTransformationFeature.class);
		}
		return this.blockFeature;
	}

	// --------------------------------------------------------------- water form

	private void toggleWater(ServerPlayerEntity player) {
		if (!player.isAlive() || player.isSpectator()) {
			return;
		}
		UUID uuid = player.getUuid();
		State state = this.states.get(uuid);
		if (state == null || !state.powerOn) {
			player.sendMessage(Text.translatable("message.pixelmod.power_needed"), true);
			return;
		}
		if (state.form == Form.WATER) {
			state.form = Form.HUMAN;
			state.waterAnchor = null;
			state.seed = this.random.nextLong();
			applyScale(player, 1.0);
			broadcast((ServerWorld) player.getEntityWorld(), packet(uuid, state));
			return;
		}
		if (state.form != Form.HUMAN || !PixelMod.config.waterFormEnabled) {
			player.sendMessage(Text.translatable("message.pixelmod.form_busy"), true);
			return;
		}
		if (player.getEntityWorld().getRegistryKey() == World.NETHER) {
			player.sendMessage(Text.translatable("message.pixelmod.water_nether"), true);
			return;
		}
		if (!player.getMainHandStack().isOf(Items.WATER_BUCKET)) {
			player.sendMessage(Text.translatable("message.pixelmod.need_water_bucket"), true);
			return;
		}
		state.form = Form.WATER;
		state.seed = this.random.nextLong();
		state.waterAnchor = player.getEntityPos();
		applyScale(player, 0.4);
		broadcast((ServerWorld) player.getEntityWorld(), packet(uuid, state));
		player.sendMessage(Text.translatable("message.pixelmod.water_form"), true);
	}

	private void tickWater(ServerPlayerEntity player, State state) {
		// A puddle cannot move: pin the player to the anchor spot.
		player.setVelocity(Vec3d.ZERO);
		player.fallDistance = 0.0;
		if (state.waterAnchor != null
			&& player.getEntityPos().squaredDistanceTo(state.waterAnchor) > 0.09) {
			player.networkHandler.requestTeleport(
				state.waterAnchor.x, state.waterAnchor.y, state.waterAnchor.z,
				player.getYaw(), player.getPitch());
			player.setVelocity(Vec3d.ZERO);
		}
	}

	// ---------------------------------------------------------------- teleport

	private void teleport(ServerPlayerEntity player) {
		if (!player.isAlive() || player.isSpectator() || !PixelMod.config.teleportEnabled) {
			return;
		}
		State state = this.states.get(player.getUuid());
		if (state == null || !state.powerOn) {
			player.sendMessage(Text.translatable("message.pixelmod.power_needed"), true);
			return;
		}
		if (state.form == Form.WATER || state.form == Form.BOAT) {
			player.sendMessage(Text.translatable("message.pixelmod.form_busy"), true);
			return;
		}
		World world = player.getEntityWorld();
		Vec3d eye = player.getEyePos();
		Vec3d end = eye.add(player.getRotationVec(1.0F).multiply(48.0));
		BlockHitResult hit = world.raycast(new RaycastContext(
			eye, end, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, player));
		if (hit.getType() == HitResult.Type.MISS) {
			player.sendMessage(Text.translatable("message.pixelmod.teleport_far"), true);
			return;
		}
		Vec3d stand = findStand(world, hit.getBlockPos().offset(hit.getSide()));
		if (stand == null) {
			stand = findStand(world, hit.getBlockPos().up());
		}
		if (stand == null) {
			player.sendMessage(Text.translatable("message.pixelmod.teleport_blocked"), true);
			return;
		}
		Vec3d from = player.getEntityPos();
		if (world instanceof ServerWorld serverWorld) {
			serverWorld.spawnParticles(ParticleTypes.PORTAL,
				from.x, from.y + 0.9, from.z, 24, 0.4, 0.8, 0.4, 0.15);
		}
		player.networkHandler.requestTeleport(stand.x, stand.y, stand.z, player.getYaw(), player.getPitch());
		player.setVelocity(Vec3d.ZERO);
		player.fallDistance = 0.0;
		if (world instanceof ServerWorld serverWorld) {
			serverWorld.spawnParticles(ParticleTypes.PORTAL,
				stand.x, stand.y + 0.9, stand.z, 24, 0.4, 0.8, 0.4, 0.15);
		}
		player.playSound(SoundEvents.ENTITY_ENDERMAN_TELEPORT, 0.8F, 1.1F);
	}

	private static Vec3d findStand(World world, BlockPos feet) {
		for (int dy = 0; dy <= 3; dy++) {
			BlockPos candidate = feet.up(dy);
			if (!isFree(world, candidate) || !isFree(world, candidate.up())) {
				continue;
			}
			BlockPos below = candidate.down();
			VoxelShape shape = world.getBlockState(below).getCollisionShape(world, below);
			if (!shape.isEmpty()) {
				double top = below.getY() + shape.getMax(Direction.Axis.Y);
				return new Vec3d(candidate.getX() + 0.5, top, candidate.getZ() + 0.5);
			}
		}
		return null;
	}

	private static boolean isFree(World world, BlockPos pos) {
		return world.getBlockState(pos).getCollisionShape(world, pos).isEmpty();
	}

	// --------------------------------------------------------------------- boat

	private void enterBoat(ServerPlayerEntity player, State state) {
		state.form = Form.BOAT;
		state.seed = this.random.nextLong();
		state.boatSuppressed = false;
		player.fallDistance = 0.0;
		Vec3d velocity = player.getVelocity();
		player.setVelocity(velocity.x * 0.5, 0.0, velocity.z * 0.5);
		broadcast((ServerWorld) player.getEntityWorld(), packet(player.getUuid(), state));
		player.sendMessage(Text.translatable("message.pixelmod.boat"), true);
	}

	private void exitBoat(ServerPlayerEntity player, State state, boolean manual) {
		state.form = Form.HUMAN;
		if (manual) {
			// Stay human while swimming until the player sneaks + right-clicks
			// (or sneaks + jumps) to bring the boat back.
			state.boatSuppressed = true;
		}
		broadcast((ServerWorld) player.getEntityWorld(), packet(player.getUuid(), state));
	}

	private void tickBoat(ServerWorld world, ServerPlayerEntity player, State state) {
		PlayerInput input = player.getPlayerInput();
		if (input.sneak() && !state.wasSneaking) {
			exitBoat(player, state, true);
			return;
		}
		Double surface = waterSurfaceY(world, player);
		if (surface == null) {
			// Reached the shore (or ran out of water): step out and walk.
			exitBoat(player, state, false);
			return;
		}
		double rad = Math.toRadians(player.getYaw());
		double forwardX = -Math.sin(rad);
		double forwardZ = Math.cos(rad);
		Vec3d velocity = player.getVelocity();
		double vx = velocity.x * 0.94;
		double vz = velocity.z * 0.94;
		double throttle = (input.forward() ? 1.0 : 0.0) - (input.backward() ? 1.0 : 0.0);
		double accel = input.sprint() ? 0.035 : 0.024;
		vx += forwardX * throttle * accel;
		vz += forwardZ * throttle * accel;
		double speed = Math.sqrt(vx * vx + vz * vz);
		double maxSpeed = input.sprint() ? 0.55 : 0.4;
		if (speed > maxSpeed) {
			vx *= maxSpeed / speed;
			vz *= maxSpeed / speed;
			speed = maxSpeed;
		}
		double turn = (input.right() ? 1.0 : 0.0) - (input.left() ? 1.0 : 0.0);
		if (turn != 0.0) {
			double steerFactor = 0.35 + 0.65 * Math.min(1.0, speed / 0.3);
			float newYaw = player.getYaw() + (float) (turn * 1.7 * steerFactor);
			player.setYaw(newYaw);
			player.headYaw = newYaw;
		}
		double targetY = surface - 0.38;
		double vy = Math.max(-0.22, Math.min(0.22, (targetY - player.getY()) * 0.4));
		player.setVelocity(vx, vy, vz);
		player.fallDistance = 0.0;
	}

	private static Double waterSurfaceY(World world, Entity entity) {
		BlockPos feet = entity.getBlockPos();
		for (int dy = 2; dy >= -3; dy--) {
			BlockPos pos = feet.up(dy);
			var fluid = world.getFluidState(pos);
			if (fluid.isOf(Fluids.WATER)) {
				return pos.getY() + (double) fluid.getHeight(world, pos);
			}
		}
		return null;
	}

	// ---------------------------------------------------------- cube-form climb

	private void tickClimb(ServerWorld world, ServerPlayerEntity player) {
		PlayerInput input = player.getPlayerInput();
		// Wall crawl: push against a wall (forward or jump) to climb it.
		if (player.horizontalCollision && !player.isOnGround()
			&& (input.jump() || input.forward())) {
			Vec3d velocity = player.getVelocity();
			if (velocity.y < 0.28) {
				player.setVelocity(velocity.x, 0.28, velocity.z);
			}
			player.fallDistance = 0.0;
		}
		// Ceiling stick: sneaking under a solid block pins the cube to it.
		if (player.isSneaking() && !player.isOnGround()) {
			BlockPos head = BlockPos.ofFloored(
				player.getX(), player.getBoundingBox().maxY + 0.05, player.getZ());
			if (!world.getBlockState(head).getCollisionShape(world, head).isEmpty()) {
				Vec3d velocity = player.getVelocity();
				player.setVelocity(velocity.x, 0.0, velocity.z);
				player.fallDistance = 0.0;
			}
		}
	}

	// -------------------------------------------------------------------- tick

	private void tickPlayer(ServerWorld world, ServerPlayerEntity player) {
		UUID uuid = player.getUuid();
		State state = this.states.get(uuid);
		if (state == null || !player.isAlive()) {
			return;
		}
		PixelModConfig config = PixelMod.config;

		// Reconcile the block form (owned by BlockTransformationFeature).
		if (state.powerOn && state.form == Form.HUMAN && blockFeature().isTransformed(uuid)) {
			state.form = Form.BLOCK;
			applyScale(player, 0.55);
			broadcast(world, packet(uuid, state));
		} else if (state.form == Form.BLOCK && !blockFeature().isTransformed(uuid)) {
			state.form = Form.HUMAN;
			applyScale(player, 1.0);
			broadcast(world, packet(uuid, state));
		}

		switch (state.form) {
			case WATER -> tickWater(player, state);
			case BOAT -> tickBoat(world, player, state);
			case BLOCK -> {
				if (config.climbEnabled) {
					tickClimb(world, player);
				}
			}
			default -> {
			}
		}

		// Automatic boat form when stepping/falling onto water with the power on.
		if (state.powerOn && state.form == Form.HUMAN && config.boatFormEnabled && !state.boatSuppressed
			&& player.isTouchingWater()) {
			Double surface = waterSurfaceY(world, player);
			if (surface != null && player.getY() >= surface - 1.1 && player.getY() <= surface + 0.6
				&& world.getFluidState(player.getBlockPos()).isOf(Fluids.WATER)) {
				enterBoat(player, state);
			}
		}
		// Sneak + jump in water also brings the boat back.
		PlayerInput input = player.getPlayerInput();
		if (state.powerOn && state.form == Form.HUMAN && state.boatSuppressed && config.boatFormEnabled
			&& player.isTouchingWater() && player.isSneaking() && input.jump() && !state.wasJump) {
			enterBoat(player, state);
		}
		if (!player.isTouchingWater()) {
			state.boatSuppressed = false;
		}
		state.wasSneaking = player.isSneaking();
		state.wasJump = input.jump();
	}

	// ------------------------------------------------------------------ helpers

	private void applyScale(ServerPlayerEntity player, double scale) {
		var instance = player.getAttributeInstance(EntityAttributes.SCALE);
		if (instance != null) {
			instance.setBaseValue(scale);
		}
	}

	/** Captures a mob's full data (variant, gear, taming...) as an SNBT string. */
	private static String captureNbt(LivingEntity entity) {
		try (ErrorReporter.Logging logging =
				new ErrorReporter.Logging(entity.getErrorReporterContext(), PixelMod.LOGGER)) {
			NbtWriteView view = NbtWriteView.create(logging, entity.getRegistryManager());
			entity.writeData(view);
			return view.getNbt().toString();
		} catch (Throwable failure) {
			PixelMod.LOGGER.warn("Failed to snapshot mob for morphing", failure);
			return "";
		}
	}

	private Payloads.PowerState packet(UUID uuid, State state) {
		return new Payloads.PowerState(
			uuid,
			++state.eventCounter,
			state.powerOn,
			state.form.id,
			state.powerOn && state.form == Form.MOB ? state.mobTypeId : "",
			state.powerOn && state.form == Form.MOB ? state.mobNbt : "",
			state.seed
		);
	}

	private void broadcast(ServerWorld world, Payloads.PowerState packet) {
		for (ServerPlayerEntity other : world.getPlayers()) {
			send(other, packet);
		}
	}

	private void send(ServerPlayerEntity player, Payloads.PowerState packet) {
		if (ServerPlayNetworking.canSend(player, Payloads.PowerState.ID)) {
			ServerPlayNetworking.send(player, packet);
		}
	}

}
