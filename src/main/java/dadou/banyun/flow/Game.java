package dadou.banyun.flow;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Loot;
import dadou.banyun.core.Pos;

import java.util.List;

/**
 * 流程需要游戏做的所有事情。
 * 真正的实现在 mc 包里；离线测试时换成一个假的游戏，就能把整轮流程跑几千遍。
 */
public interface Game {
    /** 格子里是什么。 */
    enum Kind {EMPTY, BOX, PEARL, OTHER}

    /** 要花一点时间才能做完的动作。每刻调一次 poll。 */
    interface Job {
        enum State {RUNNING, OK, FAILED}

        State poll();

        String why();

        void cancel();

        /** 已经点出去了，现在取消也来不及了。说不准的都算来不及。 */
        default boolean late() {
            return true;
        }
    }

    /** 走过去、看准、打开一个容器。成功后用 box() 操作。 */
    interface Open extends Job {
        Box box();
    }

    /** 已经打开的容器。前 size 格是容器，后 36 格是背包（最后 9 格是快捷栏）。 */
    interface Box {
        boolean open();

        int size();

        Kind at(int slot);

        int count(int slot);

        void shift(int slot);

        void left(int slot);

        void right(int slot);

        boolean handEmpty();

        void close();

        /** 现在还能点几下。一下子点太多，服务器会断开连接，见 {@link Quota}。 */
        default int quota() {
            return 64;
        }

        /** 打开以后，服务器又把里面的样子发来过几次。点一下会回一次。 */
        default int answers() {
            return 0;
        }

        /** 这一格是萤石。 */
        default boolean glow(int slot) {
            return false;
        }

        /** 这一格是潜影盒的话，里面装着什么，一样东西一项。不是潜影盒、空盒、看不到里面，都是空的。 */
        default List<Loot.Stack> inside(int slot) {
            return List.of();
        }
    }

    /** 一样东西叫什么，照游戏现在用的语言。认不出来就把名字原样还回去。 */
    default String itemName(String id) {
        return id;
    }

    /**
     * 背包里的这一格现在是不是潜影盒。格子照打开箱子时下半边的顺序数：0 到 26 是背包的三排，27 到 35 是快捷栏。
     * 默认说不是（当它已经放出去了）。
     */
    default boolean bagBoxAt(int slot) {
        return false;
    }

    /** 现在身上每个潜影盒里装着什么，一个盒子一项。 */
    default List<List<Loot.Stack>> bagBoxes() {
        return List.of();
    }

    /**
     * 刚受的伤。
     *
     * @param by   是人打的，就是他的名字；不是人就是空的
     * @param what 给人看的话，比如「被苦力怕炸了」
     */
    record Hurt(String by, String what) {
    }

    /** 掉在地上的一个潜影盒。 */
    record Drop(int id, Pos at) {
    }

    /**
     * 一张床，或者一个重生锚。
     *
     * @param charge 重生锚还有几格电，床是 -1
     * @param flaw   有什么毛病，给人看的。没毛病就是 null
     * @param dead   根本复活不了。只是旁边有岩浆、被围住这种，人还是会在这里起来的，算 false
     */
    record Bed(Pos at, int charge, String flaw, boolean dead) {
        public boolean anchor() {
            return charge >= 0;
        }
    }

    /**
     * 背包里的情况，只数 36 格主背包。
     *
     * @param boxes  潜影盒几个
     * @param empty  空格几个
     * @param others 其他东西占几格（不含末影珍珠）
     * @param pearls 末影珍珠占几格
     * @param gear   盔甲和副手上有几件
     */
    record Bag(int boxes, int empty, int others, int pearls, int gear, boolean handEmpty) {
    }

    /** 缺了什么必需的东西（比如没装寻路）。不缺返回 null。 */
    default String missing() {
        return null;
    }

    // ---- 自己的状态

    /** 在世界里，脚下区块已经加载好。 */
    boolean ready();

    boolean alive();

    /** 服务器正在卡顿，先别动。 */
    boolean lagging();

    /** 服务器现在跑得有多快：1 是正常，0.5 就是慢了一半。盯珍珠要按服务器的时间数，不然它卡的时候会少盯。 */
    default double pace() {
        return 1;
    }

    /** 站稳了没动。 */
    boolean still();

    /** 有没有别的功能会让这个号一自杀就掉线。没有就返回 null。 */
    default String risk() {
        return null;
    }

    String dim();

    double x();

    double y();

    double z();

    Bag bag();

    // ---- 动作

    void command(String text);

    void respawn();

    /** 脱下一件盔甲或副手物品放进背包。背包没空位返回 false。 */
    boolean takeOffOne();

    /** 防挂机：挥一下手。 */
    void idle();

    /** 原地蹲着守着。蹲下以后就算被人挤，也不会掉进旁边的坑里。 */
    default void guard() {
    }

    /** 停下一切：停寻路、松按键、关容器。 */
    void halt();

    Open open(Chest chest);

    Open open(Pos single);

