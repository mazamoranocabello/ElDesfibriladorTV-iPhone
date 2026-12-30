'use strict';
// Adaptador de las llamadas del WebView Android a los JSON publicados por el exportador.
const PWA_VERSION = '1.0 web';
const pwaSources = {
  jornadas:'https://sites.google.com/view/eldesfibrilador/fdt/fdt-temp-2627',
  pretemporada:'https://sites.google.com/view/eldesfibrilador/fdt/pretemporada-fdt',
  madcup:'https://sites.google.com/view/eldesfibrilador/torneos/madcup-26',
  avila:'https://sites.google.com/view/eldesfibrilador/torneos/torneo-avila',
  upcoming:'https://sites.google.com/view/eldesfibrilador/torneos/proximos-torneos',
  marco:'https://sites.google.com/view/eldesfibrilador/el-rincon-de-marco',
  instagram:'https://sites.google.com/view/eldesfibrilador/fdt/instagram',
  standings:'https://www.rffm.es/competicion/clasificaciones?temporada=22&competicion=26738324&grupo=26738334&tipojuego=1',
  scorers:'https://www.rffm.es/competicion/goleadores?temporada=22&competicion=26738324&grupo=26738334&tipojuego=1',
  results:'https://www.rffm.es/competicion/resultados-y-jornadas?temporada=22&competicion=26738324&grupo=26738334&tipojuego=1'
};
const pwaContent = ['jornadas','pretemporada','madcup','avila','upcoming','marco','instagram'];
const pwaRequests = {};
let pwaRefreshing = false;
function pwaDateText(stamp) {
  return Number(stamp)>0 ? new Date(Number(stamp)).toLocaleString('es-ES',{dateStyle:'short',timeStyle:'short'}) : 'sin fecha';
}
async function pwaGet(key,raw=false) {
  if(!/^[a-z0-9-]+$/.test(key))throw Error('Petición no válida');
  const controller=new AbortController();
  const timeout=setTimeout(()=>controller.abort(),15000);
  try{
    const response=await fetch('./data/'+key+'.json',{cache:'no-store',signal:controller.signal});
    if(!response.ok)throw Error('No hay datos publicados o no hay conexión.');
    const body=await response.json();
    if(raw)return body;
    if(!body||body.data===null||body.data===undefined)throw Error(body&&body.message||'No hay datos publicados.');
    if(response.headers.get('X-FDT-Cache')==='offline')body.saved=true;
    if(Date.now()-Number(body.stamp)>6*60*60*1000)body.saved=true;
    return body;
  }finally{clearTimeout(timeout);}
}
function pwaStatus(id,packet) {
  const e=document.getElementById(id);if(!e)return;
  // Los renderizadores Android indican "Consultando…" para datos guardados;
  // aquí no hay una consulta nativa pendiente.
  let label=e.textContent.replace(/ · Consultando…/g,'');
  e.textContent=label+' · Datos del '+pwaDateText(packet.stamp)+(packet.saved?' (guardados o incompletos)':'');
}
function pwaLink(id,key,message) {
  const e=document.getElementById(id);if(!e)return;
  e.textContent=message;
  const url=pwaSources[key];
  if(url){
    const link=document.createElement('a');link.href=url;link.target='_blank';link.rel='noopener noreferrer';
    link.className='pwa-source-link';link.textContent='Ver fuente original';e.appendChild(link);
  }
}
function pwaContentCurrent(key) {
  return ['upcoming','marco','instagram'].includes(key)?currentScreen===key:currentScreen==='matches'&&currentCompetition===key;
}
function pwaContentId(key) {
  return ({upcoming:'upcoming-status',marco:'marco-status',instagram:'instagram-status'})[key]||'match-status';
}
async function pwaLoadContent(key) {
  const n=(pwaRequests[key]||0)+1;pwaRequests[key]=n;
  try {
    const packet=await pwaGet(key);
    if(pwaRequests[key]!==n)return;
    if(key==='jornadas'){
      updateFeatured(packet.data);
      if(packet.saved&&!document.getElementById('featured').hidden)document.getElementById('featured-meta').textContent+=' · Datos guardados';
    }
    if(!pwaContentCurrent(key))return;
    if(key==='upcoming')renderUpcoming(packet.data);
    else if(key==='marco'||key==='instagram')renderExtra(key,packet.data);
    else renderMatches(packet.data);
    pwaStatus(pwaContentId(key),packet);
  }catch(error){
    if(pwaRequests[key]!==n)return;
    if(key==='jornadas'&&!document.getElementById('featured').hidden){
      const meta=document.getElementById('featured-meta');if(!meta.textContent.includes('Datos guardados'))meta.textContent+=' · Datos guardados';
    }
    if(key==='jornadas'&&document.getElementById('featured').hidden)
      pwaLink('fdt-featured-empty',key,'No hay un resumen disponible en la actualización publicada.');
    if(pwaContentCurrent(key)){
      if(!['upcoming','marco','instagram'].includes(key))clearSkeletons();
      pwaLink(pwaContentId(key),key,'No se pudo consultar la información. '+error.message);
    }
  }
}
async function pwaLoadStats(key,round) {
  const n=(pwaRequests[key]||0)+1;pwaRequests[key]=n;
  const isCurrent=()=>currentScreen===key&&pwaRequests[key]===n;
  const file=key==='standings'?(round===null?'standings-latest':'standings-'+round):key;
  try{
    const packet=await pwaGet(file);
    if(!isCurrent())return;
    if(key==='standings')renderStandings(packet.data,packet.saved);
    else if(key==='scorers')renderScorers(packet.data,packet.saved);
    else renderEvolution(packet.data,packet.saved);
    pwaStatus(key==='standings'?'standing-status':key+'-status',packet);
  }catch(error){
    if(!isCurrent())return;
    const source=key==='scorers'?'scorers':'standings';
    pwaLink(key==='standings'?'standing-status':key+'-status',source,
      key==='standings'&&round!==null?'No hay clasificación publicada de esa jornada.':'No se pudieron cargar las estadísticas.');
  }
}
async function pwaPreview(token,detail) {
  try {
    const packet=await pwaGet('preview');
    if(previewState.rffm.token!==token)return;
    const header=packet.data.header;
    if(header.next&&pvDateKey(header.next.date)<pvToday()){
      header.next=null;
      header.note='No hay un próximo partido vigente en los datos publicados.';
    }
    header.saved=!!(header.saved||packet.saved);
    if(packet.saved)header.note='Datos guardados · '+pwaDateText(packet.stamp)+' · por confirmar';
    previewReceive('rffm',token,'header',header);
    if(detail&&header.next){
      const panels=packet.data.panels||{};
      ['standings','history','scorers'].forEach(kind=>{
        if(panels[kind])previewReceive('rffm',token,kind,panels[kind]);
      });
    }
    previewReceive('rffm',token,'done',{});
  }catch(err){
    previewReceive('rffm',token,'error',{message:'No hay previa publicada o no hay conexión.'});
    if(currentScreen==='match-preview'&&previewState.rffm.token===token&&!pvValid(previewState.rffm.header))
      pwaLink('preview-status','results','No se pudo consultar el próximo partido.');
  }
}
async function pwaResults(token) {
  try{
    const packet=await pwaGet('team-results');
    if(currentScreen!=='team-results'||token!==teamResultsToken)return;
    const data=packet.data;
    if(data.next&&pvDateKey(data.next.date)<pvToday()){data.next=null;data.rival=[];}
    teamResultsReceive(token,data,packet.saved);
    pwaStatus('team-results-status',packet);
  }catch(err){
    if(currentScreen==='team-results'&&token===teamResultsToken)
      pwaLink('team-results-status','results','No se pudieron cargar los resultados publicados.');
  }
}
function pwaPlayVideo(id){
  if(!/^[A-Za-z0-9_-]{11}$/.test(id))return;
  const player=document.getElementById('pwa-player'), box=document.getElementById('pwa-frame-box');
  box.textContent='';player.hidden=false;player.classList.toggle('vertical',currentScreen==='instagram');
  document.body.style.overflow='hidden';
  document.querySelector('main').inert=true;
  const iframe=document.createElement('iframe');
  iframe.title='Reproductor de YouTube';iframe.allow='autoplay; encrypted-media; gyroscope; picture-in-picture; web-share; fullscreen';
  iframe.allowFullscreen=true;iframe.referrerPolicy='strict-origin-when-cross-origin';
  iframe.src='https://www.youtube.com/embed/'+id+'?autoplay=1&playsinline=1&fs=1&rel=0&cc_load_policy=0';
  box.appendChild(iframe);
  document.getElementById('pwa-youtube-link').href='https://www.youtube.com/watch?v='+id;
  document.getElementById('pwa-video-back').focus({preventScroll:true});
}
function pwaCloseVideo(){
  document.getElementById('pwa-frame-box').textContent='';
  document.getElementById('pwa-player').hidden=true;
  document.querySelector('main').inert=false;
  document.body.style.overflow='';
  restoreMatchFocus();
}
async function pwaRefreshHome(){
  if(pwaRefreshing)return;
  pwaRefreshing=true;
  const button=document.getElementById('update-button');
  button.disabled=true;button.textContent='Consultando datos…';
  // Estos datos se actualizan de forma programada en el servidor.
  const meta=async()=>{
    try{const value=await pwaGet('meta',true);updateAppInfo(PWA_VERSION,Number(value.stamp)||0);}
    catch(e){updateAppInfo(PWA_VERSION,0);document.getElementById('app-updated').textContent='Sin conexión o datos aún no publicados';}
  };
  try{await Promise.all([meta(),pwaLoadContent('jornadas'),(async()=>{
    if(currentScreen==='home'){return requestPreview('rffm',false,true);}
  })()]);}
  finally{pwaRefreshing=false;button.disabled=false;button.textContent='Actualizar datos';}
}
function pwaRoute(route){
  let uri;try{uri=new URL(route);}catch(e){return;}
  if(uri.protocol!=='desfibrilador:')return;
  const key=uri.hostname, token=Number(uri.searchParams.get('token'));
  if(pwaContent.includes(key))return pwaLoadContent(key);
  if(key==='video')return pwaPlayVideo(uri.searchParams.get('id')||'');
  if(key==='updates')return pwaRefreshHome();
  if(key==='standings'){
    const raw=uri.searchParams.get('round');
    const round=raw===null?null:Number(raw);
    if(round!==null&&(!Number.isInteger(round)||round<1||round>100))return;
    return pwaLoadStats(key,round);
  }
  if(key==='scorers'||key==='evolution')return pwaLoadStats(key,null);
  if(key==='match-preview'&&uri.searchParams.get('fed')==='rffm')return pwaPreview(token,uri.searchParams.get('detail')==='1');
  if(key==='team-results'&&uri.searchParams.get('fed')==='rffm')return pwaResults(token);
}
window.addEventListener('load',()=>{
  const ios=/iPad|iPhone|iPod/.test(navigator.userAgent)||(navigator.platform==='MacIntel'&&navigator.maxTouchPoints>1);
  document.getElementById('pwa-install').hidden=!ios||navigator.standalone===true||window.matchMedia('(display-mode: standalone)').matches;
  if('serviceWorker' in navigator&&location.protocol!=='file:')navigator.serviceWorker.register('./sw.js').catch(()=>{});
});
document.addEventListener('keydown',e=>{
  if(e.key==='Escape'&&!document.getElementById('pwa-player').hidden){pwaCloseVideo();e.preventDefault();}
});
