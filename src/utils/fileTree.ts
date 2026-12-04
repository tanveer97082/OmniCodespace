import { FileTreeNode, WorkspaceFile } from '../types/ide';

export function buildFileTree(
  files: WorkspaceFile[],
  emptyFolders: string[] = []
): FileTreeNode[] {
  const root: FileTreeNode[] = [];

  const ensureFolder = (folderPath: string): FileTreeNode => {
    const parts = folderPath.split('/').filter(Boolean);
    let currentLevel = root;
    let accum = '';

    for (const part of parts) {
      accum = accum ? `${accum}/${part}` : part;
      let existing = currentLevel.find(
        (n) => n.type === 'folder' && n.name === part
      );
      if (!existing) {
        existing = {
          name: part,
          path: accum,
          type: 'folder',
          children: [],
        };
        currentLevel.push(existing);
      }
      currentLevel = existing.children!;
    }

    return currentLevel as unknown as FileTreeNode;
  };

  for (const folder of emptyFolders) {
    ensureFolder(folder);
  }

  for (const file of files) {
    const parts = file.path.split('/').filter(Boolean);
    const fileName = parts[parts.length - 1];
    const parentParts = parts.slice(0, -1);

    let currentLevel = root;
    let accum = '';
    for (const part of parentParts) {
      accum = accum ? `${accum}/${part}` : part;
      let folder = currentLevel.find(
        (n) => n.type === 'folder' && n.name === part
      );
      if (!folder) {
        folder = {
          name: part,
          path: accum,
          type: 'folder',
          children: [],
        };
        currentLevel.push(folder);
      }
      currentLevel = folder.children!;
    }

    currentLevel.push({
      name: fileName,
      path: file.path,
      type: 'file',
      gitStatus: file.gitStatus,
    });
  }

  const sortNodes = (nodes: FileTreeNode[]): FileTreeNode[] => {
    nodes.sort((a, b) => {
      if (a.type !== b.type) return a.type === 'folder' ? -1 : 1;
      return a.name.localeCompare(b.name);
    });
    for (const node of nodes) {
      if (node.children) sortNodes(node.children);
    }
    return nodes;
  };

  return sortNodes(root);
}
