package com.autoender;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.mob.EndermanEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalLong;

/** Máy trạng thái chính. Mọi thao tác chạy theo tick, không có sleep/block luồng game. */
public class AutoEnderController {
    public enum State { IDLE, FARM_ENDERMAN, GO_TO_CHEST, OPEN_CHEST, TAKE_FROM_CHEST, CHECK_AH_PRICE, PREPARE_AND_SELL }
    private enum Reply { NONE, SUCCESS, FULL }

    private final AutoEnderConfig cfg;
    private final Navigator nav = new Navigator();

    private State state = State.IDLE;
    private int stateTicks, wait, step, farmTicks, navCooldown, listedCount;
    private int tripListed;
    private int lastSlotId = -1, lastCount = -1, sameClicks;
    private boolean containerOpened, returningToFarm, awaitingReply, paused;
    private Reply reply = Reply.NONE;
    private long currentSellPrice = -1, lastMarketPrice = -1;
    private int savedHotbarSlot = -1;

    public AutoEnderController(AutoEnderConfig cfg) { this.cfg = cfg; }

    // ---------- API công khai ----------

    public void toggle(MinecraftClient mc) {
        cfg.enabled = !cfg.enabled;
        cfg.save();
        goIdle(mc);
        msg(mc, cfg.enabled ? "§aĐã BẬT" : "§cĐã TẮT (reset về IDLE)");
    }

    public void setEnabled(MinecraftClient mc, boolean on) {
        if (cfg.enabled != on) toggle(mc);
    }

    public State getState() { return state; }
    public boolean isPaused() { return paused; }
    public int getListedCount() { return listedCount; }

    public String expectedPriceText() {
        if (!cfg.useMarketPrice) return fmt(cfg.fixedSellPrice) + " (cố định)";
        if (currentSellPrice > 0 && lastMarketPrice > 0)
            return fmt(currentSellPrice) + " (sàn /ah: " + fmt(lastMarketPrice) + " - giảm " + fmt(cfg.undercutAmount) + ", tối thiểu " + fmt(cfg.minFloorPrice) + ")";
        return "chưa dò /ah (dự phòng " + fmt(cfg.fixedSellPrice) + ")";
    }

    public List<String> statusLines() {
        List<String> l = new ArrayList<>();
        l.add("Mod: " + (cfg.enabled ? "BẬT" : "TẮT") + " | Trạng thái: " + state + (paused ? " (tạm dừng do đang mở menu)" : ""));
        l.add("Farm: " + (cfg.farmPos == null ? "chưa đặt" : cfg.farmPos + " (bán kính " + cfg.farmRadius + ")")
                + " | Rương: " + (cfg.chestPos == null ? "chưa đặt" : cfg.chestPos));
        l.add("Chế độ giá: " + (cfg.useMarketPrice ? "market" : "fixed") + " | Giá dự kiến: " + expectedPriceText());
        l.add("Đã đăng bán: " + listedCount + " stack | Kiểm tra rương mỗi " + cfg.farmCheckIntervalTicks + " tick");
        return l;
    }

    public void onServerMessage(String raw) {
        if (state != State.PREPARE_AND_SELL || !awaitingReply || raw == null) return;
        String s = raw.toLowerCase();
        if (s.contains("too many listed items")) { reply = Reply.FULL; awaitingReply = false; }
        else if (s.contains("you listed")) { reply = Reply.SUCCESS; awaitingReply = false; }
    }

    // ---------- Vòng lặp chính ----------

