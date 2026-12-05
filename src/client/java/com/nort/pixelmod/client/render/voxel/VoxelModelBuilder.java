package com.nort.pixelmod.client.render.voxel;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.List;

/**
 * Core voxelizer.
 *
 * <p>Given any vanilla {@link ModelPart} tree and a skin-like texture, this produces the exact set
 * of voxels describing the model. Because it reads the <em>real</em> cuboids and the <em>real</em>
 * texture UV rectangles, it works with every skin, armor type, trim, glint overlay and any mob
 * that uses a standard model — nothing is hard-coded per skin.</p>
 */
public final class VoxelModelBuilder {
    private VoxelModelBuilder() {
    }

    /**
     * Reads a texture the game has already loaded into a {@link NativeImage}.
     *
     * @return null when the texture is not loaded yet (caller retries next tick)
     */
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
        if (texture == null) {
            return null;
        }
        // NativeImageBackedTexture keeps the original CPU image: exact, no GPU readback needed.
        if (texture instanceof NativeImageBackedTexture backed) {
            return backed.getImage();
        }
        return null;
    }

    /**
     * Collects the voxels of a model part tree.
     *
     * @param root     model root part (transforms of the whole tree are applied)
     * @param texture  skin-like texture
     * @param tint     ARGB tint applied to every texel (0xFFFFFFFF = none)
     * @param texScale texture edge in pixels (64 for player skins)
     * @param max      voxel budget for this pass
     * @param out      collection to append to
     * @return number of voxels appended
     */
    public static int collect(ModelPart root, NativeImage texture, int tint, int texScale, int max, List<VoxelSample> out) {
        int start = out.size();
        int[] budget = {max};
        root.forEachCuboid(new MatrixStack(), (entry, path, index, cuboid) -> {
            if (budget[0] <= 0) {
                return;
            }
            budget[0] -= appendCuboid(cuboid, entry.getPositionMatrix(), texture, tint, texScale, budget[0], out);
        });
        return out.size() - start;
    }

    /**
     * Converts one cuboid into voxels.
     *
     * @return voxels appended
     */
    public static int appendCuboid(ModelPart.Cuboid cuboid, Matrix4f matrix, NativeImage texture, int tint,
                                   int texScale, int budget, List<VoxelSample> out) {
        float voxelSize = 1.0F / 16.0F;
        int start = out.size();
        for (ModelPart.Quad quad : cuboid.sides) {
            Direction direction = directionOf(quad);
            if (direction == null) {
                continue;
            }
            ModelPart.Vertex[] verts = quad.vertices;
            ModelPart.Vertex a = verts[0];
            ModelPart.Vertex b = verts[1];
            ModelPart.Vertex c = verts[2];
            ModelPart.Vertex d = verts[3];
            for (int ty = 0; ty < 16; ty++) {
                for (int tx = 0; tx < 16; tx++) {
                    if (out.size() - start >= budget) {
                        return out.size() - start;
                    }
                    float fx = (tx + 0.5F) / 16.0F;
                    float fy = (ty + 0.5F) / 16.0F;
                    float px = bilinear(a.x(), b.x(), c.x(), d.x(), fx, fy) / 16.0F;
                    float py = bilinear(a.y(), b.y(), c.y(), d.y(), fx, fy) / 16.0F;
                    float pz = bilinear(a.z(), b.z(), c.z(), d.z(), fx, fy) / 16.0F;
                    float u = bilinear(a.u(), b.u(), c.u(), d.u(), fx, fy);
                    float v = bilinear(a.v(), b.v(), c.v(), d.v(), fx, fy);
                    int color = sample(texture, Math.round(u * texScale), Math.round(v * texScale), tint);
                    if ((color >>> 24) == 0) {
                        continue;
                    }
                    Vector3f transformed = matrix.transformPosition(px, py, pz, new Vector3f());
                    out.add(new VoxelSample(transformed.x, transformed.y, transformed.z, voxelSize,
                            u, v, u + 1.0F / texScale, v + 1.0F / texScale, color, 0, start + out.size()));
                }
            }
        }
        return out.size() - start;
    }

    private static float bilinear(float a, float b, float c, float d, float fx, float fy) {
        float top = a + (b - a) * fx;
        float bottom = d + (c - d) * fx;
        return top + (bottom - top) * fy;
    }

    private static int sample(NativeImage image, int x, int y, int tint) {
        if (image == null) {
            int base = tint == 0 ? 0xFFFFFFFF : tint;
            return base;
        }
        int cx = Math.max(0, Math.min(image.getWidth() - 1, x));
        int cy = Math.max(0, Math.min(image.getHeight() - 1, y));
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

    private static Direction directionOf(ModelPart.Quad quad) {
        Vector3fc dir = quad.direction();
        if (dir == null) {
            return null;
        }
        float x = dir.x();
        float y = dir.y();
        float z = dir.z();
        if (y < -0.5F) return Direction.DOWN;
        if (y > 0.5F) return Direction.UP;
        if (z < -0.5F) return Direction.NORTH;
        if (z > 0.5F) return Direction.SOUTH;
        if (x < -0.5F) return Direction.WEST;
        if (x > 0.5F) return Direction.EAST;
        return null;
    }

    /** First opaque colour of an image, used for the "block colour" fallback of mobs. */
    public static int firstOpaque(NativeImage image) {
        if (image == null) {
            return 0xFFFFFFFF;
        }
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int c = image.getColorArgb(x, y);
                if ((c >>> 24) > 32) {
                    return c;
                }
            }
        }
        return 0xFFFFFFFF;
    }

    /** Empty immutable model used before the first build succeeds. */
    public static VoxelModel empty() {
        return new VoxelModel(new ArrayList<>(), 0L, false, 0);
    }

    /** Copies an image so callers can close the GPU one safely. */
    public static NativeImage copy(NativeImage source) {
        if (source == null) {
            return null;
        }
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, source.getWidth(), source.getHeight(), false);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                image.setColorArgb(x, y, source.getColorArgb(x, y));
            }
        }
        return image;
    }
}
