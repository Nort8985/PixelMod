package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Converts vanilla {@link ModelPart} trees into {@link VoxelModel}s.
 *
 * <p>The builder reads the <em>real</em> cuboids of the model (so every skin, slim/wide variant,
 * armor model, trim cut-out and mob model works without a single hard-coded rectangle) and samples
 * the <em>real</em> texture texels, so custom skins, dyed leather and trim patterns come out
 * exactly as vanilla draws them.</p>
 *
 * <p>Resolution: a body part's quad is divided into one voxel per model unit (1/16 block), which
 * yields ~1200 voxels for a player skin — a good balance between "looks like a swarm of blocks"
 * and vertex count. Every voxel keeps the UV of the texel it sampled, so the texture is reproduced
 * without any atlas baking.</p>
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
        } catch (Throwable ignored) {
            return null;
        }
        return texture instanceof NativeImageBackedTexture backed ? backed.getImage() : null;
    }

    /**
     * Builds every pass of a body and packs it into a {@link VoxelModel}.
     *
     * @param passes passes whose geometry is collected; voxels are appended in pass order
     */
    public static VoxelModel build(List<PassSource> passes) {
        List<VoxelSample> voxels = new ArrayList<>();
        List<VoxelModel.Pass> layers = new ArrayList<>(passes.size());
        for (PassSource source : passes) {
            int index = layers.size();
            int made = source.collect(index, voxels);
            if (made == 0) {
                continue;
            }
            layers.add(new VoxelModel.Pass(source.layer, source.glint, source.texture));
        }
        if (voxels.isEmpty()) {
            return VoxelModel.EMPTY;
        }
        return new VoxelModel(List.copyOf(voxels), List.copyOf(layers), voxels.size(),
                bounds(voxels), buildCull(voxels, layers.size()));
    }

    /**
     * One pass to collect: a model root, the image to sample and the layer it is drawn with.
     *
     * @param root    model root (part transforms applied by {@code forEachCuboid})
     * @param image   sampled image, or null for a flat pass
     * @param texW    sampling width in pixels (texture width, or sprite width for atlas sprites)
     * @param texH    sampling height in pixels
     * @param atlasU  U offset for atlas sprites (0 for ordinary textures)
     * @param atlasV  V offset for atlas sprites (0 for ordinary textures)
     * @param atlasW  atlas width in pixels (== texW for ordinary textures)
     * @param atlasH  atlas height in pixels (== texH for ordinary textures)
     * @param tint    ARGB tint multiplied into every texel
     * @param budget  voxel budget of this pass
     * @param scale   per-axis scale applied to the collected model space
     */
    public record PassSource(ModelPart root, NativeImage image, int texW, int texH,
                             int atlasU, int atlasV, int atlasW, int atlasH,
                             int tint, int budget, Vector3fc scale,
                             net.minecraft.client.render.RenderLayer layer, boolean glint,
                             Identifier texture) {

        public static PassSource of(ModelPart root, NativeImage image, int tint, int budget,
                                    net.minecraft.client.render.RenderLayer layer, boolean glint,
                                    Identifier texture) {
            int w = image == null ? 64 : image.getWidth();
            int h = image == null ? 64 : image.getHeight();
            return new PassSource(root, image, w, h, 0, 0, w, h, tint, budget,
                    new Vector3f(1, 1, 1), layer, glint, texture);
        }

        public static PassSource sprite(ModelPart root, Sprite sprite, int tint, int budget,
                                        net.minecraft.client.render.RenderLayer layer, Identifier texture) {
            // Sprite contents do not expose their image, but the atlas texture does.
            NativeImage image = readTexture(sprite.getAtlasId());
            int spriteW = sprite.getContents().getWidth();
            int spriteH = sprite.getContents().getHeight();
            int atlasW = image == null ? spriteW : image.getWidth();
            int atlasH = image == null ? spriteH : image.getHeight();
            int u = Math.round(sprite.getMinU() * atlasW);
            int v = Math.round(sprite.getMinV() * atlasH);
            return new PassSource(root, image, spriteW, spriteH, u, v, atlasW, atlasH, tint, budget,
                    new Vector3f(1, 1, 1), layer, false, texture);
        }

        public int collect(int layerIndex, List<VoxelSample> out) {
            if (root == null) {
                return 0;
            }
            int start = out.size();
            root.forEachCuboid(new MatrixStack(), (entry, path, index, cuboid) -> {
                if (out.size() - start >= budget) {
                    return;
                }
                appendCuboid(cuboid, entry.getPositionMatrix(), this, layerIndex,
                        budget - (out.size() - start), out);
            });
            return out.size() - start;
        }
    }

    private static void appendCuboid(ModelPart.Cuboid cuboid, Matrix4f matrix, PassSource source,
                                     int layerIndex, int budget, List<VoxelSample> out) {
        int start = out.size();
        float unit = 1.0F / 16.0F;
        for (ModelPart.Quad quad : cuboid.sides) {
            if (out.size() - start >= budget) {
                return;
            }
            ModelPart.Vertex[] v = quad.vertices();
            float minU = Math.min(Math.min(v[0].u(), v[1].u()), Math.min(v[2].u(), v[3].u()));
            float maxU = Math.max(Math.max(v[0].u(), v[1].u()), Math.max(v[2].u(), v[3].u()));
            float minV = Math.min(Math.min(v[0].v(), v[1].v()), Math.min(v[2].v(), v[3].v()));
            float maxV = Math.max(Math.max(v[0].v(), v[1].v()), Math.max(v[2].v(), v[3].v()));
            // One voxel per model unit; the quad covers (maxU-minU)*texW units horizontally.
            int stepsU = clamp(Math.round((maxU - minU) * source.texW), 1, 16);
            int stepsV = clamp(Math.round((maxV - minV) * source.texH), 1, 16);
            for (int sy = 0; sy < stepsV; sy++) {
                for (int sx = 0; sx < stepsU; sx++) {
                    if (out.size() - start >= budget) {
                        return;
                    }
                    float fu = (sx + 0.5F) / stepsU;
                    float fv = (sy + 0.5F) / stepsV;
                    float px = bilinear(v[0].x(), v[1].x(), v[2].x(), v[3].x(), fu, fv) * unit;
                    float py = bilinear(v[0].y(), v[1].y(), v[2].y(), v[3].y(), fu, fv) * unit;
                    float pz = bilinear(v[0].z(), v[1].z(), v[2].z(), v[3].z(), fu, fv) * unit;
                    float tu = bilinear(v[0].u(), v[1].u(), v[2].u(), v[3].u(), fu, fv);
                    float tv = bilinear(v[0].v(), v[1].v(), v[2].v(), v[3].v(), fu, fv);
                    // Texel inside the sprite, then converted to atlas pixels.
                    int tx = clamp(Math.round(tu * source.texW - 0.5F), 0, source.texW - 1);
                    int ty = clamp(Math.round(tv * source.texH - 0.5F), 0, source.texH - 1);
                    int color = samplePixel(source.image, source.atlasW, source.atlasH,
                            source.atlasU + tx, source.atlasV + ty, source.tint);
                    if ((color >>> 24) < 8) {
                        continue;
                    }
                    Vector3f p = matrix.transformPosition(
                            px * source.scale.x(), py * source.scale.y(), pz * source.scale.z(), new Vector3f());
                    float size = unit;
                    out.add(new VoxelSample(p.x, p.y + size * 0.5F, p.z, size,
                            (source.atlasU + tx) / (float) source.atlasW,
                            (source.atlasV + ty) / (float) source.atlasH,
                            (source.atlasU + tx + 1) / (float) source.atlasW,
                            (source.atlasV + ty + 1) / (float) source.atlasH,
                            color, layerIndex, out.size()));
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

    public static Direction directionOf(ModelPart.Quad quad) {
        Vector3fc dir = quad.direction();
        if (dir == null) {
            return null;
        }
        float x = dir.x();
        float y = dir.y();
        float z = dir.z();
        if (y < -0.5F) {
            return Direction.DOWN;
        }
        if (y > 0.5F) {
            return Direction.UP;
        }
        if (z < -0.5F) {
            return Direction.NORTH;
        }
        if (z > 0.5F) {
            return Direction.SOUTH;
        }
        if (x < -0.5F) {
            return Direction.WEST;
        }
        if (x > 0.5F) {
            return Direction.EAST;
        }
        return null;
    }

    /** Bounding box of a voxel list: {minX, minY, minZ, maxX, maxY, maxZ}. */
    public static float[] bounds(List<VoxelSample> voxels) {
        if (voxels.isEmpty()) {
            return new float[]{0, 0, 0, 0, 0, 0};
        }
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        for (VoxelSample v : voxels) {
            float h = v.size() * 0.5F;
            minX = Math.min(minX, v.x() - h);
            minY = Math.min(minY, v.y() - h);
            minZ = Math.min(minZ, v.z() - h);
            maxX = Math.max(maxX, v.x() + h);
            maxY = Math.max(maxY, v.y() + h);
            maxZ = Math.max(maxZ, v.z() + h);
        }
        return new float[]{minX, minY, minZ, maxX, maxY, maxZ};
    }

    /** Builds the per-pass sorted cull index used by the renderer. */
    public static long[][] buildCull(List<VoxelSample> voxels, int passCount) {
        long[][] tables = new long[passCount][];
        int[] counts = new int[passCount];
        for (VoxelSample v : voxels) {
            if (v.layer() >= 0 && v.layer() < passCount) {
                counts[v.layer()]++;
            }
        }
        for (int i = 0; i < passCount; i++) {
            tables[i] = new long[counts[i]];
            counts[i] = 0;
        }
        for (VoxelSample v : voxels) {
            int pass = v.layer();
            if (pass >= 0 && pass < passCount) {
                tables[pass][counts[pass]++] = key(v.x(), v.y(), v.z());
            }
        }
        for (long[] table : tables) {
            Arrays.sort(table);
        }
        return tables;
    }

    /** Quantised position key of a voxel centre. */
    public static long key(float x, float y, float z) {
        int q = VoxelModel.GRID;
        long ix = Math.round(x * q) + 2048L;
        long iy = Math.round(y * q) + 2048L;
        long iz = Math.round(z * q) + 2048L;
        return (ix & 0xFFF) | ((iy & 0xFFF) << 12) | ((iz & 0xFFF) << 24);
    }

    /** Key of a neighbouring grid cell. */
    public static long offsetKey(long key, int dx, int dy, int dz) {
        long ix = (key & 0xFFF) + dx;
        long iy = ((key >> 12) & 0xFFF) + dy;
        long iz = ((key >> 24) & 0xFFF) + dz;
        return (ix & 0xFFF) | ((iy & 0xFFF) << 12) | ((iz & 0xFFF) << 24);
    }
}
