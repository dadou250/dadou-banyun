package dadou.banyun;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Pos;
import dadou.banyun.core.Whisper.Order;
import dadou.banyun.flow.Game;
import dadou.banyun.flow.Session;
import dadou.banyun.flow.Ui;
import dadou.banyun.ui.Text;

import java.io.OutputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** 联络站：用真的本机端口把两个号连起来，检查认人、传珍珠点、口令去重、陌生人挡在外面、断开前把话说完。 */
public final class HubTest {
    static final int PORT = 26999;
    static final List<Side> all = new ArrayList<>();

    static final class Side implements Hub.Owner, Ui, Session.Hooks {
        final String name;
        final Account account = new Account().fix();
        final List<String> log = new ArrayList<>(), whispers = new ArrayList<>();
        final Session session;
        final Hub hub;
        double x;

        Side(String name, Session.Role role, Store store, double x) {
            this.name = name;
            this.x = x;
            account.role = role;
            account.port = PORT;
            hub = new Hub(this, store, this, (to, text) -> whispers.add(to + " " + text));
            session = new Session(game(), hub, this, account.cfg, this, new Random(1));
            session.role(role);
            all.add(this);
        }

        /** 只会“站着不动”的假游戏。 */
        Game game() {
            return (Game) Proxy.newProxyInstance(Game.class.getClassLoader(), new Class<?>[]{Game.class}, (p, m, a) -> switch (m.getName()) {
                case "ready", "alive", "still" -> true;
                case "dim" -> "minecraft:overworld";
                case "x" -> x;
                case "y", "z" -> 64.0;
                case "dist" -> ((Pos) a[0]).dist(x, 64, 64);
                case "bag" -> new Game.Bag(0, 36, 0, 0, 0, true);
                case "look" -> new Chamber.View(true, true, true, true, true, true, 1, 0, 1);
                case "doubleChestsNear", "shulkersNear", "enderChestsNear" -> List.of();
                case "pearlAt" -> "";
                case "open" -> Proxy.newProxyInstance(Game.class.getClassLoader(), new Class<?>[]{Game.Open.class}, (q, n, b) -> n.getName().equals("poll") ? Game.Job.State.RUNNING : null);
                case "missing" -> null;
                default -> m.isDefault() ? InvocationHandler.invokeDefault(p, m, a) : m.getReturnType() == boolean.class ? (Object) false : null;
            });
        }

        public String me() {
            return name;
        }

        public Account account() {
            return account;
        }

        public void save() {
            session.chamber(account.chamber);
            hub.tellChamber();
        }

        public void parting(String why, int seconds) {
        }

        public Session session() {
            return session;
        }

        String full;

        @Override
        public String full() {
            return full;
        }

        public void chamber(Chamber c) {
            account.chamber = c;
            save();
        }

        public void info(String t) {
            log.add(t);
        }

        public void warn(String t) {
            log.add("! " + t);
        }

        public void alarm(String t) {
            log.add("!! " + t);
        }

        public void homeChests(List<Chest> l) {
        }

        public void changed() {
        }

        boolean said(String part) {
            return log.stream().anyMatch(l -> l.contains(part));
        }
    }

    static void run(long ms, Side... sides) throws InterruptedException {
        for (long end = System.currentTimeMillis() + ms; System.currentTimeMillis() < end; Thread.sleep(10))
            for (Side s : sides) {
                s.hub.tick(true);
                s.session.tick();
            }
    }

    static Account store(String name, Path dir) {
        return new Store(dir).load(name);
    }

    static void check(boolean ok, String what) {
        System.out.println((ok ? "✔ " : "✘ ") + what);
        if (!ok) {
            all.forEach(x -> System.out.println("   " + x.name + " " + x.session.state() + " " + x.hub.status() + " " + x.log));
            throw new AssertionError(what);
        }
    }

