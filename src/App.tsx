import React, { useCallback, useMemo, useRef, useState } from 'react';
import {
  FileCode2,
  Menu,
  MoreVertical,
  Redo2,
  Save,
  Terminal,
  Undo2,
  X,
} from 'lucide-react';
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
import { CodeEditor, EditorFindMode, LspDiagnostic } from './components/CodeEditor';
import { TerminalPanel } from './components/TerminalPanel';
import { ToolchainModal } from './components/ToolchainModal';
import { GitSyncDrawer } from './components/GitSyncDrawer';
import { AuthSheetModal } from './components/AuthSheetModal';
import { AgentSwarmModal } from './components/AgentSwarmModal';
import { McpSkillsModal } from './components/McpSkillsModal';
import { AutonomousRunnerModal } from './components/AutonomousRunnerModal';
import { BuildStudioModal } from './components/BuildStudioModal';
import { FloatingAiWorker } from './components/FloatingAiWorker';
import { TemplatePreset, UnifiedControlMenu } from './components/UnifiedControlMenu';

interface UndoState {
  undoStack: string[];
  redoStack: string[];
}

function scanDiagnostics(files: WorkspaceFile[]): LspDiagnostic[] {
  const results: LspDiagnostic[] = [];
  for (const file of files) {
    const lines = file.content.split('\n');
    lines.forEach((line, idx) => {
      if (line.includes('TODO_SYNTAX_ERROR') || line.includes('UNRESOLVED_REF')) {
        results.push({
          filePath: file.path,
          line: idx + 1,
          severity: 'error',
          message: 'Unresolved symbol or syntax error flagged by LSP analyzer',
          source: file.language === 'kotlin' ? 'kotlin-language-server' : 'lsp',
        });
      }
    });
  }
  return results;
}

