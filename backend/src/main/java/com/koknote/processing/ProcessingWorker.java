package com.koknote.processing;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "koknote.worker-enabled", havingValue = "true")
class ProcessingWorker {

    private final ProcessingService processing;
    private volatile boolean ready;

    ProcessingWorker(ProcessingService processing) {
        this.processing = processing;
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        processing.failInterrupted();
        ready = true;
    }

    @Scheduled(fixedDelay = 2000)
    void work() {
        while (ready && processing.runNext()) {
            // 대기 중인 파일이 없을 때까지 이어서 처리한다.
        }
    }
}
