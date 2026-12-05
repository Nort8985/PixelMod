package com.nort.pixelmod.module;

import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import com.nort.pixelmod.net.PixelModNetworking;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Vec3d;

/**
 * Boat form physics.
 *
 * <p>Vanilla boat-like movement implemented on top of the player entity: while in the boat form
 * the player is buoyant (gravity is cancelled, Y velocity damped), W/S accelerate forward and
 * backward, A/D steer, and the whole thing leaks a bit of speed every tick like a real boat.
 * The client renderer draws a voxel hull with animated oars.</p>
 */
public final class BoatTransformation {
    public static final double MAX_SPEED = 0.45D;
    public static final double ACCELERATION = 0.055D;
    public static final double TURN_SPEED = 3.5D;
    public static final double DRAG = 0.89D;

    private BoatTransformation() {
    }

    public static void tick(ServerPlayerEntity player, PlayerPixels pixels) {
        if (pixels.getFormType() != PixelForm.BOAT) {
            return;
        }
        Vec3d velocity = player.getVelocity();
        net.minecraft.util.PlayerInput input = player.getPlayerInput();
        boolean forward = input != null && input.forward();
        boolean backward = input != null && input.backward();
        boolean left = input != null && input.left();
        boolean right = input != null && input.right();

        // Steering.
        if (left != right) {
            float delta = left ? TURN_SPEED : -TURN_SPEED;
            float yaw = player.getYaw() + delta;
            player.setYaw(yaw);
        }
        float yawRad = (float) Math.toRadians(player.getYaw());
        double dirX = -Math.sin(yawRad);
        double dirZ = Math.cos(yawRad);
        double speed = velocity.x * dirX + velocity.z * dirZ;
        if (forward) {
            speed = Math.min(MAX_SPEED, speed + ACCELERATION);
        } else if (backward) {
            speed = Math.max(-MAX_SPEED * 0.5D, speed - ACCELERATION);
        }
        speed *= DRAG;
        double newX = dirX * speed;
        double newZ = dirZ * speed;
        double newY = player.isTouchingWater() ? Math.max(-0.05D, velocity.y * 0.6D) : velocity.y;
        player.setVelocity(newX, newY, newZ);
        player.fallDistance = 0.0D;
        // Buoyancy: keep the boat at the water surface.
        if (player.isTouchingWater() && player.getY() < player.getBlockY() + 0.45D) {
            player.setVelocity(player.getVelocity().x, 0.04D, player.getVelocity().z);
        }
        // Auto-exit at the shore.
        if (!player.isTouchingWater() && player.isOnGround() && Math.abs(velocity.y) < 0.02D && player.isSubmergedInWater() == false) {
            if (pixels.getFormTicks() > 10) {
                PlayerTransformation.transform(player, pixels, PixelForm.VOXEL);
                PixelModNetworking.broadcast(player);
            }
        }
        PixelModNetworking.broadcastIfNeeded(player);
    }
}
