package dadou.banyun;

import dadou.banyun.flow.Quota;
import dadou.banyun.flow.Session;
import dadou.banyun.ui.Back;
import it.unimi.dsi.fastutil.Pair;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.AutoReconnect;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * 搬到一半掉线了，自己连回去。
 * 只管正在搬的时候掉的：你自己点的退出、搬完以后、没在跑的时候掉线，都不管。
 * 一次比一次等得久，免得服务器重启的时候一直敲门。
 */
public final class Rejoin {
    /** 第几次等多少秒，再往后都按最后一个。 */
    private static final int[] WAIT = {15, 30, 60, 120, 300};
    private static final int MOST = 60;

    private final BanyunModule m;
    private int tries;

    Rejoin(BanyunModule m) {
        this.m = m;
    }

    /** 每刻一次，没进服的时候也要。 */
    void tick() {
        if (m.session().running()) {
            tries = 0;
            slowed = false;
            rush = 0;
        }
        if (!(mc.gui.screen() instanceof DisconnectedScreen s)) return;
        Component c = s.getNarrationMessage();
        List<String> keys = new ArrayList<>();
        dig(c, keys);
        String why = c.getString().strip().replaceAll("\\s*\\n\\s*", " "), all = (why + " " + String.join(" ", keys)).toLowerCase(Locale.ROOT);
        String extra = "";
        if (rush > 0) {
            int n = rush;
            rush = 0;
            m.note("断开时屏幕上写的是：" + why);
            if (!planned(all)) extra = slow("刚一口气点了 " + n + " 下，马上就断开了，多半是点得太快");
        }
        Session q = m.session();
        if (!q.returning() || !m.account().cfg.rejoin) return;
        String no = hopeless(all);
        if (no != null || tries >= MOST) {
            String t = no != null ? no : "连了 " + tries + " 次都没连上";
            q.giveUp(t);
            m.phone("回不去了", t);
            return;
        }
        AutoReconnect auto = Modules.get().get(AutoReconnect.class);
        if (auto == null || auto.isActive() || auto.lastServerConnection == null) return; // Meteor 自己会连
        if (extra.isEmpty() && tooFast(all)) extra = slow("因为动作太快被踢了");
        mc.gui.setScreen(new Back(why, extra, WAIT[Math.min(tries, WAIT.length - 1)], ++tries, () -> go(auto.lastServerConnection), () -> {
            q.giveUp("掉线了，你说先不连回去");
            mc.gui.setScreen(new TitleScreen());
        }));
    }

    private static void go(Pair<ServerAddress, ServerData> to) {
        ConnectScreen.startConnecting(new TitleScreen(), mc, to.left(), to.right(), false, null);
    }

    /** 一句话里用到的所有翻译编号。游戏是什么语言都认得出来。 */
    private static void dig(Component c, List<String> to) {
        if (c.getContents() instanceof TranslatableContents t) {
            to.add(t.getKey());
            for (Object a : t.getArgs()) if (a instanceof Component x) dig(x, to);
        }
        for (Component x : c.getSiblings()) dig(x, to);
    }

    /** 再连也没用的，返回为什么。 */
    static String hopeless(String s) {
        if (s.contains("duplicate_login") || s.contains("another location")) return "这个号在别的地方登录了，所以没有再连。要接着搬就自己进服，再点继续";
        if (s.contains("banned") || s.contains("not_whitelisted")) return "服务器不让进（封禁或者白名单）";
        if (s.contains("loginfailed") || s.contains("invalid session") || s.contains("unverified_username") || s.contains("not authenticated")) return "登录过期了，要重开游戏才能进服";
        if (s.contains("outdated") || s.contains("incompatible")) return "游戏版本和服务器对不上";
        return null;
    }

    /** 是不是因为动作太快、发得太多被踢的。 */
    static boolean tooFast(String s) {
        return s.contains("packet") || s.contains("too fast") || s.contains("spam") || s.contains("click");
    }

    /** 这一次掉线已经放慢过了。 */
    private boolean slowed;

    /** 断开之前刚点了这么多下。等看到断开的画面，再看是不是点得太快。 */
    private int rush;

    /** 刚点完一大批，马上就断开了。2b2t 点得太快是直接断开的，不说为什么，只能从时间上看出来。 */
    void rushed(int clicks) {
        rush = clicks;
    }

    /** 服务器说清楚了是别的原因：重启、维护、在别处登录。 */
    static boolean planned(String s) {
        return s.contains("restart") || s.contains("reboot") || s.contains("maintenance") || s.contains("shut") || s.contains("server closed") || s.contains("server_shutdown") || hopeless(s) != null;
    }

    /** 放慢一档：先是一口气少点一半，再是一格一格点，再是每一格多歇一会。 */
    private String slow(String why) {
        var c = m.account().cfg;
        if (slowed) return "";
        slowed = true;
        String how;
        if (c.burst && c.most > Quota.HALF) {
            c.most = Quota.HALF;
            how = "以后一口气少点一半";
        } else if (c.burst) {
            c.burst = false;
            how = "改成一格一格点";
        } else if (c.click < 8) {
            c.click++;
            how = "点格子再放慢一档";
        } else return "";
        m.save();
        String s = why + "。" + how + "，回来以后按慢的来。想换回来，在「参数」里再点一次「最快」";
        m.warn(s);
        m.phone("点得太快被踢了", s);
        return s;
    }
}
