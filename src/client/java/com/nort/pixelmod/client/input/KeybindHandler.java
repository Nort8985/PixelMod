package com.nort.pixelmod.client.input;

import com.nort.pixelmod.client.net.ClientNetworking;
import com.nort.pixelmod.core.PixelAttachments;
import com.nort.pixelmod.core.PixelForm;
import com.nort.pixelmod.module.KeyActions;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

/**
 * All PixelMod keybinds.
 *
 * <p>Every action is registered as a real vanilla {@link KeyBinding} in its own category, so the
 * player can rebind or unbind it from the vanilla controls screen and no vanilla key is
 * hijacked. Key presses are only <em>intents</em>: they are sent to the server, which decides
 * whether the action is allowed and replicates the resulting state.</p>
 */
public final class KeybindHandler {
    /** Dedicated category so the mod never clashes with vanilla binds. */
    public static final KeyBinding.Category CATEGORY =
            KeyBinding.Category.create(Identifier.of("pixelmod", "main"));

    public static KeyBinding toggleForm;
    public static KeyBinding puddle;
    public static KeyBinding teleport;
    public static KeyBinding cube;
    public static KeyBinding slime;
    public static KeyBinding block;
    public static KeyBinding exitWater;
    public static KeyBinding surface;

    private KeybindHandler() {
    }

    public static void register() {
        toggleForm = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pixelmod.toggle_form", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_V, CATEGORY));
        puddle = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pixelmod.puddle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, CATEGORY));
        teleport = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pixelmod.teleport", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, CATEGORY));
        cube = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pixelmod.cube", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_C, CATEGORY));
        slime = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pixelmod.slime", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY));
        block = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pixelmod.block", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_X, CATEGORY));
        exitWater = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pixelmod.exit_water", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_SHIFT, CATEGORY));
        surface = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.pixelmod.surface", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_H, CATEGORY));
    }

    /** Called once per client tick. */
    public static void tick(MinecraftClient client) {
        while (toggleForm.wasPressed()) {
            send(KeyActions.TOGGLE_ABILITY);
        }
        while (puddle.wasPressed()) {
            send(KeyActions.TOGGLE_PUDDLE);
        }
        while (teleport.wasPressed()) {
            send(KeyActions.TELEPORT);
        }
        while (cube.wasPressed()) {
            send(KeyActions.TOGGLE_CUBE);
        }
        while (slime.wasPressed()) {
            send(KeyActions.TOGGLE_SLIME);
        }
        while (block.wasPressed()) {
            send(KeyActions.TOGGLE_BLOCK);
        }
        while (surface.wasPressed()) {
            send(KeyActions.SURFACE);
        }
        // Shift while inside a water form leaves it and lets the player sink like vanilla.
        if (exitWater.isPressed() && client.player != null) {
            PixelForm form = PixelAttachments.formOfClient(client.player.getId());
            if (form == PixelForm.BOAT || form == PixelForm.PUDDLE) {
                send(KeyActions.LEAVE_WATER_FORM);
            }
        }
    }

    private static void send(KeyActions action) {
        ClientNetworking.sendAction(action.id());
    }
}
