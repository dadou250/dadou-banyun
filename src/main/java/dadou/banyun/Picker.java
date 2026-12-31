package dadou.banyun;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Loot;
import dadou.banyun.core.PearlSim;
import dadou.banyun.core.Pos;
import dadou.banyun.core.ThrowPlanner;
import dadou.banyun.core.Work;
import dadou.banyun.flow.Ui;
import dadou.banyun.mc.Finder;
import dadou.banyun.mc.McGame;
import dadou.banyun.mc.Probe;
import dadou.banyun.mc.Space;
import dadou.banyun.ui.Ask;
import dadou.banyun.ui.Look;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.function.Consumer;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 用右键选东西：选珍珠点、选要搬的箱子、选放货的箱子。选的时候右键不会真的打开任何东西，也不会用掉手里的东西。 */
public final class Picker {
    public enum Mode {
        OFF("没在选", ""),
        CHAMBER("选择珍珠点", "右键珍珠点的牌子，然后别走开，等它检测两秒"),
        SOURCES("选要搬的箱子", "右键要搬的大箱子，站着不动也行，32 格内看得见的都能选。按住右键扫过去，可以连着选一片。再点一次是取消"),
        OUTPUTS("选放货的箱子", "右键用来放货的大箱子，32 格内看得见的都能选。先选的先放满，箱子上写着是第几个。按住右键扫过去，可以连着选一片。再点一次是取消");

        public final String label;
        public final String how;

        Mode(String label, String how) {
            this.label = label;
            this.how = how;
        }
    }

    /** 放货的箱子最远能离珍珠点几格。再远的话，搬运号来回要走很久，也看不见珍珠了。 */
    public static final int REACH = 64;
    /** 站着不动，看得见的箱子最远隔几格能选。 */
    private static final int SIGHT = 32;
    /** 一个大箱子能放几盒。 */
    public static final int EACH = 54;

    /** 确认窗口上会出现的字，提前准备字形用：大字的结论，和下面的正文。 */
    public static final String TITLES = "里面没有珍珠颗，不能选这是搬运号的多半拉动太稳牌子上名字对确定只一吗？0123456789",
        WORDS = "珍珠坐标扔它的人牌子触发门盖旁边水柱里是空，现在没有可以拉。先选上这个点之后让搬运号站自己基地再开始由放好第一颗就会全部下来清到只剩那"
            + "了过去！不附近看出请对一下和名字确认你算活板碰关多半也检测时候飘还找写「」　着待命如果般打重新错最";

    private final Hub.Owner owner;
    private final Ui ui;
    private final Consumer<Chamber> chosen;
    /** 出错时变成提醒，不让游戏崩溃。 */
    private final Consumer<Runnable> safe;

    private Mode mode = Mode.OFF;
    /** 正在检测、或者检测完等你确认的珍珠点。 */
    private Chamber maybe;
    private Probe probe;
    private List<Probe.Pearl> found = List.of();
    private BlockPos lastAt;
    private long lastTime;
    /** 这一次按住右键，是在选还是在取消。null 是还没碰到箱子。 */
    private Boolean adding;
    /** 这一次按住右键扫过的箱子，每个只算一次。 */
    private final Set<Chest> swept = new HashSet<>();
    /** 这一次按住右键，选上或者取消了几个。 */
    private int changed;
    /** 这一次按住右键，已经说过一次「这个不能选」了。 */
    private boolean told;
    /** 上一刻准星指着的方向：{上下, 左右}。null 是右键刚按下。 */
    private float[] aim;
    /** 后台正在试算这个珍珠点好不好扔。 */
    private Future<List<ThrowPlanner.Plan>> trial;
    /** 试算时发现的水柱本身的毛病（太浅、没气泡）。四边都算不出扔法时，报的就是它。 */
    private String flaw;

    public Picker(Hub.Owner owner, Ui ui, Consumer<Chamber> chosen, Consumer<Runnable> safe) {
        this.owner = owner;
        this.ui = ui;
        this.chosen = chosen;
        this.safe = safe;
    }

    public Mode mode() {
        return mode;
    }

