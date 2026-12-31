package dadou.banyun.core;

import java.util.List;
import java.util.Locale;

/**
 * 手机上发来的一句话，是哪条指令。只管认字，不碰游戏，可以单独测。
 *
 * 指令都是往好处走的：看进度、暂停、继续、退出、路线飞下一段、路线停下。没有任何一条能让它去别的地方、拿别的东西，
 * 回话里也从来不带坐标。
 */
public final class Remote {
    public enum Cmd {
        STATUS("进度"), PAUSE("暂停"), RESUME("继续"), QUIT("退出"), QUIT_NOW("马上退出"), QUIT_HOME("回家再退"), NEXT("下一段"), HALT("停下路线"), HELP("帮助"), UNKNOWN("");

        /** 按钮上写的字，也是发过来的那句话。 */
        public final String label;

        Cmd(String label) {
            this.label = label;
        }
    }

    /**
     * 认出来的一条指令。
     *
     * @param code 确认退出时带的四位数，别的指令是空的
     */
    public record Ask(Cmd cmd, String code) {
    }

    /** 能用的指令，回「没听懂」的时候列出来。 */
    public static final String ALL = "进度、暂停、继续、退出、下一段、停下路线";
    /** 一句指令最长这么多字，再长的不看。 */
    private static final int LONGEST = 40;

    private Remote() {
    }

    public static Ask parse(String raw) {
        if (raw == null) return new Ask(Cmd.UNKNOWN, "");
        String s = raw.strip().toLowerCase(Locale.ROOT).replaceAll("[。．.!！？?\\s]+$", "");
        if (s.isEmpty() || s.length() > LONGEST) return new Ask(Cmd.UNKNOWN, "");
        // 确认退出：后面跟着四位数
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(马上退出|确定退出|现在退出|quit now|回家再退|回家放好再退|quit home)\\s*(\\d{4})").matcher(s);
        if (m.matches()) return new Ask(List.of("回家再退", "回家放好再退", "quit home").contains(m.group(1)) ? Cmd.QUIT_HOME : Cmd.QUIT_NOW, m.group(2));
        return new Ask(switch (s) {
            case "进度", "状态", "怎么样了", "status", "s" -> Cmd.STATUS;
            case "暂停", "停一下", "pause", "p" -> Cmd.PAUSE;
            case "继续", "接着搬", "resume", "go", "r" -> Cmd.RESUME;
            case "退出", "下线", "quit", "exit", "q", "马上退出", "确定退出", "现在退出", "回家再退", "回家放好再退" -> Cmd.QUIT;
            case "下一段", "下一个", "跳过", "next", "n" -> Cmd.NEXT;
            case "停下路线", "停下", "路线停下", "不飞了", "halt" -> Cmd.HALT;
            case "帮助", "help", "h" -> Cmd.HELP;
            default -> Cmd.UNKNOWN;
        }, "");
    }
}
