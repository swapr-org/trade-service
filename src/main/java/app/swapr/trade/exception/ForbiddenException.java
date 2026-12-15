package app.swapr.trade.exception;

/** Thrown when the caller may not do what was asked, carrying the detail to report. */
public class ForbiddenException extends RuntimeException {

  /** Creates the exception with the detail shown to the caller. */
  public ForbiddenException(String detail) {
    super(detail);
  }
}
