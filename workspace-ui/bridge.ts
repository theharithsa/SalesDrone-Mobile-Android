// The native host exposes this channel only to the bundled document's origin and main frame.
type Reply = { id: number; data?: any; error?: { message: string; status: number; code: string } };
declare const SalesDroneWorkspace: {
  postMessage(message: string): void;
  onmessage: (event: MessageEvent<string>) => void;
};

let sequence = 0;
const calls = new Map<number, (reply: Reply) => void>();
SalesDroneWorkspace.onmessage = (event) => {
  const reply: Reply = JSON.parse(event.data);
  calls.get(reply.id)?.(reply);
};

export function native<T = any>(action: string, args = {}, signal?: AbortSignal): Promise<T> {
  return new Promise((resolve, reject) => {
    const id = ++sequence;
    const abort = () => {
      calls.delete(id);
      reject(new DOMException('Cancelled', 'AbortError'));
    };
    if (signal?.aborted) return abort();
    signal?.addEventListener('abort', abort, { once: true });
    calls.set(id, (reply) => {
      calls.delete(id);
      signal?.removeEventListener('abort', abort);
      if (reply.error) reject(Object.assign(new Error(reply.error.message), reply.error));
      else resolve(reply.data);
    });
    try {
      const message = JSON.stringify({ id, action, ...args });
      if (message.length > 12 * 1024 * 1024)
        throw Error('This request is too large. Use a smaller file or selection.');
      SalesDroneWorkspace.postMessage(message);
    } catch (error) {
      calls.delete(id);
      signal?.removeEventListener('abort', abort);
      reject(error);
    }
  });
}

export function request(path: string, method = 'GET', body?: any, key?: string, signal?: AbortSignal) {
  return native('request', { path, method, body, key }, signal);
}

export function openLead(id: string) {
  return native('lead', { record: id });
}

export function connectDocumentActions(reportError: (message: string) => void) {
  document.addEventListener('click', (event) => {
    const link = (event.target as Element).closest?.('a[href]');
    if (!(link instanceof HTMLAnchorElement)) return;
    if (link.origin === location.origin && /^\/leads\/[^/]+$/.test(link.pathname)) {
      event.preventDefault();
      void openLead(decodeURIComponent(link.pathname.slice(7))).catch((e) => reportError(e.message));
    }
  });
  // Web exports use detached blob links. Stream each selected document through the Android picker.
  const click = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    if (!this.download || !this.href.startsWith('blob:')) return click.call(this);
    const name = this.download;
    void fetch(this.href)
      .then((response) => response.blob())
      .then(async (blob) => {
        const { handle } = await native('fileStart', { name });
        if (!handle) return;
        try {
          for (let off = 0; off < blob.size; off += 48 * 1024) {
            const bytes = new Uint8Array(await blob.slice(off, off + 48 * 1024).arrayBuffer());
            await native('fileChunk', { handle, chunk: btoa(String.fromCharCode(...bytes)) });
          }
          await native('fileEnd', { handle });
        } catch (error) {
          await native('fileEnd', { handle }).catch(() => {});
          throw error;
        }
      })
      .catch((e) => reportError(e.message));
  };
}
