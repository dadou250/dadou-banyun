package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.List;

/**
 * 阶段飞行：一串目标点。navigator 飞到一个点，就让它接着飞下一个。
 * <p>
 * 这里只管想：到没到、该不该飞下一个、什么时候停住等人。真正开关 navigator 的事都交给 {@link Wheel}，所以能放进模拟里反复演。
 * 卡住自救还是归 {@link Rescue}：它正在动手的时候，这里什么都不做，等它弄完。
 * <p>
 * 不会乱飞的几条：你自己把 navigator 关了、人死了、换了世界、开始搬运，路线都停住，等你点「接着飞」。
 * 重开游戏以后也不会自己飞起来。只有掉线又连回来（还是同一次游戏）才会自己接着飞。
 */
public final class Route {
    /** 最后一个点到了以后做什么。 */
    public static final int STOP = 0, QUIT = 1, HOME = 2, LOOP = 3;
    /** 离这一段的点这么近，它说到了就是真的到了。和自救里用的是同一个数。 */
    public static final double NEAR = Rescue.FAR;
    /** 最多放这么多个点。 */
    public static final int MOST = 200;
    /** 这么久一点都没靠近，后面又还有点，就跳过这一个。 */
    static final long SLOW = 20 * 60_000L;
    /** 靠近了这么多格才算有进展。 */
    private static final double STEP = 64;
    /** 连回来以后等这么久，看它会不会自己飞起来。 */
    static final long BACK = 10_000;
    /** 叫它开，这么久还没开就再叫一次；它自己停在半路，这么久没人接手就再开一次。 */
    static final long START = 5000, RETRY = 10_000;
    /** 再开几次还不行就算了。 */
    static final int TRIES = 3;
    /** 到了一个点，最少歇这么多秒再飞下一个，让它里面的东西停干净。 */
    private static final int REST = 2;
    /** 它的目的地离这一段的点这么近，就还算是这一段：那个点落不下去的时候，它会自己往旁边挪一两格。 */
    private static final double SNAP = 32;
    /** 人离点这么近，不用飞就算到了。 */
    private static final double HERE = 24;
    /** 它的新目的地离人这么近：是它飞进死胡同、自己换到旁边的，不是你改的。那种归自救管。 */
    private static final double SWAP = 200;
    /** 中间的点不用落地：飞到离它这么近，就直接转去下一个点。少落一次地，就少一次在陌生的地方起飞。 */
    private static final double PASS = 64;
    /** 一圈飞得比这还快，说明几个点都挤在一起，转圈没有意思。 */
    private static final long LAP = 20_000;

    /** 路线上的一个点。 */
    public static final class Stop {
        public int x, z;
        /** 0 填的就是飞的那个世界的坐标；1 是主世界的坐标；2 是地狱的坐标。 */
        public int w;
        public String name = "";
        /** 从本子里加的话，是本子里那一条的编号。 */
        public String site = "";
        /** 什么时候到的（电脑上的钟）。0 是还没到。 */
        public long at;
        /** 飞不过去，跳过了。 */
        public boolean skipped;
    }

    /** 存盘的那一份。一个账号一份。 */
    public static final class Data {
        public List<Stop> stops = new ArrayList<>();
        /** 正要去第几个点，从 0 数。等于点的个数就是都去过了。 */
        public int next;
        /** 正在飞。 */
        public boolean on;
        /** 停住了的话，是为什么。 */
        public String why = "";
        public int end = STOP;
        /** 新填的点算主世界的坐标：在地狱里飞会自动除以 8。 */
        public boolean over;
        /** 到了每个点停几秒。 */
        public int wait;
        /** 每到一个点都发手机。飞完那一条不管开没开都会发。 */
        public boolean tell;
        /** 飞不到就跳过。 */
        public boolean skip = true;
        /** 在哪个世界里飞的；从哪里出发的。 */
        public String dim = "";
        public boolean homed;
        public int homeX, homeZ;
        /** 点都去过了，正在飞回出发的地方。 */
        public boolean back;
        /** 飞了几圈；这一次是什么时候开始飞的。 */
        public int laps;
        public long began;
        /** 这一趟路线一共飞了多久（毫秒）。停住等人的时间不算。 */
        public long spent;

