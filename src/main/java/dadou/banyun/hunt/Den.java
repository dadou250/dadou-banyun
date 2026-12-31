package dadou.banyun.hunt;

import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * 最近这一阵子，人一直待在多大的一块地方里。
 *
 * 不能只记「从哪一点算起、现在离它多远」：人在一条窄缝里来回弹的时候，弹到头刚好算离开了，时间又从头数。
 * 2b2t 上有一次就这样卡了五分钟才发现。所以把最近走过的地方都记着，从现在往回数，
 * 看从什么时候起就没出过这么大的一个方框。
 */
final class Den {
    /** 最多记这么多个点。待得越久，记得越稀。 */
    private static final int MOST = 600;

    /** 方框横着多宽、竖着多高。 */
    private final double wide, high;
    /** 走过的地方：时间、x、y、z，早的在前面。 */
    private final ArrayDeque<double[]> path = new ArrayDeque<>();
    /** 正好装下它们的方框。 */
    private double x0, x1, y0, y1, z0, z1;

    Den(double wide, double high) {
        this.wide = wide;
        this.high = high;
    }

    /** 现在在这里。返回从什么时候起就没离开过这么大的一块地方。 */
    long at(double x, double y, double z, long now) {
        if (path.isEmpty()) start(x, y, z);
        if (path.isEmpty() || now - path.getLast()[0] >= Math.max(200, (now - path.getFirst()[0]) / MOST)) path.addLast(new double[]{now, x, y, z});
        if (fits(x, y, z)) return (long) path.getFirst()[0];
        // 出了这个方框：从现在往回数，装得下的留着，再早的不要了
        start(x, y, z);
        long from = now;
        int keep = 0;
        for (Iterator<double[]> i = path.descendingIterator(); i.hasNext(); keep++) {
            double[] p = i.next();
            if (!fits(p[1], p[2], p[3])) break;
            from = (long) p[0];
        }
        while (path.size() > keep) path.removeFirst();
        if (path.isEmpty()) path.addLast(new double[]{now, x, y, z}); // 刚好隔得太近没记下来，补上
        return from;
    }

    private void start(double x, double y, double z) {
        x0 = x1 = x;
        y0 = y1 = y;
        z0 = z1 = z;
    }

    /** 把这一点也装进方框里。装不下就不装，返回 false。 */
    private boolean fits(double x, double y, double z) {
        double a = Math.min(x0, x), b = Math.max(x1, x), c = Math.min(y0, y), d = Math.max(y1, y), e = Math.min(z0, z), f = Math.max(z1, z);
        if (b - a > wide || f - e > wide || d - c > high) return false;
        x0 = a;
        x1 = b;
        y0 = c;
        y1 = d;
        z0 = e;
        z1 = f;
        return true;
    }

    void clear() {
        path.clear();
    }
}
