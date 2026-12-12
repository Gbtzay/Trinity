package org.trinityloader.runtime.neoforge.shim;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins Trinity's Fabric API shim bytecode to the exact shapes of real
 * fabric-api 0.116.17 (1.21.1) classes, verified by javap disassembly of the
 * real jars and of remapped AppleSkin call sites. A mismatch here is what
 * produced the "must be Methodref constant" crash: real mods compile call
 * sites against the real shapes ({@code invokeinterface} on
 * {@code PayloadTypeRegistry.register}, {@code invokevirtual} on
 * {@code Event.invoker}, two-argument boolean-returning
 * {@code registerGlobalReceiver}).
 */
class ShimBytecodeFidelityTest {

    private static final String PAYLOAD_TYPE =
        "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload$Type;";
    private static final String STREAM_CODEC = "Lnet/minecraft/network/codec/StreamCodec;";
    private static final String TYPE_AND_CODEC =
        "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload$TypeAndCodec;";
    private static final String CUSTOM_PAYLOAD =
        "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;";

    private static ClassFileParser.MethodInfo findMethod(
        ClassFileParser parsed, String name, String descriptor) {
        return parsed.methods.stream()
            .filter(m -> m.name().equals(name) && m.descriptor().equals(descriptor))
            .findFirst()
            .orElseThrow(() -> new AssertionError(
                "missing method " + name + descriptor + " in " + parsed.methods));
    }

    @Test
    void payloadTypeRegistryIsInterfaceWithRealRegisterDescriptor() throws IOException {
        ClassFileParser parsed = ClassFileParser.parse(
            net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.class);
        assertThat((parsed.accessFlags & 0x0200) != 0)
            .as("real PayloadTypeRegistry is an interface").isTrue();

        ClassFileParser.MethodInfo register = findMethod(parsed, "register",
            "(" + PAYLOAD_TYPE + STREAM_CODEC + ")" + TYPE_AND_CODEC);
        assertThat(register.isStatic()).isFalse();
        assertThat(register.isAbstract()).isTrue();

        for (String factory : new String[] {"playC2S", "playS2C", "configurationC2S", "configurationS2C"}) {
            ClassFileParser.MethodInfo m = parsed.methods.stream()
                .filter(x -> x.name().equals(factory))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing static " + factory));
            assertThat(m.isStatic()).isTrue();
            assertThat(m.descriptor())
                .isEqualTo("()Lnet/fabricmc/fabric/api/networking/v1/PayloadTypeRegistry;");
        }
    }

    @Test
    void eventIsAbstractClassWithFinalInvoker() throws IOException {
        ClassFileParser parsed = ClassFileParser.parse(net.fabricmc.fabric.api.event.Event.class);
        assertThat((parsed.accessFlags & 0x0200) == 0)
            .as("real Event is an abstract class, not an interface").isTrue();
        assertThat((parsed.accessFlags & 0x0400) != 0).as("Event is abstract").isTrue();

        assertThat(findMethod(parsed, "invoker", "()Ljava/lang/Object;").isFinal())
            .as("invoker() must be final (mods call it with invokevirtual)").isTrue();
        assertThat(findMethod(parsed, "register", "(Ljava/lang/Object;)V").isAbstract()).isTrue();
        assertThat(findMethod(parsed, "register",
            "(Lnet/minecraft/resources/ResourceLocation;Ljava/lang/Object;)V")).isNotNull();

        ClassFileParser factory = ClassFileParser.parse(
            net.fabricmc.fabric.api.event.EventFactory.class);
        assertThat(findMethod(factory, "createArrayBacked",
            "(Ljava/lang/Class;Ljava/util/function/Function;)Lnet/fabricmc/fabric/api/event/Event;"))
            .isNotNull();
    }

    @Test
    void serverPlayNetworkingMatchesRealShape() throws IOException {
        ClassFileParser parsed = ClassFileParser.parse(
            net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.class);
        assertThat(findMethod(parsed, "registerGlobalReceiver",
            "(" + PAYLOAD_TYPE + "Lnet/fabricmc/fabric/api/networking/v1/ServerPlayNetworking$PlayPayloadHandler;)Z"))
            .as("real registerGlobalReceiver(Type, Handler) returns boolean").isNotNull();
        assertThat(findMethod(parsed, "send",
            "(Lnet/minecraft/server/level/ServerPlayer;" + CUSTOM_PAYLOAD + ")V")).isNotNull();
    }

    @Test
    void serverContextIsInterfaceWithRealAccessors() throws IOException {
        ClassFileParser parsed = ClassFileParser.parse(
            net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.Context.class);
        assertThat((parsed.accessFlags & 0x0200) != 0).isTrue();
        assertThat(findMethod(parsed, "player", "()Lnet/minecraft/server/level/ServerPlayer;")).isNotNull();
        assertThat(findMethod(parsed, "responseSender",
            "()Lnet/fabricmc/fabric/api/networking/v1/PacketSender;")).isNotNull();
        assertThat(findMethod(parsed, "server", "()Lnet/minecraft/server/MinecraftServer;")).isNotNull();
    }

    @Test
    void clientPlayNetworkingLivesInClientPackageWithRealShape() throws IOException {
        Class<?> cpn = net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.class;
        assertThat(cpn.getName()).isEqualTo(
            "net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking");
        ClassFileParser parsed = ClassFileParser.parse(cpn);
        assertThat(findMethod(parsed, "registerGlobalReceiver",
            "(" + PAYLOAD_TYPE + "Lnet/fabricmc/fabric/api/client/networking/v1/ClientPlayNetworking$PlayPayloadHandler;)Z"))
            .isNotNull();
        assertThat(findMethod(parsed, "send", "(" + CUSTOM_PAYLOAD + ")V")).isNotNull();

        ClassFileParser handler = ClassFileParser.parse(
            net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.PlayPayloadHandler.class);
        assertThat(findMethod(handler, "receive", "(" + CUSTOM_PAYLOAD
            + "Lnet/fabricmc/fabric/api/client/networking/v1/ClientPlayNetworking$Context;)V").isAbstract()).isTrue();
    }

    @Test
    void clientContextIsInterfaceWithRealAccessors() throws IOException {
        ClassFileParser parsed = ClassFileParser.parse(
            net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.Context.class);
        assertThat((parsed.accessFlags & 0x0200) != 0).isTrue();
        assertThat(findMethod(parsed, "client", "()Lnet/minecraft/client/Minecraft;")).isNotNull();
        assertThat(findMethod(parsed, "responseSender",
            "()Lnet/fabricmc/fabric/api/networking/v1/PacketSender;")).isNotNull();
    }
}
