import js from '@eslint/js';
import globals from 'globals';

export default [
    js.configs.recommended,
    {
        files: ['src/main/resources/static/js/**/*.js'],
        languageOptions: {ecmaVersion: 2023, sourceType: 'script', globals: globals.browser},
        rules: {
            strict: ['error', 'global'],
            eqeqeq: ['error', 'always', {null: 'ignore'}],
            'no-var': 'error',
            'prefer-const': 'error',
            'no-shadow': 'error',
            'no-implicit-globals': 'error',
            'no-unused-vars': ['error', {args: 'after-used', caughtErrors: 'none', ignoreRestSiblings: true}],
            'no-return-await': 'error',
            'require-atomic-updates': ['error', {allowProperties: true}],
            curly: ['error', 'multi-line'],
            'no-empty': ['error', {allowEmptyCatch: true}],
        },
    },
    {
        files: ['src/test/js/**/*.cjs'],
        languageOptions: {ecmaVersion: 2023, sourceType: 'commonjs', globals: globals.node},
    },
];
