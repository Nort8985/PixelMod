package com.nort.pixelmod.module;

import com.nort.pixelmod.core.PlayerPixels;
import com.nort.pixelmod.net.PixelModNetworking;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/**
 * Surface crawling for the slime form.
 *
 * <p>The swarm sticks to the surface whose normal is detected below/around the player. The
 * detected normal is replicated so the client renderer can rotate the voxel mass to sit on
 * walls and ceilings. Gravity is replaced by a constant pull towards the surface, and the
 * player is prevented from sliding off ceilings/vertical walls when no input is given.</p>
 */
public final class WallMovement {
    public static final double STICK_DISTANCE = 0.6D;

    private WallMovement() {
    }

    public static void tick(ServerPlayerEntity player, PlayerPixels pixels) {
        Vec3d probe = player.getEntityPos().add(0.0D, 0.05D, 0.0D);
        int normalId = PlayerPhysics.detectSurfaceNormal(player.getEntityWorld(), probe, STICK_DISTANCE);
        if (normalId != pixels.getWallNormalSide()) {
            pixels.setWallNormalSide(normalId);
            PixelModNetworking.broadcast(player);
        }
        Direction normal = normalId < 0 ? null : Direction.values()[normalId];
        Vec3d velocity = player.getVelocity();
        net.minecraft.util.PlayerInput input = player.getPlayerInput();
        boolean hasInput = input != null && (input.forward() || input.backward() || input.left() || input.right() || input.jump());
        if (normal == null) {
            // Airborne: fall normally.
            return;
        }
        // Press the player gently against the surface (simulates "sticky" swarm).
        Vec3d pull = Vec3d.of(normal.getVector()).multiply(-0.06D);
        player.setVelocity(velocity.x + pull.x, velocity.y + pull.y, velocity.z + pull.z);
        if (normal == Direction.DOWN || normal == Direction.UP) {
            // Floor / ceiling: no sliding when the player gives no input.
            if (!hasInput) {
                player.setVelocity(0.0D, Math.min(0.0D, velocity.y), 0.0D);
            }
        } else {
            // Vertical wall: cancel the downward slide (sticky swarm).
            if (Math.abs(velocity.y) < 0.08D || !hasInput) {
                player.setVelocity(velocity.x, 0.0D, velocity.z);
            }
            player.fallDistance = 0.0D;
        }
        if (normal == Direction.UP) {
            // On a ceiling: keep the swarm attached (no gravity drop).
            player.setVelocity(velocity.x, Math.min(0.0D, velocity.y) * 0.2D, velocity.z);
            player.fallDistance = 0.0D;
        }
    }

    /** Rotation (pitch/yaw in degrees) that aligns the swarm with the surface. */
    public static float[] rotationFor(Direction normal) {
        if (normal == null || normal == Direction.DOWN) {
            return new float[]{0.0F, 0.0F};
        }
        return switch (normal) {
            case UP -> new float[]{180.0F, 0.0F};
            case NORTH -> new float[]{-90.0F, 180.0F};
            case SOUTH -> new float[]{-90.0F, 0.0F};
            case WEST -> new float[]{-90.0F, -90.0F};
            case EAST -> new float[]{-90.0F, 90.0F};
            default -> new float[]{0.0F, 0.0F};
        };
    }
}
