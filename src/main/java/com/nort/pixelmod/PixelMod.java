package com.nort.pixelmod;

import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Common (both sides) entrypoint of PixelMod. */
public final class PixelMod implements ModInitializer {
	public static final String MOD_ID = "pixelmod";
	public static final Logger LOGGER = LoggerFactory.getLogger("PixelMod");

	public static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		LOGGER.info("[PixelMod] common bootstrap");
	}
}
