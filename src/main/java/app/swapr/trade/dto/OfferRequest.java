package app.swapr.trade.dto;

import java.util.List;
import java.util.UUID;

/** The body of a request to make an offer. */
public record OfferRequest(UUID listingId, List<UUID> offeredItemIds, List<UUID> additionalItemIds) {
}