        public void fix() {
            if (stops == null) stops = new ArrayList<>();
            stops.removeIf(s -> s == null);
            for (Stop s : stops) {
                if (s.name == null) s.name = "";
                if (s.site == null) s.site = "";
                s.w = Math.max(0, Math.min(2, s.w));
            }
            if (why == null) why = "";
            if (dim == null) dim = "";
            next = Math.max(0, Math.min(stops.size(), next));
            end = Math.max(STOP, Math.min(LOOP, end));
            wait = Math.max(0, Math.min(600, wait));
        }
    }

    /** 动手的那一半。 */
    public interface Wheel {
        void on(int x, int z);

        /** navigator 正飞着的时候，只给它换个目的地，不关它。返回叫没叫成。 */
        boolean aim(int x, int z);

        void off();

        /** 写在聊天栏里。bad 是要你留意的。 */
        void say(String text, boolean bad);

        /** 发到手机。这里给的字里没有坐标。 */
        void ring(String title, String text);

        /** 只写进日志。可以带坐标。 */
        void log(String text);

        void save();

        /** 最后一个点到了，要关掉游戏。 */
        void quit(String why);

        /** 从本子里加的点到了。 */
        void visited(String site);

        /** 自救正在动手的话，请它先停手：这一段不飞了。 */
        void yield(String why);
    }

    /**
     * 每秒看到的样子。
     *
     * @param here     人在世界里，没在排队
     * @param nav      navigator 装着、叫得动
     * @param on       它开着
     * @param quit     它关着，而且是自己停的：到了，或者放弃了
     * @param gx,gz    它现在要去的地方
     * @param rescuing 自救正在动手
     * @param hauling  正在搬运
     * @param close    自救说过：离这个点只差一点点，飞不过去了。没说过是 null
     * @param stumped  自救说过几次「老是自己停，不再管」
     * @param waiting  它在等人：没烟花、没鞘翅，或者被别的功能暂停了。这时候没靠近不能怪这个点
     */
    public record Look(boolean here, boolean alive, String dim, double x, double z, boolean nav, boolean on, boolean quit, int gx, int gz, boolean rescuing, boolean hauling,
                       int[] close, int stumped, boolean waiting) {
    }

    private enum Phase {IDLE, FLY, DETOUR, WAIT}

    private final Wheel wheel;
    private Data d = new Data();
    private Phase phase = Phase.IDLE;
    private long until, issued, offSince, bestAt, backAt;
    private double best = Double.NaN, speed, px = Double.NaN, pz;
    private long pt;
    private boolean seenOn, gone;
    private int tries, stumped = -1;
    private long lapAt, ticked;
    /** 什么时候叫它在半空换的目标。换成了、或者等够了就清零。 */
    private long aimedAt;
    /** 这一秒已经请自救放过手了。 */
    private long yieldedAt;
    /** 叫它换目标以后，最多等这么久看它换没换。 */
    private static final long AIM = 3000;
    /** 路线飞完的时候人在哪。 */
    private boolean rested;
    private double restX, restZ;

    public Route(Wheel wheel) {
        this.wheel = wheel;
    }

    // ------------------------------------------------------------------ 这一份路线

    public Data data() {
        return d;
    }

    /** 读进一份存着的。上次没飞完的不会自己飞起来。 */
    public void load(Data data) {
        d = data == null ? new Data() : data;
        d.fix();
        if (d.on) {
            d.on = false;
            d.why = "上次没飞完";
        }
        phase = Phase.IDLE;
        gone = false;
        backAt = 0;
    }

