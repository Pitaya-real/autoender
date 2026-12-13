package com.autoender;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Bảng cài đặt: 3 tab (Vị trí / Giá bán / Thời gian). Mọi lệnh /autoender đều có tương đương ở đây. */
public class AutoEnderScreen extends Screen {
    private record Label(String text, int x, int y) {}

    private final Screen parent;
    private final AutoEnderConfig draft;
    private final List<Label> labels = new ArrayList<>();
    private final Set<TextFieldWidget> invalid = new HashSet<>();
    private int tab = 0;
    private String notice = "";
    private long noticeUntil = 0;
    private ButtonWidget toggleBtn, modeBtn, hudBtn;
    private int left, fx, fw;

    public AutoEnderScreen(Screen parent) {
        super(Text.literal("AutoEnder"));
        this.parent = parent;
        this.draft = AutoEnderClient.CONFIG.copy();
    }

    @Override
    protected void init() {
        labels.clear();
        invalid.clear();
        int cw = Math.min(330, width - 16);
        left = (width - cw) / 2;
        int labelW = cw * 45 / 100;
        fx = left + labelW;
        fw = cw - labelW;

        // Tab
        String[] names = {"Vị trí", "Giá bán", "Thời gian", "Thống kê", "Thức ăn"};
        int tw = cw / 5;
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            ButtonWidget b = ButtonWidget.builder(Text.literal(names[i]), btn -> { tab = idx; clearAndInit(); })
                    .dimensions(left + i * tw, 34, tw - 2, 20).build();
            b.active = i != tab;
            addDrawableChild(b);
        }

        int y = 62;
        switch (tab) {
            case 0 -> {
                labels.add(new Label("Tâm farm (X Y Z)", left, y + 6));
                xyz(y, draft.farmPos, p -> draft.farmPos = p);
                y += 24;
                addDrawableChild(ButtonWidget.builder(Text.literal("Lấy vị trí đang đứng"), b -> {
                    MinecraftClient mc = MinecraftClient.getInstance();
                    if (mc.player != null) { draft.farmPos = AutoEnderConfig.Pos.of(mc.player.getBlockPos()); clearAndInit(); }
                }).dimensions(fx, y, fw, 20).build());
                y += 24;
                field("Bán kính farm", y, String.valueOf(draft.farmRadius), s -> {
                    try { double v = Double.parseDouble(s.trim()); if (v < 1 || v > 128) return false; draft.farmRadius = v; return true; }
                    catch (NumberFormatException e) { return false; }
                });
                y += 30;
                labels.add(new Label("Rương (X Y Z)", left, y + 6));
                xyz(y, draft.chestPos, p -> draft.chestPos = p);
                y += 24;
                addDrawableChild(ButtonWidget.builder(Text.literal("Lấy rương đang nhìn"), b -> {
                    MinecraftClient mc = MinecraftClient.getInstance();
                    if (mc.crosshairTarget instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK) {
                        draft.chestPos = AutoEnderConfig.Pos.of(h.getBlockPos());
                        clearAndInit();
                    } else flash("§cHãy nhìn vào rương trước (đóng bảng này, nhìn rương, mở lại).");
                }).dimensions(fx, y, fw, 20).build());
            }
            case 1 -> {
                labels.add(new Label("Chế độ giá", left, y + 6));
                modeBtn = ButtonWidget.builder(modeText(), b -> { draft.useMarketPrice = !draft.useMarketPrice; b.setMessage(modeText()); })
                        .dimensions(fx, y, fw, 20).build();
                addDrawableChild(modeBtn);
                y += 24;
                money("Giá cố định", y, draft.fixedSellPrice, v -> draft.fixedSellPrice = v);
                y += 24;
                money("Mức giảm so với sàn", y, draft.undercutAmount, v -> draft.undercutAmount = v);
                y += 24;
                money("Giá sàn tối thiểu", y, draft.minFloorPrice, v -> draft.minFloorPrice = v);
            }
            case 3 -> {
                addDrawableChild(ButtonWidget.builder(Text.literal("Reset thống kê"), b -> {
                    AutoEnderClient.CONTROLLER.resetStats();
                    flash("§aĐã reset thống kê.");
                }).dimensions(left, 150, cwHalf(), 20).build());
                hudBtn = ButtonWidget.builder(hudText(), b -> {
                    AutoEnderClient.CONFIG.hudEnabled = !AutoEnderClient.CONFIG.hudEnabled;
                    draft.hudEnabled = AutoEnderClient.CONFIG.hudEnabled;
                    AutoEnderClient.CONFIG.save();
                    b.setMessage(hudText());
                }).dimensions(left + cwHalf() + 4, 150, cwHalf(), 20).build();
                addDrawableChild(hudBtn);
            }
            case 4 -> {
                ButtonWidget eatBtn = ButtonWidget.builder(onOff("Tự ăn khi đói", draft.autoEat), b -> {
                    draft.autoEat = !draft.autoEat; b.setMessage(onOff("Tự ăn khi đói", draft.autoEat));
                }).dimensions(left, y, cw, 20).build();
                addDrawableChild(eatBtn);
                y += 24;
                field("Ăn khi đói ≤ (0-19)", y, String.valueOf(draft.hungerThreshold), s -> {
                    try { int v = Integer.parseInt(s.trim()); if (v < 0 || v > 19) return false; draft.hungerThreshold = v; return true; }
                    catch (NumberFormatException e) { return false; }
                });
                y += 24;
                ButtonWidget buyBtn = ButtonWidget.builder(onOff("Tự mua thịt trên /ah", draft.autoBuyFood), b -> {
                    draft.autoBuyFood = !draft.autoBuyFood; b.setMessage(onOff("Tự mua thịt trên /ah", draft.autoBuyFood));
                }).dimensions(left, y, cw, 20).build();
                addDrawableChild(buyBtn);
                y += 24;
                intField("Mua khi còn ≤ (miếng)", y, draft.foodBuyBelow, 0, v -> draft.foodBuyBelow = v);
                y += 24;
                field("Lệnh tìm thịt (không /)", y, draft.foodSearchCommand, s -> {
                    String t = s.trim();
                    if (t.isEmpty()) return false;
                    draft.foodSearchCommand = t;
                    return true;
                });
            }
            default -> {
                intField("Delay mỗi thao tác (tick)", y, draft.actionTickDelay, 1, v -> draft.actionTickDelay = v);
                y += 24;
                intField("Chờ GUI tải (tick)", y, draft.guiLoadWaitTicks, 0, v -> draft.guiLoadWaitTicks = v);
                y += 24;
                intField("Timeout 1 trạng thái (tick)", y, draft.stateTimeoutTicks, 20, v -> draft.stateTimeoutTicks = v);
                y += 24;
                intField("Chu kỳ kiểm tra rương (tick)", y, draft.farmCheckIntervalTicks, 20, v -> draft.farmCheckIntervalTicks = v);
            }
        }

