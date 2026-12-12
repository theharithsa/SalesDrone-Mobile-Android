import 'fast-text-encoding';
import {Buffer,host} from './platform.mjs';
import {createApp} from 'crm/app';
import {memoryStore} from 'crm/store';
import {path as recordPath} from 'crm/policy';
import {AppError} from 'crm/contracts';
import {reserveEmailBudget,dispatchEmails} from 'crm/email-delivery';
import {betaReceipt,dispatchBetaEmail} from 'crm/email-beta';
import {researchWork} from 'crm/lead-research-worker';
import {analyzeNotes} from 'crm/automatic-reminders';
import {dispatchReminders} from 'crm/reminders';
import {advanceLeadReset} from 'crm/lead-data-reset';
import {dispatch} from './router.mjs';
import * as offline from './providers.mjs';
import {randomUUID,randomBytes} from './crypto.mjs';

const owner={uid:'review-owner',name:'Alex Morgan · Review workspace',email:'alex@example.test',
  email_verified:true,firebase:{sign_in_provider:'google.com'}};
let db,app,state,capability,files,mail,outgoing,notifications;
const at=()=>new Date().toISOString();
const check = result => {if(result.code>=400)throw Error(result.value?.error?.code||'Review setup failed');return result.value;};
async function api(method,path,body) {return check(await dispatch(app,{method,path,body,key:randomUUID()},capability));}
function prepare(snapshot) {
  state=snapshot || {format:1,secret:randomBytes(32).toString('base64'),docs:{},files:{},received:{}};
  if(state.format!==1)throw Error('Unsupported review workspace format');
  db=memoryStore(state.docs); capability=randomUUID(); notifications=[];outgoing=[];
  files={list:async(prefix,limit)=>Object.keys(state.files).filter(k=>k.startsWith(prefix)).slice(0,limit),
    save:async(p,bytes,mime,hash)=>{const prior=state.files[p];if(prior&&prior.hash!==hash)throw new AppError(409,'FILE_CONFLICT','This attachment has changed.');
      state.files[p]={hash,mime,bytes:Buffer.from(bytes).toString('base64')};},
    read:async p=>{if(!state.files[p])throw new AppError(404,'FILE_MISSING','Attachment unavailable.');return Buffer.from(state.files[p].bytes,'base64');},
    delete:async p=>{delete state.files[p];}};
  const base={environment:'pre-production',ready:()=>true,origin:'https://review.example.test',testInbox:'inbox@example.test',
    verifiedEmail:async m=>m.email,enrollDefaults:true,permits:()=>true,allowlist:[owner.email],workspaceAudience:true};
  const mailbox={...base,address:'workspace@example.test',replyAddress:id=>'reply+'+id+'@example.test',
    accepts:address=>/@example\.test$/i.test(address),threadFromAddress:address=>/^reply\+([0-9a-f-]+)@example\.test$/i.exec(address)?.[1]||null,
    receive:async id=>state.received[id],
    send:async message=>{const id=randomUUID();outgoing.push({id,message});return {state:'Accepted',providerId:id};}};
  mail={base:{...base,send:async()=>({state:'Accepted',providerId:randomUUID()})},mailbox};
  app=createApp({store:db,cursorSecret:state.secret,bootstrapAdminEmails:[owner.email],verifyToken:async key=>{
    if(key!==capability)throw Error('Invalid local session');return owner;},files,emailRuntime:mail.base,betaEmail:mailbox,
    sendTest:async()=>{notifications.push('Your review device is ready for reminders.');},
    extractScore:offline.extractScore,summarizeDashboard:offline.brief});
}
export async function open(snapshot) {
  prepare(snapshot?JSON.parse(snapshot):null);
  if(!snapshot){
    await api('GET','/me');
    await db.run(async tx=>{const member=await tx.get(recordPath('members',owner.uid));
      const colleague={...member,uid:'review-colleague',id:'review-colleague',email:'jules@example.test',name:'Jules Rivera',role:'Member',
        capabilities:['leads:read','leads:create','leads:edit','activities:write','tasks:write']};
      tx.set(recordPath('members',colleague.uid),colleague);});
    await api('PATCH','/email/beta/settings',{enabled:true,memberIds:[owner.uid],expectedVersion:1});
    const date=at().slice(0,10);
    const names=[['Anika Rao','Northstar Studio','anika','175'],['Morgan Ellis','Riverstone Supply','morgan','176'],['Sam Chen','Juniper Works','sam','177']];
    for(const [name,company,address,number] of names) {
      const lead=await api('POST','/leads',{name,company,email:address+'@example.test',phone:'+12025550'+number,source:'Referral',enquiryDate:date});
      await api('POST','/leads/'+lead.id+'/activities',{type:'note',notes:address==='anika'?'Northstar Studio is a commercial builder. Requested a proposal.':'Requested a proposal for '+company+'.',expectedVersion:lead.version});
      await api('POST','/tasks',{leadId:lead.id,title:'Follow up with '+name,dueAt:new Date(Date.now()+3600000).toISOString(),timezone:'Asia/Kolkata'});
      if(address==='anika')await api('POST','/email/threads',{leadId:lead.id,subject:'Proposal discussion',body:'Here are the next steps for your sample proposal.'});
    }
    await work();persist();
  }
  return true;
}
function persist(){state.docs=db.dump();host('persist',JSON.stringify(state));}
async function work(){
  const now=at();
  await advanceLeadReset({store:db,files,batches:8});
  await analyzeNotes({store:db,extract:offline.noteReminder});
  await dispatchReminders({store:db,send:async()=>{notifications.push('A review workspace reminder is due.');}});
  await researchWork({store:db,provider:offline,budgetMs:22500});
  await dispatchEmails({store:db,config:mail.base,betaEmail:mail.mailbox,at:now});
  // Receipt handling uses the same thread references and delivery transitions as the live provider.
  for(const {id,message} of outgoing.splice(0)){
    const tags=Object.fromEntries((message.tags||[]).map(t=>[t.name,t.value]));
    await betaReceipt(db,mail.mailbox,{type:'email.delivered',data:{email_id:id,tags}},now,reserveEmailBudget);
    const replyTo=message.replyTo||message.reply_to;
    if(!replyTo)continue;
    const rx=randomUUID(),to=Array.isArray(replyTo)?replyTo:[replyTo];
    state.received[rx]={from:Array.isArray(message.to)?message.to[0]:message.to,to,subject:'Re: '+message.subject,
      text:'This is a local review mailbox reply. The sales conversation is ready for your next follow-up.',headers:{},
      authentication:{dmarc:'pass'},message_id:'<'+rx+'@example.test>'};
    await betaReceipt(db,mail.mailbox,{type:'email.received',data:{email_id:rx,to}},now,reserveEmailBudget);
  }
  await dispatchBetaEmail({store:db,config:mail.mailbox,at:now,reserve:reserveEmailBudget});
}
export async function exchange(input) {
  const req=JSON.parse(input);
  if(req.type.startsWith('application/octet-stream') && req.body!=null)req.body=Buffer.from(req.body,'base64');
  // Stored read receipts, queues and GET-side maintenance are durable too.
  const before=JSON.stringify(db.dump());
  await work();
  const response=await dispatch(app,req,capability);
  if(req.method!=='GET')await work();
  if(req.method!=='GET'||JSON.stringify(db.dump())!==before)persist();
  const reply={status:response.code,body:response.value,bytes:response.bytes?.toString('base64'),notices:notifications.splice(0)};
  return JSON.stringify(reply);
}
