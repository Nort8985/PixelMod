package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Converts vanilla {@link ModelPart} trees into voxel geometry.
 *
 * <p>Each cuboid is voxelised in the <em>local space of its own {@link ModelPart}</em>, so the
 * resulting voxels inherit the part's animation at draw time. One texture texel becomes one voxel,
 * but the quad is subdivided only as finely as its model-unit size, keeping the body near 1–2k
 * voxels while still reproducing every texel of the source texture.</p>
 */
public final class VoxelModelBuilder {

    private VoxelModelBuilder() {
    }

    /** Reads the CPU-side image of an already-uploaded texture, or null when unavailable. */
    public static NativeImage readTexture(Identifier id) {
        if (id == null) {
            return null;
        }
        AbstractTexture texture;
        try {
            texture = MinecraftClient.getInstance().getTextureManager().getTexture(id);
        } catch (Throwable t) {
            // A missing texture is recoverable (it may load a moment later), but it must be
            // visible in the log: silently returning null here hid the whole renderer.
            com.nort.pixelmod.PixelMod.LOGGER.warn("[PixelMod] texture {} unavailable: {}", id, t.toString());
            return null;
        }
        if (!(texture instanceof NativeImageBackedTexture backed)) {
            com.nort.pixelmod.PixelMod.LOGGER.warn("[PixelMod] texture {} is {} not a NativeImageBackedTexture, cannot voxelise",
                    id, texture == null ? "null" : texture.getClass().getName());
            return null;
        }
        NativeImage image = backed.getImage();
        if (image == null) {
            com.nort.pixelmod.PixelMod.LOGGER.warn("[PixelMod] texture {} has no CPU image (released?)", id);
        }
        return image;
    }

    /**
     * Collects one pass for a whole part tree.
     *
     * @param root   model root; every part's voxels are tagged with that part so they follow its pose
     * @param pass   pass index this pass belongs to
     * @param source texture/atlas description and tint
     * @param budget maximum voxels for this pass
     * @param out    receives one group per part that produced voxels
     * @return voxels appended
     */
    public static int collectPartPass(ModelPart root, int pass, VoxelModel.Family family,
                                      TextureSource source, int budget,
                                      List<VoxelModel.Group> out) {
        int[] made = {0};
        MatrixStack matrices = new MatrixStack();
        // forEachCuboid gives us the matrix entry but not the owning part, so walk manually.
        walk(root, matrices, (part, entry, cuboid) -> {
            if (made[0] >= budget) {
                return;
            }
            List<VoxelSample> voxels = new ArrayList<>();
            appendCuboid(cuboid, source, pass, budget - made[0], voxels);
            if (voxels.isEmpty()) {
                return;
            }
            made[0] += voxels.size();
            out.add(new VoxelModel.Group(part, pass, family, List.copyOf(voxels), cullIndex(voxels)));
        });
        return made[0];
    }

    /** Walks the visible part tree with the vanilla transform order, reporting each cuboid. */
    private static void walk(ModelPart part, MatrixStack matrices, CuboidVisitor visitor) {
        if (!part.visible) {
            return;
        }
        if (part.cuboids.isEmpty() && part.children.isEmpty()) {
            return;
        }
        matrices.push();
        part.applyTransform(matrices);
        MatrixStack.Entry entry = matrices.peek();
        if (!part.hidden) {
            for (ModelPart.Cuboid cuboid : part.cuboids) {
                visitor.accept(part, entry, cuboid);
            }
        }
        for (ModelPart child : part.children.values()) {
            walk(child, matrices, visitor);
        }
        matrices.pop();
    }

    @FunctionalInterface
    private interface CuboidVisitor {
        void accept(ModelPart part, MatrixStack.Entry entry, ModelPart.Cuboid cuboid);
    }

    /** Texture description for one pass: pixels, atlas offset and tint. */
    public record TextureSource(NativeImage image, int spriteW, int spriteH,
                                int atlasU, int atlasV, int atlasW, int atlasH, int tint) {

        public static TextureSource of(NativeImage image, int tint) {
            int w = image == null ? 64 : image.getWidth();
            int h = image == null ? 64 : image.getHeight();
            return new TextureSource(image, w, h, 0, 0, w, h, tint);
        }

        public static TextureSource ofSprite(Sprite sprite, NativeImage atlas, int tint) {
            int spriteW = sprite.getContents().getWidth();
            int spriteH = sprite.getContents().getHeight();
            int atlasW = atlas == null ? spriteW : atlas.getWidth();
            int atlasH = atlas == null ? spriteH : atlas.getHeight();
            return new TextureSource(atlas, spriteW, spriteH,
                    Math.round(sprite.getMinU() * atlasW), Math.round(sprite.getMinV() * atlasH),
                    atlasW, atlasH, tint);
        }
    }

