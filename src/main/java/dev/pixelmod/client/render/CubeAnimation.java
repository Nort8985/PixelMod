package dev.pixelmod.client.render;

import dev.pixelmod.client.animation.Easing;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * A single cube animation for one player: either a transformation
 * (skin ↔ block) or a fall disintegration.
 *
 * <p>Everything is a pure function of elapsed <em>time</em> (never frame
 * counts), so the animation looks identical at 30 and 240 FPS. Per-cube
 * parameters come from the event seed, which makes the animation identical
 * on every client without sending per-cube data over the network.</p>
 *
 * <p>Transform timeline (normalised 0..1, per-cube stagger offset):</p>
 * <ol>
 *   <li>0.00–0.32 disintegrate: cubes drift outward from the body, spinning up.</li>
 *   <li>0.22–0.90 gather: cubes fly to their block-grid cells with ease-in-out.</li>
 *   <li>0.55–0.88 texture morph: skin texels cross-fade into block texels.</li>
 *   <li>→1.00 settled: cubes are axis-aligned; the caller swaps to the real block.</li>
 * </ol>
 * <p>The reverse transformation plays the same stages backwards.</p>
 *
 * <p>Fall timeline (real seconds): cubes burst out of the landing point,
 * arc under gravity, bounce and settle on the floor, rest briefly, then
 * glide back to the body along gentle arcs. Fall physics runs in
 * world-aligned space anchored at the landing spot, so cubes stay on the
 * floor even if the player walks away; only the return target follows the
 * player.</p>
 */
public final class CubeAnimation {

	public enum Kind {
		TO_BLOCK,
		TO_HUMAN,
		FALL,
		/** Steady-state voxel body: skin cubes hover at their body slots with a gentle swirl. */
		SWARM,
		/** Skin cubes pour out into a water puddle (see WaterFlow). */
		WATER_IN,
		/** Puddle cubes fly back and reform the body. */
		WATER_OUT,
		/** Skin cubes arranged as a boat hull with rowing paddles. */
		BOAT
	}

	/** Puddle colour the cubes melt into (opaque water blue, ARGB). */
	private static final int WATER_ARGB = 0xFF2F6FD6;

	private static final float GRAVITY = 11.0F;

	public final Kind kind;
	public final CubeField field;
	/** Target block for TO_BLOCK / source block for TO_HUMAN / current form for FALL. */
	public final BlockState blockState;

	private final long startNanos;
	private final long durationNanos;

	// --- Fall physics state (anchor-local, world-aligned axes) ---
	private final Vector3f anchorPos = new Vector3f();
	private float triggerYawDeg;
	private final Vector3f[] fallPos;
	private final Vector3f[] fallVel;
	private final Vector3f[] fallReturnFrom;
	private final float[] fallAngle;
	private final float[] fallAngVel;
	private final boolean[] displaced;
	private final float[] returnArc;
	// --- Water puddle state (player-local targets around the anchor) ---
	private final Vector3f[] waterTarget;
	private final float[] waterPhase;
	private final float[] waterStagger;
	// --- Boat state (player-local hull slots) ---
	private final Vector3f[] boatSlot;
	private final float[] boatPaddle; // 0 = hull, +1 = right paddle, -1 = left paddle
	private float frameSpeed;
	private float fallExplode;
	private float fallHold;
	private float fallReturn;
	private float lastUpdateSeconds;
	// Per-frame context supplied by the renderer (for the fall return target).
	private Vec3d framePlayerPos = Vec3d.ZERO;
	private float frameYawDeg;

	private CubeAnimation(Kind kind, CubeField field, BlockState blockState, long durationMs, long seed) {
		this.kind = kind;
		this.field = field;
		this.blockState = blockState;
		this.startNanos = System.nanoTime();
		this.durationNanos = Math.max(1L, durationMs) * 1_000_000L;

		int count = field.cubes.length;
		this.fallPos = new Vector3f[count];
		this.fallVel = new Vector3f[count];
		this.fallReturnFrom = new Vector3f[count];
		this.fallAngle = new float[count];
		this.fallAngVel = new float[count];
		this.displaced = new boolean[count];
		this.returnArc = new float[count];
		this.waterTarget = new Vector3f[count];
		this.waterPhase = new float[count];
		this.waterStagger = new float[count];
		this.boatSlot = new Vector3f[count];
		this.boatPaddle = new float[count];
		this.lastUpdateSeconds = 0.0F;
		for (int i = 0; i < count; i++) {
			this.fallPos[i] = new Vector3f();
			this.fallVel[i] = new Vector3f();
			this.fallReturnFrom[i] = new Vector3f();
			this.waterTarget[i] = new Vector3f();
			this.boatSlot[i] = new Vector3f();
		}
	}

