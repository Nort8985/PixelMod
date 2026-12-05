package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.command.RenderCommandQueue;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws a {@link VoxelModel} through the vanilla ordered render command queue.
 *
 * <p>Every draw group is bound to a {@link ModelPart}; the renderer walks the <em>posed</em> part
 * tree each frame (the shared vanilla model was just posed by {@code setAngles}) and applies each
 * part's live transform before emitting the group's cubes. That is what makes the swarm swing its
 * arms, turn its head and sneak exactly like the humanoid model, with no per-frame rebuild.</p>
 *
 * <p>Hidden faces are culled through a per-group sorted index (binary search), so a body of ~2k
 * voxels emits roughly a quarter of the naive vertex count.</p>
 */
public final class VoxelRenderer {
    private static final int[] NX = {0, 0, 0, 0, -1, 1};
    private static final int[] NY = {1, -1, 0, 0, 0, 0};
    private static final int[] NZ = {0, 0, -1, 1, 0, 0};

    private VoxelRenderer() {
    }

    /**
     * Submits one voxel body.
     *
     * @param queue     ordered render command queue
     * @param matrices  model matrix at the entity origin
     * @param model     voxel body
     * @param root      posed model root (its children carry the animation)
     * @param scale     uniform world scale
     * @param alpha     0..1 dissolve alpha
     * @param explode   0..1 shatter amount
     * @param light     packed light
     * @param overlay   packed overlay
     * @param tint      vanilla mix colour ({@code -1} when untinted); drives the red hurt flash
     */
    public static void submit(RenderCommandQueue queue, MatrixStack matrices, VoxelModel model,
                              PartMatrices posed, float scale, float alpha, float explode,
                              int light, int overlay, int tint) {
        if (model.isEmpty() || alpha <= 0.002F || posed.isEmpty()) {
            return;
        }

        for (int pass = 0; pass < model.passes().size(); pass++) {
            VoxelModel.Pass layer = model.passes().get(pass);
            List<VoxelModel.Group> groups = groupsFor(model, pass);
            if (groups.isEmpty()) {
                continue;
            }
            int passIndex = pass;
            queue.submitCustom(matrices, layer.layer(), (entry, buffer) ->
                    emit(entry, buffer, groups, posed, passIndex, scale, alpha, explode, light, overlay, tint));
            if (layer.glint()) {
                queue.submitCustom(matrices, net.minecraft.client.render.RenderLayers.armorEntityGlint(),
                        (entry, buffer) -> emit(entry, buffer, groups, posed, passIndex,
                                scale, alpha * 0.7F, explode, light, overlay, tint));
            }
        }
    }

    private static List<VoxelModel.Group> groupsFor(VoxelModel model, int pass) {
        List<VoxelModel.Group> out = new ArrayList<>();
        for (VoxelModel.Group group : model.groups()) {
            if (group.pass() == pass) {
                out.add(group);
            }
        }
        return out;
    }

    /**
     * Maps every model part of every animated model of a player (the skin body and the four armor
     * models) to the matrix that places its local voxel space in world space.
     */
    public static final class PartMatrices {
        private final java.util.Map<ModelPart, Matrix4f> matrices = new java.util.IdentityHashMap<>();

        public boolean isEmpty() {
            return matrices.isEmpty();
        }

        Matrix4f get(ModelPart part) {
            return matrices.get(part);
        }

        /** Records the live matrix of {@code root} and all of its visible descendants. */
        public void collect(ModelPart root, MatrixStack stack) {
            if (root == null) {
                return;
            }
            collectMatrices(root, stack, this);
        }

        private static void collectMatrices(ModelPart part, MatrixStack stack, PartMatrices out) {
            if (!part.visible) {
                return;
            }
            stack.push();
            part.applyTransform(stack);
            out.matrices.put(part, new Matrix4f(stack.peek().getPositionMatrix()));
            for (ModelPart child : part.children.values()) {
                collectMatrices(child, stack, out);
            }
            stack.pop();
        }
    }

    private static void emit(MatrixStack.Entry entry, VertexConsumer buffer, List<VoxelModel.Group> groups,
                             PartMatrices posed, int pass, float scale, float alpha, float explode,
                             int light, int overlay, int tint) {
        Matrix4f base = new Matrix4f(entry.getPositionMatrix());
        Matrix4f position = new Matrix4f();
        Vector3f tmp = new Vector3f();
        int alphaByte = Math.max(0, Math.min(255, (int) (alpha * 255.0F)));

        for (VoxelModel.Group group : groups) {
            Matrix4f partMatrix = posed.get(group.part());
            if (partMatrix == null) {
                continue;
            }
            position.set(base).mul(partMatrix).scale(scale, scale, scale);
            for (VoxelSample voxel : group.voxels()) {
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
                int color = withAlpha(multiply(voxel.color(), tint), alphaByte);
                long key = VoxelModelBuilder.key(voxel.x(), voxel.y(), voxel.z());
                for (int face = 0; face < 6; face++) {
                    if (group.occupied(VoxelModelBuilder.offsetKey(key, NX[face], NY[face], NZ[face]))) {
                        continue;
                    }
                    emitFace(buffer, position, tmp, cx, cy, cz, h, NX[face], NY[face], NZ[face],
                            voxel.u0(), voxel.v0(), voxel.u1(), voxel.v1(), color, light, overlay);
                }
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

    /** Applies vanilla's mix colour (hurt flash, translucency) to a voxel colour. */
    private static int multiply(int color, int tint) {
        if (tint == -1 || tint == 0xFFFFFFFF) {
            return color;
        }
        int a = (color >>> 24) & 0xFF;
        int r = ((color >>> 16) & 0xFF) * ((tint >>> 16) & 0xFF) / 255;
        int g = ((color >>> 8) & 0xFF) * ((tint >>> 8) & 0xFF) / 255;
        int b = (color & 0xFF) * (tint & 0xFF) / 255;
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int withAlpha(int color, int alphaByte) {
        int a = (color >>> 24) & 0xFF;
        if (a == 0) {
            a = 255;
        }
        a = a * alphaByte / 255;
        return (a << 24) | (color & 0xFFFFFF);
    }

    /** Render layer of a voxel pass (helper for other form renderers). */
    public static RenderLayer layerOf(VoxelModel model, int pass) {
        return pass >= 0 && pass < model.passes().size() ? model.passes().get(pass).layer() : null;
    }
}
