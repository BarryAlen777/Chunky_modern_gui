package cn.blockforge.generated.chunksmithchunksmithgu;

import java.util.List;
import java.util.function.Consumer;

/** 检查模式选择、按维度隔离以及明确的暂停、完成、取消和无任务回报。 */
public final class BackendSmokeTest {
    public static void main(String[] ignored) throws ReflectiveOperationException {
        expect(Lang.ZH.equals(Lang.resolve(null, "zh_cn")), "Chinese game with no saved language mode");
        expect(Lang.ZH.equals(Lang.resolve(Lang.AUTO, "zh_tw")), "Traditional Chinese game uses the Chinese panel");
        expect(Lang.EN.equals(Lang.resolve(Lang.AUTO, "en_us")), "English game with automatic language");
        expect(Lang.ZH.equals(Lang.resolve(Lang.AUTO, null)), "Chinese fallback when game language is unavailable");
        expect(Lang.EN.equals(Lang.resolve(Lang.EN, "zh_cn")), "explicit English overrides Chinese game");
        expect(Lang.ZH.equals(Lang.resolve(Lang.ZH, "en_us")), "explicit Chinese overrides English game");
        expect(PanelStyle.fromId(null) == PanelStyle.NATURAL, "existing settings retain the natural theme");
        expect(PanelStyle.fromId("unknown") == PanelStyle.NATURAL, "invalid theme falls back to natural");
        expect(PanelStyle.fromId("hologram") == PanelStyle.HOLOGRAM, "saved hologram setting restores the projection");
        for (PanelStyle style : PanelStyle.values()) {
            expect(PanelStyle.fromId(style.id()) == style, "theme ID round trip");
        }

        expect(PrereqStatus.detect(List.of("chunksmith")) == PrereqStatus.Backend.CHUNKSMITH, "Chunksmith");
        expect(PrereqStatus.detect(List.of("chunky")) == PrereqStatus.Backend.CHUNKY, "Chunky");
        expect(PrereqStatus.detect(List.of("chunksmith", "chunky")) == PrereqStatus.Backend.CONFLICT, "conflict");
        expect(PrereqStatus.detect(List.of(ChunkSmithGuiMod.MOD_ID)) == PrereqStatus.Backend.NONE, "no backend");
        checkTaskChatFilter();

        String worldSetup = "chunky world minecraft:overworld";
        expect(CommandBuilder.isCompleteChunkySelection(List.of(worldSetup, "chunky shape ellipse", "chunky spawn", "chunky radius 200 100"), worldSetup), "complete selection");
        expect(!CommandBuilder.isCompleteChunkySelection(List.of(worldSetup, "chunky shape ellipse", "chunky radius 200 100"), worldSetup), "missing center rejected");
        expect(!CommandBuilder.isCompleteChunkySelection(List.of(worldSetup, "chunky world minecraft:the_nether", "chunky spawn", "chunky radius 200 100"), worldSetup), "duplicate world rejected");
        expect("radius".equals(CommandRunner.confirmedSetting("[chunky] radius changed for x to 200, and for z to 100.", "[chunky]")), "English radii acknowledgment");
        expect("radius".equals(CommandRunner.confirmedSetting("[chunksmith] 对 x 的半径已更改为 200, 对 z 的半径已更改为 100。", "[chunksmith]")), "Chinese radii acknowledgment");
        expect(CommandRunner.confirmedSetting("[chunksmith] radius changed to 200.", "[chunky]") == null, "other backend acknowledgment ignored");

        String overworld = "minecraft:overworld", nether = "minecraft:the_nether";
        List<String> worlds = List.of(overworld, nether);
        // region (-1,-1) 的右下角就是区块 (-1,-1)，不能误画到正坐标或相邻区块。
        byte[] bitmap = new byte[128];
        bitmap[127] = (byte) 0x80;
        var save = new cn.blockforge.generated.chunksmithchunksmithgu.net.Net.AtlasCoverage(-1, overworld, -1, -1, 16,
                "", java.util.Map.of(PanelState.pos(-1, -1), bitmap));
        expect(save.saved(-1, -1) && !save.saved(-1, -2) && !save.saved(31, 31), "saved chunk bitmap uses signed region coordinates");
        expect(save.covers(overworld, -17, -17, 15, 15) && !save.covers(nether, -17, -17, 15, 15)
                && !save.covers(overworld, -18, -17, 15, 15), "atlas coverage is scoped to dimension and scan window");
        expect("chunky trim minecraft:the_nether ellipse -40 32 200 100 outside".equals(
                CommandBuilder.dimensionTrimRequest("chunky", worlds, nether, "ellipse", -40, 32, 200, 100)), "full trim request with two radii");
        expect("chunky trim minecraft:overworld rectangle 0 0 200 200 outside".equals(
                CommandBuilder.dimensionTrimRequest("chunky", worlds, overworld, "rectangle", 0, 0, 200, 0)), "default second radius uses primary radius");
        expect("chunky trim minecraft:overworld circle 0 0 256 256 outside".equals(
                CommandBuilder.dimensionTrimRequest("chunky", worlds, overworld, "circle", 0, 0, 256, 100)), "circle never reuses the secondary radius");
        expect(CommandBuilder.dimensionTrimRequest("chunky", worlds, "minecraft:the_end", "square", 0, 0, 200, 0) == null, "unknown trim dimension rejected");
        expect(CommandBuilder.dimensionTrimRequest("chunky", worlds, overworld, "oval", 0, 0, 200, 0) == null, "unsupported trim shape rejected");
        expect(CommandBuilder.dimensionTrimRequest("chunky", worlds, overworld, "square", 30_000_001, 0, 200, 0) == null, "invalid trim center rejected");
        expect(CommandBuilder.dimensionTrimRequest("chunky", worlds, overworld, "square", 0, 0, 0, 0) == null, "zero keep radius rejected");
        expect(CommandBuilder.dimensionTrimRequest("chunky", worlds, overworld, "ellipse", 0, 0, 200, -1) == null, "invalid second radius rejected");
        expect("cs trim minecraft:the_nether ellipse -40 32 200 100 outside".equals(
                CommandBuilder.dimensionTrimRequest("cs", worlds, nether, "ellipse", -40, 32, 200, 100)), "Chunksmith supports a full trim request");
        expect(!CommandRunner.allowsPanelCommand("trim", true, false) && CommandRunner.allowsPanelCommand("trim", true, true), "only validated trim sent in dimension mode");
        expect(!CommandRunner.allowsPanelCommand("confirm", false, false) && !CommandRunner.allowsPanelCommand("confirm", true, true), "generic panel commands cannot send shared confirm");
        expect(CommandRunner.allowsPanelCommand("cancel", true, false), "panel can still request cancellation");
        expect(CommandRunner.isCancelPrompt("[chunky] cancelled tasks cannot be continued. to confirm, type '/chunky confirm'.", "[chunky]", "chunky"), "English Chunky cancellation prompt");
        expect(CommandRunner.isCancelPrompt("[chunksmith] 被取消的任务将无法继续。请输入 '/cs confirm'。", "[chunksmith]", "cs"), "Chinese Chunksmith cancellation prompt");
        expect(!CommandRunner.isCancelPrompt("[chunky] trimming cannot be undone. type '/chunky confirm'.", "[chunky]", "chunky"), "trim prompt cannot unlock cancellation");
        expect(!CommandRunner.isCancelPrompt("[chunky] cancelled tasks cannot be continued. type '/chunky confirm'.", "[chunksmith]", "cs"), "another backend cannot unlock cancellation");
        expect(!CommandRunner.isCancelPrompt("[chunky] cancelled tasks cannot be continued. type '/chunky confirm-all'.", "[chunky]", "chunky"), "longer command name is not shared confirm");
        PrereqStatus.backend = PrereqStatus.Backend.CHUNKSMITH;
        PrereqStatus.rootCommand = "cs";
        PrereqStatus.visibleSubcommands = java.util.Set.of("shape", "pause", "continue", "cancel");
        for (String action : List.of("pause", "continue", "cancel")) {
            expect(("cs " + action + " " + nether).equals(CommandBuilder.taskCommand(action, nether)), "Chunksmith action scopes the dimension");
        }
        PrereqStatus.backend = PrereqStatus.Backend.UNKNOWN;
        PrereqStatus.rootCommand = "";
        PrereqStatus.visibleSubcommands = java.util.Set.of();
        expect(CommandRunner.isChunkyTrimStart("[chunky] task started in minecraft:the_nether for the ellipse region", nether), "trim start reply for requested dimension");
        expect(!CommandRunner.isChunkyTrimStart("[chunky] task started in minecraft:overworld for the ellipse region", nether), "other dimensions can still report generation start");
        expect(CommandRunner.isChunkyTrimStart("[chunky] 任务开始于模式 minecraft:the_nether 以间隔 0, 0 以 256 的范围进行。", nether), "Chinese trim start reply");
        ChunkyTasks.select(overworld);
        expect(ChunkyTasks.accept("[Chunky] Task running for minecraft:overworld. Processed: 80 chunks (20.00%), ETA: 0:00:20, Rate: 16.0 cps, Current: 1, 1", worlds), "English update");
        expect(ChunkyTasks.accept("[Chunky] 任务运行于世界 minecraft:the_nether。 处理了 50 个区块 (25,00%), 预计距完成还有: 0:00:10, 速率: 15,0 区块/秒, 当前区块进度: 1, 1", worlds), "Chinese update");
        expect(PanelState.processed == 80 && PanelState.total == 400 && PanelState.rate == 16, "isolated overworld metrics");
        expect(ChunkyTasks.speedHistory(overworld).latest().rate() == 16
                && ChunkyTasks.speedHistory(nether).latest().rate() == 15, "chart samples are scoped to dimension");
        ChunkyTasks.select(nether);
        expect(PanelState.processed == 50 && PanelState.percent == 25 && PanelState.rate == 15, "isolated nether metrics");
        expect(new ChunkyTasks.Position(1, 1).equals(ChunkyTasks.position(nether)), "progress reports task chunk coordinates");
        ChunkyTasks.accept("[Chunky] Task running for minecraft:overworld. Processed: 80 chunks (20.00%), Current: -12, -37", worlds);
        expect(new ChunkyTasks.Position(-12, -37).equals(ChunkyTasks.position(overworld)), "negative task coordinates stay in their dimension");
        ChunkyTasks.accept("[Chunky] Task paused for minecraft:the_nether.", worlds);
        ChunkyTasks.accept("[Chunky] No tasks running.", worlds);
        expect(PanelState.task == PanelState.Task.PAUSED, "no task does not complete paused task");
        expect(ChunkyTasks.speedHistory(nether).latest().rate() == 15, "pause keeps the last genuine rate");
        ChunkyTasks.select(overworld);
        expect(PanelState.task == PanelState.Task.RUNNING && PanelState.processed == 80, "one unsolicited empty response preserves running progress");
        ChunkyTasks.accept("[Chunky] Task finished for minecraft:overworld. Processed: 399 chunks (99.75%), Total time: 0:00:50", worlds);
        expect(PanelState.task == PanelState.Task.DONE && PanelState.percent == 100 && PanelState.processed == 399 && PanelState.elapsedMs == 50000, "explicit completion");
        ChunkyTasks.select(nether);
        ChunkyTasks.accept("[Chunky] 任务取消于 minecraft:the_nether。", worlds);
        expect(PanelState.task == PanelState.Task.NONE, "explicit cancellation");
        expect(ChunkyTasks.speedHistory(nether) == null && ChunkyTasks.speedHistory(overworld).latest().rate() == 16,
                "cancellation clears only the cancelled dimension history");
        var speeds = new SpeedHistory();
        speeds.add(1000, 18);
        speeds.add(1100, 19);
        speeds.add(1200, Double.NaN);
        expect(speeds.samples().size() == 1 && speeds.latest().rate() == 19, "only the last valid speed per second is kept");
        speeds.breakLine();
        speeds.add(1300, 22);
        expect(speeds.samples().size() == 2 && speeds.latest().segment() != speeds.samples().get(0).segment(), "resume breaks the chart line");
        speeds.add(62_000, 0);
        expect(speeds.samples().size() == 1 && speeds.latest().rate() == 0, "old points expire; real zero remains valid");
        checkSpeedScale();
        expect(!ChunkyTasks.accept("[Chunky] Task running for minecraft:the_nether. Processed: 5 regions (15.00%)", worlds), "trim status ignored");
        checkFalseEmptyReplies(overworld, nether, worlds);
        checkChunkyCompletion(overworld, nether, worlds);
        checkCompletionNotice(overworld, nether, worlds);
        checkSavedStartChoice(overworld, nether, worlds);
        ChunkyTasks.reset();
        ChunkyTasks.select(nether);
        String smithStart = "[Chunksmith] 在 minecraft:the_nether 中，以 0, 0 为中心，半径为 256 的 square 区域生成任务已开始。";
        expect(CommandRunner.isChunkyTrimStart(smithStart.toLowerCase(java.util.Locale.ROOT), nether), "Chinese Chunksmith trim shares the start text");
        expect(ChunkyTasks.accept(smithStart, worlds) && PanelState.task == PanelState.Task.RUNNING, "Chinese Chunksmith generation start");
        ChunkyTasks.accept("[Chunksmith] 没有在运行的任务。", worlds);
        expect(PanelState.task == PanelState.Task.RUNNING && PanelState.percent < 0, "Chunksmith no-task does not override explicit start");
        var completed = new ChunkyCompletion.Completion(nether, 64, 0, 0, 9);
        expect(ChunkyTasks.accept(completed.feedback("Chunksmith"), worlds) && PanelState.task == PanelState.Task.DONE
                && PanelState.processed == 64 && PanelState.percent == 100, "Chunksmith server completion settles the correct dimension");
    }

