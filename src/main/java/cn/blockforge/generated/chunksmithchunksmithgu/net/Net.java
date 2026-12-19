package cn.blockforge.generated.chunksmithchunksmithgu.net;

import cn.blockforge.generated.chunksmithchunksmithgu.ChunkSmithGuiMod;
import cn.blockforge.generated.chunksmithchunksmithgu.PanelState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** 面板的可选网络功能：前置版本和维度列表握手，以及服务端存档热力图。 */
public final class Net {
    private static final String PROTOCOL = "1";
    static final int MIN_HALF = 16;
    static final int MAX_HALF = 256;
    private static final int MAX_REGIONS = 17 * 17; // 最大窗口在两个方向各跨 17 张区块区域文件
    private static final int MAX_DIM_LENGTH = 512;

    private static Consumer<HandshakeS2C> clientHandshake = payload -> {};
    private static Consumer<HeatmapS2C> clientHeatmap = payload -> {};
    private static Consumer<TaskProgressS2C> clientTaskProgress = payload -> {};

    private Net() {
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String name) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(ChunkSmithGuiMod.MOD_ID, name));
    }

    public static void setClientHandlers(Consumer<HandshakeS2C> handshake, Consumer<HeatmapS2C> heatmap,
                                         Consumer<TaskProgressS2C> taskProgress) {
        clientHandshake = handshake;
        clientHeatmap = heatmap;
        clientTaskProgress = taskProgress;
    }

    public record TaskProgressS2C(String backend, String text) implements CustomPacketPayload {
        static final Type<TaskProgressS2C> TYPE = Net.type("task_progress");
        static final StreamCodec<FriendlyByteBuf, TaskProgressS2C> CODEC = StreamCodec.ofMember(
                (p, b) -> { b.writeUtf(p.backend, 16); b.writeUtf(p.text, 1024); },
                b -> new TaskProgressS2C(b.readUtf(16), b.readUtf(1024)));
        @Override
        public Type<TaskProgressS2C> type() { return TYPE; }
    }

    public static void sendTaskProgress(ServerPlayer player, String backend, String text) {
        if (NetworkRegistry.hasChannel(player.connection, TaskProgressS2C.TYPE.id())) {
            PacketDistributor.sendToPlayer(player, new TaskProgressS2C(backend, text));
        }
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(Net::registerPayloads);
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar(PROTOCOL).optional();
        // 21.1 默认在主线程调用处理器；只有磁盘扫描另交后台线程。
        registrar.playToServer(HandshakeC2S.TYPE, HandshakeC2S.CODEC, Net::handleHandshake);
        registrar.playToClient(HandshakeS2C.TYPE, HandshakeS2C.CODEC, (m, ctx) -> clientHandshake.accept(m));
        registrar.playToServer(HeatmapC2S.TYPE, HeatmapC2S.CODEC, Net::handleHeatmap);
        registrar.playToClient(HeatmapS2C.TYPE, HeatmapS2C.CODEC, (m, ctx) -> clientHeatmap.accept(m));
        registrar.playToClient(TaskProgressS2C.TYPE, TaskProgressS2C.CODEC, (m, ctx) -> clientTaskProgress.accept(m));
    }

    // ==================== 握手 ====================

    public record HandshakeC2S() implements CustomPacketPayload {
        static final Type<HandshakeC2S> TYPE = Net.type("handshake_request");
        static final StreamCodec<FriendlyByteBuf, HandshakeC2S> CODEC = StreamCodec.unit(new HandshakeC2S());

        @Override
        public Type<HandshakeC2S> type() { return TYPE; }
    }

    /** 世界列表最多回传条数，编解码两侧一致，不会静默截断错位。 */
    private static final int MAX_WORLDS = 64;

    public static final class HandshakeS2C implements CustomPacketPayload {
        static final Type<HandshakeS2C> TYPE = Net.type("handshake_response");
        static final StreamCodec<FriendlyByteBuf, HandshakeS2C> CODEC = StreamCodec.ofMember(HandshakeS2C::encode, HandshakeS2C::decode);

        @Override
        public Type<HandshakeS2C> type() { return TYPE; }
        final String prereqId;      // 服务端前置模组 id（null=没有）
        final String prereqVersion; // 版本串
        final List<String> worlds;  // 可选世界/维度列表

        HandshakeS2C(String id, String v, List<String> w) {
            prereqId = id; prereqVersion = v;
            worlds = w.stream().filter(dim -> dim.length() <= MAX_DIM_LENGTH).limit(MAX_WORLDS).toList();
        }

        static void encode(HandshakeS2C m, FriendlyByteBuf b) {
            b.writeBoolean(m.prereqId != null);
            if (m.prereqId != null) { b.writeUtf(m.prereqId); b.writeUtf(m.prereqVersion == null ? "" : m.prereqVersion); }
            b.writeVarInt(m.worlds.size());
            for (String w : m.worlds) b.writeUtf(w);
        }
        static HandshakeS2C decode(FriendlyByteBuf b) {
            String id = null, v = null;
            if (b.readBoolean()) { id = b.readUtf(); v = b.readUtf(); }
            int n = b.readVarInt();
            if (n < 0 || n > MAX_WORLDS) throw new IllegalArgumentException("bad world count: " + n);
            List<String> w = new ArrayList<>();
            for (int i = 0; i < n; i++) w.add(b.readUtf(MAX_DIM_LENGTH));
            return new HandshakeS2C(id, v, w);
        }
    }

    private static void handleHandshake(HandshakeC2S m, IPayloadContext ctx) {
        if (!(ctx.player() instanceof ServerPlayer sp) || sp.getServer() == null) return;
        String id = null, v = null;
        for (String probe : new String[]{"chunksmith", "chunkysmith", "chunky"}) {
            var container = ModList.get().getModContainerById(probe);
            if (container.isPresent()) {
                id = container.get().getModInfo().getModId();
                v = container.get().getModInfo().getVersion().toString();
                break;
            }
        }
        if (id != null && !id.equals("chunky") && ModList.get().isLoaded("chunky")) {
            id = "conflict";
            v = null;
        }
        List<String> worlds = new ArrayList<>();
        for (ResourceKey<Level> k : sp.getServer().levelKeys()) {
            worlds.add(k.location().toString());
        }
        ctx.reply(new HandshakeS2C(id, v, worlds));
    }

    // ==================== 热力图 ====================

    public static final class HeatmapC2S implements CustomPacketPayload {
        static final Type<HeatmapC2S> TYPE = Net.type("heatmap_request");
        static final StreamCodec<FriendlyByteBuf, HeatmapC2S> CODEC = StreamCodec.ofMember(HeatmapC2S::encode, HeatmapC2S::decode);

        @Override
        public Type<HeatmapC2S> type() { return TYPE; }
        final int requestId;
        final String dim; final int cx, cz, half;
        HeatmapC2S(int id, String d, int x, int z, int h) { requestId = id; dim = d; cx = x; cz = z; half = h; }
        static void encode(HeatmapC2S m, FriendlyByteBuf b) {
            b.writeVarInt(m.requestId);
            b.writeUtf(m.dim); b.writeVarInt(m.cx); b.writeVarInt(m.cz); b.writeVarInt(m.half);
        }
        static HeatmapC2S decode(FriendlyByteBuf b) {
            int id = b.readVarInt();
            String d = b.readUtf(MAX_DIM_LENGTH);
            int cx = b.readVarInt();
            int cz = b.readVarInt();
            int half = b.readVarInt();
            if (half < MIN_HALF || half > MAX_HALF) throw new IllegalArgumentException("bad half: " + half);
            if (Math.abs((long) cx) > 1_875_000 || Math.abs((long) cz) > 1_875_000) {
                throw new IllegalArgumentException("heatmap center outside world limits");
            }
            return new HeatmapC2S(id, d, cx, cz, half);
        }
    }

    /** 每个 region（32x32 区块）一张 1024bit 位图，按位存在与否。 */
    public static final class HeatmapS2C implements CustomPacketPayload {
        static final Type<HeatmapS2C> TYPE = Net.type("heatmap_response");
        static final StreamCodec<FriendlyByteBuf, HeatmapS2C> CODEC = StreamCodec.ofMember(HeatmapS2C::encode, HeatmapS2C::decode);

        @Override
        public Type<HeatmapS2C> type() { return TYPE; }
        final int requestId;
        final String dim; final int cx, cz, half;
        final int regions;            // 条目数
        final int[] rx, rz;           // region 坐标
        final byte[][] bits;          // 每 region 128 字节位图
        /** 拒绝原因（报告 P2-2）：空串 = 正常回包；客户端据此区分"被拒"和"真没区块"。 */
        final String reason;
        HeatmapS2C(int id, String d, int x, int z, int h, int[] rx, int[] rz, byte[][] bits) {
            this(id, d, x, z, h, rx, rz, bits, "");
        }
        HeatmapS2C(int id, String d, int x, int z, int h, int[] rx, int[] rz, byte[][] bits, String reason) {
            requestId = id; dim = d; cx = x; cz = z; half = h; regions = rx.length;
            this.rx = rx; this.rz = rz; this.bits = bits;
            this.reason = reason == null ? "" : reason;
        }
        static void encode(HeatmapS2C m, FriendlyByteBuf b) {
            b.writeVarInt(m.requestId);
            b.writeUtf(m.dim); b.writeVarInt(m.cx); b.writeVarInt(m.cz); b.writeVarInt(m.half);
            b.writeVarInt(m.regions);
            for (int i = 0; i < m.regions; i++) {
                b.writeVarInt(m.rx[i]); b.writeVarInt(m.rz[i]);
                b.writeBytes(m.bits[i]);
            }
            b.writeUtf(m.reason, 64);
        }
        static HeatmapS2C decode(FriendlyByteBuf b) {
            int id = b.readVarInt();
            String d = b.readUtf(MAX_DIM_LENGTH);
            int x = b.readVarInt(), z = b.readVarInt(), h = b.readVarInt();
            if (h < MIN_HALF || h > MAX_HALF) throw new IllegalArgumentException("bad half: " + h);
            int n = b.readVarInt();
            if (n < 0 || n > MAX_REGIONS) throw new IllegalArgumentException("bad region count: " + n);
            int[] rx = new int[n], rz = new int[n];
            byte[][] bits = new byte[n][];
            for (int i = 0; i < n; i++) {
                rx[i] = b.readVarInt(); rz[i] = b.readVarInt();
                bits[i] = new byte[128];
                if (b.readableBytes() < 128) throw new IllegalArgumentException("truncated bitmap");
                b.readBytes(bits[i]);
            }
            String reason = b.readUtf(64);
            return new HeatmapS2C(id, d, x, z, h, rx, rz, bits, reason);
        }
    }

    /** 地图册只读取已有的区块位图；与热力图复用同一个扫描协议。 */
    public record AtlasCoverage(int id, String dim, int cx, int cz, int half, String reason,
                                java.util.Map<Long, byte[]> regions) {
        public boolean covers(String dimension, int minX, int minZ, int maxX, int maxZ) {
            return dim.equals(dimension) && minX >= cx - half && maxX <= cx + half
                    && minZ >= cz - half && maxZ <= cz + half;
        }

        public boolean saved(int x, int z) {
            if (!covers(dim, x, z, x, z)) return false;
            byte[] bitmap = regions.get(PanelState.pos(x >> 5, z >> 5));
            int index = (x & 31) + ((z & 31) << 5);
            return bitmap != null && (bitmap[index >> 3] & (1 << (index & 7))) != 0;
        }
    }

    // 客户端主动发起的请求在 NetClient 里。
    // 它们要用 net.minecraft.client.Minecraft，属于客户端专属代码，绝不能留在这个
    // 服务端也会加载的公共类里——否则专用服务器验证 Net 时会去加载客户端类并以
    // “invalid dist DEDICATED_SERVER” 报错。

    // ==================== 服务端扫描的安全护栏 ====================

    /** 扫描用有界线程池：最多 2 个并发扫描 + 4 个排队，满了直接拒绝（而不是刷一个请求起一个线程）。 */
    private static final ThreadPoolExecutor HEAT_EXECUTOR = new ThreadPoolExecutor(
            1, 2, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(4),
            r -> {
                Thread t = new Thread(r, "ChunksmithPanel-Heatmap");
                t.setDaemon(true);
                return t;
            });

    /** 每玩家上次请求时间：冷却 3 秒。 */
    private static final ConcurrentHashMap<UUID, Long> HEAT_LAST_REQ = new ConcurrentHashMap<>();
    private static final long HEAT_COOLDOWN_MS = 3000;
    /** （报告 P2-1）冷却表兜底清理：条目过多时把早于 1 小时的先扔掉，玩家退出也不会漏驻留。 */
    private static final long HEAT_REQ_EXPIRY_MS = 60 * 60_000L;

    private static HeatmapS2C deny(HeatmapC2S m, String reason) {
        return new HeatmapS2C(m.requestId, m.dim, m.cx, m.cz, m.half,
                new int[0], new int[0], new byte[0][], reason);
    }

    private static void handleHeatmap(HeatmapC2S m, IPayloadContext ctx) {
        if (!(ctx.player() instanceof ServerPlayer sp)) return;
        MinecraftServer server = sp.getServer();
        // 拒绝包：空位图 + 带原因（报告 P2-2），客户端能区分"被拒"和"这个范围真没区块"

        // 权限：热力图暴露世界布局，至少要求一级 OP
        if (server == null || !sp.createCommandSourceStack().hasPermission(1)) {
            ctx.reply(deny(m, "需要服务端权限等级 1 以上")); return;
        }
        // 维度必须真实存在（同时挡住任何路径拼接的尝试）
        ResourceKey<Level> levelKey = resolveLevel(server, m.dim);
        if (levelKey == null) {
            ctx.reply(deny(m, "维度不存在")); return;
        }
        // 每玩家冷却
        long now = System.currentTimeMillis();
        Long last = HEAT_LAST_REQ.get(sp.getUUID());
        if (last != null && now - last < HEAT_COOLDOWN_MS) {
            ctx.reply(deny(m, "请求太快，等几秒再试")); return;
        }
        if (HEAT_LAST_REQ.size() > 256) {
            long cutoff = now - HEAT_REQ_EXPIRY_MS;
            HEAT_LAST_REQ.entrySet().removeIf(en -> en.getValue() < cutoff);
        }
        HEAT_LAST_REQ.put(sp.getUUID(), now);

        final String dim = m.dim;
        try {
            HEAT_EXECUTOR.execute(() -> {
                HeatmapS2C reply;
                try {
                    ScanResult r = scanRegions(server, levelKey, m.cx, m.cz, m.half);
                    reply = new HeatmapS2C(m.requestId, dim, m.cx, m.cz, m.half, r.rx, r.rz, r.bits);
                } catch (RuntimeException e) {
                    reply = deny(m, "扫描失败");
                }
                final HeatmapS2C payload = reply;
                server.execute(() -> {
                    if (sp.connection.isAcceptingMessages()) PacketDistributor.sendToPlayer(sp, payload);
                });
            });
        } catch (RejectedExecutionException e) {
            // 队列已满：直接回带原因的拒绝包，避免积压
            ctx.reply(deny(m, "服务端扫描繁忙，稍后再试"));
        }
    }

    /** 只接受服务器已注册的维度，磁盘路径由 Minecraft 按维度键计算。 */
    static ResourceKey<Level> resolveLevel(MinecraftServer server, String dim) {
        ResourceLocation id = dim == null ? null : ResourceLocation.tryParse(dim);
        if (id == null) return null;
        for (ResourceKey<Level> key : server.levelKeys()) {
            if (key.location().equals(id)) return key;
        }
        return null;
    }

    // ==================== region 扫描实现（服务端/单人共用） ====================

    static final class ScanResult {
        final int[] rx; final int[] rz; final byte[][] bits;
        ScanResult(int n) { this(new int[n], new int[n], new byte[n][]); }
        ScanResult(int[] rx, int[] rz, byte[][] bits) { this.rx = rx; this.rz = rz; this.bits = bits; }
        PanelState.HeatData toData(String dim, int cx, int cz, int half) {
            Set<Long> set = new HashSet<>();
            for (int i = 0; i < rx.length; i++) {
                if (bits[i] == null) continue;
                int bx = rx[i] << 5, bz = rz[i] << 5;
                for (int z = 0; z < 32; z++) for (int x = 0; x < 32; x++) {
                    int idx = x + (z << 5);
                    if ((bits[i][idx >> 3] & (1 << (idx & 7))) != 0) {
                        int wx = bx + x, wz = bz + z;
                        if (Math.abs(wx - cx) <= half && Math.abs(wz - cz) <= half) set.add(PanelState.pos(wx, wz));
                    }
                }
            }
            return new PanelState.HeatData(set, dim, cx, cz, half, System.currentTimeMillis());
        }
    }

    static ScanResult scanRegions(MinecraftServer server, ResourceKey<Level> dimension, int cx, int cz, int half) {
        half = Math.clamp(half, MIN_HALF, MAX_HALF);
        Path root = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        Path dimensionRoot = DimensionType.getStorageFolder(dimension, root).normalize();
        if (!dimensionRoot.startsWith(root)) throw new IllegalArgumentException("dimension path outside save");
        Path dir = dimensionRoot.resolve("region");
        // 扫描上限兜底：即使窗口很大，也只扫有限个 region 文件
        int r0x = Math.floorDiv(cx - half, 32), r1x = Math.floorDiv(cx + half, 32);
        int r0z = Math.floorDiv(cz - half, 32), r1z = Math.floorDiv(cz + half, 32);
        List<Object[]> found = new ArrayList<>();
        for (int rz = r0z; rz <= r1z; rz++) {
            for (int rx = r0x; rx <= r1x; rx++) {
                Path f = dir.resolve("r." + rx + "." + rz + ".mca");
                if (!Files.isRegularFile(f)) continue;
                byte[] header = new byte[4096];
                try (RandomAccessFile raf = new RandomAccessFile(f.toFile(), "r")) {
                    raf.readFully(header);
                } catch (IOException e) {
                    continue;
                }
                byte[] bitmap = new byte[128];
                for (int z = 0; z < 32; z++) for (int x = 0; x < 32; x++) {
                    int idx = x + (z << 5);
                    int off = (header[idx * 4] & 0xFF) << 16 | (header[idx * 4 + 1] & 0xFF) << 8 | (header[idx * 4 + 2] & 0xFF);
                    int cnt = header[idx * 4 + 3] & 0xFF;
                    if (off != 0 && cnt >= 1 && cnt <= 255) {
                        int bi = idx;
                        bitmap[bi >> 3] |= (byte) (1 << (bi & 7));
                    }
                }
                found.add(new Object[]{rx, rz, bitmap});
            }
        }
        ScanResult r = new ScanResult(found.size());
        for (int i = 0; i < found.size(); i++) {
            Object[] o = found.get(i);
            r.rx[i] = (int) o[0]; r.rz[i] = (int) o[1]; r.bits[i] = (byte[]) o[2];
        }
        return r;
    }
}
