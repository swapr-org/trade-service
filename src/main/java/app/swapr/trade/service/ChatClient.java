package app.swapr.trade.service;

import app.swapr.trade.dto.SystemMessageRequest;
import org.springframework.web.client.RestClientException;

/** Posts to the conversations chat-service holds. */
public interface ChatClient {

  /** Posts a system message, and throws when chat-service did not take it. */
  void postSystemMessage(SystemMessageRequest message) throws RestClientException;
}
