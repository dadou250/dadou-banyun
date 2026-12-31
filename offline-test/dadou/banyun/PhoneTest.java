package dadou.banyun;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dadou.banyun.core.Link;
import dadou.banyun.core.Pos;
import dadou.banyun.core.Qr;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Random;

/** 手机通知、二维码、旧设置升级。二维码画成图放进 args[0] 那个文件夹，再用别的程序扫一遍对答案。 */
public final class PhoneTest {
    private static int bad;

    private static void check(boolean ok, String what) {
        if (ok) return;
        bad++;
        System.out.println("不对：" + what);
    }

    private static String body(java.net.http.HttpRequest r) {
        StringBuilder s = new StringBuilder();
        r.bodyPublisher().orElseThrow().subscribe(new java.util.concurrent.Flow.Subscriber<>() {
            @Override
            public void onSubscribe(java.util.concurrent.Flow.Subscription x) {
                x.request(99);
            }

            @Override
            public void onNext(java.nio.ByteBuffer b) {
                s.append(java.nio.charset.StandardCharsets.UTF_8.decode(b));
            }

            @Override
            public void onError(Throwable t) {
            }

            @Override
            public void onComplete() {
            }
        });
        return s.toString();
    }

    // ------------------------------------------------------------------ 手机遥控

    /** 一个假的 ntfy：能发、能一直连着收。只在这台机器上。 */
    private static final class Fake {
        final com.sun.net.httpserver.HttpServer web;
        final java.util.List<JsonObject> all = new java.util.concurrent.CopyOnWriteArrayList<>();
        /** 发通知时带的整条内容。 */
        final java.util.List<JsonObject> posted = new java.util.concurrent.CopyOnWriteArrayList<>();
        final java.util.List<java.io.OutputStream> open = new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile int listens, refuse;
        int ids;

