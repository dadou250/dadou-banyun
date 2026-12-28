package dadou.banyun.flow;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.Msg;

import java.util.Random;

/**
 * 珍珠号：守在机关旁边，听到搬运号叫就拉珍珠，拉完把活板门恢复原样，再帮忙复核新放的珍珠。
 *
 * 有盖子的机关：先掀盖子，再点触发门。运行期间盖子一直掀着，搬运号才爬得出来、也扔得进新珍珠；
 * 全部结束后，原来盖着的再盖回去。
 *
 * 防拉错的办法：
 * 1. 只点选点时记下的那一块活板门，坐标对不上就不点。
 * 2. 拉之前核对告示牌还在、牌子上的字没变、活板门是待命状态、里面正好一颗珍珠。
 * 3. 珍珠也认“身份证”：只拉你选点时确认过的，或者亲眼看到搬运号扔的那一颗。
 * 4. 每一趟只拉一次，私信重复到达也不会再拉。
 * 任何一条不满足都不拉，并让两个号一起暂停。
 *
 * 新珍珠一放下，它就开始盯：搬运号去卸货的时候可能走远了看不见，它一直守在旁边，看得最清楚。
 * 中间换过一颗、机关动过，都要从头再盯。
 */
public final class PearlFlow {
    public enum Phase {
        OFF("没在运行"),
        STAND("走到合适的位置"),
        READY("待命，等搬运号叫"),
        PULL("核对机关"),
        SHUT("关活板门"),
        GONE("看珍珠有没有触发"),
        OPEN("重新打开活板门"),
        HOME("搬运号在家，守着机关"),
        VERIFY("复核新珍珠"),
        TIDY("把盖子盖回去");

        public final String label;

        Phase(String label) {
            this.label = label;
        }
    }

    /** 出了需要两个号一起停的问题。 */
    public interface Trouble {
        void raise(String code);
    }

    /** 珍珠不见了。搬运号要是已经不在服务器上，那是它掉线了：珍珠跟着它的存档走，它回来就又出现，不算丢。 */
    private void vanished(String code) {
        trouble.raise(g.mate() ? code : "LEFT");
    }

    private final Game g;
    private final Talk talk;
    private final Ui ui;
    private final Cfg c;
    private final Trouble trouble;
    private final Random rnd;

    public Chamber chamber;

    private Phase phase = Phase.OFF;
    private int t;
    private Game.Job job;
    private int trip;
    private int lastPulled;
    private int cycles;
    private int before;
    private boolean manual;
    /** 已经喊停，只差把活板门恢复原样。 */
    private boolean finishing;
    /** 恢复原样以后还要把盖子盖回去。 */
    private boolean tidy;
    private int missing;
    private int good;
    private int shutFor;
    private int nextIdle = 600;
    private boolean afterKill;
    /** 搬运号意外死了又复活的。这时机关里没有珍珠，说明刚才那颗白拉了。 */
    private boolean wasted;
    /** 还在走位时就收到了拉珍珠的指令，走到了再拉。 */
    private boolean queued;
    /** 看不到机关多久了。 */
    private int dark;
    private int pulls;
    /** 正在走回站的位置。 */
    private boolean returning;
    /** 走不回去的话，过多久再试。 */
    private int returnWait;
    /** 正在掀的是盖子，不是触发门。 */
    private boolean lifting;
    /** 盖子或触发门连着几次都恢复不了。 */
    private int jammed;
    /** 同一颗珍珠在水柱里稳稳待了多少刻，和它的编号。 */
    private double calm;
    private String calmId = "";
    /** 刚才盯住过一颗，现在看不见它多久了。 */
    private int lost;
    /** 搬运号已经去自杀了。这之后珍珠没了，多半是「死亡后珍珠消失」，等它复活报平安时再说。 */
    private boolean leaving;

    public PearlFlow(Game g, Talk talk, Ui ui, Cfg c, Trouble trouble, Random rnd) {
        this.g = g;
        this.talk = talk;
        this.ui = ui;
        this.c = c;
        this.trouble = trouble;
        this.rnd = rnd;
    }

