package dadou.pushui;

import dadou.pushui.core.Dir;
import dadou.pushui.core.Game;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;

/**
 * 不开游戏的模拟：服务器、客户端、中间的延迟、水流、走路、背包，规则照着原版写。
 * 水流是原版 FlowableFluid 的算法；客户端先自己猜结果、服务器后来纠正，也照原版做。
 */
public final class Sim implements Game {
    static final int FLOOR = 315, FEET = 316, LOW = 300;
    // 方块：0 空，1 实心，2 水源，3..9 流动的水（等级 1..7），10 往下掉的水，11 杂物
    static final byte AIR = 0, ROCK = 1, WATER = 2, FALL = 10, TORCH = 11;
    static final Dir[] H = {Dir.NORTH, Dir.EAST, Dir.SOUTH, Dir.WEST};

    record P(int x, int y, int z) {
        P up() {
            return new P(x, y + 1, z);
        }

        P down() {
            return new P(x, y - 1, z);
        }

        P to(Dir d) {
            return new P(x + d.dx, y, z + d.dz);
        }
    }

    final Random rnd;
    int tick;

    // ------------------------------------------------------------------ 可以调的
    int delay = 2; // 单程几刻
    int jitter = 1;
    double reject; // 倒水、装水服务器不认的机会
    Set<Way> ways = new HashSet<>(List.of(Way.values()));
    double wayFail; // 认的办法也偶尔失败
    double push; // 每刻被撞飞的机会
    double pushSide = 0.4; // 撞飞的横向速度
    double lag; // 每刻开始卡顿的机会
    int view = 1000; // 能看见多远
    boolean ackFirst; // 回执比方块更新先到
    double monster; // 每刻冒出怪来的机会
    boolean clip = true;
    int maxY = 0;

    Sim(long seed) {
        rnd = new Random(seed);
        Arrays.fill(sItem, Item.NONE);
        Arrays.fill(cItem, Item.NONE);
    }

    // ================================================================== 服务器

    final Map<P, Byte> world = new HashMap<>();
    final Map<P, Integer> scheduled = new HashMap<>();
    final PriorityQueue<long[]> ticks = new PriorityQueue<>((a, b) -> a[0] != b[0] ? Long.compare(a[0], b[0]) : Long.compare(a[1], b[1]));
    final Map<Long, P> tickPos = new HashMap<>();
    long order;
    int serverTick;
    final Set<P> dirty = new LinkedHashSet<>();
    final Item[] sItem = new Item[36];
    final int[] sCount = new int[36];
    int sHand, sEat = -1;
    double sx, sy, sz, sHealth = 20, sShield;
    boolean sSneak;
    int freeze, shieldUntil;
    int lost;

    byte b(P p) {
        return world.getOrDefault(p, AIR);
    }

    static boolean water(byte b) {
        return b >= WATER && b <= FALL;
    }

    static int level(byte b) {
        return b == WATER || b == FALL ? 8 : b >= 3 && b <= 9 ? b - 2 : 0;
    }

    void put(P p, byte v) {
        if (p.y < LOW) return;
        byte old = b(p);
        if (old == v) return;
        if (v == AIR) world.remove(p);
        else world.put(p, v);
        dirty.add(p);
        if (water(v)) schedule(p);
        for (Dir d : H) wake(p.to(d));
        wake(p.up());
        wake(p.down());
    }

    private void wake(P p) {
        if (water(b(p))) schedule(p);
    }

    private void schedule(P p) {
        if (scheduled.containsKey(p)) return;
        scheduled.put(p, serverTick + 5);
        ticks.add(new long[]{serverTick + 5, order});
        tickPos.put(order++, p);
    }

    /** 新算出来这一格该是什么水。 */
    private byte updated(P p) {
        int best = 0, sources = 0;
        for (Dir d : H) {
            byte n = b(p.to(d));
            if (!water(n)) continue;
            if (n == WATER) sources++;
            best = Math.max(best, level(n));
        }
        if (sources >= 2) {
            byte below = b(p.down());
            if (below == ROCK || below == WATER) return WATER;
        }
        if (water(b(p.up()))) return FALL;
        return best - 1 <= 0 ? AIR : (byte) (best - 1 + 2);
    }

