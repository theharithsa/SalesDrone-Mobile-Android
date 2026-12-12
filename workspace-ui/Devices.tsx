import { useCallback, useEffect, useState } from 'react';
import { native, request } from './bridge';
export default function Devices() {
  const [items, setItems] = useState<any[]>([]),
    [error, setError] = useState(''),
    [notice, setNotice] = useState('');
  const [busy, setBusy] = useState(false);
  const read = useCallback(async () => {
    let cursor = '',
      rows: any[] = [];
    do {
      const p = await request(
        '/devices?limit=25' + (cursor ? '&cursor=' + encodeURIComponent(cursor) : ''),
      );
      rows.push(...p.items);
      cursor = p.nextCursor;
    } while (cursor);
    setItems(rows);
  }, []);
  useEffect(() => {
    void read().catch((e) => setError(e.message));
  }, [read]);
  async function change(action: () => Promise<any>, success: string) {
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await action();
      await read();
      setNotice(success);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  return (
    <section>
      <h1>Notifications &amp; devices</h1>
      <button
        className="button primary"
        disabled={busy}
        onClick={() => void change(() => native('registerPush'), 'This device is registered.')}
      >
        Enable reminders on this device
      </button>
      {error && <p role="alert">{error}</p>}
      {notice && <p role="status">{notice}</p>}
      <h2>Registered devices</h2>
      {!items.length && <p>No registered devices.</p>}
      {items.map((d) => (
        <article className="panel" key={d.id}>
          <h3>{d.label}</h3>
          <p>
            {d.enabled ? 'Enabled' : 'Disabled'}
            {d.lastSeenAt ? ' · ' + new Date(d.lastSeenAt).toLocaleDateString() : ''}
          </p>
          <div className="mobile-tool-actions">
            <button
              disabled={busy || !d.enabled}
              onClick={() =>
                void change(
                  () => request('/devices/' + encodeURIComponent(d.id) + '/test', 'POST', {}),
                  'Test reminder sent.',
                )
              }
            >
              Send test
            </button>
            <button
              disabled={busy}
              onClick={() => {
                if (window.confirm('Revoke reminders for this device?'))
                  void change(() => native('revokePush', { device: d.id }), 'Device revoked.');
              }}
            >
              Revoke device
            </button>
          </div>
        </article>
      ))}
    </section>
  );
}
