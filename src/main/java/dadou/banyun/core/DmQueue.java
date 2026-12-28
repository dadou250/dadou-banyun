package dadou.banyun.core;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 私信发送队列。
 * 2b2t 发成功会在你自己的聊天栏回显「to 名字: 内容」，所以：
 *   看到回显 = 真的发出去了；几秒没看到 = 被吞了，等久一点换个尾巴再发。
 * 一次只有一条在路上，两条之间至少隔 gapMs，连续被吞时间隔会翻倍，最多 30 秒。
 */
public final class DmQueue {
    public interface Wire {
        void whisper(String to, String text);
    }

    public interface Events {
        void delivered(String key);

        void failed(String key);
    }

    private static final class Item {
        final String key;
        final Supplier<String> body;
        final int maxTries;
        int tries;

        Item(String key, Supplier<String> body, int maxTries) {
            this.key = key;
            this.body = body;
            this.maxTries = maxTries;
        }
    }

    private final Wire wire;
    private final Events events;
    private final Map<String, Item> queue = new LinkedHashMap<>();

    public long gapMs = 2500;
    public long echoMs = 5000;

    private Item flying;
    private String flyingText;
    private long sentAt;
    private long nextAt;
    private int swallowed;
    private int totalSwallowed;

    public DmQueue(Wire wire, Events events) {
        this.wire = wire;
        this.events = events;
    }

    /** 排队。同一个 key 已经在排或在路上就忽略。 */
    public void offer(String key, Supplier<String> body, int maxTries, boolean first) {
        if (has(key)) return;
        Item it = new Item(key, body, maxTries);
        if (first && !queue.isEmpty()) {
            List<Item> rest = new ArrayList<>(queue.values());
            queue.clear();
            queue.put(key, it);
            for (Item r : rest) queue.put(r.key, r);
        } else {
            queue.put(key, it);
        }
    }

    public boolean has(String key) {
        return queue.containsKey(key) || flying != null && flying.key.equals(key);
    }

    public void cancel(String key) {
        queue.remove(key);
        if (flying != null && flying.key.equals(key)) flying = null;
    }

    public void clear() {
        queue.clear();
        flying = null;
        swallowed = 0;
    }

    /** 聊天栏出现了「to 名字: 内容」。 */
    public void echo(String text) {
        if (flying == null || !text.equals(flyingText)) return;
        String key = flying.key;
        flying = null;
        swallowed = 0;
        events.delivered(key);
    }

    public void tick(long now, String to, boolean canSend) {
        if (flying != null) {
            if (now - sentAt < echoMs) return;
            // 没等到回显，当作被吞
            Item it = flying;
            flying = null;
            swallowed++;
            totalSwallowed++;
            nextAt = Math.max(nextAt, now + Math.min(30_000, gapMs << Math.min(swallowed, 4)));
            if (it.tries >= it.maxTries) events.failed(it.key);
            else if (!queue.containsKey(it.key)) {
                List<Item> rest = new ArrayList<>(queue.values());
                queue.clear();
                queue.put(it.key, it);
                for (Item r : rest) queue.put(r.key, r);
            }
            return;
        }
        if (!canSend || to == null || to.isEmpty() || now < nextAt || queue.isEmpty()) return;
        Iterator<Item> i = queue.values().iterator();
        Item it = i.next();
        i.remove();
        String text = it.body.get();
        if (text == null) return;
        it.tries++;
        flying = it;
        flyingText = text;
        sentAt = now;
        nextAt = now + gapMs;
        wire.whisper(to, text);
    }

    public int waiting() {
        return queue.size() + (flying != null ? 1 : 0);
    }

    public int swallowedTotal() {
        return totalSwallowed;
    }
}
