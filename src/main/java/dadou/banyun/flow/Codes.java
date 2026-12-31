package dadou.banyun.flow;

/** 私信里只传短代号，这里翻译成人话。坐标永远不会出现在私信里。 */
public final class Codes {
    private Codes() {
    }

    public static String text(String code) {
        return switch (code) {
            case "NOTRUN" -> "珍珠号还没开始运行";
            case "NOPOINT" -> "珍珠号还没选珍珠点";
            case "UNLOADED" -> "珍珠号看不到珍珠点（离太远或区块没加载）";
            case "NOSIGN" -> "牌子不见了，或者牌子上的字和选点时不一样";
            case "NODOOR" -> "活板门不见了";
            case "DOORSTATE" -> "活板门不在待命状态";
            case "NOPEARL" -> "机关里没有珍珠";
            case "MANY" -> "机关里不止一颗珍珠，分不清是谁的，没敢拉";
            case "OTHER" -> "机关里的珍珠不是确认过的那颗，没敢拉。确定是搬运号的，就在珍珠号上重新选一次珍珠点";
            case "CLICK" -> "点不到活板门";
            case "CROWD" -> "珍珠号离水柱太近，新珍珠会砸到它。让它退开一格再继续";
            case "LID" -> "盖子掀不开";
            case "STAYED" -> "活板门关了，但珍珠还在，没触发";
            case "REOPEN" -> "珍珠拉了，但活板门没能重新打开";
            case "REPEAT" -> "这一趟已经拉过了";
            case "KILLED" -> "搬运号自杀后珍珠消失了。这个服可能设了“死亡后珍珠消失”，那这个玩法就不成立";
            case "GONE" -> "珍珠突然不见了，可能被别人触发或打掉了";
            case "WASTED" -> "搬运号死的那一刻珍珠刚好拉掉了，人还在目标基地，自己回不了家。要你把它带回自己基地，再点继续";
            case "MOVED" -> "珍珠没有稳稳待在水柱里";
            case "LEFT" -> "对方掉线了，或者关掉了插件";
            case "DROP" -> "搬运号一自杀就掉线，连着两次了。先关掉「血量低自动退出」这类功能，再点继续";
            case "USER" -> "手动暂停";
            case "LOST" -> "联系不上对方";
            case "WAIT" -> "珍珠号还没站到珍珠点旁边，可能还在排队";
            case "LATER" -> "搬运号还没回到基地，等它回来会自己接着搬";
            case "HELD" -> "珍珠号那边停着，等你去看一眼、点继续";
            case "ROLE" -> "对方账号的模式没选对：一个要选「触发珍珠账号」，另一个选「搬运物资账号」";
            case "LONG" -> "看另一个号聊天栏里的提示";
            case "QUIT" -> "要退出游戏了";
            case "CHEST", "MOVER" -> "搬运号遇到问题，看搬运号那边的提示";
            case "BOT" -> "珍珠号遇到问题，看珍珠号那边的提示";
            default -> code;
        };
    }
}
