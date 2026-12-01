package cn.blockforge.generated.chunksmithchunksmithgu;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

import java.util.List;
import java.util.Locale;

/**
 * 指令执行器：统一走玩家聊天指令通道（单人=本城内服，多人=服务器校验权限），
 * 执行前记入面板日志。
 *
 * <p>三个安全机制：</p>
 * <ul>
 *   <li><b>set 备份等确认</b>：发 {@code /cs set} 只挂 pending，服务端回
 *       “Set key to value” 才写入备份历史（由 {@link LogCapture} 驱动 {@link #confirmSet}）；
 *       出错回包会作废 pending（{@link #failPending}），不会把没生效的改动记成备份；
 *       超时没人确认也会写日志说明这次没记备份。</li>
 *   <li>生成与清理共用同一条指令队列，每个范围设置收到成功回复后才继续。</li>
 *   <li>范围设置被拒绝、超时或断开连接时，丢弃队列中的后续指令。</li>
 * </ul>
 */
public final class CommandRunner {

    /** 挂在等待服务端确认的 set 改动。 */
    private static volatile PendingSet pendingSet;
    /** 客户端线程上的范围执行队列，生成和清理互斥。 */
    private static PendingSeq pendingSequence;

    private static final class PendingSet {
        final String key, value; final boolean rollback; final long sentMs;
        /** 回滚挂账对应的、已从历史弹出的记录：服务端明确报错时放回去（报告 P2-3）。 */
        PanelState.SetRec restoreOnFail;
        PendingSet(String k, String v, boolean r) { key = k; value = v; rollback = r; sentMs = System.currentTimeMillis(); }
    }

    private static final class PendingSeq {
        final List<String> lines;
        final boolean trim;
        final String root;
        final ClientPacketListener connection;
        int nextLine;
        int awaiting;
        long sentAt;
        String sentLine;

        PendingSeq(List<String> lines, boolean trim, ClientPacketListener connection) {
            this.lines = List.copyOf(lines);
            this.trim = trim;
            this.root = PrereqStatus.rootCommand;
            this.connection = connection;
        }
    }

    private static final long SELECTION_TIMEOUT_NS = 10_000_000_000L;
    /** set 确认等待上限，超时后丢弃 pending（并写日志），避免旧回包对错位。 */
    private static final long SET_PENDING_MS = 10_000;

    private CommandRunner() {
    }

    public static boolean send(String cmd) {
        return send(cmd, true);
    }

    /**
     * 面板自动轮询用的发送：指令照样执行，但不写进日志页。
     *
     * <p>进度自动刷新默认 5 秒一次，以前每次 {@code /cs progress} 都记一条 CMD，
     * 任务跑十几分钟日志页就被同一行刷满，真正的服务端回包反而看不见
     * （用户反馈「日志全变成了指令」）。手动点“刷新进度”仍然会记。</p>
     */
    public static boolean sendQuiet(String cmd) {
        return send(cmd, false);
    }

    private static boolean send(String cmd, boolean logIt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return false;
        mc.getConnection().sendCommand(cmd);
        if (logIt) PanelState.log(PanelState.Level.CMD, "/ " + cmd);
        PanelState.lastCommandSentMs = System.currentTimeMillis();
        String[] parts = cmd.split("\\s+");
        // /cs set —— 不立刻记备份，等服务端 “Set key to value” 确认回包（见 confirmSet）
        if (parts.length >= 4 && parts[0].equals(PrereqStatus.rootCommand) && parts[1].equals("set")) {
            pendingSet = new PendingSet(parts[2], parts[3], false);
        }
        // 粗略状态机：start 后立即进入“运行中”给按钮反馈；
        // pause/continue/cancel 不再乐观改状态——以聊天回包为准（解析器会按
        // “Task paused / running / cancelled” 推进状态），发送失败或被拒不会把 UI 带歪。
        if (parts.length >= 2) {
            switch (parts[1]) {
                case "start", "forcestart" -> {
                    PanelState.task = PanelState.Task.RUNNING;
                    PanelState.startedAtMs = System.currentTimeMillis();
                    PanelState.elapsedMs = -1;
                    PanelState.etaMs = -1;
                    PanelState.completeFlashUntilMs = 0;
                    PanelState.percent = 0;
                    PanelState.processed = -1;
                    PanelState.total = -1;
                    PanelState.rate = -1;
                    PanelState.taskRawStatus = "";
                    PanelState.errors = 0; PanelState.warnings = 0;
                }
                default -> { }
            }
        }
        return true;
    }

