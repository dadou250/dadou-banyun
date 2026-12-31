package dadou.banyun.flow;

/**
 * 点格子的额度。
 *
 * 2b2t 在四秒左右里收到第 80 下点击，就直接断开连接，点的是哪个容器都算在一起
 * （这个数是 MyriadClient 的作者一次一次试出来的，写在它的更新记录里，CC0）。
 * 所以自己先数着：一小段时间里最多点这么多下，点满了就等前面的过期。
 *
 * 只按发出去的时间数还不够：路上堵一下，前一批晚到、后一批准时到，在服务器那边就挤到了一起。
 * 2b2t 每收到一下点击都会回一次话，所以看回话是什么时候来的：来得晚，就从那时起重新数；早该来了还没来，就先不点。
 */
public final class Quota {
    /** 平时最多几下；因为点太快被踢过一次以后，减到这么多。 */
    public static final int FULL = 70, HALF = 36;
    /** 发出去多久以后不算数；知道服务器收到以后，再过多久不算数；该回话却没回的，最多算多久。单位都是毫秒。 */
    private static final long KEEP = 5200, AFTER = 4600, BLIND = 9000;
    private static final int N = 256;

    private final long[] sent = new long[N], heard = new long[N];
    private final int[] box = new int[N];
    private int count;
    /** 这个服务器点一下会回一次话。 */
    private boolean talks;
    /** 写进日志用的：点了几下，四秒里最多几下，服务器最慢多久才回话。 */
    private int all, peak;
    private long slow;

    /** 点了一下。id 是哪个容器。 */
    public void used(int id, long now) {
        int i = count++ % N;
        sent[i] = now;
        heard[i] = -1;
        box[i] = id;
        all++;
        peak = Math.max(peak, within(now, 4000));
    }

    /** 服务器把这个容器现在的样子发来了：之前在里面点的，它收到了。 */
    public void answered(int id, long now) {
        for (int i = 0; i < Math.min(count, N); i++)
            if (box[i] == id && heard[i] < 0 && now - sent[i] < BLIND) {
                heard[i] = now;
                talks = true;
                slow = Math.max(slow, now - sent[i]);
            }
    }

    /** 还能点几下。 */
    public int free(long now, int most) {
        int n = 0;
        for (int i = 0; i < Math.min(count, N); i++) {
            long age = now - sent[i];
            if (heard[i] >= 0 ? age < KEEP || now - heard[i] < AFTER : age < (talks ? BLIND : KEEP)) n++;
        }
        return Math.max(0, most - n);
    }

    /** 最近这么多毫秒里点了几下。 */
    public int within(long now, long span) {
        int n = 0;
        for (int i = 0; i < Math.min(count, N); i++) if (now - sent[i] < span) n++;
        return n;
    }

    /** 从上次问到现在的情况，给日志用。 */
    public String report() {
        String s = all == 0 ? "" : "点了 " + all + " 下，四秒里最多 " + peak + " 下" + (slow > 0 ? "，服务器最慢 " + Math.round(slow / 100.0) / 10.0 + " 秒才回话" : "");
        all = 0;
        peak = 0;
        slow = 0;
        return s;
    }

    /** 重新进了服，从头数。 */
    public void reset() {
        count = 0;
        talks = false;
    }
}