    /** 加一个点。返回为什么没加上，加上了是 null。 */
    public String add(int x, int z, int w, String name, String site) {
        if (d.stops.size() >= MOST) return "最多放 " + MOST + " 个点";
        if (!d.stops.isEmpty()) {
            Stop last = d.stops.get(d.stops.size() - 1);
            if (last.x == x && last.z == z && last.w == w) return "和上一个点是同一个地方";
        }
        Stop s = new Stop();
        s.x = x;
        s.z = z;
        s.w = w;
        s.name = name == null ? "" : name.strip();
        s.site = site == null ? "" : site;
        d.stops.add(s);
        wheel.save();
        return null;
    }

    /** 删掉第 i 个。正在飞它的话，接着飞后面那个。 */
    public void remove(int i, Look k, long now) {
        if (i < 0 || i >= d.stops.size()) return;
        boolean flying = d.on && !d.back && i == d.next;
        d.stops.remove(i);
        if (i < d.next) d.next--;
        if (flying && k != null) {
            if (d.next < d.stops.size()) fly(k, now);
            else {
                // 没有点了。不替你关 navigator：人在半空的话，关掉会掉下去
                d.on = false;
                d.why = "";
                phase = Phase.IDLE;
                wheel.say("路线里没有点了。navigator 还在飞刚才那个点，不想去就自己关掉它", true);
            }
        }
        wheel.save();
    }

    /** 往前挪一个。已经去过的、正在飞的不动。 */
    public void up(int i) {
        int first = d.on ? d.next + 1 : d.next;
        if (i <= first || i >= d.stops.size()) return;
        Stop s = d.stops.remove(i);
        d.stops.add(i - 1, s);
        wheel.save();
    }

    /** 全部清掉。 */
    public void clear() {
        if (d.on) stop("路线清空了");
        d.stops.clear();
        d.next = 0;
        d.why = "";
        d.back = false;
        d.homed = false;
        d.laps = 0;
        d.spent = 0;
        wheel.save();
    }

    /** 还没去的那些，照最近的顺序排：从 (x, z) 出发，每次去最近的一个。 */
    public void tidy(double x, double z, String dim) {
        int from = d.on ? d.next + 1 : d.next;
        if (d.stops.size() - from < 2) return;
        List<Stop> left = new ArrayList<>(d.stops.subList(from, d.stops.size()));
        d.stops.subList(from, d.stops.size()).clear();
        double cx = x, cz = z;
        if (d.on && d.next < d.stops.size()) {
            int[] t = spot(d.stops.get(d.next), dim);
            cx = t[0];
            cz = t[1];
        }
        while (!left.isEmpty()) {
            int pick = 0;
            double near = Double.MAX_VALUE;
            for (int i = 0; i < left.size(); i++) {
                int[] t = spot(left.get(i), dim);
                double far = Math.hypot(t[0] - cx, t[1] - cz);
                if (far < near) {
                    near = far;
                    pick = i;
                }
            }
            Stop s = left.remove(pick);
            int[] t = spot(s, dim);
            cx = t[0];
            cz = t[1];
            d.stops.add(s);
        }
        wheel.save();
    }

    /** 这个点在这个世界里是哪。 */
    public static int[] spot(Stop s, String dim) {
        if (s.w == 1 && dim.equals(Gate.NETHER)) return new int[]{Math.floorDiv(s.x, 8), Math.floorDiv(s.z, 8)};
        if (s.w == 2 && dim.equals(Gate.WORLD)) return new int[]{s.x * 8, s.z * 8};
        return new int[]{s.x, s.z};
    }

    /** 它要去的地方是不是就是这一段的点（差一两格也算）。 */
    private static boolean same(int gx, int gz, int[] t) {
        return Math.hypot(gx - t[0], gz - t[1]) <= SNAP;
    }

    /** 现在这一段要去哪。 */
    private int[] aim() {
        if (d.back || d.next >= d.stops.size()) return new int[]{d.homeX, d.homeZ};
        return spot(d.stops.get(d.next), d.dim);
    }

