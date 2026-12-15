package app.swapr.trade.exception;

/** One invalid request field, named by its JSON property. */
public record FieldError(String field, String message) {
}
