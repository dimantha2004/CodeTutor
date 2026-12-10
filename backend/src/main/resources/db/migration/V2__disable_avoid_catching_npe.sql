-- PMD 7.30: AvoidCatchingGenericException also reports caught NullPointerException,
-- so AvoidCatchingNPE double-counts the same issue. It is deprecated and removed in PMD 8.
UPDATE rule_mappings SET enabled = false WHERE analyser = 'PMD' AND rule_id = 'AvoidCatchingNPE';