	public static CubeAnimation toBlock(CubeField field, BlockState blockState, int durationMs, long seed) {
		return new CubeAnimation(Kind.TO_BLOCK, field, blockState, durationMs, seed);
	}

	public static CubeAnimation toHuman(CubeField field, BlockState blockState, int durationMs, long seed) {
		return new CubeAnimation(Kind.TO_HUMAN, field, blockState, durationMs, seed);
	}

	/**
	 * Creates a fall-disintegration animation anchored at the landing spot.
	 *
	 * @param intensity 0..~1.5 (fall height mapped by the caller, scaled by config)
	 * @param anchorPos world position of the player's feet at landing
	 * @param triggerYawDeg player yaw at landing (home offsets are rotated into world axes)
	 */
	public static CubeAnimation fall(CubeField field, BlockState blockState, float intensity, long seed, Vec3d anchorPos, float triggerYawDeg) {
		float clamped = Math.max(0.08F, Math.min(1.6F, intensity));
		float explode = 0.85F + 0.75F * clamped;
		float hold = 0.55F + 0.95F * clamped;
		float ret = 0.9F;
		long durationMs = (long) ((explode + hold + ret) * 1000.0F);
		CubeAnimation anim = new CubeAnimation(Kind.FALL, field, blockState, durationMs, seed);
		anim.initFallPhysics(clamped, seed, anchorPos, triggerYawDeg, explode, hold, ret);
		return anim;
	}

	private void initFallPhysics(float intensity, long seed, Vec3d anchor, float yawDeg, float explode, float hold, float ret) {
		this.fallExplode = explode;
		this.fallHold = hold;
		this.fallReturn = ret;
		this.anchorPos.set((float) anchor.x, (float) anchor.y, (float) anchor.z);
		this.triggerYawDeg = yawDeg;

		double cos = Math.cos(Math.toRadians(-yawDeg));
		double sin = Math.sin(Math.toRadians(-yawDeg));

		Random random = new Random(seed);
		float displacedFraction = Math.min(1.0F, 0.18F + 0.82F * intensity);
		boolean fromBlock = this.blockState != null;
		for (int i = 0; i < this.field.cubes.length; i++) {
			CubeFragment cube = this.field.cubes[i];
			Vector3f homeLocal = fromBlock ? cube.blockPos : cube.skinPos;
			// Rotate the player-local home offset into world-aligned anchor space.
			Vector3f home = new Vector3f(
				(float) (homeLocal.x * cos + homeLocal.z * sin),
				homeLocal.y,
				(float) (-homeLocal.x * sin + homeLocal.z * cos)
			);
			this.fallPos[i].set(home);
			this.fallReturnFrom[i].set(home);
			this.returnArc[i] = 0.05F + random.nextFloat() * 0.22F;
			this.displaced[i] = random.nextFloat() < displacedFraction;
			if (this.displaced[i]) {
				double angle = random.nextDouble() * Math.PI * 2.0;
				float horizontal = (0.5F + random.nextFloat() * 2.1F) * (0.35F + intensity * 0.9F);
				float up = (0.7F + random.nextFloat() * 1.9F) * (0.35F + intensity * 0.75F);
				this.fallVel[i].set(
					(float) Math.cos(angle) * horizontal,
					up,
					(float) Math.sin(angle) * horizontal
				);
				this.fallAngVel[i] = (random.nextFloat() - 0.5F) * 2.0F * (2.0F + intensity * 7.0F);
				this.fallAngle[i] = 0.0F;
			}
		}
	}

	public boolean isFinished() {
		return System.nanoTime() - this.startNanos >= this.durationNanos;
	}

	/** Normalised 0..1 progress for transform animations. */
	public float progress() {
		return Easing.clamp01((System.nanoTime() - this.startNanos) / (float) this.durationNanos);
	}

	public float elapsedSeconds() {
		return (System.nanoTime() - this.startNanos) / 1_000_000_000.0F;
	}

	/** Whether any cube currently needs alpha blending (texture morph in progress). */
	public boolean isTranslucentPhase(float t) {
		if (this.kind != Kind.TO_BLOCK && this.kind != Kind.TO_HUMAN) {
			return false;
		}
		return t > 0.45F && t < 0.95F;
	}

