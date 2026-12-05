package com.nort.pixelmod.client.render.voxel;

/**
 * One extracted pixel of a player model.
 *
 * <p>The position is in the model space of the player renderer: Y up, origin at the feet, the
 * model itself is 1/16-unit based and later scaled exactly like the vanilla model.</p>
 *
 * @param x      model-space X in blocks
 * @param y      model-space Y in blocks
 * @param z      model-space Z in blocks
 * @param size   edge length of the cube in blocks
 * @param u0     texture U of the top-left corner (0..1)
 * @param v0     texture V of the top-left corner (0..1)
 * @param u1     texture U of the bottom-right corner (0..1)
 * @param v1     texture V of the bottom-right corner (0..1)
 * @param color  ARGB tint
 * @param layer  render layer id (0 = skin, 1 = armor)
 * @param order  stable index, used to compute dissolve timing
 */
public record VoxelSample(float x, float y, float z, float size, float u0, float v0, float u1, float v1,
                          int color, int layer, int order) {
}
