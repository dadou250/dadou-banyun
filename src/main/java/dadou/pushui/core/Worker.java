package dadou.pushui.core;

import dadou.pushui.core.Game.Cell;
import dadou.pushui.core.Game.Item;
import dadou.pushui.core.Game.Way;
import dadou.pushui.core.Road.Step;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 铺水的流程。每一刻叫一次 tick()。
 *
 * <p>人只走外侧那一排，正对着内侧横着走，走到哪一格就往旁边那一格倒一桶水。
 *
 * <p>桶空了就在原地做一个水点：挑一格已经铺好的水，把它里外两侧悬空的地方各垫一块黑曜石。
 * 水总是往最近的悬空处流，里外都垫上以后，这格水就改成往左右两边补：旁边那格的水舀走，
 * 它流过去，加上再旁边那格水源，马上又变回水源，可以一直舀。
 * 外侧那块要先垫，不然水会流到人走的那一排，把人冲下去。
 */
public final class Worker {
    public static final class Cfg {
        /** 两次用桶至少隔几刻。 */
        public int gap = 3;
        /** 换背包里的格子，两下至少隔几刻。太快服务器可能不认。 */
        public int click = 2;
        /** 铺够多少格就停，0 是不限。 */
        public int limit = 0;
        /** 天黑、打雷就下线。 */
        public boolean dayOnly = true;
        /** 血（不算金心）低到这么多就下线。 */
        public double quitBelow = 10;
        /** 血低到这么多就吃金苹果。 */
        public double eatBelow = 15;
        /** 没有金心了就吃一个补上。 */
        public boolean keepShield = true;
        /** 怪离这么近就停手，拿剑等光环打。 */
        public double guard = 7;
    }

    /** 眼睛比脚高多少。 */
    static final double EYE = 1.62;
    /** 松开按键以后还会滑多远：速度的这么多倍。 */
    private static final double SLIDE = 2.2;
    private static final int FAR = 1000000;
    private static final double BEAT = 7;

    private enum Mode { RUN, REFILL, DONE }

    private final Game game;
    private final Cfg cfg;
    private final Bag bag;
    private Road road;
    private int feet;
    private int now;
    /** 人在第几格，往前偏多少（沿着路），往里偏多少。 */
    private int here;
    private double along, inward;
    /** 离外侧那一排的中线多远，中线上最近的点。 */
    private double stray, lineX, lineZ;

    private Mode mode = Mode.DONE;
    private String finished;

    // 倒水
    private final Map<Integer, Integer> poured = new HashMap<>();
    private final Map<Integer, Integer> tries = new HashMap<>();
    private final Set<Integer> skip = new HashSet<>();
    private final Set<Integer> mine = new HashSet<>();
    /** first 是起点。from 是要管的最靠后的一格：在起点后面装过水，那里也要保证补回来。 */
    private int nextUse, first, from, startedAt, lastTold;
    private boolean swapping;
    /** 走到头了，最后从头到尾查一遍。 */
    private boolean lastLap;
    private int doneAt;
    /** 上一刻没有按着走路的键。换背包里的东西要先松开。 */
    private boolean idle, wasIdle;
    /** 上次蹲着是什么时候。蹲下眼睛低一截，看到的地方就不一样，站直了几刻以后再用桶。 */
    private int crouched = -FAR;

    // 装水
    private int point = -1, target = -1, dud;
    private final Map<Integer, Integer> scooped = new HashMap<>();
    private final Set<Integer> badPoint = new HashSet<>();
    /** 同一格水隔几刻舀一次。水 5 刻补回来，服务器卡的时候要多等。 */
    private double beat = BEAT;

    // 垫方块
    private int hangX, hangZ, hangAt = -FAR, hangTries;
    private boolean hanging;
    private Way way = Way.SWAP;
    private boolean wayKnown;
    private int blocksUsed;

    // 视角摆好多久了
    private float aimYaw = Float.NaN, aimPitch = Float.NaN;
    private int aimedAt;

    // 吃东西、打怪、掉下去
    private int eatAt = -1, eaten, noEatUntil;
    private int dangerAt = -FAR, guardSince = -1;
    private int fallTicks, caughtAt = -1, climbs, climbAt = -FAR;
    private boolean falling;
    private int offLane;
    /** 一开始血就少的话，先吃回来，不要马上下线。 */
    private boolean healthy;
    private int stoppedFor;
    private String waitingFor = "";

    public Worker(Game game, Cfg cfg) {
        this.game = game;
        this.cfg = cfg;
        bag = new Bag(game);
    }

    // ================================================================== 开始

    private boolean isSolid(int x, int y, int z) {
        return game.at(x, y, z) == Cell.SOLID;
    }

    /** 看看脚下的路，认出往哪走、内侧在哪边。成功返回 null，不行就返回原因。 */
    public String start() {
        now = game.tick();
        bag.refresh();
        if (!game.ground()) return "先站稳了再开。";
        int fx = (int) Math.floor(game.x()), fz = (int) Math.floor(game.z());
        feet = (int) Math.round(game.y());
        int fl = feet - 1;
        if (!isSolid(fx, fl, fz)) return "脚下不是完整的方块。站到方环外侧那一排上再开。";
        // 哪个方向是路：前后都连着好几格的那个方向
        Dir axis = null;
        int longest = 0;
        for (Dir d : new Dir[]{Dir.EAST, Dir.SOUTH}) {
            int n = 0;
            for (Dir e : new Dir[]{d, d.back()})
                for (int k = 1; k <= 12 && isSolid(fx + k * e.dx, fl, fz + k * e.dz); k++) n++;
            if (n > longest) {
                longest = n;
                axis = d;
            }
        }
        if (axis == null || longest < 6) return "看不出路是哪个方向的。站到方环外侧那一排、离拐角远一点的地方再开。";
        Dir a = axis.right(), b = axis.left();
        // 旁边哪一边是第二排：前后各看几格，零星垫的一两块不算
        int ca = 0, cb = 0;
        for (int k = -6; k <= 6; k++) {
            int x = fx + k * axis.dx, z = fz + k * axis.dz;
            if (isSolid(x + a.dx, fl, z + a.dz)) ca++;
            if (isSolid(x + b.dx, fl, z + b.dz)) cb++;
        }
        if (Math.max(ca, cb) < 6) return "旁边没有第二排黑曜石，这里不是两格宽的路。";
        if (Math.min(ca, cb) > 4) return "两边都有黑曜石，分不清哪边是内侧。换个离拐角远一点的地方再开。";
        Dir in = ca > cb ? a : b;
        String row = whichRow(fx, fz, axis, in);
        if (row != null) return row;
        Dir go = Dir.apart(game.yaw(), axis.yaw) <= 90 ? axis : axis.back();
        // 正对着内侧或者外侧站着，看不出想往哪边走，就让内侧在左手边
        if (Math.abs(Dir.apart(game.yaw(), axis.yaw) - 90) < 30) go = in.right();
        // 先往后退着认十几格，装水要用到已经铺好的水
        int back = 0;
        while (back < 16) {
            int x = fx - (back + 1) * go.dx, z = fz - (back + 1) * go.dz;
            if (!isSolid(x, fl, z) || !isSolid(x + in.dx, fl, z + in.dz) || isSolid(x - in.dx, fl, z - in.dz) && isSolid(x - 2 * in.dx, fl, z - 2 * in.dz)) break;
            Cell c = game.at(x, feet, z), h = game.at(x, feet + 1, z);
            if ((c == Cell.SOLID || c == Cell.JUNK || h == Cell.SOLID || h == Cell.JUNK) && !Road.alone(game, fl, x, z, go.back())) break;
            if (isSolid(x + 2 * in.dx, fl, z + 2 * in.dz) && isSolid(x + 3 * in.dx, fl, z + 3 * in.dz)) break;
            back++;
        }
        while (back > 0 && isSolid(fx - back * go.dx, feet, fz - back * go.dz)) back--; // 最后面那格不能是立着的那块自己
        road = new Road(game, fl, fx - back * go.dx, fz - back * go.dz, go, in);
        for (int k = 0; k < back; k++) if (!road.grow()) return "这段路认不出来：" + road.end();
        here = back;
        first = back;
        from = 0;
        if (!road.edge(road.get(here))) return "这里是拐角，内侧没有悬空的地方。往旁边挪几格再开。";
        while (road.size() < here + 260 && road.grow()) { /* 往前认到看不见为止 */ }
        String wrong = wrongSide();
        if (wrong != null) return wrong;
        if (count(Item.WATER) + count(Item.EMPTY) < 3) return "桶不够，至少要 3 个。";
        if (count(Item.BLOCK) < 2) return "黑曜石不够，做水点要用。";
        mode = Mode.RUN;
        finished = null;
        startedAt = now;
        lastTold = now;
        guardSince = -1;
        point = -1;
        hanging = false;
        falling = false;
        locate();
        int left = 0, known = 0;
        for (int i = from; i < road.size(); i++) {
            Step s = road.get(i);
            if (!road.edge(s)) continue;
            known++;
            if (road.water(s) != Cell.SOURCE) left++;
        }
        Step s = road.get(here);
        game.say("往" + s.go().cn + "走，内侧在" + s.in().cn + "边。看得见的 " + known + " 格里还差 " + left + " 格。桶 "
            + (count(Item.WATER) + count(Item.EMPTY)) + " 个，黑曜石 " + count(Item.BLOCK) + " 块。");
        int block = 0;
        for (int i = here; i < road.size(); i++) if (road.stray(road.get(i))) block++;
        if (block > 0) game.say("路上单独立着 " + block + " 块黑曜石，" + (count(Item.PICK) > 0 ? "走到跟前会挖掉。" : "背包里没有镐，走到那里会停下。"));
        return null;
    }

