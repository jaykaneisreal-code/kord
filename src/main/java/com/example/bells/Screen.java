package com.example.bells;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

// Tells the client to draw an overlay: 1 = FEAST, 2 = don't move, 3 = alarm, 0 = clear
public record Screen(int kind, int ticks) implements CustomPayload {
    public static final CustomPayload.Id<Screen> ID = new CustomPayload.Id<>(Identifier.of("whenthebells", "screen"));
    public static final PacketCodec<RegistryByteBuf, Screen> CODEC =
            PacketCodec.tuple(PacketCodecs.VAR_INT, Screen::kind, PacketCodecs.VAR_INT, Screen::ticks, Screen::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() { return ID; }
}