    private boolean fillable(P p) {
        byte b = b(p);
        return b != ROCK && b != TORCH;
    }

    private boolean hole(P p) {
        return fillable(p.down());
    }

    private int slope(P p, int i, Dir from) {
        int best = 1000;
        for (Dir d : H) {
            if (d == from) continue;
            P n = p.to(d);
            if (b(n) == WATER || !fillable(n)) continue;
            if (hole(n)) return i;
            if (i < 4) best = Math.min(best, slope(n, i + 1, d.back()));
        }
        return best;
    }

    private void sides(P p, byte s) {
        int l = level(s) - 1;
        if (s == FALL) l = 7;
        if (l <= 0) return;
        int best = 1000;
        Map<Dir, Byte> to = new HashMap<>();
        for (Dir d : H) {
            P n = p.to(d);
            if (b(n) == WATER || !fillable(n)) continue;
            byte v = updated(n);
            int j = hole(n) ? 0 : slope(n, 1, d.back());
            if (j < best) to.clear();
            if (j <= best) {
                if (!water(b(n))) to.put(d, v);
                best = j;
            }
        }
        for (Dir d : H) if (to.containsKey(d)) put(p.to(d), to.get(d));
    }

    private void fluidTick(P p) {
        byte s = b(p);
        if (!water(s)) return;
        if (s != WATER) {
            byte n = updated(p);
            if (n == AIR) {
                put(p, AIR);
                return;
            }
            if (n != s) {
                s = n;
                put(p, n);
            }
        }
        P d = p.down();
        if (d.y >= LOW && b(d) != WATER && fillable(d) && !water(b(d))) {
            put(d, updated(d));
            int c = 0;
            for (Dir h : H) if (b(p.to(h)) == WATER) c++;
            if (c >= 3) sides(p, s);
            return;
        }
        if (s == WATER || !fillable(d)) sides(p, s);
    }

    private void server() {
        if (freeze > 0) {
            freeze--;
            return;
        }
        if (lag > 0 && rnd.nextDouble() < lag) freeze = 10 + rnd.nextInt(60);
        serverTick++;
        int ack = 0;
        while (!up.isEmpty() && up.peek().at <= tick) {
            Pack k = up.poll();
            if (k.seq > 0) ack = k.seq;
            k.run.run();
        }
        if (ackFirst && ack > 0) sendAck(ack);
        while (!ticks.isEmpty() && ticks.peek()[0] <= serverTick) {
            long id = ticks.poll()[1];
            P p = tickPos.remove(id);
            scheduled.remove(p);
            fluidTick(p);
        }
        if (sEat >= 0 && ++sEat >= 32) {
            sEat = -1;
            if (sItem[sHand] == Item.APPLE) {
                set(sHand, --sCount[sHand] == 0 ? Item.NONE : Item.APPLE, sCount[sHand]);
                sShield = 16;
                shieldUntil = serverTick + 2400;
                sHealth = Math.min(20, sHealth + 8);
                double h = sHealth, sh = sShield;
                down(() -> {
                    health = h;
                    shield = sh;
                    using = false;
                });
            }
        }
        if (sShield > 0 && serverTick > shieldUntil) {
            sShield = 0;
            down(() -> shield = 0);
        }
        tellChanged();
        for (P p : dirty) {
            byte v = b(p);
            down(() -> clientBlock(p, v));
        }
        dirty.clear();
        if (!ackFirst && ack > 0) sendAck(ack);
        down(() -> heard = tick);
    }

    int acked, quietAt;

    @Override
    public int quiet() {
        return acked < seq ? 0 : tick - quietAt;
    }

    /** 每个动作是哪一刻发的。 */
    final Map<Integer, Integer> sentAt = new HashMap<>();

