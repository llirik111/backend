CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    username VARCHAR(100) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(30) NOT NULL DEFAULT 'USER',
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE clients ADD COLUMN owner_id BIGINT;
ALTER TABLE clients ADD CONSTRAINT fk_clients_owner FOREIGN KEY (owner_id) REFERENCES users(id);
CREATE INDEX idx_clients_owner_id ON clients(owner_id);

CREATE TABLE locker_allocator (
    id INTEGER PRIMARY KEY
);
INSERT INTO locker_allocator (id) VALUES (1);
