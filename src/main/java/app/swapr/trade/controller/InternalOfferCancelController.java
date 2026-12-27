package app.swapr.trade.controller;

import app.swapr.trade.dto.CancelOffersRequest;
import app.swapr.trade.exception.ValidationException;
import app.swapr.trade.service.OfferService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/offers")
class InternalOfferCancelController {

  private final OfferService offerService;

  InternalOfferCancelController(OfferService offerService) {
    this.offerService = offerService;
  }

  @PostMapping("/cancel")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void cancel(@RequestBody CancelOffersRequest request) throws ValidationException {
    offerService.cancelForItems(request);
  }
}