    @Override
    public int oldest() {
        return acked < seq ? sentAt.get(acked + 1) : -1;
    }

    private void sendAck(int seq) {
        down(() -> {
            acked = Math.max(acked, seq);
            quietAt = tick;
            for (P p : new ArrayList<>(guess.keySet())) {
                int[] g = guess.get(p);
                if (g[0] <= seq) {
                    guess.remove(p);
                    setClient(p, (byte) g[1]);
                }
            }
        });
    }

    private void set(int slot, Item it, int n) {
        sItem[slot] = n == 0 ? Item.NONE : it;
        sCount[slot] = n;
    }

    /**
     * 背包怎么同步，照原版：服务器记着客户端应该看到什么（t 开头的），每刻末尾有不一样的就发那一格；
     * 用桶成功了马上重发整个背包；每发一次编号加一。
     * 客户端换格子时带着自己看到的编号，对不上的话，服务器照样换，但是也重发整个背包。
     * 所以连着动的时候，客户端看到的背包会一下子退回去一点，不能当真。
     */
    int sRev, cRev;
    final Item[] tItem = new Item[36];
    final int[] tCount = new int[36];

    private void tell(int slot) {
        Item i = tItem[slot] = sItem[slot];
        int c = tCount[slot] = sCount[slot], rev = ++sRev;
        down(() -> {
            cItem[slot] = i;
            cCount[slot] = c;
            cRev = rev;
        });
    }

    private void tellAll() {
        System.arraycopy(sItem, 0, tItem, 0, 36);
        System.arraycopy(sCount, 0, tCount, 0, 36);
        Item[] i = sItem.clone();
        int[] c = sCount.clone();
        int rev = ++sRev;
        down(() -> {
            System.arraycopy(i, 0, cItem, 0, 36);
            System.arraycopy(c, 0, cCount, 0, 36);
            cRev = rev;
        });
    }

    private void tellChanged() {
        for (int i = 0; i < 36; i++) if (tItem[i] != sItem[i] || tCount[i] != sCount[i]) tell(i);
    }

    // ------------------------------------------------------------------ 看过去指着哪一格

    record Hit(P p, P before, boolean fluid) {
    }

    /** 从眼睛看过去第一个碰到的东西。before 是碰到之前的那一格（贴着的面）。 */
    static Hit ray(Map<P, Byte> w, double x, double y, double z, double yaw, double pitch, boolean sources) {
        double ry = Math.toRadians(yaw), rp = Math.toRadians(pitch);
        double dx = -Math.sin(ry) * Math.cos(rp), dy = -Math.sin(rp), dz = Math.cos(ry) * Math.cos(rp);
        P last = null;
        for (double t = 0; t <= 4.5; t += 0.002) {
            double px = x + dx * t, py = y + dy * t, pz = z + dz * t;
            P p = new P((int) Math.floor(px), (int) Math.floor(py), (int) Math.floor(pz));
            byte b = w.getOrDefault(p, AIR);
            if (b == ROCK) return new Hit(p, last, false);
            if (sources && b == WATER && py - p.y <= 8 / 9.0) return new Hit(p, last, true);
            last = p;
        }
        return null;
    }

    private void serverUse(float yaw, float pitch) {
        Item it = sItem[sHand];
        double eye = sy + (sSneak ? 1.27 : 1.62);
        if (it == Item.APPLE) {
            sEat = 0;
            return;
        }
        if (rnd.nextDouble() < reject) {
            if (rnd.nextBoolean()) tellAll();
            return;
        }
        if (it == Item.WATER) {
            Hit h = ray(world, sx, eye, sz, yaw, pitch, false);
            if (h == null || h.before == null) return;
            pours.add(new int[]{h.before.x, h.before.y, h.before.z});
            put(h.before, WATER);
            set(sHand, Item.EMPTY, 1);
            tellAll();
        } else if (it == Item.EMPTY) {
            Hit h = ray(world, sx, eye, sz, yaw, pitch, true);
            if (h == null || !h.fluid) {
                missed++;
                return;
            }
            put(h.p, AIR);
            if (sCount[sHand] == 1) set(sHand, Item.WATER, 1);
            else {
                set(sHand, Item.EMPTY, sCount[sHand] - 1);
                int f = -1;
                for (int i = 0; i < 36 && f < 0; i++) if (sItem[i] == Item.NONE) f = i;
                if (f < 0) lost++;
                else set(f, Item.WATER, 1);
            }
            tellAll();
        }
    }

