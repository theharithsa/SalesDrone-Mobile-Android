// In-process adapter for the Express methods used by the pinned CRM API.
// Inputs come from the native client's allowlisted routes. There is no network listener.
function router() {
  const stack = [];
  const api = { disable() {}, use(prefix, fn) {
    if (typeof prefix !== 'string') { fn = prefix; prefix = ''; }
    stack.push({ prefix, fn });
  }};
  for (const verb of ['get','post','patch','put','delete']) {
    api[verb] = (pattern, ...handlers) => {
      const parts = pattern.split('/');
      const matches = path => {
        const segments = path.split('/');
        if (parts.length !== segments.length) return null;
        const params = {};
        for (let i=0; i<parts.length; i++) {
          if (parts[i].startsWith(':')) params[parts[i].slice(1)] = segments[i];
          else if (parts[i] !== segments[i]) return null;
        }
        return params;
      };
      for (const fn of handlers) stack.push({verb:verb.toUpperCase(), pattern, matches, fn});
    };
  }
  api.handle = async (req, res) => {
    let error;
    for (const layer of stack) {
      if (res.headersSent) return;
      if (layer.prefix && !(req.path === layer.prefix || req.path.startsWith(layer.prefix + '/'))) continue;
      if (layer.verb) {
        if (req.method !== layer.verb) continue;
        const params = layer.matches(req.path);
        if (!params) continue;
        req.params = params; req.route = {path:layer.pattern};
      }
      if (layer.fn.handle) {
        const original = req.path;
        req.path = original.slice(layer.prefix.length) || '/';
        try { await layer.fn.handle(req,res); } catch (e) { error = e; }
        req.path = original;
        continue;
      }
      if ((layer.fn.length === 4) !== Boolean(error)) continue;
      const next = e => { error = e; };
      try {
        if (error) await layer.fn(error,req,res,next);
        else await layer.fn(req,res,next);
      } catch(e) { error=e; }
    }
    if (error && !res.headersSent) throw error;
  };
  return api;
}
router.Router = router;
router.json = router.raw = () => (_req,_res,next)=>next();
export default router;
export const rateLimit = () => (_req,_res,next)=>next();
export async function dispatch(app, {method,path,query = {},body, key, type = 'application/json'}, bearer) {
  const req = {method,path:'/api/v1'+path,query,body,headers:{authorization:'Bearer '+bearer,
    'content-type':type,'idempotency-key':key},is:mime => type.split(';')[0] === mime};
  const res = {code:200,headersSent:false,set(){return this;},status(code){this.code=code;return this;},
    json(value){this.value=value;this.headersSent=true;},send(value){this.bytes=value;this.headersSent=true;}};
  await app.handle(req,res);
  if (!res.headersSent) throw Error('CRM route did not complete');
  return res;
}
