package dadou.banyun.core;

/** 方块坐标。不依赖游戏类，这样核心逻辑可以脱离游戏单独测试。 */
public record Pos(int x, int y, int z) implements Comparable<Pos> {
    public Pos add(int dx, int dy, int dz) {
        return new Pos(x + dx, y + dy, z + dz);
    }

    /** 方块中心到某一点的距离。 */
    public double dist(double px, double py, double pz) {
        double dx = x + 0.5 - px, dy = y + 0.5 - py, dz = z + 0.5 - pz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public double dist(Pos o) {
        return dist(o.x + 0.5, o.y + 0.5, o.z + 0.5);
    }

    @Override
    public int compareTo(Pos o) {
        if (y != o.y) return Integer.compare(y, o.y);
        if (x != o.x) return Integer.compare(x, o.x);
        return Integer.compare(z, o.z);
    }

    @Override
    public String toString() {
        return x + " " + y + " " + z;
    }
}
