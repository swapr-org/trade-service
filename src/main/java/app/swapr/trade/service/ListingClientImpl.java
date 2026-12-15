package app.swapr.trade.service;

import app.swapr.trade.dto.ListingSummary;
import app.swapr.trade.exception.ListingServiceUnavailableException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class ListingClientImpl implements ListingClient {

  private static final String UNAVAILABLE = "Item check is unavailable.";
  private static final String AVAILABLE = "AVAILABLE";

  private final RestClient restClient;

  ListingClientImpl(RestClient restClient) {
    this.restClient = restClient;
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
      if (listing == null) {
        return Optional.empty();
      }
      if (listing.ownerId() == null) {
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
}
