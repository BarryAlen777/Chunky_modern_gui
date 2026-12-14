package cn.blockforge.generated.chunksmithchunksmithgu.net;

import cn.blockforge.generated.chunksmithchunksmithgu.ChunkSmithGuiMod;
import cn.blockforge.generated.chunksmithchunksmithgu.ChunkyCompletion.Progress;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** 独立可选通道：不改旧版面板的握手和热力图协议。 */
public final class TaskProgressNet {
    private static final String VERSION = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(ChunkSmithGuiMod.MOD_ID, "task_progress"), () -> VERSION,
            NetworkRegistry.acceptMissingOr(VERSION), NetworkRegistry.acceptMissingOr(VERSION));
    private static volatile Consumer<Progress> clientReceiver = progress -> {};

    private TaskProgressNet() {}

    public static void register() {
        CHANNEL.registerMessage(0, Progress.class, TaskProgressNet::encode, TaskProgressNet::decode,
                TaskProgressNet::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void receiveOnClient(Consumer<Progress> receiver) { clientReceiver = receiver; }

    public static void send(ServerPlayer player, Progress progress) {
        if (player.connection == null) return;
        var connection = player.connection.connection;
        // 单人世界使用进程内连接，两端肯定已经注册同一个通道。
        if (connection.isConnected() && (connection.isMemoryConnection() || CHANNEL.isRemotePresent(connection))) {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), progress);
        }
    }

    private static void encode(Progress p, FriendlyByteBuf b) {
        b.writeUtf(p.world());
        b.writeVarLong(p.chunks());
        b.writeDouble(p.percent());
        b.writeDouble(p.rate());
        b.writeVarLong(p.hours());
        b.writeVarLong(p.minutes());
        b.writeVarLong(p.seconds());
        b.writeVarLong(p.x());
        b.writeVarLong(p.z());
    }

    private static Progress decode(FriendlyByteBuf b) {
        return new Progress(b.readUtf(), b.readVarLong(), b.readDouble(), b.readDouble(),
                b.readVarLong(), b.readVarLong(), b.readVarLong(), b.readVarLong(), b.readVarLong());
    }

    private static void handle(Progress p, Supplier<NetworkEvent.Context> context) {
        var ctx = context.get();
        ctx.enqueueWork(() -> {
            if (ctx.getNetworkManager().isConnected()) clientReceiver.accept(p);
        });
        ctx.setPacketHandled(true);
    }
}