        Fake() throws Exception {
            web = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            web.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r);
                t.setDaemon(true);
                return t;
            }));
            web.createContext("/", x -> {
                String path = x.getRequestURI().getPath(), q = x.getRequestURI().getRawQuery();
                String body = new String(x.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                if (path.endsWith("/json")) {
                    listens++;
                    if (refuse > 0) {
                        refuse--;
                        x.sendResponseHeaders(429, -1);
                        return;
                    }
                    String topic = path.substring(1, path.length() - 5);
                    long since = q != null && q.startsWith("since=") ? Long.parseLong(q.substring(6)) : 0;
                    x.sendResponseHeaders(200, 0);
                    java.io.OutputStream o = x.getResponseBody();
                    int done = 0;
                    open.add(o);
                    try {
                        o.write(("{\"id\":\"o\",\"time\":" + System.currentTimeMillis() / 1000 + ",\"event\":\"open\",\"topic\":\"" + topic + "\"}\n").getBytes());
                        o.flush();
                        for (int n = 0; n < 4000; n++) {
                            for (; done < all.size(); done++) {
                                JsonObject m = all.get(done);
                                if (!m.get("topic").getAsString().equals(topic) || m.get("time").getAsLong() < since) continue;
                                o.write((m + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                                o.flush();
                            }
                            Thread.sleep(25);
                        }
                    } catch (Exception e) {
                        // 那边断开了
                    } finally {
                        open.remove(o);
                        x.close();
                    }
                    return;
                }
                if (path.equals("/")) {
                    JsonObject j = new Gson().fromJson(body, JsonObject.class);
                    posted.add(j);
                    say(j.get("topic").getAsString(), j.get("message").getAsString(), System.currentTimeMillis() / 1000);
                } else if (path.endsWith("/publish")) say(path.substring(1, path.length() - 8), java.net.URLDecoder.decode(q.substring(8), java.nio.charset.StandardCharsets.UTF_8), System.currentTimeMillis() / 1000);
                else say(path.substring(1), body, System.currentTimeMillis() / 1000);
                x.sendResponseHeaders(200, -1);
                x.close();
            });
            web.start();
        }

        synchronized void say(String topic, String text, long time) {
            JsonObject m = new JsonObject();
            m.addProperty("id", "m" + ++ids);
            m.addProperty("time", time);
            m.addProperty("event", "message");
            m.addProperty("topic", topic);
            m.addProperty("message", text);
            all.add(m);
        }

        /** 把正连着的都掐断，像网络断了一样。 */
        void cut() {
            for (java.io.OutputStream o : open) try {
                o.close();
            } catch (Exception e) {
                // 已经关了
            }
        }

        String url() {
            return "http://127.0.0.1:" + web.getAddress().getPort() + "/";
        }
    }

    private static String next(Phone p, long ms) throws InterruptedException {
        for (long end = System.currentTimeMillis() + ms; System.currentTimeMillis() < end; Thread.sleep(20)) {
            String s = p.poll();
            if (s != null) return s;
        }
        return null;
    }

    /** 让它重新看一遍设置（平时 3 秒才看一次）。 */
    private static void nudge(Phone p) throws Exception {
        var f = Phone.class.getDeclaredField("nextLook");
        f.setAccessible(true);
        f.setLong(p, 0);
        p.tick();
    }

    private static void remote() throws Exception {
        // 认指令
        String[][] words = {{"进度", "STATUS"}, {" 状态 ", "STATUS"}, {"Status", "STATUS"}, {"暂停", "PAUSE"}, {"暂停。", "PAUSE"}, {"继续", "RESUME"}, {"退出", "QUIT"}, {"马上退出", "QUIT"}, {"回家再退", "QUIT"},
            {"马上退出 1234", "QUIT_NOW"}, {"确定退出1234", "QUIT_NOW"}, {"回家再退 0042", "QUIT_HOME"}, {"回家放好再退 9999", "QUIT_HOME"}, {"下一段", "NEXT"}, {"next", "NEXT"}, {"停下路线", "HALT"}, {"停下", "HALT"},
            {"帮助", "HELP"}, {"", "UNKNOWN"}, {"去 100 64 -200", "UNKNOWN"}, {"马上退出 123", "UNKNOWN"}, {"马上退出 12345", "UNKNOWN"}, {"开始", "UNKNOWN"}, {"x".repeat(60), "UNKNOWN"}, {"退出 1234", "UNKNOWN"}};
        for (String[] w : words) check(dadou.banyun.core.Remote.parse(w[0]).cmd().name().equals(w[1]), "指令「" + w[0] + "」该是 " + w[1] + "，认成了 " + dadou.banyun.core.Remote.parse(w[0]).cmd());
        check(dadou.banyun.core.Remote.parse("回家再退 0042").code().equals("0042") && dadou.banyun.core.Remote.parse("退出").code().isEmpty(), "确认用的四位数");
        check(dadou.banyun.core.Remote.parse(null).cmd() == dadou.banyun.core.Remote.Cmd.UNKNOWN, "空的指令");

        // 认 ntfy 发来的一行
        check(Phone.heard("{\"id\":\"a1\",\"time\":1700000000,\"event\":\"message\",\"topic\":\"t\",\"message\":\"暂停\"}").text().equals("暂停"), "一条消息");
        check(Phone.heard("{\"id\":\"a1\",\"time\":1700000000,\"event\":\"keepalive\",\"topic\":\"t\"}") == null, "空的那种不算消息");
        check(Phone.heard("{\"id\":\"a1\",\"time\":1700000000,\"event\":\"open\",\"topic\":\"t\"}") == null, "刚连上的那一行不算");
        check(Phone.heard("不是 json 的一行，够二十个字了吧够了够了") == null && Phone.heard(null) == null && Phone.heard("[1,2,3,4,5,6,7,8,9,10,11]") == null, "乱七八糟的不能出错");
        check(Phone.heard("{\"id\":\"a1\",\"time\":1700000000,\"event\":\"message\",\"message\":\"" + "长".repeat(200) + "\"}") == null, "太长的不听");
        check(Phone.fresh(1000, 1000) && Phone.fresh(1000 - 119, 1000) && !Phone.fresh(1000 - 121, 1000) && !Phone.fresh(2000, 1000), "多久以前的指令不听");
        // 电脑的钟不准：照服务器回话里的时间对一下
        long at = java.time.ZonedDateTime.parse("Fri, 01 Jan 2027 00:20:00 GMT", java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond();
        check(Phone.skew("Fri, 01 Jan 2027 00:20:00 GMT", at) == 0 && Phone.skew("Fri, 01 Jan 2027 00:20:00 GMT", at - 2) == 0, "钟是准的，不用对");
        check(Phone.skew("Fri, 01 Jan 2027 00:20:00 GMT", at - 600) == 600 && Phone.skew(" Fri, 01 Jan 2027 00:20:00 GMT ", at + 900) == -900, "电脑的钟慢十分钟、快十五分钟，都算得出来");
        check(Phone.skew("", at) == 0 && Phone.skew(null, at) == 0 && Phone.skew("昨天", at) == 0 && Phone.skew("2027-01-01", at) == 0, "看不懂的时间当它不差");
        // 钟慢十分钟：不对的话刚发的指令会被当成十分钟以后的，对了就是刚发的
        check(!Phone.fresh(at, at - 600) && Phone.fresh(at, at - 600 + Phone.skew("Fri, 01 Jan 2027 00:20:00 GMT", at - 600)), "钟不准的时候，刚发的指令照样听");

        // 按钮
        var acts = Phone.actions("https://ntfy.sh/", "dadou-c-abcdefghjkmnpqrs", false, java.util.List.of("继续", "进度", "退出", "多的不要"));
        check(acts.size() == 3 && acts.get(0).getAsJsonObject().get("action").getAsString().equals("http") && acts.get(0).getAsJsonObject().get("url").getAsString().equals("https://ntfy.sh/dadou-c-abcdefghjkmnpqrs")
            && acts.get(0).getAsJsonObject().get("body").getAsString().equals("继续") && acts.get(0).getAsJsonObject().get("method").getAsString().equals("POST"), "按钮：" + acts);
        var links = Phone.actions("https://ntfy.sh/", "dadou-c-abcdefghjkmnpqrs", true, java.util.List.of("马上退出 1234"));
        check(links.get(0).getAsJsonObject().get("action").getAsString().equals("view") && links.get(0).getAsJsonObject().get("label").getAsString().equals("马上退出")
            && links.get(0).getAsJsonObject().get("url").getAsString().equals("https://ntfy.sh/dadou-c-abcdefghjkmnpqrs/publish?message=%E9%A9%AC%E4%B8%8A%E9%80%80%E5%87%BA%201234"), "打开网页的按钮：" + links);
        JsonObject withActs = new Gson().fromJson(body(Phone.request("https://ntfy.sh/dadou-abcdefghjk", "标题", "内容", acts)), JsonObject.class);
        check(withActs.getAsJsonArray("actions").size() == 3 && withActs.get("topic").getAsString().equals("dadou-abcdefghjk"), "带按钮的通知");
        check(!new Gson().fromJson(body(Phone.request("https://ntfy.sh/dadou-abcdefghjk", "标题", "内容")), JsonObject.class).has("actions"), "没按钮的通知不该有 actions");

        // 真的连一个假的 ntfy 走一遍：把 ntfy 换成这台机器上的假服务器
        Fake f = new Fake();
        String lab = f.url();
        Phone.lab = lab;
        Path dir = Files.createTempDirectory("dadou-phone");
        java.util.List<String> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        Phone p = new Phone(dir, told::add);
        p.flip();
        check(p.on() && p.kind() == Phone.Kind.NTFY && !p.remote(), "刚打开通知，遥控还没开");
        p.send("没开遥控", "这条不该带按钮", java.util.List.of("进度"));
        p.flipRemote();
        String cmd = p.cmd();
        check(p.remote() && cmd.matches("dadou-c-[a-z2-9]{16}") && !cmd.equals(p.topic()), "遥控打开了，指令的名字：" + cmd);
        nudge(p);
        for (int i = 0; i < 100 && f.listens == 0; i++) Thread.sleep(20);
        check(f.listens == 1, "该连上去听了");
        Thread.sleep(300);
        // 开着之前发的、别的名字里的，都不听
        f.say(cmd, "很久以前的退出", System.currentTimeMillis() / 1000 - 600);
        f.say("dadou-c-someoneelse00000", "暂停", System.currentTimeMillis() / 1000);
        f.say(cmd, "进度", System.currentTimeMillis() / 1000);
        check("进度".equals(next(p, 3000)), "发了「进度」该收到");
        check(next(p, 300) == null, "老的、别人的不该收到");
        check(p.hearing() && p.earTrouble().isEmpty(), "连着的时候该说连着");
        // 带按钮的通知，按钮就是往指令的名字里发字
        p.send("停下来了", "珍珠没了", java.util.List.of("继续", "进度", "退出"));
        for (int i = 0; i < 150 && f.posted.size() < 2; i++) Thread.sleep(20);
        check(f.posted.size() == 2 && !f.posted.get(0).has("actions"), "没开遥控时发的那条不该带按钮");
        if (f.posted.size() == 2) {
            var a0 = f.posted.get(1).getAsJsonArray("actions").get(0).getAsJsonObject();
            check(a0.get("url").getAsString().equals(lab + cmd) && a0.get("body").getAsString().equals("继续"), "按钮指到哪：" + a0);
            // 照按钮说的那样发一条，就是按了一下
            java.net.http.HttpClient.newHttpClient().send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(a0.get("url").getAsString())).POST(java.net.http.HttpRequest.BodyPublishers.ofString(a0.get("body").getAsString())).build(),
                java.net.http.HttpResponse.BodyHandlers.discarding());
            check("继续".equals(next(p, 3000)), "按了「继续」该收到");
        }
        // 网络断了：自己连回去，断开期间发的也收得到，不会重复
        int was = f.listens;
        f.cut();
        Thread.sleep(200);
        f.say(cmd, "暂停", System.currentTimeMillis() / 1000);
        check("暂停".equals(next(p, 9000)), "断了以后该自己连回去，收到断开时发的那条");
        check(f.listens > was && next(p, 500) == null, "连回去以后，以前收过的不该再收一遍");
        // 那边说连得太勤：等一等再连，不能一直撞
        f.refuse = 1;
        was = f.listens;
        f.cut();
        for (int i = 0; i < 700 && f.listens == was; i++) Thread.sleep(20);
        Thread.sleep(4000);
        check(f.listens == was + 1 && !p.earTrouble().isEmpty() && !p.hearing(), "被拒绝以后要等，不能马上又连：连了 " + (f.listens - was) + " 次，" + p.earTrouble());
        // 换一个名字：旧名字里的话不听了
        p.renewCmd();
        String now = p.cmd();
        nudge(p);
        was = f.listens;
        for (int i = 0; i < 200 && f.listens == was; i++) Thread.sleep(20);
        Thread.sleep(300);
        f.say(cmd, "退出", System.currentTimeMillis() / 1000);
        f.say(now, "下一段", System.currentTimeMillis() / 1000);
        check(!now.equals(cmd) && "下一段".equals(next(p, 3000)) && next(p, 300) == null, "换了名字以后只听新的");
        // 关掉遥控：不连了，也不收了
        p.flipRemote();
        nudge(p);
        Thread.sleep(300);
        f.say(now, "暂停", System.currentTimeMillis() / 1000);
        check(next(p, 600) == null && !p.remote() && !p.hearing(), "关了遥控就不该再收");
        // 另一个窗口共用同一份设置：那边也跟着变
        Phone other = new Phone(dir, told::add);
        check(other.on() && !other.remote() && other.cmd().equals(now) && other.every() == 60, "另一个窗口读到的设置");
        p.every(5);
        check(p.every() == 10, "报进度最快 10 分钟一次");
        p.every(0);
        check(p.every() == 0, "0 是不报");
        p.hush();
        f.web.stop(0);
        Phone.lab = "";
    }

    public static void main(String[] args) throws Exception {
        // 坐标一个都不能漏出去
        for (String s : new String[]{"箱子 100004 64 -3 先跳过", "在 (-12, 70, 1999)", "活板门在 -50000 70 2000，开着", "（1.5, 64.0, -2.25）", "x 100，64，200 y"})
            check(!Phone.clean(s).matches(".*\\d.*\\d.*\\d.*"), "坐标没擦掉：" + Phone.clean(s));
        check(Phone.clean("死的时候掉了 36 盒，捡回来 30 盒").equals("死的时候掉了 36 盒，捡回来 30 盒"), "不是坐标的被擦了");
        check(Phone.clean("连着 3 次去目标基地都碰到人，躲 10 分钟").contains("3 次"), "不是坐标的被擦了");

        // 认链接
        check(Phone.kind("https://ntfy.sh/dadou-abcdefghjk") == Phone.Kind.NTFY, "ntfy");
        check(Phone.kind("https://ntfy.example.com/x_1") == Phone.Kind.NTFY, "自己的 ntfy");
        check(Phone.kind("https://api.day.app/AbCd1234efgh/") == Phone.Kind.BARK, "bark");
        check(Phone.kind("https://sctapi.ftqq.com/SCT123abc.send") == Phone.Kind.SERVER, "server 酱");
        check(Phone.kind("https://discord.com/api/webhooks/1/abc") == Phone.Kind.DISCORD, "discord");
        for (String s : new String[]{"", "http://ntfy.sh/a", "https://evil.com/ntfy.sh/a", "https://ntfy.sh/", "https://ntfy.sh/a b", "https://example.com/hook", "file:///c:/x"})
            check(Phone.kind(s) == Phone.Kind.UNKNOWN, "不该认：" + s);

        // 发出去的内容
        var r = Phone.request("https://ntfy.sh/dadou-abc", "搬运号：掉线了", "回来以后会“自己”接着搬\n第二行");
        JsonObject j = new Gson().fromJson(body(r), JsonObject.class);
        check(r.uri().toString().equals("https://ntfy.sh/") && j.get("topic").getAsString().equals("dadou-abc") && j.get("title").getAsString().equals("搬运号：掉线了")
            && j.get("message").getAsString().equals("回来以后会“自己”接着搬\n第二行"), "ntfy 的内容 " + r.uri() + body(r));
        r = Phone.request("https://api.day.app/KEY12345/", "标题", "内容");
        j = new Gson().fromJson(body(r), JsonObject.class);
        check(r.uri().toString().equals("https://api.day.app/push") && j.get("device_key").getAsString().equals("KEY12345") && j.get("body").getAsString().equals("内容"), "bark 的内容");
        r = Phone.request("https://sctapi.ftqq.com/SCT1.send", "标&题", "内=容");
        check(body(r).equals("title=%E6%A0%87%26%E9%A2%98&desp=%E5%86%85%3D%E5%AE%B9"), "server 酱的内容 " + body(r));
        r = Phone.request("https://discord.com/api/webhooks/1/abc", "标题", "内容");
        check(new Gson().fromJson(body(r), JsonObject.class).get("content").getAsString().equals("**标题**\n内容"), "discord 的内容");

        // 设置：一边打开，另一边几秒后也看得到
        Path dir = Files.createTempDirectory("dadou");
        Phone a = new Phone(dir, s -> { }), b = new Phone(dir, s -> { });
        check(!a.on() && !b.on(), "平时要关着");
        a.flip();
        b.tick();
        check(a.on() && b.on() && a.topic().equals(b.topic()) && a.topic().matches("dadou-[a-z2-9]{10}"), "两个窗口没同步：" + a.topic() + " " + b.topic());
        String old = a.topic();
        a.renew();
        check(!old.equals(a.topic()), "没换新的");
        check(a.use("随便什么") != null && a.use("") != null && a.kind() == Phone.Kind.NTFY, "乱填也收了");
        check(a.use(" https://api.day.app/KEY12345/ ") == null && a.kind() == Phone.Kind.BARK && a.topic().isEmpty(), "换成 bark");
        a.flip();
        check(!new Phone(dir, s -> { }).on(), "关了没存上");

        // 旧设置升级：没改过联系方式的换成只直连，改过的不动；新的几项有默认值
        Files.writeString(dir.resolve("Old.json"), "{\"v\":2,\"role\":\"MOVER\",\"link\":\"AUTO\",\"cfg\":{\"click\":2,\"settle\":30}}");
        Files.writeString(dir.resolve("Dm.json"), "{\"v\":2,\"role\":\"MOVER\",\"link\":\"DM_ONLY\"}");
        Files.writeString(dir.resolve("New.json"), "{\"v\":3,\"role\":\"MOVER\",\"link\":\"AUTO\",\"bed\":{\"x\":1,\"y\":64,\"z\":-3},\"unfinished\":true,\"moved\":120,\"trips\":2}");
        Store st = new Store(dir);
        Account o = st.load("Old"), d = st.load("Dm"), n = st.load("New");
        check(o.link == Link.Mode.LOCAL_ONLY && o.cfg.click == 2 && o.cfg.settle == 30 && o.cfg.hide == 10 && o.cfg.bed && o.cfg.rejoin && o.cfg.blood == 14, "旧设置");
        check(d.link == Link.Mode.DM_ONLY, "只私信的被改了");
        check(n.link == Link.Mode.AUTO && n.bed.equals(new Pos(1, 64, -3)) && n.unfinished && n.moved == 120, "新设置");
        check(new Account().fix().link == Link.Mode.LOCAL_ONLY, "全新的设置");

        // 二维码
        Random rnd = new Random(7);
        Path out = args.length > 0 ? Path.of(args[0]) : Files.createTempDirectory("dadou-qr");
        Files.createDirectories(out);
        for (int i = 0; i < 60; i++) {
            StringBuilder s = new StringBuilder(i == 0 ? "https://ntfy.sh/dadou-abcdefghjk" : "https://ntfy.sh/");
            while (i > 0 && s.length() < 10 + i * 96 / 60) s.append("abcdefghijklmnopqrstuvwxyzABCDEF0123456789-_".charAt(rnd.nextInt(44)));
            Qr q = Qr.of(s.toString());
            if (q == null) {
                check(s.length() > 100, "放得下却说放不下 " + s.length());
                continue;
            }
            StringBuilder p = new StringBuilder("P1\n" + (q.size + 8) * 6 + " " + (q.size + 8) * 6 + "\n");
            for (int y = 0; y < (q.size + 8) * 6; y++) for (int x = 0; x < (q.size + 8) * 6; x++) p.append(q.dark(x / 6 - 4, y / 6 - 4) ? "1 " : "0 ");
            Files.writeString(out.resolve(i + ".pbm"), p);
            Files.writeString(out.resolve(i + ".txt"), s);
        }
        check(Qr.of("x".repeat(200)) == null, "太长的要返回空");
        remote();
        System.out.println(bad == 0 ? "手机通知、遥控、旧设置升级都对" : bad + " 处不对");
        System.exit(bad > 0 ? 1 : 0);
    }
}
