package dadou.banyun;

import dadou.banyun.core.PearlSim;
import dadou.banyun.core.PearlSim.Box;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * 末影珍珠在 1.21.4 服务器上每一刻怎么走。照着服务器自己的写法一步一步抄下来的：
 * ThrowableProjectile.tick、Entity.checkInsideBlocks、BlockGetter.boxTraverseBlocks / addCollisionsAlongTravel、
 * BubbleColumnBlock.entityInside、Entity.updateFluidHeightAndDoFluidPushing、AABB.clip。
 * 和插件里的 PearlSim 不共用任何算法代码，专门用来对答案。
 */
final class Ref1214 {
    static final int AIR = 0, OTHER = 1, WATER = 2, UP = 3, DOWN = 4;
    private static final double W = 0.25, HALF = 0.125;

    interface Kinds {
        int at(int x, int y, int z);
    }

    /** 拿模拟器用的那份水柱描述，换成这里的格式。水柱以外的格子都当成没有水的方块。 */
    static Kinds of(PearlSim.World w) {
        return (x, y, z) -> {
            if (x != w.cx() || z != w.cz()) return OTHER;
            int i = y - w.base();
            if (i < 0) return OTHER;
            if (i >= w.column().length) return AIR;
            return switch (w.column()[i]) {
                case PearlSim.EMPTY -> AIR;
                case PearlSim.STILL -> WATER;
                case PearlSim.UP -> UP;
                case PearlSim.DOWN -> DOWN;
                default -> OTHER;
            };
        };
    }

    private final Kinds kinds;
    List<Box> boxes;
    double x, y, z, vx, vy, vz;
    boolean wasTouchingWater, firstTick = true;
    /** 砸到的那一块。 */
    Box hit;

    Ref1214(Kinds kinds, List<Box> boxes, double x, double y, double z, double[] v) {
        this.kinds = kinds;
        this.boxes = boxes;
        this.x = x;
        this.y = y;
        this.z = z;
        vx = v[0];
        vy = v[1];
        vz = v[2];
    }

    /** Projectile.shootFromRotation + getMovementToShoot：方向归一化，每个轴加三角分布的散布，再乘 1.5。 */
    static double[] shoot(double yaw, double pitch, Random r) {
        double ry = yaw * (Math.PI / 180), rp = pitch * (Math.PI / 180);
        double fx = -Math.sin(ry) * Math.cos(rp), fy = -Math.sin(rp), fz = Math.cos(ry) * Math.cos(rp);
        double len = Math.sqrt(fx * fx + fy * fy + fz * fz);
        double[] v = {fx / len, fy / len, fz / len};
        for (int i = 0; i < 3; i++) v[i] = (v[i] + 0.0172275 * (r.nextDouble() - r.nextDouble())) * 1.5;
        return v;
    }

    /** 走一刻。砸到东西返回 true。 */
    boolean tick() {
        // handleFirstTickBubbleColumn
        if (firstTick) for (int[] p : betweenClosed(x - HALF, y, z - HALF, x + HALF, y + W, z + HALF)) inside(p);
        // applyGravity
        vy -= 0.03;
        // applyInertia：阻力是 float 常数再转成 double
        double f = wasTouchingWater ? (double) 0.8f : (double) 0.99f;
        vx *= f;
        vy *= f;
        vz *= f;
        // getHitResultOnMoveVector：从位置到位置加速度拉一条线，看最先碰到哪个碰撞箱
        double ox = x, oy = y, oz = z, t = 2;
        for (Box b : boxes) {
            double e = clip(b, ox, oy, oz, ox + vx, oy + vy, oz + vz);
            if (e < t) {
                t = e;
                hit = b;
            }
        }
        if (hit != null) {
            x = ox + vx * t;
            y = oy + vy * t;
            z = oz + vz * t;
        } else {
            x = ox + vx;
            y = oy + vy;
            z = oz + vz;
        }
        // applyEffectsFromBlocks → checkInsideBlocks(旧位置, 新位置)
        for (int[] p : traverse(ox, oy, oz, x, y, z)) inside(p);
        // Entity.baseTick → updateInWaterStateAndDoFluidPushing
        wasTouchingWater = touchingWater();
        firstTick = false;
        return hit != null;
    }

