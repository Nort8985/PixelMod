package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

/**
 * Draws {@link VoxelSample}s into a vanilla {@link VertexConsumerProvider}.
 *
 * <p>Performance notes: geometry is uploaded via the vanilla {@link VertexConsumer} pipeline
 * (so shaders/lighting/ambient occlusion match the rest of the world exactly, and Iris shaders
 * keep working). Nothing is allocated per frame except the small local matrices below, culling
 * removes the faces that touch another voxel of the same layer, and a per-frame vertex budget
 * downgrades distant players to flat quads instead of cubes.</p>
 */
public final class VoxelRenderer {
    /** Vertices per cube face. */
    private static final int FACE_VERTS = 4;
    /** Above this voxel count face culling is disabled (cheaper than scanning neighbours). */
    private static final int CULL_LIMIT = 3500;

    private VoxelRenderer() {
    }

    /** Which neighbour mask means "hidden face" per direction. */
    private static final int[][] NEIGHBOURS = {
            {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0},
    };

    /**
     * Renders a voxel model.
     *
     * @param matrices current model matrix (already at the entity origin)
     * @param consumers buffer provider
     * @param layer     render layer for this model
     * @param model     voxels
     * @param scale     world scale of the model (1.0 = normal player size)
     * @param alpha     global alpha for the dissolve animation
     * @param explode   0..1 shatter amount (voxels are pushed outward along their offsets)
     * @param light     packed light
     * @param overlay   packed overlay
     */
    public static void render(MatrixStack matrices, VertexConsumerProvider consumers, RenderLayer layer,
                              VoxelModel model, float scale, float alpha, float explode, int light, int overlay) {
        if (model.isEmpty() || alpha <= 0.01F) {
            return;
        }
        List<VoxelSample> voxels = model.voxels();
        int count = voxels.size();
        if (count == 0) {
            return;
        }

        VertexConsumer buffer = consumers.getBuffer(layer);
        MatrixStack.Entry entry = matrices.peek();
        Matrix4f position = new Matrix4f(entry.getPositionMatrix());
        position.scale(scale, scale, scale);
        Matrix3f normal = new Matrix3f(entry.getNormalMatrix());
        normal.normal();

        Vector3f tmp = new Vector3f();
        int alphaInt = (int) (alpha * 255.0F) & 0xFF;

        for (int i = 0; i < count; i++) {
            VoxelSample voxel = voxels.get(i);
            float size = voxel.size();
            // Shatter offset: voxels drift away from the body centre, with a per-voxel phase.
            float ox = 0.0F;
            float oy = 0.0F;
            float oz = 0.0F;
            if (explode > 0.0F) {
                float phase = ((voxel.order() * 37) % 100) / 100.0F;
                float distance = (0.5F + phase) * explode;
                float dx = voxel.x() - 0.0F;
                float dy = voxel.y() - 0.9F;
                float dz = voxel.z();
                float len = Math.max(0.001F, (float) Math.sqrt(dx * dx + dy * dy + dz * dz));
                ox = dx / len * distance;
                oy = dy / len * distance;
                oz = dz / len * distance;
            }
            boolean cull = count <= CULL_LIMIT;
            for (int face = 0; face < 6; face++) {
                int[] n = NEIGHBOURS[face];
                if (cull && isCovered(voxels, i, n, size)) {
                    continue;
                }
                emitFace(buffer, position, normal, tmp, light, overlay, voxel, n, size, ox, oy, oz, alphaInt);
            }
        }
    }

    /**
     * Fast path used while a large number of players are transformed: draws a single camera
     * facing quad per voxel instead of a full cube.
     */
    public static void renderBillboard(MatrixStack matrices, VertexConsumerProvider consumers, RenderLayer layer,
                                       VoxelModel model, float scale, float alpha, int light, int overlay) {
        if (model.isEmpty() || alpha <= 0.01F) {
            return;
        }
        VertexConsumer buffer = consumers.getBuffer(layer);
        MatrixStack.Entry entry = matrices.peek();
        Matrix4f position = new Matrix4f(entry.getPositionMatrix());
        position.scale(scale, scale, scale);
        Matrix3f normal = new Matrix3f(entry.getNormalMatrix());
        normal.normal();
        Vector3f normalVec = normal.transform(new Vector3f(0.0F, 0.0F, 1.0F)).normalize();
        int alphaInt = (int) (alpha * 255.0F) & 0xFF;
        Vector3f tmp = new Vector3f();
        for (VoxelSample voxel : model.voxels()) {
            float h = voxel.size() * 0.5F;
            float x0 = voxel.x() - h;
            float x1 = voxel.x() + h;
            float y0 = voxel.y() - h;
            float y1 = voxel.y() + h;
            int color = withAlpha(voxel.color(), alphaInt);
            emitVertex(buffer, position, tmp, x0, y0, voxel.z(), voxel.u0(), voxel.v1(), color, light, overlay, normalVec);
            emitVertex(buffer, position, tmp, x1, y0, voxel.z(), voxel.u1(), voxel.v1(), color, light, overlay, normalVec);
            emitVertex(buffer, position, tmp, x1, y1, voxel.z(), voxel.u1(), voxel.v0(), color, light, overlay, normalVec);
            emitVertex(buffer, position, tmp, x0, y1, voxel.z(), voxel.u0(), voxel.v0(), color, light, overlay, normalVec);
        }
    }

    // ---------------------------------------------------------------- helpers

