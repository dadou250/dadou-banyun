package dadou.banyun.flow;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Link;
import dadou.banyun.core.Msg;
import dadou.banyun.core.Pos;
import dadou.banyun.core.Whisper.Order;

import java.util.List;
import java.util.Random;

/**
 * 一个账号这边的总控：开始、暂停、继续、停止，以及和另一个号保持同步。
 * 珍珠号是主：开始和继续都由它检查后通知搬运号；暂停和停止两边谁发都行，另一边立刻跟着停。
 */
public final class Session implements MoverFlow.Out, PearlFlow.Trouble {
    public enum Role {
        NONE("还没选"),
        PEARL("触发珍珠账号"),
        MOVER("搬运物资账号");

        public final String label;

        Role(String label) {
            this.label = label;
        }
    }

    public enum State {
        IDLE("没在运行"),
        STARTING("正在叫醒另一个号"),
        RUNNING("运行中"),
        PAUSED("已暂停");

        public final String label;

        State(String label) {
            this.label = label;
        }
    }

    public interface Hooks {
        void homeChests(List<Chest> list);

        /** 搬运号是在哪张床上复活的。 */
        default void bed(Pos at) {
        }

        /** 过几秒就要关游戏了，说一声。 */
        default void parting(String why, int seconds) {
        }

        void changed();
    }

    private final Game g;
    private final Talk talk;
    private final Ui ui;
    private final Cfg c;
    private final Hooks hooks;
    private final Random rnd;

    public final PearlFlow pearl;
    public final MoverFlow mover;

    private Role role = Role.NONE;
    private State state = State.IDLE;
    private String reason = "";
    private String goId;
    private String askId;
    private boolean freshGo;
    private int waiting;
    private boolean wasPaused;
    /** 已经为「会掉线」拦过一次了。 */
    private boolean risky;
    /** 是因为掉线才停的：两个号都回来以后，自己接着跑。 */
    private boolean auto;
    /** 还要等几刻才试着接着跑；已经试过几次不成了。 */
    private int autoIn, autoTries;
    /** 这一次开始是自己接着跑的，没成也不吵你。 */
    private boolean quiet;
    /** 多久没有另一个号的动静了；多久不在自己该在的地方了。 */
    private int apart, adrift;
    /** 连着几次都是一自杀就掉线。 */
    private int dropped;
    /** 自己接着跑之前，是为什么停着的。没跑成的话还写它。 */
    private String was = "";
    /** 是你自己按的暂停：人就在旁边，说不定正拿着这个号在用，什么都不动。 */
    private boolean byHand;
    private int nextIdle = 800;
    /** 马上要退出游戏了，因为什么。不退就是 null。 */
    private String bye;
    /** 说要退到现在多少刻了，至少等多少刻；告诉另一个号的那句话。 */
    private int byeFor, byeAt;
    private String byeId;

    /** 搬完以后等这么多刻再退，你在旁边的话来得及喊停；来了人就只等把话说完。最多等多久。 */
    private static final int CALM_BYE = 300, SOFT_BYE = 40, FAST_BYE = 10, LAST_BYE = 200;
    /** 你喊过「先别退」，或者正在用另一个号：下一次跑起来以前，停着的时候来了人也不退。 */
    private boolean excused;
    /** 掉线回来以后，要连着这么多刻都好好的才接着跑；没成的话隔这么久再试；最多试几次。 */
    private static final int SURE = 100, AGAIN = 600, TRIES = 10;
    /** 另一个号的游戏没动静这么多刻，就当它没了；不在自己该在的地方这么多刻，就当是被送去排队了。 */
    private static final int GONE = 200, ADRIFT = 40;

    public Session(Game g, Talk talk, Ui ui, Cfg c, Hooks hooks, Random rnd) {
        this.g = g;
        this.talk = talk;
        this.ui = ui;
        this.c = c;
        this.hooks = hooks;
        this.rnd = rnd;
        this.pearl = new PearlFlow(g, talk, ui, c, this, rnd);
        this.mover = new MoverFlow(g, talk, ui, c, this, rnd);
    }