    /** 这一段后面还有没有。 */
    private boolean more() {
        return !d.back && (d.next + 1 < d.stops.size() || d.end == LOOP && d.stops.size() > 1 || d.end == HOME && d.homed);
    }

    private String no() {
        return d.back ? "回出发点那一段" : "第 " + (d.next + 1) + " 段";
    }

    // ------------------------------------------------------------------ 开始、停下

    /**
     * 开始飞，或者接着飞。
     *
     * @param fresh 从第一个点重新飞
     * @return 为什么没飞起来；飞起来了是 null
     */
    public String start(Look k, long now, boolean fresh) {
        if (d.stops.isEmpty()) return "路线里还没有点";
        if (k == null || !k.here) return "人不在游戏里";
        if (!k.nav) return "没找到 Singularity 的 navigator";
        if (!k.alive) return "人还没活过来";
        if (k.hauling) return "正在搬运，先停下搬运再飞";
        boolean moved = !d.dim.isEmpty() && !d.dim.equals(k.dim);
        if (fresh || d.next >= d.stops.size() && !d.back || moved) {
            d.next = 0;
            d.back = false;
            d.laps = 0;
            for (Stop s : d.stops) {
                s.at = 0;
                s.skipped = false;
            }
            d.homed = false;
            d.spent = 0;
        }
        ticked = now;
        rested = false;
        if (!d.homed) {
            d.homed = true;
            d.homeX = (int) Math.floor(k.x);
            d.homeZ = (int) Math.floor(k.z);
            d.began = now;
        }
        d.dim = k.dim;
        d.on = true;
        d.why = "";
        tries = 0;
        stumped = k.stumped;
        gone = false;
        backAt = 0;
        lapAt = now;
        int[] t = aim();
        if (k.on && !same(k.gx, k.gz, t)) {
            // 你自己先开了 navigator：等它到了再飞这串点
            phase = Phase.DETOUR;
            seenOn = true;
            offSince = 0;
            wheel.say("navigator 正在飞你定的地方。等它到了，接着飞路线的" + no(), false);
            wheel.log("开始：navigator 正在去 " + k.gx + ", " + k.gz + "，到了以后飞" + no());
        } else {
            wheel.say("阶段飞行开始：飞" + no() + "（共 " + d.stops.size() + " 段）", false);
            fly(k, now);
        }
        wheel.save();
        return null;
    }

    /**
     * 不再飞下一个。navigator 不替你关：人在半空的话，关掉会掉下去。它会把正在飞的这一段飞完，然后就停在那里。
     */
    public void stop(String why) {
        boolean was = d.on;
        d.on = false;
        d.why = d.next < d.stops.size() || d.back ? why : "";
        phase = Phase.IDLE;
        if (was) wheel.log("停下：" + why);
        wheel.save();
    }

    /** 这一段不飞了，去下一个。你自己点的。 */
    public String skip(Look k, long now) {
        if (!d.on) return "路线没在飞";
        if (k == null || !k.here) return "人不在游戏里";
        if (d.back) return "已经在飞回出发点了";
        if (!more()) return "已经是最后一段了。不想飞了就点「停下路线」";
        pass(k, now, "你点了「下一段」", false);
        return null;
    }

    /** 停住等人。 */
    private void hold(String why, boolean ring) {
        d.on = false;
        d.why = why;
        phase = Phase.IDLE;
        wheel.say("阶段飞行停住了：" + why + "。要接着飞，在面板「飞行」那一页点「接着飞」", true);
        wheel.log("停住：" + why);
        if (ring) wheel.ring("阶段飞行停住了", why + "。");
        wheel.save();
    }

    // ------------------------------------------------------------------ 每秒