    private static void checkTaskChatFilter() {
        String smith = "[chunksmith]";
        String progress = smith + " task running for minecraft:overworld. processed: 3,150 chunks (74.56%), eta: 0:00:45, rate: 23.8 cps, current: -31, -18 -- 579 already generated (skipped), 2571 newly generated";
        expect(LogCapture.isRoutineTaskChat(progress, smith), "Chunksmith progress with skipped chunks is filtered");
        expect(LogCapture.isRoutineTaskChat(smith + " 任务结束于 minecraft:the_nether。 处理了 64 个区块 (99.00%), 总运行时长: 0:00:09", smith), "Chinese completion is filtered");
        expect(LogCapture.isRoutineTaskChat(smith + " 没有在运行的任务。", smith), "Chinese empty progress result is filtered");
        expect(LogCapture.isRoutineTaskChat("[chunky] no tasks running.", "[chunky]"), "Chunky empty progress result is filtered");
        expect(!LogCapture.isRoutineTaskChat(progress, "[chunky]"), "other backend messages are not filtered");
        expect(!LogCapture.isRoutineTaskChat(progress.substring(smith.length()).trim(), smith), "untagged system messages are not filtered");
        expect(!LogCapture.isRoutineTaskChat(progress + ", warning: verification failed", smith), "errors in task reports remain visible");
        expect(!LogCapture.isRoutineTaskChat(smith + " no tasks running. type /cs confirm.", smith), "confirmation prompts remain visible");
        expect(!LogCapture.isRoutineTaskChat(smith + " task running for minecraft:overworld. processed: 5 regions (15.0%)", smith), "trim progress is not filtered");

        // 复现截图中的例行回报，并覆盖包含实际换行符的回包。
        for (String tag : List.of(smith, "[chunky]")) {
            for (String reply : List.of(
                    "task running for minecraft:overworld. processed: 1414 chunks\n(0.54%), eta: 0:00:00, rate: 0.0 cps, current: 0, 0 -- 1414 already generated\n(skipped), 0 newly generated",
                    "no tasks running.",
                    "task cancelled for minecraft:overworld.",
                    "task paused for minecraft:overworld.",
                    "task continuing for minecraft:overworld.",
                    "world changed to minecraft:overworld.",
                    "shape changed to square.",
                    "center changed to 24.71, -123.67.",
                    "radius changed to 500.",
                    "预生成形状已更改为 square。",
                    "task started in minecraft:overworld for the square region centered at\n24.71, -123.67 with radius 500.",
                    "在 minecraft:overworld 中，以 24.71, -123.67 为中心，半径为 500 的 square 区域生成任务已开始。",
                    "i/o throttle active - concurrency: 199/200")) {
                expect(LogCapture.isRoutineTaskChat(tag + " " + reply, tag), "routine task chat: " + tag + " " + reply);
            }
            for (String reply : List.of(
                    "cancelled tasks cannot be continued. if you are sure you want to cancel, type '/cs confirm'.",
                    "trimming cannot be undone. type '/chunky confirm'.",
                    "i/o throttle active - concurrency: 199/200. warning: disk full.",
                    "radius changed to 500. warning: out of range.",
                    "a task was already started for this world. use '/chunky continue' or '/chunky confirm'.",
                    "you don't have permission.")) {
                expect(!LogCapture.isRoutineTaskChat(tag + " " + reply, tag), "important task chat: " + tag + " " + reply);
            }
        }
    }

