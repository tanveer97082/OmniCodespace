import React from 'react';
import { Check, Download, Terminal as TerminalIcon, Trash2, X } from 'lucide-react';
import { ToolchainItem } from '../types/ide';

interface ToolchainModalProps {
  open: boolean;
  toolchains: ToolchainItem[];
  onInstall: (id: string) => void;
  onUninstall: (id: string) => void;
  onRunVerify: (verifyCmd: string) => void;
  onClose: () => void;
}

export const ToolchainModal: React.FC<ToolchainModalProps> = ({
  open,
  toolchains,
  onInstall,
  onUninstall,
  onRunVerify,
  onClose,
}) => {
  if (!open) return null;

  const installedCount = toolchains.filter((t) => t.status === 'installed').length;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-4"
      role="dialog"
      aria-modal="true"
      aria-label="Toolchains and Runtimes Manager"
      onClick={onClose}
    >
      <div
        className="w-full max-w-2xl max-h-[85vh] flex flex-col bg-[#000000] border border-[#2A2A2A]"
        onClick={(e) => e.stopPropagation()}
      >
        {/* Header */}
        <div className="flex items-center justify-between px-5 py-4 border-b border-[#2A2A2A] bg-[#121212] shrink-0">
          <div>
            <h2 className="text-base font-semibold text-[#FFFFFF]">
              Toolchains & Runtimes
            </h2>
            <p className="text-xs font-mono text-[#888888] mt-0.5 tabular-nums">
              {installedCount} of {toolchains.length} installed · Target prefix /files/usr/bin
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close Toolchains Manager"
            className="p-1.5 text-[#A0A0A0] hover:text-[#FFFFFF] border border-transparent hover:border-[#2A2A2A]"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* List */}
        <div className="flex-1 overflow-y-auto divide-y divide-[#2A2A2A]">
          {toolchains.map((item) => {
            const isWorking =
              item.status === 'downloading' || item.status === 'extracting';
            const isInstalled = item.status === 'installed';

            return (
              <div
                key={item.id}
                className="px-5 py-4 bg-[#000000] hover:bg-[#0A0A0A] transition-colors"
              >
                <div className="flex items-start justify-between gap-4">
                  <div className="min-w-0 flex-1">
                    <div className="flex items-center gap-2.5 flex-wrap">
                      <span className="text-sm font-semibold text-[#FFFFFF]">
                        {item.name}
                      </span>
                      <span className="text-xs font-mono text-[#888888] tabular-nums">
                        v{item.version} · {item.sizeMb} MB · usr/bin/{item.binary}
                      </span>
                    </div>
                    <p className="text-xs text-[#A0A0A0] mt-1">{item.description}</p>
                    <p className="text-[11px] font-mono text-[#666666] mt-1.5 truncate">
                      {item.installScript}
                    </p>
                  </div>

                  <div className="flex items-center gap-2 shrink-0">
                    {isInstalled ? (
                      <>
                        <button
                          type="button"
                          onClick={() => {
                            onRunVerify(item.verifyCmd);
                            onClose();
                          }}
                          title={`Run ${item.verifyCmd} in terminal`}
                          className="h-8 px-3 bg-[#121212] hover:bg-[#1E1E1E] border border-[#2A2A2A] text-xs font-mono text-[#FFFFFF] flex items-center gap-1.5 whitespace-nowrap"
                        >
                          <TerminalIcon className="w-3.5 h-3.5" />
                          <span>Verify</span>
                        </button>
                        <button
                          type="button"
                          onClick={() => onUninstall(item.id)}
                          title={`Remove ${item.name}`}
                          aria-label={`Uninstall ${item.name}`}
                          className="h-8 px-2.5 bg-[#000000] hover:bg-[#121212] border border-[#2A2A2A] text-[#888888] hover:text-[#FFFFFF]"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </>
                    ) : (
                      <button
                        type="button"
                        disabled={isWorking}
                        onClick={() => onInstall(item.id)}
                        className="h-8 px-3.5 bg-[#FFFFFF] hover:bg-[#E5E5E5] text-[#000000] text-xs font-mono font-semibold flex items-center gap-1.5 disabled:opacity-60 whitespace-nowrap"
                      >
                        {isWorking ? (
                          <span className="tabular-nums">
                            {item.status === 'downloading'
                              ? `Downloading ${item.progress}%`
                              : 'Extracting...'}
                          </span>
                        ) : (
                          <>
                            <Download className="w-3.5 h-3.5" />
                            <span>Install</span>
                          </>
                        )}
                      </button>
                    )}
                  </div>
                </div>

                {/* Live Progress Bar */}
                {isWorking && (
                  <div className="mt-3">
                    <div className="w-full h-1 bg-[#2A2A2A] overflow-hidden">
                      <div
                        className="h-full bg-[#FFFFFF] transition-all duration-150"
                        style={{ width: `${item.progress}%` }}
                      />
                    </div>
                  </div>
                )}

                {isInstalled && (
                  <div className="mt-2 flex items-center gap-1.5 text-[11px] font-mono text-[#4EC9B0]">
                    <Check className="w-3 h-3" />
                    <span>Available on PATH ($HOME/usr/bin/{item.binary})</span>
                  </div>
                )}
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
};