    public static boolean beginTrimSequence(List<String> lines) {
        return beginSequence(lines, true);
    }

    public static boolean beginStartSequence(List<String> lines) {
        return beginSequence(lines, false);
    }

    private static boolean beginSequence(List<String> lines, boolean trim) {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener connection = mc.getConnection();
        if (pendingSequence != null || mc.player == null || connection == null || lines.isEmpty()) return false;
        pendingSequence = new PendingSeq(lines, trim, connection);
        advanceSequence();
        return true;
    }

    public static boolean isTrimPending() {
        return pendingSequence != null && pendingSequence.trim;
    }

    public static boolean isStartPending() {
        return pendingSequence != null && !pendingSequence.trim;
    }

    public static void cancelTrimPending(String reason) {
        if (isTrimPending()) cancelSequence(reason);
    }

    public static void cancelStartPending(String reason) {
        if (isStartPending()) cancelSequence(reason);
    }

    private static void cancelSequence(String reason) {
        PendingSeq sequence = pendingSequence;
        if (sequence == null) return;
        pendingSequence = null;
        PanelState.log(PanelState.Level.WARN, (sequence.trim ? "清理已中止：" : "启动已中止：") + reason);
        if (sequence.sentLine != null) PanelState.log(PanelState.Level.INFO, "/ " + sequence.sentLine);
    }

    public static void tick() {
        advanceSequence();
        // set 确认超时不再静默丢弃（报告 P1-7）：明确告诉用户这次结果，别让人以为有备份
        PendingSet ps = pendingSet;
        if (ps != null && System.currentTimeMillis() - ps.sentMs > SET_PENDING_MS) {
            pendingSet = null;
            if (ps.rollback) {
                // 回滚超时：弹出的那条备份记录以前就这么没了，日志却让用户“重新点回滚”——
                // 已经没得点。现在原样放回历史：回滚只是把同一个值再设一遍，重复点击无害，
                // 比自己把备份弄丢稳。
                if (ps.restoreOnFail != null) PanelState.restoreRollback(ps.restoreOnFail);
                PanelState.log(PanelState.Level.WARN,
                        "回滚确认超时：" + ps.key + " = " + ps.value
                                + "（指令可能已经生效；备份记录已放回，可以再点一次回滚）");
            } else {
                PanelState.log(PanelState.Level.WARN,
                        "set 确认超时，未记录备份：" + ps.key + " = " + ps.value
                                + "（改动可能已生效，但面板无法确认，这条不能回滚）");
            }
        }
    }

    private static void advanceSequence() {
        PendingSeq sequence = pendingSequence;
        if (sequence == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() != sequence.connection) {
            cancelSequence("连接已断开");
            return;
        }
        if (sequence.awaiting != 0) {
            if (selectionTimedOut(sequence)) cancelSequence("等待范围设置确认超时，请查看日志");
            return;
        }
        if (sequence.nextLine >= sequence.lines.size()) {
            pendingSequence = null;
            return;
        }

        String line = sequence.lines.get(sequence.nextLine++);
        String[] args = line.split("\\s+", 3);
        sequence.awaiting = args.length >= 2 && args[0].equals(sequence.root)
                ? SelectionReply.expected(args[1].toLowerCase(Locale.ROOT)) : 0;
        sequence.sentAt = System.nanoTime();
        sequence.sentLine = line;
        if (!send(line)) {
            cancelSequence("连接已断开");
        } else if (sequence.awaiting == 0 && sequence.nextLine == sequence.lines.size()) {
            pendingSequence = null;
        }
    }

