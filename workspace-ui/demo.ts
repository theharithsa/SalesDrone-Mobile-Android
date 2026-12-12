// Offline reports read the same fictional records the native lead and task editors use.
export function demoReports(sample: any) {
  return async function (relative: string, method = 'GET') {
    if (method !== 'GET') throw Error('This action needs a live workspace.');
    const { pathname, searchParams: q } = new URL(relative, location.origin);
    const limit = Math.min(100, Math.max(1, Number(q.get('limit')) || 25));
    const offset = Math.max(0, Number(q.get('cursor')) || 0);
    const page = (rows: any[]) => ({
      items: rows.slice(offset, offset + limit),
      nextCursor: offset + limit < rows.length ? String(offset + limit) : null,
    });
    const leads = sample.leads.filter((l: any) => !l.archived);
    if (pathname === '/leads') {
      const filters = JSON.parse(q.get('filters') || '[]');
      return page(
        leads.filter(
          (l: any) =>
            (!q.has('stage') || l.stage === q.get('stage')) &&
            (!q.has('assignedToUid') || l.assignedToUid === q.get('assignedToUid')) &&
            filters.every((f: any) => {
              const value = l[f.field] ?? l.customFields?.[f.field] ?? '';
              return f.op === 'empty' ? !String(value) : String(value) === f.value;
            }),
        ),
      );
    }
    if (!pathname.startsWith('/team')) throw Error('This tool requires a live workspace.');
    const until = q.has('to') ? Date.parse(q.get('to')!) : Date.now();
    const since = q.has('from')
      ? Date.parse(q.get('from')!)
      : until - (Number(q.get('days')) || 30) * 86400000;
    const during = (s: string) => Date.parse(s) >= since && Date.parse(s) <= until;
    const activities = sample.activities
      .filter((a: any) => during(a.createdAt) && leads.some((l: any) => l.id === a.leadId))
      .sort((a: any, b: any) => b.createdAt.localeCompare(a.createdAt));
    if (pathname !== '/team') {
      const uid = decodeURIComponent(pathname.split('/')[3]);
      return page(
        activities
          .filter((a: any) => a.actorUid === uid)
          .map((a: any) => ({
            ...a,
            lead: leads.find((l: any) => l.id === a.leadId),
          })),
      );
    }
    const memberLeads = leads.filter((l: any) => l.assignedToUid === 'demo-rep');
    const pending = sample.tasks.filter((t: any) => t.state === 'Pending');
    const count = (rows: any[], predicate: (row: any) => boolean) => rows.filter(predicate).length;
    const comments = (a: any) => a.type === 'note';
    const calls = (a: any) => a.type === 'call';
    const member = {
      id: 'demo-rep',
      name: 'Jordan Diaz',
      role: 'SDR',
      active: true,
      assigned: memberLeads.length,
      comments: count(activities, comments),
      calls: count(activities, calls),
      connected: count(activities, (a: any) => calls(a) && a.outcome === 'Connected'),
      leadsWorked: new Set(activities.map((a: any) => a.leadId)).size,
      stageChanges: 0,
      pending: pending.length,
      overdue: count(pending, (t: any) => Date.parse(t.dueAt) < Date.now()),
      completed: count(sample.tasks, (t: any) => t.state === 'Completed' && during(t.completedAt)),
      lastActivityAt: activities[0]?.createdAt,
      stages: [...new Set<string>(memberLeads.map((l: any) => l.stage))].map((label) => ({
        label,
        value: count(memberLeads, (l: any) => l.stage === label),
      })),
    };
    const trend = [];
    for (let day = new Date(since).setUTCHours(0, 0, 0, 0); day <= until; day += 86400000) {
      const date = new Date(day).toISOString().slice(0, 10);
      const sameDay = activities.filter((a: any) => a.createdAt.slice(0, 10) === date);
      trend.push({ date, comments: count(sameDay, comments), calls: count(sameDay, calls) });
    }
    return {
      generatedAt: new Date().toISOString(),
      since: new Date(since).toISOString(),
      days: trend.length,
      timezone: 'UTC',
      members: [member],
      unassigned: count(leads, (l: any) => !l.assignedToUid),
      unlistedAssigned: 0,
      trend,
    };
  };
}
