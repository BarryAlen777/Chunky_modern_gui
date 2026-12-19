package cn.blockforge.generated.chunksmithchunksmithgu;

import cn.blockforge.generated.chunksmithchunksmithgu.net.Net;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientChatEvent;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Locale;
import java.util.regex.Pattern;

/** 只从当前前置的系统回报读取范围确认和任务数据，不接受玩家聊天。 */
public final class LogCapture {
    private static final Pattern CODES = Pattern.compile("(?i)§[0-9a-fk-or]");
    private static final Pattern SET = Pattern.compile("(?i)^(?:(?:set\\s+(\\S+)\\s+to)|(\\S+)\\s+is\\s+now)\\s+(\\S+)\\s*$");
    private static final Pattern SET_ZH = Pattern.compile("^(?:已?将)?\\s*(\\S+?)\\s*(?:现在(?:是|为)|已?设置(?:为|成)|已?设为)\\s*(\\S+?)[。.!！；;，,]*\\s*$");
    private static final Pattern USAGE = Pattern.compile("(?i)^/?(?:cs|chunksmith|chunky|cy)\\s+(?:world|shape|center|spawn|radius)\\b.*\\s-\\s");
    private static final Pattern REJECTED = Pattern.compile("error|exception|failed|cannot|could not|unable|invalid|unknown|not found|does not exist|doesn't exist|no such|must be|permission|denied|失败|错误|异常|无效|不存在|未知|无法|不支持|不合法|权限|拒绝");

    private static final Pattern CHAT_UPDATE = Pattern.compile(
            "(?:task (?:running|finished) for \\S+?[.。]\\s*processed:\\s*[\\d,.]+\\s+chunks"
            + "|任务(?:运行于世界|结束于)\\s+\\S+?[.。]\\s*(?:处理了|已处理)\\s*[\\d,.]+\\s*个区块)"
            + "\\s*\\([\\d.,]+%\\)(?:\\s*[,，].*)?");
    private static final Pattern CANCEL_PROMPT = Pattern.compile(
            "(?:cancelled tasks cannot be continued\\. if you are sure you want to cancel, type |"
            + "被取消的任务将无法继续。如果您确定要那么做，请输入 |"
            + "被取消的任務將無法繼續。如果你確定要取消，請輸入)"
            + "['\"‘“「]?/(?:cs|chunksmith|chunky|cy) confirm['\"’”」]?[.。]?");
    private static final Pattern CHAT_EMPTY = Pattern.compile("(?:no tasks running|没有(?:正在|在)运行的任务)[.。]?");
    private static final Pattern CHAT_THROTTLE = Pattern.compile("i/o throttle active\\s*[-–—]\\s*concurrency:\\s*\\d+\\s*/\\s*\\d+[.。]?");
    private static final Pattern CHAT_STATE = Pattern.compile(
            "(?:task (?:paused|stopped|continuing|cancelled) for |任务(?:暂停了|暂停于|持续了|取消于)\\s+)\\S+?[.。!！]?");
    private static final Pattern CHAT_START = Pattern.compile(
            "(?:task started in \\S+ for the .+ region centered at .+ with radius .+"
            + "|任务开始于模式 \\S+ 以间隔 .+ 以 .+ 的范围进行[.。]"
            + "|在 \\S+ 中，.+生成任务已开始[.。])");

    static boolean isRoutineTaskChat(String text) {
        String line = CODES.matcher(text).replaceAll("").strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        String tag = line.startsWith("[chunky]") ? "[chunky]" : line.startsWith("[chunksmith]") ? "[chunksmith]" : null;
        if (tag == null || REJECTED.matcher(line).find() || line.contains("confirm") || line.contains("确认")
                || line.contains("確認") || line.contains("warn") || line.contains("警告") || line.contains("注意")
                || line.contains("permanently deleted") || line.contains("永久删除") || line.contains("out of range")) return false;
        String body = line.substring(tag.length()).stripLeading();
        return CHAT_UPDATE.matcher(body).matches() || CHAT_EMPTY.matcher(body).matches()
                || CHAT_THROTTLE.matcher(body).matches() || CHAT_STATE.matcher(body).matches()
                || CHAT_START.matcher(body).matches() || SelectionReply.received(line) != 0;
    }

