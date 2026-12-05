package com.nort.pixelmod.module;

import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import com.nort.pixelmod.net.PixelModNetworking;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Boat form physics.
 *
 * <p>Vanilla-boat-like movement implemented on top of the player entity: while in the boat form
 * the player is buoyant (gravity is cancelled, Y velocity damped), W/S accelerate forward and
 * backward, A/D steer like the real thing, and speed leaks every tick like a vanilla boat.
 * The client renderer draws a voxel hull with animated oars.</p>
 */
public final class BoatTransformation {
    public static final double MAX_SPEED = 0.42D;
    public static final double ACCELERATION = 0.045D;
    public static final float TURN_SPEED = 3.5F;
    public static final double DRAG = 0.9D;

    private BoatTransformation() {
    }

    public static void tick(ServerPlayerEntity player, PlayerPixels pixels) {
        if (pixels.getFormType() != PixelForm.BOAT) {
            return;
        }
        Vec3d velocity = player.getVelocity();
        PlayerInput input = player.getPlayerInput();
        boolean forward = input != null && input.forward();
        boolean backward = input != null && input.backward();
        boolean left = input != null && input.left();
        boolean right = input != null && input.right();

        // Steering.
        if (left != right) {
            player.setYaw(player.getYaw() + (left ? TURN_SPEED : -TURN_SPEED));
        }
        float yawRad = (float) Math.toRadians(player.getYaw());
        double dirX = -MathHelper.sin(yawRad);
        double dirZ = MathHelper.cos(yawRad);
        double speed = velocity.x * dirX + velocity.z * dirZ;
        if (forward) {
            speed = Math.min(MAX_SPEED, speed + ACCELERATION);
        } else if (backward) {
            speed = Math.max(-MAX_SPEED * 0.5D, speed - ACCELERATION);
        }
        speed *= DRAG;
        double newY = player.isTouchingWater() ? Math.max(-0.06D, velocity.y * 0.6D) : velocity.y;
        player.setVelocity(dirX * speed, newY, dirZ * speed);
        player.fallDistance = 0.0D;
        // Buoyancy: keep the hull at the water surface.
        if (player.isTouchingWater() && !player.isSubmergedInWater()) {
            player.setVelocity(player.getVelocity().x, Math.max(0.02D, player.getVelocity().y), player.getVelocity().z);
        }
        PixelModNetworking.broadcastIfNeeded(player);
    }
}
