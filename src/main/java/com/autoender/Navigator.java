package com.autoender;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.List;

/** Tự tìm đường (A*) rồi điều khiển nhân vật trong game bằng phím W/Space/Ctrl ảo. */
public class Navigator {
    public enum Result { RUNNING, ARRIVED, FAILED }

    private Vec3d goal;
    private double range;
    private List<BlockPos> path;
    private int index, stuckTicks, repaths, retryWait;
    private double bestDist = Double.MAX_VALUE;
    private boolean active;

    public void start(Vec3d goal, double range) {
        this.goal = goal; this.range = range;
        path = null; index = 0; repaths = 0; retryWait = 0; active = true;
        stuckTicks = 0; bestDist = Double.MAX_VALUE;
    }

    public void stop(MinecraftClient mc) {
        active = false; path = null;
        releaseKeys(mc);
    }

    public static void releaseKeys(MinecraftClient mc) {
        if (mc == null || mc.options == null) return;
        mc.options.forwardKey.setPressed(false);
        mc.options.jumpKey.setPressed(false);
        mc.options.sprintKey.setPressed(false);
    }

    private Result replan() {
        path = null; repaths++;
        return repaths > 6 ? Result.FAILED : Result.RUNNING;
    }

    public Result tick(MinecraftClient mc) {
        ClientPlayerEntity p = mc.player;
        if (!active || p == null || mc.world == null) return Result.FAILED;
        if (p.getEyePos().distanceTo(goal) <= range) { releaseKeys(mc); return Result.ARRIVED; }

        if (path == null) {
            releaseKeys(mc);
            if (retryWait > 0) { retryWait--; return Result.RUNNING; }
            path = PathFinder.find(mc.world, p.getBlockPos(), goal, range);
            index = 0; stuckTicks = 0; bestDist = Double.MAX_VALUE;
            if (path == null || path.isEmpty()) {
                path = null; repaths++;
                if (repaths > 3) return Result.FAILED;
                retryWait = 20; // chờ chunk tải thêm rồi thử lại
                return Result.RUNNING;
            }
        }

        while (index < path.size()) {
            BlockPos n = path.get(index);
            double dx = n.getX() + 0.5 - p.getX(), dz = n.getZ() + 0.5 - p.getZ();
            double dy = p.getY() - n.getY();
            if (dx * dx + dz * dz < 0.16 && dy < 1.1 && dy > -1.1) {
                index++; stuckTicks = 0; bestDist = Double.MAX_VALUE;
            } else break;
        }
        if (index >= path.size()) return replan();

        BlockPos n = path.get(index);
        double nx = n.getX() + 0.5, nz = n.getZ() + 0.5;
        double dx = nx - p.getX(), dz = nz - p.getZ();
        double hd = Math.sqrt(dx * dx + dz * dz);
        if (hd > 4.5 || Math.abs(n.getY() - p.getY()) > 4.5) return replan();

        float yaw = Rotation.yawTo(p.getX(), p.getZ(), nx, nz);
        Rotation.smoothYaw(p, yaw, 30f);
        Rotation.smoothPitch(p, 8f, 10f);
        float err = Math.abs(MathHelper.wrapDegrees(yaw - p.getYaw()));

        boolean forward = err < 60f;
        boolean needUp = n.getY() > p.getY() + 0.5;
        boolean jump = (p.isOnGround() && (needUp || (p.horizontalCollision && forward))) || p.isTouchingWater();
        boolean sprint = err < 12f && !p.isTouchingWater() && hd > 1.0 && path.size() - index > 3;
        mc.options.forwardKey.setPressed(forward);
        mc.options.jumpKey.setPressed(jump);
        mc.options.sprintKey.setPressed(sprint);

        if (hd < bestDist - 0.05) { bestDist = hd; stuckTicks = 0; }
        else if (++stuckTicks > 60) { releaseKeys(mc); return replan(); }
        return Result.RUNNING;
    }
}
