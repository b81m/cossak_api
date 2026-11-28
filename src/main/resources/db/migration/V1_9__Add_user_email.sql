ALTER TABLE users
    ADD COLUMN email varchar(255),
    ADD CONSTRAINT uk_users_email UNIQUE (email);
