package dadou.banyun;

import meteordevelopment.meteorclient.MeteorClient;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 看门的线程。整个游戏停住的时候，游戏自己什么都做不了，所以由它从旁边看一眼：主线程正卡在哪一行、在等谁。
 * 停住结束以后写进 logs/dadou-stall-账号名.log。两个客户端会互相盖掉 latest.log，所以各写各的文件。
 */
public final class Watch {
    /** 停了这么多毫秒就看第一眼，之后隔得越来越久。 */
    private static final long[] LOOK = {600, 1200, 2500, 5000, 10_000, 20_000, 40_000, 80_000};
    /** 每一眼最多记多少层。 */
    private static final int DEEP = 45;
    private static final long BIG = 1 << 20;

    /** 看到的一眼。 */
    private record Glance(long after, String state, String waits, List<String> stack, List<String> owner) {
        boolean same(Glance g) {
            return g != null && state.equals(g.state) && waits.equals(g.waits) && stack.equals(g.stack);
        }
    }

    private static volatile Thread game;
    private static volatile long beat;
    private static volatile Path dir;
    private static volatile String who = "";
    /** 看到的都放在这里。只有看门线程往里加，主线程醒来以后才读。 */
    private static final List<Glance> seen = new ArrayList<>();

    private Watch() {
    }

    /** 主线程每跑一下就叫一次。 */
    static void beat() {
        beat = System.nanoTime();
    }

    /** 开始看门。要在主线程里叫；叫过了再叫，只是换个账号名。 */
    static void start(Path logs, String name) {
        dir = logs;
        who = name;
        if (game != null) return;
        beat();
        game = Thread.currentThread();
        Thread t = new Thread(Watch::run, "dadou-banyun-watch");
        t.setDaemon(true);
        t.setPriority(Thread.MAX_PRIORITY);
        t.start();
    }

    private static void run() {
        int looks = 0;
        long about = 0;
        while (true) {
            try {
                Thread.sleep(100);
                long from = beat;
                if (from != about) {
                    about = from;
                    looks = 0;
                }
                long ms = (System.nanoTime() - from) / 1_000_000;
                if (looks >= LOOK.length || ms < LOOK[looks]) continue;
                Glance g = look(ms);
                synchronized (seen) {
                    if (beat != from) continue; // 刚好醒了
                    if (looks == 0) seen.clear();
                    seen.add(g);
                }
                while (looks < LOOK.length && ms >= LOOK[looks]) looks++;
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException | LinkageError e) {
                MeteorClient.LOG.warn("大豆搬运：看门线程出错了", e);
                return;
            }
        }
    }

    private static Glance look(long ms) {
        ThreadMXBean b = ManagementFactory.getThreadMXBean();
        ThreadInfo i = b.getThreadInfo(new long[]{game.threadId()}, false, false)[0];
        if (i == null) return new Glance(ms, "没了", "", List.of(), List.of());
        List<String> owner = List.of();
        if (i.getLockOwnerId() > 0) {
            ThreadInfo o = b.getThreadInfo(new long[]{i.getLockOwnerId()}, false, false)[0];
            if (o != null) owner = lines(o.getStackTrace());
        }
        String waits = i.getLockName() == null ? "" : i.getLockName() + (i.getLockOwnerName() == null ? "" : "，被线程「" + i.getLockOwnerName() + "」占着");
        return new Glance(ms, i.getThreadState() + (i.isInNative() ? "（在系统或驱动里面）" : ""), waits, lines(i.getStackTrace()), owner);
    }

    private static List<String> lines(StackTraceElement[] s) {
        List<String> l = new ArrayList<>();
        for (int k = 0; k < s.length && k < DEEP; k++) l.add(s[k].toString());
        return l;
    }

    // ------------------------------------------------------------------ 醒来以后

    /**
     * 主线程醒了，看看刚才卡在哪。没看到返回空字串。
     *
     * @param ms 一共停了多少毫秒
     * @param at 当时开着什么界面
     */
    static String woke(double ms, String at) {
        List<Glance> l;
        synchronized (seen) {
            l = List.copyOf(seen);
            seen.clear();
        }
        if (l.isEmpty()) return "";
        // 看得最久的那一眼最能说明问题
        String where = where(l.get(l.size() - 1).stack);
        write(ms, at, where, l);
        return where;
    }

