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
    private static int atlasRequestId;
    private static Net.AtlasCoverage atlasCoverage;
    private static PanelState.HeatRange requestedHeatRange;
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
        PrereqStatus.acceptServerBackend(message.prereqId);
    }

    public static void resetConnection() {
        serverWorlds = null;
        clearAtlas();
        PanelState.nextHeatRequestId();
        requestedHeatRange = PanelState.heatRange = null;
        PanelState.heat = null;
        PanelState.heatNoServer = false;
        PanelState.heatRequestSentMs = 0;
    }

    public static net.minecraft.core.BlockPos heatSpawn(String dim) {
        Minecraft mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server != null) {
            var key = Net.resolveLevel(server, dim);
            var level = key == null ? null : server.getLevel(key);
            if (level != null) return level.getSharedSpawnPos();
        }
        var level = mc.level;
        return level != null && level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)
                && dim.equals(level.dimension().location().toString()) ? level.getSharedSpawnPos() : null;
    }

    public static void requestHeatmap(String dim, int cx, int cz, int half, PanelState.HeatRange range) {
        int requestId = PanelState.nextHeatRequestId();
        requestedHeatRange = range;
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
                            PanelState.heatRange = range;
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

    public static Net.AtlasCoverage atlasCoverage() { return atlasCoverage; }

    public static void clearAtlas() {
        --atlasRequestId;
        atlasCoverage = null;
    }

    public static boolean canScanAtlas(Minecraft mc) {
        return mc.getSingleplayerServer() != null || serverHasChannel(Net.HeatmapC2S.TYPE);
    }

    public static int requestAtlas(Minecraft mc, String dim, int cx, int cz, int half) {
        int id = --atlasRequestId;
        int x = Math.clamp(cx, -1_875_000, 1_875_000), z = Math.clamp(cz, -1_875_000, 1_875_000);
        int window = Math.clamp(half, Net.MIN_HALF, Net.MAX_HALF);
        var local = mc.getSingleplayerServer();
        if (local != null) {
            var level = Net.resolveLevel(local, dim);
            if (level == null) {
                atlasFailure(id, dim, x, z, window, "维度不存在");
                return id;
            }
            LOCAL_SCAN.execute(() -> {
                try {
                    var result = Net.scanRegions(local, level, x, z, window);
                    var reply = new Net.HeatmapS2C(id, dim, x, z, window, result.rx, result.rz, result.bits);
                    mc.execute(() -> acceptAtlas(reply));
                } catch (RuntimeException error) {
                    mc.execute(() -> atlasFailure(id, dim, x, z, window, "扫描失败"));
                }
            });
        } else if (!serverHasChannel(Net.HeatmapC2S.TYPE)) {
            atlasFailure(id, dim, x, z, window, "服务端未提供区块存档");
        } else {
            try {
                PacketDistributor.sendToServer(new Net.HeatmapC2S(id, dim, x, z, window));
            } catch (RuntimeException error) {
                atlasFailure(id, dim, x, z, window, "存档请求发送失败");
            }
        }
        return id;
    }

    private static void atlasFailure(int id, String dim, int x, int z, int half, String reason) {
        if (id == atlasRequestId) atlasCoverage = new Net.AtlasCoverage(id, dim, x, z, half, reason, java.util.Map.of());
    }

    private static void acceptAtlas(Net.HeatmapS2C message) {
        if (message.requestId != atlasRequestId) return;
        var regions = new java.util.HashMap<Long, byte[]>();
        for (int i = 0; i < message.regions; i++) {
            regions.put(PanelState.pos(message.rx[i], message.rz[i]), message.bits[i]);
        }
        atlasCoverage = new Net.AtlasCoverage(message.requestId, message.dim, message.cx, message.cz,
                message.half, message.reason, java.util.Map.copyOf(regions));
    }

    public static void handleHeatmap(Net.HeatmapS2C message) {
        if (message.requestId < 0) { acceptAtlas(message); return; }
        if (message.requestId != PanelState.heatRequestId) return;
        PanelState.heatRequestSentMs = 0;
        if (!message.reason.isEmpty()) {
            PanelState.log(PanelState.Level.WARN, "热力图请求被服务端拒绝：" + message.reason);
            return;
        }
        var result = new Net.ScanResult(message.rx, message.rz, message.bits);
        PanelState.heatRange = requestedHeatRange;
        PanelState.heat = result.toData(message.dim, message.cx, message.cz, message.half);
    }
}
