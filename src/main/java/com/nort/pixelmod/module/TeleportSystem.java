package com.nort.pixelmod.module;

import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import com.nort.pixelmod.net.PixelModNetworking;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.Optional;

/**
 * Teleport to the block the player is looking at.
 *
 * <p>The server does its own raycast (never trusting the client) and validates the destination
 * with the player's current form hitbox, so teleporting into blocks, lava or out of the world
 * is impossible.</p>
 */
public final class TeleportSystem {
    public static final double RANGE = 40.0D;

    private TeleportSystem() {
    }

    /** Collects the target point for rendering the marker (used by the client). */
    public static Optional<Target> findTarget(World world, ServerPlayerEntity player) {
        Vec3d eye = player.getEyePos();
        Vec3d direction = player.getRotationVec(1.0F);
        Vec3d end = eye.add(direction.multiply(RANGE));
        BlockHitResult hit = world.raycast(new RaycastContext(eye, end,
                RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK) {
            return Optional.empty();
        }
        Direction side = hit.getSide();
        BlockPos hitPos = hit.getBlockPos();
        BlockPos destination = hitPos.offset(side);
        PlayerPixels pixels = PixelAttachments.get(player);
        EntityDimensions dimensions = PlayerPhysics.dimensionsFor(world, pixels.getForm());
        Vec3d center = new Vec3d(
                destination.getX() + 0.5D,
                destination.getY() + (dimensions.height() > 1.0F ? 0.0D : 0.0D),
                destination.getZ() + 0.5D);
        boolean valid = PlayerPhysics.fits(world, center.x, center.y, center.z, dimensions);
        return Optional.of(new Target(hitPos, side, center, valid));
    }

    public static boolean teleport(ServerPlayerEntity player) {
        PlayerPixels pixels = PixelAttachments.get(player);
        PixelForm form = pixels.getFormType();
        if (form == PixelForm.PUDDLE || form == PixelForm.BOAT) {
            return false;
        }
        ServerWorld world = player.getEntityWorld();
        Optional<Target> target = findTarget(world, player);
        if (target.isEmpty()) {
            return false;
        }
        EntityDimensions dimensions = PlayerPhysics.dimensionsFor(world, pixels.getForm());
        Vec3d destination = target.get().center;
        if (!target.get().valid) {
            Optional<Vec3d> safe = PlayerPhysics.findSafePosition(world, destination, dimensions, 3);
            if (safe.isEmpty()) {
                player.sendMessage(net.minecraft.text.Text.translatable("message.pixelmod.teleport_blocked"), true);
                return false;
            }
            destination = safe.get();
        }
        if (!world.isInBuildLimit(BlockPos.ofFloored(destination))) {
            return false;
        }
        if (destination.squaredDistanceTo(player.getEntityPos()) > RANGE * RANGE) {
            return false;
        }
        dissolveFx(world, player.getEntityPos());
        player.requestTeleport(destination.x, destination.y, destination.z);
        player.setVelocity(Vec3d.ZERO);
        player.fallDistance = 0.0D;
        dissolveFx(world, destination);
        pixels.setDissolveTicks(PlayerTransformation.DISSOLVE_TICKS * 2);
        PixelModNetworking.broadcast(player);
        return true;
    }

    private static void dissolveFx(ServerWorld world, Vec3d pos) {
        world.playSound(null, pos.x, pos.y, pos.z, SoundEvents.ENTITY_ENDERMAN_TELEPORT, SoundCategory.PLAYERS, 0.8F, 1.2F);
        world.spawnParticles(ParticleTypes.END_ROD, pos.x, pos.y + 0.9D, pos.z, 24, 0.3D, 0.6D, 0.3D, 0.05D);
        world.spawnParticles(ParticleTypes.REVERSE_PORTAL, pos.x, pos.y + 0.9D, pos.z, 24, 0.3D, 0.6D, 0.3D, 0.05D);
    }

    /** Marker data handed to the client renderer. */
    public record Target(BlockPos pos, Direction side, Vec3d center, boolean valid) {
    }
}
