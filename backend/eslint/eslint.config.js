// CodeTutor's fixed ESLint configuration (proposal 5.7, 6.4): only the rules mapped in rule_mappings
// (proposal App. B). Configuration files inside student repositories are never used.
// Every rule is "error" (Major), like the priority-3 PMD rules; thresholds are starting values for Sprint 3 tuning.
// Install with `npm ci` in this folder; EslintRunner runs it with the repository being analysed as the working directory.
import react from 'eslint-plugin-react'
import tseslint from 'typescript-eslint'

export default [
  {
    files: ['**/*.{ts,tsx,js,jsx}'],
    languageOptions: {
      // no-implied-eval only checks timers it knows are globals.
      globals: { setTimeout: 'readonly', setInterval: 'readonly', execScript: 'readonly', window: 'readonly', self: 'readonly', global: 'readonly' },
      parser: tseslint.parser,
      parserOptions: {
        // A tsconfig.json written by CodeTutor for each analysis, never the repository's own.
        project: process.env.CODETUTOR_TSCONFIG,
        ecmaFeatures: { jsx: true },
      },
    },
    plugins: { '@typescript-eslint': tseslint.plugin, react },
    settings: { react: { version: '19.0' } },
    linterOptions: { noInlineConfig: true, reportUnusedDisableDirectives: 'off' },
    rules: {
      // Readability
      camelcase: ['error', { properties: 'never' }],
      'no-nested-ternary': 'error',
      // Error handling
      'no-empty': 'error',
      '@typescript-eslint/no-floating-promises': 'error',
      'prefer-promise-reject-errors': 'error',
      // Security
      'no-eval': 'error',
      'no-implied-eval': 'error',
      'react/no-danger': 'error',
      // Design
      complexity: ['error', 10],
      'max-params': ['error', 4],
      'max-lines-per-function': ['error', { max: 60, skipBlankLines: true, skipComments: true }],
      'react/no-multi-comp': 'error',
      // Duplication
      // Sprint 3 tuning: `import type` next to a value import from the same module is normal TypeScript.
      'no-duplicate-imports': ['error', { allowSeparateTypeImports: true }],
    },
  },
  {
    // Test suites are long describe() callbacks by nature; scoring them as long functions penalises testing.
    files: ['**/*.{spec,test}.{ts,tsx,js,jsx}', '**/__tests__/**/*.{ts,tsx,js,jsx}'],
    rules: { 'max-lines-per-function': 'off' },
  },
]
