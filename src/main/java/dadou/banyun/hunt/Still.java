package dadou.banyun.hunt;

/**
 * 卡住没有：一直没走出原地那一小圈，就是卡住了。
 *
 * 自动寻路卡住的时候，人往往不是一动不动，而是在原地来回抖、撞墙、转小圈，所以不看坐标变没变，看走没走远。
 * 只看 x 和 z，在原地跳、上下掉都不算动过。
 * 你刚碰过键盘鼠标的话，人就在电脑前，站着不动是你自己要站着，不用响；从你最后一次碰开始数。
 */
public final class Still {
    /** 离开这么多格才算真的动了。 */
    public static final int NEAR = 8;
    /** 说过以后还是没动，隔这么久再说一次；一共最多说这么多次。 */
    private static final long AGAIN = 300_000;
    private static final int MOST = 3;
    /** 一直有人碰键盘鼠标，最多也只信这么久：万一是哪个功能自己在按，真卡住了还是要响。 */
    private static final long TRUST = 1_800_000;

    private final Den den = new Den(2 * NEAR, Double.MAX_VALUE);
    private int said;
    /** 上次说是什么时候。那以后你碰过键盘鼠标的话，就当从来没说过。 */
    private long told;

    /**
     * 现在在这里。每隔一会儿告诉它一次。
     *
     * @param touched 上次碰键盘鼠标是什么时候
     * @param minutes 几分钟没动算卡住
     * @return 该说了就返回已经几分钟没动，不用说是 0
     */
    public int at(double px, double pz, long touched, int minutes, long now) {
        long since = den.at(px, 0, pz, now), from = Math.min(Math.max(since, touched), since + TRUST);
        // 上次说过以后走开过，或者你回来过：重新数
        if (since > told || touched > told && from == touched) said = 0;
        if (said >= MOST || now - from < minutes * 60_000L + said * AGAIN) return 0;
        said++;
        told = now;
        return (int) ((now - since) / 60_000);
    }

    /** 换了世界、掉线、排队：从头开始数。 */
    public void reset() {
        den.clear();
        said = 0;
    }
}
