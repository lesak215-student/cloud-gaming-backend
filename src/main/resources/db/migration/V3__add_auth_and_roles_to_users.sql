-- Add authentication credentials and role columns.
-- Legacy users migrated from V1/V2 keep password_hash = NULL (login disabled)
-- until an administrator provisions an individual password via PUT /users/{id}/password.
ALTER TABLE users ADD COLUMN password_hash VARCHAR(255);
ALTER TABLE users ADD COLUMN role VARCHAR(50);

UPDATE users
SET role = 'USER'
WHERE role IS NULL;

-- Step 1: Deterministically disambiguate legacy emails that collide after case-insensitive normalization
-- (e.g., 'Alice@example.com' and 'alice@example.com' created under V1 case-sensitive UNIQUE).
WITH ranked AS (
    SELECT id,
           LOWER(TRIM(email)) AS normalized_email,
           ROW_NUMBER() OVER (PARTITION BY LOWER(TRIM(email)) ORDER BY id ASC) AS rn
    FROM users
)
UPDATE users u
SET email = CASE
    WHEN POSITION('@' IN r.normalized_email) > 1 THEN
        SUBSTRING(r.normalized_email FROM 1 FOR POSITION('@' IN r.normalized_email) - 1)
        || '+legacy' || u.id
        || SUBSTRING(r.normalized_email FROM POSITION('@' IN r.normalized_email))
    ELSE r.normalized_email || '+legacy' || u.id
END
FROM ranked r
WHERE u.id = r.id
  AND r.rn > 1;

-- Step 2: Normalize remaining legacy emails to trimmed lowercase
UPDATE users
SET email = LOWER(TRIM(email))
WHERE email <> LOWER(TRIM(email));

ALTER TABLE users ALTER COLUMN role SET DEFAULT 'USER';
ALTER TABLE users ALTER COLUMN role SET NOT NULL;

ALTER TABLE users ADD CONSTRAINT chk_users_role CHECK (role IN ('USER', 'ADMIN'));
ALTER TABLE users ADD CONSTRAINT chk_users_email_lowercase CHECK (email = LOWER(TRIM(email)));
CREATE UNIQUE INDEX uq_users_email_lower ON users (LOWER(email));
