CREATE TABLE institutions (
    id bigserial PRIMARY KEY,
    name varchar(150) NOT NULL,
    CONSTRAINT uk_institutions_name UNIQUE (name)
);

ALTER TABLE users
    ADD COLUMN institution_id bigint REFERENCES institutions(id) ON DELETE SET NULL;

CREATE INDEX ix_users_institution_id ON users (institution_id);