    public Phase phase() {
        return phase;
    }

    public int pulls() {
        return pulls;
    }

    /** 继续运行时搬运号该从第几趟算起。 */
    public int nextTrip() {
        return lastPulled + 1;
    }

    /** 开始前检查，没问题返回 null，否则返回给人看的说明。 */
    public String problem() {
        if (chamber == null || chamber.door == null) return "还没选珍珠点。在面板的「准备」里点「选珍珠点」，再右键那个珍珠点的牌子";
        if (!g.ready()) return "还没进到世界里";
        Chamber.View v = g.look(chamber);
        if (!v.loaded()) return "看不到珍珠点，请站到机关旁边（" + chamber.door + "）";
        if (!v.signOk()) return "牌子不见了，或者字变了，请重新选珍珠点";
        if (!v.doorOk()) return "活板门不见了，请重新选珍珠点";
        if (g.dist(chamber.door) > 24) return "离珍珠点太远了，请站近一点";
        // 定好了站位的话，开始后会自己走过去，现在站得近没关系
        if (chamber.botStand == null && g.crowding(chamber)) return "你站得离水柱太近，新珍珠会砸到你。退开一格再开始";
        if (c.strict && v.pearls() > 1) return "机关里有 " + v.pearls() + " 颗珍珠，分不清是谁的。请清到只剩搬运号的那一颗";
        if (c.strict && v.known() < v.pearls()) return "机关里这颗珍珠不是你确认过的那颗。确定是搬运号的，就重新选一次珍珠点，核对坐标再确认";
        return null;
    }

    public boolean armed() {
        return chamber != null && g.ready() && g.look(chamber).pearls() > 0;
    }

    public void begin(boolean fresh) {
        if (fresh) {
            lastPulled = 0;
            pulls = 0;
        }
        manual = false;
        finishing = false;
        tidy = false;
        afterKill = false;
        wasted = false;
        dark = 0;
        jammed = 0;
        queued = false;
        calm = 0;
        lost = 0;
        leaving = false;
        cancel();
        // 已经在那一格也要走一遍：会挪到格子正中间，保证两块活板门都点得到
        to(chamber.botStand != null ? Phase.STAND : armed() ? Phase.READY : Phase.HOME);
    }

    /** 停下。如果触发门正关到一半，先把它恢复再停。over 表示整轮结束了，顺便把盖子盖回去。 */
    public void end(boolean over) {
        tidy |= over;
        if (phase == Phase.SHUT || phase == Phase.GONE || phase == Phase.OPEN) {
            finishing = true;
            if (phase != Phase.OPEN) {
                cancel();
                to(Phase.OPEN);
            }
            return;
        }
        if (phase == Phase.TIDY) return; // 正在盖盖子，让它盖完
        cancel();
        rest();
    }

    /** 收尾：需要的话先盖盖子，否则直接歇着。 */
    private void rest() {
        boolean lid = tidy && chamber != null && chamber.lidsShut && !chamber.lids.isEmpty() && g.ready() && g.look(chamber).loaded();
        tidy = false;
        to(lid ? Phase.TIDY : Phase.OFF);
    }

    /** 不在自动运行时，手动喊一声「拉珍珠」。 */
    public void pullByHand() {
        if (phase != Phase.OFF) {
            ui.warn("现在正忙着（" + phase.label + "），先不拉");
            return;
        }
        String p = problem();
        if (p != null) {
            ui.alarm("没拉：" + p);
            return;
        }
        manual = true;
        cycles = 0;
        to(Phase.PULL);
    }

    public boolean handles(Msg m) {
        return switch (m.kind()) {
            case "PULL", "HOLD", "ARRIVED", "CHECK", "LEAVING", "BACK" -> true;
            default -> false;
        };
    }

