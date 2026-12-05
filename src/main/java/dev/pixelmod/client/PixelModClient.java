package dev.pixelmod.client;

import dev.pixelmod.PixelMod;
import dev.pixelmod.client.screen.PixelModConfigScreen;
import dev.pixelmod.network.Payloads;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/**
 * PixelMod client entrypoint: transform keybind, payload receivers, render
 * hook, per-frame visual updates and the {@code /pixelmod} client commands.
 */
public final class PixelModClient implements ClientModInitializer {

	public static KeyBinding transformKey;
	public static KeyBinding powerKey;
	public static KeyBinding waterKey;
	public static KeyBinding teleportKey;

	@Override
	public void onInitializeClient() {
		// Transform key (default: G), rebindable in the vanilla controls screen.
		KeyBinding.Category category = KeyBinding.Category.create(Identifier.of(PixelMod.MOD_ID, "main"));
		transformKey = KeyBindingHelper.registerKeyBinding(
			new KeyBinding("key.pixelmod.transform", InputUtil.GLFW_KEY_G, category)
		);
		powerKey = KeyBindingHelper.registerKeyBinding(
			new KeyBinding("key.pixelmod.power", InputUtil.GLFW_KEY_V, category)
		);
		waterKey = KeyBindingHelper.registerKeyBinding(
			new KeyBinding("key.pixelmod.water", InputUtil.GLFW_KEY_B, category)
		);
		teleportKey = KeyBindingHelper.registerKeyBinding(
			new KeyBinding("key.pixelmod.teleport", InputUtil.GLFW_KEY_R, category)
		);

		ClientPlayNetworking.registerGlobalReceiver(
			Payloads.TransformState.ID,
			(payload, context) -> ClientVisualManager.INSTANCE.onTransformState(payload)
		);
		ClientPlayNetworking.registerGlobalReceiver(
			Payloads.FallDisintegrate.ID,
			(payload, context) -> ClientVisualManager.INSTANCE.onFallDisintegrate(payload)
		);
		ClientPlayNetworking.registerGlobalReceiver(
			Payloads.PowerState.ID,
			(payload, context) -> ClientVisualManager.INSTANCE.onPowerState(payload)
		);

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (transformKey.wasPressed()) {
				ClientVisualManager.INSTANCE.tryToggle(client);
			}
			while (powerKey.wasPressed()) {
				ClientVisualManager.INSTANCE.tryPowerToggle(client);
			}
			while (waterKey.wasPressed()) {
				ClientVisualManager.INSTANCE.tryWaterToggle(client);
			}
			while (teleportKey.wasPressed()) {
				ClientVisualManager.INSTANCE.tryTeleport(client);
			}
			ClientVisualManager.INSTANCE.tick(client);
		});

		WorldRenderEvents.AFTER_ENTITIES.register(context -> ClientVisualManager.INSTANCE.render(context));

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientVisualManager.INSTANCE.clearAll());

		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			if (PixelMod.config != null) {
				PixelMod.config.save();
			}
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			dispatcher.register(literal("pixelmod")
				.then(literal("config").executes(context -> {
					context.getSource().getClient().execute(
						() -> context.getSource().getClient().setScreen(new PixelModConfigScreen(null))
					);
					return 1;
				}))
				.then(literal("toggle").executes(context -> {
					context.getSource().getClient().execute(
						() -> ClientVisualManager.INSTANCE.tryToggle(context.getSource().getClient())
					);
					return 1;
				})));
		});
	}
}