    public Role role() {
        return role;
    }

    public void role(Role r) {
        if (r == role) return;
        if (state != State.IDLE) stop(true);
        role = r;
        hooks.changed();
    }

    public State state() {
        return state;
    }

    public String reason() {
        return reason;
    }

    /** 现在停着，而且是你自己叫停的（按键、面板、手机），不是出了问题停下来的。 */
    public boolean byHand() {
        return state == State.PAUSED && byHand;
    }

    public boolean running() {
        return state == State.RUNNING;
    }

    /** 当前在做什么，给面板和状态栏显示。 */
    public String doing() {
        return switch (state) {
            case IDLE -> pearl.phase() != PearlFlow.Phase.OFF ? pearl.phase().label : state.label;
            case STARTING -> state.label;
            case PAUSED -> "已暂停：" + reason;
            case RUNNING -> role == Role.PEARL ? pearl.phase().label
                : "第 " + mover.round() + " 趟：" + mover.phase().label + (mover.waiting().isEmpty() ? "" : "（" + mover.waiting() + "）");
        };
    }

    /** 是掉线停下来的，正等着两个号都回来。 */
    public boolean returning() {
        return state == State.PAUSED && auto;
    }

    /** 上次搬到一半，游戏突然没了：停在那里，等你说继续。 */
    public void restore(int moved, int trips, List<Chest> emptied) {
        if (state != State.IDLE || role != Role.MOVER) return;
        mover.recall(moved, trips, emptied);
        state = State.PAUSED;
        reason = "上次搬到一半游戏就关了，已经搬了 " + moved + " 盒。两个号都站好以后点继续，会接着搬";
        hooks.changed();
    }

    public void chamber(Chamber ch) {
        pearl.chamber = ch;
        mover.chamber = ch;
    }

    // ------------------------------------------------------------------ 你下的命令

    public void order(Order o) {
        if (bye != null && o != Order.PULL) {
            stay();
            auto = false; // 等你自己点继续
            talk.send("STAY");
            ui.info("好，先不退出了");
            if (o == Order.STOP || o == Order.PAUSE) return;
        }
        if (o != Order.PULL) {
            quiet = false;
            auto = false;
            autoTries = 0;
        }
        switch (o) {
            case START -> start(true);
            case RESUME -> start(false);
            case PAUSE -> {
                if (state == State.RUNNING || state == State.STARTING) pause("USER", "手动暂停", true);
                else ui.info(state == State.PAUSED ? "本来就是暂停状态" : "现在没在运行");
            }
            case STOP -> {
                boolean was = state != State.IDLE;
                stop(true);
                ui.info(was ? "两个号都停下了" : "已停止（两个号都通知了）");
            }
            case PULL -> pull();
        }
    }

    private void start(boolean fresh) {
        if (state == State.RUNNING) {
            ui.info("已经在运行了");
            return;
        }
        if (role == Role.NONE) {
            ui.alarm("先给这个号选模式：触发珍珠账号，还是搬运物资账号");
            return;
        }
        // 暂停中又喊开始，当作继续，免得把已经记住的箱子状态清掉
        boolean f = fresh && state != State.PAUSED;
        if (role == Role.MOVER) {
            String p = mover.problem();
            if (p == null) p = risk();
            if (p != null) {
                if (!quiet) ui.alarm("还不能开始：" + p);
                return;
            }
            if (state != State.STARTING) wasPaused = state == State.PAUSED;
            state = State.STARTING;
            waiting = 0;
            was = reason;
            reason = "";
            goId = null;
            talk.renew();
            askId = talk.send("ASK", quiet ? "AUTO" : f ? "START" : "RESUME");
            if (!quiet) ui.info("正在叫珍珠号一起" + (f ? "开始" : "继续"));
            hooks.changed();
            return;
        }
        String p = pearl.problem();
        // 水柱太浅、没有气泡这种毛病，跑到放珍珠那一步才停就晚了，开始前先说
        if (p == null && g.flaw(pearl.chamber) != null) p = "搬运号在这个珍珠点放不了珍珠。" + g.flaw(pearl.chamber);
        if (p != null) {
            // 接着跑的时候，珍珠号可能还在排队、还没走回机关旁边：说一声「再等等」就行
            boolean soon = !fresh && pearl.chamber != null && (!g.ready() || !g.look(pearl.chamber).loaded() || g.dist(pearl.chamber.door) > 24);
            if (!quiet) ui.alarm("还不能开始：" + p);
            quiet = false;
            talk.send("NOGO", soon ? "WAIT" : "珍珠号：" + p);
            return;
        }
        boolean ender = !g.enderChestsNear(pearl.chamber.door, c.enderRadius).isEmpty();
        freshGo = f;
        int next = f ? 1 : pearl.nextTrip();
        askId = null;
        talk.renew();
        goId = talk.send("GO", f ? 1 : 0, next, ender ? 1 : 0, pearl.armed() ? 1 : 0);
        if (state != State.STARTING) wasPaused = state == State.PAUSED;
        state = State.STARTING;
        waiting = 0;
        reason = "";
        if (!quiet) ui.info("正在叫搬运号一起" + (f ? "开始" : "继续"));
        hooks.changed();
    }

