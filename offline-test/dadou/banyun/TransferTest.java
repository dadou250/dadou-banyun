package dadou.banyun;

import dadou.banyun.flow.Cfg;
import dadou.banyun.flow.Game.Box;
import dadou.banyun.flow.Game.Kind;
import dadou.banyun.flow.Quota;
import dadou.banyun.flow.Transfer;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.Random;
import java.util.function.ToIntFunction;

/**
 * 搬东西专项测试：点一下要过一个来回才有结果，回来的是服务器处理到那一刻的样子，后面几下会先退回去。
 * 检查：不多拿、不少拿、不重复点同一格、速度跟得上、服务器不理人时能发现。
 */
public final class TransferTest {
    /** 有延迟的箱子。real 是服务器那边真的，view 是客户端看到的。 */
    static class Far implements Box {
        final Random r;
        final int size, way;
        final double reject;
        Kind[] real, view;
        /** 正在路上的：去服务器的、回客户端的。 */
        final Deque<Object[]> up = new ArrayDeque<>(), down = new ArrayDeque<>();
        int now, clicks, wasted;
        boolean dead;
        int freezeAt = -1, freezeFor;
        final Quota quota = new Quota();
        /** 已经用掉一些额度了：之前在别的箱子里点过。 */
        int before;
        /** 最近四秒里到了服务器的。 */
        final Deque<Integer> landed = new ArrayDeque<>();

        Far(Random r, int size, int way, double reject) {
            this.r = r;
            this.size = size;
            this.way = way;
            this.reject = reject;
            real = new Kind[size + 36];
            Arrays.fill(real, Kind.EMPTY);
        }

        /** 先发的先到。服务器卡住的时候什么都不处理，后面的排队等着。 */
        void tick() {
            now++;
            boolean frozen = freezeAt >= 0 && now >= freezeAt && now < freezeAt + freezeFor;
            while (!frozen && !up.isEmpty() && (int) up.peek()[0] <= now) ((Runnable) up.poll()[1]).run();
            while (!down.isEmpty() && (int) down.peek()[0] <= now) ((Runnable) down.poll()[1]).run();
        }

        boolean apply(Kind[] a, int slot) {
            if (a[slot] == Kind.EMPTY) return false;
            boolean box = slot < size;
            for (int j = 0; j < (box ? 36 : size); j++) {
                int q = box ? size + 35 - j : j;
                if (a[q] == Kind.EMPTY) {
                    a[q] = a[slot];
                    a[slot] = Kind.EMPTY;
                    return true;
                }
            }
            return false;
        }

        @Override
        public int quota() {
            return quota.free(1_000_000 + now * 50L, Quota.FULL);
        }

        void used(int n) {
            before = n;
            for (int i = 0; i < n; i++) {
                quota.used(1, 1_000_000);
                landed.add(way);
            }
        }

        void land() {
            landed.add(now);
            while (landed.peek() < now - 80) landed.poll();
            need(landed.size() < 80, "四秒里点了 " + landed.size() + " 下，会被断开");
        }

        @Override
        public void shift(int slot) {
            clicks++;
            quota.used(2, 1_000_000 + now * 50L);
            apply(view, slot);
            boolean no = dead || r.nextDouble() < reject;
            up.add(new Object[]{now + way, (Runnable) () -> {
                if (freezeAt < 0) land();
                if (!no && !apply(real, slot)) wasted++;
                Kind[] s = real.clone();
                down.add(new Object[]{now + way + 1, (Runnable) () -> {
                    view = s;
                    quota.answered(2, 1_000_000 + now * 50L);
                }});
            }});
        }

        @Override
        public boolean open() {
            return true;
        }

        @Override
        public int size() {
            return size;
        }

        @Override
        public Kind at(int slot) {
            return view[slot];
        }

        @Override
        public int count(int slot) {
            return view[slot] == Kind.EMPTY ? 0 : 1;
        }

        @Override
        public void left(int slot) {
            throw new AssertionError();
        }

        @Override
        public void right(int slot) {
            throw new AssertionError();
        }

        @Override
        public boolean handEmpty() {
            return true;
        }

        @Override
        public void close() {
        }

        int real(boolean player, Kind k) {
            int n = 0;
            for (int i = player ? size : 0; i < (player ? size + 36 : size); i++) if (real[i] == k) n++;
            return n;
        }
    }

