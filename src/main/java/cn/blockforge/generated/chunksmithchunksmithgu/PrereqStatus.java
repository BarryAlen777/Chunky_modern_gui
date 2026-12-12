package cn.blockforge.generated.chunksmithchunksmithgu;

import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.neoforged.fml.ModList;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** 只按当前服务端和玩家实际可见的命令识别前置；客户端的模组名单不代表远端。 */
public final class PrereqStatus {
    public enum Backend { UNKNOWN, NONE, CONFLICT, CHUNKSMITH, CHUNKY }
    public enum Perm { UNKNOWN, READONLY, OPERATOR }

    public static Backend backend = Backend.UNKNOWN;
    public static Perm perm = Perm.UNKNOWN;
    public static String rootCommand = "";
    private static Set<String> commands = Set.of();
    private static ClientPacketListener connection;
    private static CommandNode<?> lastRoot;
    private static Backend serverBackend;

    private PrereqStatus() {}

    public static void resetConnection() {
        connection = null;
        serverBackend = null;
        lastRoot = null;
        backend = Backend.UNKNOWN;
        perm = Perm.UNKNOWN;
        rootCommand = "";
        commands = Set.of();
        CommandRunner.resetSession();
        DimensionTasks.reset();
        PanelState.trimConfirmed = false;
        PanelState.lastCommandSentMs = 0;
        PanelState.clearTask();
    }

    public static void acceptServerBackend(String id) {
        refreshTree();
        serverBackend = id == null ? Backend.NONE : switch (id) {
            case "chunksmith", "chunkysmith" -> Backend.CHUNKSMITH;
            case "chunky" -> Backend.CHUNKY;
            case "conflict" -> Backend.CONFLICT;
            default -> Backend.UNKNOWN;
        };
        lastRoot = null;
        refreshTree();
    }

    public static void refreshTree() {
        Minecraft mc = Minecraft.getInstance();
        var listener = mc.getConnection();
        if (listener != connection) {
            resetConnection();
            connection = listener;
        }
        if (listener == null || listener.getCommands() == null) return;
        var tree = listener.getCommands().getRoot();
        if (lastRoot == tree) return;
        lastRoot = tree;
        var cs = tree.getChild("cs");
        if (cs == null) cs = tree.getChild("chunksmith");
        var cy = tree.getChild("chunky");
        var smithCommands = children(cs);
        var chunkyCommands = children(cy);
        boolean smithAlias = cy != null && (chunkyCommands.contains("set")
                || cs != null && (cy.getRedirect() == cs || cs.getRedirect() == cy
                || cy.getRedirect() != null && cy.getRedirect() == cs.getRedirect()));
        boolean smithVisible = !smithCommands.isEmpty() || smithAlias;
        boolean chunkyVisible = !smithAlias && chunkyCommands.containsAll(Set.of("world", "shape", "start", "progress"));
        Backend detected = serverBackend;
        if (mc.getSingleplayerServer() != null) {
            var mods = ModList.get();
            boolean smith = mods.isLoaded("chunksmith") || mods.isLoaded("chunkysmith");
            boolean chunky = mods.isLoaded("chunky");
            detected = smith && chunky ? Backend.CONFLICT : smith ? Backend.CHUNKSMITH : chunky ? Backend.CHUNKY : Backend.NONE;
        }
        if (detected == null || detected == Backend.UNKNOWN) {
            // 相同字面量的命令若被两个前置合并，不把 /chunky 当成独立且可靠的入口。
            detected = smithVisible && chunkyVisible ? Backend.CONFLICT : smithVisible ? Backend.CHUNKSMITH
                    : chunkyVisible ? Backend.CHUNKY : Backend.UNKNOWN;
        }
        var node = detected == Backend.CHUNKSMITH ? (cs != null ? cs : smithAlias ? cy : null)
                : detected == Backend.CHUNKY && !smithAlias && !smithVisible ? cy : null;
        String root = node == null ? "" : node.getName();
        Set<String> visible = children(node);
        if (detected != backend || !root.equals(rootCommand)) {
            CommandRunner.resetSession();
            DimensionTasks.reset();
            PanelState.clearTask();
            PanelState.trimConfirmed = false;
            PanelState.world = currentDimension();
            PanelState.shape = "square";
        }
        backend = detected;
        rootCommand = root;
        commands = visible;
        perm = !identified() ? Perm.UNKNOWN : supports("start") || supports("trim") ? Perm.OPERATOR : Perm.READONLY;
    }

    private static Set<String> children(CommandNode<?> node) {
        if (node == null) return Set.of();
        if (node.getChildren().isEmpty() && node.getRedirect() != null) node = node.getRedirect();
        return node.getChildren().stream().map(CommandNode::getName).collect(Collectors.toUnmodifiableSet());
    }

    public static boolean isChunky() { return backend == Backend.CHUNKY; }
    public static boolean identified() { return isChunky() || backend == Backend.CHUNKSMITH; }
    public static boolean prereqOk() { return identified() && !rootCommand.isEmpty(); }
    public static boolean supports(String sub) { return prereqOk() && commands.contains(sub); }
    public static Set<String> visibleCommands() { return commands; }
    public static String modeName() { return isChunky() ? "Chunky" : backend == Backend.CHUNKSMITH ? "Chunksmith" : ""; }
    public static String currentDimension() {
        var level = Minecraft.getInstance().level;
        return level == null ? "minecraft:overworld" : level.dimension().location().toString();
    }
    public static List<String> dimensions() {
        var listener = Minecraft.getInstance().getConnection();
        var levels = listener == null ? null : listener.levels();
        return levels == null || levels.isEmpty() ? List.of(currentDimension())
                : levels.stream().map(key -> key.location().toString()).sorted().toList();
    }
}
