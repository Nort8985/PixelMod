package com.nort.pixelmod.client.render;

import net.minecraft.client.render.entity.state.PlayerEntityRenderState;

/**
 * Per-render-call context for the model-part hook.
 *
 * <p>Vanilla submits every model part of an entity inside one {@code LivingEntityRenderer.render}
 * call. The mixin sets the player state on entry, so the part hook knows the parts belong to a
 * transformed player, and the flag records whether the voxel body was already emitted for this
 * call (it is emitted once, from the first part, and every later part is suppressed).</p>
 */
public final class VoxelRenderContext {
    private static PlayerEntityRenderState current;
    private static boolean emitted;

    private VoxelRenderContext() {
    }

    public static void begin(PlayerEntityRenderState state) {
        current = state;
        emitted = false;
    }

    public static void end() {
        current = null;
        emitted = false;
    }

    public static PlayerEntityRenderState current() {
        return current;
    }

    /** Reserves the voxel emission of this render call; true for the first caller only. */
    public static boolean claimEmission() {
        if (emitted) {
            return false;
        }
        emitted = true;
        return true;
    }
}