    public void tick(Look k, long now) {
        if (!d.on) {
            phase = Phase.IDLE;
            return;
        }
        if (now > ticked) d.spent += Math.min(now - ticked, 5000);
        ticked = now;
        if (k == null || !k.here) {
            if (!gone) wheel.log("人不在游戏里了，路线先等着");
            gone = true;
            px = Double.NaN;
            return;
        }
        if (gone) {
            gone = false;
            backAt = now;
            wheel.log("又进来了，等 " + BACK / 1000 + " 秒，看 navigator 会不会自己飞起来");
        }
        if (!k.alive) {
            hold("人死了一次，停在" + no(), true);
            return;
        }
        if (!k.dim.equals(d.dim)) {
            hold("换了世界，停在" + no(), false);
            return;
        }
        if (k.hauling) {
            hold("开始搬运了，停在" + no(), false);
            return;
        }
        if (!k.nav) {
            hold("navigator 用不了了，停在" + no(), true);
            return;
        }
        pace(k, now);
        int[] t = aim();
        if (phase == Phase.WAIT) {
            if (k.on) {
                // 歇着的时候你自己开了它
                phase = Phase.DETOUR;
                seenOn = true;
                offSince = 0;
            } else if (now >= until) fly(k, now);
            return;
        }
        if (phase == Phase.IDLE) {
            fly(k, now);
            return;
        }
        if (k.on) {
            offSince = 0;
            backAt = 0;
            boolean ours = same(k.gx, k.gz, t);
            seenOn = true;
            if (aimedAt != 0) {
                if (ours) aimedAt = 0;
                else if (now - aimedAt < AIM) return; // 刚叫它换目标，等它一下
                else {
                    aimedAt = 0;
                    wheel.log("叫 navigator 换去" + no() + "的点，它没换，关掉再开");
                    wheel.off();
                    wheel.on(t[0], t[1]);
                    issued = now;
                    seenOn = false;
                    return;
                }
            }
            // 目的地不是这一段的点了。离人很近的，是它飞进死胡同自己换到旁边的，那种归自救管，这里照旧等着；别的才是你改的
            if (phase == Phase.FLY && !ours && Math.hypot(k.gx - k.x, k.gz - k.z) >= SWAP) {
                phase = Phase.DETOUR;
                wheel.say("你改了 navigator 的目的地。等它到了，接着飞路线的" + no(), false);
                wheel.log("目的地变成了 " + k.gx + ", " + k.gz + "，当成你改的，到了以后接着飞" + no());
            } else if (phase == Phase.DETOUR && ours) {
                phase = Phase.FLY;
                best = Math.hypot(k.x - t[0], k.z - t[1]);
                bestAt = now;
            }
            if (phase != Phase.FLY) return;
            double far = Math.hypot(k.x - t[0], k.z - t[1]);
            if (Double.isNaN(best) || far < best - STEP) {
                best = far;
                bestAt = now;
                tries = 0;
            } else if (k.waiting) bestAt = now; // 在等你补东西，不算它没靠近
            if (k.close != null && same(k.close[0], k.close[1], t)) {
                arrive(k, now, "只差 " + (int) far + " 格，navigator 飞不过去，就算到了");
                return;
            }
            if (k.stumped != stumped) {
                stumped = k.stumped;
                if (more()) {
                    pass(k, now, "navigator 在这里老是自己停，可能过不去", true);
                    return;
                }
            }
            // 后面还要接着飞、这个点又不用停：不落地，路过就转去下一个
            if (d.wait == 0 && onward() && far <= PASS) {
                arrive(k, now, "");
                return;
            }
            if (d.skip && more() && now - bestAt > SLOW) pass(k, now, SLOW / 60_000 + " 分钟都没能靠近", true);
            return;
        }
        // 从这里往下，navigator 是关着的
        if (k.rescuing) {
            offSince = 0;
            backAt = 0;
            // 救了很久都没靠近，后面还有点：不在这一个上耗着了
            if (phase == Phase.FLY && d.skip && more() && now - bestAt > SLOW) pass(k, now, SLOW / 60_000 + " 分钟都没能靠近", true);
            return;
        }
        if (backAt != 0) {
            if (now - backAt < BACK) return;
            backAt = 0;
            wheel.log("连回来以后 navigator 没有自己飞起来，替它打开，接着飞" + no());
            wheel.say("连回来了，接着飞" + no(), false);
            again(now);
            return;
        }
        if (!seenOn) {
            // 人本来就在这个点上：它一开就说到了，马上又关了
            if (k.quit && Math.hypot(k.x - t[0], k.z - t[1]) <= HERE) {
                arrive(k, now, "人本来就在这个点上");
                return;
            }
            if (now - issued < START) return;
            if (++tries > TRIES) {
                hold("navigator 叫不动，试了 " + TRIES + " 次，停在" + no(), true);
                return;
            }
            wheel.log("叫 navigator 飞" + no() + "，它没开起来，再叫一次");
            again(now);
            return;
        }
        if (offSince == 0) offSince = now;
        if (k.stumped != stumped) {
            stumped = k.stumped;
            if (phase == Phase.FLY && more()) {
                pass(k, now, "navigator 在这里老是自己停，可能过不去", true);
                return;
            }
        }
        if (phase == Phase.DETOUR) {
            if (!k.quit) {
                if (now - offSince >= 1500) hold("你关了 navigator，停在" + no(), false);
                return;
            }
            // 你定的那个地方到了，或者它放弃了。等一下，自救要接手的话让它先来
            if (now - offSince < 2000) return;
            wheel.say("接着飞路线的" + no(), false);
            fly(k, now);
            return;
        }
        if (!k.quit) {
            // 不是它自己停的，自救也没在动手：是你关的。等一下再说，自救一秒只看几次
            if (now - offSince >= 1500) hold("你关了 navigator，停在" + no(), false);
            return;
        }
        double far = Math.hypot(k.x - t[0], k.z - t[1]);
        if (far <= NEAR) {
            arrive(k, now, far < 64 ? "" : "离那个点还差 " + (int) far + " 格，navigator 说到了");
            return;
        }
        // 它自己停了，离得还远。在地狱里自救会接手；等一等，没人管就自己再开
        if (now - offSince < RETRY) return;
        if (++tries > TRIES) {
            if (more() && d.skip) pass(k, now, "navigator 停了 " + TRIES + " 次，离那个点还有 " + (int) far + " 格", true);
            else hold("navigator 老是自己停，离" + no() + "的点还有 " + (int) far + " 格", true);
            return;
        }
        wheel.log("navigator 自己停了，离" + no() + "的点还有 " + (int) far + " 格，没人接手，再打开（第 " + tries + " 次）");
        again(now);
    }

