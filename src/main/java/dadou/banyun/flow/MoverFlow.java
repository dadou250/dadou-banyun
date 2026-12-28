package dadou.banyun.flow;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Link;
import dadou.banyun.core.Msg;
import dadou.banyun.core.Pos;
import dadou.banyun.flow.Game.Bag;
import dadou.banyun.flow.Game.Kind;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.IntConsumer;

/**
 * 搬运号的一整圈：
 * 目标基地装 27 盒 → 塞进末影箱 → 再装满背包（留一格）→ 叫珍珠号拉珍珠 → 到家先拿一颗珍珠放好
 * → 卸货、清空末影箱，这时两个号都在盯着新珍珠 → 珍珠号复核 → 核对身上没货 → /kill → 在目标基地复活 → 下一圈。
 *
 * 珍珠先放的好处：卸货要半分钟，这段时间正好拿来盯珍珠，不用卸完再干等；放失败了也马上就停，货还在身上。
 * 背包一格空的都没有、或者附近暂时没有珍珠的时候，就先卸货，最后再放。
 *
 * 不管从哪一步开始或继续，都先看自己在哪、身上有什么，再决定做什么，所以中途断掉也能接着跑。
 *
 * 容器搬完马上就关，不等服务器回话。下一次打开任何容器时，服务器会把背包整页发来，那时对一次数（tally），
 * 对不上就把上一个容器记成「不知道」，回头再去。自杀前一定会重新打开一个箱子，以服务器的数据为准核对身上没货。
 *
 * 突发情况的总原则：珍珠是唯一的退路，比货贵。在目标基地一有危险（{@link Guard}）就马上拉回家，货跟着人走，回家再决定要不要躲一会；
 * 人死了、多半撑不到拉那一下的时候绝不拉，那样珍珠白用掉，人却留在那边回不来。
 */
public final class MoverFlow {
    public enum Phase {
        OFF("没在运行"),
        SENSE("看看自己在哪"),
        STRIP("脱下装备"),
        LOAD("从箱子拿潜影盒"),
        FETCH("捡地上的潜影盒"),
        STASH("往末影箱里放"),
        BED("去看看床"),
        STAY("床不能用，在原地等你"),
        CALL("准备叫珍珠号"),
        WAIT("等珍珠号拉我回家"),
        SETTLE("到家，等区块加载"),
        EXIT("从水柱里走出来"),
        PEARL("看看机关"),
        TAKE("去潜影盒里拿一颗珍珠"),
        THROW("放珍珠"),
        UNLOAD("把潜影盒放进箱子"),
        UNSTASH("清空末影箱"),
        WATCH("盯着新珍珠"),
        CHECK("等珍珠号复核"),
        AUDIT("最后核对一次身上"),
        HIDE("在家躲着"),
        KILL("自杀回目标基地"),
        RESPAWN("等复活");

        public final String label;

        Phase(String label) {
            this.label = label;
        }
    }

    public interface Out {
        /** 出问题，两个号一起暂停。code 会发给对方，text 给你看。 */
        void trouble(String code, String text);

        /** 全部搬完。 */
        void finished(String text);

        /** 找到了自己基地的存放箱子，记下来下次不用再找。 */
        void homeChests(List<Chest> list);

        /** 看出来是在哪张床上复活的了。 */
        default void bed(Pos at) {
        }
    }

    private static final int BAD_LIMIT = 3;
    /** 换了地方以后，等周围多远的区块、最多等多少刻。服务器视野小、一直等不齐的话，就用已经出来的。 */
    private static final int VIEW = 32, VIEW_WAIT = 400;
    /** 盯珍珠、自杀前最后看一眼，都要在这么多格以内。再远就不一定看得见它了。 */
    private static final double SIGHT = 24;
    /** 珍珠看不见了，断断续续加起来这么多刻就算真的没了。盯到过再消失的话，一刻顶三刻。 */
    private static final int GONE = 60;
    /** 东西掉在地上多少刻以后会消失。 */
    private static final int ROT = 6000;
    /** 不是被人打，但连着这么多趟都是半路就得回家：停下来让你看看。 */
    private static final int CUT = 5;
    /** 多少格以内的床可以拿来当备用。 */
    private static final int REACH = 32;

    private final Game g;
    private final Talk talk;
    private final Ui ui;
    private final Cfg c;
    private final Out out;
    private final Random rnd;

    // ---- 准备阶段定下来的
    public String sourceDim = "";
    public final List<Chest> sources = new ArrayList<>();
    public Chamber chamber;
    /** 自己基地的存放箱子和剩余空位，-1 表示还没看过。 */
    private final Map<Chest, Integer> room = new LinkedHashMap<>();
    /** 自己找到过的存放箱子。珍珠号没有选的时候用。 */
    private List<Chest> homes = List.of();
    /** 珍珠号选好的放货箱子，上一次看到时的样子。变了就换一批。 */
    private List<Chest> chosen = List.of();
    /** 搬运号是在哪张床（重生锚）上复活的。还不知道就是 null，复活一次就知道了。 */
    public Pos bed;

    // ---- 跑起来之后的
    private Phase phase = Phase.OFF;
    private int t;
    private Game.Job job;
    private Game.Open open;
    private Transfer transfer;
    private TakeOne take;
    private Chest chest;
    private Pos single;
    private int reopen;

    private final Map<Chest, Integer> left = new LinkedHashMap<>();
    private final Map<Chest, Integer> bad = new LinkedHashMap<>();
    private final Set<Chest> skip = new HashSet<>();
    /** 打开那一刻就是空的箱子。拿完以后要再开一次看到它真的空了，才算进来。 */
    private final Set<Chest> sure = new HashSet<>();
    private final Set<Pos> skipSingle = new HashSet<>();
    private final Map<Pos, Integer> badSingle = new HashMap<>();

    private int trip = 1;
    private boolean last;
    private boolean stashed;
    private boolean enderOk;
    private boolean enderEmptied;
    private boolean enderGone;
    private boolean enderLooked;
    /** 末影箱里现在有几盒、几个空位，-1 表示不知道。 */
    private int enderBoxes = -1;
    private int enderFree = -1;
    /** 最近一次打开末影箱的那一刻，里面就已经没有潜影盒。 */
    private boolean enderSure;
    private boolean enderSeenEmpty;
    /** 对数时发现末影箱点了没搬动过，以后等服务器确认。 */
    private boolean enderShaky;
    private Pos pearlBox;

    /** 上一个容器搬完就走了，没等服务器回话。这是走的时候估的背包盒数，下次打开容器时对数。-1 就是没有要对的。 */
    private int expect = -1;
    /** 同一时刻估的整个背包。没有估过就是 null。 */
    private Bag guess;
    /** 最近对数老对不上就大于 0。这时装完货先对过数再走，少了当场补上，免得带着半包白跑一趟。 */
    private int slips;
    /** 数对上了做什么、对不上做什么（传进去多出来的盒数）。 */
    private Runnable kept;
    private IntConsumer broken;
    /** 对数时发现点了没搬动过的箱子，以后老老实实等服务器确认。 */
    private final Set<Chest> shaky = new HashSet<>();

    private String sent;
    private boolean pulled;
    private int pulledAt;
    private Boolean checked;
    private boolean audited;
    private int loops;
    private int kills;
    private int killWait;
    /** 这一趟的珍珠已经在水柱里了。 */
    private boolean placed;
    /** 它的编号。中途换成别的一颗就不算数。 */
    private String pearlId = "";
    /** 亲眼看到它稳稳待着，一共多少刻；看不见它多久了。 */
    private double steady;
    private int gone;
    /** 附近没有珍珠可拿，先把货卸完再说。 */
    private boolean later;
    /** 去拿珍珠的时候，身上应该已经没货了。 */
    private boolean bare;
    /** 这一趟已经记进趟数了。 */
    private boolean logged;
    /** 刚做完一件事，同一刻接着做下一件，不空等。 */
    private boolean hop;
    private int aliveFor;
    /** 不在任何一个基地附近多久了。 */
    private int lost;
    private int nextIdle = 800;
    private boolean rescanned;
    private boolean dumpPearls;
    /** 只剩老打不开的箱子时，给它们重试过几轮了。 */
    private int chances;
    /** 正在重试的箱子。身上装满了也去开一下：打得开，就说明还要再来一趟。 */
    private final Set<Chest> doubt = new HashSet<>();
    /** 背包一格空位都没有的时候，看过哪些箱子了：它们也满着，杂物放不进去。 */
    private final Set<Chest> jam = new HashSet<>();
    /** 这一趟，存放箱子都不能用、末影箱打不开的时候，已经重试过一轮了。 */
    private boolean second, secondEnder;
    /** 自己基地的末影箱上一次没打开。 */
    private boolean enderShut;
    /** 哪一趟的珍珠是我亲手扔的。 */
    private int thrownTrip = -1;
    private int startBoxes;
    /** 已经发过 /kill、还没在目标基地复活。这时暂停再继续，接着等复活就行。 */
    private boolean suicide;

    private int moved;
    private int trips;
    /** 上一次记趟数时已经搬了多少盒。中途暂停再继续也不会多记或漏记。 */
    private int counted;
    /** 这一趟每一步用了多少刻；卸货时开了几个箱子，其中几个是满的，白开了。写进日志用。 */
    private final int[] spent = new int[Phase.values().length];
    private int looked, useless;

    // ---- 突发情况
    private final Guard guard;
    /** 回家以后还要躲多少刻、因为什么。 */
    private int hide;
    private String fear = "";
    /** 不起来了，要停下来说的那句话。先等两秒，看珍珠是不是刚好拉掉了。没有就是 null。 */
    private String verdict;
    /** 连着几次被人打回家；连着几次因为别的原因半路回家；连着死了几次。 */
    private int chased, cut, camped;
    /** 意外死了，不是自己发的 /kill。 */
    private boolean fallen;
    /** 死的时候正在等珍珠号拉：那颗珍珠可能正好在这时候拉掉。 */
    private boolean racing;
    /** 最后一次活着的时候身上几盒。 */
    private int carried;
    /** 复活到了两个基地以外的地方，正叫珍珠号拉回家。 */
    private boolean astray;
    /** 停下来的时候正死着，还没看到是在哪里起来的。 */
    private boolean limbo;
    /** 死在哪、多久以前。没有就是 null。 */
    private Pos grave;
    private int graveAge;
    /** 死的时候掉了几盒，捡回来几盒；这一次去捡之前身上有几盒。 */
    private int spilled, saved, before;
    private boolean strolled;
    /** 正在捡的那个，和捡不到的那些。 */
    private int drop;
    private final Set<Integer> skipDrop = new HashSet<>();
    private int glance;
    /** 有箱子走不过去：看看是不是被围住了。 */
    private boolean blocked;
    /** 床为什么不能用。能用就是空的。 */
    private String bedBad = "";
    /** 这张床一直就有、也没出过事的毛病，比如地狱里旁边本来就有岩浆。还没看过是 null。 */
    private String usual;
    private Pos aim;
    private final Set<Pos> badBeds = new HashSet<>();
    private boolean charging, noGlow;
    /** 一趟刚开始、身上还空着的时候去看的床：看完是去装货，不是回家。 */
    private boolean early;
    /** 珍珠盒里还剩几颗，-1 还不知道。 */
    private int stock = -1;
    private boolean shortage;
    /** 「快放满了」说到哪一步了：0 还没说，1 还能跑几趟的时候说过，2 下一趟就放不下的时候也说过。 */
    private int tight;
    /** 这一轮开过哪些放货的箱子，第一次打开时它们一共有多少空位。没开过的还有多少，就照这个平均数来猜。 */
    private final Set<Chest> met = new HashSet<>();
    private int metFree;
    /** 掉线以后自己接着跑：之前躲着的、数着的都照旧。 */
    private boolean keep;
    /** 最近一次是在哪一趟叫的珍珠号；是不是逃命时叫的，和是不是因为人。 */
    private int called = -1;
    private boolean fled, scared;

