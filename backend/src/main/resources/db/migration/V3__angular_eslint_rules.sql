-- Sprint 3: the angular-eslint rule set named in the proposal (Table 2, Table 4), curated to rules that fit
-- the five categories, plus Angular's counterpart of react/no-danger. no-restricted-syntax is configured in
-- backend/eslint/eslint.config.js for one pattern only: DomSanitizer.bypassSecurityTrust*().
INSERT INTO rule_mappings (analyser, rule_id, category) VALUES
    ('ESLINT', '@angular-eslint/no-empty-lifecycle-method',            'READABILITY'),
    ('ESLINT', '@angular-eslint/template/no-negated-async',            'READABILITY'),
    ('ESLINT', '@angular-eslint/no-async-lifecycle-method',            'ERROR_HANDLING'),
    ('ESLINT', 'no-restricted-syntax',                                 'SECURITY'),
    ('ESLINT', '@angular-eslint/template/cyclomatic-complexity',       'DESIGN'),
    ('ESLINT', '@angular-eslint/template/conditional-complexity',      'DESIGN');
