package dev.pixelmod.client.screen;

import dev.pixelmod.PixelMod;
import dev.pixelmod.config.PixelModConfig;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.option.KeybindsScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;
import org.jetbrains.annotations.Nullable;

/**
 * PixelMod settings screen, opened with {@code /pixelmod config}.
 * All values are written back to {@code config/pixelmod.json} on close.
 * The transform key itself is rebound in the vanilla controls screen.
 */
public final class PixelModConfigScreen extends Screen {

	private static final int ROW_WIDTH = 310;
	private static final int ROW_HEIGHT = 22;

	private final Screen parent;

	public PixelModConfigScreen(@Nullable Screen parent) {
		super(Text.translatable("screen.pixelmod.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		PixelModConfig config = PixelMod.config;
		int left = (this.width - ROW_WIDTH) / 2;
		int y = this.height / 4;

		this.addDrawableChild(toggleButton(left, y, Text.translatable("screen.pixelmod.fall_enabled", onOff(config.fallDisintegrationEnabled)),
			button -> {
				config.fallDisintegrationEnabled = !config.fallDisintegrationEnabled;
				button.setMessage(Text.translatable("screen.pixelmod.fall_enabled", onOff(config.fallDisintegrationEnabled)));
			}));
		y += ROW_HEIGHT + 4;

		this.addDrawableChild(new OptionSlider(left, y, ROW_WIDTH, 20,
			() -> Text.translatable("screen.pixelmod.fall_intensity", format(config.fallIntensity, "%.2f")),
			(config.fallIntensity - 0.5) / 1.5,
			value -> config.fallIntensity = 0.5 + value * 1.5));
		y += ROW_HEIGHT + 4;

		this.addDrawableChild(new OptionSlider(left, y, ROW_WIDTH, 20,
			() -> Text.translatable("screen.pixelmod.min_fall", format(config.minFallHeight, "%.1f")),
			(config.minFallHeight - 2.0) / 8.0,
			value -> config.minFallHeight = 2.0 + value * 8.0));
		y += ROW_HEIGHT + 4;

		this.addDrawableChild(new OptionSlider(left, y, ROW_WIDTH, 20,
			() -> Text.translatable("screen.pixelmod.transform_duration", String.valueOf(config.transformDurationMs)),
			(config.transformDurationMs - 400) / 3600.0,
			value -> config.transformDurationMs = 400 + (int) Math.round(value * 3600.0 / 50.0) * 50));
		y += ROW_HEIGHT + 4;

		this.addDrawableChild(new OptionSlider(left, y, ROW_WIDTH, 20,
			() -> Text.translatable("screen.pixelmod.untransform_duration", String.valueOf(config.untransformDurationMs)),
			(config.untransformDurationMs - 400) / 3600.0,
			value -> config.untransformDurationMs = 400 + (int) Math.round(value * 3600.0 / 50.0) * 50));
		y += ROW_HEIGHT + 4;

		this.addDrawableChild(cycleButton(left, y,
			() -> Text.translatable("screen.pixelmod.quality", Text.translatable("screen.pixelmod.quality." + config.quality.name().toLowerCase())),
			button -> {
				config.quality = config.quality.next();
				button.setMessage(Text.translatable("screen.pixelmod.quality", Text.translatable("screen.pixelmod.quality." + config.quality.name().toLowerCase())));
			}));
		y += ROW_HEIGHT + 4;

		this.addDrawableChild(toggleButton(left, y, Text.translatable("screen.pixelmod.other_players", onOff(config.showOtherPlayersEffects)),
			button -> {
				config.showOtherPlayersEffects = !config.showOtherPlayersEffects;
				button.setMessage(Text.translatable("screen.pixelmod.other_players", onOff(config.showOtherPlayersEffects)));
			}));
		y += ROW_HEIGHT + 4;

		this.addDrawableChild(cycleButton(left, y,
			() -> Text.translatable("screen.pixelmod.first_person", Text.translatable("screen.pixelmod.first_person." + config.firstPersonMode.name().toLowerCase())),
			button -> {
				config.firstPersonMode = config.firstPersonMode.next();
				button.setMessage(Text.translatable("screen.pixelmod.first_person", Text.translatable("screen.pixelmod.first_person." + config.firstPersonMode.name().toLowerCase())));
			}));
		y += ROW_HEIGHT + 4;

		this.addDrawableChild(toggleButton(left, y, Text.translatable("screen.pixelmod.sound", onOff(config.soundEnabled)),
			button -> {
				config.soundEnabled = !config.soundEnabled;
				button.setMessage(Text.translatable("screen.pixelmod.sound", onOff(config.soundEnabled)));
			}));
		y += ROW_HEIGHT + 4;

		this.addDrawableChild(toggleButton(left, y, Text.translatable("screen.pixelmod.teleport_enabled", onOff(config.teleportEnabled)),
			button -> {
				config.teleportEnabled = !config.teleportEnabled;
				button.setMessage(Text.translatable("screen.pixelmod.teleport_enabled", onOff(config.teleportEnabled)));
			}));
		y += ROW_HEIGHT + 4;

		this.addDrawableChild(toggleButton(left, y, Text.translatable("screen.pixelmod.water_enabled", onOff(config.waterFormEnabled)),
			button -> {
				config.waterFormEnabled = !config.waterFormEnabled;
				button.setMessage(Text.translatable("screen.pixelmod.water_enabled", onOff(config.waterFormEnabled)));
			}));
		y += ROW_HEIGHT + 4;

		this.addDrawableChild(toggleButton(left, y, Text.translatable("screen.pixelmod.mob_enabled", onOff(config.mobMorphEnabled)),
			button -> {
				config.mobMorphEnabled = !config.mobMorphEnabled;
				button.setMessage(Text.translatable("screen.pixelmod.mob_enabled", onOff(config.mobMorphEnabled)));
			}));
		y += ROW_HEIGHT + 4;

		this.addDrawableChild(toggleButton(left, y, Text.translatable("screen.pixelmod.boat_enabled", onOff(config.boatFormEnabled)),
			button -> {
				config.boatFormEnabled = !config.boatFormEnabled;
				button.setMessage(Text.translatable("screen.pixelmod.boat_enabled", onOff(config.boatFormEnabled)));
			}));
		y += ROW_HEIGHT + 4;

		this.addDrawableChild(toggleButton(left, y, Text.translatable("screen.pixelmod.climb_enabled", onOff(config.climbEnabled)),
			button -> {
				config.climbEnabled = !config.climbEnabled;
				button.setMessage(Text.translatable("screen.pixelmod.climb_enabled", onOff(config.climbEnabled)));
			}));
		y += ROW_HEIGHT + 10;

		this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.pixelmod.keybinds"), button -> {
			if (this.client != null) {
				this.client.setScreen(new KeybindsScreen(this, this.client.options));
			}
		}).dimensions(left, y, (ROW_WIDTH - 4) / 2, 20).build());