    private void pull() {
        if (role == Role.PEARL) {
            if (state == State.RUNNING) ui.warn("自动运行中，珍珠由流程自己拉，不用手动喊");
            else pearl.pullByHand();
        } else if (role == Role.MOVER) {
            if (state == State.RUNNING) ui.warn("自动运行中，到时候会自己叫珍珠号");
            else {
                talk.send("HAND");
                ui.info("已经叫珍珠号拉珍珠");
            }
        }
    }

    // ------------------------------------------------------------------ 状态切换

    private void run(boolean fresh, int next, boolean ender) {
        talk.renew();
        state = State.RUNNING;
        reason = "";
        goId = null;
        askId = null;
        apart = 0;
        adrift = 0;
        excused = false;
        if (role == Role.PEARL) pearl.begin(fresh);
        else {
            if (auto) mover.keep();
            mover.begin(fresh, next, ender);
        }
        ui.info(auto || quiet ? "两个号都回来了，自己接着搬" : fresh ? "开始运行" : "继续运行");
        if (auto && role == Role.MOVER) ui.phone("又开始搬了", "两个号都回来了，已经自己接着搬");
        auto = false;
        quiet = false;
        autoTries = 0;
        hooks.changed();
    }

    /** 两个号一起暂停。tell 表示要不要通知对方。 */
    public void pause(String code, String text, boolean tell) {
        pause(code, text, tell, true);
    }

    /** @param mine 是这边先发现的。两边都会停，只由先发现的那边发一条到手机 */
    private void pause(String code, String text, boolean tell, boolean mine) {
        if (state == State.IDLE) return;
        if (state == State.PAUSED) {
            if (!code.equals("USER") && !code.equals("LEFT") && !tell) reason = text;
            if (code.equals("USER")) auto = false;
            return;
        }
        // 正要回家放好货就退出，半路却做不下去了：不等了，直接退
        if (role == Role.MOVER && !mover.leaving().isEmpty() && !code.equals("USER") && !code.equals("QUIT")) {
            leave(mover.leaving() + "。没等到把货放好：" + text);
            return;
        }
        auto = c.rejoin && code.equals("LEFT") && (state == State.RUNNING || wasPaused && quiet);
        autoIn = SURE;
        byHand = code.equals("USER");
        state = State.PAUSED;
        reason = text;
        goId = null;
        askId = null;
        pearl.end(false);
        mover.end(false);
        talk.forget();
        if (tell) talk.send("PAUSE", code);
        if (code.equals("USER")) ui.info("已暂停，两个号都停了。发 resume 或点「继续」接着跑");
        else if (!code.equals("QUIT")) ui.alarm("已暂停：" + text + (auto ? "。两个号都回来以后会自己接着搬" : ""));
        if (mine && !code.equals("USER")) ui.phone(auto ? "掉线了" : "停下来了", text + (auto ? "。回来以后会自己接着搬" : ""));
        hooks.changed();
    }

