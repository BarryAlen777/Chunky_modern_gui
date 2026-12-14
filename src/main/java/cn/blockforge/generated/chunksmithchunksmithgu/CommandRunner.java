package cn.blockforge.generated.chunksmithchunksmithgu;

import net.minecraft.client.Minecraft;

import java.util.List;
import java.util.HashSet;
import java.util.Set;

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
 *   <li><b>trim 两阶段</b>：清理（trim）不可逆，先把 world/pattern/center/radius 发出去，
 *       等一个短窗口内没有报错回包，才补发 {@code /cs trim}；任何错误都中止后续清理。</li>
 *   <li><b>start 两阶段</b>（与 trim 同一套机制）：生成也先只发范围设置，
 *       未被拒绝才补发启动指令，避免 world/center/radius 被拒后用旧选择启动。</li>
 * </ul>
 */
public final class CommandRunner {

    /** 挂在等待服务端确认的 set 改动。 */
    private static volatile PendingSet pendingSet;
    /** 两阶段清理：非空表示选择已发出、trim 待发。 */
    private static volatile PendingSeq pendingTrim;
    /** 两阶段启动：非空表示范围已发出、start 待发。 */
    private static volatile PendingSeq pendingStart;

    private static final class PendingSet {
        final String key, value; final boolean rollback; final long sentMs;
        /** 回滚挂账对应的、已从历史弹出的记录：服务端明确报错时放回去（报告 P2-3）。 */
        PanelState.SetRec restoreOnFail;
        PendingSet(String k, String v, boolean r) { key = k; value = v; rollback = r; sentMs = System.currentTimeMillis(); }
    }

    /** 通用“两阶段”挂账：设置已发出，等窗口内无错误再补发 finalCmd。 */
    private static final class PendingSeq {
        final String finalCmd;
        final String world = PanelState.world;
        final long sentMs = System.currentTimeMillis();
        final Set<String> awaiting = new HashSet<>();
        PendingSeq(List<String> lines, String cmd) {
            finalCmd = cmd;
            if (PrereqStatus.usesDimensionIds()) for (String line : lines) {
                String sub = line.split("\\s+")[1];
                awaiting.add(sub.equals("spawn") ? "center" : sub);
            }
        }
    }

    private static final long CANCEL_WINDOW_MS = 15_000;
    private record CancelRequest(String root, String world, long sentAt, boolean ready) {}
    private static CancelRequest cancelRequest;
    private static final long START_REPLY_MS = 10_000;
    private static final long START_CONFIRM_MS = 30_000;
    private record StartRequest(String root, String world, long deadline, boolean ready) {}
    private static StartRequest startRequest;

    private static String chunkyTrimWorld;
    private static long chunkyTrimRequestedAt;
    private static long chunkyTrimManualConfirmAt;

    private static void clearChunkyTrimTracking() {
        chunkyTrimWorld = null;
        chunkyTrimRequestedAt = chunkyTrimManualConfirmAt = 0;
    }

    public static void resetSession() {
        if (pendingSet != null && pendingSet.restoreOnFail != null) PanelState.restoreRollback(pendingSet.restoreOnFail);
        pendingSet = null;
        pendingTrim = pendingStart = null;
        clearChunkyTrimTracking();
        discardCancel();
        discardStartChoice();
    }

    public static void discardCancel() { cancelRequest = null; }

    public enum StartStage { NONE, WAITING, CHOICE }

    public static void discardStartChoice() { startRequest = null; }

    public static StartStage startStage(String world) {
        var request = startRequest;
        if (request == null || !PrereqStatus.isChunky() || !request.root.equals(PrereqStatus.rootCommand)
                || !request.world.equals(world) || System.currentTimeMillis() >= request.deadline) return StartStage.NONE;
        return request.ready ? StartStage.CHOICE : StartStage.WAITING;
    }

