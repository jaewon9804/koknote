package com.koknote;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("koknote")
public record KoknoteProperties(
        String aiUrl,
        Path storageDir,
        String publicUrl,
        String webUrl,
        Duration uploadTtl,
        int dailyRecordingLimit,
        List<String> allowedOrigins,
        boolean workerEnabled) {
}
