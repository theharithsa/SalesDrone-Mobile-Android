import {Buffer,host} from './platform.mjs';
const b64 = input => Buffer.from(input).toString('base64');
function digest(algorithm,key) {
  const chunks = [];
  return {update(data) {chunks.push(Buffer.from(data));return this;},digest(encoding) {
    const out = Buffer.from(host('digest',algorithm,key,b64(Buffer.concat(chunks))),'base64');
    return encoding ? out.toString(encoding) : out;
  }};
}
export const createHash = algorithm => digest(algorithm,null);
export const createHmac = (algorithm,key) => digest(algorithm,b64(key));
export const randomBytes = length => Buffer.from(host('random',length),'base64');
export const randomUUID = () => host('uuid');
export const timingSafeEqual = (left,right) => host('equal',b64(left),b64(right));
function cipher(encrypt,algorithm,key,iv) {
  if(algorithm!=='aes-256-gcm') throw Error('Unsupported cipher');
  let aad='',tag='', chunks=[];
  return {setAAD(buf){aad=b64(buf);},setAuthTag(buf){tag=b64(buf);},getAuthTag(){return Buffer.from(tag,'base64');},
    update(bytes,encoding){chunks.push(Buffer.from(bytes,encoding));return Buffer.alloc(0);},final(){
      const reply=host('aes',encrypt,b64(key),b64(iv),aad,b64(Buffer.concat(chunks)),tag);
      tag=reply.tag;return Buffer.from(reply.data,'base64');
    }};
}
export const createCipheriv=(...args)=>cipher(true,...args);
export const createDecipheriv=(...args)=>cipher(false,...args);