    public static boolean confirmNewStart(String world) {
        PrereqStatus.refreshTree();
        if (startStage(world) != StartStage.CHOICE || !PrereqStatus.supports("confirm")
                || cancelStage(world) != 0 || isStartPending() || isTrimPending()) return false;
        return sendCheckedConfirm();
    }

    static boolean isStartChoicePrompt(String lower, String prefix, String root) {
        if (!lower.startsWith(prefix)) return false;
        String body = lower.substring(prefix.length()).stripLeading();
        return (body.startsWith("a task was already started for this world.")
                || body.startsWith("该世界已经有一个已开始的预生成任务，")
                || body.startsWith("該世界已經有一個已開始的預生成任務，"))
                && mentionsCommand(body, root, "continue") && mentionsCommand(body, root, "confirm");
    }

    static void trackChunkyStart(String root, String world) {
        clearChunkyTrimTracking();
        startRequest = new StartRequest(root, world, System.currentTimeMillis() + START_REPLY_MS, false);
    }

    /** 只把本面板刚发送的 start 关联到旧任务提示；轮询的“无任务”不能覆盖它。 */
    static void observeStartReply(String text, String lower, String prefix) {
        var request = startRequest;
        StartStage stage = startStage(PanelState.world);
        if (stage == StartStage.NONE || !lower.startsWith(prefix)) return;
        if (isStartChoicePrompt(lower, prefix, request.root)) {
            if (stage == StartStage.WAITING) {
                startRequest = new StartRequest(request.root, request.world, System.currentTimeMillis() + START_CONFIRM_MS, true);
                ChunkyTasks.savedTaskFound(request.world, text);
            }
        } else if (mentionsCommand(lower, request.root, "confirm") || isChunkyTrimStart(lower, request.world)
                || ChunkyTasks.reportsRunning(lower, request.world)) {
            discardStartChoice();
        }
    }

    private static boolean mentionsCommand(String body, String root, String sub) {
        return java.util.regex.Pattern.compile("/" + java.util.regex.Pattern.quote(root) + "\\s+" + sub
                + "(?=['\"」’。.!！\\s]|$)").matcher(body).find();
    }

    private static boolean sendCheckedConfirm() {
        return send(CommandBuilder.command("confirm"), true, false, true);
    }

    private static CancelRequest currentCancel(String world) {
        var request = cancelRequest;
        return request != null && request.world.equals(world) && request.root.equals(PrereqStatus.rootCommand)
                && System.currentTimeMillis() - request.sentAt < CANCEL_WINDOW_MS ? request : null;
    }

    public static int cancelStage(String world) {
        var request = currentCancel(world);
        return request == null ? 0 : request.ready ? 2 : 1;
    }

    public static boolean requestCancel(String world) {
        PrereqStatus.refreshTree();
        if (currentCancel(world) != null || pendingStart != null || pendingTrim != null
                || !PrereqStatus.supports("confirm") || !PrereqStatus.supports("cancel")) return false;
        if (PrereqStatus.usesDimensionIds() && !CommandBuilder.validWorld(world)) return false;
        if (!send(CommandBuilder.taskCommand("cancel", world))) return false;
        clearChunkyTrimTracking();
        cancelRequest = new CancelRequest(PrereqStatus.rootCommand, world, System.currentTimeMillis(), false);
        return true;
    }

    public static boolean confirmCancel(String world) {
        PrereqStatus.refreshTree();
        if (cancelStage(world) != 2 || !PrereqStatus.supports("cancel") || isStartPending() || isTrimPending()) return false;
        return sendCheckedConfirm();
    }

    /** 共享 confirm 只能凭取消专用回包解锁；不能拿清理、启动或泛用确认提示代替。 */
    static boolean isCancelPrompt(String lower, String prefix, String root) {
        if (!lower.startsWith(prefix)) return false;
        String body = lower.substring(prefix.length()).stripLeading();
        return (body.startsWith("cancelled tasks cannot be continued.")
                || body.startsWith("被取消的任务将无法继续。") || body.startsWith("被取消的任務將無法繼續。"))
                && mentionsCommand(body, root, "confirm");
    }

