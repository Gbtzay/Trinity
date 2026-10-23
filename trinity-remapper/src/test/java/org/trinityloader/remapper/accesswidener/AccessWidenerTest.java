package org.trinityloader.remapper.accesswidener;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class AccessWidenerTest {

    @Test
    void testParsesV2EntriesAndComments() {
        String content = """
            # Trinity access widener
            accessWidener v2 intermediary

            accessible class net/minecraft/class_1
            extendable method net/minecraft/class_1 method_1 (I)V # inline comment
            mutable field net/minecraft/class_1 field_1 I
            transitive-accessible class net/minecraft/class_2
            """;

        AccessWidener widener = AccessWidener.parse(content);

        assertThat(widener.version()).isEqualTo(2);
        assertThat(widener.namespace()).isEqualTo("intermediary");
        assertThat(widener.entries()).hasSize(4);
        assertThat(widener.entriesFor("net/minecraft/class_1")).hasSize(3);
        assertThat(widener.entriesFor("net.minecraft.class_1")).hasSize(3);

        AccessWidenerEntry method = widener.entriesFor("net/minecraft/class_1").get(1);
        assertThat(method.targetType()).isEqualTo(AccessWidenerEntry.TargetType.METHOD);
        assertThat(method.operation()).isEqualTo(AccessWidenerEntry.Operation.EXTENDABLE);
        assertThat(method.name()).isEqualTo("method_1");
        assertThat(method.descriptor()).isEqualTo("(I)V");
    }

    @Test
    void testParsesFromFile(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("example.accesswidener");
        Files.writeString(file, "accessWidener v2 named\naccessible class com/example/Foo\n");

        AccessWidener widener = AccessWidener.parse(file);

        assertThat(widener.namespace()).isEqualTo("named");
        assertThat(widener.entries()).hasSize(1);
    }

    @Test
    void testClassEntryRejectsNameAndDescriptor() {
        assertThatThrownBy(() -> new AccessWidenerEntry(
            AccessWidenerEntry.Operation.ACCESSIBLE,
            AccessWidenerEntry.TargetType.CLASS,
            "demo/Target", "name", null))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void testFieldCannotBeExtendable() {
        assertThatThrownBy(() -> new AccessWidenerEntry(
            AccessWidenerEntry.Operation.EXTENDABLE,
            AccessWidenerEntry.TargetType.FIELD,
            "demo/Target", "value", "I"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void testMethodCannotBeMutable() {
        assertThatThrownBy(() -> new AccessWidenerEntry(
            AccessWidenerEntry.Operation.MUTABLE,
            AccessWidenerEntry.TargetType.METHOD,
            "demo/Target", "run", "()V"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void testMissingHeaderFails() {
        assertThatThrownBy(() -> AccessWidener.parse("accessible class demo/Target\n"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("header");
    }

    @Test
    void testUnsupportedVersionFails() {
        assertThatThrownBy(() -> AccessWidener.parse("accessWidener v3 named\n"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("version");
    }

    @Test
    void testTransitiveRequiresV2() {
        assertThatThrownBy(() -> AccessWidener.parse(
            "accessWidener v1 named\ntransitive-accessible class demo/Target\n"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("v2");
    }

    @Test
    void testMalformedMemberEntryFails() {
        assertThatThrownBy(() -> AccessWidener.parse(
            "accessWidener v2 named\naccessible method demo/Target run\n"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("descriptor");
    }

    @Test
    void testMergeDeduplicatesEntries() {
        AccessWidener first = AccessWidener.parse("""
            accessWidener v2 named
            accessible class demo/A
            accessible class demo/B
            """);
        AccessWidener second = AccessWidener.parse("""
            accessWidener v2 named
            accessible class demo/B
            mutable field demo/C value I
            """);

        AccessWidener merged = AccessWidener.merge(List.of(first, second));

        assertThat(merged.entries()).hasSize(3);
        assertThat(merged.entriesFor("demo/B")).hasSize(1);
        assertThat(merged.entriesFor("demo/C")).hasSize(1);
    }

    @Test
    void testMergeRejectsMixedNamespaces() {
        AccessWidener named = AccessWidener.parse("accessWidener v2 named\n");
        AccessWidener intermediary = AccessWidener.parse("accessWidener v2 intermediary\n");

        assertThatThrownBy(() -> AccessWidener.merge(List.of(named, intermediary)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("namespace");
    }
}
