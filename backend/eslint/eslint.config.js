// CodeTutor's fixed ESLint configuration (proposal 5.7, 6.4): only the rules mapped in rule_mappings
// (proposal App. B). Configuration files inside student repositories are never used.
// Every rule is "error" (Major), like the priority-3 PMD rules; thresholds are starting values for Sprint 3 tuning.
// Install with `npm ci` in this folder; EslintRunner runs it with the repository being analysed as the working directory.
import angular from '@angular-eslint/eslint-plugin'
import angularTemplate from '@angular-eslint/eslint-plugin-template'
import angularTemplateParser from '@angular-eslint/template-parser'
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
    plugins: { '@typescript-eslint': tseslint.plugin, react, '@angular-eslint': angular },
    settings: { react: { version: '19.0' } },
    linterOptions: { noInlineConfig: true, reportUnusedDisableDirectives: 'off' },
    rules: {
      // Readability
      camelcase: ['error', { properties: 'never' }],
      'no-nested-ternary': 'error',
      '@angular-eslint/no-empty-lifecycle-method': 'error',
      // Error handling
      'no-empty': 'error',
      '@typescript-eslint/no-floating-promises': 'error',
      'prefer-promise-reject-errors': 'error',
      '@angular-eslint/no-async-lifecycle-method': 'error',
      // Security
      'no-eval': 'error',
      'no-implied-eval': 'error',
      'react/no-danger': 'error',
      // Angular's counterpart of react/no-danger: switching off its built-in sanitising.
      'no-restricted-syntax': ['error', {
        selector: "CallExpression[callee.property.name=/^bypassSecurityTrust(Html|Script|Style|Url|ResourceUrl)$/]",
        message: 'Bypassing Angular sanitisation can allow cross-site scripting.',
      }],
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
    // Angular inline templates (`template:` in @Component) are linted as templates too.
    files: ['**/*.ts'],
    processor: angularTemplate.processors['extract-inline-html'],
  },
  {
    // Angular component templates: .component.html files, and inline templates, which the processor above
    // names inline-template-<file>-<n>.component.html. Other HTML (index.html, docs) is never linted.
    files: ['**/*.component.html'],
    languageOptions: { parser: angularTemplateParser },
    plugins: { '@angular-eslint/template': angularTemplate },
    linterOptions: { noInlineConfig: true, reportUnusedDisableDirectives: 'off' },
    rules: {
      // Readability
      '@angular-eslint/template/no-negated-async': 'error',
      // Design
      // Measured over a whole template, so the same limit as function complexity, not the default 5
      // (which flagged ordinary page templates in RealWorld Angular).
      '@angular-eslint/template/cyclomatic-complexity': ['error', { maxComplexity: 10 }],
      '@angular-eslint/template/conditional-complexity': 'error',
    },
  },
  {
    // Test suites are long describe() callbacks by nature; scoring them as long functions penalises testing.
    files: ['**/*.{spec,test}.{ts,tsx,js,jsx}', '**/__tests__/**/*.{ts,tsx,js,jsx}'],
    rules: { 'max-lines-per-function': 'off' },
  },
]
