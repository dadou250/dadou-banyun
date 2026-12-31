package dadou.banyun;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.Link;
import dadou.banyun.core.LocalPipe;
import dadou.banyun.core.Msg;
import dadou.banyun.core.Whisper;
import dadou.banyun.core.Whisper.Order;
import dadou.banyun.core.Work;
import dadou.banyun.flow.Codes;
import dadou.banyun.flow.Session;
import dadou.banyun.flow.Talk;
import dadou.banyun.flow.Ui;

import java.util.List;
import java.util.Random;
import java.util.concurrent.Future;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 两个号的联络站。
 * 直连：互报家门、传珍珠点、报平安、传指令。私信：直连不通时的备用，只传短暗号，从不带坐标。
 */
public final class Hub implements Talk, Link.Sink {
    /** 插件里需要它配合的几件事。 */
    public interface Owner {
        String me();

        Account account();

        void save();

        Session session();

        /** 收到了珍珠号传来的珍珠点。 */
        void chamber(Chamber c);

        /** 搬了几盒、跑了几趟、一小时多少盒、跑了多少秒、收到几个放货的箱子、其中几个放满了、珍珠盒里还有几颗、还能放几盒，中间隔空格。不知道的是 -1。给另一个窗口显示用。 */
        default String numbers() {
            return "0 0 0 0 0 0 -1 -1";
        }

        /** 珍珠号选的放货箱子哪些放满了，见 {@link dadou.banyun.flow.MoverFlow#full}。不知道就是 null。 */
        default String full() {
            return null;
        }
    }

    private static final int VERSION = 6;
    private static final Pattern TYPED = Pattern.compile("^(?:w|msg|tell|whisper|pm|m|t)\\s+([A-Za-z0-9_]{1,16})\\s+(.+)$", Pattern.CASE_INSENSITIVE);

    private final Owner owner;
    private final Store store;
    private final Ui ui;
    private final Link link;

    private LocalPipe pipe;
    private Session.Role pipeRole = Session.Role.NONE;
    private int pipePort;
    private int epoch;
    private boolean greeted;
    /** 这条连接第一句话就不对，后面说什么都不听。 */
    private boolean refused;
    private long greetBy;
    private long nextPing;
    private long nextPeek;
    private Future<Account> peeking;

    /** 对面现在的样子，给面板看。 */
    private String buddyDoing = "";
    /** 上一次告诉对方的那句。 */
    private String told = "";
    /** 搬运号传来的数字，顺序见 {@link Owner#numbers}。 */
    private int[] buddyNumbers;
    /** 上一次告诉珍珠号的，哪些箱子满了。 */
    private String toldFull = "";
    /** 两个号要一样的那几个设置，上一次说好的是什么。 */
    private String rules = "";
    private String buddyState = "";
    private long buddyAt;

    /** 珍珠号改了放货的箱子，什么时候告诉你。0 是没有要说的。 */
    private long stores;

    private Order lastOrder;
    private boolean lastByWhisper;
    private long lastOrderAt;

    public Hub(Owner owner, Store store, Ui ui, BiConsumer<String, String> whisper) {
        this.owner = owner;
        this.store = store;
        this.ui = ui;
        this.link = new Link(new Link.Local() {
            @Override
            public boolean up() {
                return direct();
            }

            @Override
            public void send(String line) {
                if (pipe != null) pipe.send(line);
            }
        }, whisper::accept, this, new Random());
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }

    private String partner() {
        return owner.account().partner;
    }

    // ------------------------------------------------------------------ 给面板看的

    /** 直连通着，并且对面报过家门。 */
    public boolean direct() {
        return greeted && pipe != null && pipe.connected() && epoch == pipe.epoch();
    }

    public String status() {
        Account a = owner.account();
        if (a.role == Session.Role.NONE) return "先选模式";
        if (direct()) return "已直连";
        if (a.link == Link.Mode.DM_ONLY) return partner().isEmpty() ? "只用私信，还没填对方名字" : "只用私信";
        String p = pipe == null ? null : pipe.problem();
        if (p != null) return "直连打不开，是不是两个号都选了「触发珍珠账号」？（" + p + "）";
        return "等对方上线" + (a.link == Link.Mode.AUTO && !partner().isEmpty() ? "（先用私信）" : "");
    }