    /**
     * 站的是不是外侧那一排。只看脚边分不出来，两排长得一样，所以要往两头看：
     * 拐角那条横着的路是往环里面去的，它在哪边，哪边就是里面。看不到拐角就看水：有水的那一排是内侧。
     * 站错了就不能开，不然会把铺好的水当成流到路上的水舀走。
     */
    private String whichRow(int x, int z, Dir axis, Dir in) {
        final String wrong = "你站在内侧那一排了，往" + in.cn + "挪一格，站到外侧那一排再开。";
        int right = 0, left = 0, mine = 0, other = 0;
        for (Dir d : new Dir[]{axis, axis.back()})
            for (int k = 0; k <= 240; k++) {
                int px = x + k * d.dx, pz = z + k * d.dz;
                if (!isSolid(px, feet - 1, pz)) break;
                right = Math.max(right, Math.min(line(px, pz, in, 2), line(px + d.dx, pz + d.dz, in, 2)));
                left = Math.max(left, Math.min(line(px, pz, in.back(), 1), line(px + d.dx, pz + d.dz, in.back(), 1)));
                if (k > 24) continue;
                if (game.at(px, feet, pz) == Cell.SOURCE) mine++;
                if (game.at(px + in.dx, feet, pz + in.dz) == Cell.SOURCE) other++;
            }
        // 拐角往外多出来的一截比环的边短得多，看哪边长
        if (left >= 8 && left > right * 1.5) return wrong;
        if (right >= 8 && right > left * 1.5) return null;
        if (mine >= 2 && mine > other) return wrong;
        if (other >= 2 && other > mine) return null;
        return "看不出哪边是内侧：两头都看不到拐角，附近也没有铺好的水。站到离拐角近一点的地方再开。";
    }

    /** 从第 from 格起往这边连着有几格是实的，最多数到 60。长的是横着的另一条路。 */
    private int line(int x, int z, Dir d, int from) {
        int n = 0;
        while (n < 60 && isSolid(x + (from + n) * d.dx, feet - 1, z + (from + n) * d.dz)) n++;
        return n;
    }

    /** 站在内侧那一排上时，拐角会朝反方向拐。看得到拐角的话就能发现。 */
    private String wrongSide() {
        for (int i = here; i < road.size(); i++) {
            Step s = road.get(i);
            boolean out = true;
            for (int k = 1; k <= 8 && out; k++) out = road.solid(s.x() - k * s.in().dx, s.z() - k * s.in().dz);
            if (out) {
                // 往外也有一整条路：可能是左上角那样多出来的一截，也可能是站错了排
                boolean inside = true;
                for (int k = 2; k <= 9 && inside; k++) inside = road.solid(s.x() + k * s.in().dx, s.z() + k * s.in().dz);
                if (!inside) return "你站在内侧那一排了，往外挪一格再开。";
            }
        }
        return null;
    }

    // ================================================================== 每一刻

    /** 做完了、停下了的原因。还在做就是 null。 */
    public String finished() {
        return finished;
    }

    public int done() {
        return mine.size();
    }

    /** 每分钟铺多少格。 */
    public double rate() {
        int t = now - startedAt;
        return t < 100 ? 0 : mine.size() * 1200.0 / t;
    }

    public String status() {
        if (finished != null) return finished;
        return "已铺 " + mine.size() + " 格" + (rate() > 0 ? "，每分钟 " + Math.round(rate()) + " 格" : "") + (waitingFor.isEmpty() ? "" : "，" + waitingFor);
    }

    public Road road() {
        return road;
    }

    public int here() {
        return here;
    }

    private void finish(String why) {
        if (finished != null) return;
        finished = why;
        mode = Mode.DONE;
        if (eatAt >= 0) game.eat(false);
        eatAt = -1;
        if (road != null) sword();
        walk(null, null, false, false);
    }

    /** 手动关掉。 */
    public void stop() {
        finish("停了");
    }

    public void tick() {
        if (finished != null) return;
        now = game.tick();
        bag.refresh();
        waitingFor = "";
        wasIdle = idle;
        locate();
        if (lookOut()) return;
        if (digging >= 0) {
            Step d = road.get(digging);
            if (game.at(digInner ? d.ix() : d.x(), feet, digInner ? d.iz() : d.z()) != Cell.SOLID && dug()) return;
        }
        if (mode == Mode.REFILL) refill();
        else run();
        if (mine.size() > 0 && now - lastTold >= 1200) {
            lastTold = now;
            game.say(status());
        }
    }

    /** 算出人在第几格、偏了多少。 */
    private void locate() {
        here = road.near(game.x(), game.z(), here);
        Step s = road.get(here);
        double dx = game.x() - s.x() - 0.5, dz = game.z() - s.z() - 0.5;
        along = s.go().along(dx, dz);
        inward = s.in().along(dx, dz);
        stray = Double.MAX_VALUE;
        toLine(s, here > 0 ? road.get(here - 1) : s);
        toLine(s, here < road.size() - 1 ? road.get(here + 1) : s);
        // 前后紧挨着立着的方块的话，要对准自己这一格的中间，不然会被它的角卡住
        Dir g = along > 0 ? s.go() : s.go().back();
        if (Math.abs(along) > 0.19 && isSolid(s.x() + g.dx, feet, s.z() + g.dz)) {
            lineX = s.x() + 0.5;
            lineZ = s.z() + 0.5;
            stray = Math.hypot(dx, dz);
        }
    }

    private void toLine(Step a, Step b) {
        double ax = a.x() + 0.5, az = a.z() + 0.5, ux = b.x() - a.x(), uz = b.z() - a.z();
        double t = ux == 0 && uz == 0 ? 0 : Math.max(0, Math.min(1, (game.x() - ax) * ux + (game.z() - az) * uz));
        double px = ax + ux * t, pz = az + uz * t, d = Math.hypot(game.x() - px, game.z() - pz);
        if (d < stray) {
            stray = d;
            lineX = px;
            lineZ = pz;
        }
    }

    // ================================================================== 保命。返回 true 表示这一刻别的都不做

