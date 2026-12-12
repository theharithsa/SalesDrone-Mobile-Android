import { useCallback, useEffect, useState } from 'react';
import { CorrectionForm, TaskAssignmentForm } from '../src/components/Forms';
import AutomaticReminder from '../src/components/AutomaticReminder';
import Assignment from '../src/components/Assignment';
import Files from '../src/features/LeadFiles';
import Score from '../src/components/LeadScore';
import { native } from './bridge';

function TaskAssignments({ options: o, request }: any) {
  const [tasks, setTasks] = useState<any[]>([]),
    [members, setMembers] = useState<any[]>([]);
  const [next, setNext] = useState(''),
    [error, setError] = useState(''),
    [busy, setBusy] = useState(false);
  const base = '/leads/' + encodeURIComponent(o.lead.id) + '/tasks';
  const load = useCallback(
    async (cursor = '') => {
      setBusy(true);
      setError('');
      try {
        const p = await request(
          base + '?state=Pending&limit=25' + (cursor ? '&cursor=' + encodeURIComponent(cursor) : ''),
        );
        setTasks((rows) => (cursor ? [...rows, ...p.items] : p.items));
        setNext(p.nextCursor || '');
      } catch (e) {
        setError((e as Error).message);
        setTasks([]);
        setNext('');
      } finally {
        setBusy(false);
      }
    },
    [base, request],
  );
  useEffect(() => {
    void load();
    let active = true;
    (async () => {
      let cursor = '';
      const list = [];
      do {
        const p = await request(
          '/lead-assignees?limit=100' + (cursor ? '&cursor=' + encodeURIComponent(cursor) : ''),
        );
        if (!active) return;
        list.push(...p.items.filter((m: any) => m.active));
        cursor = p.nextCursor;
      } while (cursor);
      if (active) setMembers(list);
    })().catch((e) => {
      if (active) setError(e.message);
    });
    return () => {
      active = false;
    };
  }, [load, request]);
  return (
    <section>
      <h1>Task assignments</h1>
      {error && <p role="alert">{error}</p>}
      {tasks.map((t) => (
        <article key={t.id} className="panel">
          <h3>{t.title}</h3>
          <p>{t.responsible?.name || 'Unassigned'}</p>
          {members.length > 0 && (
            <TaskAssignmentForm
              key={t.version}
              task={t}
              members={members}
              onSave={async (data, key) => {
                await request(base + '/' + encodeURIComponent(t.id) + '/assignment', 'PATCH', data, key);
                await load();
              }}
            />
          )}
        </article>
      ))}
      {busy && <p role="status">Loading tasks…</p>}
      {!busy && !error && !tasks.length && <p>No pending tasks.</p>}
      {next && (
        <button disabled={busy} onClick={() => void load(next)}>
          More tasks
        </button>
      )}
    </section>
  );
}

function Timeline({ options: o, request }: any) {
  const [rows, setRows] = useState<any[]>([]),
    [next, setNext] = useState(''),
    [error, setError] = useState('');
  const [selected, select] = useState<any>(null),
    [busy, setBusy] = useState(false);
  const load = useCallback(
    async (cursor = '') => {
      setBusy(true);
      setError('');
      try {
        const data = await request(
          '/leads/' +
            encodeURIComponent(o.lead.id) +
            '/activities?limit=25' +
            (cursor ? '&cursor=' + encodeURIComponent(cursor) : ''),
        );
        setRows((previous) => (cursor ? [...previous, ...data.items] : data.items));
        setNext(data.nextCursor || '');
      } catch (e) {
        setRows([]);
        setNext('');
        setError((e as Error).message);
      } finally {
        setBusy(false);
      }
    },
    [o, request],
  );
  useEffect(() => {
    void load();
  }, [load]);
  if (selected)
    return (
      <section>
        <h1>Correct activity</h1>
        <CorrectionForm
          activity={selected}
          choices={o.fields.values}
          onCancel={() => select(null)}
          onSave={async (data, key) => {
            await request(
              '/activities/' + encodeURIComponent(selected.id) + '/corrections',
              'POST',
              data,
              key,
            );
            select(null);
            await load();
          }}
        />
      </section>
    );
  return (
    <section>
      <h1>Activity &amp; reminders</h1>
      {error && (
        <p role="alert">
          {error}
          <button onClick={() => void load()}>Retry</button>
        </p>
      )}
      {rows.map((a) => (
        <article className="panel" key={a.id}>
          <h3>{a.type === 'call' ? 'Call' : a.type === 'note' ? 'Comment' : 'Lead updated'}</h3>
          <p>{a.notes}</p>
          <p>{new Date(a.createdAt).toLocaleString(undefined, { timeZone: o.timezone })}</p>
          {['call', 'note'].includes(a.type) &&
            o.capabilities.includes('activities:write') &&
            (o.admin || o.uid === a.actorUid) &&
            !o.lead.archived && (
              <button className="button" onClick={() => select(a)}>
                Correct entry
              </button>
            )}
          <AutomaticReminder
            activity={a}
            timezone={o.timezone}
            canManage={o.capabilities.includes('tasks:write') && (o.admin || o.uid === a.actorUid)}
            onAction={async (body) => {
              await request(
                '/activities/' + encodeURIComponent(a.id) + '/automatic-reminder',
                'PATCH',
                body,
              );
              await load();
            }}
          />
        </article>
      ))}
      {busy && <p role="status">Loading activity…</p>}
      {!busy && !rows.length && !error && <p>No activity recorded.</p>}
      {next && (
        <button disabled={busy} onClick={() => void load(next)}>
          Earlier activity
        </button>
      )}
    </section>
  );
}

