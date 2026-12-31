package dadou.banyun.mc;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * RusherHack 里开着哪些会坏事的功能。
 * 它不给别的模组看，所以只能读它自己存在电脑上的设置文件（只看，不改）。
 * 这份文件隔一阵才存一次，两个号还共用一份，所以只能拿来提醒，不能当准。
 */
public final class Rusher {
    /** 名字是它自己菜单里的写法。 */
    private static final Map<String, String> BAD = Map.ofEntries(
        Map.entry("Aura", "会抢着转头"),
        Map.entry("AutoCrystal", "会抢着转头"),
        Map.entry("AntiAim", "会乱转头"),
        Map.entry("RotationLock", "会锁住视角"),
        Map.entry("AutoMine", "会拆方块"),
        Map.entry("Nuker", "会拆方块"),
        Map.entry("Scaffold", "会在脚下放方块"),
        Map.entry("AutoWalk", "会一直往前走"),
        Map.entry("AutoArmor", "会把脱下的装备又穿回去"),
        Map.entry("AutoTotem", "会往副手塞东西"),
        Map.entry("InventoryCleaner", "会扔背包里的东西"),
        Map.entry("AutoSorter", "会在背包里挪盒子"),
        Map.entry("HotbarReplenish", "会在背包里挪盒子"),
        Map.entry("Blink", "会扣住数据不发"),
        Map.entry("PingSpoof", "会拖住数据不发"),
        Map.entry("Freecam", "开着时人走不动"),
        Map.entry("Flight", "会让人飘着"),
        Map.entry("Speed", "会走过头"),
        Map.entry("Jesus", "会踩在水面上，进不了水柱"),
        Map.entry("Anchor", "会把人往坑里吸"),
        Map.entry("Parkour", "会在边沿乱跳"),
        Map.entry("Timer", "会打乱节奏"),
        Map.entry("TickShift", "会打乱节奏")
    );

    private static volatile List<String> bad = List.of();
    private static volatile boolean quits;
    /** 掉线会不会自己连回来；血少到多少会自己下线，0 是不会；下线的时候会不会顺手关掉自动重连。 */
    private static volatile boolean rejoins, mute, totem;
    private static volatile float quitAt;
    /** 看到的是它什么时候存的。0 是还没看到过。 */
    private static volatile long saved;
    private static Thread reader;

    private Rusher() {
    }

    /** 开始看。每隔几秒看一眼文件变了没有，变了才读。都在后台做，不占游戏的时间。 */
    public static void start(Path game) {
        if (reader != null) return;
        Path dir = game.resolve("rusherhack").resolve("config").resolve("modules");
        reader = new Thread(() -> {
            Path was = null;
            long at = 0;
            while (true) {
                try {
                    Path f = newest(dir);
                    long t = f == null ? 0 : Files.getLastModifiedTime(f).toMillis();
                    if (f != null && (t != at || !f.equals(was))) {
                        read(Files.readString(f));
                        saved = t;
                        was = f;
                        at = t;
                    }
                } catch (IOException | RuntimeException ignored) {
                    // 正好在存盘，或者格式变了：这次看不到就算了
                }
                try {
                    Thread.sleep(4000);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "dadou-banyun-rusher");
        reader.setDaemon(true);
        reader.start();
    }

    /** 可能有好几套设置，正在用的那套才会一直存，所以看最新的。 */
    private static Path newest(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return null;
        Path best = null;
        long t = 0;
        try (DirectoryStream<Path> l = Files.newDirectoryStream(dir, "*.json")) {
            for (Path p : l) {
                long x = Files.getLastModifiedTime(p).toMillis();
                if (best == null || x > t) {
                    best = p;
                    t = x;
                }
            }
        }
        return best;
    }

    static void read(String text) {
        List<String> l = new ArrayList<>();
        boolean quit = false, back = false, hush = false, charm = false;
        float low = 0;
        for (JsonElement e : JsonParser.parseString(text).getAsJsonArray()) {
            JsonObject o = e.getAsJsonObject();
            if (!yes(o, "toggled") || !o.has("name")) continue;
            String name = o.get("name").getAsString();
            JsonArray s = o.has("settings") && o.get("settings").isJsonArray() ? o.getAsJsonArray("settings") : new JsonArray();
            if (name.equals("AutoTotem")) charm = true;
            if (name.equals("AutoReconnect")) back = true;
            else if (name.equals("AutoDisconnect")) {
                quit = on(s, "health");
                hush = on(s, "stopautorc");
                if (quit) low = amount(s);
            }
            else if (name.equals("AntiAFK") && (on(s, "jump") || on(s, "rotate") || on(s, "sneak") || on(s, "move"))) l.add("AntiAFK 会乱动、乱转头，珍珠会扔歪");
            else if (BAD.containsKey(name)) l.add(name + " " + BAD.get(name));
        }
        bad = List.copyOf(l);
        quits = quit;
        rejoins = back;
        mute = hush;
        totem = charm;
        quitAt = low;
    }

    /** 血少到多少自己下线。写在「health」那一项里面。 */
    private static float amount(JsonArray settings) {
        for (JsonElement e : settings) {
            JsonObject o = e.getAsJsonObject();
            if (!o.has("name") || !o.get("name").getAsString().equals("health") || !o.has("subSettings")) continue;
            for (JsonElement q : o.getAsJsonArray("subSettings")) {
                JsonObject v = q.getAsJsonObject();
                if (v.has("name") && v.get("name").getAsString().equals("amount") && v.has("value") && v.get("value").isJsonPrimitive() && v.getAsJsonPrimitive("value").isNumber()) return Math.max(0.5f, v.get("value").getAsFloat());
            }
        }
        return 0.5f;
    }

    /** 这个功能里某一项开着没有。 */
    private static boolean on(JsonArray settings, String name) {
        for (JsonElement e : settings) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("name") && o.get("name").getAsString().equals(name)) return yes(o, "value");
        }
        return false;
    }

    private static boolean yes(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.getAsJsonPrimitive(key).isBoolean() && o.get(key).getAsBoolean();
    }

    /** 开着的会捣乱的功能，每个带一句会怎样。 */
    public static List<String> bad() {
        return bad;
    }

    /** 血量低就自动退出的那个功能开着。 */
    public static boolean quits() {
        return quits;
    }

    /** 掉线会自己连回来。 */
    public static boolean rejoins() {
        return rejoins;
    }

    /** 血少到多少会自己下线。不会就是 0。 */
    public static float quitAt() {
        return quitAt;
    }

    /** 会自己把图腾拿到手上。 */
    public static boolean totem() {
        return totem;
    }

    /** 自己下线的时候，会顺手把自动重连关掉。 */
    public static boolean mute() {
        return mute;
    }

    /** 上面这些是它什么时候存的。没装它、还没看到就是 0。它隔几分钟才存一次。 */
    public static long saved() {
        return saved;
    }
}