    /** 记一下飞得多快，算还要多久用。 */
    private void pace(Look k, long now) {
        if (k.on && !Double.isNaN(px) && now > pt && now - pt < 5000) {
            double v = Math.hypot(k.x - px, k.z - pz) * 1000 / (now - pt);
            if (v < 80) speed = speed == 0 ? v : speed * 0.98 + v * 0.02;
        }
        px = k.x;
        pz = k.z;
        pt = now;
    }

    /** 让它飞现在这一段。 */
    private void fly(Look k, long now) {
        int[] t = aim();
        // 自救手里记着的是上一个目标，让它先放手，免得它又把人拉回去
        if (k.rescuing && yieldedAt != now) wheel.yield("阶段飞行换了目标");
        aimedAt = 0;
        // 它正飞着：只换目的地，不关它。关掉再开要重新起飞一次，在窄的地方容易把头卡进方块里
        if (k.on && wheel.aim(t[0], t[1])) aimedAt = now;
        else {
            if (k.on) wheel.off();
            wheel.on(t[0], t[1]);
        }
        phase = Phase.FLY;
        issued = now;
        seenOn = false;
        offSince = 0;
        best = Math.hypot(k.x - t[0], k.z - t[1]);
        bestAt = now;
        wheel.log("飞" + no() + "：去 " + t[0] + ", " + t[1] + "，离这里 " + (int) best + " 格");
    }

