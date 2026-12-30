package dadou.pushui.core;

/** 东南西北。 */
public enum Dir {
    NORTH(0, -1, 180, "北"), EAST(1, 0, -90, "东"), SOUTH(0, 1, 0, "南"), WEST(-1, 0, 90, "西");

    public final int dx, dz;
    /** 面朝这个方向时的视角。 */
    public final float yaw;
    public final String cn;

    Dir(int dx, int dz, float yaw, String cn) {
        this.dx = dx;
        this.dz = dz;
        this.yaw = yaw;
        this.cn = cn;
    }

    public Dir right() {
        return values()[ordinal() + 1 & 3];
    }

    public Dir back() {
        return values()[ordinal() + 2 & 3];
    }

    public Dir left() {
        return values()[ordinal() + 3 & 3];
    }

    /** 这个位移在这个方向上走了多远，反方向是负的。 */
    public double along(double x, double z) {
        return x * dx + z * dz;
    }

    /** 离这个视角最近的方向。 */
    public static Dir of(double yaw) {
        return switch ((int) Math.floorMod(Math.round(yaw / 90), 4L)) {
            case 0 -> SOUTH;
            case 1 -> WEST;
            case 2 -> NORTH;
            default -> EAST;
        };
    }

    /** 两个视角差多少度，0 到 180。 */
    public static double apart(double a, double b) {
        double d = Math.abs(a - b) % 360;
        return d > 180 ? 360 - d : d;
    }
}