    public String buddyDoing() {
        return direct() && now() - buddyAt < 10_000 ? buddyDoing : "";
    }

    /** 搬运号传来的数字，没有就是 null。 */
    public int[] buddyNumbers() {
        return direct() && now() - buddyAt < 10_000 ? buddyNumbers : null;
    }

    public String buddyState() {
        return direct() && now() - buddyAt < 10_000 ? buddyState : "";
    }

    public int swallowed() {
        return link.dm().swallowedTotal();
    }

    // ------------------------------------------------------------------ 每刻

    public void tick(boolean chatReady) {
        long now = now();
        Account a = owner.account();
        plug(a);
        if (pipe != null) {
            if (pipe.connected() && epoch != pipe.epoch()) {
                epoch = pipe.epoch();
                greeted = false;
                refused = false;
                greetBy = now + 8000;
                pipe.send("HI " + owner.me() + " " + a.role + " " + VERSION);
            }
            for (int i = 0; i < 200; i++) {
                String line = pipe.poll();
                if (line == null) break;
                heard(line);
            }
            if (pipe.connected() && !greeted && now > greetBy) pipe.kick();
            Session s = owner.session();
            String doing = "ST " + s.state() + " " + s.doing().replace('\n', ' ');
            if (now >= nextPing || !doing.equals(told)) { // 换了一步就马上说，另一边的路线图才跟得上
                nextPing = now + 2000;
                told = doing;
                if (direct()) {
                    pipe.send(doing);
                    if (a.role == Session.Role.MOVER) {
                        pipe.send("NU " + owner.numbers());
                        full(a);
                    }
                }
            }
        }
        rules(a);
        if (!direct() && a.role == Session.Role.MOVER) peek(now);
        if (stores != 0 && now > stores && a.chamber != null) {
            stores = 0;
            int n = a.chamber.outputs.size();
            ui.info(n == 0 ? "珍珠号没有选放货的箱子，到家后自己找" : "珍珠号选了 " + n + " 个放货的箱子，以后只往这些里面放");
        }
        link.mode = a.link;
        link.tick(now, partner(), chatReady);
    }

    /** 珍珠号上点了「重新看」：哪些箱子满了不算数了，搬运号要重新去开。 */
    public void again() {
        if (direct()) pipe.send("AG");
    }

    private static String rule(Account a) {
        return "RU " + (a.cfg.quit ? 1 : 0) + " " + a.cfg.foe;
    }

    /** 「搬完以后退不退出」「来了人怎么办」两个号要一样。在哪个号上改了，就告诉另一个。 */
    private void rules(Account a) {
        if (!direct()) return;
        String now = rule(a);
        if (now.equals(rules)) return;
        rules = now;
        pipe.send(now);
    }

    /** 哪些放货的箱子满了，变了就告诉珍珠号，由它存着。这一句只走本机直连。 */
    private void full(Account a) {
        String f = a.chamber == null ? null : owner.full();
        if (f == null) return;
        String line = "FU " + Chamber.mark(a.chamber.outputs) + " " + f;
        if (line.equals(toldFull)) return;
        toldFull = line;
        pipe.send(line);
    }

    /** 按模式接上或拔掉直连。珍珠号等人连，搬运号去连。 */
    private void plug(Account a) {
        Session.Role want = a.link == Link.Mode.DM_ONLY ? Session.Role.NONE : a.role;
        if (want == pipeRole && a.port == pipePort) return;
        unplug();
        pipeRole = want;
        pipePort = a.port;
        if (want != Session.Role.NONE) pipe = new LocalPipe(want == Session.Role.PEARL, a.port);
    }

    private void unplug() {
        if (pipe != null) pipe.close();
        pipe = null;
        greeted = false;
        epoch = 0;
        pipeRole = Session.Role.NONE;
    }

