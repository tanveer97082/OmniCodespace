export type GitFileStatus = 'M' | 'U' | 'A' | null;

export interface WorkspaceFile {
  path: string; // e.g. "app/src/main/java/com/omnicodespace/ide/MainActivity.kt"
  content: string;
  language:
    | 'kotlin'
    | 'java'
    | 'xml'
    | 'gradle'
    | 'sql'
    | 'proguard'
    | 'properties'
    | 'python'
    | 'javascript'
    | 'typescript'
    | 'json'
    | 'shell'
    | 'markdown'
    | 'plaintext';
  gitStatus?: GitFileStatus;
  staged?: boolean;
  isDirty?: boolean;
}

export interface FileTreeNode {
  name: string;
  path: string;
  type: 'folder' | 'file';
  children?: FileTreeNode[];
  gitStatus?: GitFileStatus;
}

export interface ToolchainItem {
  id: string;
  name: string;
  binary: string;
  version: string;
  sizeMb: number;
  description: string;
  installScript: string;
  verifyCmd: string;
  verifyOutput: string;
  status: 'not_installed' | 'downloading' | 'extracting' | 'installed';
  progress: number;
}

export interface TerminalEntry {
  id: string;
  type: 'command' | 'stdout' | 'stderr' | 'info';
  text: string;
}

export interface GitCommit {
  hash: string;
  message: string;
  author: string;
  timestamp: string;
  branch: string;
}

export interface AuthSession {
  mode: 'local' | 'cloud';
  googleEmail?: string;
  googleName?: string;
  supabaseUserId?: string;
  githubConnected: boolean;
  githubUsername?: string;
  githubRepo?: string;
  lastSyncedAt?: string;
}
