package app.swapr.trade.dto;

import java.util.List;
import java.util.UUID;

/** The items listing-service names when it refuses a trade. */
public record TradeRefusal(List<UUID> itemIds) {
}