    /** 正在检测或等确认的珍珠点，没有返回 null。画框用。 */
    public Chamber maybe() {
        return maybe;
    }

    /** 检测到的珍珠。画框用。 */
    public List<Probe.Pearl> found() {
        return found;
    }

    public boolean probing() {
        return probe != null;
    }

    public void start(Mode m) {
        lift();
        drop();
        mode = m;
        lastAt = null;
        if (m != Mode.OFF) ui.info(m.label + "：" + m.how);
    }

    public void stop() {
        lift();
        mode = Mode.OFF;
        drop();
    }

    private void drop() {
        maybe = null;
        probe = null;
        found = List.of();
    }

    /** 每刻一次：推进检测，看右键按在哪、松开了没有。 */
    public void tick() {
        if ((mode == Mode.SOURCES || mode == Mode.OUTPUTS) && mc.gui.screen() == null) {
            boolean press = mc.options.keyUse.isDown();
            // 点得再快也算一次
            while (mc.options.keyUse.consumeClick()) press = true;
            if (press) sweep();
        }
        if (!mc.options.keyUse.isDown()) lift();
        if (trial != null && trial.isDone()) {
            List<ThrowPlanner.Plan> l = Work.get(trial);
            trial = null;
            if (l != null) verdict(l);
        }
        if (probe == null || !probe.tick()) return;
        Probe p = probe;
        probe = null;
        found = p.pearls();
        ask(p);
    }

    /** 右键点了一个方块。选择模式下一律拦住，返回 true。 */
    public boolean clicked(BlockPos p) {
        if (mode == Mode.OFF) return false;
        if (mode != Mode.CHAMBER) return true; // 选箱子看的是准星，在 sweep() 里
        long now = System.currentTimeMillis();
        boolean held = p.equals(lastAt) && now - lastTime < 350; // 按住不放会一直触发，只算一次
        lastAt = p;
        lastTime = now;
        if (!held && probe == null) chamber(p);
        return true;
    }

    // ------------------------------------------------------------------ 珍珠点

    /** 第一步：顺着你右键的牌子找到珍珠点，开始检测。 */
    private void chamber(BlockPos p) {
        Block b = mc.level.getBlockState(p).getBlock();
        Finder.Spot spot;
        if (b instanceof SignBlock) {
            List<Finder.Spot> l = Finder.fromSign(p);
            if (l.isEmpty()) {
                ui.alarm("顺着这个牌子没找到珍珠点。牌子插着的方块侧面（或者牌子正下方）要有活板门，活板门下面要有水。也可以直接右键活板门来选");
                return;
            }
            if (l.size() > 1) {
                ui.alarm("这个牌子旁边连着 " + l.size() + " 个珍珠点，分不清是哪一个。请直接右键那个珍珠点的活板门来选");
                return;
            }
            spot = l.get(0);
        } else if (b instanceof TrapDoorBlock) {
            spot = Finder.fromDoor(p);
            if (spot == null) {
                ui.alarm("这块活板门下面没有水柱，不是珍珠点");
                return;
            }
        } else {
            ui.warn("这不是牌子，也不是活板门");
            return;
        }
        found = List.of();
        probe = new Probe(spot);
        maybe = probe.chamber();
        ui.info("正在检测这个珍珠点里有没有可以拉的珍珠，两秒就好，先别走开");
    }

    private static String xyz(Pos p) {
        return "X " + p.x() + "  Y " + p.y() + "  Z " + p.z();
    }