    /** 再叫它开一次，还是去这一段。 */
    private void again(long now) {
        int[] t = aim();
        aimedAt = 0;
        wheel.on(t[0], t[1]);
        phase = Phase.FLY;
        issued = now;
        seenOn = false;
        offSince = 0;
    }

    private void arrive(Look k, long now, String note) {
        tries = 0;
        if (d.back) {
            end(now, "飞回出发的地方了");
            return;
        }
        Stop s = d.stops.get(d.next);
        s.at = now;
        s.skipped = false;
        if (!s.site.isEmpty()) wheel.visited(s.site);
        int no = d.next + 1, all = d.stops.size();
        wheel.log("第 " + no + " 段到了" + (note.isEmpty() ? "" : "（" + note + "）"));
        d.next++;
        if (d.next >= all) {
            done(k, now);
            return;
        }
        // 自救说「差一点点飞不过去」的时候，它还开着、在原地使劲。那就马上换目标，不能关着等
        boolean flying = k.on;
        wheel.say("第 " + no + " 段" + (flying && note.isEmpty() ? "路过了" : "到了") + (note.isEmpty() ? "" : "（" + note + "）") + "，" + (flying ? "接着" : Math.max(REST, d.wait) + " 秒后") + "飞第 " + (no + 1) + " 段（共 " + all + " 段）", false);
        if (d.tell) wheel.ring("第 " + no + " 段到了", "共 " + all + " 段，接着飞第 " + (no + 1) + " 段。");
        onward(k, now);
    }

    private void rest(long now) {
        phase = Phase.WAIT;
        until = now + Math.max(REST, d.wait) * 1000L;
    }

    /** 这一段飞不过去，去下一个。 */
    private void pass(Look k, long now, String why, boolean ring) {
        if (d.back) return;
        Stop s = d.stops.get(d.next);
        s.skipped = true;
        s.at = 0;
        int no = d.next + 1, all = d.stops.size();
        tries = 0;
        d.next++;
        String say = "第 " + no + " 段跳过了：" + why;
        wheel.log(say);
        if (k.rescuing) {
            wheel.yield("阶段飞行跳过了第 " + no + " 段");
            yieldedAt = now;
        }
        if (d.next >= all) {
            wheel.say(say, true);
            if (ring) wheel.ring("跳过了一段", "第 " + no + " 段：" + why + "。");
            done(k, now);
            return;
        }
        wheel.say(say + "。去第 " + (no + 1) + " 段", true);
        if (ring) wheel.ring("跳过了一段", "第 " + no + " 段：" + why + "。接着飞第 " + (no + 1) + " 段。");
        fly(k, now);
        wheel.save();
    }

    /** 点都去过了。 */
    private void done(Look k, long now) {
        int all = d.stops.size();
        if (d.end == LOOP && all > 1 && now - lapAt > LAP) {
            lapAt = now;
            d.laps++;
            for (Stop s : d.stops) {
                s.at = 0;
                s.skipped = false;
            }
            d.next = 0;
            wheel.say("飞完第 " + d.laps + " 圈了，再飞一圈", false);
            wheel.log("飞完第 " + d.laps + " 圈");
            onward(k, now);
            return;
        }
        if (d.end == HOME && d.homed) {
            d.back = true;
            wheel.say("点都去过了，飞回出发的地方", false);
            if (d.tell) wheel.ring("点都去过了", "现在飞回出发的地方。");
            onward(k, now);
            return;
        }
        end(now, "路线飞完了");
        if (d.end == QUIT) wheel.quit("路线飞完了");
    }

    /** 到了这一段的点以后，是不是还要接着飞别的地方。 */
    private boolean onward() {
        if (d.back) return false;
        int all = d.stops.size();
        if (d.next < all - 1) return true;
        return d.end == HOME && d.homed || d.end == LOOP && all > 1;
    }

