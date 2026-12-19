package cn.blockforge.generated.chunksmithchunksmithgu;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Chunky 的进度逐维度保存；停止和完成是两种不同的服务端回报。 */
public final class ChunkyTasks {
    private static final Pattern UPDATE = Pattern.compile(
            "(?:Task (running|finished) for |任务(运行于世界|结束于) )([a-z0-9_.-]+:[a-z0-9_./-]+)[.。]\\s*"
            + "(?:Processed: |处理了 )([\\d,]+)\\s*(?:chunks|个区块)\\s*\\(([\\d.,]+)%\\)(.*)");
    private static final Pattern CHANGE = Pattern.compile(
            "(?:Task (paused for|stopped for|continuing for|cancelled for|started in|already started for) "
            + "|任务(暂停了|暂停于|持续了|取消于|开始于模式|已经持续了) )([a-z0-9_.-]+:[a-z0-9_./-]+?)(?:[.。!！](?=\\s|$)|(?=\\s|$))");
    private static final Pattern SMITH_START_ZH = Pattern.compile("在 ([a-z0-9_.-]+:[a-z0-9_./-]+) 中，.*生成任务已开始。");
    private static final Pattern RATE = Pattern.compile("([\\d.,]+)\\s*(?:cps|区块/秒)");
    private static final Pattern TIME = Pattern.compile("(\\d+):(\\d{2}):(\\d{2})");
    private static final Pattern CURRENT = Pattern.compile("(?:Current|当前区块进度)[:：]\\s*(-?\\d+)\\s*[,，]\\s*(-?\\d+)\\s*$");
    public record Position(int x, int z) {}
    private static final Map<String, Position> POSITIONS = new HashMap<>();
    private static final Map<String, Snapshot> TASKS = new HashMap<>();
    private static final Map<String, SpeedHistory> SPEEDS = new HashMap<>();

    public static SpeedHistory speedHistory(String world) { return SPEEDS.get(world); }
    private static final long POLL_WINDOW_MS = 1800;
    private static final long MISSING_GRACE_MS = 10_000;
    private static String selected;
    private static long pollStarted;
    private static boolean listReceived;
    private static String emptyReply;
    private static final Set<String> reported = new HashSet<>();
    private static final Map<String, Long> FIRST_MISS = new HashMap<>();
    private static final Map<String, Long> LAST_LIVE = new HashMap<>();

    private record Snapshot(PanelState.Task state, double percent, long processed, long total, double rate,
                            long eta, long elapsed, long started, String raw) {}

    private ChunkyTasks() {}

    public static void reset() {
        TASKS.clear(); POSITIONS.clear(); SPEEDS.clear(); FIRST_MISS.clear(); LAST_LIVE.clear();
        selected = null;
        clearPoll();
    }

    private static void clearPoll() {
        pollStarted = 0;
        listReceived = false;
        emptyReply = null;
        reported.clear();
    }

    public static Position position(String world) {
        var snapshot = TASKS.get(world);
        return snapshot != null && (snapshot.state == PanelState.Task.RUNNING || snapshot.state == PanelState.Task.PAUSED)
                ? POSITIONS.get(world) : null;
    }

    static void pollSent() { pollSent(System.currentTimeMillis()); }

    static void pollSent(long now) {
        tick(now);
        if (pollStarted == 0) pollStarted = now;
    }

    static void tick() { tick(System.currentTimeMillis()); }

    static void tick(long now) {
        if (pollStarted == 0 || now - pollStarted < POLL_WINDOW_MS) return;
        // 没有回包不等于空列表；同一轮的多条空回复也只算一次。
        if (listReceived || emptyReply != null) {
            String raw = emptyReply != null ? emptyReply : "该维度未出现在最新进度列表中";
            TASKS.replaceAll((world, s) -> {
                if (s.state != PanelState.Task.RUNNING || reported.contains(world)) return s;
                Long lastLive = LAST_LIVE.get(world);
                if (lastLive != null && now - lastLive < MISSING_GRACE_MS) return s;
                long first = FIRST_MISS.computeIfAbsent(world, ignored -> now);
                if (now - first < MISSING_GRACE_MS) return s;
                var history = SPEEDS.get(world);
                if (history != null) history.breakLine();
                return withState(s, PanelState.Task.STOPPED, raw);
            });
            display();
        } else {
            FIRST_MISS.clear();
        }
        clearPoll();
    }

    public static void select(String world) {
        if (world.equals(selected)) return;
        selected = world;
        display();
    }

    public static void clearSelected() {
        TASKS.remove(selected);
        FIRST_MISS.remove(selected);
        POSITIONS.remove(selected);
        SPEEDS.remove(selected);
        display();
    }