    public void got(Msg m) {
        int n = m.num(0, 0);
        switch (m.kind()) {
            case "PULL" -> {
                if (n <= lastPulled) {
                    talk.send("PULLFAIL", n, "REPEAT");
                } else if (phase == Phase.OFF) {
                    talk.send("PULLFAIL", n, "NOTRUN");
                } else if (phase == Phase.STAND) {
                    trip = n;
                    manual = false;
                    queued = true;
                } else if (phase == Phase.PULL || phase == Phase.SHUT || phase == Phase.GONE || phase == Phase.OPEN) {
                    // 正在拉，不重复
                } else {
                    trip = n;
                    manual = false;
                    cycles = 0;
                    ui.info("搬运号叫我拉珍珠（第 " + m.num(2, n) + " 趟，带了 " + m.arg(1) + " 盒）");
                    to(Phase.PULL);
                }
            }
            case "HOLD" -> {
                // 搬运号死了，或者血太少：现在拉，珍珠就白用掉了。已经关门的话来不及了
                queued = false;
                if (manual || phase != Phase.PULL && !(phase == Phase.SHUT && !job.late())) return;
                ui.warn("搬运号喊停，先不拉");
                cancel();
                to(Phase.READY);
            }
            case "ARRIVED" -> {
                leaving = false;
                ui.info("搬运号到家了");
            }
            case "CHECK" -> {
                trip = n;
                if (phase != Phase.OFF) to(Phase.VERIFY);
            }
            case "LEAVING" -> {
                leaving = true;
                ui.info("珍珠已放好，搬运号自杀回目标基地");
            }
            case "BACK" -> {
                if (phase == Phase.OFF) return;
                afterKill = m.num(1, 0) == 0;
                wasted = !afterKill;
                leaving = false;
                to(Phase.READY);
            }
            default -> {
            }
        }
    }

    public void tick() {
        if (phase == Phase.OFF) return;
        t++;
        switch (phase) {
            case STAND -> stand();
            case READY -> ready();
            case PULL -> pull();
            case SHUT -> shut();
            case GONE -> gone();
            case OPEN -> open();
            case HOME -> home();
            case VERIFY -> verify();
            case TIDY -> tidyUp();
            default -> {
            }
        }
    }

    /** 先站到定好的那一格：在那里触发门和盖子怎么开关都点得到，又不会挡着珍珠。 */
    private void stand() {
        if (job == null) job = g.goTo(chamber.botStand);
        Game.Job.State s = job.poll();
        if (s == Game.Job.State.RUNNING) return;
        if (s == Game.Job.State.FAILED) ui.warn("没走到定好的位置（" + job.why() + "），就在这里拉");
        if (g.crowding(chamber)) {
            trouble.raise("CROWD");
            return;
        }
        cycles = 0;
        to(queued ? Phase.PULL : armed() ? Phase.READY : Phase.HOME);
        queued = false;
    }

    /** 珍珠号自己不在机关旁边了（被踢回排队、被推走、死了）。 */
    private boolean blind(Chamber.View v) {
        dark = v.loaded() ? 0 : dark + 5;
        if (dark < 400) return !v.loaded();
        dark = 0;
        trouble.raise("UNLOADED");
        return true;
    }

    private void ready() {
        idle();
        keepDoor();
        if (t % 5 != 0) return;
        Chamber.View v = g.look(chamber);
        if (blind(v)) return;
        if (v.pearls() > 0) {
            missing = 0;
            if (t > 60) {
                afterKill = false;
                wasted = false;
            }
            return;
        }
        missing += 5;
        if (missing >= 60) vanished(wasted ? "WASTED" : afterKill ? "KILLED" : "GONE");
    }

    private void pull() {
        if (job != null) { // 正在掀盖子
            switch (job.poll()) {
                case OK -> {
                    job = null;
                    t = 0;
                }
                case FAILED -> {
                    ui.warn("盖子没掀开：" + job.why());
                    failPull("LID");
                }
                default -> {
                }
            }
            return;
        }
        String why = block();
        if (why != null) {
            // 给两秒缓冲，避免区块或实体刚好没同步
            if (t > 40) failPull(why);
            return;
        }
        if (t < 3) return;
        if (!g.look(chamber).lidsOpen()) {
            job = g.setLids(chamber, true);
            return;
        }
        String at = g.pearlAt(chamber);
        ui.info("核对通过，正在拉珍珠" + (at.isEmpty() ? "" : "（" + at + "）"));
        before = g.look(chamber).pearls();
        job = g.setDoor(chamber, !chamber.armedOpen);
        to(Phase.SHUT);
    }

