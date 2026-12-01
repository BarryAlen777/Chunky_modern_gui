package cn.blockforge.generated.chunksmithchunksmithgu;

import cn.blockforge.generated.chunksmithchunksmithgu.net.Net;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

/** 双端入口：只注册握手和热力图数据包，不加载客户端界面。 */
@Mod(ChunkSmithGuiMod.MOD_ID)
public final class ChunkSmithGuiMod {
    public static final String MOD_ID = "chunksmith_modern_gui";
    public static final String MOD_NAME = "Chunksmith modern gui";

    public ChunkSmithGuiMod(IEventBus modBus) {
        Net.register(modBus);
    }
}
