ALTER TABLE users ADD COLUMN password_hash VARCHAR(255);
ALTER TABLE users ADD COLUMN role VARCHAR(50);

-- Normalize existing emails and backfill credentials/roles for legacy data migrated from V1/V2
UPDATE users
SET email = LOWER(TRIM(email));

UPDATE users
SET role = 'USER'
WHERE role IS NULL;

-- BCrypt hash of temporary legacy password (ChangeMe123!) so existing accounts remain usable
UPDATE users
SET password_hash = '$2a$10$.HyWCtAorWWoFOUqcaVXv.wO4Fmla3XGyKLUbOIx11DzesG17dwSe'
WHERE password_hash IS NULL;

ALTER TABLE users ALTER COLUMN role SET DEFAULT 'USER';
ALTER TABLE users ALTER COLUMN role SET NOT NULL;
ALTER TABLE users ALTER COLUMN password_hash SET NOT NULL;

ALTER TABLE users ADD CONSTRAINT chk_users_role CHECK (role IN ('USER', 'ADMIN'));
ALTER TABLE users ADD CONSTRAINT chk_users_email_lowercase CHECK (email = LOWER(TRIM(email)));
