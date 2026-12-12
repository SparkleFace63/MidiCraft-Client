package com.midicraft.client.mixin;

import com.midicraft.client.MidiCraftClientClient;
import com.midicraft.client.network.ModChannel;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Field;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mixin(ClientCommonPacketListenerImpl.class)
public class ClientPacketMixin {
    private static final Logger LOG = LoggerFactory.getLogger("MidiCraft");


    private static final String OUR_CHANNEL  = "midicraft:main";
    private static final String HANDLER_NAME = "midicraft_interceptor";
    private static boolean installed = false;

    @Inject(at = @At("RETURN"), method = "<init>")
    private void onInit(CallbackInfo ci) {
        if (installed) return;
        try {
            Connection conn = findField((ClientCommonPacketListenerImpl)(Object)this, Connection.class);
            if (conn == null) return;
            Channel channel = findField(conn, Channel.class);
            if (channel == null) return;

            if (channel.pipeline().get(HANDLER_NAME) != null)
                channel.pipeline().remove(HANDLER_NAME);

            ChannelInboundHandlerAdapter interceptor = new ChannelInboundHandlerAdapter() {
                @Override
                public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
                    if (msg instanceof ClientboundCustomPayloadPacket pkt) {
                        CustomPacketPayload pl = pkt.payload();
                        if (pl != null && pl.type() != null && pl.type().id() != null) {
                            String ch = pl.type().id().toString();
                            if (OUR_CHANNEL.equals(ch)) {
                                byte[] data = ModChannel.extractBytes(pl);
                                if (data != null && data.length > 0) {
                                    final byte[] d = data;
                                    Minecraft.getInstance().execute(() -> {
                                        if (MidiCraftClientClient.channel != null)
                                            MidiCraftClientClient.channel.handleIncoming(d);
                                    });
                                    return; // don't pass to vanilla handler
                                }
                            }
                        }
                    }
                    super.channelRead(ctx, msg);
                }
            };

            String insertBefore = null;
            for (String name : channel.pipeline().names()) {
                if (name.equals("hackfix") || name.equals("packet_handler")) {
                    insertBefore = name; break;
                }
            }
            if (insertBefore != null)
                channel.pipeline().addBefore(insertBefore, HANDLER_NAME, interceptor);
            else
                channel.pipeline().addFirst(HANDLER_NAME, interceptor);

            installed = true;
        } catch (Exception e) {
            // Only log actual setup failures, not routine operation
            LOG.warn(String.valueOf("[MidiCraft] Interceptor setup failed: " + e.getMessage()));
        }
    }

    @Inject(at = @At("HEAD"), method = "onDisconnect")
    private void onDisconnect(CallbackInfo ci) { installed = false; }

    // handleCustomPayload mixin removed — was logging every custom packet

    @SuppressWarnings("unchecked")
    private static <T> T findField(Object obj, Class<T> type) {
        Class<?> cls = obj.getClass();
        while (cls != null && cls != Object.class) {
            for (Field f : cls.getDeclaredFields()) {
                if (type.isAssignableFrom(f.getType())) {
                    try { f.setAccessible(true); return (T) f.get(obj); }
                    catch (Exception ignored) {}
                }
            }
            cls = cls.getSuperclass();
        }
        return null;
    }
}
