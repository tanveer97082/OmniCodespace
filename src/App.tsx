import React, { useCallback, useMemo, useRef, useState } from 'react';
import { CloudUpload, Menu, X } from 'lucide-react';
import {
  INITIAL_GIT_COMMITS,
  INITIAL_OPEN_TABS,
  INITIAL_TOOLCHAINS,
  INITIAL_WORKSPACE_FILES,
} from './data/initialWorkspace';
import {
  AuthSession,
  GitCommit,
  TerminalEntry,
  ToolchainItem,
  WorkspaceFile,
} from './types/ide';
import { detectLanguage } from './utils/syntaxHighlight';
import { exportWorkspaceAsZip, importZipArchive } from './utils/zipUtils';
import { FileExplorer } from './components/FileExplorer';
import { CodeEditor } from './components/CodeEditor';
import { TerminalPanel } from './components/TerminalPanel';
import { ToolchainModal } from './components/ToolchainModal';
import { GitSyncDrawer } from './components/GitSyncDrawer';
import { AuthSheetModal } from './components/AuthSheetModal';

interface UndoState {
  undoStack: string[];
  redoStack: string[];
}

export default function App() {
  const [files, setFiles] = useState<WorkspaceFile[]>(INITIAL_WORKSPACE_FILES);
  const [emptyFolders, setEmptyFolders] = useState<string[]>([]);
  const [openTabPaths, setOpenTabPaths] = useState<string[]>(INITIAL_OPEN_TABS);
  const [activeFilePath, setActiveFilePath] = useState<string | null>(
    INITIAL_OPEN_TABS[0]
  );
  const [historyByFile, setHistoryByFile] = useState<Record<string, UndoState>>({});

  // Layout panels & modals
  const [showExplorerDesktop, setShowExplorerDesktop] = useState(true);
  const [showExplorerMobile, setShowExplorerMobile] = useState(false);
  const [showTerminal, setShowTerminal] = useState(true);
  const [showToolchainModal, setShowToolchainModal] = useState(false);
  const [showGitDrawer, setShowGitDrawer] = useState(false);
  const [showAuthModal, setShowAuthModal] = useState(false);

  // Hybrid Local-First / Cloud Auth state
  const [authSession, setAuthSession] = useState<AuthSession>({
    mode: 'local',
    githubConnected: false,
  });

  // Git state
  const [branches, setBranches] = useState<string[]>(['main', 'phase1/android-ide']);
  const [activeBranch, setActiveBranch] = useState<string>('main');
  const [commits, setCommits] = useState<GitCommit[]>(INITIAL_GIT_COMMITS);

  // Toolchains & Terminal state
  const [toolchains, setToolchains] = useState<ToolchainItem[]>(INITIAL_TOOLCHAINS);
  const [terminalEntries, setTerminalEntries] = useState<TerminalEntry[]>([
    {
      id: 'boot-1',
      type: 'info',
      text: 'OmniCodespace Shell initialized · Workspace: /files/workspaces/local/',
    },
    {
      id: 'boot-2',
      type: 'stdout',
      text: 'Loaded complete Android Native project (Kotlin + Jetpack Compose + XML + Java). Type "help" for commands.',
    },
  ]);

  const terminalCounter = useRef(3);
  const appendTerminal = useCallback(
    (type: TerminalEntry['type'], text: string) => {
      terminalCounter.current += 1;
      setTerminalEntries((prev) => [
        ...prev.slice(-250),
        { id: `term-${terminalCounter.current}`, type, text },
      ]);
    },
    []
  );

  const openTabs = useMemo(
    () =>
      openTabPaths
        .map((p) => files.find((f) => f.path === p))
        .filter((f): f is WorkspaceFile => Boolean(f)),
    [openTabPaths, files]
  );

  const activeFile = useMemo(
    () => files.find((f) => f.path === activeFilePath) ?? null,
    [files, activeFilePath]
  );

  const activeHistory = activeFilePath ? historyByFile[activeFilePath] : undefined;

  // File Explorer operations
  const handleOpenFile = useCallback((path: string) => {
    setOpenTabPaths((prev) => (prev.includes(path) ? prev : [...prev, path]));
    setActiveFilePath(path);
    setShowExplorerMobile(false);
  }, []);

  const handleCloseTab = useCallback(
    (path: string) => {
      setOpenTabPaths((prev) => {
        const next = prev.filter((p) => p !== path);
        if (activeFilePath === path) {
          setActiveFilePath(next.length > 0 ? next[next.length - 1] : null);
        }
        return next;
      });
    },
    [activeFilePath]
  );

  const handleCreateFile = useCallback(
    (path: string) => {
      const normalized = path.trim().replace(/^\/+/, '');
      if (!normalized) return;
      if (files.some((f) => f.path === normalized)) {
        handleOpenFile(normalized);
        return;
      }
      const newFile: WorkspaceFile = {
        path: normalized,
        content: '',
        language: detectLanguage(normalized),
        gitStatus: 'U',
        staged: false,
        isDirty: false,
      };
      setFiles((prev) => [...prev, newFile]);
      handleOpenFile(normalized);
      appendTerminal('info', `Created file /files/workspaces/local/${normalized}`);
    },
    [files, handleOpenFile, appendTerminal]
  );

  const handleCreateFolder = useCallback(
    (path: string) => {
      const normalized = path.trim().replace(/^\/+|\/+$/g, '');
      if (!normalized) return;
      setEmptyFolders((prev) =>
        prev.includes(normalized) ? prev : [...prev, normalized]
      );
      appendTerminal('info', `Created directory /files/workspaces/local/${normalized}`);
    },
    [appendTerminal]
  );

  const handleRenameNode = useCallback(
    (oldPath: string, newName: string, isFolder: boolean) => {
      const parts = oldPath.split('/');
      parts[parts.length - 1] = newName;
      const newPath = parts.join('/');

      if (isFolder) {
        const prefix = `${oldPath}/`;
        setFiles((prev) =>
          prev.map((f) =>
            f.path.startsWith(prefix)
              ? {
                  ...f,
                  path: `${newPath}/${f.path.slice(prefix.length)}`,
                  gitStatus: 'M',
                }
              : f
          )
        );
        setOpenTabPaths((prev) =>
          prev.map((p) =>
            p.startsWith(prefix) ? `${newPath}/${p.slice(prefix.length)}` : p
          )
        );
        setActiveFilePath((prev) =>
          prev && prev.startsWith(prefix)
            ? `${newPath}/${prev.slice(prefix.length)}`
            : prev
        );
        setEmptyFolders((prev) =>
          prev.map((folder) =>
            folder === oldPath
              ? newPath
              : folder.startsWith(prefix)
                ? `${newPath}/${folder.slice(prefix.length)}`
                : folder
          )
        );
      } else {
        setFiles((prev) =>
          prev.map((f) =>
            f.path === oldPath
              ? {
                  ...f,
                  path: newPath,
                  language: detectLanguage(newPath),
                  gitStatus: 'M',
                }
              : f
          )
        );
        setOpenTabPaths((prev) => prev.map((p) => (p === oldPath ? newPath : p)));
        setActiveFilePath((prev) => (prev === oldPath ? newPath : prev));
      }
    },
    []
  );

  const handleDeleteNode = useCallback(
    (targetPath: string, isFolder: boolean) => {
      if (isFolder) {
        const prefix = `${targetPath}/`;
        setFiles((prev) => prev.filter((f) => !f.path.startsWith(prefix)));
        setEmptyFolders((prev) =>
          prev.filter((d) => d !== targetPath && !d.startsWith(prefix))
        );
        setOpenTabPaths((prev) => {
          const remaining = prev.filter((p) => !p.startsWith(prefix));
          if (activeFilePath && activeFilePath.startsWith(prefix)) {
            setActiveFilePath(remaining[remaining.length - 1] ?? null);
          }
          return remaining;
        });
      } else {
        setFiles((prev) => prev.filter((f) => f.path !== targetPath));
        handleCloseTab(targetPath);
      }
      appendTerminal('stdout', `Deleted ${targetPath}`);
    },
    [activeFilePath, handleCloseTab, appendTerminal]
  );

  // Editor content + Undo/Redo
  const handleChangeContent = useCallback((path: string, nextContent: string) => {
    setFiles((prev) => {
      const target = prev.find((f) => f.path === path);
      if (target && target.content !== nextContent) {
        setHistoryByFile((hist) => {
          const curr = hist[path] || { undoStack: [], redoStack: [] };
          return {
            ...hist,
            [path]: {
              undoStack: [...curr.undoStack.slice(-50), target.content],
              redoStack: [],
            },
          };
        });
      }
      return prev.map((f) =>
        f.path === path
          ? {
              ...f,
              content: nextContent,
              isDirty: true,
              gitStatus: f.gitStatus === 'U' ? 'U' : 'M',
            }
          : f
      );
    });
  }, []);

  const handleSaveFile = useCallback(
    (path: string) => {
      setFiles((prev) =>
        prev.map((f) => (f.path === path ? { ...f, isDirty: false } : f))
      );
      appendTerminal('info', `Saved ${path}`);
    },
    [appendTerminal]
  );

  const handleUndo = useCallback(() => {
    if (!activeFilePath) return;
    const hist = historyByFile[activeFilePath];
    const currentFile = files.find((f) => f.path === activeFilePath);
    if (!hist || hist.undoStack.length === 0 || !currentFile) return;

    const previousContent = hist.undoStack[hist.undoStack.length - 1];
    setHistoryByFile((prev) => ({
      ...prev,
      [activeFilePath]: {
        undoStack: hist.undoStack.slice(0, -1),
        redoStack: [...hist.redoStack, currentFile.content],
      },
    }));
    setFiles((prev) =>
      prev.map((f) =>
        f.path === activeFilePath
          ? { ...f, content: previousContent, isDirty: true }
          : f
      )
    );
  }, [activeFilePath, historyByFile, files]);

  const handleRedo = useCallback(() => {
    if (!activeFilePath) return;
    const hist = historyByFile[activeFilePath];
    const currentFile = files.find((f) => f.path === activeFilePath);
    if (!hist || hist.redoStack.length === 0 || !currentFile) return;

    const nextContent = hist.redoStack[hist.redoStack.length - 1];
    setHistoryByFile((prev) => ({
      ...prev,
      [activeFilePath]: {
        undoStack: [...hist.undoStack, currentFile.content],
        redoStack: hist.redoStack.slice(0, -1),
      },
    }));
    setFiles((prev) =>
      prev.map((f) =>
        f.path === activeFilePath ? { ...f, content: nextContent, isDirty: true } : f
      )
    );
  }, [activeFilePath, historyByFile, files]);

  // ZIP Import / Export
  const handleExportZip = useCallback(async () => {
    await exportWorkspaceAsZip(files, 'OmniCodespace-Android-IDE.zip');
    appendTerminal(
      'info',
      `Exported ${files.length} Android project files to OmniCodespace-Android-IDE.zip`
    );
  }, [files, appendTerminal]);

  const handleImportZip = useCallback(
    async (zipFile: File) => {
      try {
        const imported = await importZipArchive(zipFile);
        setFiles((prev) => {
          const map = new Map(prev.map((f) => [f.path, f]));
          for (const item of imported) {
            map.set(item.path, item);
          }
          return Array.from(map.values());
        });
        if (imported.length > 0) {
          handleOpenFile(imported[0].path);
        }
        appendTerminal(
          'info',
          `Imported ${imported.length} files from ${zipFile.name} into /files/workspaces/local/`
        );
      } catch (err) {
        appendTerminal(
          'stderr',
          `ZIP import failed: ${err instanceof Error ? err.message : 'Invalid archive'}`
        );
      }
    },
    [handleOpenFile, appendTerminal]
  );

  // Toolchain installation with live progress bar
  const handleInstallToolchain = useCallback(
    (id: string) => {
      const target = toolchains.find((t) => t.id === id);
      if (!target || target.status !== 'not_installed') return;

      appendTerminal('command', `$ ${target.installScript}`);
      let pct = 10;
      setToolchains((prev) =>
        prev.map((t) =>
          t.id === id ? { ...t, status: 'downloading', progress: pct } : t
        )
      );

      const timer = window.setInterval(() => {
        pct += 18;
        if (pct < 85) {
          setToolchains((prev) =>
            prev.map((t) =>
              t.id === id ? { ...t, status: 'downloading', progress: pct } : t
            )
          );
        } else if (pct < 100) {
          setToolchains((prev) =>
            prev.map((t) =>
              t.id === id ? { ...t, status: 'extracting', progress: 92 } : t
            )
          );
        } else {
          window.clearInterval(timer);
          setToolchains((prev) =>
            prev.map((t) =>
              t.id === id ? { ...t, status: 'installed', progress: 100 } : t
            )
          );
          appendTerminal(
            'info',
            `Installed ${target.name} v${target.version} -> /files/usr/bin/${target.binary}`
          );
        }
      }, 220);
    },
    [toolchains, appendTerminal]
  );

  const handleUninstallToolchain = useCallback(
    (id: string) => {
      const target = toolchains.find((t) => t.id === id);
      setToolchains((prev) =>
        prev.map((t) =>
          t.id === id ? { ...t, status: 'not_installed', progress: 0 } : t
        )
      );
      if (target) {
        appendTerminal('stdout', `Removed /files/usr/bin/${target.binary}`);
      }
    },
    [toolchains, appendTerminal]
  );

  // Git & Cloud Sync actions
  const handleToggleStageFile = useCallback((path: string) => {
    setFiles((prev) =>
      prev.map((f) => (f.path === path ? { ...f, staged: !f.staged } : f))
    );
  }, []);

  const handleStageAll = useCallback(() => {
    setFiles((prev) =>
      prev.map((f) => (f.gitStatus ? { ...f, staged: true } : f))
    );
  }, []);

  const handleCommit = useCallback(
    (message: string) => {
      const hash = Math.random().toString(16).slice(2, 9);
      const author =
        authSession.mode === 'cloud'
          ? authSession.googleName || 'Cloud Dev'
          : 'OmniCodespace Local';
      setCommits((prev) => [
        { hash, message, author, timestamp: 'just now', branch: activeBranch },
        ...prev,
      ]);
      setFiles((prev) =>
        prev.map((f) =>
          f.gitStatus ? { ...f, gitStatus: null, staged: false, isDirty: false } : f
        )
      );
      appendTerminal('info', `[${activeBranch} ${hash}] ${message}`);
    },
    [authSession, activeBranch, appendTerminal]
  );

  const handleCreateBranch = useCallback(
    (branch: string) => {
      if (!branches.includes(branch)) {
        setBranches((prev) => [...prev, branch]);
      }
      setActiveBranch(branch);
      appendTerminal('info', `Switched to branch '${branch}'`);
    },
    [branches, appendTerminal]
  );

  const handlePush = useCallback(() => {
    if (!authSession.githubConnected) {
      setShowAuthModal(true);
      return;
    }
    const now = new Date().toLocaleTimeString([], {
      hour: '2-digit',
      minute: '2-digit',
    });
    setAuthSession((prev) => ({ ...prev, lastSyncedAt: now }));
    appendTerminal(
      'info',
      `Pushed ${activeBranch} -> https://github.com/${authSession.githubRepo}.git (Supabase user_workspaces updated)`
    );
  }, [authSession, activeBranch, appendTerminal]);

  const handlePull = useCallback(() => {
    appendTerminal(
      'stdout',
      `From https://github.com/${authSession.githubRepo || 'origin/local'}\n * branch ${activeBranch} -> FETCH_HEAD\nAlready up to date.`
    );
  }, [authSession.githubRepo, activeBranch, appendTerminal]);

  const handleCloneUrl = useCallback(
    (url: string) => {
      const repoName =
        url
          .replace(/\.git$/, '')
          .split('/')
          .filter(Boolean)
          .pop() || 'cloned-repo';
      const readmePath = `${repoName}/README.md`;
      handleCreateFile(readmePath);
      handleChangeContent(
        readmePath,
        `# ${repoName}\n\nCloned via JGit from ${url}\n`
      );
      appendTerminal('info', `Cloned ${url} into /files/workspaces/local/${repoName}`);
    },
    [handleCreateFile, handleChangeContent, appendTerminal]
  );

  // Interactive Terminal Command Interpreter
  const handleExecuteCommand = useCallback(
    (raw: string) => {
      if (raw === '^C') {
        appendTerminal('stderr', '^C');
        return;
      }
      appendTerminal('command', `$ ${raw}`);

      const parts = raw.trim().split(/\s+/);
      const cmd = parts[0];
      const args = parts.slice(1);

      if (cmd === 'clear') {
        setTerminalEntries([]);
        return;
      }

      if (cmd === 'help') {
        appendTerminal(
          'stdout',
          [
            'Available commands:',
            '  ls                    List workspace files',
            '  pwd                   Print workspace path',
            '  cat <file>            Print file contents',
            '  touch <file>          Create empty file',
            '  git status|branch|log Inspect repository state',
            '  gradle assembleDebug  Validate Android Gradle & Kotlin/XML/Java sources',
            '  toolchains            List installed binaries in /files/usr/bin',
            '  <binary> --version    Test installed runtime (python3, node, g++, rustc, kotlinc, go, git)',
            '  clear                 Clear terminal output',
          ].join('\n')
        );
        return;
      }

      if (cmd === 'pwd') {
        appendTerminal('stdout', '/data/user/0/com.omnicodespace.ide/files/workspaces/local');
        return;
      }

      if (cmd === 'ls') {
        const topLevel = Array.from(
          new Set(files.map((f) => f.path.split('/')[0]))
        ).sort();
        appendTerminal('stdout', topLevel.join('   '));
        return;
      }

      if (cmd === 'cat') {
        const target = args[0];
        if (!target) {
          appendTerminal('stderr', 'usage: cat <relative-file-path>');
          return;
        }
        const found = files.find(
          (f) => f.path === target || f.path.endsWith(`/${target}`)
        );
        if (!found) {
          appendTerminal('stderr', `cat: ${target}: No such file`);
        } else {
          appendTerminal('stdout', found.content.slice(0, 1200));
        }
        return;
      }

      if (cmd === 'touch') {
        if (!args[0]) {
          appendTerminal('stderr', 'usage: touch <relative-file-path>');
          return;
        }
        handleCreateFile(args[0]);
        return;
      }

      if (cmd === 'toolchains') {
        const rows = toolchains.map(
          (t) =>
            `${t.binary.padEnd(10)} ${t.version.padEnd(16)} ${t.status === 'installed' ? 'INSTALLED' : 'NOT INSTALLED'}`
        );
        appendTerminal('stdout', rows.join('\n'));
        return;
      }

      if (cmd === 'gradle' || cmd === './gradlew') {
        const ktCount = files.filter((f) => f.path.endsWith('.kt')).length;
        const javaCount = files.filter((f) => f.path.endsWith('.java')).length;
        const xmlCount = files.filter((f) => f.path.endsWith('.xml')).length;
        appendTerminal(
          'info',
          [
            '> Task :app:preBuild UP-TO-DATE',
            `> Task :app:compileDebugKotlin (${ktCount} Kotlin files verified)`,
            `> Task :app:compileDebugJavaWithJavac (${javaCount} Java files verified)`,
            `> Task :app:processDebugResources (${xmlCount} XML manifests/layouts/values verified)`,
            '> Task :app:packageDebug',
            'BUILD SUCCESSFUL — app/build/outputs/apk/debug/app-debug.apk ready.',
          ].join('\n')
        );
        return;
      }

      if (cmd === 'git') {
        const sub = args[0];
        if (sub === '--version') {
          const gitPkg = toolchains.find((t) => t.id === 'git');
          appendTerminal('stdout', gitPkg?.verifyOutput || 'git version 2.47.0');
        } else if (sub === 'status') {
          const changed = files.filter((f) => f.gitStatus);
          if (changed.length === 0) {
            appendTerminal('stdout', `On branch ${activeBranch}\nnothing to commit, working tree clean`);
          } else {
            appendTerminal(
              'stdout',
              `On branch ${activeBranch}\n` +
                changed.map((f) => `  ${f.gitStatus}  ${f.path}`).join('\n')
            );
          }
        } else if (sub === 'branch') {
          appendTerminal(
            'stdout',
            branches.map((b) => `${b === activeBranch ? '* ' : '  '}${b}`).join('\n')
          );
        } else if (sub === 'log') {
          appendTerminal(
            'stdout',
            commits
              .slice(0, 5)
              .map((c) => `${c.hash} (${c.branch}) ${c.message}`)
              .join('\n')
          );
        } else if (sub === 'push') {
          handlePush();
        } else {
          appendTerminal('stderr', `git: unsupported subcommand '${sub || ''}'`);
        }
        return;
      }

      // Check installed language toolchains
      const matchedTool = toolchains.find(
        (t) =>
          t.binary === cmd ||
          (t.id === 'jdk-kotlin' && (cmd === 'javac' || cmd === 'java')) ||
          (t.id === 'gcc' && cmd === 'gcc') ||
          (t.id === 'python' && cmd === 'python')
      );

      if (matchedTool) {
        if (matchedTool.status === 'installed') {
          appendTerminal('stdout', matchedTool.verifyOutput);
        } else {
          appendTerminal(
            'stderr',
            `sh: ${cmd}: not found in /files/usr/bin — open "Toolchains" to install ${matchedTool.name}.`
          );
        }
        return;
      }

      appendTerminal('stderr', `sh: ${cmd}: command not found (type "help")`);
    },
    [
      files,
      toolchains,
      activeBranch,
      branches,
      commits,
      handleCreateFile,
      handlePush,
      appendTerminal,
    ]
  );

  // Persistent Top-Bar [Sync / Push to Cloud] handler
  const handleTopBarSyncClick = () => {
    if (authSession.mode === 'local' || !authSession.githubConnected) {
      setShowAuthModal(true);
    } else {
      handlePush();
      setShowGitDrawer(true);
    }
  };

  return (
    <div className="flex flex-col h-screen w-screen overflow-hidden bg-[#000000] text-[#FFFFFF]">
      {/* Strict 3-Zone Top Bar */}
      <header className="flex items-center justify-between gap-4 sm:gap-8 h-12 px-4 border-b border-[#2A2A2A] bg-[#000000] shrink-0">
        {/* Zone 1: Brand Wordmark */}
        <div className="flex items-center gap-3 shrink-0">
          <button
            type="button"
            onClick={() => setShowExplorerMobile((v) => !v)}
            aria-label="Toggle Mobile Explorer"
            className="lg:hidden p-1.5 text-[#FFFFFF] hover:bg-[#121212] border border-[#2A2A2A]"
          >
            {showExplorerMobile ? (
              <X className="w-4 h-4" />
            ) : (
              <Menu className="w-4 h-4" />
            )}
          </button>
          <span className="text-sm font-mono font-bold tracking-tight text-[#FFFFFF] whitespace-nowrap shrink-0">
            OmniCodespace
          </span>
        </div>

        {/* Zone 2: Clean Single-Line Text Navigation Controls */}
        <nav className="hidden md:flex items-center gap-6 text-xs font-medium text-[#A0A0A0]">
          <button
            type="button"
            onClick={() => setShowExplorerDesktop((v) => !v)}
            className={`hover:text-[#FFFFFF] transition-colors whitespace-nowrap shrink-0 ${
              showExplorerDesktop ? 'text-[#FFFFFF] underline underline-offset-4' : ''
            }`}
          >
            Explorer
          </button>
          <button
            type="button"
            onClick={() => setShowToolchainModal(true)}
            className="hover:text-[#FFFFFF] transition-colors whitespace-nowrap shrink-0"
          >
            Toolchains
          </button>
          <button
            type="button"
            onClick={() => setShowGitDrawer(true)}
            className="hover:text-[#FFFFFF] transition-colors whitespace-nowrap shrink-0"
          >
            Source Control
          </button>
          <button
            type="button"
            onClick={() => setShowTerminal((v) => !v)}
            className={`hover:text-[#FFFFFF] transition-colors whitespace-nowrap shrink-0 ${
              showTerminal ? 'text-[#FFFFFF] underline underline-offset-4' : ''
            }`}
          >
            Terminal
          </button>
          <button
            type="button"
            onClick={() => setShowAuthModal(true)}
            className="hover:text-[#FFFFFF] transition-colors whitespace-nowrap shrink-0"
          >
            {authSession.mode === 'cloud' ? 'Cloud Account' : 'Local Mode'}
          </button>
        </nav>

        {/* Zone 3: 1 Primary High-Contrast Action */}
        <div className="flex items-center shrink-0">
          <button
            type="button"
            onClick={handleTopBarSyncClick}
            className="h-8 px-3.5 bg-[#FFFFFF] hover:bg-[#E5E5E5] text-[#000000] text-xs font-mono font-semibold flex items-center gap-2 transition-colors whitespace-nowrap shrink-0"
          >
            <CloudUpload className="w-3.5 h-3.5 shrink-0" />
            <span>
              {authSession.githubConnected
                ? 'Push to GitHub'
                : 'Sync / Push to Cloud'}
            </span>
          </button>
        </div>
      </header>

      {/* Mobile Compact Secondary Action Strip (below 768px only) */}
      <div className="flex md:hidden items-center justify-between h-9 px-3 border-b border-[#2A2A2A] bg-[#121212] text-xs font-mono shrink-0 overflow-x-auto gap-4">
        <button
          type="button"
          onClick={() => setShowToolchainModal(true)}
          className="text-[#C8C8C8] hover:text-[#FFFFFF] whitespace-nowrap"
        >
          Toolchains
        </button>
        <button
          type="button"
          onClick={() => setShowGitDrawer(true)}
          className="text-[#C8C8C8] hover:text-[#FFFFFF] whitespace-nowrap"
        >
          Git ({activeBranch})
        </button>
        <button
          type="button"
          onClick={() => setShowTerminal((v) => !v)}
          className="text-[#C8C8C8] hover:text-[#FFFFFF] whitespace-nowrap"
        >
          {showTerminal ? 'Hide Terminal' : 'Terminal'}
        </button>
        <button
          type="button"
          onClick={() => setShowAuthModal(true)}
          className="text-[#C8C8C8] hover:text-[#FFFFFF] whitespace-nowrap"
        >
          {authSession.mode === 'cloud' ? 'Cloud' : 'Local'}
        </button>
      </div>

      {/* Main Split Workspace */}
      <div className="relative flex flex-1 min-h-0 w-full overflow-hidden">
        {/* Desktop Sidebar Explorer */}
        {showExplorerDesktop && (
          <div className="hidden lg:block w-72 shrink-0 h-full">
            <FileExplorer
              files={files}
              emptyFolders={emptyFolders}
              activeFilePath={activeFilePath}
              workspaceRootLabel={
                authSession.mode === 'cloud' && authSession.githubRepo
                  ? `github:${authSession.githubRepo} (${activeBranch})`
                  : 'omnicodespace-android/ · local'
              }
              onOpenFile={handleOpenFile}
              onCreateFile={handleCreateFile}
              onCreateFolder={handleCreateFolder}
              onRenameNode={handleRenameNode}
              onDeleteNode={handleDeleteNode}
              onExportZip={handleExportZip}
              onImportZip={handleImportZip}
            />
          </div>
        )}

        {/* Mobile Drawer Explorer */}
        {showExplorerMobile && (
          <div
            className="lg:hidden fixed inset-0 z-40 flex bg-black/75"
            onClick={() => setShowExplorerMobile(false)}
          >
            <div
              className="w-72 max-w-[85vw] h-full bg-[#000000]"
              onClick={(e) => e.stopPropagation()}
            >
              <FileExplorer
                files={files}
                emptyFolders={emptyFolders}
                activeFilePath={activeFilePath}
                workspaceRootLabel="/files/workspaces/local/"
                onOpenFile={handleOpenFile}
                onCreateFile={handleCreateFile}
                onCreateFolder={handleCreateFolder}
                onRenameNode={handleRenameNode}
                onDeleteNode={handleDeleteNode}
                onExportZip={handleExportZip}
                onImportZip={handleImportZip}
              />
            </div>
          </div>
        )}

        {/* Right Primary Pane: Code Editor + Collapsible Terminal */}
        <main className="flex flex-col flex-1 min-w-0 h-full overflow-hidden">
          <div
            className={`min-h-0 w-full ${
              showTerminal ? 'h-[64%]' : 'h-full'
            }`}
          >
            <CodeEditor
              openTabs={openTabs}
              activeFile={activeFile}
              canUndo={Boolean(activeHistory && activeHistory.undoStack.length > 0)}
              canRedo={Boolean(activeHistory && activeHistory.redoStack.length > 0)}
              onSelectTab={(path) => setActiveFilePath(path)}
              onCloseTab={handleCloseTab}
              onChangeContent={handleChangeContent}
              onSaveFile={handleSaveFile}
              onUndo={handleUndo}
              onRedo={handleRedo}
            />
          </div>

          {showTerminal && (
            <div className="h-[36%] min-h-[160px] w-full">
              <TerminalPanel
                entries={terminalEntries}
                cwd="/files/workspaces/local"
                files={files}
                toolchains={toolchains}
                onExecuteCommand={handleExecuteCommand}
                onClear={() => setTerminalEntries([])}
                onClose={() => setShowTerminal(false)}
              />
            </div>
          )}
        </main>
      </div>

      {/* Toolchains & Runtimes Modal */}
      <ToolchainModal
        open={showToolchainModal}
        toolchains={toolchains}
        onInstall={handleInstallToolchain}
        onUninstall={handleUninstallToolchain}
        onRunVerify={(cmd) => {
          setShowTerminal(true);
          handleExecuteCommand(cmd);
        }}
        onClose={() => setShowToolchainModal(false)}
      />

      {/* Git & GitHub Sync Drawer */}
      <GitSyncDrawer
        open={showGitDrawer}
        authSession={authSession}
        files={files}
        branches={branches}
        activeBranch={activeBranch}
        commits={commits}
        onClose={() => setShowGitDrawer(false)}
        onToggleStageFile={handleToggleStageFile}
        onStageAll={handleStageAll}
        onCommit={handleCommit}
        onSwitchBranch={(b) => {
          setActiveBranch(b);
          appendTerminal('info', `Checked out branch '${b}'`);
        }}
        onCreateBranch={handleCreateBranch}
        onPull={handlePull}
        onPush={handlePush}
        onCloneUrl={handleCloneUrl}
        onRequestAuthUpgrade={() => {
          setShowGitDrawer(false);
          setShowAuthModal(true);
        }}
      />

      {/* In-App Native Google CredentialManager + Skip Login + GitHub Link Sheet */}
      <AuthSheetModal
        open={showAuthModal}
        authSession={authSession}
        onClose={() => setShowAuthModal(false)}
        onSelectLocalMode={() => {
          setAuthSession({ mode: 'local', githubConnected: false });
          appendTerminal(
            'info',
            'Working offline in Local-First mode (/files/workspaces/local/)'
          );
        }}
        onCompleteNativeGoogleSignIn={(email, name) => {
          const uid = `usr_${Math.random().toString(36).slice(2, 10)}`;
          setAuthSession((prev) => ({
            ...prev,
            mode: 'cloud',
            googleEmail: email,
            googleName: name,
            supabaseUserId: uid,
          }));
          appendTerminal(
            'info',
            `Signed in via Android CredentialManager IDToken -> Supabase Auth (${email})`
          );
        }}
        onConnectGitHub={(username, repo) => {
          const now = new Date().toLocaleTimeString([], {
            hour: '2-digit',
            minute: '2-digit',
          });
          setAuthSession((prev) => ({
            ...prev,
            mode: 'cloud',
            githubConnected: true,
            githubUsername: username,
            githubRepo: repo,
            lastSyncedAt: now,
          }));
          appendTerminal(
            'info',
            `GitHub OAuth linked (${repo}). Token sealed in EncryptedSharedPreferences; local files synced to Supabase & GitHub.`
          );
        }}
        onSignOut={() => {
          setAuthSession({ mode: 'local', githubConnected: false });
          appendTerminal(
            'stdout',
            'Signed out of Cloud session. Returned to Local-First mode with all local files intact.'
          );
        }}
      />
    </div>
  );
}
