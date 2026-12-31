package dadou.banyun.hunt;

/** 把距离和方向写成人话，还有哪些地方不值得记。 */
public final class Where {
    private static final String[] WAY = {"南", "西南", "西", "西北", "北", "东北", "东", "东南"};

    private Where() {
    }

    /** 从自己这里看过去在哪个方向。游戏里往南 z 变大，往东 x 变大。 */
    public static String way(double dx, double dz) {
        double a = Math.toDegrees(Math.atan2(-dx, dz));
        return WAY[Math.floorMod(Math.round((float) (a / 45)), 8)];
    }

    public static String far(double d) {
        return d < 1000 ? Math.round(d) + " 格" : d < 100_000 ? Math.round(d / 100) / 10.0 + " 千格" : Math.round(d / 1000) / 10.0 + " 万格";
    }

    /** 「东北 340 格」。就在脚下的话写「就在这里」。 */
    public static String from(double px, double pz, int x, int z) {
        double dx = x - px, dz = z - pz, d = Math.sqrt(dx * dx + dz * dz);
        return d < 12 ? "就在这里" : way(dx, dz) + " " + far(d);
    }

    /** 「3 分钟前」。 */
    public static String ago(long ms) {
        long s = Math.max(0, ms / 1000);
        return s < 60 ? "刚刚" : s < 3600 ? s / 60 + " 分钟前" : s < 86400 ? s / 3600 + " 小时前" : s / 86400 + " 天前";
    }

    /** 离出生点太近。地狱里 1 格等于外面 8 格。 */
    static boolean spawn(String dim, int x, int z, int radius) {
        int r = dim.equals(Gate.NETHER) ? radius / 8 : radius;
        return Math.abs(x) < r && Math.abs(z) < r;
    }

    /**
     * 2b2t 地狱里的环路离中心多远，照 2b2t 维基上「Nether Highway System」那一页抄的，单位是地狱的格子。
     * 三万格以内每一千格一圈；五万格以内还有横竖每五千格一条的网格。DIAMOND 是斜着放的那几圈。
     */
    private static final int[] RING = {35_000, 40_000, 45_000, 50_000, 62_500, 100_000, 125_000, 250_000, 500_000, 750_000, 1_000_000, 1_250_000, 1_875_000, 2_500_000, 3_750_000},
        DIAMOND = {5_000, 25_000, 50_000, 125_000, 250_000, 500_000, 3_750_000};

    /** 在大路边上。那里到处是路过的人丢的东西。 */
    static boolean road(String dim, int x, int z, int wide, boolean tb) {
        int a = Math.abs(x), b = Math.abs(z);
        // 末地的大路只有四条直的，而且只有 2b2t 修了
        if (dim.equals(Gate.END)) return tb && (a <= wide || b <= wide);
        return a <= wide || b <= wide || Math.abs(a - b) <= wide * 1.4 || tb && dim.equals(Gate.NETHER) && ring(x, z, a, b, wide);
    }

    private static boolean ring(int x, int z, int a, int b, int wide) {
        int m = Math.max(a, b);
        if (m <= 30_000 + wide && near(m, 1000, wide) || m <= 50_000 + wide && (near(a, 5000, wide) || near(b, 5000, wide))) return true;
        for (int r : RING) if (Math.abs(m - r) <= wide) return true;
        for (int r : DIAMOND) if (Math.abs(a + b - r) <= wide * 1.4) return true;
        return x > 0 && Math.abs(z + 4444) <= wide; // 往东去的 4444 大路
    }

    /** 离 step 的整数倍不超过 wide。 */
    private static boolean near(int v, int step, int wide) {
        int d = v % step;
        return Math.min(d, step - d) <= wide;
    }
}
