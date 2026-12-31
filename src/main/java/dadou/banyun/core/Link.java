package dadou.banyun.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 两个号之间的可靠传话。
 * 每条指令都有编号，对方收到要回「收到」；没回就重发；对方重复收到同一编号只执行一次。
 * 默认先走本机直连，直连不通才改用私信。
 */
public final class Link implements DmQueue.Events {
    public enum Mode {AUTO, LOCAL_ONLY, DM_ONLY}

    public enum Fate {WAITING, ACKED, LOST}

    /** 本机直连这一头。 */
    public interface Local {
        boolean up();

        void send(String line);
    }

    public interface Sink {
        void got(Msg m);

        /** 发了很久对方都没回。 */
        void lost(Msg m);
    }

    private static final class Out {
        final Msg msg;
        final long first;
        final long giveUp;
        long lastLocal = Long.MIN_VALUE / 2;
        int localTries;
        long nextDm;
        List<String> carried = List.of();

        Out(Msg msg, long now, long giveUp) {
            this.msg = msg;
            this.first = now;
            this.giveUp = giveUp;
        }
    }

    private static final long LOCAL_RETRY_MS = 1500;
    private static final long ACK_WAIT_DM_MS = 15_000;

    private final Local local;
    private final DmQueue dm;
    private final Sink sink;
    private final Random rnd;
    private final String prefix;

    public Mode mode = Mode.AUTO;
    public long giveUpMs = 120_000;

    private int counter;
    private final Map<String, Out> pending = new LinkedHashMap<>();
    private final Map<String, Fate> fates = new LinkedHashMap<>();
    private final Set<String> seen = new HashSet<>();
    private final Deque<String> seenOrder = new ArrayDeque<>();

    /** 通过私信收到、还欠对方一句「收到」的编号。 */
    private final Set<String> owed = new LinkedHashSet<>();
    private final Map<String, List<String>> ackCarried = new HashMap<>();
    private long ackDue;

    public Link(Local local, DmQueue.Wire wire, Sink sink, Random rnd) {
        this.local = local;
        this.sink = sink;
        this.rnd = rnd;
        this.dm = new DmQueue(wire, this);
        this.prefix = rand(3);
    }

    public DmQueue dm() {
        return dm;
    }

    /** 发一条必须送到的指令，返回编号。 */
    public String send(long now, String kind, Object... args) {
        List<String> a = new ArrayList<>();
        for (Object o : args) a.add(String.valueOf(o));
        Msg m = new Msg(prefix + Integer.toString(++counter, 36), kind, List.copyOf(a));
        // 暂停和停止必须送到，愿意多等几倍的时间
        pending.put(m.id(), new Out(m, now, vital(kind) ? giveUpMs * 5 : giveUpMs));
        remember(m.id(), Fate.WAITING);
        return m.id();
    }

    public Fate fate(String id) {
        return id == null ? Fate.LOST : fates.getOrDefault(id, Fate.LOST);
    }

    private static boolean vital(String kind) {
        return kind.equals("PAUSE") || kind.equals("STOP") || kind.equals("DONE") || kind.equals("NOGO") || kind.equals("QUIT");
    }

    /** 作废所有还没送到的普通指令，只留下暂停、停止、完成这类通知。 */
    public void forget() {
        pending.values().removeIf(o -> {
            if (vital(o.msg.kind())) return false;
            dm.cancel(o.msg.id());
            remember(o.msg.id(), Fate.LOST);
            return true;
        });
    }

    /** 作废所有还没送到的指令，一条不留。已经欠着的「收到」照样会回。 */
    public void renew() {
        for (Out o : pending.values()) {
            dm.cancel(o.msg.id());
            remember(o.msg.id(), Fate.LOST);
        }
        pending.clear();
    }

    public void dropAll() {
        for (Out o : pending.values()) remember(o.msg.id(), Fate.LOST);
        pending.clear();
        dm.clear();
        owed.clear();
        ackCarried.clear();
    }

    /** 从本机直连收到一行。 */
    public void fromLocal(String line) {
        Msg.Parsed p = Msg.decode(line);
        if (p == null) return;
        for (String a : p.acks()) acked(a);
        if (p.msg().kind().equals("ACK")) return;
        local.send(new Msg(prefix + Integer.toString(++counter, 36), "ACK", List.of()).encode(List.of(p.msg().id()), null));
        deliver(p.msg());
    }