    public void stop(boolean tell) {
        boolean over = state != State.IDLE && role == Role.PEARL;
        auto = false;
        quiet = false;
        state = State.IDLE;
        reason = "";
        goId = null;
        askId = null;
        pearl.end(over);
        mover.end(true);
        talk.forget();
        if (tell) talk.send("STOP");
        hooks.changed();
    }

    // ------------------------------------------------------------------ 收到对方的话

    public void got(Msg m) {
        // 搬运号已经跑起来并开始说话了，说明它同意了，这边立刻跟上
        if (state == State.STARTING && role == Role.PEARL && goId != null && pearl.handles(m)) run(freshGo, 1, false);
        switch (m.kind()) {
            case "ASK" -> {
                if (role != Role.PEARL) {
                    talk.send("NOGO", "ROLE");
                    return;
                }
                if (state == State.RUNNING) {
                    // 搬运号重启过又来喊继续：重新带上它
                    pearl.end(false);
                    state = State.PAUSED;
                } else if (m.arg(0).equals("AUTO") && state == State.PAUSED && !auto) {
                    talk.send("NOGO", "HELD"); // 这边不是因为掉线停的，不能自己跑起来
                    return;
                }
                quiet = m.arg(0).equals("AUTO");
                start(m.arg(0).equals("START"));
            }
            case "GO" -> {
                if (role != Role.MOVER) {
                    talk.send("NOGO", "ROLE");
                    return;
                }
                go(m);
            }
            case "NOGO" -> {
                String why = Codes.text(m.arg(0));
                if (state != State.IDLE) {
                    pearl.end(false);
                    mover.end(false);
                    back("还不能继续：" + why);
                }
                boolean mine = quiet && auto;
                quiet = false;
                if (m.arg(0).equals("WAIT") && hopeful()) {
                    if (!mine) await(why);
                } else if (m.arg(0).equals("LATER")) {
                    ui.info(why);
                } else if (!mine) {
                    ui.alarm("没能开始。" + why);
                } else {
                    if (m.arg(0).equals("HELD")) autoTries = TRIES;
                    stumbled(why);
                }
                hooks.changed();
            }
            case "ASLEEP" -> {
                // 珍珠号没在跑：它的游戏多半重开过。带上它接着跑
                if (role == Role.MOVER && state == State.RUNNING) pause("LEFT", "珍珠号没在跑，它的游戏可能重开过", false);
            }
            case "PAUSE" -> {
                if (state != State.IDLE) pause(m.arg(0), (m.arg(0).equals("USER") ? "" : "对方通知，") + Codes.text(m.arg(0)), false, false);
            }
            case "STOP" -> {
                boolean was = state != State.IDLE;
                stop(false);
                if (was) ui.info("对方喊停，两个号都停下了");
            }
            case "DONE" -> {
                stop(false);
                ui.alarm("搬运号说：" + (m.arg(0).equals("1") ? "全部搬完了" : "结束了") + "，共搬 " + m.arg(1) + " 盒，" + m.arg(2) + " 趟");
                if (m.arg(3).equals("1")) part("全部搬完了", CALM_BYE);
                else if (c.quit) { // 只在这个号上打开了，也算两个号的
                    part("全部搬完了", CALM_BYE);
                    byeId = talk.send("QUIT", "DONE");
                }
            }
            case "QUIT" -> {
                String why = m.arg(0).equals("DONE") ? "全部搬完了" : Codes.text(m.arg(0));
                boolean calm = m.arg(0).equals("DONE"), soft = m.arg(1).equals("1");
                if (excused || soft && g.attended()) { // 你刚喊过别退；或者本来就停着，你又正在用这个号：谁都不退
                    if (!excused) ui.warn("另一个号说：" + why + "。你正在用这个号，先不退出");
                    excused = true;
                    talk.send("STAY");
                    return;
                }
                if (state == State.RUNNING || state == State.STARTING) pause("QUIT", why, false, false);
                if (bye != null) return;
                if (!calm) ui.alarm("另一个号说：" + why + "。两个号马上退出游戏");
                part(why, calm ? CALM_BYE : soft ? SOFT_BYE : FAST_BYE);
            }
            case "STAY" -> {
                if (bye != null) ui.info("另一个号说先不退出了");
                stay();
            }
            case "HAND" -> {
                if (role == Role.PEARL) pull();
            }
            default -> {
                if (role == Role.PEARL && pearl.handles(m)) {
                    // 没在运行时也要回话，免得搬运号干等
                    if (state == State.RUNNING) pearl.got(m);
                    else talk.send("ASLEEP");
                } else if (role == Role.MOVER && mover.handles(m) && state == State.RUNNING) mover.got(m);
            }
        }
    }

