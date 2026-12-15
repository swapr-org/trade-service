CREATE TABLE offers (
    id UUID PRIMARY KEY,
    offerer_id UUID NOT NULL,
    recipient_id UUID NOT NULL,
    listing_id UUID NOT NULL,
    status TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE offer_items (
    offer_id UUID NOT NULL REFERENCES offers (id) ON DELETE CASCADE,
    item_id UUID NOT NULL,
    side TEXT NOT NULL,
    position INT NOT NULL,
    PRIMARY KEY (offer_id, position)
);

CREATE UNIQUE INDEX offers_one_pending_per_listing ON offers (offerer_id, listing_id) WHERE status = 'PENDING';
CREATE INDEX offers_offerer_page ON offers (offerer_id, created_at, id);
CREATE INDEX offers_recipient_page ON offers (recipient_id, created_at, id);
CREATE INDEX offer_items_item_id ON offer_items (item_id);
