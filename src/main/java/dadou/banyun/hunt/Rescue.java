package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * navigator 卡住了怎么救。这里只管想，动手的事都交给 {@link Hands}，所以能放进模拟里反复演。
 *
 * 一共三招，一招不行换下一招：
 *  1. 关掉再开。
 *  2. 走去一个四周够宽、头顶没东西、通得出去的地方，再开。这个地方不行就换一个，越换离得越远。
 *  3. 都不行就响手机，过几分钟从头再来，不会停手。
 */
public final class Rescue {
    /** 动手的人。 */
    public interface Hands {
        /** 现在是什么样子。 */
        Look look();

        void off();

        void on(int x, int z);

        /** 请它先别动，走路的时候别自己飞起来。 */
        void hold();

        void release();

        /** 替别的功能放开它，返回放开了谁。 */
        List<String> free();

        /** 开始找起飞的地方。 */
        void scan(int tx, int tz, List<int[]> bad);

        /** 找好了没有。还在找是 null。 */
        Found found();

        /** 走过去。dig：可以挖。 */
        void walk(Launch.Spot s, boolean dig);

        boolean walking();

        void stop();

        /** 旁边有没有正追着人的怪。 */
        String chased();

        /** 把这一刻的样子全写进日志。 */
        void report(String title);

        void log(String text);

        /** 屏幕上说一句。 */
        void say(String text, boolean bad);

        /** 响手机。 */
        void ring(String title, String text);
    }

    /**
     * @param on      开着
     * @param paused  被别的功能暂停了
     * @param by      是谁
     * @param routing 是已经知道的那种卡法
     * @param human   少了要人来补的东西，说的是少什么；不少是空的
     * @param restock 正在开箱子补给
     * @param tx,tz   真正要去的地方
     * @param swapped 它飞进了死胡同，自己把目的地换成了旁边的地方
     * @param quit    关着，而且是它自己停的，不是你关的
     * @param fall    在空中的话，往下掉几格能落地。站着是 0，下面是岩浆或者太高是 -1
     * @param hp      血，金苹果给的黄血也算在里面
     * @param gold    其中黄血有多少
     * @param hurt    刚挨过打。黄血到点了自己没掉，不算挨打
     * @param fly     它说自己正在飞，四周的地形也都加载好了：这时候该一直往前走
     * @param hover   不光说在飞，人也真的在空中：这时候停着不动就不对劲
     * @param lava    正泡在岩浆里
     * @param busy    现在不该管：不在地狱、在排队、人死了、正在搬运
     */
    public record Look(boolean on, boolean paused, List<String> by, boolean routing, String human, boolean restock, int tx, int tz, boolean swapped, boolean quit, double x, double y, double z, int fall, float hp, float gold, boolean hurt, boolean fly, boolean hover, boolean lava, boolean busy) {
        boolean ground() {
            return fall == 0;
        }
    }

    /** 找到的地方。reach：走得到的，好的在前面；dig：走不到、要挖过去的。 */
    public record Found(List<Launch.Spot> reach, List<Launch.Spot> dig, String note) {
    }

    public enum Step {
        WATCH("在看着"), OPEN("刚重新打开，看它飞不飞"), LAND("先落地"), SCAN("在找宽敞的地方"), WALK("正走去宽敞的地方"), READY("到了，准备起飞"), REST("歇一会再试");

        public final String label;

        Step(String label) {
            this.label = label;
        }
    }