    private static void checkCompletionNotice(String overworld, String nether, List<String> worlds) {
        ChunkyTasks.reset();
        ChunkyTasks.select(overworld);
        var notices = new java.util.concurrent.atomic.AtomicInteger();
        Runnable notify = notices::incrementAndGet;
        String started = "[Chunksmith] 在 minecraft:the_nether 中，以 0, 0 为中心，半径为 32 的 square 区域生成任务已开始。";
        String finished = new ChunkyCompletion.Completion(nether, 64, 0, 0, 9).feedback("Chunksmith");
        ChunkyTasks.accept(started, worlds, 1000, notify);
        ChunkyTasks.accept("[Chunksmith] 任务运行于世界 minecraft:the_nether。 处理了 64 个区块 (100.00%)", worlds, 2000, notify);
        ChunkyTasks.accept("[Chunksmith] 没有在运行的任务。", worlds, 2500, notify);
        ChunkyTasks.accept("[Chunksmith] 任务取消于 minecraft:the_nether。", worlds, 3000, notify);
        expect(notices.get() == 0, "running at 100%, empty reply and cancellation do not notify completion");

        ChunkyTasks.accept(started, worlds, 3500, notify);
        ChunkyTasks.accept(finished, worlds, 4000, notify);
        expect(notices.get() == 1 && PanelState.task == PanelState.Task.NONE, "completion notifies even when another dimension is selected");
        ChunkyTasks.select(nether);
        ChunkyTasks.accept("[Chunksmith] 任务结束于 minecraft:the_nether。 处理了 64 个区块 (99.00%), 总运行时长: 0:00:09", worlds, 4500, notify);
        expect(notices.get() == 1 && PanelState.task == PanelState.Task.DONE, "dimension switching and duplicate completion do not notify again");

        ChunkyTasks.accept(started, worlds, 5000, notify);
        ChunkyTasks.accept(finished, worlds, 6000, notify);
        expect(notices.get() == 2, "a new task of the same size notifies on completion");
    }

