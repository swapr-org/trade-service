package app.swapr.trade.service;

import app.swapr.trade.exception.ListingServiceUnavailableException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Asks listing-service about listings and trades them. */
public interface ListingClient {

  /**
   * Returns the owner of the listing when it is available to the caller, or empty when it does not exist or is
   * not available, calling listing-service with the caller's token.
   */
  Optional<UUID> availableOwner(String bearerToken, UUID listingId) throws ListingServiceUnavailableException;

  /**
   * Marks all the items traded under the trade ID, or none of them. Returns the IDs of the items that are not
   * available, empty when the trade happened.
   */
  List<UUID> trade(UUID tradeId, List<UUID> itemIds) throws ListingServiceUnavailableException;
}