    final List<int[]> pours = new ArrayList<>();
    int missed, swaps, places, refused;

    private boolean inBody(P p) {
        return sx + 0.3 > p.x && sx - 0.3 < p.x + 1 && sz + 0.3 > p.z && sz - 0.3 < p.z + 1 && sy < p.y + 1 && sy + 1.8 > p.y;
    }

    private void serverPlace(P p, Dir face, Way way) {
        places++;
        boolean floor = b(p.down()) == ROCK; // 下面有方块，正常放就行，不算隔空
        boolean ok = (floor || ways.contains(way)) && rnd.nextDouble() >= wayFail && sItem[sHand] == Item.BLOCK && b(p) != ROCK && !inBody(p);
        if (!floor && way == Way.SIDE && (face == null || b(new P(p.x - face.dx, p.y, p.z - face.dz)) != ROCK)) ok = false;
        if (Math.hypot(Math.hypot(sx - p.x - 0.5, sz - p.z - 0.5), sy + 1.62 - p.y - 0.5) > 5.5) ok = false;
        if (!ok) {
            refused++;
            tell(sHand);
            return;
        }
        put(p, ROCK);
        set(sHand, Item.BLOCK, sCount[sHand] - 1);
    }

    // ================================================================== 中间的网络

    record Pack(int at, int seq, Runnable run) {
    }

    final Deque<Pack> up = new ArrayDeque<>(), down = new ArrayDeque<>();

    private int arrive(Deque<Pack> q) {
        int t = tick + delay + (jitter > 0 ? rnd.nextInt(jitter + 1) : 0);
        return q.isEmpty() ? t : Math.max(t, q.peekLast().at);
    }

    private void up(int seq, Runnable r) {
        if (seq > 0) sentAt.put(seq, tick);
        up.add(new Pack(arrive(up), seq, r));
    }

    private void down(Runnable r) {
        down.add(new Pack(arrive(down), 0, r));
    }

    // ================================================================== 客户端

    final Map<P, Byte> seen = new HashMap<>();
    final Map<P, int[]> guess = new HashMap<>();
    final Item[] cItem = new Item[36];
    final int[] cCount = new int[36];
    int hand, seq, heard;
    double x, y, z, vx, vy, vz, health = 20, shield;
    boolean ground = true, sneak, jump, using;
    float yaw, pitch;
    Dir w1, w2;
    int eatStart;
    double mobAt = 1e9, mobX, mobZ;
    boolean still;
    boolean quit;
    final List<String> said = new ArrayList<>();

    void setClient(P p, byte v) {
        if (v == AIR) seen.remove(p);
        else seen.put(p, v);
    }

    void clientBlock(P p, byte v) {
        int[] g = guess.get(p);
        if (g != null) g[1] = v;
        else setClient(p, v);
    }

    private void predict(P p, byte v, int seq) {
        int[] g = guess.get(p);
        if (g == null) guess.put(p, new int[]{seq, seen.getOrDefault(p, AIR)});
        else g[0] = seq;
        setClient(p, v);
    }

    /** 开局：把服务器的世界直接给客户端。 */
    void sync() {
        seen.clear();
        seen.putAll(world);
        dirty.clear();
        for (int i = 0; i < 36; i++) {
            cItem[i] = tItem[i] = sItem[i];
            cCount[i] = tCount[i] = sCount[i];
        }
        sx = x;
        sy = y;
        sz = z;
        health = sHealth;
        shield = sShield;
        heard = tick;
        down.clear();
        up.clear();
    }