    /** 关掉插件时用。先把最后一条「暂停」送出去再断开。 */
    public void close(boolean chatReady) {
        link.tick(now(), partner(), chatReady);
        unplug();
        link.dropAll();
    }

    /** 直连没通时，两个客户端如果共用一个文件夹，可以直接读到珍珠号存的珍珠点。 */
    private void peek(long now) {
        if (peeking != null) {
            if (!peeking.isDone()) return;
            Account b = Work.get(peeking);
            peeking = null;
            if (b != null && b.role == Session.Role.PEARL && b.chamber != null) take(b.chamber);
        } else if (now >= nextPeek && !partner().isEmpty()) {
            nextPeek = now + 5000;
            String name = partner();
            peeking = Work.run(() -> store.peek(name));
        }
    }

    private void take(Chamber c) {
        Chamber old = owner.account().chamber;
        if (old != null && Store.line(old).equals(Store.line(c))) return;
        boolean moved = old == null || !old.door.equals(c.door) || !old.dim.equals(c.dim);
        // 珍珠号那边可能正一个个选着，等它停下来再说一声
        if (!c.outputs.equals(old == null ? List.of() : old.outputs)) stores = now() + 1500;
        owner.chamber(c);
        if (moved) ui.info("收到珍珠号传来的珍珠点：" + c.title());
    }

    /** 珍珠点变了，告诉搬运号。 */
    public void tellChamber() {
        Account a = owner.account();
        if (a.role == Session.Role.PEARL && a.chamber != null && direct()) pipe.send("CH " + Store.line(a.chamber));
    }

    // ------------------------------------------------------------------ 直连

    private void heard(String line) {
        if (refused) return;
        if (!greeted) {
            // 第一句必须是自报家门，否则不是我们的客户端，直接挂断，它后面说的也全部丢掉
            if (!hello(line)) {
                refused = true;
                pipe.kick();
            }
            return;
        }
        if (line.startsWith("ST ")) {
            String[] t = line.split(" ", 3);
            buddyState = t.length > 1 ? t[1] : "";
            buddyDoing = t.length > 2 ? t[2] : "";
            buddyAt = now();
        } else if (line.startsWith("NU ")) {
            buddyNumbers = numbers(line.substring(3));
        } else if (line.equals("AG")) {
            if (owner.account().role == Session.Role.MOVER) owner.session().mover.look();
        } else if (line.matches("RU [01] [012]")) {
            Account a = owner.account();
            rules = line;
            if (line.equals(rule(a))) return;
            a.cfg.quit = line.charAt(3) == '1';
            a.cfg.foe = line.charAt(5) - '0';
            store.save(owner.me(), a);
        } else if (line.startsWith("FU ")) {
            String[] t = line.split(" ");
            Account a = owner.account();
            if (a.role == Session.Role.PEARL && a.chamber != null && t.length == 3 && t[1].matches("-?\\d{1,10}") && a.chamber.fill((int) Long.parseLong(t[1]), t[2])) store.save(owner.me(), a);
        } else if (line.startsWith("CH ")) {
            Chamber c = Store.chamber(line.substring(3));
            if (c != null && owner.account().role == Session.Role.MOVER) take(c);
        } else {
            link.fromLocal(line);
        }
    }

    /** 八个数字，中间隔空格。写得不对就当没有。 */
    static int[] numbers(String s) {
        if (!s.matches("-?\\d{1,9}( -?\\d{1,9}){7,15}")) return null;
        return java.util.Arrays.stream(s.split(" ")).mapToInt(Integer::parseInt).toArray();
    }