    private static boolean selectionTimedOut(PendingSeq sequence) {
        return System.nanoTime() - sequence.sentAt >= SELECTION_TIMEOUT_NS;
    }

    /** 聊天事件只标记回包，下一次客户端 tick 再发送后续指令。 */
    public static void acceptSelectionReply(int reply) {
        PendingSeq sequence = pendingSequence;
        if (sequence == null || sequence.awaiting == 0) return;
        if (selectionTimedOut(sequence)) {
            cancelSequence("等待范围设置确认超时，请查看日志");
            return;
        }
        sequence.awaiting &= ~reply;
    }

    // ==================== set 备份确认 ====================

    /** 面板“回滚”专用：发 cs set 恢复旧值，但确认成功后不再记新备份（记录已弹出）。
     *  popped 是刚从历史里弹出的记录：服务端明确报错或确认超时都会放回去（重复回滚无害）。 */
    public static boolean sendRollbackSet(String key, String value, PanelState.SetRec popped) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return false;
        mc.getConnection().sendCommand(PrereqStatus.rootCommand + " set " + key + " " + value);
        PanelState.log(PanelState.Level.CMD, "/ " + PrereqStatus.rootCommand + " set " + key + " " + value);
        PanelState.lastCommandSentMs = System.currentTimeMillis();
        pendingSet = new PendingSet(key, value, true);
        pendingSet.restoreOnFail = popped;
        return true;
    }

    /** LogCapture 解析到 “Set key to value” 时调用：只有对得上 pending 的改动才记入备份。 */
    public static void confirmSet(String key, String value) {
        PendingSet ps = pendingSet;
        if (ps == null) return;   // 面板外的 set，不猜旧值、不记备份
        if (System.currentTimeMillis() - ps.sentMs > SET_PENDING_MS) { pendingSet = null; return; }
        // 回包结尾带句号（英文 “.” / 中文 “。”），有时还带引号，先归一化再比
        key = trimPunct(key);
        value = trimPunct(value);
        if (!ps.key.equalsIgnoreCase(key) || !ps.value.equals(value)) return;
        pendingSet = null;
        if (ps.rollback) {
            PanelState.log(PanelState.Level.OK, "回滚已被服务端确认：" + key + " = " + value);
        } else {
            PanelState.recordSetConfirmed(key, value);
        }
    }

    /**
     * 去掉回包两侧的标点/引号。
     *
     * <p>服务端的 format_set 是 {@code "<key> is now <value>."}——带句号。以前拿
     * “false.” 去跟面板挂着的 “false” 比，永远不相等，等于 set 备份一条都记不上，
     * 回滚也就永远没有东西可回。中文回包还会带 “。” 和引号。</p>
     */
    private static String trimPunct(String s) {
        if (s == null) return "";
        String t = s.trim();
        String punct = "\"'“”‘’，,。.；;：:、!！?？";
        int start = 0, end = t.length();
        while (start < end && punct.indexOf(t.charAt(start)) >= 0) start++;
        while (end > start && punct.indexOf(t.charAt(end - 1)) >= 0) end--;
        return t.substring(start, end);
    }

    /** 服务端回了错误：作废挂着的 set 备份、清理计划与启动计划。 */
    public static void failPending() {
        PendingSet ps = pendingSet;
        if (ps != null && System.currentTimeMillis() - ps.sentMs <= SET_PENDING_MS) {
            pendingSet = null;
            if (ps.rollback && ps.restoreOnFail != null) {
                // 回滚被服务端明确拒绝：刚弹出的备份记录原样放回，别让人以为还能回滚
                PanelState.restoreRollback(ps.restoreOnFail);
                PanelState.log(PanelState.Level.WARN, "回滚未生效，备份记录已放回历史：" + ps.key);
            } else {
                PanelState.log(PanelState.Level.WARN, "设置未生效，不计入备份：" + ps.key + " = " + ps.value);
            }
        }
        cancelSequence("服务端拒绝了指令，请查看日志");
    }

    /** 复制文本到系统剪贴板。 */
    public static void copy(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.keyboardHandler.setClipboard(text);
    }
}
