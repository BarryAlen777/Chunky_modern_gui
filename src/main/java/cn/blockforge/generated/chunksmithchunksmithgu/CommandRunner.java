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
    public enum StartResult { STARTED, SAVED_TASK, ALREADY_RUNNING, DISK_WARNING, RADIUS_LIMIT, FAILED, TIMEOUT }
    public record StartNotice(StartResult result, String world) {}
    private static StartNotice startNotice;
    private static String trimWorld;
    private static long trimConfirmUntil;

    // confirm 是三个操作共用的指令，须等本次取消的专用回复才允许使用。
    private record PendingCancel(String world, long sentAt, boolean ready) {}
    private static PendingCancel pendingCancel;
    private static final long CANCEL_REPLY_NS = 10_000_000_000L;
    private static final long CANCEL_CONFIRM_NS = 50_000_000_000L;

    static void resetSession() {
        if (pendingSet != null && pendingSet.restoreOnFail != null) PanelState.restoreRollback(pendingSet.restoreOnFail);
        pendingSet = null;
        pendingSequence = null;
        clearStartNotice();
        trimWorld = null;
        trimConfirmUntil = 0;
        clearCancelRequest();
    }

    public static void clearCancelRequest() { pendingCancel = null; }

    public static boolean canConfirmCancel() {
        return pendingCancel != null && pendingCancel.ready && pendingSequence == null
                && PrereqStatus.supports("cancel") && PrereqStatus.supports("confirm")
                && pendingCancel.world.equals(PanelState.world)
                && System.nanoTime() - pendingCancel.sentAt < CANCEL_CONFIRM_NS;
    }

    public static boolean confirmCancel() {
        PrereqStatus.refreshTree();
        return canConfirmCancel() && send(CommandBuilder.command("confirm"));
    }

    static void acceptCancelPrompt() {
        PendingCancel request = pendingCancel;
        if (request != null && !request.ready && request.world.equals(PanelState.world)
                && System.nanoTime() - request.sentAt < CANCEL_REPLY_NS) {
            pendingCancel = new PendingCancel(request.world, request.sentAt, true);
        }
    }

    public static boolean requestTrim() {
        PrereqStatus.refreshTree();
        if (!PanelState.trimConfirmed || pendingSequence != null) return false;
        String request = CommandBuilder.buildTrimRequest();
        if (request == null || !send(request, true, true)) return false;
        clearStartNotice();
        trimWorld = PanelState.world;
        trimConfirmUntil = 0;
        PanelState.trimConfirmed = false;
        return true;
    }

    static void observeManualCommand(String message) {
        String cmd = message.strip();
        if (!cmd.startsWith("/")) return;
        clearCancelRequest();
        clearStartNotice();
        if (pendingSequence != null) cancelSequence("等待期间手动发送了其他指令");
        String[] parts = cmd.substring(1).split("\\s+");
        if (trimWorld != null && parts.length >= 2 && List.of("cs", "chunksmith", "chunky", "cy").contains(parts[0])) {
            if (parts[1].equals("confirm")) trimConfirmUntil = System.currentTimeMillis() + 10_000;
            else if (parts[1].equals("cancel") || parts[1].equals("trim")) trimWorld = null;
        }
    }

    static boolean consumeTrimStart(String body) {
        if (trimWorld == null || System.currentTimeMillis() >= trimConfirmUntil) return false;
        if (!body.startsWith("Task started in " + trimWorld + " for ")
                && !body.startsWith("任务开始于模式 " + trimWorld + " 以间隔 ")
                && !(body.startsWith("在 " + trimWorld + " 中，") && body.endsWith("生成任务已开始。"))) return false;
        trimWorld = null;
        trimConfirmUntil = 0;
        return true;
    }

    private static final class PendingSet {
        final String key, value; final boolean rollback; final long sentMs;
        /** 回滚挂账对应的、已从历史弹出的记录：服务端明确报错时放回去（报告 P2-3）。 */
        PanelState.SetRec restoreOnFail;
        PendingSet(String k, String v, boolean r) { key = k; value = v; rollback = r; sentMs = System.currentTimeMillis(); }
    }

    private static final class PendingSeq {
        final List<String> lines;
        final String root;
        final PrereqStatus.Backend backend;
        final ClientPacketListener connection;
        final String world;
        final boolean replaceSaved;
        int nextLine;
        boolean waitingForStart;
        boolean confirmStart;
        int awaiting;
        long sentAt;
        String sentLine;

        PendingSeq(List<String> lines, ClientPacketListener connection, boolean replaceSaved) {
            this.lines = List.copyOf(lines);
            this.replaceSaved = replaceSaved;
            this.root = PrereqStatus.rootCommand;
            this.backend = PrereqStatus.backend;
            this.connection = connection;
            this.world = lines.getFirst().split("\\s+")[2];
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

    private static boolean send(String cmd, boolean logIt) { return send(cmd, logIt, false); }

    private static boolean send(String cmd, boolean logIt, boolean checkedTrim) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return false;
        PrereqStatus.refreshTree();
        String[] parts = cmd.split("\\s+");
        if (parts.length < 2 || !parts[0].equals(PrereqStatus.rootCommand) || !PrereqStatus.supports(parts[1])) return false;
        String sub = parts[1];
        if (sub.equals("confirm") && !(pendingSequence != null && pendingSequence.confirmStart || canConfirmCancel())
                || sub.equals("trim") && !checkedTrim) return false;
        if (sub.equals("set") && (PrereqStatus.isChunky() || pendingSet != null || parts.length != 4)) return false;
        if (List.of("pause", "continue", "cancel").contains(sub)) {
            if (pendingSequence != null || parts.length != 3 || !CommandBuilder.validWorld(parts[2])) return false;
            if (sub.equals("cancel") && !PrereqStatus.supports("confirm")) return false;
        }
        if (pendingSequence != null && !sub.equals("progress") && !cmd.equals(pendingSequence.sentLine)) return false;
        if (sub.equals("cancel")) pendingCancel = new PendingCancel(parts[2], System.nanoTime(), false);
        else if (!sub.equals("progress")) clearCancelRequest();
        mc.getConnection().sendCommand(cmd);
        if (logIt) PanelState.log(PanelState.Level.CMD, "/" + cmd);
        PanelState.lastCommandSentMs = System.currentTimeMillis();
        if (sub.equals("set")) pendingSet = new PendingSet(parts[2], parts[3], false);
        if (sub.equals("cancel")) trimWorld = null;
        if (List.of("cancel", "continue", "pause").contains(sub)) clearStartNotice();
        return true;
    }

    public static boolean beginStartSequence(List<String> lines, boolean replaceSaved) {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener connection = mc.getConnection();
        PrereqStatus.refreshTree();
        if (pendingSequence != null || mc.player == null || connection == null || CommandBuilder.previewSanityCheck(lines) != null) return false;
        if (replaceSaved && (startNotice == null || startNotice.result != StartResult.SAVED_TASK
                || !startNotice.world.equals(lines.getFirst().split("\\s+")[2]) || !PrereqStatus.supports("confirm"))) return false;
        clearStartNotice();
        clearCancelRequest();
        trimWorld = null;
        trimConfirmUntil = 0;
        pendingSequence = new PendingSeq(lines, connection, replaceSaved);
        advanceSequence();
        return pendingSequence != null;
    }

    public static boolean isStartPending() { return pendingSequence != null; }
    public static StartNotice startNotice() { return startNotice; }
    public static void clearStartNotice() { startNotice = null; }

    public static void cancelStartPending(String reason) {
        if (isStartPending()) cancelSequence(reason);
        clearStartNotice();
    }

    private static void cancelSequence(String reason) {
        PendingSeq sequence = pendingSequence;
        if (sequence == null) return;
        pendingSequence = null;
        PanelState.log(PanelState.Level.WARN, "启动已中止：" + reason);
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
        PrereqStatus.refreshTree();
        if (pendingSequence != sequence) return;
        if (mc.player == null || mc.getConnection() != sequence.connection || sequence.backend != PrereqStatus.backend
                || !sequence.root.equals(PrereqStatus.rootCommand)) {
            cancelSequence("连接或前置已经变化");
            return;
        }
        if (sequence.waitingForStart || sequence.awaiting != 0) {
            if (selectionTimedOut(sequence)) {
                if (sequence.waitingForStart) finishStart(sequence, StartResult.TIMEOUT);
                else {
                    cancelSequence("等待范围设置确认超时，请查看日志");
                    startNotice = new StartNotice(StartResult.FAILED, sequence.world);
                }
            }
            return;
        }
        if (sequence.confirmStart) {
            sequence.sentLine = sequence.root + " confirm";
            sequence.waitingForStart = true;
            sequence.sentAt = System.nanoTime();
            if (!send(sequence.sentLine)) finishStart(sequence, StartResult.FAILED);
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
        sequence.waitingForStart = args.length == 2 && args[1].equals("start");
        sequence.sentAt = System.nanoTime();
        sequence.sentLine = line;
        if (!send(line)) {
            cancelSequence("指令未发送，请检查连接和权限");
            startNotice = new StartNotice(StartResult.FAILED, sequence.world);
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

    /** 只在本次 start 已发出后，接收前置的启动专用回复；普通进度回复不会结束等待。 */
    static boolean acceptStartReply(String body) {
        PendingSeq seq = pendingSequence;
        if (seq == null || !seq.waitingForStart || selectionTimedOut(seq)) return false;
        StartResult result = classifyStartReply(body, seq.world, seq.confirmStart);
        if (result == null) return false;
        if (result == StartResult.SAVED_TASK && seq.replaceSaved && !seq.confirmStart) {
            seq.waitingForStart = false;
            seq.confirmStart = true;
        } else {
            finishStart(seq, result);
        }
        return true;
    }

    static StartResult classifyStartReply(String body, String world, boolean confirming) {
        if (body.startsWith("Task started in " + world + " for ")
                || body.startsWith("任务开始于模式 " + world + " 以间隔 ")
                || body.startsWith("任務在 " + world + " 開始，")
                || body.startsWith("在 " + world + " 中，") && body.endsWith("生成任务已开始。")) return StartResult.STARTED;
        if (body.startsWith("A task was already started for this world.")
                || body.startsWith("该世界已经有一个准备好的") || body.startsWith("這個世界的任務已經開始了。")) return StartResult.SAVED_TASK;
        if (body.equals("Task already started for " + world + "!")
                || body.equals("任务已经持续了 " + world + "!") || body.startsWith(world + " 的任務已經開始")) return StartResult.ALREADY_RUNNING;
        if (body.startsWith("The server only has ") || body.startsWith("服务器仅剩余磁盘空间")
                || body.startsWith("伺服器只剩下 ")) return StartResult.DISK_WARNING;
        if (body.startsWith("Your host has limited the maximum pre-generation radius")
                || body.startsWith("您的主机提供商已将最大预生成的半径限制")
                || body.startsWith("您的主機已將最大預生成範圍")) return StartResult.RADIUS_LIMIT;
        if (confirming && (body.equals("Nothing to confirm!") || body.startsWith("没有什么需要您确认")
                || body.startsWith("沒有什麼需要您確認"))) return StartResult.FAILED;
        return null;
    }

    public static void cancelReplacementOnClose() {
        if (pendingSequence != null && pendingSequence.replaceSaved && !pendingSequence.sentLine.endsWith(" confirm")) {
            cancelSequence("面板已关闭，停止重开任务");
        }
    }

    private static void finishStart(PendingSeq seq, StartResult result) {
        pendingSequence = null;
        startNotice = new StartNotice(result, seq.world);
        if (result == StartResult.TIMEOUT) PanelState.log(PanelState.Level.WARN, "未收到启动结果，请查看任务页或日志");
    }

    // ==================== set 备份确认 ====================

    /** 面板“回滚”专用：发 cs set 恢复旧值，但确认成功后不再记新备份（记录已弹出）。
     *  popped 是刚从历史里弹出的记录：服务端明确报错或确认超时都会放回去（重复回滚无害）。 */
    public static boolean sendRollbackSet(String key, String value, PanelState.SetRec popped) {
        if (!send(CommandBuilder.command("set " + key + " " + value))) return false;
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

    /** 服务端回了错误：作废挂着的备份或任务操作。 */
    public static void failPending() {
        clearCancelRequest();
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
        if (pendingSequence != null) {
            String world = pendingSequence.world;
            cancelSequence("服务端拒绝了指令，请查看日志");
            startNotice = new StartNotice(StartResult.FAILED, world);
        }
    }

    /** 复制文本到系统剪贴板。 */
    public static void copy(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.keyboardHandler.setClipboard(text);
    }
}