export default function LeadTools({ options: o, request }: any) {
  const [lead, setLead] = useState(o.lead),
    [error, setError] = useState(''),
    [busy, setBusy] = useState(false);
  const [reason, setReason] = useState(''),
    [editing, setEditing] = useState(false);
  const can = (c: string) => o.capabilities.includes(c);
  const path = '/leads/' + encodeURIComponent(lead.id);
  const reload = async () => setLead(await request(path));
  async function change(save: () => Promise<any>) {
    setBusy(true);
    setError('');
    try {
      await save();
      setEditing(false);
      setReason('');
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  if (o.section === 'tasks') return <TaskAssignments options={o} request={request} />;
  if (o.section === 'timeline') return <Timeline options={o} request={request} />;
  if (o.section === 'files')
    return (
      <>
        <h1>Lead files</h1>
        <p>{lead.name}</p>
        <Files
          leadId={lead.id}
          request={request}
          demo={o.demo}
          canEdit={can('leads:edit') && !lead.archived}
        />
      </>
    );
  if (o.section === 'score')
    return (
      <>
        <h1>Lead score</h1>
        <Score
          leadId={lead.id}
          version={lead.version}
          request={request}
          canRefresh={!o.demo && can('leads:edit') && o.intelligence && !lead.archived}
          timezone={o.timezone}
          demo={o.demo}
        />
      </>
    );
  return (
    <section>
      <h1>Manage lead</h1>
      <p>{lead.name}</p>
      {error && <p role="alert">{error}</p>}
      {can('assignments:write') && !lead.archived && (
        <Assignment lead={lead} request={request} onSaved={reload} />
      )}
      {can('leads:edit') && !lead.archived && (
        <>
          <h2>Outreach</h2>
          <p>
            {lead.doNotContact
              ? 'Do not contact · ' + (lead.suppressionReason || 'Suppressed')
              : 'Outreach is allowed.'}
          </p>
          {editing ? (
            <form
              onSubmit={(e) => {
                e.preventDefault();
                void change(async () => {
                  await request(
                    path,
                    'PATCH',
                    {
                      expectedVersion: lead.version,
                      doNotContact: true,
                      suppressionReason: reason.trim(),
                    },
                    crypto.randomUUID(),
                  );
                  await reload();
                });
              }}
            >
              <label>
                Reason
                <input
                  required
                  maxLength={500}
                  value={reason}
                  onChange={(e) => setReason(e.target.value)}
                />
              </label>
              <button className="button" disabled={busy || !reason.trim()}>
                Save do not contact
              </button>
            </form>
          ) : (
            <button
              className="button"
              disabled={busy}
              onClick={() => {
                if (!lead.doNotContact) setEditing(true);
                else if (window.confirm('Allow outreach to this lead?'))
                  void change(async () => {
                    await request(
                      path,
                      'PATCH',
                      { expectedVersion: lead.version, doNotContact: false, suppressionReason: '' },
                      crypto.randomUUID(),
                    );
                    await reload();
                  });
              }}
            >
              {lead.doNotContact ? 'Allow outreach' : 'Mark do not contact'}
            </button>
          )}
          <h2>Archive</h2>
          <p>Archiving removes the lead from active lists and cancels pending outreach.</p>
          <button
            className="button"
            disabled={busy}
            onClick={() => {
              if (window.confirm('Archive this lead and cancel pending outreach?'))
                void change(async () => {
                  await request(path + '/archive', 'POST', { expectedVersion: lead.version });
                  await native('archived');
                });
            }}
          >
            Archive lead
          </button>
        </>
      )}
    </section>
  );
}
