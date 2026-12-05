package com.nort.pixelmod.client.render;

import com.nort.pixelmod.client.render.voxel.VoxelModel;
import com.nort.pixelmod.client.render.voxel.VoxelModelCache;
import com.nort.pixelmod.client.render.voxel.VoxelRenderer;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.command.RenderCommandQueue;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;

/**
 * Turns replicated form state into voxel geometry.
 *
 * <p>The single entry point is {@code BatchingRenderCommandQueue#submitModel}: vanilla calls it
 * with a matrix stack that already contains every transform it applies to the player (entity
 * offset, body yaw, sneak/death/riptide pose, base scale and the {@code -1.501} pivot), and the
 * armor and trim features submit through it with the very same stack and state. Dropping that
 * submission and emitting voxels on the same queue is therefore pixel-identical to vanilla
 * placement without reimplementing a single transform.</p>
 */
public final class VoxelPlayerRenderer {

    private VoxelPlayerRenderer() {
    }

    /** Render states whose voxel body was already emitted during this frame's submission pass. */
    private static final java.util.Set<PlayerEntityRenderState> EMITTED =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /** Starts a new frame of submissions. */
    public static void beginFrame() {
        EMITTED.clear();
    }

    /**
     * Replaces a player's model submission with voxels.
     *
     * <p>Vanilla submits the body and then the armour/trim features of the same render state, all
     * with the same matrix stack. The body submission emits the whole voxel body (skin, armour and
     * trim); the later ones are suppressed so nothing is drawn twice.</p>
     *
     * @return true when the vanilla submission must be cancelled
     */
    public static boolean replaceModel(RenderCommandQueue queue, Model<?> model, Object state,
                                       MatrixStack matrices, int light, int overlay,
                                       int tintedColor, RenderLayer layer) {
        if (!(state instanceof PlayerEntityRenderState player)) {
            return false;
        }
        PlayerPixels pixels = PixelAttachments.clientPixels(player.id);
        if (pixels == null || pixels.getFormType() == PixelForm.HUMAN) {
            return false;
        }
        if (!(model instanceof PlayerEntityModel)) {
            // Held item, cape, elytra, parrot: vanilla keeps drawing those.
            return false;
        }
        if (!EMITTED.add(player)) {
            // Armour / trim / feature submission of a player whose body is already voxelised.
            return true;
        }
        VoxelModel voxel = VoxelModelCache.get(player);
        if (voxel == null) {
            EMITTED.remove(player);
            return false;
        }
        PixelForm form = pixels.getFormType();
        VoxelModelCache.posed(player, voxel);
        VoxelRenderer.submit(queue, matrices, voxel, VoxelModelCache.posedMatrices(),
                scaleFor(form), alphaFor(pixels), explodeFor(pixels), light, overlay, tintedColor);
        return true;
    }

    /** World scale of a form. */
    public static float scaleFor(PixelForm form) {
        return switch (form) {
            case CUBE -> 0.42F;
            case SLIME -> 0.9F;
            default -> 1.0F;
        };
    }

    /** 0..1 opacity driven by the server's dissolve timer (1 = fully formed). */
    public static float alphaFor(PlayerPixels pixels) {
        int dissolve = pixels.getDissolveTicks();
        if (dissolve <= 0) {
            return 1.0F;
        }
        return 1.0F - MathHelper.clamp(dissolve / 20.0F, 0.0F, 1.0F) * 0.85F;
    }

    /** 0..1 shatter amount from the server's impact burst. */
    public static float explodeFor(PlayerPixels pixels) {
        int burst = pixels.getBurstTicks();
        if (burst <= 0) {
            return 0.0F;
        }
        return Math.min(1.0F, burst / 16.0F) * Math.min(1.4F, pixels.getBurstStrength());
    }

    /** Root part of the posed body, for debugging tools. */
    public static ModelPart bodyRoot(PlayerEntityRenderState state) {
        return VoxelModelCache.posedRoot(state);
    }
}