    void give(int slot, Item it, int n) {
        sItem[slot] = it;
        sCount[slot] = n;
    }

    /** 走一刻。work 是客户端每刻最开头做的事。 */
    void step(Runnable work) {
        tick++;
        server();
        while (!down.isEmpty() && down.peek().at <= tick) down.poll().run.run();
        if (monster > 0 && mobAt > 100 && rnd.nextDouble() < monster) { // 在路上冒出来，有的会走过来，有的站着不动
            boolean alongX = seen.getOrDefault(new P((int) Math.floor(x) + 3, FLOOR, (int) Math.floor(z)), AIR) == ROCK;
            still = rnd.nextDouble() < 0.4;
            double far = (still ? 6 : 12) * (rnd.nextBoolean() ? 1 : -1);
            mobX = x + (alongX ? far : 0);
            mobZ = z + (alongX ? 0 : far);
            mobAt = Math.abs(far);
        }
        if (mobAt < 100) {
            if (!still && mobAt > 0.5) {
                mobX += (x - mobX) / mobAt * 0.15;
                mobZ += (z - mobZ) / mobAt * 0.15;
            }
            mobAt = Math.hypot(x - mobX, z - mobZ);
            if (!still && mobAt < 0.8) { // 被打了一下
                double a = rnd.nextDouble() * 6.28;
                knock(Math.cos(a) * pushSide, Math.sin(a) * pushSide);
                mobX += (x - mobX) > 0 ? -2 : 2;
            }
        }
        if (push > 0 && rnd.nextDouble() < push) {
            double a = rnd.nextDouble() * 6.28;
            knock(Math.cos(a) * pushSide, Math.sin(a) * pushSide);
        }
        crouch = sneak;
        w1 = w2 = null;
        sneak = jump = false;
        work.run();
        physics();
        double mx = x, my = y, mz = z;
        boolean sn = sneak;
        up(0, () -> {
            sx = mx;
            sy = my;
            sz = mz;
            sSneak = sn;
        });
    }

    void knock(double kx, double kz) {
        vx = vx / 2 + kx;
        vz = vz / 2 + kz;
        vy = ground ? 0.36 : vy;
    }

    private boolean hits(double nx, double ny, double nz) {
        for (int bx = (int) Math.floor(nx - 0.3 + 1e-7); bx <= (int) Math.floor(nx + 0.3 - 1e-7); bx++)
            for (int by = (int) Math.floor(ny + 1e-7); by <= (int) Math.floor(ny + 1.8 - 1e-7); by++)
                for (int bz = (int) Math.floor(nz - 0.3 + 1e-7); bz <= (int) Math.floor(nz + 0.3 - 1e-7); bz++)
                    if (seen.getOrDefault(new P(bx, by, bz), AIR) == ROCK) return true;
        return false;
    }

    private double slide(double d, int axis) {
        double step = Math.signum(d) * 0.01;
        double done = 0;
        while (Math.abs(done) < Math.abs(d)) {
            double n = Math.abs(d - done) < 0.01 ? d : done + step;
            boolean hit = axis == 0 ? hits(x + n, y, z) : axis == 1 ? hits(x, y + n, z) : hits(x, y, z + n);
            if (hit) return done;
            done = n;
        }
        return d;
    }