    private static void checkSpeedScale() {
        var speeds = new SpeedHistory();
        speeds.add(1_000, 7_380);
        speeds.add(6_000, 7_380);
        speeds.add(11_000, 135);
        speeds.add(16_000, 163.2);
        speeds.add(21_000, 172);
        speeds.add(26_000, 153);
        speeds.add(31_000, 160);
        speeds.add(36_000, 163.2);
        var scale = speeds.scale(-24_000, 36_000);
        expect(scale.peak() == 7_380 && scale.offScale(7_380) && scale.height(7_380) == 1,
                "off-scale startup peaks retain their true value and plot at the chart edge");
        expect(!scale.offScale(172) && (scale.height(163.2) - scale.height(135)) * 55 >= 5,
                "normal speeds in the screenshot no longer render as a flat line");
        expect(speeds.samples().get(0).rate() == 7_380 && speeds.latest().rate() == 163.2,
                "adaptive scaling never changes actual readings");
        expect(speeds.scale(7_000, 67_000).peak() == 172 && speeds.scale(7_000, 67_000).top() == scale.top(),
                "peaks outside the current time window are not labeled or used");
        expect(speeds.scale(0, 10_000).peak() == 7_380 && !speeds.scale(0, 10_000).offScale(7_380),
                "high speeds use their own scale when there is no lower baseline");
        speeds.clear();
        speeds.add(40_000, 0);
        speeds.add(41_000, 0);
        expect(speeds.scale(0, 41_000).top() == 4 && speeds.scale(0, 41_000).height(0) == 0,
                "genuine zero rates still plot at the bottom of a nonzero axis");
        speeds.add(46_000, 2_000);
        speeds.add(51_000, 2_300);
        speeds.add(56_000, 2_600);
        expect(!speeds.scale(0, 56_000).offScale(2_600), "sustained high speeds are not treated as isolated spikes");
    }

