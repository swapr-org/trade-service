package app.swapr.trade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import app.swapr.trade.dto.CancelOffersRequest;
import app.swapr.trade.dto.OfferPage;
import app.swapr.trade.dto.OfferRequest;
import app.swapr.trade.dto.OfferResponse;
import app.swapr.trade.dto.SystemMessageRequest;
import app.swapr.trade.exception.ConflictException;
import app.swapr.trade.exception.FieldError;
import app.swapr.trade.exception.ForbiddenException;
import app.swapr.trade.exception.ListingServiceUnavailableException;
import app.swapr.trade.exception.NotFoundException;
import app.swapr.trade.exception.ValidationException;
import app.swapr.trade.model.Offer;
import app.swapr.trade.model.OfferItemSide;
import app.swapr.trade.model.OfferStatus;
import app.swapr.trade.repository.OfferRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import org.springframework.web.client.RestClientException;

@ExtendWith(MockitoExtension.class)
class OfferServiceImplTest {

  private static final String TOKEN = "caller-token";
  private static final Instant NOW = Instant.parse("2026-05-01T10:00:00Z");

  private final UUID caller = UUID.randomUUID();
  private final UUID owner = UUID.randomUUID();
  private final UUID target = UUID.randomUUID();

  @Mock
  private OfferRepository offerRepository;
  @Mock
  private ListingClient listingClient;

  @Mock
  private ChatClient chatClient;

  private final MockEnvironment environment = new MockEnvironment();
  private boolean executorShutDown;

  private OfferService offerService;

  @BeforeEach
  void setUp() {
    Executor callingThread = task -> {
      if (executorShutDown) {
        throw new RejectedExecutionException("shut down");
      }
      task.run();
    };
    offerService = new OfferServiceImpl(offerRepository, listingClient, new OfferMessages(chatClient, callingThread),
        Clock.fixed(NOW, ZoneOffset.UTC), environment);
    TransactionSynchronizationManager.initSynchronization();
  }

  @AfterEach
  void tearDown() {
    TransactionSynchronizationManager.clearSynchronization();
  }

  private static void commit() {
    TransactionSynchronizationUtils.triggerAfterCommit();
  }

  private static SystemMessageRequest message(Offer offer, String body) {
    return new SystemMessageRequest(offer.listingId(), offer.recipientId(), offer.offererId(), offer.id(), body);
  }

  private List<SystemMessageRequest> posted() {
    ArgumentCaptor<SystemMessageRequest> messages = ArgumentCaptor.forClass(SystemMessageRequest.class);
    verify(chatClient, atLeast(0)).postSystemMessage(messages.capture());
    return messages.getAllValues();
  }

  private static List<UUID> ids(int count) {
    return Stream.generate(UUID::randomUUID).limit(count).toList();
  }

  private void available(UUID listingId, UUID ownerId) {
    when(listingClient.availableOwner(TOKEN, listingId)).thenReturn(Optional.of(ownerId));
  }

  private void unavailable(UUID listingId) {
    when(listingClient.availableOwner(TOKEN, listingId)).thenReturn(Optional.empty());
  }

  private Offer pendingOffer(UUID offerer, UUID recipient, Instant createdAt) {
    return Offer.pending(UUID.randomUUID(), offerer, recipient, target, ids(1), ids(1), createdAt);
  }

  private List<FieldError> shapeErrors(OfferRequest request) {
    ValidationException thrown = org.junit.jupiter.api.Assertions.assertThrows(ValidationException.class,
        () -> offerService.create(caller, TOKEN, request));
    return thrown.errors();
  }

  @Test
  void createsPendingOfferWithRecipientFromTargetAndTargetFirstInRequestedItems() {
    List<UUID> offered = ids(2);
    List<UUID> extra = ids(2);
    available(target, owner);
    offered.forEach(id -> available(id, caller));
    extra.forEach(id -> available(id, owner));
    when(offerRepository.saveAndFlush(any(Offer.class))).thenAnswer(call -> call.getArgument(0));

    OfferResponse response = offerService.create(caller, TOKEN, new OfferRequest(target, offered, extra));

    assertThat(response.status()).isEqualTo(OfferStatus.PENDING);
    assertThat(response.offererId()).isEqualTo(caller);
    assertThat(response.recipientId()).isEqualTo(owner);
    assertThat(response.listingId()).isEqualTo(target);
    assertThat(response.offeredItemIds()).isEqualTo(offered);
    assertThat(response.requestedItemIds()).containsExactly(target, extra.get(0), extra.get(1));
    assertThat(response.createdAt()).isEqualTo(NOW);
    assertThat(response.updatedAt()).isEqualTo(NOW);
    ArgumentCaptor<Offer> saved = ArgumentCaptor.forClass(Offer.class);
    verify(offerRepository).saveAndFlush(saved.capture());
    assertThat(saved.getValue().id()).isEqualTo(response.id());
  }

