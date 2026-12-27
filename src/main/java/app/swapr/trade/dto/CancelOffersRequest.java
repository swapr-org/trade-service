package app.swapr.trade.dto;

import java.util.List;
import java.util.UUID;

/** The body of a request to cancel the pending offers holding any of the items. */
public record CancelOffersRequest(List<UUID> itemIds) {
}