    /** 离开这么多格才算动了。 */
    private static final double NEAR = 8;
    /** 飞出去这么远才算救回来了。 */
    private static final double AWAY = 40;
    /** 已经知道的那种卡法，不用等两分钟。 */
    public static long QUICK = 30_000;
    /**
     * 飞着飞着停在半空：头顶着天花板，或者卡在斜坡下面。正常飞的时候不会停这么久，所以不用等满两分钟。
     * 一种是原地一动不动；另一种是在天花板下面的小缝里弹来弹去，烟花一直在放，就是出不去。
     */
    private static final long HOVER = 8000, CAGE = 20_000;
    /** 弹来弹去的时候还一直撞得掉血，这么久就动手。 */
    private static final long BATTER = 3000;
    /** 一眨眼就好的不算断：脚蹭了一下地，旁边少了一个区块。 */
    private static final long BLINK = 2000;
    /** 在半空关掉再开，这么久还没动，就再来一次。 */
    private static final long AGAIN = 8000;
    /** 血少、下面又是岩浆不能落地的时候，停在半空反而安全：多等一会，让你的自动吃东西补一补再开。 */
    private static final long HEAL = 30_000;
    /** 开箱子补给慢一点，多等等。 */
    private static final long RESTOCK = 300_000;
    /** 试过几个地方都不行，就歇一会。 */
    private static final int TRIES = 6;
    private static final long REST = 180_000;
    /** 最多响几次手机。 */
    private static final int RINGS = 3;
    /** 一直没离开过这么大一圈，满这么久，也算卡住：它在原地打转。 */
    private static final double WIDE = 64;
    private static final long LOOP = 600_000;
    /** 停着不动的时候掉了这么多血，就别等了：头卡在方块里会一直掉，二十秒就能死。 */
    private static final float BLEED = 3;
    private static final long BLEED_AFTER = 2500;
    /** 重新开了以后还在原地掉血，就更不能等：它有时候会一直往天花板上撞，四秒能掉十二点。 */
    private static final long BLEED_FAST = 1000;
    /** 掉过的血隔这么久就只记一半：饿着肚子四秒掉一点的不算。 */
    private static final double FADE = 4000;
    /** 血比这个少就先落地；起飞以前等血回到这么多。 */
    private static final float WEAK = 9, HEALTHY = 14;
    /** 离目的地还有这么远，它就说到了、或者自己停了，那是放弃了。比这近的话，算是真的到了。 */
    public static final double FAR = 256;
    /** 半小时里它自己放弃这么多次，就喊人来。 */
    private static final int QUITS = 5;
    /** 离目的地这么近还飞不过去，就不折腾了。 */
    private static final double CLOSE = 48;
    /** 掉线再连回来，离原来的地方这么近才接着飞。 */
    private static final double BACK = 200;

    private final Hands hands;

    private Step step = Step.WATCH;
    private long since, at, until;
    /** 从什么时候起就没离开过这里：八格以内的一小圈、很大的一圈、半空一动不动、弹来弹去的小缝。 */
    private final Den home = new Den(2 * NEAR, Double.MAX_VALUE), loop = new Den(2 * WIDE, Double.MAX_VALUE), calm = new Den(2.5, 2.5), cage = new Den(2 * NEAR, 2 * NEAR);
    /** 最后一次看到它在飞、人在空中，是什么时候。 */
    private long cruise, aloft;
    /** 停在哪、什么时候停的。 */
    private double qx = Double.NaN, qy, qz;
    private long qt, bt;
    /** 上次看的时候有多少血、多少黄血；停下以后掉了多少，最近几秒一共掉了多少。 */
    private float blood = Float.NaN, gold;
    private double lost, pain;
    /** 已经到跟前、跟你说过一声的目的地。 */
    private int[] close;
    /** 掉线的时候正替你关着它，连回来要开回去。 */
    private boolean owed;
    /** 什么时候进来的。0 是还没进来。 */
    private long came;
    /** 要去哪。关掉以后还要靠它重新开。 */
    private int tx, tz;
    /** 这次卡在哪，什么时候。 */
    private double fx, fy, fz;
    private long from;
    /** 重新打开的时候人在哪，最后一次动是什么时候。 */
    private double ox, oz, lx, ly, lz;
    private long moved;
    /** 这次一共关开了几次、换了几个地方、歇了几次、响了几次。 */
    private int opens, tries, rests, rings, airs;
    private boolean walked, dig, quick;
    /** 走路的时候，有谁把它打开过。 */
    private boolean seen;
    /** 救到一半，它自己不飞了，不是你关的。 */
    private boolean gave;
    /** 这次重新开的时候受过伤；所以歇着的时候故意让它关着，人站在地上等。 */
    private boolean sore, parked;
    private Launch.Spot spot;
    private final List<Launch.Spot> left = new ArrayList<>();
    private int digs, again;
    /** 飞不走的地方：x、y、z、多大一圈。 */
    private final List<int[]> bad = new ArrayList<>();
    /** 它自己放弃是什么时候。 */
    private final List<Long> quits = new ArrayList<>();
    /** 刚才还开着，而且没有被暂停。 */
    private boolean flew;
    /** 以前卡过的：时间、x、z。 */
    private final List<double[]> past = new ArrayList<>();
    /** 喊过人来补什么，那时候人在哪。离开那里以后再缺，就再喊。 */
    private String asked = "";
    private double askX, askZ;
    private int stuck, saved;
    private boolean covers;

    public Rescue(Hands hands) {
        this.hands = hands;
    }

    public Step step() {
        return step;
    }

    /** 正在救。 */
    public boolean working() {
        return step != Step.WATCH;
    }

    /** 卡了几次。 */
    public int stuck() {
        return stuck;
    }

