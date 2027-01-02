package app.swapr.trade.service;

import app.swapr.trade.dto.CancelOffersRequest;
import app.swapr.trade.dto.OfferPage;
import app.swapr.trade.dto.OfferRequest;
import app.swapr.trade.dto.OfferResponse;
import app.swapr.trade.exception.ConflictException;
import app.swapr.trade.exception.FieldError;
import app.swapr.trade.exception.ForbiddenException;
import app.swapr.trade.exception.ListingServiceUnavailableException;
import app.swapr.trade.exception.NotFoundException;
import app.swapr.trade.exception.ValidationException;
import app.swapr.trade.model.Offer;
import app.swapr.trade.model.OfferStatus;
import app.swapr.trade.repository.OfferRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class OfferServiceImpl implements OfferService {

  private static final int MIN_OFFERED = 1;
  private static final int MAX_OFFERED = 5;
  private static final int MAX_ADDITIONAL = 4;
  private static final String NULL_ID = "must not contain a null ID";
  private static final int DEFAULT_LIMIT = 20;
  private static final int MIN_LIMIT = 1;
  private static final int MAX_LIMIT = 50;
  private static final String CURSOR_SEPARATOR = "|";
  private static final String ALREADY_PENDING = "You already have a pending offer for this listing.";
  private static final String NOT_FOUND = "Offer not found.";

  private final OfferRepository offerRepository;
  private final ListingClient listingClient;
  private final OfferMessages offerMessages;
  private final Clock clock;
  private final Environment environment;

  OfferServiceImpl(OfferRepository offerRepository, ListingClient listingClient, OfferMessages offerMessages,
      Clock clock, Environment environment) {
    this.offerRepository = offerRepository;
    this.listingClient = listingClient;
    this.offerMessages = offerMessages;
    this.clock = clock;
    this.environment = environment;
  }

  @Override
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public OfferResponse create(UUID callerId, String bearerToken, OfferRequest request)
      throws ValidationException, ConflictException, ListingServiceUnavailableException {
    List<UUID> offered = request.offeredItemIds() == null ? List.of() : request.offeredItemIds();
    List<UUID> additional = request.additionalItemIds() == null ? List.of() : request.additionalItemIds();
    validateShape(request.listingId(), offered, additional);
    UUID listingId = request.listingId();
    if (offerRepository.findPending(callerId, listingId).isPresent()) {
      throw new ConflictException(ALREADY_PENDING);
    }
    UUID recipientId = listingClient.availableOwner(bearerToken, listingId)
        .orElseThrow(() -> new ConflictException("The listing is not available.", List.of(listingId)));
    if (recipientId.equals(callerId)) {
      throw new ValidationException(List.of(new FieldError("listingId", "must be another user's listing")));
    }
    List<UUID> offending = new ArrayList<>();
    collectOffending(bearerToken, offered, callerId, offending);
    collectOffending(bearerToken, additional, recipientId, offending);
    if (!offending.isEmpty()) {
      throw new ConflictException("Some items are not available or belong to the wrong user.", offending);
    }
    Instant now = clock.instant();
    Offer offer = Offer.pending(UUID.randomUUID(), callerId, recipientId, listingId, offered, additional, now);
    Offer saved;
    try {
      saved = offerRepository.saveAndFlush(offer);
    } catch (DataIntegrityViolationException e) {
      throw new ConflictException(ALREADY_PENDING);
    }
    offerMessages.postCommitted(saved);
    return OfferResponse.from(saved);
  }

  @Override
  @Transactional(readOnly = true)
  public OfferResponse get(UUID callerId, UUID offerId) throws NotFoundException {
    Offer offer = offerRepository.findById(offerId).orElseThrow(() -> new NotFoundException(NOT_FOUND));
    if (!callerId.equals(offer.offererId()) && !callerId.equals(offer.recipientId())) {
      throw new NotFoundException(NOT_FOUND);
    }
    return OfferResponse.from(offer);
  }

  @Override
  @Transactional(readOnly = true)
  public OfferPage sent(UUID callerId, String cursor, String limit) throws ValidationException {
    return page(callerId, cursor, limit, offerRepository::sentFirstPage,
        (position, window) -> offerRepository.sentPageAfter(callerId, position.createdAt(), position.id(),
            window));
  }

  @Override
  @Transactional(readOnly = true)
  public OfferPage received(UUID callerId, String cursor, String limit) throws ValidationException {
    return page(callerId, cursor, limit, offerRepository::receivedFirstPage,
        (position, window) -> offerRepository.receivedPageAfter(callerId, position.createdAt(), position.id(),
            window));
  }

  @Override
  public OfferResponse withdraw(UUID callerId, UUID offerId)
      throws NotFoundException, ForbiddenException, ConflictException {
    Offer offer = lockOffer(offerId);
    if (callerId.equals(offer.recipientId())) {
      throw new ForbiddenException("Only the user who made an offer can withdraw it.");
    }
    if (!callerId.equals(offer.offererId())) {
      throw new NotFoundException(NOT_FOUND);
    }
    if (offer.status() != OfferStatus.PENDING) {
      throw new ConflictException("Only a pending offer can be withdrawn.");
    }
    offer.withdraw(clock.instant());
    offerMessages.postAfterCommit(offer);
    return OfferResponse.from(offerRepository.save(offer));
  }

  @Override
  @Transactional(noRollbackFor = ConflictException.class)
  public OfferResponse accept(UUID callerId, UUID offerId)
      throws NotFoundException, ForbiddenException, ConflictException, ListingServiceUnavailableException {
    Offer offer = lockPendingOfferForRecipient(callerId, offerId);
    List<UUID> itemIds = offer.itemIds();
    List<UUID> unavailable = listingClient.trade(offer.id(), itemIds);
    Instant now = clock.instant();
    if (!unavailable.isEmpty()) {
      offer.invalidate(now);
      offerMessages.postAfterCommit(offer);
      throw new ConflictException("Some items are no longer available.", unavailable);
    }
    offer.accept(now);
    offerMessages.postAfterCommit(offer);
    cancelPendingOffers(itemIds, now);
    return OfferResponse.from(offerRepository.save(offer));
  }

  @Override
  public OfferResponse decline(UUID callerId, UUID offerId)
      throws NotFoundException, ForbiddenException, ConflictException {
    Offer offer = lockPendingOfferForRecipient(callerId, offerId);
    offer.decline(clock.instant());
    offerMessages.postAfterCommit(offer);
    return OfferResponse.from(offerRepository.save(offer));
  }

  @Override
  public void cancelForItems(CancelOffersRequest request) throws ValidationException {
    validateItemIds(request.itemIds());
    cancelPendingOffers(request.itemIds(), clock.instant());
  }

  @Override
  public void deleteAllForUser(UUID userId) throws NotFoundException {
    if (!environment.matchesProfiles("qa")) {
      throw new NotFoundException("Deleting a user's offers is available only in QA.");
    }
    offerRepository.deleteAllForUser(userId);
  }

  private Offer lockOffer(UUID offerId) throws NotFoundException {
    return offerRepository.findByIdForUpdate(offerId).orElseThrow(() -> new NotFoundException(NOT_FOUND));
  }

  private Offer lockPendingOfferForRecipient(UUID callerId, UUID offerId)
      throws NotFoundException, ForbiddenException, ConflictException {
    Offer offer = lockOffer(offerId);
    if (callerId.equals(offer.offererId())) {
      throw new ForbiddenException("Only the owner of the listing can accept or decline an offer.");
    }
    if (!callerId.equals(offer.recipientId())) {
      throw new NotFoundException(NOT_FOUND);
    }
    if (offer.status() != OfferStatus.PENDING) {
      throw new ConflictException("Only a pending offer can be accepted or declined.");
    }
    return offer;
  }

  private void cancelPendingOffers(List<UUID> itemIds, Instant now) {
    offerRepository.findPendingWithItemsForUpdate(itemIds).forEach(other -> {
      other.cancel(now);
      offerMessages.postAfterCommit(other);
    });
  }

  private void collectOffending(String bearerToken, List<UUID> itemIds, UUID requiredOwner,
      List<UUID> offending) throws ListingServiceUnavailableException {
    for (UUID itemId : itemIds) {
      Optional<UUID> owner = listingClient.availableOwner(bearerToken, itemId);
      if (owner.isEmpty() || !owner.get().equals(requiredOwner)) {
        offending.add(itemId);
      }
    }
  }

  private static void validateShape(UUID listingId, List<UUID> offered, List<UUID> additional)
      throws ValidationException {
    List<FieldError> errors = new ArrayList<>();
    Set<UUID> seen = new HashSet<>();
    if (listingId == null) {
      errors.add(new FieldError("listingId", "is required"));
    } else {
      seen.add(listingId);
    }
    if (offered.size() < MIN_OFFERED || offered.size() > MAX_OFFERED) {
      errors.add(new FieldError("offeredItemIds",
          "must have from " + MIN_OFFERED + " to " + MAX_OFFERED + " items"));
    }
    if (additional.size() > MAX_ADDITIONAL) {
      errors.add(new FieldError("additionalItemIds", "must have at most " + MAX_ADDITIONAL + " items"));
    }
    if (offered.stream().anyMatch(Objects::isNull)) {
      errors.add(new FieldError("offeredItemIds", NULL_ID));
    }
    if (additional.stream().anyMatch(Objects::isNull)) {
      errors.add(new FieldError("additionalItemIds", NULL_ID));
    }
    if (repeatsAnId(offered, seen)) {
      errors.add(new FieldError("offeredItemIds", "must not repeat an ID used elsewhere in the request"));
    }
    if (repeatsAnId(additional, seen)) {
      errors.add(new FieldError("additionalItemIds", "must not repeat an ID used elsewhere in the request"));
    }
    if (!errors.isEmpty()) {
      throw new ValidationException(errors);
    }
  }

  private static void validateItemIds(List<UUID> itemIds) throws ValidationException {
    if (itemIds == null || itemIds.isEmpty()) {
      throw new ValidationException(List.of(new FieldError("itemIds", "must have at least one item")));
    }
    if (itemIds.stream().anyMatch(Objects::isNull)) {
      throw new ValidationException(List.of(new FieldError("itemIds", NULL_ID)));
    }
  }

  private static boolean repeatsAnId(List<UUID> ids, Set<UUID> seen) {
    boolean repeated = false;
    for (UUID id : ids) {
      repeated |= id != null && !seen.add(id);
    }
    return repeated;
  }

  private static int parseLimit(String limit) {
    try {
      return Integer.parseInt(limit);
    } catch (NumberFormatException e) {
      return MIN_LIMIT - 1;
    }
  }

  private OfferPage page(UUID callerId, String cursor, String limit,
      BiFunction<UUID, PageRequest, List<Offer>> firstPage,
      BiFunction<Position, PageRequest, List<Offer>> pageAfter) throws ValidationException {
    int size = limit == null ? DEFAULT_LIMIT : parseLimit(limit);
    List<FieldError> errors = new ArrayList<>();
    if (size < MIN_LIMIT || size > MAX_LIMIT) {
      errors.add(new FieldError("limit", "must be a whole number from " + MIN_LIMIT + " to " + MAX_LIMIT));
    }
    Optional<Position> after = cursor == null ? Optional.empty() : Position.decode(cursor);
    if (cursor != null && after.isEmpty()) {
      errors.add(new FieldError("cursor", "is not a valid cursor"));
    }
    if (!errors.isEmpty()) {
      throw new ValidationException(errors);
    }
    PageRequest window = PageRequest.ofSize(size + 1);
    List<Offer> rows = after.map(position -> pageAfter.apply(position, window))
        .orElseGet(() -> firstPage.apply(callerId, window));
    List<Offer> items = rows.size() > size ? rows.subList(0, size) : rows;
    String nextCursor = rows.size() > size ? Position.of(items.get(size - 1)).encode() : null;
    return new OfferPage(items.stream().map(OfferResponse::from).toList(), nextCursor);
  }

  private record Position(Instant createdAt, UUID id) {

    static Position of(Offer offer) {
      return new Position(offer.createdAt(), offer.id());
    }

    String encode() {
      return Base64.getUrlEncoder().withoutPadding()
          .encodeToString((createdAt + CURSOR_SEPARATOR + id).getBytes(StandardCharsets.UTF_8));
    }

    static Optional<Position> decode(String cursor) {
      try {
        String text = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        int split = text.indexOf(CURSOR_SEPARATOR);
        return Optional.of(new Position(Instant.parse(text.substring(0, split)),
            UUID.fromString(text.substring(split + 1))));
      } catch (RuntimeException e) {
        return Optional.empty();
      }
    }
  }
}
