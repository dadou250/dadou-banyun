package dadou.banyun.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从聊天栏的一行字里认出私信。
 * 2b2t 的格式：收到是「名字 whispers: 内容」，自己发出去的回显是「to 名字: 内容」。
 * 只有整行从头匹配才算，所以别人在公屏打「<某人> 你的号 whispers: ...」骗不了它。
 */
public record Whisper(boolean outgoing, String name, String text) {
    private static final String N = "([A-Za-z0-9_]{1,16})";

    private static final Pattern[] IN = {
        Pattern.compile("^" + N + " whispers: (.*)$"),
        Pattern.compile("^" + N + " whispers to you: (.*)$"),
        Pattern.compile("^" + N + "悄悄地对你说：(.*)$"),
        Pattern.compile("^From " + N + ": (.*)$"),
        Pattern.compile("^\\[" + N + " -> me] (.*)$"),
    };

    private static final Pattern[] OUT = {
        Pattern.compile("^to " + N + ": (.*)$", Pattern.CASE_INSENSITIVE),
        Pattern.compile("^You whisper to " + N + ": (.*)$"),
        Pattern.compile("^你悄悄地对" + N + "说：(.*)$"),
        Pattern.compile("^\\[me -> " + N + "] (.*)$"),
    };

    /** 有些聊天模组会在每行前面加时间，比如 [12:34:56]。 */
    private static final Pattern CLOCK = Pattern.compile("^[\\[<(]?\\d{1,2}:\\d{2}(:\\d{2})?( ?[AaPp][Mm])?[]>)]?\\s+");

    public static Whisper parse(String line) {
        if (line == null) return null;
        String s = CLOCK.matcher(line.replaceAll("§.", "").strip()).replaceFirst("");
        for (Pattern p : IN) {
            Matcher m = p.matcher(s);
            if (m.matches()) return new Whisper(false, m.group(1), m.group(2).strip());
        }
        for (Pattern p : OUT) {
            Matcher m = p.matcher(s);
            if (m.matches()) return new Whisper(true, m.group(1), m.group(2).strip());
        }
        return null;
    }

    /** 你手打的口令。认不出来返回 null。 */
    public static Order order(String text) {
        String s = text.strip().toLowerCase(Locale.ROOT).replaceAll("[。.!！~～]+$", "");
        return switch (s) {
            case "start", "开始", "启动" -> Order.START;
            case "stop", "停止", "结束" -> Order.STOP;
            case "pause", "暂停" -> Order.PAUSE;
            case "resume", "继续", "恢复" -> Order.RESUME;
            case "pull", "拉珍珠", "拉" -> Order.PULL;
            default -> null;
        };
    }

    public enum Order {START, STOP, PAUSE, RESUME, PULL}
}
