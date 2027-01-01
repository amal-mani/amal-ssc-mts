// App load test for the MTS Study app: opens index.html in a fake browser (jsdom) on several days,
// draws every week of the timetable and the plan, and fails on any script error.
// It also checks that a class added later to data/schedule.json (the daily gap check) shows up in the app.
// Run: npm install jsdom@24 && node tools/app_load_test.js   (prints APP OK, exit 1 on problems)
const {JSDOM,VirtualConsole}=require('jsdom');const fs=require('fs'),path=require('path');
const W=path.join(__dirname,'..','android/app/src/main/assets/www/');const D=path.join(__dirname,'..','data/');
const file=f=>fs.existsSync(D+f)?D+f:W+f;
const sched=JSON.parse(fs.readFileSync(D+'schedule.json','utf8'));
const days=['2026-12-13','2026-12-14','2026-12-15','2026-12-16','2026-12-17','2026-12-18','2027-01-04','2027-01-06','2027-02-20','2027-02-25'];
let html=fs.readFileSync(W+'index.html','utf8');
const cut=html.indexOf('<script>',html.indexOf('<script>')+1);const end=html.lastIndexOf('}',cut);
html=html.slice(0,end)+`
setTimeout(()=>{const R={};try{R.today=(SCHED.find(x=>x.date===dkey)||{items:[]}).items.map(i=>i.l?i.l.id:i.weekly?'WEEKLY':'REVIEW');
R.extra=TRACKS.Extra.map(l=>l.id);R.plan0118=PLAN['2027-01-18'];R.sched0118=(SCHED.find(x=>x.date==='2027-01-18')||{items:[]}).items.map(i=>i.l&&i.l.id);
let bad=0;for(wk=0;wk<SCHED.length;wk+=7){try{drawSched()}catch(e){bad++;R.schedErr=String(e)}}R.weekErrors=bad;drawPlan();
R.planText=document.getElementById('plan').textContent.length;
// Audio Schedule: every week draws, and a class played to its end mark is passed (and ticked in My schedule)
let abad=0;for(auWk=0;auWk<SCHED.length;auWk+=7){try{drawAudio()}catch(e){abad++;R.auErr=String(e)}}R.auWeekErrors=abad;auWk=null;drawAudio();
R.auRows=document.querySelectorAll('#auDays li').length;
R.evBtns=document.querySelectorAll('#auDays [data-ev]').length;R.newsRows=document.querySelectorAll('#auDays [data-au^="news:"]').length;{const nb=document.querySelector('#auDays [data-au^="news:"]');if(nb){nb.click();R.newsPlay=LS.list.length}}{const eb=document.querySelector('#auDays [data-ev]');if(eb){R.sm=[];window.AndroidApp={setStudying:v=>R.sm.push(v)};eb.click();R.evQuiz=!!document.querySelector('#quiz .qtop');R.evN=set.length;R.studyOn=R.sm.length>0&&R.sm[R.sm.length-1]>Date.now();qi=set.length;drawQ();R.studyOff=R.sm[R.sm.length-1]===0;delete window.AndroidApp}}
try{R.pyqN=PYQ.length;R.mapN=IMAP?IMAP.places.length:0;R.mapTiles=document.querySelectorAll('#pyqMap [data-mst]').length;
 const t=document.querySelector('#pyqMap [data-mst]');if(t){t.click();R.mapAnswered=!!document.querySelector('#pyqMap [data-mnext]')}
 const lr=document.querySelector('#pyqMap [data-mmode=learn]');if(lr){lr.click();const k=document.querySelector('#pyqMap [data-mst=KL]');if(k){k.click();R.mapLearnKL=(document.querySelector('#pyqMap h3')||{}).textContent||''}}
 const px=document.querySelector('#pyqMap [data-pxs=GA]');if(px){px.click();R.pyqQuiz=!!document.querySelector('#quiz .qtop')&&/Real past question/.test(document.getElementById('quiz').textContent)}
 R.pyqBtns=document.querySelectorAll('#auDays [data-pyq]').length;
 {const m=buildMock('full');R.fmReal=m.parts.map(p=>p.s+':'+p.qs.filter(q=>q.real).length+'/'+p.qs.length).join(',');const qp=qqPack(40);try{const rq=rcQs(1)[0];R.rcFirst=!rq||/Question first/.test(qHtml(rq))}catch(e){R.rcFirst=String(e)}R.qqReal=qp.filter(x=>/^pyq-/.test(x.id)).length+'/'+qp.length;const wd=SCHED.find(x=>x.items.some(i=>i.weekly));if(wd){const w=weeklyQs(wd.date);R.wkReal=w.filter(q=>q.real).length+'/'+w.length}}
}catch(e){R.pxErr=String(e)}
// on a plan day, the day's first class must be open (not Locked) even for a fresh start: R.auFirst = id of first class + whether it can play
{const f=((SCHED.find(x=>x.date===dkey)||{items:[]}).items.map(i=>i.l).filter(l=>l&&l.t!=='Mock'))[0];if(f){R.auFirst=f.id;R.auFirstOpen=unlocked(f);R.auDayLocked=(SCHED.find(x=>x.date===dkey)||{items:[]}).items.map(i=>i.l).filter(l=>l&&l.t!=='Mock'&&!unlocked(l)).map(l=>l.id)}
 if(dkey==='2026-12-16'){R.chain=[unlocked(findL('GA5')),(st.course.GA4=true,unlocked(findL('GA5')))];delete st.course.GA4}}
const aid=((SCHED.find(x=>x.date===dkey)||{items:[]}).items.map(i=>i.l).filter(l=>l&&TOP.lessons[l.id]&&TOP.lessons[l.id].story&&unlocked(l))[0]||{}).id;
if(aid){auPlay([aid]);const k=LS.list.findIndex(x=>x.mark===aid);R.auList=LS.list.length;R.auBefore=!!st.course[aid];LS.i=k;lsBar();R.auPassed=k>0&&!R.auBefore&&!!st.heard[aid]&&(TESTED.includes(findL(aid).t)?!st.course[aid]&&(st.miniQ||[]).includes(aid):!!st.course[aid]);R.auId=aid;lsCmd('stop')}
try{pxBox('<p>check</p>');const pb=document.getElementById('pxBox');R.popOk=!!pb&&!pb.closest('section[hidden]')&&!pb.closest('[hidden]');pxClose()}catch(e){R.popOk=false}
try{R.dayFn=typeof dayCheck==='function'&&dayNow()===dkey;const SP=Storage.prototype,so=SP.setItem;SP.setItem=function(k,v){if(k==='amalMts')throw new Error('full');return so.call(this,k,v)};save();SP.setItem=so;R.saveWarn=!!document.getElementById('saveWarn')}catch(e){R.saveErr=String(e)}
try{if(window.__coach){window.__coach.draw();R.coachCards=document.querySelectorAll('#coachBox .chCard').length;R.coachRep=window.__coach.repeated().length;R.coachSp=window.__coach.spellQs().length;R.coachDbg=(function(){try{return typeof PYQ+':'+PYQ.length}catch(e){return String(e)}})();R.coachRpt=window.__coach.report().split(String.fromCharCode(10)).length;
 const b=document.querySelector('#coachBox [data-ch=spell]');if(b){b.click();R.coachQuiz=/of 5/.test((document.querySelector('#quiz .qtop')||{}).textContent||'')}
 const m=document.querySelector('#coachBox [data-ch=method]');if(m){m.click();R.coachMethod=/of 5/.test((document.querySelector('#quiz .qtop')||{}).textContent||'')}
 window.__coachRun='spell';window.__onQuizEnd({c:4,w:1,sk:0});R.coachSaved=!!(st.coachSp&&st.coachSp[dkey]&&st.coachSp[dkey].c===4);}else R.coachCards=-1}catch(e){R.coachErr=String(e)}
}catch(e){R.err=String(e)}document.title='R:'+JSON.stringify(R)},1500);
`+html.slice(end);
function run(day,seed){return new Promise(res=>{const errs=[];const vc=new VirtualConsole();
 vc.on('jsdomError',e=>{const m=(e.detail&&e.detail.stack||e.message).split('\n').slice(0,2).join(' | ');if(/Not implemented: HTMLCanvasElement/.test(m))return;/* the test browser has no canvas; phones do */errs.push(m)});
 const dom=new JSDOM(html,{runScripts:'dangerously',url:'https://appassets.androidplatform.net/assets/www/index.html',virtualConsole:vc,pretendToBeVisual:true,
  beforeParse(w){const T=new Date(day+'T19:00:00+05:30').getTime(),RD=w.Date;
   w.Date=class extends RD{constructor(...a){if(!a.length)super(T);else super(...a)}static now(){return T}};
   if(seed)w.localStorage.setItem('data:schedule.json',JSON.stringify(seed));
   w.fetch=async(u)=>{const f=String(u).split('/').pop().split('?')[0];const p=file(f);
    if(f!=='schedule.json'&&fs.existsSync(p))return{ok:true,status:200,json:async()=>JSON.parse(fs.readFileSync(p,'utf8')),text:async()=>fs.readFileSync(p,'utf8')};
    return{ok:false,status:404,json:async()=>{throw new Error('404')},text:async()=>''}};
   w.speechSynthesis={speak(){},cancel(){},getVoices:()=>[]};w.SpeechSynthesisUtterance=function(){};
   w.matchMedia=()=>({matches:false,addListener(){},addEventListener(){}});
   w.HTMLMediaElement.prototype.play=()=>Promise.resolve();w.HTMLMediaElement.prototype.pause=()=>{};
   w.scrollTo=()=>{};w.Element.prototype.scrollIntoView=()=>{};w.ResizeObserver=class{observe(){}unobserve(){}disconnect(){}};w.IntersectionObserver=w.ResizeObserver;
   w.Notification=function(){};w.Notification.permission='default';}});
 setTimeout(()=>{const t=dom.window.document.title;let R=null;try{R=t.startsWith('R:')?JSON.parse(t.slice(2)):null}catch(e){}const got=errs.slice();vc.removeAllListeners('jsdomError');vc.on('jsdomError',()=>{});dom.window.close();res({day,R,errs:got})},4000)})}
