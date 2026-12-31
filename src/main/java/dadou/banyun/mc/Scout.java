package dadou.banyun.mc;

import dadou.banyun.Diary;
import dadou.banyun.hunt.Atlas;
import dadou.banyun.hunt.Desk;
import dadou.banyun.hunt.Finder;
import dadou.banyun.hunt.Place;
import dadou.banyun.hunt.Sheet;
import dadou.banyun.hunt.Slate;
import meteordevelopment.meteorclient.MeteorClient;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 一边飞一边看：新出来的区块排队，抄一份交给后台去数，数好了再收回来。 */
public final class Scout {
    /** 一刻最多抄几个区块、花多少纳秒。飞得再快一刻也出不来这么多。 */
    private static final int MOST = 8;
    private static final long TIME = 1_500_000;
    /** 区块刚到的时候里面的箱子、牌子还没放好，等几刻再抄。 */
    private static final int REST = 6;
    /** 后台积压太多就先不交，免得占内存。 */
    private static final int JAM = 200;

    private record Wait(ClientLevel level, int cx, int cz, int due) {
    }

    /** 后台数完的一批。counted 是真的新数了一个区块，不是只把等太久的看完；fresh 是这个区块刚刚才生成。 */
    private record Done(int turn, List<Desk.Seen> seen, boolean counted, boolean fresh, String dim, int cx, int cz) {
    }