    /**
     * 打开大箱子。要走过去的话，挑一个能顺手打开后面几个的位置站，少走几趟。
     *
     * @param soon  接下来还要开的箱子
     * @param ender 接下来要开的末影箱，没有就是 null
     */
    default Open open(Chest chest, List<Chest> soon, Pos ender) {
        return open(chest);
    }

    /** 打开末影箱，也是挑一个能顺手打开后面几个箱子的位置。 */
    default Open open(Pos single, List<Chest> soon) {
        return open(single);
    }

    /** 只点触发用的那一块活板门，把它变成指定的开关状态。 */
    Job setDoor(Chamber c, boolean open);

    /** 掀开或盖上上面的盖子。 */
    Job setLids(Chamber c, boolean open);

    /** 走到指定的那一格站好。 */
    Job goTo(Pos cell);

    /** 走到离珍珠点 range 格以内，能看清里面的珍珠。 */
    Job approach(Chamber c, double range);

    /** 刚被珍珠拉过来时人在水柱里，走出来站到边上。 */
    Job leaveChamber(Chamber c);

    /** 蹲到水柱边、瞄准、扔珍珠、后退。成功只代表扔出去了，稳不稳要另外盯着看。 */
    Job throwPearl(Chamber c);

    // ---- 看周围

    boolean inChamber(Chamber c);

    Chamber.View look(Chamber c);

    /** 我是不是站得离水柱太近，珍珠可能碰到我。 */
    default boolean crowding(Chamber c) {
        return false;
    }

    /** 水柱本身有没有毛病，让搬运号放不了珍珠（太浅、没有气泡）。没毛病或者看不到返回 null。 */
    default String flaw(Chamber c) {
        return null;
    }

    /** 机关里那颗珍珠现在的坐标，给人看的。没有返回空字串。 */
    default String pearlAt(Chamber c) {
        return "";
    }

    /** 机关里正好一颗珍珠时，它的编号。没有、不止一颗或者看不出来就返回空字串。用来确认一直是同一颗。 */
    default String pearlId(Chamber c) {
        return "";
    }

    /** 把机关里现在的珍珠记成“认得的”。 */
    void trust(Chamber c);

    List<Chest> doubleChestsNear(Pos center, int radius);

    List<Pos> shulkersNear(Pos center, int radius);

    List<Pos> enderChestsNear(Pos center, int radius);

    /** 这个半径里的区块是不是都加载出来了。没出来就去找箱子，会以为什么都没有。 */
    default boolean around(Pos center, int radius) {
        return true;
    }

    /** 从上次问到现在，点格子的情况，写进日志用。不知道就是空的。 */
    default String pulse() {
        return "";
    }

    // ---- 防着突发情况

    /** 看得见的、不认识的人叫什么。没有就是 null。 */
    default String stranger() {
        return null;
    }

    /** 你这一两分钟里碰过这个窗口的键盘或者鼠标：人就在旁边，正在用这个号。 */
    default boolean attended() {
        return false;
    }

    /** 另一个号在不在这个服务器上。看不出来就当它在。 */
    default boolean mate() {
        return true;
    }

    /** 还有多少血，满血 20。 */
    default double health() {
        return 20;
    }

    /** 从上一次问到现在，新受的伤。没受伤是 null。 */
    default Hurt hurt() {
        return null;
    }

    /** 马上就要出大事：掉进岩浆了，旁边的苦力怕要炸了。没有就是 null。 */
    default String peril() {
        return null;
    }

    /** 看得见的末影螨：最近的离我几格，身边有几只，咬一口掉几点血。 */
    record Mites(double near, int count, double bite) {
    }

    /** 没有末影螨是 null。 */
    default Mites mites() {
        return null;
    }

    /** 站在原地打死它们，附近一只都不剩了算成功。一直够不着、打太久算失败。 */
    default Job swat() {
        return null;
    }

    /** 被方块围住了，或者掉进坑里，走不出去。 */
    default boolean caged() {
        return false;
    }

    /** center 周围多少格以内，掉在地上的潜影盒，近的在前。 */
    default List<Drop> dropped(Pos center, double radius) {
        return List.of();
    }

    /** 走过去把地上那个捡起来。捡到了，或者它已经不在了，都算成功。 */
    default Job fetch(int id) {
        return null;
    }

    /** 走到离这里几格以内。 */
    default Job near(Pos p, double range) {
        return null;
    }

    /** 那个位置的床或者重生锚现在怎么样。床没了也会返回，flaw 写着没了；区块没加载出来返回 null。 */
    default Bed bed(Pos at) {
        return null;
    }

    /** 周围能在这个世界里复活的床。主世界只有床，地狱只有重生锚，近的在前。 */
    default List<Bed> beds(Pos center, int radius) {
        return List.of();
    }

    /** 走过去点一下床，把复活点换到这里。 */
    default Job claim(Pos bed) {
        return null;
    }

    /** 用身上的萤石给重生锚充电，充满或者用完为止。 */
    default Job charge(Pos anchor) {
        return null;
    }

    /** 身上有几块萤石。 */
    default int glow() {
        return 0;
    }

    default double dist(Pos p) {
        return p.dist(x(), y(), z());
    }
}
