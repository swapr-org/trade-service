package app.swapr.trade.controller;

import app.swapr.trade.service.OfferService;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("qa")
@RequestMapping("/internal/v1/users")
class InternalOfferController {

  private final OfferService offerService;

  InternalOfferController(OfferService offerService) {
    this.offerService = offerService;
  }

  @DeleteMapping("/{userId}/offers")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void deleteOffers(@PathVariable UUID userId) {
    offerService.deleteAllForUser(userId);
  }
}
