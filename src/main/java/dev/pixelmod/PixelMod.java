package dev.pixelmod;

import dev.pixelmod.config.PixelModConfig;
import dev.pixelmod.core.ModCore;
import dev.pixelmod.features.blocktransformation.BlockTransformationFeature;
import dev.pixelmod.features.falldisintegration.FallDisintegrationFeature;
import dev.pixelmod.features.power.PowerFeature;
import dev.pixelmod.network.Payloads;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * PixelMod common entrypoint.
 *
 * <p>This class only wires the shared infrastructure (config, payload types,
 * feature registry). Gameplay mechanics live in feature modules under
 * {@code dev.pixelmod.features}; all rendering lives on the client.</p>
 */
public final class PixelMod implements ModInitializer {

	public static final String MOD_ID = "pixelmod";
	public static final Logger LOGGER = LoggerFactory.getLogger("PixelMod");

	public static PixelModConfig config;

	private static final ModCore CORE = new ModCore();

	public static ModCore core() {
		return CORE;
	}

	@Override
	public void onInitialize() {
		config = PixelModConfig.load();
		Payloads.register();

		CORE.register(new BlockTransformationFeature());
		CORE.register(new FallDisintegrationFeature());
		CORE.register(new PowerFeature());
		CORE.initializeCommon();

		LOGGER.info("PixelMod initialized ({} features)", CORE.features().size());
	}
}
