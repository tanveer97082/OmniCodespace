import React, { useMemo, useRef, useState } from 'react';
import {
  ChevronDown,
  ChevronRight,
  Download,
  FileCode2,
  FilePlus,
  Folder,
  FolderOpen,
  FolderPlus,
  Pencil,
  Search,
  Trash2,
  Upload,
} from 'lucide-react';
import { FileTreeNode, WorkspaceFile } from '../types/ide';
import { buildFileTree } from '../utils/fileTree';

interface FileExplorerProps {
  files: WorkspaceFile[];
  emptyFolders: string[];
  activeFilePath: string | null;
  workspaceRootLabel: string;
  onOpenFile: (path: string) => void;
  onCreateFile: (path: string) => void;
  onCreateFolder: (path: string) => void;
  onRenameNode: (oldPath: string, newName: string, isFolder: boolean) => void;
  onDeleteNode: (path: string, isFolder: boolean) => void;
  onExportZip: () => void;
  onImportZip: (file: File) => void;
}

export const FileExplorer: React.FC<FileExplorerProps> = ({
  files,
  emptyFolders,
  activeFilePath,
  workspaceRootLabel,
  onOpenFile,
  onCreateFile,
  onCreateFolder,
  onRenameNode,
  onDeleteNode,
  onExportZip,
  onImportZip,
}) => {
  const [searchQuery, setSearchQuery] = useState('');
  const [expandedFolders, setExpandedFolders] = useState<Set<string>>(
    () =>
      new Set([
        'gradle',
        'gradle/wrapper',
        'app',
        'app/src',
        'app/src/main',
        'app/src/main/assets',
        'app/src/main/assets/kaggle_worker',
        'app/src/main/assets/web_ide',
        'app/src/main/java',
        'app/src/main/java/com',
        'app/src/main/java/com/omnicodespace',
        'app/src/main/java/com/omnicodespace/ide',
        'app/src/main/java/com/omnicodespace/ide/ui',
        'app/src/main/java/com/omnicodespace/ide/ui/agents',
        'app/src/main/java/com/omnicodespace/ide/ui/ai',
        'app/src/main/java/com/omnicodespace/ide/ui/auth',
        'app/src/main/java/com/omnicodespace/ide/ui/editor',
        'app/src/main/java/com/omnicodespace/ide/ui/explorer',
        'app/src/main/java/com/omnicodespace/ide/ui/secrets',
        'app/src/main/java/com/omnicodespace/ide/ui/templates',
        'app/src/main/java/com/omnicodespace/ide/ui/terminal',
        'app/src/main/java/com/omnicodespace/ide/ui/toolchains',
        'app/src/main/java/com/omnicodespace/ide/ui/window',
        'app/src/main/java/com/omnicodespace/ide/data',
        'app/src/main/java/com/omnicodespace/ide/data/agents',
        'app/src/main/java/com/omnicodespace/ide/data/ai',
        'app/src/main/java/com/omnicodespace/ide/data/autonomous',
        'app/src/main/java/com/omnicodespace/ide/data/brain',
        'app/src/main/java/com/omnicodespace/ide/data/build',
        'app/src/main/java/com/omnicodespace/ide/data/lsp',
        'app/src/main/java/com/omnicodespace/ide/data/mcp',
        'app/src/main/java/com/omnicodespace/ide/data/shadow',
        'app/src/main/java/com/omnicodespace/ide/data/supabase',
        'app/src/main/java/com/omnicodespace/ide/data/git',
        'app/src/main/java/com/omnicodespace/ide/data/local',
        'app/src/main/java/com/omnicodespace/ide/data/templates',
        'app/src/main/java/com/omnicodespace/ide/data/toolchains',
        'app/src/main/java/com/omnicodespace/ide/server',
        'app/src/main/java/com/omnicodespace/ide/terminal',
        'app/src/main/java/com/omnicodespace/ide/security',
        'app/src/main/java/com/omnicodespace/ide/util',
        'app/src/main/res',
        'app/src/main/res/values',
        'app/src/main/res/xml',
        'app/src/main/res/layout',
        'app/src/main/res/drawable',
        'app/src/main/res/mipmap-anydpi-v26',
        'supabase',
      ])
  );

  const [creatingMode, setCreatingMode] = useState<'file' | 'folder' | null>(null);
  const [newNodePath, setNewNodePath] = useState('');
  const [renamingPath, setRenamingPath] = useState<string | null>(null);
  const [renameValue, setRenameValue] = useState('');
  const zipInputRef = useRef<HTMLInputElement | null>(null);

  const filteredFiles = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    if (!q) return files;
    return files.filter((f) => f.path.toLowerCase().includes(q));
  }, [files, searchQuery]);

  const tree = useMemo(
    () => buildFileTree(filteredFiles, searchQuery.trim() ? [] : emptyFolders),
    [filteredFiles, emptyFolders, searchQuery]
  );

  const toggleFolder = (folderPath: string) => {
    setExpandedFolders((prev) => {
      const next = new Set(prev);
      if (next.has(folderPath)) next.delete(folderPath);
      else next.add(folderPath);
      return next;
    });
  };

  const handleConfirmCreate = (e: React.FormEvent) => {
    e.preventDefault();
    const cleaned = newNodePath.trim().replace(/^\/+|\/+$/g, '');
    if (!cleaned) {
      setCreatingMode(null);
      return;
    }
    if (creatingMode === 'file') {
      onCreateFile(cleaned);
    } else if (creatingMode === 'folder') {
      onCreateFolder(cleaned);
      setExpandedFolders((prev) => new Set(prev).add(cleaned));
    }
    setNewNodePath('');
    setCreatingMode(null);
  };

  const handleConfirmRename = (node: FileTreeNode) => {
    const cleaned = renameValue.trim();
    if (cleaned && cleaned !== node.name) {
      onRenameNode(node.path, cleaned, node.type === 'folder');
    }
    setRenamingPath(null);
    setRenameValue('');
  };

  const renderNode = (node: FileTreeNode, depth: number) => {
    const isFolder = node.type === 'folder';
    const isExpanded = searchQuery.trim().length > 0 || expandedFolders.has(node.path);
    const isActive = !isFolder && node.path === activeFilePath;
    const isRenaming = renamingPath === node.path;

    return (
      <div key={node.path}>
        <div
          className={`group flex items-center justify-between h-8 pr-2 cursor-pointer select-none border-b border-transparent ${
            isActive
              ? 'bg-[#121212] text-[#FFFFFF]'
              : 'text-[#C8C8C8] hover:bg-[#121212] hover:text-[#FFFFFF]'
          }`}
          style={{ paddingLeft: `${depth * 14 + 10}px` }}
          onClick={() => {
            if (isRenaming) return;
            if (isFolder) toggleFolder(node.path);
            else onOpenFile(node.path);
          }}
        >
          <div className="flex items-center gap-1.5 min-w-0 flex-1">
            {isFolder ? (
              <>
                {isExpanded ? (
                  <ChevronDown className="w-3.5 h-3.5 shrink-0 text-[#888888]" />
                ) : (
                  <ChevronRight className="w-3.5 h-3.5 shrink-0 text-[#888888]" />
                )}
                {isExpanded ? (
                  <FolderOpen className="w-3.5 h-3.5 shrink-0 text-[#FFFFFF]" />
                ) : (
                  <Folder className="w-3.5 h-3.5 shrink-0 text-[#A0A0A0]" />
                )}
              </>
            ) : (
              <>
                <span className="w-3.5 shrink-0" />
                <FileCode2 className="w-3.5 h-3.5 shrink-0 text-[#A0A0A0]" />
              </>
            )}

            {isRenaming ? (
              <input
                type="text"
                autoFocus
                value={renameValue}
                onChange={(e) => setRenameValue(e.target.value)}
                onBlur={() => handleConfirmRename(node)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter') handleConfirmRename(node);
                  if (e.key === 'Escape') {
                    setRenamingPath(null);
                    setRenameValue('');
                  }
                }}
                onClick={(e) => e.stopPropagation()}
                className="w-full bg-[#000000] border border-[#FFFFFF] px-1.5 py-0.5 text-xs font-mono text-[#FFFFFF] outline-none"
              />
            ) : (
              <span
                className={`truncate text-xs font-mono ${
                  isActive ? 'text-[#FFFFFF] font-medium' : ''
                }`}
                title={node.path}
              >
                {node.name}
              </span>
            )}
          </div>

          <div className="flex items-center gap-1.5 shrink-0 ml-2">
            {!isRenaming && (
              <div className="hidden group-hover:flex items-center gap-1">
                <button
                  type="button"
                  title="Rename"
                  aria-label={`Rename ${node.name}`}
                  onClick={(e) => {
                    e.stopPropagation();
                    setRenamingPath(node.path);
                    setRenameValue(node.name);
                  }}
                  className="p-0.5 text-[#888888] hover:text-[#FFFFFF]"
                >
                  <Pencil className="w-3 h-3" />
                </button>
                <button
                  type="button"
                  title="Delete"
                  aria-label={`Delete ${node.name}`}
                  onClick={(e) => {
                    e.stopPropagation();
                    onDeleteNode(node.path, isFolder);
                  }}
                  className="p-0.5 text-[#888888] hover:text-[#FFFFFF]"
                >
                  <Trash2 className="w-3 h-3" />
                </button>
              </div>
            )}

            {node.gitStatus && (
              <span
                className={`text-[11px] font-mono font-semibold tabular-nums ${
                  node.gitStatus === 'M'
                    ? 'text-[#DCDCAA]'
                    : node.gitStatus === 'A'
                      ? 'text-[#4EC9B0]'
                      : 'text-[#CE9178]'
                }`}
                title={
                  node.gitStatus === 'M'
                    ? 'Modified'
                    : node.gitStatus === 'A'
                      ? 'Added'
                      : 'Untracked'
                }
              >
                {node.gitStatus}
              </span>
            )}
          </div>
        </div>

        {isFolder && isExpanded && node.children && (
          <div>{node.children.map((child) => renderNode(child, depth + 1))}</div>
        )}
      </div>
    );
  };

  return (
    <aside className="flex flex-col h-full w-full bg-[#000000] border-r border-[#2A2A2A] select-none">
      {/* Explorer Header */}
      <div className="flex items-center justify-between h-10 px-3 border-b border-[#2A2A2A] bg-[#000000] shrink-0">
        <span className="text-xs font-semibold text-[#FFFFFF] truncate">
          Explorer
        </span>
        <div className="flex items-center gap-1 shrink-0">
          <button
            type="button"
            title="New File"
            aria-label="New File"
            onClick={() => {
              setCreatingMode('file');
              setNewNodePath('');
            }}
            className="p-1.5 text-[#A0A0A0] hover:text-[#FFFFFF] hover:bg-[#121212] transition-colors"
          >
            <FilePlus className="w-3.5 h-3.5" />
          </button>
          <button
            type="button"
            title="New Folder"
            aria-label="New Folder"
            onClick={() => {
              setCreatingMode('folder');
              setNewNodePath('');
            }}
            className="p-1.5 text-[#A0A0A0] hover:text-[#FFFFFF] hover:bg-[#121212] transition-colors"
          >
            <FolderPlus className="w-3.5 h-3.5" />
          </button>
          <button
            type="button"
            title="Import ZIP Archive"
            aria-label="Import ZIP Archive"
            onClick={() => zipInputRef.current?.click()}
            className="p-1.5 text-[#A0A0A0] hover:text-[#FFFFFF] hover:bg-[#121212] transition-colors"
          >
            <Upload className="w-3.5 h-3.5" />
          </button>
          <button
            type="button"
            title="Export Android Project ZIP"
            aria-label="Export Android Project ZIP"
            onClick={onExportZip}
            className="p-1.5 text-[#A0A0A0] hover:text-[#FFFFFF] hover:bg-[#121212] transition-colors"
          >
            <Download className="w-3.5 h-3.5" />
          </button>
          <input
            ref={zipInputRef}
            type="file"
            accept=".zip"
            className="hidden"
            onChange={(e) => {
              const file = e.target.files?.[0];
              if (file) {
                onImportZip(file);
                e.target.value = '';
              }
            }}
          />
        </div>
      </div>

      {/* Workspace Root Path + Search */}
      <div className="px-3 py-2 border-b border-[#2A2A2A] bg-[#000000] space-y-2 shrink-0">
        <div className="text-[11px] font-mono text-[#888888] truncate" title={workspaceRootLabel}>
          {workspaceRootLabel}
        </div>
        <div className="flex items-center gap-2 bg-[#121212] border border-[#2A2A2A] px-2 h-8 focus-within:border-[#FFFFFF]">
          <Search className="w-3.5 h-3.5 text-[#888888] shrink-0" />
          <input
            type="text"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Filter files..."
            className="w-full bg-transparent text-xs font-mono text-[#FFFFFF] placeholder:text-[#666666] outline-none"
          />
        </div>
      </div>

      {/* Inline Create Input */}
      {creatingMode && (
        <form
          onSubmit={handleConfirmCreate}
          className="px-3 py-2 border-b border-[#2A2A2A] bg-[#121212] space-y-1.5 shrink-0"
        >
          <div className="text-[11px] text-[#A0A0A0]">
            {creatingMode === 'file'
              ? 'New file path (e.g. app/src/main/java/Helper.kt)'
              : 'New folder path (e.g. app/src/main/res/drawable)'}
          </div>
          <div className="flex items-center gap-1.5">
            <input
              type="text"
              autoFocus
              value={newNodePath}
              onChange={(e) => setNewNodePath(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Escape') {
                  setCreatingMode(null);
                  setNewNodePath('');
                }
              }}
              placeholder={creatingMode === 'file' ? 'src/Main.kt' : 'src/utils'}
              className="flex-1 min-w-0 bg-[#000000] border border-[#FFFFFF] px-2 h-7 text-xs font-mono text-[#FFFFFF] outline-none"
            />
            <button
              type="submit"
              className="px-2.5 h-7 bg-[#FFFFFF] text-[#000000] text-xs font-medium whitespace-nowrap shrink-0"
            >
              Add
            </button>
          </div>
        </form>
      )}

      {/* File Tree */}
      <div className="flex-1 overflow-y-auto py-1">
        {tree.length === 0 ? (
          <div className="px-4 py-8 text-center text-xs font-mono text-[#666666]">
            No matching files found.
          </div>
        ) : (
          tree.map((node) => renderNode(node, 0))
        )}
      </div>

      {/* Compact Footer Export Action */}
      <div className="p-2.5 border-t border-[#2A2A2A] bg-[#000000] shrink-0">
        <button
          type="button"
          onClick={onExportZip}
          className="w-full h-9 px-3 bg-[#121212] hover:bg-[#1E1E1E] border border-[#2A2A2A] hover:border-[#FFFFFF] text-xs font-mono text-[#FFFFFF] flex items-center justify-center gap-2 transition-colors whitespace-nowrap"
        >
          <Download className="w-3.5 h-3.5 shrink-0" />
          <span>Export Android ZIP ({files.length} files)</span>
        </button>
      </div>
    </aside>
  );
};
