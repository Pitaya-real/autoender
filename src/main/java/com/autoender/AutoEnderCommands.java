package com.autoender;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/** /autoender ... (giữ đủ lệnh theo đặc tả, thêm gui và setinterval). */
public final class AutoEnderCommands {
    private AutoEnderCommands() {}

    private static void say(CommandContext<FabricClientCommandSource> c, String s) {
        c.getSource().sendFeedback(Text.literal("§d[AutoEnder]§r " + s));
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> d) {
        AutoEnderConfig cfg = AutoEnderClient.CONFIG;
        AutoEnderController ctl = AutoEnderClient.CONTROLLER;

        d.register(literal("autoender")
            .then(literal("toggle").executes(c -> { ctl.toggle(MinecraftClient.getInstance()); return 1; }))

            .then(literal("setfarm")
                .executes(c -> setFarm(c, cfg.farmRadius))
                .then(argument("radius", DoubleArgumentType.doubleArg(1, 128))
                    .executes(c -> setFarm(c, DoubleArgumentType.getDouble(c, "radius")))))

            .then(literal("setchest").executes(c -> {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc.player == null || mc.world == null) return 0;
                if (mc.crosshairTarget instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK) {
                    cfg.chestPos = AutoEnderConfig.Pos.of(b.getBlockPos());
                    cfg.save();
                    say(c, "§aĐã đặt rương tại " + cfg.chestPos + " (" + mc.world.getBlockState(b.getBlockPos()).getBlock().getName().getString() + ")");
                    return 1;
                }
                say(c, "§cHãy nhìn thẳng vào rương rồi chạy lại lệnh.");
                return 0;
            }))

            .then(literal("pricemode")
                .then(literal("market").executes(c -> { cfg.useMarketPrice = true; cfg.save(); say(c, "§aChế độ giá: market (dò giá sàn /ah)"); return 1; }))
                .then(literal("fixed").executes(c -> { cfg.useMarketPrice = false; cfg.save(); say(c, "§aChế độ giá: fixed (" + AutoEnderController.fmt(cfg.fixedSellPrice) + ")"); return 1; })))

            .then(literal("setprice").then(argument("amount", LongArgumentType.longArg(0)).executes(c -> {
                cfg.fixedSellPrice = LongArgumentType.getLong(c, "amount"); cfg.save();
                say(c, "§aGiá cố định: " + AutoEnderController.fmt(cfg.fixedSellPrice)); return 1; })))

            .then(literal("setundercut").then(argument("amount", LongArgumentType.longArg(0)).executes(c -> {
                cfg.undercutAmount = LongArgumentType.getLong(c, "amount"); cfg.save();
                say(c, "§aMức giảm giá: " + AutoEnderController.fmt(cfg.undercutAmount)); return 1; })))

            .then(literal("setmin").then(argument("amount", LongArgumentType.longArg(0)).executes(c -> {
                cfg.minFloorPrice = LongArgumentType.getLong(c, "amount"); cfg.save();
                say(c, "§aGiá sàn tối thiểu: " + AutoEnderController.fmt(cfg.minFloorPrice)); return 1; })))

            .then(literal("setinterval").then(argument("ticks", IntegerArgumentType.integer(20)).executes(c -> {
                cfg.farmCheckIntervalTicks = IntegerArgumentType.getInteger(c, "ticks"); cfg.save();
                say(c, "§aChu kỳ kiểm tra rương: " + cfg.farmCheckIntervalTicks + " tick"); return 1; })))

            .then(literal("food")
                .then(literal("eat")
                    .then(literal("on").executes(c -> { cfg.autoEat = true; cfg.save(); say(c, "§aTự ăn khi đói: BẬT"); return 1; }))
                    .then(literal("off").executes(c -> { cfg.autoEat = false; cfg.save(); say(c, "§aTự ăn khi đói: TẮT"); return 1; })))
                .then(literal("buy")
                    .then(literal("on").executes(c -> { cfg.autoBuyFood = true; cfg.save(); say(c, "§aTự mua thịt /ah: BẬT"); return 1; }))
                    .then(literal("off").executes(c -> { cfg.autoBuyFood = false; cfg.save(); say(c, "§aTự mua thịt /ah: TẮT"); return 1; })))
                .then(literal("hunger").then(argument("level", IntegerArgumentType.integer(0, 19)).executes(c -> {
                    cfg.hungerThreshold = IntegerArgumentType.getInteger(c, "level"); cfg.save();
                    say(c, "§aĂn khi mức đói ≤ " + cfg.hungerThreshold + "/20"); return 1; })))
                .then(literal("stock").then(argument("count", IntegerArgumentType.integer(0, 2304)).executes(c -> {
                    cfg.foodBuyBelow = IntegerArgumentType.getInteger(c, "count"); cfg.save();
                    say(c, "§aMua thịt khi trong túi còn ≤ " + cfg.foodBuyBelow + " miếng"); return 1; })))
                .then(literal("command").then(argument("text", StringArgumentType.greedyString()).executes(c -> {
                    cfg.foodSearchCommand = StringArgumentType.getString(c, "text"); cfg.sanitize(); cfg.save();
                    say(c, "§aLệnh tìm thịt: /" + cfg.foodSearchCommand); return 1; }))))

            .then(literal("status").executes(c -> {
                for (String l : ctl.statusLines()) say(c, l);
                return 1;
            }))

            .then(literal("resetstats").executes(c -> { ctl.resetStats(); say(c, "§aĐã reset thống kê (thời gian, tiền, số lần bán)."); return 1; }))

            .then(literal("hud").executes(c -> {
                cfg.hudEnabled = !cfg.hudEnabled; cfg.save();
                say(c, "§aBảng theo dõi: " + (cfg.hudEnabled ? "BẬT" : "TẮT")); return 1; }))

            .then(literal("gui").executes(c -> { AutoEnderClient.openGuiNextTick = true; return 1; }))
        );
    }

    private static int setFarm(CommandContext<FabricClientCommandSource> c, double radius) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return 0;
        AutoEnderConfig cfg = AutoEnderClient.CONFIG;
        cfg.farmPos = AutoEnderConfig.Pos.of(mc.player.getBlockPos());
        cfg.farmRadius = radius;
        cfg.save();
        say(c, "§aĐã đặt tâm farm tại " + cfg.farmPos + ", bán kính " + radius);
        return 1;
    }
}
