import React, { useState } from 'react';
import {
  Check,
  CloudUpload,
  GitBranch,
  GitCommitHorizontal,
  GitPullRequest,
  Plus,
  RefreshCw,
  X,
} from 'lucide-react';
import { AuthSession, GitCommit, WorkspaceFile } from '../types/ide';

interface GitSyncDrawerProps {
  open: boolean;
  authSession: AuthSession;
  files: WorkspaceFile[];
  branches: string[];
  activeBranch: string;
  commits: GitCommit[];
  onClose: () => void;
  onToggleStageFile: (path: string) => void;
  onStageAll: () => void;
  onCommit: (message: string) => void;
  onSwitchBranch: (branch: string) => void;
  onCreateBranch: (branch: string) => void;
  onPull: () => void;
  onPush: () => void;
  onCloneUrl: (url: string) => void;
  onRequestAuthUpgrade: () => void;
}

export const GitSyncDrawer: React.FC<GitSyncDrawerProps> = ({
  open,
  authSession,
  files,
  branches,
  activeBranch,
  commits,
  onClose,
  onToggleStageFile,
  onStageAll,
  onCommit,
  onSwitchBranch,
  onCreateBranch,
  onPull,
  onPush,
  onCloneUrl,
  onRequestAuthUpgrade,
}) => {
  const [commitMsg, setCommitMsg] = useState('');
  const [newBranchName, setNewBranchName] = useState('');
  const [cloneUrl, setCloneUrl] = useState('');
  const [statusFeedback, setStatusFeedback] = useState<string | null>(null);

  if (!open) return null;

  const changedFiles = files.filter((f) => f.gitStatus !== null && f.gitStatus !== undefined);
  const stagedCount = changedFiles.filter((f) => f.staged).length;

  const handleCommitSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!commitMsg.trim()) return;
    onCommit(commitMsg.trim());
    setCommitMsg('');
    setStatusFeedback('Commit recorded on local branch.');
  };

  const handleCreateBranch = (e: React.FormEvent) => {
    e.preventDefault();
    const cleaned = newBranchName.trim().replace(/\s+/g, '-');
    if (!cleaned) return;
    onCreateBranch(cleaned);
    setNewBranchName('');
    setStatusFeedback(`Switched to new branch ${cleaned}.`);
  };

  const handleCloneSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!cloneUrl.trim()) return;
    onCloneUrl(cloneUrl.trim());
    setCloneUrl('');
    setStatusFeedback('Cloned remote repository manifest into workspace.');
  };

  return (
    <div
      className="fixed inset-0 z-50 flex justify-end bg-black/75"
      role="dialog"
      aria-modal="true"
      aria-label="Git and GitHub Sync Drawer"
      onClick={onClose}
    >
      <div
        className="w-full max-w-md h-full flex flex-col bg-[#000000] border-l border-[#2A2A2A]"
        onClick={(e) => e.stopPropagation()}
      >
        {/* Header */}
        <div className="flex items-center justify-between px-4 h-12 border-b border-[#2A2A2A] bg-[#121212] shrink-0">
          <div className="flex items-center gap-2">
            <GitBranch className="w-4 h-4 text-[#FFFFFF]" />
            <span className="text-sm font-semibold text-[#FFFFFF]">
              Source Control & GitHub Sync
            </span>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close Source Control"
            className="p-1.5 text-[#A0A0A0] hover:text-[#FFFFFF]"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="flex-1 overflow-y-auto divide-y divide-[#2A2A2A]">
          {/* Hybrid Local/Cloud Connection Summary */}
          <div className="p-4 space-y-3 bg-[#000000]">
            <div className="flex items-center justify-between">
              <span className="text-xs font-mono text-[#888888]">
                {authSession.mode === 'cloud'
                  ? `Cloud Linked · ${authSession.googleEmail}`
                  : 'Local-First Mode · /files/workspaces/local/'}
              </span>
              <span className="text-xs font-mono text-[#FFFFFF] tabular-nums">
                {activeBranch}
              </span>
            </div>

            {authSession.githubConnected ? (
              <div className="p-3 bg-[#121212] border border-[#2A2A2A] space-y-2">
                <div className="flex items-center justify-between text-xs font-mono">
                  <span className="text-[#FFFFFF]">{authSession.githubRepo}</span>
                  <span className="text-[#4EC9B0]">OAuth Connected</span>
                </div>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => {
                      onPull();
                      setStatusFeedback(`Pulled latest commits from origin/${activeBranch}.`);
                    }}
                    className="flex-1 h-8 px-3 bg-[#000000] hover:bg-[#1E1E1E] border border-[#2A2A2A] text-xs font-mono text-[#FFFFFF] flex items-center justify-center gap-1.5"
                  >
                    <RefreshCw className="w-3.5 h-3.5" />
                    <span>Pull</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => {
                      onPush();
                      setStatusFeedback(`Pushed local commits to ${authSession.githubRepo}.`);
                    }}
                    className="flex-1 h-8 px-3 bg-[#FFFFFF] hover:bg-[#E5E5E5] text-xs font-mono font-semibold text-[#000000] flex items-center justify-center gap-1.5"
                  >
                    <CloudUpload className="w-3.5 h-3.5" />
                    <span>Push Origin</span>
                  </button>
                </div>
              </div>
            ) : (
              <button
                type="button"
                onClick={onRequestAuthUpgrade}
                className="w-full h-9 px-3 bg-[#FFFFFF] hover:bg-[#E5E5E5] text-[#000000] text-xs font-mono font-semibold flex items-center justify-center gap-2"
              >
                <CloudUpload className="w-3.5 h-3.5" />
                <span>Connect Google & GitHub to Sync Local Files</span>
              </button>
            )}

            {statusFeedback && (
              <p className="text-xs font-mono text-[#4EC9B0]">{statusFeedback}</p>
            )}
          </div>

          {/* Branch Switcher */}
          <div className="p-4 space-y-3">
            <div className="text-xs font-semibold text-[#FFFFFF]">Branches</div>
            <div className="flex flex-wrap gap-1.5">
              {branches.map((branch) => (
                <button
                  key={branch}
                  type="button"
                  onClick={() => onSwitchBranch(branch)}
                  className={`h-7 px-2.5 text-xs font-mono border transition-colors ${
                    branch === activeBranch
                      ? 'bg-[#FFFFFF] text-[#000000] border-[#FFFFFF] font-semibold'
                      : 'bg-[#121212] text-[#C8C8C8] border-[#2A2A2A] hover:border-[#FFFFFF]'
                  }`}
                >
                  {branch}
                </button>
              ))}
            </div>
            <form onSubmit={handleCreateBranch} className="flex items-center gap-2">
              <input
                type="text"
                value={newBranchName}
                onChange={(e) => setNewBranchName(e.target.value)}
                placeholder="New branch name (e.g. feat/terminal-pty)"
                className="flex-1 min-w-0 h-8 px-2.5 bg-[#121212] border border-[#2A2A2A] focus:border-[#FFFFFF] text-xs font-mono text-[#FFFFFF] placeholder:text-[#666666] outline-none"
              />
              <button
                type="submit"
                className="h-8 px-3 bg-[#121212] hover:bg-[#1E1E1E] border border-[#2A2A2A] text-xs font-mono text-[#FFFFFF] flex items-center gap-1 whitespace-nowrap"
              >
                <Plus className="w-3.5 h-3.5" />
                <span>Branch</span>
              </button>
            </form>
          </div>

          {/* Changed Files & Commit Box */}
          <div className="p-4 space-y-3">
            <div className="flex items-center justify-between">
              <span className="text-xs font-semibold text-[#FFFFFF]">
                Changes ({changedFiles.length})
              </span>
              {changedFiles.length > 0 && (
                <button
                  type="button"
                  onClick={onStageAll}
                  className="text-xs font-mono text-[#A0A0A0] hover:text-[#FFFFFF] underline"
                >
                  Stage All ({stagedCount}/{changedFiles.length})
                </button>
              )}
            </div>

            {changedFiles.length === 0 ? (
              <p className="text-xs font-mono text-[#666666]">
                Working tree clean. Edit any file to track changes.
              </p>
            ) : (
              <div className="border border-[#2A2A2A] divide-y divide-[#2A2A2A] max-h-44 overflow-y-auto">
                {changedFiles.map((file) => (
                  <button
                    key={file.path}
                    type="button"
                    onClick={() => onToggleStageFile(file.path)}
                    className="w-full flex items-center justify-between px-2.5 h-8 bg-[#000000] hover:bg-[#121212] text-left"
                  >
                    <div className="flex items-center gap-2 min-w-0">
                      <span
                        className={`w-4 h-4 border flex items-center justify-center shrink-0 ${
                          file.staged
                            ? 'bg-[#FFFFFF] border-[#FFFFFF] text-[#000000]'
                            : 'border-[#555555]'
                        }`}
                      >
                        {file.staged && <Check className="w-3 h-3" />}
                      </span>
                      <span className="text-xs font-mono text-[#D4D4D4] truncate">
                        {file.path}
                      </span>
                    </div>
                    <span
                      className={`text-xs font-mono font-semibold ml-2 shrink-0 ${
                        file.gitStatus === 'M'
                          ? 'text-[#DCDCAA]'
                          : file.gitStatus === 'A'
                            ? 'text-[#4EC9B0]'
                            : 'text-[#CE9178]'
                      }`}
                    >
                      {file.gitStatus}
                    </span>
                  </button>
                ))}
              </div>
            )}

            <form onSubmit={handleCommitSubmit} className="space-y-2">
              <input
                type="text"
                value={commitMsg}
                onChange={(e) => setCommitMsg(e.target.value)}
                placeholder="Commit message (e.g. feat: wire JGit sync)"
                className="w-full h-9 px-2.5 bg-[#121212] border border-[#2A2A2A] focus:border-[#FFFFFF] text-xs font-mono text-[#FFFFFF] placeholder:text-[#666666] outline-none"
              />
              <button
                type="submit"
                disabled={!commitMsg.trim() || changedFiles.length === 0}
                className="w-full h-9 bg-[#FFFFFF] hover:bg-[#E5E5E5] disabled:opacity-40 text-[#000000] text-xs font-mono font-semibold flex items-center justify-center gap-1.5"
              >
                <GitCommitHorizontal className="w-4 h-4" />
                <span>Commit Staged Changes</span>
              </button>
            </form>
          </div>

          {/* Clone Repository URL */}
          <div className="p-4 space-y-2">
            <div className="text-xs font-semibold text-[#FFFFFF]">
              Clone Repository (JGit)
            </div>
            <form onSubmit={handleCloneSubmit} className="flex items-center gap-2">
              <input
                type="url"
                value={cloneUrl}
                onChange={(e) => setCloneUrl(e.target.value)}
                placeholder="https://github.com/user/repo.git"
                className="flex-1 min-w-0 h-8 px-2.5 bg-[#121212] border border-[#2A2A2A] focus:border-[#FFFFFF] text-xs font-mono text-[#FFFFFF] placeholder:text-[#666666] outline-none"
              />
              <button
                type="submit"
                className="h-8 px-3 bg-[#121212] hover:bg-[#1E1E1E] border border-[#2A2A2A] text-xs font-mono text-[#FFFFFF] flex items-center gap-1 whitespace-nowrap"
              >
                <GitPullRequest className="w-3.5 h-3.5" />
                <span>Clone</span>
              </button>
            </form>
          </div>

          {/* Commit History */}
          <div className="p-4 space-y-2.5">
            <div className="text-xs font-semibold text-[#FFFFFF]">
              Recent Commits
            </div>
            <div className="space-y-2">
              {commits.map((c) => (
                <div
                  key={c.hash}
                  className="p-2.5 bg-[#121212] border border-[#2A2A2A] space-y-1"
                >
                  <div className="flex items-center justify-between text-[11px] font-mono">
                    <span className="text-[#569CD6]">{c.hash}</span>
                    <span className="text-[#888888] tabular-nums">
                      {c.branch} · {c.timestamp}
                    </span>
                  </div>
                  <p className="text-xs text-[#FFFFFF]">{c.message}</p>
                </div>
              ))}
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
