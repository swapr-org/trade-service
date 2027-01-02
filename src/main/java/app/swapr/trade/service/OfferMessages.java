package app.swapr.trade.service;

import app.swapr.trade.dto.SystemMessageRequest;
import app.swapr.trade.model.Offer;
import app.swapr.trade.model.OfferStatus;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
class OfferMessages {

  private static final Logger LOG = LoggerFactory.getLogger(OfferMessages.class);

  private final ChatClient chatClient;
  private final Executor executor;

  OfferMessages(ChatClient chatClient, Executor offerMessageExecutor) {
    this.chatClient = chatClient;
    this.executor = offerMessageExecutor;
  }

  void postAfterCommit(Offer offer) {
    SystemMessageRequest message = messageFor(offer);
    OfferStatus status = offer.status();
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
      @Override
      public void afterCommit() {
        queue(message, status);
      }
    });
  }

  void postCommitted(Offer offer) {
    queue(messageFor(offer), offer.status());
  }

  private void queue(SystemMessageRequest message, OfferStatus status) {
    try {
      executor.execute(() -> send(message, status));
    } catch (RuntimeException e) {
      warn(message, status, e);
    }
  }

  private void send(SystemMessageRequest message, OfferStatus status) {
    try {
      chatClient.postSystemMessage(message);
    } catch (RuntimeException e) {
      warn(message, status, e);
    }
  }

  private static void warn(SystemMessageRequest message, OfferStatus status, RuntimeException cause) {
    LOG.warn("Could not post the {} message of offer {}", status, message.offerId(), cause);
  }

  private static SystemMessageRequest messageFor(Offer offer) {
    String body = switch (offer.status()) {
      case PENDING -> "Offer made.";
      case WITHDRAWN -> "Offer withdrawn.";
      case ACCEPTED -> "Offer accepted.";
      case DECLINED -> "Offer declined.";
      case CANCELLED -> "Offer cancelled because an item is no longer available.";
      case INVALID -> "Offer is no longer valid because an item is no longer available.";
    };
    return new SystemMessageRequest(offer.listingId(), offer.recipientId(), offer.offererId(), offer.id(), body);
  }
}
