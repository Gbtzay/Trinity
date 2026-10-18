package org.trinityloader.remapper;

import org.junit.jupiter.api.Test;
import org.trinityloader.remapper.engine.BuiltinMappingResolver;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

public class BuiltinMappingResolverTest {
    @Test
    void testResolveBuiltinMapping() throws Exception {
        Path mappingFile = BuiltinMappingResolver.getOrExtractMapping("1.21.1");
        assertThat(mappingFile).isNotNull();
        assertThat(Files.exists(mappingFile)).isTrue();
        assertThat(Files.size(mappingFile)).isGreaterThan(0);

        String header = Files.readString(mappingFile);
        assertThat(header).contains("tiny\t2\t0\tintermediary\tnamed");
    }
}
