package app.swapr.trade.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.util.UUID;

/** One item in an offer, on the offered or the requested side. */
@Embeddable
public class OfferItem {

  @Column(name = "item_id")
  private UUID itemId;

  @Enumerated(EnumType.STRING)
  private OfferItemSide side;

  /** Creates an empty item for JPA. */
  protected OfferItem() {
  }

  /** Creates an item on the given side. */
  public OfferItem(UUID itemId, OfferItemSide side) {
    this.itemId = itemId;
    this.side = side;
  }

  /** Returns the item's listing ID. */
  public UUID itemId() {
    return itemId;
  }

  /** Returns the side the item is on. */
  public OfferItemSide side() {
    return side;
  }
}