    private boolean lookOut() {
        double y = game.y();
        // 掉下去了
        if (y < feet - 0.3 && !game.ground() || falling) return fall(y);
        if (game.health() > cfg.quitBelow + 1) healthy = true;
        if (healthy && game.health() <= cfg.quitBelow) {
            finish("血只剩 " + Math.round(game.health()) + "，先下线保命");
            game.quit(finished);
            return true;
        }
        if (game.stuck()) {
            halt("服务器没动静，等它");
            return true;
        }
        // 被撞飞了，在空中：往路中间靠
        if (!game.ground() && !game.wet()) {
            letGo();
            face(road.get(here).in(), 30);
            backToLane(false);
            return true;
        }
        if (stray > 0.26 || game.wet()) {
            if (++offLane > 400) {
                finish("回不到外侧那一排上，停下了");
                return true;
            }
            letGo();
            face(road.get(here).in(), 30);
            if (game.wet() && stray <= 0.3) outOfWater();
            else backToLane(game.wet());
            return true;
        }
        if (!clip()) { // 被撞到路上立着的那块上面了，顺着路走下来
            letGo();
            face(road.get(here).in(), 30);
            Dir d = dry(here - 1) ? road.get(here).go().back() : dry(here + 1) ? road.next(here) : null;
            walk(d, side(), false, false);
            waitingFor = "走下来";
            if (++offLane > 400) finish("站得比路高，下不来，停下了");
            return true;
        }
        offLane = 0;
        if (cfg.dayOnly && game.dark() && !hanging && eatAt < 0) {
            finish("天黑了会刷怪，先下线。天亮再上来接着铺");
            game.quit(finished);
            return true;
        }
        if (danger()) return true;
        return eat();
    }

    /** 边上要不要拦着不让掉下去。站得比路高的时候要能走下来，不拦。 */
    public boolean clip() {
        return game.y() < feet + 0.3;
    }

    private void halt(String why) {
        letGo();
        walk(null, null, false, false);
        waitingFor = why;
        stoppedFor++;
    }

    /** 要是正按着吃，松手。 */
    private void letGo() {
        if (eatAt >= 0) {
            eatAt = -1;
            game.eat(false);
        }
    }

    /** 往外侧那一排的中线挪。在水里要用力走，在地上慢慢挪。 */
    private void backToLane(boolean hard) {
        double dx = lineX - game.x(), dz = lineZ - game.z();
        Dir a = steer(dx, game.vx(), Dir.EAST, hard), b = steer(dz, game.vz(), Dir.SOUTH, hard);
        walk(Math.abs(dx) >= Math.abs(dz) ? a : b, Math.abs(dx) >= Math.abs(dz) ? b : a, !hard && game.ground() && stray < 0.6, false);
        waitingFor = "回到外侧那一排";
    }

    /** 人还在外侧那一排上，但是碰到水了：沿着路挪到最近的干的那一格中间，顺便别让水冲出去。 */
    private void outOfWater() {
        int to = here;
        for (int k = 0; k < 8; k++) {
            if (here + k < road.size() && road.lane(road.get(here + k)) == Cell.AIR) {
                to = here + k;
                break;
            }
            if (here - k >= 0 && road.lane(road.get(here - k)) == Cell.AIR) {
                to = here - k;
                break;
            }
        }
        Step s = road.get(here);
        Dir d = to > here ? road.next(here) : to < here ? s.go().back() : along > 0.05 ? s.go().back() : along < -0.05 ? s.go() : null;
        Dir fix = Math.abs(lineX - game.x()) + Math.abs(lineZ - game.z()) < 0.08 ? null
            : Math.abs(lineX - game.x()) > Math.abs(lineZ - game.z()) ? lineX > game.x() ? Dir.EAST : Dir.WEST : lineZ > game.z() ? Dir.SOUTH : Dir.NORTH;
        if (fix == d) fix = null;
        walk(d, fix, false, false);
        waitingFor = "从水里出来";
    }

    /** 还差 d，现在的速度是 v：要不要往那边使劲。已经在滑过去了就松开，免得冲过头。 */
    private Dir steer(double d, double v, Dir plus, boolean hard) {
        double rest = hard ? d : d - v * SLIDE;
        return rest > 0.08 ? plus : rest < -0.08 ? plus.back() : null;
    }

    private static Dir toward(double dx, double dz) {
        return Math.abs(dx) > Math.abs(dz) ? dx > 0 ? Dir.EAST : Dir.WEST : dz > 0 ? Dir.SOUTH : Dir.NORTH;
    }

    private boolean fall(double y) {
        if (!falling) {
            falling = true;
            fallTicks = 0;
            letGo();
            hanging = false;
            game.log("掉下去了，在脚下放黑曜石接");
        }
        fallTicks++;
        Step s = road.get(here);
        if (game.ground() && y < feet - 0.3) {
            if (caughtAt < 0) {
                caughtAt = now;
                game.log("接住了，比路低 " + Math.round(feet - y) + " 格");
            }
            if (feet - y > 1.3 && climbs < 20 && count(Item.BLOCK) > 0) {
                // 低了不止一格：原地跳起来，往下落的时候在脚下垫一块，一格一格升上来
                fallTicks = 0;
                face(s.in(), 89);
                boolean go = now - caughtAt >= game.ping() + 6 && blockSlot() >= 0;
                if (go && now - climbAt > 20) {
                    climbs++;
                    climbAt = now;
                }
                walk(null, null, !go, go);
                return true;
            }
            if (feet - y > 1.3 || now - caughtAt > 1200) {
                walk(null, null, false, false);
                finish("掉下来了，脚下放了黑曜石接住，比路低 " + Math.round(feet - y) + " 格。人没事，先别动，搭回去再开");
                return true;
            }
            // 只低一格：等服务器认了这块黑曜石，再跳回去。旁边有怪就先拿着剑
            fallTicks = 0;
            face(s.in(), 30);
            if (game.danger() < cfg.guard) {
                sword();
                game.fight();
                if (game.danger() < 3.2 && now - caughtAt < 100) { // 先把旁边的打掉再跳，不然刚跳上去又被撞下来
                    walk(null, null, true, false);
                    game.hit();
                    return true;
                }
            }
            if (now - caughtAt < game.ping() + 6) walk(null, null, true, false);
            else {
                Dir up = ledge();
                walk(up != null ? up : toward(lineX - game.x(), lineZ - game.z()), null, false, stray > 0.35);
            }
            return true;
        }
        if (game.ground() && y >= feet - 0.05) { // 回来了
            falling = false;
            caughtAt = -1;
            climbs = 0;
            game.say("刚才掉下去了，已经接住跳回来了");
            return false;
        }
        if (y >= feet - 0.3) { // 正在跳回来
            face(s.in(), 30);
            walk(stray > 0.15 ? toward(lineX - game.x(), lineZ - game.z()) : null, null, false, false);
            return true;
        }
        caughtAt = -1;
        walk(null, null, false, false);
        if (feet - y > 40 || fallTicks > 80) {
            finish("掉下去了没接住，先下线保命");
            game.quit(finished);
            return true;
        }
        if (game.vy() < 0) {
            int slot = blockSlot();
            if (slot >= 0) {
                face(s.in(), 89);
                game.hold(slot);
                Way w = wayKnown ? way : fallTicks % 4 < 2 ? Way.SWAP : Way.PLAIN;
                if (w == Way.SIDE) w = fallTicks % 4 < 2 ? Way.SWAP : Way.PLAIN;
                int bx = (int) Math.floor(game.x()), bz = (int) Math.floor(game.z()), by = (int) Math.floor(y + 1e-6) - 1;
                if (game.at(bx, by, bz) != Cell.SOLID) {
                    game.place(bx, by, bz, null, w);
                    bag.used(slot);
                }
            }
        }
        return true;
    }

    /** 比路低一格的时候，紧挨着的哪一边能跳上去。都不行是 null。 */
    private Dir ledge() {
        int x = (int) Math.floor(game.x()), z = (int) Math.floor(game.z());
        Dir best = null;
        double near = 1e9;
        for (Dir d : Dir.values()) {
            int cx = x + d.dx, cz = z + d.dz;
            if (!isSolid(cx, feet - 1, cz)) continue;
            Cell a = game.at(cx, feet, cz), b = game.at(cx, feet + 1, cz);
            if (a == Cell.SOLID || a == Cell.JUNK || b == Cell.SOLID || b == Cell.JUNK) continue;
            double q = Math.hypot(cx + 0.5 - lineX, cz + 0.5 - lineZ);
            if (q >= near) continue;
            near = q;
            best = d;
        }
        return best;
    }

