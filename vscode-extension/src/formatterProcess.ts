import * as cp from 'child_process';

export interface LineRange {
    /** 1-based, inclusive. */
    startLine: number;
    endLine: number;
}

export interface FormatRequest {
    jarPath: string;
    /** The file the CLI formats in place: the editor formats a temporary copy of the document. */
    fileToFormat: string;
    /** Real path of the document, so `.editorconfig` files next to it are found; absent for untitled documents. */
    realFilePath?: string;
    /** Existing IntelliJ code style XML; without it the CLI is told to use its defaults. */
    codeStylePath?: string;
    range?: LineRange;
}

/** The JVM options the formatter needs (the opened JDK packages) are in the jar manifest. */
export function buildJavaArguments(request: FormatRequest): string[] {
    const args = ['-jar', request.jarPath];
    if (request.realFilePath) {
        args.push('--editorconfig-for', request.realFilePath);
    }
    if (request.codeStylePath) {
        args.push('--style', request.codeStylePath);
    } else {
        // The CLI refuses to format without a style; this applies only when no .editorconfig section matches.
        args.push('--default-style');
    }
    if (request.range) {
        args.push('--lines', `${request.range.startLine}:${request.range.endLine}`);
    }
    args.push(request.fileToFormat);
    return args;
}

/** A formatter run that takes longer than this is hung (a normal run takes a few seconds). */
export const FORMAT_TIMEOUT_MS = 120_000;

export type ProcessResult =
    | { outcome: 'exited'; exitCode: number; stderr: string }
    /** The executable could not be started; `code` is the Node error code, for example ENOENT. */
    | { outcome: 'notStarted'; code: string | undefined; message: string }
    | { outcome: 'timedOut' }
    | { outcome: 'cancelled' };

/** Runs Java; `cancel` (the editor's cancellation) stops the process. */
export function runJava(javaPath: string, args: readonly string[], cancel?: AbortSignal): Promise<ProcessResult> {
    return new Promise((resolve) => {
        const child = cp.spawn(javaPath, args, { timeout: FORMAT_TIMEOUT_MS, signal: cancel });
        let stderr = '';
        child.stderr.on('data', (data) => {
            stderr += data.toString();
        });
        child.on('error', (error: NodeJS.ErrnoException) => {
            if (error.name !== 'AbortError') {
                resolve({ outcome: 'notStarted', code: error.code, message: error.message });
            }
        });
        child.on('close', (code, signal) => {
            if (cancel?.aborted) {
                resolve({ outcome: 'cancelled' });
            } else if (code === null && child.killed) {
                resolve({ outcome: 'timedOut' }); // the spawn timeout is the only other thing that kills it
            } else {
                // `code` is null when something else killed the JVM: that is a failure, not a success.
                resolve({ outcome: 'exited', exitCode: code ?? 1, stderr: stderr || `The formatter was stopped (${signal}).` });
            }
        });
    });
}

/**
 * The configured code style file must exist: a typo must not silently switch the formatter to the default style.
 * An empty setting means "no explicit style".
 */
export function requireExistingCodeStyle(configuredPath: string | undefined, exists: (file: string) => boolean): string | undefined {
    if (!configuredPath) {
        return undefined;
    }
    if (!exists(configuredPath)) {
        throw new Error(`intellijFormatter.codeStylePath points to a file that does not exist: ${configuredPath}`);
    }
    return configuredPath;
}

const REQUIRED_JAVA = 'Java 25 or newer';

/** Turns a failed run into a message that tells the user what to change. */
export function describeFailure(javaPath: string, result: Exclude<ProcessResult, { outcome: 'cancelled' }>): string {
    switch (result.outcome) {
        case 'notStarted':
            return result.code === 'ENOENT'
                ? `Java executable not found: ${javaPath}. Install ${REQUIRED_JAVA} and set intellijFormatter.javaPath.`
                : result.message;
        case 'timedOut':
            return `The formatter did not finish within ${FORMAT_TIMEOUT_MS / 1000} seconds and was stopped.`;
        case 'exited':
            // a class file newer than the JVM: the JVM's own error for a Java older than the jar needs
            return result.stderr.includes('UnsupportedClassVersionError')
                ? `${javaPath} is too old: the formatter needs ${REQUIRED_JAVA}. Set intellijFormatter.javaPath to a ${REQUIRED_JAVA} executable.`
                : result.stderr || 'Formatting failed';
    }
}

/**
 * The smallest run of whole lines whose replacement turns `original` into `formatted` (offsets into `original`).
 * The editor keeps the cursor, folding and undo history outside the reformatted lines. Whole lines, so an edit
 * never starts inside a `\r\n` or a surrogate pair.
 */
export function minimalEdit(original: string, formatted: string): { start: number; end: number; text: string } | undefined {
    if (original === formatted) {
        return undefined;
    }
    let prefix = 0;
    const shorter = Math.min(original.length, formatted.length);
    while (prefix < shorter && original[prefix] === formatted[prefix]) {
        prefix++;
    }
    const start = original.lastIndexOf('\n', prefix - 1) + 1;
    let suffix = 0;
    while (suffix < shorter - start
        && original[original.length - 1 - suffix] === formatted[formatted.length - 1 - suffix]) {
        suffix++;
    }
    // the common suffix starts at a line start: drop the partial line from it
    while (suffix > 0 && original[original.length - suffix - 1] !== '\n') {
        suffix--;
    }
    return { start, end: original.length - suffix, text: formatted.slice(start, formatted.length - suffix) };
}
