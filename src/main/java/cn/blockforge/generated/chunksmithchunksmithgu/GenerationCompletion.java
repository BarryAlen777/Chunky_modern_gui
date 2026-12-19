package cn.blockforge.generated.chunksmithchunksmithgu;

import cn.blockforge.generated.chunksmithchunksmithgu.net.Net;
import com.mojang.logging.LogUtils;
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

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** 接收可选前置的实际进度；旧版不提供接口时，保留完成回报转发。 */
final class GenerationCompletion {
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();
    private static volatile MinecraftServer activeServer;
    private static CompletionAppender fallback;

    private GenerationCompletion() {}

    static void onServerStarting(ServerStartingEvent event) {
        detachFallback();
        var mods = ModList.get();
        boolean smith = mods.isLoaded("chunksmith") || mods.isLoaded("chunkysmith");
        boolean chunky = mods.isLoaded("chunky");
        if (smith == chunky) return;
        var server = event.getServer();
        activeServer = server;
        String backend = chunky ? "Chunky" : "Chunksmith";
        try {
            String pkg = chunky ? "org.popcraft.chunky" : "com.kishku7.chunksmith";
            var provider = Class.forName(pkg + "." + backend + "Provider");
            var instance = provider.getMethod("get").invoke(null);
            var api = instance.getClass().getMethod("getApi").invoke(instance);
            var progress = Class.forName(pkg + ".api.event.task.GenerationProgressEvent", false, provider.getClassLoader());
            subscribe(api, progress, p -> publish(server, backend, p));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            LOGGER.info("无法接入 {} 的进度接口，将使用聊天回报。", backend);
            LOGGER.debug("进度接口不可用", ex);
            if (LogManager.getLogger(MinecraftServer.class) instanceof Logger logger) {
                fallback = new CompletionAppender(logger, server, backend);
                fallback.start();
                logger.addAppender(fallback);
            }
        }
    }

    static void onServerStopping(ServerStoppingEvent event) {
        if (activeServer == event.getServer()) {
            activeServer = null;
            detachFallback();
        }
    }

    private static void detachFallback() {
        if (fallback == null) return;
        fallback.logger.removeAppender(fallback);
        fallback.stop();
        fallback = null;
    }

    static void subscribe(Object api, Class<?> eventType, Consumer<Progress> receiver) throws ReflectiveOperationException {
        Method world = eventType.getMethod("world"), chunks = eventType.getMethod("chunks"), complete = eventType.getMethod("complete");
        Method hours = eventType.getMethod("hours"), minutes = eventType.getMethod("minutes"), seconds = eventType.getMethod("seconds");
        Method pct = eventType.getMethod("progress"), rate = eventType.getMethod("rate");
        Method x = eventType.getMethod("x"), z = eventType.getMethod("z");
        var lastSent = new ConcurrentHashMap<String, Long>();
        Consumer<Object> listener = event -> {
            try {
                String dim = (String) world.invoke(event);
                boolean done = (boolean) complete.invoke(event);
                if (done) lastSent.remove(dim);
                else {
                    long now = System.nanoTime();
                    if (lastSent.compute(dim, (key, before) -> before == null || now - before >= 1_000_000_000L ? now : before) != now) return;
                }
                receiver.accept(new Progress(dim, (long) chunks.invoke(event), done,
                        ((Number) pct.invoke(event)).doubleValue(), ((Number) rate.invoke(event)).doubleValue(),
                        (long) hours.invoke(event), (long) minutes.invoke(event), (long) seconds.invoke(event),
                        ((Number) x.invoke(event)).longValue(), ((Number) z.invoke(event)).longValue()));
            } catch (ReflectiveOperationException ex) {
                LOGGER.debug("无法读取 {} 的任务事件。", eventType.getSimpleName(), ex);
            }
        };
        api.getClass().getMethod("onGenerationProgress", Consumer.class).invoke(api, listener);
    }

    record Progress(String world, long chunks, boolean done, double percent, double rate,
                    long hours, long minutes, long seconds, long x, long z) {
        String feedback(String backend) {
            if (done) return String.format(Locale.ROOT,
                    "[%s] Task finished for %s. Processed: %d chunks (100.00%%), Total time: %d:%02d:%02d",
                    backend, world, chunks, hours, minutes, seconds);
            return String.format(Locale.ROOT,
                    "Task running for %s. Processed: %d chunks (%.2f%%), ETA: %d:%02d:%02d, Rate: %.1f cps, Current: %d, %d",
                    world, chunks, percent, hours, minutes, seconds, rate, x, z);
        }
    }

    private static void publish(MinecraftServer server, String backend, Progress p) {
        if (activeServer != server || p.chunks < 0 || p.world.length() > 512) return;
        if (!p.done && (!Double.isFinite(p.percent) || !Double.isFinite(p.rate) || p.rate < 0
                || p.percent < 0 || p.percent > 100)) return;
        String text = p.feedback(backend);
        broadcast(server, backend, p.world, text, !p.done);
    }

    private static void broadcast(MinecraftServer server, String backend, String world, String text, boolean live) {
        server.execute(() -> {
            if (activeServer != server || server.levelKeys().stream().noneMatch(dim -> dim.location().toString().equals(world))) return;
            var root = server.getCommands().getDispatcher().getRoot().getChild(backend.equals("Chunky") ? "chunky" : "cs");
            var progress = root == null ? null : root.getChild("progress");
            if (progress == null) return;
            for (var player : server.getPlayerList().getPlayers()) {
                var source = player.createCommandSourceStack();
                if (!root.canUse(source) || !progress.canUse(source)) continue;
                if (live) Net.sendTaskProgress(player, backend, text);
                else player.sendSystemMessage(Component.literal(text));
            }
        });
    }

    private static final class CompletionAppender extends AbstractAppender {
        private final Logger logger;
        private final MinecraftServer server;
        private final String backend;
        private final Pattern done;

        CompletionAppender(Logger logger, MinecraftServer server, String backend) {
            super("ChunksmithPanelCompletion", null, null, true, Property.EMPTY_ARRAY);
            this.logger = logger;
            this.server = server;
            this.backend = backend;
            done = Pattern.compile("^\\[" + backend + "]\\s*"
                    + "(?:Task finished for |任务结束于 )([a-z0-9_.-]+:[a-z0-9_./-]+)[.。]\\s*"
                    + "(?:Processed: |处理了 )[0-9,]+\\s*(?:chunks|个区块)\\s*\\([0-9]+(?:[.,][0-9]+)?%\\).*$");
        }

        @Override
        public void append(LogEvent event) {
            if (!isStarted() || !MinecraftServer.class.getName().equals(event.getLoggerName())) return;
            String text = event.getMessage().getFormattedMessage();
            var match = done.matcher(text);
            if (match.matches()) broadcast(server, backend, match.group(1), text, false);
        }
    }
}
