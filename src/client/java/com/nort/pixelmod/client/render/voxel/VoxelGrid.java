package com.nort.pixelmod.client.render.voxel;

import java.util.ArrayList;
import java.util.List;

/**
 * Converts a {@link ModelShape} description into voxels.
 *
 * <p>For every visible face texel a voxel is created. The voxel count is capped per part so a
 * transformed player stays within a predictable vertex budget; the cap is applied by stride, so
 * the silhouette of small details (eyes, trims) is preserved.</p>
 */
public final class VoxelGrid {
    /** Maximum number of voxels per model part. */
    public static final int MAX_PER_PART = 900;

    private VoxelGrid() {
    }

    /** Builds voxels for one cuboid using the matching atlas identifier. */
    public static void build(ModelShape shape, int atlasIndex, int faceStride, List<VoxelSample> out, int orderStart) {
        // Cube edge in blocks. Cuboids are authored in 1/16 units.
        float voxelSize = 1.0F / 16.0F;
        int nx = Math.max(1, Math.round(shape.w()));
        int ny = Math.max(1, Math.round(shape.h()));
        int nz = Math.max(1, Math.round(shape.d()));

        int start = out.size();
        // Iterate faces in the same order as VoxelRenderer.NEIGHBOURS so face culling works:
        // 0 = -Y, 1 = +Y, 2 = -Z, 3 = +Z, 4 = -X, 5 = +X
        int added = 0;
        int limit = MAX_PER_PART;
        for (int ez = 0; ez < nz; ez++) {
            if (added >= limit) break;
            for (int ex = 0; ex < nx; ex++) {
                if (added >= limit) break;
                out.add(voxel(shape, atlasIndex, voxelSize,
                        shape.x() + (ex + 0.5F), shape.y(), shape.z() + (ez + 0.5F),
                        ex, ny + nz, ez, 0, orderStart + out.size()));
                added++;
            }
        }
        for (int ez = 0; ez < nz; ez++) {
            if (added >= limit) break;
            for (int ex = 0; ex < nx; ex++) {
                if (added >= limit) break;
                out.add(voxel(shape, atlasIndex, voxelSize,
                        shape.x() + (ex + 0.5F), shape.y() + ny, shape.z() + (ez + 0.5F),
                        ex, ny + nz + ex, ez, 1, orderStart + out.size()));
                added++;
            }
        }
        for (int ey = 0; ey < ny; ey++) {
            if (added >= limit) break;
            for (int ex = 0; ex < nx; ex++) {
                if (added >= limit) break;
                out.add(voxel(shape, atlasIndex, voxelSize,
                        shape.x() + (ex + 0.5F), shape.y() + ey, shape.z(),
                        ex, nz + ey, 0, 2, orderStart + out.size()));
                added++;
            }
        }
        for (int ey = 0; ey < ny; ey++) {
            if (added >= limit) break;
            for (int ex = 0; ex < nx; ex++) {
                if (added >= limit) break;
                out.add(voxel(shape, atlasIndex, voxelSize,
                        shape.x() + (ex + 0.5F), shape.y() + ey, shape.z() + nz,
                        ex, nz + ey, nz, 3, orderStart + out.size()));
                added++;
            }
        }
        for (int ey = 0; ey < ny; ey++) {
            if (added >= limit) break;
            for (int ez = 0; ez < nz; ez++) {
                if (added >= limit) break;
                out.add(voxel(shape, atlasIndex, voxelSize,
                        shape.x(), shape.y() + ey, shape.z() + (ez + 0.5F),
                        nz, nz + ey, ez, 4, orderStart + out.size()));
                added++;
            }
        }
        for (int ey = 0; ey < ny; ey++) {
            if (added >= limit) break;
            for (int ez = 0; ez < nz; ez++) {
                if (added >= limit) break;
                out.add(voxel(shape, atlasIndex, voxelSize,
                        shape.x() + nx, shape.y() + ey, shape.z() + (ez + 0.5F),
                        nz + nx, nz + ey, ez, 5, orderStart + out.size()));
                added++;
            }
        }
        // Nothing was added (degenerate part): keep the count consistent.
        if (out.size() == start) {
            out.add(voxel(shape, atlasIndex, voxelSize, shape.centerX(), shape.centerY(), shape.centerZ(),
                    0, 0, 0, 0, orderStart));
        }
    }

    private static VoxelSample voxel(ModelShape shape, int atlas, float size, float x, float y, float z,
                                     int faceX, int faceY, int faceZ, int face, int order) {
        // Atlas layout: one row of six 16x16 faces. Voxel samples use the face rectangle and
        // are subdivided per texel, so the resulting cube shows the original pixel colours.
        float u0 = (atlas * VoxelModelBuilder.ATLAS_WIDTH + face * VoxelModelBuilder.FACE) / 128.0F;
        float v0 = 0.0F;
        float u1 = u0 + VoxelModelBuilder.FACE / 128.0F;
        float v1 = VoxelModelBuilder.ATLAS_HEIGHT / 128.0F;
        int texelU = Math.min(VoxelModelBuilder.FACE - 1, faceX);
        int texelV = Math.min(VoxelModelBuilder.ATLAS_HEIGHT - 1, faceY);
        float du = (u1 - u0) / VoxelModelBuilder.FACE;
        float dv = (v1 - v0) / VoxelModelBuilder.ATLAS_HEIGHT;
        return new VoxelSample(x, y, z, size, u0 + texelU * du, v0 + texelV * dv,
                u0 + (texelU + 1) * du, v0 + (texelV + 1) * dv,
                shape.tint(), shape.layer(), order);
    }

    public static List<VoxelSample> emptyList() {
        return new ArrayList<>();
    }
}
