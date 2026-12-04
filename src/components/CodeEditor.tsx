import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  AlertCircle,
  ChevronDown,
  ChevronUp,
  Replace,
  Search,
  X,
} from 'lucide-react';
import { WorkspaceFile } from '../types/ide';
import { findMatchingBracket, tokenizeLine } from '../utils/syntaxHighlight';

export interface LspDiagnostic {
  filePath: string;
  line: number; // 1-based
  severity: 'error' | 'warning';
  message: string;
  source: string;
}

export type EditorFindMode = 'none' | 'find' | 'replace';

const QUICK_SYMBOLS = [
  '{',
  '}',
  '(',
  ')',
  '[',
  ']',
  ';',
  ':',
  '=',
  '<',
  '>',
  '/',
  '\\',
  '|',
  '&',
  '$',
  '#',
];

interface CodeEditorProps {
  activeFile: WorkspaceFile | null;
  diagnostics?: LspDiagnostic[];
  showTerminal: boolean;
  findMode: EditorFindMode;
  onFindModeChange: (mode: EditorFindMode) => void;
  onChangeContent: (path: string, nextContent: string) => void;
  onSaveFile: (path: string) => void;
  onUndo: () => void;
  onRedo: () => void;
  onOpenSwarmForDiagnostics?: () => void;
}

