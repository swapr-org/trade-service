package app.swapr.trade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import app.swapr.trade.exception.ListingServiceUnavailableException;
import java.io.IOException;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ListingClientImplTest {

  private final UUID listingId = UUID.randomUUID();
  private final UUID ownerId = UUID.randomUUID();

  private MockRestServiceServer server;
  private ListingClient listingClient;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder().baseUrl("http://listing-service");
    server = MockRestServiceServer.bindTo(builder).build();
    listingClient = new ListingClientImpl(builder.build());
  }

  private void respond(String body) {
    server.expect(requestTo("http://listing-service/v1/listings/" + listingId))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer caller-token"))
        .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
  }

  @Test
  void ownerViewOfAnAvailableListingReturnsItsOwnerAndForwardsTheToken() {
    respond("{\"id\":\"" + listingId + "\",\"ownerId\":\"" + ownerId + "\",\"status\":\"AVAILABLE\",\"title\":\"x\"}");

    assertThat(listingClient.availableOwner("caller-token", listingId)).contains(ownerId);
    server.verify();
  }

  @Test
  void ownerViewOfWithdrawnListingIsNotAvailable() {
    respond("{\"ownerId\":\"" + ownerId + "\",\"status\":\"WITHDRAWN\"}");

    assertThat(listingClient.availableOwner("caller-token", listingId)).isEmpty();
  }

  @Test
  void publicViewWithoutStatusIsAvailable() {
    respond("{\"id\":\"" + listingId + "\",\"ownerId\":\"" + ownerId + "\",\"title\":\"x\"}");

    assertThat(listingClient.availableOwner("caller-token", listingId)).contains(ownerId);
  }

  @Test
  void notFoundMeansNotAvailable() {
    server.expect(requestTo("http://listing-service/v1/listings/" + listingId))
        .andRespond(withResourceNotFound());

    assertThat(listingClient.availableOwner("caller-token", listingId)).isEmpty();
  }

  @Test
  void serverErrorBecomesUnavailable() {
    server.expect(requestTo("http://listing-service/v1/listings/" + listingId))
        .andRespond(withServerError());

    assertThatThrownBy(() -> listingClient.availableOwner("caller-token", listingId))
        .isInstanceOf(ListingServiceUnavailableException.class);
  }

  @Test
  void connectionFailureEmptyBodyAndMissingOwnerBecomeUnavailable() {
    server.expect(requestTo("http://listing-service/v1/listings/" + listingId))
        .andRespond(request -> {
          throw new IOException("timed out");
        });
    assertThatThrownBy(() -> listingClient.availableOwner("caller-token", listingId))
        .isInstanceOf(ListingServiceUnavailableException.class);

    server.reset();
    server.expect(requestTo("http://listing-service/v1/listings/" + listingId)).andRespond(withNoContent());
    assertThatThrownBy(() -> listingClient.availableOwner("caller-token", listingId))
        .isInstanceOf(ListingServiceUnavailableException.class);

    server.reset();
    respond("{}");
    assertThatThrownBy(() -> listingClient.availableOwner("caller-token", listingId))
        .isInstanceOf(ListingServiceUnavailableException.class);
  }
}
