package dadou.banyun.mc;

import dadou.banyun.Diary;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.block.Blocks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Singularity 的 navigator，它自己的寻路。
 *
 * 它没有公开源码，这里只是按名字去叫它现成的公开方法、看它现在的状态，没有用它的代码。没装它，或者以后它改了名字，就当没有。
 */
public final class Navigator {
    private static final String NAME = "mod.kelvinlby.singularity.executor.navigate.Navigation", KEY = "module.singularity.navigator.";

    /** 请它先别动的时候，用这个当名字。 */
    private static final Object ME = new Object() {
        @Override
        public String toString() {
            return "大豆的狩猎助手";
        }
    };

    /** 它说的话里，哪些是关掉再开也没用的。 */
    public enum Why {
        /** 看不出来，或者就是卡住了。 */
        NONE(""),
        /** 已经知道的那种卡法：一直说「在算能不能飞过去」，其实早就不算了。 */
        ROUTING("它一直说在算能不能飞过去，其实已经停了"),
        /** 也是已经知道的：站在地上等一条走路的路线，一直等不到。 */
        PATH("它站在地上等走路的路线，一直等不到"),
        ROCKETS("没有烟花了"), ELYTRA("没有能用的鞘翅了"), SUPPLY("在等补给：末影箱里没有烟花，或者背包没有空位"), QUEUE("还在排队");

        public final String label;

        Why(String label) {
            this.label = label;
        }

        /** 已经摸清的卡法，不用等满两分钟。 */
        public boolean known() {
            return this == ROUTING || this == PATH;
        }

        /** 要人来补东西，关掉再开没有用。 */
        public boolean human() {
            return this == ROCKETS || this == ELYTRA || this == SUPPLY;
        }
    }

    /**
     * 它现在的样子。
     *
     * @param on     开着
     * @param paused 被别的功能暂停了
     * @param by     被谁暂停的
     * @param phase  走到哪一步
     * @param status 它自己写在屏幕上的那句话
     * @param x,z    要去的地方
     * @param walk   这一趟是走路，不是飞
     * @param quit   关着，而且是它自己停下来的：到了，或者放弃了。你关的不算
     */
    public record See(boolean on, boolean paused, List<String> by, String phase, String status, int x, int z, boolean walk, boolean quit, Why why) {
    }

    private static boolean looked;
    private static Class<?> nav;
    private static Method active, status, turnOn, turnOff, setTarget, pause, resume, paused, tr;
    private static Field phase, tx, tz, walkTrip, pausers, generation;
    private static boolean held;

    private Navigator() {
    }

    private static boolean ready() {
        if (looked) return nav != null;
        looked = true;
        if (!FabricLoader.getInstance().isModLoaded("singularity")) return false;
        try {
            Class<?> c = Class.forName(NAME);
            active = c.getMethod("active");
            status = method(c, "status");
            turnOn = method(c, "turnOn", int.class, int.class);
            turnOff = method(c, "turnOff");
            setTarget = method(c, "setTarget", int.class, int.class);
            pause = method(c, "pause", Object.class);
            resume = method(c, "resume", Object.class);
            paused = method(c, "paused");
            phase = field(c, "phase");
            tx = field(c, "targetX");
            tz = field(c, "targetZ");
            walkTrip = field(c, "walkTrip");
            pausers = field(c, "pausers");
            generation = field(c, "generation");
            try {
                tr = Class.forName("mod.kelvinlby.singularity.i18n.I18n").getMethod("tr", String.class, Object[].class);
            } catch (ReflectiveOperationException e) {
                tr = null;
            }
            nav = c;
            Diary.add("飞行", "找到 Singularity " + version() + " 的 navigator" + (able() ? "" : "，但是少了几个方法，只能看，不能帮它重新开"));
        } catch (ReflectiveOperationException | LinkageError e) {
            Diary.add("飞行", "找不到 Singularity 的 navigator，可能是它换了版本：" + e);
        }
        return nav != null;
    }

