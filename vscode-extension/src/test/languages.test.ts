import { test } from 'node:test';
import * as assert from 'node:assert';
import * as fs from 'fs';
import * as path from 'path';
import { FILE_EXTENSION_BY_LANGUAGE, isSupportedLanguage, SUPPORTED_LANGUAGES } from '../languages';

// out/test/languages.test.js -> the extension folder
const manifest = JSON.parse(fs.readFileSync(path.resolve(__dirname, '..', '..', 'package.json'), 'utf8'));

test('Groovy and Gradle are not offered: the formatter cannot format them', () => {
    for (const language of ['groovy', 'gradle', 'gradle-kotlin-dsl']) {
        assert.strictEqual(isSupportedLanguage(language), false, language);
    }
});

test('every supported language has a file extension', () => {
    assert.deepStrictEqual([...SUPPORTED_LANGUAGES], ['java', 'kotlin', 'xml', 'html', 'json', 'yaml', 'properties']);
    for (const language of SUPPORTED_LANGUAGES) {
        assert.match(FILE_EXTENSION_BY_LANGUAGE[language], /^\.\w+$/);
    }
});

test('package.json activates, offers a setting and is the default formatter for exactly the supported languages', () => {
    const languages = [...SUPPORTED_LANGUAGES].sort();
    const activated = manifest.activationEvents.map((event: string) => event.replace(/^onLanguage:/, '')).sort();
    const settings = Object.keys(manifest.contributes.configuration.properties)
        .filter((key) => key.startsWith('intellijFormatter.languages.'))
        .map((key) => key.replace('intellijFormatter.languages.', '')).sort();
    const defaults = Object.keys(manifest.contributes.configurationDefaults).map((key) => key.slice(1, -1)).sort();
    assert.deepStrictEqual(activated, languages);
    assert.deepStrictEqual(settings, languages);
    assert.deepStrictEqual(defaults, languages);
});

test('inherited object keys are not languages', () => {
    assert.strictEqual(isSupportedLanguage('toString'), false);
});
