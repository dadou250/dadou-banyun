package dadou.banyun;

import dadou.banyun.core.Work;
import meteordevelopment.meteorclient.MeteorClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 插件自己的日志，出了问题看它就知道当时发生了什么。
 *
 * 一个号一个文件：logs/dadou/账号名.log。写满 4 MB 就换新的，旧的留两份。写文件都在后台，不会让画面等。
 */
public final class Diary {
    private static final long FULL = 4 << 20;
    private static final int KEEP = 2;
    /** 还没写进去的，最多攒这么多行。 */
    private static final int MOST = 4000;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS");

    private static final ConcurrentLinkedQueue<String> wait = new ConcurrentLinkedQueue<>();
    private static volatile Path file;
    private static String last = "";
    private static int same;

    private Diary() {
    }

    /** 开始写。换了账号就换一个文件。 */
    static synchronized void start(Path logs, String who) {
        Path f = logs.resolve("dadou").resolve(who.replaceAll("[^A-Za-z0-9_.-]", "_") + ".log");
        if (f.equals(file)) return;
        if (file != null) flush();
        file = f;
        last = "";
        same = 0;
        put("");
        add("打开", "======== 游戏打开了，账号 " + who + " ========\n  " + mods());
    }

    /** 装的是哪些、各是第几版。看日志的时候先看这一行。 */
    private static String mods() {
        StringBuilder b = new StringBuilder();
        FabricLoader f = FabricLoader.getInstance();
        for (String id : new String[]{"dadou-banyun", "minecraft", "fabricloader", "fabric-api", "meteor-client", "baritone", "baritone-meteor", "singularity", "viafabricplus", "rusherhack", "xaeroworldmap", "sodium"})
            f.getModContainer(id).ifPresent(m -> b.append(b.isEmpty() ? "" : "，").append(id).append(' ').append(m.getMetadata().getVersion().getFriendlyString()));
        return b.append("，一共 ").append(f.getAllMods().size()).append(" 个模组。Java ").append(System.getProperty("java.version")).append("，").append(System.getProperty("os.name"))
            .append("，最多能用内存 ").append(Runtime.getRuntime().maxMemory() >> 20).append(" MB").toString();
    }

    /** 日志放在哪。还没开始写是 null。 */
    public static Path file() {
        return file;
    }

    public static void add(String tag, String text) {
        String s = "[" + tag + "] " + text;
        synchronized (Diary.class) {
            // 一模一样的话连着说，只记一次，后面写一句重复了几次
            if (s.equals(last)) {
                same++;
                return;
            }
            if (same > 0) put("[" + tag + "] （上面那句又说了 " + same + " 次）");
            same = 0;
            last = s;
            put(s);
        }
    }

    private static void put(String s) {
        if (wait.size() < MOST) wait.add(s.isEmpty() ? "\n" : LocalDateTime.now().format(TIME) + " " + s + "\n");
    }

    public static void error(String tag, String text, Throwable e) {
        StringWriter w = new StringWriter();
        e.printStackTrace(new PrintWriter(w));
        String[] l = w.toString().strip().split("\\R");
        StringBuilder b = new StringBuilder(text);
        for (int i = 0; i < Math.min(l.length, 40); i++) b.append("\n    ").append(l[i].strip());
        add(tag, b.toString());
    }

    /** 每秒叫一次：攒下的交给后台去写。 */
    static void tick() {
        if (file == null || wait.isEmpty()) return;
        Work.run(() -> {
            flush();
            return null;
        });
    }

    /** 现在就写完。关游戏的时候用。 */
    static synchronized void flush() {
        Path f = file;
        if (f == null || wait.isEmpty()) return;
        StringBuilder b = new StringBuilder();
        for (String s; (s = wait.poll()) != null; ) b.append(s);
        try {
            Files.createDirectories(f.getParent());
            if (Files.exists(f) && Files.size(f) > FULL) roll(f);
            boolean fresh = !Files.exists(f);
            if (fresh) b.insert(0, "大豆的狩猎助手 的日志。里面有真实坐标，不要发给不认识的人。\n");
            Files.writeString(f, b, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            MeteorClient.LOG.warn("大豆狩猎：日志没写成：{}", e.toString());
        }
    }

    private static void roll(Path f) throws IOException {
        for (int i = KEEP; i >= 1; i--) {
            Path a = i == 1 ? f : old(f, i - 1), b = old(f, i);
            if (Files.exists(a)) Files.move(a, b, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Path old(Path f, int i) {
        String n = f.getFileName().toString();
        return f.resolveSibling(n.substring(0, n.length() - 4) + "." + i + ".log");
    }
}
