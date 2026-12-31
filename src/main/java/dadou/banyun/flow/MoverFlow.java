package dadou.banyun.flow;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Loot;
import dadou.banyun.core.Link;
import dadou.banyun.core.Msg;
import dadou.banyun.core.Pos;
import dadou.banyun.flow.Game.Bag;
import dadou.banyun.flow.Game.Kind;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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

        /** 全部搬完。brief 是发到手机上的，里面没有坐标。 */
        void finished(String text, String brief);

        /** 找到了自己基地的存放箱子，记下来下次不用再找。 */
        void homeChests(List<Chest> list);

        /** 看出来是在哪张床上复活的了。 */
        default void bed(Pos at) {
        }

        /** 两个号都该退出游戏了。 */
        default void leave(String why) {
        }
    }

    private static final int BAD_LIMIT = 3;
    /** 换了地方以后，等周围多远的区块、最多等多少刻。服务器视野小、一直等不齐的话，就用已经出来的。 */
    private static final int VIEW = 32, VIEW_WAIT = 400;
    /** 盯珍珠、自杀前最后看一眼，都要在这么多格以内。再远就不一定看得见它了。 */
    private static final double SIGHT = 24;
    /** 珍珠看不见了，断断续续加起来这么多刻就算真的没了。盯到过再消失的话，一刻顶三刻。 */
    private static final int GONE = 60;
    /** 从看不见珍珠的远处走回来，等这么多刻还看不见，才开始算。 */
    private static final int HOMING = 100;
    /** 东西掉在地上多少刻以后会消失。 */
    private static final int ROT = 6000;
    /** 不是被人打，但连着这么多趟都是半路就得回家：停下来让你看看。 */
    private static final int CUT = 5;
    /** 多少格以内的末影螨，站着等它过来再打。它一到跟前就咬，等不了多久。 */
    private static final double LURK = 6, ARM = 2.9;
    /** 一趟里最多花这么多刻打末影螨。再久就是哪里不对劲，先不管它。 */
    private static final int FRAY = 1200;
    /** 血不够拉回家的时候，最多等这么多刻让它长回来。 */
    private static final int REST = 1200;
    /** 多少格以内的床可以拿来当备用。 */
    private static final int REACH = 32;
    /** 末影箱在这么多格以内，就值得走过去放。 */
    private static final double FAR = 60;
    /** 刚打开过的容器，正中间离眼睛这么近，就还够得着。 */
    private static final double ARMS = 5.4;
    /** 连着几个箱子走不过去，就先不试旁边的了；多近算旁边。 */
    private static final int WALL = 3, BESIDE = 10;
    /** 连着几次一口气点完都对不上数，就改成一格一格点。 */
    private static final int TORN = 4;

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
    /** 正在打脚边的末影螨；一开始它还没过来，是站着等的；这一趟白等了几次、没打成几次、一共打了多少刻。 */
    private Game.Job bug;
    private boolean waited;
    private int lurks, duds, fray;
    private Transfer transfer;
    private TakeOne take;
    private Chest chest;
    private Pos single;
    private int reopen;

    private final Map<Chest, Integer> left = new LinkedHashMap<>();
    /** 这一轮第一次打开每个箱子时，里面有几盒。用来估没开过的箱子里大概有多少。 */
    private final Map<Chest, Integer> first = new HashMap<>();
    /**
     * 正在拿的那个箱子，打开时里面几盒、那时身上和末影箱里一共几盒。拿到一半的时候，它还剩几盒就照这两个数算
     * （打开时的数，减去这以后身上多出来的），不用和没开过的箱子一样瞎估。
     */
    private Chest taking;
    private int takingHad, takingCarried;
    /** 清点：看过的箱子里，每一类各有几盒。 */
    private final Map<Chest, Loot.Tally> seenLoot = new HashMap<>();
    /** 清点的时候打不开的箱子：不在它身上耗着，搬的时候再说。 */
    private final Set<Chest> peekFail = new HashSet<>();
    /** 正在清点：这一次开箱只看不拿。 */
    private boolean peeking;
    /** 清点开始、清点完，各说过一次了。 */
    private boolean peekTold, peekDone;
    /** 这一轮已经放进家里箱子的，每一类几盒、每样东西多少。 */
    private Loot.Tally hauled = new Loot.Tally();
    /** 卸货：打开家里箱子的那一刻，身上每个盒子在哪一格、里面是什么，照格子的顺序。 */
    private final List<Map.Entry<Integer, List<Loot.Stack>>> mine = new ArrayList<>();
    /**
     * 上一次卸货点过的盒子：{背包里第几格, 里面是什么}。点完就走的时候，到底放进去没有，要等服务器下次把背包整页发来才知道：
     * 那一格空了才算放进去了，记到清单上；还在的话就是被退回来了，不记，下次再放。
     */
    private final List<Map.Entry<Integer, List<Loot.Stack>>> placing = new ArrayList<>();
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
    /** 目标基地里用过的那个末影箱；附近找不到末影箱，已经说过了。 */
    private Pos enderAt;
    private boolean enderless;
    private Pos pearlBox;

    /** 上一个容器搬完就走了，没等服务器回话。这是走的时候估的背包盒数，下次打开容器时对数。-1 就是没有要对的。 */
    private int expect = -1;
    /** 同一时刻估的整个背包。没有估过就是 null。 */
    private Bag guess;
    /** 最近对数老对不上就大于 0。这时装完货先对过数再走，少了当场补上，免得带着半包白跑一趟。 */
    private int slips;
    /** 上一个容器是不是一口气点完的；这样点完，连着几次对不上数了。 */
    private boolean rushed;
    private int torn;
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
    /** 从第一次看到它（认下编号）到现在，过了多少刻。 */
    private double life;
    /** 亲眼看到它稳稳待着，一共多少刻；看不见它多久了；刚从远处走回来的话，还要等几刻才算数。 */
    private double steady;
    private int gone, homing;
    /** 附近没有珍珠可拿，先把货卸完再说。 */
    private boolean later;
    /** 去拿珍珠的时候，身上应该已经没货了。 */
    private boolean bare;
    /** 这一趟已经记进趟数了。 */
    private boolean logged;
    /** 刚做完一件事，同一刻接着做下一件，不空等。 */
    private boolean hop;
    private int aliveFor;
    private int nextIdle = 800;
    private boolean rescanned;
    private boolean dumpPearls;
    /** 只剩老打不开的箱子时，给它们重试过几轮了；上一轮是第几趟。 */
    private int chances, chanceTrip = -1;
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
    /** 这一趟真正是从什么时候开始的（纳秒）。换世界、卡住的时候没有刻，上面数不到。 */
    private long began;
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
    /** 正在捡的那个，和这一趟捡不到的那些；哪些地方的捡不到，试过几次了。 */
    private Game.Drop drop;
    private final Set<Integer> skipDrop = new HashSet<>();
    private final Map<Pos, Integer> dropFails = new HashMap<>();
    /** 刚走到那个盒子跟前，等背包里多出一盒：还等几刻，之前是几盒。 */
    private int grab, grabFrom;
    /** 有箱子走不过去：看看是不是被围住了。 */
    private boolean blocked;
    /** 这一趟连着走不过去的箱子。 */
    private final List<Chest> wall = new ArrayList<>();
    /** 一整片都走不过去的，先放一边，每趟只拿一个去试；最后再挨个试。说过一次就不再说了。 */
    private final Set<Chest> fenced = new LinkedHashSet<>();
    private Chest probe;
    private boolean fencedTold;
    /** 在家里刚打开过的那个容器。多半伸手就够得着，拿它核对最快。 */
    private Chest nearChest;
    private Pos nearSingle;
    /** 等珍珠盯够时间的时候，已经顺手核对过一次了。 */
    private boolean peeked;
    /** 放好货就两个号都退出，因为什么。空的就是不用退。 */
    private String leaving = "";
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

    /** 放好货就要退出，因为什么。不用退就是空的。 */
    public String leaving() {
        return leaving;
    }

    /** 不躲了，现在就回去。 */
    public void hurry() {
        if (phase == Phase.HIDE) hide = 0;
    }

    /** 上次搬到一半游戏就没了：把数字接回来，已经搬空的箱子也不用再开一遍。 */
    public void recall(int moved, int trips, Collection<Chest> emptied) {
        this.moved = moved;
        this.trips = trips;
        this.counted = moved;
        for (Chest x : emptied) if (sources.contains(x)) {
            left.put(x, 0);
            sure.add(x);
        }
    }

    /** 确定已经搬空的箱子。 */
    public List<Chest> emptied() {
        return sources.stream().filter(x -> left.getOrDefault(x, -1) == 0 && sure.contains(x)).toList();
    }

    /**
     * 珍珠号选的放货箱子，哪些已经放满了：照选的先后，满了是 1，没满或者不知道是 0。还没照它选的来就是 null。
     * 交给珍珠号记着，换一个号来搬、游戏重开以后，就不用再把满的挨个打开看。
     */
    public String full() {
        if (chamber == null || chosen.isEmpty() || !chosen.equals(chamber.outputs)) return null;
        StringBuilder b = new StringBuilder();
        for (Chest x : chosen) b.append(room.getOrDefault(x, -1) == 0 ? '1' : '0');
        return b.toString();
    }

    /** 掉线回来，接着刚才的跑：躲到一半的继续躲。 */
    public void keep() {
        keep = true;
    }

    /**
     * 还没送到家的大约有几盒：{盒数, 是不是估的}。目标箱子里开过的按看到的数；没开过的，按这一轮开过的箱子平均每个有几盒来估；
     * 再加上正在路上的（身上的、末影箱里的）。一个箱子都还没开过，估不出来，盒数是 -1。打不开的箱子不算。
     */
    public int[] remaining() {
        // 正在路上的：和叫珍珠号拉人时报的数是同一个算法
        int known = carried + Math.max(0, enderBoxes), unknown = 0, seen = 0, sum = 0;
        for (Chest x : sources) {
            int n = leftIn(x);
            if (n >= 0) known += n;
            else if (n == -1 && x.equals(taking)) known += Math.max(0, takingHad - Math.max(0, carried + Math.max(0, enderBoxes) - takingCarried));
            else if (n == -1) unknown++;
            Integer f = first.get(x);
            if (f != null) {
                seen++;
                sum += f;
            }
        }
        if (unknown == 0) return new int[]{known, 0};
        if (seen == 0) return new int[]{-1, 1};
        return new int[]{known + Math.round((float) sum * unknown / seen), 1};
    }

    /** 放货的箱子最多还能放几盒：看过的按看到的空位，没看过的当它是空的。一个放货的箱子都没有是 -1。 */
    public int spaceMost() {
        if (room.isEmpty()) return -1;
        int n = 0;
        for (var e : room.entrySet()) {
            if (bad.getOrDefault(e.getKey(), 0) >= BAD_LIMIT) continue;
            n += e.getValue() >= 0 ? e.getValue() : e.getKey().a().equals(e.getKey().b()) ? 27 : 54;
        }
        return n;
    }

    /**
     * 按种类放的时候，清点到的东西家里放不放得下。返回 {差几盒, 「都可以放」的箱子还能放几盒, 各类多出来的一共几盒}，放得下的话第一个数是 0。
     * 没清点过、没定种类，算不出来，是 null。还在路上的盒子算在「还要放」里，所以搬到一半算也是准的。
     */
    public int[] shortBySort(Map<Loot.Kind, Integer> over) {
        // 清点到一半的数不全，等都看完了再算
        if (!peekDone || !sorting()) return null;
        Loot.Tally need = surveyed();
        if (need == null) return null;
        Map<Loot.Kind, Integer> own = new java.util.EnumMap<>(Loot.Kind.class), gone = new java.util.EnumMap<>(Loot.Kind.class);
        // 刚点过、还没对数的那几盒，位置已经从箱子的空位里减掉了，这里也当它放进去了
        for (var e : placing) gone.merge(Loot.box(e.getValue()), 1, Integer::sum);
        int general = 0;
        for (var e : room.entrySet()) {
            if (bad.getOrDefault(e.getKey(), 0) >= BAD_LIMIT) continue;
            int n = e.getValue() >= 0 ? e.getValue() : e.getKey().a().equals(e.getKey().b()) ? 27 : 54;
            Loot.Kind k = chamber.kind(e.getKey());
            if (k == null) general += n;
            else own.merge(k, n, Integer::sum);
        }
        int extra = 0;
        for (Loot.Kind k : Loot.Kind.values()) {
            int more = Math.max(0, need.boxes(k) - hauled.boxes(k) - gone.getOrDefault(k, 0)) - own.getOrDefault(k, 0);
            if (more <= 0) continue;
            extra += more;
            if (over != null) over.put(k, more);
        }
        return new int[]{Math.max(0, extra - general), general, extra};
    }

    /** 上一次卸货点过的盒子，对一下背包：不在了的就是放进去了，记到清单上。 */
    private void settle(java.util.function.IntPredicate still) {
        for (var e : placing) if (!still.test(e.getKey())) hauled.add(e.getValue());
        placing.clear();
    }

    /** 卸货点完、还没对过数的盒子：从打开时记下的里面，挑出那一格已经空了的。 */
    private void placed(Game.Box seen) {
        for (var e : mine) if (seen.at(e.getKey()) != Kind.BOX) placing.add(Map.entry(e.getKey() - seen.size(), e.getValue()));
        mine.clear();
    }

    /** 搬完、停下来以后：最后一次卸货放进去的也记到清单上。照现在背包里看到的算。 */
    public void settleLoot() {
        if (!placing.isEmpty()) settle(g::bagBoxAt);
    }

    /** 这一轮已经放进家里箱子的战利品。 */
    public Loot.Tally hauled() {
        return hauled;
    }

    /** 清点过的箱子里一共有什么。一个都没清点过是 null。 */
    public Loot.Tally surveyed() {
        if (seenLoot.isEmpty()) return null;
        // 面板每画一次都会来问，箱子多的时候加一遍不便宜：清点的结果、选的箱子没变，就用上次加好的
        int key = seenTimes * 1009 + sources.hashCode();
        if (surveyAll != null && key == surveyKey) return surveyAll;
        Loot.Tally t = new Loot.Tally();
        for (Chest x : sources) {
            Loot.Tally q = seenLoot.get(x);
            if (q != null) t.add(q);
        }
        surveyAll = t;
        surveyKey = key;
        return t;
    }

    /** 清点过几次（每看一个箱子加一）；上次加好的清点结果，和它是照哪一次加的。 */
    private int seenTimes, surveyKey;
    private Loot.Tally surveyAll;

    /** 「值钱的先搬」开着，箱子还没清点完。这时候估的数不全，先不拿它说事。 */
    public boolean surveying() {
        return c.rich && !peekDone;
    }

    /** 清点了几个箱子。 */
    public int peeked() {
        return (int) sources.stream().filter(seenLoot::containsKey).count();
    }

    /** 这一轮开过几个箱子。 */
    public int opened() {
        return first.size();
    }

    /** 打不开、走不到的箱子。 */
    public List<Chest> unreachable() {
        return sources.stream().filter(x -> bad.getOrDefault(x, 0) >= BAD_LIMIT).toList();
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

    /** 你清空过几个箱子：之前记着放满了的都不算数，重新去看。 */
    public void look() {
        room.replaceAll((x, n) -> n == 0 ? -1 : n);
        met.clear();
        metFree = 0;
        tight = 0;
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
        for (Chest x : chosen.isEmpty() ? homes : chosen) if (!sources.contains(x)) {
            int n = old.getOrDefault(x, -1);
            room.put(x, n < 0 && chamber.full.contains(x) ? 0 : n);
        }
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

    /** 在两个基地里的一个附近。 */
    public boolean based() {
        return g.ready() && (atSource() || atHome());
    }

    /**
     * 好好地跑着，突然哪边都不在。多半是服务器重启，没断开就被送去排队了。
     * 自杀以后起来在别处是另一回事：那时珍珠号还在玩家列表里，喊它拉回家就行。
     */
    public boolean adrift() {
        return g.ready() && g.alive() && !atSource() && !atHome() && !((astray || limbo || dying()) && g.mate());
    }

    /** 还没进到世界里，或者不在两个基地附近：多半是掉线了还在排队。 */
    public boolean absent() {
        return !g.ready() || !atSource() && !atHome() && !stranded();
    }

    public void begin(boolean fresh, int nextTrip, boolean homeHasEnder) {
        cancel();
        forget();
        if (fresh) {
            left.clear();
            first.clear();
            seenLoot.clear();
            seenTimes++;
            surveyAll = null;
            peekFail.clear();
            peekTold = false;
            peekDone = false;
            hauled = new Loot.Tally();
            taking = null;
            placing.clear();
            mine.clear();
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
        torn = 0;
        c.tame = false;
        enderShut = false;
        chances = 0;
        chanceTrip = -1;
        fenced.clear();
        fencedTold = false;
        dropFails.clear();
        nearChest = null;
        nearSingle = null;
        enderless = false;
        leaving = "";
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
        leaving = "";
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
            carried = bag().boxes();
        }
        if (placed && !eye()) return;
        if (exposed() || phase == Phase.WAIT) rouse();
        if (exposed() && danger()) return;
        if (swat() && phase != Phase.WAIT) return; // 等珍珠号拉的时候也还手，不耽误等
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
        settle(i -> box.at(box.size() + i) == Kind.BOX);
        int had = Transfer.count(box, true, Kind.BOX);
        if (expect >= 0) {
            int more = had - expect;
            Runnable k = kept;
            IntConsumer b = broken;
            boolean fast = rushed;
            clearBet();
            slips = more == 0 ? Math.max(0, slips - 1) : 3;
            if (more == 0) {
                torn = 0;
                k.run();
            } else {
                ui.note("对数：以为身上 " + (had - more) + " 盒，其实 " + had + " 盒" + (fast ? "（刚才是一口气点完的）" : ""));
                if (fast && ++torn == TORN && !c.tame) {
                    c.tame = true;
                    ui.warn("一口气点完，连着 " + TORN + " 次都有盒子没搬动。这一轮先改成一格一格点");
                }
                b.accept(more);
            }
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
        rushed = x.rushed();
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
        rushed = false;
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

    /** 选好的箱子是不是全拿空了，一个都没落下。 */
    boolean clean() {
        return !sources.isEmpty() && sources.stream().noneMatch(this::pending);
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
            // 值钱的先搬：清点过的箱子，平均每盒越值钱越靠前，差不多的先去近的。拿到一半的箱子分数没变，还是它最靠前，会先拿完
            Loot.Tally t = c.rich ? seenLoot.get(x) : null;
            if (t != null) q -= t.rate() * 100_000.0;
            if (c.rich && n == 0) q += 1e7;
            if (q < d) {
                d = q;
                best = x;
            }
        }
        return best;
    }

    /** 清点：还没看过的箱子里最近的一个。都看过了是 null。 */
    private Chest unseen() {
        Chest best = null;
        double d = 1e9;
        for (Chest x : sources) {
            if (seenLoot.containsKey(x) || peekFail.contains(x) || !usable(x) || left.getOrDefault(x, -1) >= 0) continue;
            double q = x.dist(g.x(), g.y(), g.z());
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
            // 地上有掉出来的盒子就先去捡，过几分钟它们就没了。每关一个箱子都看一眼
            if (scattered(b)) {
                go(Phase.FETCH);
                return;
            }
            boolean jammed = b.boxes() == 0 && b.empty() == 0;
            if (!jammed) jam.clear();
            chest = null;
            // 值钱的先搬：没看过的箱子先挨个打开看一眼，只看不拿。都看完了才开始搬
            peeking = false;
            Chest look = c.rich && !peekDone ? unseen() : null;
            if (look != null) {
                if (!peekTold) {
                    peekTold = true;
                    ui.info("先清点：把选中的箱子都打开看一眼，只看不拿。看完从值钱的搬起");
                }
                chest = look;
                peeking = true;
                open = g.open(chest, soon(), null);
                transfer = null;
                return;
            }
            if (c.rich && !peekDone) {
                peekDone = true;
                Loot.Tally all = surveyed();
                if (all != null) ui.info("清点完了，看了 " + peeked() + " 个箱子，一共 " + all.boxes() + " 盒：" + all.say() + "。现在从值钱的搬起");
            }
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
                if (peeking) peekFail.add(chest);
                failChest(chest, open.why());
                closeOpen();
            }
            case OK -> {
                Game.Box box = open.box();
                if (peeking) {
                    // 只看不拿：记下里面每一类几盒，关上，去看下一个
                    tally(box);
                    reached(chest);
                    Loot.Tally t = new Loot.Tally();
                    for (int i = 0; i < box.size(); i++) if (box.at(i) == Kind.BOX) t.add(box.inside(i));
                    seenLoot.put(chest, t);
                    seenTimes++;
                    first.putIfAbsent(chest, t.boxes());
                    left.put(chest, t.boxes());
                    if (t.boxes() == 0) sure.add(chest);
                    else sure.remove(chest);
                    peeking = false;
                    reopen = 0;
                    closeOpen();
                    hop = true;
                    return;
                }
                if (transfer == null) {
                    tally(box);
                    reached(chest);
                    first.putIfAbsent(chest, Transfer.count(box, false, Kind.BOX));
                    if (Transfer.count(box, false, Kind.BOX) == 0) sure.add(chest);
                    else sure.remove(chest);
                    left.put(chest, -1);
                    taking = chest;
                    takingHad = Transfer.count(box, false, Kind.BOX);
                    takingCarried = Transfer.count(box, true, Kind.BOX) + Math.max(0, enderBoxes);
                    int want = target(bag());
                    // 值钱的先搬：这个箱子里的盒子也照值多少排好，先拿值钱的。这一趟带不完的话，留下的是不值钱的
                    List<Integer> dear = new ArrayList<>();
                    if (c.rich) {
                        List<int[]> l = new ArrayList<>();
                        for (int i = 0; i < box.size(); i++) if (box.at(i) == Kind.BOX) l.add(new int[]{i, Loot.box(box.inside(i)).worth()});
                        l.sort((a, b) -> b[1] != a[1] ? b[1] - a[1] : a[0] - b[0]);
                        for (int[] e : l) dear.add(e[0]);
                    }
                    transfer = new Transfer(box, c, !shaky.contains(chest), x -> {
                        // 身上的杂物先放回箱子，再拿潜影盒
                        int junk = Transfer.first(x, true, Kind.OTHER);
                        if (junk < 0) junk = Transfer.first(x, true, Kind.PEARL);
                        if (junk >= 0 && Transfer.first(x, false, Kind.EMPTY) >= 0) return junk;
                        if (Transfer.count(x, true, Kind.BOX) >= want || Transfer.first(x, true, Kind.EMPTY) < 0) return -1;
                        for (int s : dear) if (x.at(s) == Kind.BOX) return s;
                        return Transfer.first(x, false, Kind.BOX);
                    });
                }
                switch (transfer.tick()) {
                    case DONE -> {
                        Chest x = chest;
                        int rest = Transfer.count(transfer.seen(), false, Kind.BOX);
                        left.put(x, rest);
                        if (doubt.remove(x)) chances = 0; // 又打得开了
                        if (Transfer.count(transfer.seen(), true, Kind.BOX) + Transfer.count(transfer.seen(), true, Kind.EMPTY) == 0) jam.add(x);
                        Runnable good = fine(x);
                        bet(transfer, () -> {
                            good.run();
                            // 打开时里面几盒是服务器说的，现在一盒不少全在身上：那它就是空了，收工前不用再开一遍看
                            if (rest == 0) sure.add(x);
                        }, more -> {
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
        ui.note("箱子 " + x + (open != null && open.box() != null && open.box().open() ? " 点不动了" : " 自己关上了") + "，重开一次");
        closeOpen();
        if (++reopen >= 4) {
            reopen = 0;
            failChest(x, "老是打开又关掉，或者物品点不动");
        }
    }

    private void failChest(Chest x, String why) {
        skip.add(x);
        int n = bad.merge(x, 1, Integer::sum);
        if (phase == Phase.LOAD && (why.startsWith("走不过去") || why.startsWith("旁边没有能站"))) {
            blocked = true;
            if (x == probe) { // 一整片里挑出来试的那一个，还是过不去
                probe = null;
                bad.put(x, BAD_LIMIT);
                ui.note("那一片箱子还是走不过去，试的是 " + x);
                return;
            }
            if (!doubt.contains(x)) fence(x);
            else { // 最后挨个试的时候，走不过去的试一次就知道了
                n = BAD_LIMIT;
                bad.put(x, n);
                if (doubt.size() > 5) {
                    ui.note("箱子 " + x + " 还是" + why);
                    return;
                }
            }
        }
        if (phase != Phase.LOAD) ui.warn("存放箱子 " + x + " 用不了：" + why);
        else if (!doubt.contains(x)) ui.warn("箱子 " + x + " 先跳过：" + why + (n >= BAD_LIMIT ? "（试了 " + n + " 次，留到最后再试）" : ""));
        else if (n >= BAD_LIMIT && chances >= 2) ui.warn("箱子 " + x + " 一直打不开：" + why + "。先不管它，收工时会再说一遍");
    }

    /**
     * 连着几个都走不过去：旁边的多半也一样，一个个去试太费时间。先放一边，每趟只拿一个去试，走得过去了再全部接着搬。
     * 最后只剩它们的时候，还会挨个试两轮。
     */
    private void fence(Chest x) {
        wall.add(x);
        if (wall.size() < WALL) return;
        List<Chest> l = new ArrayList<>(wall);
        for (Chest y : sources)
            if (!l.contains(y) && pending(y) && left.getOrDefault(y, -1) < 0 && bad.getOrDefault(y, 0) < BAD_LIMIT
                && wall.stream().anyMatch(w -> w.a().dist(y.a()) <= BESIDE)) l.add(y);
        fenced.addAll(l);
        for (Chest y : l) bad.put(y, BAD_LIMIT);
        wall.clear();
        ui.note("走不过去的时候人站在 " + here() + "，先不试的有 " + l);
        if (fencedTold) return;
        fencedTold = true;
        ui.warn("连着 " + WALL + " 个箱子都走不过去，旁边这一片一共 " + fenced.size() + " 个，先搬别的。每趟会再拿一个去试，路通了就接着搬");
        ui.phone("有一片箱子走不过去", "一共 " + fenced.size() + " 个，先搬别的，每趟会再试一个。可能是路被挡住了，有空去看一眼");
    }

    /** 走到了、打开了：路是通的。 */
    private void reached(Chest x) {
        wall.clear();
        if (x == probe) probe = null;
        if (!fenced.remove(x)) return;
        for (Chest y : fenced) bad.remove(y);
        fenced.clear();
        fencedTold = false;
        ui.info("之前走不过去的那一片，现在过得去了，接着搬");
    }

    /** 新的一趟：从走不过去的那一片里挑一个，看看路通了没有。每趟换一个。 */
    private void scout() {
        wall.clear();
        if (probe != null) bad.put(probe, BAD_LIMIT); // 上一趟没轮到它
        probe = null;
        fenced.removeIf(x -> !pending(x));
        if (fenced.isEmpty()) return;
        probe = new ArrayList<>(fenced).get(Math.floorMod(trip, fenced.size()));
        bad.put(probe, BAD_LIMIT - 1);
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
        // 剩下的全都老打不开：再给它们两轮机会，隔一趟试一轮（换个地方出发，说不定就走得到了），还不行就算了，收工时报给你
        int total = b.boxes() + Math.max(0, enderBoxes);
        boolean hopeless = !more() && sources.stream().anyMatch(this::pending);
        if (hopeless && chances < 2 && (chanceTrip != trip || total == 0)) {
            List<Chest> hard = sources.stream().filter(this::pending).toList();
            if (++chances == 1) ui.info("只剩 " + hard.size() + " 个打不开的箱子了，再挨个试一遍");
            chanceTrip = trip;
            bad.keySet().removeAll(hard);
            doubt.addAll(hard);
            fenced.clear();
            probe = null;
            skip.clear();
            return;
        }
        last = !more() && !(hopeless && chances < 2) && !(c.fetch && !drops().isEmpty()); // 地上还有这趟装不下的，就得再来一趟
        if (total == 0 && enderOk && !enderLooked && (enderBoxes < 0 || c.recheck && !enderSure)) {
            // 箱子都空了，收工前再打开末影箱看一眼，免得里面还有剩
            enderLooked = true;
            go(Phase.STASH);
            return;
        }
        if (total == 0) {
            if (last) finish(moved == 0 && !bad.isEmpty() ? "选中的箱子都打不开，一盒也没搬" : sources.stream().anyMatch(this::pending) ? "打得开的箱子都搬空了" : "选中的箱子都空了");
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
            // 搬到离它很远的箱子去了：还记得它在哪，走回去放。多带 27 盒，比多走几步划算
            if (single == null && enderAt != null && !skipSingle.contains(enderAt) && g.dist(enderAt) <= FAR) single = enderAt;
            if (single == null) {
                if (!enderless) ui.info("附近没有末影箱，这一趟只装背包");
                enderless = true;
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
                    enderAt = single;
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
        boolean gone = enderBoxes == 0;
        bet(transfer, () -> {
            enderShaky = false;
            if (gone) enderSure = true; // 数目对得上，就是真的拿空了，不用再开一次看
        }, more -> {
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
        // 刚挨过打，血还不够：现在拉回去，人一到家就死。站着缓一缓再叫
        if (!guard.fit() && t < REST) {
            if (t == 20) ui.info("血不够，拉回家要掉 5 点，先缓一缓");
            idle();
            return;
        }
        if (guard.frail()) {
            out.trouble("MOVER", "搬运号的血只剩 " + (int) Math.ceil(g.health()) + " 点，等了一分钟也没长回来，拉回家会摔死。让它吃点东西再点继续");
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
                chased = Math.max(0, chased - 1);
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

    /** 接下来可能要放货的箱子，先放的在前。挑站的位置时用。 */
    private List<Chest> spare() {
        var l = room.entrySet().stream().filter(e -> e.getValue() != 0 && e.getKey() != chest && !skip.contains(e.getKey())).map(Map.Entry::getKey);
        return (inLine() ? l : l.sorted(Comparator.comparingDouble(x -> x.dist(g.x(), g.y(), g.z())))).limit(12).toList();
    }

    /** 按你选的顺序放：从第一个选中的开始，放满一个再放下一个。没选、自己找到的那些没有顺序。 */
    private boolean inLine() {
        return c.inOrder && !chosen.isEmpty();
    }

    /** 按种类放开着没有：珍珠号选了放货的箱子，其中有定了种类的。 */
    private boolean sorting() {
        return chamber != null && !chosen.isEmpty() && chamber.sorted();
    }

    private Chest nextRoom() {
        Chest best = null;
        double d = 1e9;
        boolean sort = sorting();
        if (sort) {
            // 按种类放：身上有哪几类，先放进定了那一类的箱子，照选的先后
            Set<Loot.Kind> have = new HashSet<>();
            for (List<Loot.Stack> in : g.bagBoxes()) have.add(Loot.box(in));
            for (var e : room.entrySet()) {
                Loot.Kind k = chamber.kind(e.getKey());
                if (k == null || !have.contains(k) || e.getValue() == 0 || skip.contains(e.getKey()) || bad.getOrDefault(e.getKey(), 0) >= BAD_LIMIT) continue;
                return e.getKey();
            }
        }
        for (var e : room.entrySet()) {
            if (e.getValue() == 0 || skip.contains(e.getKey()) || bad.getOrDefault(e.getKey(), 0) >= BAD_LIMIT) continue;
            // 定了种类的箱子不放别的。那一类的箱子都满了，才轮到这些什么都能放的
            if (sort && chamber.kind(e.getKey()) != null) continue;
            if (inLine()) return e.getKey(); // 里面就是照选的顺序排的，头一个还能放的就是它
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
        if (sorting()) {
            // 说清楚是哪几类没地方放
            Loot.Tally t = new Loot.Tally();
            for (List<Loot.Stack> in : g.bagBoxes()) t.add(in);
            boolean any = room.keySet().stream().anyMatch(x -> chamber.kind(x) == null);
            return "身上还有 " + boxes + " 盒没地方放" + (t.boxes() > 0 ? "（" + t.say() + "）" : "") + "：它们那一类的箱子满了，「都可以放」的箱子" + (any ? "也满了" : "一个都没选")
                + (shut > 0 ? "，另外 " + shut + " 个打不开" : "") + "。定了种类的箱子不会拿来放别的。在珍珠号上再选几个「都可以放」的箱子，再点继续";
        }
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
                    nearChest = chest;
                    nearSingle = null;
                    startBoxes = tally(box);
                    room.put(chest, -1);
                    looked++;
                    int free = Transfer.count(box, false, Kind.EMPTY);
                    if (free == 0) useless++;
                    if (met.add(chest)) metFree += free;
                    audited = false;
                    // 记下身上每个盒子里是什么：放进去几盒，清单上就记几盒。按种类放的时候，也靠它知道哪一格是哪一类
                    mine.clear();
                    for (int i = box.size(); i < box.size() + 36; i++) if (box.at(i) == Kind.BOX) mine.add(Map.entry(i, box.inside(i)));
                    boolean sort = sorting();
                    Loot.Kind only = sort ? chamber.kind(chest) : null;
                    // 哪几类还有自己的箱子可放：这几类不往什么都能放的箱子里放，留着放回它们自己的箱子
                    Set<Loot.Kind> served = new HashSet<>();
                    if (sort) for (var e : room.entrySet()) {
                        Loot.Kind k = chamber.kind(e.getKey());
                        if (k != null && e.getValue() != 0 && !skip.contains(e.getKey()) && bad.getOrDefault(e.getKey(), 0) < BAD_LIMIT) served.add(k);
                    }
                    transfer = new Transfer(box, c, !shaky.contains(chest), x -> {
                        if (Transfer.first(x, false, Kind.EMPTY) < 0) return -1;
                        if (only != null) {
                            // 这个箱子只放这一类：挑身上那一类的盒子，别的、杂物都不往里放
                            for (var e : mine) if (x.at(e.getKey()) == Kind.BOX && Loot.box(e.getValue()) == only) return e.getKey();
                            return -1;
                        }
                        if (!served.isEmpty()) {
                            for (var e : mine) if (x.at(e.getKey()) == Kind.BOX && !served.contains(Loot.box(e.getValue()))) return e.getKey();
                            int o = Transfer.first(x, true, Kind.OTHER);
                            return o < 0 && dumpPearls ? Transfer.first(x, true, Kind.PEARL) : o;
                        }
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
                        // 清单：打开时身上有、现在那一格空了的，就是放进去的。先记着，等下次和服务器对过数再算
                        placed(transfer.seen());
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
                        placed(transfer.seen());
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
                    nearSingle = single;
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

    /** 看得见机关里的珍珠。离得远、看不见的话，先走近一点。 */
    private boolean insight() {
        return job == null && g.look(chamber).loaded() || close(SIGHT);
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
        homing = 0;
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
        if (!pearlId.isEmpty()) life += g.pace();
        Chamber.View v = g.look(chamber);
        if (!v.loaded()) { // 走远了看不见。珍珠号一直守在旁边，它会盯着
            homing = HOMING;
            return true;
        }
        if (mixed(v)) return false;
        if (pearlIn(v)) {
            String id = g.pearlId(chamber);
            if (pearlId.isEmpty()) {
                pearlId = id;
                life = 0;
            }
            steady += g.pace();
            // 还是同一颗：中间走远了、看不见的那段时间，它也一直好好待着，一起算进去
            if (!id.isEmpty() && id.equals(pearlId)) steady = Math.max(steady, life);
            gone = 0;
            homing = 0;
            return true;
        }
        // 刚从远处走回来：服务器要先收到我走回来的消息，才会把珍珠发过来。路上堵一下就要等好几秒，这时看不见不算没了
        if (homing > 0 && v.pearls() == 0) {
            homing--;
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
                    nearSingle = single;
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

    /** 货都放好了。珍珠还没盯够时间的话，在这里接着盯；反正要等，先把自杀前那次核对做了。 */
    private void watch() {
        if (t == 1) peeked = false;
        if (open == null && !audited && !peeked) {
            peeked = true;
            lookup();
        }
        if (checking()) return;
        Bag b = bag();
        if (b.boxes() > 0 || b.others() > 0) {
            backToUnload("核对的时候发现身上还有东西，回去放好");
            return;
        }
        if (!insight() || steady < c.watch) return;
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
        if (checking()) return;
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
        if (!insight()) return;
        Chamber.View v = g.look(chamber);
        if (mixed(v)) return;
        // 最后一眼：就是刚才一直盯着的那一颗，还好好待着
        if (!pearlIn(v)) {
            if (t > 160) out.trouble("MOVED", "自杀前珍珠不见了，没有自杀");
            return;
        }
        if (held()) return;
        kills = 0;
        killWait = 0;
        talk.send("LEAVING", trip);
        go(Phase.KILL);
    }

    /** 正在打开一个容器核对身上，还没好就返回 true。 */
    private boolean checking() {
        if (open == null) return false;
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
        return open != null;
    }

    /** 去打开最近的一个容器：随便哪个，服务器都会把背包整页发来。附近没有能开的返回 false。 */
    private boolean lookup() {
        // 刚才开过的那个还在手边的话就用它，不用走路，也不用重新找站的地方
        double eye = g.y() + 1.6;
        boolean box = nearSingle != null && !skipSingle.contains(nearSingle) && nearSingle.dist(g.x(), eye, g.z()) <= ARMS;
        if (box || nearChest != null && !skip.contains(nearChest) && nearChest.dist(g.x(), eye, g.z()) <= ARMS) {
            single = box ? nearSingle : null;
            chest = box ? null : nearChest;
            open = box ? g.open(single) : g.open(chest);
            open.poll();
            return true;
        }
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
        if (kills > 0 && g.ready() && (away() || !atHome())) {
            // 自动重生太快，没看到死亡画面就已经起来了。起来在别处的也一样，由那一步去处理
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
            else if (g.mate()) stray();
            return; // 珍珠号也不在的话，多半是一起被送去排队了：由总控来停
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
        scout();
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

    /**
     * 脚边有末影螨：准备打它。先把「血少就回家」的线放低，不然刚被咬两口就走了，下次过来还是一样。
     * 每拉一次珍珠，有百分之五的机会在人原来站的地方冒出来一只。人一走，那边的区块就停了，它也不会自己消失，
     * 下次一过来就咬。不打的话，后面一趟一趟都是刚过来就得回家。
     */
    private void rouse() {
        if (!c.swat || !away()) return;
        Game.Mites m = g.mites();
        if (bug != null) {
            if (m != null) guard.line(line(m)); // 打死一只，或者又来一只，线跟着变
            return;
        }
        if (m == null || duds >= 3 || fray > FRAY) return;
        // 已经够得着的马上打；还没过来的，站着等它一两次。在等珍珠号拉的时候不等
        boolean near = m.near() <= ARM;
        if (!near && (m.near() > LURK || lurks >= 2 || phase == Phase.CALL || phase == Phase.WAIT)) return;
        // 血不多又走得了，就走；血少得连珍珠都不能拉了，那只能打
        if (g.health() < line(m) && guard.fit() && phase != Phase.WAIT) return;
        // 手上正开着箱子的话先收手。打完接着做这一步，身上有几盒下次开箱子的时候会重新对
        cancel();
        forget();
        bug = g.swat();
        if (bug == null) return;
        waited = !near;
        guard.fight(line(m));
    }

    /**
     * 打的时候血少于多少就回家：拉回家要掉 5 点，从喊珍珠号到真的拉走这一秒里还会再挨一两口，都要留出来。
     * 两只以上也按两只算，因为挨了一下以后的半秒里别的都不算伤。
     */
    private double line(Game.Mites m) {
        return Guard.PRICE + 1 + m.bite() * (1 + Math.min(2, Math.max(1, m.count())));
    }

    /** 打脚边的末影螨。返回 true 就是正忙着打，别的先不做。 */
    private boolean swat() {
        if (bug == null) return false;
        if (!away()) {
            cancel(); // 打着打着被拉回家了
            return false;
        }
        Game.Job.State s = bug.poll();
        if (s == Game.Job.State.RUNNING) {
            if (++fray <= FRAY) return true;
            cancel();
            ui.warn("脚边的末影螨打了一分钟还没打完，这一趟先不管它");
            return false;
        }
        String why = bug.why();
        bug = null;
        guard.rest(s == Game.Job.State.OK);
        if (s == Game.Job.State.OK) {
            cut = 0;
            ui.info("打死了脚边的末影螨，接着搬");
        } else if (why.startsWith("它")) { // 走开了、一直不过来
            if (waited) lurks++;
        } else if (++duds == 3) ui.warn("脚边的末影螨没打成：" + why + "。这一趟先不管它");
        return true;
    }

    /** 有危险就马上回家，返回 true。 */
    private boolean danger() {
        Guard.Danger d = guard.look();
        if (!leaving.isEmpty()) d = new Guard.Danger(leaving, true); // 看到不认识的人了，等不到他动手
        if (d == null || yanked()) return d != null;
        if (!guard.fit()) {
            if (!d.people() || c.foe == 0) return false; // 现在拉，多半撑不到家。先接着干，缓过来再走
            out.leave(d.why() + "，血不够撑到家，就在原地退出了");
            return true;
        }
        if (d.people() && c.foe == 2) out.leave(d.why());
        else flee(d);
        return true;
    }

    /**
     * 附近来了不认识的人：先回家，放好货和珍珠，再两个号都退出。
     * 返回 false 就是用不着回家（本来就在家里），直接退出就行。
     */
    public boolean retreat(String why) {
        return retreat(why, false);
    }

    /** @param told 手机上已经说过了（是你自己在手机上点的），回家的时候不用再发一条 */
    public boolean retreat(String why, boolean told) {
        if (phase == Phase.OFF || !away() && atHome()) return false;
        if (leaving.isEmpty()) {
            leaving = why;
            leavingTold = told;
        }
        return true;
    }

    /** 这次先回家再退出，手机上已经说过了。 */
    private boolean leavingTold;

    /** 不管手上在做什么，马上叫珍珠号拉回家。 */
    private void flee(Guard.Danger d) {
        cancel();
        forget();
        last = false;
        // 顺便瞄一眼床：没了的话，回家以后就不能自杀了
        Game.Bed b = c.bed && bed != null ? g.bed(bed) : null;
        if (b != null) bedBad = !d.people() && b.flaw() != null && g.dist(bed) < 5 ? b.flaw() : flaw(b);
        fear = d.why();
        if (d.people() && (c.foe > 0 || !leaving.isEmpty())) {
            // 已经定了要退出（看到人了，或者你在手机上点的）：回家放好就退，不是躲一会儿再去
            boolean told = !leaving.isEmpty() && leavingTold;
            if (leaving.isEmpty()) leaving = d.why();
            if (!told) ui.phone("先回家了", d.why() + "。到家放好货，就两个号都退出");
        } else if (d.people()) {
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
        if (!leaving.isEmpty()) {
            out.leave(leaving + "。货已经放好，新珍珠也放好了，搬运号在自己基地");
            return true;
        }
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
        taking = null;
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
        return g.dropped(here(), 64).stream().filter(d -> !skipDrop.contains(d.id()) && dropFails.getOrDefault(d.at(), 0) < 3 && ours(d.at()))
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
            grab = 0;
        }
        if (job != null) {
            switch (job.poll()) {
                case OK -> {
                    job = null;
                    if (drop != null) grab = Math.max(12, c.lag + 6); // 盒子没了，背包要过一会儿才跟上
                }
                case FAILED -> {
                    if (drop != null) missed(job.why());
                    job = null;
                }
                default -> {
                    return;
                }
            }
        }
        if (grab > 0) {
            if (g.bag().boxes() > grabFrom) grab = 0;
            else if (--grab > 0) return;
            else missed("走到了，盒子也不见了，背包里却没多出来");
        }
        Bag b = g.bag();
        List<Game.Drop> l = drops();
        if (!l.isEmpty() && b.boxes() < target(b)) {
            drop = l.get(0);
            grabFrom = b.boxes();
            job = g.fetch(drop.id());
            if (job != null) {
                ui.note("地上有 " + l.size() + " 盒，去捡离我 " + Math.round(g.dist(drop.at())) + " 格的那个，在 " + drop.at());
                return;
            }
            missed("找不到它了");
        } else if (l.isEmpty() && grave != null && !strolled && g.dist(grave) > 10) {
            // 死的地方离床远，还看不见地上的东西：先走近一点
            strolled = true;
            drop = null;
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

    /** 这一个没捡到。这一趟先不管它，下一趟再试，三次都不行就算了。 */
    private void missed(String why) {
        if (drop == null) return;
        skipDrop.add(drop.id());
        int n = dropFails.merge(drop.at(), 1, Integer::sum);
        String s = "地上那盒没捡到：" + (why.isEmpty() ? "走不到" : why);
        if (n >= 3) ui.warn(s + "。试了 " + n + " 次，不管它了");
        else ui.note(s + "，在 " + drop.at());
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
        lurks = duds = fray = 0;
        reopen = 0;
        skipDrop.clear();
        skip.clear();
        skipSingle.clear();
        badSingle.clear();
    }

    /** 这一趟每一步用了几秒，写进日志。慢的时候可以看出慢在哪。 */
    private void diary() {
        StringBuilder s = new StringBuilder();
        int all = 0;
        double real = (System.nanoTime() - began) / 1e9;
        for (Phase p : Phase.values()) {
            int n = spent[p.ordinal()];
            all += n;
            if (n >= 10) s.append("，").append(p.label).append(' ').append(Math.round(n / 2.0) / 10.0);
        }
        // 换世界、复活那一下没有刻，按刻数会漏掉，所以真的用了多久也写上
        if (real - all / 20.0 > 0.5) s.append("，没算进去的 ").append(Math.round((real - all / 20.0) * 10) / 10.0);
        String p = g.pulse();
        ui.note("第 " + trips + " 趟 " + Math.round(real) + " 秒" + s + "。卸货开了 " + looked + " 个箱子，其中 " + useless + " 个是满的" + (p.isEmpty() ? "" : "。" + p));
        clearDiary();
    }

    private void clearDiary() {
        began = System.nanoTime();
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
        String[] s = new String[2]; // 一份带坐标的在聊天栏和日志里，一份不带的发到手机
        for (int i = 0; i < 2; i++)
            s[i] = text + "。共搬 " + moved + " 盒" + (lost.isEmpty() ? "" : "。有 " + lost.size() + " 个箱子一直打不开没搬到" + (i == 0 ? "：" + String.join("、", lost) : ""))
                + (unsure.isEmpty() ? "" : "。有 " + unsure.size() + " 个箱子拿空了，但没能再打开确认" + (i == 0 ? "：" + String.join("、", unsure) : ""))
                + (enderShut && enderBoxes != 0 ? "。末影箱一直打不开，里面可能还有货" : "") + (i == 1 && !(lost.isEmpty() && unsure.isEmpty()) ? "。位置写在聊天栏和日志里" : "");
        out.finished(s[0], s[1]);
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
        if (bug != null) {
            bug.cancel();
            guard.rest(false);
        }
        bug = null;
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
