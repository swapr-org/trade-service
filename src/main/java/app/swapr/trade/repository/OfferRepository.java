package app.swapr.trade.repository;

import app.swapr.trade.model.Offer;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Stores offers. */
public interface OfferRepository extends JpaRepository<Offer, UUID> {

  /** Returns the offerer's pending offer for a listing, if any. */
  @Query("select o from Offer o where o.offererId = :offererId and o.listingId = :listingId "
      + "and o.status = app.swapr.trade.model.OfferStatus.PENDING")
  Optional<Offer> findPending(@Param("offererId") UUID offererId, @Param("listingId") UUID listingId);

  /** Returns an offer, locking it until the transaction ends. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select o from Offer o where o.id = :id")
  Optional<Offer> findByIdForUpdate(@Param("id") UUID id);

  /**
   * Returns the pending offers holding any of the items, each with all its items, locking them in ID order until the
   * transaction ends.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select o from Offer o where o.status = app.swapr.trade.model.OfferStatus.PENDING and o.id in "
      + "(select holder.id from Offer holder join holder.items item where item.itemId in :itemIds) "
      + "order by o.id")
  List<Offer> findPendingWithItemsForUpdate(@Param("itemIds") List<UUID> itemIds);

  /** Returns an offerer's newest offers. */
  @Query("select o from Offer o where o.offererId = :userId order by o.createdAt desc, o.id desc")
  List<Offer> sentFirstPage(@Param("userId") UUID userId, Pageable page);

  /** Returns an offerer's offers that come after the given position in newest-first order. */
  @Query("select o from Offer o where o.offererId = :userId "
      + "and (o.createdAt < :createdAt or (o.createdAt = :createdAt and o.id < :id)) "
      + "order by o.createdAt desc, o.id desc")
  List<Offer> sentPageAfter(@Param("userId") UUID userId, @Param("createdAt") Instant createdAt,
      @Param("id") UUID id, Pageable page);

  /** Returns a recipient's newest offers. */
  @Query("select o from Offer o where o.recipientId = :userId order by o.createdAt desc, o.id desc")
  List<Offer> receivedFirstPage(@Param("userId") UUID userId, Pageable page);

  /** Returns a recipient's offers that come after the given position in newest-first order. */
  @Query("select o from Offer o where o.recipientId = :userId "
      + "and (o.createdAt < :createdAt or (o.createdAt = :createdAt and o.id < :id)) "
      + "order by o.createdAt desc, o.id desc")
  List<Offer> receivedPageAfter(@Param("userId") UUID userId, @Param("createdAt") Instant createdAt,
      @Param("id") UUID id, Pageable page);

  /** Deletes every offer where the user is the offerer or the recipient. */
  @Modifying
  @Query("delete from Offer o where o.offererId = :userId or o.recipientId = :userId")
  void deleteAllForUser(@Param("userId") UUID userId);
}
