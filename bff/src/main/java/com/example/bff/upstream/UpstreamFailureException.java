package com.example.bff.upstream;

public class UpstreamFailureException extends RuntimeException {

    public enum Kind {
        UNAVAILABLE,
        TIMEOUT,
        UPSTREAM_ERROR,
        INVALID_RESPONSE
    }

    private final Kind kind;
    private final String upstream;

    private UpstreamFailureException(Kind kind, String upstream, String message) {
        super(message);
        this.kind = kind;
        this.upstream = upstream;
    }

    public static UpstreamFailureException unavailable(String upstream) {
        return new UpstreamFailureException(
                Kind.UNAVAILABLE,
                upstream,
                "Upstream service is unavailable: " + upstream
        );
    }

    public static UpstreamFailureException timeout(String upstream) {
        return new UpstreamFailureException(
                Kind.TIMEOUT,
                upstream,
                "Upstream service timed out: " + upstream
        );
    }

    public static UpstreamFailureException upstreamError(String upstream, int status) {
        return new UpstreamFailureException(
                Kind.UPSTREAM_ERROR,
                upstream,
                "Upstream service returned HTTP " + status + ": " + upstream
        );
    }

    public static UpstreamFailureException invalidResponse(String upstream) {
        return new UpstreamFailureException(
                Kind.INVALID_RESPONSE,
                upstream,
                "Upstream service returned an invalid response: " + upstream
        );
    }

    public Kind kind() {
        return kind;
    }

    public String upstream() {
        return upstream;
    }
}
