package dadou.banyun;

import dadou.banyun.core.Chamber;
import dadou.banyun.core.Chest;
import dadou.banyun.core.Link;
import dadou.banyun.core.Msg;
import dadou.banyun.core.Pos;
import dadou.banyun.core.Whisper;
import dadou.banyun.flow.Cfg;
import dadou.banyun.flow.Game;
import dadou.banyun.flow.Session;
import dadou.banyun.flow.Talk;
import dadou.banyun.flow.Ui;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * 整轮流程模拟：假服务器 + 两个假客户端 + 会丢消息的私信和直连。
 * 随机制造各种故障，检查这几条绝对不能破的底线：
 *   1. 自杀时身上（以服务器为准）绝不能有潜影盒
 *   2. 只拉搬运号自己的珍珠
 *   3. 潜影盒总数一盒不多一盒不少
 *   4. 一边停，另一边也停
 *   5. 不会卡死
 *   6. 自杀的那一刻，机关里必须正好有一颗自己的、已经在里面待够时间的珍珠
 */
public final class FlowTest {
    static final String SRC = "minecraft:overworld", HOME = "minecraft:overworld";

    static final class Slots {
        final Game.Kind[] k;
        final int[] n;

        Slots(int size) {
            k = new Game.Kind[size];
            n = new int[size];
            Arrays.fill(k, Game.Kind.EMPTY);
        }

        Slots copy() {
            Slots s = new Slots(k.length);
            s.set(this);
            return s;
        }

        void set(Slots o) {
            System.arraycopy(o.k, 0, k, 0, k.length);
            System.arraycopy(o.n, 0, n, 0, n.length);
        }

        void put(int i, Game.Kind kind, int c) {
            k[i] = c % GLOW == 0 ? Game.Kind.EMPTY : kind;
            n[i] = k[i] == Game.Kind.EMPTY ? 0 : c;
        }

        /** 萤石：数目加了这么多的「其他」。 */
        static final int GLOW = 1000;

        boolean glow(int i) {
            return n[i] >= GLOW;
        }

        int boxes() {
            int c = 0;
            for (Game.Kind x : k) if (x == Game.Kind.BOX) c++;
            return c;
        }

        int free() {
            int c = 0;
            for (Game.Kind x : k) if (x == Game.Kind.EMPTY) c++;
            return c;
        }
    }

    /** 故障设置。 */
    static final class Fault {
        double dmDrop, clickReject, ghost, openFail, throwFail, killDrop, cut, crash, fiddle, lid;
        boolean localUp = true, vanish, homeEnder = true, srcEnder = true, smallHome, junk, gear, autoRespawn, badChest, lag, far, noPearls;
        /** 背包 36 格全是杂物；目标箱子也全满。 */
        boolean stuffed, brim;
        /** 不复查拿空的箱子。 */
        boolean trust;
        /** 有个箱子在这么多刻以前打不开，后来又好了；自己基地有几个箱子打不开；自己基地的箱子在这么多刻以前全打不开。 */
        int badFor, homeBad, homeBadFor;
        /** 每一刻捡到地上东西的机会。 */
        double litter;
        /** 珍珠号选了几个放货的箱子，-1 是比要搬的多选一个；每一刻改选的机会。 */
        int picks;
        double repick;

        // ---- 目标基地的突发情况。机会都是每一刻的
        /** 有陌生人走近；来的人里有几成会动手；动手的人里有几成是一下就打死的。 */
        double visit, hostile, deadly;
        /** 被怪盯上，一下一下地打；苦力怕点着了；一下就被炸死。 */
        double mob, creeper, burst;
        /** 前面这么多刻里，床边有岩浆，一起来就烧。 */
        int trapFor;
        /** 床被拆掉；旁边有几张备用床；用的是重生锚，一开始有几格电，旁边盒子里有几块萤石。 */
        double bedBreak;
        int spare, charge, glow;
        boolean anchor;
        /** 被方块围住；一个箱子被炸，盒子掉一地。 */
        double cage, blast;
        /** 只用本机直连；整个游戏崩掉，过一阵才重开。 */
        boolean direct;
        double dead;
        /** 床没了也没人来弄。 */
        boolean alone;
        /** 珍珠盒里一共就没几颗。 */
        boolean fewPearls;
        /** 自己基地的箱子有一半早就是满的，剩下的也不多。 */
        boolean tight;
        /** 「应急」那一页的设置随便改过。 */
        boolean odd;
    }

    /** 掉在地上的一个潜影盒。 */
    record Item(int id, Pos at, long born) {
    }

    /** 目标基地来的一个人。 */
    static final class Foe {
        final String name;
        final boolean hostile;
        /** 一下打多少：空手 1，铁剑 6，附魔下界合金剑 11，水晶一下就没。 */
        int damage;
        final long since, until;
        final double x, z;
        long next;

        Foe(String name, boolean hostile, long since, long until, double x, double z) {
            this.name = name;
            this.hostile = hostile;
            this.since = since;
            this.until = until;
            this.x = x;
            this.z = z;
        }
    }

    /** 一张床，或者一个重生锚。 */
    static final class Rest {
        final Pos at;
        /** 重生锚几格电，床是 -1。 */
        int charge = -1;
        /** 被拆了。 */
        boolean gone;

        Rest(Pos at) {
            this.at = at;
        }
    }

    static final class Server {
        final Random r;
        final Fault f;
        long now;
        final Map<Pos, Slots> boxes = new HashMap<>();
        final List<Chest> src = new ArrayList<>(), home = new ArrayList<>();
        final List<Pos> shulkers = new ArrayList<>();
        final Pos srcEnder = new Pos(100_010, 64, 5), homeEnder = new Pos(-50_005, 70, 2003);
        final Slots ender = new Slots(27);
        final Chamber chamber = new Chamber();
        /** 每颗珍珠：主人/编号 */
        final List<String> pearls = new ArrayList<>();
        final java.util.Set<String> known = new java.util.HashSet<>();
        /** 每颗珍珠是什么时候掉进水柱的。 */
        final Map<String, Long> born = new HashMap<>();
        int pearlId;
        boolean doorOpen = true;
        /** 和真实基地一样：一开始盖子是盖着的。 */
        boolean lidOpen;
        Client mover, bot;
        /** 自杀的那一刻严格检查珍珠。有人老去动盖子、珍珠本来就会消失的那几项除外。 */
        boolean strictDeath = true;
        int total;
        int pulls, deaths;
        final List<Deque<Runnable>> later = new ArrayList<>();
        final List<String> log = new ArrayList<>();
        Chest dead;
        /** 一个包从电脑到服务器要几刻。1 到 8 刻，来回就是 0.15 到 0.85 秒。 */
        final int way;

        // ---- 突发情况
        final List<Item> ground = new ArrayList<>();
        final List<Rest> beds = new ArrayList<>();
        /** 搬运号的复活点。null 就是出生点。 */
        Rest spawn;
        final Pos glowBox = new Pos(100_006, 64, 1);
        Foe foe;
        int itemId, mobHits, mobDamage;
        long mobNext, swell = -1;
        /** 在地上放到消失的、被别人拿走的盒子；人死着的时候拉掉的珍珠；复活到别处的次数；意外死了几次，其中死在家里几次；半路回家几次。 */
        int lost, stolen, wasted, strays, slain, slainHome, visits;
        /** 被人打了、人又走得了的时候，最久待了多少刻才走。 */
        int linger, longest;
        long beaten = -1;

        Server(Random r, Fault f, int chests) {
            this.r = r;
            this.f = f;
            way = 1 + r.nextInt(8);
            for (int i = 0; i < 400; i++) later.add(new ArrayDeque<>());
            for (int i = 0; i < chests; i++) {
                Pos a = new Pos(100_000 + i * 3, 64 + i % 3, i % 5 * 2);
                Chest c = Chest.of(a, a.add(1, 0, 0));
                src.add(c);
                Slots s = new Slots(54);
                for (int j = 0; j < 54; j++) {
                    double q = f.brim ? 0 : r.nextDouble();
                    if (q < 0.8) s.put(j, Game.Kind.BOX, 1);
                    else if (q < 0.85) s.put(j, Game.Kind.OTHER, 1 + r.nextInt(64));
                }
                total += s.boxes();
                boxes.put(c.a(), s);
            }
            if (f.badChest || f.badFor > 0) dead = src.get(r.nextInt(src.size()));
            int n = f.smallHome ? 1 : chests + 3 + f.homeBad * 2;
            for (int i = 0; i < n; i++) {
                // 有的基地箱子离珍珠点很远，在那边卸货时看不见珍珠
                Pos a = new Pos(-50_000 + i * 3, 70, (f.far ? 2040 : 2006) + i % 2 * 12);
                Chest c = Chest.of(a, a.add(1, 0, 0));
                home.add(c);
                Slots s = new Slots(54);
                double q = f.tight && r.nextBoolean() ? 1 : 0.3;
                for (int j = 0; j < 54; j++) if (r.nextDouble() < q) s.put(j, Game.Kind.OTHER, 5);
                boxes.put(c.a(), s);
            }
            for (int i = 0; i < 3; i++) {
                Pos p = new Pos(-50_003 + i, 70, 1998);
                shulkers.add(p);
                Slots s = new Slots(27);
                if (i == 0) s.put(3, Game.Kind.OTHER, 1);
                if (i == 1 && !f.noPearls) s.put(4, Game.Kind.PEARL, 16);
                if (i >= 1 && !f.noPearls && !f.fewPearls) for (int j = 8; j < 27; j++) s.put(j, Game.Kind.PEARL, 1 + r.nextInt(16));
                if (f.fewPearls) for (int j = 0; j < 27; j++) if (s.k[j] == Game.Kind.PEARL) s.put(j, Game.Kind.PEARL, 1 + r.nextInt(8));
                boxes.put(p, s);
            }
            chamber.dim = HOME;
            chamber.door = new Pos(-50_000, 70, 2000);
            chamber.sign = new Pos(-50_000, 72, 1999);
            chamber.lids.add(new Pos(-50_000, 71, 2000));
            chamber.lidsShut = true;
            chamber.botStand = new Pos(-49_998, 71, 2003);
            chamber.signText.add("mover");
            pearls.add(mine());
            known.addAll(pearls); // 你选点时确认过
            for (int i = 0; i <= f.spare; i++) {
                Rest b = new Rest(new Pos(100_004 + i * 4, 64, 3));
                if (f.anchor) b.charge = i == 0 ? f.charge : 4;
                beds.add(b);
            }
            spawn = beds.get(0);
            if (f.anchor) {
                Slots s = new Slots(27);
                if (f.glow > 0) s.put(5, Game.Kind.OTHER, Slots.GLOW + f.glow);
                boxes.put(glowBox, s);
            }
        }

