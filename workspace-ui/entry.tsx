import { createRoot } from 'react-dom/client';
import { useCallback, useEffect, useMemo, useState } from 'react';
import Devices from './Devices';
import LeadTools from './LeadTools';
import Worksheet from './Worksheet';
import Developer from '../src/features/DeveloperSettings';
import Team from '../src/features/TeamPage';
import Dashboard from '../src/features/DashboardPage';
import Assistant from '../src/features/LeadAssistantPage';
import Research from '../src/features/ResearchPage';
import Email from '../src/features/EmailBetaPage';
import Imports from '../src/features/AndroidImportPage';
import Archives from '../src/features/ArchivedLeadsSettings';
import Fields from '../src/features/LeadFieldManager';
import Layout from '../src/components/LeadFieldLayoutSettings';
import Choices from '../src/features/FieldOptionsEditor';
import Insights from '../src/features/AIPersonalizationSettings';
import Scoring from '../src/features/ScoringSettings';
import ResearchSettings from '../src/features/ResearchSettings';
import People from '../src/features/PeopleSettings';
import LeadData from '../src/features/LeadDataSettings';
import { WorkspaceEmail } from '../src/features/EmailSettings';
import { defaultFieldOptions } from '../src/lib/field-options';
import { demoReports } from './demo';
import { connectDocumentActions, native, openLead, request as liveRequest } from './bridge';
import '@astryxdesign/theme-neutral/theme.css';
import '../src/material/tokens.css';
import '../src/material/base.css';
import '../src/material/controls.css';
import '../src/material/workspaces.css';
import '../src/material/dashboard.css';
import '../src/material/settings.css';
import '../src/features/email-settings.css';
import './mobile.css';

type Filter = { assignedToUid?: string; filters?: string; stage?: string };
function LeadResults({
  filter,
  back,
  request,
}: {
  filter: Filter;
  back: () => void;
  request: typeof liveRequest;
}) {
  const [rows, setRows] = useState<any[]>([]),
    [next, setNext] = useState(''),
    [busy, setBusy] = useState(true);
  const [error, setError] = useState('');
  const load = useCallback(
    async (cursor: string, signal?: AbortSignal) => {
      setBusy(true);
      setError('');
      const query = new URLSearchParams(filter);
      if (cursor) query.set('cursor', cursor);
      try {
        const data = await request('/leads?' + query, 'GET', undefined, undefined, signal);
        if (signal?.aborted) return;
        setRows((old) => (cursor ? [...old, ...data.items] : data.items));
        setNext(data.nextCursor || '');
      } catch (e) {
        if (!signal?.aborted) {
          setRows([]);
          setError((e as Error).message);
        }
      } finally {
        if (!signal?.aborted) setBusy(false);
      }
    },
    [filter, request],
  );
  useEffect(() => {
    const controller = new AbortController();
    void load('', controller.signal);
    return () => controller.abort();
  }, [load]);
  return (
    <section>
      <button className="text-button" onClick={back}>
        Back to report
      </button>
      <h1>Matching leads</h1>
      {error && (
        <p role="alert">
          {error} <button onClick={() => void load('')}>Retry</button>
        </p>
      )}
      {rows.map((lead) => (
        <button key={lead.id} className="mobile-result" onClick={() => void openLead(lead.id)}>
          <strong>{lead.name || lead.company || 'Unnamed enquiry'}</strong>
          <small>{[lead.company, lead.stage].filter(Boolean).join(' · ')}</small>
        </button>
      ))}
      {busy ? <p role="status">Loading leads…</p> : !error && !rows.length && <p>No matching leads.</p>}
      {next && !error && (
        <button disabled={busy} onClick={() => void load(next)}>
          Load more leads
        </button>
      )}
    </section>
  );
}