    private static void display() {
        var s = TASKS.get(selected);
        if (s == null) { PanelState.clearTask(); return; }
        if (PanelState.task != PanelState.Task.DONE && s.state == PanelState.Task.DONE)
            PanelState.completeFlashUntilMs = System.currentTimeMillis() + 2500;
        PanelState.task = s.state;
        PanelState.percent = s.percent;
        PanelState.processed = s.processed;
        PanelState.total = s.total;
        PanelState.rate = s.rate;
        PanelState.etaMs = s.eta;
        PanelState.elapsedMs = s.elapsed;
        PanelState.startedAtMs = s.started;
        PanelState.taskRawStatus = s.raw;
    }

    static boolean reportsRunning(String lower, String world) {
        return lower.startsWith("[chunky] task running for " + world + ". processed:")
                || lower.startsWith("[chunky] 任务运行于世界 " + world + "。 处理了")
                || lower.equals("[chunky] task already started for " + world + "!")
                || lower.equals("[chunky] 任务已经持续了 " + world + "!");
    }

    static void savedTaskFound(String world, String raw) {
        Snapshot old = TASKS.get(world);
        put(world, old == null || old.state == PanelState.Task.NONE || old.state == PanelState.Task.DONE
                ? new Snapshot(PanelState.Task.PAUSED, -1, -1, -1, -1, -1, 0, 0, raw)
                : withState(old, PanelState.Task.PAUSED, raw));
    }

    static boolean accept(String text, Collection<String> worlds) {
        return accept(text, worlds, System.currentTimeMillis());
    }

    static boolean accept(String text, Collection<String> worlds, long now) {
        return accept(text, worlds, now, () -> {});
    }

    static boolean accept(String text, Collection<String> worlds, long now, Runnable onCompletion) {
        tick(now);
        Matcher m = UPDATE.matcher(text);
        if (m.find()) {
            if (pollStarted != 0) listReceived = true;
            String world = m.group(3);
            if (!worlds.contains(world)) return true;
            boolean done = "finished".equals(m.group(1)) || "结束于".equals(m.group(2));
            long processed = Long.parseLong(m.group(4).replace(",", ""));
            double pct = Double.parseDouble(m.group(5).replace(',', '.'));
            Matcher r = RATE.matcher(m.group(6));
            double rate = r.find() ? Double.parseDouble(r.group(1).replace(',', '.')) : -1;
            Matcher t = TIME.matcher(m.group(6));
            long ms = t.find() ? (Long.parseLong(t.group(1)) * 3600 + Long.parseLong(t.group(2)) * 60 + Long.parseLong(t.group(3))) * 1000 : -1;
            Matcher at = CURRENT.matcher(m.group(6));
            Position pos = !done && at.find() ? position(Long.parseLong(at.group(1)), Long.parseLong(at.group(2))) : null;
            Snapshot before = TASKS.get(world);
            update(world, done, processed, pct, rate, ms, pos, text, now, false);
            // 只在收到明确的完成回报时播报；重复回报或切换到已完成的维度不补播。
            if (done && (before == null || before.state != PanelState.Task.DONE)) onCompletion.run();
            return true;
        }
        m = SMITH_START_ZH.matcher(text);
        if (m.find()) {
            String world = m.group(1);
            if (worlds.contains(world)) {
                SPEEDS.remove(world);
                put(world, empty(PanelState.Task.RUNNING, text));
            }
            return true;
        }
        m = CHANGE.matcher(text);
        if (m.find()) {
            String world = m.group(3);
            if (!worlds.contains(world)) return true;
            String change = m.group(1) != null ? m.group(1) : m.group(2);
            Snapshot old = TASKS.get(world);
            switch (change) {
                case "cancelled for", "取消于" -> put(world, empty(PanelState.Task.NONE, text));
                case "paused for", "stopped for", "暂停了", "暂停于" -> {
                    // 某些取消会随后再播报 stopped；不把刚取消的任务重新标为暂停。
                    if (old == null || old.state != PanelState.Task.NONE)
                        put(world, withState(old, PanelState.Task.PAUSED, text));
                }
                case "started in", "开始于模式" -> {
                    SPEEDS.remove(world);
                    put(world, empty(PanelState.Task.RUNNING, text));
                }
                default -> put(world, withState(old, PanelState.Task.RUNNING, text));
            }
            return true;
        }
        if (text.endsWith("No tasks running.") || text.endsWith("没有在运行的任务。")) {
            // 无维度、无任务编号：只能作为本轮轮询的弱证据，不能立刻推翻已有进度。
            if (pollStarted != 0) emptyReply = text;
            if (selected != null && !TASKS.containsKey(selected)) put(selected, empty(PanelState.Task.NONE, text));
            return true;
        }
        return false;
    }

