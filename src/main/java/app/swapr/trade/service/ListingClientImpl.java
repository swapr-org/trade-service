package app.swapr.trade.service;

import app.swapr.trade.dto.ListingSummary;
import app.swapr.trade.dto.TradeRefusal;
import app.swapr.trade.dto.TradeRequest;
import app.swapr.trade.exception.ListingServiceUnavailableException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class ListingClientImpl implements ListingClient {

  private static final String UNAVAILABLE = "Item check is unavailable.";
  private static final String AVAILABLE = "AVAILABLE";
  private static final String TRADE_UNAVAILABLE = "Trading the items is unavailable.";
  private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

  private final RestClient restClient;
  private final String internalToken;

  ListingClientImpl(RestClient listingServiceClient, @Value("${swapr.internal-token}") String internalToken) {
    this.restClient = listingServiceClient;
    this.internalToken = internalToken;
  }

  @Override
  public Optional<UUID> availableOwner(String bearerToken, UUID listingId)
      throws ListingServiceUnavailableException {
    try {
      ListingSummary listing = restClient.get()
          .uri("/v1/listings/{id}", listingId)
          .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
          .retrieve()
          .body(ListingSummary.class);
      if (listing == null || listing.ownerId() == null) {
        throw new ListingServiceUnavailableException(UNAVAILABLE);
      }
      boolean available = listing.status() == null || AVAILABLE.equals(listing.status());
      return available ? Optional.of(listing.ownerId()) : Optional.empty();
    } catch (HttpClientErrorException.NotFound e) {
      return Optional.empty();
    } catch (RestClientException | IllegalArgumentException e) {
      throw new ListingServiceUnavailableException(UNAVAILABLE);
    }
  }

  @Override
  public List<UUID> trade(UUID tradeId, List<UUID> itemIds) throws ListingServiceUnavailableException {
    try {
      HttpStatusCode status = restClient.post()
          .uri("/internal/v1/items/trade")
          .header(INTERNAL_TOKEN_HEADER, internalToken)
          .body(new TradeRequest(tradeId, itemIds))
          .retrieve()
          .toBodilessEntity()
          .getStatusCode();
      if (status.isSameCodeAs(HttpStatus.NO_CONTENT)) {
        return List.of();
      }
      throw new ListingServiceUnavailableException(TRADE_UNAVAILABLE);
    } catch (HttpClientErrorException.Conflict e) {
      return refusedItemIds(e);
    } catch (RestClientException e) {
      throw new ListingServiceUnavailableException(TRADE_UNAVAILABLE);
    }
  }

  private static List<UUID> refusedItemIds(HttpClientErrorException.Conflict conflict)
      throws ListingServiceUnavailableException {
    try {
      TradeRefusal refusal = conflict.getResponseBodyAs(TradeRefusal.class);
      if (refusal != null && refusal.itemIds() != null && !refusal.itemIds().isEmpty()
          && refusal.itemIds().stream().allMatch(Objects::nonNull)) {
        return refusal.itemIds();
      }
      throw new ListingServiceUnavailableException(TRADE_UNAVAILABLE);
    } catch (RestClientException | HttpMessageConversionException e) {
      throw new ListingServiceUnavailableException(TRADE_UNAVAILABLE);
    }
  }
}
