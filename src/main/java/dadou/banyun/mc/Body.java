package dadou.banyun.mc;

import net.minecraft.client.KeyMapping;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 控制身体：按键、转头、找一个真能看见的点。全部走原版的正常操作，不发假包。 */
public final class Body {
    /** 眼睛到方块最远点多远。原版是 4.5，留一点余量。 */
    public static final double REACH = 4.25;

    /** 一共看过多少条视线。用来控制一刻里别看太多。 */
    static int rays;

    private boolean holding;

    // ------------------------------------------------------------------ 按键

    /** 按下或松开一个键。开了「切换潜行」时按一下是切换，所以要看实际状态。 */
    private static void press(KeyMapping key, boolean want) {
        if (key.isDown() == want) return;
        key.setDown(want);
        if (key.isDown() != want) key.setDown(true);
    }

    public void move(boolean forward, boolean back, boolean jump, boolean sneak) {
        holding = true;
        press(mc.options.keyUp, forward);
        press(mc.options.keyDown, back);
        press(mc.options.keyLeft, false);
        press(mc.options.keyRight, false);
        press(mc.options.keyJump, jump);
        press(mc.options.keyShift, sneak);
    }

    /** 站直。蹲着点方块时，手里的东西会被放出去。 */
    public void stand() {
        press(mc.options.keyShift, false);
    }

    public void release() {
        if (!holding) return;
        holding = false;
        press(mc.options.keyUp, false);
        press(mc.options.keyDown, false);
        press(mc.options.keyJump, false);
        press(mc.options.keyShift, false);
    }

    // ------------------------------------------------------------------ 转头

    /** 鼠标最小转动幅度。按它取整，转出来的角度和真人用鼠标转的一样。 */
    static double step() {
        double f = mc.options.sensitivity().get() * 0.6 + 0.2;
        return f * f * f * 8 * 0.15;
    }

    public static float roundYaw(double yaw) {
        return roundYaw(mc.player.getYRot(), yaw, step());
    }

    public static float roundPitch(double pitch) {
        return roundPitch(mc.player.getXRot(), pitch, step());
    }

    /** 同上，但现在的角度和最小转动幅度由外面给。不碰游戏里的东西，可以在后台算。 */
    static float roundYaw(float now, double yaw, double s) {
        double d = Mth.wrapDegrees((float) yaw - now);
        return (float) (now + Math.round(d / s) * s);
    }

    static float roundPitch(float now, double pitch, double s) {
        return (float) Math.max(-90, Math.min(90, now + Math.round((pitch - now) / s) * s));
    }

    /** 这个号的视角：想看哪、服务器以为我在看哪。 */
    static final class View {
        /** 这一刻摆过角度没有，摆的是多少。有的功能每刻都会把视角拧回去，所以走路前、发给服务器前都要再摆一次。 */
        private boolean aimed;
        private float yaw, pitch;
        /** 摆好的角度，连着多少次到下一刻就被别的功能改掉了。 */
        private int undone;
        /** 服务器最后收到的角度。发包可能在别的线程，所以要 volatile。 */
        private volatile float toldYaw = Float.NaN, toldPitch = Float.NaN;
        /** 摆好了角度，却连一次「发出去了」都没听到过，有多少刻了。 */
        private int deaf;
    }

    private static View view = new View();

    public static void turn(float yaw, float pitch) {
        mc.player.setYRot(yaw);
        mc.player.setXRot(pitch);
        view.aimed = true;
        view.yaw = yaw;
        view.pitch = pitch;
    }

    private static boolean kept() {
        return mc.player.getYRot() == view.yaw && mc.player.getXRot() == view.pitch;
    }

    /** 每刻最开头叫一次：看看上一刻摆好的角度还在不在。 */
    public static void begin() {
        if (view.aimed && mc.player != null) {
            view.undone = kept() ? 0 : view.undone + 1;
            if (Float.isNaN(view.toldYaw)) view.deaf++;
        }
        view.aimed = false;
    }

    /** 马上要走路，或者要把角度发给服务器了。这一刻摆好的角度要是又被改掉了，摆回来。 */
    public static void hold() {
        if (view.aimed && mc.player != null && !kept()) turn(view.yaw, view.pitch);
    }

    /** 有别的功能一直在把视角拧回去。 */
    public static boolean fought() {
        return view.undone >= 10;
    }

    /** 真的把这个角度发出去了。 */
    public static void told(float yaw, float pitch) {
        view.toldYaw = yaw;
        view.toldPitch = pitch;
    }

    /** 重新进服了，之前发过的都不算数。 */
    public static void forget() {
        view = new View();
    }

    /**
     * 服务器现在知道的就是这个角度。
     * 从来没听到过「发出去了」（别的模组把这个消息弄没了）的话，不能一直干等，摆够两秒就当它知道了。
     */
    static boolean known(float yaw, float pitch) {
        return Float.isNaN(view.toldYaw) ? view.deaf > 40 : near(view.toldYaw, view.toldPitch, yaw, pitch);
    }

