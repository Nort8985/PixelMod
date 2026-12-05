package com.nort.pixelmod.mixin;

import com.nort.pixelmod.client.render.VoxelPlayerRenderer;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.command.ModelCommandRenderer;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.command.RenderCommandQueue;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces a transformed player's model parts with voxel geometry.
 *
 * <p>{@code submitModelPart} is the single call vanilla uses to draw model parts; injecting at its
 * head and cancelling means the voxels are drawn with the exact matrix stack, light, overlay and
 * tint vanilla computed — no transform logic is reimplemented by the mod.</p>
 */
@Mixin(RenderCommandQueue.class)
public abstract class RenderCommandQueueMixin {

    @Inject(method = "submitModelPart", at = @At("HEAD"), cancellable = true)
    private void pixelmod$submitVoxelPart(ModelPart part, MatrixStack matrices, RenderLayer renderLayer,
                                         int light, int overlay, Sprite sprite, boolean sheeted,
                                         boolean hasGlint, int tintedColor,
                                         ModelCommandRenderer.CrumblingOverlayCommand crumblingOverlay,
                                         int order, CallbackInfo ci) {
        if (VoxelPlayerRenderer.replacePart((RenderCommandQueue) (Object) this, part, matrices, light, overlay)) {
            ci.cancel();
        }
    }
}
