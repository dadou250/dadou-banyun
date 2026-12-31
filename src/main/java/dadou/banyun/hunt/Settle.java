package dadou.banyun.hunt;

import java.util.HashMap;
import java.util.Map;

/**
 * 等一个地方看全了再开口。
 *
 * 飞近一个基地时，区块是一排一排出来的，分数一路往上涨。每涨一次就说一句会很吵，也说不清楚到底有多大，
 * 所以等它几秒没再变，或者已经等得够久了，才说一次。升了一级会再说一次。
 */
public final class Settle {
    private static final class Wait {
        int level, score;
        long first, last;
    }

    private final long quiet, most;
    private final Map<String, Wait> waits = new HashMap<>();
    private final Map<String, Integer> said = new HashMap<>();

    /**
     * @param quiet 多久没变就算看全了
     * @param most  最多等多久
     */
    public Settle(long quiet, long most) {
        this.quiet = quiet;
        this.most = most;
    }

    /** 现在该不该说。该说的时候返回 true，而且记下已经说过这一级了。level 是 0 表示不值得说。 */
    public boolean ripe(String id, int level, int score, long now) {
        if (level <= said.getOrDefault(id, 0)) {
            waits.remove(id);
            return false;
        }
        Wait w = waits.get(id);
        if (w == null) {
            waits.put(id, w = new Wait());
            w.first = w.last = now;
            w.level = level;
            w.score = score;
            return false;
        }
        if (w.level != level || w.score != score) {
            w.level = level;
            w.score = score;
            w.last = now;
        }
        if (now - w.last < quiet && now - w.first < most) return false;
        waits.remove(id);
        said.put(id, level);
        return true;
    }

    /** 当成已经说过了：刚从本子里读出来的旧的，不用再说一遍。 */
    public void hush(String id, int level) {
        said.merge(id, level, Math::max);
        waits.remove(id);
    }

    public void clear() {
        waits.clear();
    }
}
