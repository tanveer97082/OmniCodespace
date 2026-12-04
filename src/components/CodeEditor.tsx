import React, { useMemo, useRef, useState } from 'react';
import {
  Check,
  Copy,
  Redo2,
  Replace,
  Save,
  Search,
  Undo2,
  X,
} from 'lucide-react';
import { WorkspaceFile } from '../types/ide';
import { findMatchingBracket, tokenizeLine } from '../utils/syntaxHighlight';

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
  openTabs: WorkspaceFile[];
  activeFile: WorkspaceFile | null;
  canUndo: boolean;
  canRedo: boolean;
  onSelectTab: (path: string) => void;
  onCloseTab: (path: string) => void;
  onChangeContent: (path: string, nextContent: string) => void;
  onSaveFile: (path: string) => void;
  onUndo: () => void;
  onRedo: () => void;
}

export const CodeEditor: React.FC<CodeEditorProps> = ({
  openTabs,
  activeFile,
  canUndo,
  canRedo,
  onSelectTab,
  onCloseTab,
  onChangeContent,
  onSaveFile,
  onUndo,
  onRedo,
}) => {
  const textareaRef = useRef<HTMLTextAreaElement | null>(null);
  const preRef = useRef<HTMLDivElement | null>(null);
  const gutterRef = useRef<HTMLDivElement | null>(null);

  const [cursorOffset, setCursorOffset] = useState(0);
  const [showFindReplace, setShowFindReplace] = useState(false);
  const [findQuery, setFindQuery] = useState('');
  const [replaceQuery, setReplaceQuery] = useState('');
  const [copied, setCopied] = useState(false);

  const lines = useMemo(
    () => (activeFile ? activeFile.content.split('\n') : []),
    [activeFile]
  );

  const { activeLineIndex, activeCol } = useMemo(() => {
    if (!activeFile) return { activeLineIndex: 0, activeCol: 1 };
    const before = activeFile.content.slice(0, cursorOffset);
    const split = before.split('\n');
    return {
      activeLineIndex: split.length - 1,
      activeCol: split[split.length - 1].length + 1,
    };
  }, [activeFile, cursorOffset]);

  const bracketPair = useMemo(() => {
    if (!activeFile) return null;
    return findMatchingBracket(activeFile.content, cursorOffset);
  }, [activeFile, cursorOffset]);

  const matchCount = useMemo(() => {
    if (!activeFile || !findQuery) return 0;
    const escaped = findQuery.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    return (activeFile.content.match(new RegExp(escaped, 'g')) || []).length;
  }, [activeFile, findQuery]);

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
      setShowFindReplace((v) => !v);
      return;
    }
    if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'z') {
      e.preventDefault();
      if (e.shiftKey) onRedo();
      else onUndo();
      return;
    }

    // Tab inserts 4 spaces
    if (e.key === 'Tab') {
      e.preventDefault();
      const start = ta.selectionStart;
      const end = ta.selectionEnd;
      const updated =
        activeFile.content.slice(0, start) + '    ' + activeFile.content.slice(end);
      onChangeContent(activeFile.path, updated);
      requestAnimationFrame(() => {
        ta.selectionStart = ta.selectionEnd = start + 4;
        setCursorOffset(start + 4);
      });
      return;
    }

    // Auto-indentation on Enter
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

  const handleReplaceAll = () => {
    if (!activeFile || !findQuery) return;
    const updated = activeFile.content.split(findQuery).join(replaceQuery);
    onChangeContent(activeFile.path, updated);
  };

  const handleCopyFile = async () => {
    if (!activeFile) return;
    try {
      await navigator.clipboard.writeText(activeFile.content);
      setCopied(true);
      setTimeout(() => setCopied(false), 1800);
    } catch {
      // Clipboard fallback ignored if blocked
    }
  };

  // Precompute character offsets per line for bracket highlighting
  const lineStartOffsets = useMemo(() => {
    const offsets: number[] = [];
    let running = 0;
    for (const l of lines) {
      offsets.push(running);
      running += l.length + 1;
    }
    return offsets;
  }, [lines]);

  return (
    <section className="flex flex-col h-full w-full bg-[#000000] min-w-0">
      {/* Multi-Tab Bar + Editor Toolbar */}
      <div className="flex items-center justify-between h-10 bg-[#000000] border-b border-[#2A2A2A] shrink-0">
        <div className="flex items-center h-full overflow-x-auto min-w-0 flex-1">
          {openTabs.map((tab) => {
            const fileName = tab.path.split('/').pop() || tab.path;
            const isActive = activeFile?.path === tab.path;
            return (
              <div
                key={tab.path}
                onClick={() => onSelectTab(tab.path)}
                title={tab.path}
                className={`group flex items-center gap-2 h-full px-3 border-r border-[#2A2A2A] cursor-pointer select-none whitespace-nowrap shrink-0 transition-colors ${
                  isActive
                    ? 'bg-[#121212] text-[#FFFFFF] border-b border-b-[#FFFFFF]'
                    : 'bg-[#000000] text-[#888888] hover:text-[#FFFFFF] hover:bg-[#0A0A0A]'
                }`}
              >
                <span className="text-xs font-mono">
                  {fileName}
                  {tab.isDirty ? ' *' : ''}
                </span>
                <button
                  type="button"
                  aria-label={`Close ${fileName}`}
                  onClick={(e) => {
                    e.stopPropagation();
                    onCloseTab(tab.path);
                  }}
                  className="p-0.5 text-[#777777] hover:text-[#FFFFFF]"
                >
                  <X className="w-3 h-3" />
                </button>
              </div>
            );
          })}
        </div>

        {/* Editor Utility Actions */}
        {activeFile && (
          <div className="flex items-center gap-1 px-2 border-l border-[#2A2A2A] h-full shrink-0 bg-[#000000]">
            <button
              type="button"
              onClick={onUndo}
              disabled={!canUndo}
              title="Undo (Ctrl+Z)"
              aria-label="Undo"
              className="p-1.5 text-[#A0A0A0] hover:text-[#FFFFFF] disabled:opacity-30"
            >
              <Undo2 className="w-3.5 h-3.5" />
            </button>
            <button
              type="button"
              onClick={onRedo}
              disabled={!canRedo}
              title="Redo (Ctrl+Shift+Z)"
              aria-label="Redo"
              className="p-1.5 text-[#A0A0A0] hover:text-[#FFFFFF] disabled:opacity-30"
            >
              <Redo2 className="w-3.5 h-3.5" />
            </button>
            <button
              type="button"
              onClick={() => setShowFindReplace((v) => !v)}
              title="Find & Replace (Ctrl+F)"
              aria-label="Find and Replace"
              className={`p-1.5 transition-colors ${
                showFindReplace
                  ? 'text-[#000000] bg-[#FFFFFF]'
                  : 'text-[#A0A0A0] hover:text-[#FFFFFF]'
              }`}
            >
              <Search className="w-3.5 h-3.5" />
            </button>
            <button
              type="button"
              onClick={handleCopyFile}
              title="Copy File Source"
              aria-label="Copy File Source"
              className="p-1.5 text-[#A0A0A0] hover:text-[#FFFFFF]"
            >
              {copied ? (
                <Check className="w-3.5 h-3.5 text-[#4EC9B0]" />
              ) : (
                <Copy className="w-3.5 h-3.5" />
              )}
            </button>
            <button
              type="button"
              onClick={() => onSaveFile(activeFile.path)}
              title="Save File (Ctrl+S)"
              aria-label="Save File"
              className="p-1.5 text-[#A0A0A0] hover:text-[#FFFFFF]"
            >
              <Save className="w-3.5 h-3.5" />
            </button>
          </div>
        )}
      </div>

      {/* Contextual Path + Cursor Breadcrumb Strip */}
      {activeFile && (
        <div className="flex items-center justify-between h-7 px-3 border-b border-[#2A2A2A] bg-[#000000] text-[11px] font-mono text-[#888888] shrink-0">
          <span className="truncate">{activeFile.path}</span>
          <div className="flex items-center gap-3 shrink-0 tabular-nums">
            <span>
              Ln {activeLineIndex + 1}, Col {activeCol}
            </span>
            <span aria-hidden="true">·</span>
            <span>{activeFile.language}</span>
            <span aria-hidden="true">·</span>
            <span>UTF-8</span>
          </div>
        </div>
      )}

      {/* Find & Replace Bar */}
      {showFindReplace && activeFile && (
        <div className="flex flex-wrap items-center gap-2 px-3 py-2 border-b border-[#2A2A2A] bg-[#121212] shrink-0">
          <div className="flex items-center gap-1.5 bg-[#000000] border border-[#2A2A2A] px-2 h-8 focus-within:border-[#FFFFFF]">
            <Search className="w-3.5 h-3.5 text-[#888888]" />
            <input
              type="text"
              value={findQuery}
              onChange={(e) => setFindQuery(e.target.value)}
              placeholder="Find..."
              className="w-36 sm:w-44 bg-transparent text-xs font-mono text-[#FFFFFF] placeholder:text-[#666666] outline-none"
            />
            {findQuery && (
              <span className="text-[11px] font-mono text-[#888888] tabular-nums">
                {matchCount}
              </span>
            )}
          </div>
          <div className="flex items-center gap-1.5 bg-[#000000] border border-[#2A2A2A] px-2 h-8 focus-within:border-[#FFFFFF]">
            <Replace className="w-3.5 h-3.5 text-[#888888]" />
            <input
              type="text"
              value={replaceQuery}
              onChange={(e) => setReplaceQuery(e.target.value)}
              placeholder="Replace..."
              className="w-36 sm:w-44 bg-transparent text-xs font-mono text-[#FFFFFF] placeholder:text-[#666666] outline-none"
            />
          </div>
          <button
            type="button"
            onClick={handleReplaceAll}
            disabled={!findQuery}
            className="h-8 px-3 bg-[#FFFFFF] text-[#000000] text-xs font-mono font-medium disabled:opacity-40 whitespace-nowrap"
          >
            Replace All
          </button>
          <button
            type="button"
            onClick={() => setShowFindReplace(false)}
            aria-label="Close Find and Replace"
            className="p-1.5 text-[#888888] hover:text-[#FFFFFF] ml-auto"
          >
            <X className="w-3.5 h-3.5" />
          </button>
        </div>
      )}

      {/* Main Code Editor Canvas */}
      {!activeFile ? (
        <div className="flex-1 flex flex-col items-center justify-center p-8 text-center bg-[#000000]">
          <p className="text-sm font-mono text-[#FFFFFF]">No file open</p>
          <p className="text-xs text-[#888888] mt-1.5">
            Select any Kotlin, Java, XML, or Gradle file from the Explorer to inspect and edit.
          </p>
        </div>
      ) : (
        <div className="relative flex flex-1 min-h-0 overflow-hidden bg-[#000000]">
          {/* Line Number Gutter */}
          <div
            ref={gutterRef}
            aria-hidden="true"
            className="w-12 sm:w-14 shrink-0 overflow-hidden border-r border-[#2A2A2A] bg-[#000000] py-3 select-none text-right font-mono text-[13px] leading-[21px] tabular-nums"
          >
            {lines.map((_, idx) => (
              <div
                key={idx}
                className={`pr-3 ${
                  idx === activeLineIndex
                    ? 'text-[#FFFFFF] bg-[#121212]'
                    : 'text-[#666666]'
                }`}
              >
                {idx + 1}
              </div>
            ))}
          </div>

          {/* Synchronized Syntax Highlight Overlay + Transparent Textarea */}
          <div className="relative flex-1 min-w-0 overflow-hidden">
            {/* Highlighted Layer */}
            <div
              ref={preRef}
              aria-hidden="true"
              className="pointer-events-none absolute inset-0 overflow-hidden py-3 px-4 font-mono text-[13px] leading-[21px] whitespace-pre"
            >
              {lines.map((line, lineIdx) => {
                const tokens = tokenizeLine(line, activeFile.language);
                const isActive = lineIdx === activeLineIndex;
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
                    className={`min-h-[21px] ${isActive ? 'bg-[#121212]' : ''}`}
                  >
                    {tokens.length === 0 ? (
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

            {/* Interactive Textarea */}
            <textarea
              ref={textareaRef}
              value={activeFile.content}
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
              className="editor-textarea absolute inset-0 w-full h-full py-3 px-4 font-mono text-[13px] leading-[21px] overflow-auto"
            />
          </div>
        </div>
      )}

      {/* Quick Symbol Shortcut Bar (Mobile & Desktop Hardware Accessory Bar) */}
      <div className="flex items-center gap-1 h-10 px-2 border-t border-[#2A2A2A] bg-[#121212] overflow-x-auto shrink-0">
        {QUICK_SYMBOLS.map((sym) => (
          <button
            key={sym}
            type="button"
            onClick={() => insertSymbolAtCursor(sym)}
            disabled={!activeFile}
            title={`Insert ${sym}`}
            className="h-7 min-w-[32px] px-2 bg-[#000000] hover:bg-[#FFFFFF] text-[#FFFFFF] hover:text-[#000000] border border-[#2A2A2A] font-mono text-xs font-medium transition-colors shrink-0 disabled:opacity-40"
          >
            {sym}
          </button>
        ))}
      </div>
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
