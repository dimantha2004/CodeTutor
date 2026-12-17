-- Sprint 4: the anonymised code around each issue, which is sent to the LLM for its explanation (§5.2).
-- It is captured during analysis because the source files are deleted straight afterwards (§6.4). Only these
-- few lines are kept, never whole files (§5.7), and identities are stripped before they are stored (§5.4).
ALTER TABLE issues ADD COLUMN fragment text;