    /** 接着飞下一个目标。它还在天上飞着的话马上换目标，不能关着等：人会掉下去。 */
    private void onward(Look k, long now) {
        if (k.on) fly(k, now);
        else rest(now);
        wheel.save();
    }

    private void end(long now, String what) {
        int all = d.stops.size(), miss = 0;
        for (Stop s : d.stops) if (s.skipped) miss++;
        String sum = what + "：共 " + all + " 段" + (miss > 0 ? "，跳过 " + miss + " 段" : "") + "，用了 " + (d.spent < 90_000 ? Math.max(1, d.spent / 1000) + " 秒" : Trip.time(d.spent)) + (d.end == QUIT && !d.back ? "。现在关掉游戏" : "");
        d.on = false;
        d.why = "";
        d.back = false;
        d.homed = false;
        phase = Phase.IDLE;
        rested = !Double.isNaN(px);
        restX = px;
        restZ = pz;
        wheel.say(sum, false);
        wheel.log(sum);
        wheel.ring(what, sum.substring(what.length() + 1) + "。");
        wheel.save();
    }

    /**
     * 人现在停着不动是不是说好的：路线在一个点上歇着，或者路线刚飞完、人还在终点没走开。
     * 这种时候「好几分钟没动」不是卡住，不用响。
     */
    public boolean resting(double x, double z) {
        if (d.on) return phase == Phase.WAIT;
        if (!rested) return false;
        if (Math.hypot(x - restX, z - restZ) <= 16) return true;
        rested = false;
        return false;
    }

    // ------------------------------------------------------------------ 给面板看的

    public boolean on() {
        return d.on;
    }

    /** 停住了、还能接着飞。 */
    public boolean held() {
        return !d.on && !d.why.isEmpty() && (d.next < d.stops.size() || d.back);
    }

    /** 一句话：现在在做什么。里面没有坐标。 */
    public String title() {
        if (!d.on) return held() ? "停在" + no() : d.stops.isEmpty() ? "还没有点" : "没在飞";
        return switch (phase) {
            case WAIT -> "到了，马上飞" + no();
            case DETOUR -> "等 navigator 先到你定的地方";
            default -> d.back ? "正在飞回出发点" : "第 " + (d.next + 1) + "/" + d.stops.size() + " 段";
        };
    }

    /** 到这一段的点还有多远；整条路线还剩多远。没在飞是 -1。 */
    public double[] left(double x, double z) {
        if (!d.on && !held()) return new double[]{-1, -1};
        String dim = d.dim;
        int[] t = d.back || d.next >= d.stops.size() ? new int[]{d.homeX, d.homeZ} : spot(d.stops.get(d.next), dim);
        double leg = Math.hypot(x - t[0], z - t[1]), all = leg;
        if (!d.back) {
            int[] p = t;
            for (int i = d.next + 1; i < d.stops.size(); i++) {
                int[] q = spot(d.stops.get(i), dim);
                all += Math.hypot(q[0] - p[0], q[1] - p[1]);
                p = q;
            }
            if (d.end == HOME && d.homed) all += Math.hypot(d.homeX - p[0], d.homeZ - p[1]);
        }
        return new double[]{leg, all};
    }

    /** 飞这么远大约要几秒。还不知道飞多快是 -1。 */
    public long seconds(double far) {
        return speed < 3 || far < 0 ? -1 : Math.round(far / speed);
    }

    /** 还有多远、大约多久，一句话。 */
    public String sub(double x, double z) {
        double[] l = left(x, z);
        if (l[0] < 0) return "";
        long s = seconds(l[0]), sum = seconds(l[1]);
        String leg = "这一段还有 " + far(l[0]) + (s < 0 ? "" : "，大约 " + Trip.time(s * 1000));
        return more() || d.end == HOME && d.homed && !d.back ? leg + "；全程还有 " + far(l[1]) + (sum < 0 ? "" : "，大约 " + Trip.time(sum * 1000)) : leg;
    }

    private static String far(double v) {
        return Trip.dist(v);
    }
}
