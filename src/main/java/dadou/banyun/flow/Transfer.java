package dadou.banyun.flow;

import dadou.banyun.flow.Game.Kind;

import java.util.function.ToIntFunction;

/**
 * 在一个已经打开的容器里搬东西，shift 点一格走一格。
 * 平时一口气点完，点多少只看 {@link Quota}；对数时发现点了没搬动过的箱子，一格一格慢慢来。
 *
 * 点一下，客户端先自己猜结果，过一会儿服务器才处理到。服务器每处理完一下，就把那一刻整箱的样子发回来，
 * 后面几下它还没处理到，于是刚搬走的几格又变回原样，看起来像没点成。这时再去点同一格就是白点，速度会掉一半。
 * 所以点过的格子先记着，等一会儿：在这期间当它已经成功，接着点下一格；时间到了东西还在，才算真的没点成。
 *
 * 全部点完以后有两种收法：
 *   快：不等服务器回话，马上关掉走人。
 *   稳：等画面和猜的一样、再安静一小会儿才算完。对过数、发现被退回过的箱子用这种。
 * 不管哪一种，下一次打开任何容器，服务器都会把背包整页发来，那时再对数，对不上就回来补。
 */
public final class Transfer {
    public enum State {RUNNING, DONE, STUCK, CLOSED}

    /** 点过一格以后，至少等这么多刻看结果。比来回一趟要久得多，网络抖一下也不会误会。一口气点几十下的话，回话也是一大串，要等得更久。 */
    private static final int WAIT = 30, RUSH_WAIT = 60;
    /** 连着这么多下真的没点成，而且这么久没有一下成功，就算卡住，由外面关掉重开。 */
    private static final int FAILS = 4, STUCK_AFTER = 100;

    private final Game.Box box;
    private final ToIntFunction<Game.Box> plan;
    private final Cfg cfg;
    private final boolean quick;
    private final Ahead ahead;
    /** 每一格是第几刻点的、点的时候里面是什么。0 就是没有在等结果。 */
    private final int[] when;
    private final Kind[] what;
    private int cool;
    private int quiet;
    private int ticks;
    private int fails;
    private int good;
    private boolean touched;
    private boolean sure;

    /**
     * @param quick 点完马上收工，不等服务器回话
     * @param plan  返回下一格要点哪里，-1 表示没活了
     */
    public Transfer(Game.Box box, Cfg cfg, boolean quick, ToIntFunction<Game.Box> plan) {
        this.box = box;
        this.plan = plan;
        this.cfg = cfg;
        this.quick = quick;
        this.cool = quick && cfg.rush() ? 0 : 1;
        int n = box.size() + 36;
        when = new int[n];
        what = new Kind[n];
        ahead = new Ahead(n);
    }

    public State tick() {
        if (!box.open()) return State.CLOSED;
        if (++ticks > 20 * 90) return State.STUCK;
        settle();
        if (fails >= FAILS && ticks - good > STUCK_AFTER) return State.STUCK;
        if (cool > 0) {
            cool--;
            return State.RUNNING;
        }
        boolean rush = quick && cfg.rush();
        for (int n = 0; n < 90; n++) {
            ahead.look();
            int slot = plan.applyAsInt(ahead);
            if (slot < 0) return over();
            if (box.quota() <= 0) return State.RUNNING; // 点得够多了，等前面的过期
            quiet = 0;
            when[slot] = ticks;
            what[slot] = box.at(slot);
            box.shift(slot);
            touched = true;
            if (rush && fails == 0) continue;
            cool = cfg.click + Math.min(fails, 5) * 6;
            if (quick) {
                // 刚才是最后一下的话，歇一刻就收工，不用等满点击间隔
                ahead.look();
                if (plan.applyAsInt(ahead) < 0) cool = 1;
            }
            break;
        }
        return State.RUNNING;
    }

    /** 没有要点的了，能不能收工。 */
    private State over() {
        // 一格都不用点：刚打开时服务器整页发来的内容就是准的，不用再等
        if (!touched) sure = true;
        if (quick || !touched) return State.DONE;
        // 该点的都点过了。画面还没跟上的话，继续等
        quiet = plan.applyAsInt(box) < 0 ? quiet + 1 : 0;
        sure = quiet >= cfg.calm();
        return sure ? State.DONE : State.RUNNING;
    }

    /** 搬完以后的样子。快的那种收法，就是按「点过的都成功了」算出来的。 */
    public Game.Box seen() {
        return sure ? box : ahead;
    }

    /** 上面那个样子是不是等画面安静了才算出来的。 */
    public boolean sure() {
        return sure;
    }

    /** 点过没有。一下都没点的话，看到的就是刚打开时服务器整页发来的；点过就要在下一次打开容器时对数。 */
    public boolean touched() {
        return touched;
    }

    /** 是不是一口气点完、不等回话就走的。 */
    public boolean rushed() {
        return touched && quick && cfg.rush();
    }

    /** 点过够久的格子，看看东西到底走了没有。 */
    private void settle() {
        int wait = Math.max(quick && cfg.rush() ? RUSH_WAIT : WAIT, cfg.lag * 2 + 10);
        for (int i = 0; i < when.length; i++) {
            if (when[i] == 0 || ticks - when[i] < wait) continue;
            when[i] = 0;
            if (box.at(i) == what[i]) {
                fails++;
            } else {
                fails = 0;
                good = ticks;
            }
        }
    }

    /** 还在等结果的那几下全部当作已经成功，看看接下来会是什么样。 */
    private final class Ahead implements Game.Box {
        private final Kind[] kinds;

        Ahead(int n) {
            kinds = new Kind[n];
        }

        void look() {
            for (int i = 0; i < kinds.length; i++) kinds[i] = box.at(i);
            for (int i = 0; i < kinds.length; i++) {
                if (when[i] == 0 || box.at(i) != what[i]) continue;
                int to = first(this, i < box.size(), Kind.EMPTY); // 会跑到另一边的空格里
                if (to < 0) continue;
                kinds[to] = kinds[i];
                kinds[i] = Kind.EMPTY;
            }
        }

        @Override
        public boolean open() {
            return box.open();
        }

        @Override
        public int size() {
            return box.size();
        }

        @Override
        public Kind at(int slot) {
            return kinds[slot];
        }

        @Override
        public int count(int slot) {
            return box.count(slot);
        }

        @Override
        public boolean handEmpty() {
            return box.handEmpty();
        }

        // 这里只能看，不能点
        @Override
        public void shift(int slot) {
            throw new IllegalStateException();
        }

        @Override
        public void left(int slot) {
            throw new IllegalStateException();
        }

        @Override
        public void right(int slot) {
            throw new IllegalStateException();
        }

        @Override
        public void close() {
            throw new IllegalStateException();
        }
    }

    // ---- 常用的数格子

    public static int first(Game.Box b, boolean player, Kind k) {
        int from = player ? b.size() : 0, to = player ? b.size() + 36 : b.size();
        for (int i = from; i < to; i++) if (b.at(i) == k) return i;
        return -1;
    }

    public static int count(Game.Box b, boolean player, Kind k) {
        int from = player ? b.size() : 0, to = player ? b.size() + 36 : b.size(), n = 0;
        for (int i = from; i < to; i++) if (b.at(i) == k) n++;
        return n;
    }
}