    /** 第二步：把检测到的东西摆出来，等你点头。 */
    private void ask(Probe probe) {
        Chamber c = probe.chamber();
        List<Probe.Pearl> pearls = found;
        List<String> others = probe.others();
        String mate = owner.account().partner, me = owner.me();
        List<Ask.Line> l = new ArrayList<>();
        List<Ask.Choice> choices = new ArrayList<>();
        String text = String.join(" ", c.signText.stream().filter(x -> !x.isBlank()).toList());
        // 牌子上一般写着珍珠主人的名字，和搬运号对一下。看不出来就是 null
        Boolean same = c.sign == null || text.isBlank() || mate.isEmpty() ? null : text.toLowerCase(Locale.ROOT).contains(mate.toLowerCase(Locale.ROOT));
        boolean proven = false;
        String no = "重新选", verdict;
        int color;
        // 最要紧的放最上面：有没有、在哪、谁扔的
        if (pearls.isEmpty()) {
            verdict = "里面没有珍珠";
            color = Look.WARN;
            l.add(new Ask.Line("", "水柱里是空的，现在没有可以拉的。可以先选上这个点，之后让搬运号站在自己基地再开始，由它放好第一颗。", 0));
            choices.add(new Ask.Choice("先选上，还没珍珠", false, () -> safe.accept(() -> confirm(c, pearls))));
        } else if (pearls.size() > 1) {
            verdict = "里面有 " + pearls.size() + " 颗珍珠，不能选";
            color = Look.BAD;
            for (Probe.Pearl p : pearls) l.add(new Ask.Line("珍珠坐标", p.at() + (p.owner().isEmpty() ? "" : "　" + p.owner() + " 扔的"), Look.WARN));
            l.add(new Ask.Line("", "一拉就会全部拉下来。先清到只剩搬运号的那一颗，再来选。", 0));
            no = "知道了";
        } else {
            Probe.Pearl p = pearls.get(0);
            boolean mine = p.owner().equalsIgnoreCase(me), stranger = !p.owner().isEmpty() && (mine || !mate.isEmpty() && !p.owner().equalsIgnoreCase(mate));
            boolean good = probe.sure() && p.steady();
            proven = !mate.isEmpty() && p.owner().equalsIgnoreCase(mate);
            boolean odd = Boolean.FALSE.equals(same) && !proven;
            verdict = stranger ? "这颗不是搬运号的，不能选" : !probe.sure() ? "这颗多半拉不动" : !p.steady() ? "这颗不太稳" : odd ? "牌子上的名字对不上" : "确定只拉这一颗吗？";
            color = stranger ? Look.BAD : good && !odd ? Look.GOOD : Look.WARN;
            l.add(new Ask.Line("珍珠坐标", p.at(), Look.WARN));
            if (stranger) {
                l.add(new Ask.Line("扔它的人", p.owner() + (mine ? "，就是珍珠号自己，拉了会把自己拉过去！" : "，不是搬运号 " + mate + "！"), Look.BAD));
                no = "知道了，重新选";
            } else {
                l.add(p.owner().isEmpty() ? new Ask.Line("扔它的人", "不在附近，看不出来。请对一下坐标和牌子上的名字", 0)
                    : new Ask.Line("扔它的人", p.owner() + (mate.isEmpty() ? "，请确认这就是你的搬运号" : "，就是搬运号"), Look.GOOD));
                if (!probe.sure()) l.add(new Ask.Line("", "算下来活板门碰不到它，关上活板门多半也不会触发。", Look.BAD));
                else if (!p.steady()) l.add(new Ask.Line("", "检测的时候它飘出去过。", Look.BAD));
                choices.add(new Ask.Choice(!good ? "还是选它" : odd ? "名字不一样，还是选它" : "确定，就拉这颗", good && !odd, () -> safe.accept(() -> confirm(c, pearls))));
                no = "不对，重新选";
            }
        }
        l.add(new Ask.Line("牌子", c.sign == null ? "没找到" : (text.isBlank() ? "没写字" : "「" + text + "」") + "　" + xyz(c.sign), same == null || proven && !same ? 0 : same ? Look.GOOD : Look.BAD));
        if (Boolean.FALSE.equals(same) && !proven) l.add(new Ask.Line("", "牌子上写的不是搬运号 " + mate + " 的名字，看看是不是点错牌子了！", Look.BAD));
        l.add(new Ask.Line("触发门", xyz(c.door) + (c.armedOpen ? "　开着，一关上就触发" : "　关着"), 0));
        for (Pos p : c.lids) l.add(new Ask.Line("盖子", xyz(p) + "　碰不到珍珠，拉之前先掀开", 0));
        if (!c.armedOpen) l.add(new Ask.Line("", "触发门现在是关着的。一般是开着待命、关上触发，如果你的不是关着待命，先打开它再重新选。", Look.BAD));
        if (!others.isEmpty()) l.add(new Ask.Line("旁边", "还有 " + others.size() + " 颗别的珍珠，不会动。最近的在 " + others.get(0), 0));
        choices.add(new Ask.Choice(no, false, this::again));
        ui.alarm("检测完了，请看弹出的窗口确认");
        mc.gui.setScreen(new Ask(verdict, color, l, choices, this::again));
    }

