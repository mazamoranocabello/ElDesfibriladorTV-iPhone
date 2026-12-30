/* Cambiar esta versión al actualizar el shell. Los JSON se consultan primero en red. */
const CACHE = 'desfibrilador-fdt-web-v1';
const DATA = 'desfibrilador-fdt-web-data-v1';
const SHELL = ['./','./index.html','./pwa.js','./manifest.webmanifest','./icon-180.png','./icon-192.png','./icon-512.png',
  './fdt.webp','./torneos.webp','./marco.webp','./instagram.webp','./splash_logo.webp','./avila_header.jpg','./madcup_header.jpg'];
self.addEventListener('install',event=>event.waitUntil(caches.open(CACHE).then(c=>c.addAll(SHELL)).then(()=>self.skipWaiting())));
self.addEventListener('activate',event=>event.waitUntil(caches.keys().then(keys=>Promise.all(keys
  .filter(k=>k.startsWith('desfibrilador-fdt-web-')&&k!==CACHE&&k!==DATA)
  .map(k=>caches.delete(k)))).then(()=>self.clients.claim())));
self.addEventListener('fetch',event=>{
  const request=event.request, url=new URL(request.url), scope=new URL(self.registration.scope);
  if(request.method!=='GET'||url.origin!==scope.origin||!url.pathname.startsWith(scope.pathname))return;
  const relative=url.pathname.slice(scope.pathname.length);
  if(relative.startsWith('data/')&&relative.endsWith('.json')){
    event.respondWith((async()=>{
      const cache=await caches.open(DATA);
      try {
        const response=await fetch(request,{cache:'no-store'});
        if(!response.ok)throw Error('Datos no disponibles');
        await cache.put(request,response.clone());return response;
      }catch(e){
        const stored=await cache.match(request);
        if(!stored)return new Response('Datos no disponibles',{status:503});
        const headers=new Headers(stored.headers);headers.set('X-FDT-Cache','offline');
        return new Response(await stored.blob(),{status:200,headers});
      }
    })());
  }else if(request.mode==='navigate'){
    event.respondWith((async()=>{
      try{const response=await fetch(request);if(response.ok)return response;throw Error('Sin conexión');}
      catch(e){return (await caches.match('./index.html'))||Response.error();}
    })());
  }else{
    event.respondWith(caches.match(request).then(stored=>stored||fetch(request)));
  }
});
