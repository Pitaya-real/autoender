package com.autoender;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.mob.EndermanEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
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
    public enum State { IDLE, FARM_ENDERMAN, GO_TO_CHEST, OPEN_CHEST, TAKE_FROM_CHEST, CHECK_AH_PRICE, PREPARE_AND_SELL, EAT_FOOD, BUY_FOOD }
    private enum Reply { NONE, SUCCESS, FULL }
    private enum FoodReply { NONE, BOUGHT, FAILED }

    private final AutoEnderConfig cfg;
    private final Navigator nav = new Navigator();

    private State state = State.IDLE;
    private int stateTicks, wait, step, farmTicks, navCooldown, listedCount;
    private int tripListed, soldSincePrice;
    private static final int PRICE_RECHECK_EVERY = 9;
    private long totalEarned, runTicks;
    private int salesCount;
    private boolean modOpenedInv;
    private State resumeState = State.FARM_ENDERMAN;
    private int foodCooldown, foodBuyAttempts;
    private boolean awaitingFood, eatWasUsing;
    private FoodReply foodReply = FoodReply.NONE;
    private static final net.minecraft.item.Item FOOD = Items.COOKED_PORKCHOP;
    private int pearlsBefore, takenStacks, failCount;
    private boolean usePickup;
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
        l.add("Thức ăn: tự ăn " + (cfg.autoEat ? "BẬT" : "TẮT") + " (đói ≤ " + cfg.hungerThreshold + ") | tự mua " + (cfg.autoBuyFood ? "BẬT" : "TẮT") + " (còn ≤ " + cfg.foodBuyBelow + " miếng)");
        l.addAll(statsLines());
        return l;
    }

    // ----- Thống kê -----

    public void resetStats() { totalEarned = 0; salesCount = 0; runTicks = 0; listedCount = 0; }
    public long getTotalEarned() { return totalEarned; }
    public int getSalesCount() { return salesCount; }

    public String runtimeText() {
        long sec = runTicks / 20;
        return String.format("%02d:%02d:%02d", sec / 3600, (sec % 3600) / 60, sec % 60);
    }

    public String perHourText() {
        if (runTicks < 20L * 60) return "chưa đủ dữ liệu";
        return "$" + compact(Math.round(totalEarned * 72000.0 / runTicks)) + "/giờ";
    }

    public static String compact(long v) {
        double d = v;
        if (v >= 1_000_000_000L) return trim(d / 1e9) + "B";
        if (v >= 1_000_000L) return trim(d / 1e6) + "M";
        if (v >= 1_000L) return trim(d / 1e3) + "K";
        return String.valueOf(v);
    }

    private static String trim(double d) {
        String s = String.format(java.util.Locale.ROOT, "%.2f", d);
        s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    public List<String> statsLines() {
        List<String> l = new ArrayList<>();
        l.add("Thời gian chạy: " + runtimeText());
        l.add("Đã bán thành công: " + salesCount + " lần");
        l.add("Tổng tiền: $" + fmt(totalEarned) + " (" + compact(totalEarned) + ")");
        l.add("Tốc độ: " + perHourText());
        return l;
    }

    public List<String> hudLines() {
        List<String> l = new ArrayList<>();
        l.add("§d§lAutoEnder§r " + (cfg.enabled ? "§aBẬT" : "§cTẮT") + " §7" + state + (paused ? " §e(tạm dừng)" : ""));
        l.add("§7Chạy: §f" + runtimeText());
        l.add("§7Đã bán: §f" + salesCount + " lần  §7Tổng: §a$" + compact(totalEarned));
        l.add("§7Đang đăng: §f" + listedCount + " stack  §7~ §e" + perHourText());
        MinecraftClient mcc = MinecraftClient.getInstance();
        if (mcc.player != null)
            l.add("§7Đói: §f" + mcc.player.getHungerManager().getFoodLevel() + "/20  §7Thịt: §f" + countFood(mcc.player.getInventory()));
        return l;
    }

    /** trusted = tin nhắn hệ thống của server (không phải người chơi gõ), dùng để đếm tiền bán. */
    public void onServerMessage(String raw, boolean trusted) {
        if (raw == null) return;
        String s = raw.toLowerCase();
        if (state == State.PREPARE_AND_SELL && awaitingReply) {
            if (s.contains("too many listed items")) { reply = Reply.FULL; awaitingReply = false; }
            else if (s.contains("you listed")) { reply = Reply.SUCCESS; awaitingReply = false; }
        }
        if (state == State.BUY_FOOD && awaitingFood) {
            if (s.contains("already bought")) { foodReply = FoodReply.FAILED; awaitingFood = false; }
            else if (s.contains("you bought") && s.contains("porkchop")) { foodReply = FoodReply.BOUGHT; awaitingFood = false; }
        }
        // "<người mua> bought your Ender Pearl for $ 9.9K"
        if (trusted && cfg.enabled && s.contains("bought your") && s.contains("ender pearl")) {
            OptionalLong v = PriceParser.parseDollar(raw);
            if (v.isPresent()) { totalEarned += v.getAsLong(); salesCount++; }
        }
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

        runTicks++;
        stateTicks++;
        if (wait > 0) wait--;

        if (state != State.FARM_ENDERMAN && stateTicks > cfg.stateTimeoutTicks) {
            msg(mc, "§eQuá thời gian ở trạng thái " + state + " → quay về farm.");
            if (state == State.EAT_FOOD || state == State.BUY_FOOD) foodCooldown = 1200;
            if (isContainerOpen(mc, p)) p.closeHandledScreen();
            changeState(mc, State.FARM_ENDERMAN);
            return;
        }

        if (foodCooldown > 0) foodCooldown--;
        if (maybeStartFoodState(mc, p)) return;

        switch (state) {
            case EAT_FOOD -> tickEat(mc, p);
            case BUY_FOOD -> tickBuyFood(mc, p);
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
        if (modOpenedInv && !(s instanceof InventoryScreen)) modOpenedInv = false;
        if ((state == State.PREPARE_AND_SELL || state == State.EAT_FOOD) && modOpenedInv) { paused = false; return false; }
        boolean containerState = state == State.OPEN_CHEST || state == State.TAKE_FROM_CHEST || state == State.CHECK_AH_PRICE || state == State.BUY_FOOD;
        boolean ours = isContainerOpen(mc, p);
        if (containerState) {
            if (containerOpened && !ours && state != State.BUY_FOOD) {
                Navigator.releaseKeys(mc);
                msg(mc, "§eGiao diện bị đóng/thay thế → ngắt chuỗi thao tác, quay về farm.");
                changeState(mc, State.FARM_ENDERMAN);
                return true;
            }
            if (s == null || ours) { paused = false; return false; }
        } else if (s == null) { paused = false; return false; }
        Navigator.releaseKeys(mc);
        releaseUse(mc);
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

        equipWeapon(p);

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

    /** Tự cầm vũ khí khi farm: ưu tiên kiếm đầu tiên trong hotbar, nếu không có kiếm thì dùng rìu. */
    private void equipWeapon(ClientPlayerEntity p) {
        PlayerInventory inv = p.getInventory();
        int sword = -1, axe = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack st = inv.getStack(i);
            if (sword < 0 && st.isIn(ItemTags.SWORDS)) sword = i;
            if (axe < 0 && st.isIn(ItemTags.AXES)) axe = i;
        }
        int want = sword >= 0 ? sword : axe;
        if (want >= 0 && inv.getSelectedSlot() != want) inv.setSelectedSlot(want);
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
        PlayerInventory inv = p.getInventory();
        List<Slot> chestSlots = containerSlots(h, p);

        switch (step) {
            case 0 -> {
                takenStacks = 0; failCount = 0; usePickup = false;
                if (chestSlots.stream().noneMatch(s -> s.getStack().isOf(Items.ENDER_PEARL))) {
                    p.closeHandledScreen();
                    msg(mc, "§7Rương không có Ender Pearl → quay lại farm.");
                    changeState(mc, State.FARM_ENDERMAN);
                    return;
                }
                step = 1;
            }
            case 1 -> {
                // Con trỏ đang cầm đồ (do kéo-thả dở) → đặt xuống trước
                if (!h.getCursorStack().isEmpty()) {
                    Slot empty = findEmptyPlayerSlot(h);
                    if (empty == null) empty = chestSlots.stream().filter(s -> s.getStack().isEmpty()).findFirst().orElse(null);
                    if (empty == null) { finishTake(mc, p, "không còn chỗ đặt"); return; }
                    mc.interactionManager.clickSlot(h.syncId, empty.id, 0, SlotActionType.PICKUP, p);
                    wait = cfg.actionTickDelay;
                    return;
                }
                Slot next = chestSlots.stream().filter(s -> s.getStack().isOf(Items.ENDER_PEARL)).findFirst().orElse(null);
                if (next == null) { finishTake(mc, p, "rương đã hết Ender Pearl"); return; }
                if (!hasRoom(inv)) { finishTake(mc, p, "túi đồ đã đầy"); return; }
                pearlsBefore = countPearls(inv);
                if (!usePickup) {
                    mc.interactionManager.clickSlot(h.syncId, next.id, 0, SlotActionType.QUICK_MOVE, p);
                    step = 3;
                } else {
                    mc.interactionManager.clickSlot(h.syncId, next.id, 0, SlotActionType.PICKUP, p);
                    step = 2;
                }
                wait = Math.max(cfg.actionTickDelay, 3);
            }
            case 2 -> { // kéo-thả: đặt stack đang cầm vào ô trống trong túi
                Slot target = findEmptyPlayerSlot(h);
                if (target == null) {
                    Slot back = chestSlots.stream().filter(s -> s.getStack().isEmpty()).findFirst().orElse(null);
                    if (back != null) mc.interactionManager.clickSlot(h.syncId, back.id, 0, SlotActionType.PICKUP, p);
                    wait = cfg.actionTickDelay;
                    finishTakeLater = "túi đồ đã đầy";
                    step = 4;
                    return;
                }
                mc.interactionManager.clickSlot(h.syncId, target.id, 0, SlotActionType.PICKUP, p);
                step = 3;
                wait = Math.max(cfg.actionTickDelay, 3);
            }
            case 3 -> { // kiểm tra có thật sự lấy được không
                if (countPearls(inv) > pearlsBefore) {
                    takenStacks++; failCount = 0; stateTicks = 0;
                } else if (++failCount >= 3) {
                    if (!usePickup) {
                        usePickup = true; failCount = 0;
                        msg(mc, "§7Shift-click không hiệu quả → chuyển sang kéo-thả.");
                    } else { finishTake(mc, p, "server không cho di chuyển đồ"); return; }
                }
                step = 1;
            }
            case 4 -> finishTake(mc, p, finishTakeLater);
            default -> {}
        }
    }

    private String finishTakeLater = "";

    private void finishTake(MinecraftClient mc, ClientPlayerEntity p, String reason) {
        p.closeHandledScreen();
        msg(mc, "§7Đã lấy " + takenStacks + " lần chuyển Ender Pearl. Dừng vì: " + reason + ".");
        afterTake(mc, p);
    }

    private static Slot findEmptyPlayerSlot(ScreenHandler h) {
        for (Slot s : h.slots) if (s.inventory instanceof PlayerInventory && s.getStack().isEmpty()) return s;
        return null;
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
                soldSincePrice = 0;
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
                boolean invOpen = mc.currentScreen instanceof InventoryScreen;
                int emptyHb = -1, partialHb = -1, fullHb = -1, fullMain = -1;
                for (int i = 0; i < 9; i++) {
                    ItemStack st = inv.getStack(i);
                    if (emptyHb < 0 && st.isEmpty()) emptyHb = i;
                    if (partialHb < 0 && st.isOf(Items.ENDER_PEARL) && st.getCount() != 16) partialHb = i;
                    if (fullHb < 0 && isFullPearlStack(st)) fullHb = i;
                }
                for (int i = 9; i < 36; i++) {
                    if (isFullPearlStack(inv.getStack(i))) { fullMain = i; break; }
                }
                if (fullMain >= 0) {
                    boolean canMove = emptyHb >= 0 || fullHb < 0;
                    if (invOpen && canMove) {
                        // Mở túi một lần, chuyển liên tiếp cho đến khi hotbar đầy hoặc hết stack trong túi
                        int target = emptyHb >= 0 ? emptyHb : (partialHb >= 0 ? partialHb : inv.getSelectedSlot());
                        mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, fullMain, target, SlotActionType.SWAP, p);
                        wait = cfg.actionTickDelay;
                        return;
                    }
                    if (!invOpen && fullHb < 0) {
                        mc.setScreen(new InventoryScreen(p));
                        modOpenedInv = true;
                        wait = Math.max(cfg.guiLoadWaitTicks, 2);
                        return;
                    }
                }
                if (invOpen) { p.closeHandledScreen(); modOpenedInv = false; wait = cfg.actionTickDelay; return; }
                if (fullHb >= 0) {
                    inv.setSelectedSlot(fullHb);
                    wait = cfg.actionTickDelay; step = 1;
                    return;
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
                    soldSincePrice++;
                    reply = Reply.NONE;
                    stateTicks = 0;
                    step = 0;
                    if (cfg.useMarketPrice && soldSincePrice >= PRICE_RECHECK_EVERY && hasFullPearlStack(p.getInventory())) {
                        msg(mc, "§7Đã bán " + soldSincePrice + " stack → dò lại giá /ah.");
                        changeState(mc, State.CHECK_AH_PRICE);
                    }
                }
            }
            default -> {}
        }
    }

    // ---------- Ăn / mua thức ăn ----------

    /** Chỉ chen vào khi đang ở các trạng thái không chờ GUI của server. */
    private boolean maybeStartFoodState(MinecraftClient mc, ClientPlayerEntity p) {
        boolean okState = state == State.FARM_ENDERMAN || state == State.GO_TO_CHEST || state == State.PREPARE_AND_SELL;
        if (!okState || mc.currentScreen != null || awaitingReply || foodCooldown > 0) return false;
        if (state == State.PREPARE_AND_SELL && step == 2) return false; // đang chờ phản hồi /ah sell, không ngắt
        int food = countFood(p.getInventory());
        boolean hungry = cfg.autoEat && p.getHungerManager().getFoodLevel() <= cfg.hungerThreshold;
        if (hungry) {
            if (food > 0) { resumeState = state; changeState(mc, State.EAT_FOOD); return true; }
            if (cfg.autoBuyFood) { resumeState = state; changeState(mc, State.BUY_FOOD); return true; }
            return false;
        }
        if (cfg.autoBuyFood && food <= cfg.foodBuyBelow) { // kiểm tra cả lúc farm, đi tới rương và đang bán
            resumeState = state; changeState(mc, State.BUY_FOOD); return true;
        }
        return false;
    }

    private void resumeAfterFood(MinecraftClient mc) {
        releaseUse(mc);
        State s = resumeState;
        if (s == State.FARM_ENDERMAN) { int keep = farmTicks; changeState(mc, s); farmTicks = keep; }
        else changeState(mc, s);
    }

    private void tickEat(MinecraftClient mc, ClientPlayerEntity p) {
        PlayerInventory inv = p.getInventory();
        boolean invOpen = mc.currentScreen instanceof InventoryScreen;
        if (p.getHungerManager().getFoodLevel() >= 20 && !p.isUsingItem()) {
            if (invOpen) { p.closeHandledScreen(); modOpenedInv = false; }
            msg(mc, "§7Đã ăn no (20/20).");
            resumeAfterFood(mc);
            return;
        }
        if (step == 0) { // tìm thịt và cầm lên tay
            if (wait > 0) return;
            for (int i = 0; i < 9; i++) {
                if (inv.getStack(i).isOf(FOOD)) {
                    if (invOpen) { p.closeHandledScreen(); modOpenedInv = false; wait = cfg.actionTickDelay; return; }
                    inv.setSelectedSlot(i);
                    step = 1; wait = cfg.actionTickDelay; eatWasUsing = false;
                    return;
                }
            }
            for (int i = 9; i < 36; i++) {
                if (inv.getStack(i).isOf(FOOD)) {
                    if (!invOpen) {
                        mc.setScreen(new InventoryScreen(p));
                        modOpenedInv = true;
                        wait = Math.max(cfg.guiLoadWaitTicks, 2);
                        return;
                    }
                    mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, i, hotbarSlotForSwap(inv), SlotActionType.SWAP, p);
                    wait = cfg.actionTickDelay;
                    return;
                }
            }
            if (invOpen) { p.closeHandledScreen(); modOpenedInv = false; }
            msg(mc, "§eHết thịt trong túi.");
            if (cfg.autoBuyFood && foodCooldown <= 0) changeState(mc, State.BUY_FOOD);
            else { foodCooldown = 1200; resumeAfterFood(mc); }
            return;
        }
        // step 1: giữ chuột phải để ăn
        if (!p.getMainHandStack().isOf(FOOD)) { releaseUse(mc); step = 0; return; }
        if (p.isUsingItem()) { mc.options.useKey.setPressed(true); eatWasUsing = true; return; }
        if (eatWasUsing) { eatWasUsing = false; releaseUse(mc); wait = 5; return; } // chờ server cập nhật mức đói
        if (wait > 0) return;
        mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
        mc.options.useKey.setPressed(true);
        wait = 10;
    }

    /** Ô hotbar để đổi thịt vào: ưu tiên ô trống, rồi ô chứa pearl, rồi ô không phải kiếm/rìu. */
    private static int hotbarSlotForSwap(PlayerInventory inv) {
        int pearl = -1, other = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack st = inv.getStack(i);
            if (st.isEmpty()) return i;
            if (pearl < 0 && st.isOf(Items.ENDER_PEARL)) pearl = i;
            if (other < 0 && !st.isIn(ItemTags.SWORDS) && !st.isIn(ItemTags.AXES)) other = i;
        }
        return pearl >= 0 ? pearl : (other >= 0 ? other : inv.getSelectedSlot());
    }

    private void tickBuyFood(MinecraftClient mc, ClientPlayerEntity p) {
        switch (step) {
            case 0 -> { // gửi lệnh /ah tìm thịt
                if (wait > 0) return;
                if (isContainerOpen(mc, p)) p.closeHandledScreen();
                foodReply = FoodReply.NONE; awaitingFood = false; containerOpened = false;
                p.networkHandler.sendChatCommand(cfg.foodSearchCommand);
                step = 1;
            }
            case 1 -> {
                if (isContainerOpen(mc, p)) { containerOpened = true; wait = cfg.guiLoadWaitTicks; step = 2; }
            }
            case 2 -> { // bấm ô đầu tiên (giá rẻ nhất), server mua ngay không cần xác nhận
                if (wait > 0) return;
                ScreenHandler h = p.currentScreenHandler;
                List<Slot> slots = containerSlots(h, p);
                Slot first = slots.isEmpty() ? null : slots.get(0);
                if (first == null || !first.getStack().isOf(FOOD)) {
                    p.closeHandledScreen();
                    failBuy(mc, "/ah không có thịt heo chín");
                    return;
                }
                foodReply = FoodReply.NONE; awaitingFood = true;
                mc.interactionManager.clickSlot(h.syncId, first.id, 0, SlotActionType.PICKUP, p);
                step = 3; wait = cfg.actionTickDelay;
            }
            case 3 -> { // chờ tin nhắn: "You bought ..." hoặc "This item was already bought"
                if (foodReply == FoodReply.BOUGHT) {
                    if (isContainerOpen(mc, p)) p.closeHandledScreen();
                    foodBuyAttempts = 0;
                    msg(mc, "§7Đã mua thịt.");
                    boolean hungry = cfg.autoEat && p.getHungerManager().getFoodLevel() <= cfg.hungerThreshold;
                    if (hungry) changeState(mc, State.EAT_FOOD); else resumeAfterFood(mc);
                } else if (foodReply == FoodReply.FAILED) {
                    if (isContainerOpen(mc, p)) p.closeHandledScreen();
                    if (++foodBuyAttempts >= 5) { failBuy(mc, "có người mua trước 5 lần liên tiếp"); return; }
                    msg(mc, "§7Có người mua trước, thử lại (" + foodBuyAttempts + "/5).");
                    step = 0; wait = cfg.actionTickDelay * 2;
                }
            }
            default -> {}
        }
    }

    private void failBuy(MinecraftClient mc, String why) {
        msg(mc, "§eKhông mua được thịt: " + why + ". Thử lại sau 1 phút.");
        foodCooldown = 1200;
        resumeAfterFood(mc);
    }

    private static int countFood(PlayerInventory inv) {
        int n = 0;
        for (int i = 0; i < 36; i++) if (inv.getStack(i).isOf(FOOD)) n += inv.getStack(i).getCount();
        return n;
    }

    private static void releaseUse(MinecraftClient mc) {
        if (mc != null && mc.options != null) mc.options.useKey.setPressed(false);
    }

    // ---------- Tiện ích ----------

    private void closeModInventory(MinecraftClient mc) {
        if (modOpenedInv && mc != null && mc.player != null && mc.currentScreen instanceof InventoryScreen) mc.player.closeHandledScreen();
        modOpenedInv = false;
    }

    private void changeState(MinecraftClient mc, State s) {
        closeModInventory(mc);
        releaseUse(mc);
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
            case BUY_FOOD -> foodBuyAttempts = 0;
            case EAT_FOOD -> eatWasUsing = false;
            default -> {}
        }
    }

    private void goIdle(MinecraftClient mc) {
        closeModInventory(mc);
        releaseUse(mc);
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

    private static boolean hasFullPearlStack(PlayerInventory inv) {
        for (int i = 0; i < 36; i++) if (isFullPearlStack(inv.getStack(i))) return true;
        return false;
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
