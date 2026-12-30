package dadou.pushui.core;

import dadou.pushui.core.Game.Item;

import java.util.Arrays;

/**
 * 背包的账本。
 *
 * <p>服务器每次认了一桶水，都会把整个背包重发一遍，发的是它那时候的样子。自己这边已经接着动了好几下，
 * 看到的背包就会一下子退回去，照着看到的去换桶、舀水，就会重复动、动错。
 * 所以自己动过的格子，在服务器回话之前按「应该变成什么」来算，回话以后再看真的。
 */
final class Bag {
    private static final int NEVER = Integer.MIN_VALUE / 2;

    private final Game game;
    private final Item[] item = new Item[36];
    private final int[] count = new int[36];
    /** 上次动这一格是什么时候。 */
    private final int[] at = new int[36];
    /** 这一格是刚舀的水，还不知道成没成。 */
    private final boolean[] hope = new boolean[36];
    /** 舀成了几下，白舀了几下。 */
    int good, bad;

    Bag(Game game) {
        this.game = game;
        Arrays.fill(at, NEVER);
        Arrays.fill(item, Item.NONE);
        refresh();
    }

    /** 每刻开头叫一次：服务器已经回过话的格子，换成真的。 */
    void refresh() {
        int now = game.tick(), wait = game.ping() + 4, oldest = game.oldest();
        for (int i = 0; i < 36; i++) {
            if (now - at[i] < wait || at[i] != NEVER && oldest >= 0 && oldest <= at[i]) continue;
            Item real = game.item(i);
            if (hope[i]) {
                if (real == Item.WATER) good++;
                else bad++;
                hope[i] = false;
            }
            item[i] = real;
            count[i] = game.count(i);
            at[i] = NEVER;
        }
    }

    Item item(int i) {
        return item[i];
    }

    int count(int i) {
        return count[i];
    }

    /** 这一格现在看到的就是真的。 */
    boolean sure(int i) {
        return at[i] == NEVER;
    }

    int count(Item what) {
        int n = 0;
        for (int i = 0; i < 36; i++) if (item[i] == what) n += count[i];
        return n;
    }

    int find(Item what, int from, int end) {
        for (int i = from; i < end; i++) if (item[i] == what) return i;
        return -1;
    }

    private void set(int i, Item it, int n) {
        item[i] = n > 0 ? it : Item.NONE;
        count[i] = n;
        at[i] = game.tick();
    }

    /** 倒了一桶。 */
    void poured(int i) {
        hope[i] = false;
        set(i, Item.EMPTY, 1);
    }

    /** 舀了一桶。一叠空桶的话，水会放进最前面的空格子。 */
    void scooped(int i) {
        if (count[i] > 1) {
            set(i, Item.EMPTY, count[i] - 1);
            i = find(Item.NONE, 0, 36);
            if (i < 0) return;
        }
        set(i, Item.WATER, 1);
        hope[i] = true;
    }

    /** 用掉了一个。 */
    void used(int i) {
        set(i, item[i], count[i] - 1);
    }

    /** 两格对换。 */
    void swapped(int a, int b) {
        Item it = item[a];
        int n = count[a];
        boolean h = hope[a];
        set(a, item[b], count[b]);
        set(b, it, n);
        hope[a] = hope[b];
        hope[b] = h;
    }
}
