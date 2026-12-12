package com.autoender;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public class AutoEnderClient implements ClientModInitializer {
    public static AutoEnderConfig CONFIG;
    public static AutoEnderController CONTROLLER;
    public static boolean openGuiNextTick = false;

    private static KeyBinding toggleKey;
    private static KeyBinding guiKey;

    @Override
    public void onInitializeClient() {
        CONFIG = AutoEnderConfig.load();
        CONTROLLER = new AutoEnderController(CONFIG);

        KeyBinding.Category cat = KeyBinding.Category.create(Identifier.of("autoender", "main"));
        toggleKey = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key.autoender.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, cat));
        guiKey = KeyBindingHelper.registerKeyBinding(
                new KeyBinding("key.autoender.gui", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, cat));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                AutoEnderCommands.register(dispatcher));

        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);

        // Tin nhắn hệ thống (không phải actionbar) và tin "chat" không có người gửi mới được tin để đếm tiền bán
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> CONTROLLER.onServerMessage(message.getString(), !overlay));
        ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, ts) -> CONTROLLER.onServerMessage(message.getString(), sender == null));

        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, Identifier.of("autoender", "hud"),
                (context, tickCounter) -> AutoEnderHud.render(context));
    }

    private void onTick(MinecraftClient mc) {
        while (toggleKey.wasPressed()) CONTROLLER.toggle(mc);
        while (guiKey.wasPressed()) {
            if (mc.player != null && mc.currentScreen == null) mc.setScreen(new AutoEnderScreen(null));
        }
        if (openGuiNextTick) {
            openGuiNextTick = false;
            if (mc.player != null) mc.setScreen(new AutoEnderScreen(null));
        }
        CONTROLLER.tick(mc);
    }
}
