-- Students can register with email and password or sign in with Google or GitHub, and connect GitHub later.
-- Passwords are stored only as BCrypt hashes; Google and GitHub passwords never reach CodeTutor (§6.4).
-- Email is new personal data: shown on My data and deleted with the user on withdrawal (§5.7).
ALTER TABLE users
    ADD COLUMN email          text UNIQUE CHECK (email = lower(email)),
    ADD COLUMN password_hash  text,
    ADD COLUMN google_sub     text UNIQUE,                -- Google's stable account id
    ADD COLUMN github_login   text,                       -- shown as "connected as @login"
    ADD COLUMN failed_logins  integer NOT NULL DEFAULT 0,  -- wrong passwords in a row; 5 locks the account
    ADD COLUMN locked_until   timestamptz,
    ADD CONSTRAINT users_password_needs_email CHECK (password_hash IS NULL OR email IS NOT NULL);
