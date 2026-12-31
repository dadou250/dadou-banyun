package dadou.banyun.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 一个大箱子。a、b 是左右两半，a 永远是坐标小的那一半，所以同一个大箱子点哪半都算同一个。 */
public record Chest(Pos a, Pos b) {
    public static Chest of(Pos p, Pos q) {
        return p.compareTo(q) <= 0 ? new Chest(p, q) : new Chest(q, p);
    }

    public double dist(double x, double y, double z) {
        return Math.min(a.dist(x, y, z), b.dist(x, y, z));
    }

    /**
     * 一次选上一大片的时候，排一个看得懂的先后：先是离 from 最近的那一摞，从上往下；再到它旁边的那一摞，一摞接一摞。
     * 光按远近排的话，上下左右跳来跳去，看着是乱的。
     */
    public static List<Chest> tidy(Collection<Chest> all, double x, double y, double z) {
        Map<List<Integer>, List<Chest>> stacks = new LinkedHashMap<>();
        for (Chest c : all) stacks.computeIfAbsent(List.of(c.a.x(), c.a.z(), c.b.x(), c.b.z()), k -> new ArrayList<>()).add(c);
        List<List<Chest>> rest = new ArrayList<>(stacks.values());
        List<Chest> out = new ArrayList<>();
        double fx = x, fz = z;
        while (!rest.isEmpty()) {
            double px = fx, pz = fz;
            // 一样近的，挑离起点近的；还一样就按坐标来，每次排出来都一样
            List<Chest> next = rest.stream().min(Comparator.<List<Chest>>comparingDouble(s -> s.get(0).flat(px, pz)).thenComparingDouble(s -> s.get(0).flat(x, z))
                .thenComparing(s -> s.get(0).a)).orElseThrow();
            rest.remove(next);
            next.sort(Comparator.comparingInt((Chest c) -> -c.a.y()));
            out.addAll(next);
            fx = next.get(0).midX();
            fz = next.get(0).midZ();
        }
        return out;
    }

    public double midX() {
        return (a.x() + b.x() + 1) / 2.0;
    }

    public double midZ() {
        return (a.z() + b.z() + 1) / 2.0;
    }

    /** 从中间量，横着离多远。 */
    private double flat(double x, double z) {
        return Math.hypot(midX() - x, midZ() - z);
    }

    public boolean has(Pos p) {
        return a.equals(p) || b.equals(p);
    }

    @Override
    public String toString() {
        return a.toString();
    }
}