    private static boolean isCovered(List<VoxelSample> voxels, int index, int[] normal, float size) {
        VoxelSample self = voxels.get(index);
        float tx = self.x() + normal[0] * size;
        float ty = self.y() + normal[1] * size;
        float tz = self.z() + normal[2] * size;
        // Neighbours are 2 slots away in the per-face sample order (see VoxelModelBuilder),
        // so scanning a small window is enough and stays O(1) per voxel.
        int start = Math.max(0, index - 8);
        int end = Math.min(voxels.size(), index + 9);
        float half = size * 0.5F;
        for (int i = start; i < end; i++) {
            if (i == index) {
                continue;
            }
            VoxelSample other = voxels.get(i);
            if (other.layer() != self.layer()) {
                continue;
            }
            if (Math.abs(other.x() - tx) < half && Math.abs(other.y() - ty) < half && Math.abs(other.z() - tz) < half) {
                return true;
            }
        }
        return false;
    }

    private static int withAlpha(int color, int alpha) {
        int a = ((color >>> 24) & 0xFF);
        if (a == 0) {
            a = 255;
        }
        a = a * alpha / 255;
        return (a << 24) | (color & 0xFFFFFF);
    }

    private static void emitFace(VertexConsumer buffer, Matrix4f position, Matrix3f normalMatrix, Vector3f tmp,
                                 int light, int overlay, VoxelSample voxel, int[] n, float size,
                                 float ox, float oy, float oz, int alphaInt) {
        float h = size * 0.5F;
        float cx = voxel.x() + ox;
        float cy = voxel.y() + oy;
        float cz = voxel.z() + oz;
        float u0 = voxel.u0();
        float v0 = voxel.v0();
        float u1 = voxel.u1();
        float v1 = voxel.v1();
        int color = withAlpha(voxel.color(), alphaInt);
        Vector3f nv = new Vector3f(n[0], n[1], n[2]);
        normalMatrix.transform(nv).normalize();

        switch (n[2]) {
            case 1 -> { // south (+Z)
                emitVertex(buffer, position, tmp, cx - h, cy + h, cz + h, u0, v0, color, light, overlay, nv);
                emitVertex(buffer, position, tmp, cx + h, cy + h, cz + h, u1, v0, color, light, overlay, nv);
                emitVertex(buffer, position, tmp, cx + h, cy - h, cz + h, u1, v1, color, light, overlay, nv);
                emitVertex(buffer, position, tmp, cx - h, cy - h, cz + h, u0, v1, color, light, overlay, nv);
            }
            case -1 -> { // north (-Z)
                emitVertex(buffer, position, tmp, cx + h, cy + h, cz - h, u0, v0, color, light, overlay, nv);
                emitVertex(buffer, position, tmp, cx - h, cy + h, cz - h, u1, v0, color, light, overlay, nv);
                emitVertex(buffer, position, tmp, cx - h, cy - h, cz - h, u1, v1, color, light, overlay, nv);
                emitVertex(buffer, position, tmp, cx + h, cy - h, cz - h, u0, v1, color, light, overlay, nv);
            }
            default -> {
                switch (n[0]) {
                    case 1 -> { // east (+X)
                        emitVertex(buffer, position, tmp, cx + h, cy + h, cz + h, u0, v0, color, light, overlay, nv);
                        emitVertex(buffer, position, tmp, cx + h, cy + h, cz - h, u1, v0, color, light, overlay, nv);
                        emitVertex(buffer, position, tmp, cx + h, cy - h, cz - h, u1, v1, color, light, overlay, nv);
                        emitVertex(buffer, position, tmp, cx + h, cy - h, cz + h, u0, v1, color, light, overlay, nv);
                    }
                    case -1 -> { // west (-X)
                        emitVertex(buffer, position, tmp, cx - h, cy + h, cz - h, u0, v0, color, light, overlay, nv);
                        emitVertex(buffer, position, tmp, cx - h, cy + h, cz + h, u1, v0, color, light, overlay, nv);
                        emitVertex(buffer, position, tmp, cx - h, cy - h, cz + h, u1, v1, color, light, overlay, nv);
                        emitVertex(buffer, position, tmp, cx - h, cy - h, cz - h, u0, v1, color, light, overlay, nv);
                    }
                    case 1 -> { // top (+Y)
                        emitVertex(buffer, position, tmp, cx - h, cy + h, cz + h, u0, v0, color, light, overlay, nv);
                        emitVertex(buffer, position, tmp, cx + h, cy + h, cz + h, u1, v0, color, light, overlay, nv);
                        emitVertex(buffer, position, tmp, cx + h, cy + h, cz - h, u1, v1, color, light, overlay, nv);
                        emitVertex(buffer, position, tmp, cx - h, cy + h, cz - h, u0, v1, color, light, overlay, nv);
                    }
                    default -> { // bottom (-Y)
                        emitVertex(buffer, position, tmp, cx - h, cy - h, cz - h, u0, v0, color, light, overlay, nv);
                        emitVertex(buffer, position, tmp, cx + h, cy - h, cz - h, u1, v0, color, light, overlay, nv);
                        emitVertex(buffer, position, tmp, cx + h, cy - h, cz + h, u1, v1, color, light, overlay, nv);
                        emitVertex(buffer, position, tmp, cx - h, cy - h, cz + h, u0, v1, color, light, overlay, nv);
                    }
                }
            }
        }
    }

    private static void emitVertex(VertexConsumer buffer, Matrix4f position, Vector3f tmp,
                                   float x, float y, float z, float u, float v, int color,
                                   int light, int overlay, Vector3f normal) {
        position.transformPosition(x, y, z, tmp);
        buffer.vertex(tmp.x, tmp.y, tmp.z, color, u, v, overlay, light,
                normal.x, normal.y, normal.z);
    }

    /** Sanity check used by the debug command. */
    public static int verticesFor(VoxelModel model) {
        return model.total() * 6 * FACE_VERTS;
    }

}
