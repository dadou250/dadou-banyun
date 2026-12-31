package dadou.banyun;

import dadou.banyun.ui.Ink;
import meteordevelopment.meteorclient.MeteorClient;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.Locale;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 记着这个插件自己花了多少时间。游戏卡的时候看一眼面板，就知道是不是它。 */
public final class Pace {
    public enum Part {
        TICK("每刻的流程", false),
        HUD("状态栏", true),
        BOXES("画框", true),
        PANEL("画面板", true),
        POPUP("画确认窗口", true),
        LAYOUT("面板排版", false),
        MENU("Meteor 菜单", false),
        HUNT("找基地", false),
        MARKS("狩猎画框", true),
        TOAST("狩猎状态条", true);

        final String label;
        final boolean frame;
        private double average;
        private int samples;

        Part(String label, boolean frame) {
            this.label = label;
            this.frame = frame;
        }
    }

    /** 超过这么多毫秒就写进日志，方便以后查。 */
    private static final double SLOW = 40;

    private static double worst;
    private static String what = "";
    private static long worstAt;
    private static long logged;

    // ------------------------------------------------------------------ 整个游戏停住

    /** 面板上会用到的字，提前准备用。 */
    public static final String WORDS = "最近一次整个游戏停住是秒前分钟了。其中这插件占毫，理内存第画的汉字有当时开着没界面：→卡在自带旁白读屏幕那声音系统窗口鼠标或键盘显驱动备它叫做地图寻路搬运己（）";
    /** 两下之间隔了这么多毫秒，就算整个游戏停住了。 */
    private static final double STALL = 400;

    private static long beat;
    /** 这个插件从开始到现在一共用了多少纳秒，和上一下时的数。 */
    private static long own, ownThen;
    private static long gcAt, gcThen;
    private static Class<?> there;
    private static boolean inWorld;
    private static String stall = "";
    private static long stallAt;
    /** 停这么久才在聊天栏说一声，一分钟最多说一次。 */
    private static final double TELL = 2000;
    private static long told;
    private static String news = "";
    private static int stalls;

    private Pace() {
    }

    public static long start() {
        return System.nanoTime();
    }

    public static void stop(Part p, long since) {
        long took = System.nanoTime() - since;
        own += took;
        double ms = took / 1e6;
        // 头几次要加载代码，会特别慢，不算进平均里
        if (++p.samples > 10) p.average += (ms - p.average) / Math.min(p.samples - 10, 200);
        long now = System.currentTimeMillis();
        if (ms > worst || now - worstAt > 60_000) {
            worst = ms;
            worstAt = now;
            what = p.label;
        }
        if (ms > SLOW && now - logged > 1000) {
            logged = now;
            MeteorClient.LOG.warn("大豆搬运：「{}」这一下用了 {} 毫秒", p.label, Math.round(ms));
        }
    }

    /**
     * 每一刻、每一帧都叫一下。两下之间隔得太久，就是整个游戏停住了。
     * 记下停了多久、这个插件占多少，这样就知道是不是它的问题。
     */
    public static void beat() {
        long now = System.nanoTime();
        Watch.beat();
        double gap = (now - beat) / 1e6, mine = (own - ownThen) / 1e6;
        boolean first = beat == 0, was = inWorld;
        beat = now;
        ownThen = own;
        inWorld = mc.player != null;
        Class<?> then = there;
        there = mc.gui.screen() == null ? null : mc.gui.screen().getClass();
        int fresh = Ink.fresh();
        if (!first && was && inWorld && gap > STALL) {
            long gc = Math.max(0, gc() - gcThen);
            String at = name(then) + (then == there ? "" : " → " + name(there)), where = Watch.woke(gap, at);
            stall = String.format(Locale.ROOT, "停了 %.1f 秒。其中这个插件占 %.0f 毫秒，整理内存占 %d 毫秒，第一次画的汉字有 %d 个，当时开着：%s。", gap / 1000, mine, gc, fresh, at) + (where.isEmpty() ? "" : "卡在：" + where + "。");
            long at2 = System.currentTimeMillis();
            if (gap > TELL && !where.isEmpty() && at2 - told > 60_000) {
                told = at2;
                news = String.format(Locale.ROOT, "刚才整个游戏停了 %.1f 秒，卡在：%s。详细记录在 logs 文件夹的 dadou-stall 文件里", gap / 1000, where);
            }
            stallAt = System.currentTimeMillis();
            if (++stalls <= 60) {
                MeteorClient.LOG.warn("大豆搬运：整个游戏{}", stall);
                Diary.add("卡顿", "整个游戏" + stall);
            }
            gcAt = 0;
        }
        if (now - gcAt > 1_000_000_000L) {
            gcAt = now;
            gcThen = gc();
        }
    }

    private static String name(Class<?> c) {
        return c == null ? "没开界面" : c.getSimpleName();
    }

    /** 游戏整理内存一共花了多少毫秒。整理时整个游戏会停住。 */
    private static long gc() {
        long ms = 0;
        try {
            for (GarbageCollectorMXBean b : ManagementFactory.getGarbageCollectorMXBeans()) ms += Math.max(0, b.getCollectionTime());
        } catch (RuntimeException | LinkageError ignored) {
            // 拿不到就算了，只是少一条线索
        }
        return ms;
    }

    /** 要在聊天栏说的那一句，说过就没了。没有返回空字串。 */
    static String news() {
        String s = news;
        news = "";
        return s;
    }

    /** 最近一次整个游戏停住是怎么回事，没有就是空的。 */
    public static String stall() {
        if (stall.isEmpty()) return "";
        long ago = Math.max(0, System.currentTimeMillis() - stallAt) / 1000;
        return "最近一次整个游戏停住是 " + (ago < 60 ? ago + " 秒" : ago / 60 + " 分钟") + "前，" + stall;
    }

    /** 给面板看的一句话。 */
    public static String text() {
        double frame = 0;
        for (Part p : Part.values()) if (p.frame) frame += p.average;
        return String.format(Locale.ROOT, "平均每刻 %.2f 毫秒，每帧 %.2f 毫秒。最近一分钟最慢的一下是 %.1f 毫秒（%s）。",
            Part.TICK.average, frame, worst, what.isEmpty() ? "还没有" : what);
    }
}