    public void tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null || mc.interactionManager == null) {
            if (state != State.IDLE) { Navigator.releaseKeys(mc); state = State.IDLE; }
            return;
        }
        if (!cfg.enabled) { if (state != State.IDLE) goIdle(mc); return; }

        if (state == State.IDLE) {
            if (cfg.farmPos == null || cfg.chestPos == null) {
                cfg.enabled = false; cfg.save();
                msg(mc, "§cChưa đặt vị trí farm/rương. Dùng /autoender setfarm, /autoender setchest hoặc mở GUI (phím K).");
                return;
            }
            changeState(mc, State.FARM_ENDERMAN);
            msg(mc, "§aBắt đầu chạy.");
            return;
        }

        if (handlePause(mc, p)) return;

        stateTicks++;
        if (wait > 0) wait--;

        if (state != State.FARM_ENDERMAN && stateTicks > cfg.stateTimeoutTicks) {
            msg(mc, "§eQuá thời gian ở trạng thái " + state + " → quay về farm.");
            if (isContainerOpen(mc, p)) p.closeHandledScreen();
            changeState(mc, State.FARM_ENDERMAN);
            return;
        }

        switch (state) {
            case FARM_ENDERMAN -> tickFarm(mc, p);
            case GO_TO_CHEST -> tickGoToChest(mc, p);
            case OPEN_CHEST -> tickOpenChest(mc, p);
            case TAKE_FROM_CHEST -> tickTake(mc, p);
            case CHECK_AH_PRICE -> tickCheckAh(mc, p);
            case PREPARE_AND_SELL -> tickSell(mc, p);
            default -> {}
        }
    }

    /** true = đang tạm dừng, không làm gì trong tick này. */
    private boolean handlePause(MinecraftClient mc, ClientPlayerEntity p) {
        Screen s = mc.currentScreen;
        boolean containerState = state == State.OPEN_CHEST || state == State.TAKE_FROM_CHEST || state == State.CHECK_AH_PRICE;
        boolean ours = isContainerOpen(mc, p);
        if (containerState) {
            if (containerOpened && !ours) {
                Navigator.releaseKeys(mc);
                msg(mc, "§eGiao diện bị đóng/thay thế → ngắt chuỗi thao tác, quay về farm.");
                changeState(mc, State.FARM_ENDERMAN);
                return true;
            }
            if (s == null || ours) { paused = false; return false; }
        } else if (s == null) { paused = false; return false; }
        Navigator.releaseKeys(mc);
        paused = true;
        return true;
    }

    // ---------- Trạng thái 1: farm ----------

    private void tickFarm(MinecraftClient mc, ClientPlayerEntity p) {
        farmTicks++;
        if (farmTicks >= cfg.farmCheckIntervalTicks) { changeState(mc, State.GO_TO_CHEST); return; }

        Vec3d center = Vec3d.ofBottomCenter(cfg.farmPos.toBlockPos());
        if (navCooldown > 0) navCooldown--;
        if (!returningToFarm && navCooldown <= 0 && Math.sqrt(p.squaredDistanceTo(center)) > cfg.farmRadius) {
            returningToFarm = true;
            nav.start(center.add(0, 1.62, 0), 1.5);
        }
        if (returningToFarm) {
            Navigator.Result r = nav.tick(mc);
            if (r == Navigator.Result.ARRIVED) { returningToFarm = false; nav.stop(mc); }
            else if (r == Navigator.Result.FAILED) {
                returningToFarm = false; nav.stop(mc); navCooldown = 100;
                msg(mc, "§eKhông tìm được đường về khu farm, thử lại sau 5 giây.");
            } else return;
        }

        double r = cfg.farmRadius;
        Box box = new Box(center.x - r, center.y - r, center.z - r, center.x + r, center.y + r + 3, center.z + r);
        List<EndermanEntity> list = mc.world.getEntitiesByClass(EndermanEntity.class, box,
                e -> e.isAlive() && e.squaredDistanceTo(center) <= r * r);
        EndermanEntity target = list.stream().min(Comparator.comparingDouble(e -> p.squaredDistanceTo(e))).orElse(null);
        if (target == null) return;

        Rotation.lookAt(p, new Vec3d(target.getX(), target.getY() + target.getHeight() * 0.5, target.getZ()), 20f);

        double reach = p.getEntityInteractionRange();
        Box tb = target.getBoundingBox();
        Vec3d eye = p.getEyePos();
        double cx = MathHelper.clamp(eye.x, tb.minX, tb.maxX);
        double cy = MathHelper.clamp(eye.y, tb.minY, tb.maxY);
        double cz = MathHelper.clamp(eye.z, tb.minZ, tb.maxZ);
        boolean inReach = eye.squaredDistanceTo(cx, cy, cz) <= reach * reach;
        boolean aimed = mc.crosshairTarget instanceof EntityHitResult ehr && ehr.getEntity() == target;
        if (inReach && aimed && p.getAttackCooldownProgress(0.5f) >= 1.0f) {
            mc.interactionManager.attackEntity(p, target);
            p.swingHand(Hand.MAIN_HAND);
        }
    }

    // ---------- Trạng thái 2: tới rương, mở rương ----------

    private void tickGoToChest(MinecraftClient mc, ClientPlayerEntity p) {
        Vec3d chest = Vec3d.ofCenter(cfg.chestPos.toBlockPos());
        if (p.getEyePos().distanceTo(chest) <= 4.0) {
            nav.stop(mc);
            boolean aimed = Rotation.lookAt(p, chest, 25f);
            if (aimed && wait <= 0) changeState(mc, State.OPEN_CHEST);
            return;
        }
        if (nav.tick(mc) == Navigator.Result.FAILED) {
            msg(mc, "§eKhông tìm được đường tới rương → quay về farm.");
            changeState(mc, State.FARM_ENDERMAN);
        }
    }

    private void tickOpenChest(MinecraftClient mc, ClientPlayerEntity p) {
        BlockPos cp = cfg.chestPos.toBlockPos();
        switch (step) {
            case 0 -> {
                if (wait > 0) return;
                Vec3d c = Vec3d.ofCenter(cp);
                Rotation.lookAt(p, c, 25f);
                BlockHitResult hit;
                if (mc.crosshairTarget instanceof BlockHitResult b && b.getBlockPos().equals(cp)) hit = b;
                else hit = new BlockHitResult(c, faceToward(p.getEyePos(), c), cp, false);
                mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit);
                p.swingHand(Hand.MAIN_HAND);
                step = 1;
            }
            case 1 -> {
                if (isContainerOpen(mc, p)) { containerOpened = true; wait = cfg.guiLoadWaitTicks; step = 2; }
            }
            case 2 -> {
                if (wait > 0) return;
                changeState(mc, State.TAKE_FROM_CHEST);
                containerOpened = true;
            }
            default -> {}
        }
    }

    private static Direction faceToward(Vec3d eye, Vec3d c) {
        double dx = eye.x - c.x, dy = eye.y - c.y, dz = eye.z - c.z;
        double ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
        if (ay >= ax && ay >= az) return dy > 0 ? Direction.UP : Direction.DOWN;
        if (ax >= az) return dx > 0 ? Direction.EAST : Direction.WEST;
        return dz > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    // ---------- Lấy Ender Pearl từ rương ----------

    private void tickTake(MinecraftClient mc, ClientPlayerEntity p) {
        if (wait > 0) return;
        ScreenHandler h = p.currentScreenHandler;
        List<Slot> chestSlots = containerSlots(h, p);
        if (step == 0) {
            if (chestSlots.stream().noneMatch(s -> s.getStack().isOf(Items.ENDER_PEARL))) {
                p.closeHandledScreen();
                msg(mc, "§7Rương không có Ender Pearl → quay lại farm.");
                changeState(mc, State.FARM_ENDERMAN);
                return;
            }
            step = 1;
        }
        Slot next = chestSlots.stream().filter(s -> s.getStack().isOf(Items.ENDER_PEARL)).findFirst().orElse(null);
        if (next == null || !hasRoom(p.getInventory())) { p.closeHandledScreen(); afterTake(mc, p); return; }

        int cnt = next.getStack().getCount();
        if (next.id == lastSlotId && cnt == lastCount) sameClicks++; else sameClicks = 0;
        if (sameClicks >= 3) { p.closeHandledScreen(); afterTake(mc, p); return; }
        lastSlotId = next.id; lastCount = cnt;

        mc.interactionManager.clickSlot(h.syncId, next.id, 0, SlotActionType.QUICK_MOVE, p);
        stateTicks = 0;
        wait = cfg.actionTickDelay;
    }

    private void afterTake(MinecraftClient mc, ClientPlayerEntity p) {
        if (countPearls(p.getInventory()) == 0) {
            msg(mc, "§eKhông có Ender Pearl trong túi (túi đầy?) → quay lại farm.");
            changeState(mc, State.FARM_ENDERMAN);
            return;
        }
        if (cfg.useMarketPrice) changeState(mc, State.CHECK_AH_PRICE);
        else { currentSellPrice = cfg.fixedSellPrice; changeState(mc, State.PREPARE_AND_SELL); }
    }

    // ---------- Dò giá /ah ----------

    private void tickCheckAh(MinecraftClient mc, ClientPlayerEntity p) {
        switch (step) {
            case 0 -> {
                if (wait > 0) return;
                p.networkHandler.sendChatCommand("ah ender pearl");
                step = 1;
            }
            case 1 -> {
                if (isContainerOpen(mc, p)) { containerOpened = true; wait = cfg.guiLoadWaitTicks; step = 2; }
            }
            case 2 -> {
                if (wait > 0) return;
                List<Slot> slots = containerSlots(p.currentScreenHandler, p);
                int limit = slots.size() > 9 ? slots.size() - 9 : slots.size(); // bỏ hàng nút dưới cùng
                long min = Long.MAX_VALUE;
                for (int i = 0; i < limit; i++) {
                    ItemStack st = slots.get(i).getStack();
                    if (!st.isOf(Items.ENDER_PEARL) || st.getCount() != 16) continue; // chỉ dò stack đủ 16 viên
                    OptionalLong pr = PriceParser.fromStack(st);
                    if (pr.isEmpty()) continue;
                    min = Math.min(min, pr.getAsLong());
                }
                p.closeHandledScreen();
                if (min != Long.MAX_VALUE) {
                    lastMarketPrice = min;
                    currentSellPrice = Math.max(cfg.minFloorPrice, min - cfg.undercutAmount);
                    msg(mc, "§7Giá sàn /ah: " + fmt(min) + " → giá bán: " + fmt(currentSellPrice));
                } else {
                    currentSellPrice = cfg.fixedSellPrice > 0 ? cfg.fixedSellPrice : cfg.minFloorPrice;
                    msg(mc, "§7/ah không có stack 16 Ender Pearl → dùng giá dự phòng " + fmt(currentSellPrice));
                }
                changeState(mc, State.PREPARE_AND_SELL);
            }
            default -> {}
        }
    }

    // ---------- Chọn pearl và /ah sell ----------

    private void tickSell(MinecraftClient mc, ClientPlayerEntity p) {
        PlayerInventory inv = p.getInventory();
        switch (step) {
            case 0 -> { // chọn ô
                if (wait > 0) return;
                for (int i = 0; i < 9; i++) {
                    if (isFullPearlStack(inv.getStack(i))) {
                        inv.setSelectedSlot(i);
                        wait = cfg.actionTickDelay; step = 1;
                        return;
                    }
                }
                for (int i = 9; i < 36; i++) {
                    if (isFullPearlStack(inv.getStack(i))) {
                        int target = -1;
                        for (int k = 0; k < 9; k++) if (inv.getStack(k).isEmpty()) { target = k; break; }
                        if (target < 0) target = inv.getSelectedSlot();
                        mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, i, target, SlotActionType.SWAP, p);
                        wait = cfg.actionTickDelay;
                        return;
                    }
                }
                if (tripListed > 0) {
                    tripListed = 0;
                    msg(mc, "§7Hết stack đủ 16 Ender Pearl → quay lại rương.");
                    changeState(mc, State.GO_TO_CHEST);
                } else {
                    msg(mc, "§7Không có stack đủ 16 Ender Pearl để bán → quay lại farm.");
                    changeState(mc, State.FARM_ENDERMAN);
                }
            }
            case 1 -> { // gửi lệnh
                if (wait > 0) return;
                if (!isFullPearlStack(p.getMainHandStack())) { step = 0; return; }
                if (currentSellPrice <= 0) currentSellPrice = cfg.fixedSellPrice > 0 ? cfg.fixedSellPrice : cfg.minFloorPrice;
                if (currentSellPrice <= 0) { msg(mc, "§cChưa có giá bán hợp lệ, hãy đặt giá cố định > 0."); changeState(mc, State.FARM_ENDERMAN); return; }
                reply = Reply.NONE;
                awaitingReply = true;
                p.networkHandler.sendChatCommand("ah sell " + currentSellPrice);
                wait = cfg.actionTickDelay;
                step = 2;
            }
            case 2 -> { // chờ phản hồi chat
                if (reply == Reply.FULL) {
                    msg(mc, "§eĐầy slot /ah (đã đăng " + listedCount + " stack) → quay lại farm.");
                    changeState(mc, State.FARM_ENDERMAN);
                } else if (reply == Reply.SUCCESS && wait <= 0) {
                    listedCount++;
                    tripListed++;
                    reply = Reply.NONE;
                    stateTicks = 0;
                    step = 0;
                }
            }
            default -> {}
        }
    }

    // ---------- Tiện ích ----------

    private void changeState(MinecraftClient mc, State s) {
        nav.stop(mc);
        state = s;
        stateTicks = 0; step = 0; wait = cfg.actionTickDelay;
        containerOpened = false; awaitingReply = false; reply = Reply.NONE;
        returningToFarm = false; lastSlotId = -1; lastCount = -1; sameClicks = 0;
        ClientPlayerEntity p = mc.player;
        switch (s) {
            case FARM_ENDERMAN -> { farmTicks = 0; tripListed = 0; restoreHotbar(p); }
            case GO_TO_CHEST -> nav.start(Vec3d.ofCenter(cfg.chestPos.toBlockPos()), 3.5);
            case PREPARE_AND_SELL -> { if (savedHotbarSlot < 0 && p != null) savedHotbarSlot = p.getInventory().getSelectedSlot(); }
            default -> {}
        }
    }

    private void goIdle(MinecraftClient mc) {
        nav.stop(mc);
        restoreHotbar(mc == null ? null : mc.player);
        state = State.IDLE;
        stateTicks = 0; step = 0; wait = 0;
        containerOpened = false; awaitingReply = false; returningToFarm = false;
    }

    private void restoreHotbar(ClientPlayerEntity p) {
        if (p != null && savedHotbarSlot >= 0) p.getInventory().setSelectedSlot(savedHotbarSlot);
        savedHotbarSlot = -1;
    }

    private static boolean isContainerOpen(MinecraftClient mc, ClientPlayerEntity p) {
        return mc.currentScreen instanceof HandledScreen<?> && p.currentScreenHandler != p.playerScreenHandler;
    }

    private static List<Slot> containerSlots(ScreenHandler h, ClientPlayerEntity p) {
        List<Slot> out = new ArrayList<>();
        for (Slot s : h.slots) if (!(s.inventory instanceof PlayerInventory)) out.add(s);
        return out;
    }

    private static boolean isFullPearlStack(ItemStack st) {
        return st.isOf(Items.ENDER_PEARL) && st.getCount() == 16;
    }

    private static boolean hasRoom(PlayerInventory inv) {
        for (int i = 0; i < 36; i++) {
            ItemStack st = inv.getStack(i);
            if (st.isEmpty() || (st.isOf(Items.ENDER_PEARL) && st.getCount() < st.getMaxCount())) return true;
        }
        return false;
    }

    private static int countPearls(PlayerInventory inv) {
        int n = 0;
        for (int i = 0; i < 36; i++) if (inv.getStack(i).isOf(Items.ENDER_PEARL)) n += inv.getStack(i).getCount();
        return n;
    }

    public static String fmt(long v) { return String.format("%,d", v); }

    public static void msg(MinecraftClient mc, String s) {
        if (mc != null && mc.player != null) mc.player.sendMessage(Text.literal("§d[AutoEnder]§r " + s), false);
    }
}