        static boolean away(Client c) {
            return c.x > 50_000;
        }

        /** 第一张床旁边有岩浆，人正站在里面。 */
        boolean trapped() {
            return now < f.trapFor && beds.get(0).at.dist(mover.x, mover.y, mover.z) < 1.5;
        }

        /** 目标基地里发生的事。 */
        void world() {
            ground.removeIf(i -> {
                if (now - i.born < 6000) return false;
                lost++;
                return true;
            });
            boolean here = mover.online && mover.up && away(mover);
            if (foe != null && now > foe.until) foe = null;
            if (foe == null && here && r.nextDouble() < f.visit) {
                foe = new Foe("Stranger" + ++visits, r.nextDouble() < f.hostile, now, now + 200 + r.nextInt(5000), 100_000 + r.nextInt(30), r.nextInt(30) - 15);
                foe.next = now + 5 + r.nextInt(100);
                foe.damage = r.nextDouble() < f.deadly ? 40 : new int[]{1, 2, 4, 6, 9, 11}[r.nextInt(6)];
            }
            if (foe != null) {
                if (r.nextDouble() < 0.02) for (Item i : ground) if (i.at.x() > 50_000) {
                    ground.remove(i);
                    stolen++;
                    break;
                }
                if (foe.hostile && here && mover.alive && now >= foe.next) {
                    foe.next = now + 12;
                    mover.hit(foe.damage, foe.name, "被 " + foe.name + " 打了");
                    if (beaten < 0) beaten = now;
                }
            }
            // 被人打了、人也走得了，却一直不走：数着
            if (!here || !mover.alive) beaten = -1;
            boolean stay = beaten >= 0 && mover.hp > 16 && mover.cfg.blood > 0 && mover.session.running() && bot.session.running() && pearls.size() == 1 && bot.online;
            linger = stay ? linger + 1 : 0;
            longest = Math.max(longest, linger);
            if (!here || !mover.alive) {
                mobHits = 0;
                swell = -1;
            } else {
                if (mobHits == 0 && r.nextDouble() < f.mob) {
                    mobHits = 1 + r.nextInt(8);
                    mobDamage = 2 + r.nextInt(4);
                    mobNext = now;
                }
                if (mobHits > 0 && now >= mobNext) {
                    mobHits--;
                    mobNext = now + 20 + r.nextInt(12);
                    mover.hit(mobDamage, "", "被骷髅射中了");
                }
                if (swell < 0 && r.nextDouble() < f.creeper) swell = now;
                if (swell >= 0 && now - swell > 30) {
                    swell = -1;
                    mover.hit(6 + r.nextInt(30), "", "被苦力怕炸了");
                }
                if (r.nextDouble() < f.burst) mover.hit(60, foe != null ? foe.name : "", "被末地水晶炸了");
                if (trapped() && now % 10 == 0) mover.hit(4, "", "掉进岩浆了");
                if (r.nextDouble() < f.bedBreak) {
                    List<Rest> l = beds.stream().filter(b -> !b.gone).toList();
                    if (!l.isEmpty()) (spawn != null && !spawn.gone && r.nextBoolean() ? spawn : l.get(r.nextInt(l.size()))).gone = true;
                }
                if (r.nextDouble() < f.cage) mover.caged = true;
            }
            if (here && r.nextDouble() < f.blast) {
                Chest c = src.get(r.nextInt(src.size()));
                Slots b = boxes.remove(c.a());
                if (b != null) {
                    if (mover.openBox == b) mover.shut();
                    for (int n = b.boxes(); n > 0; n--) drop(c.a());
                }
            }
        }

        void drop(Pos at) {
            ground.add(new Item(++itemId, at.add(r.nextInt(3) - 1, 0, r.nextInt(3) - 1), now));
        }

        String mine() {
            return "mover/" + ++pearlId;
        }

        /** 每个箱子最后一次可以放货是什么时候。 */
        final Map<Chest, Long> until = new HashMap<>();

        /** 你在珍珠号上改选放货的箱子。空的就是让它自己找。 */
        void pick(List<Chest> l) {
            for (Chest c : home) if (chamber.outputs.isEmpty() || chamber.outputs.contains(c)) until.put(c, now);
            chamber.outputs = new ArrayList<>(l);
        }

        /** 随便挑几个。 */
        List<Chest> some(int n) {
            List<Chest> l = new ArrayList<>(home);
            java.util.Collections.shuffle(l, r);
            return l.subList(0, Math.min(n, l.size()));
        }

        /** 一盒放进了自己基地的箱子。珍珠号选过的话，必须是选中的那些；刚改掉的不算，那时候箱子正开着。 */
        void landed(Slots b) {
            if (chamber.outputs.isEmpty()) return;
            for (Chest c : home)
                if (boxes.get(c.a()) == b && !chamber.outputs.contains(c) && now - until.getOrDefault(c, -99999L) > 400) throw new AssertionError("放进了没选的箱子 " + c);
        }

        /** 自己基地打不开的箱子。 */
        boolean shut(Pos at) {
            for (int i = 0; i < home.size(); i++) if (home.get(i).has(at)) return i < f.homeBad || now < f.homeBadFor;
            return false;
        }

        void after(int t, Runnable x) {
            later.get((int) ((now + Math.max(1, t)) % 400)).add(x);
        }

        void tick() {
            now++;
            Deque<Runnable> d = later.get((int) (now % 400));
            for (int n = d.size(); n > 0; n--) d.poll().run();
        }

        int all() {
            int c = ender.boxes() + mover.inv.boxes() + bot.inv.boxes() + ground.size() + lost + stolen;
            for (Slots s : boxes.values()) c += s.boxes();
            return c;
        }

        void trigger() {
            for (String who : List.copyOf(seen())) {
                if (!who.startsWith("mover/")) throw new AssertionError("拉错珍珠了：" + who);
                pulls++;
                pearls.remove(who);
                if (mover.alive) {
                    mover.move(-50_000 + 0.5, 69.5, 2000.5, HOME, true);
                    mover.safeUntil = 0;
                    mover.hit(5, "", "被珍珠砸了一下");
                } else wasted++;
            }
        }

        /** 现在世界里有的珍珠：主人不在线的话，珍珠跟着他的存档走，他回来才又出现。 */
        List<String> seen() {
            return mover.online ? pearls : pearls.stream().filter(p -> !p.startsWith("mover/")).toList();
        }

        void whisper(Client from, String to, String text) {
            Client t = to.equals(mover.name) ? mover : to.equals(bot.name) ? bot : null;
            boolean fast = now - from.lastChat < 30;
            from.lastChat = now;
            if (fast || r.nextDouble() < f.dmDrop || t == null || !t.online) return;
            if (text.length() > 200) throw new AssertionError("私信太长：" + text);
            String said = text.replaceAll("^DD1 \\S+| [~#][0-9a-z]+", ""); // 编号和校验码不算，它们本来就是一串数字字母
            if (said.matches(".*(100[0-9]{3}|50[0-9]{3}|200[0-9]).*")) throw new AssertionError("私信里疑似带了坐标：" + text);
            after(3 + r.nextInt(5), () -> from.chat("to " + to + ": " + text));
            after(3 + r.nextInt(20), () -> t.chat(from.name + " whispers: " + text));
        }
    }

    static final class Client implements Game, Ui {
        final Server s;
        final String name;
        Session session;
        Link link;
        final Cfg cfg = new Cfg();
        final Slots inv = new Slots(36), view = new Slots(36);
        boolean alive = true, online = true;
        double x, y, z;
        String dim = SRC;
        boolean inWater;
        long busyUntil, lastChat = -999, stillAt;
        /** 上一次挥手是什么时候；停着等人已经多久了。 */
        long waved, parked;
        int gear;
        final Deque<String> pipeIn = new ArrayDeque<>();
        Client other;
        final Map<String, Integer> alarms = new LinkedHashMap<>();
        /** 游戏开着没有。再过几刻按一下 F8。 */
        boolean up = true;
        int press;
        /** 血：服务器那边真的、这边看到的；这边知不知道自己死了；刚复活到什么时候为止不会受伤；死过几次。 */
        double hp = 20, hpSeen = 20;
        boolean aliveSeen = true, caged;
        long safeUntil;
        int life;
        Hurt hurt;
        /** 发到手机上的，一条一行。 */
        final List<String> phone = new ArrayList<>();
        Slots openBox, openView;
        int openEpoch, clicks;
        /** 有没有别的功能会让它一自杀就掉线。 */
        String risk;
        final Random r;
        /** 鼠标上拿着的：客户端以为的、服务器那边真的。 */
        final Slots hand = new Slots(1), held = new Slots(1);

