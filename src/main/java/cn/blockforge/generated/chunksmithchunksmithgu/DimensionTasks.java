package cn.blockforge.generated.chunksmithchunksmithgu;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** 从前置的系统回报按维度保存进度；没任务与自然完成不是一回事。 */
public final class DimensionTasks {
    private static final String WORLD = "([a-z0-9_.-]+:[a-z0-9_./-]+)";
    private static final Pattern UPDATE = Pattern.compile(
            "^(?:Task (running|finished) for |任务(运行于世界|结束于) )" + WORLD + "[.。]\\s*"
            + "(?:Processed: |处理了 )([\\d,]+)\\s*(?:chunks|个区块)\\s*\\(([\\d]+(?:[.,]\\d+)?)%\\)(.*)");
    private static final Pattern CHANGE = Pattern.compile(
            "^(?:Task (paused for|stopped for|continuing for|cancelled for|started in|already started for) "
            + "|任务(暂停了|暂停于|持续了|取消于|开始于模式|已经持续了) )" + WORLD + "(?:[.。!！](?=\\s|$)|(?=\\s|$))");
    private static final Pattern SMITH_START = Pattern.compile("^在 " + WORLD + " 中，.*生成任务已开始。$");
    private static final Pattern RATE = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(?:cps|区块/秒)");
    private static final Pattern TIME = Pattern.compile("(\\d{1,9}):(\\d{2}):(\\d{2})");
    private static final Map<String, Snapshot> TASKS = new HashMap<>();
    private static final Pattern CURRENT = Pattern.compile("(?:Current|当前区块进度)[:：]\\s*(-?\\d+)\\s*[,，]\\s*(-?\\d+)(?=\\s*(?:$|--))");
    private static final long LIVE_GRACE_MS = 10_000;
    private static final Map<String, Long> LAST_LIVE = new HashMap<>();
    private static final Map<String, Position> POSITIONS = new HashMap<>();
    private static final Map<String, SpeedHistory> SPEEDS = new HashMap<>();
    private static String selected;

    public record Position(int x, int z) {}

    public static Position position(String world) { return POSITIONS.get(world); }
    public static SpeedHistory speedHistory(String world) { return SPEEDS.get(world); }

    private record Snapshot(PanelState.Task state, double percent, long processed, long total, double rate,
                            long eta, long elapsed, long started, String raw) {}

    private DimensionTasks() {}
    static void reset() { TASKS.clear(); POSITIONS.clear(); SPEEDS.clear(); LAST_LIVE.clear(); selected = null; }

    public static void select(String world) {
        if (world.equals(selected)) return;
        selected = world;
        PanelState.clearTask();
        display();
    }

    public static void clearSelected() {
        TASKS.remove(selected);
        POSITIONS.remove(selected);
        SPEEDS.remove(selected);
        LAST_LIVE.remove(selected);
        display();
    }

