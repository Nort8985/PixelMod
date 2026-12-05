package dev.pixelmod.client.render;

import net.minecraft.block.BlockState;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;

/**
 * Lightweight cellular water-flow simulation used by the puddle form.
 *
 * <p>Starting from the player's column, water spreads to neighbouring
 * columns like the real fluid: it keeps its surface level on flat ground
 * and drops into holes and down slopes, always taking the downhill path.
 * The result is a small set of surface cells the voxel cubes pour into.
 * This is purely a client-side visual — no water is ever placed in the
 * world.</p>
 */
public final class WaterFlow {

	/** One flooded column: absolute block coords, surface Y, BFS discovery order. */
	public record Cell(int x, int z, float surfaceY, int order) {
	}

	private static final int MAX_RADIUS = 5;
	private static final float FULL_DEPTH = 0.875F;

	private WaterFlow() {
	}

	/**
	 * Simulates the puddle around {@code anchor} (the player's feet position
	 * when the form started). Returns at least the anchor cell.
	 */
	public static List<Cell> simulate(ClientWorld world, Vec3d anchor, int maxCells) {
		int anchorX = (int) Math.floor(anchor.x);
		int anchorZ = (int) Math.floor(anchor.z);
		int anchorY = (int) Math.floor(anchor.y);

		List<Cell> cells = new ArrayList<>();
		Set<Long> visited = new HashSet<>();
		Queue<float[]> queue = new ArrayDeque<>(); // {x, z, surfaceY}

		float startSurface = floorTop(world, anchorX, anchorZ, anchorY) + FULL_DEPTH;
		visited.add(key(anchorX, anchorZ));
		cells.add(new Cell(anchorX, anchorZ, startSurface, 0));
		queue.add(new float[]{anchorX, anchorZ, startSurface});

		int[][] directions = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
		while (!queue.isEmpty() && cells.size() < maxCells) {
			float[] current = queue.poll();
			int cx = (int) current[0];
			int cz = (int) current[1];
			float surface = current[2];
			for (int[] dir : directions) {
				int nx = cx + dir[0];
				int nz = cz + dir[1];
				if (Math.abs(nx - anchorX) > MAX_RADIUS || Math.abs(nz - anchorZ) > MAX_RADIUS) {
					continue;
				}
				if (!visited.add(key(nx, nz))) {
					continue;
				}
				float floor = floorTop(world, nx, nz, anchorY);
				// Water flows sideways only where the surface stays above the floor.
				float newSurface = Math.min(surface, floor + FULL_DEPTH);
				if (newSurface - floor < 0.06F) {
					continue;
				}
				cells.add(new Cell(nx, nz, newSurface, cells.size()));
				queue.add(new float[]{nx, nz, newSurface});
				if (cells.size() >= maxCells) {
					break;
				}
			}
		}
		return cells;
	}

	private static long key(int x, int z) {
		return ((long) x << 32) | (z & 0xFFFFFFFFL);
	}

	/** Top Y of the first solid block in the column, scanning around the anchor height. */
	private static float floorTop(ClientWorld world, int x, int z, int refY) {
		BlockPos.Mutable mutable = new BlockPos.Mutable();
		for (int y = refY + 2; y >= refY - 8; y--) {
			mutable.set(x, y, z);
			BlockState state = world.getBlockState(mutable);
			var shape = state.getCollisionShape(world, mutable);
			if (!shape.isEmpty()) {
				return y + (float) shape.getMax(Direction.Axis.Y);
			}
		}
		return refY - 8;
	}
}