    /** 从私信收到一行。调用前必须先核对发信人是不是对方账号。 */
    public boolean fromDm(long now, String text) {
        Msg.Parsed p = Msg.decode(text);
        if (p == null) return false;
        for (String a : p.acks()) acked(a);
        if (p.msg().kind().equals("ACK")) return true;
        if (owed.isEmpty()) ackDue = now + 1200;
        owed.add(p.msg().id());
        deliver(p.msg());
        return true;
    }

    public void tick(long now, String partner, boolean chatReady) {
        List<Msg> gone = new ArrayList<>();
        boolean up = mode != Mode.DM_ONLY && local.up();
        for (var it = pending.values().iterator(); it.hasNext(); ) {
            Out o = it.next();
            if (now - o.first > o.giveUp) {
                it.remove();
                dm.cancel(o.msg.id());
                remember(o.msg.id(), Fate.LOST);
                gone.add(o.msg);
                continue;
            }
            if (up && now - o.lastLocal >= LOCAL_RETRY_MS) {
                o.lastLocal = now;
                o.localTries++;
                local.send(o.msg.encode(List.of(), null));
            }
            boolean useDm = mode != Mode.LOCAL_ONLY && (!up || o.localTries > 4);
            if (useDm && now >= o.nextDm && !dm.has(o.msg.id())) {
                dm.offer(o.msg.id(), () -> body(o), 6, false);
                o.nextDm = Long.MAX_VALUE;
            }
        }
        if (!owed.isEmpty() && now >= ackDue && dm.waiting() == 0) {
            String key = "ack" + (++counter);
            dm.offer(key, () -> {
                if (owed.isEmpty()) return null;
                List<String> carry = List.copyOf(owed);
                ackCarried.put(key, carry);
                return new Msg(prefix + Integer.toString(++counter, 36), "ACK", List.of()).encode(carry, rand(3));
            }, 4, true);
        }
        dm.tick(now, partner, chatReady);
        // 回调放最后，免得一边遍历一边改
        for (Msg m : gone) sink.lost(m);
        lastNow = now;
    }

    private long lastNow;

    private String body(Out o) {
        if (!pending.containsKey(o.msg.id())) return null;
        o.carried = owed.stream().limit(3).toList();
        return forDm(o.msg).encode(o.carried, rand(3));
    }

    /** 私信里只放短代号和数字。长说明一律换成 LONG，既不会超长，也不会把坐标漏进私信。 */
    static Msg forDm(Msg m) {
        List<String> a = new ArrayList<>();
        for (String s : m.args()) a.add(s.matches("[A-Z]{1,12}|-?[0-9]{1,6}") ? s : "LONG");
        return new Msg(m.id(), m.kind(), a);
    }

    @Override
    public void delivered(String key) {
        Out o = pending.get(key);
        if (o != null) {
            o.carried.forEach(owed::remove);
            o.nextDm = lastNow + ACK_WAIT_DM_MS;
        }
        List<String> c = ackCarried.remove(key);
        if (c != null) c.forEach(owed::remove);
    }

    @Override
    public void failed(String key) {
        Out o = pending.get(key);
        if (o != null) o.nextDm = lastNow + ACK_WAIT_DM_MS;
        List<String> c = ackCarried.remove(key);
        if (c != null) c.forEach(owed::remove); // 对方会重发，到时候再回
    }

    private void acked(String id) {
        Out o = pending.remove(id);
        if (o == null) return;
        dm.cancel(id);
        remember(id, Fate.ACKED);
    }

    private void deliver(Msg m) {
        if (!seen.add(m.id())) return;
        seenOrder.add(m.id());
        if (seenOrder.size() > 400) seen.remove(seenOrder.poll());
        sink.got(m);
    }

    private void remember(String id, Fate f) {
        fates.remove(id);
        fates.put(id, f);
        if (fates.size() > 400) {
            var i = fates.keySet().iterator();
            i.next();
            i.remove();
        }
    }

    private String rand(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append("0123456789abcdefghijklmnopqrstuvwxyz".charAt(rnd.nextInt(36)));
        return sb.toString();
    }
}
