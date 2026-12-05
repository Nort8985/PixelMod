package dev.pixelmod.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.pixelmod.PixelMod;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Persistent PixelMod configuration, stored as JSON in {@code config/pixelmod.json}.
 *
 * <p>The same file is read on the client and on a dedicated server. Fields that
 * describe purely local preferences (durations, quality, first-person mode) are
 * only honoured on the client that sends them; the fall-detector fields
 * ({@link #fallDisintegrationEnabled}, {@link #minFallHeight}) are honoured by
 * the server that authoritatively detects landings.</p>
 */
public final class PixelModConfig {

	/** Granularity of the disintegration cubes, in skin texels. */
	public enum Quality {
		LOW(4),
		MEDIUM(2),
		HIGH(1);

		public final int cellPx;

		Quality(int cellPx) {
			this.cellPx = cellPx;
		}

		public Quality next() {
			Quality[] values = values();
			return values[(ordinal() + 1) % values.length];
		}
	}

	/** What the local player sees of their own transformed shape in first person. */
	public enum FirstPersonMode {
		HIDDEN,
		BLOCK_IN_FRONT;

		public FirstPersonMode next() {
			FirstPersonMode[] values = values();
			return values[(ordinal() + 1) % values.length];
		}
	}

	// --- Fall disintegration -------------------------------------------------
	public boolean fallDisintegrationEnabled = true;
	/** Multiplier (0.5 .. 2.0) applied to fall-effect strength. Client-local visual scale. */
	public double fallIntensity = 1.0;
	/** Minimum fall distance (blocks) that triggers the effect. Server-side threshold. */
	public double minFallHeight = 3.0;

	// --- Transformation --------------------------------------------------------
	public int transformDurationMs = 1600;
	public int untransformDurationMs = 1400;

	// --- Voxel power (V key) -----------------------------------------------------
	/** Teleport-to-looked-at-spot ability of the power. Server-honoured. */
	public boolean teleportEnabled = true;
	/** Water puddle form (B key with a water bucket). Server-honoured. */
	public boolean waterFormEnabled = true;
	/** Right-click a mob to morph into it. Server-honoured. */
	public boolean mobMorphEnabled = true;
	/** Automatic boat form on water. Server-honoured. */
	public boolean boatFormEnabled = true;
	/** Cube-form wall climbing and ceiling sticking. Server-honoured. */
	public boolean climbEnabled = true;

	// --- Rendering -------------------------------------------------------------
	public Quality quality = Quality.HIGH;
	public boolean showOtherPlayersEffects = true;
	public FirstPersonMode firstPersonMode = FirstPersonMode.HIDDEN;
	public boolean soundEnabled = true;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("pixelmod.json");
	}

	public static PixelModConfig load() {
		Path path = file();
		if (Files.isRegularFile(path)) {
			try (Reader reader = Files.newBufferedReader(path)) {
				PixelModConfig loaded = GSON.fromJson(reader, PixelModConfig.class);
				if (loaded != null) {
					loaded.clamp();
					return loaded;
				}
			} catch (IOException | RuntimeException e) {
				PixelMod.LOGGER.warn("Failed to load PixelMod config, using defaults", e);
			}
		}
		PixelModConfig defaults = new PixelModConfig();
		defaults.save();
		return defaults;
	}

	public void save() {
		Path path = file();
		try (Writer writer = Files.newBufferedWriter(path)) {
			GSON.toJson(this, writer);
		} catch (IOException e) {
			PixelMod.LOGGER.warn("Failed to save PixelMod config", e);
		}
	}

	private void clamp() {
		this.fallIntensity = clamp(this.fallIntensity, 0.5, 2.0);
		this.minFallHeight = clamp(this.minFallHeight, 2.0, 10.0);
		this.transformDurationMs = (int) clamp(this.transformDurationMs, 400, 4000);
		this.untransformDurationMs = (int) clamp(this.untransformDurationMs, 400, 4000);
		if (this.quality == null) {
			this.quality = Quality.HIGH;
		}
		if (this.firstPersonMode == null) {
			this.firstPersonMode = FirstPersonMode.HIDDEN;
		}
	}

	private static double clamp(double value, double min, double max) {
		return Math.max(min, Math.min(max, value));
	}
}
