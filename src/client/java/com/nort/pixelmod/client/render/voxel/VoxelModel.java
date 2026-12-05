package com.nort.pixelmod.client.render.voxel;

import java.util.List;

/**
 * An immutable set of voxels plus the metadata needed to render them.
 *
 * @param voxels     all voxels (unmodifiable)
 * @param skinHash   hash of the source skin/equipment, so the renderer can detect staleness
 * @param slim       true for the "Alex" player model
 * @param total      voxel count
 */
public record VoxelModel(List<VoxelSample> voxels, long skinHash, boolean slim, int total) {

    public static VoxelModel empty() {
        return new VoxelModel(List.of(), 0L, false, 0);
    }

    public boolean isEmpty() {
        return voxels.isEmpty();
    }
}
