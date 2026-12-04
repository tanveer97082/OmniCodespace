import { GitCommit, GitFileStatus, ToolchainItem, WorkspaceFile } from '../types/ide';
import { detectLanguage } from '../utils/syntaxHighlight';

// Dynamically load all real standalone Phase 4 Android XML, Kotlin, Java, Python, HTML, and Gradle files from /omnicodespace-android/
const rawAndroidModules = import.meta.glob('/omnicodespace-android/**/*', {
  query: '?raw',
  import: 'default',
  eager: true,
}) as Record<string, string>;

const INITIAL_GIT_STATUS: Record<string, GitFileStatus> = {
  'app/build.gradle.kts': 'M',
  'gradle/libs.versions.toml': 'M',
  'app/src/main/AndroidManifest.xml': 'M',
  'app/src/main/java/com/omnicodespace/ide/data/mcp/McpHostManager.kt': 'A',
  'app/src/main/java/com/omnicodespace/ide/data/mcp/NativeMcpProviders.kt': 'A',
  'app/src/main/java/com/omnicodespace/ide/data/autonomous/AutonomousGoalEngine.kt': 'A',
  'app/src/main/java/com/omnicodespace/ide/data/autonomous/AutomationWorker.kt': 'A',
  'app/src/main/java/com/omnicodespace/ide/data/build/UniversalBuilderManager.kt': 'A',
  'app/src/main/java/com/omnicodespace/ide/data/agents/AgentSwarmOrchestrator.kt': 'M',
  'app/src/main/java/com/omnicodespace/ide/ui/WorkspaceActivity.kt': 'M',
  'app/src/main/res/layout/layout_mcp_skills_hub.xml': 'A',
  'app/src/main/res/layout/layout_autonomous_runner.xml': 'A',
  'app/src/main/res/layout/layout_build_studio.xml': 'A',
  'app/src/main/res/layout/layout_overflow_menu.xml': 'M',
};

