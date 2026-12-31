package dadou.banyun;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dadou.banyun.core.Work;
import dadou.banyun.flow.Session;
import dadou.banyun.hunt.Gate;
import dadou.banyun.hunt.Rescue;
import dadou.banyun.hunt.Route;
import dadou.banyun.hunt.Site;
import dadou.banyun.mc.MapPick;
import dadou.banyun.mc.Marks;
import dadou.banyun.mc.Navigator;
import dadou.banyun.mc.Scout;
import dadou.banyun.mc.Server;
import dadou.banyun.ui.Bar;
import dadou.banyun.ui.Look;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.sounds.SoundEvents;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * 阶段飞行接到游戏上的那一半：看 navigator、开关它、存盘、往地图上标、关游戏。想的那一半在 {@link Route}。
 * 狩猎没打开也管用，和飞行自救一样。
 */
public final class Stages implements Route.Wheel {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern NUMBER = Pattern.compile("-?\\d{1,9}");
    /** 最后一个点到了要关游戏的话，先等这么久，让你有机会说不关。 */
    private static final long GRACE = 15_000;
    /** 一次最多从本子里加这么多个。 */
    private static final int BATCH = 50;

    private final HuntModule hunt;
    private final BanyunModule haul;
    private final Rescue rescue;
    private final Path dir;
    private final Route route = new Route(this);
    /** 现在读进来的是哪个号的路线。 */
    private String owner = "";
    private String byeWhy;
    private long byeAt;
    private int byeFor;
    private boolean closing;
    private Bar.Info bar;
    private Route.Look seen;

    Stages(HuntModule hunt, BanyunModule haul, Rescue rescue, Path dir) {
        this.hunt = hunt;
        this.haul = haul;
        this.rescue = rescue;
        this.dir = dir.resolve("routes");
    }

    // ------------------------------------------------------------------ 存盘

    /** 这个号的路线。换了号就换一份。 */
    public Route route() {
        own();
        return route;
    }

    private void own() {
        String me = mc.getUser().getName();
        if (me.equals(owner)) return;
        owner = me;
        Route.Data d = null;
        try {
            Path f = file();
            if (Files.exists(f)) d = GSON.fromJson(Files.readString(f), Route.Data.class);
        } catch (IOException | JsonParseException e) {
            Diary.add("路线", "存着的路线读不出来，当成没有：" + e);
        }
        route.load(d);
    }

    private Path file() {
        return dir.resolve(owner.toLowerCase(Locale.ROOT) + ".json");
    }

    @Override
    public void save() {
        if (owner.isEmpty()) return;
        String s = GSON.toJson(route.data());
        Path f = file();
        Work.run(() -> {
            write(f, s);
            return null;
        });
    }

