package dadou.banyun.hunt;

import java.util.ArrayList;
import java.util.List;

/** 挂机前看一眼：该开的开了没有。人走了以后，这几样少一样都可能白挂一晚上。 */
public final class Ready {
    /** 看哪几样：掉线重连、血少下线、图腾、避开火、自己补烟花、手机。 */
    public enum What { REJOIN, QUIT, TOTEM, FIRE, REFILL, PHONE }

    /**
     * 一样东西。
     *
     * @param ok   没问题
     * @param must 没开的话要提醒，不只是写在面板上
     * @param say  写给人看的
     */
    public record Item(What what, boolean ok, boolean must, String say) {
    }

    /**
     * 现在各样开着没有。不知道的是 null。
     *
     * @param rusher 装着 RusherHack，提醒的时候就说它的功能
     * @param phone  手机通知
     * @param rejoin 掉线以后有没有谁会替你连回来
     * @param quit   血少到多少会自己下线。0 是不会，-1 是不知道，SOME 是会、但不知道是多少
     * @param mute   自己下线的时候会顺手关掉自动重连
     * @param totem  图腾拿在手上，或者有谁会替你拿。身上没有图腾就是 null
     * @param fire   navigator 会避开火
     * @param refill navigator 会自己补烟花
     */
    public record State(boolean rusher, boolean phone, Boolean rejoin, float quit, boolean mute, Boolean totem, Boolean fire, Boolean refill) {
    }

    /** 有谁会在血少的时候下线，只是不知道是多少血。 */
    public static final float SOME = 1000;

    private Ready() {
    }

    public static List<Item> look(State s) {
        List<Item> l = new ArrayList<>();
        if (s.rejoin != null) l.add(s.rejoin ? new Item(What.REJOIN, true, true, "掉线会自己连回来。") : new Item(What.REJOIN, false, true, "掉线以后没人替你连回来。把 " + (s.rusher ? "RusherHack" : "Meteor") + " 的 AutoReconnect 打开。"));
        if (s.quit == SOME) l.add(new Item(What.QUIT, true, true, "血少的时候会自己下线。"));
        else if (s.quit == 0) l.add(new Item(What.QUIT, false, true, "血少的时候不会自己下线。把 RusherHack 的 AutoDisconnect 打开，里面的 health 也要开。"));
        else if (s.quit > 0) l.add(new Item(What.QUIT, true, true, "血少到 " + num(s.quit) + " 会自己下线。" + (s.mute ? "那时候它会顺手关掉自动重连，要你自己连回来。" : "")));
        if (s.totem != null) l.add(s.totem ? new Item(What.TOTEM, true, false, "图腾会拿在手上。") : new Item(What.TOTEM, false, false, "身上有图腾，可是没拿在手上，救不了命。把 " + (s.rusher ? "RusherHack" : "Meteor") + " 的 AutoTotem 打开，搬运物资的时候再关掉。"));
        if (s.fire != null) l.add(s.fire ? new Item(What.FIRE, true, true, "补烟花的时候会避开火。") : new Item(What.FIRE, false, true, "补烟花的时候可能正好落在火里。在面板「飞行」那一页点「替我加上」，navigator 就会离火远一点。"));
        if (s.refill != null) l.add(s.refill ? new Item(What.REFILL, true, true, "烟花快用完会自己落地补。") : new Item(What.REFILL, false, true, "烟花用完不会自己补。把 Singularity 的 Navigator 里的 Auto Replenish（自动补充）打开。"));
        l.add(s.phone ? new Item(What.PHONE, true, false, "出了事会响手机。") : new Item(What.PHONE, false, false, "手机没连上，出了事你不知道。"));
        return l;
    }

    private static String num(float v) {
        return v == Math.rint(v) ? String.valueOf((int) v) : String.valueOf(v);
    }
}
