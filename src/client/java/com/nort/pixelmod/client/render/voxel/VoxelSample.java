package com.nort.pixelmod.client.render.voxel;

/**
 * One extracted voxel of a model.
 *
 * <p>Positions are in <em>model space of the vanilla renderer</em>: the same coordinate system the
 * original {@code ModelPart} geometry lives in after all part transforms were applied, i.e.
 * 1/16-block units already scaled to blocks, Y up, origin between the feet.</p>
 *
 * <p>UVs point into the <em>original</em> texture (skin, armor layer or entity texture), so each
 * voxel shows the exact texel it was sampled from — no atlas, no baked images.</p>
 *
 * @param x      model-space X in blocks
 * @param y      model-space Y in blocks
 * @param z      model-space Z in blocks
 * @param size   edge length of the cube in blocks
 * @param u0     texture U of the top-left corner (0..1)
 * @param v0     texture V of the top-left corner (0..1)
 * @param u1     texture U of the bottom-right corner (0..1)
 * @param v1     texture V of the bottom-right corner (0..1)
 * @param color  sampled ARGB texel (already tinted for dyed armor / trim colour)
 * @param nu     X component of the voxel's outward normal hint (used for shading)
 * @param layer  pass index (0 = body skin, 1 = armor, 2 = emissive/glint)
 * @param order  stable index, used for the dissolve timing and the shatter phase
 */
public record VoxelSample(float x, float y, float z, float size, float u0, float v0, float u1, float v1,
                          int color, int layer, int order) {
}
