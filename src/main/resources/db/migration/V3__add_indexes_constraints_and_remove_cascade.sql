ALTER TABLE memberships DROP CONSTRAINT IF EXISTS memberships_client_id_fkey;
ALTER TABLE memberships ADD CONSTRAINT fk_memberships_client FOREIGN KEY (client_id) REFERENCES clients(id);

CREATE INDEX idx_memberships_client_id ON memberships(client_id);

ALTER TABLE visits DROP CONSTRAINT IF EXISTS visits_client_id_fkey;
ALTER TABLE visits ADD CONSTRAINT fk_visits_client FOREIGN KEY (client_id) REFERENCES clients(id);

ALTER TABLE visits DROP CONSTRAINT IF EXISTS visits_membership_id_fkey;
ALTER TABLE visits ADD CONSTRAINT fk_visits_membership FOREIGN KEY (membership_id) REFERENCES memberships(id);

UPDATE visits SET locker_number = 'UNKNOWN' WHERE locker_number IS NULL;
ALTER TABLE visits ALTER COLUMN locker_number SET NOT NULL;

ALTER TABLE visits ADD COLUMN active_locker VARCHAR(20);
ALTER TABLE visits ADD COLUMN active_client_id BIGINT;

UPDATE visits
SET active_locker = locker_number,
    active_client_id = client_id
WHERE status = 'IN_PROGRESS';

ALTER TABLE visits ADD CONSTRAINT uq_visits_active_locker UNIQUE (active_locker);
ALTER TABLE visits ADD CONSTRAINT uq_visits_active_client_id UNIQUE (active_client_id);

CREATE INDEX idx_visits_client_id ON visits(client_id);
CREATE INDEX idx_visits_membership_id ON visits(membership_id);
CREATE INDEX idx_visits_status ON visits(status);
