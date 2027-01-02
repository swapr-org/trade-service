package app.swapr.trade.dto;

import java.util.UUID;

/** A system message for the conversation about a listing, as chat-service takes it. */
public record SystemMessageRequest(UUID listingId, UUID ownerId, UUID interestedUserId, UUID offerId, String body) {
}