export const INITIAL_WORKSPACE_FILES: WorkspaceFile[] = Object.entries(rawAndroidModules)
  .map(([fullPath, content]) => {
    const relativePath = fullPath.replace(/^\/omnicodespace-android\//, '');
    return {
      path: relativePath,
      content,
      language: detectLanguage(relativePath),
      gitStatus: INITIAL_GIT_STATUS[relativePath] ?? null,
      staged: false,
      isDirty: false,
    };
  })
  .sort((a, b) => a.path.localeCompare(b.path));

export const INITIAL_OPEN_TABS: string[] = [
  'app/src/main/java/com/omnicodespace/ide/data/mcp/McpHostManager.kt',
  'app/src/main/java/com/omnicodespace/ide/data/mcp/NativeMcpProviders.kt',
  'app/src/main/java/com/omnicodespace/ide/data/autonomous/AutonomousGoalEngine.kt',
  'app/src/main/java/com/omnicodespace/ide/data/autonomous/AutomationWorker.kt',
  'app/src/main/java/com/omnicodespace/ide/data/build/UniversalBuilderManager.kt',
  'app/src/main/res/layout/layout_mcp_skills_hub.xml',
  'app/src/main/res/layout/layout_autonomous_runner.xml',
  'app/src/main/res/layout/layout_build_studio.xml',
].filter((path) => INITIAL_WORKSPACE_FILES.some((f) => f.path === path));

export const INITIAL_TOOLCHAINS: ToolchainItem[] = [
  {
    id: 'python',
    name: 'Python + pip (python-build-standalone)',
    binary: 'python3',
    version: '3.12.7',
    sizeMb: 28,
    description: 'Official Astral/Indygreg aarch64-unknown-linux-gnu standalone release with pip & SHA-256 verification.',
    installScript: 'https://github.com/indygreg/python-build-standalone/releases/download/20241016/cpython-3.12.7+20241016-aarch64-unknown-linux-gnu-install_only_stripped.tar.gz',
    verifyCmd: 'python3 --version',
    verifyOutput: 'Python 3.12.7 (aarch64-unknown-linux-gnu)',
    status: 'not_installed',
    progress: 0,
  },
  {
    id: 'nodejs',
    name: 'Node.js & npm (Official Dist)',
    binary: 'node',
    version: '22.11.0',
    sizeMb: 25,
    description: 'Official nodejs.org Linux ARM64 .tar.xz archive verified against SHASUMS256.txt.',
    installScript: 'https://nodejs.org/dist/v22.11.0/node-v22.11.0-linux-arm64.tar.xz',
    verifyCmd: 'node --version',
    verifyOutput: 'v22.11.0 (linux-arm64)',
    status: 'not_installed',
    progress: 0,
  },
  {
    id: 'golang',
    name: 'Go (Official go.dev)',
    binary: 'go',
    version: '1.23.3',
    sizeMb: 68,
    description: 'Official Google Go ARM64 binary distribution verified with .sha256.',
    installScript: 'https://go.dev/dl/go1.23.3.linux-arm64.tar.gz',
    verifyCmd: 'go version',
    verifyOutput: 'go version go1.23.3 linux/arm64',
    status: 'not_installed',
    progress: 0,
  },
  {
    id: 'rust',
    name: 'Rust (rustc & cargo)',
    binary: 'rustc',
    version: '1.82.0',
    sizeMb: 165,
    description: 'Official static.rust-lang.org aarch64 standalone compiler & cargo .tar.xz.',
    installScript: 'https://static.rust-lang.org/dist/rust-1.82.0-aarch64-unknown-linux-gnu.tar.xz',
    verifyCmd: 'rustc --version',
    verifyOutput: 'rustc 1.82.0 (f6e511eec 2024-10-15) aarch64',
    status: 'not_installed',
    progress: 0,
  },
  {
    id: 'openjdk21',
    name: 'Java (OpenJDK 21 Temurin)',
    binary: 'javac',
    version: '21 LTS',
    sizeMb: 190,
    description: 'Official Eclipse Adoptium / Temurin v3 API Linux aarch64 HotSpot JDK 21.',
    installScript: 'https://api.adoptium.net/v3/binary/latest/21/ga/linux/aarch64/jdk/hotspot/normal/eclipse',
    verifyCmd: 'javac -version',
    verifyOutput: 'javac 21.0.5 (Temurin-21.0.5+11)',
    status: 'installed',
    progress: 100,
  },
  {
    id: 'clang-llvm',
    name: 'C / C++ (Clang / LLVM 19)',
    binary: 'clang',
    version: '19.1.4',
    sizeMb: 210,
    description: 'Official LLVM Project GitHub Linux-ARM64 .tar.xz toolchain (clang, clang++, lld).',
    installScript: 'https://github.com/llvm/llvm-project/releases/download/llvmorg-19.1.4/LLVM-19.1.4-Linux-ARM64.tar.xz',
    verifyCmd: 'clang --version',
    verifyOutput: 'clang version 19.1.4 (aarch64-unknown-linux-gnu)',
    status: 'not_installed',
    progress: 0,
  },
  {
    id: 'git',
    name: 'Git (ARM64 Portable)',
    binary: 'git',
    version: '2.47.0',
    sizeMb: 18,
    description: 'Official ARM64 Git bundle paired with JGit sync engine in filesDir/usr/bin.',
    installScript: 'https://github.com/git/git/archive/refs/tags/v2.47.0.tar.gz',
    verifyCmd: 'git --version',
    verifyOutput: 'git version 2.47.0 (aarch64)',
    status: 'installed',
    progress: 100,
  },
];

export const INITIAL_GIT_COMMITS: GitCommit[] = [
  {
    hash: 'e52b9d4',
    message: 'feat(phase5): add embedded MCP Hub (Native/Stdio/SSE), Autonomous Goal Engine, WorkManager Automation & Universal Build/Export Studio',
    author: 'OmniCodespace Local',
    timestamp: 'just now',
    branch: 'main',
  },
  {
    hash: 'a91e7c3',
    message: 'feat(phase4): add ultra-minimal top bar, reordered terminal stack, whole-repo AST indexer, LSP diagnostics, multi-agent swarm & shadow workspace',
    author: 'OmniCodespace Local',
    timestamp: '5m ago',
    branch: 'main',
  },
  {
    hash: 'f82c4e9',
    message: 'feat(phase3): add Kaggle GPU/TPU AI bridge, AES256-GCM Secrets Vault, NanoHTTPD/WebSocket LAN Web IDE Host & Smart Template Engine',
    author: 'OmniCodespace Local',
    timestamp: '6m ago',
    branch: 'main',
  },
  {
    hash: 'd4f92a1',
    message: 'feat(phase2): migrate to pure Android XML Views, FloatingWindowManager, Java PTY & official ARM64 installer',
    author: 'OmniCodespace Local',
    timestamp: '12m ago',
    branch: 'main',
  },
  {
    hash: '9e4c1b2',
    message: 'refactor(android): extract standalone project into omnicodespace-android/ + CI APK workflow',
    author: 'OmniCodespace Local',
    timestamp: '15m ago',
    branch: 'main',
  },
  {
    hash: '4a71f09',
    message: 'feat(auth): integrate AndroidX CredentialManager + Supabase IDToken & Skip Login',
    author: 'OmniCodespace Local',
    timestamp: '32m ago',
    branch: 'main',
  },
];