    static void observeCancelReply(String lower, String prefix) {
        var request = currentCancel(PanelState.world);
        if (request == null || !lower.startsWith(prefix)) return;
        if (isCancelPrompt(lower, prefix, request.root)) {
            // 已确认的入站提示可以重放，但绝不延长原始请求的时间窗。
            cancelRequest = new CancelRequest(request.root, request.world, request.sentAt, true);
        } else if (lower.contains(" confirm") || lower.contains("cancel") || lower.contains("取消")) {
            discardCancel();
        }
    }

    public static boolean requestDimensionTrim() {
        PrereqStatus.refreshTree();
        if (!PanelState.trimConfirmed || !PrereqStatus.supports("confirm") || isStartPending() || isTrimPending()) return false;
        String request = CommandBuilder.buildDimensionTrimRequest();
        if (request == null || !send(request, true, true)) return false;
        chunkyTrimWorld = PanelState.world;
        chunkyTrimRequestedAt = System.currentTimeMillis();
        chunkyTrimManualConfirmAt = 0;
        return true;
    }

    /** 只识别用户手动发送的确认，用于避免把 Chunky 的清理开始回报显示成生成。 */
    static void observeManualCommand(String message) {
        discardCancel();
        discardStartChoice();
        if (chunkyTrimWorld == null) return;
        if (message.strip().matches("/(?:chunky|chunksmith|cs|cy)\\s+confirm")
                && System.currentTimeMillis() - chunkyTrimRequestedAt < 60_000) {
            chunkyTrimManualConfirmAt = System.currentTimeMillis();
        } else {
            clearChunkyTrimTracking();
        }
    }

    static boolean isChunkyTrimStart(String lower, String world) {
        if (world == null) return false;
        int prefixEnd = lower.indexOf(']');
        if (prefixEnd < 0 || !(lower.startsWith("[chunky]") || lower.startsWith("[chunksmith]"))) return false;
        String message = lower.substring(prefixEnd + 1).stripLeading();
        return message.startsWith("task started in " + world + " for ")
                || message.startsWith("任务开始于模式 " + world + " 以间隔 ")
                || message.startsWith("在 " + world + " 中，") && message.endsWith("生成任务已开始。");
    }

    static boolean consumeChunkyTrimStart(String lower) {
        if (chunkyTrimManualConfirmAt == 0 || System.currentTimeMillis() - chunkyTrimManualConfirmAt >= 10_000
                || !isChunkyTrimStart(lower, chunkyTrimWorld)) return false;
        clearChunkyTrimTracking();
        return true;
    }

    public static void observeReply(String lower) {
        if (!PrereqStatus.usesDimensionIds() || pendingStart == null) return;
        String setting = confirmedSetting(lower, PrereqStatus.isChunky() ? "[chunky]" : "[chunksmith]");
        if (setting != null) pendingStart.awaiting.remove(setting);
    }

    static String confirmedSetting(String lower, String prefix) {
        if (!lower.startsWith(prefix)) return null;
        String message = lower.substring(prefix.length()).stripLeading();
        if (message.startsWith("world changed to ") || message.startsWith("世界被改变为")) return "world";
        if (message.startsWith("shape changed to ") || message.startsWith("预生成形状已更改为")) return "shape";
        if (message.startsWith("center changed to ") || message.startsWith("预生成中心转移至")) return "center";
        if (message.startsWith("radius changed to ") || message.startsWith("世界加载半径已更改为")
                || message.startsWith("radius changed for x to ") || message.startsWith("对 x 的半径已更改为")) return "radius";
        return null;
    }