    private static Method method(Class<?> c, String name, Class<?>... args) {
        try {
            return c.getMethod(name, args);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static Field field(Class<?> c, String name) {
        try {
            Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static Object get(Field f) {
        try {
            return f == null ? null : f.get(null);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static Object call(Method m, Object... args) {
        if (m == null) return null;
        try {
            return m.invoke(null, args);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Throwable t = e.getCause() == null ? e : e.getCause();
            Diary.error("飞行", "叫 navigator 的 " + m.getName() + " 时出错", t);
            return null;
        }
    }

    /** 装的是第几版。没装是空的。 */
    public static String version() {
        return FabricLoader.getInstance().getModContainer("singularity").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("");
    }

    /** 能不能帮它关掉再开。 */
    public static boolean able() {
        return nav != null && turnOn != null && turnOff != null && tx != null && tz != null;
    }

    /** 装了，而且能帮它重新开。 */
    public static boolean here() {
        return ready() && able();
    }

    /** 它开着没有。没装、问不到就是 null。 */
    public static Boolean on() {
        return ready() ? (Boolean) call(active) : null;
    }

    /** 看一眼。没装返回 null。 */
    public static See see() {
        Boolean on = on();
        if (on == null) return null;
        String say = String.valueOf(call(status));
        List<String> by = new ArrayList<>();
        if (get(pausers) instanceof Collection<?> all) for (Object o : all) if (o != ME) by.add(o.getClass().getSimpleName());
        boolean stop = Boolean.TRUE.equals(call(paused));
        String at = String.valueOf(get(phase));
        return new See(on, stop, by, at, say.equals("null") ? "" : say, number(tx), number(tz), get(walkTrip) != null, !on && at.equals("DONE") && !is(say, "status.halted"), why(say));
    }

    /** 它自己的设置。看不到是 null。 */
    private static Object config() {
        if (!ready()) return null;
        try {
            Method m = nav.getDeclaredMethod("config");
            m.setAccessible(true);
            return m.invoke(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static Object setting(String name) {
        Object c = config();
        try {
            return c == null ? null : value(c, name);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** 落地补烟花的时候会不会避开火：它的 Avoid Blocks 里有没有火。看不到是 null。 */
    public static Boolean shuns() {
        return setting("avoid") instanceof Collection<?> c ? c.contains(Blocks.FIRE) && c.contains(Blocks.SOUL_FIRE) : null;
    }

    /** 烟花快用完了会不会自己落地补。看不到是 null。 */
    public static Boolean refills() {
        return setting("autoReplenish") instanceof Boolean b ? b : null;
    }

    /** 它的某个功能。没有是 null。 */
    private static Object find(String id) throws ReflectiveOperationException {
        if (!FabricLoader.getInstance().isModLoaded("singularity")) return null;
        Object o = Class.forName("mod.kelvinlby.singularity.features.module.ModuleManager").getMethod("get", String.class).invoke(null, id);
        return o instanceof Optional<?> q ? q.orElse(null) : null;
    }

    /** Singularity 的某个功能开着没有。没装、问不到就是没开。 */
    public static boolean module(String id) {
        try {
            Object m = find(id);
            return m != null && Boolean.TRUE.equals(m.getClass().getMethod("enabled").invoke(m));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** 替你在它的 Avoid Blocks 里加上火，和你自己在它的菜单里点是一样的。你在面板上点了按钮才会做。返回成没成。 */
    public static boolean shun() {
        try {
            Object m = find("navigator"), all = m == null ? null : m.getClass().getMethod("settings").invoke(m);
            Object s = all != null && all.getClass().getMethod("find", String.class).invoke(all, "Avoid Blocks") instanceof Optional<?> q ? q.orElse(null) : null;
            if (s == null) return false;
            Method has = s.getClass().getMethod("contains", String.class), flip = s.getClass().getMethod("toggle", String.class);
            for (String id : List.of("minecraft:fire", "minecraft:soul_fire")) if (!Boolean.TRUE.equals(has.invoke(s, id))) flip.invoke(s, id);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Diary.add("飞行", "没能在 navigator 的 Avoid Blocks 里加上火：" + e);
            return false;
        }
        boolean ok = Boolean.TRUE.equals(shuns());
        Diary.add("飞行", ok ? "你点了「替我加上」：navigator 的 Avoid Blocks 里加上了 fire 和 soul_fire" : "点了「替我加上」，可是 navigator 还是没避开火");
        return ok;
    }

    /** 现在的目的地，还有第几次定的路线。它自己偷偷换目的地的时候，后面那个数不变。每刻都看，所以尽量省事。 */
    public static long[] goal() {
        return ready() ? new long[]{number(tx), number(tz), get(generation) instanceof Long g ? g : 0} : null;
    }

    private static int number(Field f) {
        return get(f) instanceof Integer i ? i : 0;
    }

    private static Why why(String say) {
        if (is(say, "status.routing")) return Why.ROUTING;
        if (say.equals("waiting for a path")) return Why.PATH; // 这一句它没有翻译
        if (is(say, "reason.no-rockets") || is(say, "supply.rockets") || is(say, "supply.rockets.inline")) return Why.ROCKETS;
        if (is(say, "reason.no-elytra") || is(say, "supply.elytra") || is(say, "supply.elytra.inline") || is(say, "reason.elytra-worn")) return Why.ELYTRA;
        if (is(say, "status.refill-wait") || is(say, "status.room-wait") || is(say, "status.supply-blocked")) return Why.SUPPLY;
        if (is(say, "status.queue")) return Why.QUEUE;
        return Why.NONE;
    }

    /** 屏幕上写的是不是这一句。它有好几种语言，所以要问它自己这句现在怎么写。 */
    private static boolean is(String say, String key) {
        if (tr == null || say == null || say.isEmpty()) return false;
        try {
            return say.equals(tr.invoke(null, KEY + key, new Object[0]));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ 动手

    public static void off() {
        call(turnOff);
    }

    /** 开起来，去这个地方。 */
    public static void on(int x, int z) {
        call(turnOn, x, z);
    }

    /**
     * 它正飞着的时候，只换目的地，不关它。它会在半空停一下、重新算路，然后接着飞，不用重新起飞一次。
     * 用的是它自己公开的「改目的地」。返回叫没叫成；这一版没有这个的话是 false，那就只能关掉再开。
     */
    public static boolean aim(int x, int z) {
        if (setTarget == null || !ready()) return false;
        try {
            setTarget.invoke(null, x, z);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Diary.error("飞行", "叫 navigator 换目的地时出错", e.getCause() == null ? e : e.getCause());
            return false;
        }
    }

    /** 请它先别动：走路的时候，别的功能可能会替你把它打开。 */
    public static void hold() {
        if (held || pause == null || resume == null || !ready()) return;
        held = true;
        call(pause, ME);
    }

    /** 好了，可以动了。每一条路最后都要叫到这里，不然它会一直停着。 */
    public static void release() {
        if (!held) return;
        held = false;
        call(resume, ME);
    }

    public static boolean held() {
        return held;
    }

    /** 替别的功能放开它。返回放开了谁。那个功能还想停的话，自己会再停一次。 */
    public static List<String> free() {
        List<String> who = new ArrayList<>();
        if (resume != null && get(pausers) instanceof Collection<?> all) for (Object o : List.copyOf(all)) if (o != ME) {
            who.add(o.getClass().getSimpleName());
            call(resume, o);
        }
        return who;
    }

    /** 出毛病时要看的细节，写进日志。 */
    public static String detail() {
        if (!ready()) return "没装 navigator";
        StringBuilder b = new StringBuilder();
        for (String f : new String[]{"landFor", "settledTicks", "departureAllowed", "departureWalk", "rejectedLaunches", "phaseTicks", "joinTicks", "dropping", "highwayTrip", "swimStart", "lowDurability", "resumeTask", "pauseDeferred", "guest", "listener"}) {
            Object v = get(field(nav, f));
            String s = v == null ? "无" : v instanceof Collection<?> c ? c.size() + " 个" : v instanceof Number || v instanceof Boolean || v instanceof Enum<?> ? v.toString() : v.getClass().getSimpleName();
            b.append(b.isEmpty() ? "" : "，").append(f).append('=').append(s);
        }
        try { // 路线算到哪了
            Object e = get(field(nav, "engine"));
            Object p = e == null ? null : value(e, "path"), r = p == null ? null : value(p, "result");
            b.append("，路线=").append(r == null ? "无" : value(r, "status"));
            if (e != null) b.append("，算过 ").append(value(e, "completed")).append(" 次");
        } catch (ReflectiveOperationException | RuntimeException e) {
            b.append("，路线看不到");
        }
        return b.toString();
    }

    private static Object value(Object o, String name) throws ReflectiveOperationException {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }
}
