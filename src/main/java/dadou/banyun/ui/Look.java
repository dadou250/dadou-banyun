package dadou.banyun.ui;

import dadou.banyun.flow.Session;

/**
 * 颜色。搬运号整体偏紫，是潜影盒的颜色；珍珠号整体偏青，是末影珍珠的颜色。
 * 双开时两个窗口摆在一起，一眼就知道哪个是哪个。
 * 狩猎是夜里的林子加一把火：底子是很暗的绿，亮的地方是火把的橙黄。
 */
public final class Look {
    /** 好了、要留意、不行。两个号都一样。 */
    public static final int GOOD = 0xFF9ADB7B, WARN = 0xFFF5C35B, BAD = 0xFFFF8272;

    /** 底、凸起来的块、线、字、浅一点的字、这个号自己的颜色、压在那个颜色上面的字。 */
    public final int ground, raised, line, ink, soft, accent, dark;

    private Look(int ground, int raised, int line, int ink, int soft, int accent, int dark) {
        this.ground = ground;
        this.raised = raised;
        this.line = line;
        this.ink = ink;
        this.soft = soft;
        this.accent = accent;
        this.dark = dark;
    }

    public static final Look MOVER = new Look(0xF21D1629, 0xFF2B2139, 0xFF453858, 0xFFF3EFF8, 0xFFB9AEC9, 0xFFC49AE8, 0xFF20132E);
    public static final Look PEARL = new Look(0xF20F2022, 0xFF183134, 0xFF2D5052, 0xFFEEF7F5, 0xFFA4C1BE, 0xFF4FD9BF, 0xFF06231F);
    public static final Look NONE = new Look(0xF21E1F1A, 0xFF2B2C24, 0xFF4A4B3E, 0xFFF4F4EA, 0xFFB9B9A5, 0xFFE4E3A2, 0xFF24240F);

    public static final Look HUNT = new Look(0xF2161B14, 0xFF232A1F, 0xFF3F4A36, 0xFFF5F3E4, 0xFFB5BBA2, 0xFFFFB347, 0xFF2B1A05);

    /** 本子里四种地方的颜色：零碎、可疑、基地、大基地。 */
    public static final int[] LEVEL = {0xFF8D957C, 0xFFF5D565, 0xFFFF9A3D, 0xFFFF5E4A};

    public static Look of(Session.Role r) {
        return r == Session.Role.MOVER ? MOVER : r == Session.Role.PEARL ? PEARL : NONE;
    }

    /** 把 a 往 b 调一点，k 是 0 到 1。 */
    static int mix(int a, int b, double k) {
        int c = 0;
        for (int i = 0; i < 32; i += 8) {
            int p = a >>> i & 255, q = b >>> i & 255;
            c |= (int) Math.round(p + (q - p) * k) << i;
        }
        return c;
    }
}