    /** 救回来几次。 */
    public int saved() {
        return saved;
    }

    /** 这一趟归它管：navigator 正在地狱里飞，或者正在救。 */
    public boolean covers() {
        return covers || working();
    }

    /** 救了好一会还没好。 */
    public boolean failing() {
        return rests > 0;
    }

    /** 说过「离这个点只差一点点，飞不过去了」的那个点。没说过是 null。阶段飞行拿它当到了。 */
    public int[] close() {
        return close;
    }

    /** 说过几次「老是自己停，不再管」。 */
    public int stumped() {
        return stumped;
    }

    private int stumped;

    /** 一秒看几次。minutes：几分钟没动算卡住。 */
    public void tick(int minutes, long now) {
        Look k = hands.look();
        covers = k != null && !k.busy && k.on;
        if (k == null || k.busy) {
            if (step != Step.WATCH) away(k == null ? "人不在游戏里了" : "死了，或者离开了地狱");
            reset(now);
            came = 0;
            flew = false; // 死了以后它也会关掉自己，那不是放弃
            return;
        }
        // 刚进来的头几秒，人的位置和血都还没对上，等一等再看
        if (came == 0) came = now;
        if (now - came < 3000) {
            reset(now);
            if (k.on && !k.paused) flew = true;
            return;
        }
        if (owed) {
            owed = false;
            if (!k.on && Math.hypot(k.x - fx, k.z - fz) < BACK) {
                hands.log("又连上了。掉线的时候正替你关着 navigator，现在开回去");
                hands.say("接着飞", false);
                hands.on(tx, tz);
                return;
            }
        }
        if (step == Step.LAND || step == Step.SCAN || step == Step.WALK || step == Step.READY) {
            // 这时候它是关着的。有人打开了又关掉，就是你不想飞了
            if (seen && !k.on) {
                finish("你把 navigator 关了", false, now);
                return;
            }
            seen = k.on;
        } else seen = false;
        if (!k.on) gave = k.quit;
        feel(k, now);
        switch (step) {
            case WATCH -> watch(k, minutes, now);
            case OPEN -> open(k, now);
            case LAND -> land(k, now);
            case SCAN -> scan(k, now);
            case WALK -> walk(k, now);
            case READY -> ready(k, now);
            case REST -> rest(k, now);
        }
    }

    /** 你自己按的：不等了，现在就救。 */
    public boolean now(long now) {
        Look k = hands.look();
        if (k == null || k.busy || !k.on || step != Step.WATCH) return false;
        close = null;
        begin(k, now, "你按了「现在就救」，那时候没动 " + (now - since) / 1000 + " 秒");
        return true;
    }

    private void reset(long now) {
        forget();
        qx = Double.NaN;
        blood = Float.NaN;
        lost = pain = 0;
        since = now;
    }

    /** 从头数。 */
    private void forget() {
        home.clear();
        loop.clear();
        calm.clear();
        cage.clear();
    }

    /**
     * 停着不动，还一直在掉血。被别的功能暂停着的不算，那多半是在打怪；泡在岩浆里的不算，它自己正在往外游；
     * 开着箱子补给的也不算：这时候关掉它，盒子会丢在地上。
     */
    private boolean bleeding(Look k, long now) {
        if (k.paused || k.lava || k.restock || Double.isNaN(qx) || Math.abs(k.x - qx) + Math.abs(k.y - qy) + Math.abs(k.z - qz) > 2.5) {
            qx = k.x;
            qy = k.y;
            qz = k.z;
            qt = now;
            lost = 0;
            return false;
        }
        return now - qt >= BLEED_AFTER && lost >= BLEED;
    }

    /** 数一数从上次看到现在掉了多少血。每次看都要数，不管走到哪一步。 */
    private void feel(Look k, long now) {
        // 把每次少掉的加起来，不看现在还剩多少：吃饱了的时候一边掉一边长，看着像没事，其实头一直卡在方块里
        double drop = Float.isNaN(blood) ? 0 : blood - k.hp;
        // 金苹果给的黄血到点会自己没掉，一下子少十几点，那不是受伤
        if (k.gold < gold && !k.hurt) drop -= gold - k.gold;
        double fade = Math.pow(0.5, (now - bt) / FADE);
        lost = lost * fade + Math.max(0, drop);
        pain = pain * fade + Math.max(0, drop);
        bt = now;
        blood = k.hp;
        gold = k.gold;
    }

