#!/usr/bin/env node
/**
 * Checks every Mermaid diagram in topic content with the same parser the app
 * uses before drawing one (`mermaid.parse` in shell/MermaidBlock.tsx). A diagram
 * that fails it is shown to the learner as raw source, and nothing else notices:
 * the app falls back silently, and the contract tests do not parse diagrams.
 *
 *   node scripts/check-mermaid.mjs [--json] <file-or-dir>...
 *
 * Without paths it walks ../topics. It reads `*.md` (fenced ```mermaid blocks)
 * and `*.json` (lessons: every string value; a value under a "mermaid" key is a
 * diagram as a whole, any other may hold fenced blocks). Directories are walked
 * recursively, skipping node_modules and dot-folders.
 *
 * Exit code 0 when every diagram parses, 1 when one does not, 2 on bad usage.
 * --json prints one JSON array of {file, where, error, source} instead of text;
 * that is what the backend's generators read.
 */
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { dirname, join, relative, resolve } from 'node:path';
import { createRequire } from 'node:module';
import { fileURLToPath, pathToFileURL } from 'node:url';

// Without a DOM, DOMPurify is an empty shell, and mermaid calls it while parsing
// labels of most diagram types. Parsing is all this script does, nothing is ever
// inserted into a page, so a pass-through is enough. It has to patch the copy
// MERMAID imports (it may carry its own, nested one) in its ESM build (a separate
// instance from the CJS one), and before mermaid is loaded.
// require.resolve gives the CJS build (dist/purify.cjs.js); the ESM one sits next to it.
const fromMermaid = createRequire(createRequire(import.meta.url).resolve('mermaid'));
const purifyDist = dirname(fromMermaid.resolve('dompurify'));
const { default: DOMPurify } = await import(pathToFileURL(join(purifyDist, 'purify.es.mjs')).href);
if (typeof DOMPurify.sanitize !== 'function') {
  Object.assign(DOMPurify, {
    sanitize: (s) => String(s),
    addHook: () => {},
    removeHook: () => {},
    removeHooks: () => {},
    removeAllHooks: () => {},
    setConfig: () => {},
    clearConfig: () => {},
  });
}
const { default: mermaid } = await import('mermaid');

const here = dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const json = args.includes('--json');
const paths = args.filter((a) => a !== '--json');
if (paths.some((p) => p.startsWith('--'))) {
  console.error('usage: check-mermaid.mjs [--json] <file-or-dir>...');
  process.exit(2);
}
const roots = paths.length ? paths.map((p) => resolve(p)) : [resolve(here, '../../topics')];

const FENCE = /^[ \t]*```mermaid[^\n]*\n([\s\S]*?)^[ \t]*```/gm;

function* files(path) {
  const st = statSync(path);
  if (st.isFile()) {
    if (/\.(md|json)$/i.test(path)) yield path;
    return;
  }
  for (const name of readdirSync(path)) {
    if (name.startsWith('.') || name === 'node_modules') continue;
    yield* files(join(path, name));
  }
}

/** Fenced blocks of one Markdown text, with the 1-based line each starts on. */
function* fenced(text) {
  for (const m of text.matchAll(FENCE)) {
    yield { line: text.slice(0, m.index).split('\n').length, source: m[1] };
  }
}

/** Diagrams of a parsed JSON value, each with a path like atoms[2].discovery[0].reveal.en. */
function* jsonDiagrams(value, path, underMermaidKey) {
  if (typeof value === 'string') {
    if (underMermaidKey) {
      if (value.trim()) yield { where: path, source: value };
    } else {
      for (const b of fenced(value)) yield { where: `${path} (block at line ${b.line})`, source: b.source };
    }
  } else if (Array.isArray(value)) {
    for (let i = 0; i < value.length; i++) yield* jsonDiagrams(value[i], `${path}[${i}]`, underMermaidKey);
  } else if (value && typeof value === 'object') {
    for (const [k, v] of Object.entries(value)) {
      yield* jsonDiagrams(v, path ? `${path}.${k}` : k, underMermaidKey || k === 'mermaid');
    }
  }
}

function diagramsOf(file) {
  const text = readFileSync(file, 'utf8').replace(/^﻿/, '');
  if (/\.md$/i.test(file)) {
    return [...fenced(text)].map((b) => ({ where: `line ${b.line}`, source: b.source }));
  }
  try {
    return [...jsonDiagrams(JSON.parse(text), '', false)];
  } catch (e) {
    return [{ where: '(file)', source: null, readError: `not valid JSON: ${e.message}` }];
  }
}

/** Mermaid's message is the useful part; its long "Expecting ..." token list is not. */
function shortError(e) {
  const msg = String(e?.message ?? e);
  return msg
    .split('\n')
    .map((l) => l.replace(/Expecting .*?, got/, 'got'))
    .slice(0, 4)
    .join('\n');
}

const problems = [];
let checked = 0;
for (const root of roots) {
  for (const file of files(root)) {
    for (const d of diagramsOf(file)) {
      const rel = relative(process.cwd(), file) || file;
      if (d.readError) {
        problems.push({ file: rel, where: d.where, error: d.readError, source: '' });
        continue;
      }
      checked++;
      try {
        await mermaid.parse(d.source.trim());
      } catch (e) {
        problems.push({ file: rel, where: d.where, error: shortError(e), source: d.source.trim() });
      }
    }
  }
}

if (json) {
  process.stdout.write(JSON.stringify(problems) + '\n');
} else {
  for (const p of problems) {
    console.log(`${p.file} ${p.where}:\n${p.error.replace(/^/gm, '    ')}\n`);
  }
  console.log(`${checked} diagram(s) checked, ${problems.length} broken.`);
}
process.exit(problems.length ? 1 : 0);
