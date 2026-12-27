package app.swapr.trade.model;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** An offer of the offerer's items for the recipient's items. */
@Entity
@Table(name = "offers")
public class Offer {

  @Id
  private UUID id;

  @Column(name = "offerer_id")
  private UUID offererId;

  @Column(name = "recipient_id")
  private UUID recipientId;

  @Column(name = "listing_id")
  private UUID listingId;

  @Enumerated(EnumType.STRING)
  private OfferStatus status;

  @Column(name = "created_at")
  private Instant createdAt;

  @Column(name = "updated_at")
  private Instant updatedAt;

  @ElementCollection(fetch = FetchType.EAGER)
  @CollectionTable(name = "offer_items", joinColumns = @JoinColumn(name = "offer_id"))
  @OrderColumn(name = "position")
  private List<OfferItem> items = new ArrayList<>();

  /** Creates an empty offer for JPA. */
  protected Offer() {
  }

  /** Creates a pending offer; the target listing leads the requested items. */
  public static Offer pending(UUID id, UUID offererId, UUID recipientId, UUID listingId,
      List<UUID> offeredItemIds, List<UUID> additionalItemIds, Instant now) {
    Offer offer = new Offer();
    offer.id = id;
    offer.offererId = offererId;
    offer.recipientId = recipientId;
    offer.listingId = listingId;
    offer.status = OfferStatus.PENDING;
    offer.createdAt = now;
    offer.updatedAt = now;
    offeredItemIds.forEach(item -> offer.items.add(new OfferItem(item, OfferItemSide.OFFERED)));
    offer.items.add(new OfferItem(listingId, OfferItemSide.REQUESTED));
    additionalItemIds.forEach(item -> offer.items.add(new OfferItem(item, OfferItemSide.REQUESTED)));
    return offer;
  }

  /** Marks the offer withdrawn. */
  public void withdraw(Instant now) {
    status = OfferStatus.WITHDRAWN;
    updatedAt = now;
  }

  /** Marks the offer accepted. */
  public void accept(Instant now) {
    status = OfferStatus.ACCEPTED;
    updatedAt = now;
  }

  /** Marks the offer cancelled. */
  public void cancel(Instant now) {
    status = OfferStatus.CANCELLED;
    updatedAt = now;
  }

  /** Marks the offer invalid. */
  public void invalidate(Instant now) {
    status = OfferStatus.INVALID;
    updatedAt = now;
  }

  /** Marks the offer declined. */
  public void decline(Instant now) {
    status = OfferStatus.DECLINED;
    updatedAt = now;
  }

  /** Returns the offer ID. */
  public UUID id() {
    return id;
  }

  /** Returns the user who made the offer. */
  public UUID offererId() {
    return offererId;
  }

  /** Returns the owner of the target listing. */
  public UUID recipientId() {
    return recipientId;
  }

  /** Returns the target listing ID. */
  public UUID listingId() {
    return listingId;
  }

  /** Returns the status. */
  public OfferStatus status() {
    return status;
  }

  /** Returns when the offer was made. */
  public Instant createdAt() {
    return createdAt;
  }

  /** Returns when the offer last changed. */
  public Instant updatedAt() {
    return updatedAt;
  }

  /** Returns every item ID, in stored order. */
  public List<UUID> itemIds() {
    return items.stream().map(OfferItem::itemId).toList();
  }

  /** Returns the item IDs on one side, in stored order. */
  public List<UUID> itemIds(OfferItemSide side) {
    return items.stream().filter(item -> item.side() == side).map(OfferItem::itemId).toList();
  }
}
