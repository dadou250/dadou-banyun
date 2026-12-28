package dadou.banyun.ui;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 一套尺寸，单位都是屏幕上真正的像素。跟着窗口大小和游戏的「界面尺寸」走。 */
public final class Size {
    /** 正文、小字、标题各多大。标题是像素字，只能是 12 的倍数。 */
    private static final int[][] STEPS = {{14, 12, 24}, {16, 14, 24}, {20, 16, 36}, {24, 20, 36}, {28, 24, 48}, {34, 28, 60}};

    /** 窗口多大，游戏界面的一格是几个像素。 */
    final int wide, high, grid;
    final Ink.Face body, small, head;
    /** 方块角上缺掉的那一小块、细线的粗细。 */
    final int cut, hair;

    private static Size now;

    private Size(int wide, int high, int grid) {
        this.wide = wide;
        this.high = high;
        this.grid = grid;
        int most = Math.max(STEPS[0][0], Math.min(grid * 6, Math.min(wide / 52, high / 28)));
        int[] s = STEPS[0];
        for (int[] q : STEPS) if (q[0] <= most) s = q;
        body = Ink.ui(s[0]);
        small = Ink.ui(s[1]);
        head = Ink.pixel(s[2]);
        cut = Math.max(2, Math.round(s[0] / 7f));
        hair = Math.max(1, Math.round(s[0] / 14f));
    }

    /** 现在该用的尺寸。窗口没变的话，每次给的都是同一个。 */
    static Size now() {
        int w = Math.max(1, mc.getWindow().getWidth()), h = Math.max(1, mc.getWindow().getHeight()), k = Math.max(1, mc.getWindow().getGuiScale());
        if (now == null || now.wide != w || now.high != h || now.grid != k) now = new Size(w, h, k);
        return now;
    }

    /** 几个字宽。 */
    int em(double n) {
        return (int) Math.round(body.px * n);
    }

    /** 往下凑到游戏界面的整格。裁剪区域只能对齐到整格。 */
    int snap(int v) {
        return Math.floorDiv(v, grid) * grid;
    }

    /** 一行正文、一行小字占多高。 */
    int line() {
        return Math.round(body.px * 1.55f);
    }

    int smallLine() {
        return Math.round(small.px * 1.55f);
    }
}
