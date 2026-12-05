package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

/**
 * Draws {@link VoxelModel}s through the vanilla ordered render command queue.
 *
 * <p>Because everything is submitted with {@link OrderedRenderCommandQueue#submitCustom}, the
 * geometry runs through the exact same pipeline as vanilla entity models: the render layer selects
 * texture and shader, light/overlay are per-vertex, and Iris-style shader packs treat it as normal
 * entity geometry. No per-frame allocation happens beyond a handful of vectors.</p>
 *
 * <p>Face culling uses the model's sorted spatial index (binary search per face), so hidden faces
 * cost a few comparisons instead of a neighbour scan.</p>
 */
public final class VoxelRenderer {
    private static final int[] FACE_NX = {0, 0, 0, 0, -1, 1};
    private static final int[] FACE_NY = {1, -1, 0, 0, 0, 0};
    private static final int[] FACE_NZ = {0, 0, -1, 1, 0, 0};

    private VoxelRenderer() {
    }

    /**
     * Submits one voxel body.
     *
     * @param queue     ordered render command queue of the current entity pass
     * @param matrices  model matrix at the entity origin (feet centre)
     * @param model     voxel body
     * @param scale     uniform world scale
     * @param alpha     0..1 dissolve alpha
     * @param explode   0..1 shatter amount (0 = assembled)
     * @param light     packed light from the render state
     * @param overlay   packed overlay
     * @param drawGlint whether to add the enchantment glint pass
     */
    public static void submit(OrderedRenderCommandQueue queue, MatrixStack matrices, VoxelModel model,
                              float scale, float alpha, float explode, int light, int overlay, boolean drawGlint) {
        if (model.isEmpty() || alpha <= 0.002F) {
            return;
        }
        for (int pass = 0; pass < model.passes().size(); pass++) {
            VoxelModel.Pass layer = model.passes().get(pass);
            int passIndex = pass;
            queue.submitCustom(matrices, layer.layer(), (entry, buffer) ->
                    emitPass(entry, buffer, model, passIndex, scale, alpha, explode, light, overlay));
            if (layer.glint() && drawGlint) {
                queue.submitCustom(matrices, net.minecraft.client.render.RenderLayers.armorEntityGlint(),
                        (entry, buffer) -> emitPass(entry, buffer, model, passIndex,
                                scale, alpha * 0.75F, explode, light, overlay));
            }
        }
    }

    private static void emitPass(MatrixStack.Entry entry, VertexConsumer buffer, VoxelModel model, int pass,
                                 float scale, float alpha, float explode, int light, int overlay) {
        Matrix4f position = new Matrix4f(entry.getPositionMatrix());
        position.scale(scale, scale, scale);
        Vector3f tmp = new Vector3f();
        int alphaByte = Math.max(0, Math.min(255, (int) (alpha * 255.0F)));
        List<VoxelSample> voxels = model.voxels();

        for (VoxelSample voxel : voxels) {
            if (voxel.layer() != pass) {
                continue;
            }
            float size = voxel.size();
            float h = size * 0.5F;
            float cx = voxel.x();
            float cy = voxel.y();
            float cz = voxel.z();
            if (explode > 0.0F) {
                int phase = voxel.order() * 1103515245 + 12345;
                float dx = (phase & 0xFF) / 255.0F - 0.5F;
                float dy = ((phase >> 8) & 0xFF) / 255.0F - 0.5F + 0.3F;
                float dz = ((phase >> 16) & 0xFF) / 255.0F - 0.5F;
                float len = Math.max(0.001F, (float) Math.sqrt(dx * dx + dy * dy + dz * dz));
                float push = explode * (0.3F + ((phase >>> 24) & 0xFF) / 255.0F);
                cx += dx / len * push;
                cy += dy / len * push;
                cz += dz / len * push;
            }
            int color = withAlpha(voxel.color(), alphaByte);
            float u0 = voxel.u0();
            float u1 = voxel.u1();
            float v0 = voxel.v0();
            float v1 = voxel.v1();
            long key = VoxelModelBuilder.key(voxel.x(), voxel.y(), voxel.z());
            for (int face = 0; face < 6; face++) {
                // Skip faces hidden by the neighbouring cube of the same pass.
                long neighbour = VoxelModelBuilder.offsetKey(key, FACE_NX[face], FACE_NY[face], FACE_NZ[face]);
                if (model.occupied(pass, neighbour)) {
                    continue;
                }
                emitFace(buffer, position, tmp, cx, cy, cz, h,
                        FACE_NX[face], FACE_NY[face], FACE_NZ[face],
                        u0, v0, u1, v1, color, light, overlay);
            }
        }
    }

    private static void emitFace(VertexConsumer buffer, Matrix4f position, Vector3f tmp,
                                 float cx, float cy, float cz, float h, int nx, int ny, int nz,
                                 float u0, float v0, float u1, float v1, int color,
                                 int light, int overlay) {
        if (ny != 0) {
            float y = cy + ny * h;
            vertex(buffer, position, tmp, cx - h, y, cz + h, u0, v1, color, light, overlay, nx, ny, nz);
            vertex(buffer, position, tmp, cx + h, y, cz + h, u1, v1, color, light, overlay, nx, ny, nz);
            vertex(buffer, position, tmp, cx + h, y, cz - h, u1, v0, color, light, overlay, nx, ny, nz);
            vertex(buffer, position, tmp, cx - h, y, cz - h, u0, v0, color, light, overlay, nx, ny, nz);
        } else if (nz != 0) {
            float z = cz + nz * h;
            vertex(buffer, position, tmp, cx + h, cy + h, z, u0, v0, color, light, overlay, nx, ny, nz);
            vertex(buffer, position, tmp, cx - h, cy + h, z, u1, v0, color, light, overlay, nx, ny, nz);
            vertex(buffer, position, tmp, cx - h, cy - h, z, u1, v1, color, light, overlay, nx, ny, nz);
            vertex(buffer, position, tmp, cx + h, cy - h, z, u0, v1, color, light, overlay, nx, ny, nz);
        } else {
            float x = cx + nx * h;
            vertex(buffer, position, tmp, x, cy + h, cz - h, u0, v0, color, light, overlay, nx, ny, nz);
            vertex(buffer, position, tmp, x, cy + h, cz + h, u1, v0, color, light, overlay, nx, ny, nz);
            vertex(buffer, position, tmp, x, cy - h, cz + h, u1, v1, color, light, overlay, nx, ny, nz);
            vertex(buffer, position, tmp, x, cy - h, cz - h, u0, v1, color, light, overlay, nx, ny, nz);
        }
    }

    private static void vertex(VertexConsumer buffer, Matrix4f position, Vector3f tmp,
                               float x, float y, float z, float u, float v, int color,
                               int light, int overlay, float nx, float ny, float nz) {
        position.transformPosition(x, y, z, tmp);
        buffer.vertex(tmp.x, tmp.y, tmp.z, color, u, v, overlay, light, nx, ny, nz);
    }

    private static int withAlpha(int color, int alphaByte) {
        int a = (color >>> 24) & 0xFF;
        if (a == 0) {
            a = 255;
        }
        a = a * alphaByte / 255;
        return (a << 24) | (color & 0xFFFFFF);
    }

    /** Number of vertices a fully expanded model would emit (diagnostics). */
    public static int verticesFor(VoxelModel model) {
        return model.total() * 6 * 4;
    }
}