    /**
     * 刚重新开过，还在原地往墙上撞：掉得快，或者剩下的血不多了，就不等了，落地。
     * 下面是岩浆不能落地的话，照平常的来：这时候只能再开一次，太急了反而打断它飞出去。
     */
    private boolean banging(Look k, long now) {
        if (bleeding(k, now)) return true;
        if (!k.hover || k.fall < 0 || now - at < BLEED_FAST) return false;
        return now - qt >= BLEED_FAST && (lost >= 1.5 * BLEED || k.hp < WEAK && lost >= 1) || pain >= 1.5 * BLEED;
    }

    /** 血少，又不能落地。 */
    private static boolean faint(Look k) {
        return k.hp < WEAK && k.fall < 0;
    }

    /** 在一小块地方里待了 in 毫秒，一直在撞，撞得掉血。 */
    private boolean battered(Look k, long in) {
        return in >= BATTER && pain >= BLEED && !k.paused && !k.restock && !k.lava;
    }

    /** 半空一动不动满 8 秒、在小缝里弹来弹去满 20 秒，就返回该说的话；不然是 null。 */
    private String hanging(Look k, long now) {
        boolean off = k.paused || k.restock || !k.human.isEmpty() || k.lava;
        if (k.fly) cruise = now;
        if (k.hover) aloft = now;
        if (off || now - cruise > BLINK) cage.clear();
        if (off || now - aloft > BLINK) calm.clear();
        if (off || !k.fly) return null;
        long in = now - cage.at(k.x, k.y, k.z, now), still = k.hover ? now - calm.at(k.x, k.y, k.z, now) : 0;
        if (battered(k, in)) return "在一小块地方里撞来撞去，掉了 " + (int) pain + " 点血";
        if (faint(k) && in < HEAL) return null;
        if (still >= HOVER) return "停在半空 " + still / 1000 + " 秒没动";
        return in >= CAGE ? "在一小块地方里弹来弹去，" + in / 1000 + " 秒没出去" : null;
    }

    /** 先找稳的；没有再放宽一点；再没有才挖。 */
    public static Found search(Launch.Land land, int x, int y, int z, int tx, int tz, List<Launch.Foe> foes, List<int[]> bad, int deep, int missing) {
        Launch l = new Launch(land, tx, tz);
        Launch.Result r = l.find(x, y, z, foes, bad, Launch.Care.SAFE, 3);
        String how = "";
        if (r.spots().stream().noneMatch(Launch.Spot::good)) {
            Launch.Result b = l.find(x, y, z, foes, bad, Launch.Care.SAFE, deep);
            if (better(b, r)) {
                r = b;
                how = "，允许跳下 " + deep + " 格";
            }
        }
        if (r.spots().isEmpty()) {
            r = l.find(x, y, z, foes, bad, Launch.Care.BOLD, deep);
            how = "，放宽了要求";
        }
        // 走得到的都不够宽的话，挖过去也行
        List<Launch.Spot> dig = r.spots().stream().anyMatch(s -> s.room() >= 7 && s.out() > 0) ? List.of() : l.beyond(x, y, z, bad, 56);
        List<Launch.Spot> go = r.spots();
        if (!dig.isEmpty() && go.stream().noneMatch(s -> s.out() > 0)) go = List.of();
        StringBuilder b = new StringBuilder("找地方：").append(r.note()).append("。走得到 ").append(r.reach()).append(" 格").append(how)
            .append(String.format(Locale.ROOT, "，用了 %.0f 毫秒", r.ms())).append(missing > 0 ? "，有 " + missing + " 个区块还没加载" : "").append(foes.isEmpty() ? "" : "，附近的怪 " + foes.size() + " 只");
        for (int i = 0; i < Math.min(5, go.size()); i++) b.append("\n    走得到 ").append(i + 1).append("：").append(go.get(i));
        for (int i = 0; i < Math.min(3, dig.size()); i++) b.append("\n    要挖 ").append(i + 1).append("：").append(dig.get(i));
        return new Found(go, dig, b.toString());
    }

    private static boolean better(Launch.Result a, Launch.Result b) {
        return !a.spots().isEmpty() && (b.spots().isEmpty() || a.spots().get(0).score() > b.spots().get(0).score() + 5);
    }

    // ------------------------------------------------------------------ 看着