    private static void checkSavedStartChoice(String overworld, String nether, List<String> worlds) {
        String prompt = "[Chunky] A task was already started for this world. To continue running it, type '/chunky continue'. To start a new task, type '/chunky confirm'.";
        String lower = prompt.toLowerCase(java.util.Locale.ROOT);
        String prefix = "[chunky]";
        expect(CommandRunner.isStartChoicePrompt(lower, prefix, "chunky"), "uploaded English start prompt");
        expect(CommandRunner.isStartChoicePrompt("[chunky] 该世界已经有一个已开始的预生成任务，如果您想继续该任务，请输入 '/chunky continue'。如果您想开启一项新生成任务，请输入 '/chunky confirm'。", prefix, "chunky"), "Chinese start prompt");
        expect(!CommandRunner.isStartChoicePrompt(lower.replace("confirm", "confirm-all"), prefix, "chunky"), "a different command cannot unlock start confirmation");
        expect(!CommandRunner.isCancelPrompt(lower, prefix, "chunky"), "a start prompt cannot unlock cancellation");
        String trimPrompt = "[chunky] warning: chunks outside the range will be permanently deleted. type '/chunky confirm'.";
        String cancelPrompt = "[chunky] cancelled tasks cannot be continued. to confirm, type '/chunky confirm'.";
        expect(!CommandRunner.isStartChoicePrompt(trimPrompt, prefix, "chunky")
                && !CommandRunner.isStartChoicePrompt(cancelPrompt, prefix, "chunky"), "trim and cancel cannot unlock start confirmation");
        ChunkyTasks.reset();
        ChunkyTasks.select(overworld);
        PrereqStatus.backend = PrereqStatus.Backend.CHUNKY;
        PrereqStatus.rootCommand = "chunky";
        String oldWorld = PanelState.world;
        PanelState.world = overworld;
        CommandRunner.observeStartReply(prompt, lower, prefix);
        expect(CommandRunner.startStage(overworld) == CommandRunner.StartStage.NONE, "unsolicited prompt cannot unlock confirmation");
        CommandRunner.trackChunkyStart("chunky", overworld);
        expect(CommandRunner.startStage(overworld) == CommandRunner.StartStage.WAITING, "wait for explicit start reply");
        CommandRunner.observeStartReply(prompt, lower, prefix);
        expect(CommandRunner.startStage(overworld) == CommandRunner.StartStage.CHOICE
                && CommandRunner.startStage(nether) == CommandRunner.StartStage.NONE, "confirmation is scoped to the requested dimension");
        String noTasks = "[Chunky] No tasks running.";
        CommandRunner.observeStartReply(noTasks, noTasks.toLowerCase(java.util.Locale.ROOT), prefix);
        ChunkyTasks.accept(noTasks, worlds);
        expect(CommandRunner.startStage(overworld) == CommandRunner.StartStage.CHOICE
                && PanelState.task == PanelState.Task.PAUSED, "polling leaves the saved task choice available");
        CommandRunner.observeStartReply(trimPrompt, trimPrompt, prefix);
        expect(CommandRunner.startStage(overworld) == CommandRunner.StartStage.NONE, "a different pending action invalidates confirmation");
        CommandRunner.trackChunkyStart("chunky", overworld);
        CommandRunner.observeStartReply(prompt, lower, prefix);
        CommandRunner.observeManualCommand("/chunky continue minecraft:overworld");
        expect(CommandRunner.startStage(overworld) == CommandRunner.StartStage.NONE, "manual commands invalidate start confirmation");
        CommandRunner.trackChunkyStart("chunky", overworld);
        String running = "[chunky] task started in minecraft:overworld for the square region";
        CommandRunner.observeStartReply(running, running, prefix);
        expect(CommandRunner.startStage(overworld) == CommandRunner.StartStage.NONE, "successful start ends the wait");
        PanelState.world = oldWorld;
        PrereqStatus.backend = PrereqStatus.Backend.UNKNOWN;
        PrereqStatus.rootCommand = "";
    }

