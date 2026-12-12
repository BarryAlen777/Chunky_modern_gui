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
    private static final Map<String, Snapshot> TASKS = new HashMap<>();
    private static String selected;
    private static long pollStarted;
    private static final Set<String> reported = new HashSet<>();

    private record Snapshot(PanelState.Task state, double percent, long processed, long total, double rate,
                            long eta, long elapsed, long started, String raw) {}

    private ChunkyTasks() {}

    public static void reset() { TASKS.clear(); selected = null; pollStarted = 0; reported.clear(); }

    static void pollSent() {
        tick();
        if (pollStarted != 0) return;
        reported.clear();
        pollStarted = System.currentTimeMillis();
    }

    static void tick() {
        if (pollStarted == 0 || System.currentTimeMillis() - pollStarted < 1800) return;
        // 必须实际收到这一轮的至少一条进度，才能说其他维度没在列表中。
        if (!reported.isEmpty()) {
            TASKS.replaceAll((world, s) -> s.state == PanelState.Task.RUNNING && !reported.contains(world)
                    ? withState(s, PanelState.Task.STOPPED, "该维度未出现在最新进度列表中") : s);
            display();
        }
        pollStarted = 0;
        reported.clear();
    }

    public static void select(String world) {
        if (world.equals(selected)) return;
        selected = world;
        display();
    }

    public static void clearSelected() {
        TASKS.remove(selected);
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

    static boolean accept(String text, Collection<String> worlds) {
        Matcher m = UPDATE.matcher(text);
        if (m.find()) {
            String world = m.group(3);
            if (!worlds.contains(world)) return true;
            boolean done = "finished".equals(m.group(1)) || "结束于".equals(m.group(2));
            long processed = Long.parseLong(m.group(4).replace(",", ""));
            if (pollStarted != 0) reported.add(world);
            double pct = Double.parseDouble(m.group(5).replace(',', '.'));
            long total = done ? processed : pct > 0 ? Math.max(processed, Math.round(processed * 100 / pct)) : -1;
            Matcher r = RATE.matcher(m.group(6));
            double rate = r.find() ? Double.parseDouble(r.group(1).replace(',', '.')) : -1;
            Matcher t = TIME.matcher(m.group(6));
            long ms = t.find() ? (Long.parseLong(t.group(1)) * 3600 + Long.parseLong(t.group(2)) * 60 + Long.parseLong(t.group(3))) * 1000 : -1;
            Snapshot old = TASKS.get(world);
            long start = old != null && (old.state == PanelState.Task.RUNNING || old.state == PanelState.Task.PAUSED)
                    ? old.started : System.currentTimeMillis();
            put(world, new Snapshot(done ? PanelState.Task.DONE : PanelState.Task.RUNNING, done ? 100 : pct,
                    processed, total, rate >= 0 ? rate : done && old != null ? old.rate : -1,
                    done ? 0 : ms, done ? ms : -1, start, text));
            return true;
        }
        m = SMITH_START_ZH.matcher(text);
        if (m.find()) {
            String world = m.group(1);
            if (worlds.contains(world)) put(world, empty(PanelState.Task.RUNNING, text));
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
                case "started in", "开始于模式" -> put(world, empty(PanelState.Task.RUNNING, text));
                default -> put(world, withState(old, PanelState.Task.RUNNING, text));
            }
            return true;
        }
        if (text.endsWith("No tasks running.") || text.endsWith("没有在运行的任务。")) {
            // Chunky 1.3.146 只向控制台播报自然完成。无运行任务不是完成证据。
            TASKS.replaceAll((world, s) -> s.state == PanelState.Task.RUNNING
                    ? withState(s, PanelState.Task.STOPPED, text) : s);
            if (!TASKS.containsKey(selected) && selected != null) put(selected, empty(PanelState.Task.NONE, text));
            display();
            return true;
        }
        return false;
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
        TASKS.put(world, snapshot);
        if (world.equals(selected)) display();
    }
}
