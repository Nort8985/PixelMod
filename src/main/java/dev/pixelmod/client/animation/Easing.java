package dev.pixelmod.client.animation;

/**
 * Animation easing curves. All functions take a clamped 0..1 progress and are
 * pure functions of time, so animations are frame-rate independent.
 */
public final class Easing {

	private Easing() {
	}

	public static float clamp01(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}

	public static float linear(float t) {
		return clamp01(t);
	}

	public static float easeOutCubic(float t) {
		t = clamp01(t);
		float inv = 1.0F - t;
		return 1.0F - inv * inv * inv;
	}

	public static float easeInCubic(float t) {
		t = clamp01(t);
		return t * t * t;
	}

	public static float easeInOutCubic(float t) {
		t = clamp01(t);
		if (t < 0.5F) {
			return 4.0F * t * t * t;
		}
		float inv = -2.0F * t + 2.0F;
		return 1.0F - (inv * inv * inv) / 2.0F;
	}

	public static float easeOutBack(float t) {
		t = clamp01(t);
		float c1 = 1.70158F;
		float c3 = c1 + 1.0F;
		float inv = t - 1.0F;
		return 1.0F + c3 * inv * inv * inv + c1 * inv * inv;
	}

	public static float easeOutElastic(float t) {
		t = clamp01(t);
		if (t == 0.0F || t == 1.0F) {
			return t;
		}
		float c4 = (2.0F * (float) Math.PI) / 3.0F;
		return (float) (Math.pow(2.0, -10.0 * t) * Math.sin((t * 10.0F - 0.75F) * c4) + 1.0);
	}

	/** Smoothstep between {@code start} and {@code end} (both in 0..1 timeline space). */
	public static float smoothstep(float t, float start, float end) {
		if (end <= start) {
			return t >= end ? 1.0F : 0.0F;
		}
		float local = clamp01((t - start) / (end - start));
		return local * local * (3.0F - 2.0F * local);
	}

	public static float lerp(float a, float b, float t) {
		return a + (b - a) * t;
	}
}