    /**
     * Voxelises one cuboid.
     *
     * <p>The cuboid is voxelised in <em>model space</em> (1/16 units, the space the vertices are
     * expressed in), which is the same space the owning part's local space uses once the part
     * transform is applied at draw time.</p>
     */
    private static void appendCuboid(ModelPart.Cuboid cuboid, TextureSource source, int pass,
                                     int budget, List<VoxelSample> out) {
        float unit = 1.0F / 16.0F;
        for (ModelPart.Quad quad : cuboid.sides) {
            if (out.size() >= budget) {
                return;
            }
            ModelPart.Vertex[] v = quad.vertices();
            float minU = Math.min(Math.min(v[0].u(), v[1].u()), Math.min(v[2].u(), v[3].u()));
            float maxU = Math.max(Math.max(v[0].u(), v[1].u()), Math.max(v[2].u(), v[3].u()));
            float minV = Math.min(Math.min(v[0].v(), v[1].v()), Math.min(v[2].v(), v[3].v()));
            float maxV = Math.max(Math.max(v[0].v(), v[1].v()), Math.max(v[2].v(), v[3].v()));
            int stepsU = clamp(Math.round((maxU - minU) * source.spriteW()), 1, 16);
            int stepsV = clamp(Math.round((maxV - minV) * source.spriteH()), 1, 16);
            for (int sy = 0; sy < stepsV; sy++) {
                for (int sx = 0; sx < stepsU; sx++) {
                    if (out.size() >= budget) {
                        return;
                    }
                    float fu = (sx + 0.5F) / stepsU;
                    float fv = (sy + 0.5F) / stepsV;
                    float px = bilinear(v[0].x(), v[1].x(), v[2].x(), v[3].x(), fu, fv) * unit;
                    float py = bilinear(v[0].y(), v[1].y(), v[2].y(), v[3].y(), fu, fv) * unit;
                    float pz = bilinear(v[0].z(), v[1].z(), v[2].z(), v[3].z(), fu, fv) * unit;
                    float tu = bilinear(v[0].u(), v[1].u(), v[2].u(), v[3].u(), fu, fv);
                    float tv = bilinear(v[0].v(), v[1].v(), v[2].v(), v[3].v(), fu, fv);
                    int tx = clamp(Math.round(tu * source.spriteW() - 0.5F), 0, source.spriteW() - 1);
                    int ty = clamp(Math.round(tv * source.spriteH() - 0.5F), 0, source.spriteH() - 1);
                    int color = samplePixel(source.image(), source.atlasW(), source.atlasH(),
                            source.atlasU() + tx, source.atlasV() + ty, source.tint());
                    if ((color >>> 24) < 8) {
                        continue;
                    }
                    float size = unit;
                    out.add(new VoxelSample(px, py, pz, size,
                            (source.atlasU() + tx) / (float) source.atlasW(),
                            (source.atlasV() + ty) / (float) source.atlasH(),
                            (source.atlasU() + tx + 1) / (float) source.atlasW(),
                            (source.atlasV() + ty + 1) / (float) source.atlasH(),
                            color, pass, out.size()));
                }
            }
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float bilinear(float a, float b, float c, float d, float fx, float fy) {
        float top = a + (b - a) * fx;
        float bottom = d + (c - d) * fx;
        return top + (bottom - top) * fy;
    }

    public static int samplePixel(NativeImage image, int width, int height, int x, int y, int tint) {
        if (image == null) {
            return tint == 0 ? 0xFFFFFFFF : tint;
        }
        int cx = clamp(x, 0, width - 1);
        int cy = clamp(y, 0, height - 1);
        int color = image.getColorArgb(cx, cy);
        if (tint != 0 && tint != 0xFFFFFFFF) {
            color = multiply(color, tint);
        }
        return color;
    }

    public static int multiply(int argb, int tint) {
        int a = ((argb >>> 24) & 0xFF) * ((tint >>> 24) & 0xFF) / 255;
        int r = ((argb >> 16) & 0xFF) * ((tint >> 16) & 0xFF) / 255;
        int g = ((argb >> 8) & 0xFF) * ((tint >> 8) & 0xFF) / 255;
        int b = (argb & 0xFF) * (tint & 0xFF) / 255;
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** Bounding box of a whole body: {minX, minY, minZ, maxX, maxY, maxZ} in part-local space. */
    public static float[] bounds(List<VoxelModel.Group> groups) {
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        boolean any = false;
        for (VoxelModel.Group group : groups) {
            for (VoxelSample v : group.voxels()) {
                float h = v.size() * 0.5F;
                minX = Math.min(minX, v.x() - h);
                minY = Math.min(minY, v.y() - h);
                minZ = Math.min(minZ, v.z() - h);
                maxX = Math.max(maxX, v.x() + h);
                maxY = Math.max(maxY, v.y() + h);
                maxZ = Math.max(maxZ, v.z() + h);
                any = true;
            }
        }
        return any ? new float[]{minX, minY, minZ, maxX, maxY, maxZ} : new float[]{0, 0, 0, 0, 0, 0};
    }

    /** Sorted quantised keys of a group, used for O(log n) face culling. */
    public static long[] cullIndex(List<VoxelSample> voxels) {
        long[] keys = new long[voxels.size()];
        for (int i = 0; i < voxels.size(); i++) {
            VoxelSample v = voxels.get(i);
            keys[i] = key(v.x(), v.y(), v.z());
        }
        Arrays.sort(keys);
        return keys;
    }

    /** Quantised position key of a voxel centre (1/64 block grid). */
    public static long key(float x, float y, float z) {
        long ix = Math.round(x * 64.0F) + 4096L;
        long iy = Math.round(y * 64.0F) + 4096L;
        long iz = Math.round(z * 64.0F) + 4096L;
        return (ix & 0x1FFF) | ((iy & 0x1FFF) << 13) | ((iz & 0x1FFF) << 26);
    }

    /** Key of a neighbouring grid cell. */
    public static long offsetKey(long key, int dx, int dy, int dz) {
        long ix = (key & 0x1FFF) + dx;
        long iy = ((key >> 13) & 0x1FFF) + dy;
        long iz = ((key >> 26) & 0x1FFF) + dz;
        return (ix & 0x1FFF) | ((iy & 0x1FFF) << 13) | ((iz & 0x1FFF) << 26);
    }
}