    private boolean danger() {
        double d = game.danger();
        if (d > cfg.guard) {
            if (guardSince >= 0 && now - dangerAt < 12) {
                halt("刚打完怪，看看还有没有");
                return true;
            }
            guardSince = -1;
            return false;
        }
        dangerAt = now;
        if (guardSince < 0) {
            guardSince = now;
            game.log("有怪靠近，离 " + Math.round(d) + " 格");
        }
        // 等了太久它也不过来，就接着干，贴近了再停。再久还打不着，就是够不到，不管它了
        if (now - guardSince > 300 && d > 4.5 || now - guardSince > 600) return false;
        letGo();
        sword();
        game.fight();
        waitingFor = "有怪，先打掉";
        // 它不过来就走过去：只沿着路走，走到够得着为止
        if (now - guardSince > 60 && d > 2.8 && calmFor(here)) {
            Step s = road.get(here);
            double a = s.go().along(game.dangerX() - s.x() - 0.5, game.dangerZ() - s.z() - 0.5);
            int to = a > 0 ? here + 1 : here - 1;
            if (Math.abs(a) > 1.5 && dry(to)) {
                go(to, false);
                return true;
            }
        }
        walk(null, null, true, false);
        game.hit();
        return true;
    }

    /** 站在路中间，没偏，也没有正在垫东西。 */
    private boolean calmFor(int i) {
        return i > 0 && i < road.size() - 1 && !hanging && digging < 0 && stray < 0.2;
    }

    private void sword() {
        int s = slot(Item.SWORD, 9);
        if (s >= 0 && game.hand() != s) game.hold(s);
    }

    private boolean eat() {
        if (game.shield() > 0) eaten = 0;
        if (eatAt >= 0) {
            if (now - eatAt > 5 && !game.using() || now - eatAt > 90) {
                game.eat(false);
                eatAt = -1;
                // 金心要等服务器告诉才看得到，等一下再看要不要再吃
                noEatUntil = now + (++eaten >= 3 ? 600 : game.ping() + 15);
                nextUse = Math.max(nextUse, now + 3);
                return false;
            }
            game.eat(true);
            walk(null, null, true, false);
            waitingFor = "吃金苹果";
            return true;
        }
        // 别的功能在吃，等它吃完
        if (game.using()) {
            walk(null, null, true, false);
            waitingFor = "等你吃完";
            return true;
        }
        if (now < noEatUntil || hanging || falling) return false;
        if (game.health() >= cfg.eatBelow && !(cfg.keepShield && game.shield() <= 0)) return false;
        int slot = slot(Item.APPLE, 9);
        if (slot < 0) return false;
        if (!calm()) {
            settle();
            waitingFor = "停下来吃金苹果";
            return true;
        }
        game.hold(slot);
        eatAt = now;
        game.eat(true);
        walk(null, null, true, false);
        return true;
    }

    // ================================================================== 走路和转头

    private void look(float yaw, float pitch) {
        if (yaw != aimYaw || pitch != aimPitch) {
            aimYaw = yaw;
            aimPitch = pitch;
            aimedAt = now;
        }
        game.look(yaw, pitch);
    }

    private void walk(Dir a, Dir b, boolean sneak, boolean jump) {
        idle = a == null && b == null;
        if (sneak) crouched = now;
        game.walk(a, b, sneak, jump);
    }

    private void face(Dir d, double pitch) {
        look(d.yaw, (float) pitch);
    }

    /** 视角摆好了，也站直了，服务器都已经知道了。 */
    private boolean aimed() {
        return now > aimedAt && now - crouched >= 4;
    }

    /** 看向一个点。 */
    private void lookAt(double x, double y, double z) {
        double dx = x - game.x(), dy = y - (game.y() + EYE), dz = z - game.z();
        double yaw = Math.toDegrees(Math.atan2(dz, dx)) - 90, pitch = -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        look((float) (yaw < -180 ? yaw + 360 : yaw), (float) pitch);
    }

    private boolean calm() {
        return Math.abs(game.vx()) < 0.02 && Math.abs(game.vz()) < 0.02;
    }

    /** 站住，等停稳。 */
    private void settle() {
        walk(null, null, false, false);
    }

    /** 用这一格的桶：有水就是倒，空的就是舀。 */
    private void use(int slot) {
        game.hold(slot);
        game.use();
        if (bag.item(slot) == Item.WATER) bag.poured(slot);
        else bag.scooped(slot);
    }

    /** 这一格能不能走上去：脚下有路，没有东西挡着，也没有水。 */
    private boolean dry(int i) {
        if (i < 0 || i >= road.size()) return false;
        Step s = road.get(i);
        // 刚舀走的那格，要等服务器也说干了才算
        return road.lane(s) == Cell.AIR && !justDrained(s.x(), s.z());
    }

    /**
     * 往第 j 格走。stop 表示要在那一格的正中间停稳，返回 true 就是已经停稳了。
     * 只沿着外侧那一排走，走之前先看下一格能不能走。
     */
    private boolean go(int j, boolean stop) {
        Step s = road.get(here);
        if (j != here) {
            int n = j > here ? here + 1 : here - 1;
            Dir d = j > here ? road.next(here) : s.go().back();
            double off = d.along(game.x() - s.x() - 0.5, game.z() - s.z() - 0.5);
            // 下一格走不上去：先在这一格站住，再去处理那一格
            if (!dry(n) && off > -0.2 && still()) {
                unblock(n);
                return false;
            }
            if (dry(n)) blockedFor = 0;
        }
        face(s.in(), POUR);
        if (j == here) {
            Dir f = s.go();
            double v = f.along(game.vx(), game.vz());
            if (Math.abs(along) <= 0.13 && Math.abs(inward) <= 0.13 && calm()) {
                walk(null, null, false, false);
                return true;
            }
            double rest = along + v * SLIDE;
            Dir d = rest > 0.09 ? f.back() : rest < -0.09 ? f : null;
            // 只差一点点的时候才蹲着慢慢挪
            walk(d, side(), stop && Math.abs(rest) < 0.22, false);
            return false;
        }
        boolean up = j > here;
        Dir d = up ? road.next(here) : s.go().back();
        double off = d.along(game.x() - s.x() - 0.5, game.z() - s.z() - 0.5);
        double cross = d.right().along(game.x() - s.x() - 0.5, game.z() - s.z() - 0.5);
        double r = cross + d.right().along(game.vx(), game.vz()) * SLIDE;
        Dir fix = r > 0.09 ? d.right().back() : r < -0.09 ? d.right() : null;
        // 拐角：先在拐角那格站正，再换方向走。平时偏得多了也先站正
        boolean corner = d != s.go() && d != s.go().back();
        if (fix != null && (corner || Math.abs(cross) > 0.22)) {
            walk(fix, null, true, false);
            return false;
        }
        // 这个方向上能一直走到第几格
        int k = here;
        while (k != j) {
            int n = up ? k + 1 : k - 1;
            if (n < 0 || n >= road.size()) break;
            Dir e = up ? road.get(n).go() : road.get(k).go().back();
            if (e != d || !dry(n)) break;
            k = n;
        }
        double left = Math.abs(k - here) - off, v = d.along(game.vx(), game.vz());
        boolean brake = (stop || k != j || k == here) && left <= v * SLIDE + 0.02;
        if (brake) walk(null, fix, fix != null, false);
        else walk(d, fix, false, false);
        return false;
    }

    /** 往里外偏了一点，慢慢挪回中间。 */
    private Dir side() {
        Step s = road.get(here);
        double r = inward + s.in().along(game.vx(), game.vz()) * SLIDE;
        return r > 0.09 ? s.in().back() : r < -0.09 ? s.in() : null;
    }

    // ------------------------------------------------------------------ 人走的那一排上有水

    private int blockedFor, drains, drainAt = -FAR;
    private final Map<Long, Integer> drained = new HashMap<>();

