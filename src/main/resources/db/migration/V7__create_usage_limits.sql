-- period_end is exclusive. The service must prevent overlapping periods
-- and atomically reserve/reconcile token usage.
CREATE TABLE ai_usage_limits (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    token_limit BIGINT NOT NULL CHECK (token_limit >= 0),
    used_tokens BIGINT NOT NULL DEFAULT 0 CHECK (used_tokens >= 0),
    reserved_tokens BIGINT NOT NULL DEFAULT 0 CHECK (reserved_tokens >= 0),
    PRIMARY KEY (user_id, period_start),
    CHECK (period_end > period_start)
);
