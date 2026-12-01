package com.koknote.upload;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** 확장자만 믿지 않고 파일 앞부분으로 형식을 확인한다. */
final class FileSignature {

    private static final int HEAD = 4096;

    private FileSignature() {
    }

    static boolean matches(Path file, String extension) throws IOException {
        byte[] head;
        try (InputStream input = Files.newInputStream(file)) {
            head = input.readNBytes(HEAD);
        }
        return switch (extension) {
            case "pdf" -> has(head, 0, "%PDF");
            case "m4a" -> has(head, 4, "ftyp");
            case "mp3" -> has(head, 0, "ID3") || isFrame(head);
            case "wav" -> has(head, 0, "RIFF") && has(head, 8, "WAVE");
            case "aac" -> isFrame(head) || has(head, 0, "ID3");
            case "flac" -> has(head, 0, "fLaC");
            case "ogg" -> has(head, 0, "OggS");
            default -> isText(head);
        };
    }

    private static boolean has(byte[] head, int offset, String magic) {
        byte[] expected = magic.getBytes(StandardCharsets.US_ASCII);
        if (head.length < offset + expected.length) {
            return false;
        }
        for (int i = 0; i < expected.length; i++) {
            if (head[offset + i] != expected[i]) {
                return false;
            }
        }
        return true;
    }

    /** MPEG·AAC 프레임은 11비트 동기 신호로 시작한다. */
    private static boolean isFrame(byte[] head) {
        return head.length > 1 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0;
    }

    private static boolean isText(byte[] head) {
        for (byte b : head) {
            if (b == 0) {
                return false;
            }
        }
        return true;
    }
}
