package web

import (
	"os"
	"path/filepath"
)

func writeFile(path string, b []byte) error {
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		return err
	}
	return os.WriteFile(path, b, 0o644)
}

// pageHTML: una sola página sin dependencias externas. Los textos vienen traducidos de /api/state.
const pageHTML = `<!doctype html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>NCI Dock</title>
<style>
:root{color-scheme:light dark;--bg:#f5f6fa;--card:#fff;--text:#14182b;--mut:#5b6178;--line:#d9dcea;--acc:#1b6ef3;--ok:#0f8a5f;--warn:#b26a00}
@media (prefers-color-scheme:dark){:root{--bg:#0d1020;--card:#171b30;--text:#f2f4ff;--mut:#a3a9c6;--line:#2a3050;--acc:#7fb4ff;--ok:#5fe0b0;--warn:#ffc66e}}
*{box-sizing:border-box}body{margin:0;font:15px/1.5 "Segoe UI",system-ui,sans-serif;background:var(--bg);color:var(--text)}
main{max-width:720px;margin:0 auto;padding:24px 16px 64px}h1{font-size:26px;margin:0}h2{font-size:18px;margin:0 0 8px}
.card{background:var(--card);border:1px solid var(--line);border-radius:16px;padding:18px;margin:14px 0}
.mut{color:var(--mut);font-size:13px}.ok{color:var(--ok);font-weight:600}.warn{color:var(--warn)}
button{font:inherit;border:1px solid var(--line);background:transparent;color:var(--text);border-radius:12px;padding:9px 14px;margin:4px 6px 4px 0;cursor:pointer}
button.p{background:var(--acc);border-color:var(--acc);color:#fff}button:focus-visible{outline:3px solid var(--acc)}
label{display:flex;gap:10px;align-items:flex-start;padding:6px 0}input[type=checkbox]{width:20px;height:20px;margin-top:2px}
.qr svg{width:220px;height:220px;border-radius:8px}code{font:600 18px Consolas,monospace}
</style></head><body><main>
<h1 id="t-title"></h1><p class="mut" id="t-beta"></p>
<section class="card" id="s1"><h2 id="t-1"></h2><div id="apk"></div></section>
<section class="card" id="s2"><h2 id="t-2"></h2><p id="t-2d" class="mut"></p><div id="pairbox"></div></section>
<section class="card" id="s3"><h2 id="t-3"></h2><p class="mut" id="t-3d"></p><div id="hooks"></div></section>
<section class="card" id="s4"><h2 id="t-4"></h2><div id="settings"></div><div id="upd"></div></section>
<p class="mut" id="t-limits"></p><p class="mut" id="ver"></p>
<button id="quit"></button>
</main>
<script>
const H={'X-NCI':'1','Content-Type':'application/json'};let S={},st={},shown=null,wasPaired=null;
const $=id=>document.getElementById(id);
async function api(p,b){const r=await fetch(p,b===undefined?{headers:H}:{method:'POST',headers:H,body:JSON.stringify(b||{})});return r.json()}
const T=k=>(S[k]!==undefined?S[k]:k);
function btn(k,f,cls){const b=document.createElement('button');b.textContent=T(k);if(cls)b.className=cls;b.onclick=f;return b}
function box(label,on,f){const l=document.createElement('label'),c=document.createElement('input');c.type='checkbox';c.checked=!!on;c.onchange=()=>f(c.checked);l.append(c,document.createTextNode(T(label)));return l}
async function render(){
  st=await api('/api/state');S=st.strings;
  if(st.paired&&wasPaired===false)shown=null;wasPaired=!!st.paired;
  $('t-title').textContent=T('NCI Dock para Windows');$('t-beta').textContent=T('Beta: sin probar todavía en un equipo real.');
  $('t-1').textContent=T('1 · Instala la app en el teléfono');$('t-2').textContent=T('2 · Empareja el teléfono');
  $('t-3').textContent=T('3 · Conecta Claude Code y Codex');$('t-4').textContent=T('4 · Ajustes');
  $('t-2d').textContent=T('Abre NCI Dock en el teléfono, toca «Escanear código QR» y apunta al código. El teléfono y el equipo deben estar en la misma red Wi‑Fi.');
  $('t-3d').textContent=T('Se hace una copia antes de modificar la configuración y no se tocan tus hooks. Las sesiones ya abiertas hay que reiniciarlas. En Codex, además, confía en los hooks de NCI Dock en Ajustes › Hooks.');
  $('t-limits').textContent=T('Funciones que todavía no están en Windows: control remoto del ratón y teclado, apps abiertas, límites de uso, actividad de ChatGPT, USB y Bluetooth.');
  $('ver').textContent=T('Versión')+' '+st.version;$('quit').textContent=T('Cerrar NCI Dock');$('quit').onclick=()=>api('/api/quit',{});
  const apk=$('apk');apk.replaceChildren();
  if(st.apkQR){const d=document.createElement('div');d.className='qr';d.innerHTML=st.apkQR;apk.append(d);const p=document.createElement('p');p.textContent=T('Escanea este código con la cámara del teléfono, descarga el archivo y ábrelo. Si Android lo pide, permite instalar desde esa fuente.');apk.append(p)}
  else{const p=document.createElement('p');p.textContent=T('Descarga el archivo .apk de la última versión desde la página de descargas del proyecto y ábrelo en el teléfono.');apk.append(p)}
  const pb=$('pairbox');pb.replaceChildren();
  if(st.paired){const p=document.createElement('p');p.className=st.paired.trusted?'ok':'warn';
    p.textContent=T('Teléfono emparejado: ')+st.paired.name+' · '+T(st.connected?'Conectado ahora':'Sin conexión ahora');pb.append(p);
    if(st.paired.until){const q=document.createElement('p');q.className='mut';q.textContent=T('Permiso válido hasta: ')+new Date(st.paired.until*1000).toLocaleString();pb.append(q)}
    pb.append(btn('Autorizar 5 días más',async()=>{await api('/api/authorize',{});render()},'p'),btn('Bloquear el teléfono ahora',async()=>{await api('/api/lock',{});render()}),btn('Olvidar el teléfono',async()=>{await api('/api/revoke',{});shown=null;render()}))}
  else{const p=document.createElement('p');p.className='mut';p.textContent=T('Sin teléfono emparejado.');pb.append(p)}
  if(!st.paired||shown){pb.append(btn('Mostrar el código',showCode,'p'))}
  if(shown){const d=document.createElement('div');d.className='qr';d.innerHTML=shown.svg;const c=document.createElement('p');c.append(T('Código manual:')+' ');const k=document.createElement('code');k.textContent=shown.code;c.append(k);
    const m=document.createElement('p');m.className='mut';m.textContent=T('Dirección del equipo:')+' '+st.ips.join(', ')+':'+st.port+' · '+T('Válido 5 minutos y 5 intentos. Funciona solo en la red local.');pb.append(d,c,m)}
  const hk=$('hooks');hk.replaceChildren();
  for(const [a,name] of [['claude','Claude Code'],['codex','Codex']]){const on=st.hooks[a];
    hk.append(btn(on?(a==='claude'?'Claude Code: quitar hooks':'Codex: quitar hooks'):(a==='claude'?'Claude Code: instalar hooks':'Codex: instalar hooks'),async()=>{const r=await api('/api/hooks',{agent:a,on:!on});if(r.error)alert(r.error);render()},on?'':'p'))}
  const se=$('settings');se.replaceChildren();const s=st.settings;
  const sw=(k,l,v)=>se.append(box(l,v,async x=>{await api('/api/settings',{key:k,value:x});render()}));
  sw('claudeDockDecisions','Responder a Claude desde el dock',s.claudeDockDecisions);sw('codexHold','Retener los avisos de Codex para decidirlos en el dock',s.codexHold);
  sw('powerAllowed','Permitir suspender, reiniciar y apagar el equipo desde el teléfono',s.powerAllowed);sw('autostart','Abrir NCI Dock al iniciar sesión en Windows',st.autostart);
  if(st.updateConfigured){sw('updateChecks','Buscar actualizaciones automáticamente',s.updateChecks)}
  const u=$('upd');u.replaceChildren();
  if(st.updateConfigured){u.append(btn('Buscar actualizaciones ahora',async()=>{await api('/api/update/check',{});render()}));
    if(st.newer){const p=document.createElement('p');p.className='ok';p.textContent=T('Hay una versión nueva: ')+st.newer.version;u.append(p,btn('Descargar',async()=>{await api('/api/update/download',{});render()},'p'))}
    if(st.updateStatus){const p=document.createElement('p');p.className='mut';p.textContent=st.updateStatus;u.append(p)}}
  else{const p=document.createElement('p');p.className='mut';p.textContent=T('Esta compilación no tiene una dirección de actualizaciones.');u.append(p)}
}
async function showCode(){shown=await api('/api/pair/new',{});render()}
render();setInterval(()=>{if(!document.hidden)render()},4000);
</script></body></html>`