    private boolean hello(String line) {
        String[] t = line.split(" ");
        if (t.length != 4 || !t[0].equals("HI") || !t[1].matches("[A-Za-z0-9_]{1,16}")) return false;
        Account a = owner.account();
        Session.Role other = a.role == Session.Role.PEARL ? Session.Role.MOVER : Session.Role.PEARL;
        if (!t[2].equals(other.name())) return false;
        if (t[1].equalsIgnoreCase(owner.me())) return false;
        greeted = true;
        toldFull = "";
        // 刚连上时要是不一样，听搬运号的
        rules = a.role == Session.Role.MOVER ? "" : rule(a);
        buddyAt = 0;
        buddyNumbers = null;
        if (!t[3].equals(String.valueOf(VERSION))) ui.warn("两个客户端里的插件版本不一样，请都换成同一个文件");
        if (!t[1].equalsIgnoreCase(a.partner)) {
            a.partner = t[1];
            owner.save();
        }
        ui.info("已和" + other.label + " " + t[1] + " 直连");
        tellChamber();
        return true;
    }

    // ------------------------------------------------------------------ 私信

    /** 聊天栏来了一行。返回 true 表示这是暗号，可以藏起来。 */
    public boolean chat(String line) {
        Whisper w = Whisper.parse(line);
        if (w == null) return false;
        boolean hide = owner.account().hideWhispers && Msg.decode(w.text()) != null;
        if (w.outgoing()) {
            link.dm().echo(w.text());
            return hide;
        }
        boolean mate = w.name().equalsIgnoreCase(partner());
        if (mate && link.fromDm(now(), w.text())) return hide;
        Order o = Whisper.order(w.text());
        if (o == null) return false;
        if (!mate && owner.account().friends.stream().noneMatch(w.name()::equalsIgnoreCase)) return false;
        if (fresh(o, true)) owner.session().order(o);
        return false;
    }

    /** 你自己在聊天栏打了「/w 对方 start」这类口令：私信照发，同时直接在这边生效，私信被吞也不怕。 */
    public void typed(String command) {
        Matcher m = TYPED.matcher(command.strip());
        if (!m.matches()) return;
        Order o = Whisper.order(m.group(2));
        Account a = owner.account();
        if (o == null || a.role == Session.Role.NONE || m.group(1).equalsIgnoreCase(owner.me())) return;
        if (a.partner.isEmpty()) {
            a.partner = m.group(1);
            owner.save();
            ui.info("记下了：另一个号是 " + a.partner);
        }
        if (!m.group(1).equalsIgnoreCase(a.partner)) return;
        fresh(o, true);
        owner.session().order(o);
    }

    /** 同一句口令可能私信和直连各到一次，只听先到的那一次。 */
    private boolean fresh(Order o, boolean whisper) {
        long now = now();
        if (o == lastOrder && whisper != lastByWhisper && now - lastOrderAt < 6000) return false;
        lastOrder = o;
        lastByWhisper = whisper;
        lastOrderAt = now;
        return true;
    }

    // ------------------------------------------------------------------ 指令进出

    @Override
    public String send(String kind, Object... args) {
        return link.send(now(), kind, args);
    }

    @Override
    public void forget() {
        link.forget();
    }

    @Override
    public void renew() {
        link.renew();
    }

    @Override
    public Link.Fate fate(String id) {
        return link.fate(id);
    }

    /** 对面的游戏还开着、还在动。用私信联系的话看不出来，就当它在。 */
    @Override
    public boolean near() {
        return owner.account().link != Link.Mode.LOCAL_ONLY || direct() && now() - buddyAt < 15_000;
    }

    @Override
    public void got(Msg m) {
        if (owner.account().role == Session.Role.PEARL) {
            // 搬运号那边打的「/w 珍珠号 start」：私信和直连各来一次时只算一次
            Order o = switch (m.kind()) {
                case "ASK" -> m.arg(0).equals("START") ? Order.START : Order.RESUME;
                case "HAND" -> Order.PULL;
                default -> null;
            };
            if (o != null && !fresh(o, false)) return;
        }
        owner.session().got(m);
    }

    @Override
    public void lost(Msg m) {
        switch (m.kind()) {
            case "PAUSE", "STOP" -> ui.alarm("「" + (m.kind().equals("STOP") ? "停止" : "暂停") + "」一直没送到另一个号。" + Codes.text("LOST") + "，请切过去看一眼");
            case "HAND" -> ui.warn("喊珍珠号拉珍珠没有回应");
            default -> {
            }
        }
    }
}