    /** 两个角度算不算一样。小数误差不管。 */
    static boolean near(float yaw1, float pitch1, float yaw2, float pitch2) {
        return Math.abs(Mth.wrapDegrees(yaw1 - yaw2)) < 0.01f && Math.abs(pitch1 - pitch2) < 0.01f;
    }

    /** 从 e 看向 p 的角度：{左右, 上下}。 */
    static double[] angles(Vec3 e, Vec3 p) {
        double dx = p.x - e.x, dy = p.y - e.y, dz = p.z - e.z;
        return new double[]{Math.toDegrees(Math.atan2(dz, dx)) - 90, -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)))};
    }

    /** 从 e 按这个角度看过去，指着哪个方块。 */
    static BlockHitResult ray(Vec3 e, double yaw, double pitch) {
        rays++;
        double ry = Math.toRadians(yaw), rp = Math.toRadians(pitch);
        Vec3 to = new Vec3(e.x - Math.sin(ry) * Math.cos(rp) * 4.5, e.y - Math.sin(rp) * 4.5, e.z + Math.cos(ry) * Math.cos(rp) * 4.5);
        return mc.level.clip(new ClipContext(e, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
    }

    private static final double[] COARSE = {0.5, 0.2, 0.8};
    /** 门板关上后只露出一条边，要找得细一点才找得到稳的点。 */
    static final double[] FINE = {0.5, 0.3, 0.7, 0.1, 0.9};
    /** 准星偏这么多度也得还在目标上，才算瞄得稳。 */
    private static final double WOBBLE = 0.5;

    /**
     * 从某个眼睛位置看过去，方块上有没有一个没被挡住、够得着、而且瞄得稳的点。没有返回 null。
     * 只露出一条缝的不要：转头的角度是一格一格的，差一点就会点到旁边。
     */
    public static Vec3 visible(Vec3 eye, BlockPos pos, boolean fine) {
        return search(eye, pos, fine ? FINE : COARSE, true);
    }

    /** 真的要点的时候用：先找稳的点，找得更细，实在没有再退一步。 */
    public static Vec3 target(Vec3 eye, BlockPos pos) {
        Vec3 p = search(eye, pos, COARSE, true);
        if (p == null) p = search(eye, pos, FINE, true);
        return p == null ? search(eye, pos, FINE, false) : p;
    }

    private static Vec3 search(Vec3 eye, BlockPos pos, double[] steps, boolean steady) {
        VoxelShape shape = mc.level.getBlockState(pos).getShape(mc.level, pos);
        if (shape.isEmpty()) return null;
        for (AABB b : shape.toAabbs())
            for (double fx : steps)
                for (double fy : steps)
                    for (double fz : steps) {
                        Vec3 p = new Vec3(pos.getX() + b.minX + (b.maxX - b.minX) * fx, pos.getY() + b.minY + (b.maxY - b.minY) * fy, pos.getZ() + b.minZ + (b.maxZ - b.minZ) * fz);
                        if (sees(eye, p, pos) && (!steady || steady(eye, p, pos))) return p;
                    }
        return null;
    }

    /** 粗略看一眼：从这里直直看过去，能不能点到这个方块的正中间。只花一条视线，拿来比较哪个位置好。 */
    static boolean glance(Vec3 eye, BlockPos pos) {
        return sees(eye, new Vec3(pos.getX() + 0.5, pos.getY() + 0.45, pos.getZ() + 0.5), pos);
    }

    private static boolean sees(Vec3 eye, Vec3 p, BlockPos pos) {
        double dx = p.x - eye.x, dy = p.y - eye.y, dz = p.z - eye.z, d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d > REACH || d < 1e-4) return false;
        double k = (d + 0.05) / d;
        rays++;
        return hits(mc.level.clip(new ClipContext(eye, new Vec3(eye.x + dx * k, eye.y + dy * k, eye.z + dz * k),
            ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player)), pos);
    }

    private static boolean steady(Vec3 eye, Vec3 p, BlockPos pos) {
        double[] a = angles(eye, p);
        return hits(ray(eye, a[0] - WOBBLE, a[1]), pos) && hits(ray(eye, a[0] + WOBBLE, a[1]), pos)
            && hits(ray(eye, a[0], a[1] - WOBBLE), pos) && hits(ray(eye, a[0], a[1] + WOBBLE), pos);
    }

    private static boolean hits(BlockHitResult h, BlockPos pos) {
        return h.getType() == HitResult.Type.BLOCK && h.getBlockPos().equals(pos);
    }

    /** 基本停下来了：还有一点点滑，但已经不影响看准和点箱子。 */
    static boolean slow() {
        Vec3 v = mc.player.getDeltaMovement();
        return v.x * v.x + v.z * v.z < 0.005 && (mc.player.onGround() || mc.player.isInWater());
    }

    public static boolean still() {
        Vec3 v = mc.player.getDeltaMovement();
        return v.x * v.x + v.z * v.z < 1e-5 && (mc.player.onGround() || mc.player.isInWater());
    }
}