  @Test
  void missingAdditionalItemsAreTreatedAsEmpty() {
    List<UUID> offered = ids(1);
    available(target, owner);
    available(offered.get(0), caller);
    when(offerRepository.saveAndFlush(any(Offer.class))).thenAnswer(call -> call.getArgument(0));

    OfferResponse response = offerService.create(caller, TOKEN, new OfferRequest(target, offered, null));

    assertThat(response.requestedItemIds()).containsExactly(target);
  }

  @Test
  void collectsEveryShapeErrorAndCallsNothing() {
    UUID duplicated = UUID.randomUUID();
    OfferRequest request = new OfferRequest(null, List.of(), ids(5).stream()
        .map(id -> duplicated).toList());

    List<FieldError> errors = shapeErrors(request);

    assertThat(errors).extracting(FieldError::field)
        .containsOnly("listingId", "offeredItemIds", "additionalItemIds");
    assertThat(errors).filteredOn(e -> e.field().equals("offeredItemIds")).extracting(FieldError::message)
        .containsExactly("must have from 1 to 5 items");
    assertThat(errors).filteredOn(e -> e.field().equals("additionalItemIds")).extracting(FieldError::message)
        .contains("must have at most 4 items");
    verify(offerRepository, never()).findPending(any(), any());
  }

  @Test
  void rejectsMoreThanFiveOfferedItemsAndNullOfferedList() {
    assertThat(shapeErrors(new OfferRequest(target, ids(6), null))).extracting(FieldError::field)
        .containsExactly("offeredItemIds");
    assertThat(shapeErrors(new OfferRequest(target, null, null))).extracting(FieldError::field)
        .containsExactly("offeredItemIds");
  }

  @Test
  void flagsNullIdsOnTheFieldHoldingThem() {
    List<UUID> offeredWithNull = new ArrayList<>(ids(1));
    offeredWithNull.add(null);
    List<UUID> additionalWithNull = new ArrayList<>();
    additionalWithNull.add(null);

    assertThat(shapeErrors(new OfferRequest(target, offeredWithNull, additionalWithNull)))
        .containsExactly(new FieldError("offeredItemIds", "must not contain a null ID"),
            new FieldError("additionalItemIds", "must not contain a null ID"));
  }

  @Test
  void flagsAnIdRepeatedAcrossTheRequestOnTheFieldHoldingTheRepeat() {
    List<UUID> offered = ids(2);

    assertThat(shapeErrors(new OfferRequest(target, offered, List.of(target)))).extracting(FieldError::field)
        .containsExactly("additionalItemIds");
    assertThat(shapeErrors(new OfferRequest(target, List.of(offered.get(0), offered.get(0)), null)))
        .extracting(FieldError::field).containsExactly("offeredItemIds");
    assertThat(shapeErrors(new OfferRequest(target, offered, List.of(offered.get(1)))))
        .extracting(FieldError::field).containsExactly("additionalItemIds");
  }

  @Test
  void rejectsSecondPendingOfferWithoutCallingListingService() {
    when(offerRepository.findPending(caller, target)).thenReturn(Optional.of(pendingOffer(caller, owner, NOW)));

    assertThatThrownBy(() -> offerService.create(caller, TOKEN, new OfferRequest(target, ids(1), null)))
        .isInstanceOf(ConflictException.class);
    verify(listingClient, never()).availableOwner(any(), any());
  }

  @Test
  void unavailableTargetIsConflictNamingTheTarget() {
    unavailable(target);

    assertThatThrownBy(() -> offerService.create(caller, TOKEN, new OfferRequest(target, ids(1), null)))
        .isInstanceOfSatisfying(ConflictException.class,
            e -> assertThat(e.itemIds()).containsExactly(target));
  }

