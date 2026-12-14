package cn.blockforge.generated.chunksmithchunksmithgu;

import cn.blockforge.generated.chunksmithchunksmithgu.net.TaskProgressNet;
import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** 把 Chunky 的实际生成进度和完成结果同步给有任务管理权限的玩家。 */
@Mod.EventBusSubscriber(modid = ChunkSmithGuiMod.MOD_ID)
public final class ChunkyCompletion {
    private static final Logger LOGGER = LogUtils.getLogger();

    private ChunkyCompletion() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStarting(ServerStartingEvent event) {
        var mods = ModList.get();
        boolean chunksmith = mods.isLoaded("chunksmith");
        if (mods.isLoaded("chunkysmith") || (chunksmith && mods.isLoaded("chunky"))) return;
        var container = mods.getModContainerById(chunksmith ? "chunksmith" : "chunky").orElse(null);
        if (container == null) return;
        String name = chunksmith ? "Chunksmith" : "Chunky";
        String apiPackage = chunksmith ? "com.kishku7.chunksmith" : "org.popcraft.chunky";
        try {
            // Chunky 是可选前置，不把它的类写进本模组的运行依赖。
            Object forgeMod = container.getMod();
            Object chunky = forgeMod.getClass().getMethod("getChunky").invoke(forgeMod);
            Object api = chunky.getClass().getMethod("getApi").invoke(chunky);
            Class<?> progress = Class.forName(apiPackage + ".api.event.task.GenerationProgressEvent",
                    false, forgeMod.getClass().getClassLoader());
            MinecraftServer server = event.getServer();
            subscribe(api, progress, completion -> publish(server, name, completion),
                    update -> publishProgress(server, name, update));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            LOGGER.warn("无法接收 {} 的完成事件，将继续使用聊天回包读取进度。", name, ex);
        }
    }

    static void subscribe(Object api, Class<?> progress, Consumer<Completion> receiver, Consumer<Progress> updates)
            throws ReflectiveOperationException {
        Method complete = progress.getMethod("complete");
        Method world = progress.getMethod("world");
        Method chunks = progress.getMethod("chunks");
        Method hours = progress.getMethod("hours");
        Method minutes = progress.getMethod("minutes");
        Method seconds = progress.getMethod("seconds");
        LiveReader live = liveReader(progress);
        var lastSent = new ConcurrentHashMap<String, Long>();
        Consumer<Object> listener = update -> {
            try {
                String dim = (String) world.invoke(update);
                // 同一个完成事件明确表示所有区块都处理完了；退出事件也可能意味着暂停或取消。
                if ((boolean) complete.invoke(update)) {
                    lastSent.remove(dim);
                    receiver.accept(new Completion(dim, (long) chunks.invoke(update),
                            (long) hours.invoke(update), (long) minutes.invoke(update), (long) seconds.invoke(update)));
                } else if (live != null) {
                    // 有的版本每个区块都触发进度事件，每个维度最多每秒向玩家推送一次。
                    long now = System.nanoTime();
                    Long previous = lastSent.get(dim);
                    if (previous != null && now - previous < 1_000_000_000L) return;
                    lastSent.put(dim, now);
                    updates.accept(new Progress(dim, (long) chunks.invoke(update),
                            ((Number) live.percent.invoke(update)).doubleValue(), ((Number) live.rate.invoke(update)).doubleValue(),
                            (long) hours.invoke(update), (long) minutes.invoke(update), (long) seconds.invoke(update),
                            ((Number) live.x.invoke(update)).longValue(), ((Number) live.z.invoke(update)).longValue()));
                }
            } catch (ReflectiveOperationException ex) {
                LOGGER.warn("无法读取 Chunky 的进度事件。", ex);
            }
        };
        api.getClass().getMethod("onGenerationProgress", Consumer.class).invoke(api, listener);
    }

    private record LiveReader(Method percent, Method rate, Method x, Method z) {}

    private static LiveReader liveReader(Class<?> progress) {
        try {
            return new LiveReader(progress.getMethod("progress"), progress.getMethod("rate"),
                    progress.getMethod("x"), progress.getMethod("z"));
        } catch (NoSuchMethodException ex) {
            // 旧版或分支缺少实时字段时，仍然接收完成事件，进度继续走聊天轮询。
            return null;
        }
    }

    private static void publishProgress(MinecraftServer server, String backend, Progress update) {
        server.execute(() -> {
            var root = server.getCommands().getDispatcher().getRoot().getChild(backend.equals("Chunky") ? "chunky" : "cs");
            var command = root == null ? null : root.getChild("progress");
            if (command == null) return;
            for (var player : server.getPlayerList().getPlayers()) {
                var source = player.createCommandSourceStack();
                if (root.canUse(source) && command.canUse(source)) TaskProgressNet.send(player, update);
            }
        });
    }

    private static void publish(MinecraftServer server, String backend, Completion completion) {
        server.execute(() -> {
            Component message = Component.literal(completion.feedback(backend));
            String rootName = backend.equals("Chunky") ? "chunky" : "cs";
            var root = server.getCommands().getDispatcher().getRoot().getChild(rootName);
            var progress = root == null ? null : root.getChild("progress");
            if (progress == null) return;
            for (var player : server.getPlayerList().getPlayers()) {
                var source = player.createCommandSourceStack();
                if (root.canUse(source) && progress.canUse(source)) {
                    player.sendSystemMessage(message);
                }
            }
        });
    }

    public record Progress(String world, long chunks, double percent, double rate, long hours, long minutes,
                           long seconds, long x, long z) {
        String feedback() {
            return String.format(Locale.ROOT, "Task running for %s. Processed: %d chunks (%.2f%%), ETA: %d:%02d:%02d, Rate: %.1f cps, Current: %d, %d",
                    world, chunks, percent, hours, minutes, seconds, rate, x, z);
        }
    }

    record Completion(String world, long chunks, long hours, long minutes, long seconds) {
        String feedback(String backend) {
            // 沿用任务系统回包格式，让面板直接按维度收尾。
            return String.format(Locale.ROOT, "[%s] Task finished for %s. Processed: %d chunks (100.00%%), Total time: %d:%02d:%02d",
                    backend, world, chunks, hours, minutes, seconds);
        }
    }
}
