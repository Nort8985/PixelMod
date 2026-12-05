package dev.pixelmod.client.render;

import dev.pixelmod.client.animation.Easing;
import net.minecraft.block.BlockState;
import org.joml.Quaternionf;
import org.joml.Vector3f;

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
 */
public final class CubeAnimation {

	public enum Kind {
		TO_BLOCK,
		TO_HUMAN,
		FALL
	}

	public final Kind kind;
	public final CubeField field;
	/** Target block for TO_BLOCK / source block for TO_HUMAN / current form for FALL. */
	public final BlockState blockState;

	private final long startNanos;
	private final long durationNanos;

	// --- Fall physics state (local space, per cube) ---
	private final Vector3f[] fallPos;
	private final Vector3f[] fallVel;
	private final Vector3f[] fallReturnFrom;
	private final float[] fallAngle;
	private final float[] fallAngVel;
	private final boolean[] displaced;
	private float lastUpdateSeconds;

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
		this.lastUpdateSeconds = 0.0F;
		for (int i = 0; i < count; i++) {
			this.fallPos[i] = new Vector3f();
			this.fallVel[i] = new Vector3f();
			this.fallReturnFrom[i] = new Vector3f();
		}
	}

	public static CubeAnimation toBlock(CubeField field, BlockState blockState, int durationMs, long seed) {
		return new CubeAnimation(Kind.TO_BLOCK, field, blockState, durationMs, seed);
	}

	public static CubeAnimation toHuman(CubeField field, BlockState blockState, int durationMs, long seed) {
		return new CubeAnimation(Kind.TO_HUMAN, field, blockState, durationMs, seed);
	}

	/**
	 * Creates a fall-disintegration animation. {@code intensity} is 0..~1.5
	 * (fall height mapped by the caller, scaled by config).
	 */
	public static CubeAnimation fall(CubeField field, BlockState blockState, float intensity, long seed) {
		float clamped = Math.max(0.08F, Math.min(1.6F, intensity));
		long durationMs = (long) ((0.55F + 0.85F * clamped + 0.25F + 1.05F * clamped + 0.7F) * 1000.0F);
		CubeAnimation anim = new CubeAnimation(Kind.FALL, field, blockState, durationMs, seed);
		anim.initFallPhysics(clamped, seed);
		return anim;
	}

	private void initFallPhysics(float intensity, long seed) {
		// Phase durations are stored in seconds; total durationMs was derived from the same values.
		float explode = 0.55F + 0.85F * intensity;
		float hold = 0.25F + 1.05F * intensity;
		setFallDurations(explode, hold, 0.7F);

		Random random = new Random(seed);
		float displacedFraction = Math.min(1.0F, 0.18F + 0.82F * intensity);
		for (int i = 0; i < this.field.cubes.length; i++) {
			CubeFragment cube = this.field.cubes[i];
			boolean fromBlock = this.blockState != null;
			Vector3f home = fromBlock ? cube.blockPos : cube.skinPos;
			this.fallPos[i].copy(home);
			this.fallReturnFrom[i].copy(home);
			this.displaced[i] = random.nextFloat() < displacedFraction;
			if (this.displaced[i]) {
				Vector3f dir = new Vector3f(
					random.nextFloat() - 0.5F,
					random.nextFloat() * 0.9F - 0.15F,
					random.nextFloat() - 0.5F
				).normalize();
				float speed = (0.6F + random.nextFloat() * 2.2F) * (0.35F + intensity);
				this.fallVel[i].copy(dir).multiply(speed);
				this.fallAngVel[i] = (random.nextFloat() - 0.5F) * 2.0F * (2.0F + intensity * 6.0F);
				this.fallAngle[i] = 0.0F;
			}
		}
	}

	private void setFallDurations(float explode, float hold, float ret) {
		this.fallExplode = explode;
		this.fallHold = hold;
		this.fallReturn = ret;
	}

	// Fall phase durations in seconds (set once by initFallPhysics).
	private float fallExplode;
	private float fallHold;
	private float fallReturn;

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
		if (this.kind == Kind.FALL) {
			return false;
		}
		return t > 0.45F && t < 0.95F;
	}

	/** Advances fall physics by the real frame delta. No-op for transform animations. */
	public void update(float deltaSeconds) {
		if (this.kind != Kind.FALL) {
			return;
		}
		float dt = Math.min(deltaSeconds, 0.05F);
		float elapsed = elapsedSeconds();
		float damping = (float) Math.exp(-2.3F * dt);

		for (int i = 0; i < this.field.cubes.length; i++) {
			if (!this.displaced[i]) {
				continue;
			}
			if (elapsed < this.fallExplode) {
				this.fallVel[i].multiply(damping);
				this.fallVel[i].y -= 1.6F * dt; // gentle visual gravity
				this.fallPos[i].addScaled(this.fallVel[i], dt);
				if (this.fallPos[i].y < 0.03F) {
					this.fallPos[i].y = 0.03F;
					this.fallVel[i].y = Math.abs(this.fallVel[i].y) * 0.25F;
				}
				this.fallAngle[i] += this.fallAngVel[i] * dt * damping;
			} else if (elapsed < this.fallExplode + this.fallHold) {
				if (this.fallReturnFrom[i].distanceSquared(this.fallPos[i]) > 0.0F
					&& this.fallVel[i].lengthSquared() > 0.0001F) {
					this.fallVel[i].multiply(damping);
					this.fallPos[i].addScaled(this.fallVel[i], dt);
				}
			}
		}
		this.lastUpdateSeconds = elapsed;
	}

	/**
	 * Computes one cube's world-local transform for the current time.
	 *
	 * @param outPos       receives the cube centre (meters, player-local space)
	 * @param outQuat      receives the cube orientation
	 * @param outSize      one-element array receiving the cube edge length
	 * @param outBlockMix  one-element array receiving 0 = pure skin, 1 = pure block texture
	 */
	public void computeTransform(int index, Vector3f outPos, Quaternionf outQuat, float[] outSize, float[] outBlockMix) {
		CubeFragment cube = this.field.cubes[index];
		if (this.kind == Kind.FALL) {
			computeFallTransform(index, cube, outPos, outQuat, outSize, outBlockMix);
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
		Vector3f explodePoint = new Vector3f(from).addScaled(cube.explodeDir, cube.explodeDistance);
		if (t < gatherStart) {
			float p = Easing.easeOutCubic(t / explodeEnd);
			outPos.copy(from).lerp(explodePoint, p);
		} else {
			float startP = Easing.easeOutCubic(Math.min(1.0F, gatherStart / explodeEnd));
			Vector3f startPoint = new Vector3f(from).lerp(explodePoint, startP);
			float p = Easing.easeInOutCubic((t - gatherStart) / (gatherEnd - gatherStart));
			outPos.copy(startPoint).lerp(to, p);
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

	private void computeFallTransform(int index, CubeFragment cube, Vector3f outPos, Quaternionf outQuat, float[] outSize, float[] outBlockMix) {
		boolean fromBlock = this.blockState != null;
		Vector3f home = fromBlock ? cube.blockPos : cube.skinPos;
		outSize[0] = fromBlock ? cube.blockSize : cube.skinSize;
		outBlockMix[0] = fromBlock ? 1.0F : 0.0F;

		if (!this.displaced[index]) {
			outPos.copy(home);
			return;
		}

		float elapsed = this.lastUpdateSeconds;
		float returnStart = this.fallExplode + this.fallHold;
		if (elapsed <= returnStart) {
			outPos.copy(this.fallPos[index]);
			outQuat.rotateAxis(this.fallAngle[index], cube.spinAxis.x(), cube.spinAxis.y(), cube.spinAxis.z());
		} else {
			float q = Easing.easeInOutCubic((elapsed - returnStart) / this.fallReturn);
			outPos.copy(this.fallReturnFrom[index]).lerp(home, q);
			// Ease the spin back to the nearest axis-aligned orientation.
			float quarter = (float) (Math.PI / 2.0);
			float target = Math.round(this.fallAngle[index] / quarter) * quarter;
			float angle = Easing.lerp(this.fallAngle[index], target, q);
			outQuat.rotateAxis(angle, cube.spinAxis.x(), cube.spinAxis.y(), cube.spinAxis.z());
		}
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
					this.fallReturnFrom[i].copy(this.fallPos[i]);
				}
			}
		}
	}
}
