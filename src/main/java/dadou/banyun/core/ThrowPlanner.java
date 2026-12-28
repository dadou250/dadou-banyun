package dadou.banyun.core;

import java.util.ArrayList;
import java.util.List;

/**
 * 算「站哪、看哪、能不能扔」。
 * 站法就是你平时那样：蹲在水柱边上，身体探出去一点，低头往下扔。
 */
public final class ThrowPlanner {
    /** 蹲下时眼睛高度 1.27，珍珠从眼睛下面 0.1 飞出。 */
    public static final double SNEAK_EYE = 1.27;
    public static final double START_BELOW_EYE = 0.1;
    /** 身体中心探出边缘多少，依次试。原版蹲着最多探 0.3，再多就掉下去了。 */
    public static final double[] OVERHANGS = {0.20, 0.24, 0.27};
    /** 正常情况下全程离墙至少要有这么多，低于它就不扔。 */
    public static final double MIN_GAP = 0.05;
    /** 珍珠沉到最低点时，离水底至少要有这么多，不然不扔：碰到水底的灵魂沙也会触发，人会被传送进水柱。 */
    public static final double MIN_FLOOR = 0.3;
    /** 离水底不到这么多就提醒一句水柱偏浅。 */
    public static final double ROOMY = 0.8;

    /**
     * @param gap     全程离墙和活板门最近多少
     * @param shallow 能扔，但水柱偏浅，离水底不远
     * @param floor   最低点离水底多远
     */
    public record Aim(double yaw, double pitch, double gap, boolean shallow, double floor) {
    }

    /** 站位 + 角度的完整方案。 */
    public record Plan(Side side, double overhang, Aim aim) {
    }

    /**
     * 水柱某一边的站位。
     *
     * @param dx,dz 从水柱指向站位的方向
     * @param feet  脚底高度
     */
    public record Side(int dx, int dz, double feet) {
        /** 站位所在那一格的中心。 */
        public double cellX(PearlSim.World w) {
            return w.cx() + 0.5 + dx;
        }

        public double cellZ(PearlSim.World w) {
            return w.cz() + 0.5 + dz;
        }

        /** 离水柱中心 back 格的点。0.5 就是边缘。 */
        public double atX(PearlSim.World w, double back) {
            return w.cx() + 0.5 + dx * back;
        }

        public double atZ(PearlSim.World w, double back) {
            return w.cz() + 0.5 + dz * back;
        }

        public double throwX(PearlSim.World w, double overhang) {
            return atX(w, 0.5 - overhang);
        }

        public double throwZ(PearlSim.World w, double overhang) {
            return atZ(w, 0.5 - overhang);
        }

        /** 蹲在边上时身体占的空间。 */
        public PearlSim.Box body(PearlSim.World w, double overhang) {
            double x = throwX(w, overhang), z = throwZ(w, overhang);
            return new PearlSim.Box(x - 0.299, feet + 0.001, z - 0.299, x + 0.299, feet + 1.5, z + 0.299);
        }
    }

    private static final double[][] SPREADS = spreads();
    /** 粗找时用的几种散布：不偏、往四个方向偏到头、往下偏到头（沉得最深）。 */
    private static final double[][] ROUGH = {SPREADS[0], SPREADS[1], SPREADS[5], SPREADS[9], SPREADS[13], SPREADS[18]};

    private ThrowPlanner() {
    }

    private static double[][] spreads() {
        List<double[]> l = new ArrayList<>();
        l.add(new double[]{0, 0, 0});
        double s = PearlSim.SPREAD;
        for (int a = 0; a < 16; a++) {
            double r = Math.PI * 2 * a / 16;
            double cx = Math.cos(r), cz = Math.sin(r);
            // 原版每个轴独立取值，最坏情况在正方形的边上
            double k = s / Math.max(Math.abs(cx), Math.abs(cz));
            l.add(new double[]{cx * k, 0, cz * k});
        }
        l.add(new double[]{0, s, 0});
        l.add(new double[]{0, -s, 0});
        return l.toArray(new double[0][]);
    }

    /** 每一边都算一遍，能扔的留下。这个要算上百毫秒，放到后台去做。 */
    public static List<Plan> plans(PearlSim.World w, List<Side> sides) {
        List<Plan> l = new ArrayList<>();
        for (Side s : sides) {
            Plan p = plan(w, s);
            if (p != null) l.add(p);
        }
        return l;
    }

    /** 这一边能不能扔、怎么扔最稳。站不下或者没有安全角度返回 null。 */
    public static Plan plan(PearlSim.World w, Side side) {
        Plan best = null;
        for (double o : OVERHANGS) {
            PearlSim.Box body = side.body(w, o);
            if (w.boxes().stream().anyMatch(body::hits)) continue;
            Aim a = aim(w, side.throwX(w, o), side.feet, side.throwZ(w, o), SNEAK_EYE);
            if (a == null || a.gap < MIN_GAP) continue;
            if (best == null || a.gap > best.aim.gap + 0.01) best = new Plan(side, o, a);
        }
        return best;
    }