    private void physics() {
        // 水推人
        double fx = 0, fz = 0;
        int cells = 0;
        boolean wet = false;
        for (int bx = (int) Math.floor(x - 0.299); bx <= (int) Math.floor(x + 0.299); bx++)
            for (int bz = (int) Math.floor(z - 0.299); bz <= (int) Math.floor(z + 0.299); bz++)
                for (int by = (int) Math.floor(y + 0.001); by <= (int) Math.floor(y + 1.8); by++) {
                    P p = new P(bx, by, bz);
                    byte b = seen.getOrDefault(p, AIR);
                    if (!water(b)) continue;
                    wet = true;
                    double gx = 0, gz = 0;
                    for (Dir d : H) {
                        P n = p.to(d);
                        byte nb = seen.getOrDefault(n, AIR);
                        double diff = 0;
                        if (nb == ROCK) continue;
                        if (water(nb)) diff = (level(b) - level(nb)) / 9.0;
                        else {
                            byte nd = seen.getOrDefault(n.down(), AIR);
                            if (water(nd)) diff = (level(b) - (level(nd) - 8)) / 9.0;
                        }
                        gx += d.dx * diff;
                        gz += d.dz * diff;
                    }
                    double l = Math.hypot(gx, gz);
                    cells++;
                    if (l > 1e-4) {
                        fx += gx / l * 0.014;
                        fz += gz / l * 0.014;
                    }
                }
        this.wet = wet;
        if (cells > 0) { // 原版是碰到的几格取平均
            vx += fx / cells;
            vz += fz / cells;
        }
        double ax = 0, az = 0;
        if (w1 != null) {
            ax += w1.dx;
            az += w1.dz;
        }
        if (w2 != null) {
            ax += w2.dx;
            az += w2.dz;
        }
        double l = Math.hypot(ax, az);
        if (l > 1) {
            ax /= l;
            az /= l;
        }
        double k = (sneak ? 0.3 : 1) * 0.98 * (using ? 0.2 : 1);
        double a = wet ? 0.02 : ground ? 0.1 : 0.02;
        if (jump && ground) vy = 0.42;
        vx += ax * k * a;
        vz += az * k * a;
        double mx = vx, my = vy, mz = vz;
        if ((sneak || clip) && ground && my <= 0) {
            while (mx != 0 && !hits(x + mx, y - 0.6, z)) mx = Math.abs(mx) <= 0.05 ? 0 : mx - Math.signum(mx) * 0.05;
            while (mz != 0 && !hits(x, y - 0.6, z + mz)) mz = Math.abs(mz) <= 0.05 ? 0 : mz - Math.signum(mz) * 0.05;
            while (mx != 0 && mz != 0 && !hits(x + mx, y - 0.6, z + mz)) {
                mx = Math.abs(mx) <= 0.05 ? 0 : mx - Math.signum(mx) * 0.05;
                mz = Math.abs(mz) <= 0.05 ? 0 : mz - Math.signum(mz) * 0.05;
            }
        }
        double g = slide(my, 1);
        y += g;
        boolean landed = my < 0 && Math.abs(g - my) > 1e-9;
        if (landed) {
            y = Math.round(y);
            vy = 0;
        } else if (Math.abs(g - my) > 1e-9) vy = 0;
        ground = landed;
        double f = wet ? 0.8 : ground ? 0.546 : 0.91;
        double sX = slide(mx, 0);
        x += sX;
        if (Math.abs(sX - mx) > 1e-9) vx = 0;
        double sZ = slide(mz, 2);
        z += sZ;
        if (Math.abs(sZ - mz) > 1e-9) vz = 0;
        vx *= f;
        vz *= f;
        vy = wet ? vy * 0.8 - 0.02 : (vy - 0.08) * 0.98;
        if (Math.abs(vx) < 0.003) vx = 0;
        if (Math.abs(vz) < 0.003) vz = 0;
        if (using && cItem[hand] != Item.APPLE) using = false;
    }

    boolean wet;

    // ------------------------------------------------------------------ 流程用到的

    @Override
    public int tick() {
        return tick;
    }

    @Override
    public Cell at(int bx, int by, int bz) {
        if (Math.abs(bx - x) > view || Math.abs(bz - z) > view) return Cell.UNKNOWN;
        byte b = seen.getOrDefault(new P(bx, by, bz), AIR);
        return b == AIR ? Cell.AIR : b == ROCK ? Cell.SOLID : b == WATER ? Cell.SOURCE : b == TORCH ? Cell.JUNK : Cell.FLOW;
    }

    @Override
    public double x() {
        return x;
    }

    @Override
    public double y() {
        return y;
    }

    @Override
    public double z() {
        return z;
    }

    @Override
    public double vx() {
        return vx;
    }

    @Override
    public double vy() {
        return vy;
    }

