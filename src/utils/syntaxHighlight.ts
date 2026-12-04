import { WorkspaceFile } from '../types/ide';

export interface HighlightToken {
  text: string;
  color: string;
}

const KEYWORDS = new Set([
  'package', 'import', 'class', 'interface', 'object', 'data', 'sealed', 'enum',
  'fun', 'val', 'var', 'if', 'else', 'when', 'for', 'while', 'do', 'return',
  'try', 'catch', 'finally', 'throw', 'private', 'public', 'protected', 'internal',
  'override', 'suspend', 'inline', 'companion', 'lateinit', 'by', 'in', 'is', 'as',
  'true', 'false', 'null', 'void', 'static', 'final', 'new', 'extends', 'implements',
  'synchronized', 'throws', 'super', 'this', 'abstract', 'boolean', 'int', 'long',
  'char', 'byte', 'float', 'double', 'def', 'async', 'await', 'const', 'let',
  'function', 'export', 'from', 'CREATE', 'TABLE', 'IF', 'NOT', 'EXISTS', 'PRIMARY',
  'KEY', 'DEFAULT', 'REFERENCES', 'ON', 'DELETE', 'CASCADE', 'ALTER', 'ENABLE',
  'ROW', 'LEVEL', 'SECURITY', 'POLICY', 'FOR', 'SELECT', 'INSERT', 'UPDATE', 'USING',
  'WITH', 'CHECK', 'UNIQUE', 'NULL', 'plugins', 'android', 'dependencies', 'defaultConfig',
  'buildTypes', 'compileOptions', 'kotlinOptions', 'buildFeatures', 'packaging',
]);

const CODE_REGEX =
  /(\/\/[^\n]*|\/\*[\s\S]*?\*\/|#[^\n]*|--[^\n]*|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|@[A-Za-z_][A-Za-z0-9_]*|\b[A-Z][A-Za-z0-9_]*\b|\b[a-z_][A-Za-z0-9_]*(?=\s*\()|\b[a-zA-Z_][A-Za-z0-9_]*\b|\b\d+(?:\.\d+)?[fFLuU]?\b)/g;

const XML_REGEX =
  /(<!--[\s\S]*?-->|<\/?[A-Za-z_][A-Za-z0-9_.:-]*|\b[A-Za-z_][A-Za-z0-9_.:-]*(?==)|"(?:\\.|[^"\\])*"|\/>|>)/g;

export function detectLanguage(filePath: string): WorkspaceFile['language'] {
  const lower = filePath.toLowerCase();
  if (lower.endsWith('.gradle.kts')) return 'gradle';
  if (lower.endsWith('.kt') || lower.endsWith('.kts')) return 'kotlin';
  if (lower.endsWith('.java')) return 'java';
  if (lower.endsWith('.xml') || lower.endsWith('.html') || lower.endsWith('.htm')) return 'xml';
  if (lower.endsWith('.sql')) return 'sql';
  if (lower.endsWith('.pro')) return 'proguard';
  if (lower.endsWith('.properties') || lower.endsWith('.toml')) return 'properties';
  if (lower.endsWith('.py')) return 'python';
  if (lower.endsWith('.ts') || lower.endsWith('.tsx')) return 'typescript';
  if (lower.endsWith('.js') || lower.endsWith('.jsx')) return 'javascript';
  if (lower.endsWith('.json')) return 'json';
  if (lower.endsWith('.sh')) return 'shell';
  if (lower.endsWith('.md')) return 'markdown';
  return 'plaintext';
}

export function tokenizeLine(
  line: string,
  language: WorkspaceFile['language']
): HighlightToken[] {
  if (!line) return [];

  if (language === 'xml') {
    return tokenizeXmlLine(line);
  }

  const tokens: HighlightToken[] = [];
  let lastIndex = 0;
  CODE_REGEX.lastIndex = 0;

  let match: RegExpExecArray | null;
  while ((match = CODE_REGEX.exec(line)) !== null) {
    if (match.index > lastIndex) {
      tokens.push({
        text: line.slice(lastIndex, match.index),
        color: '#D4D4D4',
      });
    }

    const value = match[0];
    const end = match.index + value.length;
    let color = '#9CDCFE'; // VS Code Dark+ variables

    if (
      value.startsWith('//') ||
      value.startsWith('/*') ||
      (value.startsWith('#') &&
        (language === 'proguard' ||
          language === 'properties' ||
          language === 'python' ||
          language === 'shell')) ||
      (value.startsWith('--') && language === 'sql')
    ) {
      color = '#6A9955'; // Comments
    } else if (value.startsWith('"') || value.startsWith("'")) {
      color = '#CE9178'; // Strings
    } else if (value.startsWith('@')) {
      color = '#4EC9B0'; // Annotations / Types
    } else if (KEYWORDS.has(value)) {
      color = '#569CD6'; // Keywords
    } else if (/^\d/.test(value)) {
      color = '#B5CEA8'; // Numbers
    } else if (/^[A-Z]/.test(value)) {
      color = '#4EC9B0'; // Types / Classes
    } else if (line[end] === '(') {
      color = '#DCDCAA'; // Functions
    } else {
      color = '#9CDCFE'; // Variables
    }

    tokens.push({ text: value, color });
    lastIndex = end;
  }

  if (lastIndex < line.length) {
    tokens.push({
      text: line.slice(lastIndex),
      color: '#D4D4D4',
    });
  }

  return tokens;
}

function tokenizeXmlLine(line: string): HighlightToken[] {
  const tokens: HighlightToken[] = [];
  let lastIndex = 0;
  XML_REGEX.lastIndex = 0;

  let match: RegExpExecArray | null;
  while ((match = XML_REGEX.exec(line)) !== null) {
    if (match.index > lastIndex) {
      tokens.push({
        text: line.slice(lastIndex, match.index),
        color: '#D4D4D4',
      });
    }

    const value = match[0];
    let color = '#D4D4D4';

    if (value.startsWith('<!--')) {
      color = '#6A9955'; // Comment
    } else if (value.startsWith('"')) {
      color = '#CE9178'; // Attribute string value
    } else if (value.startsWith('<') || value === '>' || value === '/>') {
      color = '#569CD6'; // XML tag
    } else {
      color = '#9CDCFE'; // XML attribute name
    }

    tokens.push({ text: value, color });
    lastIndex = match.index + value.length;
  }

  if (lastIndex < line.length) {
    tokens.push({
      text: line.slice(lastIndex),
      color: '#D4D4D4',
    });
  }

  return tokens;
}

export function findMatchingBracket(
  content: string,
  cursorOffset: number
): [number, number] | null {
  const pairs: Record<string, string> = {
    '(': ')',
    '{': '}',
    '[': ']',
    ')': '(',
    '}': '{',
    ']': '[',
  };
  const openSet = new Set(['(', '{', '[']);

  const checkPositions = [cursorOffset, cursorOffset - 1];
  for (const pos of checkPositions) {
    if (pos < 0 || pos >= content.length) continue;
    const ch = content[pos];
    if (!pairs[ch]) continue;

    const target = pairs[ch];
    const dir = openSet.has(ch) ? 1 : -1;
    let depth = 0;

    for (let i = pos; i >= 0 && i < content.length; i += dir) {
      if (content[i] === ch) depth++;
      else if (content[i] === target) depth--;
      if (depth === 0) {
        return [pos, i];
      }
    }
  }
  return null;
}
