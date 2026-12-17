package dev.everstate.sdk;

public final class SdkException extends RuntimeException {
    public enum Category {
        REQUEST_FAILED, VERSION_CONFLICT, IDEMPOTENCY_CONFLICT, JOURNAL_INTEGRITY_FAILURE,
        VERIFICATION_LIMIT_EXCEEDED, SERVICE_UNAVAILABLE, UNKNOWN_OUTCOME, INVALID_RESPONSE, TRANSPORT_FAILURE
    }
    private final Category category;
    private final int statusCode;
    private final String code;
    private final String retryAfter;
    private final String reason;

    SdkException(Category category, int statusCode, String code, String retryAfter) {
        this(category, statusCode, code, retryAfter, null);
    }
    SdkException(Category category, int statusCode, String code, String retryAfter, String reason) {
        super("Everstate request failed: " + category.name(), null, false, true);
        this.category = category;
        this.statusCode = statusCode;
        this.code = code;
        this.retryAfter = retryAfter;
        this.reason = reason;
    }
    public Category category() { return category; }
    public int statusCode() { return statusCode; }
    public String code() { return code; }
    public String retryAfter() { return retryAfter; }
    /** Server-defined detail of some failures, for example TIME_BUDGET or CHECKPOINT_MISMATCH; null when absent. */
    public String reason() { return reason; }
}