    private void watch(Look k, int minutes, long now) {
        boolean far = Math.hypot(k.x - k.tx, k.z - k.tz) > FAR;
        if (k.on && k.swapped && far || !k.on && k.quit && flew && far) {
            flew = false;
            quit(k, now);
            return;
        }
        flew = k.on && !k.paused;
        if (!k.on) {
            reset(now);
            asked = "";
            close = null;
            return;
        }
        if (close != null) {
            if (close[0] == k.tx && close[1] == k.tz && Math.hypot(k.x - k.tx, k.z - k.tz) < CLOSE * 2) return;
            close = null;
            reset(now);
        }
        if (bleeding(k, now)) {
            begin(k, now, "停住 " + (now - qt) / 1000 + " 秒，掉了 " + (int) lost + " 点血，等不了了");
            return;
        }
        String hang = hanging(k, now);
        if (hang != null) {
            begin(k, now, hang, true);
            return;
        }
        if (k.restock || !k.human.isEmpty()) loop.clear();
        else if (now - loop.at(k.x, 0, k.z, now) >= LOOP) {
            begin(k, now, "没停下，可是 " + LOOP / 60_000 + " 分钟都没飞出 " + (int) WIDE + " 格，在打转");
            return;
        }
        if (!asked.isEmpty() && Math.hypot(k.x - askX, k.z - askZ) > NEAR) asked = "";
        since = home.at(k.x, 0, k.z, now);
        long still = now - since, limit = k.restock ? Math.max(RESTOCK, minutes * 60_000L) : k.routing && !k.paused ? Math.min(QUICK, minutes * 60_000L) : minutes * 60_000L;
        if (still < limit) return;
        if (!k.human.isEmpty()) call(k);
        else begin(k, now, "没动 " + still / 1000 + " 秒");
    }

    /** 离目的地还远，它自己就不飞了：多半是飞进了死胡同。换个通得出去的地方，接着去原来的地方。 */
    private void quit(Look k, long now) {
        quits.removeIf(t -> now - t > 1_800_000);
        quits.add(now);
        String why = k.on ? "它飞进了死胡同，想在旁边停下就算到了" : "它自己停了，离目的地还有 " + (int) Math.hypot(k.x - k.tx, k.z - k.tz) + " 格";
        if (!k.human.isEmpty()) {
            call(k);
            return;
        }
        if (quits.size() > QUITS) {
            hands.report(why + "，半小时里第 " + quits.size() + " 次了，不再管");
            hands.say("navigator 老是自己停，半小时里 " + quits.size() + " 次了。这里可能过不去，你来看一眼", true);
            hands.ring("寻路自己停了", "半小时里停了 " + quits.size() + " 次，这里可能过不去。");
            quits.clear();
            stumped++;
            return;
        }
        begin(k, now, why);
    }

    /** 少烟花、少鞘翅，关掉再开没有用，只能喊人。同一件事只喊一次。 */
    private void call(Look k) {
        if (asked.equals(k.human)) return;
        asked = k.human;
        askX = k.x;
        askZ = k.z;
        hands.report("停住了，但是要人来补东西：" + k.human);
        hands.say("navigator 停住了：" + k.human + "。这个要你来补，关掉再开没有用", true);
        hands.ring("寻路停住了，要你来", k.human + "。");
    }

    private void begin(Look k, long now, String why) {
        begin(k, now, why, false);
    }

    /** 卡住了，开始救。soon：在半空刚停了一小会，还不算太久。 */
    private void begin(Look k, long now, String why, boolean soon) {
        // 十分钟里在同一片地方卡过，关掉再开就不用试了，直接走。在半空刚停一小会的，再让它试一次
        past.removeIf(p -> now - p[0] > 600_000);
        int here = 0;
        for (double[] p : past) if (Math.hypot(p[1] - k.x, p[2] - k.z) < 64) here++;
        boolean same = here > (soon ? 1 : 0);
        past.add(new double[]{now, k.x, k.z});
        // 上次就是从那里飞出来又卡住的话，这次换一个地方，不然会没完没了
        if (here == 0) bad.clear();
        else {
            if (walked && spot != null) bad.add(new int[]{spot.x(), spot.y(), spot.z(), 24});
            bad.add(new int[]{(int) k.x, (int) k.y, (int) k.z, 8});
            while (bad.size() > 8) bad.remove(0);
        }
        stuck++;
        from = now;
        fx = k.x;
        fy = k.y;
        fz = k.z;
        tx = k.tx;
        tz = k.tz;
        opens = tries = rests = rings = airs = digs = 0;
        walked = gave = sore = parked = false;
        left.clear();
        hands.report("卡住了，第 " + stuck + " 次，" + why);
        hands.say(k.on && !k.swapped ? "navigator 卡住了，开始自救" : "navigator 说这里飞不出去，替它找路", false);
        if (k.paused) {
            List<String> who = hands.free();
            hands.log("它被 " + who + " 暂停着，替它放开");
            opened(k, now, 20_000);
            return;
        }
        if (same || !k.on || k.swapped) {
            hands.log(same ? "刚才在这附近卡过了，不再关掉再开，直接去找宽敞的地方" : "在这里重新开也飞不出去，直接去找宽敞的地方");
            leave(k, now);
            return;
        }
        if (k.hp < WEAK && k.fall >= 0) {
            // 血少的时候再撞一下就没了，先下来，换个宽敞的地方，补一补血再飞
            hands.log("血只剩 " + (int) k.hp + " 点，先落地，补一补再飞");
            leave(k, now);
            return;
        }
        restart(k, now);
    }

