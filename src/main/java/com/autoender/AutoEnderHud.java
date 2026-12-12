package com.autoender;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

import java.util.List;

/** Bảng theo dõi thời gian thực ở góc trên bên trái màn hình. */
public final class AutoEnderHud {
    private AutoEnderHud() {}

    public static void render(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || !AutoEnderClient.CONFIG.hudEnabled) return;
        if (mc.options.hudHidden || mc.currentScreen instanceof AutoEnderScreen) return;
        TextRenderer tr = mc.textRenderer;
        List<String> lines = AutoEnderClient.CONTROLLER.hudLines();
        int w = 0;
        for (String l : lines) w = Math.max(w, tr.getWidth(l));
        int x = 4, y = 4, lh = tr.fontHeight + 2;
        ctx.fill(x - 2, y - 2, x + w + 3, y + lines.size() * lh, 0x90000000);
        for (int i = 0; i < lines.size(); i++)
            ctx.drawTextWithShadow(tr, lines.get(i), x, y + i * lh, 0xFFFFFFFF);
    }
}
