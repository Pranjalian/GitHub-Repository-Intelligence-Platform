-- Multi-user login (sign-up) and per-user ownership of analyzed repositories.

CREATE TABLE app_user (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    username      varchar(64)  NOT NULL,
    password_hash varchar(100) NOT NULL,
    is_admin      boolean      NOT NULL DEFAULT false,
    created_at    timestamptz  NOT NULL DEFAULT now()
);

-- Usernames are stored lower-case and compared case-insensitively.
CREATE UNIQUE INDEX uq_app_user_username ON app_user (lower(username));

-- NULL owner = the open, single-user mode (auth.enabled=false), where everything is shared.
ALTER TABLE repository ADD COLUMN owner_user_id uuid REFERENCES app_user (id) ON DELETE CASCADE;

-- A repository is unique per owner: two users analyzing the same GitHub repository get separate rows,
-- snapshots, runs and results (nothing is shared between users).
DROP INDEX uq_repository_identity;
CREATE UNIQUE INDEX uq_repository_identity_shared ON repository (host, lower(owner), lower(name))
    WHERE owner_user_id IS NULL;
CREATE UNIQUE INDEX uq_repository_identity_owned ON repository (owner_user_id, host, lower(owner), lower(name))
    WHERE owner_user_id IS NOT NULL;
CREATE INDEX idx_repository_owner_user ON repository (owner_user_id);
