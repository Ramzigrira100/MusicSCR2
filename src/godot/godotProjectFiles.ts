import JSZip from 'jszip';
import { buildCharacterFiles } from './filesCharacter';
import { buildCoreFiles } from './filesCore';
import { buildHUDAndSceneFiles } from './filesHUDAndScenes';
import { buildWorldAndAIFiles } from './filesWorldAndAI';
import { GodotFileEntry, GodotProjectConfig } from './types';

export function generateGodotProjectFiles(config: GodotProjectConfig): GodotFileEntry[] {
  return [
    ...buildCoreFiles(config),
    ...buildHUDAndSceneFiles(config),
    ...buildCharacterFiles(),
    ...buildWorldAndAIFiles(),
  ];
}

export async function downloadGodotProjectZip(config: GodotProjectConfig): Promise<void> {
  const files = generateGodotProjectFiles(config);
  const zip = new JSZip();
  const folderName = config.projectName.replace(/[^a-zA-Z0-9_-]/g, '') || 'AshenValenceRPG';
  const root = zip.folder(folderName);

  if (!root) {
    throw new Error('Failed to initialize ZIP archive');
  }

  for (const file of files) {
    root.file(file.path, file.content);
  }

  // Empty placeholder directory marker for optional custom .glb override
  root.file(
    'assets/models/PUT_CUSTOM_HEROINE_GLB_HERE.txt',
    'Optional: Place a custom rigged female .glb model named heroine.glb in this folder to override the built-in procedural realistic heroine.'
  );

  const blob = await zip.generateAsync({ type: 'blob', compression: 'DEFLATE' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = `${folderName}_Godot47_Android.zip`;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  window.setTimeout(() => URL.revokeObjectURL(url), 4000);
}
