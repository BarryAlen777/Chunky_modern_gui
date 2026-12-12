package cn.blockforge.generated.chunksmithchunksmithgu;

import cn.blockforge.generated.chunksmithchunksmithgu.net.Net;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;

/** 双端入口：注册可选网络功能和服务端任务完成通知，不加载客户端界面。 */
@Mod(ChunkSmithGuiMod.MOD_ID)
public final class ChunkSmithGuiMod {
    public static final String MOD_ID = "chunksmith_modern_gui";
    public static final String MOD_NAME = "Chunky现代化面板";

    public ChunkSmithGuiMod(IEventBus modBus) {
        Net.register(modBus);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, GenerationCompletion::onServerStarting);
        NeoForge.EVENT_BUS.addListener(GenerationCompletion::onServerStopping);
    }
}
