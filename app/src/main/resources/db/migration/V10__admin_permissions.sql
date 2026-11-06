ALTER TABLE users ADD COLUMN admin_role VARCHAR(12) NOT NULL DEFAULT 'NONE';
UPDATE users SET admin_role = 'SUPER' WHERE role = 'ADMIN';
ALTER TABLE users ADD CONSTRAINT ck_users_admin_role CHECK (
    (role = 'USER' AND admin_role = 'NONE') OR
    (role = 'ADMIN' AND admin_role IN ('REVIEWER', 'SUPPORT', 'SUPER'))
);