  @Test
  void ownTargetListingIsFieldErrorOnListingId() {
    available(target, caller);

    assertThatThrownBy(() -> offerService.create(caller, TOKEN, new OfferRequest(target, ids(1), null)))
        .isInstanceOfSatisfying(ValidationException.class,
            e -> assertThat(e.errors()).containsExactly(new FieldError("listingId",
                "must be another user's listing")));
  }

  @Test
  void listsEveryOffendingItemInRequestOrderUsingTheOwnerRulePerSide() {
    UUID notMine = UUID.randomUUID();
    UUID withdrawn = UUID.randomUUID();
    available(target, owner);
    available(notMine, owner);
    unavailable(withdrawn);
    UUID fine = UUID.randomUUID();
    available(fine, caller);
    UUID callersOwnAsRequested = UUID.randomUUID();
    available(callersOwnAsRequested, caller);
    UUID gone = UUID.randomUUID();
    unavailable(gone);

    assertThatThrownBy(() -> offerService.create(caller, TOKEN,
        new OfferRequest(target, List.of(notMine, withdrawn, fine), List.of(callersOwnAsRequested, gone))))
        .isInstanceOfSatisfying(ConflictException.class, e -> assertThat(e.itemIds())
            .containsExactly(notMine, withdrawn, callersOwnAsRequested, gone));
    verify(offerRepository, never()).saveAndFlush(any());
  }

  @Test
  void listingServiceFailureStoresNothing() {
    when(listingClient.availableOwner(eq(TOKEN), any(UUID.class)))
        .thenThrow(new ListingServiceUnavailableException("down"));

    assertThatThrownBy(() -> offerService.create(caller, TOKEN, new OfferRequest(target, ids(1), null)))
        .isInstanceOf(ListingServiceUnavailableException.class);
    verify(offerRepository, never()).saveAndFlush(any());
  }

  @Test
  void concurrentDuplicateOnSaveIsConflict() {
    List<UUID> offered = ids(1);
    available(target, owner);
    available(offered.get(0), caller);
    when(offerRepository.saveAndFlush(any(Offer.class))).thenThrow(new DataIntegrityViolationException("dup"));

    assertThatThrownBy(() -> offerService.create(caller, TOKEN, new OfferRequest(target, offered, null)))
        .isInstanceOf(ConflictException.class);

    verifyNoInteractions(chatClient);
  }

  @Test
  void offererAndRecipientCanViewAnOfferAndOthersGetNotFound() {
    UUID stranger = UUID.randomUUID();
    Offer offer = pendingOffer(caller, owner, NOW);
    when(offerRepository.findById(offer.id())).thenReturn(Optional.of(offer));

    assertThat(offerService.get(caller, offer.id()).id()).isEqualTo(offer.id());
    assertThat(offerService.get(owner, offer.id()).status()).isEqualTo(OfferStatus.PENDING);
    assertThatThrownBy(() -> offerService.get(stranger, offer.id())).isInstanceOf(NotFoundException.class);
  }

