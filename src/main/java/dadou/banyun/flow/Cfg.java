package dadou.banyun.flow;

/** 可调的参数，单位都是游戏刻（20 刻 = 1 秒）或格。 */
public class Cfg {
    /** 一口气点完：一刻里能点几下就点几下，只受 {@link Quota} 管。关掉就是一格一格点，隔多久看下面那个数。 */
    public boolean burst = true;
    /** 一小段时间里最多点几下。因为点太快被踢过的话，会自己调低。 */
    public int most = Quota.FULL;
    /** 一格一格点的时候，每点一次格子隔几刻。 */
    public int click = 3;
    /** 要等服务器确认的时候，安静多少刻才算没被退回来。 */
    public int confirm = 12;
    /** 传送或复活后，区块都出来了也至少先等几刻。 */
    public int settle = 10;
    /** 珍珠扔出去后要连续盯多少刻才算稳。两个号各盯各的，都要盯够。 */
    public int watch = 120;
    /** 用不用末影箱。 */
    public boolean useEnder = true;
    /** 到家先放珍珠，再卸货：卸货的时候两个号一直盯着它。背包要留一格拿珍珠。关掉就是先卸货、最后放珍珠。 */
    public boolean pearlFirst = true;
    /** 找末影箱的半径。 */
    public int enderRadius = 32;
    /** 自己基地自动找大箱子的半径。 */
    public int homeRadius = 32;
    /** 找放珍珠的潜影盒的半径。 */
    public int pearlBoxRadius = 20;
    /** 离选中的箱子多近算在目标基地。 */
    public int sourceRange = 128;
    /** 全部搬完后留在自己基地；关掉则再自杀回目标基地。 */
    public boolean stayAtEnd = true;
    /** 结束检测：拿空的箱子最后再开一遍，确认真的一盒不剩才收工。 */
    public boolean recheck = true;
    /** 防拉错：机关里必须正好一颗、而且是认得的珍珠才拉。 */
    public boolean strict = true;
    /** 水柱浅也照扔：算出来珍珠会砸到水底也不拦着。平时关着。 */
    public boolean shallowOk = false;
    /** 被人打了，回家躲多少分钟再去。连着几次都被打的话，一次比一次躲得久。 */
    public int hide = 10;
    /** 连着几次被打回家、或者连着死几次，就停下来等你。 */
    public int tries = 3;
    /** 血少于这么多就回家，满血是 20。被珍珠拉一下要掉 5 点，路上还可能再挨一下，所以要留够。0 是都不管：被人打、苦力怕、岩浆也不管。 */
    public int blood = 14;
    /** 目标基地脚边有末影螨，先打死它再搬。 */
    public boolean swat = true;
    /** 珍珠号选好的放货箱子，从第一个选中的开始放，放满一个再放下一个。关掉就是哪个近放哪个。 */
    public boolean inOrder = true;
    /** 离开目标基地前看一眼复活的那张床。 */
    public boolean bed = true;
    /** 床不能用、旁边又没有备用的：站在原地等你来弄。关掉就是带着货回家停下，但那样你得自己再把它带过去。 */
    public boolean stay = true;
    /** 掉在地上的潜影盒也捡。意外死了以后回去捡，也归它管。 */
    public boolean fetch = true;
    /** 掉线停下来的，回来以后自己接着搬。 */
    public boolean rejoin = true;
    /** 珍珠盒里剩下不到几颗就提醒。 */
    public int stock = 5;
    /** 值钱的先搬：开工先把选中的箱子都打开看一眼（只看不拿），然后从最值钱的箱子搬起（看的是箱子里平均每盒值多少，不是盒数）。关着就照老样子，从近的搬起。 */
    public boolean rich = false;
    /** 全部搬完以后，两个号都关掉游戏。哪个号打开了都算。 */
    public boolean quit = false;
    /** 附近来了不认识的人怎么办：0 不管，被打了才回家躲；1 回家放好货、放好珍珠，再两个号都退出；2 两个号马上退出。 */
    public int foe = 1;
    /** 这一轮老是对不上数，先一格一格点。不存盘。 */
    public transient boolean tame;
    /** 网络来回一趟要几刻。按游戏里显示的延迟自动算，不用你填，也不存盘。0 就是还不知道。 */
    public transient int lag;

    /** 现在是不是一口气点完。 */
    boolean rush() {
        return burst && !tame;
    }

    /** 要等服务器确认时，安静多少刻才算完：你填的那个数，和「来回一趟再多一点」，哪个大用哪个。 */
    int calm() {
        return Math.max(confirm, Math.min(80, lag + 6));
    }

    /** 防止参数被改到离谱的值。 */
    public void clamp() {
        click = in(click, 1, 20);
        most = in(most, 20, 76);
        foe = in(foe, 0, 2);
        confirm = in(confirm, 4, 60);
        settle = in(settle, 4, 200);
        watch = in(watch, 60, 600);
        enderRadius = in(enderRadius, 4, 64);
        homeRadius = in(homeRadius, 4, 64);
        pearlBoxRadius = in(pearlBoxRadius, 3, 32);
        sourceRange = in(sourceRange, 32, 256);
        hide = in(hide, 1, 120);
        tries = in(tries, 1, 20);
        blood = in(blood, 0, 18);
        stock = in(stock, 0, 64);
    }

    private static int in(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