    static Chamber chamber() {
        Chamber c = new Chamber();
        c.dim = "minecraft:overworld";
        c.door = new Pos(5, 64, 64);
        c.sign = new Pos(5, 66, 63);
        c.lids.add(new Pos(5, 65, 64));
        c.lidsShut = true;
        c.signText.add("dadou_hunter");
        c.trusted.add("abc");
        return c;
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("dadou");
        Store store = new Store(dir);

        // ---- 设置文件
        Account a = new Account().fix();
        a.role = Session.Role.PEARL;
        a.chamber = chamber();
        a.sources.add(Chest.of(new Pos(1, 2, 3), new Pos(2, 2, 3)));
        a.cfg.watch = 200;
        int old = a.cfg.watch;
        for (int i = 0; i < 50; i++) { // 打字时每个字母都会存一次，最后一份必须是最新的
            a.cfg.watch = 100 + i;
            store.save("Pearl_Bot", a);
        }
        a.cfg.watch = old;
        store.save("Pearl_Bot", a);
        check(store.load("Pearl_Bot").cfg.watch == old && store.problem() == null, "连着存很多次，留下的是最新的一份");
        Path file = Files.createTempFile("dadou", ".txt");
        Store broken = new Store(file.resolve("x"));
        broken.save("Nobody", a);
        broken.flush();
        check(broken.problem() != null && broken.problem() == null, "存不上会说一声，只说一次");
        Account b = store.load("Pearl_Bot");
        check(b.chamber.door.equals(a.chamber.door) && b.chamber.lids.equals(a.chamber.lids) && b.chamber.lidsShut && b.sources.equals(a.sources) && b.cfg.watch == 200 && b.role == a.role && b.chamber.signText.equals(a.chamber.signText), "存进去和读出来一样");
        Files.writeString(dir.resolve("Broken.json"), "{\"role\": \"PEARL\", \"cfg\": {\"click\": 99999}, \"port\": 1, \"chamber\": {\"dim\": \"\"}, \"sources\": [null, {}]}");
        Account c = store.load("Broken");
        check(c.cfg.click == 20 && c.port == Account.PORT && c.chamber == null && c.sources.isEmpty(), "离谱的值会被改回来");
        Files.writeString(dir.resolve("Bad.json"), "{{{{");
        check(store.load("Bad").role == Session.Role.NONE && Files.exists(dir.resolve("Bad.json.bad")), "坏文件会改名留着，不会覆盖");

        // ---- 直连
        Side bot = new Side("Pearl_Bot", Session.Role.PEARL, store, 0), mover = new Side("Mover_Guy", Session.Role.MOVER, store, 10_000);
        bot.account.chamber = chamber();
        bot.session.chamber(bot.account.chamber);
        run(3500, bot, mover);
        check(bot.hub.direct() && mover.hub.direct(), "两边直连上了");
        check(bot.account.partner.equals("Mover_Guy") && mover.account.partner.equals("Pearl_Bot"), "名字自动填好");
        check(mover.account.chamber != null && mover.account.chamber.door.equals(new Pos(5, 64, 64)) && mover.account.chamber.lids.size() == 1, "珍珠点连同盖子一起传过来了");
        run(2500, bot, mover);
        check(!mover.hub.buddyDoing().isEmpty(), "看得到对方在做什么：" + mover.hub.buddyDoing());

        // ---- 陌生程序连上来
        bot.log.clear();
        mover.hub.close(false);
        run(300, bot);
        try (Socket s = new Socket(InetAddress.getLoopbackAddress(), PORT); OutputStream o = s.getOutputStream()) {
            o.write("POST / HTTP/1.1\r\nHost: x\r\n\r\nHI Mover_Guy MOVER 1\nDD1 zz1 PULL 1 63\n".getBytes());
            o.flush();
            run(700, bot);
            check(!bot.hub.direct() && bot.log.isEmpty() && bot.whispers.isEmpty() && bot.session.pearl.phase().name().equals("OFF"), "网页之类的陌生连接被挂断，里面夹带的指令没生效");
        }
        run(4000, bot, mover);
        check(bot.hub.direct() && mover.hub.direct(), "陌生连接断开后，两个号重新连上");

        // ---- 你在搬运号上打 /w 珍珠号 start：直连和私信各到一次，只能算一次
        mover.session.mover.sourceDim = "minecraft:overworld";
        mover.session.mover.sources.add(Chest.of(new Pos(10_000, 64, 64), new Pos(10_001, 64, 64)));
        bot.log.clear();
        mover.log.clear();
        mover.hub.typed("w Pearl_Bot start");
        run(200, bot, mover);
        bot.hub.chat("Mover_Guy whispers: start");
        run(600, bot, mover);
        check(bot.session.running() && mover.session.running(), "两个号一起开始");
        check(bot.log.stream().filter(l -> l.contains("开始运行")).count() == 1 && mover.log.stream().filter(l -> l.contains("开始运行")).count() == 1, "重复到达的口令只算一次");

        int[] n = bot.hub.buddyNumbers();
        check(n != null && n.length == 8 && n[6] == -1 && mover.hub.buddyNumbers() == null, "搬运号的八个数字传到了珍珠号");
        check(bot.hub.near() && mover.hub.near() && Hub.numbers("1 2 3 4 5 6 7") == null && Hub.numbers("1 2 3 4 5 6 -1 8").length == 8, "数字写得不对就不收");

        // ---- 两个号要一样的设置：哪边改了都跟着变
        check(!bot.account.cfg.quit && bot.account.cfg.foe == 1, "一开始两边一样");
        bot.account.cfg.quit = true;
        run(300, bot, mover);
        check(mover.account.cfg.quit, "珍珠号上选了搬完都退出，搬运号跟着变");
        mover.account.cfg.quit = false;
        mover.account.cfg.foe = 2;
        run(300, bot, mover);
        check(!bot.account.cfg.quit && bot.account.cfg.foe == 2, "搬运号上改回来，珍珠号跟着变");
        mover.account.cfg.foe = 1;
        run(300, bot, mover);

        // ---- 哪些放货的箱子满了
        List<Chest> where = new ArrayList<>();
        for (int i = 0; i < 520; i++) where.add(Chest.of(new Pos(i * 3, 64, -7), new Pos(i * 3 + 1, 64, -7)));
        bot.account.chamber.outputs = new ArrayList<>(where);
        bot.save();
        run(300, bot, mover);
        check(mover.account.chamber.outputs.size() == 520, "520 个放货的箱子传到了搬运号");
        mover.full = "1".repeat(139) + "0".repeat(381);
        run(2600, bot, mover);
        check(bot.account.chamber.full.equals(where.subList(0, 139)) && where.equals(store("Pearl_Bot", dir).chamber.outputs) && store("Pearl_Bot", dir).chamber.full.size() == 139, "满了的 139 个，珍珠号记住了，也存进了文件");
        bot.account.chamber.outputs.remove(0); // 珍珠号刚改了选的箱子，搬运号还没收到：对不上的不理
        check(!bot.account.chamber.fill(Chamber.mark(where), mover.full) && bot.account.chamber.full.size() == 139, "说的不是同一串箱子，就不理");
        bot.save();
        mover.full = null;
        run(300, bot, mover);
        check(mover.account.chamber.full.size() == 138 && mover.account.chamber.outputs.size() == 519, "取消选中的那个，满没满也一起忘掉");

        // ---- 谁的话该听
        bot.hub.chat("Stranger whispers: stop");
        bot.hub.chat("<Mover_Guy> whispers: stop");
        bot.hub.chat("Stranger whispers: DD1 abc STOP #1");
        run(200, bot, mover);
        check(bot.session.running(), "陌生人喊停没用");
        bot.hub.chat("Mover_Guy whispers: 暂停");
        run(400, bot, mover);
        check(bot.session.state() == Session.State.PAUSED && mover.session.state() == Session.State.PAUSED, "搬运号喊暂停，两边都停");
        mover.session.order(Order.RESUME);
        run(500, bot, mover);
        check(bot.session.running() && mover.session.running(), "两边一起继续");

        // ---- 关掉插件之前要把“暂停”送出去
        mover.session.left();
        mover.hub.close(true);
        run(900, bot);
        check(bot.session.state() == Session.State.PAUSED, "一边关掉插件，另一边马上暂停");
        check(mover.whispers.isEmpty() && bot.whispers.isEmpty(), "直连通着的时候一条私信都没发 " + mover.whispers + bot.whispers);
        bot.hub.close(false);

        // ---- 只有私信：用同一个文件夹里的设置拿到珍珠点
        Side solo = new Side("Mover_Two", Session.Role.MOVER, store, 0);
        solo.account.partner = "Pearl_Bot";
        run(300, solo);
        check(solo.account.chamber != null, "直连没通时，从同一个文件夹读到了珍珠点");
        solo.hub.close(false);

        // ---- 中文排版
        List<String> l = Text.wrap("点这里，或按 F8，或者 /w Pearl_Bot pause。之后点「继续」接着跑。", 20, s -> s.codePoints().map(q -> q < 128 ? 1 : 2).sum());
        for (String s : l) if (s.codePoints().map(q -> q < 128 ? 1 : 2).sum() > 22 || "，。」".indexOf(s.charAt(0)) >= 0 || s.endsWith("「")) throw new AssertionError("排版不对：" + l);
        check(String.join("", l).replace(" ", "").equals("点这里，或按F8，或者/wPearl_Botpause。之后点「继续」接着跑。"), "折行不丢字：" + l);
        System.out.println("全部通过");
        System.exit(0);
    }
}
