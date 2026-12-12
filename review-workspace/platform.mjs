import { Buffer } from 'buffer/';
import { URL, URLSearchParams } from 'whatwg-url';
const from = Buffer.from.bind(Buffer);
const encode = Buffer.prototype.toString;
Buffer.from = (value,encoding,...rest) => from(value,encoding === 'base64url' ? 'base64' : encoding,...rest);
Buffer.prototype.toString = function(encoding,...args) {
  if (encoding === 'base64url') return encode.call(this,'base64',...args).replace(/\+/g,'-').replace(/\//g,'_').replace(/=+$/,'');
  return encode.call(this,encoding,...args);
};
Object.assign(globalThis,{Buffer,URL,URLSearchParams});
globalThis.structuredClone ??= value => value === undefined ? undefined : JSON.parse(JSON.stringify(value));
globalThis.performance ??= {now:()=>Date.now()};
const host = (name,...args) => JSON.parse(globalThis.androidReviewPlatform(JSON.stringify([name,...args])));
const OriginalDecoder=globalThis.TextDecoder;
globalThis.TextDecoder=class extends OriginalDecoder {
  constructor(encoding='utf-8',options={}) {super(encoding,{...options,fatal:false});this.strictUtf8=!!options.fatal;}
  decode(bytes,options) {
    if(this.strictUtf8)return host('utf8',Buffer.from(bytes).toString('base64'));
    return super.decode(bytes,options);
  }
};
if (!globalThis.Intl) globalThis.Intl={};
if (!globalThis.Intl.DateTimeFormat) globalThis.Intl.DateTimeFormat = class {
  constructor(locale,options={}) { this.locale=locale; this.options=options; host('timezone', options.timeZone || 'UTC'); }
  formatToParts(date) { return host('dateParts',this.locale,this.options,new Date(date).getTime()); }
  format(date) { return host('formatDate',this.locale,this.options,new Date(date).getTime()); }
};
export {Buffer,host};