	/** Steady-state swarm body (power on, human form). Never finishes. */
	public static CubeAnimation swarm(CubeField field) {
		return new CubeAnimation(Kind.SWARM, field, null, 86_400_000, 0L);
	}

	/** Voxel boat hull built from the player's own cubes. Never finishes. */
	public static CubeAnimation boat(CubeField field, long seed) {
		CubeAnimation anim = new CubeAnimation(Kind.BOAT, field, null, 86_400_000, seed);
		anim.initBoat(seed);
		return anim;
	}

	/** Cubes pour out of the body into the simulated puddle cells. */
	public static CubeAnimation waterIn(CubeField field, List<WaterFlow.Cell> cells, Vec3d anchor, long seed) {
		CubeAnimation anim = new CubeAnimation(Kind.WATER_IN, field, null, 1700, seed);
		anim.initWater(cells, anchor, seed);
		return anim;
	}

	/** Puddle cubes fly back into the body. */
	public static CubeAnimation waterOut(CubeField field, List<WaterFlow.Cell> cells, Vec3d anchor, long seed) {
		CubeAnimation anim = new CubeAnimation(Kind.WATER_OUT, field, null, 1300, seed);
		anim.initWater(cells, anchor, seed);
		return anim;
	}

	/** Supplies the player's horizontal speed (boat paddle rowing). */
	public void setFrameSpeed(float speed) {
		this.frameSpeed = speed;
	}

	private void initWater(List<WaterFlow.Cell> cells, Vec3d anchor, long seed) {
		Random random = new Random(seed);
		List<WaterFlow.Cell> shuffled = new ArrayList<>(cells);
		for (int i = shuffled.size() - 1; i > 0; i--) {
			Collections.swap(shuffled, i, random.nextInt(i + 1));
		}
		int cellCount = Math.max(1, shuffled.size());
		for (int i = 0; i < this.field.cubes.length; i++) {
			WaterFlow.Cell cell = shuffled.get(i % cellCount);
			float jx = (random.nextFloat() - 0.5F) * 0.64F;
			float jz = (random.nextFloat() - 0.5F) * 0.64F;
			float jy = random.nextFloat() * 0.05F;
			this.waterTarget[i].set(
				(float) (cell.x() + 0.5 + jx - anchor.x),
				cell.surfaceY() + jy - (float) anchor.y,
				(float) (cell.z() + 0.5 + jz - anchor.z)
			);
			this.waterPhase[i] = cell.x() * 1.7F + cell.z() * 2.3F + random.nextFloat() * 0.6F;
			this.waterStagger[i] = Math.min(1.0F,
				cell.order() / (float) cellCount * 0.75F + random.nextFloat() * 0.25F);
		}
	}

	private void initBoat(long seed) {
		List<Vector3f> slots = new ArrayList<>();
		// Hull floor: 9 rows (z -1.2..1.2) x 4 cols (x -0.45..0.45), tapered bow/stern.
		for (int r = 0; r < 9; r++) {
			float z = -1.2F + r * 0.3F;
			for (int c = 0; c < 4; c++) {
				float x = -0.45F + c * 0.3F;
				if ((r == 0 || r == 8) && (c == 0 || c == 3)) {
					continue;
				}
				slots.add(new Vector3f(x, 0.16F, z));
			}
		}
		// Side walls and gunwale rim.
		for (int r = 0; r < 8; r++) {
			float z = -1.05F + r * 0.3F;
			slots.add(new Vector3f(-0.55F, 0.40F, z));
			slots.add(new Vector3f(0.55F, 0.40F, z));
			slots.add(new Vector3f(-0.55F, 0.60F, z));
			slots.add(new Vector3f(0.55F, 0.60F, z));
		}
		// Bow and stern walls.
		for (int c = 0; c < 4; c++) {
			float x = -0.45F + c * 0.3F;
			slots.add(new Vector3f(x, 0.40F, -1.22F));
			slots.add(new Vector3f(x, 0.40F, 1.22F));
		}
		slots.add(new Vector3f(-0.15F, 0.58F, -1.22F));
		slots.add(new Vector3f(0.15F, 0.58F, -1.22F));
		slots.add(new Vector3f(-0.15F, 0.58F, 1.22F));
		slots.add(new Vector3f(0.15F, 0.58F, 1.22F));
		// Seats.
		for (float z : new float[]{-0.45F, 0.3F}) {
			for (float x : new float[]{-0.3F, 0.0F, 0.3F}) {
				slots.add(new Vector3f(x, 0.38F, z));
			}
		}

		Random random = new Random(seed);
		int count = this.field.cubes.length;
		for (int i = 0; i < count; i++) {
			Vector3f slot = slots.get(i % slots.size());
			this.boatSlot[i].set(slot).add(
				(random.nextFloat() - 0.5F) * 0.07F,
				(random.nextFloat() - 0.5F) * 0.03F,
				(random.nextFloat() - 0.5F) * 0.07F
			);
		}
		if (count >= 2) {
			this.boatPaddle[count - 1] = 1.0F;
			this.boatPaddle[count - 2] = -1.0F;
		}
	}

