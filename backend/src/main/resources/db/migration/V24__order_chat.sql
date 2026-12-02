CREATE TABLE order_messages (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id    UUID NOT NULL REFERENCES orders(id),
    brigade_id  UUID NOT NULL REFERENCES users(id),
    sender_id   UUID NOT NULL REFERENCES users(id),
    text        TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_order_messages_thread ON order_messages(order_id, brigade_id, created_at, id);

CREATE TABLE order_message_attachments (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    message_id    UUID NOT NULL REFERENCES order_messages(id) ON DELETE CASCADE,
    object_key    VARCHAR(512) NOT NULL,
    content_type  VARCHAR(100) NOT NULL,
    size_bytes    BIGINT NOT NULL,
    original_name VARCHAR(255),
    position      SMALLINT NOT NULL
);
CREATE INDEX idx_order_message_attachments_message ON order_message_attachments(message_id);

CREATE TABLE order_chat_reads (
    order_id     UUID NOT NULL REFERENCES orders(id),
    user_id      UUID NOT NULL REFERENCES users(id),
    last_read_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (order_id, user_id)
);