export default function App() {
  const [files, setFiles] = useState<WorkspaceFile[]>(INITIAL_WORKSPACE_FILES);
  const [emptyFolders, setEmptyFolders] = useState<string[]>([]);
  const [openTabPaths, setOpenTabPaths] = useState<string[]>(INITIAL_OPEN_TABS);
  const [activeFilePath, setActiveFilePath] = useState<string | null>(
    INITIAL_OPEN_TABS[0] ?? INITIAL_WORKSPACE_FILES[0]?.path ?? null
  );

  const [historyByFile, setHistoryByFile] = useState<Record<string, UndoState>>({});

  // Layout panels, unified control menu & modals
  const [showExplorer, setShowExplorer] = useState(false);
  const [showUnifiedMenu, setShowUnifiedMenu] = useState(false);
  const [showTerminal, setShowTerminal] = useState(true);
  const [editorFindMode, setEditorFindMode] = useState<EditorFindMode>('none');
  const [showToolchainModal, setShowToolchainModal] = useState(false);
  const [showGitDrawer, setShowGitDrawer] = useState(false);
  const [showAuthModal, setShowAuthModal] = useState(false);
  const [showSwarmModal, setShowSwarmModal] = useState(false);
  const [showMcpModal, setShowMcpModal] = useState(false);
  const [showAutonomousModal, setShowAutonomousModal] = useState(false);
  const [showBuildStudioModal, setShowBuildStudioModal] = useState(false);
  const [showFloatingAiWorker, setShowFloatingAiWorker] = useState(false);

  // Hybrid Local-First / Cloud Auth state
  const [authSession, setAuthSession] = useState<AuthSession>({
    mode: 'local',
    githubConnected: false,
  });

  // Git state
  const [branches, setBranches] = useState<string[]>(['main', 'phase4/swarm-brain']);
  const [activeBranch, setActiveBranch] = useState<string>('main');
  const [commits, setCommits] = useState<GitCommit[]>(INITIAL_GIT_COMMITS);

  // Toolchains, Diagnostics & Terminal state
  const [toolchains, setToolchains] = useState<ToolchainItem[]>(INITIAL_TOOLCHAINS);
  const [diagnostics, setDiagnostics] = useState<LspDiagnostic[]>(() =>
    scanDiagnostics(INITIAL_WORKSPACE_FILES)
  );
  const [terminalEntries, setTerminalEntries] = useState<TerminalEntry[]>([
    {
      id: 'boot-1',
      type: 'info',
      text: 'OmniCodespace Shell initialized · Workspace: /files/workspaces/local/',
    },
    {
      id: 'boot-2',
      type: 'stdout',
      text: 'Phase 5 MCP Hub, Autonomous Goal Engine, Universal Build Studio & Multi-Agent Swarm ready. Type "help" for commands.',
    },
  ]);
  const [pendingAiCommand, setPendingAiCommand] = useState<string | null>(null);
  const [allowAiCommandsForSession, setAllowAiCommandsForSession] = useState(false);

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

  const handleOpenFile = useCallback((path: string) => {
    setOpenTabPaths((prev) => (prev.includes(path) ? prev : [...prev, path]));
    setActiveFilePath(path);
    setShowExplorer(false);
    setShowUnifiedMenu(false);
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
      const updated = prev.map((f) =>
        f.path === path
          ? {
              ...f,
              content: nextContent,
              isDirty: true,
              gitStatus: f.gitStatus === 'U' ? ('U' as const) : ('M' as const),
            }
          : f
      );
      setDiagnostics(scanDiagnostics(updated));
      return updated;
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

  const handleRunLspScan = useCallback(() => {
    const found = scanDiagnostics(files);
    setDiagnostics(found);
    appendTerminal(
      'info',
      `[LSP] Scanned ${files.length} files: ${found.length} diagnostic(s) active.`
    );
  }, [files, appendTerminal]);

  const handleExecuteCommand = useCallback(
    (raw: string) => {
      if (raw === '^C' || raw === '^D' || raw === '^Z') {
        appendTerminal('stderr', raw);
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

      if (cmd === 'lsp') {
        handleRunLspScan();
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
            '  lsp                   Run Phase 4 LSP & compiler diagnostic scan',
            '  git status|branch|log Inspect repository state',
            '  gradle assembleDebug  Validate Android Gradle & Kotlin/XML/Java sources',
            '  toolchains            List installed binaries in /files/usr/bin',
            '  <binary> --version    Test installed runtime (python3, node, clang, rustc, javac, go, git)',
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

      const matchedTool = toolchains.find(
        (t) =>
          t.binary === cmd ||
          (t.id === 'openjdk21' && (cmd === 'javac' || cmd === 'java')) ||
          (t.id === 'clang-llvm' && (cmd === 'clang' || cmd === 'clang++')) ||
          (t.id === 'python' && cmd === 'python')
      );

      if (matchedTool) {
        if (matchedTool.status === 'installed') {
          appendTerminal('stdout', matchedTool.verifyOutput);
        } else {
          appendTerminal(
            'stderr',
            `sh: ${cmd}: not found in /files/usr/bin — open Overflow Menu -> Toolchains to install ${matchedTool.name}.`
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
      handleRunLspScan,
      appendTerminal,
    ]
  );

  const requestAiTerminalCommand = useCallback(
    (command: string) => {
      const exactCommand = command.trim();
      if (!exactCommand) return;
      setShowTerminal(true);
      if (allowAiCommandsForSession) {
        handleExecuteCommand(exactCommand);
      } else {
        setPendingAiCommand(exactCommand);
      }
    },
    [allowAiCommandsForSession, handleExecuteCommand]
  );

  const allowPendingAiCommand = useCallback(
    (alwaysForSession: boolean) => {
      if (!pendingAiCommand) return;
      if (alwaysForSession) setAllowAiCommandsForSession(true);
      const command = pendingAiCommand;
      setPendingAiCommand(null);
      handleExecuteCommand(command);
    },
    [handleExecuteCommand, pendingAiCommand]
  );

  const handleScaffoldTemplate = useCallback(
    (projectName: string, template: TemplatePreset) => {
      const safeName = projectName.replace(/[^a-zA-Z0-9._-]/g, '-') || template.id;
      const createdFiles: WorkspaceFile[] = Object.entries(template.files).map(
        ([relPath, rawContent]) => {
          const fullPath = `${safeName}/${relPath}`;
          return {
            path: fullPath,
            content: rawContent.replace(/\{\{PROJECT_NAME\}\}/g, safeName),
            language: detectLanguage(fullPath),
            gitStatus: 'A',
            staged: false,
            isDirty: false,
          };
        }
      );
      setFiles((prev) => {
        const map = new Map(prev.map((f) => [f.path, f]));
        for (const f of createdFiles) {
          map.set(f.path, f);
        }
        return Array.from(map.values());
      });
      const entryFullPath = `${safeName}/${template.entryFile}`;
      handleOpenFile(entryFullPath);
      appendTerminal(
        'info',
        `[Templates] Scaffolded "${template.title}" -> /files/workspaces/local/${safeName}/ (${createdFiles.length} files)`
      );
    },
    [handleOpenFile, appendTerminal]
  );

  const canUndo = Boolean(activeHistory && activeHistory.undoStack.length > 0);
  const canRedo = Boolean(activeHistory && activeHistory.redoStack.length > 0);

  return (
    <div className="flex flex-col h-screen w-screen overflow-hidden bg-[#000000] text-[#FFFFFF]">
      {/* Top Header Bar: [≡] | Compact Open Files | [💾 Save] | [>_ Term] | [↶ Undo] [↷ Redo] | [⋮] */}
      <header className="relative flex items-center gap-1 h-11 px-1.5 border-b border-[#2A2A2A] bg-[#000000] shrink-0">
        {/* 1) Left: Sidebar Drawer Toggle (≡) */}
        <button
          type="button"
          onClick={() => setShowExplorer((v) => !v)}
          aria-label="Toggle File Explorer Drawer"
          className="w-8 h-8 shrink-0 flex items-center justify-center text-[#FFFFFF] hover:bg-[#121212] transition-colors"
        >
          {showExplorer ? <X className="w-4 h-4" /> : <Menu className="w-4 h-4" />}
        </button>

        {/* 2) Compact Open Files Strip (shortened width leaving generous room for action icons) */}
        <div className="flex-1 min-w-0 flex items-center gap-1 overflow-x-auto no-scrollbar py-1">
          {openTabs.length === 0 ? (
            <span className="text-[10px] font-mono text-[#666666] px-1.5 truncate">
              No open files
            </span>
          ) : (
            openTabs.map((tab) => {
              const name = tab.path.split('/').pop() || tab.path;
              const isActive = tab.path === activeFilePath;
              return (
                <div
                  key={tab.path}
                  onClick={() => handleOpenFile(tab.path)}
                  className={`flex items-center gap-1 h-7 px-2 font-mono text-[10px] shrink-0 cursor-pointer border rounded-full transition-colors ${
                    isActive
                      ? 'bg-[#121212] border-[#FFFFFF] text-[#FFFFFF] font-bold'
                      : 'bg-[#000000] border-[#2A2A2A] text-[#9A9A9A] hover:border-[#666666] hover:text-[#FFFFFF]'
                  }`}
                >
                  <FileCode2 className="w-3 h-3 shrink-0 text-[#888888]" />
                  <span className="max-w-[min(34vw,220px)] truncate">
                    {name}
                    {tab.isDirty ? '*' : ''}
                  </span>
                  <button
                    type="button"
                    aria-label={`Close ${name}`}
                    onClick={(e) => {
                      e.stopPropagation();
                      handleCloseTab(tab.path);
                    }}
                    className="p-0.5 text-[#777777] hover:text-[#FFFFFF]"
                  >
                    <X className="w-2.5 h-2.5" />
                  </button>
                </div>
              );
            })
          )}
        </div>

        {/* 3) Save File Icon Button (highlights crisp white when active file has unsaved changes) */}
        <button
          type="button"
          onClick={() => activeFile && handleSaveFile(activeFile.path)}
          disabled={!activeFile}
          aria-label="Save Active File"
          title={activeFile?.isDirty ? 'Save Unsaved Changes (Ctrl+S)' : 'Save File (Ctrl+S)'}
          className={`h-7 w-7 shrink-0 flex items-center justify-center border transition-colors disabled:opacity-30 ${
            activeFile?.isDirty
              ? 'bg-[#FFFFFF] text-[#000000] border-[#FFFFFF]'
              : 'bg-[#000000] text-[#CCCCCC] border-[#2A2A2A] hover:border-[#FFFFFF] hover:text-[#FFFFFF]'
          }`}
        >
          <Save className="w-3.5 h-3.5" />
        </button>

        {/* 4) Terminal Show/Hide Toggle [>_] */}
        <button
          type="button"
          onClick={() => setShowTerminal((v) => !v)}
          aria-label={showTerminal ? 'Hide Terminal' : 'Show Terminal'}
          title={showTerminal ? 'Hide Terminal' : 'Show Terminal'}
          className={`relative h-7 w-7 shrink-0 flex items-center justify-center border-b-2 border-x-0 border-t-0 transition-colors ${
            showTerminal
              ? 'bg-[#000000] text-[#FFFFFF] border-[#FFFFFF]'
              : 'bg-[#000000] text-[#FFFFFF] border-transparent hover:border-[#FFFFFF]'
          }`}
        >
          <Terminal className="w-3.5 h-3.5" />
        </button>

        {/* 5) Undo (↶) & Redo (↷) between Terminal and ⋮ */}
        <button
          type="button"
          onClick={handleUndo}
          disabled={!canUndo}
          aria-label="Undo"
          title="Undo (Ctrl+Z)"
          className="h-7 w-7 shrink-0 flex items-center justify-center bg-[#000000] text-[#FFFFFF] border border-[#2A2A2A] hover:border-[#FFFFFF] disabled:opacity-30 transition-colors"
        >
          <Undo2 className="w-3.5 h-3.5" />
        </button>
        <button
          type="button"
          onClick={handleRedo}
          disabled={!canRedo}
          aria-label="Redo"
          title="Redo (Ctrl+Shift+Z)"
          className="h-7 w-7 shrink-0 flex items-center justify-center bg-[#000000] text-[#FFFFFF] border border-[#2A2A2A] hover:border-[#FFFFFF] disabled:opacity-30 transition-colors"
        >
          <Redo2 className="w-3.5 h-3.5" />
        </button>

        {/* 6) Far Right: Single Unified Control Menu Icon (⋮) */}
        <button
          type="button"
          onClick={() => setShowUnifiedMenu((v) => !v)}
          aria-label="Unified Control Menu"
          aria-expanded={showUnifiedMenu}
          className="w-8 h-8 shrink-0 flex items-center justify-center text-[#FFFFFF] hover:bg-[#121212] transition-colors"
        >
          <MoreVertical className="w-4 h-4" />
        </button>
      </header>

      {/* Main Split Workspace: Code Editor starts immediately below the Top Header Bar */}
      <div className="relative flex flex-1 min-h-0 w-full overflow-hidden">
        {/* Slide-Over File Explorer Drawer (toggled via ≡) */}
        {showExplorer && (
          <div
            className="fixed inset-0 z-40 flex bg-black/75"
            onClick={() => setShowExplorer(false)}
          >
            <div
              className="w-72 max-w-[85vw] h-full bg-[#000000] border-r border-[#FFFFFF]"
              onClick={(e) => e.stopPropagation()}
            >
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
          </div>
        )}

        {/* Primary Pane: Zero-Clutter Code Editor + Reordered Collapsible Terminal */}
        <main className="flex flex-col flex-1 min-w-0 h-full overflow-hidden">
          <div
            className={`min-h-0 w-full ${
              showTerminal ? 'h-[62%]' : 'h-full'
            }`}
          >
            <CodeEditor
              activeFile={activeFile}
              diagnostics={diagnostics}
              showTerminal={showTerminal}
              findMode={editorFindMode}
              onFindModeChange={setEditorFindMode}
              onChangeContent={handleChangeContent}
              onSaveFile={handleSaveFile}
              onUndo={handleUndo}
              onRedo={handleRedo}
              onOpenSwarmForDiagnostics={() => setShowSwarmModal(true)}
            />
          </div>

          {showTerminal && (
            <div className="h-[38%] min-h-[175px] w-full">
              <TerminalPanel
                entries={terminalEntries}
                cwd="/files/workspaces/local"
                files={files}
                toolchains={toolchains}
                onExecuteCommand={handleExecuteCommand}
                onClear={() => setTerminalEntries([])}
                onClose={() => setShowTerminal(false)}
                pendingAiCommand={pendingAiCommand}
                onAllowAiCommand={allowPendingAiCommand}
                onDenyAiCommand={() => setPendingAiCommand(null)}
              />
            </div>
          )}
        </main>
      </div>

      {/* Phase 4 AI Agents, Codebase Indexer, LSP & Shadow Diff Modal */}
      <AgentSwarmModal
        open={showSwarmModal}
        files={files}
        diagnostics={diagnostics}
        onClose={() => setShowSwarmModal(false)}
        onApplyPatch={(path, content) => {
          handleChangeContent(path, content);
          handleSaveFile(path);
          handleOpenFile(path);
        }}
        onRunTerminalCommand={requestAiTerminalCommand}
        onRunLspScan={handleRunLspScan}
      />

      {/* Phase 5 MCP Hub & Custom Skills Modal */}
      <McpSkillsModal
        open={showMcpModal}
        onClose={() => setShowMcpModal(false)}
        onLogTerminal={(msg) => appendTerminal('info', msg)}
      />

      {/* Phase 5 Autonomous Goal Runner & WorkManager Modal */}
      <AutonomousRunnerModal
        open={showAutonomousModal}
        fileCount={files.length}
        onClose={() => setShowAutonomousModal(false)}
        onLogTerminal={(msg) => appendTerminal('info', msg)}
        onAutoCommit={(msg) => handleCommit(msg)}
      />

      {/* Phase 5 Universal Multi-Target Build & Export Studio Modal */}
      <BuildStudioModal
        open={showBuildStudioModal}
        files={files}
        githubRepo={authSession.githubRepo}
        onClose={() => setShowBuildStudioModal(false)}
        onRunTerminalCommand={(cmd) => {
          setShowTerminal(true);
          handleExecuteCommand(cmd);
        }}
        onWriteAutoDocs={(readme) => {
          const exists = files.some((f) => f.path === 'README.md');
          if (!exists) {
            handleCreateFile('README.md');
          }
          handleChangeContent('README.md', readme);
          handleSaveFile('README.md');
          handleOpenFile('README.md');
          setShowBuildStudioModal(false);
        }}
      />

      {/* Edge-Snapping Floating AI Mini-Pill [AI Worker ✦] & Optimized Floating Chat/Code Window */}
      <FloatingAiWorker
        isOpen={showFloatingAiWorker}
        activeFile={activeFile}
        totalFileCount={files.length}
        onOpenChange={setShowFloatingAiWorker}
        onApplyToEditor={(code) => {
          if (!activeFile) return;
          handleChangeContent(activeFile.path, `${activeFile.content}\n\n${code}\n`);
          handleSaveFile(activeFile.path);
          appendTerminal('info', `[AI Chat & Code Writer] Applied snippet into ${activeFile.path}`);
        }}
        pendingTerminalCommand={pendingAiCommand}
        onAllowTerminalCommand={allowPendingAiCommand}
        onDenyTerminalCommand={() => setPendingAiCommand(null)}
        onRunInTerminal={requestAiTerminalCommand}
      />

      {/* Single Unified Control Menu (Zero Duplicate Menus — Includes Inline Templates, Host & Vault) */}
      <UnifiedControlMenu
        open={showUnifiedMenu}
        activeBranch={activeBranch}
        workspaceMode={authSession.mode}
        onClose={() => setShowUnifiedMenu(false)}
        onFindInFile={() => setEditorFindMode('find')}
        onFindAndReplace={() => setEditorFindMode('replace')}
        onScaffoldTemplate={handleScaffoldTemplate}
        onOpenFloatingAi={() => setShowFloatingAiWorker(true)}
        onOpenSwarm={() => setShowSwarmModal(true)}
        onOpenAutonomous={() => setShowAutonomousModal(true)}
        onOpenMcpHub={() => setShowMcpModal(true)}
        onOpenToolchains={() => setShowToolchainModal(true)}
        onOpenBuildStudio={() => setShowBuildStudioModal(true)}
        onOpenGit={() => setShowGitDrawer(true)}
        onOpenAuth={() => setShowAuthModal(true)}
        onLogTerminal={(msg) => appendTerminal('info', msg)}
      />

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
