-- Performance indexes
CREATE INDEX idx_orders_customer ON orders(customer_id);
CREATE INDEX idx_orders_brigade ON orders(brigade_id);
CREATE INDEX idx_orders_status ON orders(status);
CREATE INDEX idx_milestones_order ON milestones(order_id);
CREATE INDEX idx_milestones_status ON milestones(status);
CREATE INDEX idx_milestones_auto_confirm ON milestones(auto_confirm_at)
    WHERE status = 'SUBMITTED';
CREATE INDEX idx_escrow_order ON escrow_transactions(order_id);
CREATE INDEX idx_escrow_idempotency ON escrow_transactions(idempotency_key);
CREATE INDEX idx_disputes_order ON disputes(order_id);
CREATE INDEX idx_brigade_profiles_verified ON brigade_profiles(is_verified);
CREATE INDEX idx_brigade_profiles_user ON brigade_profiles(user_id);
CREATE INDEX idx_reviews_reviewee ON reviews(reviewee_id);
CREATE INDEX idx_reviews_order ON reviews(order_id);
CREATE INDEX idx_refresh_tokens_user ON refresh_tokens(user_id);
CREATE INDEX idx_refresh_tokens_hash ON refresh_tokens(token_hash);
CREATE INDEX idx_dispute_messages_dispute ON dispute_messages(dispute_id);
