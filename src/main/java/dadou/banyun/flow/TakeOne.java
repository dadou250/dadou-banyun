package dadou.banyun.flow;

import dadou.banyun.flow.Game.Kind;

import java.util.function.IntPredicate;

/**
 * 从容器里正好拿几个小东西（一颗末影珍珠，或者几块萤石）：
 * 左键拿起一整叠 → 右键在空格里一个一个放（快捷栏有空格就放快捷栏）→ 左键把剩下的放回原处。
 *
 * 点完不能马上走：关掉容器以后，服务器要是没认这几下，这边也看不出来，会拿着一颗并不存在的珍珠去扔。
 * 所以一定要等它的回话都到了，珍珠还在，才算拿到。
 */
public final class TakeOne {
    public enum State {RUNNING, DONE, NONE, STUCK, CLOSED}

    private final Game.Box box;
    private final Cfg cfg;
    /** 哪些格子里是要的东西。 */
    private final IntPredicate want;
    private final int many;
    private int step;
    private int cool;
    private int waited;
    private int quiet;
    private int from = -1;
    private int to = -1;
    private int put;
    /** 鼠标上一直有东西，等了多久。 */
    private int held;
    /** 这一轮点了几下；开始点的时候服务器回过几次话；刚刚点了一下。 */
    private int clicks, base;
    private boolean hit;

    /** 拿一颗末影珍珠。 */
    public TakeOne(Game.Box box, Cfg cfg) {
        this(box, cfg, i -> box.at(i) == Kind.PEARL, 1);
    }

    public TakeOne(Game.Box box, Cfg cfg, IntPredicate want, int many) {
        this.box = box;
        this.cfg = cfg;
        this.want = want;
        this.many = many;
        this.cool = cfg.rush() ? 0 : 1;
    }

    /** 容器里还剩几个。 */
    public int left() {
        int n = 0;
        for (int i = 0; i < box.size(); i++) if (want.test(i)) n += box.count(i);
        return n;
    }

    /** 身上已经有了。 */
    private boolean have() {
        for (int i = box.size(); i < box.size() + 36; i++) if (want.test(i)) return true;
        return false;
    }

    public State tick() {
        if (!box.open()) return State.CLOSED;
        if (cool > 0) {
            cool--;
            return State.RUNNING;
        }
        // 一套点完要这么多下。不够就先等着，免得拿起来以后停在半路；这样等不算卡住
        if (step == 0 && box.quota() < many + 2) return State.RUNNING;
        if (++waited > 200) return State.STUCK;
        // 一口气点的时候，几下在同一刻里点完
        for (int i = 0; ; i++) {
            hit = false;
            State s = once();
            if (s != State.RUNNING || !hit || !cfg.rush() || i >= 12) return s;
        }
    }

    private State once() {
        switch (step) {
            case 0 -> {
                if (have() && box.handEmpty()) {
                    step = 4;
                    break;
                }
                // 鼠标上还拿着东西：多半是服务器的回话慢了一步，等它两秒，真放不回去再重开
                if (!box.handEmpty()) {
                    if (++held > 40) return State.STUCK;
                    break;
                }
                held = 0;
                put = 0;
                clicks = 0;
                base = box.answers();
                from = -1;
                for (int i = 0; i < box.size() && from < 0; i++) if (want.test(i)) from = i;
                if (from < 0) return State.NONE;
                to = -1;
                // 背包后 9 格是快捷栏，先看那里
                for (int i = 0; i < 36 && to < 0; i++) {
                    int slot = box.size() + (i + 27) % 36;
                    if (box.at(slot) == Kind.EMPTY) to = slot;
                }
                if (to < 0) return State.STUCK;
                box.left(from);
                next(1);
            }
            case 1 -> {
                if (box.handEmpty()) {
                    if (put > 0) step = 2; // 这一叠不够，有几个算几个
                    break; // 等拿起来
                }
                box.right(to);
                next(++put < many ? 1 : 2);
            }
            case 2 -> {
                if (!want.test(to)) break;
                if (box.handEmpty()) step = 3;
                else {
                    box.left(from);
                    next(3);
                }
            }
            case 3 -> {
                if (box.handEmpty()) step = 4;
            }
            default -> {
                if (!box.handEmpty() || !have()) {
                    quiet = 0;
                    step = 0;
                } else if (++quiet >= calm() || heard()) return State.DONE;
            }
        }
        return State.RUNNING;
    }

    /** 安静多少刻，才算服务器认了。一来一回要几刻是知道的话，不用等那么久。 */
    private int calm() {
        return cfg.rush() && cfg.lag > 0 ? Math.min(cfg.calm(), Math.max(8, cfg.lag + 5)) : cfg.calm();
    }

    /**
     * 每一下的回话都到了。第一下的回话只有变了的那一格，不算在里面，所以少数一次；
     * 少数了也不要紧：最后一下之前，鼠标上都拿着东西，走不到这一步。
     */
    private boolean heard() {
        return clicks > 0 && quiet > 1 && box.answers() - base >= Math.max(1, clicks - 1);
    }

    private void next(int s) {
        step = s;
        clicks++;
        hit = true;
        cool = cfg.rush() ? 0 : cfg.click + 1;
    }
}
