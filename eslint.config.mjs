import js from '@eslint/js';
import globals from 'globals';

export default [
    js.configs.recommended,
    {
        // Mã chạy trên trình duyệt: script thường (không phải module), giao tiếp qua window.storeApi/storeTrack/storeToast.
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
            // Chỉ xét biến bị gán lại sau await; gán thuộc tính DOM trong finally là mẫu bình thường.
            'require-atomic-updates': ['error', {allowProperties: true}],
            curly: ['error', 'multi-line'],
        },
    },
    {
        files: ['src/test/js/**/*.cjs'],
        languageOptions: {ecmaVersion: 2023, sourceType: 'commonjs', globals: globals.node},
    },
];
