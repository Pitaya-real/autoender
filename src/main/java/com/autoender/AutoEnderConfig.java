package com.autoender;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Cấu hình lưu tại config/autoender/config.json */
public class AutoEnderConfig {
    public static class Pos {
        public int x, y, z;
        public Pos() {}
        public Pos(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
        public static Pos of(BlockPos p) { return new Pos(p.getX(), p.getY(), p.getZ()); }
        public BlockPos toBlockPos() { return new BlockPos(x, y, z); }
        @Override public String toString() { return x + " " + y + " " + z; }
    }

    public boolean enabled = false;
    public Pos farmPos = null;
    public double farmRadius = 6.0;
    public Pos chestPos = null;
    public boolean useMarketPrice = true;
    public long fixedSellPrice = 1500;
    public long undercutAmount = 500;
    public long minFloorPrice = 1000;
    public int actionTickDelay = 5;
    public int guiLoadWaitTicks = 20;
    public int stateTimeoutTicks = 600;
    public int farmCheckIntervalTicks = 6000;
    public boolean hudEnabled = true;
    public boolean autoEat = true;                          // tự ăn khi đói
    public int hungerThreshold = 9;                         // ăn khi mức đói <= số này (9 = dưới nửa thanh)
    public boolean autoBuyFood = true;                      // tự mua thịt trên /ah
    public int foodBuyBelow = 10;                           // mua khi số thịt trong túi <= số này
    public String foodSearchCommand = "ah cooked porkchop"; // lệnh mở /ah tìm thịt (không có dấu /)

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("autoender").resolve("config.json");
    }

    public static AutoEnderConfig load() {
        AutoEnderConfig c = null;
        try {
            Path p = path();
            if (Files.exists(p)) c = GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), AutoEnderConfig.class);
        } catch (Exception e) {
            System.err.println("[AutoEnder] Không đọc được config, dùng mặc định: " + e);
        }
        if (c == null) c = new AutoEnderConfig();
        c.sanitize();
        c.save();
        return c;
    }

    public void save() {
        try {
            Path p = path();
            Files.createDirectories(p.getParent());
            Files.writeString(p, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[AutoEnder] Không lưu được config: " + e);
        }
    }

    public void sanitize() {
        farmRadius = Math.max(1.0, Math.min(128.0, farmRadius));
        fixedSellPrice = Math.max(0, fixedSellPrice);
        undercutAmount = Math.max(0, undercutAmount);
        minFloorPrice = Math.max(0, minFloorPrice);
        actionTickDelay = Math.max(1, actionTickDelay);
        guiLoadWaitTicks = Math.max(0, guiLoadWaitTicks);
        stateTimeoutTicks = Math.max(20, stateTimeoutTicks);
        farmCheckIntervalTicks = Math.max(20, farmCheckIntervalTicks);
        hungerThreshold = Math.max(0, Math.min(19, hungerThreshold));
        foodBuyBelow = Math.max(0, foodBuyBelow);
        if (foodSearchCommand == null || foodSearchCommand.trim().isEmpty()) foodSearchCommand = "ah cooked porkchop";
        foodSearchCommand = foodSearchCommand.trim();
        while (foodSearchCommand.startsWith("/")) foodSearchCommand = foodSearchCommand.substring(1).trim();
    }

    public AutoEnderConfig copy() { return GSON.fromJson(GSON.toJson(this), AutoEnderConfig.class); }

    /** Chép mọi thiết lập (trừ enabled) từ bản nháp. */
    public void applyFrom(AutoEnderConfig d) {
        farmPos = d.farmPos; farmRadius = d.farmRadius; chestPos = d.chestPos;
        useMarketPrice = d.useMarketPrice; fixedSellPrice = d.fixedSellPrice;
        undercutAmount = d.undercutAmount; minFloorPrice = d.minFloorPrice;
        actionTickDelay = d.actionTickDelay; guiLoadWaitTicks = d.guiLoadWaitTicks;
        stateTimeoutTicks = d.stateTimeoutTicks; farmCheckIntervalTicks = d.farmCheckIntervalTicks;
        hudEnabled = d.hudEnabled;
        autoEat = d.autoEat; hungerThreshold = d.hungerThreshold;
        autoBuyFood = d.autoBuyFood; foodBuyBelow = d.foodBuyBelow; foodSearchCommand = d.foodSearchCommand;
        sanitize();
    }

    public boolean sameSettings(AutoEnderConfig o) {
        AutoEnderConfig a = copy(), b = o.copy();
        a.enabled = false; b.enabled = false;
        return GSON.toJson(a).equals(GSON.toJson(b));
    }
}
