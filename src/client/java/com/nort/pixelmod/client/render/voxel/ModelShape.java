package com.nort.pixelmod.client.render.voxel;

import net.minecraft.util.math.Direction;

/**
 * Description of one cuboid of a vanilla model, in model space (1 unit = 1 texel, 16 per block).
 *
 * @param name   debug name (body part)
 * @param x      cuboid origin X
 * @param y      cuboid origin Y
 * @param z      cuboid origin Z
 * @param w      width  (X)
 * @param h      height (Y)
 * @param d      depth  (Z)
 * @param u      texture origin column of the cuboid
 * @param v      texture origin row of the cuboid
 * @param tint   ARGB tint
 * @param layer  0 = skin/body, 1 = armor, 2 = eyes/emissive
 * @param pivotX rotation pivot X
 * @param pivotY rotation pivot Y
 * @param pivotZ rotation pivot Z
 */
public record ModelShape(String name, float x, float y, float z, float w, float h, float d,
                         int u, int v, int tint, int layer,
                         float pivotX, float pivotY, float pivotZ, Direction[] visibleFaces) {

    public static final Direction[] ALL = Direction.values();

    public static ModelShape of(String name, float x, float y, float z, float w, float h, float d,
                                int u, int v, int tint, int layer) {
        return new ModelShape(name, x, y, z, w, h, d, u, v, tint, layer, 0.0F, 24.0F, 0.0F, ALL);
    }

    public float centerX() {
        return x + w * 0.5F;
    }

    public float centerY() {
        return y + h * 0.5F;
    }

    public float centerZ() {
        return z + d * 0.5F;
    }
}
