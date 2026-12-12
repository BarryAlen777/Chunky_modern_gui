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

        expect(PrereqStatus.detect(List.of("chunksmith")) == PrereqStatus.Backend.CHUNKSMITH, "Chunksmith");
        expect(PrereqStatus.detect(List.of("chunky")) == PrereqStatus.Backend.CHUNKY, "Chunky");
        expect(PrereqStatus.detect(List.of("chunksmith", "chunky")) == PrereqStatus.Backend.CONFLICT, "conflict");
        expect(PrereqStatus.detect(List.of(ChunkSmithGuiMod.MOD_ID)) == PrereqStatus.Backend.NONE, "no backend");

        String worldSetup = "chunky world minecraft:overworld";
        expect(CommandBuilder.isCompleteChunkySelection(List.of(worldSetup, "chunky shape ellipse", "chunky spawn", "chunky radius 200 100"), worldSetup), "complete selection");
        expect(!CommandBuilder.isCompleteChunkySelection(List.of(worldSetup, "chunky shape ellipse", "chunky radius 200 100"), worldSetup), "missing center rejected");
        expect(!CommandBuilder.isCompleteChunkySelection(List.of(worldSetup, "chunky world minecraft:the_nether", "chunky spawn", "chunky radius 200 100"), worldSetup), "duplicate world rejected");
        expect("radius".equals(CommandRunner.confirmedSetting("[chunky] radius changed for x to 200, and for z to 100.", "[chunky]")), "English radii acknowledgment");
        expect("radius".equals(CommandRunner.confirmedSetting("[chunksmith] 对 x 的半径已更改为 200, 对 z 的半径已更改为 100。", "[chunksmith]")), "Chinese radii acknowledgment");
        expect(CommandRunner.confirmedSetting("[chunksmith] radius changed to 200.", "[chunky]") == null, "other backend acknowledgment ignored");

        String overworld = "minecraft:overworld", nether = "minecraft:the_nether";
        List<String> worlds = List.of(overworld, nether);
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
        expect(!CommandRunner.allowsPanelCommand("confirm", false, false) && !CommandRunner.allowsPanelCommand("confirm", true, true), "panel never sends shared confirm");
        expect(CommandRunner.allowsPanelCommand("cancel", true, false), "panel can still request cancellation");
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
        ChunkyTasks.select(nether);
        expect(PanelState.processed == 50 && PanelState.percent == 25 && PanelState.rate == 15, "isolated nether metrics");
        ChunkyTasks.accept("[Chunky] Task paused for minecraft:the_nether.", worlds);
        ChunkyTasks.accept("[Chunky] No tasks running.", worlds);
        expect(PanelState.task == PanelState.Task.PAUSED, "no task does not complete paused task");
        ChunkyTasks.select(overworld);
        expect(PanelState.task == PanelState.Task.STOPPED && PanelState.processed == 80, "unknown outcome preserves progress");
        ChunkyTasks.accept("[Chunky] Task finished for minecraft:overworld. Processed: 399 chunks (99.75%), Total time: 0:00:50", worlds);
        expect(PanelState.task == PanelState.Task.DONE && PanelState.percent == 100 && PanelState.processed == 399 && PanelState.elapsedMs == 50000, "explicit completion");
        ChunkyTasks.select(nether);
        ChunkyTasks.accept("[Chunky] 任务取消于 minecraft:the_nether。", worlds);
        expect(PanelState.task == PanelState.Task.NONE, "explicit cancellation");
        expect(!ChunkyTasks.accept("[Chunky] Task running for minecraft:the_nether. Processed: 5 regions (15.00%)", worlds), "trim status ignored");
        checkChunkyCompletion(overworld, nether, worlds);
        ChunkyTasks.reset();
        ChunkyTasks.select(nether);
        String smithStart = "[Chunksmith] 在 minecraft:the_nether 中，以 0, 0 为中心，半径为 256 的 square 区域生成任务已开始。";
        expect(CommandRunner.isChunkyTrimStart(smithStart.toLowerCase(java.util.Locale.ROOT), nether), "Chinese Chunksmith trim shares the start text");
        expect(ChunkyTasks.accept(smithStart, worlds) && PanelState.task == PanelState.Task.RUNNING, "Chinese Chunksmith generation start");
        ChunkyTasks.accept("[Chunksmith] 没有在运行的任务。", worlds);
        expect(PanelState.task == PanelState.Task.STOPPED && PanelState.percent < 0, "Chunksmith no-task does not fabricate completion");
        var completed = new ChunkyCompletion.Completion(nether, 64, 0, 0, 9);
        expect(ChunkyTasks.accept(completed.feedback("Chunksmith"), worlds) && PanelState.task == PanelState.Task.DONE
                && PanelState.processed == 64 && PanelState.percent == 100, "Chunksmith server completion settles the correct dimension");
    }

    private static void checkChunkyCompletion(String overworld, String nether, List<String> worlds)
            throws ReflectiveOperationException {
        ChunkyTasks.reset();
        ChunkyTasks.select(overworld);
        ChunkyTasks.accept("[Chunky] Task running for minecraft:overworld. Processed: 4123 chunks (97.59%), ETA: 0:00:02", worlds);
        ChunkyTasks.accept("[Chunky] No tasks running.", worlds);
        expect(PanelState.task == PanelState.Task.STOPPED && PanelState.processed == 4123, "no task is not proof of completion at 98 percent");

        var api = new FakeChunkyApi();
        ChunkyCompletion.subscribe(api, FakeProgress.class, result -> ChunkyTasks.accept(result.feedback("Chunky"), worlds));
        api.emit(new FakeProgress(overworld, 4123, false, 0, 0, 2));
        expect(PanelState.task == PanelState.Task.STOPPED, "non-final progress does not report completion");
        api.emit(new FakeProgress(nether, 64, true, 0, 0, 9));
        expect(PanelState.task == PanelState.Task.STOPPED, "completion for another dimension does not affect selection");
        api.emit(new FakeProgress(overworld, 4225, true, 0, 1, 36));
        ChunkyTasks.accept("[Chunky] No tasks running.", worlds);
        expect(PanelState.task == PanelState.Task.DONE && PanelState.percent == 100 && PanelState.processed == 4225
                && PanelState.total == 4225 && PanelState.elapsedMs == 96000 && PanelState.etaMs == 0,
                "final event resolves the screenshot case and later polls preserve completion");
        ChunkyTasks.accept("[Chunky] Task started in minecraft:overworld for the square region", worlds);
        expect(PanelState.task == PanelState.Task.RUNNING && PanelState.percent < 0, "a new generation starts with fresh progress");
        ChunkyTasks.select(nether);
        expect(PanelState.task == PanelState.Task.DONE && PanelState.processed == 64, "completion retained for another dimension");
    }

    public record FakeProgress(String world, long chunks, boolean complete, long hours, long minutes, long seconds) {}

    public static final class FakeChunkyApi {
        private Consumer<FakeProgress> listener;
        public void onGenerationProgress(Consumer<FakeProgress> listener) { this.listener = listener; }
        void emit(FakeProgress progress) { listener.accept(progress); }
    }

    private static void expect(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