    // ------------------------------------------------------------------ 第一招：关掉再开

    private void restart(Look k, long now) {
        opens++;
        shut();
        hands.release();
        if (k.ground()) {
            // 站在地上：歇几秒，让它里面的东西都停干净
            hands.log("第一招：关掉，过 3 秒再开");
            step = Step.LAND;
            at = now;
            until = now + 3000;
            quick = true;
            return;
        }
        // 在空中：马上开回来，不会往下掉
        airs++;
        hands.on(tx, tz);
        hands.log("第一招：人在空中，关掉马上再开");
        opened(k, now, 45_000);
    }

    /** 自己关的，别当成是你关的。 */
    private void shut() {
        hands.off();
        seen = false;
    }

    private void opened(Look k, long now, long wait) {
        step = Step.OPEN;
        at = moved = now;
        until = now + wait;
        ox = lx = k.x;
        oz = lz = k.z;
        ly = k.y;
        qx = Double.NaN;
        lost = pain = 0;
        cage.clear();
    }

    private void open(Look k, long now) {
        double last = Math.hypot(k.x - tx, k.z - tz);
        if (last > FAR && now - at > 1500 && k.human.isEmpty() && (!k.on && k.quit || k.on && k.swapped)) {
            hands.log("从这里也飞不出去，" + (k.on ? "它又想在旁边停下" : "它又自己停了"));
            if (walked && spot != null) bad.add(new int[]{spot.x(), spot.y(), spot.z(), 24});
            leave(k, now);
            return;
        }
        if (!k.on && now - at > 1500) {
            // 到了，或者是你自己关的
            finish(last < 64 ? "到目的地了" : k.quit ? "到目的地附近了，还差 " + (int) last + " 格" : "它自己关了，或者是你关的，不再管", last < 64 || k.quit, now);
            return;
        }
        if (Math.hypot(k.x - ox, k.z - oz) >= AWAY) {
            if (walked) hands.log("从这里飞起来的：" + spot);
            finish("又飞起来了，用了 " + (now - from) / 1000 + " 秒" + (walked ? "，走到宽敞的地方再飞的" : "，关掉再开就好了"), true, now);
            return;
        }
        if (Math.hypot(k.x - lx, k.z - lz) > 3 || Math.abs(k.y - ly) > 3) {
            lx = k.x;
            ly = k.y;
            lz = k.z;
            moved = now;
        }
        if (k.restock && now - at < RESTOCK) {
            // 重新开了以后它先去补给，等它弄完。中途关掉的话，盒子会丢在地上
            moved = now;
            until = Math.max(until, now + 20_000);
            cage.clear();
            return;
        }
        // 重新开了还是在那条缝里弹来弹去：人一直在动，不能只看它停没停
        boolean hurt = banging(k, now), caged = k.fly && now - cage.at(k.x, k.y, k.z, now) >= (faint(k) ? HEAL : CAGE);
        if (!hurt && !caged && now < until && now - moved < (!k.hover ? 15_000 : faint(k) ? HEAL : AGAIN)) return;
        if (!k.human.isEmpty()) {
            finish("停下来是因为" + k.human, false, now);
            call(k);
            return;
        }
        hands.log("没飞走：" + (now - at) / 1000 + " 秒里只离开 " + (int) Math.hypot(k.x - ox, k.z - oz) + " 格" + (hurt ? "，还掉了 " + (int) Math.max(lost, pain) + " 点血" : caged ? "，还在那条缝里弹" : k.paused ? "，又被 " + k.by + " 暂停了" : ""));
        if (walked && spot != null) bad.add(new int[]{spot.x(), spot.y(), spot.z(), 20});
        sore |= hurt;
        // 人还在半空，也没受伤：先别急着落地，原地再关开一次。顶着天花板的那种，第二次多半就飞走了。
        // 在掉血就一定先落地：它正往墙上撞，再开一次只会撞得更惨
        if (!hurt && k.hover && airs < 2 && !walked && k.hp >= WEAK) restart(k, now);
        else leave(k, now);
    }