export const CodeEditor: React.FC<CodeEditorProps> = ({
  activeFile,
  diagnostics = [],
  showTerminal,
  findMode,
  onFindModeChange,
  onChangeContent,
  onSaveFile,
  onUndo,
  onRedo,
  onOpenSwarmForDiagnostics,
}) => {
  const textareaRef = useRef<HTMLTextAreaElement | null>(null);
  const preRef = useRef<HTMLDivElement | null>(null);
  const gutterRef = useRef<HTMLDivElement | null>(null);
  const findInputRef = useRef<HTMLInputElement | null>(null);

  const [cursorOffset, setCursorOffset] = useState(0);
  const [isEditorFocused, setIsEditorFocused] = useState(false);
  const [findQuery, setFindQuery] = useState('');
  const [replaceQuery, setReplaceQuery] = useState('');
  const [activeMatchIndex, setActiveMatchIndex] = useState(0);

  useEffect(() => {
    if (findMode !== 'none') {
      requestAnimationFrame(() => findInputRef.current?.focus());
    }
  }, [findMode]);

  const lines = useMemo(
    () => (activeFile ? activeFile.content.split('\n') : []),
    [activeFile]
  );

  const inlineCompletion = useMemo(() => {
    if (!activeFile || !isEditorFocused) return null;
    const cursor = Math.min(cursorOffset, activeFile.content.length);
    const lineStart = activeFile.content.lastIndexOf('\n', cursor - 1) + 1;
    const lineEndOffset = activeFile.content.indexOf('\n', cursor);
    const lineEnd = lineEndOffset < 0 ? activeFile.content.length : lineEndOffset;
    if (cursor !== lineEnd) return null;
    const prefix = activeFile.content.slice(lineStart, cursor).match(/[A-Za-z_$][\w$]*$/)?.[0];
    if (!prefix || prefix.length < 2) return null;
    const candidate = Array.from(
      activeFile.content.matchAll(/[A-Za-z_$][\w$]*/g),
      (match) => match[0]
    ).find((word) => word.length > prefix.length && word.startsWith(prefix));
    return candidate?.slice(prefix.length) ?? null;
  }, [activeFile, cursorOffset, isEditorFocused]);

  const fileDiagnostics = useMemo(
    () =>
      activeFile
        ? diagnostics.filter((d) => d.filePath === activeFile.path)
        : [],
    [activeFile, diagnostics]
  );

  const diagnosticByLine = useMemo(() => {
    const map = new Map<number, LspDiagnostic>();
    for (const d of fileDiagnostics) {
      map.set(d.line - 1, d);
    }
    return map;
  }, [fileDiagnostics]);

  const { activeLineIndex } = useMemo(() => {
    if (!activeFile) return { activeLineIndex: 0 };
    const before = activeFile.content.slice(0, cursorOffset);
    const split = before.split('\n');
    return {
      activeLineIndex: split.length - 1,
    };
  }, [activeFile, cursorOffset]);

  const bracketPair = useMemo(() => {
    if (!activeFile) return null;
    return findMatchingBracket(activeFile.content, cursorOffset);
  }, [activeFile, cursorOffset]);

  const matchOffsets = useMemo(() => {
    if (!activeFile || !findQuery) return [] as number[];
    const offsets: number[] = [];
    let pos = activeFile.content.indexOf(findQuery, 0);
    while (pos !== -1) {
      offsets.push(pos);
      pos = activeFile.content.indexOf(findQuery, pos + Math.max(1, findQuery.length));
    }
    return offsets;
  }, [activeFile, findQuery]);

  const jumpToMatch = (idx: number) => {
    if (!activeFile || matchOffsets.length === 0 || !textareaRef.current) return;
    const normalized = ((idx % matchOffsets.length) + matchOffsets.length) % matchOffsets.length;
    setActiveMatchIndex(normalized);
    const offset = matchOffsets[normalized];
    const ta = textareaRef.current;
    ta.focus();
    ta.setSelectionRange(offset, offset + findQuery.length);
    setCursorOffset(offset);
  };

  const syncScroll = () => {
    const ta = textareaRef.current;
    if (!ta) return;
    if (preRef.current) {
      preRef.current.scrollTop = ta.scrollTop;
      preRef.current.scrollLeft = ta.scrollLeft;
    }
    if (gutterRef.current) {
      gutterRef.current.scrollTop = ta.scrollTop;
    }
  };

  const updateCursorFromEvent = (e: React.SyntheticEvent<HTMLTextAreaElement>) => {
    setCursorOffset(e.currentTarget.selectionStart || 0);
  };

  const handleKeyDown = (e: React.KeyboardEvent<HTMLTextAreaElement>) => {
    if (!activeFile) return;
    const ta = e.currentTarget;

    if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 's') {
      e.preventDefault();
      onSaveFile(activeFile.path);
      return;
    }
    if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'f') {
      e.preventDefault();
      onFindModeChange(findMode === 'find' ? 'none' : 'find');
      return;
    }
    if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'h') {
      e.preventDefault();
      onFindModeChange(findMode === 'replace' ? 'none' : 'replace');
      return;
    }
    if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'z') {
      e.preventDefault();
      if (e.shiftKey) onRedo();
      else onUndo();
      return;
    }

    if (e.key === 'Tab') {
      e.preventDefault();
      const start = ta.selectionStart;
      const end = ta.selectionEnd;
      if (inlineCompletion) {
        const updated =
          activeFile.content.slice(0, start) +
          inlineCompletion +
          activeFile.content.slice(end);
        onChangeContent(activeFile.path, updated);
        requestAnimationFrame(() => {
          ta.selectionStart = ta.selectionEnd = start + inlineCompletion.length;
          setCursorOffset(start + inlineCompletion.length);
        });
        return;
      }
      const updated =
        activeFile.content.slice(0, start) + '    ' + activeFile.content.slice(end);
      onChangeContent(activeFile.path, updated);
      requestAnimationFrame(() => {
        ta.selectionStart = ta.selectionEnd = start + 4;
        setCursorOffset(start + 4);
      });
      return;
    }

    if (e.key === 'Enter') {
      e.preventDefault();
      const start = ta.selectionStart;
      const end = ta.selectionEnd;
      const lineStart = activeFile.content.lastIndexOf('\n', start - 1) + 1;
      const currentLine = activeFile.content.slice(lineStart, start);
      const indentMatch = currentLine.match(/^\s*/);
      let indent = indentMatch ? indentMatch[0] : '';
      if (currentLine.trimEnd().endsWith('{') || currentLine.trimEnd().endsWith('(')) {
        indent += '    ';
      }
      const insertText = `\n${indent}`;
      const updated =
        activeFile.content.slice(0, start) + insertText + activeFile.content.slice(end);
      onChangeContent(activeFile.path, updated);
      requestAnimationFrame(() => {
        const nextPos = start + insertText.length;
        ta.selectionStart = ta.selectionEnd = nextPos;
        setCursorOffset(nextPos);
      });
    }
  };

  const insertSymbolAtCursor = (symbol: string) => {
    if (!activeFile || !textareaRef.current) return;
    const ta = textareaRef.current;
    const start = ta.selectionStart;
    const end = ta.selectionEnd;
    const updated =
      activeFile.content.slice(0, start) + symbol + activeFile.content.slice(end);
    onChangeContent(activeFile.path, updated);
    requestAnimationFrame(() => {
      ta.focus();
      const nextPos = start + symbol.length;
      ta.selectionStart = ta.selectionEnd = nextPos;
      setCursorOffset(nextPos);
    });
  };

  const handleReplaceSingle = () => {
    if (!activeFile || !findQuery || matchOffsets.length === 0) return;
    const idx = activeMatchIndex < matchOffsets.length ? activeMatchIndex : 0;
    const start = matchOffsets[idx];
    const updated =
      activeFile.content.slice(0, start) +
      replaceQuery +
      activeFile.content.slice(start + findQuery.length);
    onChangeContent(activeFile.path, updated);
  };

  const handleReplaceAll = () => {
    if (!activeFile || !findQuery) return;
    const updated = activeFile.content.split(findQuery).join(replaceQuery);
    onChangeContent(activeFile.path, updated);
  };

  const lineStartOffsets = useMemo(() => {
    const offsets: number[] = [];
    let running = 0;
    for (const l of lines) {
      offsets.push(running);
      running += l.length + 1;
    }
    return offsets;
  }, [lines]);

  const activeLineDiag = diagnosticByLine.get(activeLineIndex);

  // Auto-Hide Bottom Symbol Bar when Terminal is Off & not actively typing in editor
  const showSymbolBar = showTerminal || isEditorFocused;

  return (
    <section className="flex flex-col h-full w-full bg-[#000000] min-w-0">
      {/* Compact Inline Find / Find & Replace Bar (opened separately from ⋮ Menu) */}
      {findMode !== 'none' && activeFile && (
        <div className="flex flex-wrap items-center gap-1.5 px-2.5 py-1.5 border-b border-[#2A2A2A] bg-[#121212] shrink-0 font-mono">
          <div className="flex items-center gap-1.5 bg-[#000000] border border-[#2A2A2A] px-2 h-7 focus-within:border-[#FFFFFF]">
            <Search className="w-3.5 h-3.5 text-[#888888]" />
            <input
              ref={findInputRef}
              type="text"
              value={findQuery}
              onChange={(e) => {
                setFindQuery(e.target.value);
                setActiveMatchIndex(0);
              }}
              onKeyDown={(e) => {
                if (e.key === 'Enter') {
                  e.preventDefault();
                  jumpToMatch(e.shiftKey ? activeMatchIndex - 1 : activeMatchIndex + 1);
                }
                if (e.key === 'Escape') onFindModeChange('none');
              }}
              placeholder="Find in file..."
              className="w-32 sm:w-44 bg-transparent text-xs text-[#FFFFFF] placeholder:text-[#666666] outline-none"
            />
            {findQuery && (
              <span className="text-[10px] text-[#888888] tabular-nums">
                {matchOffsets.length > 0
                  ? `${Math.min(activeMatchIndex + 1, matchOffsets.length)}/${matchOffsets.length}`
                  : '0'}
              </span>
            )}
          </div>

          <button
            type="button"
            onClick={() => jumpToMatch(activeMatchIndex - 1)}
            disabled={matchOffsets.length === 0}
            title="Previous Match"
            aria-label="Previous Match"
            className="h-7 w-7 flex items-center justify-center bg-[#000000] border border-[#2A2A2A] hover:border-[#FFFFFF] text-[#CCCCCC] disabled:opacity-30"
          >
            <ChevronUp className="w-3.5 h-3.5" />
          </button>
          <button
            type="button"
            onClick={() => jumpToMatch(activeMatchIndex + 1)}
            disabled={matchOffsets.length === 0}
            title="Next Match"
            aria-label="Next Match"
            className="h-7 w-7 flex items-center justify-center bg-[#000000] border border-[#2A2A2A] hover:border-[#FFFFFF] text-[#CCCCCC] disabled:opacity-30"
          >
            <ChevronDown className="w-3.5 h-3.5" />
          </button>

          {findMode === 'replace' && (
            <>
              <div className="flex items-center gap-1.5 bg-[#000000] border border-[#2A2A2A] px-2 h-7 focus-within:border-[#FFFFFF]">
                <Replace className="w-3.5 h-3.5 text-[#888888]" />
                <input
                  type="text"
                  value={replaceQuery}
                  onChange={(e) => setReplaceQuery(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Escape') onFindModeChange('none');
                  }}
                  placeholder="Replace with..."
                  className="w-32 sm:w-40 bg-transparent text-xs text-[#FFFFFF] placeholder:text-[#666666] outline-none"
                />
              </div>
              <button
                type="button"
                onClick={handleReplaceSingle}
                disabled={!findQuery || matchOffsets.length === 0}
                className="h-7 px-2.5 bg-[#000000] border border-[#FFFFFF] text-[#FFFFFF] hover:bg-[#1E1E1E] text-[11px] font-medium disabled:opacity-35 whitespace-nowrap"
              >
                Replace
              </button>
              <button
                type="button"
                onClick={handleReplaceAll}
                disabled={!findQuery || matchOffsets.length === 0}
                className="h-7 px-2.5 bg-[#FFFFFF] text-[#000000] text-[11px] font-bold disabled:opacity-35 whitespace-nowrap"
              >
                Replace All
              </button>
            </>
          )}

          <button
            type="button"
            onClick={() => onFindModeChange('none')}
            aria-label="Close Find Bar"
            className="p-1 text-[#888888] hover:text-[#FFFFFF] ml-auto"
          >
            <X className="w-3.5 h-3.5" />
          </button>
        </div>
      )}

      {/* Main Code Editor Canvas — Starts Immediately Below Top Header Bar & Expands Full Height */}
      {!activeFile ? (
        <div className="flex-1 flex flex-col items-center justify-center p-8 text-center bg-[#000000]">
          <p className="text-sm font-mono text-[#FFFFFF]">No file open</p>
          <p className="text-xs text-[#888888] mt-1.5">
            Open the Explorer drawer (≡) or select a template from the Unified Menu (⋮).
          </p>
        </div>
      ) : (
        <div className="relative flex flex-1 min-h-0 overflow-hidden bg-[#000000]">
          {/* Line Number Gutter */}
          <div
            ref={gutterRef}
            aria-hidden="true"
            className="w-11 sm:w-13 shrink-0 overflow-hidden border-r border-[#2A2A2A] bg-[#000000] py-2.5 select-none text-right font-mono text-[13px] leading-[21px] tabular-nums"
          >
            {lines.map((_, idx) => {
              const diag = diagnosticByLine.get(idx);
              return (
                <div
                  key={idx}
                  className={`pr-2.5 ${
                    diag
                      ? diag.severity === 'error'
                        ? 'text-[#F48771] bg-[#240F0F]'
                        : 'text-[#FFFFFF] bg-[#1A1A1A]'
                      : idx === activeLineIndex
                        ? 'text-[#FFFFFF] bg-[#121212]'
                        : 'text-[#666666]'
                  }`}
                >
                  {idx + 1}
                </div>
              );
            })}
          </div>

          {/* Synchronized Syntax Highlight Overlay + Transparent Textarea */}
          <div className="relative flex-1 min-w-0 overflow-hidden">
            <div
              ref={preRef}
              aria-hidden="true"
              className="pointer-events-none absolute inset-0 overflow-hidden py-2.5 px-3.5 font-mono text-[13px] leading-[21px] whitespace-pre"
            >
              {lines.map((line, lineIdx) => {
                const tokens = tokenizeLine(line, activeFile.language);
                const isActive = lineIdx === activeLineIndex;
                const diag = diagnosticByLine.get(lineIdx);
                const lineOffset = lineStartOffsets[lineIdx] || 0;
                const lineHasBracket =
                  bracketPair !== null &&
                  ((bracketPair[0] >= lineOffset &&
                    bracketPair[0] < lineOffset + line.length) ||
                    (bracketPair[1] >= lineOffset &&
                      bracketPair[1] < lineOffset + line.length));

                return (
                  <div
                    key={lineIdx}
                    className={`min-h-[21px] ${
                      diag
                        ? 'bg-[#1D0D0D] underline decoration-wavy decoration-[#F48771]'
                        : isActive
                          ? 'bg-[#121212]'
                          : ''
                    }`}
                  >
                    {inlineCompletion && isActive ? (
                      <>
                        {tokenizeLine(line.slice(0, cursorOffset - lineOffset), activeFile.language).map((token, tokenIndex) => (
                          <span key={`prefix-${tokenIndex}`} style={{ color: token.color }}>{token.text}</span>
                        ))}
                        <span title="Tab to accept" className="text-[#666666]">{inlineCompletion}</span>
                      </>
                    ) : tokens.length === 0 ? (
                      ' '
                    ) : lineHasBracket && bracketPair ? (
                      renderLineWithBrackets(
                        line,
                        tokens,
                        lineOffset,
                        bracketPair
                      )
                    ) : (
                      tokens.map((tok, tIdx) => (
                        <span key={tIdx} style={{ color: tok.color }}>
                          {tok.text}
                        </span>
                      ))
                    )}
                  </div>
                );
              })}
            </div>

            <textarea
              ref={textareaRef}
              value={activeFile.content}
              onFocus={() => setIsEditorFocused(true)}
              onBlur={() => setIsEditorFocused(false)}
              onChange={(e) => {
                onChangeContent(activeFile.path, e.target.value);
                setCursorOffset(e.target.selectionStart || 0);
              }}
              onScroll={syncScroll}
              onKeyDown={handleKeyDown}
              onClick={updateCursorFromEvent}
              onKeyUp={updateCursorFromEvent}
              spellCheck={false}
              autoCapitalize="off"
              autoComplete="off"
              autoCorrect="off"
              aria-label={`Code editor for ${activeFile.path}`}
              className="editor-textarea absolute inset-0 w-full h-full py-2.5 px-3.5 font-mono text-[13px] leading-[21px] overflow-auto"
            />
          </div>
        </div>
      )}

      {/* Inline LSP Diagnostic Banner (only shown when active line has a diagnostic) */}
      {activeLineDiag && (
        <div className="flex items-center justify-between gap-2 px-3 py-1 bg-[#1A0D0D] border-t border-[#F48771] text-[11px] font-mono text-[#FFFFFF] shrink-0">
          <div className="flex items-center gap-2 min-w-0">
            <AlertCircle className="w-3.5 h-3.5 text-[#F48771] shrink-0" />
            <span className="truncate">
              [{activeLineDiag.source}] Ln {activeLineDiag.line}: {activeLineDiag.message}
            </span>
          </div>
          {onOpenSwarmForDiagnostics && (
            <button
              type="button"
              onClick={onOpenSwarmForDiagnostics}
              className="px-2 py-0.5 bg-[#FFFFFF] text-[#000000] text-[10px] font-bold shrink-0"
            >
              Auto-Fix Swarm
            </button>
          )}
        </div>
      )}

      {/* Auto-Hiding Pure Coding Symbol Bar (Hidden completely when Terminal is off & editor not focused; NO Save/Copy/Find/Undo/Redo) */}
      {showSymbolBar && activeFile && (
        <div
          onMouseDown={(e) => e.preventDefault()}
          className="flex items-center gap-1 h-8 px-2 border-t border-[#2A2A2A] bg-[#121212] shrink-0 overflow-x-auto no-scrollbar"
        >
          {QUICK_SYMBOLS.map((sym) => (
            <button
              key={sym}
              type="button"
              onClick={() => insertSymbolAtCursor(sym)}
              title={`Insert ${sym}`}
              className="h-6 min-w-[28px] px-1.5 bg-[#000000] hover:bg-[#FFFFFF] text-[#FFFFFF] hover:text-[#000000] border border-[#2A2A2A] font-mono text-xs font-medium transition-colors shrink-0"
            >
              {sym}
            </button>
          ))}
        </div>
      )}
    </section>
  );
};

function renderLineWithBrackets(
  _line: string,
  tokens: { text: string; color: string }[],
  lineOffset: number,
  bracketPair: [number, number]
): React.ReactNode {
  let cursor = lineOffset;
  const parts: React.ReactNode[] = [];

  tokens.forEach((tok, tIdx) => {
    const start = cursor;
    const end = cursor + tok.text.length;
    const containsMatch =
      (bracketPair[0] >= start && bracketPair[0] < end) ||
      (bracketPair[1] >= start && bracketPair[1] < end);

    if (!containsMatch) {
      parts.push(
        <span key={tIdx} style={{ color: tok.color }}>
          {tok.text}
        </span>
      );
    } else {
      for (let i = 0; i < tok.text.length; i++) {
        const absPos = start + i;
        const isMatchedBracket =
          absPos === bracketPair[0] || absPos === bracketPair[1];
        parts.push(
          <span
            key={`${tIdx}-${i}`}
            style={{
              color: tok.color,
              backgroundColor: isMatchedBracket ? '#264F78' : undefined,
              outline: isMatchedBracket ? '1px solid #569CD6' : undefined,
            }}
          >
            {tok.text[i]}
          </span>
        );
      }
    }
    cursor = end;
  });

  return parts;
}
