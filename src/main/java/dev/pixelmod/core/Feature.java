package dev.pixelmod.core;

/**
 * A single PixelMod feature module.
 *
 * <p>Every gameplay mechanic lives in its own feature class inside
 * {@code dev.pixelmod.features.<name>}. Features register their common/server
 * hooks from {@link #onInitialize()}; client-only behaviour lives in a
 * matching client class (see {@code dev.pixelmod.client}) so that a dedicated
 * server never loads client-only classes.</p>
 */
public interface Feature {

	/** Short unique id, e.g. {@code "block_transformation"}. */
	String id();

	/** Register common and server-side hooks. Called on both physical sides. */
	void onInitialize();
}
