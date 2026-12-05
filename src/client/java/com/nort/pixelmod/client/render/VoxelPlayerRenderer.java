package com.nort.pixelmod.client.render;

import com.nort.pixelmod.client.render.voxel.VoxelModel;
import com.nort.pixelmod.client.render.voxel.VoxelModelCache;
import com.nort.pixelmod.client.render.voxel.VoxelRenderer;
import com.nort.pixelmod.core.FormData;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.command.RenderCommandQueue;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;

/**
 * Turns the replicated form state into voxel geometry.
 *
 * <p>The entry point is {@code submitModelPart} — the exact call vanilla makes to draw the player
 * model. At that point the matrix stack already contains every transform vanilla applies
 * (entity offset, body yaw, death/riptide/sneak pose, base scale), so replacing the model there
 * guarantees the voxel body occupies precisely the same volume as the vanilla player, including
 * crouching and swimming poses. Nothing about the transform chain is duplicated here.</p>
 */
public final class VoxelPlayerRenderer {

    private VoxelPlayerRenderer() {
    }

    /**
     * Called when vanilla is about to draw a player model part while the player is transformed.
     *
     * @return true when the vanilla part was replaced by voxels and must not be drawn
     */
    public static boolean replacePart(RenderCommandQueue queue, ModelPart part, MatrixStack matrices,
                                      int light, int overlay) {
        PlayerEntityRenderState state = VoxelRenderContext.current();
        if (state == null) {
            return false;
        }
        PlayerPixels pixels = PixelAttachments.clientPixels(state.id);
        if (pixels == null || pixels.getFormType() == PixelForm.HUMAN) {
            return false;
        }
        VoxelModel model = VoxelModelCache.get(state);
        if (model == null) {
            return false;
        }
        if (!(queue instanceof OrderedRenderCommandQueue ordered)) {
            return false;
        }
        PixelForm form = pixels.getFormType();
        // The first submitted part carries the fully transformed matrix stack; emit the whole
        // voxel body from there and suppress every other part of the same render pass.
        if (!VoxelRenderContext.claimEmission()) {
            return true;
        }
        ModelPart posed = VoxelModelCache.posedRoot(state, VoxelModelCache.isSlim(state.id));
        VoxelRenderer.submit(ordered, matrices, model, posed,
                scaleFor(form), alphaFor(pixels, form), explodeFor(pixels, form), light, overlay);
        // Vanilla must not draw the humanoid model on top of the voxels.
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
    public static float alphaFor(PlayerPixels pixels, PixelForm form) {
        int dissolve = pixels.getDissolveTicks();
        if (dissolve <= 0) {
            return 1.0F;
        }
        float progress = MathHelper.clamp(dissolve / 20.0F, 0.0F, 1.0F);
        return 1.0F - progress * 0.85F;
    }

    /** 0..1 shatter amount from the server's impact burst. */
    public static float explodeFor(PlayerPixels pixels, PixelForm form) {
        int burst = pixels.getBurstTicks();
        if (burst <= 0) {
            return 0.0F;
        }
        return Math.min(1.0F, burst / 16.0F) * Math.min(1.4F, pixels.getBurstStrength());
    }

    /** Form data copy for debug overlays. */
    public static FormData dataOf(int entityId) {
        PlayerPixels pixels = PixelAttachments.clientPixels(entityId);
        return pixels == null ? FormData.human() : pixels.getForm();
    }
}