        // Hàng nút dưới
        int by = height - 26, bw = cw / 3;
        toggleBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Bật/Tắt"), b -> {
            AutoEnderClient.CONTROLLER.toggle(MinecraftClient.getInstance());
        }).dimensions(left, by, bw - 2, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Lưu"), b -> save()).dimensions(left + bw, by, bw - 2, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Đóng"), b -> close()).dimensions(left + 2 * bw, by, bw - 2, 20).build());
    }

    private int cwHalf() { return (Math.min(330, width - 16) - 4) / 2; }

    private Text hudText() {
        return Text.literal(AutoEnderClient.CONFIG.hudEnabled ? "Bảng theo dõi: BẬT" : "Bảng theo dõi: TẮT");
    }

    private Text onOff(String label, boolean v) {
        return Text.literal(label + ": " + (v ? "BẬT" : "TẮT"));
    }

    private Text modeText() {
        return Text.literal(draft.useMarketPrice ? "Dò giá sàn /ah (market)" : "Giá cố định (fixed)");
    }

    private void save() {
        if (!invalid.isEmpty()) { flash("§cCó ô nhập không hợp lệ (viền đỏ), chưa lưu."); return; }
        AutoEnderClient.CONFIG.applyFrom(draft);
        AutoEnderClient.CONFIG.save();
        flash("§aĐã lưu cấu hình.");
    }

    private void flash(String s) { notice = s; noticeUntil = System.currentTimeMillis() + 3500; }

    // ----- helper tạo ô nhập -----

    private TextFieldWidget field(String label, int y, String init, Predicate<String> apply) {
        labels.add(new Label(label, left, y + 6));
        return fieldAt(fx, y, fw, init, apply);
    }

    private TextFieldWidget fieldAt(int x, int y, int w, String init, Predicate<String> apply) {
        TextFieldWidget f = new TextFieldWidget(textRenderer, x, y, w, 20, Text.literal("field"));
        f.setMaxLength(40);
        f.setText(init);
        f.setChangedListener(s -> mark(f, apply.test(s)));
        addDrawableChild(f);
        return f;
    }

    private void mark(TextFieldWidget f, boolean ok) {
        if (ok) invalid.remove(f); else invalid.add(f);
        f.setEditableColor(ok ? 0xFFE0E0E0 : 0xFFFF5555);
    }

    private void money(String label, int y, long init, java.util.function.LongConsumer set) {
        field(label, y, String.valueOf(init), s -> {
            OptionalLong v = PriceParser.parseAmount(s);
            if (v.isEmpty()) return false;
            set.accept(v.getAsLong());
            return true;
        });
    }

    private void intField(String label, int y, int init, int min, java.util.function.IntConsumer set) {
        field(label, y, String.valueOf(init), s -> {
            try { int v = Integer.parseInt(s.trim()); if (v < min) return false; set.accept(v); return true; }
            catch (NumberFormatException e) { return false; }
        });
    }

    private void xyz(int y, AutoEnderConfig.Pos init, Consumer<AutoEnderConfig.Pos> setter) {
        int w = (fw - 4) / 3;
        String[] vals = init == null ? new String[]{"", "", ""}
                : new String[]{String.valueOf(init.x), String.valueOf(init.y), String.valueOf(init.z)};
        TextFieldWidget[] f = new TextFieldWidget[3];
        Runnable[] refresh = new Runnable[1];
        for (int i = 0; i < 3; i++) {
            f[i] = new TextFieldWidget(textRenderer, fx + i * (w + 2), y, w, 20, Text.literal("xyz"));
            f[i].setMaxLength(9);
            f[i].setText(vals[i]);
            addDrawableChild(f[i]);
        }
        refresh[0] = () -> {
            boolean allBlank = true;
            for (TextFieldWidget t : f) if (!t.getText().trim().isEmpty()) allBlank = false;
            boolean ok = true;
            int[] n = new int[3];
            if (allBlank) setter.accept(null);
            else {
                for (int i = 0; i < 3; i++) {
                    try { n[i] = Integer.parseInt(f[i].getText().trim()); } catch (NumberFormatException e) { ok = false; }
                }
                if (ok) setter.accept(new AutoEnderConfig.Pos(n[0], n[1], n[2]));
            }
            for (TextFieldWidget t : f) mark(t, ok);
        };
        for (TextFieldWidget t : f) t.setChangedListener(s -> refresh[0].run());
    }

    // ----- vẽ -----

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        AutoEnderController c = AutoEnderClient.CONTROLLER;
        AutoEnderConfig live = AutoEnderClient.CONFIG;

        ctx.drawCenteredTextWithShadow(textRenderer, "§d§lAutoEnder§r  Farm Enderman + Auto /ah", width / 2, 8, 0xFFFFFFFF);
        String st = "Trạng thái: " + c.getState() + " | Đã đăng: " + c.getListedCount();
        ctx.drawCenteredTextWithShadow(textRenderer, st, width / 2, 21, 0xFFAAAAAA);

        for (Label l : labels) ctx.drawTextWithShadow(textRenderer, l.text(), l.x(), l.y(), 0xFFFFFFFF);

        if (tab == 1) {
            ctx.drawTextWithShadow(textRenderer, "Chỉ dò stack 16 viên. Có thể gõ 1.5k, 2m...", left, 62 + 24 * 3 + 6, 0xFFAAAAAA);
            ctx.drawTextWithShadow(textRenderer, "Giá dự kiến: " + c.expectedPriceText(), left, 62 + 24 * 3 + 20, 0xFFFFFF55);
        } else if (tab == 3) {
            int ty = 66;
            for (String l : c.statsLines()) { ctx.drawTextWithShadow(textRenderer, l, left, ty, 0xFFFFFFFF); ty += 14; }
            ctx.drawTextWithShadow(textRenderer, "Tiền được đếm từ tin nhắn \"... bought your Ender Pearl for $...\"", left, 128, 0xFFAAAAAA);
        } else if (tab == 2) {
            ctx.drawTextWithShadow(textRenderer, "20 tick = 1 giây (6000 tick = 5 phút)", left, 62 + 24 * 4 + 4, 0xFFAAAAAA);
        }

        if (toggleBtn != null)
            toggleBtn.setMessage(Text.literal(live.enabled ? "§aĐang BẬT" : "§cĐang TẮT"));

        boolean dirty = !draft.sameSettings(live);
        if (dirty) ctx.drawCenteredTextWithShadow(textRenderer, "§e● Chưa lưu thay đổi", width / 2, height - 40, 0xFFFFFFFF);
        if (System.currentTimeMillis() < noticeUntil)
            ctx.drawCenteredTextWithShadow(textRenderer, notice, width / 2, height - 52, 0xFFFFFFFF);
    }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void close() { if (client != null) client.setScreen(parent); }
}
