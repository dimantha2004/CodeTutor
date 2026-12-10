-- CodeTutor initial schema (proposal §5.4).
-- Deleting a user cascades to all of their data: withdrawal and end-of-project deletion is one DELETE (§5.7).

-- The five skill categories (Table 7) and analyser severities (§5.3) never change: domains, not lookup tables.
CREATE DOMAIN skill_category AS text
    CHECK (VALUE IN ('READABILITY', 'ERROR_HANDLING', 'SECURITY', 'DESIGN', 'DUPLICATION'));
CREATE DOMAIN severity AS text
    CHECK (VALUE IN ('MINOR', 'MAJOR', 'CRITICAL'));
CREATE DOMAIN analyser AS text
    CHECK (VALUE IN ('PMD', 'CPD', 'ESLINT'));

-- A lecturer's class; the lecturer view only ever shows aggregates per class (§6.2).
CREATE TABLE classes (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name        text NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE users (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    role            text NOT NULL CHECK (role IN ('STUDENT', 'LECTURER')),
    display_name    text NOT NULL,
    github_user_id  bigint UNIQUE,                     -- set when a student links GitHub; no passwords stored (§6.4)
    class_id        bigint REFERENCES classes (id) ON DELETE SET NULL,
    created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON users (class_id);

-- Which lecturer(s) may see which class.
CREATE TABLE class_lecturers (
    class_id    bigint NOT NULL REFERENCES classes (id) ON DELETE CASCADE,
    lecturer_id bigint NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    PRIMARY KEY (class_id, lecturer_id)
);

-- Written informed consent, required before any repository is connected (§5.7).
CREATE TABLE consent_records (
    id                   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id              bigint NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    info_sheet_version   text NOT NULL,                -- which participant information sheet was agreed to
    given_at             timestamptz NOT NULL DEFAULT now(),
    withdrawn_at         timestamptz
);
CREATE INDEX ON consent_records (user_id);

CREATE TABLE repositories (
    id                  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id             bigint NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    github_repo_id      bigint NOT NULL UNIQUE,
    installation_id     bigint NOT NULL,              -- GitHub App installation, used for read-only access tokens
    full_name           text NOT NULL,                -- owner/name, never sent to the LLM (§5.4)
    created_at          timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ON repositories (user_id);

-- Only the commit metadata needed for scoring is kept (data minimisation, §5.7).
CREATE TABLE commits (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    repository_id   bigint NOT NULL REFERENCES repositories (id) ON DELETE CASCADE,
    sha             char(40) NOT NULL,
    committed_at    timestamptz NOT NULL,
    status          text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'ANALYSED', 'FAILED')),
    lines_of_code   integer CHECK (lines_of_code >= 0),   -- denominator of the issue density (§5.3)
    analysed_at     timestamptz,                          -- also used to cap commits analysed per day (§3.2)
    UNIQUE (repository_id, sha)
);
CREATE INDEX ON commits (repository_id, committed_at);
CREATE INDEX ON commits (status) WHERE status = 'PENDING';

-- Maintained rule -> category mapping (§5.2). Only enabled rules are reported: a curated subset (§1.2.2, R1).
CREATE TABLE rule_mappings (
    analyser    analyser NOT NULL,
    rule_id     text NOT NULL,
    category    skill_category NOT NULL,
    enabled     boolean NOT NULL DEFAULT true,
    PRIMARY KEY (analyser, rule_id)
);

-- One explanation per distinct (rule, category, anonymised fragment): generated once, cached, reused (§3.2, R4).
CREATE TABLE explanations (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    cache_key       char(64) NOT NULL UNIQUE,         -- SHA-256 of rule + category + anonymised fragment
    what_is_wrong   text NOT NULL,
    why_it_matters  text NOT NULL,
    how_to_avoid    text NOT NULL,
    model           text NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now()
);

-- Category is copied from the mapping at analysis time, so old scores stay explainable if the mapping changes.
CREATE TABLE issues (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    commit_id       bigint NOT NULL REFERENCES commits (id) ON DELETE CASCADE,
    analyser        analyser NOT NULL,
    rule_id         text NOT NULL,                    -- always shown with the explanation (§5.5)
    category        skill_category NOT NULL,
    severity        severity NOT NULL,
    file_path       text NOT NULL,
    start_line      integer NOT NULL,
    end_line        integer NOT NULL,
    message         text NOT NULL,                    -- raw analyser message, never shown without explanation
    explanation_id  bigint REFERENCES explanations (id)
);
CREATE INDEX ON issues (commit_id);

-- The skill-profile time series: student -> repository -> commit -> category (§5.4).
CREATE TABLE category_scores (
    commit_id   bigint NOT NULL REFERENCES commits (id) ON DELETE CASCADE,
    category    skill_category NOT NULL,
    score       numeric(5, 2) NOT NULL CHECK (score BETWEEN 0 AND 100),
    PRIMARY KEY (commit_id, category)
);

-- Starting mapping: proposal Appendix B, Table 9. Refined against the seeded test set in Sprint 3.
INSERT INTO rule_mappings (analyser, rule_id, category) VALUES
    ('PMD',    'ShortVariable',                           'READABILITY'),
    ('PMD',    'LongVariable',                            'READABILITY'),
    ('PMD',    'AvoidDeeplyNestedIfStmts',                'READABILITY'),
    ('ESLINT', 'camelcase',                               'READABILITY'),
    ('ESLINT', 'no-nested-ternary',                       'READABILITY'),
    ('PMD',    'EmptyCatchBlock',                         'ERROR_HANDLING'),
    ('PMD',    'AvoidCatchingGenericException',           'ERROR_HANDLING'),
    ('PMD',    'AvoidCatchingNPE',                        'ERROR_HANDLING'),
    ('ESLINT', 'no-empty',                                'ERROR_HANDLING'),
    ('ESLINT', '@typescript-eslint/no-floating-promises', 'ERROR_HANDLING'),
    ('ESLINT', 'prefer-promise-reject-errors',            'ERROR_HANDLING'),
    ('PMD',    'HardCodedCryptoKey',                      'SECURITY'),
    ('PMD',    'InsecureCryptoIv',                        'SECURITY'),
    ('ESLINT', 'no-eval',                                 'SECURITY'),
    ('ESLINT', 'no-implied-eval',                         'SECURITY'),
    ('ESLINT', 'react/no-danger',                         'SECURITY'),
    ('PMD',    'CyclomaticComplexity',                    'DESIGN'),
    ('PMD',    'GodClass',                                'DESIGN'),
    ('PMD',    'ExcessiveParameterList',                  'DESIGN'),
    ('PMD',    'TooManyMethods',                          'DESIGN'),
    ('ESLINT', 'complexity',                              'DESIGN'),
    ('ESLINT', 'max-params',                              'DESIGN'),
    ('ESLINT', 'max-lines-per-function',                  'DESIGN'),
    ('ESLINT', 'react/no-multi-comp',                     'DESIGN'),
    ('CPD',    'duplicate-block',                         'DUPLICATION'),
    ('ESLINT', 'no-duplicate-imports',                    'DUPLICATION');
