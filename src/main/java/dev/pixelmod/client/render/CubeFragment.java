package dev.pixelmod.client.render;

import org.joml.Vector3f;

/**
 * One small textured cube of a disintegrating player/block.
 *
 * <p>Local space convention (shared by the whole client renderer): origin at
 * the player's feet, +Y up, +Z toward the front of the character (the way the
 * player faces at yaw 0), player's right hand side at −X. Units are meters.
 * The cube sits on a surface of the bind-pose player model; its outer face
 * carries the exact texels of the skin at that spot.</p>
 */
public final class CubeFragment {

	// Face indices used everywhere in the renderer.
	public static final int FACE_PX = 0;
	public static final int FACE_NX = 1;
	public static final int FACE_PY = 2;
	public static final int FACE_NY = 3;
	public static final int FACE_PZ = 4;
	public static final int FACE_NZ = 5;

	/** Centre on the player model surface (meters, local space). */
	public final Vector3f skinPos = new Vector3f();
	/** Centre inside the assembled 1×1×1 block (meters, block base at y=0). */
	public final Vector3f blockPos = new Vector3f();
	public float skinSize;
	public float blockSize;

	/** Skin UV rects per face: [face][u0, v0, u1, v1] in 0..1 texture space. */
	public final float[][] skinUv = new float[6][4];
	/** Block-atlas UV rects per face, filled by {@link CubeField#applyBlockSprites}. */
	public final float[][] blockUv = new float[6][4];

	/** Cell inside the NxNxN assembly grid (for block UV computation). */
	public int gridX;
	public int gridY;
	public int gridZ;
	public int gridN;

	/**
	 * Solid vertex colour (ARGB) for cubes that are not textured from the skin
	 * or block atlas (armor voxels, water puddle). {@code -1} means "textured".
	 */
	public int solidColor = -1;
	/** Whether this cube shimmers with an enchantment-glint pulse (armor). */
	public boolean glint;
	/** Average skin colour of this cube's texels (ARGB), sampled at generation. */
	public int avgColor = 0xFFFFFFFF;

	/** Per-cube randoms, derived from the animation seed at generation time. */
	public float stagger;          // 0..1 timeline offset
	public Vector3f spinAxis = new Vector3f(0, 1, 0);
	public int spinQuarterTurns;   // total spin = quarterTurns * 90°, keeps cubes axis-aligned at the end
	public Vector3f explodeDir = new Vector3f(0, 1, 0);
	public float explodeDistance;
}
