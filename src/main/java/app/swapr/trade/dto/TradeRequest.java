package app.swapr.trade.dto;

import java.util.List;
import java.util.UUID;

/** Asks listing-service to mark the items traded under one trade ID. */
public record TradeRequest(UUID tradeId, List<UUID> itemIds) {
}
