package dadou.banyun.mc;

import dadou.banyun.hunt.Launch;
import dadou.banyun.hunt.Wounds;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/** 看人是被什么打的。服务器每打一下都会告诉游戏是哪种伤、谁干的，这里只是把它翻成人话。 */
public final class Blows {
    /** 上一次看到的那一下。同一下不数两遍。 */
    private DamageSource last;

    /** 这一刻新挨了一下的话，是被什么打的。没有是空的。 */
    public String look() {
        DamageSource s = mc.player.getLastDamageSource();
        if (s == last) return "";
        last = s;
        if (s == null) return "";
        Entity who = s.getEntity() == null ? s.getDirectEntity() : s.getEntity();
        String key = s.typeHolder().unwrapKey().map(k -> k.identifier().getPath()).orElse(s.getMsgId());
        return Wounds.name(key, who == null || who == mc.player ? "" : who.getName().getString(), who instanceof Player);
    }

    public void forget() {
        last = null;
    }

    /** 旁边有什么：身边一格有没有火和岩浆，十六格里离得最近的两只怪、最近的一个人。 */
    public static String near() {
        List<String> l = new ArrayList<>();
        int x = mc.player.getBlockX(), y = (int) Math.floor(mc.player.getY() + 0.01), z = mc.player.getBlockZ();
        boolean hot = false;
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) for (int c = 0; c <= 1; c++) hot |= (Ground.look(x + a, y + c, z + b) & Launch.HURT) != 0;
        if (hot) l.add("身边有火或者岩浆");
        List<LivingEntity> all = new ArrayList<>();
        for (Entity e : mc.level.entitiesForRendering()) if (e instanceof LivingEntity v && v.isAlive() && e != mc.player && (e instanceof Enemy || e instanceof Player) && e.distanceTo(mc.player) <= 16) all.add(v);
        all.sort(Comparator.comparingDouble(e -> e.distanceTo(mc.player)));
        for (LivingEntity e : all.subList(0, Math.min(2, all.size()))) l.add((e instanceof Player ? "玩家 " : "") + e.getName().getString() + " 离 " + (int) e.distanceTo(mc.player) + " 格");
        return String.join("，", l);
    }
}
