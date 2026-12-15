package app.swapr.trade.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.UUID;

/** The part of listing-service's listing response that trade-service reads; the public view has no status. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ListingSummary(UUID ownerId, String status) {
}