    /**
     * 设置发出后等多久补发 trim/start（毫秒）。
     * 这是个启发式窗口——服务端错误回包晚于窗口时就拦不住了。
     * 从 2.2s 放宽到 3s 给慢服更多反应时间（UI 上写明"未报错才自动补发"）。
     */
    private static final long TRIM_DELAY_MS = 3000;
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
        return send(cmd, logIt, false);
    }

    static boolean allowsPanelCommand(String sub, boolean dimensionMode, boolean checkedTrimRequest) {
        return !sub.equals("confirm") && (!sub.equals("trim") || !dimensionMode || checkedTrimRequest);
    }

    private static boolean send(String cmd, boolean logIt, boolean checkedTrimRequest) {
        return send(cmd, logIt, checkedTrimRequest, false);
    }

    private static boolean send(String cmd, boolean logIt, boolean checkedTrimRequest, boolean checkedConfirm) {
        return send(cmd, logIt, checkedTrimRequest, checkedConfirm, null);
    }

    private static boolean send(String cmd, boolean logIt, boolean checkedTrimRequest, boolean checkedConfirm, String checkedStartWorld) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return false;
        PrereqStatus.refreshTree();
        String[] parts = cmd.split("\\s+");
        if (parts.length < 2 || !parts[0].equals(PrereqStatus.rootCommand) || !PrereqStatus.supports(parts[1])) return false;
        if (checkedTrimRequest && (!PrereqStatus.usesDimensionIds() || !PrereqStatus.supports("confirm"))) return false;
        if (!allowsPanelCommand(parts[1], PrereqStatus.usesDimensionIds(), checkedTrimRequest)
                && !(checkedConfirm && parts.length == 2 && parts[1].equals("confirm"))) return false;
        if (!parts[1].equals("progress")) {
            discardCancel();
            discardStartChoice();
        }
        if (PrereqStatus.isChunky() && parts[1].equals("start") && parts.length == 2 && checkedStartWorld != null) {
            trackChunkyStart(parts[0], checkedStartWorld);
        }
        mc.getConnection().sendCommand(cmd);
        if (PrereqStatus.usesDimensionIds() && parts[1].equals("progress")) ChunkyTasks.pollSent();
        if (logIt) PanelState.log(PanelState.Level.CMD, "/" + cmd);
        PanelState.lastCommandSentMs = System.currentTimeMillis();
        // /cs set —— 不立刻记备份，等服务端 “Set key to value” 确认回包（见 confirmSet）
        if (parts.length >= 4 && parts[0].equals(PrereqStatus.rootCommand) && parts[1].equals("set")) {
            pendingSet = new PendingSet(parts[2], parts[3], false);
        }
        // 粗略状态机：start 后立即进入“运行中”给按钮反馈；
        // pause/continue/cancel 不再乐观改状态——以聊天回包为准（解析器会按
        // “Task paused / running / cancelled” 推进状态），发送失败或被拒不会把 UI 带歪。
        if (!PrereqStatus.usesDimensionIds()) {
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
                    PanelState.speedHistory.clear();
                    PanelState.taskRawStatus = "";
                    PanelState.errors = 0; PanelState.warnings = 0;
                }
                default -> { }
            }
        }
        return true;
    }

    /** 按顺序发送多条（跳过 # 注释）。 */
    public static boolean sendSequence(List<String> lines) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return false;
        for (String l : lines) {
            if (l == null || l.isBlank() || l.trim().startsWith("#")) continue;
            if (!send(l.trim())) return false;
        }
        return true;
    }

    // ==================== 两阶段序列（trim / start 共用） ====================

    /** 发出 trim 的“选范围”部分；服务端没报错才会由 {@link #tick()} 补发真正的 trim。 */
    public static boolean beginTrimSequence(List<String> setupLines) {
        if (PrereqStatus.usesDimensionIds() || !PrereqStatus.supports("trim") || pendingTrim != null || pendingStart != null) return false;
        if (!sendSequence(setupLines)) return false;
        pendingTrim = new PendingSeq(setupLines, CommandBuilder.trimCommand());
        return true;
    }

    /** 发出 start 的“选范围”部分；服务端没报错才补发启动指令（报告 P1-6）。 */
    public static boolean beginStartSequence(List<String> setupLines, String finalCmd) {
        if (!PrereqStatus.supports("start") || pendingTrim != null || pendingStart != null) return false;
        if (!sendSequence(setupLines)) return false;
        pendingStart = new PendingSeq(setupLines, finalCmd);
        return true;
    }

    /** 当前是否有清理在等第二阶段（供 UI 禁用按钮）。 */
    public static boolean isTrimPending() {
        return pendingTrim != null;
    }

    /** 当前是否有启动在等第二阶段。 */
    public static boolean isStartPending() {
        return pendingStart != null;
    }

    /** 取消尚未发出的第二阶段清理。 */
    public static void cancelTrimPending(String reason) {
        if (pendingTrim != null) {
            pendingTrim = null;
            PanelState.log(PanelState.Level.ERROR, "清理已中止：" + reason);
        }
    }

    /** 取消尚未发出的第二阶段启动（不报错，只是作废）。 */
    public static void cancelStartPending(String reason) {
        if (pendingStart != null) {
            pendingStart = null;
            PanelState.log(PanelState.Level.WARN, "启动已中止：" + reason);
        }
    }

    /**
     * 每客户端 tick 调用：驱动两阶段序列的延时与 set 确认超时。
     * 窗口内任何错误回包都会走 {@link #failPending()} 把计划作废；
     * 安静到点才补发最后那条危险指令（trim / start）。
     */
    public static void tick() {
        advance(pendingTrim, "清理");
        advance(pendingStart, "启动");
        if (startRequest != null && System.currentTimeMillis() >= startRequest.deadline) {
            PanelState.log(PanelState.Level.WARN, startRequest.ready
                    ? "开始新任务的确认已过期，请重新点“开始生成”"
                    : "未收到启动结果，请查看面板日志或刷新进度");
            discardStartChoice();
        }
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

    private static void advance(PendingSeq p, String what) {
        if (p == null) return;
        if (System.currentTimeMillis() - p.sentMs < TRIM_DELAY_MS) return;
        // 先摘对应的挂账，避免重入
        if (p == pendingTrim) pendingTrim = null; else pendingStart = null;
        if (!p.awaiting.isEmpty()) {
            PanelState.log(PanelState.Level.WARN, "未收到前置模组的范围确认，未启动：" + String.join(", ", p.awaiting));
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) {
            PanelState.log(PanelState.Level.WARN, what + "已中止：连接已断开");
            return;
        }
        if (PrereqStatus.usesDimensionIds() && !p.world.equals(PanelState.world)) {
            PanelState.log(PanelState.Level.WARN, "启动已中止：已切换维度");
            return;
        }
        if (send(p.finalCmd, true, false, false, p.world)) PanelState.log(PanelState.Level.INFO, "范围设置未被服务端拒绝，已发送 " + p.finalCmd);
        else PanelState.log(PanelState.Level.WARN, what + "已中止：指令当前不可用");
    }

    // ==================== set 备份确认 ====================

    /** 面板“回滚”专用：发 cs set 恢复旧值，但确认成功后不再记新备份（记录已弹出）。
     *  popped 是刚从历史里弹出的记录：服务端明确报错或确认超时都会放回去（重复回滚无害）。 */
    public static boolean sendRollbackSet(String key, String value, PanelState.SetRec popped) {
        if (PrereqStatus.isChunky() || !send(CommandBuilder.command("set " + key + " " + value))) return false;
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
        if (pendingTrim != null) {
            cancelTrimPending("服务端在处理范围设置时报了错");
        }
        if (pendingStart != null) {
            cancelStartPending("服务端在处理范围设置时报了错");
        }
    }

    /** 复制文本到系统剪贴板。 */
    public static void copy(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.keyboardHandler.setClipboard(text);
    }
}
