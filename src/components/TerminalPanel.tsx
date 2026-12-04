import React, { useEffect, useRef, useState } from 'react';
import { Trash2, X } from 'lucide-react';
import { TerminalEntry, ToolchainItem, WorkspaceFile } from '../types/ide';

interface TerminalPanelProps {
  entries: TerminalEntry[];
  cwd: string;
  files: WorkspaceFile[];
  toolchains: ToolchainItem[];
  onExecuteCommand: (command: string) => void;
  onClear: () => void;
  onClose: () => void;
  pendingAiCommand: string | null;
  onAllowAiCommand: (alwaysForSession: boolean) => void;
  onDenyAiCommand: () => void;
}

const EXPANDED_SHORTCUTS = [
  'Ctrl+C',
  'Ctrl+D',
  'Ctrl+Z',
  'Ctrl+L',
  'Esc',
  'Tab',
  'Up',
  'Down',
  'Left',
  'Right',
  'Home',
  'End',
  '|',
  '/',
  '-',
  '~',
  '&&',
  'Run Gradle Check',
] as const;

export const TerminalPanel: React.FC<TerminalPanelProps> = ({
  entries,
  cwd,
  files,
  toolchains,
  onExecuteCommand,
  onClear,
  onClose,
  pendingAiCommand,
  onAllowAiCommand,
  onDenyAiCommand,
}) => {
  const [input, setInput] = useState('');
  const [history, setHistory] = useState<string[]>([
    'ls',
    'git status',
    'gradle assembleDebug',
  ]);
  const [historyIdx, setHistoryIdx] = useState<number>(-1);
  const outputRef = useRef<HTMLDivElement | null>(null);
  const inputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    if (outputRef.current) {
      outputRef.current.scrollTop = outputRef.current.scrollHeight;
    }
  }, [entries]);

  const submitCommand = (cmdOverride?: string) => {
    const raw = (cmdOverride ?? input).trim();
    if (!raw) return;
    setHistory((prev) => [...prev.slice(-40), raw]);
    setHistoryIdx(-1);
    setInput('');
    onExecuteCommand(raw);
  };

  const handleTabComplete = () => {
    const parts = input.split(' ');
    const last = parts[parts.length - 1] || '';
    if (!last) return;

    const candidates = [
      ...toolchains.filter((t) => t.status === 'installed').map((t) => t.binary),
      'ls',
      'pwd',
      'cat',
      'git',
      'gradle',
      'clear',
      'help',
      'toolchains',
      'lsp',
      ...files.map((f) => f.path),
    ];

    const match = candidates.find((c) => c.startsWith(last));
    if (match) {
      parts[parts.length - 1] = match;
      setInput(parts.join(' '));
    }
    inputRef.current?.focus();
  };

  const insertTokenAtCursor = (token: string) => {
    const el = inputRef.current;
    if (!el) {
      setInput((prev) => prev + token);
      return;
    }
    const start = el.selectionStart ?? input.length;
    const end = el.selectionEnd ?? input.length;
    const next = input.slice(0, start) + token + input.slice(end);
    setInput(next);
    requestAnimationFrame(() => {
      el.focus();
      el.setSelectionRange(start + token.length, start + token.length);
    });
  };

  const moveCaret = (mode: 'left' | 'right' | 'home' | 'end') => {
    const el = inputRef.current;
    if (!el) return;
    const pos = el.selectionStart ?? input.length;
    let nextPos = pos;
    if (mode === 'left') nextPos = Math.max(0, pos - 1);
    if (mode === 'right') nextPos = Math.min(input.length, pos + 1);
    if (mode === 'home') nextPos = 0;
    if (mode === 'end') nextPos = input.length;
    el.focus();
    el.setSelectionRange(nextPos, nextPos);
  };

  const navigateHistory = (dir: -1 | 1) => {
    if (history.length === 0) return;
    if (dir === -1) {
      const nextIdx =
        historyIdx === -1 ? history.length - 1 : Math.max(0, historyIdx - 1);
      setHistoryIdx(nextIdx);
      setInput(history[nextIdx]);
    } else {
      if (historyIdx === -1) return;
      if (historyIdx >= history.length - 1) {
        setHistoryIdx(-1);
        setInput('');
      } else {
        const nextIdx = historyIdx + 1;
        setHistoryIdx(nextIdx);
        setInput(history[nextIdx]);
      }
    }
    inputRef.current?.focus();
  };

  const handleShortcut = (key: (typeof EXPANDED_SHORTCUTS)[number]) => {
    switch (key) {
      case 'Ctrl+C':
        setInput('');
        onExecuteCommand('^C');
        inputRef.current?.focus();
        break;
      case 'Ctrl+D':
        setInput('');
        onExecuteCommand('^D');
        inputRef.current?.focus();
        break;
      case 'Ctrl+Z':
        onExecuteCommand('^Z');
        inputRef.current?.focus();
        break;
      case 'Ctrl+L':
        onClear();
        inputRef.current?.focus();
        break;
      case 'Esc':
        setInput('');
        inputRef.current?.focus();
        break;
      case 'Tab':
        handleTabComplete();
        break;
      case 'Up':
        navigateHistory(-1);
        break;
      case 'Down':
        navigateHistory(1);
        break;
      case 'Left':
        moveCaret('left');
        break;
      case 'Right':
        moveCaret('right');
        break;
      case 'Home':
        moveCaret('home');
        break;
      case 'End':
        moveCaret('end');
        break;
      case '|':
      case '/':
      case '-':
      case '~':
        insertTokenAtCursor(key);
        break;
      case '&&':
        insertTokenAtCursor(' && ');
        break;
      case 'Run Gradle Check':
        submitCommand('gradle assembleDebug');
        break;
    }
  };

  return (
    <div className="flex flex-col h-full w-full">
      <div className="flex items-center gap-1.5 h-9 px-3 border-b border-[#2A2A2A] bg-[#000000] overflow-x-auto shrink-0">
        {EXPANDED_SHORTCUTS.map((label) => (
          <button
            key={label}
            type="button"
            onClick={() => handleShortcut(label)}
            className={`h-6 px-2.5 bg-[#121212] hover:bg-[#FFFFFF] text-[#FFFFFF] hover:text-[#000000] border border-[#2A2A2A] font-mono text-[11px] whitespace-nowrap shrink-0 transition-colors ${
              label === 'Run Gradle Check' ? 'border-[#FFFFFF] font-semibold' : ''
            }`}
          >
            {label}
          </button>
        ))}
      </div>

      <section className="relative flex flex-col flex-1 min-h-0 w-full bg-[#000000] border-t border-[#2A2A2A]">
      {/* Terminal header and approval card */}
      <div className="relative flex items-center justify-between min-h-9 px-3 border-b border-[#2A2A2A] bg-[#121212] shrink-0">
        <div className="flex items-center gap-3 min-w-0">
          <span className="text-xs font-semibold text-[#FFFFFF] whitespace-nowrap">
            Terminal
          </span>
          <span className="text-[11px] font-mono text-[#888888] truncate">
            /system/bin/sh · {cwd}
          </span>
        </div>

        <div className="flex items-center gap-1 shrink-0">
          <button
            type="button"
            onClick={onClear}
            title="Clear Terminal"
            aria-label="Clear Terminal"
            className="p-1 text-[#A0A0A0] hover:text-[#FFFFFF]"
          >
            <Trash2 className="w-3.5 h-3.5" />
          </button>
          <button
            type="button"
            onClick={onClose}
            title="Hide Terminal"
            aria-label="Hide Terminal"
            className="p-1 text-[#A0A0A0] hover:text-[#FFFFFF]"
          >
            <X className="w-3.5 h-3.5" />
          </button>
        </div>
        {pendingAiCommand && (
          <div className="absolute z-10 left-2 right-2 top-10 p-2 bg-[#000000] border border-[#FFFFFF] font-mono text-[10px] shadow-lg">
            <div className="text-[#FFFFFF] break-all">AI requests: {pendingAiCommand}</div>
            <div className="flex flex-wrap gap-1.5 mt-2">
              <button type="button" onClick={() => onAllowAiCommand(false)} className="px-2 py-1 bg-[#FFFFFF] text-[#000000] font-bold">Allow &amp; Run</button>
              <button type="button" onClick={() => onAllowAiCommand(true)} className="px-2 py-1 border border-[#FFFFFF] text-[#FFFFFF]">Allow Always for Session</button>
              <button type="button" onClick={onDenyAiCommand} className="px-2 py-1 border border-[#2A2A2A] text-[#FFFFFF]">Deny</button>
            </div>
          </div>
        )}
      </div>

      {/* Output stream with the interactive shell prompt at its bottom. */}
      <div
        ref={outputRef}
        onClick={() => inputRef.current?.focus()}
        className="flex-1 min-h-0 overflow-y-auto px-3 py-2 font-mono text-xs leading-5 space-y-1 cursor-text bg-[#000000]"
      >
        {entries.map((entry) => (
          <div
            key={entry.id}
            className={`whitespace-pre-wrap break-words ${
              entry.type === 'command'
                ? 'text-[#FFFFFF] font-medium'
                : entry.type === 'stderr'
                  ? 'text-[#CE9178]'
                  : entry.type === 'info'
                    ? 'text-[#4EC9B0]'
                    : 'text-[#D4D4D4]'
            }`}
          >
            {entry.text}
          </div>
        ))}
      </div>

      <form
        onSubmit={(e) => {
          e.preventDefault();
          submitCommand();
        }}
        className="flex items-center gap-2 min-h-9 px-3 border-t border-[#2A2A2A] bg-[#000000] shrink-0"
      >
        <span className="font-mono text-xs text-[#FFFFFF] shrink-0 select-none font-semibold">
          omni:{cwd.split('/').pop() || 'local'}$
        </span>
        <input
          ref={inputRef}
          type="text"
          value={input}
          onChange={(e) => setInput(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Tab') {
              e.preventDefault();
              handleTabComplete();
            } else if (e.key === 'ArrowUp') {
              e.preventDefault();
              navigateHistory(-1);
            } else if (e.key === 'ArrowDown') {
              e.preventDefault();
              navigateHistory(1);
            } else if (e.ctrlKey && e.key.toLowerCase() === 'c') {
              e.preventDefault();
              handleShortcut('Ctrl+C');
            } else if (e.ctrlKey && e.key.toLowerCase() === 'l') {
              e.preventDefault();
              handleShortcut('Ctrl+L');
            }
          }}
          placeholder=" "
          className="flex-1 min-w-0 bg-transparent font-mono text-xs text-[#FFFFFF] placeholder:text-[#555555] outline-none"
        />
      </form>
      </section>
    </div>
  );
};
