package cn.blockforge.generated.chunksmithchunksmithgu;

import cn.blockforge.generated.chunksmithchunksmithgu.net.Net;
import cn.blockforge.generated.chunksmithchunksmithgu.net.NetClient;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Locale;

/** 客户端独立入口：专用服务器不创建这个入口，也不会加载面板。 */
@Mod(value = ChunkSmithGuiMod.MOD_ID, dist = Dist.CLIENT)
public final class ClientSetup {
    public ClientSetup(IEventBus modBus) {
        modBus.addListener(ClientSetup::onRegisterKeyMappings);
        modBus.addListener(ClientSetup::onClientSetup);
        Net.setClientHandlers(NetClient::handleHandshake, NetClient::handleHeatmap);
    }

    private static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(ClientKeys.TOGGLE);
    }

    private static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            Settings.load();
            PrereqStatus.scan();
            PanelState.warmUpSets();
            LogCapture.init();
            NeoForge.EVENT_BUS.register(new ClientKeys.TickEvents());
            if (!Settings.languageChosen) {
                String code = Minecraft.getInstance().options.languageCode;
                Settings.language = code != null && code.toLowerCase(Locale.ROOT).startsWith("zh") ? Lang.ZH : Lang.EN;
                Lang.invalidate();
            }
        });
    }
}