    /**
     * 第 n 格走不上去。是水的话把它弄干。
     *
     * <p>水一旦流到人走的这一排，只要旁边内侧那格还是水源，它就一直不会干，
     * 所以要把湿的这几格旁边的水源先舀走，等干了，再重新倒回去。
     */
    private void unblock(int n) {
        walk(null, null, false, false);
        waitingFor = "前面那格走不了";
        if (++blockedFor > 900) {
            finish("第 " + (n - first) + " 格一直是湿的，弄不干，停下了");
            return;
        }
        Cell c = road.lane(road.get(n));
        if (c == Cell.UNKNOWN) {
            blockedFor--;
            waitingFor = "等地图加载";
            return;
        }
        if (c == Cell.SOLID || c == Cell.JUNK) {
            blockedFor--;
            if (road.stray(road.get(n))) dig(n, false);
            else finish("第 " + (n - first) + " 格有方块挡着路，停下了");
            return;
        }
        waitingFor = "把外侧那一排的水弄干";
        if (blockedFor > (now - pluggedAt < 600 ? 20 : 240) && count(Item.PICK) > 0 && count(Item.BLOCK) > 3) {
            plug(n);
            return;
        }
        // 找一格最该舀的：里侧垫了黑曜石的水点最先，然后是这一排上的水源，然后是湿的格子旁边的
        int bx = 0, bz = 0, rank = 9;
        int up = n > here ? 1 : -1;
        for (int k = 1; k < 4; k++) {
            int i = here + up * k;
            if (i < 0 || i >= road.size()) break;
            Step s = road.get(i);
            Cell l = game.at(s.x(), feet, s.z());
            if (l != Cell.SOURCE && l != Cell.FLOW) continue;
            if (l == Cell.SOURCE && rank > 1 && !justDrained(s.x(), s.z())) {
                bx = s.x();
                bz = s.z();
                rank = 1;
            }
            Cell w = road.water(s);
            if (w == Cell.SOURCE && !justDrained(s.ix(), s.iz())) {
                int q = road.solid(s.hx(), s.hz()) ? 0 : 2;
                if (q < rank) {
                    bx = s.ix();
                    bz = s.iz();
                    rank = q;
                }
            }
            // 内侧那格是流动的水：是它旁边的水源在养着，也得舀
            if (w == Cell.FLOW && rank > 3) for (int e : new int[]{i - 1, i + 1}) {
                if (e < 0 || e >= road.size() || Math.abs(e - here) > 3) continue;
                Step q = road.get(e);
                if (road.water(q) != Cell.SOURCE || justDrained(q.ix(), q.iz())) continue;
                bx = q.ix();
                bz = q.iz();
                rank = 3;
            }
        }
        if (rank == 9) {
            // 都舀过了，等它干。水一级一级退，等了一阵还湿着，就是再远一点的水源隔着几格在养着它，也舀走，由近到远
            if (now - drainAt < 45 + reply()) return;
            for (int k = 0; k < 4 && rank == 9; k++)
                for (int i : new int[]{n - k, n + k}) {
                    if (i < 0 || i >= road.size() || Math.abs(i - here) > 3) continue;
                    Step s = road.get(i);
                    if (road.water(s) != Cell.SOURCE || justDrained(s.ix(), s.iz())) continue;
                    bx = s.ix();
                    bz = s.iz();
                    rank = 4;
                    break;
                }
            if (rank == 9) return;
        }
        int slot = scoopSlot();
        if (slot < 0) {
            if (wasIdle && exchange(Item.EMPTY, Item.WATER)) return;
            // 一个空桶都没有：往旁边本来就有水的那一格倒一桶，什么都不会变，桶就空出来了
            slot = waterSlot();
            if (slot < 0) return;
            face(road.get(here).in(), POUR);
            if (aimed() && now >= nextUse) {
                use(slot);
                poured.put(here, now);
                nextUse = now + reply();
            }
            return;
        }
        if (!aimInto(bx, bz) || !aimed() || now < nextUse) return;
        if (++drains > 40) {
            finish("人走的那一排上水太多，弄不干，停下了");
            return;
        }
        use(slot);
        drained.put((long) bx << 32 ^ bz & 0xffffffffL, now);
        drainAt = now;
        nextUse = now + 3;
    }

    private int pluggedAt = -FAR, plugWait;

    /** 舀来舀去就是不干（旁边一长排都是水源在养着它）：在那一格放一块黑曜石把水挤掉，再挖掉，那一格就干了。 */
    private void plug(int n) {
        Step s = road.get(n);
        int slot = blockSlot();
        if (slot < 0 || now < plugWait) return;
        game.hold(slot);
        lookAt(s.x() + 0.5, feet + 0.1, s.z() + 0.5);
        if (!aimed() || !still() || !bag.sure(slot)) return;
        game.place(s.x(), feet, s.z(), null, way);
        bag.used(slot);
        road.mark(s);
        pluggedAt = now;
        plugWait = now + reply() + 6;
        game.log("第 " + (n - first) + " 格的水弄不干，放一块黑曜石挤掉再挖开");
    }

    /** 为了弄干路面舀走的那几格，要等附近的路面全干了才能倒回去，不然马上又湿了。 */
    private boolean soggy(int i) {
        Step s = road.get(i);
        if (!drained.containsKey((long) s.ix() << 32 ^ s.iz() & 0xffffffffL)) return false;
        for (int k = Math.max(0, i - 4); k <= Math.min(road.size() - 1, i + 4); k++) {
            Cell c = road.lane(road.get(k));
            if (c == Cell.FLOW || c == Cell.SOURCE) return true;
        }
        drained.remove((long) s.ix() << 32 ^ s.iz() & 0xffffffffL);
        return false;
    }

    private boolean justDrained(int x, int z) {
        return now - drained.getOrDefault((long) x << 32 ^ z & 0xffffffffL, -FAR) < reply() + 5;
    }

    // ================================================================== 倒水

    /** 正对内侧时低头的角度：正好看着旁边那一格的中间。 */
    private static final double POUR = Math.toDegrees(Math.atan2(EYE, 1.0));

    /** 等服务器回话要等多久，多留一点。 */
    private int reply() {
        return game.ping() + 5;
    }

    /** 这一格刚动过，服务器还没回话。 */
    private boolean pending(int i) {
        return now - poured.getOrDefault(i, -FAR) < reply();
    }

    /** 下一格要铺的。没有就返回 -1。 */
    private int need() {
        // 往回多看几十格，服务器后来不认的能补上
        for (int i = lastLap ? from : Math.max(from, here - 40); ; i++) {
            if (i >= road.size() && !road.grow()) return -1;
            Step s = road.get(i);
            if (skip.contains(i) || !road.edge(s)) continue;
            Cell c = road.water(s);
            if (c == Cell.SOURCE) {
                if (poured.containsKey(i) && !pending(i) && tries.remove(i) != null) mine.add(i);
                // 已经走过去的不管，除非就在旁边：漏到外侧不碍事，回头去弄反而要踩水
                if (i >= here - 3 && leaks(s) && !pending(i)) return i;
                continue;
            }
            if (c == Cell.UNKNOWN && i < here) continue;
            if (c == Cell.UNKNOWN) return -1;
            if (pending(i)) continue;
            if (!lastLap && soggy(i)) continue; // 最后一遍不管湿不湿，一定要把水补回去
            if (c == Cell.SOLID && count(Item.PICK) > 0 && Road.alone(game, road.floor, s.ix(), s.iz(), s.go())) return i;
            if (c == Cell.SOLID || c == Cell.JUNK) {
                if (skip.add(i)) game.log("第 " + (i - first) + " 格的内侧有东西占着，跳过");
                continue;
            }
            return i;
        }
    }

    /** 里侧垫着、外侧没垫：这格的水会往人走的那一排流，外侧也得垫上。那一排上立着东西挡着的先不管。 */
    private boolean leaks(Step s) {
        return road.solid(s.hx(), s.hz()) && road.lane(s) != Cell.SOLID
            && (!road.solid(s.ox(), s.oz()) || hanging && hangX == s.ox() && hangZ == s.oz());
    }

