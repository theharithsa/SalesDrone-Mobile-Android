// Same interface as the two web transport functions used by LeadFiles.
// File contents travel in bounded chunks. Firebase credentials stay in the Android API client.
import { native } from './bridge';
const CHUNK = 48 * 1024;
export async function uploadFileBytes<T>(
  path: string,
  file: File,
  progress: (p: number) => void,
  signal: AbortSignal,
): Promise<T> {
  signal.throwIfAborted();
  const { handle } = await native('attachmentUpload', { path, size: file.size });
  try {
    for (let off = 0; off < file.size; off += CHUNK) {
      signal.throwIfAborted();
      const bytes = new Uint8Array(await file.slice(off, off + CHUNK).arrayBuffer());
      await native('attachmentAppend', { handle, chunk: btoa(String.fromCharCode(...bytes)) });
      progress(Math.min(90, Math.round(((off + bytes.length) / file.size) * 90)));
    }
    signal.throwIfAborted();
    const result = await native<T>('attachmentCommit', { handle });
    progress(100);
    return result;
  } finally {
    void native('attachmentRelease', { handle }).catch(() => {});
  }
}
export async function downloadFileBytes(path: string): Promise<Blob> {
  const { handle, size } = await native('attachmentDownload', { path });
  const parts: ArrayBuffer[] = [];
  try {
    for (let off = 0; off < size; off += CHUNK) {
      const { chunk } = await native('attachmentRead', { handle, offset: off });
      parts.push(Uint8Array.from(atob(chunk), (c) => c.charCodeAt(0)).buffer);
    }
    return new Blob(parts);
  } finally {
    void native('attachmentRelease', { handle }).catch(() => {});
  }
}