    public static boolean hasRunning() {
        return TASKS.values().stream().anyMatch(s -> s.state == PanelState.Task.RUNNING);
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

    static boolean acceptLive(String text, Collection<String> worlds) {
        return accept(text, text, worlds, () -> {}, true);
    }

    static boolean accept(String body, String raw, Collection<String> worlds, Runnable onCompletion) {
        return accept(body, raw, worlds, onCompletion, false);
    }

    private static boolean accept(String body, String raw, Collection<String> worlds, Runnable onCompletion, boolean live) {
        var m = UPDATE.matcher(body);
        if (m.matches()) {
            String world = m.group(3);
            if (!worlds.contains(world)) return false;
            try {
                boolean done = "finished".equals(m.group(1)) || "结束于".equals(m.group(2));
                long processed = Long.parseLong(m.group(4).replace(",", ""));
                double pct = Math.clamp(Double.parseDouble(m.group(5).replace(',', '.')), 0, 100);
                long total = done ? processed : pct > 0 ? Math.max(processed, Math.round(processed * 100 / pct)) : -1;
                var r = RATE.matcher(m.group(6));
                double rate = r.find() ? Double.parseDouble(r.group(1).replace(',', '.')) : -1;
                var t = TIME.matcher(m.group(6));
                long ms = t.find() ? (Long.parseLong(t.group(1)) * 3600 + Long.parseLong(t.group(2)) * 60 + Long.parseLong(t.group(3))) * 1000 : -1;
                var old = TASKS.get(world);
                if (done && old != null && old.state == PanelState.Task.DONE) return true;
                if (live && done) return false;
                long now = System.currentTimeMillis();
                if (!done && !live && recentLive(world, now) && old != null && processed <= old.processed) return true;
                if (live) LAST_LIVE.put(world, now);
                long start = old != null && (old.state == PanelState.Task.RUNNING || old.state == PanelState.Task.PAUSED)
                        ? old.started : now;
                var at = CURRENT.matcher(m.group(6));
                if (!done && at.find()) {
                    long x = Long.parseLong(at.group(1)), z = Long.parseLong(at.group(2));
                    if (x >= -1_875_000 && x <= 1_875_000 && z >= -1_875_000 && z <= 1_875_000)
                        POSITIONS.put(world, new Position((int) x, (int) z));
                } else if (!done) {
                    POSITIONS.remove(world);
                }
                if (!done && rate >= 0) SPEEDS.computeIfAbsent(world, key -> new SpeedHistory()).add(now, rate);
                put(world, new Snapshot(done ? PanelState.Task.DONE : PanelState.Task.RUNNING, done ? 100 : pct,
                        processed, total, rate >= 0 ? rate : done && old != null ? old.rate : -1,
                        done ? 0 : ms, done ? ms : -1, start, raw));
                // 只有确切的完成回报才触发，切维度、取消或查不到任务都不响。
                if (done) onCompletion.run();
                return true;
            } catch (NumberFormatException ignored) { return false; }
        }
        if (live) return false;
        m = SMITH_START.matcher(body);
        if (m.matches() && worlds.contains(m.group(1))) {
            put(m.group(1), empty(PanelState.Task.RUNNING, raw));
            return true;
        }
        m = CHANGE.matcher(body);
        if (m.find()) {
            // 部分维度名本身可包含句号，只有在完整名字不匹配时才去掉回包的句号。
            String world = m.group(3);
            if (!worlds.contains(world) && world.endsWith(".")) world = world.substring(0, world.length() - 1);
            if (!worlds.contains(world)) return false;
            String change = m.group(1) != null ? m.group(1) : m.group(2);
            var old = TASKS.get(world);
            switch (change) {
                case "cancelled for", "取消于" -> put(world, empty(PanelState.Task.NONE, raw));
                case "paused for", "暂停了" -> put(world, withState(old, PanelState.Task.PAUSED, raw));
                case "stopped for", "暂停于" -> {
                    if (old == null || old.state != PanelState.Task.NONE && old.state != PanelState.Task.DONE
                            && old.state != PanelState.Task.PAUSED) put(world, withState(old, PanelState.Task.STOPPED, raw));
                }
                case "started in", "开始于模式" -> put(world, empty(PanelState.Task.RUNNING, raw));
                default -> put(world, withState(old, PanelState.Task.RUNNING, raw));
            }
            return true;
        }
        if (body.equals("No tasks running.") || body.equals("没有在运行的任务。")) {
            TASKS.replaceAll((world, s) -> {
                if (s.state != PanelState.Task.RUNNING || recentLive(world, System.currentTimeMillis())) return s;
                POSITIONS.remove(world);
                if (SPEEDS.containsKey(world)) SPEEDS.get(world).breakLine();
                return withState(s, PanelState.Task.STOPPED, raw);
            });
            display();
            return true;
        }
        return false;
    }

    private static Snapshot empty(PanelState.Task state, String raw) {
        return new Snapshot(state, -1, -1, -1, -1, -1, -1, System.currentTimeMillis(), raw);
    }

    private static Snapshot withState(Snapshot old, PanelState.Task state, String raw) {
        if (old == null || old.state == PanelState.Task.NONE || old.state == PanelState.Task.DONE) return empty(state, raw);
        long elapsed = old.elapsed >= 0 ? old.elapsed : System.currentTimeMillis() - old.started;
        return new Snapshot(state, old.percent, old.processed, old.total, -1, -1,
                state == PanelState.Task.RUNNING ? -1 : elapsed, System.currentTimeMillis() - elapsed, raw);
    }

    private static boolean recentLive(String world, long now) {
        Long last = LAST_LIVE.get(world);
        return last != null && now - last < LIVE_GRACE_MS;
    }

    private static void put(String world, Snapshot snapshot) {
        TASKS.put(world, snapshot);
        if (snapshot.state != PanelState.Task.RUNNING || snapshot.processed < 0) LAST_LIVE.remove(world);
        if (snapshot.state != PanelState.Task.RUNNING) {
            POSITIONS.remove(world);
            if (snapshot.state == PanelState.Task.NONE) SPEEDS.remove(world);
            else if (SPEEDS.containsKey(world)) SPEEDS.get(world).breakLine();
        } else if (snapshot.processed < 0 && snapshot.rate < 0) {
            POSITIONS.remove(world);
            SPEEDS.remove(world);
        }
        if (world.equals(selected)) display();
    }
}
