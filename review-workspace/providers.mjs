// Offline equivalents for the providers that send notifications or use a hosted model.
// The CRM still scopes every query, verifies cited evidence and calculates its own scores.
function mentions(text, phrase) {
  const padded = value => ' ' + String(value).toLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ').trim() + ' ';
  return Boolean(phrase) && padded(text).includes(padded(phrase));
}

export function plan({question, fields = []}) {
  const q=question.toLowerCase();
  const base={tool:'find_leads',filters:[],groupBy:'',outcome:'none',
    period:{unit:'none',offset:0,startDate:'',endDate:''},dateField:''};
  if (/\b(converted|won|failed|lost)\b/.test(q)) return {...base,tool:'aggregate_leads',outcome:/failed|lost/.test(q)?'failed':'converted'};
  if (/\b(follow.?ups?|overdue)\b/.test(q)) return {...base,tool:'find_own_followups',overdueOnly:/overdue/.test(q)};
  if (/hygiene/.test(q)) return {...base,tool:'read_hygiene_findings'};
  const words={tasks:/\btasks?\b/,calls:/\bcalls?\b/,notes:/\b(notes?|comments?)\b/,files:/\b(files?|attachments?)\b/,scores:/\bscores?\b/,imports:/\bimports?\b/,transitions:/\btransitions?\b/,reports:/\breports?\b/};
  for (const [dataset,re] of Object.entries(words)) if(re.test(q))return {...base,tool:'query_business_records',dataset};
  if (/\b(evidence|why|patterns?)\b/.test(q))return {...base,tool:'retrieve_evidence'};
  const group = fields.find(field => mentions(q, 'by ' + field.label) || mentions(q, 'by ' + field.id));
  const qualifier = /\b(?:where|whose|from|with|at|named|by|for)\b/i.test(q);
  if (/\b(by|group|breakdown)\b/.test(q) && !group) return {...base, tool:'clarify', clarification:'field'};

  const filters = [];
  for (const field of fields) {
    const options = (field.options || []).filter(option => mentions(q, option));
    if (options.length > 1) return {...base, tool:'clarify', clarification:'field'};
    if (options.length) filters.push({field:field.id, operator:'equals', value:options[0]});
  }
  // Accept a named text field and a literal phrase; the CRM validates both before reading records.
  const literal = question.match(/\b(company|name|email|phone)\s*(contains|equals|is|=|:)\s*["“']?(.+?)["”']?[?.!]?\s*$/i);
  if (literal && fields.some(field => field.id === literal[1].toLowerCase())) {
    filters.push({field:literal[1].toLowerCase(), operator:literal[2].toLowerCase()==='contains'?'contains':'equals', value:literal[3].trim()});
  }
  if ((qualifier && !filters.length && !group) || filters.length > 8 || /\b(?:except|without|not)\b/.test(q))
    return {...base, tool:'clarify', clarification:'field'};
  if (/\b(count|many|total|breakdown|group|by)\b/.test(q))
    return {...base, tool:'aggregate_leads', filters, groupBy:group?.id || ''};
  if (/\bleads?\b/.test(q)) return {...base,filters};
  return {...base,tool:'clarify',clarification:'unsupported'};
}
export function themes({evidence=[]}) {
  return {themes:evidence.filter(e=>e.text?.trim().length>=5).slice(0,3).map(e=>({
    label:e.text.slice(0,75),evidence:[{sourceId:e.id,quote:e.text.trim().slice(0,200)}]}))};
}
export function embed(text) {
  if (Array.isArray(text)) return text.map(value => embed(value));
  const vector=Array(768).fill(0);
  for(const word of String(text).toLowerCase().match(/[\p{L}\p{N}]+/gu)||[]) {
    let hash=0;for(const char of word)hash=(31*hash+char.codePointAt(0))|0;
    vector[(hash>>>0)%vector.length]++;
  }
  if(!vector.some(Boolean))vector[0]=1;
  return vector;
}
export function extractScore({factors,sources}) {
  return {signals:factors.flatMap(f=>{
    const phrases = f.description.split(/[.;]/).map(v=>v.trim()).filter(v=>v.length>=5);
    if(f.id==='account_type')phrases.push('general contractor','commercial builder');
    const label=phrases.find(phrase=>sources.some(s=>s.text?.toLowerCase().includes(phrase.toLowerCase())));
    if(!label)return [];
    const source=sources.find(s=>s.text?.toLowerCase().includes(label.toLowerCase()));
    if(!source)return [];
    const offset=source.text.toLowerCase().indexOf(label.toLowerCase());
    return [{factorId:f.id,state:'present',evidence:[{sourceId:source.id,quote:source.text.slice(offset,offset+label.length)}]}];
  })};
}
export function brief({facts,tasks=[]}) {
  const rows=Object.entries(facts).filter(([,v])=>typeof v==='number').slice(0,3);
  return {headline:'Review workspace summary',summary:rows.map(([k,v])=>k.replace(/([a-z])([A-Z])/g,'$1 $2')+' '+v).join(' · '),
    insights:tasks.slice(0,3).map(t=>({title:'Upcoming follow-up',detail:t.title||'Open the linked task to see the next action.',type:'priority',
      taskIds:[t.id],leadIds:t.leadId?[t.leadId]:[],facts:[]}))};
}
export function noteReminder({notes}) {
  const text=String(notes),match=text.match(/\b(tomorrow|today|in (\d{1,3}) days?|next week|Sunday|Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|\d{4}-\d{2}-\d{2})\b/i);
  const action=/\bcall\b/i.test(text)?'call':/\bemail\b/i.test(text)?'email':'follow_up';
  const when=match?.[1].toLowerCase(),date=/^\d{4}-/.test(when||'')?when:null;
  const weekday=['sunday','monday','tuesday','wednesday','thursday','friday','saturday'].indexOf(when);
  const timing=!match?'none':date?'date':weekday>=0?'weekday':when==='next week'?'next_week':'days';
  return {intent:!match?'none':'schedule',action,evidence:match?text.slice(0,1000):'',conditional:false,multiple:false,timing,
    minutes:null,days:timing==='days'?(when==='today'?0:when==='tomorrow'?1:Math.min(365,Number(match[2]))):null,date,weekday:weekday>=0?weekday:null,time:null};
}
