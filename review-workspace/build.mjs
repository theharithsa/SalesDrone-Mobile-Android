import {build} from 'esbuild';
import {fileURLToPath} from 'node:url';
import {execFileSync} from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import {createRequire} from 'node:module';
const here=path.dirname(fileURLToPath(import.meta.url));
const require=createRequire(import.meta.url);
const parent=process.argv[2];
const revision='ed9ba0aa376b1bd3a1ba6e644399a1f28c6fa34c';
if (!parent || execFileSync('git',['-C',parent,'rev-parse','HEAD'],{encoding:'utf8'}).trim()!==revision)
  throw Error('Pass a SalesDrone checkout at '+revision+' with dependencies from npm ci.');
const upstream=path.join(path.resolve(parent),'functions/src');
const root=path.join(here,'..');
const aliases={express:'router.mjs','express-rate-limit':'router.mjs','node:crypto':'crypto.mjs','node:util':'util.mjs'};
const deps={path:'path-browserify',url:'url/',stream:'stream-browserify',util:'util/',events:'events/',buffer:'buffer/',process:'process/browser.js'};
const target=path.join(root,'mobile/src/main/assets/reviewer');
fs.mkdirSync(target,{recursive:true});
const config={entryPoints:[path.join(here,'workspace.mjs')],bundle:true,format:'iife',globalName:'ReviewCRM',platform:'browser',
  target:'es2020',charset:'ascii',outfile:path.join(target,'workspace.js'),metafile:true,minify:true,legalComments:'none',
  define:{global:'globalThis','process.env.NODE_ENV':'"production"','process.env.K_SERVICE':'undefined','process.env.CURSOR_SECRET':'undefined','process.env.FUNCTIONS_EMULATOR':'undefined'},
  nodePaths:[path.join(here,'node_modules'),path.resolve(parent,'node_modules')],
  plugins:[{name:'android-review',setup(b){
    b.onResolve({filter:/^crm\//},({path:name})=>({path:path.join(upstream,name.slice(4)+'.js')}));
    b.onResolve({filter:/^(express|express-rate-limit|node:crypto|node:util)$/},({path:name})=>({path:path.join(here,aliases[name])}));
    b.onResolve({filter:/^(?:node:)?(path|url|stream|util|events|buffer|process)$/},({path:name})=>({path:require.resolve(deps[name.replace('node:','')])}));
    b.onResolve({filter:/^firebase-admin\/firestore$/},()=>({path:'unused-firestore',namespace:'review'}));
    b.onLoad({filter:/.*/,namespace:'review'},()=>({contents:'export const FieldPath=null, FieldValue=null;'}));
    b.onLoad({filter:/[/\\]functions[/\\]src[/\\]policy\.js$/},args=>{
      const contents=fs.readFileSync(args.path,'utf8').replace(/export const ADMIN_EMAILS = \[[^\]]*\]/,'export const ADMIN_EMAILS = []');
      return {contents,loader:'js',resolveDir:path.dirname(args.path)};
    });
  }}]};
const report=await build(config);
const licenseTexts=new Map([['SalesDrone',fs.readFileSync(path.join(parent,'LICENSE'),'utf8')]]);
for(const name of Object.keys(report.metafile.inputs)){
  if(!name.includes('node_modules/'))continue;
  let dir=path.dirname(path.resolve(name));
  while(dir.includes('node_modules')){
    const pkg=path.join(dir,'package.json');
    if(fs.existsSync(pkg)){
      const meta=JSON.parse(fs.readFileSync(pkg,'utf8'));
      const lic=fs.readdirSync(dir).find(f=>/^licen[cs]e(?:\.md|\.txt)?$/i.test(f));
      if(meta.name&&lic){licenseTexts.set(meta.name+' '+meta.version,fs.readFileSync(path.join(dir,lic),'utf8'));break;}
    }
    dir=path.dirname(dir);
  }
}
fs.writeFileSync(path.join(target,'licenses.txt'),[...licenseTexts].sort(([a],[b])=>a.localeCompare(b)).map(([n,l])=>n+'\n'+l.trim()).join('\n\n')+'\n');
