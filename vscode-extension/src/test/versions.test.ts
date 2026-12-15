import { test } from 'node:test';
import * as assert from 'node:assert';
import * as fs from 'fs';
import * as path from 'path';

// out/test/versions.test.js -> repository root
const repositoryRoot = path.resolve(__dirname, '..', '..', '..');

test('the extension version is the formatter version in gradle.properties', () => {
    const gradleVersion = /^version=(.+)$/m.exec(fs.readFileSync(path.join(repositoryRoot, 'gradle.properties'), 'utf8'));
    const extensionVersion = JSON.parse(fs.readFileSync(path.join(repositoryRoot, 'vscode-extension', 'package.json'), 'utf8')).version;
    assert.strictEqual(gradleVersion?.[1].trim(), extensionVersion);
});

test('the Claude Code plugin and its marketplace entry carry the same version', () => {
    const gradleVersion = /^version=(.+)$/m.exec(fs.readFileSync(path.join(repositoryRoot, 'gradle.properties'), 'utf8'))?.[1].trim();
    const plugin = JSON.parse(fs.readFileSync(path.join(repositoryRoot, 'agents', '.claude-plugin', 'plugin.json'), 'utf8'));
    const marketplace = JSON.parse(fs.readFileSync(path.join(repositoryRoot, '.claude-plugin', 'marketplace.json'), 'utf8'));
    assert.strictEqual(plugin.version, gradleVersion);
    assert.deepStrictEqual(marketplace.plugins.map((entry: { version: string }) => entry.version), [gradleVersion]);
});
