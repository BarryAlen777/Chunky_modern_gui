package cn.blockforge.generated.chunksmithchunksmithgu;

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
import java.util.function.Consumer;

/** 把 Chunky 只发到控制台的生成完成结果同步给有任务管理权限的玩家。 */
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
            subscribe(api, progress, completion -> publish(server, name, completion));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            LOGGER.warn("无法接收 {} 的完成事件，将继续使用聊天回包读取进度。", name, ex);
        }
    }

    static void subscribe(Object api, Class<?> progress, Consumer<Completion> receiver) throws ReflectiveOperationException {
        Method complete = progress.getMethod("complete");
        Method world = progress.getMethod("world");
        Method chunks = progress.getMethod("chunks");
        Method hours = progress.getMethod("hours");
        Method minutes = progress.getMethod("minutes");
        Method seconds = progress.getMethod("seconds");
        Consumer<Object> listener = update -> {
            try {
                // 不能用 onGenerationComplete：Chunky 1.3.146 在暂停和取消退出时也发它。
                // 只有进度事件里 complete=true 才说明区块都处理完了，并带有准确的区块数。
                if ((boolean) complete.invoke(update)) {
                    receiver.accept(new Completion((String) world.invoke(update), (long) chunks.invoke(update),
                            (long) hours.invoke(update), (long) minutes.invoke(update), (long) seconds.invoke(update)));
                }
            } catch (ReflectiveOperationException ex) {
                LOGGER.warn("无法读取 Chunky 的完成事件。", ex);
            }
        };
        api.getClass().getMethod("onGenerationProgress", Consumer.class).invoke(api, listener);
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

    record Completion(String world, long chunks, long hours, long minutes, long seconds) {
        String feedback(String backend) {
            // 沿用任务系统回包格式，让面板直接按维度收尾。
            return String.format(Locale.ROOT, "[%s] Task finished for %s. Processed: %d chunks (100.00%%), Total time: %d:%02d:%02d",
                    backend, world, chunks, hours, minutes, seconds);
        }
    }
}