    // ------------------------------------------------------------------ 退出游戏

    /** 两个号都退出游戏，关掉就不会自己连回来。回来以后点继续，会接着搬。 */
    @Override
    public void leave(String why) {
        leave(why, false);
    }

    /**
     * 你在手机上叫两个号退出。
     *
     * @param home 搬运号正在外面的话，先把手上这一趟送回家再退，货不会留在半路。做不到就马上退
     * @return 是不是要先回家
     */
    public boolean quit(String why, boolean home) {
        if (bye != null) return false;
        if (home && state == State.RUNNING && role == Role.MOVER && mover.retreat(why, true)) return true;
        leave(why, false);
        return false;
    }

    /** @param soft 本来就停着：多等一会儿，你要是正在用另一个号，就不退了 */
    private void leave(String why, boolean soft) {
        if (bye != null) return;
        if (state == State.RUNNING || state == State.STARTING) pause("QUIT", why, false, false);
        talk.renew();
        byeId = talk.send("QUIT", why, soft ? 1 : 0);
        ui.alarm(why + "。两个号马上退出游戏");
        last = why + "。" + (role == Role.MOVER ? "一共搬了 " + mover.moved() + " 盒。" : "") + "不会自己连回来。你回来以后两个号都进服，点继续就接着搬";
        if (!soft) farewell(); // 停着的时候可能会作罢，真的要关了再发
        part(why, soft ? SOFT_BYE : FAST_BYE);
    }

    /** 发到手机上的最后一句。发过了就是 null。 */
    private String last;

    private void farewell() {
        if (last != null) ui.phone("两个号都退出了", last);
        last = null;
    }

    private void part(String why, int wait) {
        bye = why;
        byeFor = 0;
        byeAt = wait;
        if (wait > 20) hooks.parting(why, wait / 20);
        hooks.changed();
    }

    private void stay() {
        bye = null;
        byeId = null;
        last = null;
        excused = true;
        hooks.changed();
    }

    /** 马上要退出游戏了，因为什么。不退就是 null。 */
    public String parting() {
        return bye;
    }

    /** 还有几秒退出。 */
    public int partingIn() {
        return Math.max(0, (byeAt - byeFor + 19) / 20);
    }

    /** 每刻问一次，没进服的时候也要问。该关游戏了就返回 true：话已经送到另一个号了，活板门、盖子也都恢复原样了。 */
    public boolean goodbye() {
        if (bye == null) return false;
        byeFor++;
        if (byeFor < byeAt) return false;
        boolean told = byeId == null || !talk.near() || talk.fate(byeId) != Link.Fate.WAITING; // 另一个号的游戏没开着，就不用等它
        if ((!told || pearl.phase() != PearlFlow.Phase.OFF) && byeFor < byeAt + LAST_BYE) return false;
        farewell();
        return true;
    }

    /** 附近来了不认识的人。在目标基地就先回家放好货再退；家里来了人，两个号都马上退。 */
    private void watchOut() {
        if (c.foe == 0 || bye != null || elsewhere()) return;
        String who = g.stranger();
        if (who == null) return;
        String why = "看到不认识的人 " + who;
        if (state == State.RUNNING && role == Role.MOVER && c.foe == 1 && mover.retreat(why)) return;
        leave(why + (role == Role.PEARL || !mover.farFromHome() ? "，在自己基地" : "，在目标基地"), state != State.RUNNING);
    }