		this.addDrawableChild(ButtonWidget.builder(Text.translatable("screen.pixelmod.done"), button -> this.close())
			.dimensions(left + (ROW_WIDTH + 4) / 2, y, (ROW_WIDTH - 4) / 2, 20).build());
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		this.renderBackground(context, mouseX, mouseY, delta);
		context.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, 20, 0xFFFFFFFF);
		super.render(context, mouseX, mouseY, delta);
	}

	@Override
	public void close() {
		PixelMod.config.save();
		if (this.client != null) {
			this.client.setScreen(this.parent);
		}
	}

	private ButtonWidget toggleButton(int x, int y, Text label, ButtonWidget.PressAction onPress) {
		return ButtonWidget.builder(label, onPress).dimensions(x, y, ROW_WIDTH, 20).build();
	}

	private ButtonWidget cycleButton(int x, int y, java.util.function.Supplier<Text> label, ButtonWidget.PressAction onPress) {
		return ButtonWidget.builder(label.get(), onPress).dimensions(x, y, ROW_WIDTH, 20).build();
	}

	private static Text onOff(boolean value) {
		return Text.translatable(value ? "screen.pixelmod.on" : "screen.pixelmod.off");
	}

	private static String format(double value, String pattern) {
		return String.format(java.util.Locale.ROOT, pattern, value);
	}

	/** Small slider adapter: label/value are re-read from the live config. */
	private static final class OptionSlider extends SliderWidget {

		private final java.util.function.Supplier<Text> label;
		private final java.util.function.DoubleConsumer apply;

		OptionSlider(int x, int y, int width, int height, java.util.function.Supplier<Text> label, double value, java.util.function.DoubleConsumer apply) {
			super(x, y, width, height, label.get(), value);
			this.label = label;
			this.apply = apply;
		}

		@Override
		protected void updateMessage() {
			this.setMessage(this.label.get());
		}

		@Override
		protected void applyValue() {
			this.apply.accept(this.value);
			this.updateMessage();
		}
	}
}
