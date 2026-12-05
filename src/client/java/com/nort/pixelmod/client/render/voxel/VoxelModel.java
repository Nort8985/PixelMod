package com.nort.pixelmod.client.render.voxel;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.Identifier;

import java.util.Arrays;
import java.util.List;

/**
 * An immutable voxel body ready for drawing.
 *
 * <p>Besides the voxels it keeps a per-pass spatial index (sorted, quantised positions) so the
 * renderer can decide whether a cube face is hidden behind a neighbouring cube with a binary
 * search instead of scanning neighbours. This is what keeps a 2000-voxel body at ~5k vertices
 * instead of 48k, without allocating anything per frame.</p>
 *
 * @param voxels all voxels of the body, each tagged with its pass index
 * @param passes draw passes in draw order (skin, armor layers, trims)
 * @param total  voxel count
 * @param bounds {minX, minY, minZ, maxX, maxY, maxZ} in model space
 * @param cull   per pass: sorted, quantised voxel centre keys
 */
public record VoxelModel(List<VoxelSample> voxels, List<Pass> passes, int total, float[] bounds, long[][] cull) {

    /** Quantisation of model space used by the cull index: 1/64 block. */
    public static final int GRID = 64;

    public static final VoxelModel EMPTY = new VoxelModel(List.of(), List.of(), 0,
            new float[]{0, 0, 0, 0, 0, 0}, new long[0][]);

    public boolean isEmpty() {
        return voxels.isEmpty() || passes.isEmpty();
    }

    /** True when a voxel centre exists in {@code pass} at the given quantised position. */
    public boolean occupied(int pass, long key) {
        if (pass < 0 || pass >= cull.length) {
            return false;
        }
        long[] table = cull[pass];
        return table.length > 0 && Arrays.binarySearch(table, key) >= 0;
    }

    /**
     * One draw pass.
     *
     * @param layer   render layer built for this texture
     * @param glint   whether the enchantment glint is drawn on top
     * @param texture texture identifier (for debugging and texture bookkeeping)
     */
    public record Pass(RenderLayer layer, boolean glint, Identifier texture) {
    }
}