    // ------------------------------------------------------------------ 第二招：走去宽敞的地方

    /** 关掉它，落地，再去找地方。 */
    private void leave(Look k, long now) {
        double last = Math.hypot(k.x - tx, k.z - tz);
        if (last < CLOSE) {
            // 都到跟前了，别再走来走去，多关开两次就算了
            if (opens < 3) {
                restart(k, now);
                return;
            }
            close = new int[]{tx, tz};
            if (!k.on) hands.on(tx, tz);
            finish("离目的地只剩 " + (int) last + " 格了，它飞不过去，剩下的你自己走吧", false, now);
            hands.ring("快到了，差一点点", "离目的地只剩 " + (int) last + " 格，navigator 飞不过去，剩下的要你自己走。");
            return;
        }
        if (tries >= TRIES) {
            tired(k, now, "换了 " + tries + " 个地方都没飞走");
            return;
        }
        if (k.fall < 0) {
            // 下面是岩浆，不能关。再关开一次，飞开一点再说
            if (airs >= 5) {
                tired(k, now, "人停在岩浆上面，关掉就会掉下去");
                return;
            }
            restart(k, now);
            return;
        }
        shut();
        hands.hold();
        step = Step.LAND;
        quick = false;
        at = now;
        until = now + 8000;
    }

    private void land(Look k, long now) {
        if (quick) {
            if (now < until) return;
            hands.on(tx, tz);
            opened(k, now, 45_000);
            return;
        }
        if (!k.ground() && now < until) return;
        if (!k.ground()) hands.log("等了 8 秒还没落地，就在这里找");
        if (now - at < 800) return; // 站稳
        step = Step.SCAN;
        at = now;
        left.clear();
        hands.scan(tx, tz, List.copyOf(bad));
    }

    private void scan(Look k, long now) {
        Found f = hands.found();
        if (f == null) {
            if (now - at > 25_000) tired(k, now, "找了 25 秒没找完");
            return;
        }
        hands.log(f.note);
        left.addAll(f.reach);
        dig = left.isEmpty();
        if (dig) left.addAll(f.dig);
        if (left.isEmpty()) {
            if (opens == 0) {
                hands.log("附近没有更宽敞的地方，就在这里关掉再开");
                restart(k, now);
            } else tired(k, now, "附近 64 格没有能起飞的地方");
            return;
        }
        next(k, now);
    }

    /** 去下一个地方。 */
    private void next(Look k, long now) {
        if (left.isEmpty()) {
            // 都走不到：再找一遍，这次跳过它们
            if (tries < TRIES && digs++ < 2) {
                step = Step.SCAN;
                at = now;
                hands.scan(tx, tz, List.copyOf(bad));
            } else tired(k, now, "找到的地方都走不过去");
            return;
        }
        spot = left.remove(0);
        tries++;
        again = 0;
        step = Step.WALK;
        at = moved = now;
        lx = k.x;
        ly = k.y;
        lz = k.z;
        until = now + 25_000 + spot.walk() * (dig ? 1500L : 450L);
        hands.log("第二招：" + (dig ? "挖" : "走") + "去第 " + tries + " 个地方 " + spot);
        hands.say((tries > 1 ? "换一个地方。" : opens > 0 ? "关掉再开没用。" : "") + "正走去 " + spot.walk() + " 格外一个宽敞的地方，再起飞", false);
        hands.walk(spot, dig);
    }

    private void walk(Look k, long now) {
        double dx = k.x - spot.x() - 0.5, dz = k.z - spot.z() - 0.5;
        if (Math.hypot(dx, dz) < 1.3 && Math.abs(k.y - spot.y()) < 1.2 && k.ground()) {
            hands.stop();
            hands.log("走到了，用了 " + (now - at) / 1000 + " 秒");
            step = Step.READY;
            at = now;
            return;
        }
        if (Math.hypot(k.x - lx, k.z - lz) > 1.5 || Math.abs(k.y - ly) > 1.5) {
            lx = k.x;
            ly = k.y;
            lz = k.z;
            moved = now;
        }
        boolean slow = now - moved > (dig ? 20_000 : 10_000), gone = !hands.walking() && now - at > 2500 && now - moved > 1500;
        if (!slow && !gone && now < until) return;
        if (now < until && again++ < 2) {
            hands.log(gone ? "寻路停了，再叫它走一次" : "走着走着不动了，再叫它走一次");
            hands.stop();
            hands.walk(spot, dig);
            moved = now;
            return;
        }
        hands.stop();
        hands.log("走不到 " + spot + "，停在 " + (int) k.x + ", " + (int) k.y + ", " + (int) k.z);
        bad.add(new int[]{spot.x(), spot.y(), spot.z(), 12});
        next(k, now);
    }