    /** 站在 (x, feet, z) 蹲着，找一个最稳的角度。找不到返回 null。 */
    public static Aim aim(PearlSim.World w, double x, double feet, double z, double eye) {
        double y = feet + eye - START_BELOW_EYE;
        List<Aim> found = new ArrayList<>();
        // 先粗找：只算到珍珠沉到最低点，后面按一条竖线估
        for (double tx = 0.3; tx <= 0.71; tx += 0.2)
            for (double tz = 0.3; tz <= 0.71; tz += 0.2) {
                double yaw = yaw(x, z, w.cx() + tx, w.cz() + tz);
                for (double pitch = 90; pitch >= 76; pitch -= 1.0) add(found, test(w, x, y, z, yaw, pitch, ROUGH, false));
            }
        if (found.isEmpty()) return null;
        found.sort(STEADIEST);
        // 再在最好的附近细找
        Aim c = found.get(0);
        for (double dy = -15; dy <= 15; dy += 7.5)
            for (double dp = -0.6; dp <= 0.61; dp += 0.3)
                if (c.pitch + dp <= 90) add(found, test(w, x, y, z, c.yaw + dy, c.pitch + dp, ROUGH, false));
        found.sort(STEADIEST);
        // 最后从最稳的开始，一刻一刻算到珍珠浮上来晃稳为止、带上全部散布再验。够稳了就用它，不然在验过的里面挑最稳的
        Aim best = null;
        for (int i = 0; i < found.size() && i < 12; i++) {
            Aim a = test(w, x, y, z, found.get(i).yaw, found.get(i).pitch);
            if (a == null) continue;
            if (best == null || a.gap > best.gap) best = a;
            if (a.gap >= 0.15) break;
        }
        return best;
    }

    private static final java.util.Comparator<Aim> STEADIEST = (a, b) -> Double.compare(b.gap, a.gap);

    private static void add(List<Aim> l, Aim a) {
        if (a != null) l.add(a);
    }

    /** 指定角度试扔：带上最坏的随机散布，从出手一直到浮上来晃稳，都不能碰到东西。 */
    public static Aim test(PearlSim.World w, double x, double y, double z, double yaw, double pitch) {
        return test(w, x, y, z, yaw, pitch, SPREADS, true);
    }

    private static Aim test(PearlSim.World w, double x, double y, double z, double yaw, double pitch, double[][] spreads, boolean full) {
        double gap = 9, floor = 9;
        for (double[] e : spreads) {
            PearlSim.Shot s = PearlSim.fly(w, x, y, z, yaw, pitch, e[0], e[1], e[2], full);
            if (!s.ok()) return null;
            gap = Math.min(gap, s.gap());
            floor = Math.min(floor, s.floor());
        }
        if (floor < MIN_FLOOR && !w.soft()) return null;
        return new Aim(yaw, pitch, gap, floor < ROOMY, floor);
    }

    /**
     * 水柱本身有没有毛病：没有气泡、气泡往下吸、太浅。和站哪一边、朝哪扔都没关系，换个角度也救不了。
     * 没毛病返回 null，否则是给人看的话。
     *
     * @param sides 水柱四边能站人的位置。只要有一边站着扔不会砸到底，就不算太浅
     */
    public static String flaw(PearlSim.World w, List<Side> sides) {
        // 比真正扔的时候的要求松一点点：差一丝的交给试扔去判断，这里只拦明摆着不行的
        return flaw(w, sides, MIN_FLOOR - 0.05);
    }

    /** 四边都算不出能扔的角度时，看看是不是因为水柱浅。是的话返回给人看的话，不是返回 null。 */
    public static String why(PearlSim.World w, List<Side> sides) {
        return flaw(w, sides, MIN_FLOOR + 0.1);
    }

    /** @param need 直着往下扔，最低点离水底不到这么多就算太浅 */
    private static String flaw(PearlSim.World w, List<Side> sides, double need) {
        if (!w.bubbles()) return w.sucks()
            ? "水柱里的气泡是往下吸的（最底下垫的是岩浆块），珍珠浮不起来。把最底下换成灵魂沙"
            : "水柱里没有气泡，珍珠会一直沉到水底触发掉。最底下要放灵魂沙，而且从下到上每一格都得是水源";
        if (w.soft()) return null;
        List<Double> stands = new ArrayList<>();
        for (Side s : sides) stands.add(s.feet());
        // 四边都站不了人的时候，按站在和水面齐平的地上算
        if (stands.isEmpty()) stands.add(Math.floor(w.waterTop()) + 1);
        double best = -2, feet = stands.get(0);
        for (double f : stands) {
            PearlSim.Dive d = w.dive(f);
            if (!d.floats()) return "珍珠在这根水柱里浮不起来，会一直沉到水底触发掉";
            double room = d.hit() ? -1 : d.lowest() - w.waterLow();
            if (room > best) {
                best = room;
                feet = f;
            }
        }
        if (best >= need) return null;
        // 假如水柱够深，珍珠最低会沉到哪。照这个算还要往下挖几格
        int more = 1;
        while (more < 12 && deeper(w, more).dive(feet).lowest() - (w.waterLow() - more) < ROOMY) more++;
        return "水柱太浅。从边上往下扔，珍珠" + (best < 0 ? "会砸到水底的灵魂沙" : "离水底只差 " + String.format(java.util.Locale.ROOT, "%.1f", Math.max(0, best)) + " 格")
            + "；一碰到水底就会触发，人被传送进水柱里，珍珠也没了。把水柱再往下挖深 " + more + " 格（灵魂沙挪到最底下，中间每一格都要是水源）";
    }

    /** 同一根水柱，假如再往下挖深 more 格会是什么样。只用来算要挖多深，不带墙。 */
    private static PearlSim.World deeper(PearlSim.World w, int more) {
        byte[] old = w.column(), c = new byte[old.length + more];
        c[0] = PearlSim.OTHER;
        for (int i = 1; i <= more; i++) c[i] = PearlSim.UP;
        System.arraycopy(old, 1, c, more + 1, old.length - 1);
        return new PearlSim.World(List.of(), w.cx(), w.cz(), w.waterTop(), w.waterLow() - more, w.base() - more, c, false);
    }

    public static double yaw(double x, double z, double tx, double tz) {
        double dx = tx - x, dz = tz - z;
        if (dx * dx + dz * dz < 1e-8) return 0;
        return Math.toDegrees(Math.atan2(dz, dx)) - 90;
    }
}
