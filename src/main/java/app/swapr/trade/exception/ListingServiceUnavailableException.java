package app.swapr.trade.exception;

/** Thrown when listing-service cannot be reached or answers with an error, carrying the detail to report. */
public class ListingServiceUnavailableException extends RuntimeException {

  /** Creates the exception with the detail shown to the caller. */
  public ListingServiceUnavailableException(String detail) {
    super(detail);
  }
}
