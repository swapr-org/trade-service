package app.swapr.trade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import app.swapr.trade.exception.ListingServiceUnavailableException;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.test.web.client.response.DefaultResponseCreator;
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
    listingClient = new ListingClientImpl(builder.build(), "internal-secret");
  }

  private void respond(String body) {
    server.expect(requestTo("http://listing-service/v1/listings/" + listingId))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer caller-token"))
        .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
  }

  private ResponseActions expectTrade() {
    return server.expect(requestTo("http://listing-service/internal/v1/items/trade"))
        .andExpect(method(HttpMethod.POST));
  }

  private static DefaultResponseCreator conflict(String body) {
    return withStatus(HttpStatus.CONFLICT).body(body).contentType(MediaType.APPLICATION_PROBLEM_JSON);
  }

  @Test
  void tradeSendsTheInternalTokenWithoutAuthorizationAndReturnsNothingOnNoContent() {
    UUID tradeId = UUID.randomUUID();
    UUID other = UUID.randomUUID();
    expectTrade()
        .andExpect(header("X-Internal-Token", "internal-secret"))
        .andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
        .andExpect(content().json(
            "{\"tradeId\":\"" + tradeId + "\",\"itemIds\":[\"" + listingId + "\",\"" + other + "\"]}",
            JsonCompareMode.STRICT))
        .andRespond(withNoContent());

    assertThat(listingClient.trade(tradeId, List.of(listingId, other))).isEmpty();
    server.verify();
  }

  @Test
  void tradeConflictReturnsTheItemIdsListingServiceNamed() {
    expectTrade().andRespond(conflict(
        "{\"title\":\"Conflict\",\"status\":409,\"detail\":\"x\",\"itemIds\":[\"" + listingId + "\"]}"));

    assertThat(listingClient.trade(UUID.randomUUID(), List.of(listingId))).containsExactly(listingId);
  }

  @Test
  void everyOtherTradeAnswerBecomesUnavailable() {
    List<ResponseCreator> answers = List.of(
        withServerError(),
        withResourceNotFound(),
        withStatus(HttpStatus.UNAUTHORIZED),
        withSuccess(),
        withStatus(HttpStatus.FOUND),
        conflict(""),
        conflict("not json"),
        conflict("{\"status\":409}"),
        conflict("{\"itemIds\":[]}"),
        conflict("{\"itemIds\":[null]}"),
        conflict("{\"itemIds\":[\"nope\"]}"),
        withStatus(HttpStatus.CONFLICT),
        request -> {
          throw new IOException("timed out");
        });

    for (ResponseCreator answer : answers) {
      server.reset();
      expectTrade().andRespond(answer);
      assertThatThrownBy(() -> listingClient.trade(UUID.randomUUID(), List.of(listingId)))
          .isInstanceOf(ListingServiceUnavailableException.class);
    }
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
