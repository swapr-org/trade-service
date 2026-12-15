package app.swapr.trade.service;

import app.swapr.trade.exception.ListingServiceUnavailableException;
import java.util.Optional;
import java.util.UUID;

/** Asks listing-service about listings. */
public interface ListingClient {

  /**
   * Returns the owner of the listing when it is available to the caller, or empty when it does not exist or is
   * not available, calling listing-service with the caller's token.
   */
  Optional<UUID> availableOwner(String bearerToken, UUID listingId) throws ListingServiceUnavailableException;
}