	/** World landing anchor for FALL animations (feet position at landing). */
	public Vector3f anchorPos() {
		return this.anchorPos;
	}

	/** Supplies the current player transform used as the fall return target. */
	public void setFrameContext(Vec3d playerPos, float yawDeg) {
		this.framePlayerPos = playerPos;
		this.frameYawDeg = yawDeg;
	}

	/** Advances fall physics by the real frame delta. No-op for transform animations. */
	public void update(float deltaSeconds) {
		if (this.kind != Kind.FALL) {
			return;
		}
		float dt = Math.min(deltaSeconds, 0.05F);
		float elapsed = elapsedSeconds();
		float airDamping = (float) Math.exp(-0.7F * dt);
		boolean fromBlock = this.blockState != null;

		for (int i = 0; i < this.field.cubes.length; i++) {
			if (!this.displaced[i]) {
				continue;
			}
			CubeFragment cube = this.field.cubes[i];
			float half = (fromBlock ? cube.blockSize : cube.skinSize) * 0.5F;
			Vector3f pos = this.fallPos[i];
			Vector3f vel = this.fallVel[i];

			if (elapsed < this.fallExplode + this.fallHold) {
				// Ballistic flight under gravity, then bounce/settle on the floor (anchor-local y=0).
				vel.y -= GRAVITY * dt;
				vel.mul(airDamping);
				pos.fma(dt, vel);
				if (pos.y < half) {
					pos.y = half;
					if (vel.y < 0.0F) {
						vel.y = -vel.y * 0.32F;
						if (Math.abs(vel.y) < 0.55F) {
							vel.y = 0.0F;
						}
					}
					vel.x *= 0.68F;
					vel.z *= 0.68F;
					this.fallAngVel[i] *= 0.55F;
				}
				this.fallAngle[i] += this.fallAngVel[i] * dt;
				this.fallAngVel[i] *= (float) Math.exp(-1.6F * dt);
			}
		}
		this.lastUpdateSeconds = elapsed;
	}

