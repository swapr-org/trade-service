package app.swapr.trade.service;

import app.swapr.trade.dto.CancelOffersRequest;
import app.swapr.trade.dto.OfferPage;
import app.swapr.trade.dto.OfferRequest;
import app.swapr.trade.dto.OfferResponse;
import app.swapr.trade.exception.ConflictException;
import app.swapr.trade.exception.ForbiddenException;
import app.swapr.trade.exception.ListingServiceUnavailableException;
import app.swapr.trade.exception.NotFoundException;
import app.swapr.trade.exception.ValidationException;
import java.util.UUID;

/** Makes, shows and settles offers. */
public interface OfferService {

  /** Checks every item with listing-service and stores a pending offer. */
  OfferResponse create(UUID callerId, String bearerToken, OfferRequest request)
      throws ValidationException, ConflictException, ListingServiceUnavailableException;

  /** Returns an offer to its offerer or recipient. */
  OfferResponse get(UUID callerId, UUID offerId) throws NotFoundException;

  /** Returns a page of the offers the caller made, newest first. */
  OfferPage sent(UUID callerId, String cursor, String limit) throws ValidationException;

  /** Returns a page of the offers the caller received, newest first. */
  OfferPage received(UUID callerId, String cursor, String limit) throws ValidationException;

  /** Withdraws a pending offer on behalf of its offerer. */
  OfferResponse withdraw(UUID callerId, UUID offerId) throws NotFoundException, ForbiddenException, ConflictException;

  /**
   * Accepts a pending offer on behalf of its recipient, trading every item and cancelling the other pending offers
   * that hold any of them.
   */
  OfferResponse accept(UUID callerId, UUID offerId)
      throws NotFoundException, ForbiddenException, ConflictException, ListingServiceUnavailableException;

  /** Declines a pending offer on behalf of its recipient. */
  OfferResponse decline(UUID callerId, UUID offerId) throws NotFoundException, ForbiddenException, ConflictException;

  /** Cancels every pending offer that holds any of the items, on either side. */
  void cancelForItems(CancelOffersRequest request) throws ValidationException;

  /**
   * Deletes every offer where the user is the offerer or the recipient. Works only under the {@code qa} profile, and
   * throws {@link NotFoundException} otherwise.
   */
  void deleteAllForUser(UUID userId) throws NotFoundException;
}