    private boolean anyPending() {
        for (int i : poured.keySet()) if (pending(i)) return true;
        return false;
    }

    private void run() {
        if (cfg.limit > 0 && mine.size() >= cfg.limit) {
            if (go(here, true)) finish("铺了 " + mine.size() + " 格，到你设的数了，停下");
            return;
        }
        int j = need();
        if (j < 0) {
            if (road.end() == null) { // 往前走，让前面的地图加载出来
                if (here < road.size() - 1) go(road.size() - 1, true);
                else halt("等前面的地图加载");
                return;
            }
            // 都铺上了。多等几秒，服务器要是卡过，这时候会变回来；再从头到尾看一遍
            waitingFor = "最后检查一遍";
            if (!go(here, true) || anyPending()) {
                doneAt = now;
                return;
            }
            if (now - doneAt < 80) return;
            if (!lastLap) {
                lastLap = true;
                int back = need();
                if (back >= 0) game.say("回头补漏掉的格子");
                doneAt = now;
                return;
            }
            int gaps = 0, dark = 0, taken = 0;
            for (int i = from; i < road.size(); i++) {
                Step s = road.get(i);
                if (!road.edge(s)) continue;
                Cell c = road.water(s);
                if (c == Cell.UNKNOWN) dark++;
                else if (c == Cell.SOLID || c == Cell.JUNK) taken++;
                else if (c != Cell.SOURCE) gaps++;
            }
            finish("铺完了，一共铺了 " + mine.size() + " 格（" + road.end() + "）" + (gaps > 0 ? "，还有 " + gaps + " 格没水，要看一下" : "") + (taken > 0 ? "，" + taken + " 格内侧有别的东西占着，没管" : "") + (dark > 0 ? "，有 " + dark + " 格太远看不见" : ""));
            return;
        }
        doneAt = now;
        if (road.water(road.get(j)) == Cell.SOLID) { // 内侧单独立着一块黑曜石：挖掉再倒水
            if (here != j || Math.abs(along) > 0.26 || Math.abs(inward) > 0.2) {
                go(j, true);
                return;
            }
            walk(null, null, false, false);
            if (still()) dig(j, true);
            return;
        }
        if (count(Item.WATER) == 0) {
            mode = Mode.REFILL;
            point = -1;
            refill();
            return;
        }
        if (swapping || waterSlot() < 0) {
            // 先松开走路的键，下一刻再动背包，和真人开背包一样
            swapping = true;
            walk(null, null, false, false);
            waitingFor = "换水桶";
            if (!wasIdle) return;
            if (exchange(Item.WATER, Item.EMPTY)) return;
            swapping = false;
            if (waterSlot() < 0) {
                finish("快捷栏里没有地方放水桶，空出几格再开");
                return;
            }
        }
        // 这一格的里侧本来就垫着黑曜石的话，外侧也得垫，不然水会流到人走的这一排
        Step s = road.get(j);
        if (leaks(s)) {
            if (Math.abs(j - here) > 2) go(j > here ? j - 2 : j + 2, true);
            else if (road.lane(s) == Cell.AIR) hang(s.ox(), s.oz(), s.in().back(), true);
            else go(j, true);
            return;
        }
        hanging = false;
        if (road.water(s) != Cell.SOURCE) pour(j);
    }

    private void pour(int j) {
        Step s = road.get(j);
        double dx = game.x() - s.x() - 0.5, dz = game.z() - s.z() - 0.5;
        double off = Math.abs(s.in().right().along(dx, dz)), side = Math.abs(s.in().along(dx, dz));
        if (off > 0.38 || side > 0.25) {
            go(j, false);
            return;
        }
        face(s.in(), POUR);
        if (!aimed() || now < nextUse) { // 马上就能倒了，松开按键滑一下，不用蹲
            walk(null, null, false, false);
            return;
        }
        use(waterSlot());
        poured.put(j, now);
        nextUse = now + cfg.gap;
        int times = tries.merge(j, 1, Integer::sum);
        if (times > 1) game.log("第 " + (j - first) + " 格上次没倒上，再倒，第 " + times + " 次");
        if (times > 6) {
            skip.add(j);
            game.warn("第 " + (j - first) + " 格倒了好几次都没水，跳过");
        }
        // 倒完接着走，不停
        int n = need();
        if (n >= 0 && n != here && waterSlot() >= 0) go(n, false);
        else go(here, true);
    }

    // ================================================================== 挖掉挡路的

    /** 正在挖第几格路上的，从什么时候开始挖的，挖了几刻，什么时候挖没的。 */
    private int digging = -1, digSince, digTicks, goneAt = -1;
    /** 挖的是内侧那一排上的，不是人走的这一排。 */
    private boolean digInner;
    /** 镐是从背包哪一格换到快捷栏哪一格的，挖完要换回去。 */
    private int pickFrom = -1, pickTo;

    /** 第 n 格单独立着一块黑曜石，人站在它旁边那一格：挖掉它。 */
    private void dig(int n, boolean inner) {
        Step b = road.get(n);
        int bx = inner ? b.ix() : b.x(), bz = inner ? b.iz() : b.z();
        waitingFor = "挖掉挡路的黑曜石";
        if (digging != n || digInner != inner) {
            digging = n;
            digInner = inner;
            digSince = now;
            digTicks = 0;
        }
        goneAt = -1;
        // 里侧垫着的话，挖掉以后水会流到路上来，先把外侧也垫上
        if (!inner && road.solid(b.hx(), b.hz()) && (!road.solid(b.ox(), b.oz()) || hanging && hangX == b.ox() && hangZ == b.oz())) {
            hang(b.ox(), b.oz(), b.in().back(), true);
            return;
        }
        int slot = slot(Item.PICK, 9);
        if (slot < 0) {
            int from = slot(Item.PICK, 36), to = -1;
            for (Item give : new Item[]{Item.WATER, Item.EMPTY, Item.NONE})
                if (bag.find(give, 0, 9) >= 0) to = bag.find(give, 0, 9);
            if (from < 0) {
                finish("第 " + (n - first) + " 格路上立着一块黑曜石，背包里没有镐。挖掉它再开");
                return;
            }
            if (to < 0 || !wasIdle || now < swapAt) return;
            swap(from, to);
            pickFrom = from;
            pickTo = to;
            return;
        }
        if (digTicks > 1500) {
            finish("第 " + (n - first) + " 格路上那块黑曜石挖不掉，停下了。挖掉它再开");
            return;
        }
        game.hold(slot);
        lookAt(bx + 0.5, feet + 0.5, bz + 0.5);
        if (!aimed() || !bag.sure(slot)) return;
        digTicks++;
        game.dig(bx, feet, bz);
    }

    /** 挖没了以后等一下，服务器要是不认会变回来；再把借来的镐放回去。还没弄完返回 true。 */
    private boolean dug() {
        if (digging < 0) return false;
        if (goneAt < 0) goneAt = now;
        walk(null, null, false, false);
        waitingFor = "挖掉挡路的黑曜石";
        if (now - goneAt < reply() + 4 || game.quiet() < 3) return true;
        if (pickFrom >= 0 && bag.item(pickTo) == Item.PICK) {
            if (!wasIdle || now < swapAt) return true;
            swap(pickFrom, pickTo);
        }
        pickFrom = -1;
        game.log("第 " + (digging - first) + " 格" + (digInner ? "内侧" : "路上") + "的黑曜石挖掉了，用了 " + (goneAt - digSince) + " 刻");
        digging = goneAt = -1;
        return false;
    }

    // ================================================================== 背包

    private int slot(Item what, int end) {
        // 手里正好是就不换
        if (game.hand() < end && bag.item(game.hand()) == what) return game.hand();
        return bag.find(what, 0, end);
    }

    /** 快捷栏里能倒的水桶。 */
    private int waterSlot() {
        return bag.find(Item.WATER, 0, 9);
    }

    /** 用哪个空桶舀。单个的优先，舀完就在原来那一格；一叠的要有空位放。-1 是快捷栏里没有。 */
    private int scoopSlot() {
        int stack = -1;
        for (int i = 0; i < 9; i++) if (bag.item(i) == Item.EMPTY) {
            if (bag.count(i) == 1) return i;
            stack = i;
        }
        return stack >= 0 && bag.find(Item.NONE, 0, 36) >= 0 ? stack : -1;
    }

