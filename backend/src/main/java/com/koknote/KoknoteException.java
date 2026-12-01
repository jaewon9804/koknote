package com.koknote;

import org.springframework.http.HttpStatus;

/** 사용자(와 MCP 로 연결한 AI)에게 그대로 보여 주는 오류. 메시지를 읽고 다시 시도할 수 있게 쓴다. */
public class KoknoteException extends RuntimeException {

    private final HttpStatus status;

    public KoknoteException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public static KoknoteException badRequest(String message) {
        return new KoknoteException(HttpStatus.BAD_REQUEST, message);
    }

    public static KoknoteException notFound(String message) {
        return new KoknoteException(HttpStatus.NOT_FOUND, message);
    }

    public HttpStatus status() {
        return status;
    }
}