  @Test
  void unknownOfferIsNotFound() {
    UUID unknown = UUID.randomUUID();
    when(offerRepository.findById(unknown)).thenReturn(Optional.empty());
    when(offerRepository.findByIdForUpdate(unknown)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> offerService.get(caller, unknown)).isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> offerService.withdraw(caller, unknown)).isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> offerService.accept(caller, unknown)).isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> offerService.decline(caller, unknown)).isInstanceOf(NotFoundException.class);
  }

  @Test
  void offererWithdrawsPendingOffer() {
    Offer offer = pendingOffer(caller, owner, NOW.minusSeconds(60));
    when(offerRepository.findByIdForUpdate(offer.id())).thenReturn(Optional.of(offer));
    when(offerRepository.save(offer)).thenReturn(offer);

    OfferResponse response = offerService.withdraw(caller, offer.id());

    assertThat(response.status()).isEqualTo(OfferStatus.WITHDRAWN);
    assertThat(response.updatedAt()).isEqualTo(NOW);
    assertThat(response.createdAt()).isEqualTo(NOW.minusSeconds(60));
  }

  @Test
  void recipientCannotWithdrawAndStrangerGetsNotFound() {
    Offer offer = pendingOffer(caller, owner, NOW);
    when(offerRepository.findByIdForUpdate(offer.id())).thenReturn(Optional.of(offer));

    assertThatThrownBy(() -> offerService.withdraw(owner, offer.id())).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> offerService.withdraw(UUID.randomUUID(), offer.id()))
        .isInstanceOf(NotFoundException.class);
    assertThat(offer.status()).isEqualTo(OfferStatus.PENDING);
  }

  @Test
  void withdrawingNonPendingOfferIsConflict() {
    Offer offer = pendingOffer(caller, owner, NOW);
    offer.withdraw(NOW);
    when(offerRepository.findByIdForUpdate(offer.id())).thenReturn(Optional.of(offer));

    assertThatThrownBy(() -> offerService.withdraw(caller, offer.id())).isInstanceOf(ConflictException.class);
  }

  @Test
  void recipientDeclinesPendingOfferWithoutCallingListingService() {
    Offer offer = pendingOffer(caller, owner, NOW.minusSeconds(60));
    when(offerRepository.findByIdForUpdate(offer.id())).thenReturn(Optional.of(offer));
    when(offerRepository.save(offer)).thenReturn(offer);

    OfferResponse response = offerService.decline(owner, offer.id());

    assertThat(response.status()).isEqualTo(OfferStatus.DECLINED);
    assertThat(response.updatedAt()).isEqualTo(NOW);
    verifyNoInteractions(listingClient);
  }

  private Offer lockedOffer() {
    Offer offer = pendingOffer(caller, owner, NOW.minusSeconds(60));
    when(offerRepository.findByIdForUpdate(offer.id())).thenReturn(Optional.of(offer));
    return offer;
  }

  private static List<UUID> allItemIds(Offer offer) {
    return Stream.concat(offer.itemIds(OfferItemSide.OFFERED).stream(),
        offer.itemIds(OfferItemSide.REQUESTED).stream()).toList();
  }

  @Test
  void offererCannotAcceptOrDeclineAndOthersGetNotFound() {
    Offer offer = lockedOffer();
    UUID stranger = UUID.randomUUID();

    assertThatThrownBy(() -> offerService.accept(caller, offer.id())).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> offerService.decline(caller, offer.id())).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(() -> offerService.accept(stranger, offer.id())).isInstanceOf(NotFoundException.class);
    assertThatThrownBy(() -> offerService.decline(stranger, offer.id())).isInstanceOf(NotFoundException.class);
    assertThat(offer.status()).isEqualTo(OfferStatus.PENDING);
    verifyNoInteractions(listingClient);
  }

  @Test
  void offerThatIsNotPendingCannotBeAcceptedOrDeclined() {
    Offer offer = lockedOffer();
    offer.decline(NOW);

    assertThatThrownBy(() -> offerService.accept(owner, offer.id()))
        .isInstanceOfSatisfying(ConflictException.class, e -> assertThat(e.itemIds()).isEmpty());
    assertThatThrownBy(() -> offerService.decline(owner, offer.id()))
        .isInstanceOfSatisfying(ConflictException.class, e -> assertThat(e.itemIds()).isEmpty());
    assertThat(offer.status()).isEqualTo(OfferStatus.DECLINED);
    verifyNoInteractions(listingClient);
  }

  @Test
  void acceptTradesEveryItemUnderTheOfferIdAndAcceptsTheOffer() {
    Offer offer = lockedOffer();
    when(offerRepository.save(offer)).thenReturn(offer);

    OfferResponse response = offerService.accept(owner, offer.id());

    assertThat(response.status()).isEqualTo(OfferStatus.ACCEPTED);
    assertThat(response.updatedAt()).isEqualTo(NOW);
    verify(listingClient).trade(offer.id(), allItemIds(offer));
  }

  @Test
  void unavailableItemsInvalidateTheOfferAndCancelNothing() {
    Offer offer = lockedOffer();
    UUID gone = offer.itemIds(OfferItemSide.OFFERED).get(0);
    when(listingClient.trade(offer.id(), allItemIds(offer))).thenReturn(List.of(gone));

    assertThatThrownBy(() -> offerService.accept(owner, offer.id()))
        .isInstanceOfSatisfying(ConflictException.class, e -> assertThat(e.itemIds()).containsExactly(gone));
    assertThat(offer.status()).isEqualTo(OfferStatus.INVALID);
    assertThat(offer.updatedAt()).isEqualTo(NOW);
    verify(offerRepository, never()).findPendingWithItemsForUpdate(any());
  }

  @Test
  void listingServiceFailureLeavesTheOfferPending() {
    Offer offer = lockedOffer();
    when(listingClient.trade(offer.id(), allItemIds(offer)))
        .thenThrow(new ListingServiceUnavailableException("down"));

    assertThatThrownBy(() -> offerService.accept(owner, offer.id()))
        .isInstanceOf(ListingServiceUnavailableException.class);
    assertThat(offer.status()).isEqualTo(OfferStatus.PENDING);
    assertThat(offer.updatedAt()).isEqualTo(NOW.minusSeconds(60));
    verify(offerRepository, never()).findPendingWithItemsForUpdate(any());
  }

  @Test
  void acceptCancelsEveryOtherPendingOfferHoldingTradedItems() {
    Offer offer = lockedOffer();
    Offer first = pendingOffer(caller, owner, NOW.minusSeconds(30));
    Offer second = pendingOffer(owner, caller, NOW.minusSeconds(20));
    when(offerRepository.findPendingWithItemsForUpdate(allItemIds(offer))).thenReturn(List.of(first, second));
    when(offerRepository.save(offer)).thenReturn(offer);

    offerService.accept(owner, offer.id());

    assertThat(List.of(first, second)).extracting(Offer::status).containsOnly(OfferStatus.CANCELLED);
    assertThat(List.of(first, second)).extracting(Offer::updatedAt).containsOnly(NOW);
    assertThat(offer.status()).isEqualTo(OfferStatus.ACCEPTED);
  }

  @Test
  void cancelsEveryPendingOfferHoldingTheGivenItems() {
    List<UUID> itemIds = ids(2);
    Offer first = pendingOffer(caller, owner, NOW.minusSeconds(30));
    Offer second = pendingOffer(owner, caller, NOW.minusSeconds(20));
    when(offerRepository.findPendingWithItemsForUpdate(itemIds)).thenReturn(List.of(first, second));

    offerService.cancelForItems(new CancelOffersRequest(itemIds));

    assertThat(List.of(first, second)).extracting(Offer::status).containsOnly(OfferStatus.CANCELLED);
    assertThat(List.of(first, second)).extracting(Offer::updatedAt).containsOnly(NOW);
  }

  @Test
  void missingEmptyOrNullItemIdsAreFieldErrorsAndTouchNoOffer() {
    assertCancelError(null, "must have at least one item");
    assertCancelError(List.of(), "must have at least one item");
    assertCancelError(Arrays.asList(UUID.randomUUID(), null), "must not contain a null ID");
    verifyNoInteractions(offerRepository);
  }

  private void assertCancelError(List<UUID> itemIds, String message) {
    assertThatThrownBy(() -> offerService.cancelForItems(new CancelOffersRequest(itemIds)))
        .isInstanceOfSatisfying(ValidationException.class,
            e -> assertThat(e.errors()).containsExactly(new FieldError("itemIds", message)));
  }

  @Test
  void sentFirstPageHasNextCursorWhenMoreRowsExist() {
    Offer newest = pendingOffer(caller, owner, NOW);
    Offer older = pendingOffer(caller, owner, NOW.minusSeconds(10));
    when(offerRepository.sentFirstPage(eq(caller), any(Pageable.class))).thenReturn(List.of(newest, older));

    OfferPage page = offerService.sent(caller, null, "1");

    assertThat(page.items()).extracting(OfferResponse::id).containsExactly(newest.id());
    assertThat(page.nextCursor()).isNotNull();
  }

  @Test
  void cursorContinuesAfterTheLastItemAndLastPageHasNoCursor() {
    Offer newest = pendingOffer(caller, owner, NOW);
    Offer older = pendingOffer(caller, owner, NOW.minusSeconds(10));
    when(offerRepository.sentFirstPage(eq(caller), any(Pageable.class))).thenReturn(List.of(newest, older));
    String cursor = offerService.sent(caller, null, "1").nextCursor();
    when(offerRepository.sentPageAfter(eq(caller), eq(newest.createdAt()), eq(newest.id()),
        any(Pageable.class))).thenReturn(List.of(older));

    OfferPage page = offerService.sent(caller, cursor, "1");

    assertThat(page.items()).extracting(OfferResponse::id).containsExactly(older.id());
    assertThat(page.nextCursor()).isNull();
  }

  @Test
  void receivedPagesByRecipientAndDefaultsLimit() {
    Offer offer = pendingOffer(caller, owner, NOW);
    when(offerRepository.receivedFirstPage(eq(owner), any(Pageable.class))).thenReturn(List.of(offer));

    OfferPage page = offerService.received(owner, null, null);

    assertThat(page.items()).extracting(OfferResponse::id).containsExactly(offer.id());
    ArgumentCaptor<Pageable> window = ArgumentCaptor.forClass(Pageable.class);
    verify(offerRepository).receivedFirstPage(eq(owner), window.capture());
    assertThat(window.getValue().getPageSize()).isEqualTo(21);
  }

  @Test
  void receivedContinuesFromCursorForTheRecipient() {
    Offer newest = pendingOffer(caller, owner, NOW);
    Offer older = pendingOffer(caller, owner, NOW.minusSeconds(10));
    when(offerRepository.receivedFirstPage(eq(owner), any(Pageable.class))).thenReturn(List.of(newest, older));
    String cursor = offerService.received(owner, null, "1").nextCursor();
    when(offerRepository.receivedPageAfter(eq(owner), eq(newest.createdAt()), eq(newest.id()),
        any(Pageable.class))).thenReturn(List.of(older));

    assertThat(offerService.received(owner, cursor, "1").items()).extracting(OfferResponse::id)
        .containsExactly(older.id());
  }

  @Test
  void badLimitAndBadCursorAreFieldErrors() {
    assertThatThrownBy(() -> offerService.sent(caller, "not-a-cursor", "51"))
        .isInstanceOfSatisfying(ValidationException.class, e -> assertThat(e.errors())
            .extracting(FieldError::field).containsExactly("limit", "cursor"));
    assertThatThrownBy(() -> offerService.received(caller, null, "0")).isInstanceOf(ValidationException.class);
    assertThatThrownBy(() -> offerService.received(caller, null, "abc"))
        .isInstanceOfSatisfying(ValidationException.class, e -> assertThat(e.errors())
            .containsExactly(new FieldError("limit", "must be a whole number from 1 to 50")));
  }

  @Test
  void deletesEveryOfferForUser() {
    environment.setActiveProfiles("qa");

    offerService.deleteAllForUser(caller);

    verify(offerRepository).deleteAllForUser(caller);
  }

  @ParameterizedTest
  @ValueSource(strings = {"local", "prod"})
  void refusesToDeleteOffersOutsideQa(String profile) {
    environment.setActiveProfiles(profile);

    assertThatThrownBy(() -> offerService.deleteAllForUser(caller)).isInstanceOf(NotFoundException.class);

    verifyNoInteractions(offerRepository);
  }

  private OfferResponse createOffer() {
    List<UUID> offered = ids(1);
    available(target, owner);
    available(offered.get(0), caller);
    when(offerRepository.saveAndFlush(any(Offer.class))).thenAnswer(call -> call.getArgument(0));
    return offerService.create(caller, TOKEN, new OfferRequest(target, offered, null));
  }

  @Test
  void createPostsTheMadeMessageOnceTheSaveReturns() {
    OfferResponse made = createOffer();

    assertThat(posted()).containsExactly(
        new SystemMessageRequest(target, owner, caller, made.id(), "Offer made."));
  }

  @Test
  void withdrawPostsTheWithdrawnMessageOnlyAfterTheCommit() {
    Offer offer = lockedOffer();
    when(offerRepository.save(offer)).thenReturn(offer);

    offerService.withdraw(caller, offer.id());

    assertThat(posted()).isEmpty();
    commit();
    assertThat(posted()).containsExactly(message(offer, "Offer withdrawn."));
  }

  @Test
  void declinePostsTheDeclinedMessage() {
    Offer offer = lockedOffer();
    when(offerRepository.save(offer)).thenReturn(offer);

    offerService.decline(owner, offer.id());
    commit();

    assertThat(posted()).containsExactly(message(offer, "Offer declined."));
  }

  @Test
  void acceptPostsTheAcceptedMessageAndOnePerOfferItCancels() {
    Offer offer = lockedOffer();
    Offer first = pendingOffer(UUID.randomUUID(), owner, NOW);
    Offer second = pendingOffer(owner, caller, NOW);
    when(offerRepository.findPendingWithItemsForUpdate(allItemIds(offer))).thenReturn(List.of(first, second));
    when(offerRepository.save(offer)).thenReturn(offer);

    offerService.accept(owner, offer.id());
    commit();

    String cancelled = "Offer cancelled because an item is no longer available.";
    assertThat(posted()).containsExactlyInAnyOrder(message(offer, "Offer accepted."),
        message(first, cancelled), message(second, cancelled));
  }

  @Test
  void acceptOfUnavailableItemsPostsTheInvalidMessage() {
    Offer offer = lockedOffer();
    when(listingClient.trade(offer.id(), allItemIds(offer))).thenReturn(List.of(target));

    assertThatThrownBy(() -> offerService.accept(owner, offer.id())).isInstanceOf(ConflictException.class);
    commit();

    assertThat(posted())
        .containsExactly(message(offer, "Offer is no longer valid because an item is no longer available."));
  }

  @Test
  void cancellingForItemsPostsOneMessagePerCancelledOffer() {
    List<UUID> itemIds = ids(1);
    Offer first = pendingOffer(caller, owner, NOW);
    Offer second = pendingOffer(owner, caller, NOW);
    when(offerRepository.findPendingWithItemsForUpdate(itemIds))
        .thenReturn(List.of(first, second))
        .thenReturn(List.of());

    offerService.cancelForItems(new CancelOffersRequest(itemIds));
    offerService.cancelForItems(new CancelOffersRequest(itemIds));
    commit();

    String cancelled = "Offer cancelled because an item is no longer available.";
    assertThat(posted()).containsExactly(message(first, cancelled), message(second, cancelled));
  }

  @Test
  void refusedActionsPostNothing() {
    Offer offer = lockedOffer();
    offer.decline(NOW);

    assertThatThrownBy(() -> offerService.withdraw(caller, offer.id())).isInstanceOf(ConflictException.class);
    assertThatThrownBy(() -> offerService.accept(owner, offer.id())).isInstanceOf(ConflictException.class);
    assertThatThrownBy(() -> offerService.decline(caller, offer.id())).isInstanceOf(ForbiddenException.class);
    commit();

    verifyNoInteractions(chatClient);
  }

  private void assertEveryOfferChangeSucceeds() {
    when(offerRepository.save(any(Offer.class))).thenAnswer(call -> call.getArgument(0));
    assertThat(createOffer().status()).isEqualTo(OfferStatus.PENDING);
    assertThat(offerService.withdraw(caller, lockedOffer().id()).status()).isEqualTo(OfferStatus.WITHDRAWN);
    assertThat(offerService.decline(owner, lockedOffer().id()).status()).isEqualTo(OfferStatus.DECLINED);

    Offer accepted = lockedOffer();
    Offer cancelledByAccept = pendingOffer(UUID.randomUUID(), owner, NOW);
    when(offerRepository.findPendingWithItemsForUpdate(allItemIds(accepted))).thenReturn(List.of(cancelledByAccept));
    assertThat(offerService.accept(owner, accepted.id()).status()).isEqualTo(OfferStatus.ACCEPTED);
    assertThat(cancelledByAccept.status()).isEqualTo(OfferStatus.CANCELLED);

    Offer invalid = lockedOffer();
    when(listingClient.trade(invalid.id(), allItemIds(invalid))).thenReturn(List.of(target));
    assertThatThrownBy(() -> offerService.accept(owner, invalid.id())).isInstanceOf(ConflictException.class);
    assertThat(invalid.status()).isEqualTo(OfferStatus.INVALID);

    List<UUID> itemIds = ids(1);
    Offer cancelledForItems = pendingOffer(caller, owner, NOW);
    when(offerRepository.findPendingWithItemsForUpdate(itemIds)).thenReturn(List.of(cancelledForItems));
    offerService.cancelForItems(new CancelOffersRequest(itemIds));
    assertThat(cancelledForItems.status()).isEqualTo(OfferStatus.CANCELLED);

    commit();
  }

  @Test
  void offerChangesSucceedWhenPostingFails() {
    doThrow(new RestClientException("down")).when(chatClient).postSystemMessage(any());

    assertEveryOfferChangeSucceeds();

    assertThat(posted()).hasSize(7);
  }

  @Test
  void offerChangesSucceedWhenTheMessageCannotBeQueued() {
    executorShutDown = true;

    assertEveryOfferChangeSucceeds();

    verifyNoInteractions(chatClient);
  }
}
