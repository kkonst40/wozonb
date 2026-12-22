package com.example.bff.upstream;

public class UpstreamHttpException extends RuntimeException {

    private final int status;
    private final String code;
    private final String upstream;

    public UpstreamHttpException(int status, String code, String message, String upstream) {
        super(message);
        this.status = status;
        this.code = code;
        this.upstream = upstream;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    public String upstream() {
        return upstream;
    }
}