    @Override
    public double vz() {
        return vz;
    }

    @Override
    public boolean ground() {
        return ground;
    }

    @Override
    public boolean wet() {
        return wet;
    }

    @Override
    public double health() {
        return health;
    }

    @Override
    public double shield() {
        return shield;
    }

    @Override
    public float yaw() {
        return yaw;
    }

    @Override
    public float pitch() {
        return pitch;
    }

    @Override
    public boolean using() {
        return using;
    }

    @Override
    public int ping() {
        return 2 * delay + 1;
    }

    @Override
    public boolean stuck() {
        return tick - heard > 30;
    }

    boolean night;

    @Override
    public boolean dark() {
        return night;
    }

    @Override
    public double danger() {
        return mobAt;
    }

    @Override
    public Item item(int slot) {
        return cItem[slot];
    }

    @Override
    public int count(int slot) {
        return cCount[slot];
    }

    @Override
    public int hand() {
        return hand;
    }

    @Override
    public void look(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
    }

    @Override
    public void walk(Dir way, Dir fix, boolean sneak, boolean jump) {
        w1 = way;
        w2 = fix;
        this.sneak = sneak;
        this.jump = jump;
        if ((way != null || fix != null) && Math.abs(yaw / 90 - Math.round(yaw / 90)) > 1e-6) throw new IllegalStateException("歪着走：" + yaw);
    }

    @Override
    public void hold(int slot) {
        if (slot < 0 || slot > 8) throw new IllegalStateException("快捷栏没有第 " + slot + " 格");
        hand = slot;
        up(0, () -> {
            if (sHand != slot) sEat = -1;
            sHand = slot;
        });
    }

    @Override
    public boolean obsidian(int bx, int by, int bz) {
        return seen.getOrDefault(new P(bx, by, bz), AIR) == ROCK;
    }

    private P digging;
    private int digFor, digLast;
    /** 挖一块要几刻。没附魔的下界合金镐是 167，效率五是 43。 */
    int digNeed = 167, dug;

    @Override
    public void dig(int bx, int by, int bz) {
        P p = new P(bx, by, bz);
        if (cItem[hand] != Item.PICK) throw new IllegalStateException("没拿镐就挖");
        Hit h = ray(seen, x, y + (crouch ? 1.27 : 1.62), z, yaw, pitch, false);
        if (h == null || !h.p.equals(p)) throw new IllegalStateException("没看着要挖的那块");
        if (!p.equals(digging) || digLast < tick - 1) digFor = 0;
        digging = p;
        digLast = tick;
        if (++digFor < digNeed) return;
        digging = null;
        dug++;
        int s = ++seq;
        predict(p, AIR, s);
        up(s, () -> {
            if (rnd.nextDouble() < reject * 5) {
                dirty.add(p);
                return;
            }
            put(p, AIR);
            if (rnd.nextBoolean()) return; // 掉下去没捡到
            for (Item w : new Item[]{Item.BLOCK, Item.NONE})
                for (int i = 0; i < 36; i++) if (sItem[i] == w && sCount[i] < 64) {
                    set(i, Item.BLOCK, sCount[i] + 1);
                    return;
                }
        });
    }

    int lastUse = -100, uses;

    @Override
    public void use() {
        float a = yaw, b = pitch;
        int s = ++seq, h = hand;
        uses++;
        lastUse = tick;
        double eye = y + (crouch ? 1.27 : 1.62);
        if (cItem[h] == Item.WATER) {
            Hit t = ray(seen, x, eye, z, a, b, false);
            if (t != null && t.before != null) {
                predict(t.before, WATER, s);
                cItem[h] = Item.EMPTY;
            }
        } else if (cItem[h] == Item.EMPTY) {
            Hit t = ray(seen, x, eye, z, a, b, true);
            if (t != null && t.fluid) {
                predict(t.p, AIR, s);
                if (cCount[h] == 1) cItem[h] = Item.WATER;
                else {
                    cCount[h]--;
                    for (int i = 0; i < 36; i++) if (cItem[i] == Item.NONE) {
                        cItem[i] = Item.WATER;
                        cCount[i] = 1;
                        break;
                    }
                }
            }
        } // 看到的背包退回去了，手里显示的是别的：包还是会发，服务器按它自己的来
        up(s, () -> serverUse(a, b));
    }

