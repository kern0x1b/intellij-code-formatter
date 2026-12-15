import { test } from 'node:test';
import * as assert from 'node:assert';
import { isFormattableFile } from '../languages';
import { buildJavaArguments, describeFailure, minimalEdit, requireExistingCodeStyle, runJava } from '../formatterProcess';

const base = { jarPath: '/ext/idea-format.jar', fileToFormat: '/tmp/x/source.java' };

test('formats the temporary copy and looks up .editorconfig from the real file', () => {
    const args = buildJavaArguments({ ...base, realFilePath: '/work/A.java' });
    assert.deepStrictEqual(args, [
        '-jar', '/ext/idea-format.jar', '--editorconfig-for', '/work/A.java', '--default-style', '/tmp/x/source.java'
    ]);
});

test('an explicit code style replaces --default-style', () => {
    const args = buildJavaArguments({ ...base, codeStylePath: '/style.xml' });
    assert.ok(args.includes('--style') && !args.includes('--default-style'));
    assert.strictEqual(args[args.indexOf('--style') + 1], '/style.xml');
});

test('a range becomes --lines start:end and the file stays last', () => {
    const args = buildJavaArguments({ ...base, range: { startLine: 3, endLine: 9 } });
    assert.strictEqual(args[args.indexOf('--lines') + 1], '3:9');
    assert.strictEqual(args[args.length - 1], base.fileToFormat);
});

test('untitled documents pass no --editorconfig-for', () => {
    assert.ok(!buildJavaArguments(base).includes('--editorconfig-for'));
});

test('a process that cannot start reports the error code', async () => {
    const result = await runJava('/definitely/not/java', []);
    assert.deepStrictEqual(result.outcome === 'notStarted' && result.code, 'ENOENT');
});

test('a process killed by a signal is a failure, not a success', async () => {
    const result = await runJava(process.execPath, ['-e', 'process.kill(process.pid, "SIGKILL")']);
    assert.ok(result.outcome === 'exited' && result.exitCode !== 0);
});

test('a cancelled run stops the process and reports the cancellation', async () => {
    const cancel = new AbortController();
    const run = runJava(process.execPath, ['-e', 'setTimeout(() => {}, 60_000)'], cancel.signal);
    cancel.abort();
    assert.deepStrictEqual(await run, { outcome: 'cancelled' });
});

test('an empty code style setting means no explicit style', () => {
    assert.strictEqual(requireExistingCodeStyle(undefined, () => false), undefined);
    assert.strictEqual(requireExistingCodeStyle('', () => false), undefined);
});

test('an existing code style file is passed on', () => {
    assert.strictEqual(requireExistingCodeStyle('/style.xml', (file) => file === '/style.xml'), '/style.xml');
});

test('a code style file that does not exist is an error naming the setting and the path', () => {
    assert.throws(() => requireExistingCodeStyle('/missing/style.xml', () => false),
        /intellijFormatter\.codeStylePath.*does not exist: \/missing\/style\.xml/);
});

test('a missing Java executable is reported with the setting to change', () => {
    const message = describeFailure('/opt/java', { outcome: 'notStarted', code: 'ENOENT', message: 'spawn /opt/java ENOENT' });
    assert.match(message, /Java executable not found: \/opt\/java/);
    assert.match(message, /intellijFormatter\.javaPath/);
});

test('a Java older than 25 is reported as too old', () => {
    const stderr = 'Exception in thread "main" java.lang.UnsupportedClassVersionError: X has been compiled by a more recent version';
    assert.match(describeFailure('java', { outcome: 'exited', exitCode: 1, stderr }), /needs Java 25 or newer/);
});

test('any other failure keeps the formatter message', () => {
    assert.strictEqual(describeFailure('java', { outcome: 'exited', exitCode: 2, stderr: 'syntax error' }), 'syntax error');
    assert.strictEqual(describeFailure('java', { outcome: 'exited', exitCode: 2, stderr: '' }), 'Formatting failed');
});

test('a hung run is reported with the timeout', () => {
    assert.match(describeFailure('java', { outcome: 'timedOut' }), /did not finish within 120 seconds/);
});

const apply = (original: string, formatted: string) => {
    const edit = minimalEdit(original, formatted);
    assert.ok(edit);
    assert.ok(edit.start === 0 || original[edit.start - 1] === '\n', 'starts at a line start');
    assert.ok(edit.end === original.length || original[edit.end - 1] === '\n', 'ends after a line end');
    return original.slice(0, edit.start) + edit.text + original.slice(edit.end);
};

test('the edit replaces only the changed lines', () => {
    const original = 'a\nb  =  1\nc\n';
    const edit = minimalEdit(original, 'a\nb = 1\nc\n');
    assert.deepStrictEqual(edit, { start: 2, end: 10, text: 'b = 1\n' });
});

test('the edit reproduces the formatted text in every shape of change', () => {
    const cases: [string, string][] = [
        ['x', 'y'], ['', 'a\n'], ['a\n', ''], ['a\r\nb\r\n', 'a\r\n b\r\n'], ['a\nb\n', 'a\nb\nc\n'],
        ['a\nb\n', 'b\n'], ['aa\naa\n', 'aa\n\naa\n'], ['\ud83d\ude00 x\n', '\ud83d\ude00x\n'], ['a\n\n\nb', 'a\n\nb'],
    ];
    for (const [original, formatted] of cases) {
        assert.strictEqual(apply(original, formatted), formatted, JSON.stringify([original, formatted]));
    }
});

test('no edit when nothing changed', () => {
    assert.strictEqual(minimalEdit('a\n', 'a\n'), undefined);
});

test('the properties language does not take .editorconfig, .gitconfig or .conf files', () => {
    assert.strictEqual(isFormattableFile('properties', 'app.properties'), true);
    assert.strictEqual(isFormattableFile('properties', '.editorconfig'), false);
    assert.strictEqual(isFormattableFile('properties', '.gitconfig'), false);
    assert.strictEqual(isFormattableFile('java', 'A.java'), true);
    assert.strictEqual(isFormattableFile('kotlin', 'A.kt'), true);
    assert.strictEqual(isFormattableFile('groovy', 'A.groovy'), false);
});
