-- Add authentication credentials and role columns.
-- Legacy users migrated from V1/V2 keep password_hash = NULL (login disabled)
-- until an administrator provisions an individual password via PUT /users/{id}/password.
ALTER TABLE users ADD COLUMN password_hash VARCHAR(255);
ALTER TABLE users ADD COLUMN role VARCHAR(50);

UPDATE users
SET role = 'USER'
WHERE role IS NULL;

-- Step 1: Deterministically disambiguate legacy emails that collide after case-insensitive normalization
-- (e.g., 'Alice@example.com' and 'alice@example.com' created under V1 case-sensitive UNIQUE),
-- guarding against both pre-existing '+legacy' suffixes and VARCHAR(255) length limits.
DO $$
DECLARE
    rec RECORD;
    local_part TEXT;
    domain_part TEXT;
    at_pos INT;
    suffix TEXT;
    candidate TEXT;
    counter INT;
BEGIN
    FOR rec IN
        SELECT id, normalized_email
        FROM (
            SELECT id,
                   LOWER(TRIM(email)) AS normalized_email,
                   ROW_NUMBER() OVER (PARTITION BY LOWER(TRIM(email)) ORDER BY id ASC) AS rn
            FROM users
        ) ranked
        WHERE rn > 1
        ORDER BY id ASC
    LOOP
        at_pos := POSITION('@' IN rec.normalized_email);
        counter := 0;
        LOOP
            suffix := CASE
                WHEN counter = 0 THEN '+legacy' || rec.id
                ELSE '+legacy' || rec.id || '_' || counter
            END;
            IF at_pos > 1 THEN
                domain_part := SUBSTRING(rec.normalized_email FROM at_pos);
                local_part := LEFT(
                    SUBSTRING(rec.normalized_email FROM 1 FOR at_pos - 1),
                    GREATEST(1, 255 - LENGTH(domain_part) - LENGTH(suffix))
                );
                candidate := local_part || suffix || domain_part;
            ELSE
                candidate := LEFT(rec.normalized_email, GREATEST(1, 255 - LENGTH(suffix))) || suffix;
            END IF;

            EXIT WHEN NOT EXISTS (
                SELECT 1 FROM users WHERE LOWER(TRIM(email)) = candidate AND id <> rec.id
            );
            counter := counter + 1;
        END LOOP;

        UPDATE users SET email = candidate WHERE id = rec.id;
    END LOOP;
END $$;

-- Step 2: Normalize remaining legacy emails to trimmed lowercase
UPDATE users
SET email = LOWER(TRIM(email))
WHERE email <> LOWER(TRIM(email));

ALTER TABLE users ALTER COLUMN role SET DEFAULT 'USER';
ALTER TABLE users ALTER COLUMN role SET NOT NULL;

ALTER TABLE users ADD CONSTRAINT chk_users_role CHECK (role IN ('USER', 'ADMIN'));
ALTER TABLE users ADD CONSTRAINT chk_users_email_lowercase CHECK (email = LOWER(TRIM(email)));
CREATE UNIQUE INDEX uq_users_email_lower ON users (LOWER(email));
