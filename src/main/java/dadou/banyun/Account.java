package dadou.banyun;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Link;
import dadou.banyun.core.Pos;
import dadou.banyun.flow.Cfg;
import dadou.banyun.flow.Session;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个账号自己的设置。
 * 两个客户端用的是同一个文件夹，Meteor 自己的设置会互相覆盖，所以按账号名各存一份。
 */
public final class Account {
    public static final int PORT = 26326;
    /** 设置文件的版本。旧文件里没有这一项，读出来是 0。 */
    private static final int NOW = 3;

    private int v;

    public Session.Role role = Session.Role.NONE;
    /** 另一个号的名字。 */
    public String partner = "";
    /** 珍珠点。珍珠号上是自己选的；搬运号上是珍珠号传过来的。 */
    public Chamber chamber;
    /** 选中的箱子在哪个世界。 */
    public String sourceDim = "";
    public List<Chest> sources = new ArrayList<>();
    /** 自己基地的存放箱子，找到一次就记住。 */
    public List<Chest> home = new ArrayList<>();
    /** 搬运号是在哪张床（重生锚）上复活的。 */
    public Pos bed;
    /** 搬到一半，还没搬完；到现在搬了几盒、跑了几趟。游戏崩了，重开以后能接着数。 */
    public boolean unfinished;
    public int moved, trips;
    /** 这个号从装上插件到现在，一共搬过几盒、跑过几趟、花了多少秒。只增不减。 */
    public long allMoved, allTrips, allSeconds;
    /** 搬到一半的时候，已经确定搬空了的箱子。 */
    public List<Chest> emptied = new ArrayList<>();
    /** 除了另一个号，还听谁的私信口令。 */
    public List<String> friends = new ArrayList<>();

    /** 只在这台电脑上直接连。私信要你自己打开才用：发多了会被服务器当成刷屏。 */
    public Link.Mode link = Link.Mode.LOCAL_ONLY;
    public int port = PORT;
    public Cfg cfg = new Cfg();

    /** 开箱时不弹出箱子界面。 */
    public boolean silent = true;
    public boolean hud = true;
    /** 状态栏放中间。不放中间的话，看下面这个。 */
    public boolean hudMid = true;
    public boolean hudRight;
    public boolean boxes = true;
    public boolean sound = true;
    public boolean hideWhispers = true;
    /** 面板不用自带的字，用游戏原来的。 */
    public boolean plainFont;

    /** 文件里缺的、坏的都补成默认值。 */
    Account fix() {
        if (role == null) role = Session.Role.NONE;
        if (partner == null) partner = "";
        if (sourceDim == null) sourceDim = "";
        if (sources == null) sources = new ArrayList<>();
        if (home == null) home = new ArrayList<>();
        if (emptied == null) emptied = new ArrayList<>();
        if (friends == null) friends = new ArrayList<>();
        if (link == null) link = Link.Mode.LOCAL_ONLY;
        if (port < 1024 || port > 65535) port = PORT;
        allMoved = Math.max(0, allMoved);
        allTrips = Math.max(0, allTrips);
        allSeconds = Math.max(0, allSeconds);
        if (cfg == null) cfg = new Cfg();
        // 1.0.5 起会自己看区块出来没有，不用再死等一秒半。你自己改过这个数的话就不动它
        if (v < 2 && cfg.settle == 30) cfg.settle = 10;
        // 1.0.8 起平时不发私信。以前没改过的都换过来
        if (v < 3 && link == Link.Mode.AUTO) link = Link.Mode.LOCAL_ONLY;
        v = NOW;
        cfg.clamp();
        sources.removeIf(c -> c == null || c.a() == null || c.b() == null);
        home.removeIf(c -> c == null || c.a() == null || c.b() == null);
        emptied.removeIf(c -> c == null || c.a() == null || c.b() == null);
        chamber = good(chamber);
        return this;
    }

    static Chamber good(Chamber c) {
        if (c == null || c.door == null || c.dim == null || c.dim.isEmpty()) return null;
        if (c.signText == null) c.signText = new ArrayList<>();
        if (c.trusted == null) c.trusted = new ArrayList<>();
        if (c.lids == null) c.lids = new ArrayList<>();
        c.lids.removeIf(x -> x == null);
        if (c.outputs == null) c.outputs = new ArrayList<>();
        if (c.pearlAt == null) c.pearlAt = "";
        c.outputs.removeIf(x -> x == null || x.a() == null || x.b() == null);
        if (c.full == null) c.full = new ArrayList<>();
        c.full.retainAll(c.outputs);
        if (c.sorts == null) c.sorts = new ArrayList<>();
        // 箱子已经不在放货的那一串里了、种类认不出来的，都去掉
        c.sorts.removeIf(x -> x == null || x.chest == null || x.chest.a() == null || x.chest.b() == null || !c.outputs.contains(x.chest) || x.kind == null || x.kind.length() != 1
            || dadou.banyun.core.Loot.Kind.of(x.kind.charAt(0)) == null);
        return c;
    }
}
