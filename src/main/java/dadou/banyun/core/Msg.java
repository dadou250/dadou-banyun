package dadou.banyun.core;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 两个号之间的一条指令。
 * 写成一行文字：DD1 编号 类型 参数... ~已收到的编号 #随机尾巴
 * 随机尾巴让每条私信都不一样，避免被服务器当成重复刷屏拦掉。
 */
public record Msg(String id, String kind, List<String> args) {
    public static final String TAG = "DD1";

    public record Parsed(Msg msg, List<String> acks) {
    }

    public String arg(int i) {
        return i < args.size() ? args.get(i) : "";
    }

    public int num(int i, int def) {
        try {
            return Integer.parseInt(arg(i));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public String encode(Collection<String> acks, String nonce) {
        StringBuilder sb = new StringBuilder(TAG).append(' ').append(id).append(' ').append(kind);
        for (String a : args) sb.append(' ').append(esc(a));
        for (String a : acks) sb.append(" ~").append(a);
        if (nonce != null) sb.append(" #").append(nonce);
        return sb.toString();
    }

    /** 不是本插件的消息返回 null。 */
    public static Parsed decode(String line) {
        if (line == null || !line.startsWith(TAG + " ")) return null;
        String[] t = line.strip().split(" +");
        if (t.length < 3 || !t[1].matches("[0-9a-z]{1,12}") || !t[2].matches("[A-Z]{2,12}")) return null;
        List<String> args = new ArrayList<>(), acks = new ArrayList<>();
        for (int i = 3; i < t.length; i++) {
            if (t[i].startsWith("~")) acks.add(t[i].substring(1));
            else if (!t[i].startsWith("#")) args.add(unesc(t[i]));
        }
        return new Parsed(new Msg(t[1], t[2], List.copyOf(args)), acks);
    }

    private static String esc(String s) {
        if (s.isEmpty()) return "%00";
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String unesc(String s) {
        if (s.equals("%00")) return "";
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return s;
        }
    }
}