    private int count(Item what) {
        return bag.count(what);
    }

    private int swapAt;

    private void swap(int slot, int hotbar) {
        game.swap(slot, hotbar);
        bag.swapped(slot, hotbar);
        swapAt = now + cfg.click;
    }

    /** 把背包里的 want 换到快捷栏，占用放着 give 的格子。换了一下返回 true，没得换返回 false。 */
    private boolean exchange(Item want, Item give) {
        if (now < swapAt) return true;
        int from = bag.find(want, 9, 36), to = bag.find(give, 0, 9);
        if (to < 0) to = bag.find(Item.NONE, 0, 9);
        if (from < 0 || to < 0) return false;
        swap(from, to);
        return true;
    }

    /** 快捷栏里的黑曜石。没有就从背包里换一组出来。 */
    private int blockSlot() {
        int s = slot(Item.BLOCK, 9);
        if (s >= 0) return s;
        int from = bag.find(Item.BLOCK, 9, 36);
        if (from < 0 || now < swapAt) return -1;
        for (Item give : new Item[]{Item.NONE, Item.EMPTY, Item.WATER}) {
            int to = bag.find(give, 0, 9);
            if (to < 0) continue;
            swap(from, to);
            break;
        }
        return -1;
    }

    // ================================================================== 装水

    /**
     * 这一格能不能当水点：前后各两格都在同一条边上、都要铺，它自己和最外面两格都有水。
     * 紧挨着的两格是用来舀的，舀的时候会空一会儿，busy 为真就不看它们。
     */
    private boolean good(int r, boolean busy) {
        if (r - 2 < 0 || r + 2 >= road.size() || badPoint.contains(r)) return false;
        Dir g = road.get(r).go(), in = road.get(r).in();
        for (int i = r - 2; i <= r + 2; i++) {
            Step s = road.get(i);
            if (s.go() != g || s.in() != in || !road.edge(s) || road.lane(s) == Cell.UNKNOWN) return false;
            if (Math.abs(i - r) < 2 && road.lane(s) == Cell.SOLID) return false; // 路上立着东西，挡着看不到水
            if (road.water(s) != Cell.SOURCE && !(busy && Math.abs(i - r) == 1)) return false;
        }
        Step s = road.get(r);
        Cell h = game.at(s.hx(), road.floor, s.hz()), o = game.at(s.ox(), road.floor, s.oz());
        return h != Cell.JUNK && h != Cell.UNKNOWN && o != Cell.JUNK && o != Cell.UNKNOWN;
    }

    private boolean ready(int r) {
        Step s = road.get(r);
        return road.solid(s.hx(), s.hz()) && road.solid(s.ox(), s.oz());
    }

    /** 站在哪装水：离水点一两格。万一外侧那块没垫上，水流到水点旁边，人也不在那。就近，不用多走。 */
    private int stand(int r) {
        int best = -1, d = 99;
        for (int i : new int[]{r + 2, r + 1, r - 1, r - 2}) {
            if (!dry(i) || !reachable(i)) continue;
            int q = Math.abs(i - here);
            if (q < d) {
                d = q;
                best = i;
            }
        }
        return best;
    }

    /** 从这里到第 i 格，中间没有走不过去的。 */
    private boolean reachable(int i) {
        for (int k = here; k != i; k += i > here ? 1 : -1) if (k != here && !dry(k)) return false;
        return true;
    }

    private int choose() {
        int best = -1;
        double cost = 1e9;
        for (int r = Math.max(0, here - 40); r < Math.min(road.size(), here + 12); r++) {
            if (!good(r, false)) continue;
            int st = stand(r);
            if (st < 0) continue;
            double c = Math.abs(st - here) + (ready(r) ? 0 : 5);
            // 要舀的那两格里侧要是垫着东西，水就只往另一边补，慢一倍多，能不选就不选
            for (int i : new int[]{r - 1, r + 1}) if (road.solid(road.get(i).hx(), road.get(i).hz())) c += 15;
            if (c < cost) {
                cost = c;
                best = r;
            }
        }
        return best;
    }

    private int stuckRefill;

    private void leaveRefill() {
        if (scoops > 0) game.log("装水：舀 " + scoops + " 下，白舀 " + (bag.bad - badSeen) + " 下，用了 " + (now - refillAt) + " 刻，延迟 " + game.ping() + " 刻，隔 " + Math.round(beat * 10) / 10.0 + " 刻");
        scoops = 0;
        // 刚舀过的那两格还没补回来，过一会儿再查
        for (int i : new int[]{point - 1, point + 1}) if (scooped.containsKey(i)) poured.put(i, Math.max(poured.getOrDefault(i, -FAR), scooped.get(i) + 7));
        mode = Mode.RUN;
        point = -1;
        target = -1;
    }

    private void refill() {
        if (point < 0) {
            point = choose();
            target = -1;
            dud = 0;
            if (point < 0) {
                if (count(Item.WATER) > 0) { // 先把手上的水倒了，凑出连着的五格
                    mode = Mode.RUN;
                    return;
                }
                for (int k = 1; k <= 8; k++) for (int i : new int[]{here + k, here - k})
                    if (i >= 0 && i < road.size() && road.stray(road.get(i)) && road.lane(road.get(i)) == Cell.SOLID) {
                        go(i, true); // 旁边的水被路上立着的那块挡着用不了，先挖掉它
                        return;
                    }
                if (go(here, true)) stuckRefill++;
                if (stuckRefill == 40) badPoint.clear(); // 之前不好用的也再试试
                if (stuckRefill > 120) finish("附近没有连着五格的水，没法就地装水。先站到有水的那一段旁边再开");
                return;
            }
            stuckRefill = 0;
            refillAt = now;
            scoops = 0;
            badSeen = bag.bad;
        }
        waitingFor = "装水";
        Step s = road.get(point);
        if (road.lane(s) == Cell.FLOW || road.lane(s) == Cell.SOURCE) { // 水流到人走的这一排来了，先弄干
            hanging = false;
            if (Math.abs(point - here) <= 3 && still()) unblock(point);
            else walk(null, null, false, false);
            return;
        }
        blockedFor = 0;
        int st = stand(point);
        if (st < 0 || !good(point, true)) {
            leaveRefill();
            return;
        }
        if (here != st || Math.abs(along) > 0.26 || Math.abs(inward) > 0.2) {
            go(st, true);
            return;
        }
        walk(null, null, false, false);
        if (!still()) return;

        // 外侧先垫，服务器认了再垫内侧，顺序不能反，不然水会流到人走的这一排
        if (!road.solid(s.ox(), s.oz()) || hanging && hangX == s.ox() && hangZ == s.oz()) {
            hang(s.ox(), s.oz(), s.in().back(), true);
            return;
        }
        if (!road.solid(s.hx(), s.hz()) || hanging && hangX == s.hx() && hangZ == s.hz()) {
            hang(s.hx(), s.hz(), s.in(), !wayKnown);
            if (hanging) return;
        }

        // 上一批舀的成没成
        judge();
        if (dud >= 6) {
            game.log("这个水点不回水，换一个");
            badPoint.add(point);
            leaveRefill();
            return;
        }
        int slot = scoopSlot();
        if (slot < 0) {
            if (exchange(Item.EMPTY, Item.WATER)) return;
            // 能舀的都舀了，走
            leaveRefill();
            run();
            return;
        }
        // 两边轮着舀，先看准等着，到时候了就舀
        if (target < 0) target = scooped.getOrDefault(point - 1, -FAR) <= scooped.getOrDefault(point + 1, -FAR) ? point - 1 : point + 1;
        Step t = road.get(target);
        int since = now - scooped.getOrDefault(target, -FAR);
        if (!aimInto(t.ix(), t.iz())) {
            badPoint.add(point);
            leaveRefill();
            return;
        }
        boolean there = since > 60 ? road.water(t) == Cell.SOURCE : since >= beat;
        if (!there && since > 60) { // 这边一直没回水，试另一边
            int other = 2 * point - target;
            if (now - scooped.getOrDefault(other, -FAR) > 60 && road.water(road.get(other)) != Cell.SOURCE) dud = 99;
            else target = other;
            return;
        }
        if (there && aimed() && now >= nextUse) {
            use(slot);
            scoops++;
            from = Math.min(from, target);
            scooped.put(target, now);
            nextUse = now + 2;
            target = -1;
        }
    }