    /** 不对，回到选择状态再点一次。 */
    private void again() {
        drop();
        if (mode == Mode.CHAMBER) ui.info("没有选上。再右键正确的牌子，或者按 F7 回面板");
    }

    /** 第三步：你点了确定。再核对一遍才存下来。 */
    private void confirm(Chamber c, List<Probe.Pearl> pearls) {
        drop();
        if (mc.level == null || mc.player == null) return;
        BlockState d = mc.level.getBlockState(Space.bp(c.door));
        if (!(d.getBlock() instanceof TrapDoorBlock) || d.getValue(TrapDoorBlock.OPEN) != c.armedOpen) {
            ui.alarm("活板门刚才变了，没有选上。重新右键一次牌子");
            return;
        }
        // 铁活板门用手点不动，只能靠红石，这个插件拉不了
        if (d.getBlock() == Blocks.IRON_TRAPDOOR) {
            ui.alarm("触发用的是铁活板门，用手点不动，这个珍珠点没法用。换成木头或铜的活板门再选");
            return;
        }
        for (Pos lid : c.lids)
            if (mc.level.getBlockState(Space.bp(lid)).getBlock() == Blocks.IRON_TRAPDOOR) {
                ui.alarm("上面的盖子是铁活板门，用手掀不开，这个珍珠点没法用。换成木头或铜的活板门再选");
                return;
            }
        List<String> now = McGame.pearls(c).stream().map(p -> p.getUUID().toString()).toList();
        if (now.size() != pearls.size() || !pearls.isEmpty() && !now.contains(pearls.get(0).id())) {
            ui.alarm("里面的珍珠刚才变了，没有选上。重新右键一次牌子");
            return;
        }
        for (Probe.Pearl p : pearls) {
            c.trust(p.id());
            c.pearlAt = p.at();
        }
        Chamber old = owner.account().chamber;
        // 换了附近的珍珠点，放货的箱子照用；换到别的地方去了就不要了
        if (old != null && old.dim.equals(c.dim)) for (Chest x : old.outputs) if (near(c, x)) c.outputs.add(x);
        if (old != null && c.outputs.size() < old.outputs.size())
            ui.warn("有 " + (old.outputs.size() - c.outputs.size()) + " 个放货的箱子离新的珍珠点太远，已经取消。现在一共 " + c.outputs.size() + " 个");
        stand(c);
        mode = Mode.OFF;
        chosen.accept(c);
        ui.info("珍珠点选好了：" + c.title() + "。以后只拉这一个" + (pearls.isEmpty() ? "" : "，只认你确认的这颗珍珠（" + c.pearlAt + "）"));
        advise(c);
    }

    /** 定下珍珠号站哪。活板门关上以后也要能点到，不然拉完就打不开了。 */
    private void stand(Chamber c) {
        Pos here = new Pos((int) Math.floor(mc.player.getX()), (int) Math.floor(mc.player.getY() + 0.51), (int) Math.floor(mc.player.getZ()));
        Pos best = Finder.stand(c);
        c.botStand = best == null ? here : best;
        if (best == null) ui.warn("附近找不到合适的位置给珍珠号站：要能看到活板门，又不能挨着水柱。请把旁边清出一点空地");
        else if (!best.equals(here)) ui.info("你现在站的地方不太合适（离水柱太近、挡着搬运号出来的路，或者活板门关上以后就点不到了）。开始后珍珠号会自己走到 " + xyz(best) + " 站着");
    }

