package dev.truewater;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record Hello() implements CustomPayload {
    public static final CustomPayload.Id<Hello> ID = new CustomPayload.Id<>(Identifier.of(TrueWater.ID, "hello"));
    public static final PacketCodec<RegistryByteBuf, Hello> CODEC = PacketCodec.unit(new Hello());

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() {
        return ID;
    }
}
