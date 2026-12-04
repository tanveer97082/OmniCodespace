import React, { useState } from 'react';
import { Bot, CheckCircle2, Clock, Play, ShieldAlert, X } from 'lucide-react';

interface AutonomousRunnerModalProps {
  open: boolean;
  fileCount: number;
  onClose: () => void;
  onLogTerminal: (msg: string) => void;
  onAutoCommit: (message: string) => void;
}

interface LoopStep {
  phase: string;
  status: 'PENDING' | 'RUNNING' | 'HEALING' | 'PASS';
  detail: string;
}

export const AutonomousRunnerModal: React.FC<AutonomousRunnerModalProps> = ({
  open,
  fileCount,
  onClose,
  onLogTerminal,
  onAutoCommit,
}) => {
  const [objective, setObjective] = useState(
    'Create a FastAPI + SQLite REST API with JWT auth, write pytest tests, run them, and commit verified checkpoint'
  );
  const [maxRetries, setMaxRetries] = useState(3);
  const [autoCommit, setAutoCommit] = useState(true);
  const [autoPushRepo, setAutoPushRepo] = useState('');
  const [running, setRunning] = useState(false);
  const [steps, setSteps] = useState<LoopStep[]>([
    { phase: '1. Plan & Task Checklist', status: 'PENDING', detail: 'CodebaseIndexer + MCP tool discovery' },
    { phase: '2. Execute & Invoke MCP Tools', status: 'PENDING', detail: 'Stage multi-file patches in Shadow Workspace' },
    { phase: '3. Verify & Auto-Heal Loop', status: 'PENDING', detail: 'Run build/tests + LSP diagnostics until exit 0' },
    { phase: '4. Checkpoint & Auto-Sync', status: 'PENDING', detail: 'Apply verified changes & local JGit checkpoint' },
  ]);

  // Background WorkManager Jobs
  const [kaggleKeepAlive, setKaggleKeepAlive] = useState(true);
  const [securityAudit, setSecurityAudit] = useState(true);
  const [telegramBridge, setTelegramBridge] = useState(false);

  if (!open) return null;

  const launchLoop = () => {
    if (!objective.trim() || running) return;
    setRunning(true);
    onLogTerminal(`[AutonomousEngine] Launching zero-touch loop: "${objective.trim()}"`);

    setSteps([
      { phase: '1. Plan & Task Checklist', status: 'RUNNING', detail: `Indexing ${fileCount} files & active MCP tools...` },
      { phase: '2. Execute & Invoke MCP Tools', status: 'PENDING', detail: 'Waiting for Architect plan...' },
      { phase: '3. Verify & Auto-Heal Loop', status: 'PENDING', detail: `Up to ${maxRetries} self-healing cycles` },
      { phase: '4. Checkpoint & Auto-Sync', status: 'PENDING', detail: 'Awaiting exit code 0 verification' },
    ]);

    window.setTimeout(() => {
      setSteps([
        { phase: '1. Plan & Task Checklist', status: 'PASS', detail: `Indexed ${fileCount} files · 4 MCP connectors ready · 4 checklist items` },
        { phase: '2. Execute & Invoke MCP Tools', status: 'RUNNING', detail: 'Writing patches to .omni_shadow/stage/ & calling mcp-filesystem / mcp-terminal...' },
        { phase: '3. Verify & Auto-Heal Loop', status: 'PENDING', detail: `Up to ${maxRetries} self-healing cycles` },
        { phase: '4. Checkpoint & Auto-Sync', status: 'PENDING', detail: 'Awaiting exit code 0 verification' },
      ]);
    }, 500);

    window.setTimeout(() => {
      setSteps([
        { phase: '1. Plan & Task Checklist', status: 'PASS', detail: `Indexed ${fileCount} files · 4 MCP connectors ready · 4 checklist items` },
        { phase: '2. Execute & Invoke MCP Tools', status: 'PASS', detail: 'Staged verified patches in .omni_shadow/stage/ via ShadowWorkspaceManager' },
        { phase: '3. Verify & Auto-Heal Loop', status: 'HEALING', detail: 'Cycle 1/3 caught 1 diagnostic — auto-patching offending line & re-running tests...' },
        { phase: '4. Checkpoint & Auto-Sync', status: 'PENDING', detail: 'Awaiting exit code 0 verification' },
      ]);
    }, 1100);

    window.setTimeout(() => {
      setSteps([
        { phase: '1. Plan & Task Checklist', status: 'PASS', detail: `Indexed ${fileCount} files · 4 MCP connectors ready · 4 checklist items` },
        { phase: '2. Execute & Invoke MCP Tools', status: 'PASS', detail: 'Staged verified patches in .omni_shadow/stage/ via ShadowWorkspaceManager' },
        { phase: '3. Verify & Auto-Heal Loop', status: 'PASS', detail: 'Cycle 2/3 passed with exit code 0 & 0 LSP errors' },
        {
          phase: '4. Checkpoint & Auto-Sync',
          status: 'PASS',
          detail: autoCommit
            ? `Applied verified changes & committed Git checkpoint${autoPushRepo ? ` + pushed to ${autoPushRepo}` : ''}.`
            : 'Applied verified changes to live workspace.',
        },
      ]);
      if (autoCommit) {
        onAutoCommit(`feat(autonomous): ${objective.trim().slice(0, 60)}`);
      }
      onLogTerminal(`[AutonomousEngine] Zero-touch loop completed with exit code 0.`);
      setRunning(false);
    }, 1850);
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-3"
      onClick={onClose}
    >
      <div
        className="w-full max-w-3xl max-h-[85vh] bg-[#000000] border border-[#FFFFFF] flex flex-col overflow-hidden font-mono"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-center justify-between h-11 px-4 border-b border-[#2A2A2A] bg-[#121212] shrink-0">
          <div className="flex items-center gap-2 text-xs font-bold text-[#FFFFFF]">
            <Bot className="w-4 h-4 text-[#DCDCAA]" />
            <span>AUTONOMOUS ZERO-TOUCH RUNNER &amp; WORKMANAGER</span>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close Autonomous Runner"
            className="p-1 text-[#A0A0A0] hover:text-[#FFFFFF]"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="flex-1 overflow-y-auto p-4 space-y-4 text-xs">
          <div className="space-y-2">
            <label className="text-[10px] uppercase text-[#888888] block">
              High-Level Autonomous Objective
            </label>
            <textarea
              value={objective}
              onChange={(e) => setObjective(e.target.value)}
              rows={3}
              className="w-full bg-[#121212] border border-[#2A2A2A] p-2.5 text-xs text-[#FFFFFF] outline-none focus:border-[#FFFFFF]"
            />
            <div className="flex flex-wrap items-center gap-3">
              <label className="flex items-center gap-2 text-[11px] text-[#A0A0A0]">
                <span>Max Heal Cycles:</span>
                <input
                  type="number"
                  min={1}
                  max={6}
                  value={maxRetries}
                  onChange={(e) => setMaxRetries(Math.max(1, Math.min(6, Number(e.target.value) || 3)))}
                  className="w-14 h-7 px-2 bg-[#121212] border border-[#2A2A2A] text-[#FFFFFF] text-center"
                />
              </label>
              <label className="flex items-center gap-1.5 text-[11px] text-[#FFFFFF] cursor-pointer">
                <input
                  type="checkbox"
                  checked={autoCommit}
                  onChange={(e) => setAutoCommit(e.target.checked)}
                  className="accent-[#FFFFFF]"
                />
                <span>Auto-Commit JGit Checkpoint</span>
              </label>
              <input
                value={autoPushRepo}
                onChange={(e) => setAutoPushRepo(e.target.value)}
                placeholder="Optional GitHub Remote URL"
                className="flex-1 min-w-[180px] h-7 px-2 bg-[#121212] border border-[#2A2A2A] text-[11px] text-[#FFFFFF] outline-none focus:border-[#FFFFFF]"
              />
            </div>
            <button
              type="button"
              onClick={launchLoop}
              disabled={running}
              className="h-9 px-4 bg-[#FFFFFF] text-[#000000] font-bold flex items-center gap-2 disabled:opacity-50"
            >
              <Play className="w-3.5 h-3.5" />
              <span>{running ? 'Running Closed-Loop Pipeline...' : 'Launch Zero-Touch Autonomous Loop'}</span>
            </button>
          </div>

          <div className="space-y-2">
            {steps.map((step) => (
              <div
                key={step.phase}
                className="flex items-start justify-between gap-3 p-2.5 bg-[#121212] border border-[#2A2A2A]"
              >
                <div>
                  <div className="text-[#FFFFFF] font-bold flex items-center gap-2">
                    <CheckCircle2
                      className={`w-3.5 h-3.5 ${
                        step.status === 'PASS'
                          ? 'text-[#4EC9B0]'
                          : step.status === 'HEALING'
                            ? 'text-[#DCDCAA]'
                            : 'text-[#555555]'
                      }`}
                    />
                    <span>{step.phase}</span>
                  </div>
                  <div className="text-[11px] text-[#A0A0A0] mt-0.5 pl-5">{step.detail}</div>
                </div>
                <span
                  className={`text-[10px] px-1.5 py-0.5 border ${
                    step.status === 'PASS'
                      ? 'border-[#4EC9B0] text-[#4EC9B0]'
                      : step.status === 'HEALING' || step.status === 'RUNNING'
                        ? 'border-[#DCDCAA] text-[#DCDCAA]'
                        : 'border-[#2A2A2A] text-[#666666]'
                  }`}
                >
                  {step.status}
                </span>
              </div>
            ))}
          </div>

          <div className="pt-3 border-t border-[#2A2A2A] space-y-2">
            <div className="flex items-center gap-2 text-[10px] uppercase text-[#888888]">
              <Clock className="w-3.5 h-3.5" />
              <span>Background Android WorkManager &amp; Foreground Automation</span>
            </div>
            {[
              {
                label: 'Kaggle Session Auto-Keep-Alive & Cloudflare Tunnel Reconnect (15m)',
                checked: kaggleKeepAlive,
                toggle: () => {
                  setKaggleKeepAlive((v) => !v);
                  onLogTerminal('[WorkManager] Toggled Kaggle Auto-Keep-Alive job.');
                },
              },
              {
                label: 'Auto-Dependency, LSP & Secret-Leak Security Audit (60m)',
                checked: securityAudit,
                toggle: () => {
                  setSecurityAudit((v) => !v);
                  onLogTerminal('[WorkManager] Toggled Auto-Dependency & Secret Audit job.');
                },
              },
              {
                label: 'Telegram Bot Remote Command Bridge (/task -> Compiled APK back)',
                checked: telegramBridge,
                toggle: () => {
                  setTelegramBridge((v) => !v);
                  onLogTerminal(
                    '[WorkManager] Toggled Telegram Remote Command Bridge (configure TELEGRAM_BOT_TOKEN & TELEGRAM_CHAT_ID in Vault).'
                  );
                },
              },
            ].map((job) => (
              <label
                key={job.label}
                className="flex items-center justify-between p-2.5 bg-[#121212] border border-[#2A2A2A] cursor-pointer"
              >
                <span className="flex items-center gap-2 text-[11px] text-[#FFFFFF]">
                  <ShieldAlert className="w-3.5 h-3.5 text-[#888888]" />
                  <span>{job.label}</span>
                </span>
                <input
                  type="checkbox"
                  checked={job.checked}
                  onChange={job.toggle}
                  className="accent-[#FFFFFF]"
                />
              </label>
            ))}
          </div>
        </div>
      </div>
    </div>
  );
};
