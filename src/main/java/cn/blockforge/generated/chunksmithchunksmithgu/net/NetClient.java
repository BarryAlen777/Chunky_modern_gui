package cn.blockforge.generated.chunksmithchunksmithgu.net;

import cn.blockforge.generated.chunksmithchunksmithgu.PanelState;
import cn.blockforge.generated.chunksmithchunksmithgu.PrereqStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** 客户端握手、请求和回包处理，不在专用服务器加载。 */
public final class NetClient {
    public static List<String> serverWorlds;
    private static final ThreadPoolExecutor LOCAL_SCAN = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), runnable -> {
                Thread thread = new Thread(runnable, "ChunksmithPanel-Heatmap-SP");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.DiscardOldestPolicy());

    private NetClient() {
    }

    private static boolean serverHasChannel(CustomPacketPayload.Type<?> type) {
        var listener = Minecraft.getInstance().getConnection();
        return listener != null && NetworkRegistry.hasChannel(listener, type.id());
    }

    public static void requestHandshake() {
        var listener = Minecraft.getInstance().getConnection();
        if (serverWorlds == null && listener != null) {
            // 即使服务器只装了前置，也能从原版登录包取到已注册维度。
            serverWorlds = listener.levels().stream().map(key -> key.location().toString()).sorted().toList();
        }
        if (serverHasChannel(Net.HandshakeC2S.TYPE)) PacketDistributor.sendToServer(new Net.HandshakeC2S());
    }

    public static void handleHandshake(Net.HandshakeS2C message) {
        // 原版登录包给出完整列表，握手包只在没有列表时补齐，避免截断很多自定义维度的存档。
        if (serverWorlds == null || serverWorlds.isEmpty()) serverWorlds = message.worlds;
        PrereqStatus.serverVersion = message.prereqVersion;
        PrereqStatus.invalidateOkCache();
    }

    public static void resetConnection() {
        serverWorlds = null;
        PanelState.nextHeatRequestId();
        PanelState.heat = null;
        PanelState.heatNoServer = false;
        PanelState.heatRequestSentMs = 0;
    }

    public static void requestHeatmap(String dim, int cx, int cz, int half) {
        int requestId = PanelState.nextHeatRequestId();
        int window = Math.clamp(half, Net.MIN_HALF, Net.MAX_HALF);
        PanelState.heatRequestSentMs = System.currentTimeMillis();
        PanelState.heatNoServer = false;
        Minecraft mc = Minecraft.getInstance();
        var localServer = mc.getSingleplayerServer();
        if (mc.isSingleplayer() && localServer != null) {
            var dimension = Net.resolveLevel(localServer, dim);
            if (dimension == null) {
                PanelState.heatRequestSentMs = 0;
                PanelState.log(PanelState.Level.WARN, "维度不存在");
                return;
            }
            LOCAL_SCAN.execute(() -> {
                try {
                    var data = Net.scanRegions(localServer, dimension, cx, cz, window).toData(dim, cx, cz, window);
                    mc.execute(() -> {
                        if (requestId == PanelState.heatRequestId) {
                            PanelState.heatRequestSentMs = 0;
                            PanelState.heat = data;
                        }
                    });
                } catch (RuntimeException e) {
                    mc.execute(() -> {
                        if (requestId == PanelState.heatRequestId) {
                            PanelState.heatRequestSentMs = 0;
                            PanelState.log(PanelState.Level.WARN, "热力图扫描失败: " + e);
                        }
                    });
                }
            });
            return;
        }
        if (!serverHasChannel(Net.HeatmapC2S.TYPE)) {
            PanelState.heatNoServer = true;
            PanelState.log(PanelState.Level.WARN, "服务器未安装面板模组服务端部分，热力图需要服务端支持。");
            return;
        }
        PacketDistributor.sendToServer(new Net.HeatmapC2S(requestId, dim, cx, cz, window));
    }

    public static void handleHeatmap(Net.HeatmapS2C message) {
        if (message.requestId != PanelState.heatRequestId) return;
        PanelState.heatRequestSentMs = 0;
        if (!message.reason.isEmpty()) {
            PanelState.log(PanelState.Level.WARN, "热力图请求被服务端拒绝：" + message.reason);
            return;
        }
        var result = new Net.ScanResult(message.rx, message.rz, message.bits);
        PanelState.heat = result.toData(message.dim, message.cx, message.cz, message.half);
    }
}
