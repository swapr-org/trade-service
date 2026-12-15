package app.swapr.trade.dto;

import app.swapr.trade.model.Offer;
import app.swapr.trade.model.OfferItemSide;
import app.swapr.trade.model.OfferStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** An offer as its offerer and recipient see it. */
public record OfferResponse(UUID id, UUID offererId, UUID recipientId, UUID listingId, List<UUID> offeredItemIds,
    List<UUID> requestedItemIds, OfferStatus status, Instant createdAt, Instant updatedAt) {

  /** Builds the response for an offer. */
  public static OfferResponse from(Offer offer) {
    return new OfferResponse(offer.id(), offer.offererId(), offer.recipientId(), offer.listingId(),
        offer.itemIds(OfferItemSide.OFFERED), offer.itemIds(OfferItemSide.REQUESTED), offer.status(),
        offer.createdAt(), offer.updatedAt());
  }
}
