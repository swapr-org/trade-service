package app.swapr.trade.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import app.swapr.trade.dto.SystemMessageRequest;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

class ChatClientImplTest {

  private final SystemMessageRequest message = new SystemMessageRequest(UUID.randomUUID(), UUID.randomUUID(),
      UUID.randomUUID(), UUID.randomUUID(), "Offer made.");

  private MockRestServiceServer server;
  private ChatClient chatClient;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder().baseUrl("http://chat-service");
    server = MockRestServiceServer.bindTo(builder).build();
    chatClient = new ChatClientImpl(builder.build(), "internal-secret");
  }

  private ResponseActions expectPost() {
    return server.expect(requestTo("http://chat-service/internal/v1/system-messages"))
        .andExpect(method(HttpMethod.POST));
  }

  @Test
  void postsTheMessageWithTheInternalTokenAndNoAuthorization() {
    expectPost()
        .andExpect(header("X-Internal-Token", "internal-secret"))
        .andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
        .andExpect(content().json("{\"listingId\":\"" + message.listingId()
            + "\",\"ownerId\":\"" + message.ownerId()
            + "\",\"interestedUserId\":\"" + message.interestedUserId()
            + "\",\"offerId\":\"" + message.offerId()
            + "\",\"body\":\"Offer made.\"}", JsonCompareMode.STRICT))
        .andRespond(withStatus(HttpStatus.CREATED));

    chatClient.postSystemMessage(message);

    server.verify();
  }

  @Test
  void anyAnswerButCreatedAndAnyConnectionErrorThrows() {
    List<ResponseCreator> answers = List.of(
        withServerError(),
        withStatus(HttpStatus.BAD_REQUEST),
        withStatus(HttpStatus.OK),
        withStatus(HttpStatus.FOUND),
        request -> {
          throw new IOException("refused");
        });

    for (ResponseCreator answer : answers) {
      server.reset();
      expectPost().andRespond(answer);
      assertThatThrownBy(() -> chatClient.postSystemMessage(message)).isInstanceOf(RestClientException.class);
    }
  }
}
