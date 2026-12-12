import { useCallback, useEffect, useMemo, useState } from 'react';
import MobileLeadFilters, { type LeadFilterValues } from '../src/components/MobileLeadFilters';
import LeadBatchEditor from '../src/features/LeadBatchEditor';
import LeadReportExport from '../src/features/LeadReportExport';
import { matchesColumnFilters } from '../src/lib/lead-fields';
import { openLead } from './bridge';

export default function Worksheet({ config, options, request }: any) {
  const [filter, setFilter] = useState<LeadFilterValues>({
    searchField: 'all',
    stage: '',
    source: '',
    filters: [],
  });
  const [draft, setDraft] = useState(''),
    [search, setSearch] = useState('');
  const [page, setPage] = useState({ items: [] as any[], nextCursor: '' }),
    [cursor, setCursor] = useState('');
  const [previous, setPrevious] = useState<string[]>([]),
    [refresh, setRefresh] = useState(0);
  const [error, setError] = useState(''),
    [busy, setBusy] = useState(true);
  const [scores, setScores] = useState<Record<string, any>>({});
  const [assignees, setAssignees] = useState<any[]>([]),
    [directoryError, setDirectoryError] = useState('');
  const criteria = useMemo(
    () => ({
      filters: filter.filters,
      ...(search ? { search, field: filter.searchField } : {}),
      ...(filter.stage ? { stage: filter.stage } : {}),
      ...(filter.source ? { source: filter.source } : {}),
      ...(filter.assignee ? { assignedToUid: filter.assignee } : {}),
    }),
    [filter, search],
  );
  const demoRows = useMemo(
    () =>
      !options.demo
        ? []
        : options.sample.leads.filter(
            (lead: any) =>
              !lead.archived &&
              (!search ||
                (filter.searchField === 'all'
                  ? [
                      lead.name,
                      lead.company,
                      lead.phone,
                      lead.originalPhone,
                      lead.email,
                      lead.source,
                      lead.location,
                      lead.zone,
                      lead.latestComment,
                      lead.comments,
                      lead.initialDiscussion,
                      ...Object.values(lead.customFields || {}),
                      ...options.sample.activities
                        .filter((a: any) => a.leadId === lead.id && a.type === 'note')
                        .map((a: any) => a.notes),
                    ]
                  : [lead[filter.searchField] ?? lead.customFields?.[filter.searchField]]
                ).some((value) =>
                  String(value ?? '')
                    .toLowerCase()
                    .includes(search.toLowerCase()),
                )) &&
              (!filter.source || lead.source === filter.source) &&
              (!filter.stage || lead.stage === filter.stage) &&
              (!filter.assignee ||
                (filter.assignee === '__unassigned__'
                  ? !lead.assignedToUid
                  : lead.assignedToUid === filter.assignee)) &&
              matchesColumnFilters(lead, filter.filters),
          ),
    [options, filter, search],
  );
  useEffect(() => {
    let current = true;
    setPage({ items: [], nextCursor: '' });
    setError('');
    setBusy(true);
    const query = new URLSearchParams({ limit: '25' });
    for (const [key, value] of Object.entries(criteria)) {
      if (key === 'filters') {
        if (filter.filters.length) query.set(key, JSON.stringify(filter.filters));
      } else query.set(key, String(value));
    }
    if (cursor) query.set('cursor', cursor);
    const offset = Number(cursor) || 0;
    const read = options.demo
      ? Promise.resolve({
          items: demoRows.slice(offset, offset + 25),
          nextCursor: demoRows.length > offset + 25 ? String(offset + 25) : '',
        })
      : request('/leads?' + query);
    void read
      .then((value: any) => {
        if (current) setPage(value);
      })
      .catch((e: Error) => {
        if (current) setError(e.message);
      })
      .finally(() => {
        if (current) setBusy(false);
      });
    return () => {
      current = false;
    };
  }, [criteria, filter, cursor, refresh, demoRows, options, request]);
  useEffect(() => {
    setScores({});
    if (options.demo || !options.intelligence || !page.items.length) return;
    const controller = new AbortController();
    const ids = page.items.map((lead) => encodeURIComponent(lead.id)).join(',');
    void request('/lead-scores?ids=' + ids, 'GET', undefined, undefined, controller.signal)
      .then((data: any) => {
        if (!controller.signal.aborted)
          setScores(Object.fromEntries(data.items.map((s: any) => [s.leadId, s])));
      })
      .catch(() => {}); // The worksheet remains usable when scoring is unavailable.
    return () => controller.abort();
  }, [page.items, options, request]);
  useEffect(() => {
    if (!options.admin) return;
    let active = true;
    (async () => {
      const rows = [];
      let next = '';
      do {
        const page = await request(
          '/lead-assignees?limit=100' + (next ? '&cursor=' + encodeURIComponent(next) : ''),
        );
        if (!active) return;
        rows.push(...page.items);
        next = page.nextCursor;
      } while (next);
      if (active) setAssignees(rows);
    })().catch((e) => {
      if (active) setDirectoryError(e.message);
    });
    return () => {
      active = false;
    };
  }, [options, request]);
  const reset = useCallback(() => {
    setCursor('');
    setPrevious([]);
    setRefresh((n) => n + 1);
  }, []);
  return (
    <section className="mobile-worksheet">
      <h1>Lead worksheet</h1>
      <form
        className="mobile-search"
        onSubmit={(event) => {
          event.preventDefault();
          setSearch(draft.trim());
          reset();
        }}
      >
        <label>
          Search leads
          <input type="search" value={draft} onChange={(e) => setDraft(e.target.value)} />
        </label>
        <button className="button" type="submit">
          Search
        </button>
      </form>
      <div className="mobile-tool-actions">
        <MobileLeadFilters
          config={config}
          sources={config.values.source}
          applied={filter}
          onApply={(value) => {
            setFilter(value);
            reset();
          }}
          assignees={options.admin ? assignees : undefined}
          assigneesError={directoryError}
        />
        {options.canExport && (
          <LeadReportExport
            config={config}
            criteria={criteria}
            request={request}
            demo={options.demo}
            demoLeads={demoRows}
            demoActivities={options.sample?.activities || []}
          />
        )}
      </div>
      {error && (
        <p role="alert">
          {error} <button onClick={reset}>Retry</button>
        </p>
      )}
      {busy ? (
        <p role="status">Loading leads…</p>
      ) : (
        !error && (
          <LeadBatchEditor
            config={config}
            leads={page.items}
            scores={scores}
            showScores={Boolean(options.intelligence)}
            selectedId={null}
            onSelect={(l) => void openLead(l.id)}
            request={request}
            onDone={reset}
            canEdit={!options.demo && options.capabilities.includes('leads:edit')}
            canAssign={!options.demo && options.capabilities.includes('assignments:write')}
          />
        )
      )}
      <nav className="mobile-tool-actions" aria-label="Worksheet pages">
        {previous.length > 0 && (
          <button
            className="button"
            disabled={busy}
            onClick={() => {
              setCursor(previous.at(-1)!);
              setPrevious(previous.slice(0, -1));
            }}
          >
            Previous page
          </button>
        )}
        {page.nextCursor && (
          <button
            className="button"
            disabled={busy}
            onClick={() => {
              setPrevious([...previous, cursor]);
              setCursor(page.nextCursor);
            }}
          >
            Next page
          </button>
        )}
      </nav>
    </section>
  );
}
