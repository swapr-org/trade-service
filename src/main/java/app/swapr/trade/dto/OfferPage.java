package app.swapr.trade.dto;

import java.util.List;

/** One page of a user's offers; {@code nextCursor} is null on the last page. */
public record OfferPage(List<OfferResponse> items, String nextCursor) {
}
