package dev.pixelmod.core;

import dev.pixelmod.PixelMod;

import java.util.ArrayList;
import java.util.List;

/**
 * Central registry of PixelMod feature modules.
 *
 * <p>New mechanics are added by creating a new {@link Feature} implementation
 * and registering it here from the mod entrypoints — no existing feature code
 * needs to be touched.</p>
 */
public final class ModCore {

	private final List<Feature> features = new ArrayList<>();

	public void register(Feature feature) {
		this.features.add(feature);
		PixelMod.LOGGER.info("Registered feature: {}", feature.id());
	}

	public void initializeCommon() {
		for (Feature feature : this.features) {
			feature.onInitialize();
		}
	}

	/** Looks up a registered feature by type, or {@code null} when absent. */
	public <T extends Feature> T find(Class<T> type) {
		for (Feature feature : this.features) {
			if (type.isInstance(feature)) {
				return type.cast(feature);
			}
		}
		return null;
	}

	public List<Feature> features() {
		return List.copyOf(this.features);
	}
}
