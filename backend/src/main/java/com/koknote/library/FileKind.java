package com.koknote.library;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

public enum FileKind {
    RECORDING(300L * 1024 * 1024, Set.of("m4a", "mp3", "wav", "aac", "flac", "ogg")),
    MATERIAL(50L * 1024 * 1024, Set.of("pdf", "ipynb", "py", "txt", "md"));

    private final long maxBytes;
    private final Set<String> extensions;

    FileKind(long maxBytes, Set<String> extensions) {
        this.maxBytes = maxBytes;
        this.extensions = extensions;
    }

    public long maxBytes() {
        return maxBytes;
    }

    public static FileKind of(String extension) {
        return Arrays.stream(values())
                .filter(kind -> kind.extensions.contains(extension))
                .findFirst()
                .orElse(null);
    }

    public static String supported() {
        return Arrays.stream(values())
                .flatMap(kind -> kind.extensions.stream())
                .sorted()
                .collect(Collectors.joining(", "));
    }
}
