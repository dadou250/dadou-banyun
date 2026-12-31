package dadou.banyun.flow;

import java.util.Arrays;

/**
 * 搬运号在目标基地的时候，每刻看一眼有没有危险。只管判断，怎么走由流程决定。
 *
 * 最重要的一条：珍珠比货贵。货掉了一趟就能补回来；珍珠要是在人死的那一刻拉掉，人就留在那边再也回不了家。
 * 所以血还够的时候马上拉；已经被打得很惨、多半等不到拉那一下的时候，反而不拉（{@link #fit}）。
 */
final class Guard {
    /**
     * 该走了。
     *
     * @param people 被人打了，回家要多躲一会。怪物、掉进坑里这些不用躲，从床上重新来就行
     */
    record Danger(String why, boolean people) {
    }

    /** 被珍珠拉过去要掉的血。血不够还拉的话，人一到家就死了。 */
    static final double PRICE = 5;
    /** 从叫珍珠号到真的被拉走，大概要这么多刻；多少刻以内挨的打，说明还在挨打；多少刻以内受的伤，算是这次的原因。 */
    private static final int TRANSIT = 30, HOT = 60, FRESH = 200;

    private final Game g;
    private final Cfg c;

    /** 该走的理由。血太少走不了的时候先记着，缓过来再走。 */
    private Danger due;
    private int dueFor;
    private String wound = "";
    private int woundAge = FRESH;
    /** 上一下是人打的。人出手快，路上这一秒多里还能再挨两三下；怪物一般一两下。 */
    private boolean quick;
    /** 最近每一刻掉了多少血，转着圈记。 */
    private final double[] loss = new double[HOT];
    private int at;
    private double blood = -1;
    /** 平时血少于你设的数就走。正在打末影螨、刚打完的时候，按这个数来，不然刚打赢就得回家。 */
    private double floor = 99;
    /** 正在打。 */
    private boolean busy;

    Guard(Game g, Cfg c) {
        this.g = g;
        this.c = c;
    }

    void reset() {
        due = null;
        dueFor = 0;
        wound = "";
        woundAge = FRESH;
        blood = -1;
        floor = 99;
        busy = false;
        Arrays.fill(loss, 0);
        g.hurt(); // 之前受的伤不算
    }

    /** 开始打末影螨：挨几口没关系，血少于这个数再走。 */
    void fight(double line) {
        floor = line;
        busy = true;
        calm();
    }

    /** 还在打，换一条线。 */
    void line(double line) {
        floor = line;
    }

    /** 打完了。打死了的话，现在剩多少血就认多少，再挨一下才算危险；没打成就照平常的来。 */
    void rest(boolean won) {
        floor = won ? g.health() - 0.5 : 99;
        busy = false;
        calm();
    }

    /** 之前记着的「该走了」不算了。被人打的那种还要算。 */
    private void calm() {
        if (due != null && due.people()) return;
        due = null;
        dueFor = 0;
    }

    /** 每刻一次。有危险就返回为什么。 */
    Danger look() {
        woundAge++;
        double h = g.health();
        at = (at + 1) % HOT;
        loss[at] = blood < 0 ? 0 : Math.max(0, blood - h);
        blood = h;
        Danger d = now();
        if (d != null) {
            if (due == null || d.people() || !due.people()) due = d;
            dueFor = 100;
        } else if (dueFor > 0 && --dueFor == 0) due = null;
        return due;
    }

    private Danger now() {
        Game.Hurt h = g.hurt();
        if (h != null) {
            wound = h.what();
            woundAge = 0;
            quick = !h.by().isEmpty();
        }
        if (c.blood == 0) return null;
        if (h != null && !h.by().isEmpty()) return new Danger(h.what(), true);
        String p = g.peril();
        if (p != null) return new Danger(p, false);
        if (!busy && g.health() >= c.blood) floor = 99; // 血长回来了，照平常的来
        if (g.health() < Math.min(c.blood, floor)) return new Danger((wound().isEmpty() ? "" : wound() + "，") + "血只剩 " + (int) Math.ceil(g.health()) + " 点", false);
        return null;
    }

    /**
     * 现在拉得成吗。拉回家要掉 5 点血，路上这一秒多里照现在的打法还会再挨几下，也要留出来。
     * 留不出来就别拉：死在目标基地，床就在旁边，珍珠也还在；死在半路上，珍珠白用掉，人就回不来了。
     */
    boolean fit() {
        double most = 0, lately = 0;
        for (int i = 0; i < HOT; i++) {
            double x = loss[(at - i + HOT) % HOT];
            most = Math.max(most, x);
            if (i < TRANSIT) lately += x;
        }
        return g.health() - PRICE > Math.max(1, Math.max(most * (quick ? 2.5 : 1.5), lately));
    }

    /** 拉过去一定会死。 */
    boolean frail() {
        return g.health() < PRICE + 0.5;
    }

    /** 刚才是怎么受的伤，没有就是空的。 */
    String wound() {
        return woundAge < FRESH ? wound : "";
    }
}