    /** 这次装水舀了几下，从什么时候开始的，开始之前一共白舀过几下。 */
    private int scoops, refillAt, badSeen;
    private int goodNow, badNow;

    /** 舀出去的那几下成没成。白舀了就是舀早了，下次多等一刻；一直成就慢慢加快。 */
    private void judge() {
        int ok = bag.good - goodNow, no = bag.bad - badNow;
        goodNow = bag.good;
        badNow = bag.bad;
        if (no > 0) {
            dud += no;
            beat = Math.min(game.ping() + 10, beat + no);
        }
        if (ok > 0) {
            dud = 0;
            beat = Math.max(BEAT, beat - 0.1 * ok);
        }
    }

    private boolean still() {
        return Math.abs(game.vx()) < 0.04 && Math.abs(game.vz()) < 0.04;
    }

    // ------------------------------------------------------------------ 看准一格水

    /** 看向这一格里的水，保证视线先碰到它，不会先碰到旁边的水。看不到返回 false。 */
    private boolean aimInto(int tx, int tz) {
        double ex = game.x(), ey = game.y() + EYE, ez = game.z();
        double best = -1;
        float by = 0, bp = 0;
        for (int i = 1; i < 10; i++)
            for (int k = 1; k < 10; k++) {
                double px = tx + i / 10.0, pz = tz + k / 10.0, dx = px - ex, dz = pz - ez, dy = feet + 0.02 - ey;
                double yaw = Math.toDegrees(Math.atan2(dz, dx)) - 90, pitch = -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
                // 周围偏一点也要中，越宽越好
                double room = 0;
                for (double w : new double[]{0, 1, 2, 4})
                    if (first(ex, ey, ez, yaw - w, pitch, tx, tz) && first(ex, ey, ez, yaw + w, pitch, tx, tz)
                        && first(ex, ey, ez, yaw, pitch - w, tx, tz) && first(ex, ey, ez, yaw, pitch + w, tx, tz)) room = w + 0.1;
                    else break;
                if (room == 0) continue;
                room -= Math.abs(i - 5) * 0.01 + Math.abs(k - 5) * 0.01;
                if (room > best) {
                    best = room;
                    by = (float) (yaw < -180 ? yaw + 360 : yaw);
                    bp = (float) pitch;
                }
            }
        if (best < 0) return false;
        // 位置差一点点不用重新摆
        if (Dir.apart(aimYaw, by) < 0.6 && Math.abs(aimPitch - bp) < 0.6 && first(ex, ey, ez, aimYaw, aimPitch, tx, tz)) look(aimYaw, aimPitch);
        else look(by, bp);
        return true;
    }

    /** 这样看过去，第一个碰到的水或者方块是不是这一格。要的那一格当成有水。 */
    private boolean first(double x, double y, double z, double yaw, double pitch, int tx, int tz) {
        double ry = Math.toRadians(yaw), rp = Math.toRadians(pitch);
        double dx = -Math.sin(ry) * Math.cos(rp), dy = -Math.sin(rp), dz = Math.cos(ry) * Math.cos(rp);
        int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
        double t = 0;
        while (t < 4.4) {
            double nx = dx > 0 ? (cx + 1 - x) / dx : dx < 0 ? (cx - x) / dx : 1e9;
            double ny = dy > 0 ? (cy + 1 - y) / dy : dy < 0 ? (cy - y) / dy : 1e9;
            double nz = dz > 0 ? (cz + 1 - z) / dz : dz < 0 ? (cz - z) / dz : 1e9;
            double n = Math.min(nx, Math.min(ny, nz));
            boolean want = cx == tx && cz == tz && cy == feet;
            Cell c = want ? Cell.SOURCE : game.at(cx, cy, cz);
            if (c == Cell.SOLID || c == Cell.JUNK) return false;
            // 水面在 8/9 高的地方：离开这一格之前低于水面，就是碰到水了
            if (c == Cell.SOURCE && y + dy * Math.min(n, 4.4) - cy < 8 / 9.0) return want && y + dy * Math.min(n, 4.4) - cy < 0.8;
            t = n;
            if (n == nx) cx += dx > 0 ? 1 : -1;
            else if (n == ny) cy += dy > 0 ? 1 : -1;
            else cz += dz > 0 ? 1 : -1;
        }
        return false;
    }

    // ================================================================== 在悬空的地方垫黑曜石

    private final Map<Long, Integer> placedAt = new HashMap<>();

    /**
     * 垫一块。face 是从路边往哪个方向伸出去。
     * 放完以后客户端自己先当它成了；服务器不认的话，一会儿就会变回空的，再来一次。
     * sure 为真就要等到服务器回话，确定放上了才算完。
     */
    private void hang(int x, int z, Dir face, boolean sure) {
        if (!hanging || hangX != x || hangZ != z) {
            if (hangX != x || hangZ != z) hangTries = 0;
            hanging = true;
            hangX = x;
            hangZ = z;
            hangAt = -FAR;
        }
        waitingFor = "垫黑曜石";
        walk(null, null, false, false);
        long key = (long) x << 32 ^ z & 0xffffffffL;
        int since = now - placedAt.getOrDefault(key, -FAR);
        // 服务器还没回话：看到的只是客户端自己猜的，不能当真
        if (sure && since < 200 && game.quiet() < 3) return;
        if (road.solid(x, z)) {
            hanging = false;
            road.hang(x, z);
            if (since < 200 && !wayKnown) {
                wayKnown = true;
                game.log("垫黑曜石的办法：" + way.cn);
            }
            return;
        }
        if (since < 200) { // 刚放过，又没了：服务器没认
            placedAt.remove(key);
            hangTries++;
            blocksUsed--;
            if (hangTries % 2 == 0 || !wayKnown) {
                way = Way.values()[(way.ordinal() + 1) % Way.values().length];
                game.log("这样放服务器不认，换个办法：" + way.cn);
            }
            if (hangTries >= 10) {
                hanging = false;
                finish("黑曜石垫不上去，几种办法服务器都不认，停下了");
                return;
            }
        }
        int slot = blockSlot();
        if (slot < 0) {
            if (count(Item.BLOCK) == 0) {
                hanging = false;
                finish("黑曜石用完了，停下了");
            }
            return;
        }
        if (!still()) return;
        if (way == Way.SIDE) lookAt(x + 0.5 - face.dx * 0.5, road.floor + 0.5, z + 0.5 - face.dz * 0.5);
        else if (game.at(x - face.dx, feet, z - face.dz) == Cell.SOLID) {
            // 中间立着一块，从它旁边斜着看过去
            Step s = road.get(here);
            double px = (s.x() - x + face.dx) * 0.35, pz = (s.z() - z + face.dz) * 0.35;
            lookAt(x + 0.5 + px + face.dx * 0.1, road.floor + 0.7, z + 0.5 + pz + face.dz * 0.1);
        } else {
            // 从路边沿外面看下去，正好看着那一格的顶上。内侧远一点，看远半块才不会被路挡住
            double far = Math.abs(face.along(x + 0.5 - game.x(), z + 0.5 - game.z())) > 1.5 ? 0.15 : 0;
            lookAt(x + 0.5 + face.dx * far, road.floor + 0.7, z + 0.5 + face.dz * far);
        }
        if (!aimed() || now < nextUse || !bag.sure(slot)) return;
        game.hold(slot);
        game.place(x, road.floor, z, face, way);
        bag.used(slot);
        placedAt.put(key, now);
        blocksUsed++;
        nextUse = now + 2;
        if (!sure) {
            hanging = false;
            road.hang(x, z);
        }
    }

    public int blocksUsed() {
        return blocksUsed;
    }
}