    /** 不在自己该在的地方：被送去排队了，或者复活到了出生点。那里的人不算。 */
    private boolean elsewhere() {
        if (role == Role.MOVER) return !mover.based();
        Chamber ch = pearl.chamber;
        return ch == null || ch.door == null || !g.ready() || !ch.dim.equals(g.dim()) || g.dist(ch.door) > 64;
    }

    /** 会让搬运号掉线的功能只拦一次：你看过以后再点一次开始，就照你的意思走。 */
    private String risk() {
        String s = g.risk();
        boolean first = s != null && !risky;
        risky = s != null;
        return first ? s : null;
    }

    /** 不等了：不会再自己接着跑，等你来点继续。 */
    public void giveUp(String why) {
        auto = false;
        if (state != State.PAUSED) return;
        reason = why;
        hooks.changed();
    }

    /** 掉线停下来的，两边都回到原来的地方、好好待了几秒，就接着跑。由搬运号这边来喊。 */
    private void comeBack() {
        if (!talk.near() || mover.problem() != null) {
            autoIn = SURE;
            return;
        }
        if (--autoIn > 0) return;
        autoIn = AGAIN << Math.min(autoTries, 5); // 没成的话一次比一次等得久，免得刷屏
        quiet = true;
        start(false);
    }

    /** 搬运号停着，另一个号还没到位：等它到了自己接着跑，不用你再点一次。 */
    private boolean hopeful() {
        return role == Role.MOVER && state == State.PAUSED && c.rejoin;
    }

    private void await(String why) {
        auto = true;
        autoIn = AGAIN;
        reason = why + "。两个号都到位以后会自己接着搬";
        ui.info(reason);
    }

    /** 自己接着跑没成。多试几次还不行，就叫你来看。 */
    private void stumbled(String why) {
        reason = "掉线回来以后没能自己接着搬：" + why;
        if (++autoTries < TRIES) return;
        auto = false;
        ui.alarm("已暂停：" + reason);
        ui.phone("停下来了", reason);
    }

    /** 没能开始：原来是暂停就退回暂停，原来是空闲就退回空闲。 */
    private void back(String why) {
        state = wasPaused ? State.PAUSED : State.IDLE;
        reason = !wasPaused ? "" : auto && !was.isEmpty() ? was : why;
        goId = null;
        askId = null;
    }

    private void go(Msg m) {
        String p = mover.problem();
        boolean armed = m.num(3, 0) == 1;
        if (p == null && !armed && mover.farFromHome())
            p = "珍珠点里没有珍珠。先把搬运号带回自己基地，放好一颗滞留珍珠再开始";
        if (p == null) p = risk();
        if (p != null) {
            boolean mine = quiet && auto;
            quiet = false;
            if (state == State.RUNNING) mover.end(false);
            if (state == State.STARTING) back("还不能继续：" + p);
            else if (state == State.RUNNING) state = State.IDLE;
            boolean later = !mine && m.num(0, 0) == 0 && mover.absent() && hopeful();
            if (later) await("搬运号还没回到基地");
            else if (mine) stumbled(p);
            else ui.alarm("还不能开始：" + p);
            talk.send("NOGO", later ? "LATER" : "搬运号：" + p);
            hooks.changed();
            return;
        }
        if (state == State.RUNNING) mover.end(false);
        run(m.num(0, 0) == 1, Math.max(1, m.num(1, 1)), m.num(2, 0) == 1);
    }

    // ------------------------------------------------------------------ 每刻