        Client(Server s, String name, Session.Role role, Random r) {
            this.s = s;
            this.name = name;
            this.r = r;
            if (r.nextInt(4) > 0) cfg.lag = s.way * 2 + 1; // 有时候拿不到延迟
            boot(role);
        }

        /** 开游戏。 */
        void boot(Session.Role role) {
            link = new Link(new Link.Local() {
                @Override
                public boolean up() {
                    return localUp();
                }

                @Override
                public void send(String line) {
                    if (!localUp()) return;
                    s.after(1, () -> {
                        if (localUp()) other.pipeIn.add(line);
                    });
                }
            }, (to, text) -> s.whisper(this, to, text), new Link.Sink() {
                @Override
                public void got(Msg m) {
                    session.got(m);
                }

                @Override
                public void lost(Msg m) {
                }
            }, new Random(r.nextLong()));
            session = new Session(this, new Talk() {
                @Override
                public String send(String kind, Object... args) {
                    return link.send(s.now * 50, kind, args);
                }

                @Override
                public void forget() {
                    link.forget();
                }

                @Override
                public void renew() {
                    link.renew();
                }

                @Override
                public Link.Fate fate(String id) {
                    return link.fate(id);
                }

                @Override
                public boolean near() {
                    return !s.f.direct || localUp();
                }
            }, this, cfg, new Session.Hooks() {
                @Override
                public void homeChests(List<Chest> list) {
                }

                @Override
                public void bed(Pos at) {
                    bedSaved = at;
                }

                @Override
                public void changed() {
                }
            }, new Random(r.nextLong()));
            session.role(role);
            session.chamber(s.chamber);
            if (s.f.direct) link.mode = Link.Mode.LOCAL_ONLY;
        }

        /** 存在文件里的：在哪张床上复活。 */
        Pos bedSaved;

        /** 游戏崩了：没来得及说一声，人马上就从服务器上掉了。 */
        void crash() {
            shut();
            up = false;
            online = false;
        }

        /** 重开游戏，进服。选好的箱子、床、搬到哪了，都是从文件里读回来的。 */
        void reboot() {
            Session old = session;
            up = true;
            online = true;
            pipeIn.clear();
            boot(old.role());
            session.mover.sourceDim = old.mover.sourceDim;
            session.mover.sources.addAll(old.mover.sources);
            session.mover.setHomeChests(old.mover.homeChests());
            session.mover.bed = bedSaved;
            if (old.state() != Session.State.IDLE) session.restore(old.mover.moved(), old.mover.trips());
            busyUntil = s.now + 20;
        }

        boolean localUp() {
            return s.f.localUp && !cutNow() && up && other.up;
        }

        boolean cutNow() {
            return s.f.cut > 0 && (s.now / 700) % 10 < s.f.cut * 10;
        }

        void chat(String line) {
            if (!online) return;
            Whisper w = Whisper.parse(line);
            if (w == null) return;
            if (w.outgoing()) link.dm().echo(w.text());
            else if (w.name().equals(other.name)) {
                if (link.fromDm(s.now * 50, w.text())) return;
                Whisper.Order o = Whisper.order(w.text());
                if (o != null) session.order(o);
            }
        }

        void tick() {
            if (!up) return;
            String l;
            while ((l = pipeIn.poll()) != null) link.fromLocal(l);
            link.tick(s.now * 50, other.name, online);
            if (online) session.tick();
        }

        void move(double nx, double ny, double nz, String d, boolean water) {
            x = nx;
            y = ny;
            z = nz;
            dim = d;
            inWater = water;
            busyUntil = s.now + 5 + r.nextInt(20);
            caged = false;
            if (openBox != null) shut();
        }