	/**
	 * Computes one cube's transform for the current time.
	 * For transform animations the position is in player-local space
	 * (feet origin, +Z front). For FALL it is in anchor-local world-aligned
	 * space (origin at the landing spot).
	 *
	 * @param outPos       receives the cube centre
	 * @param outQuat      receives the cube orientation
	 * @param outSize      one-element array receiving the cube edge length
	 * @param outBlockMix  one-element array receiving 0 = pure skin, 1 = pure block texture
	 * @param outSolidColor one-element array receiving the solid ARGB colour,
	 *                      or -1 when the cube is textured
	 */
	public void computeTransform(int index, Vector3f outPos, Quaternionf outQuat, float[] outSize, float[] outBlockMix, int[] outSolidColor) {
		CubeFragment cube = this.field.cubes[index];
		outSolidColor[0] = cube.solidColor;
		if (this.kind == Kind.FALL) {
			computeFallTransform(index, cube, outPos, outQuat, outSize, outBlockMix);
			return;
		}
		if (this.kind == Kind.SWARM) {
			computeSwarmTransform(cube, outPos, outQuat, outSize, outBlockMix);
			return;
		}
		if (this.kind == Kind.BOAT) {
			computeBoatTransform(index, outPos, outQuat, outSize, outBlockMix);
			return;
		}
		if (this.kind == Kind.WATER_IN || this.kind == Kind.WATER_OUT) {
			computeWaterTransform(index, cube, outPos, outQuat, outSize, outBlockMix, outSolidColor);
			return;
		}

		float t = progress();
		float s = cube.stagger;
		boolean toBlock = this.kind == Kind.TO_BLOCK;
		Vector3f from = toBlock ? cube.skinPos : cube.blockPos;
		Vector3f to = toBlock ? cube.blockPos : cube.skinPos;

		float gatherStart = 0.22F + 0.16F * s;
		float gatherEnd = 0.72F + 0.16F * s;
		float explodeEnd = 0.32F;

		// Stage 1+2: explode outward, then gather into the target arrangement.
		Vector3f explodePoint = new Vector3f(from).fma(cube.explodeDistance, cube.explodeDir);
		if (t < gatherStart) {
			float p = Easing.easeOutCubic(t / explodeEnd);
			outPos.set(from).lerp(explodePoint, p);
		} else {
			float startP = Easing.easeOutCubic(Math.min(1.0F, gatherStart / explodeEnd));
			Vector3f startPoint = new Vector3f(from).lerp(explodePoint, startP);
			float p = Easing.easeInOutCubic((t - gatherStart) / (gatherEnd - gatherStart));
			outPos.set(startPoint).lerp(to, p);
		}

		// Rotation: spin up while exploding, settle axis-aligned (multiples of 90°) when gathered.
		float spin = cube.spinQuarterTurns * (float) (Math.PI / 2.0);
		float angle = spin * Easing.easeOutCubic(t / 0.78F);
		outQuat.rotateAxis(angle, cube.spinAxis.x(), cube.spinAxis.y(), cube.spinAxis.z());

		float fromSize = toBlock ? cube.skinSize : cube.blockSize;
		float toSize = toBlock ? cube.blockSize : cube.skinSize;
		float gatherP = Easing.easeInOutCubic((t - gatherStart) / (gatherEnd - gatherStart));
		outSize[0] = Easing.lerp(fromSize, toSize, gatherP);

		// Stage 3: texture morph.
		float morph = Easing.smoothstep(t, 0.55F + 0.12F * s, 0.85F + 0.10F * s);
		outBlockMix[0] = toBlock ? morph : 1.0F - morph;
	}

	private void computeSwarmTransform(CubeFragment cube, Vector3f outPos, Quaternionf outQuat, float[] outSize, float[] outBlockMix) {
		float t = elapsedSeconds();
		float wobble = 0.018F + 0.014F * (float) Math.sin(t * 2.1F + cube.stagger * 12.56F);
		outPos.set(cube.skinPos).fma(wobble, cube.explodeDir);
		outPos.y += (float) Math.sin(t * 1.6F + cube.stagger * 9.0F) * 0.012F;
		outQuat.rotateAxis(
			(float) Math.sin(t * 0.8F + cube.stagger * 20.0F) * 0.10F,
			cube.spinAxis.x(), cube.spinAxis.y(), cube.spinAxis.z());
		outSize[0] = cube.skinSize * (1.0F + 0.03F * (float) Math.sin(t * 2.1F + cube.stagger * 12.56F));
		outBlockMix[0] = 0.0F;
	}

	private void computeBoatTransform(int index, Vector3f outPos, Quaternionf outQuat, float[] outSize, float[] outBlockMix) {
		CubeFragment cube = this.field.cubes[index];
		float paddle = this.boatPaddle[index];
		if (paddle != 0.0F) {
			// Paddles row in a fore-aft circle, faster the quicker the boat moves.
			float angle = elapsedSeconds() * (0.6F + this.frameSpeed * 4.0F) * (float) Math.PI;
			float radius = 0.17F;
			outPos.set(
				paddle * 0.98F,
				0.34F + (float) Math.sin(angle) * radius,
				0.05F + (float) Math.cos(angle) * radius
			);
			outQuat.rotateAxis(angle, 1.0F, 0.0F, 0.0F);
			outSize[0] = 0.2F;
		} else {
			outPos.set(this.boatSlot[index]);
			outPos.y += (float) Math.sin(elapsedSeconds() * 1.8F + cube.stagger * 6.28F) * 0.008F;
			outSize[0] = Math.min(0.24F, Math.max(0.13F, cube.skinSize * 1.7F));
		}
		outBlockMix[0] = 0.0F;
	}

