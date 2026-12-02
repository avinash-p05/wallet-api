package com.wallet.common;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;

/**
 * A business-rule failure that maps directly to an HTTP error response.
 * Every instance is raised before any write happens, so throwing one never
 * leaves partial changes behind.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public static ApiException notFound(String what) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", what + " not found");
    }

    public static ApiException badRequest(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static ApiException insufficientFunds() {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "INSUFFICIENT_FUNDS",
                "Source account balance is too low for this transfer");
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    /** RFC 9457 problem body. Kept as a plain map so it can be stored and replayed verbatim. */
    public Map<String, Object> toProblemBody() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", status.getReasonPhrase());
        body.put("status", status.value());
        body.put("detail", getMessage());
        body.put("code", code);
        return body;
    }
}
