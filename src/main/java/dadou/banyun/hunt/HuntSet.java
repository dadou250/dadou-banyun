package dadou.banyun.hunt;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dadou.banyun.core.Work;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.TreeSet;

/** 狩猎的设置，存在 hunt.json 里。两个窗口共用一份，在一边改好，另一边几秒后也跟着变。 */
public final class HuntSet {
    /** 存进文件的东西。 */
    public static final class Data {
        public Finder.Rules rules = new Finder.Rules();
        /** 有人靠近、东西快用完、掉线或者死了，要不要发到手机。 */
        public boolean near = true, low = true, lost = true;
        /** 录制模式：录视频、直播的时候，把插件写在屏幕上的坐标都盖住，也不往 Xaero 的地图上标。 */
        public boolean record;
        /** 烟花少于几个提醒。 */
        public int rockets = 64;
        /** 走近了自动拍照。 */
        public boolean photo = true;
        /** 标到地图上：可疑以上的才标。 */
        public boolean map = true;
        /** 画框；把牌子上的字、门的另一边写在画面上。 */
        public boolean boxes = true, labels = true;
        /** 屏幕上的状态条、找到东西时弹出来的小卡片。 */
        public boolean hud = true, toast = true;
        /** 找到东西响一声。 */
        public boolean sound = true;
        /** 向 Mojang 查主人的名字。 */
        public boolean owners = true;
        /** 自己家、朋友家周围多少格不记。 */
        public int home = 200;
        /** 哪几个号开着卡住检测。两个窗口共用这份设置，但是挂在家里不动的那个号不该跟着响，所以一个号一个号地记。 */
        public Set<String> stuck = new TreeSet<>();
        /** 几分钟没动算卡住。 */
        public int stuckMinutes = 2;
        /** 你走开以后，该开的有没开的，发到手机上提醒一次。 */
        public boolean remind = true;
        /** 飞行自救：navigator 卡住了，自己关掉再开，还不行就走去宽敞的地方再飞。 */
        public boolean rescue = true;

        Data fix() {
            if (rules == null) rules = new Finder.Rules();
            rules.fix();
            rockets = Math.max(0, Math.min(1728, rockets));
            home = Math.max(0, Math.min(2000, home));
            if (stuck == null) stuck = new TreeSet<>();
            stuck.removeIf(s -> s == null || s.isEmpty());
            stuckMinutes = Math.max(1, Math.min(60, stuckMinutes));
            return this;
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path file;
    private Data data = new Data();
    private long stamp = -1, next;

    public HuntSet(Path dir) {
        this.file = dir.resolve("hunt.json");
        look();
    }

    public Data get() {
        return data;
    }

    /** 另一个窗口改了的话，跟着换。返回换了没有。 */
    public boolean tick(long now) {
        if (now < next) return false;
        next = now + 3000;
        return look();
    }

    private boolean look() {
        try {
            if (!Files.exists(file)) return false;
            long t = Files.getLastModifiedTime(file).toMillis();
            if (t == stamp) return false;
            stamp = t;
            Data d = GSON.fromJson(Files.readString(file), Data.class);
            if (d == null) return false;
            d.fix();
            // 别的地方一直拿着同一份规则，所以是把新的抄进去
            Finder.Rules mine = data.rules, his = d.rules;
            mine.base = his.base;
            mine.ghosts = his.ghosts;
            mine.turned = his.turned;
            mine.animals = his.animals;
            mine.signs = his.signs;
            mine.gates = his.gates;
            mine.spawn = his.spawn;
            mine.roads = his.roads;
            mine.ring = his.ring;
            d.rules = mine;
            data = d;
            return true;
        } catch (IOException | JsonParseException e) {
            return false; // 正好在写，下次再看
        }
    }

    public void save() {
        data.fix();
        String s = GSON.toJson(data);
        Work.run(() -> {
            write(s);
            return null;
        });
    }

    private synchronized void write(String s) {
        try {
            Files.createDirectories(file.getParent());
            Path t = file.resolveSibling("hunt.json.tmp");
            Files.writeString(t, s);
            Files.move(t, file, StandardCopyOption.REPLACE_EXISTING);
            stamp = Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            // 存不上就算了，这次的还在内存里
        }
    }
}
