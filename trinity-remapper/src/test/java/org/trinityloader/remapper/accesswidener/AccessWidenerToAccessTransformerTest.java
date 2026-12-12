package org.trinityloader.remapper.accesswidener;

import org.junit.jupiter.api.Test;
import org.trinityloader.remapper.mixin.TinyMappingIndex;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AccessWidenerToAccessTransformerTest {

    @Test
    void remapsIntermediaryEntriesAndMergesModifiers() {
        TinyMappingIndex mappings = TinyMappingIndex.parse("""
            tiny\t2\t0\tintermediary\tnamed
            c\tnet/minecraft/class_1856\tnet/minecraft/world/item/crafting/Ingredient
            \tf\t[Lnet/minecraft/class_1799;\tfield_9018\titemStacks
            c\tnet/minecraft/class_1799\tnet/minecraft/world/item/ItemStack
            c\tnet/minecraft/class_7655\tnet/minecraft/core/RegistryAccess
            \tf\tLjava/util/List;\tfield_48709\tregistries
            \tm\t(Lnet/minecraft/class_1799;)V\tmethod_1234\tapplyStack
            """);

        AccessWidener widener = AccessWidener.parse("""
            accessWidener\tv2\tintermediary
            extendable\tclass\tnet/minecraft/class_1856
            accessible\tmethod\tnet/minecraft/class_1856\t<init>\t(Ljava/util/stream/Stream;)V
            accessible\tfield\tnet/minecraft/class_1856\tfield_9018\t[Lnet/minecraft/class_1799;
            accessible\tfield\tnet/minecraft/class_7655\tfield_48709\tLjava/util/List;
            mutable\tfield\tnet/minecraft/class_7655\tfield_48709\tLjava/util/List;
            transitive-extendable\tmethod\tnet/minecraft/class_7655\tmethod_1234\t(Lnet/minecraft/class_1799;)V
            """);

        List<String> lines = AccessWidenerToAccessTransformer.convert(widener, mappings);

        assertEquals(List.of(
            "public-f net.minecraft.world.item.crafting.Ingredient",
            "public net.minecraft.world.item.crafting.Ingredient <init>(Ljava/util/stream/Stream;)V",
            "public net.minecraft.world.item.crafting.Ingredient itemStacks",
            "public-f net.minecraft.core.RegistryAccess registries",
            "public-f net.minecraft.core.RegistryAccess applyStack(Lnet/minecraft/world/item/ItemStack;)V"
        ), lines);
    }

    @Test
    void supportsNamedNamespaceAndTransitiveMutable() {
        AccessWidener widener = AccessWidener.parse("""
            accessWidener v2 named
            transitive-mutable field net/minecraft/world/item/Item maxStackSize I
            """);

        List<String> lines = AccessWidenerToAccessTransformer.convert(widener, TinyMappingIndex.empty());

        assertEquals(List.of("public-f net.minecraft.world.item.Item maxStackSize"), lines);
    }

    @Test
    void skipsNeoForgeCoremodProtectedPrivateFields() {
        AccessWidener widener = AccessWidener.parse("""
            accessWidener v2 named
            accessible field net/minecraft/world/level/biome/Biome climateSettings Lnet/minecraft/world/level/biome/Biome$ClimateSettings;
            accessible field net/minecraft/world/level/biome/Biome specialEffects Lnet/minecraft/world/level/biome/BiomeSpecialEffects;
            accessible field net/minecraft/world/level/levelgen/structure/Structure settings Lnet/minecraft/world/level/levelgen/structure/Structure$StructureSettings;
            accessible field net/minecraft/world/level/block/FlowerPotBlock potted Lnet/minecraft/world/level/block/Block;
            extendable class net/minecraft/world/item/crafting/Ingredient
            """);

        List<String> lines = AccessWidenerToAccessTransformer.convert(widener, TinyMappingIndex.empty());

        assertEquals(List.of("public-f net.minecraft.world.item.crafting.Ingredient"), lines);
    }
}