    /** 不能拉的理由；可以拉返回 null。 */
    private String block() {
        Chamber.View v = g.look(chamber);
        if (!v.loaded()) return "UNLOADED";
        if (!v.signOk()) return "NOSIGN";
        if (!v.doorOk()) return "NODOOR";
        if (v.pearls() == 0) return "NOPEARL";
        if (c.strict && v.pearls() > 1) return "MANY";
        if (c.strict && v.known() < v.pearls()) return "OTHER";
        if (v.doorOpen() != chamber.armedOpen) return "DOORSTATE";
        return null;
    }

    private void shut() {
        switch (job.poll()) {
            case OK -> to(Phase.GONE);
            case FAILED -> {
                ui.warn("活板门没点成：" + job.why());
                failPull("CLICK");
            }
            default -> {
            }
        }
    }

    private void gone() {
        Chamber.View v = g.look(chamber);
        if (v.loaded() && v.pearls() < before) {
            if (++good < 3) return;
            pulls++;
            if (!manual) lastPulled = trip;
            to(Phase.OPEN);
        } else {
            good = 0;
            if (t > 30) {
                cycles++;
                to(Phase.OPEN);
            }
        }
    }

    private void open() {
        // 珍珠触发后稍等一下再开门，让传送先完成
        if (t < 6) return;
        if (job == null) job = g.setDoor(chamber, chamber.armedOpen);
        switch (job.poll()) {
            case OK -> {
                boolean pulled = g.look(chamber).pearls() < before;
                if (finishing) {
                    finishing = false;
                    manual = false;
                    rest();
                } else if (pulled || manual && cycles >= 3) {
                    if (manual) {
                        ui.info(pulled ? "珍珠拉好了，活板门已恢复" : "活板门已恢复，但珍珠没触发");
                        manual = false;
                        tidy = true;
                        rest();
                    } else {
                        lastPulled = trip;
                        calm = 0;
                        calmId = "";
                        lost = 0;
                        talk.send("PULLED", trip);
                        ui.info("珍珠拉好了，活板门已恢复");
                        to(Phase.HOME);
                    }
                } else if (cycles >= 3) {
                    failPull("STAYED");
                } else {
                    to(Phase.PULL);
                }
            }
            case FAILED -> {
                ui.warn("活板门没能恢复：" + job.why());
                if (manual || finishing) {
                    manual = false;
                    finishing = false;
                    to(Phase.OFF);
                } else failPull("REOPEN");
            }
            default -> {
            }
        }
    }

    private void home() {
        idle();
        keepDoor();
        if (phase != Phase.HOME) return;
        Chamber.View v = g.look(chamber);
        if (t % 5 == 0 && blind(v)) return;
        eye(v);
        // 盯住过的珍珠没了。搬运号可能在远处卸货看不见，由这边来喊停
        if (lost > 60 && !leaving) {
            lost = 0;
            vanished("MOVED");
        }
    }

    /** 每刻看一眼新珍珠：同一颗、机关待命，就接着数；有一样不对就从头数。 */
    private void eye(Chamber.View v) {
        boolean ok = v.loaded() && v.doorOk() && v.doorOpen() == chamber.armedOpen && (c.strict ? v.pearls() == 1 : v.pearls() >= 1);
        String id = ok ? g.pearlId(chamber) : "";
        if (ok && id.equals(calmId)) {
            calm += g.pace();
            lost = 0;
            return;
        }
        if (ok) {
            calmId = id;
            lost = 0;
        } else if (v.loaded() && v.pearls() == 0 && (calm > 20 || lost > 0)) lost++;
        calm = 0;
    }