    /** 哪个包算谁的。从上往下找，第一个认得的就是正在干活的那个。 */
    private static final String[][] OWNERS = {
        {"com.mojang.text2speech", "游戏自带的旁白（读屏幕的那个声音）"},
        {"net.minecraft.client.GameNarrator", "游戏自带的旁白（读屏幕的那个声音）"},
        {"org.lwjgl.sdl.", "系统的窗口、鼠标或键盘"},
        {"org.lwjgl.opengl.", "显卡驱动"},
        {"org.lwjgl.vulkan.", "显卡驱动"},
        {"org.lwjgl.openal.", "声音设备"},
        {"com.mojang.renderpearl.", "显卡驱动"},
        {"org.rusherhack.", "RusherHack"},
        {"mod.kelvinlby.singularity.", "Singularity"},
        {"meteordevelopment.discordipc.", "Meteor 的 Discord 状态"},
        {"meteordevelopment.", "Meteor"},
        {"xaeroplus.", "XaeroPlus 地图"},
        {"xaero.", "Xaero 地图"},
        {"com.viaversion.", "ViaFabricPlus"},
        {"com.stash.hunt.", "jefff-mod"},
        {"baritone.", "Baritone 寻路"},
        {"dadou.banyun.", "这个搬运插件"},
        {"net.minecraft.", "游戏自己"},
        {"com.mojang.", "游戏自己"},
    };

    private static String owner(String line) {
        // 带模块名的写法是 knot//包名.类.方法(文件:行)
        String s = line.substring(line.lastIndexOf('/', Math.max(0, line.indexOf('('))) + 1);
        for (String[] o : OWNERS) if (s.startsWith(o[0])) return o[1];
        return null;
    }

    /** 一句人话：卡在谁那里，是谁叫它做的。 */
    static String where(List<String> stack) {
        String first = null, call = null, line = "";
        for (String s : stack) {
            String o = owner(s);
            if (o == null) continue;
            if (first == null) {
                first = o;
                line = s;
            } else if (!o.equals(first) && !o.equals("游戏自己")) {
                call = o;
                break;
            }
        }
        if (first == null) return stack.isEmpty() ? "" : stack.get(0);
        int par = line.indexOf('('), dot = line.lastIndexOf('.', par), up = line.lastIndexOf('.', dot - 1);
        return first + "（" + line.substring(up + 1, par) + "）" + (call == null ? "" : "，是 " + call + " 叫它做的");
    }

    private static void write(double ms, String at, String where, List<Glance> l) {
        Path d = dir;
        if (d == null) return;
        StringBuilder s = new StringBuilder();
        MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        s.append("======== ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))).append("  ").append(who).append('\n');
        s.append(String.format(Locale.ROOT, "整个游戏停了 %.1f 秒，当时开着：%s%n", ms / 1000, at));
        s.append("卡在：").append(where).append('\n');
        s.append(String.format(Locale.ROOT, "游戏内存：用了 %d MB，最多 %d MB。%s%n", heap.getUsed() >> 20, heap.getMax() >> 20, machine()));
        Glance was = null;
        for (Glance g : l) {
            s.append(String.format(Locale.ROOT, "-- 停到 %.1f 秒时：", g.after / 1000.0));
            if (g.same(was)) {
                s.append("和上面一样\n");
                continue;
            }
            was = g;
            s.append(g.state).append(g.waits.isEmpty() ? "" : "，在等 " + g.waits).append('\n');
            for (String x : g.stack) s.append("    ").append(x).append('\n');
            if (!g.owner.isEmpty()) {
                s.append("  占着它的线程在做：\n");
                for (String x : g.owner) s.append("    ").append(x).append('\n');
            }
        }
        s.append('\n');
        String text = s.toString();
        Path f = d.resolve("dadou-stall-" + (who.isEmpty() ? "menu" : who.replaceAll("[^A-Za-z0-9_]", "_")) + ".log");
        Thread t = new Thread(() -> {
            try {
                Files.createDirectories(d);
                if (Files.exists(f) && Files.size(f) > BIG) Files.move(f, f.resolveSibling(f.getFileName() + ".old"), StandardCopyOption.REPLACE_EXISTING);
                Files.writeString(f, text, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                MeteorClient.LOG.warn("大豆搬运：停住的记录没写成", e);
            }
        }, "dadou-banyun-watch-save");
        t.setDaemon(true);
        t.start();
    }

    /** 整台电脑还剩多少内存。快用光时 Windows 会把东西挪到硬盘上，一碰就要等很久。 */
    private static String machine() {
        try {
            if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean o)
                return String.format(Locale.ROOT, "电脑内存：还剩 %d MB，一共 %d MB", o.getFreeMemorySize() >> 20, o.getTotalMemorySize() >> 20);
        } catch (RuntimeException | LinkageError ignored) {
            // 拿不到就算了
        }
        return "";
    }
}