	private void computeWaterTransform(int index, CubeFragment cube, Vector3f outPos, Quaternionf outQuat, float[] outSize, float[] outBlockMix, int[] outSolidColor) {
		boolean pouringIn = this.kind == Kind.WATER_IN;
		float t = progress();
		float s = this.waterStagger[index];
		float start = s * 0.35F;
		float end = 0.55F + s * 0.35F;
		float p = Easing.easeInOutCubic((t - start) / (end - start));
		Vector3f from = pouringIn ? cube.skinPos : this.waterTarget[index];
		Vector3f to = pouringIn ? this.waterTarget[index] : cube.skinPos;
		outPos.set(from).lerp(to, p);
		outPos.y += (float) Math.sin(p * Math.PI) * 0.18F;

		float morph = Easing.smoothstep(t, 0.4F, 0.8F);
		float water = pouringIn ? morph : 1.0F - morph;
		if (water > 0.85F) {
			// Gentle ripple once the puddle has settled.
			outPos.y += (float) Math.sin(elapsedSeconds() * 2.6F + this.waterPhase[index]) * 0.01F;
		}
		outSize[0] = cube.skinSize * 1.2F * (1.0F - 0.5F * water);
		outBlockMix[0] = water;
		if (water > 0.03F) {
			outSolidColor[0] = lerpColorRgb(cube.avgColor, WATER_ARGB, water);
		}
	}

	/** Blends two ARGB colours by RGB (alpha forced opaque — used for solid cubes). */
	private static int lerpColorRgb(int a, int b, float t) {
		int r = (int) (((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
		int g = (int) (((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
		int bl = (int) ((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
		return 0xFF000000 | (r << 16) | (g << 8) | bl;
	}

	private void computeFallTransform(int index, CubeFragment cube, Vector3f outPos, Quaternionf outQuat, float[] outSize, float[] outBlockMix) {
		boolean fromBlock = this.blockState != null;
		outSize[0] = fromBlock ? cube.blockSize : cube.skinSize;
		outBlockMix[0] = fromBlock ? 1.0F : 0.0F;

		float elapsed = this.lastUpdateSeconds;
		float returnStart = this.fallExplode + this.fallHold;

		if (!this.displaced[index]) {
			// Undisplaced cubes never left the body: they always sit at the
			// player's current home offset (following movement and turning).
			computeReturnTarget(cube, fromBlock, outPos);
			return;
		}

		if (elapsed <= returnStart) {
			outPos.set(this.fallPos[index]);
			outQuat.rotateAxis(this.fallAngle[index], cube.spinAxis.x(), cube.spinAxis.y(), cube.spinAxis.z());
		} else {
			float q = Easing.easeInOutCubic((elapsed - returnStart) / this.fallReturn);
			Vector3f target = computeReturnTarget(cube, fromBlock, outPos);
			target.lerp(this.fallReturnFrom[index], 1.0F - q);
			target.y += (float) Math.sin(q * Math.PI) * this.returnArc[index];
			// Ease the spin back to the nearest axis-aligned orientation.
			float quarter = (float) (Math.PI / 2.0);
			float angleTarget = Math.round(this.fallAngle[index] / quarter) * quarter;
			float angle = Easing.lerp(this.fallAngle[index], angleTarget, q);
			outQuat.rotateAxis(angle, cube.spinAxis.x(), cube.spinAxis.y(), cube.spinAxis.z());
		}
	}

	/** Writes the cube's current home position (anchor-local) into {@code out} and returns it. */
	private Vector3f computeReturnTarget(CubeFragment cube, boolean fromBlock, Vector3f out) {
		Vector3f homeLocal = fromBlock ? cube.blockPos : cube.skinPos;
		double cos = Math.cos(Math.toRadians(-this.frameYawDeg));
		double sin = Math.sin(Math.toRadians(-this.frameYawDeg));
		float hx = (float) (homeLocal.x * cos + homeLocal.z * sin);
		float hz = (float) (-homeLocal.x * sin + homeLocal.z * cos);
		out.set(
			(float) (this.framePlayerPos.x - this.anchorPos.x) + hx,
			(float) (this.framePlayerPos.y - this.anchorPos.y) + homeLocal.y,
			(float) (this.framePlayerPos.z - this.anchorPos.z) + hz
		);
		return out;
	}

	/**
	 * Snapshots displaced cube positions when the return phase begins.
	 * Called by the renderer each frame; idempotent after the first call per phase entry.
	 */
	public void captureReturnPositions() {
		if (this.kind != Kind.FALL) {
			return;
		}
		float elapsed = elapsedSeconds();
		if (elapsed >= this.fallExplode && elapsed < this.fallExplode + this.fallHold) {
			for (int i = 0; i < this.field.cubes.length; i++) {
				if (this.displaced[i]) {
					this.fallReturnFrom[i].set(this.fallPos[i]);
				}
			}
		}
	}
}