    private LogCapture() {}
    public static void init() { NeoForge.EVENT_BUS.register(new LogCapture()); }

    @SubscribeEvent
    public void onOutgoing(ClientChatEvent event) {
        CommandRunner.observeManualCommand(event.getMessage());
    }

    @SubscribeEvent
    public void onChat(ClientChatReceivedEvent.System event) {
        if (event.isOverlay()) return;
        String text = CODES.matcher(event.getMessage().getString()).replaceAll("").strip().replaceAll("\\s+", " ");
        if (text.isEmpty()) return;
        boolean trimStarted = handleSystemReply(text);
        if (!Settings.taskChat && !trimStarted && isRoutineTaskChat(text)) event.setCanceled(true);
    }

    // 先更新面板，再决定是否在原版聊天栏显示。
    private static boolean handleSystemReply(String text) {
        PrereqStatus.refreshTree();
        if (!PrereqStatus.identified()) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        String prefix = PrereqStatus.isChunky() ? "[chunky]" : "[chunksmith]";
        boolean tagged = lower.startsWith(prefix);
        if (!tagged && (lower.startsWith("[chunky]") || lower.startsWith("[chunksmith]"))) return false;
        String body = tagged ? text.substring(prefix.length()).stripLeading() : text;
        boolean trimStarted = tagged && CommandRunner.consumeTrimStart(body);
        String lowerBody = body.toLowerCase(Locale.ROOT);
        if (tagged && CANCEL_PROMPT.matcher(lowerBody).matches()) {
            CommandRunner.acceptCancelPrompt();
            PanelState.log(PanelState.Level.INFO, text);
            return trimStarted;
        }
        int selectionReply = tagged && CommandRunner.isStartPending() ? SelectionReply.received(text) : 0;
        boolean recent = System.currentTimeMillis() - PanelState.lastCommandSentMs < 3000;
        boolean startReply = tagged && CommandRunner.acceptStartReply(body);
        boolean failure = !startReply && selectionReply == 0 && (USAGE.matcher(body).find()
                || (!lowerBody.contains("no error") && !lowerBody.contains("0 error") && REJECTED.matcher(lowerBody).find()));
        if (!tagged && !(recent && failure)) return false;
        if (failure) {
            PanelState.errors++;
            PanelState.sessionErrors++;
            if (recent || CommandRunner.isStartPending()) CommandRunner.failPending();
            PanelState.log(PanelState.Level.ERROR, text);
            return trimStarted;
        }
        if (selectionReply != 0) CommandRunner.acceptSelectionReply(selectionReply);
        if (!PrereqStatus.isChunky()) {
            var set = SET.matcher(body);
            if (set.matches()) CommandRunner.confirmSet(set.group(1) == null ? set.group(2) : set.group(1), set.group(3));
            else if ((set = SET_ZH.matcher(body)).matches()) CommandRunner.confirmSet(set.group(1), set.group(2));
        }
        if (!trimStarted) DimensionTasks.accept(body, text, PrereqStatus.dimensions(), LogCapture::playCompletionSound);
        boolean warning = lowerBody.startsWith("warning") || lowerBody.startsWith("警告") || lowerBody.contains("permanently deleted")
                || lowerBody.contains("永久删除");
        if (warning) { PanelState.warnings++; PanelState.sessionWarnings++; }
        PanelState.log(warning ? PanelState.Level.WARN : PanelState.Level.INFO, text);
        return trimStarted;
    }

    static void onLiveProgress(Net.TaskProgressS2C progress) {
        PrereqStatus.refreshTree();
        if (!PrereqStatus.supports("progress") || !PrereqStatus.modeName().equals(progress.backend())) return;
        DimensionTasks.acceptLive(progress.text(), PrereqStatus.dimensions());
    }

    private static void playCompletionSound() {
        var mc = Minecraft.getInstance();
        if (Settings.sounds && mc.player != null) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.4F));
        }
    }
}
