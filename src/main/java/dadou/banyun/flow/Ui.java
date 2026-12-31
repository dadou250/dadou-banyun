package dadou.banyun.flow;

/** 给你看的提示。 */
public interface Ui {
    void info(String text);

    void warn(String text);

    /** 需要你处理的情况，会响铃。 */
    void alarm(String text);

    /** 发到你手机上。里面不能有坐标。没设手机通知的话什么也不做。 */
    default void phone(String title, String text) {
    }

    /** 只写进日志，不在聊天栏显示。 */
    default void note(String text) {
    }

    /** 选好的箱子全搬空了，一盒都没落下。 */
    default void emptied() {
    }
}
