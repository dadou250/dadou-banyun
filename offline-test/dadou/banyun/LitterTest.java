package dadou.banyun;

import dadou.banyun.core.Pos;
import dadou.banyun.flow.Session;
import dadou.banyun.core.Whisper;

import java.util.Arrays;
import java.util.Random;

/** 目标基地的地上掉了一盒：要多久才去捡。 */
public final class LitterTest {
    private static FlowTest.Fault fault() {
        FlowTest.Fault f = new FlowTest.Fault();
        f.brim = true; // 箱子全是满的
        return f;
    }

    public static void main(String[] args) {
        int runs = args.length > 0 ? Integer.parseInt(args[0]) : 200, missed = 0, n = 0;
        int[] wait = new int[runs];
        long[] stay = new long[runs];
        for (int seed = 0; seed < runs; seed++) {
            Random r = new Random(seed);
            FlowTest.Server s = new FlowTest.Server(r, fault(), 30);
            s.mover = new FlowTest.Client(s, "MoverGuy", Session.Role.MOVER, r);
            s.bot = new FlowTest.Client(s, "PearlGuy", Session.Role.PEARL, r);
            s.mover.other = s.bot;
            s.bot.other = s.mover;
            s.mover.move(100_003, 64, 4, FlowTest.SRC, false);
            s.bot.move(-49_997, 71, 2001, FlowTest.HOME, false);
            s.mover.session.mover.sourceDim = FlowTest.SRC;
            s.mover.session.mover.sources.addAll(s.src);
            for (int i = 0; i < 5; i++) s.tick();
            for (int i = 0; i < 40; i++) if (s.bot.session.state() == Session.State.IDLE) {
                s.whisper(s.mover, s.bot.name, "start");
                for (int j = 0; j < 100; j++) FlowTest.step(s);
            }
            int at = -1, drop = 1 + r.nextInt(3), late = r.nextInt(900);
            long seen = 0;
            while (s.now < 20L * 3600) {
                FlowTest.step(s);
                int trips = s.mover.session.mover.trips();
                if (at < 0 && trips >= drop && late-- <= 0) {
                    at = trips;
                    s.ground.add(new FlowTest.Item(999_999, new Pos(100_010, 64, 3), 1L << 40));
                }
                if (at < 0) continue;
                if (s.mover.alive && FlowTest.Server.away(s.mover)) seen++;
                if (s.ground.isEmpty()) {
                    wait[n] = trips - at;
                    stay[n++] = seen;
                    break;
                }
                if (s.mover.session.state() == Session.State.IDLE) break;
            }
            if (!s.ground.isEmpty()) missed++;
        }
        int[] w = Arrays.copyOf(wait, n);
        long[] t = Arrays.copyOf(stay, n);
        Arrays.sort(w);
        Arrays.sort(t);
        System.out.println("捡到 " + n + "/" + runs + "，没捡到就收工了 " + missed);
        System.out.println("等了几趟：中间 " + w[n / 2] + "，九成在 " + w[n * 9 / 10] + " 趟以内，最久 " + w[n - 1] + "，平均 " + String.format("%.1f", Arrays.stream(w).average().orElse(0)));
        System.out.println("人在那边的时间（刻）：中间 " + t[n / 2] + "，九成 " + t[n * 9 / 10] + "，最久 " + t[n - 1]);
    }
}
