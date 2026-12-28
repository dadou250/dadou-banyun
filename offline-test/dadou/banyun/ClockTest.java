package dadou.banyun;

import dadou.banyun.core.Clock;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Random;

/**
 * 按服务器的报时算它跑得多快。盯珍珠是照这个数的：宁可多盯，不能少盯。
 * 随便变的速度、整个停住、网络忽快忽慢、几次报时挤在一起到，都要数得差不多。
 */
public final class ClockTest {
    public static void main(String[] args) {
        int runs = args.length > 0 ? Integer.parseInt(args[0]) : 2000;
        double worst = 0, slowest = 1;
        for (int seed = 0; seed < runs; seed++) {
            Random r = new Random(seed);
            Clock c = new Clock();
            long ms = 1_000_000, now = 5_000 * ms;
            long tick = r.nextInt(1_000_000_000);
            double part = 0, speed = 1, counted = 0;
            long start = -1;
            int phase = 0;
            Deque<long[]> way = new ArrayDeque<>(); // 路上的报时：什么时候到、第几刻
            long last = 0;
            int jitter = r.nextInt(120), stopped = 0;
            for (int i = 0; i < 20 * 300; i++) { // 五分钟，这边每 50 毫秒一刻
                now += 50 * ms;
                if (--phase <= 0) {
                    phase = 20 + r.nextInt(600);
                    speed = switch (r.nextInt(5)) {
                        case 0 -> 1;
                        case 1 -> 0;
                        default -> 0.1 + 0.9 * r.nextDouble();
                    };
                    if (speed == 0) phase = Math.min(phase, 200);
                }
                part += speed;
                stopped = speed == 0 ? stopped + 1 : 0;
                while (part >= 1) {
                    part--;
                    if (++tick % 20 == 0) {
                        last = Math.max(last, now + (50 + r.nextInt(jitter + 1)) * ms);
                        way.add(new long[]{last, tick});
                    }
                }
                while (!way.isEmpty() && way.peek()[0] <= now) {
                    long[] m = way.poll();
                    c.told(m[1], m[0]);
                    if (start < 0 && c.speed(now) >= 0) {
                        start = m[1];
                        counted = 0;
                    }
                }
                double v = c.speed(now);
                if (v > 1 || v < 0 && v != -1 || v == 0) throw new AssertionError("算出来是 " + v);
                if (start >= 0) counted += v;
                // 停住两三秒就要看得出来
                if (stopped > 60 && start >= 0 && v > 0.6) throw new AssertionError("种子 " + seed + "：停了这么久还说 " + v);
            }
            double real = tick - start, more = counted / Math.max(1, real);
            worst = Math.max(worst, more);
            slowest = Math.min(slowest, more);
        }
        System.out.printf("数出来的和真的比：最多 %.3f 倍，最少 %.3f 倍%n", worst, slowest);
        if (worst > 1.12) throw new AssertionError("数多了，珍珠会少盯");
        Clock c = new Clock();
        if (c.speed(0) != -1) throw new AssertionError();
        c.told(100, 0);
        c.told(120, 1_000_000_000L);
        if (c.speed(1_000_000_000L) != 1) throw new AssertionError();
        c.told(140, 5_000_000_000L);
        if (c.speed(5_000_000_000L) != 0.25) throw new AssertionError();
        c.told(160, 5_010_000_000L); // 挤在一起到的
        if (c.speed(5_010_000_000L) != 0.25) throw new AssertionError();
        c.told(180, 6_010_000_000L);
        if (c.speed(6_010_000_000L) != 1 || c.speed(10_010_000_000L) != 0.25) throw new AssertionError();
        c.reset();
        if (c.speed(0) != -1) throw new AssertionError();
        System.out.println("服务器快慢：通过");
    }
}
