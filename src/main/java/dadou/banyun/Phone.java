package dadou.banyun;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

import java.io.IOException;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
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
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String HOST = "https://ntfy.sh/";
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
        SecureRandom r = new SecureRandom();
        StringBuilder s = new StringBuilder("dadou-");
        for (int i = 0; i < 10; i++) s.append(EASY.charAt(r.nextInt(EASY.length())));
        saved.to = HOST + s;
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

    // ------------------------------------------------------------------ 发

    /** 三个数字连在一起的多半是坐标，一个都不能发出去。 */
    static String clean(String s) {
        return s.replaceAll("[（(]?-?\\d+(\\.\\d+)?\\s*[,，、/ ]\\s*-?\\d+(\\.\\d+)?\\s*[,，、/ ]\\s*-?\\d+(\\.\\d+)?[）)]?", "（坐标不发）");
    }

    void send(String title, String text) {
        if (!saved.on || kind() == Kind.UNKNOWN) return;
        long now = System.currentTimeMillis();
        String all = title + "\n" + text;
        if (all.equals(last) && now - lastAt < SAME) return;
        while (!sent.isEmpty() && now - sent.peek() > HOUR) sent.poll();
        if (sent.size() >= MOST) return;
        sent.add(now);
        last = all;
        lastAt = now;
        post(clean(title), clean(text), false);
    }

    /** 发一条试试。 */
    public void test() {
        post("试一下", "收到这条，就说明手机通知设好了。停下来、被打、掉线、搬完的时候都会发到这里。", true);
    }

    private void post(String title, String text, boolean tell) {
        String to = saved.to;
        line.execute(() -> {
            String no = null;
            for (int i = 0; i < 3; i++) {
                no = once(to, title, text);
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
        });
    }

    /** 发一次。成了返回 null。 */
    private String once(String to, String title, String text) {
        try {
            if (web == null) web = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
            HttpResponse<String> r = web.send(request(to, title, text), HttpResponse.BodyHandlers.ofString());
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
                body = j.toString();
            }
            case BARK -> {
                url = "https://api.day.app/push";
                j.addProperty("device_key", to.substring("https://api.day.app/".length()).replaceAll("/.*", ""));
                j.addProperty("title", title);
                j.addProperty("body", text);
                j.addProperty("group", "搬运");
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
