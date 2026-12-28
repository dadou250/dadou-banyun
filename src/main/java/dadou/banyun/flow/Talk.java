package dadou.banyun.flow;

import dadou.banyun.core.Link;

/** 和另一个号说话。 */
public interface Talk {
    /** 发一条指令，返回编号。 */
    String send(String kind, Object... args);

    /** 停下来时，把还没送到的普通指令作废，免得过一会儿才送到、对方又动起来。 */
    void forget();

    /** 新的一轮开始了：之前没送到的全部作废，连暂停和停止也不留，免得迟到的「暂停」把刚开始的这一轮又停掉。 */
    void renew();

    /** 这条指令对方收到了没有。 */
    Link.Fate fate(String id);

    /** 现在联系得上另一个号。只用本机直连的时候，对方的游戏关了、崩了就是联系不上。 */
    default boolean near() {
        return true;
    }
}
