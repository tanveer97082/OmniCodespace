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
}

export const TerminalPanel: React.FC<TerminalPanelProps> = ({
  entries,
  cwd,
  files,
  toolchains,
  onExecuteCommand,
  onClear,
  onClose,
}) => {
  const [input, setInput] = useState('');
  const [history, setHistory] = useState<string[]>([
    'ls',
    'git status',
    'kotlinc -version',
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
      ...files.map((f) => f.path),
    ];

    const match = candidates.find((c) => c.startsWith(last));
    if (match) {
      parts[parts.length - 1] = match;
      setInput(parts.join(' '));
    }
    inputRef.current?.focus();
  };

  const handleCtrlC = () => {
    setInput('');
    onExecuteCommand('^C');
    inputRef.current?.focus();
  };

  const handleEsc = () => {
    setInput('');
    inputRef.current?.focus();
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

  return (
    <section className="flex flex-col h-full w-full bg-[#000000] border-t border-[#2A2A2A]">
      {/* Terminal Header */}
      <div className="flex items-center justify-between h-9 px-3 border-b border-[#2A2A2A] bg-[#121212] shrink-0">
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
      </div>

      {/* Scrollable Output */}
      <div
        ref={outputRef}
        onClick={() => inputRef.current?.focus()}
        className="flex-1 overflow-y-auto px-3 py-2.5 font-mono text-xs leading-5 space-y-1 cursor-text"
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

      {/* Prompt Input Row */}
      <form
        onSubmit={(e) => {
          e.preventDefault();
          submitCommand();
        }}
        className="flex items-center gap-2 h-9 px-3 border-t border-[#2A2A2A] bg-[#000000] shrink-0"
      >
        <span className="font-mono text-xs text-[#4EC9B0] shrink-0 select-none">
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
              handleCtrlC();
            }
          }}
          placeholder="Type help, ls, git status, gradle assembleDebug, python3 --version..."
          className="flex-1 min-w-0 bg-transparent font-mono text-xs text-[#FFFFFF] placeholder:text-[#555555] outline-none"
        />
      </form>

      {/* Virtual Hardware Keys Bar (Ctrl, Esc, Tab, Arrows) */}
      <div className="flex items-center gap-1.5 h-9 px-3 border-t border-[#2A2A2A] bg-[#121212] overflow-x-auto shrink-0">
        <button
          type="button"
          onClick={handleCtrlC}
          className="h-6 px-2.5 bg-[#000000] hover:bg-[#FFFFFF] text-[#FFFFFF] hover:text-[#000000] border border-[#2A2A2A] font-mono text-[11px] whitespace-nowrap transition-colors"
        >
          Ctrl+C
        </button>
        <button
          type="button"
          onClick={handleEsc}
          className="h-6 px-2.5 bg-[#000000] hover:bg-[#FFFFFF] text-[#FFFFFF] hover:text-[#000000] border border-[#2A2A2A] font-mono text-[11px] whitespace-nowrap transition-colors"
        >
          Esc
        </button>
        <button
          type="button"
          onClick={handleTabComplete}
          className="h-6 px-2.5 bg-[#000000] hover:bg-[#FFFFFF] text-[#FFFFFF] hover:text-[#000000] border border-[#2A2A2A] font-mono text-[11px] whitespace-nowrap transition-colors"
        >
          Tab
        </button>
        <button
          type="button"
          onClick={() => navigateHistory(-1)}
          className="h-6 px-2.5 bg-[#000000] hover:bg-[#FFFFFF] text-[#FFFFFF] hover:text-[#000000] border border-[#2A2A2A] font-mono text-[11px] whitespace-nowrap transition-colors"
        >
          Up
        </button>
        <button
          type="button"
          onClick={() => navigateHistory(1)}
          className="h-6 px-2.5 bg-[#000000] hover:bg-[#FFFFFF] text-[#FFFFFF] hover:text-[#000000] border border-[#2A2A2A] font-mono text-[11px] whitespace-nowrap transition-colors"
        >
          Down
        </button>
        <button
          type="button"
          onClick={() => submitCommand('gradle assembleDebug')}
          className="h-6 px-2.5 bg-[#000000] hover:bg-[#FFFFFF] text-[#FFFFFF] hover:text-[#000000] border border-[#2A2A2A] font-mono text-[11px] whitespace-nowrap transition-colors ml-auto"
        >
          Run Gradle Check
        </button>
      </div>
    </section>
  );
};