    private static void checkFalseEmptyReplies(String overworld, String nether, List<String> worlds) {
        ChunkyTasks.reset();
        ChunkyTasks.select(overworld);
        String empty = "[Chunky] No tasks running.";
        String running = "[Chunky] Task running for minecraft:overworld. Processed: 2731 chunks (64.64%), ETA: 0:00:10, Rate: 144.4 cps, Current: 0, 51";
        ChunkyTasks.accept(running, worlds, 1000);
        ChunkyTasks.pollSent(6000);
        ChunkyTasks.accept(empty, worlds, 6100);
        ChunkyTasks.accept(empty, worlds, 6200);
        ChunkyTasks.tick(7800);
        expect(PanelState.task == PanelState.Task.RUNNING && PanelState.processed == 2731
                && PanelState.rate == 144.4 && ChunkyTasks.position(overworld) != null, "false empty reply keeps the last valid progress and controls");
        ChunkyTasks.acceptLive(new ChunkyCompletion.Progress(overworld, 4095, 96.92, 133.7, 0, 0, 0, -36, 52), worlds, 18_000);
        ChunkyTasks.pollSent(19_000);
        ChunkyTasks.accept(running, worlds, 19_100);
        ChunkyTasks.accept(empty, worlds, 19_200);
        ChunkyTasks.tick(20_800);
        expect(PanelState.task == PanelState.Task.RUNNING && PanelState.percent == 96.92
                && PanelState.processed == 4095 && new ChunkyTasks.Position(-36, 52).equals(ChunkyTasks.position(overworld)),
                "live updates survive empty and older chat replies");
        long started = PanelState.startedAtMs;
        String other = "[Chunky] Task running for minecraft:the_nether. Processed: 50 chunks (25.00%)";
        for (long at : new long[]{30_000, 35_000, 40_000}) {
            ChunkyTasks.pollSent(at);
            ChunkyTasks.accept(other, worlds, at + 100);
            ChunkyTasks.tick(at + 1800);
        }
        expect(PanelState.task == PanelState.Task.STOPPED && PanelState.processed == 4095, "repeated missing results can expire a stale status without claiming completion");
        ChunkyTasks.select(nether);
        expect(PanelState.task == PanelState.Task.RUNNING && PanelState.processed == 50, "missing task is isolated to its own dimension");
        ChunkyTasks.select(overworld);
        ChunkyTasks.accept("[Chunky] Task running for minecraft:overworld. Processed: 4169 chunks (98.67%)", worlds, 44_000);
        expect(PanelState.task == PanelState.Task.RUNNING && PanelState.startedAtMs == started, "progress after a missed round restores running without resetting the timer");
        ChunkyTasks.pollSent(45_000);
        ChunkyTasks.tick(46_800);
        expect(PanelState.task == PanelState.Task.RUNNING, "no reply is not an empty reply");
    }