    public MoverFlow(Game g, Talk talk, Ui ui, Cfg c, Out out, Random rnd) {
        this.g = g;
        this.talk = talk;
        this.ui = ui;
        this.c = c;
        this.out = out;
        this.rnd = rnd;
        this.guard = new Guard(g, c);
    }

    // ------------------------------------------------------------------ 对外

    public Phase phase() {
        return phase;
    }

    /** 给人看的“第几趟”。内部的编号每次暂停再继续都会往前跳，不拿来显示。 */
    public int round() {
        return logged ? trips : trips + 1; // 卸完货那一刻这一趟就已经记上了
    }

    public int moved() {
        return moved;
    }

    public int trips() {
        return trips;
    }

    /** 珍珠盒里还剩几颗珍珠，-1 还不知道。 */
    public int stock() {
        return stock;
    }

    /** 放货的箱子还能放几盒。有没看过的就说不准，返回 -1。 */
    public int space() {
        int n = 0;
        for (var e : room.entrySet()) {
            if (bad.getOrDefault(e.getKey(), 0) >= BAD_LIMIT) continue;
            if (e.getValue() < 0) return -1;
            n += e.getValue();
        }
        return room.isEmpty() ? -1 : n;
    }

    /** 躲着、等着的时候，为什么、还要多久。平时是空的。 */
    public String waiting() {
        return switch (phase) {
            case HIDE -> fear + (fear.isEmpty() ? "" : "，") + left(hide) + "后回去看看";
            case STAY -> bedBad;
            default -> "";
        };
    }

    private static String left(int t) {
        return t < 1200 ? Math.max(1, t / 20) + " 秒" : (t + 600) / 1200 + " 分钟";
    }

    /** 不躲了，现在就回去。 */
    public void hurry() {
        if (phase == Phase.HIDE) hide = 0;
    }

    /** 上次搬到一半游戏就没了：把数字接回来。 */
    public void recall(int moved, int trips) {
        this.moved = moved;
        this.trips = trips;
        this.counted = moved;
    }

    /** 掉线回来，接着刚才的跑：躲到一半的继续躲。 */
    public void keep() {
        keep = true;
    }

    /** 每个选中箱子还剩几盒，-1 没看过，-2 打不开。画框和面板用。 */
    public int leftIn(Chest x) {
        if (bad.getOrDefault(x, 0) >= BAD_LIMIT) return -2;
        return left.getOrDefault(x, -1);
    }

    public void setHomeChests(List<Chest> list) {
        homes = List.copyOf(list);
        if (!chosen.isEmpty()) return;
        room.clear();
        for (Chest x : homes) room.put(x, -1);
    }

    /** 放货的箱子还能放几盒，-1 没看过，-2 打不开。画框用。 */
    public int spaceIn(Chest x) {
        if (bad.getOrDefault(x, 0) >= BAD_LIMIT) return -2;
        return room.getOrDefault(x, -1);
    }

    /** 珍珠号选好的放货箱子里，有几个已经放满了。 */
    public int filled() {
        return (int) (chamber == null ? List.<Chest>of() : chamber.outputs).stream().filter(x -> room.getOrDefault(x, -1) == 0).count();
    }

    /** 该往哪些箱子里放：珍珠号选过就只用它选的，没选就用自己找到的。中途改了也马上跟着换，看过的箱子不用重新看。 */
    private void choose() {
        List<Chest> now = chamber.outputs;
        if (now.equals(chosen)) return;
        chosen = List.copyOf(now);
        Map<Chest, Integer> old = new LinkedHashMap<>(room);
        room.clear();
        for (Chest x : chosen.isEmpty() ? homes : chosen) if (!sources.contains(x)) room.put(x, old.getOrDefault(x, -1));
        rescanned = false;
        second = false;
        tight = 0;
        met.clear();
        metFree = 0;
    }

    /** 正在自杀，或者在等复活。 */
    public boolean dying() {
        return phase == Phase.KILL || phase == Phase.RESPAWN;
    }

    public List<Chest> homeChests() {
        return List.copyOf(room.keySet());
    }

    public String problem() {
        if (g.missing() != null) return g.missing();
        if (sources.isEmpty()) return "还没选要搬的箱子。在面板的「准备」里点「一个个选」，再右键每个大箱子";
        if (chamber == null || chamber.door == null) return "还没拿到珍珠点。先在珍珠号上选好珍珠点，并让两个号连上";
        if (!g.ready()) return "还没进到世界里";
        if (!atSource() && !atHome() && !stranded()) return "你现在既不在目标基地，也不在自己基地附近";
        return null;
    }

    /**
     * 停下来的时候正死着，或者正等着从别处拉回家，现在起来了却哪边都不在。珍珠还在，接着跑就能拉回去。
     * 还在排队的话也是「哪边都不在」，那时玩家列表里没有另一个号。
     */
    private boolean stranded() {
        return (astray || limbo) && g.mate();
    }

    /** 还没进到世界里，或者不在两个基地附近：多半是掉线了还在排队。 */
    public boolean absent() {
        return !g.ready() || !atSource() && !atHome() && !stranded();
    }

    public void begin(boolean fresh, int nextTrip, boolean homeHasEnder) {
        cancel();
        forget();
        lost = 0;
        if (fresh) {
            left.clear();
            met.clear();
            metFree = 0;
            sure.clear();
            moved = 0;
            trips = 0;
            counted = 0;
            trip = nextTrip;
            enderBoxes = -1;
            enderFree = -1;
            last = false;
            thrownTrip = -1;
            grave = null;
            spilled = 0;
            saved = 0;
            called = -1;
            astray = false;
        } else {
            trip = Math.max(trip, nextTrip);
        }
        bad.clear();
        shaky.clear();
        slips = 0;
        enderShut = false;
        chances = 0;
        clearDiary();
        enderOk = c.useEnder;
        if (c.useEnder && !homeHasEnder) {
            enderOk = false;
            ui.info("自己基地附近没找到末影箱，这次不用末影箱，每趟 " + (c.pearlFirst ? 35 : 36) + " 盒");
        }
        boolean same = logged && !fresh && !farFromHome(); // 卸完货以后停的，还是那一趟
        freshTrip();
        logged = same;
        guard.reset();
        bedBad = "";
        // 你亲自在旁边看着开始的，床现在什么样就算正常
        Game.Bed now = keep || bed == null || !g.alive() || !sourceDim.equals(g.dim()) ? null : g.bed(bed);
        if (now != null && !now.dead()) usual = now.flaw() == null ? "" : now.flaw();
        badBeds.clear();
        skipDrop.clear();
        blocked = false;
        shortage = false;
        tight = 0;
        early = false;
        if (!keep) {
            hide = 0;
            chased = 0;
            cut = 0;
            camped = 0;
        }
        keep = false;
        if (!g.alive() && !suicide) {
            fallen = true;
            if (!fresh && carried > 0) { // 停着的时候死的
                String s = "停着的时候搬运号死了，身上大约 " + carried + " 盒掉在了地上";
                if (away()) {
                    bury();
                    ui.warn(s + (c.fetch ? "，起来以后回去看看还在不在" : ""));
                } else ui.warn(s + "。五分钟没人捡就没了");
            }
        }
        to(g.alive() ? Phase.SENSE : Phase.RESPAWN);
    }

    /** @param over 整轮都结束了，不会再接着跑 */
    public void end(boolean over) {
        if (over) {
            limbo = false;
            astray = false;
        } else if (phase != Phase.OFF) limbo = dying();
        cancel();
        forget();
        g.halt();
        to(Phase.OFF);
    }

    public boolean handles(Msg m) {
        return switch (m.kind()) {
            case "PULLED", "PULLFAIL", "PEARLOK", "PEARLBAD" -> true;
            default -> false;
        };
    }

