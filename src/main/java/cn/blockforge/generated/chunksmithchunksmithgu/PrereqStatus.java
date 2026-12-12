package cn.blockforge.generated.chunksmithchunksmithgu;

import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.Connection;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.network.NetworkHooks;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@OnlyIn(Dist.CLIENT)
public final class PrereqStatus {
    public enum Backend { UNKNOWN, NONE, CONFLICT, CHUNKSMITH, CHUNKY }
    public enum Perm { UNKNOWN, READONLY, OPERATOR }

    public static Backend backend = Backend.UNKNOWN;
    public static Perm perm = Perm.UNKNOWN;
    public static String rootCommand = "";
    public static Set<String> visibleSubcommands = Set.of();
    private static Connection connection;
    private static CommandNode<SharedSuggestionProvider> lastTree;
    private static long lastScan;

    private PrereqStatus() {}

    static Backend detect(Collection<String> ids) {
        boolean smith = ids.contains("chunksmith") || ids.contains("chunkysmith");
        boolean chunky = ids.contains("chunky");
        return smith ? (chunky ? Backend.CONFLICT : Backend.CHUNKSMITH) : (chunky ? Backend.CHUNKY : Backend.NONE);
    }

    public static void refreshTree() {
        Minecraft mc = Minecraft.getInstance();
        var listener = mc.getConnection();
        Connection current = listener == null ? null : listener.getConnection();
        if (current != connection) {
            connection = current;
            lastTree = null;
            lastScan = 0;
            backend = Backend.UNKNOWN;
            rootCommand = "";
            visibleSubcommands = Set.of();
            perm = Perm.UNKNOWN;
            CommandRunner.resetSession();
            PanelState.resetSession();
            ChunkyTasks.reset();
            cn.blockforge.generated.chunksmithchunksmithgu.net.Net.serverWorlds = null;
        }
        if (current == null || listener.getCommands() == null) return;
        var tree = listener.getCommands().getRoot();
        long now = System.currentTimeMillis();
        if (lastTree == tree && now - lastScan < 1000) return;
        lastTree = tree;
        lastScan = now;

        Backend detected = Backend.UNKNOWN;
        if (mc.getSingleplayerServer() != null) {
            detected = detect(ModList.get().getMods().stream().map(m -> m.getModId()).toList());
        } else {
            var data = NetworkHooks.getConnectionData(current);
            if (data != null && !data.getModList().isEmpty()) detected = detect(data.getModList());
        }
        var smith = tree.getChild("cs");
        if (smith == null) smith = tree.getChild("chunksmith");
        var chunky = tree.getChild("chunky");
        // 只在没有 Forge 模组名单时按各自独有的命令结构识别。
        if (detected == Backend.UNKNOWN) {
            boolean hasSmith = children(smith).containsAll(Set.of("pattern", "world", "start"));
            boolean hasChunky = children(chunky).containsAll(Set.of("shape", "world", "start"));
            boolean chunkyAlias = chunky != null && (chunky.getRedirect() != null && chunky.getRedirect() == smith
                    || children(chunky).contains("set"));
            if (hasSmith) detected = hasChunky && !chunkyAlias ? Backend.CONFLICT : Backend.CHUNKSMITH;
            else if (hasChunky && !chunkyAlias) detected = Backend.CHUNKY;
        }
        var node = detected == Backend.CHUNKY ? chunky : detected == Backend.CHUNKSMITH ? smith : null;
        if (node == null && detected == Backend.CHUNKSMITH && children(chunky).containsAll(Set.of("pattern", "set"))) node = chunky;
        Backend previous = backend;
        boolean previousDimensions = usesDimensionIds();
        backend = detected;
        rootCommand = node == null ? "" : node.getName();
        visibleSubcommands = children(node);
        if (previous != detected || previousDimensions != usesDimensionIds()) {
            CommandRunner.resetSession();
            PanelState.resetForm(usesDimensionIds() ? currentDimension() : "world");
            PanelState.clearTask();
            ChunkyTasks.reset();
        }
        perm = !identified() ? Perm.UNKNOWN
                : supports("start") || supports("trim") ? Perm.OPERATOR : Perm.READONLY;
    }

    private static Set<String> children(CommandNode<?> node) {
        if (node == null) return Set.of();
        if (node.getChildren().isEmpty() && node.getRedirect() != null) node = node.getRedirect();
        return node.getChildren().stream().map(CommandNode::getName).collect(Collectors.toUnmodifiableSet());
    }

    public static boolean isChunky() { return backend == Backend.CHUNKY; }
    public static boolean identified() { return isChunky() || backend == Backend.CHUNKSMITH; }
    public static boolean prereqOk() { return identified() && !rootCommand.isEmpty(); }
    public static boolean supports(String subcommand) { return prereqOk() && visibleSubcommands.contains(subcommand); }
    public static String modeName() { return isChunky() ? "Chunky" : backend == Backend.CHUNKSMITH ? "Chunksmith" : ""; }
    public static String currentDimension() {
        var level = Minecraft.getInstance().level;
        return level == null ? "minecraft:overworld" : level.dimension().location().toString();
    }
    public static List<String> dimensions() {
        var listener = Minecraft.getInstance().getConnection();
        if (listener == null) return List.of(currentDimension());
        var levels = listener.levels();
        if (levels == null || levels.isEmpty()) return List.of(currentDimension());
        return levels.stream().map(k -> k.location().toString()).sorted().toList();
    }

    public static String missingSubcommands(boolean trim) {
        if (!prereqOk()) return null;
        var required = List.of("world", trim ? "trim" : "start", "radius", shapeCommand(),
                PanelState.centerMode.equals("spawn") ? "spawn" : "center");
        String missing = required.stream().filter(s -> !supports(s)).map(s -> "/" + rootCommand + " " + s)
                .collect(Collectors.joining("、"));
        return missing.isEmpty() ? null : missing;
    }

    public static String shapeCommand() { return isChunky() || supports("shape") ? "shape" : "pattern"; }
    public static boolean usesDimensionIds() { return isChunky() || backend == Backend.CHUNKSMITH && supports("shape"); }
}