    /** 选好以后顺手检查一遍，有隐患当场提醒。 */
    private void advise(Chamber c) {
        PearlSim.World w = Space.world(c, owner.account().cfg.shallowOk);
        if (w == null) {
            ui.alarm("活板门下面没找到水柱，搬运号没法放珍珠。确认一下是不是选错了");
            return;
        }
        List<ThrowPlanner.Side> sides = Space.sides(c);
        flaw = ThrowPlanner.why(w, sides);
        trial = Work.run(() -> ThrowPlanner.plans(w, sides));
    }

    /** 试算出来了，告诉你结果。 */
    private void verdict(List<ThrowPlanner.Plan> l) {
        int good = l.size();
        if (good == 0) {
            ui.alarm(flaw != null ? "搬运号在这个珍珠点会放不了珍珠：" + flaw
                : "水柱四边都算不出安全的扔法，搬运号会放不了珍珠。水柱旁边要有能站人的平地，头顶别挡住");
            return;
        }
        // 最宽裕的那一边都离水底不远，才提醒
        double room = l.stream().mapToDouble(p -> p.aim().floor()).max().orElse(9);
        ui.info("试算过了：水柱四边里有 " + good + " 边可以安全地放珍珠" + (room < ThrowPlanner.ROOMY
            ? "。水柱偏浅：珍珠沉到最低时离水底只有 " + String.format(Locale.ROOT, "%.1f", room) + " 格，有空再挖深一格更稳" : ""));
    }

    // ------------------------------------------------------------------ 箱子

    /** 放货的箱子离珍珠点够近。 */
    private static boolean near(Chamber c, Chest x) {
        return x.dist(c.door.x() + 0.5, c.door.y() + 0.5, c.door.z() + 0.5) <= REACH;
    }

    /** 现在选的是哪一份名单。 */
    private List<Chest> list() {
        Account a = owner.account();
        return mode == Mode.SOURCES ? a.sources : a.chamber == null ? List.of() : a.chamber.outputs;
    }

    /** 已经选了几个，给状态栏看。 */
    public int count() {
        return mode == Mode.SOURCES || mode == Mode.OUTPUTS ? list().size() : 0;
    }

