package cn.blockforge.generated.chunksmithchunksmithgu;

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

    private LogCapture() {}
    public static void init() { NeoForge.EVENT_BUS.register(new LogCapture()); }

    @SubscribeEvent
    public void onOutgoing(ClientChatEvent event) {
        CommandRunner.observeManualCommand(event.getMessage());
    }

    @SubscribeEvent
    public void onChat(ClientChatReceivedEvent.System event) {
        if (event.isOverlay()) return;
        String text = CODES.matcher(event.getMessage().getString()).replaceAll("").strip();
        if (text.isEmpty()) return;
        PrereqStatus.refreshTree();
        if (!PrereqStatus.identified()) return;
        String lower = text.toLowerCase(Locale.ROOT);
        String prefix = PrereqStatus.isChunky() ? "[chunky]" : "[chunksmith]";
        boolean tagged = lower.startsWith(prefix);
        if (!tagged && (lower.startsWith("[chunky]") || lower.startsWith("[chunksmith]"))) return;
        String body = tagged ? text.substring(prefix.length()).stripLeading() : text;
        String lowerBody = body.toLowerCase(Locale.ROOT);
        int selectionReply = tagged && CommandRunner.isStartPending() ? SelectionReply.received(text) : 0;
        boolean recent = System.currentTimeMillis() - PanelState.lastCommandSentMs < 3000;
        boolean startReply = tagged && CommandRunner.acceptStartReply(body);
        boolean failure = !startReply && selectionReply == 0 && (USAGE.matcher(body).find()
                || (!lowerBody.contains("no error") && !lowerBody.contains("0 error") && REJECTED.matcher(lowerBody).find()));
        if (!tagged && !(recent && failure)) return;
        if (failure) {
            PanelState.errors++;
            PanelState.sessionErrors++;
            if (recent || CommandRunner.isStartPending()) CommandRunner.failPending();
            PanelState.log(PanelState.Level.ERROR, text);
            return;
        }
        if (selectionReply != 0) CommandRunner.acceptSelectionReply(selectionReply);
        if (!PrereqStatus.isChunky()) {
            var set = SET.matcher(body);
            if (set.matches()) CommandRunner.confirmSet(set.group(1) == null ? set.group(2) : set.group(1), set.group(3));
            else if ((set = SET_ZH.matcher(body)).matches()) CommandRunner.confirmSet(set.group(1), set.group(2));
        }
        if (!CommandRunner.consumeTrimStart(body)) DimensionTasks.accept(body, text, PrereqStatus.dimensions());
        boolean warning = lowerBody.startsWith("warning") || lowerBody.startsWith("警告") || lowerBody.contains("permanently deleted")
                || lowerBody.contains("永久删除");
        if (warning) { PanelState.warnings++; PanelState.sessionWarnings++; }
        PanelState.log(warning ? PanelState.Level.WARN : PanelState.Level.INFO, text);
    }
}