    private void ready(Look k, long now) {
        long wait = now - at;
        if (wait < 1000) return;
        // 血太少就等一等，让你的自动吃东西补一补；有怪追着就别等了
        String who = hands.chased();
        if (k.hp < HEALTHY && wait < 20_000 && who.isEmpty()) return;
        hands.release();
        if (wait < 1400) return;
        if (k.paused && wait < 12_000) return; // 正在打怪、正在吃东西，等它自己好
        if (k.paused) hands.log("还被 " + hands.free() + " 暂停着，替它放开");
        walked = true;
        if (!k.on) hands.on(tx, tz);
        hands.log("从宽敞的地方起飞" + (who.isEmpty() ? "" : "，旁边有" + who) + "，血 " + (int) k.hp);
        opened(k, now, 60_000);
    }

    // ------------------------------------------------------------------ 第三招：响手机，过一会从头再来

    private void tired(Look k, long now, String why) {
        rests++;
        hands.stop();
        hands.release();
        // 在这里一飞就受伤的话，歇着的时候别开，站在地上比在天花板下面撞来撞去安全
        parked = sore && !k.on && k.fall >= 0;
        if (!k.on && !parked) hands.on(tx, tz);
        hands.report("自救没成功：" + why + (parked ? "。在这里一飞就受伤，先关着它，站在地上等" : ""));
        long took = (now - from) / 1000;
        hands.say("自救了 " + (took < 100 ? took + " 秒" : took / 60 + " 分钟") + "还没好：" + why + "。3 分钟后再从头来一遍", true);
        if (rings < RINGS) {
            rings++;
            hands.ring("寻路卡住了，自救没成功", "卡了 " + Math.max(1, (now - since) / 60_000) + " 分钟：" + why + "。还会接着试，有空的话来看一眼。");
        }
        step = Step.REST;
        at = now;
        qx = Double.NaN;
        ox = k.x;
        oz = k.z;
    }

    private void rest(Look k, long now) {
        if (Math.hypot(k.x - ox, k.z - oz) >= AWAY && k.on) {
            finish("自己飞起来了", true, now);
            return;
        }
        if (k.on) parked = false; // 有谁把它打开了
        if (!parked && !k.on && !k.quit && now - at > 3000) {
            finish("它自己关了，或者是你关的，不再管", false, now);
            return;
        }
        if (!k.human.isEmpty()) {
            finish("停下来是因为" + k.human, false, now);
            call(k);
            return;
        }
        boolean hurt = bleeding(k, now) || k.fly && battered(k, now - cage.at(k.x, k.y, k.z, now));
        if (!hurt && now - at < REST || k.restock && now - at < REST + RESTOCK) return;
        hands.log((hurt ? "一直在掉血，不歇了" : "歇好了") + "，从头再来一遍，第 " + (rests + 1) + " 遍");
        tries = airs = digs = 0;
        // 试过的地方过一阵可能又行了，只记住最近几个
        while (bad.size() > 4) bad.remove(0);
        restart(k, now);
    }

    // ------------------------------------------------------------------ 结束

    private void finish(String how, boolean good, long now) {
        hands.stop();
        hands.release();
        step = Step.WATCH;
        reset(now);
        if (good) saved++;
        hands.log((good ? "救回来了：" : "不救了：") + how);
        hands.say((good ? "navigator " : "自救停下：") + how, !good);
        owed = false;
        if (good && rings > 0) hands.ring("寻路又飞起来了", "自己救回来的，不用管了。");
    }

    /** 人不在了：掉线、死了、离开了地狱。那时候正替你关着它的话记下来，连回来再开回去。 */
    public void away(String why) {
        boolean off = step == Step.LAND || step == Step.SCAN || step == Step.WALK || step == Step.READY || step != Step.WATCH && (gave || parked);
        drop(why, false);
        if (off) owed = true;
        forget();
    }

    /** 不救了，把动过的都还回去。back：把它开回来。 */
    public void drop(String why, boolean back) {
        if (back) owed = false;
        if (step == Step.WATCH) return;
        hands.stop();
        hands.release();
        if (back) {
            Look k = hands.look();
            if (k != null && !k.busy && !k.on) hands.on(tx, tz);
        }
        hands.log("中途停下：" + why);
        step = Step.WATCH;
        forget();
    }
}