    /**
     * 不在拉珍珠的时候，触发门必须待命、盖子必须掀着：搬运号要爬出来、要往里放珍珠，下一次也要靠它触发。
     * 没事就蹲在原地。搬运号路过会把人挤开，偏得多了就走回去，绝不能一点点被挤进别人的珍珠点。
     */
    private void keepDoor() {
        if (returnWait > 0) returnWait--;
        if (job != null) {
            Game.Job.State s = job.poll();
            if (s == Game.Job.State.RUNNING) return;
            if (s == Game.Job.State.FAILED) {
                ui.warn((returning ? "被挤开了，走不回站的位置：" : "活板门或盖子没能恢复：") + job.why());
                if (returning) returnWait = 1200;
                else if (++jammed >= 2) {
                    // 点不动就早点说。等搬运号装满了、喊拉珍珠了才发现，就白跑一趟
                    jammed = 0;
                    trouble.raise(lifting ? "LID" : "CLICK");
                    return;
                }
            } else if (!returning) jammed = 0;
            job = null;
            returning = false;
            shutFor = 0;
        }
        g.guard();
        if (t % 5 != 0) return;
        if (chamber.botStand != null && returnWait == 0 && g.ready() && g.dist(chamber.botStand) > 0.65) { // 偏了四成格以上
            returning = true;
            job = g.goTo(chamber.botStand);
            return;
        }
        Chamber.View v = g.look(chamber);
        boolean lid = !v.lidsOpen();
        if (v.loaded() && v.doorOk() && (lid || v.doorOpen() != chamber.armedOpen)) {
            shutFor += 5;
            // 先掀盖子，才点得到下面那块
            if (shutFor >= 40) {
                lifting = lid;
                job = lid ? g.setLids(chamber, true) : g.setDoor(chamber, chamber.armedOpen);
            }
        } else {
            shutFor = 0;
        }
    }

    /** 结束后把盖子盖回去。水柱里还有人就先等等，十五秒还没走就算了。 */
    private void tidyUp() {
        if (job != null) {
            Game.Job.State s = job.poll();
            if (s == Game.Job.State.RUNNING) return;
            if (s == Game.Job.State.FAILED) ui.warn("盖子没盖上：" + job.why());
            to(Phase.OFF);
            return;
        }
        Chamber.View v = g.look(chamber);
        if (!v.loaded() || t > 300) {
            if (v.loaded()) ui.info("水柱里一直有人，盖子先不盖了");
            to(Phase.OFF);
        } else if (v.clear() && t > 20) job = g.setLids(chamber, false);
    }

    private void verify() {
        g.guard();
        Chamber.View v = g.look(chamber);
        eye(v);
        if (c.strict && v.pearls() > 1) {
            talk.send("PEARLBAD", trip, "MANY");
            to(Phase.HOME);
            return;
        }
        boolean ok = v.loaded() && v.doorOk() && v.doorOpen() == chamber.armedOpen && v.pearls() >= 1;
        if (ok) {
            missing = 0;
            if (calm >= c.watch) {
                g.trust(chamber);
                talk.send("PEARLOK", trip);
                ui.info("新珍珠复核通过，在水柱里待得很稳");
                to(Phase.HOME);
            }
        } else {
            if (++missing >= 60) {
                talk.send("PEARLBAD", trip, !v.loaded() ? "UNLOADED" : v.pearls() == 0 ? "MOVED" : "DOORSTATE");
                to(Phase.HOME);
            }
        }
    }

    private void failPull(String why) {
        String code = wasted && why.equals("NOPEARL") ? "WASTED" : why;
        ui.alarm("没拉珍珠：" + Codes.text(code));
        if (manual) {
            manual = false;
            to(Phase.OFF);
            return;
        }
        talk.send("PULLFAIL", trip, code);
        to(armed() ? Phase.READY : Phase.HOME);
    }

    private void idle() {
        if (--nextIdle > 0) return;
        nextIdle = 700 + rnd.nextInt(500);
        g.idle();
    }

    private void cancel() {
        if (job != null) job.cancel();
        job = null;
        returning = false;
    }

    private void to(Phase p) {
        phase = p;
        t = 0;
        good = 0;
        missing = 0;
        shutFor = 0;
        if (p != Phase.SHUT) cancel();
        if (p == Phase.OFF) g.halt();
    }
}