const root = createRoot(document.getElementById('root')!);
const reportError = (message: string) => {
  let alert = document.getElementById('workspace-error');
  if (!alert) {
    alert = document.createElement('p');
    alert.id = 'workspace-error';
    alert.setAttribute('role', 'alert');
    document.body.prepend(alert);
  }
  alert.textContent = message;
};
connectDocumentActions(reportError);
const noChange = () => {};
function Workspace({ options: o }: { options: any }) {
  const request = useMemo(() => (o.demo ? demoReports(o.sample) : liveRequest), [o]);
  useEffect(() => {
    void native('ready');
  }, []);
  const [config, setConfig] = useState(o.fields || defaultFieldOptions);
  const [filter, setFilter] = useState<Filter | null>(null);
  const [notice, setNotice] = useState('');
  const can = (c: string) => o.capabilities.includes(c);
  const dirty = useCallback((state: { dirty: boolean; busy: boolean }) => {
    void native('editing', { dirty: state.dirty, busy: state.busy });
  }, []);
  useEffect(() => {
    const back = (event: Event) => {
      const dialog = document.querySelector('[role="dialog"][data-state="open"], dialog[open]');
      if (dialog) {
        event.preventDefault();
        if (dialog instanceof HTMLDialogElement) {
          dialog.dispatchEvent(new Event('cancel', { cancelable: true }));
        } else {
          dialog.dispatchEvent(
            new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }),
          );
        }
        return;
      }
      if (filter) {
        event.preventDefault();
        setFilter(null);
      }
    };
    window.addEventListener('salesdrone-back', back);
    return () => window.removeEventListener('salesdrone-back', back);
  }, [filter]);
  if (filter) return <LeadResults request={request} filter={filter} back={() => setFilter(null)} />;
  let page;
  switch (o.tool) {
    case 'lead-tools':
      page = <LeadTools options={o} request={o.demo ? liveRequest : request} />;
      break;
    case 'worksheet':
      page = <Worksheet config={config} options={o} request={request} />;
      break;
    case 'notifications':
      page = <Devices />;
      break;
    case 'developer':
      page = <Developer request={request} />;
      break;
    case 'dashboard':
      page = (
        <Dashboard
          request={request}
          demo={o.demo}
          firstName={o.firstName}
          timezone={o.timezone}
          canUseIntelligence={o.intelligence}
          sample={o.sample || { leads: [], tasks: [], activities: [] }}
          refreshKey={0}
          config={config}
          stageOrder={config.values.stage}
          onLead={openLead}
          onTask={(id) => native('task', { record: id })}
          onTasks={() => void native('tasks')}
          onNew={can('leads:create') ? () => void native('newLead') : undefined}
          onStage={(stage) => setFilter({ stage })}
          onCategory={(field, value, empty) =>
            setFilter({
              filters: JSON.stringify([{ field, op: empty ? 'empty' : 'equals', value: empty ? '' : value }]),
            })
          }
        />
      );
      break;
    case 'team':
      page = <Team request={request} demo={o.demo} onLeads={(uid) => setFilter({ assignedToUid: uid })} />;
      break;
    case 'hygiene':
      page = (
        <Research
          mode="hygiene"
          request={request}
          demo={o.demo}
          canRun={can('hygiene:run')}
          canAI={can('hygiene:ai')}
          admin={o.admin}
        />
      );
      break;
    case 'assistant':
      page = <Assistant request={request} demo={o.demo} />;
      break;
    case 'email':
      page = (
        <Email
          request={request}
          admin={o.admin}
          target={null}
          onConsumeTarget={noChange}
          onOpenLead={(lead) => void openLead(lead.id)}
          timezone={o.timezone}
        />
      );
      break;
    case 'imports':
      page = (
        <Imports
          request={request}
          demo={o.demo}
          config={config}
          choices={config.values}
          canWrite={can('imports:write') && !o.demo}
          canDelete={o.admin}
          canManageFields={o.admin && can('members:write')}
          onFieldOptions={setConfig}
          onImported={() => setNotice('Import complete.')}
        />
      );
      break;
    case 'archives':
      page = (
        <Archives
          request={request}
          canRestore={can('leads:edit')}
          onOpenLead={(lead) => void openLead(lead.id)}
        />
      );
      break;
    case 'fields':
      page = (
        <Fields
          config={config}
          request={request}
          onChanged={setConfig}
          onOpenLayout={(tool) => void native('setting', { tool })}
        />
      );
      break;
    case 'field-order':
    case 'lead-header':
      page = (
        <Layout
          config={config}
          mode={o.tool === 'field-order' ? 'order' : 'header'}
          request={request}
          onChanged={setConfig}
          onEditingChange={dirty}
        />
      );
      break;
    case 'choices':
      page = <Choices config={config} request={request} onChanged={setConfig} onEditingChange={dirty} />;
      break;
    case 'ai':
      page = <Insights request={request} />;
      break;
    case 'scoring':
      page = <Scoring request={request} />;
      break;
    case 'research':
      page = <ResearchSettings request={request} fieldOptions={config} />;
      break;
    case 'access':
      page = <People request={request} />;
      break;
    case 'data':
      page = <LeadData request={request} onChanged={noChange} />;
      break;
    case 'email-workspace':
      page = <WorkspaceEmail request={request} timezone={o.timezone} onEditingChange={dirty} />;
      break;
    default:
      throw Error('This workspace screen is unavailable.');
  }
  return (
    <>
      {notice && <p role="status">{notice}</p>}
      {page}
    </>
  );
}

native('open')
  .then((options) => {
    document.documentElement.dataset.colorScheme = options.dark ? 'dark' : 'light';
    // The offline workspace and older configurations can omit optional field groups.
    const fields = {
      ...defaultFieldOptions,
      ...options.fields,
      values: { ...defaultFieldOptions.values, ...options.fields?.values },
    };
    root.render(<Workspace options={{ ...options, fields }} />);
  })
  .catch((e) => reportError(e.message));
