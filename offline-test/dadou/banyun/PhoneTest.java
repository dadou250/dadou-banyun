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
        System.out.println(bad == 0 ? "手机通知、旧设置升级都对" : bad + " 处不对");
        if (bad > 0) System.exit(1);
    }
}