    private final Finder finder;
    private final Reader reader = new Reader(Atlas.get());
    private final Desk desk = new Desk();
    /** 桌子上摆的是第几次进的世界。只在后台线程里用。 */
    private int laid;
    private final ArrayDeque<Wait> waiting = new ArrayDeque<>();
    private final ConcurrentLinkedQueue<Done> back = new ConcurrentLinkedQueue<>();
    private final AtomicInteger busy = new AtomicInteger();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "dadou-hunt-scan");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });

    private ClientLevel level;
    /** 连的是什么服务器。换服务器的时候重新认一次。 */
    private Place place = Place.TB;
    /** 换一次世界加一。旧世界里数到一半的，回来就不要了。 */
    private volatile int turn;
    private int age;
    /** 每个世界里看过哪些区块。掉线重连、穿门回来以后，看过的不重复数。 */
    private final Map<String, Set<Long>> all = new HashMap<>();
    /** 现在这个世界的那一份，画雷达也用它。 */
    private Set<Long> covered = new LinkedHashSet<>();
    private long total;
    /** 上次写日志以后，看了几个刚生成的、几个以前有人来过的。 */
    private int fresh, trod;
    /** 一次最多往日志里画这么多扇像门的，免得画满了。 */
    private static final int NOTES = 300;
    private int written;
    /** 线索也一样，一次最多写这么多条。 */
    private static final int CLUES = 600;
    private int told;
    private volatile String trouble = "";

    public Scout(Finder finder) {
        this.finder = finder;
    }

    /** 现在在哪个世界，用游戏自己的名字。 */
    public static String dim() {
        return mc.level == null ? "" : mc.level.dimension().identifier().getPath();
    }

    public static long at(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }

    /** 换了一个服务器，以前看过的不算了。 */
    public void forget() {
        all.clear();
        covered = new LinkedHashSet<>();
        total = 0;
    }

    /** 从打开到现在一共看过多少个区块，同一个只算一次。 */
    public long total() {
        return total;
    }

    /** 从上次问到现在看了几个新地、几个旧地，写日志用。一个都没看就是空的。 */
    public String tally() {
        if (fresh + trod == 0) return "";
        String s = "看了 " + (fresh + trod) + " 个区块：" + fresh + " 个刚生成，" + trod + " 个以前就有";
        fresh = trod = 0;
        return s;
    }

    public Place place() {
        return place;
    }

    public Set<Long> covered() {
        return covered;
    }

    /** 后台出过什么错，问过一次就清掉。 */
    public String trouble() {
        String s = trouble;
        trouble = "";
        return s;
    }

    /** 来了一个新区块。 */
    public void arrived(LevelChunk c) {
        if (c.getLevel() != mc.level) return;
        waiting.add(new Wait(mc.level, c.getPos().x(), c.getPos().z(), age + REST));
    }

    /** 把现在看得见的全部重新看一遍：刚打开的时候、改了设置的时候。 */
    public void again() {
        if (mc.level == null || mc.player == null) return;
        waiting.clear();
        int r = mc.options.getEffectiveRenderDistance() + 2, cx = mc.player.getBlockX() >> 4, cz = mc.player.getBlockZ() >> 4;
        for (int d = 0; d <= r; d++) for (int x = -d; x <= d; x++) for (int z = -d; z <= d; z++)
            if (Math.max(Math.abs(x), Math.abs(z)) == d && chunk(cx + x, cz + z) != null) waiting.add(new Wait(mc.level, cx + x, cz + z, age));
    }

    private static LevelChunk chunk(int x, int z) {
        return mc.level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
    }

    public void stop() {
        turn++;
        waiting.clear();
        level = null;
    }

    public void tick() {
        age++;
        if (mc.level != level) {
            level = mc.level;
            turn++;
            waiting.removeIf(w -> w.level != level); // 新世界的区块可能比这一刻先到
            if (level != null) covered = all.computeIfAbsent(dim(), k -> new LinkedHashSet<>());
            place = Server.place();
            finder.lands.place = place;
            desk.place = place;
        }
        if (level == null) return;
        String dim = dim();
        if (Atlas.dim(dim) < 0) return;
        // 飞过去以后，最边上那几排永远等不到外面的邻居，隔一会让后台把它们也看完
        if (age % 40 == 0) work(dim, null);
        long since = System.nanoTime();
        for (int n = 0; n < MOST && !waiting.isEmpty() && waiting.peek().due <= age && busy.get() < JAM; n++) {
            Wait w = waiting.poll();
            LevelChunk c = chunk(w.cx, w.cz);
            if (c != null) send(c, dim);
            if (System.nanoTime() - since > TIME) break;
        }
        since = System.nanoTime();
        for (Done d; System.nanoTime() - since < TIME && (d = back.poll()) != null; ) {
            if (d.turn != turn) continue;
            if (d.counted && covered.add(at(d.cx, d.cz))) {
                total++;
                if (d.fresh) fresh++;
                else trod++;
            }
            if (covered.size() > 20_000) covered.remove(covered.iterator().next());
            long now = System.currentTimeMillis();
            for (Desk.Seen s : d.seen) {
                finder.seen(s);
                for (String q : s.notes()) if (written++ < NOTES) Diary.add("拆门", q);
                for (String q; (q = finder.notes.poll()) != null; ) if (told++ < CLUES) Diary.add("线索", q);
                for (Slate.Board b : s.boards()) finder.sign(d.dim, b.x(), b.y(), b.z(), b.read(s.raw().age, place.tb()), now);
            }
        }
    }

    private void send(LevelChunk c, String dim) {
        work(dim, Reader.copy(c, dim, System.currentTimeMillis()));
    }

    /** 交给后台。copy 是 null 的话，只把等太久的看完。 */
    private void work(String dim, Reader.Copy copy) {
        int mine = turn;
        busy.incrementAndGet();
        worker.execute(() -> {
            try {
                if (mine != turn) return;
                if (mine != laid) {
                    desk.clear();
                    laid = mine;
                }
                if (copy == null) {
                    List<Desk.Seen> late = desk.late(System.currentTimeMillis());
                    if (!late.isEmpty()) back.add(new Done(mine, late, false, false, dim, 0, 0));
                    return;
                }
                Sheet s = reader.read(copy);
                List<Desk.Seen> seen = desk.put(s, copy.at());
                back.add(new Done(mine, seen, true, copy.fresh(), dim, copy.cx(), copy.cz()));
            } catch (RuntimeException | LinkageError e) {
                MeteorClient.LOG.error("大豆狩猎：数区块的时候出错了", e);
                trouble = String.valueOf(e);
            } finally {
                busy.decrementAndGet();
            }
        });
    }

    /** 还有多少个区块没看。 */
    public int left() {
        return waiting.size() + busy.get();
    }
}
