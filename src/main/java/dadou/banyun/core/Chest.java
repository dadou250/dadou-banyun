package dadou.banyun.core;

/** 一个大箱子。a、b 是左右两半，a 永远是坐标小的那一半，所以同一个大箱子点哪半都算同一个。 */
public record Chest(Pos a, Pos b) {
    public static Chest of(Pos p, Pos q) {
        return p.compareTo(q) <= 0 ? new Chest(p, q) : new Chest(q, p);
    }

    public double dist(double x, double y, double z) {
        return Math.min(a.dist(x, y, z), b.dist(x, y, z));
    }

    public boolean has(Pos p) {
        return a.equals(p) || b.equals(p);
    }

    @Override
    public String toString() {
        return a.toString();
    }
}