(async()=>{const P=[];
 const ids=new Set(sched.lessons.map(l=>l.id));
 for(const day of days){const {R,errs}=await run(day,sched);
  if(errs.length)P.push(day+': script errors: '+errs.slice(0,3).join(' || '));
  if(!R){P.push(day+': app did not finish loading');continue}
  if(R.err)P.push(day+': '+R.err);if(R.weekErrors)P.push(day+': timetable error: '+R.schedErr);
  if(R.pxErr)P.push(day+': map or past questions error: '+R.pxErr);
  if(!(R.coachCards>=3)||R.coachQuiz!==true||R.coachMethod!==true||!(R.coachRep>=20)||!(R.coachSp>=60)||R.coachSaved!==true)P.push(day+': coach cards broken '+JSON.stringify([R.coachDbg,R.coachCards,R.coachQuiz,R.coachMethod,R.coachRep,R.coachSp,R.coachErr]));
  if(!R.pyqN)P.push(day+': past MTS questions did not load');if(R.pyqN&&!/Quant:[1-9]/.test(R.fmReal||''))P.push(day+': full mock has no real SSC questions '+(R.fmReal||R.pxErr));if(R.rcFirst!==true)P.push(day+': reading comprehension does not show the question first '+R.rcFirst);if(R.pyqN&&!/^[1-9]/.test(R.qqReal||''))P.push(day+': pop-up quiz has no real SSC questions');if(!R.mapN||R.mapTiles<30)P.push(day+': India map did not draw');
  if(!R.mapAnswered)P.push(day+': India map quiz did not take an answer');if(R.mapLearnKL!=='Kerala')P.push(day+': India map learn mode did not show Kerala');
  if(!R.pyqQuiz)P.push(day+': past MTS questions quiz did not start');
  if(R.auWeekErrors)P.push(day+': Audio Schedule error: '+R.auErr);if(!R.auRows)P.push(day+': Audio Schedule shows no rows');
  if(day==='2026-12-15'&&(!R.auFirstOpen||(R.auDayLocked||[]).length))P.push(day+': restart day: classes Locked on a fresh start: '+(R.auDayLocked||[]).join(','));
  if(R.chain&&!(R.chain[0]===false&&R.chain[1]===true))P.push(day+': pass-to-unlock chain broken inside the new plan: '+JSON.stringify(R.chain));
  if(!R.popOk)P.push(day+': pop-up box sits inside a hidden page, so it cannot be seen');
  if(!R.dayFn)P.push(day+': new-day check is missing or reads the wrong date');
  if(!R.saveWarn)P.push(day+': a failed save showed no warning'+(R.saveErr?': '+R.saveErr:''));
  if(R.sm&&!(R.studyOn&&R.studyOff))P.push(day+': test-in-progress mark for holding pop-ups was not set and cleared');
  if(R.auId&&!R.auPassed)P.push(day+': Audio Schedule: '+R.auId+' played to its end was not marked right (heard; passed only for untested classes; 3 questions queued for tested ones)');
  const miss=sched.lessons.filter(l=>/^Extra\d+$/.test(l.id)&&l.date>='2026-12-14').map(l=>l.id).filter(i=>!R.extra.includes(i));
  if(miss.length)P.push(day+': classes in schedule.json missing in the app: '+miss.join(','));
  console.log(day,'coach',R.coachCards,R.coachRep,R.coachSp,R.coachQuiz,R.coachMethod,'rpt',R.coachRpt,'real:',R.fmReal,'qq',R.qqReal,'wk',R.wkReal,'| today:',R.today.join(' '),'| past Qs',R.pyqN,'buttons',R.pyqBtns,'| map',R.mapN,'| news rows',R.newsRows,'list',R.newsPlay,'| evening tests',R.evBtns,R.evQuiz?'started '+R.evN+' Qs':'',R.sm?'| study mark '+(R.studyOn?'on':'MISSING')+'/'+(R.studyOff?'off':'MISSING'):'',R.auId?'| audio '+R.auId+' '+R.auList+' parts, passed '+R.auPassed:'');}
 // a class added later only to schedule.json must appear on its day
 const n=Math.max(...sched.lessons.filter(l=>/^Extra\d+$/.test(l.id)).map(l=>+l.id.slice(5)))+1;
 const probe=JSON.parse(JSON.stringify(sched));const fdays=[...new Set(probe.lessons.map(l=>l.date))].sort().filter(d=>d>='2027-01-04'&&d<='2027-02-20'&&![0,4].includes(new Date(d+'T12:00:00').getDay()))
  
 let fresh=fdays.find(d=>probe.lessons.filter(l=>l.date===d).length<5);if(!fresh){/* timetable full: free the slot of the newest Extra class and add the test class there */const last=probe.lessons.filter(l=>/^Extra\d+$/.test(l.id)).sort((x,y)=>+y.id.slice(5)-+x.id.slice(5))[0];fresh=last.date;probe.lessons=probe.lessons.filter(l=>l!==last)}
 probe.lessons.push({date:fresh,id:'Extra'+n,subject:'Extra',title:'Test class added by the gap check',falconDay:0});
 const {R,errs}=await run(fresh,probe);
 if(!R||!R.extra.includes('Extra'+n)||!R.today.includes('Extra'+n))P.push('a class added only to schedule.json did not show up on '+fresh);
 if(errs.length)P.push('added-class test: script errors: '+errs.slice(0,3).join(' || '));
 if(P.length){console.log('APP PROBLEMS:\n  '+P.join('\n  '));process.exit(1)}
 console.log('APP OK');process.exit(0)})();
