package com.nort.pixelmod.module;

import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import com.nort.pixelmod.net.PixelModNetworking;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/**
 * The water puddle form.
 *
 * <p>The puddle is purely visual: no real water blocks are created or modified. The server
 * drives the spread of the "water disc" (radius grows over time), keeps a damped horizontal
 * velocity while the puddle flows down slopes (Minecraft's own client-side collision does the
 * liquids/stairs handling) and stops the player from inputting movement.</p>
 */
public final class WaterTransformation {
    public static final float MAX_RADIUS = 1.6F;
    public static final int SPREAD_TICKS = 30;

    private WaterTransformation() {
    }

    public static void tick(ServerPlayerEntity player, PlayerPixels pixels) {
        if (pixels.getFormType() != PixelForm.PUDDLE) {
            return;
        }
        ServerWorld world = player.getServerWorld();
        float progress = Math.min(1.0F, pixels.getFormTicks() / (float) SPREAD_TICKS);
        float radius = 0.4F + (MAX_RADIUS - 0.4F) * progress;
        pixels.setPuddleRadius(radius);

        // Flow along the surface: sample the world for the steepest descent.
        Vec3d pos = player.getPos();
        BlockPos base = BlockPos.ofFloored(pos.x, pos.y, pos.z);
        BlockPos best = null;
        int bestDrop = 0;
        for (Direction direction : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            BlockPos next = base.offset(direction);
            int drop = dropAt(world, next);
            if (drop > bestDrop) {
                bestDrop = drop;
                best = next;
            }
        }
        if (best != null && pixels.getFormTicks() % 4 == 0) {
            Vec3d target = new Vec3d(best.getX() + 0.5D, best.getY(), best.getZ() + 0.5D);
            if (PlayerPhysics.fits(world, target.x, target.y, target.z, EntityDimensions.changing(0.6F, 0.15F))) {
                player.requestTeleport(target.x, target.y, target.z);
                player.setVelocity(Vec3d.ZERO);
            }
        }
        // Keep the player pinned & unable to fall through the floor.
        player.setVelocity(0.0D, Math.min(0.0D, player.getVelocity().y), 0.0D);
        if (player.isTouchingWater()) {
            player.fallDistance = 0.0D;
        }
        if (pixels.getFormTicks() % 6 == 0) {
            world.spawnParticles(ParticleTypes.SPLASH, pos.x, pos.y + 0.1D, pos.z, 3, radius * 0.5D, 0.05D, radius * 0.5D, 0.0D);
        }
        PixelModNetworking.broadcastIfNeeded(player);
    }

    private static int dropAt(ServerWorld world, BlockPos pos) {
        int drop = 0;
        while (drop < 4 && world.getBlockState(pos.down()).isAir() && world.getBlockState(pos).isAir()) {
            pos = pos.down();
            drop++;
        }
        return drop;
    }

    /** True when the player has a water bucket in the main hand (needed to enter the puddle). */
    public static boolean hasWaterBucket(ServerPlayerEntity player) {
        return player.getMainHandStack().isOf(net.minecraft.item.Items.WATER_BUCKET);
    }

    /** True when the world the player is in supports the puddle form. */
    public static boolean allowed(ServerPlayerEntity player) {
        return player.getWorld().getRegistryKey() != net.minecraft.world.World.NETHER;
    }
}
