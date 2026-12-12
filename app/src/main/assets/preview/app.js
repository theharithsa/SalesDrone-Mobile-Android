'use strict';

const leads = [
  {id:'anika', name:'Anika Rao', company:'Northline Studio', who:'Design director', stage:'Qualified', tone:'mint', initials:'AR', history:'Requested a call to discuss the studio rollout.'},
  {id:'ravi', name:'Ravi Shah', company:'Fieldwork Co.', who:'Operations lead', stage:'Working', tone:'amber', initials:'RS', history:'Asked for a walkthrough with the operations team.'},
  {id:'maya', name:'Maya Chen', company:'Atlas Workshop', who:'Managing partner', stage:'New', tone:'violet', initials:'MC', history:'Enquired about team pricing through the website.'},
  {id:'theo', name:'Theo Park', company:'Arc & Loom', who:'Founder', stage:'Working', tone:'blue', initials:'TP', history:'Requested an introduction to the product team.'}
];
const samples = [
  {id:'call-01', type:'call', title:'Outgoing call', meta:'09:12 · 4 min 12 sec', lead:'anika', summary:'Anika Rao · Northline Studio', note:'Spoke for 4 min 12 sec.'},
  {id:'sms-01', type:'note', title:'Shared message', meta:'09:24 · Selected text', lead:'', summary:'“Tuesday at 2 works for our team. Could you send the agenda?”', note:'Tuesday at 2 works for our team. Could you send the agenda?'}
];
const tasks = [
  {id:'callback', time:'10:30', label:'Call Anika Rao', sub:'Northline Studio · Lead task', lead:'anika'},
  {id:'agenda', time:'13:00', label:'Send meeting agenda', sub:'Fieldwork Co. · Lead task', lead:'ravi'},
  {id:'pipeline', time:'15:00', label:'Review weekly notes', sub:'Private reminder', lead:''}
];
const outcomes = ['Connected','No answer','Busy','Voicemail','Wrong number','Failed'];
const key = 'salesdrone.android.design.v1';
function readState() {
  try { return JSON.parse(localStorage.getItem(key)) || {}; } catch { return {}; }
}
const saved = readState();
const store = {
  events:Array.isArray(saved.events) ? saved.events : [],
  dismissed:Array.isArray(saved.dismissed) ? saved.dismissed : [],
  completed:Array.isArray(saved.completed) ? saved.completed : [],
  dark: saved.dark === true,
  callAccess: ['allowed','declined'].includes(saved.callAccess) ? saved.callAccess : 'off'
};
const destinations = ['today', 'leads', 'review', 'tasks'];
const tabRoots = Object.fromEntries(destinations.map(name => [name, {name}]));
let historyStack = [tabRoots.today];
let leadQuery = '';
let stageFilter = 'All';
let taskFilter = 'Open';
let toastTimer;
const bar = document.querySelector('#bar');
const screen = document.querySelector('#screen');
const nav = document.querySelector('#nav');
const escapeHtml = text => String(text ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const current = () => historyStack[historyStack.length-1];
const leadById = id => leads.find(lead => lead.id === id);
const sampleById = id => samples.find(item => item.id === id);
const pending = () => samples.filter(item =>
  (item.type !== 'call' || store.callAccess === 'allowed') &&
  !store.dismissed.includes(item.id) && !store.events.some(event => event.source === item.id));
function persist() {
  try { localStorage.setItem(key, JSON.stringify(store)); } catch { return false; }
  return true;
}
function toast(message) {
  const node = document.querySelector('#toast');
  clearTimeout(toastTimer);
  node.textContent = message;
  node.classList.add('visible');
  toastTimer = setTimeout(() => node.classList.remove('visible'), 2300);
}
function theme() {
  document.documentElement.classList.toggle('dark', store.dark);
  window.AndroidPreview?.setDarkMode?.(store.dark);
}
function openPage(name, args={}) {
  current().scroll = screen.scrollTop;
  historyStack.push({name,...args});
  render();
}
function openTab(name) {
  if (current().name === name) {
    current().scroll = 0;
    screen.scrollTop = 0;
    return;
  }
  current().scroll = screen.scrollTop;
  historyStack = name === 'today' ? [tabRoots.today] : [tabRoots.today, tabRoots[name]];
  render();
}
function back() {
  if (historyStack.length < 2) return false;
  current().scroll = screen.scrollTop;
  historyStack.pop();
  render();
  return true;
}
window.previewBack = back;
function title(overline, heading, copy='') {
  return `<div class="title"><div class="kicker">${overline}</div><h1>${heading}</h1>${copy ? `<p class="intro">${copy}</p>` : ''}</div>`;
}
const avatar = lead => `<span class="avatar ${lead.tone}" aria-hidden="true">${lead.initials}</span>`;
const chevron = `<span class="chevron">${icon('right',16)}</span>`;
const tag = lead => `<span class="pill ${lead.tone}">${lead.stage}</span>`;
const section = (name, action='') => `<div class="section-head"><h2>${name}</h2>${action}</div>`;
const counter = (n, singular, plural) => `${n} ${n===1 ? singular : plural}`;
function leadRow(lead) {
  return `<button class="list-row" data-open-lead="${lead.id}">${avatar(lead)}<span class="fill"><strong>${lead.name}</strong><small>${lead.company}</small></span>${tag(lead)}${chevron}</button>`;
}
function emptyState(symbol, label, text) {
  return `<div class="empty">${icon(symbol,26)}<h3>${label}</h3><p>${text}</p></div>`;
}
function agendaRow(task) {
  const action = task.lead ? `data-open-lead="${task.lead}"` : 'data-tab="tasks"';
  return `<button class="list-row" ${action}><span class="time">${task.time}</span><span class="fill"><strong>${task.label}</strong><small>${task.sub}</small></span>${chevron}</button>`;
}
function todayPage() {
  const open = tasks.filter(task => !store.completed.includes(task.id));
  const next = open.find(task => task.id === 'callback');
  const n = pending().length;
  return `${title('Saturday, 12 December','Today')}
    ${next ? `<button class="hero" data-open-lead="anika" aria-label="Next callback at 10:30 AM, Anika Rao"><div class="hero-top"><img class="phone-art" alt="" src="callback.svg"><div class="micro">${icon('phone',13)} Next callback</div><div class="hero-time">10:30 <small>AM</small></div></div><div class="hero-bottom"><span><strong>Anika Rao</strong><small>Northline Studio</small></span><span class="circle-action">${icon('northeast',18)}</span></div></button>` : emptyState('check','Callbacks complete','Your other open tasks appear below.')}
    <button class="banner" data-tab="review"><span class="banner-symbol">${icon('review')}</span><span class="fill"><strong>Review activity</strong><small>${n ? `${counter(n,'item','items')} ready to match and log` : 'No items waiting for review'}</small></span>${icon('arrow',20)}</button>
    ${section('Agenda','<button class="text-btn" data-tab="tasks">View tasks</button>')}<div class="list">${open.map(agendaRow).join('') || emptyState('tasks','Agenda complete','All three sample tasks are complete.')}</div>
    ${section('Recent leads','<button class="text-btn" data-tab="leads">View leads</button>')}<div class="list">${leads.slice(0,2).map(leadRow).join('')}</div>`;
}
function visibleLeads() {
  const search = leadQuery.trim().toLowerCase();
  return leads.filter(lead => (stageFilter === 'All' || lead.stage === stageFilter) && `${lead.name} ${lead.company}`.toLowerCase().includes(search));
}
function leadResults() {
  const found = visibleLeads();
  return found.length ? `<div class="list">${found.map(leadRow).join('')}</div>` : emptyState('search','No matching leads','Try another name, company, or sales stage.');
}
function filterButton(kind, name, active) {
  return `<button data-${kind}="${name}" class="filter" aria-pressed="${active === name}">${name}</button>`;
}
function leadsPage() {
  return `${title('Workspace directory','Leads')}
    <label class="search">${icon('search',20)}<input type="search" aria-label="Search leads" id="lead-search" placeholder="Search name or company" value="${escapeHtml(leadQuery)}"></label>
    <div class="filters">${['All','Qualified','Working','New'].map(name => filterButton('stage',name,stageFilter)).join('')}</div>
    <div id="lead-results">${leadResults()}</div>`;
}
function reviewPage() {
  const items = pending();
  const access = store.callAccess === 'off' ? `<button class="panel access-card" data-access="review"><span class="panel-line"><span class="symbol mint">${icon('phone')}</span><span class="fill"><strong>Preview call access</strong><small>Try a sample enterprise call log</small></span>${chevron}</span></button>` : '';
  const manual = store.callAccess === 'declined' ? `<button class="panel access-card" data-manual="call"><span class="panel-line"><span class="symbol mint">${icon('phone')}</span><span class="fill"><strong>Log a call manually</strong><small>Call access is off</small></span>${chevron}</span></button>` : '';
  return `${title('Activity inbox','Review activity', 'Check each item before adding it to a lead’s timeline.')}
    ${access}${manual}
    ${items.length ? `<div class="kicker">${counter(items.length,'item','items')} to review</div><div class="panels">${items.map(item => {
      const call = item.type === 'call';
      return `<button class="panel" data-review="${item.id}"><div class="panel-line"><span class="symbol ${call ? 'mint':'amber'}">${icon(call ? 'phone':'message')}</span><span class="fill"><strong>${item.title}</strong><small>${item.meta}</small></span></div><p>${item.summary}</p><div class="panel-foot"><span class="matched">${icon(call?'link':'person',15)} ${call?'Suggested lead':'Choose a lead'}</span>${icon('arrow',16)}</div></button>`;
    }).join('')}</div>` : emptyState('check','All caught up','Reviewed items are on their lead timelines.')}
    <p class="note">${icon('lock',16)} <span>Sample activity. Only a comment or call you save appears on a lead’s timeline.</span></p>`;
}
function accessPage() {
  return `${title('Enterprise preview','Call access','Use a fictional work call to try matching and logging it.')}
    <div class="panel"><div class="panel-line"><span class="symbol mint">${icon('phone')}</span><div class="fill"><strong>Work-call details</strong><small>Number, direction, time and duration</small></div></div><p>You choose a lead and confirm the outcome before saving. You can turn off access in Workspace.</p></div>
    <p class="note">${icon('lock',18)} <span>This demo reads no device data. A live enterprise edition would need Google Play approval and Android permission to read call history.</span></p>
    <div class="actions"><button class="primary" data-call-choice="allowed">Allow sample call</button><button class="secondary" data-call-choice="declined">Use manual entry</button></div>`;
}
function detailPage(route) {
  const lead = leadById(route.id);
  const events = store.events.filter(event => event.lead === lead.id);
  const eventRow = (symbol, heading, body, foot) => `<div class="event"><span class="event-icon">${icon(symbol,15)}</span><div><h3>${escapeHtml(heading)}</h3><p>${escapeHtml(body)}</p><small>${escapeHtml(foot)}</small></div></div>`;
  return `<div class="detail-top">${avatar(lead)}<h1>${lead.name}</h1><p class="intro">${lead.who} · ${lead.company}</p>${tag(lead)}</div>
    <div class="details"><div><small>Owner</small><strong>Jordan Diaz</strong></div><div><small>Lead source</small><strong>${lead.id==='maya'?'Website':'Referral'}</strong></div></div>
    <div class="actions"><button class="primary" data-manual="call">${icon('phone',17)} Log call</button><button class="secondary" data-manual="note">${icon('plus',17)} Add comment</button></div>
    ${section('Activity timeline')}<div class="timeline">
    ${events.map(event => eventRow(event.type==='call'?'phone':'message',event.type==='call'?`Call · ${event.outcome}`:'Comment added',event.note || 'Call outcome recorded.',event.source ? 'Jordan Diaz · Reviewed activity' : 'Jordan Diaz · Manual entry')).join('')}
    ${eventRow('edit','Comment added',lead.history,'Jordan Diaz · Fri, 11 Dec')}</div>`;
}
function createDraft(type, lead='', source='') {
  return {type, lead, source, outcome:'', note: source ? sampleById(source).note : ''};
}
function canSave(draft) {
  return Boolean(leadById(draft.lead)) && (draft.type==='call' ? outcomes.includes(draft.outcome) : Boolean(draft.note.trim()));
}
function formPage(route) {
  const d = route.draft;
  const call = d.type === 'call';
  const item = sampleById(d.source);
  const leadOptions = leads.map(lead => `<option value="${lead.id}" ${d.lead===lead.id?'selected':''}>${lead.name} · ${lead.company}</option>`).join('');
  return `${title(item ? 'Review activity' : 'Lead activity',item ? (call?'Review call':'Review message') : (call?'Log a call':'Add comment'))}
    ${item ? `<div class="panel"><div class="panel-line"><span class="symbol ${call?'mint':'amber'}">${icon(call?'phone':'message')}</span><div class="fill"><strong>${item.title}</strong><small>${item.meta}</small></div></div><p>${item.summary}</p></div>`:''}
    <form id="edit-form" class="form-area"><label class="field"><b>${item && call ? 'Suggested lead' : 'Lead'}</b><select id="lead-choice" required><option value="" disabled ${d.lead?'':'selected'}>Choose a lead</option>${leadOptions}</select></label>
    ${call ? `<label class="field"><b>Call outcome</b><select id="outcome" required><option value="" disabled ${d.outcome?'':'selected'}>Choose outcome</option>${outcomes.map(o => `<option ${d.outcome===o?'selected':''}>${o}</option>`).join('')}</select></label>` : ''}
    <label class="field"><b>${call?'Call notes (optional)':'Comment'}</b><textarea id="note" maxlength="4000" rows="2" placeholder="${call?'Add context from the call':'Write a comment for this lead'}">${escapeHtml(d.note)}</textarea></label>
    <div class="actions"><button class="primary" type="submit" ${canSave(d)?'':'disabled'}>${icon('check',18)} ${call?'Save call':'Save comment'}</button>${item ? '<button class="secondary" type="button" data-dismiss>Skip item</button>':''}</div></form>`;
}
function tasksPage() {
  const open = tasks.filter(task => !store.completed.includes(task.id));
  const filtered = tasks.filter(task => taskFilter==='Open' ? !store.completed.includes(task.id) : store.completed.includes(task.id));
  const rows = filtered.map(task => {
    const done = store.completed.includes(task.id);
    return `<button class="task-row ${done?'done':''}" data-toggle-task="${task.id}" aria-pressed="${done}"><span class="box">${done?icon('check',16):''}</span><span class="fill"><strong class="row-title">${task.label}</strong><small>${task.sub}</small></span><span class="time">${task.time}</span></button>`;
  }).join('');
  return `${title('Saturday, 12 December','Tasks',counter(open.length,'open task','open tasks')+' today.')}
    <div class="filters">${['Open','Completed'].map(name => filterButton('task-filter',name,taskFilter)).join('')}</div>
    ${rows ? `<div class="list">${rows}</div>` : emptyState('tasks',taskFilter==='Open'?'All tasks complete':'No completed tasks',taskFilter==='Open'?'Completed tasks can be reopened.':'Tap an open task to complete it.')}`;
}
function workspacePage() {
  return `${title('Jordan Diaz · Sales rep','Workspace')}
    <div class="panel"><div class="panel-line"><span class="symbol">${icon('leads')}</span><div class="fill"><strong>Demo workspace</strong><small>Local design preview</small></div></div><p>Leads, calls and messages are fictional. Changes stay on this device.</p></div>
    ${section('Appearance')}
    <button class="setting" role="switch" aria-checked="${store.dark}" data-theme>${icon('moon')}<span class="fill"><strong>Dark appearance</strong></span><span class="switch"></span></button>
    ${section('Activity sources')}
    <button class="setting" role="switch" aria-checked="${store.callAccess==='allowed'}" data-access="workspace">${icon('phone')}<span class="fill"><strong>Sample call access</strong><small>${store.callAccess==='allowed'?'On · Review a fictional work call':'Off · Manual entry available'}</small></span><span class="switch"></span></button>
    <div class="setting">${icon('message')}<div class="fill"><strong>Messages</strong><small>Reps choose which text to share or paste into a comment.</small></div></div>`;
}
const names = {today:'Today', leads:'Leads', tasks:'Tasks', review:'Review', detail:'Lead', form:'Activity', access:'Call access', workspace:'Workspace'};
nav.innerHTML = destinations.map(name =>
  `<button class="navbtn" data-tab="${name}">${icon(name, 23)}<span class="dock-label">${names[name]}</span></button>`
).join('');
const tabButtons = Array.from(nav.querySelectorAll('button'));
const tabLabels = Array.from(nav.querySelectorAll('.dock-label'));

// Android WebView can enlarge text without changing CSS breakpoints.
function fitTabLabels() {
  if (nav.hidden) return;
  const style = getComputedStyle(nav);
  const available = nav.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight);
  const fontSize = parseFloat(getComputedStyle(tabLabels[0]).fontSize);
  const longestLabel = Math.max(...tabLabels.map(label => label.getBoundingClientRect().width));
  const targetWidth = Math.max(4 * fontSize, longestLabel + fontSize / 2);
  nav.classList.toggle('two-rows', available < tabLabels.length * targetWidth);
}

