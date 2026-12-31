package dadou.banyun;

import dadou.banyun.core.Chest;
import dadou.banyun.core.Pos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

/** 「附近全选」排出来的先后：一个不多一个不少，同一摞挨在一起、从上往下，第一摞是最近的，后一摞总是离前一摞最近的。 */
public final class OrderTest {
    private static int checks;

    public static void main(String[] args) {
        // 一面墙：五摞、三层，人站在最左边
        List<Chest> wall = new ArrayList<>();
        for (int x = -6; x <= 2; x += 2) for (int y = 65; y <= 67; y++) wall.add(Chest.of(new Pos(x, y, 9), new Pos(x + 1, y, 9)));
        Collections.shuffle(wall, new Random(3));
        List<Chest> got = Chest.tidy(wall, -5, 65, 6);
        for (int i = 0; i < 15; i++) {
            Chest c = got.get(i);
            check(c.a().x() == -6 + i / 3 * 2 && c.a().y() == 67 - i % 3, "一面墙的第 " + (i + 1) + " 个不对：" + c);
        }
        check(Chest.tidy(List.of(), 0, 0, 0).isEmpty(), "一个箱子都没有");

        for (int seed = 0; seed < 3000; seed++) {
            Random r = new Random(seed);
            HashSet<Pos> used = new HashSet<>();
            List<Chest> all = new ArrayList<>();
            int n = r.nextInt(80);
            for (int i = 0; i < n; i++) {
                Pos a = new Pos(r.nextInt(24) - 12, 60 + r.nextInt(6), r.nextInt(24) - 12), b = r.nextBoolean() ? new Pos(a.x() + 1, a.y(), a.z()) : new Pos(a.x(), a.y(), a.z() + 1);
                if (used.contains(a) || used.contains(b)) continue;
                used.add(a);
                used.add(b);
                all.add(Chest.of(a, b));
            }
            double x = r.nextDouble() * 20 - 10, z = r.nextDouble() * 20 - 10;
            List<Chest> l = Chest.tidy(all, x, 63, z);
            check(l.size() == all.size() && new HashSet<>(l).equals(new HashSet<>(all)), "少了或者多了");
            List<Chest> again = new ArrayList<>(all);
            Collections.shuffle(again, r);
            check(Chest.tidy(again, x, 63, z).equals(l), "换个顺序给它，排出来不一样");
            HashSet<String> seen = new HashSet<>();
            String was = null;
            double px = x, pz = z;
            for (int i = 0; i < l.size(); i++) {
                Chest c = l.get(i);
                String k = c.a().x() + "," + c.a().z() + "," + c.b().x() + "," + c.b().z();
                if (k.equals(was)) {
                    check(l.get(i - 1).a().y() > c.a().y(), "同一摞不是从上往下");
                    continue;
                }
                check(seen.add(k), "同一摞断开了");
                was = k;
                double d = Math.hypot(c.midX() - px, c.midZ() - pz);
                for (int j = i; j < l.size(); j++) check(Math.hypot(l.get(j).midX() - px, l.get(j).midZ() - pz) >= d - 1e-9, "后面还有更近的");
                px = c.midX();
                pz = c.midZ();
            }
        }
        System.out.println("全部通过，一共查了 " + checks + " 处");
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
}
