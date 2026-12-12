package com.autoender;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Xoay góc nhìn mượt (chỉ trong game, không đụng chuột hệ thống). */
public final class Rotation {
    private Rotation() {}

    public static float yawTo(double fx, double fz, double tx, double tz) {
        return (float) (Math.toDegrees(Math.atan2(tz - fz, tx - fx)) - 90.0);
    }

    public static float pitchTo(Vec3d eye, Vec3d t) {
        double dx = t.x - eye.x, dz = t.z - eye.z;
        return (float) -Math.toDegrees(Math.atan2(t.y - eye.y, Math.sqrt(dx * dx + dz * dz)));
    }

    public static float step(float cur, float target, float max) {
        float diff = MathHelper.wrapDegrees(target - cur);
        float s = diff * 0.45f;
        if (Math.abs(s) < 0.3f) s = diff;
        return cur + MathHelper.clamp(s, -max, max);
    }

    public static void smoothYaw(ClientPlayerEntity p, float target, float max) {
        p.setYaw(step(p.getYaw(), target, max));
    }

    public static void smoothPitch(ClientPlayerEntity p, float target, float max) {
        p.setPitch(MathHelper.clamp(step(p.getPitch(), target, max), -90f, 90f));
    }

    /** Trả về true khi đã nhìn đúng hướng (sai số < 4 độ). */
    public static boolean lookAt(ClientPlayerEntity p, Vec3d t, float max) {
        Vec3d e = p.getEyePos();
        float y = yawTo(e.x, e.z, t.x, t.z), pi = pitchTo(e, t);
        smoothYaw(p, y, max);
        smoothPitch(p, pi, max);
        return Math.abs(MathHelper.wrapDegrees(y - p.getYaw())) < 4f && Math.abs(pi - p.getPitch()) < 4f;
    }
}
