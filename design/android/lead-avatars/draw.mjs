// SalesDrone lead icons. All shapes are original. Rebuild with node draw.mjs from this directory.
// No photo input or outside image assets. Convert SVG files into 256 x 256 PNG for delivery.
import { mkdirSync,writeFileSync } from "node:fs";
mkdirSync('svg',{recursive:true});
const nav='203452',ink='263247',aub='934A37',coffee='503832',gold='C58547',sil='7A7F91',teal='1D8079',lake='3976B0',blue='2E5B9E',rust='C35A41',cream='FFFAEE',iris='6960A6',plum='894663',pine='286663',sand='D69A37',sage='5B806C';
const sky='D9EBFC',mint='D9EFE8',lilac='E7E4F6',apricot='FBE4D4',stone='DFE8EC',blush='F6E1E5',lime='E5EDCF',oat='F9EDCE';
const light='F5C79E',warm='E6A570',clay='C77A50',umber='905239',honey='EBAE7B',amber='AE6544',pale='F8D2B6';
const p=(c,d)=>'<path fill="#'+c+'" d="'+d+'"/>';
const dot=(c,x,y,r)=>'<circle cx="'+x+'" cy="'+y+'" r="'+r+'" fill="#'+c+'"/>';
const base='M9 103C10 79 22 72 43 68H57C78 72 90 79 91 103Z';
const curve='M31 39C31 25 38 19 50 19S69 25 69 39V45C69 58 59 66 50 66S31 58 31 45Z';
const coats={
 jacket:(c,a)=>p(c,base)+p(a,'M36 69Q50 66 64 69L50 99Z')+p('FFFFFF','M42 65L50 74L43 80L36 69ZM58 65L50 74L57 80L64 69Z'),
 knit:(c,a)=>p(c,base)+p(a,'M36 69C38 85 62 85 64 69L58 67H42Z'),
 high:(c,a)=>p(c,base)+p(c,'M38 65Q50 69 62 65V75H38Z')+p(a,'M27 94Q50 88 73 94V104H27Z'),
 shirt:(c,a)=>p(c,base)+p(a,'M41 65L50 74L41 81L34 70ZM59 65L50 74L59 81L66 70Z'),
 scarf:(c,a)=>p(c,base)+p(a,'M35 70Q42 83 78 84L86 98L75 103Q40 94 31 71Z'),
 blazer:(c,a)=>p(c,base)+p(a,'M33 71L50 92L67 71Q50 65 33 71Z')+p(cream,'M36 70L50 81L64 70L58 67H42Z'),
 collared:(c,a)=>p(c,base)+p(a,'M42 65L50 73L58 65L64 69L50 91L36 69Z'),
 zip:(c,a)=>p(c,base)+p(c,'M38 64Q50 70 62 64V77H38Z')+p(a,'M48 72H52V103H48Z'),
 tee:(c,a)=>p(c,base)+p(a,'M9 95L91 80V105H9Z'),
 classic:(c,a)=>p(c,base)+p(cream,'M34 70L50 96L66 70L58 67H42Z')+p(a,'M46 74H54L52 80L55 88L50 96L45 88L48 80Z')
};
const hair={
 wave:['M26 41Q24 14 50 13Q75 13 74 40L78 73Q50 85 22 73Z','M26 46V31Q31 12 52 13Q73 14 73 42L69 43Q65 35 58 30Q49 40 31 42V46Z'],
 crop:['','M29 44L27 31Q26 15 43 15H62Q76 15 71 34L70 44L65 39L63 29Q52 34 36 31L34 40Z'],
 bob:['M23 61V37C23 5 77 5 77 37V61Q70 66 61 65H39Q30 66 23 61Z','M25 48V36Q25 13 50 13Q75 13 75 36V48H69L66 36H42L39 30L37 36H32V48Z'],
 sweep:['','M29 45L26 32Q24 19 36 17Q39 11 53 12Q66 14 72 9Q76 19 69 24Q76 29 70 46L66 40L63 28Q57 34 36 34L34 42Z'],
 bun:[(c)=>dot(c,55,15,12)+dot(c,50,36,23),'M28 44Q24 17 50 17Q75 18 72 44L68 43Q66 30 55 27Q46 35 32 36L31 44Z'],
 coils:[(c)=>[[31,34,11],[35,22,10],[46,18,11],[58,19,10],[67,27,10],[69,36,9]].map(a=>dot(c,...a)).join(''),'M27 42Q27 15 49 16Q72 17 73 42H68Q66 35 62 32Q55 37 49 32Q43 38 36 34L32 42Z'],
 lob:['M26 37C28 5 72 5 74 37L78 65Q74 72 61 71H39Q26 72 22 65Z','M26 43V33Q30 11 50 13Q71 11 74 35V43L68 42L64 36Q55 33 50 26Q44 34 34 37L32 45Z'],
 tuft:['','M28 43L25 29L30 30Q26 23 35 21L33 15L43 17Q56 7 68 16Q77 23 70 42L67 43L63 32Q46 28 39 32Q35 35 33 42Z'],
 side:['','M29 47L26 34Q22 14 43 13Q66 10 73 27L71 45L67 42L65 34Q51 34 43 25Q40 32 34 35L33 44Z'],
 cloud:[(c)=>[[27,51],[24,38],[30,26],[41,19],[55,18],[68,24],[75,36],[75,50],[70,62],[29,62],[47,62],[58,62]].map(a=>dot(c,...a,12)).join(''),'M24 45L28 24L44 12L63 16L76 42L68 44Q67 33 58 28Q53 35 43 34Q40 40 31 40V46Z'],
 pixie:['','M25 42Q20 30 28 22Q30 13 45 12Q66 9 73 24Q76 30 72 43L68 44L64 30Q54 40 39 39L44 33L31 43L30 47Z'],
 halo:['','M28 46L26 34Q25 12 50 12Q75 12 74 34L72 46L67 42L64 28Q50 22 36 28L33 42Z'],
 pony:[(c)=>dot(c,70,31,11)+p(c,'M70 29C89 39 73 57 89 65Q80 75 61 66L61 30Z'),'M27 44V35C28 5 71 5 73 35V44H69Q67 33 55 29Q47 35 32 38V44Z'],
 roll:['','M29 43Q24 33 29 26Q21 20 30 14Q36 11 43 13Q52 8 60 13Q72 12 73 24Q76 32 70 43L67 42L64 30Q47 25 35 31L33 42Z'],
 long:['M25 40Q25 13 48 12Q72 11 74 36L80 80H21Z','M25 49L26 35Q27 11 50 12Q74 15 73 40L68 47L66 38Q53 35 45 26L42 39H32V48Z'],
 round:['M23 39Q24 13 50 13Q76 13 77 39V50Q76 61 65 62H35Q23 60 23 50Z','M24 46V35Q25 12 50 13Q76 13 76 37L69 46Q67 40 64 35L57 37L56 31Q47 38 32 37L30 46Z'],
 peak:['','M28 45L25 29L30 31L31 17L38 21L46 11L52 17L63 12L63 18Q78 20 71 44L67 42L65 32Q51 27 35 32L33 42Z'],
 loose:['M26 34C26 5 74 7 74 34C74 54 94 57 76 78H23C5 62 26 54 26 34Z','M27 44L27 32Q30 15 49 14Q70 14 73 36L71 46L68 39Q58 37 54 26Q48 36 32 38L31 45Z'],
 dome:['','M29 45L27 35C26 22 35 13 50 13C65 13 74 22 73 35L71 45L67 42Q63 28 50 28Q37 28 33 42Z'],
 cap:['','M26 41V34Q25 15 45 13Q66 11 71 33L69 40Z'],
 wrap:['M23 40Q27 10 50 10Q73 10 77 40L81 75Q48 91 18 75Z','M26 39Q29 12 50 12Q72 12 74 39H69L65 35Q52 30 46 25L32 39Z'],
 knot:[(c)=>dot(c,36,17,12)+dot(c,50,37,23),'M26 44C19 3 79 5 73 44H69Q66 31 61 28Q54 38 31 41V46Z'],
 drape:['M25 35Q25 11 50 11Q75 11 75 35V80H23Z','M25 44V36C25 5 76 5 74 36V42H67L64 34Q59 31 56 25Q52 32 32 35V44Z'],
 part:['','M28 45L26 32Q25 17 39 17Q47 10 60 14Q73 17 74 30L72 45H68L64 34Q57 34 51 26Q47 35 36 34L32 43Z'],
 curls:[(c)=>[[27,42],[28,30],[36,20],[49,17],[60,19],[69,26],[74,38],[72,50],[26,51]].map(a=>dot(c,...a,10)).join(''),'M23 43L24 31L42 15L68 21L74 39L68 42Q66 32 59 34Q53 37 47 31Q42 36 35 34L31 44Z'],
};
const set=[
 [sky,warm,ink,'wave',blue,cream,'jacket'],[mint,clay,ink,'crop',teal,cream,'shirt'],[blush,light,aub,'bob',plum,cream,'knit'],[oat,umber,ink,'coils',nav,sand,'classic'],[lilac,honey,coffee,'bun',iris,cream,'blazer'],
 [stone,amber,nav,'wrap',teal,lake,'scarf'],[apricot,light,sil,'sweep',pine,teal,'zip'],[sky,clay,coffee,'cloud',rust,cream,'knit'],[mint,pale,ink,'side',blue,cream,'shirt'],[oat,warm,ink,'lob',sage,cream,'blazer'],
 [lilac,amber,ink,'tuft',plum,cream,'collared'],[mint,light,gold,'pony',pine,teal,'tee'],[blush,clay,coffee,'halo',nav,rust,'classic'],[stone,honey,aub,'pixie',blue,lake,'high'],[apricot,umber,ink,'roll',teal,cream,'jacket'],
 [lime,honey,coffee,'long',rust,cream,'scarf'],[sky,light,ink,'cap',blue,lake,'zip'],[oat,umber,ink,'curls',iris,cream,'collared'],[lilac,warm,ink,'peak',lake,cream,'knit'],[mint,amber,coffee,'knot',nav,teal,'tee'],
 [blush,pale,sil,'round',plum,cream,'jacket'],[stone,clay,ink,'part',sage,cream,'shirt'],[apricot,light,coffee,'loose',teal,cream,'blazer'],[sky,amber,sil,'dome',nav,lake,'classic'],[lilac,warm,ink,'drape',iris,cream,'scarf']
];
function render([bg,skin,h,style,coat,trim,cut]){
 const [back,fringe]=hair[style];
 let s=dot(bg,50,50,50)+(typeof back==='function'?back(h):p(h,back));
 s+=p(skin,'M42 55H58V66L65 70L50 78L35 70L42 66Z');
 s+=coats[cut](coat,trim);
 if (['shirt','jacket','classic','blazer','collared'].includes(cut))s+=p(skin,'M41 64H59L50 74Z');
 if(cut==='knit'||cut==='scarf'||cut==='tee')s+=p(skin,'M41 65H59V69Q50 81 41 69Z');
 if(!['wrap','bob','long'].includes(style))s+=dot(skin,31,46,4.5)+dot(skin,69,46,4.5);
 s+=p(skin,curve)+p(h,fringe);
 if(style==='cap')s+=p(coat,'M25 33Q25 12 46 11Q66 11 69 30L68 33Z')+p(nav,'M25 33Q51 23 78 31Q84 34 77 36H26Z');
 if(style==='wrap')s+=p(h,'M23 38L32 38C32 60 43 64 68 76L59 84Q25 72 21 60ZM68 38H77L80 67L68 76L50 67Q69 57 68 38Z');
 if(style==='drape')s+=p(h,'M25 37H32V70L28 83H21Z');
 return '<svg xmlns="http://www.w3.org/2000/svg" width="256" height="256" viewBox="0 0 100 100"><defs><clipPath id="circle"><circle cx="50" cy="50" r="50"/></clipPath></defs><g clip-path="url(#circle)">'+s+'</g></svg>\n';
}
set.forEach((entry,i)=>writeFileSync('svg/sd-'+String(i+1).padStart(2,'0')+'.svg',render(entry)));