    public void tick() {
        if (state == State.STARTING) {
            String id = role == Role.PEARL ? goId : askId;
            Link.Fate f = talk.fate(id);
            if (role == Role.PEARL && f == Link.Fate.ACKED) run(freshGo, 1, false);
            else if (id == null || f == Link.Fate.LOST || f == Link.Fate.ACKED && ++waiting > 20 * 60) {
                back("联系不上对方");
                // 对方可能根本不知道这边停着，再告诉它一次
                talk.renew();
                if (state == State.PAUSED) talk.send("PAUSE", auto ? "LEFT" : "USER");
                else talk.send("STOP");
                boolean mine = quiet && auto;
                quiet = false;
                if (mine) stumbled("联系不上珍珠号");
                else {
                    ui.alarm("联系不上另一个号。看看它有没有打开插件、模式选对没有、两边的对方名字填对没有");
                    if (hopeful()) await("联系不上珍珠号");
                }
                hooks.changed();
            }
        }
        if (state == State.PAUSED && auto && role == Role.MOVER) comeBack();
        // 停着等另一个号、等你回来，可能要好几个小时：隔一阵挥一下手，免得因为挂机又被踢回去排队
        if (state == State.PAUSED && !byHand && g.ready() && g.alive() && --nextIdle <= 0) {
            nextIdle = 700 + rnd.nextInt(500);
            g.idle();
        }
        apart = state != State.RUNNING || talk.near() ? 0 : apart + 1;
        if (apart > GONE) {
            pause("LEFT", "另一个号没动静了，它的游戏关了、崩了，或者整个卡住了", false);
            return;
        }
        // 好好地跑着，突然不在自己该在的地方了：等两秒，还是这样就停下来，回来以后自己接着跑
        adrift = state == State.RUNNING && (role == Role.MOVER ? mover.adrift() : g.ready() && g.alive() && elsewhere()) ? adrift + 1 : 0;
        if (adrift > ADRIFT) {
            pause("LEFT", "突然不在自己基地附近了。多半是服务器重启，被送去排队了", true);
            return;
        }
        // 停着的时候也要看：掉线了等着回来，或者半夜出了问题停在那里，你多半不在旁边。你自己按的暂停不算，正在用这个号也不算
        if (state == State.RUNNING || state == State.PAUSED && !byHand && !excused && !g.attended()) watchOut();
        if (g.lagging() || adrift > 0) return;
        pearl.tick();
        if (state == State.RUNNING && role == Role.MOVER) mover.tick();
    }

    /** 自己掉线或关掉插件。 */
    public void left() {
        if (state != State.RUNNING && state != State.STARTING) return;
        boolean dying = role == Role.MOVER && mover.dying();
        dropped = dying ? dropped + 1 : 0;
        // 一自杀就掉线，回来还是一样：每趟都要重新排队。连着两次就不自己接着跑了
        String code = dropped >= 2 ? "DROP" : "LEFT", then = c.rejoin && dropped < 2 ? "" : "。重新进服后点继续";
        pause(code, dying
            ? "自杀的时候掉线了。多半是别的客户端的「血量低自动退出」开着（比如 RusherHack 的 AutoDisconnect），在搬运号上关掉它" + then
            : "掉线了，或者关掉了插件" + then, true);
    }

    // ------------------------------------------------------------------ 流程回调

    @Override
    public void trouble(String code, String text) {
        pause(code, text, true);
    }

    @Override
    public void raise(String code) {
        pause(code, Codes.text(code), true);
    }

    @Override
    public void finished(String text, String brief) {
        state = State.IDLE;
        reason = "";
        // 最后一趟路上看到了不认识的人，也一样要退
        boolean quit = c.quit || !mover.leaving().isEmpty();
        byeId = talk.send("DONE", 1, mover.moved(), mover.trips(), quit ? 1 : 0);
        ui.alarm(text);
        ui.phone("全部搬完了", brief + (mover.leaving().isEmpty() ? "" : "。最后" + mover.leaving()) + (quit ? "。两个号马上退出游戏" : ""));
        if (mover.clean()) ui.emptied();
        if (quit) part("全部搬完了", CALM_BYE);
        hooks.changed();
    }

    @Override
    public void homeChests(List<Chest> list) {
        hooks.homeChests(list);
    }

    @Override
    public void bed(Pos at) {
        hooks.bed(at);
    }
}
