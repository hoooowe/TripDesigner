package com.tripdesigner.multimodal.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class MultimodalPropertiesTest {

    @Test
    void resolveStoragePath_rejectsTraversalOutsideStorageRoot() {
        MultimodalProperties properties = new MultimodalProperties();
        properties.setStorageDir("/tmp/tripdesigner-safe-root");

        assertThrows(IllegalArgumentException.class,
                () -> properties.resolveStoragePath("../../etc/passwd"));
    }

    @Test
    void resolveStoragePath_acceptsNormalGeneratedFilename() {
        MultimodalProperties properties = new MultimodalProperties();
        properties.setStorageDir("/tmp/tripdesigner-safe-root");

        Path resolved = properties.resolveStoragePath("abc123.jpg");

        assertEquals(Path.of("/tmp/tripdesigner-safe-root/abc123.jpg"), resolved);
    }
}
