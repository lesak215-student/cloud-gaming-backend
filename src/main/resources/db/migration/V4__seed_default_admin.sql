-- Seed default administrator account (email: admin@cloudgaming.local, password: Admin123!)
INSERT INTO users (name, email, subscription_tier, password_hash, role)
SELECT 'System Admin',
       'admin@cloudgaming.local',
       'PREMIUM',
       '$2a$10$pAGSB9QbKQmZ5zyhv6rgnez5321ybhru/jJiOA6dfCPiGBvTP0RgK',
       'ADMIN'
WHERE NOT EXISTS (
    SELECT 1 FROM users WHERE email = 'admin@cloudgaming.local'
);
