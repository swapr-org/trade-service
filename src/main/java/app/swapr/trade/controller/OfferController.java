package app.swapr.trade.controller;

import app.swapr.trade.dto.OfferPage;
import app.swapr.trade.dto.OfferRequest;
import app.swapr.trade.dto.OfferResponse;
import app.swapr.trade.exception.ConflictException;
import app.swapr.trade.exception.ForbiddenException;
import app.swapr.trade.exception.ListingServiceUnavailableException;
import app.swapr.trade.exception.NotFoundException;
import app.swapr.trade.exception.ValidationException;
import app.swapr.trade.service.OfferService;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/offers")
class OfferController {

  private final OfferService offerService;

  OfferController(OfferService offerService) {
    this.offerService = offerService;
  }

  @PostMapping
  ResponseEntity<OfferResponse> create(@AuthenticationPrincipal Jwt jwt, @RequestBody OfferRequest request)
      throws ValidationException, ConflictException, ListingServiceUnavailableException {
    OfferResponse created = offerService.create(userId(jwt), jwt.getTokenValue(), request);
    return ResponseEntity.created(URI.create("/v1/offers/" + created.id())).body(created);
  }

  @GetMapping("/sent")
  OfferPage sent(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String cursor,
      @RequestParam(required = false) String limit) throws ValidationException {
    return offerService.sent(userId(jwt), cursor, limit);
  }

  @GetMapping("/received")
  OfferPage received(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String cursor,
      @RequestParam(required = false) String limit) throws ValidationException {
    return offerService.received(userId(jwt), cursor, limit);
  }

  @GetMapping("/{id}")
  OfferResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) throws NotFoundException {
    return offerService.get(userId(jwt), id);
  }

  @PostMapping("/{id}/withdraw")
  OfferResponse withdraw(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id)
      throws NotFoundException, ForbiddenException, ConflictException {
    return offerService.withdraw(userId(jwt), id);
  }

  @PostMapping("/{id}/accept")
  OfferResponse accept(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id)
      throws NotFoundException, ForbiddenException, ConflictException, ListingServiceUnavailableException {
    return offerService.accept(userId(jwt), id);
  }

  @PostMapping("/{id}/decline")
  OfferResponse decline(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id)
      throws NotFoundException, ForbiddenException, ConflictException {
    return offerService.decline(userId(jwt), id);
  }

  private static UUID userId(Jwt jwt) {
    return UUID.fromString(jwt.getSubject());
  }
}