    /** 上一刻按着潜行，这一刻眼睛还是低的。 */
    boolean crouch;

    @Override
    public void swap(int slot, int hot) {
        if (slot < 9 || slot > 35 || hot < 0 || hot > 8) throw new IllegalStateException("换错格子：" + slot + " " + hot);
        swaps++;
        Item i = cItem[slot];
        int c = cCount[slot];
        cItem[slot] = cItem[hot];
        cCount[slot] = cCount[hot];
        cItem[hot] = i;
        cCount[hot] = c;
        Item gs = cItem[slot], gh = cItem[hot];
        int rev = cRev, ns = cCount[slot], nh = cCount[hot];
        up(0, () -> {
            Item j = sItem[slot];
            int d = sCount[slot];
            sItem[slot] = sItem[hot];
            sCount[slot] = sCount[hot];
            sItem[hot] = j;
            sCount[hot] = d;
            tItem[slot] = gs;
            tCount[slot] = ns;
            tItem[hot] = gh;
            tCount[hot] = nh;
            if (rev != sRev) tellAll();
            else tellChanged();
        });
    }

    @Override
    public void place(int px, int py, int pz, Dir face, Way way) {
        P p = new P(px, py, pz);
        int s = ++seq;
        if (cItem[hand] == Item.BLOCK) { // 看到的背包可能退回去了，那就只发包，不猜
            predict(p, ROCK, s);
            if (--cCount[hand] == 0) cItem[hand] = Item.NONE;
        }
        up(s, () -> serverPlace(p, face, way));
    }

    @Override
    public void eat(boolean on) {
        if (on && !using && cItem[hand] == Item.APPLE) {
            using = true;
            up(0, () -> sEat = 0);
        } else if (!on && using) {
            using = false;
            up(0, () -> sEat = -1);
        }
    }

    @Override
    public double dangerX() {
        return mobX;
    }

    @Override
    public double dangerZ() {
        return mobZ;
    }

    @Override
    public void fight() {
    }

    @Override
    public void hit() {
        if (mobAt < 3.2 && cItem[hand] == Item.SWORD) mobAt = 1e9;
    }

    @Override
    public void quit(String why) {
        quit = true;
    }

    @Override
    public void say(String t) {
        said.add(tick + " " + t);
    }

    @Override
    public void warn(String t) {
        said.add(tick + " ！" + t);
    }

    @Override
    public void log(String t) {
        said.add(tick + " · " + t);
    }

    // ================================================================== 搭场地

    void rock(int x, int z) {
        world.put(new P(x, FLOOR, z), ROCK);
    }

    void src(int x, int z) {
        put(new P(x, FEET, z), WATER);
    }

    /** 让水流一会儿，流稳了再开始。 */
    void settle(int n) {
        for (int i = 0; i < n; i++) {
            serverTick++;
            while (!ticks.isEmpty() && ticks.peek()[0] <= serverTick) {
                P p = tickPos.remove(ticks.poll()[1]);
                scheduled.remove(p);
                fluidTick(p);
            }
        }
    }

    /**
     * 两格宽的方环，外侧从 (0,0) 到 (n-1,n-1)。左上角往西多出一截。
     */
    void ring(int n, int stub) {
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < 2; k++) {
                rock(i, k);
                rock(i, n - 1 - k);
                rock(k, i);
                rock(n - 1 - k, i);
            }
        }
        for (int i = 1; i <= stub; i++) {
            rock(-i, 0);
            rock(-i, 1);
        }
    }

    void stand(int bx, int bz, float yaw) {
        x = bx + 0.5;
        z = bz + 0.5;
        y = FEET;
        this.yaw = yaw;
    }
}
