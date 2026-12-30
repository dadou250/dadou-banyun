package dadou.pushui.core;

/**
 * 铺水的流程要用到的游戏功能。真的游戏里一个写法（mc 包），测试里另一个写法，流程本身是同一份代码。
 * 长度单位是格，时间单位是刻（一秒 20 刻）。
 */
public interface Game {
    /** 一格里有什么。 */
    enum Cell {
        /** 空的，能走也能放东西。 */
        AIR,
        /** 水源，能装进桶。 */
        SOURCE,
        /** 流动的水，会推人。 */
        FLOW,
        /** 完整的方块，能站也能挡。 */
        SOLID,
        /** 别的东西：火把、半砖、岩浆…… 不碰。 */
        JUNK,
        /** 还没加载。 */
        UNKNOWN
    }

    enum Item { NONE, WATER, EMPTY, BLOCK, APPLE, SWORD, PICK, OTHER }

    /** 往悬空的格子放黑曜石的几种放法。服务器认哪种要试了才知道。 */
    enum Way {
        /** 先换到副手再放。2b2t 这类服务器上隔空放一般用这个。 */
        SWAP("换副手放"),
        /** 点路边那块黑曜石朝外的侧面。 */
        SIDE("贴着侧面放"),
        /** 直接点那一格。 */
        PLAIN("直接放");

        public final String cn;

        Way(String cn) {
            this.cn = cn;
        }
    }

    int tick();

    Cell at(int x, int y, int z);

    /** 这一格是不是黑曜石。挡路的要是黑曜石才挖，别的方块不动。 */
    boolean obsidian(int x, int y, int z);

    // ------------------------------------------------------------------ 自己

    double x();

    double y();

    double z();

    double vx();

    double vy();

    double vz();

    boolean ground();

    /** 身体碰到水了。 */
    boolean wet();

    double health();

    /** 金心。 */
    double shield();

    float yaw();

    float pitch();

    /** 正在吃东西、拉弓之类的，不管是谁让他吃的。 */
    boolean using();

    // ------------------------------------------------------------------ 周围

    /** 发出去到收到回应要几刻，往多里算。 */
    int ping();

    /** 发出去的动作服务器全部回过话以后，又过了几刻。还有没回的就是 0。 */
    int quiet();

    /** 还没等到回话的动作里，最早的那个是哪一刻发的。都回过话了就是 -1。 */
    int oldest();

    /** 服务器好一会儿没动静了，或者开着箱子之类的界面，这时候什么都别做。 */
    boolean stuck();

    /** 天黑，或者打雷，会刷怪。 */
    boolean dark();

    /** 最近的会打人的怪离多远，没有就是一个很大的数。 */
    double danger();

    /** 那只怪在哪。没有怪的时候不要问。 */
    double dangerX();

    double dangerZ();

    // ------------------------------------------------------------------ 背包。0 到 8 是快捷栏，9 到 35 是背包

    Item item(int slot);

    int count(int slot);

    int hand();

    // ------------------------------------------------------------------ 动手

    /** 转头。马上就转，这一刻结束时发给服务器。 */
    void look(float yaw, float pitch);

    /** 往这个方向走一刻；第二个方向用来修正，可以没有。两个都没有就是站住。 */
    void walk(Dir way, Dir fix, boolean sneak, boolean jump);

    /** 手里换成快捷栏的这一格。 */
    void hold(int slot);

    /** 用手里的东西（倒水、装水）。 */
    void use();

    /** 背包里这一格和快捷栏那一格对换。 */
    void swap(int slot, int hotbar);

    /** 用手里的方块填上这一格。face 是从旁边哪个方向的方块上长出来的：那块在 (x-face, y, z-face)。没有就传 null。 */
    void place(int x, int y, int z, Dir face, Way way);

    /** 用手里的镐挖这一格，要每一刻都叫，停一刻就得从头挖。 */
    void dig(int x, int y, int z);

    /** 开始吃手里的东西，要一直按着；false 是松手。 */
    void eat(boolean on);

    /** 有怪过来了，把光环打开。 */
    void fight();

    /** 够得着最近的那只怪就转过去砍一下，够不着就什么都不做。 */
    void hit();

    /** 下线。 */
    void quit(String why);

    // ------------------------------------------------------------------ 说话

    void say(String text);

    void warn(String text);

    /** 只写进日志，不在聊天栏说。 */
    void log(String text);
}