    /** BlockState.entityInside，这里只有气泡柱有效果。 */
    private void inside(int[] p) {
        int k = kinds.at(p[0], p[1], p[2]);
        if (k != UP && k != DOWN) return;
        boolean down = k == DOWN;
        if (kinds.at(p[0], p[1] + 1, p[2]) == AIR) vy = down ? Math.max(-0.9, vy - 0.03) : Math.min(1.8, vy + 0.1); // onAboveBubbleCol
        else vy = down ? Math.max(-0.3, vy - 0.03) : Math.min(0.7, vy + 0.06); // onInsideBubbleColumn
    }

    /** BlockPos.betweenClosed(AABB)。 */
    private static List<int[]> betweenClosed(double x1, double y1, double z1, double x2, double y2, double z2) {
        List<int[]> l = new ArrayList<>();
        for (int bx = fl(x1); bx <= fl(x2); bx++)
            for (int by = fl(y1); by <= fl(y2); by++)
                for (int bz = fl(z1); bz <= fl(z2); bz++) l.add(new int[]{bx, by, bz});
        return l;
    }

    /** BlockGetter.boxTraverseBlocks：这一刻的移动经过了哪些方块。每个方块只算一次。 */
    private static List<int[]> traverse(double sx, double sy, double sz, double ex, double ey, double ez) {
        double dx = ex - sx, dy = ey - sy, dz = ez - sz;
        double minX = ex - HALF, minY = ey, minZ = ez - HALF;
        List<int[]> end = betweenClosed(minX, minY, minZ, ex + HALF, ey + W, ez + HALF);
        if (dx * dx + dy * dy + dz * dz < (double) (0.99999f * 0.99999f)) return end;
        Set<String> seen = new LinkedHashSet<>();
        List<int[]> out = new ArrayList<>();
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz), nx = dx / len * 1e-7, ny = dy / len * 1e-7, nz = dz / len * 1e-7;
        double[] to = {minX + nx, minY + ny, minZ + nz}, from = {minX - dx - nx, minY - dy - ny, minZ - dz - nz};
        along(seen, out, from, to);
        for (int[] p : end) if (seen.add(p[0] + "," + p[1] + "," + p[2])) out.add(p);
        return out;
    }

    /** BlockGetter.addCollisionsAlongTravel：箱子最小的那个角沿着路线一格一格走，走进哪格，就把那格和箱子伸到的格子都记上。 */
    private static void along(Set<String> seen, List<int[]> out, double[] s, double[] e) {
        double dx = e[0] - s[0], dy = e[1] - s[1], dz = e[2] - s[2];
        int i = fl(s[0]), j = fl(s[1]), k = fl(s[2]);
        int l = sign(dx), m = sign(dy), n = sign(dz);
        double d = l == 0 ? Double.MAX_VALUE : l / dx, ee = m == 0 ? Double.MAX_VALUE : m / dy, f = n == 0 ? Double.MAX_VALUE : n / dz;
        double g = d * (l > 0 ? 1.0 - frac(s[0]) : frac(s[0]));
        double h = ee * (m > 0 ? 1.0 - frac(s[1]) : frac(s[1]));
        double o = f * (n > 0 ? 1.0 - frac(s[2]) : frac(s[2]));
        int p = 0;
        while (g <= 1.0 || h <= 1.0 || o <= 1.0) {
            if (g < h) {
                if (g < o) {
                    i += l;
                    g += d;
                } else {
                    k += n;
                    o += f;
                }
            } else if (h < o) {
                j += m;
                h += ee;
            } else {
                k += n;
                o += f;
            }
            if (p++ > 16) break;
            double[] c = cell(i, j, k, s, e);
            if (c == null) continue;
            double q = clamp(c[0], i + 1.0E-5F, i + 1.0 - 1.0E-5F), r = clamp(c[1], j + 1.0E-5F, j + 1.0 - 1.0E-5F), t = clamp(c[2], k + 1.0E-5F, k + 1.0 - 1.0E-5F);
            for (int bx = i; bx <= fl(q + W); bx++)
                for (int by = j; by <= fl(r + W); by++)
                    for (int bz = k; bz <= fl(t + W); bz++) if (seen.add(bx + "," + by + "," + bz)) out.add(new int[]{bx, by, bz});
        }
    }

    /** AABB.clip(格子, 起点, 终点)：线段从哪个点进入这一格。起点就在格子里、或者根本没进去，返回 null。 */
    private static double[] cell(int i, int j, int k, double[] s, double[] e) {
        double t = face(i, j, k, i + 1, j + 1, k + 1, s[0], s[1], s[2], e[0], e[1], e[2]);
        return t > 1 ? null : new double[]{s[0] + t * (e[0] - s[0]), s[1] + t * (e[1] - s[1]), s[2] + t * (e[2] - s[2])};
    }

    /** AABB.getDirection + clipPoint：线段从外面穿进箱子的某个面时走了多远（0 到 1 之间，不含两头）。没有返回 2。 */
    private static double face(double x1, double y1, double z1, double x2, double y2, double z2, double sx, double sy, double sz, double ex, double ey, double ez) {
        double dx = ex - sx, dy = ey - sy, dz = ez - sz, best = 1.0;
        boolean any = false;
        double[][] tries = {
            {dx, dx > 1e-7 ? x1 : x2, sx, sy, sz, dy, dz, y1, y2, z1, z2},
            {dy, dy > 1e-7 ? y1 : y2, sy, sz, sx, dz, dx, z1, z2, x1, x2},
            {dz, dz > 1e-7 ? z1 : z2, sz, sx, sy, dx, dy, x1, x2, y1, y2},
        };
        for (double[] q : tries) {
            if (Math.abs(q[0]) <= 1e-7) continue;
            double d = (q[1] - q[2]) / q[0], a = q[3] + d * q[5], b = q[4] + d * q[6];
            if (0.0 < d && d < best && q[7] - 1e-7 < a && a < q[8] + 1e-7 && q[9] - 1e-7 < b && b < q[10] + 1e-7) {
                best = d;
                any = true;
            }
        }
        return any ? best : 2;
    }

    /** VoxelShape.clip：起点（往前挪千分之一）已经在碰撞箱里就当场算碰到，否则看从哪个面穿进去。 */
    private static double clip(Box b, double sx, double sy, double sz, double ex, double ey, double ez) {
        double dx = ex - sx, dy = ey - sy, dz = ez - sz;
        if (dx * dx + dy * dy + dz * dz < 1e-7) return 2;
        double px = sx + dx * 0.001, py = sy + dy * 0.001, pz = sz + dz * 0.001;
        if (px >= b.x1() && px < b.x2() && py >= b.y1() && py < b.y2() && pz >= b.z1() && pz < b.z2()) return 0.001;
        return face(b.x1(), b.y1(), b.z1(), b.x2(), b.y2(), b.z2(), sx, sy, sz, ex, ey, ez);
    }

    /** Entity.updateFluidHeightAndDoFluidPushing 里判断「碰没碰到水」的那一半。 */
    private boolean touchingWater() {
        double minX = x - HALF + 0.001, minY = y + 0.001, minZ = z - HALF + 0.001, maxX = x + HALF - 0.001, maxY = y + W - 0.001, maxZ = z + HALF - 0.001;
        boolean flag = false;
        for (int bx = fl(minX); bx < ce(maxX); bx++)
            for (int by = fl(minY); by < ce(maxY); by++)
                for (int bz = fl(minZ); bz < ce(maxZ); bz++) {
                    if (kinds.at(bx, by, bz) < WATER) continue;
                    // FluidState.getHeight：上面还是水就是 1，否则 8/9；都是 float
                    float height = kinds.at(bx, by + 1, bz) >= WATER ? 1.0f : 8 / 9.0f;
                    double surface = (float) by + height;
                    if (surface >= minY) flag = true;
                }
        return flag;
    }

    private static int fl(double v) {
        return (int) Math.floor(v);
    }

    private static int ce(double v) {
        return (int) Math.ceil(v);
    }

    private static int sign(double v) {
        return v == 0 ? 0 : v > 0 ? 1 : -1;
    }

    private static double frac(double v) {
        return v - Math.floor(v);
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : Math.min(v, hi);
    }
}
