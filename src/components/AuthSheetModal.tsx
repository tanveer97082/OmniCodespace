import React, { useState } from 'react';
import { Check, CloudUpload, FolderLock, Github, ShieldCheck, X } from 'lucide-react';
import { AuthSession } from '../types/ide';

interface AuthSheetModalProps {
  open: boolean;
  authSession: AuthSession;
  onClose: () => void;
  onSelectLocalMode: () => void;
  onCompleteNativeGoogleSignIn: (email: string, name: string) => void;
  onConnectGitHub: (username: string, repo: string) => void;
  onSignOut: () => void;
}

const DEVICE_GMAIL_ACCOUNTS = [
  { name: 'Developer Primary', email: 'dev.workspace@gmail.com' },
  { name: 'Android Studio Build', email: 'omni.android@gmail.com' },
];

export const AuthSheetModal: React.FC<AuthSheetModalProps> = ({
  open,
  authSession,
  onClose,
  onSelectLocalMode,
  onCompleteNativeGoogleSignIn,
  onConnectGitHub,
  onSignOut,
}) => {
  const [step, setStep] = useState<'main' | 'android-picker' | 'github-repo'>('main');
  const [repoName, setRepoName] = useState('omnicodespace-android-ide');
  const [githubUser, setGithubUser] = useState('omnicodespace-dev');

  if (!open) return null;

  const resetAndClose = () => {
    setStep('main');
    onClose();
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-black/80 p-0 sm:p-4"
      role="dialog"
      aria-modal="true"
      aria-label="Account and Hybrid Cloud Sync"
      onClick={resetAndClose}
    >
      <div
        className="w-full max-w-md bg-[#000000] border border-[#2A2A2A]"
        onClick={(e) => e.stopPropagation()}
      >
        {/* Header */}
        <div className="flex items-center justify-between px-5 py-4 border-b border-[#2A2A2A] bg-[#121212]">
          <div>
            <h2 className="text-base font-semibold text-[#FFFFFF]">
              {step === 'android-picker'
                ? 'Choose a Google Account'
                : step === 'github-repo'
                  ? 'Connect GitHub Repository'
                  : 'Account & Hybrid Sync'}
            </h2>
            <p className="text-xs font-mono text-[#888888] mt-0.5">
              {step === 'android-picker'
                ? 'AndroidX CredentialManager · No browser redirect'
                : step === 'github-repo'
                  ? 'Supabase GitHub OAuth (repo, workflow)'
                  : authSession.mode === 'cloud'
                    ? `Signed in · ${authSession.googleEmail}`
                    : 'Local-First Mode (/files/workspaces/local/)'}
            </p>
          </div>
          <button
            type="button"
            onClick={resetAndClose}
            aria-label="Close Account Sheet"
            className="p-1.5 text-[#A0A0A0] hover:text-[#FFFFFF]"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Body */}
        <div className="p-5 space-y-4">
          {step === 'main' && (
            <>
              {authSession.mode === 'local' ? (
                <>
                  <p className="text-xs text-[#C8C8C8] leading-relaxed">
                    Sign in natively with Android CredentialManager to exchange your Google
                    IDToken directly with Supabase Auth, or stay offline in Local-First mode.
                    All local files are preserved when you upgrade to Cloud Sync.
                  </p>

                  <div className="space-y-2.5">
                    <button
                      type="button"
                      onClick={() => setStep('android-picker')}
                      className="w-full h-11 px-4 bg-[#FFFFFF] hover:bg-[#E5E5E5] text-[#000000] text-sm font-semibold flex items-center justify-center gap-2 transition-colors"
                    >
                      <ShieldCheck className="w-4 h-4" />
                      <span>Continue with Google</span>
                    </button>

                    <button
                      type="button"
                      onClick={() => {
                        onSelectLocalMode();
                        resetAndClose();
                      }}
                      className="w-full h-11 px-4 bg-[#000000] hover:bg-[#121212] text-[#FFFFFF] border border-[#FFFFFF] text-xs font-mono font-medium flex items-center justify-center gap-2 transition-colors"
                    >
                      <FolderLock className="w-4 h-4" />
                      <span>Skip Login (Work Locally)</span>
                    </button>
                  </div>
                </>
              ) : (
                <div className="space-y-4">
                  <div className="p-3.5 bg-[#121212] border border-[#2A2A2A] space-y-1.5">
                    <div className="flex items-center justify-between">
                      <span className="text-xs font-semibold text-[#FFFFFF]">
                        Supabase Google Session
                      </span>
                      <span className="text-xs font-mono text-[#4EC9B0] flex items-center gap-1">
                        <Check className="w-3.5 h-3.5" /> Verified
                      </span>
                    </div>
                    <p className="text-xs font-mono text-[#A0A0A0]">
                      {authSession.googleEmail}
                    </p>
                    <p className="text-[11px] font-mono text-[#666666]">
                      UID: {authSession.supabaseUserId}
                    </p>
                  </div>

                  {authSession.githubConnected ? (
                    <div className="p-3.5 bg-[#121212] border border-[#2A2A2A] space-y-1.5">
                      <div className="flex items-center justify-between">
                        <span className="text-xs font-semibold text-[#FFFFFF]">
                          GitHub Sync Linked
                        </span>
                        <span className="text-xs font-mono text-[#4EC9B0]">
                          AES256-GCM Vault
                        </span>
                      </div>
                      <p className="text-xs font-mono text-[#A0A0A0]">
                        Repo: {authSession.githubRepo}
                      </p>
                      <p className="text-[11px] font-mono text-[#666666]">
                        Synced to Supabase user_workspaces · {authSession.lastSyncedAt}
                      </p>
                    </div>
                  ) : (
                    <button
                      type="button"
                      onClick={() => setStep('github-repo')}
                      className="w-full h-11 px-4 bg-[#FFFFFF] hover:bg-[#E5E5E5] text-[#000000] text-xs font-mono font-semibold flex items-center justify-center gap-2"
                    >
                      <Github className="w-4 h-4" />
                      <span>Connect GitHub & Push Local Workspace</span>
                    </button>
                  )}

                  <div className="flex items-center gap-2 pt-2 border-t border-[#2A2A2A]">
                    <button
                      type="button"
                      onClick={() => {
                        onSignOut();
                        setStep('main');
                      }}
                      className="flex-1 h-9 px-3 bg-[#121212] hover:bg-[#1E1E1E] border border-[#2A2A2A] text-xs font-mono text-[#FFFFFF]"
                    >
                      Switch to Local Mode
                    </button>
                    <button
                      type="button"
                      onClick={resetAndClose}
                      className="flex-1 h-9 px-3 bg-[#FFFFFF] text-[#000000] text-xs font-mono font-semibold"
                    >
                      Done
                    </button>
                  </div>
                </div>
              )}
            </>
          )}

          {step === 'android-picker' && (
            <div className="space-y-3">
              <p className="text-xs text-[#A0A0A0]">
                Select a Gmail account on this device. The returned Google IDToken is passed
                directly to <span className="font-mono text-[#FFFFFF]">supabase.auth.signInWith(IDToken)</span>.
              </p>

              <div className="divide-y divide-[#2A2A2A] border border-[#2A2A2A]">
                {DEVICE_GMAIL_ACCOUNTS.map((acc) => (
                  <button
                    key={acc.email}
                    type="button"
                    onClick={() => {
                      onCompleteNativeGoogleSignIn(acc.email, acc.name);
                      setStep('github-repo');
                    }}
                    className="w-full px-4 py-3 bg-[#000000] hover:bg-[#121212] text-left flex items-center justify-between transition-colors"
                  >
                    <div>
                      <div className="text-sm font-medium text-[#FFFFFF]">{acc.name}</div>
                      <div className="text-xs font-mono text-[#888888]">{acc.email}</div>
                    </div>
                    <span className="text-xs font-mono text-[#FFFFFF]">Select</span>
                  </button>
                ))}
              </div>

              <button
                type="button"
                onClick={() => setStep('main')}
                className="w-full h-9 border border-[#2A2A2A] text-xs font-mono text-[#A0A0A0] hover:text-[#FFFFFF]"
              >
                Back
              </button>
            </div>
          )}

          {step === 'github-repo' && (
            <form
              onSubmit={(e) => {
                e.preventDefault();
                const cleanUser = githubUser.trim() || 'omnicodespace-dev';
                const cleanRepo = repoName.trim() || 'omnicodespace-android-ide';
                onConnectGitHub(cleanUser, `${cleanUser}/${cleanRepo}`);
                resetAndClose();
              }}
              className="space-y-3.5"
            >
              <p className="text-xs text-[#A0A0A0]">
                Link GitHub OAuth (<span className="font-mono text-[#FFFFFF]">repo</span>,{' '}
                <span className="font-mono text-[#FFFFFF]">workflow</span>) to push your local
                Android project without losing any edits.
              </p>

              <div className="space-y-1">
                <label className="text-xs font-mono text-[#A0A0A0]">GitHub Username</label>
                <input
                  type="text"
                  value={githubUser}
                  onChange={(e) => setGithubUser(e.target.value)}
                  className="w-full h-9 px-3 bg-[#121212] border border-[#2A2A2A] focus:border-[#FFFFFF] text-xs font-mono text-[#FFFFFF] outline-none"
                />
              </div>

              <div className="space-y-1">
                <label className="text-xs font-mono text-[#A0A0A0]">
                  Target Repository Name
                </label>
                <input
                  type="text"
                  value={repoName}
                  onChange={(e) => setRepoName(e.target.value)}
                  className="w-full h-9 px-3 bg-[#121212] border border-[#2A2A2A] focus:border-[#FFFFFF] text-xs font-mono text-[#FFFFFF] outline-none"
                />
              </div>

              <button
                type="submit"
                className="w-full h-10 bg-[#FFFFFF] hover:bg-[#E5E5E5] text-[#000000] text-xs font-mono font-semibold flex items-center justify-center gap-2"
              >
                <CloudUpload className="w-4 h-4" />
                <span>Authorize GitHub & Push Local Workspace</span>
              </button>
            </form>
          )}
        </div>
      </div>
    </div>
  );
};
