package app.swapr.trade.service;

import app.swapr.trade.dto.SystemMessageRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class ChatClientImpl implements ChatClient {

  private final RestClient restClient;
  private final String internalToken;

  ChatClientImpl(RestClient chatServiceClient, @Value("${swapr.internal-token}") String internalToken) {
    this.restClient = chatServiceClient;
    this.internalToken = internalToken;
  }

  @Override
  public void postSystemMessage(SystemMessageRequest message) throws RestClientException {
    HttpStatusCode status = restClient.post()
        .uri("/internal/v1/system-messages")
        .header("X-Internal-Token", internalToken)
        .body(message)
        .retrieve()
        .toBodilessEntity()
        .getStatusCode();
    if (!status.isSameCodeAs(HttpStatus.CREATED)) {
      throw new RestClientException("chat-service answered " + status.value());
    }
  }
}
