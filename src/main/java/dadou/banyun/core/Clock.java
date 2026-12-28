package dadou.banyun.core;

/**
 * 服务器现在跑得有多快。它每过 20 刻报一次时，看两次报时之间这边过了多久，就知道了。
 *
 * Meteor 也算这个，但取的是最近二十次的平均：服务器突然变卡，要过半分钟才看得出来。盯珍珠等不了那么久，
 * 不然以为盯了六秒，服务器那边其实才过了两秒。
 */
public final class Clock {
    private long tick = -1, at;
    private boolean known;
    private double speed = 1;

    /** 收到一次报时。会在收包的线程里叫。 */
    public synchronized void told(long gameTime, long nanos) {
        long n = gameTime - tick;
        double s = (nanos - at) / 1e9;
        // 网络堵了一下，几次报时挤在一起到的，算出来会快得离谱，不算
        if (tick >= 0 && n > 0 && n <= 400 && s > 0.3) {
            speed = Math.max(0.05, Math.min(1, n / 20.0 / s));
            known = true;
        }
        tick = gameTime;
        at = nanos;
    }

    /** 1 是正常，0.5 是慢了一半。还没数出来是 -1。 */
    public synchronized double speed(long nanos) {
        if (!known) return -1;
        double s = (nanos - at) / 1e9;
        return s > 1.5 ? Math.min(speed, 1 / s) : speed; // 该报时了还没来：至少慢了这么多
    }

    /** 换服、重连以后从头数。 */
    public synchronized void reset() {
        tick = -1;
        known = false;
        speed = 1;
    }
}