    /**
     * 右键按着，准星从上一刻的方向移到现在的方向，中间扫过的都算，甩得快也不会漏。
     * 用的是镜头的位置，隔着几十格、开着自由视角，都是准星指哪选哪。
     */
    private void sweep() {
        Camera cam = mc.gameRenderer.mainCamera();
        float x = cam.xRot(), y = cam.yRot();
        if (aim == null) aim = new float[]{x, y};
        float dx = x - aim[0], dy = Mth.wrapDegrees(y - aim[1]);
        int n = Math.max(1, Math.min(60, (int) Math.ceil(Math.hypot(dx, dy))));
        for (int i = 1; i <= n; i++) {
            Vec3 eye = cam.position(), to = eye.add(Vec3.directionFromRotation(aim[0] + dx * i / n, aim[1] + dy * i / n).scale(SIGHT));
            BlockHitResult hit = mc.level.clip(new ClipContext(eye, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() == HitResult.Type.BLOCK) chest(hit.getBlockPos());
            else no("太远了，" + SIGHT + " 格内才能选。走近一点再点");
        }
        aim = new float[]{x, y};
    }

    /** 扫的时候难免扫到别的东西，按一次只说一声；已经选到箱子了就不说。 */
    private void no(String why) {
        if (!told && adding == null) ui.warn(why);
        told = true;
    }

    /** 按住右键扫过去：碰到的第一个箱子决定这一次是在选还是在取消，后面的都照做，扫到两次也只算一次。 */
    private void chest(BlockPos p) {
        Chest c = McGame.chestAt(p);
        String why = refuse(p, c);
        if (why != null) {
            no(why);
            return;
        }
        List<Chest> l = list();
        if (adding == null) adding = !l.contains(c);
        if (!swept.add(c)) return;
        if (adding ? !l.contains(c) && l.add(c) : l.remove(c)) {
            changed++;
            // 按种类放：新选上的放货箱子，记上现在定的那一类；取消的把它那一条去掉
            Chamber ch = mode == Mode.OUTPUTS ? owner.account().chamber : null;
            if (ch != null) {
                ch.sorts.removeIf(s -> c.equals(s.chest));
                if (adding) ch.kind(c, brush);
            }
        }
    }

    /** 这个不能选的原因，能选返回 null。 */
    private String refuse(BlockPos p, Chest c) {
        if (c == null) return mc.level.getBlockState(p).getBlock() instanceof ChestBlock ? "这是小箱子，只能选大箱子（两个连在一起的）" : "这不是大箱子";
        if (McGame.stuck(c)) return "这个箱子上面压着方块，打不开，不能选";
        Account a = owner.account();
        String dim = mc.level.dimension().identifier().toString();
        if (mode == Mode.SOURCES) {
            if (!a.sources.isEmpty() && !dim.equals(a.sourceDim)) return "之前选的箱子在另一个世界。要换地方的话先点「清空」";
            a.sourceDim = dim;
            return null;
        }
        if (a.chamber == null) return "先选珍珠点，再选放货的箱子";
        if (!dim.equals(a.chamber.dim)) return "这里和珍珠点不在同一个世界，不能选";
        return near(a.chamber, c) ? null : "这个箱子离珍珠点超过 " + REACH + " 格，太远了，不能选";
    }

    /** 右键松开了：存下来，说一声选了几个。 */
    private void lift() {
        if (changed > 0) {
            owner.save();
            int n = count();
            ui.info((adding ? "选上 " : "取消 ") + changed + " 个" + (adding && mode == Mode.OUTPUTS && brush != null ? "（只放" + brush.label + "）" : "") + "，现在一共 " + n
                + (mode == Mode.OUTPUTS ? " 个放货的箱子" + (n > 0 ? "，最多放 " + n * EACH + " 盒" : "") : " 个要搬的箱子"));
        }
        adding = null;
        swept.clear();
        changed = 0;
        told = false;
        aim = null;
    }

    /** 按种类放：接下来选上的放货箱子只放哪一类。null 是什么都可以放。 */
    public Loot.Kind brush;

    /** 选放货的箱子时，顶上多出来的那一句：现在选上的只放哪一类。没定种类就不说。 */
    public String brushed() {
        return mode == Mode.OUTPUTS && brush != null ? BRUSH + brush.label + BRUSH_HOW : "";
    }

    public static final String BRUSH = "现在选上的箱子只放：", BRUSH_HOW = "。想换一类，回面板的「准备」页改";

    /** 换到下一类（step 是 1）或者上一类（-1）。转一圈回到「什么都可以放」。 */
    public void turn(int step) {
        Loot.Kind[] all = Loot.Kind.values();
        int at = brush == null ? 0 : brush.ordinal() + 1, n = all.length + 1;
        at = ((at + step) % n + n) % n;
        brush = at == 0 ? null : all[at - 1];
    }

    /** 把附近的大箱子一次全选上。返回新加了几个。 */
    public static int addAll(Account a, String dim, List<Chest> near) {
        if (!dim.equals(a.sourceDim)) a.sources.clear();
        a.sourceDim = dim;
        int n = 0;
        for (Chest c : near) if (!a.sources.contains(c)) {
            a.sources.add(c);
            n++;
        }
        return n;
    }

    /** 把附近的大箱子一次全选成放货的箱子。离珍珠点太远的不要。已经选了的不动，新的接在后面，一摞挨着一摞。返回新加了几个。 */
    public static int addAll(Chamber c, List<Chest> found, double x, double y, double z) {
        List<Chest> fresh = new ArrayList<>(found);
        fresh.removeIf(q -> !near(c, q) || c.outputs.contains(q));
        Chest last = c.outputs.isEmpty() ? null : c.outputs.get(c.outputs.size() - 1);
        c.outputs.addAll(last == null ? Chest.tidy(fresh, x, y, z) : Chest.tidy(fresh, last.midX(), last.a().y(), last.midZ()));
        return fresh.size();
    }
}