    public void got(Msg m) {
        if (phase == Phase.OFF || m.num(0, 0) != trip) return;
        switch (m.kind()) {
            case "PULLED" -> {
                pulled = true;
                pulledAt = t;
            }
            case "PULLFAIL" -> {
                if (phase == Phase.WAIT || phase == Phase.CALL) out.trouble("BOT", m.arg(1).equals("WASTED") ? Codes.text("WASTED") : "珍珠号没拉：" + Codes.text(m.arg(1)));
            }
            case "PEARLOK" -> checked = true;
            case "PEARLBAD" -> {
                if (phase == Phase.CHECK) out.trouble("MOVED", "珍珠号复核没通过：" + Codes.text(m.arg(1)));
            }
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ 主循环

    public void tick() {
        if (phase == Phase.OFF) return;
        spent[phase.ordinal()]++;
        if (grave != null && ++graveAge > ROT) grave = null; // 早就消失了
        boolean down = phase == Phase.KILL || phase == Phase.RESPAWN;
        if (!g.alive() && !down) {
            died();
            return;
        }
        if (!down) {
            if (!g.ready()) return;
            lost = atHome() || atSource() || astray ? 0 : lost + 1;
            if (lost > 100) {
                out.trouble("MOVER", "搬运号突然不在两个基地附近了，可能被踢回排队，或者被带到了别处。回到基地后再点继续");
                return;
            }
            carried = bag().boxes();
        }
        if (placed && !eye()) return;
        if (exposed() && danger()) return;
        for (int i = 0; i < 4; i++) {
            hop = false;
            t++;
            step();
            if (!hop || phase == Phase.OFF) break;
        }
    }

    private void step() {
        switch (phase) {
            case SENSE -> sense();
            case STRIP -> strip();
            case LOAD -> load();
            case FETCH -> fetch();
            case STASH -> stash();
            case BED -> bed();
            case STAY -> stay();
            case CALL -> call();
            case WAIT -> waitPull();
            case SETTLE -> settle();
            case EXIT -> exit();
            case PEARL -> pearl();
            case TAKE -> take();
            case THROW -> throwPearl();
            case UNLOAD -> unload();
            case UNSTASH -> unstash();
            case WATCH -> watch();
            case CHECK -> check();
            case AUDIT -> audit();
            case HIDE -> hide();
            case KILL -> kill();
            case RESPAWN -> respawn();
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ 对数

    /** 刚打开一个容器，服务器这时把背包整页发了过来：和上次估的对一下。返回身上真有几盒。 */
    private int tally(Game.Box box) {
        int had = Transfer.count(box, true, Kind.BOX);
        if (expect >= 0) {
            int more = had - expect;
            Runnable k = kept;
            IntConsumer b = broken;
            clearBet();
            slips = more == 0 ? Math.max(0, slips - 1) : 3;
            if (more == 0) k.run();
            else b.accept(more);
        }
        return had;
    }

    /**
     * 点过东西就先记下估的数，下次打开容器时和服务器对。
     * 等到画面安静了才收工的也一样要对：点击要是在路上丢了，服务器不会说，画面看着却是搬成了。
     */
    private void bet(Transfer x, Runnable kept, IntConsumer broken) {
        clearBet();
        if (!x.touched()) {
            kept.run();
            return;
        }
        Game.Box b = x.seen();
        bet(Transfer.count(b, true, Kind.BOX), kept, broken);
        guess = new Bag(expect, Transfer.count(b, true, Kind.EMPTY), Transfer.count(b, true, Kind.OTHER), Transfer.count(b, true, Kind.PEARL), 0, true);
    }

    /**
     * 身上有什么。点完就走的时候，画面要过一会儿才跟上，看着像没搬成。
     * 所以在下一次打开容器、和服务器对过数之前，按估的算，不用为了看清楚再开一次箱子。
     */
    private Bag bag() {
        Bag b = g.bag();
        return guess == null ? b : new Bag(guess.boxes(), guess.empty(), guess.others(), guess.pearls(), b.gear(), b.handEmpty());
    }

    private void bet(int boxes, Runnable kept, IntConsumer broken) {
        this.expect = boxes;
        this.kept = kept;
        this.broken = broken;
    }

    private void clearBet() {
        expect = -1;
        guess = null;
        kept = null;
        broken = null;
    }

    /** 中途停下来了，没机会对数：当成对不上，下次重新看。 */
    private void forget() {
        IntConsumer b = broken;
        clearBet();
        if (b != null) b.accept(0);
    }

    /** 这个箱子点了却没搬动。以后对它慢慢来，老是这样就跳过。 */
    private void shaken(Chest x, int more) {
        if (more == 0) return; // 只是没来得及对数
        shaky.add(x);
        bad.merge(x, 1, Integer::sum);
    }

    /** 不在家。珍珠点空着时，只有人在家才有办法重新放珍珠。 */
    public boolean farFromHome() {
        return !atHome();
    }

    private boolean atHome() {
        if (chamber == null || !chamber.dim.equals(g.dim())) return false;
        if (g.dist(chamber.door) <= c.homeRadius + 24) return true;
        // 选的放货箱子可能离珍珠点比较远，在它们旁边也算在家
        for (Chest x : chamber.outputs) if (x.dist(g.x(), g.y(), g.z()) <= 24) return true;
        return false;
    }

    private boolean atSource() {
        if (!sourceDim.equals(g.dim())) return false;
        for (Chest x : sources) if (x.dist(g.x(), g.y(), g.z()) <= c.sourceRange) return true;
        return false;
    }

    /** 装货途中突然到家，说明珍珠被提前触发了。 */
    private boolean yanked() {
        if (atSource() || !atHome()) return false;
        if (called == trip) { // 刚喊过停，但珍珠已经拉了：那就是到家了
            to(Phase.SETTLE);
            return true;
        }
        out.trouble("GONE", "还没装完就被拉回家了，珍珠可能被别人触发。确认没问题后点继续，会从卸货接着跑");
        return true;
    }

    private void sense() {
        if (t < 5 || unseen(here(), t)) return;
        boolean lost = stranded();
        suicide = false;
        limbo = false;
        if (away() || atHome()) fallen = false; // 已经好好站在这里了，死的那次翻篇了
        if (away()) {
            astray = false;
            go(Phase.STRIP);
        } else if (atHome()) {
            go(Phase.SETTLE);
        } else if (lost) {
            stray();
        } else {
            out.trouble("MOVER", "搬运号不在两个基地附近，请先把它带到目标基地");
        }
    }

    /** 人在目标基地这一边。两个基地离得近、都算得上的时候，看离哪边近。 */
    private boolean away() {
        return atSource() && !(atHome() && g.dist(chamber.door) < nearestSource());
    }

    private double nearestSource() {
        double d = 1e9;
        for (Chest x : sources) d = Math.min(d, x.dist(g.x(), g.y(), g.z()));
        return d;
    }

    // ------------------------------------------------------------------ 目标基地

    private void strip() {
        // 每圈都要自杀，穿在身上的会掉光，所以先脱下来，等会儿当杂物放进箱子
        if (t % 8 != 1) return;
        Bag b = g.bag();
        if (b.gear() == 0) {
            early = low() && b.empty() > 0;
            go(early ? Phase.BED : Phase.LOAD);
        } else if (t > 160) {
            ui.warn("装备脱了又穿回去了。请关掉自动穿装备（AutoArmor）、自动图腾（AutoTotem）、副手（Offhand）这类功能");
            to(Phase.LOAD);
        } else if (!g.takeOffOne()) {
            ui.warn("背包没空位，装备脱不下来，先装货再说");
            to(Phase.LOAD);
        }
    }

    /** 还可能有货：没开过、还有剩，或者拿空了但还没复查。 */
    private boolean pending(Chest x) {
        return left.getOrDefault(x, -1) != 0 || c.recheck && !sure.contains(x);
    }

    private boolean usable(Chest x) {
        return pending(x) && !skip.contains(x) && !jam.contains(x) && bad.getOrDefault(x, 0) < BAD_LIMIT;
    }

    /** 还有没搬完、又打得开的箱子。 */
    private boolean more() {
        return sources.stream().anyMatch(x -> pending(x) && bad.getOrDefault(x, 0) < BAD_LIMIT);
    }

    /** 这个箱子刚才是好的：把到现在为止的失败次数抹掉。对数要等到下次开箱，那之前又失败的几次不能抹。 */
    private Runnable fine(Chest x) {
        int n = bad.getOrDefault(x, 0);
        return () -> {
            int m = bad.getOrDefault(x, 0) - n;
            if (m > 0) bad.put(x, m);
            else bad.remove(x);
        };
    }

    private Chest nextSource() {
        Chest best = null;
        double d = 1e9;
        for (Chest x : sources) {
            if (!usable(x)) continue;
            double q = x.dist(g.x(), g.y(), g.z());
            // 开过还有货的先拿完；已经拿空、只差复查的排到最后
            int n = left.getOrDefault(x, -1);
            if (n > 0) q -= 1000;
            if (n == 0) q += 10_000;
            if (q < d) {
                d = q;
                best = x;
            }
        }
        return best;
    }

    /** 走之前用来对数的箱子。最好里面还有货，少了能当场补上。 */
    private Chest handy() {
        Chest best = null;
        double d = 1e9;
        for (Chest x : sources) {
            if (skip.contains(x) || bad.getOrDefault(x, 0) >= BAD_LIMIT) continue;
            double q = x.dist(g.x(), g.y(), g.z()) + (left.getOrDefault(x, -1) == 0 ? 1000 : 0);
            if (q < d) {
                d = q;
                best = x;
            }
        }
        return best;
    }

    /** 背包这一次要装到几盒。 */
    private int target(Bag b) {
        int cap = b.boxes() + b.empty();
        if (enderOk && !stashed && enderFree != 0) return Math.min(cap, enderFree < 0 ? 27 : enderFree);
        // 留一格：到家要先拿一颗珍珠放好
        return c.pearlFirst ? Math.max(1, cap - 1) : cap;
    }

    /** 接下来还要开的箱子，近的在前。挑站的位置时用。 */
    private List<Chest> soon() {
        return sources.stream().filter(x -> x != chest && usable(x))
            .sorted(Comparator.comparingDouble(x -> x.dist(g.x(), g.y(), g.z()))).limit(24).toList();
    }

    private void load() {
        if (yanked()) return;
        if (blocked) {
            blocked = false;
            if (g.caged() && guard.fit()) {
                // 就在床边被围住，多半是有人故意的：回去还是一样，先躲一躲
                flee(new Guard.Danger("被方块围住，走不出去", bed != null && g.dist(bed) < 5));
                return;
            }
        }
        if (open == null) {
            Bag b = bag();
            // 地上有掉出来的盒子就先去捡，过几分钟它们就没了
            if (glance-- <= 0) {
                glance = 20;
                if (scattered(b)) {
                    go(Phase.FETCH);
                    return;
                }
            }
            boolean jammed = b.boxes() == 0 && b.empty() == 0;
            if (!jammed) jam.clear();
            chest = null;
            chest = nextSource();
            // 装满了就走。不过剩下的箱子都拿空了只差再看一眼，或者都是老打不开、正在重试的话，现在就看完：
            // 这样才知道这是不是最后一趟，不用回家以后再自杀回来看
            if (!jammed && b.boxes() >= target(b) && (chest == null || left.getOrDefault(chest, -1) != 0 && !doubt.contains(chest) || enderOk && !stashed)) chest = null;
            if (chest == null) {
                if (!jam.isEmpty()) {
                    jam.clear();
                    out.trouble("MOVER", "背包里全是别的东西，一格空位都没有，箱子也满着，换不出来。先腾出几格再点继续");
                    return;
                }
                if (guess != null && slips > 0) chest = handy();
            }
            if (chest == null) {
                loaded(b);
                return;
            }
            open = g.open(chest, soon(), enderOk && !stashed ? nearestOf(g.enderChestsNear(here(), c.enderRadius)) : null);
            transfer = null;
        }
        switch (open.poll()) {
            case FAILED -> {
                failChest(chest, open.why());
                closeOpen();
            }
            case OK -> {
                Game.Box box = open.box();
                if (transfer == null) {
                    tally(box);
                    if (Transfer.count(box, false, Kind.BOX) == 0) sure.add(chest);
                    else sure.remove(chest);
                    left.put(chest, -1);
                    int want = target(bag());
                    transfer = new Transfer(box, c, !shaky.contains(chest), x -> {
                        // 身上的杂物先放回箱子，再拿潜影盒
                        int junk = Transfer.first(x, true, Kind.OTHER);
                        if (junk < 0) junk = Transfer.first(x, true, Kind.PEARL);
                        if (junk >= 0 && Transfer.first(x, false, Kind.EMPTY) >= 0) return junk;
                        if (Transfer.count(x, true, Kind.BOX) >= want || Transfer.first(x, true, Kind.EMPTY) < 0) return -1;
                        return Transfer.first(x, false, Kind.BOX);
                    });
                }
                switch (transfer.tick()) {
                    case DONE -> {
                        Chest x = chest;
                        left.put(x, Transfer.count(transfer.seen(), false, Kind.BOX));
                        if (doubt.remove(x)) chances = 0; // 又打得开了
                        if (Transfer.count(transfer.seen(), true, Kind.BOX) + Transfer.count(transfer.seen(), true, Kind.EMPTY) == 0) jam.add(x);
                        bet(transfer, fine(x), more -> {
                            left.put(x, -1);
                            sure.remove(x);
                            shaken(x, more);
                        });
                        reopen = 0;
                        closeOpen();
                        hop = true;
                    }
                    case STUCK, CLOSED -> again(chest);
                    default -> {
                    }
                }
            }
            default -> {
            }
        }
    }

    /** 末影箱、放珍珠的潜影盒打不开：给三次机会。 */
    private void failSingle(Pos p) {
        if (badSingle.merge(p, 1, Integer::sum) >= 3) skipSingle.add(p);
    }

    /** 容器意外关掉或卡住：重开几次，还不行就先跳过。 */
    private void again(Chest x) {
        closeOpen();
        if (++reopen >= 4) {
            reopen = 0;
            failChest(x, "老是打开又关掉，或者物品点不动");
        }
    }

    private void failChest(Chest x, String why) {
        skip.add(x);
        int n = bad.merge(x, 1, Integer::sum);
        if (phase == Phase.LOAD && (why.startsWith("走不过去") || why.startsWith("旁边没有能站"))) blocked = true;
        if (phase != Phase.LOAD) ui.warn("存放箱子 " + x + " 用不了：" + why);
        else if (!doubt.contains(x)) ui.warn("箱子 " + x + " 先跳过：" + why + (n >= BAD_LIMIT ? "（试了 " + n + " 次，留到最后再试）" : ""));
        else if (n >= BAD_LIMIT && chances >= 2) ui.warn("箱子 " + x + " 一直打不开：" + why + "。先不管它，收工时会再说一遍");
    }

    /** 地上还有捡得到的盒子，身上也还装得下。 */
    private boolean scattered(Bag b) {
        return c.fetch && b.boxes() < target(b) && !drops().isEmpty();
    }

    private void loaded(Bag b) {
        if (scattered(b)) {
            go(Phase.FETCH);
            return;
        }
        // 刚才没打开的：身上还装得下，或者正在给它重试，就现在再去，不用为它多跑一趟
        boolean fits = b.boxes() < Math.max(1, target(b));
        if (sources.stream().anyMatch(x -> skip.contains(x) && pending(x) && bad.getOrDefault(x, 0) < BAD_LIMIT && (fits || doubt.contains(x)))) {
            skip.clear();
            return;
        }
        if (enderOk && !stashed) {
            if (b.boxes() > 0 && enderFree != 0) {
                go(Phase.STASH);
                return;
            }
            stashed = true; // 没东西可放，或者末影箱本来就满着
            if (b.boxes() < target(b) && nextSource() != null) return;
        }
        // 剩下的全都老打不开：走之前再给它们两轮机会，还不行就算了，收工时报给你
        if (!more() && chances < 2 && sources.stream().anyMatch(this::pending)) {
            List<Chest> hard = sources.stream().filter(this::pending).toList();
            if (++chances == 1) ui.info("只剩 " + hard.size() + " 个打不开的箱子了，走之前再试几次");
            bad.keySet().removeAll(hard);
            doubt.addAll(hard);
            skip.clear();
            return;
        }
        int total = b.boxes() + Math.max(0, enderBoxes);
        last = !more() && !(c.fetch && !drops().isEmpty()); // 地上还有这趟装不下的，就得再来一趟
        if (total == 0 && enderOk && !enderLooked && (enderBoxes < 0 || c.recheck && !enderSure)) {
            // 箱子都空了，收工前再打开末影箱看一眼，免得里面还有剩
            enderLooked = true;
            go(Phase.STASH);
            return;
        }
        if (total == 0) {
            if (last) finish(moved == 0 && !bad.isEmpty() ? "选中的箱子都打不开，一盒也没搬" : "选中的箱子都空了");
            else skip.clear();
            return;
        }
        early = false;
        go(bedFine() ? Phase.CALL : Phase.BED);
    }

    private void stash() {
        if (yanked()) return;
        if (open == null) {
            single = nearestOf(g.enderChestsNear(here(), c.enderRadius));
            if (single == null) {
                ui.info("附近没有末影箱，跳过这一步");
                enderOk = false;
                stashed = true;
                to(Phase.LOAD);
                return;
            }
            chest = null;
            open = g.open(single, just(nextSource()));
            transfer = null;
        }
        switch (open.poll()) {
            case FAILED -> {
                failSingle(single);
                closeOpen();
                if (nearestOf(g.enderChestsNear(here(), c.enderRadius)) == null) {
                    ui.warn("末影箱用不了，这趟只装背包");
                    stashed = true;
                    to(Phase.LOAD);
                }
            }
            case OK -> {
                Game.Box box = open.box();
                if (transfer == null) {
                    tally(box);
                    enderSeen(box);
                    transfer = new Transfer(box, c, !enderShaky, x ->
                        Transfer.first(x, false, Kind.EMPTY) < 0 ? -1 : Transfer.first(x, true, Kind.BOX));
                }
                switch (transfer.tick()) {
                    case DONE -> {
                        enderDone();
                        stashed = true;
                        reopen = 0;
                        closeOpen();
                        go(Phase.LOAD);
                    }
                    case STUCK, CLOSED -> {
                        closeOpen();
                        if (++reopen >= 4) {
                            reopen = 0;
                            stashed = true;
                            enderBoxes = -1;
                            ui.warn("末影箱老是点不动，这趟先不放了");
                            to(Phase.LOAD);
                        }
                    }
                    default -> {
                    }
                }
            }
            default -> {
            }
        }
    }

    /** 刚打开末影箱：旧的数目先作废，全部点完确认了再记新的。中途被打断就保持“不知道”，下次会重新看。 */
    private void enderSeen(Game.Box box) {
        enderSeenEmpty = Transfer.count(box, false, Kind.BOX) == 0;
        enderSure = false;
        enderBoxes = -1;
        enderFree = -1;
    }

    private void enderDone() {
        Game.Box box = transfer.seen();
        enderBoxes = Transfer.count(box, false, Kind.BOX);
        enderFree = Transfer.count(box, false, Kind.EMPTY);
        enderSure = enderSeenEmpty && enderBoxes == 0;
        enderEmptied = enderBoxes == 0;
        bet(transfer, () -> enderShaky = false, more -> {
            // 身上多出几盒，末影箱里就少几盒，反过来也一样。算不出来就当不知道，下次重新看
            int e = more == 0 ? -1 : enderBoxes - more;
            enderBoxes = e > 0 ? e : -1;
            enderFree = -1;
            enderSure = false;
            enderEmptied = false;
            enderShaky |= more != 0;
        });
    }

    private void call() {
        if (yanked()) return;
        if (t < 3 || !g.still()) {
            if (t > 200) out.trouble("MOVER", "搬运号一直停不稳，先看看它是不是被什么推着走");
            return;
        }
        Bag b = bag();
        int total = b.boxes() + Math.max(0, enderBoxes);
        // 顺顺当当装满了一趟：之前碰到的事都翻篇了
        chased = 0;
        cut = 0;
        camped = 0;
        fled = false;
        squareUp();
        pulled = false;
        called = trip;
        sent = talk.send("PULL", trip, total, round());
        ui.info("第 " + round() + " 趟装好了：背包 " + b.boxes() + " 盒，末影箱 " + Math.max(0, enderBoxes) + " 盒" + (last ? "（最后一趟）" : "") + "，叫珍珠号拉珍珠");
        to(Phase.WAIT);
    }

    private void waitPull() {
        if (atHome() && !atSource() || atHome() && g.dist(chamber.door) < 8) {
            to(Phase.SETTLE);
            return;
        }
        guard.look(); // 已经在走了，只记着是怎么受的伤
        if (!pulled && !astray && guard.frail()) {
            // 等的时候又挨了打，血不够了：现在拉回去，人一到家就死，珍珠白用掉。喊停，缓过来再走
            talk.send("HOLD", trip);
            if (fled && scared) { // 等下再走的话会再数一次
                chased--;
                hide = 0;
            } else if (fled) cut--;
            fled = false;
            to(Phase.LOAD);
            return;
        }
        idle();
        if (pulled) {
            if (t - pulledAt > 300) out.trouble("MOVER", "珍珠号说已经拉了，但我没被传送。可能那颗珍珠不是这个号的");
        } else if (talk.fate(sent) == Link.Fate.LOST) {
            gone("LOST", "联系不上珍珠号，它一直没回应");
        } else if (t > 20 * 180) {
            gone("LOST", "等了三分钟珍珠号还没拉");
        }
    }

    /** 珍珠号那边没反应。它要是已经不在服务器上了，就是掉线，回来以后能自己接着跑。 */
    private void gone(String code, String text) {
        out.trouble(g.mate() ? code : "LEFT", g.mate() ? text : "珍珠号不在服务器上了");
    }

    // ------------------------------------------------------------------ 自己基地

    private void settle() {
        if (t == 1) {
            skip.clear();
            skipSingle.clear();
            badSingle.clear();
            enderEmptied = false;
            audited = false;
            placed = false;
            later = false;
            astray = false;
            talk.send("ARRIVED", trip);
        }
        if (t >= c.settle && !unseen(chamber.door, t)) go(Phase.EXIT);
    }

    private void exit() {
        if (job == null) {
            if (!g.inChamber(chamber)) {
                next();
                return;
            }
            job = g.leaveChamber(chamber);
        }
        switch (job.poll()) {
            case OK -> next();
            case FAILED -> out.trouble("MOVER", "从水柱里出不来：" + job.why());
            default -> {
            }
        }
    }

    /** 身上还有要放进箱子的东西。 */
    private boolean goods(Bag b) {
        return b.boxes() > 0 || b.others() > 0 || dumpPearls && b.pearls() > 0;
    }

    /** 末影箱还要不要开。 */
    private boolean needEnder() {
        if (!c.useEnder) return false;
        if (!enderEmptied && enderBoxes != 0) return true;
        // 最后一趟：清空后的末影箱再开一次，确认真的一盒不剩
        return last && c.recheck && enderFree >= 0 && !enderSure && !enderGone;
    }

    /** 在家里，接下来该做哪一件。每做完一件就回到这里。 */
    private void next() {
        choose();
        Bag b = bag();
        boolean goods = goods(b), ender = needEnder();
        hop = true;
        if (!placed && !later && c.pearlFirst && (b.empty() > 0 || b.pearls() > 0 && !dumpPearls)) {
            bare = !goods;
            to(Phase.PEARL);
        } else if (goods) {
            to(Phase.UNLOAD);
        } else if (ender) {
            to(Phase.UNSTASH);
        } else if (!placed) {
            bare = true;
            to(Phase.PEARL);
        } else {
            if (moved > counted) {
                counted = moved;
                if (!logged) trips++; // 记过以后又回来补放一两盒的，还是同一趟
                logged = true;
            }
            roomy();
            to(Phase.WATCH);
        }
    }

    /** 去开末影箱的时候，只看紧接着要开的那一个箱子。 */
    private static List<Chest> just(Chest x) {
        return x == null ? List.of() : List.of(x);
    }

    /** 接下来可能要放货的箱子，近的在前。挑站的位置时用。 */
    private List<Chest> spare() {
        return room.entrySet().stream().filter(e -> e.getValue() != 0 && e.getKey() != chest && !skip.contains(e.getKey())).map(Map.Entry::getKey)
            .sorted(Comparator.comparingDouble(x -> x.dist(g.x(), g.y(), g.z()))).limit(12).toList();
    }

    private Chest nextRoom() {
        Chest best = null;
        double d = 1e9;
        for (var e : room.entrySet()) {
            if (e.getValue() == 0 || skip.contains(e.getKey()) || bad.getOrDefault(e.getKey(), 0) >= BAD_LIMIT) continue;
            double q = e.getKey().dist(g.x(), g.y(), g.z());
            // 放了一半的箱子优先放满
            if (e.getValue() > 0) q -= 1000;
            if (q < d) {
                d = q;
                best = e.getKey();
            }
        }
        return best;
    }

    /** 没地方放了，说清楚是哪一种情况、该怎么办。 */
    private String noRoom(int shut, int boxes) {
        boolean mine = chosen.isEmpty();
        String who = mine ? "自己基地的大箱子" : "珍珠号选的 " + room.size() + " 个放货箱子", rest = "，身上还有 " + boxes + " 盒。";
        if (room.isEmpty()) return mine ? "自己基地附近没找到大箱子" : "珍珠号选的放货箱子都不能用，重新选一下再点继续";
        if (shut == room.size()) return (mine ? "自己基地的 " + shut + " 个大箱子" : who) + "都打不开" + rest + "看看箱子上面是不是压着方块、旁边有没有地方站";
        return who + "都满了" + (shut > 0 ? "，另外 " + shut + " 个打不开" : "") + rest + (mine ? "加了新箱子后点继续" : "在珍珠号上多选几个，再点继续");
    }

    private void unload() {
        // 正走过去的时候你改选了，那个箱子不要了：不去了，重新挑
        if (open != null && transfer == null && !chamber.outputs.isEmpty() && !chamber.outputs.contains(chest)) closeOpen();
        if (open == null) {
            Bag b = bag();
            if (!goods(b)) {
                next();
                return;
            }
            choose();
            chest = nextRoom();
            if (chest == null) {
                if (!rescanned) {
                    rescanned = true;
                    // 记着放满了的也再看一次，说不定你已经清空了
                    room.replaceAll((x, n) -> n == 0 ? -1 : n);
                    if (!chosen.isEmpty()) return;
                    Map<Chest, Integer> old = new LinkedHashMap<>(room);
                    room.clear();
                    for (Chest x : g.doubleChestsNear(chamber.door, c.homeRadius)) if (!sources.contains(x)) room.put(x, old.getOrDefault(x, -1));
                    homes = homeChests();
                    out.homeChests(homes);
                    ui.info("记下自己基地的大箱子 " + room.size() + " 个，以后不用再找");
                    return;
                }
                // 只是刚才没打开的，再给它们机会
                if (room.keySet().stream().anyMatch(x -> skip.contains(x) && bad.getOrDefault(x, 0) < BAD_LIMIT)) {
                    skip.clear();
                    return;
                }
                // 老打不开的也再试一轮。停下来等人看，比多试几下慢得多
                int shut = (int) room.entrySet().stream().filter(e -> e.getValue() != 0 && bad.getOrDefault(e.getKey(), 0) >= BAD_LIMIT).count();
                if (shut > 0 && !second) {
                    second = true;
                    bad.keySet().removeAll(room.keySet());
                    skip.clear();
                    return;
                }
                out.trouble("MOVER", noRoom(shut, b.boxes()));
                return;
            }
            open = g.open(chest, spare(), needEnder() ? nearestOf(g.enderChestsNear(chamber.door, c.enderRadius)) : null);
            transfer = null;
        }
        switch (open.poll()) {
            case FAILED -> {
                failChest(chest, open.why());
                closeOpen();
            }
            case OK -> {
                Game.Box box = open.box();
                if (transfer == null) {
                    startBoxes = tally(box);
                    room.put(chest, -1);
                    looked++;
                    int free = Transfer.count(box, false, Kind.EMPTY);
                    if (free == 0) useless++;
                    if (met.add(chest)) metFree += free;
                    audited = false;
                    transfer = new Transfer(box, c, !shaky.contains(chest), x -> {
                        if (Transfer.first(x, false, Kind.EMPTY) < 0) return -1;
                        int s = Transfer.first(x, true, Kind.BOX);
                        if (s < 0) s = Transfer.first(x, true, Kind.OTHER);
                        if (s < 0 && dumpPearls) s = Transfer.first(x, true, Kind.PEARL);
                        return s;
                    });
                }
                switch (transfer.tick()) {
                    case DONE -> {
                        Chest x = chest;
                        moved += Math.max(0, startBoxes - Transfer.count(transfer.seen(), true, Kind.BOX));
                        room.put(x, Transfer.count(transfer.seen(), false, Kind.EMPTY));
                        bet(transfer, fine(x), more -> {
                            room.put(x, -1);
                            moved = Math.max(counted, moved - Math.max(0, more));
                            shaken(x, more);
                        });
                        reopen = 0;
                        // 一格都没点的话，刚才服务器发来的背包就是最新的
                        audited = !transfer.touched() && Transfer.count(box, true, Kind.BOX) == 0;
                        closeOpen();
                        next();
                    }
                    case STUCK, CLOSED -> {
                        audited = false;
                        // 放到一半断了：放进去几盒，下次打开时看背包少了多少就知道
                        bet(startBoxes, () -> { }, more -> moved += Math.max(0, -more));
                        again(chest);
                    }
                    default -> {
                    }
                }
            }
            default -> {
            }
        }
    }

    private void unstash() {
        if (open == null) {
            single = nearestOf(g.enderChestsNear(chamber.door, c.enderRadius));
            if (single == null) {
                if (enderBoxes != 0 && !secondEnder && enderShut) {
                    // 可能只是刚才卡了一下没打开，停下来之前再试一轮
                    secondEnder = true;
                    skipSingle.clear();
                    badSingle.clear();
                    return;
                }
                if (enderBoxes > 0) {
                    out.trouble("MOVER", "末影箱里还有 " + enderBoxes + " 盒，但自己基地找不到能用的末影箱。放一个末影箱后点继续");
                    return;
                }
                enderOk = false;
                enderEmptied = true;
                enderGone = true;
                next();
                return;
            }
            chest = null;
            open = g.open(single, just(nextRoom()));
            transfer = null;
        }
        switch (open.poll()) {
            case FAILED -> {
                ui.warn("末影箱 " + single + " 打不开：" + open.why());
                enderShut = true;
                failSingle(single);
                closeOpen();
            }
            case OK -> {
                Game.Box box = open.box();
                if (transfer == null) {
                    tally(box);
                    enderShut = false;
                    enderSeen(box);
                    transfer = new Transfer(box, c, !enderShaky, x ->
                        Transfer.first(x, true, Kind.EMPTY) < 0 ? -1 : Transfer.first(x, false, Kind.BOX));
                }
                switch (transfer.tick()) {
                    case DONE -> {
                        // 一格都没点的话，刚才服务器发来的背包就是最新的，正好当成核对过了
                        audited = !transfer.touched() && Transfer.count(box, true, Kind.BOX) == 0;
                        enderDone();
                        reopen = 0;
                        closeOpen();
                        next();
                    }
                    case STUCK, CLOSED -> {
                        audited = false;
                        closeOpen();
                        if (++reopen >= 4) {
                            reopen = 0;
                            skipSingle.add(single);
                        }
                    }
                    default -> {
                    }
                }
            }
            default -> {
            }
        }
    }

    /** 走到珍珠点旁边。已经够近返回 true。 */
    private boolean close(double range) {
        if (job == null) {
            if (g.dist(chamber.door) <= range) return true;
            job = g.approach(chamber, range - 3);
        }
        switch (job.poll()) {
            case OK -> {
                job = null;
                t = 0;
            }
            case FAILED -> out.trouble("MOVER", job.why());
            default -> {
            }
        }
        return false;
    }

    private void pearl() {
        if (!close(12)) return;
        Chamber.View v = g.look(chamber);
        if (!v.loaded()) {
            if (t > 200) out.trouble("MOVER", "看不到珍珠点，区块没加载出来");
            return;
        }
        if (!v.doorOk()) {
            out.trouble("MOVER", "珍珠点的活板门不见了");
            return;
        }
        if (v.pearls() > 0) {
            // 多看几次，确认主人是谁
            if (t < 20) return;
            if (v.mine() == v.pearls() || thrownTrip == trip && v.pearls() == 1) inPlace();
            else out.trouble("MANY", "机关里有一颗不是我的珍珠，没敢再放。请先处理掉它");
            return;
        }
        if (v.doorOpen() != chamber.armedOpen || !v.lidsOpen()) {
            if (t > 400) gone("MOVER", v.lidsOpen() ? "活板门一直没恢复到待命状态，放不了珍珠" : "盖子一直没掀开，放不了珍珠");
            return;
        }
        if (t < 5) return;
        go(g.bag().pearls() > 0 ? Phase.THROW : Phase.TAKE);
    }

    /** 珍珠在水柱里了。从现在起每刻都看着它，同时去做下一件事。 */
    private void inPlace() {
        placed = true;
        pearlId = "";
        steady = 0;
        gone = 0;
        next();
    }

    /** 我的珍珠是不是好好待在机关里。亲手扔的只要在就算；不是亲手扔的要看主人是不是我。中途换成了别的一颗不算。 */
    private boolean pearlIn(Chamber.View v) {
        if (!v.loaded() || !v.doorOk() || v.doorOpen() != chamber.armedOpen || (thrownTrip == trip ? v.pearls() : v.mine()) < 1) return false;
        String id = g.pearlId(chamber);
        return pearlId.isEmpty() || id.isEmpty() || id.equals(pearlId);
    }

    /** 珍珠放好以后，不管在做什么，每刻都看它一眼。出问题了会停下来，返回 false。 */
    private boolean eye() {
        if (dying() || phase == Phase.PEARL || phase == Phase.TAKE || phase == Phase.THROW) return true;
        Chamber.View v = g.look(chamber);
        if (!v.loaded()) return true; // 走远了看不见。珍珠号一直守在旁边，它会盯着
        if (mixed(v)) return false;
        if (pearlIn(v)) {
            if (pearlId.isEmpty()) pearlId = g.pearlId(chamber);
            steady += g.pace();
            gone = 0;
            return true;
        }
        gone += steady > 0 ? 3 : 1;
        steady = Math.max(0, steady - 1);
        if (gone <= GONE) return true;
        out.trouble("MOVED", "珍珠没有留在水柱里（可能碰到边沿触发了）。没有自杀，请重新放好珍珠或直接点继续让我重放");
        return false;
    }

    private void take() {
        if (open == null) {
            Bag b = g.bag();
            if (!bare && !later && b.empty() == 0 && b.pearls() == 0) {
                // 路上捡到了地上的东西，留给珍珠的那一格被占了
                later = true;
                ui.info("背包没有空格拿珍珠了，这一趟先卸货，再放珍珠");
                next();
                return;
            }
            if (pearlBox != null && !skipSingle.contains(pearlBox)) single = pearlBox;
            else single = nearestOf(g.shulkersNear(chamber.door, c.pearlBoxRadius));
            if (single == null) {
                if (!bare && !later) {
                    // 珍珠用完了，但身上还有货：先把货放好，最后再来看一次有没有补上
                    later = true;
                    skipSingle.clear();
                    badSingle.clear();
                    ui.warn("附近放在地上的潜影盒里都没有末影珍珠，先把货卸完，再来看一次");
                    next();
                    return;
                }
                out.trouble("MOVER", "珍珠点附近 " + c.pearlBoxRadius + " 格内，放在地上的潜影盒里都没有末影珍珠" + (badSingle.values().stream().anyMatch(n -> n >= 3) ? "，有的打不开" : "") + "。补货后点继续");
                return;
            }
            open = g.open(single);
            take = null;
        }
        switch (open.poll()) {
            case FAILED -> {
                failSingle(single);
                closeOpen();
            }
            case OK -> {
                Game.Box box = open.box();
                if (take == null) {
                    int had = tally(box);
                    // 刚打开时背包内容是服务器整页发来的，趁机核对：该放的真的都放完了吗
                    if (had > 0 && bare) {
                        closeOpen();
                        backToUnload("服务器说身上还有潜影盒没放进去，回去再放");
                        return;
                    }
                    audited = had == 0;
                    take = new TakeOne(box, c);
                }
                switch (take.tick()) {
                    case DONE -> {
                        pearlBox = single;
                        stocked(take.left());
                        reopen = 0;
                        closeOpen();
                        go(Phase.THROW);
                    }
                    case NONE -> {
                        if (single.equals(pearlBox)) pearlBox = null;
                        skipSingle.add(single);
                        closeOpen();
                        hop = true;
                    }
                    case STUCK, CLOSED -> {
                        closeOpen();
                        if (++reopen >= 4) {
                            reopen = 0;
                            skipSingle.add(single);
                        }
                    }
                    default -> {
                    }
                }
            }
            default -> {
            }
        }
    }

    private void backToUnload(String why) {
        if (++loops > 5) {
            out.trouble("MOVER", "身上的东西反复放不进箱子，请手动看一下");
            return;
        }
        ui.warn(why);
        to(Phase.UNLOAD);
    }

    private void throwPearl() {
        if (job == null) job = g.throwPearl(chamber);
        switch (job.poll()) {
            case OK -> {
                thrownTrip = trip;
                inPlace();
            }
            case FAILED -> out.trouble("MOVER", "珍珠没放成，已停下：" + job.why());
            default -> {
            }
        }
    }

    /** 机关里混进了第二颗珍珠。这时自杀的话，下一趟珍珠号不敢拉，人就回不来了，所以先停下。 */
    private boolean mixed(Chamber.View v) {
        if (!c.strict || v.pearls() < 2) return false;
        out.trouble("MANY", "机关里多出了一颗别的珍珠，分不清是谁的。没有自杀，请先清到只剩我的那颗再继续");
        return true;
    }

    /** 货都放好了。珍珠还没盯够时间的话，在这里接着盯。 */
    private void watch() {
        if (!close(SIGHT) || steady < c.watch) return;
        checked = null;
        sent = talk.send("CHECK", trip);
        to(Phase.CHECK);
    }

    private void check() {
        if (Boolean.TRUE.equals(checked)) {
            // 走的时候以为搬完了，到家对数才发现有箱子没拿干净：那就再去一趟
            if (last && more()) last = false;
            go(Phase.AUDIT);
        } else if (talk.fate(sent) == Link.Fate.LOST || t > 20 * 180) {
            gone("LOST", "珍珠已放好，但联系不上珍珠号复核，先不自杀");
        }
    }

    /**
     * 自杀前的最后一关：身上、副手、鼠标上都不能有东西，而且要以服务器的数据为准。
     * 最后一趟留在家的话不自杀，但也看一眼，免得有一盒没放进去却说全搬完了。
     */
    private void audit() {
        boolean stay = last && c.stayAtEnd;
        if (open != null) {
            switch (open.poll()) {
                case OK -> {
                    if (tally(open.box()) == 0) audited = true;
                    closeOpen();
                }
                case FAILED -> {
                    if (single != null) skipSingle.add(single);
                    else skip.add(chest);
                    closeOpen();
                }
                default -> {
                }
            }
            if (open != null) return;
        }
        Bag b = bag(); // 开过箱子核对以后，这就是服务器那边真的样子
        if (b.boxes() > 0 || b.others() > 0) {
            backToUnload((stay ? "收工前" : "自杀前") + "发现身上还有东西，回去放好");
            return;
        }
        if (stay && (audited || !lookup())) {
            finish("最后一趟也卸完了，珍珠已经放好，搬运号留在自己基地");
            return;
        }
        if (stay) return;
        if (b.pearls() > 0 && !dumpPearls) {
            dumpPearls = true;
            backToUnload("把多出来的末影珍珠放回箱子");
            return;
        }
        if (b.gear() > 0) {
            if (t % 8 == 1 && !g.takeOffOne() || t > 300)
                out.trouble("MOVER", "身上还穿着装备或副手有东西，脱不下来。请关掉自动穿装备（AutoArmor）、自动图腾（AutoTotem）、副手（Offhand）这类功能");
            return;
        }
        if (!b.handEmpty()) {
            if (t > 100) out.trouble("MOVER", "鼠标上还拿着东西");
            return;
        }
        if (!audited) {
            if (!lookup()) out.trouble("MOVER", "附近没有能打开的箱子来核对背包，先不自杀");
            return;
        }
        if (!close(SIGHT)) return;
        Chamber.View v = g.look(chamber);
        if (mixed(v)) return;
        // 最后一眼：就是刚才一直盯着的那一颗，还好好待着
        if (!pearlIn(v)) {
            if (t > 60) out.trouble("MOVED", "自杀前珍珠不见了，没有自杀");
            return;
        }
        if (held()) return;
        kills = 0;
        killWait = 0;
        talk.send("LEAVING", trip);
        go(Phase.KILL);
    }

    /** 去打开最近的一个容器：随便哪个，服务器都会把背包整页发来。附近没有能开的返回 false。 */
    private boolean lookup() {
        chest = null;
        for (Chest x : room.keySet()) if (!skip.contains(x) && (chest == null || x.dist(g.x(), g.y(), g.z()) < chest.dist(g.x(), g.y(), g.z()))) chest = x;
        List<Pos> singles = new ArrayList<>(g.enderChestsNear(chamber.door, c.enderRadius));
        singles.addAll(g.shulkersNear(chamber.door, c.pearlBoxRadius));
        single = nearestOf(singles);
        if (chest == null && single == null) return false;
        if (single != null && chest != null && chest.dist(g.x(), g.y(), g.z()) <= g.dist(single)) single = null;
        open = single != null ? g.open(single) : g.open(chest);
        open.poll();
        return true;
    }

    private void kill() {
        if (!g.alive()) {
            to(Phase.RESPAWN);
            return;
        }
        if (kills > 0 && g.ready() && away()) {
            // 自动重生太快，没看到死亡画面就已经回来了
            to(Phase.RESPAWN);
            return;
        }
        if (killWait-- > 0) return;
        Bag b = g.bag();
        if (b.boxes() > 0) {
            backToUnload("自杀前背包里又出现了潜影盒，先放好");
            return;
        }
        if (kills >= 6) {
            out.trouble("MOVER", "/kill 发了 6 次都没反应");
            return;
        }
        // 一般发 /kill 就行。重复的指令有的服会当成刷屏拦掉，所以第三、第五次换成带随机尾巴的；
        // 但带尾巴的服务器不一定认，不能每次都带
        suicide = true;
        g.command(kills == 2 || kills == 4 ? "kill " + Integer.toString(rnd.nextInt(1_000_000) + 46_656, 36) : "kill");
        kills++;
        killWait = 100 + kills * 40;
    }

    private void respawn() {
        if (racing) {
            // 死的那一刻珍珠号正好在拉。要是起来以后才拉到，人就已经到家了；它说拉好了、等两秒还在这边，那颗就是白用掉了
            if (g.alive() && g.ready() && atHome() && !away()) {
                fallen = false;
                racing = false;
                to(Phase.SETTLE);
                return;
            }
            if (pulled && t - pulledAt > 40) {
                out.trouble("WASTED", Codes.text("WASTED"));
                return;
            }
        }
        if (verdict != null) {
            if (t > 40 || !racing) out.trouble("MOVER", verdict);
            return;
        }
        if (!g.alive()) {
            if (aliveFor > 0) {
                // 刚起来就又死了：床边有岩浆这类东西
                guard.look();
                slain();
                return;
            }
            if (t % 10 == 1) g.respawn();
            if (t > 1200) out.trouble("MOVER", "一直没能复活");
            return;
        }
        if (!g.ready()) return;
        suicide = false;
        if (++aliveFor == 1) guard.reset();
        // 记下是在哪张床上起来的，以后走之前都看它一眼
        if (atSource()) {
            List<Game.Bed> l = g.beds(here(), 3);
            if (!l.isEmpty() && !l.get(0).at().equals(bed)) {
                bed = l.get(0).at();
                usual = null;
                out.bed(bed);
            }
        }
        // 刚复活的几秒里服务器不让人受伤，这时发现不对劲，拉走正好来得及
        Guard.Danger d = guard.look();
        if (d != null && atSource() && guard.fit()) {
            back();
            flee(d);
            return;
        }
        if (aliveFor < c.settle || unseen(here(), aliveFor) || racing && pulled) return;
        if (!atSource()) {
            if (atHome()) out.trouble("MOVER", "复活在了自己基地。请让搬运号在目标基地睡一次床（或用重生锚）再继续");
            else stray();
            return;
        }
        boolean died = fallen;
        back();
        Game.Bed b = usual != null || bed == null ? null : g.bed(bed);
        if (b != null) usual = b.flaw() == null ? "" : b.flaw(); // 平平安安起来了，那它本来就是这样
        if (!died) {
            ui.info("回到目标基地。已搬 " + moved + " 盒，跑了 " + trips + " 趟");
            diary();
            if (last) {
                finish("全部搬完，搬运号已回到目标基地");
                return;
            }
        }
        last = false;
        go(grave != null && c.fetch ? Phase.FETCH : Phase.STRIP);
    }

    /** 告诉珍珠号我回到目标基地了，新的一趟从这里算起。 */
    private void back() {
        talk.send("BACK", trip, fallen ? 1 : 0);
        fallen = false;
        noGlow = false;
        bedBad = "";
        clearBet();
        trip++;
        freshTrip();
    }

    // ------------------------------------------------------------------ 突发情况

    /** 床在走的时候还好好的，自杀以后却复活到了别处（多半是出生点）。那里待不住，先拉回家，再停下来说。 */
    private void stray() {
        back();
        astray = true;
        bedBad = "复活到了别的地方，目标基地的床没了，或者被挡住了";
        ui.alarm("搬运号" + bedBad + "。先叫珍珠号拉回家");
        pulled = false;
        fled = false;
        called = trip;
        sent = talk.send("PULL", trip, 0, round());
        to(Phase.WAIT);
    }

    /** 人在目标基地，正在干活：这时要看着周围。 */
    private boolean exposed() {
        return switch (phase) {
            case SENSE -> away();
            case STRIP, LOAD, FETCH, STASH, BED, STAY, CALL -> true;
            default -> false;
        };
    }

    /** 有危险就马上回家，返回 true。 */
    private boolean danger() {
        Guard.Danger d = guard.look();
        if (d == null || yanked()) return d != null;
        if (!guard.fit()) return false; // 现在拉，多半撑不到家。先接着干，缓过来再走
        flee(d);
        return true;
    }


    /** 不管手上在做什么，马上叫珍珠号拉回家。 */
    private void flee(Guard.Danger d) {
        cancel();
        forget();
        last = false;
        // 顺便瞄一眼床：没了的话，回家以后就不能自杀了
        Game.Bed b = c.bed && bed != null ? g.bed(bed) : null;
        if (b != null) bedBad = !d.people() && b.flaw() != null && g.dist(bed) < 5 ? b.flaw() : flaw(b);
        fear = d.why();
        if (d.people()) {
            hide = minutes(++chased) * 1200;
            ui.phone("先回家了", d.why() + (chased >= c.tries ? "。连着 " + chased + " 次了，回家以后先停下来等你" : "。回家躲 " + minutes(chased) + " 分钟再去"));
        } else {
            cut++;
        }
        ui.alarm(d.why() + "，马上回家");
        fled = true;
        scared = d.people();
        pulled = false;
        called = trip;
        sent = talk.send("PULL", trip, bag().boxes() + Math.max(0, enderBoxes), round());
        to(Phase.WAIT);
    }

    /** 第几次躲就躲多久：一次比一次久，最多两小时。 */
    private int minutes(int times) {
        return Math.min(120, c.hide << Math.min(3, times - 1));
    }

    /** 货卸好了、珍珠也放好了，但现在还不该回去：床没法用、老被人打、要再躲一会。返回 true 就是先不自杀。 */
    private boolean held() {
        if (!bedBad.isEmpty()) {
            out.trouble("MOVER", bedBad + "，现在自杀回不到目标基地。货已经放好，人在自己基地。要你带搬运号回去重新睡一次床。确定床是好的就直接点继续");
            return true;
        }
        if (chased >= c.tries) {
            out.trouble("MOVER", "连着 " + chased + " 次去目标基地都被人打（" + fear + "），先不去了。货已经放好，人在自己基地。想回去就点继续");
            return true;
        }
        if (cut >= CUT) {
            out.trouble("MOVER", "连着 " + cut + " 趟都是半路就得回家（" + fear + "），先停下来。货已经放好，人在自己基地。看看那边怎么了，再点继续");
            return true;
        }
        if (hide <= 0) return false;
        ui.info("先在家躲 " + left(hide) + "，再回去看看。不想等就在面板上点「现在就回去」");
        go(Phase.HIDE);
        return true;
    }

    /** 躲在家里。珍珠每刻都还在盯着。 */
    private void hide() {
        idle();
        if (--hide > 0) return;
        // 躲够了。等了这么久，走之前从头再核对一遍
        hide = 0;
        audited = false;
        loops = 0;
        go(Phase.AUDIT);
    }

    /** 意外死了。 */
    private void died() {
        // 已经叫过珍珠号的话马上喊停：人死着的时候拉，珍珠白用掉，人还是在那边复活
        if (called == trip) talk.send("HOLD", trip);
        guard.look();
        boolean armed = placed; // 新珍珠已经在机关里了
        cancel();
        forget();
        String how = guard.wound().isEmpty() ? "" : "（" + guard.wound() + "）", what = carried > 0 ? "，" + carried + " 盒掉在了地上" : "";
        if (!away()) {
            fallen = true;
            out.trouble("MOVER", atHome() ? "搬运号死在了自己基地" + how + what + "。" + (carried > 0 ? "掉在地上的五分钟没人捡就没了，先让珍珠号过去捡起来。" : "")
                + (armed ? "新珍珠已经放好了，点继续会接着搬" : "机关里还没有新珍珠：它复活以后会在目标基地，得你自己把它带回来")
                : "搬运号死在了两个基地以外的地方" + how + "。珍珠还在的话，复活以后可以让珍珠号拉回家");
            return;
        }
        bury();
        racing = called == trip;
        String why = "搬运号死了" + how + what;
        if (++camped > c.tries) {
            giveUp(why + "。连着 " + camped + " 次了，先停在死亡画面里。看看那边怎么了，再点继续");
        } else {
            ui.alarm(why + "，马上起来" + (spilled > 0 && c.fetch ? "回去捡" : "接着搬"));
            ui.phone("搬运号死了", why + "。会自己复活" + (spilled > 0 && c.fetch ? "，回去捡" : ""));
            to(Phase.RESPAWN);
        }
    }

    /** 死在目标基地：记下在哪、身上有几盒，起来以后回去捡。 */
    private void bury() {
        for (Chest x : sources) left.put(x, left.getOrDefault(x, -1) == 0 ? 0 : -1);
        fallen = true;
        last = false; // 本来以为是最后一趟，货又掉在那边了
        grave = here();
        graveAge = 0;
        spilled = carried;
        saved = 0;
        strolled = false;
        skipDrop.clear();
    }

    /** 刚复活又死了。身上什么都没有，不亏，再起来就是；老是这样就停下来。 */
    private void slain() {
        String why = "一复活就死了" + (guard.wound().isEmpty() ? "" : "（" + guard.wound() + "）");
        if (++camped > c.tries) giveUp(why + "，连着 " + camped + " 次了。先停在死亡画面里，看看床边怎么了，再点继续");
        else {
            ui.warn(why + "，再起来试试");
            to(Phase.RESPAWN);
        }
    }

    /** 不再试了，停在死亡画面里。珍珠号要是正拉到一半，先等它说一声拉掉了没有：拉掉了的话要告诉你的就不是这句了。 */
    private void giveUp(String why) {
        to(Phase.RESPAWN);
        verdict = why;
    }

    /** 看得见、还没试过的那些掉在地上的盒子，近的在前。太远的只认死的地方、和选中的箱子旁边的，免得被人用盒子引走。 */
    private List<Game.Drop> drops() {
        return g.dropped(here(), 64).stream().filter(d -> !skipDrop.contains(d.id()) && ours(d.at()))
            .sorted(Comparator.comparingDouble(d -> g.dist(d.at()))).toList();
    }

    private boolean ours(Pos p) {
        return g.dist(p) <= 16 || grave != null && grave.dist(p) <= 12 || sources.stream().anyMatch(x -> x.dist(p.x() + 0.5, p.y(), p.z() + 0.5) <= 12);
    }

    private void fetch() {
        if (yanked()) return;
        if (t == 1) {
            forget(); // 捡东西会让背包变样，之前估的数不作数了
            before = g.bag().boxes();
        }
        if (job != null) {
            switch (job.poll()) {
                case OK -> job = null;
                case FAILED -> {
                    skipDrop.add(drop);
                    job = null;
                }
                default -> {
                    return;
                }
            }
        }
        Bag b = g.bag();
        List<Game.Drop> l = drops();
        if (!l.isEmpty() && b.boxes() < target(b)) {
            drop = l.get(0).id();
            job = g.fetch(drop);
            if (job != null) return;
            skipDrop.add(drop);
        } else if (l.isEmpty() && grave != null && !strolled && g.dist(grave) > 10) {
            // 死的地方离床远，还看不见地上的东西：先走近一点
            strolled = true;
            drop = -1;
            job = g.near(grave, 5);
            if (job != null) return;
        }
        int got = Math.max(0, b.boxes() - before);
        if (spilled > 0) saved += got;
        else if (got > 0) ui.info("从地上捡了 " + got + " 盒");
        if (l.isEmpty()) {
            grave = null;
            squareUp();
        }
        go(Phase.STRIP);
    }

    /** 死的时候掉在地上的那些，捡完了，或者装满了要走了：说一声捡回来多少。 */
    private void squareUp() {
        if (spilled > 0) {
            // 掉了几盒是按画面数的，最后点的一两下服务器可能还没认，那几盒其实还在箱子里
            String s = "死的时候身上大约有 " + spilled + " 盒，捡回来 " + Math.min(saved, spilled) + " 盒";
            if (saved < spilled - 2) ui.warn(s + (grave == null ? "" : "，剩下的下一趟再去看看"));
            else ui.info(s);
        }
        spilled = 0;
        saved = 0;
    }

    // ------------------------------------------------------------------ 床

    /** 重生锚只剩一格电了。用一次少一格。 */
    private boolean low() {
        if (!c.bed || bed == null) return false;
        Game.Bed b = g.bed(bed);
        return b != null && b.anchor() && b.charge() < 2;
    }

    /** 这张床现在为什么不能用。能用，或者一直就是这样、也没出过事，就是空的。 */
    private String flaw(Game.Bed b) {
        if (b.flaw() == null) return "";
        return b.dead() || usual != null && !b.flaw().equals(usual) ? b.flaw() : "";
    }

    /** 走之前看一眼复活的那张床。还不知道是哪张、或者看不见它，就当是好的。 */
    private boolean bedFine() {
        if (!c.bed || bed == null || last && c.stayAtEnd) return true;
        Game.Bed b = g.bed(bed);
        if (b == null) return true;
        // 重生锚用一次少一格电，只剩一格就先充上
        if (flaw(b).isEmpty() && !(b.anchor() && b.charge() < 2 && !noGlow)) {
            bedBad = "";
            return true;
        }
        return false;
    }

    private void bed() {
        if (yanked()) return;
        if (open != null) {
            glowstone();
            return;
        }
        if (job != null) {
            switch (job.poll()) {
                case OK -> {
                    job = null;
                    if (charging) ui.info("重生锚充好电了");
                    else {
                        bed = aim;
                        usual = null;
                        out.bed(bed);
                        ui.warn("原来的床" + (bedBad.isEmpty() ? "不能用了" : "不能用了（" + bedBad + "）") + "，复活点换到了旁边那张");
                    }
                }
                case FAILED -> {
                    ui.warn((charging ? "重生锚没充上电：" : "旁边那张床点不了：") + job.why());
                    job = null;
                    if (charging) noGlow = true;
                    else badBeds.add(aim);
                }
                default -> {
                    return;
                }
            }
            charging = false;
        }
        Game.Bed b = g.bed(bed);
        if (b == null) {
            go(early ? Phase.LOAD : Phase.CALL);
            return;
        }
        if (b.anchor() && b.charge() < 4 && !noGlow) {
            if (g.glow() > 0) {
                charging = true;
                job = g.charge(bed);
                if (job != null) return;
                charging = false;
            }
            single = nearestOf(g.shulkersNear(bed, 8));
            if (single != null) {
                open = g.open(single);
                take = null;
                return;
            }
            noGlow = true; // 附近没有萤石
            skipSingle.clear();
        }
        if (flaw(b).isEmpty()) {
            bedBad = "";
            if (b.anchor() && b.charge() < 2) {
                ui.alarm("重生锚只剩 1 格电，八格以内也没找到装萤石的潜影盒。这次还能回来，下次就回不来了");
                ui.phone("重生锚快没电了", "只剩 1 格，旁边没找到萤石");
            }
            go(early ? Phase.LOAD : Phase.CALL);
            return;
        }
        if (early) { // 先把货装上，走之前再来想办法
            go(Phase.LOAD);
            return;
        }
        bedBad = flaw(b);
        for (Game.Bed x : g.beds(here(), REACH)) {
            if (x.flaw() != null || x.at().equals(bed) || badBeds.contains(x.at())) continue;
            aim = x.at();
            job = g.claim(aim);
            if (job != null) return;
        }
        String s = bedBad + "，附近也没有别的能用";
        if (!c.stay) {
            ui.alarm(s + "。先带着货回家，到家以后停下来");
            go(Phase.CALL);
            return;
        }
        ui.alarm(s + "。搬运号装好了货，先站在原地等你：弄好它，或者旁边放一张新床，会自己接着走。有危险照样马上回家");
        ui.phone("回不来了，先停在原地", s + "。去看一眼吧。有危险它会自己回家");
        go(Phase.STAY);
    }

    /** 从重生锚旁边的潜影盒里拿萤石。 */
    private void glowstone() {
        switch (open.poll()) {
            case FAILED -> {
                failSingle(single);
                closeOpen();
            }
            case OK -> {
                Game.Box box = open.box();
                Game.Bed b = g.bed(bed);
                if (take == null) {
                    tally(box);
                    take = new TakeOne(box, c, box::glow, b == null ? 1 : Math.max(1, 4 - b.charge()));
                }
                switch (take.tick()) {
                    case DONE -> closeOpen();
                    case NONE, STUCK, CLOSED -> {
                        skipSingle.add(single);
                        closeOpen();
                    }
                    default -> {
                    }
                }
            }
            default -> {
            }
        }
    }

    /** 床不能用，又没有别的床。回家的话就再也来不了了，所以站在原地等你弄好；有危险的话 {@link #danger} 照样会带它回家。 */
    private void stay() {
        if (yanked()) return;
        idle();
        if (t % 40 != 0) return;
        Game.Bed b = g.bed(bed);
        badBeds.clear();
        if (b != null && flaw(b).isEmpty() || g.beds(here(), REACH).stream().anyMatch(x -> x.flaw() == null)) {
            noGlow = false;
            bedBad = "";
            go(bedFine() ? Phase.CALL : Phase.BED);
        }
    }

    // ------------------------------------------------------------------ 快没了提前说

    private void stocked(int n) {
        stock = n;
        if (n >= c.stock) {
            shortage = false;
            return;
        }
        if (shortage) return;
        shortage = true;
        String s = "正在用的珍珠盒里只剩 " + n + " 颗，一趟用一颗";
        ui.alarm(s + "。旁边没有别的珍珠盒的话，记得补");
        ui.phone("珍珠快用完了", s);
    }

    /** 目标基地最多还剩几盒没搬：没开过的箱子都当是满的。 */
    private int rest() {
        return sources.stream().filter(x -> bad.getOrDefault(x, 0) < BAD_LIMIT).mapToInt(x -> left.getOrDefault(x, -1)).map(n -> n < 0 ? 54 : n).sum();
    }

    /**
     * 快放满了，提前说：大概还能跑两三趟的时候说一次，下一趟就放不下的时候再说一次。剩下的多半都放得下，就不说。
     * 没开过的箱子不知道有多少空位，照开过的那些平均来猜。
     */
    private void roomy() {
        int n = 0, shut = 0, need = enderOk ? 62 : 35;
        for (var e : room.entrySet()) {
            if (bad.getOrDefault(e.getKey(), 0) >= BAD_LIMIT) continue;
            if (e.getValue() < 0) shut++;
            else n += e.getValue();
        }
        if (met.isEmpty()) return; // 一个都还没开过，说不准
        double guess = n + shut * (double) metFree / met.size();
        if (guess >= need * 4) tight = 0;
        int level = guess < need ? 2 : guess < need * 3 ? 1 : 0;
        if (level <= tight || last && c.stayAtEnd || rest() <= (n + guess) / 2) return;
        tight = level;
        String s = shut > 0 ? "放货的箱子快满了：开过的只剩 " + n + " 个空位，还有 " + shut + " 个没开过" + (level == 2 ? "，下一趟多半放不下" : "")
            : level == 2 ? "放货的箱子只剩 " + n + " 个空位，下一趟多半放不下" : "放货的箱子还能放 " + n + " 盒，再跑 " + n / need + " 趟就差不多满了";
        ui.alarm(s + (chosen.isEmpty() ? "。加几个空箱子" : "。在珍珠号上再选几个"));
        ui.phone("家里快放满了", s);
    }

    // ------------------------------------------------------------------ 零碎

    private void freshTrip() {
        placed = false;
        racing = false;
        pearlId = "";
        later = false;
        bare = false;
        logged = false;
        stashed = false;
        pulled = false;
        checked = null;
        audited = false;
        enderEmptied = false;
        enderGone = false;
        enderLooked = false;
        rescanned = false;
        second = false;
        secondEnder = false;
        doubt.clear();
        jam.clear();
        dumpPearls = false;
        loops = 0;
        kills = 0;
        reopen = 0;
        skip.clear();
        skipSingle.clear();
        badSingle.clear();
    }

    /** 这一趟每一步用了几秒，写进日志。慢的时候可以看出慢在哪。 */
    private void diary() {
        StringBuilder s = new StringBuilder();
        int all = 0;
        for (Phase p : Phase.values()) {
            int n = spent[p.ordinal()];
            all += n;
            if (n >= 10) s.append("，").append(p.label).append(' ').append(Math.round(n / 2.0) / 10.0);
        }
        ui.note("第 " + trips + " 趟 " + Math.round(all / 20.0) + " 秒" + s + "。卸货开了 " + looked + " 个箱子，其中 " + useless + " 个是满的");
        clearDiary();
    }

    private void clearDiary() {
        Arrays.fill(spent, 0);
        looked = 0;
        useless = 0;
    }

    private void finish(String text) {
        cancel();
        to(Phase.OFF);
        diary();
        List<String> lost = new ArrayList<>(), unsure = new ArrayList<>();
        for (Chest x : sources) if (pending(x)) (left.getOrDefault(x, -1) == 0 ? unsure : lost).add(x.toString());
        out.finished(text + "。共搬 " + moved + " 盒" + (lost.isEmpty() ? "" : "。有 " + lost.size() + " 个箱子一直打不开没搬到：" + String.join("、", lost))
            + (unsure.isEmpty() ? "" : "。有 " + unsure.size() + " 个箱子拿空了，但没能再打开确认：" + String.join("、", unsure))
            + (enderShut && enderBoxes != 0 ? "。末影箱一直打不开，里面可能还有货" : ""));
    }

    /** 周围的区块还没出来齐，而且还没等够。这时找箱子会漏掉一大片。 */
    private boolean unseen(Pos at, int waited) {
        return waited < VIEW_WAIT && !g.around(at, VIEW);
    }

    private Pos here() {
        return new Pos((int) Math.floor(g.x()), (int) Math.floor(g.y()), (int) Math.floor(g.z()));
    }

    private Pos nearestOf(List<Pos> l) {
        Pos best = null;
        for (Pos p : l) if (!skipSingle.contains(p) && (best == null || g.dist(p) < g.dist(best))) best = p;
        return best;
    }

    private void idle() {
        if (--nextIdle > 0) return;
        nextIdle = 700 + rnd.nextInt(500);
        g.idle();
    }

    private void closeOpen() {
        if (open != null) open.cancel();
        open = null;
        transfer = null;
        take = null;
    }

    private void cancel() {
        if (job != null) job.cancel();
        job = null;
        closeOpen();
    }

    /** 顺利做完，马上接着做下一步。 */
    private void go(Phase p) {
        to(p);
        hop = true;
    }

    private void to(Phase p) {
        cancel();
        phase = p;
        t = 0;
        aliveFor = 0;
        verdict = null;
    }
}