    static void need(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    static ToIntFunction<Box> load(int want) {
        return x -> {
            int junk = Transfer.first(x, true, Kind.OTHER);
            if (junk >= 0 && Transfer.first(x, false, Kind.EMPTY) >= 0) return junk;
            if (Transfer.count(x, true, Kind.BOX) >= want || Transfer.first(x, true, Kind.EMPTY) < 0) return -1;
            return Transfer.first(x, false, Kind.BOX);
        };
    }

    static Transfer.State run(Far f, Transfer t) {
        Transfer.State s = Transfer.State.RUNNING;
        while (s == Transfer.State.RUNNING && f.now < 4000) {
            f.tick();
            s = t.tick();
        }
        return s;
    }

    public static void main(String[] args) {
        int rounds = args.length > 0 ? Integer.parseInt(args[0]) : 20000, extra = 0, shy = 0, stuck = 0;
        long items = 0, ticks = 0, rushed = 0, rushTicks = 0;
        for (int i = 0; i < rounds; i++) {
            Random r = new Random(i);
            Cfg c = new Cfg();
            c.click = 1 + r.nextInt(5);
            c.burst = i % 2 == 0;
            int way = r.nextInt(i % 5 == 0 ? 4 : 14), size = r.nextBoolean() ? 54 : 27, want = 1 + r.nextInt(36);
            boolean bad = i % 4 == 3;
            c.lag = i % 5 == 0 ? 0 : way * 2 + 1; // 有时候拿不到延迟
            Far f = new Far(r, size, way, bad ? 0.15 : 0);
            if (i % 6 == 2) f.used(r.nextInt(71));
            if (i % 8 == 5) {
                f.freezeAt = 5 + r.nextInt(60);
                f.freezeFor = r.nextInt(120);
            }
            double q = r.nextDouble(), p = r.nextDouble() * 0.3;
            for (int j = 0; j < size; j++) f.real[j] = r.nextDouble() < q ? Kind.BOX : r.nextInt(6) == 0 ? Kind.OTHER : Kind.EMPTY;
            for (int j = size; j < size + 36; j++) if (r.nextDouble() < p) f.real[j] = r.nextBoolean() ? Kind.BOX : Kind.OTHER;
            f.view = f.real.clone();
            int boxes = f.real(false, Kind.BOX), had = f.real(true, Kind.BOX), all = boxes + had, junk = f.real(true, Kind.OTHER), room = f.real(false, Kind.EMPTY);
            boolean unload = i % 3 == 0;
            boolean quick = r.nextBoolean(); // 点完马上走，不等服务器回话
            Transfer t = new Transfer(f, c, quick, unload ? x -> Transfer.first(x, false, Kind.EMPTY) < 0 ? -1 : Transfer.first(x, true, Kind.BOX) : load(want));
            Transfer.State s = run(f, t);
            String at = "第 " + i + " 轮 来回 " + (way * 2 + 1) + " 刻 间隔 " + c.click;
            if (bad && s == Transfer.State.STUCK) { // 同一格连着被退回好几次，外面会关掉重开
                stuck++;
                continue;
            }
            need(s == Transfer.State.DONE, at + " 没做完：" + s);
            need(t.sure() || quick, at + " 要等服务器确认的，没确认就说做完了");
            need(!t.sure() || f.clicks == 0 || !quick, at + " 没等服务器，却说确认过了");
            int end = f.now, guess = Transfer.count(t.seen(), true, Kind.BOX), rest = Transfer.count(t.seen(), false, Kind.BOX);
            for (int j = 0; j < 200; j++) f.tick(); // 还在路上的都处理完
            need(f.real(true, Kind.BOX) + f.real(false, Kind.BOX) == all, at + " 盒子数量变了");
            need(Arrays.equals(f.real, f.view), at + " 做完了画面还和服务器对不上");
            // 服务器整个卡住几秒时，可能少搬一两盒，流程下一步会补上；但绝不能多拿
            int got = f.real(true, Kind.BOX), best = unload ? Math.max(0, had - room) : Math.max(had, Math.min(all, want));
            boolean froze = f.freezeAt >= 0;
            if (bad && quick) {
                // 有几下会被退回，点完就走当然搬不干净，但绝不能多拿
                need(unload ? got >= best : junk > room || got <= best, at + " 多拿了：" + got + "，应该 " + best);
            } else if (unload) need(froze ? got >= best : got == best, at + " 没卸干净：还有 " + got + "，应该 " + best);
            else if (junk <= room) {
                need(froze || f.real(true, Kind.OTHER) == 0, at + " 杂物没放回去");
                need(froze ? got <= best : got == best, at + " 想拿到 " + want + "，箱子里有 " + boxes + "，身上原来 " + had + "，结果 " + got);
            }
            // 点完就走的，估的数必须和后来真的一样；被退回过的由下一次开箱对数
            if (!bad && !froze) need(guess == got && rest == f.real(false, Kind.BOX), at + " 估错了：以为身上 " + guess + " 盒，其实 " + got);
            if (got != best && !bad) shy++;
            if (!bad && f.freezeAt < 0) {
                need(f.wasted == 0, at + " 白点了 " + f.wasted + " 下");
                int must = (c.burst && quick ? 3 : f.clicks * (c.click + 1)) + (f.before > 0 ? 210 : 0) + (f.clicks == 0 ? 3 : quick ? 4 : c.click + Math.max(c.confirm, c.lag + 6) + way * 2 + 6);
                need(end <= must, at + " 太慢：用了 " + (end) + " 刻，应该不超过 " + must);
                if (c.burst && quick) {
                    rushed += f.clicks;
                    rushTicks += end;
                } else {
                    items += f.clicks;
                    ticks += end;
                }
            }
            extra += f.wasted;
        }
        System.out.printf("%d 轮通过，没有故障时一格一格点平均每盒 %.2f 刻、一口气点 %.2f 刻，一下都没白点；有故障时一共白点 %d 下，服务器卡住时少搬一点的有 %d 轮，要重开箱子的 %d 轮%n", rounds, ticks / (double) items, rushTicks / (double) Math.max(1, rushed), extra, shy, stuck);
        need(stuck * 500L <= rounds, "太容易放弃：" + stuck);
        // 服务器一直不理：要能发现，又不能太早放弃
        for (int way = 0; way < 12; way++) {
            Far f = new Far(new Random(way), 27, way, 0);
            f.dead = true;
            Arrays.fill(f.real, 0, 27, Kind.BOX);
            f.view = f.real.clone();
            Cfg c = new Cfg();
            c.lag = way * 2 + 1;
            c.burst = way % 4 == 1; // 一口气点完就走的那种，要等下一次开箱对数才知道，不在这里测
            need(run(f, new Transfer(f, c, way % 2 == 0, load(27))) == Transfer.State.STUCK, "服务器不理也没发现");
            need(f.now > 90 && f.now < 260, "发现得太早或太晚：" + f.now + " 刻");
        }
        System.out.println("服务器一直不理时，5 到 13 秒内能发现，全部通过");
    }
}