    private static synchronized void write(Path f, String s) {
        try {
            Files.createDirectories(f.getParent());
            Path t = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(t, s);
            Files.move(t, f, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            // 存不上就算了，这次的还在内存里
        }
    }

    // ------------------------------------------------------------------ 动手

    @Override
    public void on(int x, int z) {
        Navigator.on(x, z);
    }

    @Override
    public void off() {
        Navigator.off();
    }

    @Override
    public boolean aim(int x, int z) {
        return Navigator.aim(x, z);
    }

    @Override
    public void say(String text, boolean bad) {
        hunt.note(text, bad);
    }

    @Override
    public void ring(String title, String text) {
        hunt.ring(title, text);
    }

    @Override
    public void log(String text) {
        Diary.add("路线", text);
    }

    @Override
    public void quit(String why) {
        byeWhy = why;
        byeAt = System.currentTimeMillis() + GRACE;
        byeFor = 0;
        hunt.warn(why + "，" + GRACE / 1000 + " 秒后关掉游戏。不想关的话，动一下鼠标或者按任意键");
    }

    @Override
    public void visited(String site) {
        Site s = hunt.book().get(site);
        if (s != null && s.state == Site.State.NEW) hunt.book().state(s, Site.State.SEEN, System.currentTimeMillis());
    }

    @Override
    public void yield(String why) {
        rescue.drop(why, false);
    }

    // ------------------------------------------------------------------ 每刻

    /** 现在的样子。人不在游戏里、还在排队是 null。 */
    private Route.Look look() {
        if (mc.player == null || mc.level == null || Server.queueing()) return null;
        Navigator.See s = Navigator.here() ? Navigator.see() : null;
        boolean hauling = haul.isActive() && haul.session().state() != Session.State.IDLE;
        boolean waiting = s != null && s.on() && (s.paused() || !Medic.lacking(s).isEmpty());
        return new Route.Look(true, !mc.player.isDeadOrDying(), Scout.dim(), mc.player.getX(), mc.player.getZ(), s != null, s != null && s.on(), s != null && s.quit(),
            s == null ? 0 : s.x(), s == null ? 0 : s.z(), rescue.working(), hauling, rescue.close(), rescue.stumped(), waiting);
    }

    /** 每刻叫一次。turn 是第几刻。 */
    void tick(long now, int turn) {
        if (bye(now) || turn % 20 != 0) return;
        own();
        seen = route.on() ? look() : null;
        if (route.on()) route.tick(seen, now);
        bar = !route.on() || mc.player == null ? null
            : new Bar.Info(Look.HUNT, Look.GOOD, false, "阶段飞行", route.title(), List.of(route.sub(mc.player.getX(), mc.player.getZ())));
    }

    /** 要关游戏的话，等手机那条发出去再关。正在关返回 true。 */
    private boolean bye(long now) {
        if (closing) return true;
        if (byeWhy == null || now < byeAt) return false;
        if (haul.phone().busy() && ++byeFor < 100) {
            // 先断开，人就不在服务器里站着了；手机那条发完再关游戏
            if (byeFor == 1 && mc.player != null) mc.player.connection.handleDisconnect(new ClientboundDisconnectPacket(Component.literal("[大豆狩猎] " + byeWhy + "。游戏马上就关")));
            return false;
        }
        closing = true;
        Diary.add("路线", "关掉游戏：" + byeWhy);
        mc.stop();
        return true;
    }

    /** 你碰了键盘或者鼠标：人在电脑前，就不关游戏了。 */
    void touched() {
        if (byeWhy == null || closing) return;
        byeWhy = null;
        hunt.info("你回来了，游戏不关了");
        Diary.add("路线", "要关游戏的时候你碰了键盘鼠标，不关了");
    }

    /** 还有几秒关游戏。不关是 -1。 */
    public int closingIn() {
        return byeWhy == null ? -1 : (int) Math.max(0, (byeAt - System.currentTimeMillis() + 999) / 1000);
    }

    /** 屏幕上的那一条。没在飞是 null。 */
    Bar.Info bar() {
        return bar;
    }

    // ------------------------------------------------------------------ 面板、指令、地图

    /** 开始飞或者接着飞。返回要告诉你的话：飞不起来的原因。飞起来了是空的。 */
    public String start(boolean fresh) {
        String no = route().start(look(), System.currentTimeMillis(), fresh);
        return no == null ? "" : "飞不了：" + no;
    }

    public void stop() {
        if (!route().on()) return;
        route.stop("你点了「停下路线」");
        hunt.info("路线停下了。navigator 会把正在飞的这一段飞完；想马上停，自己关掉它");
    }

    /** 路线现在怎么样，一两句话。发到手机上的，不带坐标。没有路线、也没在飞是空的。 */
    public String brief() {
        Route r = route();
        if (r.on()) {
            String sub = mc.player == null ? "" : r.sub(mc.player.getX(), mc.player.getZ());
            return "阶段飞行：" + r.title() + "（共 " + r.data().stops.size() + " 段）" + (sub.isEmpty() ? "" : "，" + sub) + "。";
        }
        return r.held() ? "阶段飞行停住了：" + r.data().why + "。" : "";
    }

    public String skip() {
        String no = route().skip(look(), System.currentTimeMillis());
        return no == null ? "" : no;
    }

    public void remove(int i) {
        route().remove(i, look(), System.currentTimeMillis());
    }

    public void up(int i) {
        route().up(i);
    }

    public void clear() {
        route().clear();
    }

    /** 还没去的点，从你现在站的地方起，照最近的顺序排。 */
    public void tidy() {
        if (mc.player == null) return;
        route().tidy(mc.player.getX(), mc.player.getZ(), Scout.dim());
    }

    /**
     * 从你打的字里加一个点：「x z」「x, z」「x y z」都行，后面还可以跟一个名字。
     *
     * @return 没加上的原因；加上了是空的
     */
    public String add(String text) {
        Matcher m = NUMBER.matcher(text);
        List<Integer> n = new ArrayList<>();
        int end = 0;
        while (n.size() < 3 && m.find()) {
            if (!text.substring(end, m.start()).matches("[\\s,，、;；:：xXyYzZ=/()（）]*")) break;
            n.add(Integer.parseInt(m.group()));
            end = m.end();
        }
        if (n.size() < 2) return "要两个数：x 和 z，中间用空格隔开";
        int x = n.get(0), z = n.get(n.size() - 1);
        if (Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000) return "这个坐标在世界外面";
        String name = text.substring(end).replaceAll("^[\\s,，、;；:：)）]+", "").strip();
        String no = route().add(x, z, route.data().over ? 1 : 0, name.length() > 16 ? name.substring(0, 16) : name, "");
        return no == null ? "" : no;
    }

    /** 把本子里的一条加进路线。 */
    public String add(Site s) {
        int w = s.dim.equals(Gate.WORLD) ? 1 : s.dim.equals(Gate.NETHER) ? 2 : 0;
        if (w == 0 && !Scout.dim().equals(s.dim)) return "这个地方在" + Gate.title(s.dim) + "，要到那边才能飞过去";
        String no = route().add(s.x(), s.z(), w, s.title(), s.id);
        return no == null ? "" : no;
    }

    /** 本子里可疑以上、还没去过的，都加进路线，排成近路。返回加了几个。 */
    public int unseen() {
        if (mc.player == null) return 0;
        String dim = Scout.dim();
        double px = mc.player.getX(), pz = mc.player.getZ();
        record Far(Site s, double far) {
        }
        List<Far> l = new ArrayList<>();
        List<Route.Stop> have = route().data().stops;
        for (Site s : hunt.book().all()) {
            if (s.state != Site.State.NEW || s.level() == Site.Level.SCRAP) continue;
            boolean flat = s.dim.equals(Gate.WORLD) || s.dim.equals(Gate.NETHER);
            if (!(flat ? dim.equals(Gate.WORLD) || dim.equals(Gate.NETHER) : dim.equals(s.dim))) continue;
            if (have.stream().anyMatch(q -> q.site.equals(s.id))) continue;
            Route.Stop q = new Route.Stop();
            q.x = s.x();
            q.z = s.z();
            q.w = s.dim.equals(Gate.WORLD) ? 1 : s.dim.equals(Gate.NETHER) ? 2 : 0;
            int[] t = Route.spot(q, dim);
            l.add(new Far(s, Math.hypot(t[0] - px, t[1] - pz)));
        }
        l.sort(Comparator.comparingDouble(Far::far));
        int n = 0;
        for (Far f : l) {
            if (n >= BATCH || !add(f.s).isEmpty()) break;
            n++;
        }
        if (n > 1) tidy();
        return n;
    }

    /**
     * Xaero 的大地图开着，你按住 Alt 点了右键：把鼠标指着的地方加进路线。按住 Alt 和 Shift 是撤掉最后一个。
     *
     * @return 是不是这里接手了这一下，接手了就不让地图再弹它自己的菜单
     */
    public boolean picked(boolean shift) {
        MapPick.Spot at = MapPick.at();
        if (at == null) return false;
        Route r = route();
        if (shift) {
            List<Route.Stop> l = r.data().stops;
            int last = l.size() - 1;
            if (last < 0 || last < r.data().next || r.on() && last == r.data().next) return true; // 去过的、正在飞的不撤
            r.remove(last, null, System.currentTimeMillis());
            click(0.7f);
        } else {
            int w = at.dim().equals(Gate.WORLD) ? 1 : at.dim().equals(Gate.NETHER) ? 2 : 0;
            if (r.add(at.x(), at.z(), w, "", "") != null) return true;
            click(1.2f);
            Diary.add("路线", "在地图上加了第 " + r.data().stops.size() + " 个点：" + Gate.title(at.dim()) + " " + at.x() + ", " + at.z());
        }
        hunt.charted();
        return true;
    }

    private static void click(float pitch) {
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), pitch, 0.5f));
    }

    /** 路线上的点，标到 Xaero 的地图上：还没去的写着第几个，去过的是灰的。 */
    void chart(Map<String, Marks.Mark> to) {
        Route.Data d = route().data();
        for (int i = 0; i < d.stops.size(); i++) {
            Route.Stop s = d.stops.get(i);
            String dim = s.w == 1 ? Gate.WORLD : s.w == 2 ? Gate.NETHER : d.dim.isEmpty() ? Scout.dim() : d.dim;
            if (dim.isEmpty()) continue;
            String color = s.at > 0 ? "GRAY" : s.skipped ? "DARK_RED" : d.on && i == d.next ? "GREEN" : "AQUA";
            String name = "路线 " + (i + 1) + (s.name.isEmpty() ? "" : "　" + s.name);
            String sign = String.valueOf((i + 1) % 100);
            to.put("route" + i, new Marks.Mark(dim, s.x, 64, s.z, name, sign, color));
            // 主世界的点在地狱的地图上也标一个，反过来也一样，这样在哪边看都看得到
            String o = Gate.other(dim);
            if (s.w != 0 && !o.isEmpty()) to.put("route" + i + "o", new Marks.Mark(o, Gate.across(dim, s.x), 64, Gate.across(dim, s.z), name, sign, color));
        }
    }
}