    public static void acceptLive(ChunkyCompletion.Progress progress, Collection<String> worlds) {
        acceptLive(progress, worlds, System.currentTimeMillis());
    }

    static void acceptLive(ChunkyCompletion.Progress p, Collection<String> worlds, long now) {
        if (!worlds.contains(p.world()) || p.chunks() < 0 || !Double.isFinite(p.percent())) return;
        double pct = Math.max(0, Math.min(p.percent(), 100));
        double rate = Double.isFinite(p.rate()) && p.rate() >= 0 ? p.rate() : -1;
        long ms = (p.hours() * 3600 + p.minutes() * 60 + p.seconds()) * 1000;
        update(p.world(), false, p.chunks(), pct, rate, ms, position(p.x(), p.z()), p.feedback(), now, true);
        tick(now);
    }

    private static Position position(long x, long z) {
        return x >= -1_875_000 && x <= 1_875_000 && z >= -1_875_000 && z <= 1_875_000
                ? new Position((int) x, (int) z) : null;
    }

    private static void update(String world, boolean done, long processed, double pct, double rate, long ms,
                               Position pos, String text, long now, boolean live) {
        Snapshot old = TASKS.get(world);
        if (pollStarted != 0) reported.add(world);
        FIRST_MISS.remove(world);
        Long lastLive = LAST_LIVE.get(world);
        // 两条来源可能交错；拿到实时读数后，短时间内不让较旧的聊天数字倒拨进度。
        if (!live && !done && lastLive != null && now - lastLive < MISSING_GRACE_MS
                && old != null && old.state == PanelState.Task.RUNNING && processed <= old.processed) return;
        if (live && !done) LAST_LIVE.put(world, now);
        if (!done && pos != null) POSITIONS.put(world, pos);
        boolean sameTask = old != null && (done && old.state == PanelState.Task.DONE && processed == old.processed
                || (old.state == PanelState.Task.RUNNING || old.state == PanelState.Task.PAUSED || old.state == PanelState.Task.STOPPED)
                && (old.processed < 0 || processed >= old.processed || done));
        if (!sameTask) SPEEDS.remove(world);
        if (!done && rate >= 0) SPEEDS.computeIfAbsent(world, ignored -> new SpeedHistory()).add(now, rate);
        long start = sameTask ? old.started : now;
        long total = done ? processed : pct > 0 ? Math.max(processed, Math.round(processed * 100 / pct)) : -1;
        put(world, new Snapshot(done ? PanelState.Task.DONE : PanelState.Task.RUNNING, done ? 100 : pct,
                processed, total, rate >= 0 ? rate : done && old != null ? old.rate : -1,
                done ? 0 : ms, done ? ms : -1, start, text));
    }

    private static Snapshot empty(PanelState.Task state, String raw) {
        return new Snapshot(state, -1, -1, -1, -1, -1, -1, System.currentTimeMillis(), raw);
    }

    private static Snapshot withState(Snapshot old, PanelState.Task state, String raw) {
        if (old == null || old.state == PanelState.Task.NONE || old.state == PanelState.Task.DONE)
            return empty(state, raw);
        long elapsed = old.elapsed >= 0 ? old.elapsed : System.currentTimeMillis() - old.started;
        return new Snapshot(state, old.percent, old.processed, old.total, -1, -1,
                state == PanelState.Task.RUNNING ? -1 : elapsed, System.currentTimeMillis() - elapsed, raw);
    }

    private static void put(String world, Snapshot snapshot) {
        FIRST_MISS.remove(world);
        if (snapshot.state != PanelState.Task.RUNNING || snapshot.processed < 0) LAST_LIVE.remove(world);
        if (pollStarted != 0 && snapshot.state == PanelState.Task.RUNNING) reported.add(world);
        Snapshot old = TASKS.put(world, snapshot);
        if (snapshot.state == PanelState.Task.NONE) SPEEDS.remove(world);
        else if (snapshot.state == PanelState.Task.PAUSED && old != null && old.state == PanelState.Task.RUNNING) {
            var history = SPEEDS.get(world);
            if (history != null) history.breakLine();
        }
        if (snapshot.state == PanelState.Task.NONE || snapshot.state == PanelState.Task.DONE || snapshot.processed < 0)
            POSITIONS.remove(world);
        if (world.equals(selected)) display();
    }
}