        /** 挨了一下。 */
        void hit(double damage, String by, String what) {
            if (!alive || s.now < safeUntil) return;
            hp -= damage;
            Hurt h = new Hurt(by, what);
            double left = hp;
            int l = life;
            s.after(s.way, () -> {
                if (l != life) return;
                hurt = h;
                hpSeen = Math.max(0, left);
            });
            if (hp > 0) return;
            // 死了：身上、鼠标上的盒子全掉在脚边，别的东西不管了
            s.slain++;
            if (!Server.away(this)) s.slainHome++;
            Pos at = new Pos((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
            for (int n = inv.boxes() + held.boxes(); n > 0; n--) s.drop(at);
            fall();
        }

        /** 倒下：东西清空，过一会儿这边才看到死亡画面。 */
        void fall() {
            alive = false;
            hp = 0;
            for (int i = 0; i < 36; i++) inv.put(i, Kind.EMPTY, 0);
            held.put(0, Kind.EMPTY, 0);
            life++;
            int l = life;
            openEpoch++; // 服务器把容器关了，路上的点击都不算
            openBox = null;
            openView = null;
            gear = 0;
            s.after(s.way, () -> {
                if (l != life || alive) return;
                aliveSeen = false;
                hpSeen = 0;
                view.set(inv);
                hand.set(held);
            });
        }

        void shut() {
            if (openBox == null) return;
            hand.put(0, Kind.EMPTY, 0);
            openBox = null;
            openView = null;
            openEpoch++;
            // 关容器的包也要过一会儿才到。到了以后，服务器把手上的东西放回背包
            int l = life;
            s.after(s.way, () -> {
                if (l != life || held.k[0] == Kind.EMPTY) return;
                for (int i = 0; i < 36; i++) if (inv.k[i] == Kind.EMPTY) {
                    inv.put(i, held.k[0], held.n[0]);
                    break;
                }
                held.put(0, Kind.EMPTY, 0);
                s.after(s.way + 1, () -> {
                    if (openBox == null) view.set(inv);
                });
            });
        }

        void die() {
            if (!alive) return;
            shut();
            int lost = inv.boxes();
            if (lost > 0) throw new AssertionError("自杀时身上还有 " + lost + " 盒！");
            if (s.strictDeath) {
                if (s.pearls.size() != 1 || !s.pearls.get(0).startsWith("mover/")) throw new AssertionError("自杀时机关里的珍珠不对：" + s.pearls);
                long age = s.now - s.born.getOrDefault(s.pearls.get(0), -1000L);
                if (age < cfg.watch) throw new AssertionError("新珍珠才待了 " + age + " 刻就自杀了");
                if (!s.doorOpen) throw new AssertionError("自杀时活板门没在待命");
            }
            s.deaths++;
            fall();
            if (s.f.vanish) s.pearls.clear();
            if (s.f.autoRespawn) s.after(1, this::doRespawn);
        }

        void doRespawn() {
            if (alive) return;
            life++;
            alive = true;
            aliveSeen = true;
            hp = 20;
            hpSeen = 20;
            hurt = null;
            view.set(inv);
            hand.set(held);
            Rest b = s.spawn;
            if (b != null && !b.gone && b.charge != 0) {
                if (b.charge > 0) b.charge--;
                move(b.at.x() + 0.5, b.at.y(), b.at.z() + 0.5, SRC, false);
            } else {
                s.spawn = null;
                s.strays++;
                move(12, 70, 12, SRC, false);
            }
            safeUntil = s.now + 3 + r.nextInt(57); // 客户端说自己加载好了以前不会受伤，最多三秒
        }

        // ---------------------------------------------------------------- Ui

        @Override
        public void info(String t) {
            s.log.add(s.now + " [" + name + "] " + t);
        }

        @Override
        public void warn(String t) {
            s.log.add(s.now + " [" + name + "] ! " + t);
        }

        @Override
        public void alarm(String t) {
            s.log.add(s.now + " [" + name + "] !! " + t);
            alarms.merge(t.replaceAll("[-\\d]+", "#"), 1, Integer::sum);
        }

        @Override
        public void phone(String title, String t) {
            s.log.add(s.now + " [" + name + "] 手机：" + title + " | " + t);
            phone.add(title + " | " + t);
        }

        // ---------------------------------------------------------------- Game

        @Override
        public boolean ready() {
            return online && s.now >= busyUntil;
        }

        @Override
        public boolean alive() {
            return aliveSeen;
        }

        @Override
        public boolean lagging() {
            return s.f.lag && s.now / 200 % 9 == 0;
        }

        @Override
        public boolean still() {
            return true;
        }

        @Override
        public String risk() {
            return risk;
        }

        @Override
        public String dim() {
            return dim;
        }

        @Override
        public double x() {
            return x;
        }

        @Override
        public double y() {
            return y;
        }

        @Override
        public double z() {
            return z;
        }

        @Override
        public Bag bag() {
            int b = 0, e = 0, o = 0, p = 0;
            for (Kind q : view.k) {
                if (q == Kind.BOX) b++;
                else if (q == Kind.EMPTY) e++;
                else if (q == Kind.PEARL) p++;
                else o++;
            }
            return new Bag(b, e, o, p, gear, hand.k[0] == Kind.EMPTY);
        }

        @Override
        public void command(String text) {
            if (!text.startsWith("kill")) throw new AssertionError(text);
            if (r.nextDouble() < s.f.killDrop) return;
            s.after(s.way + 1 + r.nextInt(15), this::die); // 比前面点的那些晚到
        }

        @Override
        public void respawn() {
            s.after(3, this::doRespawn);
        }

        /** 路过时捡到了地上的一样东西。 */
        void pick() {
            for (int i = 0; i < 36; i++) if (view.k[i] == Kind.EMPTY && inv.k[i] == Kind.EMPTY) {
                inv.put(i, Kind.OTHER, 1);
                view.put(i, Kind.OTHER, 1);
                return;
            }
        }

        @Override
        public boolean takeOffOne() {
            if (!alive) return true;
            for (int i = 0; i < 36; i++) if (view.k[i] == Kind.EMPTY && inv.k[i] == Kind.EMPTY) {
                gear--;
                inv.put(i, Kind.OTHER, 1);
                view.put(i, Kind.OTHER, 1);
                return true;
            }
            return false;
        }

        @Override
        public void idle() {
            waved = s.now;
        }

        @Override
        public void halt() {
            shut();
        }

        abstract class Step implements Job {
            State st = State.RUNNING;
            String why = "";
            int left;

            @Override
            public State poll() {
                if (st == State.RUNNING && --left <= 0) done();
                return st;
            }

            abstract void done();

            void fail(String w) {
                st = State.FAILED;
                why = w;
            }

            @Override
            public String why() {
                return why;
            }

            @Override
            public void cancel() {
                if (st == State.RUNNING) st = State.FAILED;
            }
        }

        final class OpenStep extends Step implements Open {
            final Pos at;
            final Slots target;
            View box;

            OpenStep(Pos at, Slots target) {
                this.at = at;
                this.target = target;
                left = (int) (at.dist(x, y, z) / 0.2) + 8 + r.nextInt(10);
            }

            @Override
            void done() {
                if (caged && Server.away(Client.this)) {
                    fail("走不过去");
                    return;
                }
                if (!alive) {
                    fail("打不开");
                    return;
                }
                if (target == null || r.nextDouble() < s.f.openFail || s.dead != null && s.dead.has(at) && (s.f.badChest || s.now < s.f.badFor) || s.shut(at)) {
                    fail("打不开");
                    return;
                }
                x = at.x() + 0.5;
                y = at.y();
                z = at.z() + 2.5;
                shut();
                openBox = target;
                openView = target.copy();
                view.set(inv); // 打开容器时服务器会整页同步
                box = new View(openEpoch);
                st = State.OK;
            }

            @Override
            public Box box() {
                return box;
            }

            @Override
            public void cancel() {
                super.cancel();
                if (box != null && box.open()) shut();
            }
        }

        final class View implements Box {
            final int epoch;

            View(int epoch) {
                this.epoch = epoch;
            }

            @Override
            public boolean open() {
                return openBox != null && openEpoch == epoch;
            }

            @Override
            public int size() {
                return openView.k.length;
            }

            int inv(int slot) {
                return bag(slot - size());
            }

            static int bag(int i) {
                return i < 27 ? i + 9 : i - 27;
            }

            @Override
            public Kind at(int slot) {
                return slot < size() ? openView.k[slot] : view.k[inv(slot)];
            }

            @Override
            public int count(int slot) {
                return (slot < size() ? openView.n[slot] : view.n[inv(slot)]) % Slots.GLOW;
            }

            @Override
            public boolean glow(int slot) {
                return slot < size() ? openView.glow(slot) : view.glow(inv(slot));
            }

            /**
             * 发一下点击：客户端先猜结果，过 way 刻服务器才处理到，处理完把那一刻整箱的样子发回来，盖掉客户端猜的。
             * 后面几下服务器还没处理到，所以刚搬走的会先变回原样，过一会儿又搬走。
             */
            void send(Runnable guess, Runnable real, boolean tell) {
                Slots b = openBox;
                int l = life;
                guess.run();
                s.after(s.way, () -> {
                    if (l != life || !s.boxes.containsValue(b) && b != s.ender) return; // 人死了，或者箱子没了：点了不算
                    real.run();
                    if (!tell) return;
                    Slots x = b.copy(), y = inv.copy(), z = held.copy();
                    s.after(s.way + 1, () -> {
                        if (!open()) return; // 已经关了，这个回话不认
                        openView.set(x);
                        view.set(y);
                        hand.set(z);
                    });
                });
            }

            static void shift(Slots box, Slots bag, int slot) {
                boolean fromBox = slot < box.k.length;
                Slots a = fromBox ? box : bag, b = fromBox ? bag : box;
                int i = fromBox ? slot : bag(slot - box.k.length);
                if (a.k[i] == Kind.EMPTY) return;
                for (int j = 0; j < b.k.length; j++) {
                    int q = fromBox ? b.k.length - 1 - j : j;
                    if (b.k[q] == Kind.EMPTY) {
                        b.put(q, a.k[i], a.n[i]);
                        a.put(i, Kind.EMPTY, 0);
                        return;
                    }
                }
            }

            static void left(Slots box, Slots bag, Slots hand, int slot) {
                boolean inBox = slot < box.k.length;
                Slots a = inBox ? box : bag;
                int i = inBox ? slot : bag(slot - box.k.length);
                if (hand.k[0] == Kind.EMPTY) {
                    hand.put(0, a.k[i], a.n[i]);
                    a.put(i, Kind.EMPTY, 0);
                } else if (a.k[i] == Kind.EMPTY || a.k[i] == hand.k[0] && a.glow(i) == hand.glow(0)) {
                    a.put(i, hand.k[0], a.n[i] % Slots.GLOW + hand.n[0]);
                    hand.put(0, Kind.EMPTY, 0);
                }
            }

            static void right(Slots bag, Slots hand, int i) {
                if (hand.n[0] == 0 || bag.k[i] != Kind.EMPTY && (bag.k[i] != hand.k[0] || bag.glow(i) != hand.glow(0))) return;
                bag.put(i, hand.k[0], (hand.glow(0) ? Slots.GLOW : 0) + bag.n[i] % Slots.GLOW + 1);
                hand.put(0, hand.k[0], hand.n[0] - 1);
            }

            @Override
            public void shift(int slot) {
                Slots b = openBox;
                boolean no = r.nextDouble() < s.f.clickReject, ghost = no && r.nextDouble() < s.f.ghost;
                clicks++;
                send(() -> shift(openView, view, slot), () -> {
                    if (no) return;
                    if (slot >= b.k.length && inv.k[bag(slot - b.k.length)] == Kind.BOX) s.landed(b);
                    shift(b, inv, slot);
                }, !ghost);
            }

            @Override
            public void left(int slot) {
                Slots b = openBox;
                send(() -> left(openView, view, hand, slot), () -> left(b, inv, held, slot), true);
            }

            @Override
            public void right(int slot) {
                int i = inv(slot);
                send(() -> right(view, hand, i), () -> right(inv, held, i), true);
            }

            @Override
            public boolean handEmpty() {
                return hand.k[0] == Kind.EMPTY;
            }

            @Override
            public void close() {
                if (open()) shut();
            }
        }

        @Override
        public Open open(Chest c) {
            return new OpenStep(c.a(), s.boxes.get(c.a()));
        }

        @Override
        public Open open(Pos p) {
            return new OpenStep(p, p.equals(s.srcEnder) || p.equals(s.homeEnder) ? s.ender : s.boxes.get(p));
        }

        @Override
        public Job setLids(Chamber c, boolean open) {
            Step j = new Step() {
                @Override
                void done() {
                    if (!open && (s.mover.inWater || s.bot.inWater)) throw new AssertionError("有人在水柱里就把盖子盖上了");
                    s.lidOpen = open;
                    st = State.OK;
                }
            };
            j.left = 5 + r.nextInt(8);
            return j;
        }

        @Override
        public Job setDoor(Chamber c, boolean open) {
            if (!c.door.equals(s.chamber.door)) throw new AssertionError("点了别的活板门");
            Step j = new Step() {
                @Override
                void done() {
                    if (!s.lidOpen) {
                        fail("盖子挡着，点不到");
                        return;
                    }
                    boolean was = s.doorOpen;
                    s.doorOpen = open;
                    if (was && !open) s.after(2, s::trigger);
                    st = State.OK;
                }

                @Override
                public boolean late() {
                    return left <= 5; // 点出去、服务器收到，要几刻
                }

                @Override
                public void cancel() {
                    if (st == State.RUNNING && late()) s.after(Math.max(1, left), this::done); // 已经点出去了，收不回来
                    super.cancel();
                }
            };
            j.left = 5 + r.nextInt(8);
            return j;
        }

        @Override
        public Job goTo(Pos cell) {
            Step j = new Step() {
                @Override
                void done() {
                    x = cell.x() + 0.5;
                    y = cell.y();
                    z = cell.z() + 0.5;
                    st = State.OK;
                }
            };
            j.left = 20 + r.nextInt(40);
            return j;
        }

        void beside() {
            x = -49_998.5;
            y = 71;
            z = 2000.5;
        }

        @Override
        public Job approach(Chamber c, double range) {
            Step j = new Step() {
                @Override
                void done() {
                    beside();
                    st = State.OK;
                }
            };
            j.left = (int) (c.door.dist(x, y, z) / 0.2) + 10;
            return j;
        }

        @Override
        public Job leaveChamber(Chamber c) {
            Step j = new Step() {
                @Override
                void done() {
                    if (!s.lidOpen) {
                        left = 5;
                        return;
                    }
                    inWater = false;
                    beside();
                    st = State.OK;
                }
            };
            j.left = 15 + r.nextInt(20);
            return j;
        }

        @Override
        public Job throwPearl(Chamber c) {
            Step j = new Step() {
                @Override
                void done() {
                    beside();
                    if (!s.doorOpen || !s.lidOpen) {
                        fail("活板门没在待命状态");
                        return;
                    }
                    int i = -1;
                    for (int q = 35; q >= 0; q--) if (inv.k[q] == Kind.PEARL) i = q; // 不在快捷栏的话，真的游戏里会先换过去
                    if (i < 0) {
                        fail("身上没有末影珍珠");
                        return;
                    }
                    inv.put(i, Kind.PEARL, inv.n[i] - 1);
                    view.put(i, view.k[i], inv.n[i]);
                    if (inv.n[i] == 0) view.put(i, Kind.EMPTY, 0);
                    st = State.OK;
                    double q = r.nextDouble();
                    String p = s.mine();
                    if (q < s.f.throwFail) s.after(1 + r.nextInt(80), () -> s.pearls.remove(p));
                    s.after(2, () -> {
                        s.pearls.add(p);
                        s.born.put(p, s.now);
                    });
                }
            };
            j.left = 40 + r.nextInt(30) + (int) (c.door.dist(x, y, z) / 0.2);
            return j;
        }

        @Override
        public boolean inChamber(Chamber c) {
            return inWater;
        }

        @Override
        public Chamber.View look(Chamber c) {
            if (!ready() || c.door.dist(x, y, z) > 28) return Chamber.View.UNLOADED;
            boolean me = session.role() == Session.Role.MOVER;
            int mine = 0, known = 0;
            boolean near = s.mover.online && s.chamber.door.dist(s.mover.x, s.mover.y, s.mover.z) < 60;
            for (String p : s.seen()) {
                if (me && p.startsWith("mover/")) mine++;
                // 珍珠号只有在搬运号就在旁边时，才看得出珍珠是它的
                if (!me && near && p.startsWith("mover/")) s.known.add(p);
                if (s.known.contains(p)) known++;
            }
            return new Chamber.View(true, true, true, s.doorOpen, s.lidOpen, !s.mover.inWater, s.seen().size(), mine, known);
        }

        @Override
        public String pearlId(Chamber c) {
            return s.seen().size() == 1 && look(c).loaded() ? s.seen().get(0) : "";
        }

        @Override
        public void trust(Chamber c) {
            s.known.addAll(s.seen());
        }

        @Override
        public List<Chest> doubleChestsNear(Pos center, int radius) {
            List<Chest> l = new ArrayList<>();
            for (Chest c : s.home) if (c.a().dist(center) <= radius) l.add(c);
            return l;
        }

        @Override
        public List<Pos> shulkersNear(Pos center, int radius) {
            List<Pos> l = new ArrayList<>();
            for (Pos p : s.shulkers) if (p.dist(center) <= radius) l.add(p);
            if (s.f.anchor && s.glowBox.dist(center) <= radius) l.add(s.glowBox);
            return l;
        }

        // ---- 突发情况

        @Override
        public boolean mate() {
            return other.online;
        }

        @Override
        public double health() {
            return hpSeen;
        }

        @Override
        public Hurt hurt() {
            Hurt h = hurt;
            hurt = null;
            return h;
        }

        @Override
        public String peril() {
            if (!Server.away(this)) return null;
            if (s.swell >= 0) return "旁边的苦力怕要炸了";
            return s.trapped() ? "掉进岩浆了" : null;
        }

        @Override
        public boolean caged() {
            return caged;
        }

        @Override
        public List<Drop> dropped(Pos center, double radius) {
            List<Drop> l = new ArrayList<>();
            for (Item i : s.ground) if (i.at.dist(center) <= radius && i.at.dist(x, y, z) < 40) l.add(new Drop(i.id, i.at));
            return l;
        }

        abstract class Walk extends Step {
            Walk(Pos to) {
                left = (int) (to.dist(x, y, z) / 0.2) + 5 + r.nextInt(10);
            }

            @Override
            void done() {
                if (caged) fail("走不过去");
                else if (!alive) fail("死了");
                else arrive();
            }

            abstract void arrive();
        }

        @Override
        public Job fetch(int id) {
            Item it = s.ground.stream().filter(i -> i.id == id).findFirst().orElse(null);
            if (it == null) return null;
            return new Walk(it.at) {
                @Override
                void arrive() {
                    x = it.at.x() + 0.5;
                    y = it.at.y();
                    z = it.at.z() + 0.5;
                    // 走到跟前，旁边一格多以内的全都会吸过来，直到背包满
                    for (Item i : List.copyOf(s.ground)) if (i.at.dist(x, y, z) < 2.2) for (int q = 0; q < 36; q++) if (inv.k[q] == Kind.EMPTY) {
                        inv.put(q, Kind.BOX, 1);
                        s.ground.remove(i);
                        break;
                    }
                    s.after(s.way, () -> {
                        if (openBox == null) view.set(inv);
                    });
                    left = s.way + 2; // 等画面跟上
                    Client.this.x = x;
                    if (s.ground.contains(it)) fail("背包满了");
                    else if (++steps > 1) st = State.OK;
                }

                int steps;
            };
        }

        @Override
        public Job near(Pos p, double range) {
            return new Walk(p) {
                @Override
                void arrive() {
                    x = p.x() + 0.5;
                    y = p.y();
                    z = p.z() + 0.5;
                    st = State.OK;
                }
            };
        }

        Bed bed(Rest b) {
            return new Bed(b.at, b.charge, b.gone ? "床没了" : b.charge == 0 ? "重生锚没电了" : s.now < s.f.trapFor && b == s.beds.get(0) ? "床边有岩浆" : null, b.gone || b.charge == 0);
        }

        @Override
        public Bed bed(Pos at) {
            if (at.dist(x, y, z) > 100) return null;
            for (Rest b : s.beds) if (b.at.equals(at)) return bed(b);
            return new Bed(at, -1, "床没了", true);
        }

        @Override
        public List<Bed> beds(Pos center, int radius) {
            return s.beds.stream().filter(b -> !b.gone && b.at.dist(center) <= radius)
                .sorted(java.util.Comparator.comparingDouble(b -> b.at.dist(center))).map(this::bed).toList();
        }

        Rest rest(Pos at) {
            for (Rest b : s.beds) if (b.at.equals(at) && !b.gone) return b;
            return null;
        }

        @Override
        public Job claim(Pos at) {
            return new Walk(at) {
                @Override
                void arrive() {
                    Rest b = rest(at);
                    if (b == null || b.charge == 0) {
                        fail("床点不了");
                        return;
                    }
                    s.spawn = b;
                    st = State.OK;
                }
            };
        }

        @Override
        public Job charge(Pos at) {
            return new Walk(at) {
                @Override
                void arrive() {
                    Rest b = rest(at);
                    if (b == null) {
                        fail("重生锚没了");
                        return;
                    }
                    for (int i = 0; i < 36; i++) while (inv.glow(i) && b.charge < 4) {
                        b.charge++;
                        inv.put(i, inv.k[i], inv.n[i] - 1);
                    }
                    view.set(inv);
                    st = State.OK;
                }
            };
        }

        @Override
        public int glow() {
            int n = 0;
            for (int i = 0; i < 36; i++) if (view.glow(i)) n += view.n[i] % Slots.GLOW;
            return n;
        }

        @Override
        public List<Pos> enderChestsNear(Pos center, int radius) {
            List<Pos> l = new ArrayList<>();
            if (s.f.srcEnder && s.srcEnder.dist(center) <= radius) l.add(s.srcEnder);
            if (s.f.homeEnder && s.homeEnder.dist(center) <= radius) l.add(s.homeEnder);
            return l;
        }
    }

    // ==================================================================

    static final class Result {
        boolean done;
        long ticks;
        int pauses, trips, moved, total, fiddles;
        boolean told;
        String where = "";
        final Map<String, Integer> alarms = new HashMap<>();
        String why = "";
    }

    static Result run(long seed, Fault f, int chests, boolean print) {
        Random r = new Random(seed);
        Server s = new Server(r, f, chests);
        s.mover = new Client(s, "MoverGuy", Session.Role.MOVER, r) ;
        s.bot = new Client(s, "PearlGuy", Session.Role.PEARL, r);
        s.mover.other = s.bot;
        s.bot.other = s.mover;
        s.mover.move(100_003, 64, 4, SRC, false);
        s.bot.move(-49_997, 71, 2001, HOME, false);
        s.mover.session.mover.sourceDim = SRC;
        s.mover.session.mover.sources.addAll(s.src);
        s.mover.cfg.pearlFirst = s.bot.cfg.pearlFirst = seed % 4 != 3; // 四分之一的时候用老顺序：先卸货，最后放珍珠
        if (f.far) s.mover.cfg.homeRadius = 64;
        if (f.throwFail > 0) s.strictDeath = false; // 珍珠随时会自己弹掉，刚看完就没了怪不到流程
        if (f.gear) s.mover.gear = 5;
        if (f.trust) s.mover.cfg.recheck = false;
        if (f.picks != 0 || f.repick > 0) {
            s.mover.session.mover.setHomeChests(s.home); // 以前自己找过，全都记住了
            if (f.picks != 0) s.pick(s.some(f.picks < 0 ? chests + 1 : f.picks));
        }
        if (f.junk || f.stuffed) for (int i = 0; i < 36; i += f.stuffed ? 1 : 5) {
            s.mover.inv.put(i, Game.Kind.OTHER, 3);
            s.mover.view.put(i, Game.Kind.OTHER, 3);
        }
        int before = s.all();
        for (int i = 0; i < 5; i++) s.tick();
        // 你在搬运号上打 /w 珍珠号 start
        for (int i = 0; i < 40; i++) if (s.bot.session.state() == Session.State.IDLE) {
            s.whisper(s.mover, s.bot.name, "start");
            for (int j = 0; j < 100; j++) step(s);
        }
        Result res = new Result();
        res.total = before;
        long max = 20L * 60 * 60 * 6;
        int apart = 0;
        long pausedFor = 0;
        int stopped = 0;
        while (s.now < max) {
            step(s);
            if (s.all() != before) throw new AssertionError("潜影盒数量不对 " + before + " → " + s.all());
            Session.State a = s.mover.session.state(), b = s.bot.session.state();
            if (a == Session.State.IDLE && b == Session.State.IDLE) {
                if (s.log.stream().anyMatch(l -> l.contains("共搬"))) {
                    res.done = true;
                    // 收工以后，盖子要照原样盖回去。收工那一刻珍珠号正好掉线的话就盖不了
                    boolean here = s.bot.online;
                    for (int i = 0; i < 600; i++) step(s);
                    if (s.lidOpen && f.lid == 0 && here && s.bot.online) throw new AssertionError("收工了盖子还掀着");
                    if (s.pearls.isEmpty() || !s.doorOpen) throw new AssertionError("收工了机关没恢复：珍珠 " + s.pearls.size() + " 门开 " + s.doorOpen);
                    break;
                }
                // 你喊了停：两边都停稳后，过一会儿再重新开始
                if (++stopped > 200) {
                    stopped = 0;
                    fix(s);
                    (r.nextBoolean() ? s.mover : s.bot).session.order(Whisper.Order.START);
                }
                continue;
            }
            stopped = 0;
            boolean halfOff = (a == Session.State.RUNNING) != (b == Session.State.RUNNING);
            apart = halfOff ? apart + 1 : 0;
            if (apart > 20 * (f.dmDrop > 0.5 ? 700 : 300)) throw new AssertionError("一边在跑另一边停了太久：" + a + " / " + b);
            if (f.litter > 0 && s.mover.alive && s.mover.openBox == null && s.mover.inv.free() > 0 && r.nextDouble() < f.litter) s.mover.pick();
            if (f.repick > 0 && r.nextDouble() < f.repick) s.pick(r.nextInt(4) == 0 ? List.of() : s.some(1 + r.nextInt(s.home.size())));
            if (f.lid > 0 && !s.mover.inWater && r.nextDouble() < f.lid) s.lidOpen = !s.lidOpen;
            if (f.crash > 0 && a == Session.State.RUNNING && r.nextDouble() < f.crash) {
                Client c = r.nextBoolean() ? s.mover : s.bot;
                c.session.left();
                c.shut();
                c.online = false;
                s.after(100 + r.nextInt(200), () -> c.online = true);
            }
            if (f.fiddle > 0 && a == Session.State.RUNNING && b == Session.State.RUNNING && r.nextDouble() < f.fiddle) {
                Client c = r.nextBoolean() ? s.mover : s.bot;
                c.session.order(r.nextInt(4) == 0 ? Whisper.Order.STOP : Whisper.Order.PAUSE);
                res.fiddles++;
            }
            if (a == Session.State.PAUSED || b == Session.State.PAUSED || a == Session.State.IDLE != (b == Session.State.IDLE)) {
                pausedFor++;
                if (pausedFor == 400) {
                    res.pauses++;
                    if (res.pauses > 60) {
                        res.why = "暂停次数太多：" + s.mover.session.reason() + " | " + s.bot.session.reason();
                        break;
                    }
                    fix(s);
                    Client c = r.nextBoolean() ? s.mover : s.bot;
                    c.session.order(r.nextBoolean() ? Whisper.Order.RESUME : Whisper.Order.START);
                }
                if (pausedFor > 3500) pausedFor = 0;
            } else pausedFor = 0;
        }
        res.ticks = s.now;
        res.where = "目标箱子 " + s.src.stream().mapToInt(c -> s.boxes.get(c.a()).boxes()).sum() + " 末影箱 " + s.ender.boxes() + " 身上 " + s.mover.inv.boxes();
        res.told = s.log.stream().anyMatch(l -> l.contains("没搬到") || l.contains("可能还有货"));
        for (Client c : List.of(s.mover, s.bot)) c.alarms.forEach((k, v) -> res.alarms.merge(c.name.substring(0, 3) + " " + k, v, Integer::sum));
        res.trips = s.mover.session.mover.trips();
        if (res.trips > s.pulls + 1) throw new AssertionError("趟数记多了：拉了 " + s.pulls + " 次，却说跑了 " + res.trips + " 趟");
        res.moved = 0;
        for (Chest c : s.home) res.moved += s.boxes.get(c.a()).boxes();
        if (!res.done && res.why.isEmpty()) res.why = "超时：" + s.mover.session.doing() + " | " + s.bot.session.doing();
        if (print || !res.done) for (String l : s.log.subList(Math.max(0, s.log.size() - (print ? 400 : 40)), s.log.size())) System.out.println("   " + l);
        return res;
    }

    /** 模拟你去处理问题：补一颗珍珠、把搬运号带回来、清掉多余珍珠。 */
    static void fix(Server s) {
        s.mover.online = s.bot.online = true;
        if (!s.mover.alive) s.mover.doRespawn();
        boolean atHome = s.chamber.door.dist(s.mover.x, s.mover.y, s.mover.z) < 100;
        if (!atHome && s.pearls.isEmpty() && s.doorOpen) s.pearls.add(s.mine());
        s.known.addAll(s.pearls); // 你重新右键告示牌确认
        if (s.f.stuffed && s.mover.inv.boxes() == 0 && s.mover.inv.free() == 0) for (int i = 0; i < 3; i++) {
            s.mover.inv.put(i, Game.Kind.OTHER, 0);
            s.mover.view.put(i, Game.Kind.OTHER, 0);
        }
        if (s.mover.session.reason().contains("大箱子都满了") && s.home.size() < 40) { // 真的放不下了，就加一个新箱子
            Pos a = new Pos(-50_000 + s.home.size() * 3, 70, 2010);
            Chest c = Chest.of(a, a.add(1, 0, 0));
            s.home.add(c);
            s.boxes.put(c.a(), new Slots(54));
        }
        if (s.mover.session.reason().contains("放货箱子都满了")) { // 选得太少了，多选几个；全选上了还不够，就再摆一个新的
            List<Chest> l = new ArrayList<>(s.chamber.outputs);
            for (Chest c : s.home) if (!l.contains(c)) l.add(c);
            if (l.size() == s.chamber.outputs.size()) {
                Pos a = new Pos(-50_000 + s.home.size() * 3, 70, 2010);
                Chest c = Chest.of(a, a.add(1, 0, 0));
                s.home.add(c);
                s.boxes.put(c.a(), new Slots(54));
                l.add(c);
            }
            s.pick(l);
        }
    }

    /** 珍珠号选了放货的箱子：就算搬运号以前自己记住过一大片，也只能往选中的里面放。 */
    static boolean stores() {
        boolean ok = true;
        for (int seed = 0; seed < 60; seed++) {
            Server s = make(new Random(seed), new Fault(), 2);
            s.mover.session.mover.setHomeChests(s.home);
            List<Chest> want = new ArrayList<>(s.home.subList(s.home.size() - 3, s.home.size()));
            s.pick(want);
            s.whisper(s.mover, s.bot.name, "start");
            for (int i = 0; i < 20 * 1200 && s.log.stream().noneMatch(l -> l.contains("共搬") || l.contains("已暂停")); i++) step(s);
            int in = 0, out = 0;
            for (Chest c : s.home) if (want.contains(c)) in += s.boxes.get(c.a()).boxes(); else out += s.boxes.get(c.a()).boxes();
            boolean good = out == 0 && in == s.total && s.mover.session.mover.filled() == (int) want.stream().filter(c -> java.util.Arrays.stream(s.boxes.get(c.a()).k).noneMatch(k -> k == Game.Kind.EMPTY)).count();
            if (!good) System.out.println("种子 " + seed + "：选中的里面 " + in + " 盒，别处 " + out + " 盒，一共 " + s.total + "，满了 " + s.mover.session.mover.filled() + "，" + s.mover.session.doing());
            ok &= good;
        }
        // 选的全满了：停下来说清楚，货留在身上，别处一盒都没有
        for (int seed = 0; seed < 20; seed++) {
            Server s = make(new Random(seed), new Fault(), 3);
            s.mover.session.mover.setHomeChests(s.home);
            s.pick(List.of(s.home.get(1)));
            s.whisper(s.mover, s.bot.name, "start");
            for (int i = 0; i < 20 * 1200 && s.mover.session.state() != Session.State.PAUSED; i++) step(s);
            int out = 0;
            for (Chest c : s.home) if (c != s.home.get(1)) out += s.boxes.get(c.a()).boxes();
            boolean good = out == 0 && s.deaths <= 1 && s.mover.session.reason().contains("珍珠号选的 1 个放货箱子都满了");
            if (!good) System.out.println("种子 " + seed + "：别处 " + out + " 盒，死了 " + s.deaths + " 次，" + s.mover.session.reason());
            ok &= good;
        }
        System.out.println("「珍珠号选好放货的箱子」：" + (ok ? "一盒都没放到别处，选的满了会停下来说" : "不合格！"));
        return ok;
    }

    interface Prep {
        void set(Server s);
    }

    /** 机关里混进别人的珍珠时必须拒绝拉，并且两个号都不能在跑。 */
    static boolean refuse(String name, Prep prep, boolean later) {
        Server s = make(new Random(5), new Fault(), 2);
        if (!later) prep.set(s);
        s.whisper(s.mover, s.bot.name, "start");
        for (int i = 0; i < 60; i++) step(s);
        if (later) prep.set(s);
        for (int i = 0; i < 20 * 400; i++) step(s);
        boolean ok = s.pulls == 0 && !s.bot.session.running() && !s.mover.session.running();
        System.out.println("底线测试「" + name + "」：" + (ok ? "没拉，两边都停着" : "不合格！"));
        return ok;
    }

    /** 珍珠放好到自杀前，不管搬运号正在做什么，机关里出了事就绝不能自杀，两边都要停。 */
    static boolean guarded(String name, boolean far, java.util.function.Consumer<Server> evil) {
        boolean ok = true;
        int tested = 0;
        Map<String, Integer> when = new TreeMap<>();
        for (int seed = 0; seed < 160; seed++) {
            Fault f = new Fault();
            f.far = far;
            Server s = make(new Random(seed), f, 3);
            s.mover.cfg.pearlFirst = s.bot.cfg.pearlFirst = seed % 5 != 4;
            if (far) s.mover.cfg.homeRadius = 64;
            s.whisper(s.mover, s.bot.name, "start");
            int wait = -1, dead = 0;
            boolean done = false;
            for (int i = 0; i < 20 * 400; i++) {
                step(s);
                var p = s.mover.session.mover.phase();
                boolean fresh = s.pulls == 1 && s.deaths == 0 && s.pearls.size() == 1 && s.now - s.born.getOrDefault(s.pearls.get(0), s.now) >= 0 && s.born.containsKey(s.pearls.get(0));
                if (wait < 0 && fresh) wait = seed * 5;
                if (wait >= 0 && !done && wait-- == 0) {
                    done = true;
                    if (s.deaths == 0 && s.mover.session.running() && !s.mover.session.mover.dying()) {
                        tested++;
                        when.merge(p.label, 1, Integer::sum);
                        evil.accept(s);
                        dead = 1;
                        for (int j = 0; j < 400; j++) step(s);
                        ok &= s.deaths == 0 && s.mover.session.state() == Session.State.PAUSED && s.bot.session.state() == Session.State.PAUSED;
                        if (!ok) {
                            System.out.println("种子 " + seed + " 出事时在「" + p.label + "」：死了 " + s.deaths + " 次，" + s.mover.session.doing() + " | " + s.bot.session.doing());
                            break;
                        }
                    }
                    break;
                }
            }
        }
        System.out.println("底线测试「" + name + "」：" + (ok && tested > 40 ? "试了 " + tested + " 次，都没自杀，两边都停了 " + when : "不合格！" + tested));
        return ok && tested > 40;
    }

    /** 总数正好装满：最后一趟当场看完箱子，搬完就留在家，不用再自杀回去看一眼。 */
    static boolean exact() {
        boolean ok = true;
        for (int seed = 0; seed < 40; seed++) {
            Fault f = new Fault();
            Random r = new Random(seed);
            Server s = make(r, f, 2);
            boolean first = seed % 2 == 0;
            s.mover.cfg.pearlFirst = s.bot.cfg.pearlFirst = first;
            int cap = first ? 62 : 63, trips = 1 + seed % 3, put = 0;
            for (Chest c : s.src) { // 重新摆：一共正好是满满的几趟
                Slots b = s.boxes.get(c.a());
                for (int i = 0; i < b.k.length; i++) b.put(i, Game.Kind.EMPTY, 0);
            }
            for (Chest c : s.src) for (int i = 0; i < 54 && put < cap * trips; i++, put++) s.boxes.get(c.a()).put(i, Game.Kind.BOX, 1);
            for (int i = 0; i < 40; i++) step(s);
            s.mover.session.order(Whisper.Order.START);
            for (int i = 0; i < 20 * 1200 && s.log.stream().noneMatch(l -> l.contains("共搬")); i++) step(s);
            String want = "留在自己基地。共搬 " + put + " 盒";
            boolean good = s.log.stream().anyMatch(l -> l.contains(want));
            if (!good) System.out.println("种子 " + seed + "：放了 " + put + " 盒，" + s.log.get(s.log.size() - 1));
            ok &= good;
        }
        System.out.println("「总数正好装满」：" + (ok ? "最后一趟当场看完箱子，搬完直接留在家" : "不合格！"));
        return ok;
    }

    /** 搬运号从家里开始：机关里还没有珍珠，也还不知道自己基地有哪些箱子，身上可能有货也可能没有。 */
    static boolean fromHome() {
        boolean ok = true;
        for (int seed = 0; seed < 80; seed++) {
            Fault f = new Fault();
            f.homeEnder = seed % 5 != 1;
            f.far = seed % 7 == 2;
            Random r = new Random(seed);
            Server s = make(r, f, 1 + seed % 3);
            s.mover.cfg.pearlFirst = s.bot.cfg.pearlFirst = seed % 4 != 3;
            if (f.far) s.mover.cfg.homeRadius = 64;
            s.pearls.clear();
            s.mover.move(-49_997, 71, 2003, HOME, false);
            if (seed % 3 == 0) for (int i = 0; i < (seed % 2 == 0 ? 36 : 10); i++) { // 身上本来就有货
                s.mover.inv.put(i, Game.Kind.BOX, 1);
                s.mover.view.put(i, Game.Kind.BOX, 1);
            }
            int all = s.all();
            for (int i = 0; i < 40; i++) step(s);
            (seed % 2 == 0 ? s.mover : s.bot).session.order(Whisper.Order.START);
            for (int i = 0; i < 20 * 1200 && s.log.stream().noneMatch(l -> l.contains("共搬")); i++) step(s);
            boolean good = s.all() == all && s.src.stream().mapToInt(c -> s.boxes.get(c.a()).boxes()).sum() == 0 && s.mover.inv.boxes() == 0 && s.log.stream().noneMatch(l -> l.contains("已暂停"));
            if (!good) {
                System.out.println("种子 " + seed + "：" + s.mover.session.doing() + " | " + s.bot.session.doing());
                if (ok) s.log.forEach(l -> System.out.println("   " + l));
            }
            ok &= good;
        }
        System.out.println("底线测试「从家里开始，机关里还没珍珠」：" + (ok ? "自己放好第一颗，搬完都没停过" : "不合格！"));
        return ok;
    }

    /** 附近没有珍珠：要先把货都卸完，再停下来说缺珍珠，不能带着一身货干站着。 */
    static boolean empty() {
        boolean ok = true;
        for (int seed = 0; seed < 20; seed++) {
            Fault f = new Fault();
            f.noPearls = true;
            Server s = make(new Random(seed), f, 2);
            s.whisper(s.mover, s.bot.name, "start");
            for (int i = 0; i < 20 * 300; i++) step(s);
            ok &= s.deaths == 0 && s.mover.inv.boxes() == 0 && s.ender.boxes() == 0 && s.mover.session.state() == Session.State.PAUSED && s.mover.session.reason().contains("没有末影珍珠");
        }
        System.out.println("底线测试「附近没有珍珠」：" + (ok ? "先卸完货，再停下说清楚" : "不合格！"));
        return ok;
    }

    /** 新珍珠刚放好，又有人往里扔了一颗：搬运号绝不能自杀，否则下一趟没人敢拉，它就回不来了。 */
    static boolean mixed() {
        boolean ok = true;
        for (int seed = 0; seed < 40; seed++) {
            Server s = make(new Random(seed), new Fault(), 3);
            s.whisper(s.mover, s.bot.name, "start");
            boolean thrown = false;
            int wait = -1;
            for (int i = 0; i < 20 * 900; i++) {
                step(s);
                var p = s.mover.session.mover.phase();
                if (wait < 0 && p == dadou.banyun.flow.MoverFlow.Phase.WATCH && s.pearls.size() == 1) wait = seed * 4;
                if (wait >= 0 && !thrown && wait-- == 0) {
                    if (p == dadou.banyun.flow.MoverFlow.Phase.WATCH || p == dadou.banyun.flow.MoverFlow.Phase.CHECK) s.pearls.add("stranger/9");
                    thrown = true;
                }
            }
            if (s.pearls.contains("stranger/9")) ok &= s.deaths == 0 && s.pulls == 1 && !s.bot.session.running() && !s.mover.session.running();
        }
        System.out.println("底线测试「放好以后又混进一颗别人的」：" + (ok ? "没自杀，两边都停了" : "不合格！"));
        return ok;
    }

    /** 如果服务器死亡后珍珠会消失，第一趟就要发现并停下。 */
    static boolean vanish() {
        Fault f = new Fault();
        f.vanish = true;
        Server s = make(new Random(6), f, 3);
        s.whisper(s.mover, s.bot.name, "start");
        for (int i = 0; i < 20 * 900; i++) step(s);
        boolean ok = s.pulls == 1 && s.bot.session.state() == Session.State.PAUSED && s.mover.session.state() == Session.State.PAUSED;
        System.out.println("底线测试「死亡后珍珠消失」：" + (ok ? "第一趟就发现，两边都停了" : "不合格！ " + s.pulls + s.bot.session.state() + s.mover.session.state()));
        return ok;
    }

    /** 有功能会让搬运号一自杀就掉线：第一次开始要拦下来说清楚，你坚持再开始就放行。从哪个号喊开始都一样。 */
    static boolean risky() {
        boolean ok = true;
        String why = "RusherHack 的 AutoDisconnect 开着，血量低会自动退出。搬运号每趟都要自杀，多半会被它踢下线。先在搬运号上关掉它（已经关了就再点一次开始）";
        for (int i = 0; i < 4; i++) {
            Server s = make(new Random(i), new Fault(), 2);
            if (i % 2 == 1) s.f.localUp = false;
            s.mover.risk = why;
            Client from = i < 2 ? s.mover : s.bot;
            from.session.order(Whisper.Order.START);
            for (int j = 0; j < 400; j++) step(s);
            ok &= !s.mover.session.running() && !s.bot.session.running() && s.log.stream().anyMatch(l -> l.contains("还不能开始：" + why));
            // 珍珠号那边也要知道没开始。只有私信时放不下整句，会叫你去看搬运号
            if (from == s.bot) ok &= s.log.stream().anyMatch(l -> l.contains("[PearlGuy]") && l.contains("没能开始") && (!s.f.localUp || l.contains("AutoDisconnect")));
            from.session.order(Whisper.Order.START);
            for (int j = 0; j < 400; j++) step(s);
            ok &= s.mover.session.running() && s.bot.session.running();
        }
        // 自杀的时候掉线，要说清楚多半是谁干的
        Server s = make(new Random(7), new Fault(), 2);
        s.mover.session.order(Whisper.Order.START);
        for (int j = 0; j < 20 * 600 && !s.mover.session.mover.dying(); j++) step(s);
        ok &= s.mover.session.mover.dying();
        s.mover.session.left();
        ok &= s.mover.session.reason().contains("AutoDisconnect");
        System.out.println("底线测试「搬运号一自杀就会掉线」：" + (ok ? "先拦下说清楚，再喊一次才放行" : "不合格！"));
        return ok;
    }

    static Server make(Random r, Fault f, int chests) {
        Server s = new Server(r, f, chests);
        s.mover = new Client(s, "MoverGuy", Session.Role.MOVER, r);
        s.bot = new Client(s, "PearlGuy", Session.Role.PEARL, r);
        s.mover.other = s.bot;
        s.bot.other = s.mover;
        s.mover.move(100_003, 64, 4, SRC, false);
        s.bot.move(-49_997, 71, 2001, HOME, false);
        s.mover.session.mover.sourceDim = SRC;
        s.mover.session.mover.sources.addAll(s.src);
        for (int i = 0; i < 40; i++) s.tick();
        return s;
    }

    static void step(Server s) {
        s.tick();
        s.world();
        if (s.now % 80 == 0 && s.mover.alive && s.mover.hp < 20) s.mover.hpSeen = s.mover.hp = Math.min(20, s.mover.hp + 1);
        s.mover.tick();
        s.bot.tick();
    }

    interface Set {
        void set(Fault f);
    }

    /** 从第几个种子开始。分几份一起跑时用。 */
    static final int FROM = Integer.getInteger("from", 1000);

    public static void main(String[] args) {
        int runs = args.length > 0 ? Integer.parseInt(args[0]) : 60;
        Map<String, Set> cases = new LinkedHashMap<>();
        cases.put("一切正常，直连", f -> { });
        cases.put("只有私信，不丢", f -> f.localUp = false);
        cases.put("只有私信，丢三成", f -> { f.localUp = false; f.dmDrop = 0.3; });
        cases.put("只有私信，丢六成", f -> { f.localUp = false; f.dmDrop = 0.6; });
        cases.put("直连时断时续+私信丢三成", f -> { f.cut = 0.5; f.dmDrop = 0.3; });
        cases.put("点击常被服务器退回", f -> f.clickReject = 0.2);
        cases.put("点击被退回且客户端不知道", f -> { f.clickReject = 0.05; f.ghost = 0.5; });
        cases.put("箱子常打不开", f -> f.openFail = 0.2);
        cases.put("有个箱子永远打不开", f -> f.badChest = true);
        cases.put("有个箱子过一阵才打得开", f -> f.badFor = 1500);
        cases.put("箱子十次有四次打不开", f -> f.openFail = 0.4);
        cases.put("自己基地有两个箱子打不开", f -> f.homeBad = 2);
        cases.put("自己基地的箱子一开始全打不开", f -> f.homeBadFor = 2500);
        cases.put("不复查，点击常被退回", f -> { f.trust = true; f.clickReject = 0.15; f.ghost = 0.3; });
        cases.put("不复查，箱子常打不开", f -> { f.trust = true; f.openFail = 0.2; f.clickReject = 0.05; f.ghost = 0.5; });
        cases.put("背包塞满杂物", f -> f.stuffed = true);
        cases.put("背包塞满杂物，箱子也全满", f -> { f.stuffed = true; f.brim = true; });
        cases.put("珍珠号选了放货的箱子", f -> f.picks = -1);
        cases.put("选的箱子太少，跑着跑着满了", f -> f.picks = 1);
        cases.put("一边跑一边改选放货的箱子", f -> f.repick = 0.002);
        cases.put("选了箱子，点击常被退回", f -> { f.picks = -1; f.repick = 0.0005; f.clickReject = 0.05; f.ghost = 0.5; });
        cases.put("选了箱子，箱子常打不开还老掉线", f -> { f.picks = -1; f.openFail = 0.2; f.crash = 0.0002; });
        cases.put("老是捡到地上的东西", f -> f.litter = 0.004);
        cases.put("放珍珠常失败", f -> f.throwFail = 0.3);
        cases.put("/kill 常被吞", f -> f.killDrop = 0.5);
        cases.put("自动重生模块开着", f -> f.autoRespawn = true);
        cases.put("自己基地没末影箱", f -> f.homeEnder = false);
        cases.put("目标基地没末影箱", f -> f.srcEnder = false);
        cases.put("自己基地箱子会满", f -> f.smallHome = true);
        cases.put("身上有杂物和装备", f -> { f.junk = true; f.gear = true; });
        cases.put("经常掉线", f -> f.crash = 0.0004);
        cases.put("你随手暂停和停止", f -> f.fiddle = 0.0008);
        cases.put("随手停+只有私信丢三成", f -> { f.fiddle = 0.0005; f.localUp = false; f.dmDrop = 0.3; });
        cases.put("有人老去动盖子", f -> f.lid = 0.002);
        cases.put("服务器老卡顿", f -> f.lag = true);
        cases.put("存放箱子离得很远", f -> f.far = true);
        cases.put("全部故障一起来", f -> { f.cut = 0.3; f.dmDrop = 0.3; f.clickReject = 0.08; f.ghost = 0.2; f.openFail = 0.08; f.throwFail = 0.1; f.killDrop = 0.2; f.junk = true; f.gear = true; f.crash = 0.0001; f.lag = true; f.fiddle = 0.0001; });
        boolean bad = false;
        int all = 0, trips = 0;
        String only = System.getProperty("only", "");
        for (var e : cases.entrySet()) {
            if (!e.getKey().contains(only)) continue;
            int ok = 0, pauses = 0, t = 0, left = 0;
            long ticks = 0;
            Map<String, Integer> why = new TreeMap<>(), alarms = new TreeMap<>();
            for (int i = 0; i < runs; i++) {
                Fault f = new Fault();
                e.getValue().set(f);
                int chests = 1 + i % 6;
                int seed = FROM + i;
                Result r;
                try {
                    r = run(seed, f, chests, false);
                } catch (AssertionError x) {
                    System.out.println("【" + e.getKey() + "】种子 " + seed + "：" + x.getMessage());
                    bad = true;
                    continue;
                }
                all++;
                if (r.done) ok++;
                else why.merge(r.why.replaceAll("\\d+", "#"), 1, Integer::sum);
                pauses += r.pauses;
                t += r.trips;
                trips += r.trips;
                ticks += r.ticks;
                if (r.done && r.moved < r.total && !r.told) {
                    left++;
                    if (args.length > 2) {
                        System.out.println("---- 没搬完 种子 " + seed + " " + r.moved + "/" + r.total + " " + r.where);
                        run(seed, f, chests, true);
                        System.exit(2);
                    }
                }
                r.alarms.forEach((k, v) -> alarms.merge(k, v, Integer::sum));
            }
            System.out.printf("%-14s 完成 %d/%d，共 %d 趟，平均每趟 %.0f 秒，暂停 %d 次，没搬完就结束 %d 次 %s%n", e.getKey(), ok, runs, t, ticks / 20.0 / Math.max(1, t), pauses, left, why.isEmpty() ? "" : why);
            if (args.length > 1) alarms.forEach((k, v) -> System.out.println("      " + v + " 次 " + k));
            if (ok < runs || left > 0) bad = true;
        }
        bad |= !refuse("机关里是别人的珍珠", sv -> { sv.pearls.clear(); sv.pearls.add("stranger/1"); }, false);
        bad |= !refuse("机关里有两颗，一颗是别人的", sv -> sv.pearls.add("stranger/1"), false);
        bad |= !refuse("跑到一半珍珠被换成别人的", sv -> { sv.pearls.clear(); sv.pearls.add("stranger/1"); }, true);
        bad |= !mixed();
        bad |= !guarded("卸货途中混进一颗别人的", false, sv -> sv.pearls.add("stranger/9"));
        bad |= !guarded("卸货途中珍珠没了", false, sv -> sv.pearls.clear());
        bad |= !guarded("卸货途中珍珠被换成别人的", false, sv -> { sv.pearls.clear(); sv.pearls.add("stranger/9"); });
        bad |= !guarded("卸货途中换成了另一颗自己的", false, sv -> { sv.pearls.clear(); String p = sv.mine(); sv.pearls.add(p); sv.born.put(p, sv.now); });
        bad |= !guarded("箱子很远看不见时，珍珠没了", true, sv -> sv.pearls.clear());
        bad |= !guarded("箱子很远看不见时，混进一颗别人的", true, sv -> sv.pearls.add("stranger/9"));
        bad |= !empty();
        bad |= !fromHome();
        bad |= !exact();
        bad |= !stores();
        bad |= !vanish();
        bad |= !risky();
        System.out.println("总计 " + all + " 次整轮，" + trips + " 趟");
        if (bad) {
            System.out.println("有问题要修");
            System.exit(1);
        }
        System.out.println("全部通过");
    }
}
