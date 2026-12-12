package org.trinityloader.remapper.mixin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

public class TinyMappingIndexTest {
    private static final String TINY = """
        tiny\t2\t0\tintermediary\tnamed
        c\tnet/minecraft/class_1799\tnet/minecraft/world/item/ItemStack
        \tm\t()I\tmethod_7947\tgetCount
        \tf\tI\tfield_7799\tcount
        c\tnet/minecraft/class_1269\tnet/minecraft/world/item/InteractionResult
        """;

    @Test
    void testParsesClassesMembersAndCounts() throws IOException {
        TinyMappingIndex index = TinyMappingIndex.parse(TINY);

        assertThat(index.classCount()).isEqualTo(2);
        assertThat(index.methodCount()).isEqualTo(1);
        assertThat(index.fieldCount()).isEqualTo(1);
        assertThat(index.remapClass("net/minecraft/class_1799"))
            .isEqualTo("net/minecraft/world/item/ItemStack");
        assertThat(index.remapMethodName("method_7947")).isEqualTo("getCount");
        assertThat(index.remapFieldName("field_7799")).isEqualTo("count");
    }

    @Test
    void testUnknownIdentifiersReturnNull() {
        TinyMappingIndex index = TinyMappingIndex.parse(TINY);

        assertThat(index.remapClass("com/example/Custom")).isNull();
        assertThat(index.remapMethodName("method_999999")).isNull();
        assertThat(index.remapFieldName("field_999999")).isNull();
    }

    @Test
    void testRemapStringRewritesCompositeValues() {
        TinyMappingIndex index = TinyMappingIndex.parse(TINY);

        assertThat(index.remapString("Lnet/minecraft/class_1799;method_7947()I"))
            .isEqualTo("Lnet/minecraft/world/item/ItemStack;getCount()I");
        assertThat(index.remapString("net/minecraft/class_1269"))
            .isEqualTo("net/minecraft/world/item/InteractionResult");
        assertThat(index.remapString("net.minecraft.class_1799"))
            .isEqualTo("net.minecraft.world.item.ItemStack");
    }

    @Test
    void testRemapStringLeavesUnknownAndNonIntermediaryUntouched() {
        TinyMappingIndex index = TinyMappingIndex.parse(TINY);

        assertThat(index.remapString("com/example/mod/mixin/ExampleMixin"))
            .isEqualTo("com/example/mod/mixin/ExampleMixin");
        assertThat(index.remapString("method_999999 remains"))
            .isEqualTo("method_999999 remains");
        assertThat(index.remapString("")).isEmpty();
        assertThat(index.remapString(null)).isNull();
    }

    @Test
    void remapsCompleteBinaryNamesInOwnersArraysAndAdjacentDescriptorTypes() {
        TinyMappingIndex index = TinyMappingIndex.parse(TINY + """
            c\tnet/minecraft/class_1799$class_1\tnet/minecraft/world/item/ItemStack$Data
            c\tnet/minecraft/class_1799$class_1$2\tnet/minecraft/world/item/ItemStack$Data$2
            """);

        assertThat(index.remapString("Lnet/minecraft/class_1799$class_1;method_7947(I[Lnet/minecraft/class_1799$class_1$2;Lnet/minecraft/class_1269;)V"))
            .isEqualTo("Lnet/minecraft/world/item/ItemStack$Data;getCount(I[Lnet/minecraft/world/item/ItemStack$Data$2;Lnet/minecraft/world/item/InteractionResult;)V");
        assertThat(index.remapString("net.minecraft.class_1799$class_1"))
            .isEqualTo("net.minecraft.world.item.ItemStack$Data");
        assertThat(index.remapString("field_7799:[Lnet/minecraft/class_1799$class_1;"))
            .isEqualTo("count:[Lnet/minecraft/world/item/ItemStack$Data;");
        assertThat(index.remapString("(ILnet/minecraft/class_1799;)Lnet/minecraft/class_1799$class_1;"))
            .isEqualTo("(ILnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack$Data;");
        for (String unknown : new String[] {"net/minecraft/class_1799$Unknown", "Lother/mod/class_1799;",
            "helper_method_7947", "field_7799Extra", "message about method_7947", "method_7947()I is optional",
            "(unused) Lnet/minecraft/class_1799;"}) {
            assertThat(index.remapString(unknown)).isEqualTo(unknown);
        }
    }

    @Test
    void resolvesQualifiedMembersAgainstTheirOwnerAndDescriptor() {
        TinyMappingIndex index = TinyMappingIndex.parse(TINY + """
            c\tnet/minecraft/class_22\ttest/Other
            \tm\t(I)V\tmethod_7947\tsetCount
            """);

        assertThat(index.remapString("net/minecraft/class_22.method_7947(I)V")).isEqualTo("test/Other.setCount(I)V");
        assertThat(index.remapString("Lnet/minecraft/class_1799;method_7947()I"))
            .isEqualTo("Lnet/minecraft/world/item/ItemStack;getCount()I");
        assertThat(index.remapString("Lmod/Foreign;method_7947(Lnet/minecraft/class_1799;)V"))
            .isEqualTo("Lmod/Foreign;method_7947(Lnet/minecraft/world/item/ItemStack;)V");
    }

    @Test
    void testLoadsFromFile(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("mappings.tiny");
        Files.writeString(file, TINY);

        TinyMappingIndex index = TinyMappingIndex.load(file);

        assertThat(index.classCount()).isEqualTo(2);
    }
}