const dockResize = new ResizeObserver(fitTabLabels);
dockResize.observe(nav);
tabLabels.forEach(label => dockResize.observe(label));


function updateDock(tab, visible) {
  nav.hidden = !visible;
  for (const button of tabButtons) {
    if (button.dataset.tab === tab) button.setAttribute('aria-current', 'page');
    else button.removeAttribute('aria-current');
  }
}

function render() {
  const route = current();
  const sub = ['detail','form','workspace','access'].includes(route.name);
  const previous = historyStack.at(-2);
  const tab = [...historyStack].reverse().find(r => destinations.includes(r.name)).name;
  bar.innerHTML = `${sub ? `<button data-back class="back" aria-label="Back to ${names[previous.name]}">${icon('back',21)} ${names[previous.name]}</button>` : '<div class="brand"><img src="mark.png" alt="">SalesDrone</div>'}
    ${['workspace','form','access'].includes(route.name) ? '' : '<button class="profile" aria-label="Open workspace" data-workspace><span>JD</span></button>'}`;
  const page = {today:todayPage,leads:leadsPage,review:reviewPage,tasks:tasksPage,detail:detailPage,form:formPage,access:accessPage,workspace:workspacePage}[route.name];
  screen.innerHTML = `<div class="page">${page(route)}</div>`;
  updateDock(tab, !['form','access'].includes(route.name));
  screen.scrollTop = route.scroll || 0;
  if (nav.hidden || !nav.contains(document.activeElement)) screen.focus({preventScroll:true});
}
document.addEventListener('click', event => {
  const button = event.target.closest('button');
  if (!button) return;
  const data = button.dataset;
  if ('back' in data) return void back();
  if (data.tab) return openTab(data.tab);
  if ('workspace' in data && current().name !== 'workspace') return openPage('workspace');
  if (data.openLead) return openPage('detail',{id:data.openLead});
  if (data.access) {
    if (store.callAccess === 'allowed') {
      store.callAccess = 'declined';
      persist();
      render();
      return toast('Sample call access turned off');
    }
    return openPage('access');
  }
  if (data.callChoice) {
    store.callAccess = data.callChoice;
    persist();
    historyStack.pop();
    if (current().name==='review') {
      const sample = pending().find(item => item.type==='call');
      if (sample) return openPage('form',{draft:createDraft('call',sample.lead,sample.id)});
      if (data.callChoice==='declined') return openPage('form',{draft:createDraft('call')});
    }
    render();
    return;
  }
  if (data.review) {
    const item = pending().find(candidate => candidate.id===data.review);
    if (item) openPage('form',{draft:createDraft(item.type,item.lead,item.id)});
  }
  if (data.manual) openPage('form',{draft:createDraft(data.manual,current().id)});
  if (data.stage) {stageFilter=data.stage;render();}
  if (data.taskFilter) {taskFilter=data.taskFilter;render();}
  if (data.toggleTask) {
    const id = data.toggleTask;
    store.completed = store.completed.includes(id) ? store.completed.filter(v => v!==id) : [...store.completed,id];
    const stored = persist();
    render();
    toast(stored ? (store.completed.includes(id)?'Task completed':'Task reopened') : 'Updated for this session');
  }
  if ('dismiss' in data) {
    const source = current().draft.source;
    if (!store.dismissed.includes(source)) store.dismissed.push(source);
    const stored = persist();
    back();
    toast(stored ? 'Item skipped' : 'Skipped for this session');
  }
  if ('theme' in data) {
    store.dark=!store.dark;
    persist();
    theme();
    render();
    document.querySelector('[data-theme]')?.focus({preventScroll:true});
  }
});
function updateField(event) {
  const node = event.target;
  if (node.id==='lead-search' && event.type==='input') {
    leadQuery=node.value;
    document.querySelector('#lead-results').innerHTML=leadResults();
  }
  if (current().name !== 'form') return;
  const d = current().draft;
  if (node.id==='lead-choice') d.lead=node.value;
  if (node.id==='outcome') d.outcome=node.value;
  if (node.id==='note') d.note=node.value;
  document.querySelector('#edit-form [type="submit"]').disabled=!canSave(d);
}
document.addEventListener('input',updateField);
document.addEventListener('change',updateField);
document.addEventListener('submit',event => {
  if (event.target.id!=='edit-form') return;
  event.preventDefault();
  const d=current().draft;
  if (!canSave(d)) return;
  if (d.source && !pending().some(item => item.id===d.source)) {
    openTab('review');
    toast('This item is no longer in review');
    return;
  }
  store.events.unshift({...d,note:d.note.trim()});
  const stored=persist();
  historyStack.pop();
  if (current().name!=='detail' || current().id!==d.lead) historyStack.push({name:'detail',id:d.lead});
  current().scroll=0;
  render();
  toast(stored ? (d.type==='call'?'Call saved to timeline':'Comment saved to timeline') : 'Saved for this session');
});
document.addEventListener('keydown',event => {
  if (event.key==='Escape') { if (back()) event.preventDefault(); }
});
theme();
render();
