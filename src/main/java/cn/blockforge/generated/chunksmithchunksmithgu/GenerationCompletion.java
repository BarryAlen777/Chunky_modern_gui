package cn.blockforge.generated.chunksmithchunksmithgu;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

import java.util.regex.Pattern;

/** 转发前置写到原版服务器控制台的完成回报；没有完成回报时不猜测任务结果。 */
final class GenerationCompletion {
    private static CompletionAppender active;

    private GenerationCompletion() {}

    static void onServerStarting(ServerStartingEvent event) {
        var mods = ModList.get();
        boolean smith = mods.isLoaded("chunksmith") || mods.isLoaded("chunkysmith");
        boolean chunky = mods.isLoaded("chunky");
        if (smith == chunky || !(LogManager.getLogger(MinecraftServer.class) instanceof Logger logger)) return;
        detach();
        active = new CompletionAppender(logger, event.getServer(), chunky);
        active.start();
        logger.addAppender(active);
    }

    static void onServerStopping(ServerStoppingEvent event) {
        if (active != null && active.server == event.getServer()) detach();
    }

    private static void detach() {
        if (active == null) return;
        active.logger.removeAppender(active);
        active.stop();
        active = null;
    }

    private static final class CompletionAppender extends AbstractAppender {
        private final Logger logger;
        private final MinecraftServer server;
        private final Pattern done;
        private final String rootName;

        CompletionAppender(Logger logger, MinecraftServer server, boolean chunky) {
            super("ChunksmithPanelCompletion", null, null, true, Property.EMPTY_ARRAY);
            this.logger = logger;
            this.server = server;
            rootName = chunky ? "chunky" : "cs";
            done = Pattern.compile("^\\[" + (chunky ? "Chunky" : "Chunksmith") + "]\\s*"
                    + "(?:Task finished for |任务结束于 )([a-z0-9_.-]+:[a-z0-9_./-]+)[.。]\\s*"
                    + "(?:Processed: |处理了 )[0-9,]+\\s*(?:chunks|个区块)\\s*\\([0-9]+(?:[.,][0-9]+)?%\\).*$");
        }

        @Override
        public void append(LogEvent event) {
            if (!MinecraftServer.class.getName().equals(event.getLoggerName())) return;
            String text = event.getMessage().getFormattedMessage();
            var match = done.matcher(text);
            if (!match.matches()) return;
            String world = match.group(1);
            server.execute(() -> {
                if (!isStarted() || !server.levelKeys().stream().anyMatch(dim -> dim.location().toString().equals(world))) return;
                var root = server.getCommands().getDispatcher().getRoot().getChild(rootName);
                var progress = root == null ? null : root.getChild("progress");
                if (progress == null) return;
                Component message = Component.literal(text);
                for (var player : server.getPlayerList().getPlayers()) {
                    var source = player.createCommandSourceStack();
                    if (root.canUse(source) && progress.canUse(source)) player.sendSystemMessage(message);
                }
            });
        }
    }
}
