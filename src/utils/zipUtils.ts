import JSZip from 'jszip';
import { WorkspaceFile } from '../types/ide';
import { detectLanguage } from './syntaxHighlight';

export async function exportWorkspaceAsZip(
  files: WorkspaceFile[],
  archiveName = 'OmniCodespace-Android-IDE.zip'
): Promise<void> {
  const zip = new JSZip();

  for (const file of files) {
    zip.file(file.path, file.content);
  }

  const blob = await zip.generateAsync({ type: 'blob' });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = archiveName;
  document.body.appendChild(anchor);
  anchor.click();
  document.body.removeChild(anchor);
  URL.revokeObjectURL(url);
}

export async function importZipArchive(file: File): Promise<WorkspaceFile[]> {
  const zip = await JSZip.loadAsync(file);
  const imported: WorkspaceFile[] = [];

  const entries = Object.values(zip.files);
  for (const entry of entries) {
    if (entry.dir) continue;
    // Block directory traversal entries
    const cleanPath = entry.name.replace(/^\/+/, '');
    if (cleanPath.includes('..') || cleanPath.startsWith('__MACOSX/')) continue;

    const content = await entry.async('string');
    imported.push({
      path: cleanPath,
      content,
      language: detectLanguage(cleanPath),
      gitStatus: 'U',
      staged: false,
      isDirty: false,
    });
  }

  return imported;
}
