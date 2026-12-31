package dadou.banyun;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * 把要紧的事发到你手机上。平时关着，你打开了才发。
 *
 * 默认用 ntfy：免费、不用注册，手机上装它的 App，订阅一个名字就能收。名字是随机的一串，知道名字的人都能看到消息，
 * 所以消息里不写坐标，也不写在哪个服。也认 Bark、Server 酱、Discord 的链接。
 * 设置存在 phone.json 里，两个窗口共用，在一边设好就行。
 */
public final class Phone {
    public enum Kind {
        NTFY("ntfy"), BARK("Bark"), SERVER("Server 酱"), DISCORD("Discord"), UNKNOWN("");

        public final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    private static final class Saved {
        boolean on;
        /** 发到哪里：一个网址。 */
        String to = "";
        /** 手机遥控：听不听手机上发来的指令。只有 ntfy 能用。 */
        boolean remote;
        /** 指令从哪个名字来。和收通知的名字不是同一个。 */
        String cmd = "";
        /** 人不在电脑前的时候，隔多少分钟报一次进度。0 是不报。 */
        int every = 60;
        /** 通知上的按钮点了没反应的手机，换成「打开一个网页」的方式。 */
        boolean links;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String HOST = "https://ntfy.sh/";
    /** 只有测试的时候用：把 ntfy 换成本机的一个假服务器。平时是空的。 */
    static String lab = System.getProperty("dadou.ntfy", "");
    /** 多久以前发的指令就不听了（秒）。断线重连以后，太久以前点的按钮不能再生效。 */
    static final long STALE = 120;
    /** 这么久一个字都没收到（ntfy 平时每 45 秒会发一个空的过来），就当连接断了，重新连。 */
    private static final long SILENT = 150_000;
    /** 好认、好打的字，不会把 0 和 o、1 和 l 弄混。 */
    private static final String EASY = "abcdefghjkmnpqrstuvwxyz23456789";
    /** 同一句话多久以内不重复发；一小时最多发几条。 */
    private static final long SAME = 60_000, HOUR = 3_600_000;
    private static final int MOST = 60;

    private final Path file;
    /** 发完了告诉谁。会在别的线程里叫。 */
    private final Consumer<String> done;
    private final ExecutorService line = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "dadou-banyun-phone");
        t.setDaemon(true);
        return t;
    });

    private Saved saved = new Saved();
    private long stamp = -1, nextLook;
    private String last = "";
    private long lastAt;
    private final ArrayDeque<Long> sent = new ArrayDeque<>();
    /** 上一次发出去是什么时候、成没成。0 是还没发过。 */
    private volatile long at;
    private volatile String trouble = "";
    private volatile HttpClient web;

    Phone(Path dir, Consumer<String> done) {
        this.file = dir.resolve("phone.json");
        this.done = done;
        look();
    }

    // ------------------------------------------------------------------ 设置

    /** 另一个窗口改了设置的话，这边也跟着换。 */
    void tick() {
        long now = System.currentTimeMillis();
        if (now < nextLook) return;
        nextLook = now + 3000;
        look();
        ears(now);
    }

    private void look() {
        try {
            if (!Files.exists(file)) return;
            long t = Files.getLastModifiedTime(file).toMillis();
            if (t == stamp) return;
            stamp = t;
            Saved s = GSON.fromJson(Files.readString(file), Saved.class);
            if (s != null) saved = s;
            if (saved.to == null) saved.to = "";
            if (saved.cmd == null || !saved.cmd.matches("[-_A-Za-z0-9]{16,64}")) saved.cmd = "";
            saved.every = saved.every <= 0 ? 0 : Math.max(10, Math.min(720, saved.every));
        } catch (IOException | JsonParseException e) {
            // 正好在写，下次再看
        }
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            Path t = file.resolveSibling("phone.json.tmp");
            Files.writeString(t, GSON.toJson(saved));
            Files.move(t, file, StandardCopyOption.REPLACE_EXISTING);
            stamp = Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            done.accept("手机通知的设置没存上：" + e.getMessage());
        }
    }

    public boolean on() {
        return saved.on;
    }

    /** 开关。第一次打开时起一个随机的名字。 */
    public void flip() {
        saved.on = !saved.on;
        if (saved.on && saved.to.isEmpty()) fresh();
        save();
    }

    private void fresh() {
        saved.to = HOST + name("dadou-", 10);
    }

    private static String name(String head, int n) {
        SecureRandom r = new SecureRandom();
        StringBuilder s = new StringBuilder(head);
        for (int i = 0; i < n; i++) s.append(EASY.charAt(r.nextInt(EASY.length())));
        return s.toString();
    }

    // ------------------------------------------------------------------ 遥控的设置

    /** 手机遥控开着，而且用得了（只有 ntfy 能用）。 */
    public boolean remote() {
        return saved.on && saved.remote && kind() == Kind.NTFY && !saved.cmd.isEmpty();
    }

    /** 你把遥控的开关打开了没有。 */
    public boolean wantsRemote() {
        return saved.remote;
    }

    /** 开关。第一次打开时给指令起一个随机的名字，比收通知的那个长得多。 */
    public void flipRemote() {
        saved.remote = !saved.remote;
        if (saved.remote && saved.cmd.isEmpty()) saved.cmd = name("dadou-c-", 16);
        save();
    }

    /** 指令的名字换一个：旧的按钮就都不管用了。 */
    public void renewCmd() {
        saved.cmd = name("dadou-c-", 16);
        save();
    }

    public String cmd() {
        return saved.cmd;
    }

    /** 隔多少分钟报一次进度，0 是不报。 */
    public int every() {
        return saved.every;
    }

    public void every(int minutes) {
        saved.every = minutes <= 0 ? 0 : Math.max(10, Math.min(720, minutes));
        save();
    }

    public boolean links() {
        return saved.links;
    }

    public void flipLinks() {
        saved.links = !saved.links;
        save();
    }

    /** 遥控连得上连不上，给面板看的。好着就是空的。 */
    public String earTrouble() {
        return earTrouble;
    }

    /** 遥控正连着。 */
    public boolean hearing() {
        return ear != null && earTrouble.isEmpty() && heardAt != 0;
    }

    /** 换一个新名字：旧的名字被别人知道了的时候用。 */
    public void renew() {
        fresh();
        trouble = "";
        at = 0;
        save();
    }

    /** 填一个自己的链接。认不出来就不收，返回为什么。 */
    public String use(String link) {
        String s = link == null ? "" : link.strip();
        if (s.isEmpty()) return "剪贴板里没有字。先在手机或者网页上复制好链接";
        if (s.matches("(?i)SCT[0-9A-Za-z]{10,}")) s = "https://sctapi.ftqq.com/" + s + ".send";
        if (kind(s) == Kind.UNKNOWN) return "认不出这是哪一家的链接。能用的有：ntfy、Bark、Server 酱、Discord";
        saved.to = s;
        saved.on = true;
        trouble = "";
        at = 0;
        save();
        return null;
    }

    public Kind kind() {
        return kind(saved.to);
    }

    static Kind kind(String to) {
        if (!to.matches("https://[^\\s]{4,300}")) return Kind.UNKNOWN;
        String h = to.substring(8).replaceAll("[/?#].*", "").toLowerCase(java.util.Locale.ROOT), p = to.substring(8 + h.length());
        if (h.equals("api.day.app")) return p.matches("/[0-9A-Za-z]{8,64}(/.*)?") ? Kind.BARK : Kind.UNKNOWN;
        if (h.equals("sctapi.ftqq.com") || h.endsWith(".push.ft07.com")) return p.endsWith(".send") ? Kind.SERVER : Kind.UNKNOWN;
        if (h.equals("discord.com") || h.equals("discordapp.com") || h.equals("canary.discord.com")) return p.startsWith("/api/webhooks/") ? Kind.DISCORD : Kind.UNKNOWN;
        return h.contains("ntfy") && p.matches("/[-_A-Za-z0-9]{1,64}/?") ? Kind.NTFY : Kind.UNKNOWN;
    }

    /** ntfy 的订阅名，别家的是空的。 */
    public String topic() {
        return kind() == Kind.NTFY ? saved.to.replaceAll("/$", "").replaceAll(".*/", "") : "";
    }

    /** 用的不是 ntfy 官方的服务器的话，写明是哪个。 */
    public String host() {
        return kind() == Kind.NTFY && !saved.to.startsWith(HOST) ? saved.to.replaceAll("^https://|/.*$", "") : "";
    }

    public String link() {
        return saved.to;
    }

    /** 现在好不好使，给面板看的。 */
    public String state() {
        return !trouble.isEmpty() ? "上一条没发出去：" + trouble : at == 0 ? "" : "上一条 " + ago((System.currentTimeMillis() - at) / 1000) + "前发出去了";
    }

    public boolean bad() {
        return !trouble.isEmpty();
    }

    private static String ago(long s) {
        return s < 60 ? s + " 秒" : s < 3600 ? s / 60 + " 分钟" : s / 3600 + " 小时";
    }

    // ------------------------------------------------------------------ 听

    /** 手机上发来的一句话。 */
    record Heard(String id, long time, String text) {
    }

    /** 正在听的是哪个网址，空的是没在听。 */
    private volatile String earOn = "";
    private volatile Thread ear;
    private volatile InputStream earIn;
    /** 上一次收到字是什么时候。0 是还没连上过。 */
    private volatile long heardAt;
    private volatile String earTrouble = "";
    /** 收到了、还没办的指令。 */
    private final ConcurrentLinkedQueue<String> inbox = new ConcurrentLinkedQueue<>();

    /** 手机上发来的下一条指令，没有是 null。在游戏线程里取。 */
    String poll() {
        return inbox.poll();
    }

    /** 设置变了就跟着开、关、换。连接半天没动静就重连。每 3 秒看一次。 */
    private void ears(long now) {
        String want = remote() ? base(saved.to) + saved.cmd : "";
        if (!want.equals(earOn)) {
            hush();
            earOn = want;
            if (want.isEmpty()) return;
            heardAt = 0;
            earTrouble = "";
            Thread t = new Thread(() -> listen(want), "dadou-banyun-remote");
            t.setDaemon(true);
            ear = t;
            t.start();
        } else if (!want.isEmpty() && heardAt != 0 && now - heardAt > SILENT) {
            // 连着，可是太久没动静：多半是断了自己不知道。关掉这一条，听的那个线程会自己重连
            heardAt = now;
            shut();
        }
    }

    private void shut() {
        InputStream in = earIn;
        if (in == null) return;
        try {
            in.close();
        } catch (IOException e) {
            // 本来就是要关
        }
    }

    /** 不听了。 */
    void hush() {
        earOn = "";
        shut();
        Thread t = ear;
        if (t != null) t.interrupt();
        ear = null;
        heardAt = 0;
    }

    /**
     * 一直连着 ntfy，手机上一发指令这边马上收到。只收，不发；收到的话交给游戏线程去办。
     * 断了就等一会儿重连，越等越久，最多一分钟连一次。
     */
    private void listen(String url) {
        long since = System.currentTimeMillis() / 1000;
        int wait = 5;
        ArrayDeque<String> seen = new ArrayDeque<>();
        HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
        while (url.equals(earOn)) {
            try {
                HttpResponse<InputStream> r = c.send(HttpRequest.newBuilder(URI.create(url + "/json?since=" + since)).timeout(Duration.ofSeconds(30)).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
                if (r.statusCode() != 200) {
                    r.body().close();
                    earTrouble = r.statusCode() == 429 ? "连得太勤，那边让等一会儿" : "那边回了 " + r.statusCode();
                    if (r.statusCode() == 429) wait = 60;
                } else {
                    earIn = r.body();
                    skew = skew(r.headers().firstValue("date").orElse(""), System.currentTimeMillis() / 1000);
                    heardAt = System.currentTimeMillis();
                    earTrouble = "";
                    wait = 5;
                    try (BufferedReader in = new BufferedReader(new InputStreamReader(r.body(), StandardCharsets.UTF_8))) {
                        for (String line; url.equals(earOn) && (line = in.readLine()) != null; ) {
                            heardAt = System.currentTimeMillis();
                            Heard h = heard(line);
                            if (h == null) continue;
                            since = Math.max(since, h.time);
                            if (seen.contains(h.id)) continue;
                            seen.add(h.id);
                            if (seen.size() > 64) seen.poll();
                            if (fresh(h.time, System.currentTimeMillis() / 1000 + skew)) inbox.add(h.text);
                        }
                    }
                }
            } catch (IOException e) {
                if (url.equals(earOn)) earTrouble = "连不上" + (e.getMessage() == null ? "" : "（" + e.getMessage() + "）");
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                earTrouble = "出错了：" + e;
            } finally {
                earIn = null;
            }
            if (!url.equals(earOn)) return;
            try {
                Thread.sleep(wait * 1000L);
            } catch (InterruptedException e) {
                return;
            }
            wait = Math.min(60, wait * 2);
        }
    }

    /** 电脑的钟比 ntfy 的钟慢多少秒（快的话是负的）。每次连上时对一次。 */
    private volatile long skew;

    /**
     * 照 ntfy 回话里带的时间，算出电脑的钟和它差多少秒。指令上的时间是 ntfy 的钟记的，
     * 电脑的钟要是不准，不这样对一下，刚发的指令会被当成很久以前的，怎么点都没反应。看不懂那个时间就当不差。
     */
    static long skew(String date, long local) {
        if (date == null || date.isBlank()) return 0;
        try {
            long d = java.time.ZonedDateTime.parse(date.strip(), java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond() - local;
            // 差一两秒是路上花的，不算
            return Math.abs(d) <= 3 ? 0 : d;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** 这条指令是不是刚发的。太久以前的不办：断线重连以后，老早点过的「退出」不能这时候才生效。 */
    static boolean fresh(long sent, long now) {
        return sent >= now - STALE && sent <= now + STALE;
    }

    /** ntfy 发来的一行，是不是一条消息。别的（刚连上、每 45 秒一个空的）都不是。 */
    static Heard heard(String line) {
        if (line == null || line.length() < 20 || line.length() > 5000) return null;
        try {
            JsonElement e = JsonParser.parseString(line);
            if (!e.isJsonObject()) return null;
            JsonObject j = e.getAsJsonObject();
            if (!j.has("event") || !"message".equals(j.get("event").getAsString()) || !j.has("id") || !j.has("time") || !j.has("message")) return null;
            String text = j.get("message").getAsString();
            if (text.length() > 100) return null;
            return new Heard(j.get("id").getAsString(), j.get("time").getAsLong(), text);
        } catch (RuntimeException e) {
            return null; // 不是我们要的那种，不管它
        }
    }

    // ------------------------------------------------------------------ 发

    /** 三个数字连在一起的多半是坐标，一个都不能发出去。 */
    static String clean(String s) {
        return s.replaceAll("[（(]?-?\\d+(\\.\\d+)?\\s*[,，、/ ]\\s*-?\\d+(\\.\\d+)?\\s*[,，、/ ]\\s*-?\\d+(\\.\\d+)?[）)]?", "（坐标不发）");
    }

    void send(String title, String text) {
        send(title, text, List.of());
    }

    /** @param buttons 通知下面带的按钮，最多三个，按一下就是发一条指令回来。遥控没开的话不带 */
    void send(String title, String text, List<String> buttons) {
        if (!saved.on || kind() == Kind.UNKNOWN) return;
        long now = System.currentTimeMillis();
        String all = title + "\n" + text;
        if (all.equals(last) && now - lastAt < SAME) return;
        while (!sent.isEmpty() && now - sent.peek() > HOUR) sent.poll();
        if (sent.size() >= MOST) return;
        sent.add(now);
        last = all;
        lastAt = now;
        post(clean(title), clean(text), false, remote() ? buttons : List.of());
    }

    /** 发一条试试。 */
    public void test() {
        post("试一下", "收到这条，就说明手机通知设好了。找到基地、有人靠近、掉线、搬运停下来的时候都会发到这里。" + (remote() ? "下面的「进度」是遥控的按钮，点一下，游戏会回你一条。" : ""), true,
            remote() ? List.of("进度") : List.of());
    }

    /** 还没发出去的有几条。 */
    private final AtomicInteger left = new AtomicInteger();

    /** 还有没发完的。关游戏之前等它一下。 */
    boolean busy() {
        return left.get() > 0;
    }

    private void post(String title, String text, boolean tell, List<String> buttons) {
        String to = saved.to;
        JsonArray acts = buttons.isEmpty() ? null : actions(base(to), saved.cmd, saved.links, buttons);
        left.incrementAndGet();
        line.execute(() -> {
            try {
                deliver(to, title, text, tell, acts);
            } finally {
                left.decrementAndGet();
            }
        });
    }

    private void deliver(String to, String title, String text, boolean tell, JsonArray acts) {
        String no = null;
        for (int i = 0; i < 3; i++) {
            no = once(to, title, text, acts);
            if (no == null) break;
            try {
                Thread.sleep(3000L << i);
            } catch (InterruptedException e) {
                return;
            }
        }
        trouble = no == null ? "" : no;
        if (no == null) at = System.currentTimeMillis();
        if (tell) done.accept(no == null ? "手机通知发出去了，看看手机收到没有" : "手机通知没发出去：" + no);
    }

    /** 发一次。成了返回 null。 */
    private String once(String to, String title, String text, JsonArray acts) {
        try {
            if (web == null) web = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
            HttpResponse<String> r = web.send(request(to, title, text, acts), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() / 100 == 2) return null;
            return r.statusCode() == 429 ? "发得太多，那边让等一会儿" : "那边回了 " + r.statusCode();
        } catch (IOException e) {
            return "连不上" + (e.getMessage() == null ? "" : "（" + e.getMessage() + "）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "被打断了";
        } catch (RuntimeException e) {
            return "链接不对";
        }
    }

    static HttpRequest request(String to, String title, String text) {
        return request(to, title, text, null);
    }

    /** 这个链接是哪台服务器的，带最后那个斜杠。 */
    static String base(String to) {
        if (!lab.isEmpty()) return lab;
        String s = to.replaceAll("/$", "");
        return s.substring(0, s.lastIndexOf('/') + 1);
    }

    /**
     * 通知下面的按钮。每个按钮就是「往指令的名字里发一句话」，游戏那边一直听着。
     *
     * @param links 换成「打开一个网页」的方式：有的手机点了按钮没反应，打开网页一定行
     */
    static JsonArray actions(String base, String cmd, boolean links, List<String> buttons) {
        JsonArray l = new JsonArray();
        for (String b : buttons.subList(0, Math.min(3, buttons.size()))) {
            // 按钮上只写前面的字，后面的四位数是确认用的
            String label = b.replaceAll("\\s*\\d{4}$", "");
            JsonObject a = new JsonObject();
            a.addProperty("action", links ? "view" : "http");
            a.addProperty("label", label);
            if (links) a.addProperty("url", base + cmd + "/publish?message=" + URLEncoder.encode(b, StandardCharsets.UTF_8).replace("+", "%20"));
            else {
                a.addProperty("url", base + cmd);
                a.addProperty("method", "POST");
                a.addProperty("body", b);
            }
            a.addProperty("clear", false);
            l.add(a);
        }
        return l;
    }

    static HttpRequest request(String to, String title, String text, JsonArray acts) {
        JsonObject j = new JsonObject();
        String url = to, body, type = "application/json; charset=utf-8";
        switch (kind(to)) {
            case NTFY -> {
                String s = to.replaceAll("/$", "");
                int cut = s.lastIndexOf('/');
                url = s.substring(0, cut + 1);
                j.addProperty("topic", s.substring(cut + 1));
                j.addProperty("title", title);
                j.addProperty("message", text);
                j.addProperty("priority", 4);
                if (acts != null && acts.size() > 0) j.add("actions", acts);
                if (!lab.isEmpty()) url = lab;
                body = j.toString();
            }
            case BARK -> {
                url = "https://api.day.app/push";
                j.addProperty("device_key", to.substring("https://api.day.app/".length()).replaceAll("/.*", ""));
                j.addProperty("title", title);
                j.addProperty("body", text);
                j.addProperty("group", "大豆");
                body = j.toString();
            }
            case SERVER -> {
                body = "title=" + URLEncoder.encode(title, StandardCharsets.UTF_8) + "&desp=" + URLEncoder.encode(text, StandardCharsets.UTF_8);
                type = "application/x-www-form-urlencoded";
            }
            default -> {
                j.addProperty("content", "**" + title + "**\n" + text);
                body = j.toString();
            }
        }
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).header("Content-Type", type)
            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
    }
}
