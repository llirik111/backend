CREATE TABLE visits (
    id BIGSERIAL PRIMARY KEY,
    client_id BIGINT NOT NULL REFERENCES clients(id),
    membership_id BIGINT NOT NULL REFERENCES memberships(id),
    entry_time TIMESTAMP NOT NULL,
    exit_time TIMESTAMP,
    status VARCHAR(50) NOT NULL DEFAULT 'IN_PROGRESS',
    locker_number VARCHAR(20) NOT NULL,
    active_locker VARCHAR(20) UNIQUE,
    active_client_id BIGINT UNIQUE
);

CREATE INDEX idx_visits_client_id ON visits(client_id);
CREATE INDEX idx_visits_membership_id ON visits(membership_id);
CREATE INDEX idx_visits_status ON visits(status);

ALTER TABLE clients ADD COLUMN preferred_locker VARCHAR(20);
