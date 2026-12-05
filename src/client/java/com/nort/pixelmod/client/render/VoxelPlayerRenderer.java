package com.nort.pixelmod.client.render;

import com.nort.pixelmod.client.render.voxel.VoxelModel;
import com.nort.pixelmod.client.render.voxel.VoxelModelCache;
import com.nort.pixelmod.client.render.voxel.VoxelRenderer;
import com.nort.pixelmod.core.FormData;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.core.PlayerPixels;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.render.state.CameraRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

/**
 * Turns the replicated form state into voxel geometry.
 *
 * <p>Called from {@code PlayerRendererVoxelFeatureMixin} for every player whose form is not
 * {@link PixelForm#HUMAN}. All animation parameters come from the server-synced state
 * (dissolve ticks, burst strength, crawl normal) plus the vanilla render state (limb swing,
 * body yaw), so every client sees the same thing.</p>
 */
public final class VoxelPlayerRenderer {

    private VoxelPlayerRenderer() {
    }

    public static void render(PlayerEntityRenderState state, MatrixStack matrices,
                              OrderedRenderCommandQueue queue, CameraRenderState cameraState) {
        PlayerPixels pixels = PixelAttachments.clientPixels(state.id);
        if (pixels == null) {
            return;
        }
        PixelForm form = pixels.getFormType();
        if (form == PixelForm.HUMAN) {
            return;
        }
        if (state.invisible) {
            return;
        }
        boolean slim = VoxelModelCache.isSlim(state.id);
        VoxelModel model = VoxelModelCache.get(state);
        if (model == null) {
            return;
        }
        // Pose the shared vanilla model from the render state, then let each voxel group follow
        // its own model part — limb swing, head turn and sneaking come straight from vanilla.
        var posed = VoxelModelCache.posedRoot(state, slim);
        // Vanilla player models are drawn with the same three transforms the entity renderer uses.
        matrices.push();
        matrices.scale(-1.0F, -1.0F, 1.0F);
        matrices.translate(0.0F, -1.501F, 0.0F);
        // The body part rotations are baked into the voxels by the model build; only the
        // world-space orientation belongs here.
        float scale = scaleFor(form);
        float alpha = alphaFor(pixels, form);
        float explode = explodeFor(pixels, form);
        int light = state.light;
        int overlay = net.minecraft.client.render.OverlayTexture.packUv(
                net.minecraft.client.render.OverlayTexture.getU(0.0F),
                net.minecraft.client.render.OverlayTexture.getV(state.hurt));
        VoxelRenderer.submit(queue, matrices, model, posed, scale, alpha, explode, light, overlay);
        matrices.pop();
    }

    /** World scale of the form (cube form shrinks the whole body). */
    public static float scaleFor(PixelForm form) {
        return switch (form) {
            case CUBE -> 0.42F;
            case SLIME -> 0.9F;
            default -> 1.0F;
        };
    }

    /** 0..1 opacity, driven by the server's dissolve timer. */
    public static float alphaFor(PlayerPixels pixels, PixelForm form) {
        int dissolve = pixels.getDissolveTicks();
        if (dissolve <= 0) {
            return 1.0F;
        }
        float progress = MathHelper.clamp(dissolve / 20.0F, 0.0F, 1.0F);
        // Re-forming: fade in from 0 to 1 as the timer runs down.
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

    /** Form data copy for debugging overlays. */
    public static FormData dataOf(int entityId) {
        PlayerPixels pixels = PixelAttachments.clientPixels(entityId);
        return pixels == null ? FormData.human() : pixels.getForm();
    }

    /** Re-applies the crawl rotation of the slime form (used by the wall-crawl renderer). */
    public static void applyCrawlRotation(MatrixStack matrices, PlayerPixels pixels) {
        int side = pixels.getWallNormalSide();
        if (side < 0 || side > 5) {
            return;
        }
        switch (side) {
            case 1 -> matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(180.0F));
            case 2 -> matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-90.0F));
            case 3 -> matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0F));
            case 4 -> matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(90.0F));
            case 5 -> matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-90.0F));
            default -> {
            }
        }
    }
}
