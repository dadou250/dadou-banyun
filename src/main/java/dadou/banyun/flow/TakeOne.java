package dadou.banyun.flow;

import dadou.banyun.flow.Game.Kind;

import java.util.function.IntPredicate;

/**
 * 从容器里正好拿几个小东西（一颗末影珍珠，或者几块萤石）：
 * 左键拿起一整叠 → 右键在空格里一个一个放（快捷栏有空格就放快捷栏）→ 左键把剩下的放回原处。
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

    /** 拿一颗末影珍珠。 */
    public TakeOne(Game.Box box, Cfg cfg) {
        this(box, cfg, i -> box.at(i) == Kind.PEARL, 1);
    }

    public TakeOne(Game.Box box, Cfg cfg, IntPredicate want, int many) {
        this.box = box;
        this.cfg = cfg;
        this.want = want;
        this.many = many;
        this.cool = 1;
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
        if (++waited > 200) return State.STUCK;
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
                    if (put > 0) next(2); // 这一叠不够，有几个算几个
                    break; // 等拿起来
                }
                box.right(to);
                next(++put < many ? 1 : 2);
            }
            case 2 -> {
                if (!want.test(to)) break;
                if (!box.handEmpty()) box.left(from);
                next(3);
            }
            case 3 -> {
                if (box.handEmpty()) next(4);
            }
            default -> {
                if (!box.handEmpty() || !have()) {
                    quiet = 0;
                    step = 0;
                } else if (++quiet >= cfg.calm()) return State.DONE;
            }
        }
        return State.RUNNING;
    }

    private void next(int s) {
        step = s;
        cool = cfg.click + 1;
    }
}
