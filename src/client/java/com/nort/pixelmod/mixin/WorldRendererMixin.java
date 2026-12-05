package com.nort.pixelmod.mixin;

import com.nort.pixelmod.client.render.VoxelPlayerRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.ObjectAllocator;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Marks the start of a frame's entity submissions.
 *
 * <p>The voxel renderer emits one body per player per frame and suppresses that player's later
 * armour and trim submissions, so its bookkeeping is cleared here — the single method every frame
 * goes through.</p>
 */
@Mixin(WorldRenderer.class)
public abstract class WorldRendererMixin {

    @Inject(
            method = "render(Lnet/minecraft/client/util/ObjectAllocator;Lnet/minecraft/client/render/RenderTickCounter;ZLnet/minecraft/client/render/Camera;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V",
            at = @At("HEAD"))
    private void pixelmod$beginFrame(ObjectAllocator allocator, RenderTickCounter tickCounter,
                                     boolean renderBlockOutline, Camera camera,
                                     Matrix4f positionMatrix, Matrix4f basicProjectionMatrix,
                                     Matrix4f projectionMatrix,
                                     com.mojang.blaze3d.buffers.GpuBufferSlice fogBuffer,
                                     Vector4f fogColor, boolean renderSky, CallbackInfo ci) {
        VoxelPlayerRenderer.beginFrame();
    }
}