    private static void checkChunkyCompletion(String overworld, String nether, List<String> worlds)
            throws ReflectiveOperationException {
        ChunkyTasks.reset();
        ChunkyTasks.select(overworld);
        ChunkyTasks.accept("[Chunky] Task running for minecraft:overworld. Processed: 4123 chunks (97.59%), ETA: 0:00:02", worlds);
        ChunkyTasks.accept("[Chunky] No tasks running.", worlds);
        expect(PanelState.task == PanelState.Task.RUNNING && PanelState.processed == 4123, "no task is not proof of completion at 98 percent");

        var api = new FakeChunkyApi();
        ChunkyCompletion.subscribe(api, FakeProgress.class, result -> ChunkyTasks.accept(result.feedback("Chunky"), worlds),
                progress -> ChunkyTasks.acceptLive(progress, worlds));
        api.emit(new FakeProgress(overworld, 4169, false, 98.67f, 0, 0, 2, 131.6, -3, 62));
        api.emit(new FakeProgress(overworld, 4180, false, 98.94f, 0, 0, 1, 130, 0, 0));
        expect(PanelState.task == PanelState.Task.RUNNING && PanelState.processed == 4169 && PanelState.rate == 131.6,
                "non-final events update real metrics with bounded frequency");
        api.emit(new FakeProgress(nether, 64, true, 100, 0, 0, 9, 0, 0, 0));
        expect(PanelState.task == PanelState.Task.RUNNING, "completion for another dimension does not affect selection");
        api.emit(new FakeProgress(overworld, 4225, true, 100, 0, 1, 36, 0, 0, 0));
        ChunkyTasks.accept("[Chunky] No tasks running.", worlds);
        expect(PanelState.task == PanelState.Task.DONE && PanelState.percent == 100 && PanelState.processed == 4225
                && PanelState.total == 4225 && PanelState.elapsedMs == 96000 && PanelState.etaMs == 0,
                "final event resolves the screenshot case and later polls preserve completion");
        ChunkyTasks.accept("[Chunky] Task started in minecraft:overworld for the square region", worlds);
        expect(PanelState.task == PanelState.Task.RUNNING && PanelState.percent < 0, "a new generation starts with fresh progress");
        ChunkyTasks.select(nether);
        expect(PanelState.task == PanelState.Task.DONE && PanelState.processed == 64, "completion retained for another dimension");
    }

    public record FakeProgress(String world, long chunks, boolean complete, float progress, long hours, long minutes,
                               long seconds, double rate, long x, long z) {}

    public static final class FakeChunkyApi {
        private Consumer<FakeProgress> listener;
        public void onGenerationProgress(Consumer<FakeProgress> listener) { this.listener = listener; }
        void emit(FakeProgress progress) { listener.accept(progress); }
    }

    private static void expect(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
