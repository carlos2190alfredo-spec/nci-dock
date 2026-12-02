#!/usr/bin/env python3
"""Genera los bocetos de las tres direcciones (800x360 dp, datos de DEMOSTRACIÓN)."""
import math, pathlib
OUT = pathlib.Path(__file__).parent

def ring(cx, cy, r, pct, color, w=7, track="rgba(255,255,255,.07)", start=135, span=270):
    def pt(a):
        a = math.radians(a); return cx + r*math.cos(a), cy + r*math.sin(a)
    def arc(a0, a1):
        x0,y0 = pt(a0); x1,y1 = pt(a1)
        return f"M{x0:.1f} {y0:.1f} A{r} {r} 0 {1 if a1-a0>180 else 0} 1 {x1:.1f} {y1:.1f}"
    return (f'<path d="{arc(start,start+span)}" fill="none" stroke="{track}" stroke-width="{w}" stroke-linecap="round"/>'
            f'<path d="{arc(start,start+span*pct/100)}" fill="none" stroke="{color}" stroke-width="{w}" stroke-linecap="round"/>')

CPU=[18,22,19,31,28,44,39,26,23,21,35,52,41,30,24,27,23]
NET=[4,6,5,9,22,31,18,12,8,7,14,40,26,15,11,9,12]
def spark(vals, w, h, color, fill=True, mx=None):
    mx = mx or max(vals)*1.15
    pts=[(i*w/(len(vals)-1), h - v/mx*h) for i,v in enumerate(vals)]
    line="M"+" L".join(f"{x:.1f} {y:.1f}" for x,y in pts)
    gid="g"+color[1:]+str(w)
    area=f'<defs><linearGradient id="{gid}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{color}" stop-opacity=".35"/><stop offset="1" stop-color="{color}" stop-opacity="0"/></linearGradient></defs><path d="{line} L{w} {h} L0 {h}Z" fill="url(#{gid})"/>' if fill else ""
    return f'<svg width="{w}" height="{h}" style="overflow:visible">{area}<path d="{line}" fill="none" stroke="{color}" stroke-width="2" stroke-linejoin="round"/></svg>'

PREV='<svg viewBox="0 0 24 24" width="20" height="20" fill="currentColor"><path d="M6 5h2v14H6zM20 5v14L9 12z"/></svg>'
NEXT='<svg viewBox="0 0 24 24" width="20" height="20" fill="currentColor"><path d="M16 5h2v14h-2zM4 5l11 7-11 7z"/></svg>'
PAUSE='<svg viewBox="0 0 24 24" width="22" height="22" fill="currentColor"><path d="M7 5h4v14H7zM13 5h4v14h-4z"/></svg>'

def page(name, font, css, body):
    (OUT/f"{name}.html").write_text(f'''<!doctype html><meta charset="utf-8"><link href="https://fonts.googleapis.com/css2?{font}&display=block" rel="stylesheet">
<style>*{{margin:0;padding:0;box-sizing:border-box}}html,body{{width:800px;height:360px;overflow:hidden;-webkit-font-smoothing:antialiased}}
.a{{position:absolute}}.row{{display:flex;align-items:center}}.demo{{position:absolute;right:8px;bottom:3px;font-size:8px;letter-spacing:.12em;opacity:.45}}{css}</style><body>{body}<div class="demo">DEMOSTRACIÓN · DATOS DE EJEMPLO</div>''')

# ───────── A · ÓRBITA ─────────
rings = ring(125,125,116,23,"#4DE8FF",8)+ring(125,125,101,61,"#9C8CFF",8)+ring(125,125,86,76,"#63F0B0",8)
stars="".join(f'<circle cx="{(i*137)%800}" cy="{(i*71)%360}" r="{0.5+(i%3)*0.35}" fill="#BFD4FF" opacity="{0.12+(i%5)*0.07}"/>' for i in range(90))
orbit_agents=""
for y,ag,proj,st,col,hot in [(62,"CODEX","nci-site","Pide permiso","#FFC45C",True),(128,"CLAUDE","diarqpanama","Trabajando","#4DE8FF",False),(194,"CLAUDE","vizion-tattoo","Finalizado","#8A93B8",False)]:
    orbit_agents+=f'<div class="a sat {"hot" if hot else ""}" style="top:{y}px"><i style="background:{col};box-shadow:0 0 10px {col}"></i><div><small>{ag}</small><b>{proj}</b><em style="color:{col}">{st}</em></div></div>'
page("A-orbita","family=Sora:wght@200;300;500;600;700",
'''body{background:radial-gradient(420px 300px at 50% 48%,#141C45 0%,#080C22 55%,#03050F 100%);color:#EAF0FF;font-family:Sora}
.sat{left:16px;width:214px;height:58px;display:flex;gap:10px;align-items:center;padding:0 12px;border-radius:29px;background:linear-gradient(90deg,rgba(120,140,255,.10),rgba(120,140,255,.02));border:1px solid rgba(150,170,255,.14)}
.sat.hot{border-color:rgba(255,196,92,.65);background:linear-gradient(90deg,rgba(255,196,92,.18),rgba(255,196,92,.03))}
.sat i{width:10px;height:10px;border-radius:9px;flex:none}.sat small{font-size:9px;letter-spacing:.2em;color:#8E9AC8;display:block}.sat b{font-size:15px;font-weight:600;display:block;line-height:18px}.sat em{font-style:normal;font-size:11px}
.lab{font-size:9px;letter-spacing:.24em;color:#7C88B6}.btn{width:44px;height:44px;border-radius:50%;display:grid;place-items:center;border:1px solid rgba(150,170,255,.22);color:#DCE4FF}
.leg{display:flex;gap:5px;align-items:center;font-size:10px;color:#9AA5CF}.leg s{width:7px;height:7px;border-radius:7px}''',
f'''<svg class="a" width="800" height="360">{stars}<ellipse cx="400" cy="172" rx="205" ry="132" fill="none" stroke="rgba(150,170,255,.10)" stroke-dasharray="2 5"/></svg>
<div class="a row lab" style="left:20px;top:18px;gap:8px"><b style="color:#4DE8FF;font-size:13px">NCI</b>ÓRBITA · MACBOOK EN LÍNEA</div>
<div class="a lab" style="right:22px;top:20px;color:#FFC45C">● 1 DECISIÓN</div>
{orbit_agents}
<svg class="a" style="left:275px;top:42px" width="250" height="250">{rings}</svg>
<div class="a" style="left:275px;width:250px;top:112px;text-align:center"><div style="font-size:54px;font-weight:200;letter-spacing:-2px;line-height:58px">21:29</div><div style="font-size:12px;color:#9AA5CF">lun 30 nov · 26°</div><div class="lab" style="margin-top:8px;color:#FFC45C">CODEX ESPERA</div></div>
<div class="a row" style="left:285px;width:230px;top:300px;justify-content:space-between"><span class="leg"><s style="background:#4DE8FF"></s>CPU 23%</span><span class="leg"><s style="background:#9C8CFF"></s>RAM 61%</span><span class="leg"><s style="background:#63F0B0"></s>BAT 76%</span></div>
<div class="a" style="right:18px;top:54px;width:212px;text-align:center">
 <svg width="124" height="124">{ring(62,62,58,42,"#9C8CFF",4,start=-90,span=359.9)}<defs><radialGradient id="alb" cx=".35" cy=".3"><stop offset="0" stop-color="#8FE9FF"/><stop offset=".55" stop-color="#5B4BD6"/><stop offset="1" stop-color="#150F3A"/></radialGradient></defs><circle cx="62" cy="62" r="48" fill="url(#alb)"/><circle cx="62" cy="62" r="9" fill="#0A0F2A"/></svg>
 <div style="font-size:14px;font-weight:600;margin-top:4px">Canción de ejemplo</div><div style="font-size:11px;color:#9AA5CF">Artista · Música</div>
 <div class="row" style="justify-content:center;gap:12px;margin-top:10px"><span class="btn">{PREV}</span><span class="btn" style="width:52px;height:52px;background:#4DE8FF;color:#04121C;border:0">{PAUSE}</span><span class="btn">{NEXT}</span></div></div>
<div class="a row" style="left:18px;top:264px;width:214px;gap:10px"><div style="font-size:26px;font-weight:300">18:19</div><div class="lab">ENFOQUE</div></div>
<div class="a row" style="left:0;width:800px;bottom:12px;justify-content:center;gap:7px">''' + "".join(f'<s style="width:{22 if i==0 else 6}px;height:6px;border-radius:6px;background:{"#4DE8FF" if i==0 else "rgba(255,255,255,.2)"}"></s>' for i in range(5)) + '</div>')

# ───────── B · CRISTAL ─────────
def ico(d): return f'<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="{d}"/></svg>'
NAV=[("Inicio","M3 11l9-7 9 7v9h-6v-6H9v6H3z"),("Agentes","M12 3l2.5 6.5L21 12l-6.5 2.5L12 21l-2.5-6.5L3 12l6.500-2.500z"),("Sistema","M3 12h4l3 7 4-14 3 7h4"),("Media","M9 18V6l11-2v12M9 18a3 3 0 11-6 0 3 3 0 016 0zM20 16a3 3 0 11-6 0 3 3 0 016 0z"),("Mandos","M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z"),("Enfoque","M12 7v5l3 2M12 3a9 9 0 100 18 9 9 0 000-18z")]
dock="".join(f'<span class="nv {"on" if i==0 else ""}">{ico(d)}{f"<b>{n}</b>" if i==0 else ""}</span>' for i,(n,d) in enumerate(NAV))
page("B-cristal","family=Manrope:wght@200;300;500;600;700;800",
'''body{background:radial-gradient(360px 260px at 8% -5%,rgba(48,196,214,.42),transparent 70%),radial-gradient(420px 300px at 92% 8%,rgba(108,86,232,.46),transparent 70%),radial-gradient(380px 220px at 62% 115%,rgba(208,82,160,.28),transparent 70%),#090B16;color:#F4F6FF;font-family:Manrope}
.g{position:absolute;border-radius:22px;background:linear-gradient(165deg,rgba(255,255,255,.115),rgba(255,255,255,.045));border:1px solid rgba(255,255,255,.10);border-top-color:rgba(255,255,255,.30);box-shadow:0 14px 30px rgba(0,0,0,.30);padding:13px 15px}
.k{font-size:11px;font-weight:700;color:rgba(244,246,255,.58)}.nv{height:34px;min-width:44px;padding:0 12px;border-radius:17px;display:flex;align-items:center;justify-content:center;gap:7px;color:rgba(255,255,255,.62);font-size:12px}.nv.on{background:#F4F6FF;color:#10142A}
.chip{font-size:10px;font-weight:800;padding:3px 8px;border-radius:8px;background:rgba(255,255,255,.13)}.btn{height:44px;border-radius:14px;display:grid;place-items:center;font-size:14px;font-weight:700}''',
f'''<div class="g" style="left:12px;top:12px;width:208px;height:136px"><div style="font-size:52px;font-weight:200;line-height:54px;letter-spacing:-2px">21:29</div><div class="k">Lunes 30 de noviembre</div><div class="row" style="gap:8px;margin-top:12px"><span style="width:26px;height:26px;border-radius:50%;background:radial-gradient(circle at 35% 35%,#FFE9A8,#FF9F5A)"></span><b style="font-size:20px">26°</b><span class="k">Llovizna · Panamá</span></div></div>
<div class="g" style="left:12px;top:156px;width:208px;height:146px"><div class="row" style="justify-content:space-between"><span class="k">MacBook Pro</span><span class="k" style="color:#8EF0C8">● ahora</span></div><div class="row" style="justify-content:space-between;margin-top:4px"><div><b style="font-size:28px;font-weight:800">23<small style="font-size:13px">%</small></b><div class="k">CPU</div></div>{spark(CPU,104,40,"#8FD8FF",mx=70)}</div>
<div class="row" style="justify-content:space-between;margin-top:8px"><div><b style="font-size:17px">61%</b><div class="k">Memoria</div></div><div><b style="font-size:17px">76%</b><div class="k">Batería ⚡</div></div><div><b style="font-size:17px">↓12<small style="font-size:10px"> MB/s</small></b><div class="k">Red</div></div></div></div>
<div class="g" style="left:228px;top:12px;width:334px;height:290px;border-color:rgba(255,198,110,.55);background:linear-gradient(165deg,rgba(255,190,100,.17),rgba(255,255,255,.05))">
<div class="row" style="gap:8px"><span class="chip" style="color:#C9D2FF">CODEX</span><span style="font-size:13px;font-weight:700;color:#FFCE80">Permiso solicitado</span><span class="k" style="margin-left:auto">40 s</span></div>
<div style="font-size:30px;font-weight:800;margin-top:8px;letter-spacing:-.5px">nci-site</div><div class="k" style="font-size:13px">Ejecutar comando</div>
<div style="margin-top:8px;padding:11px 12px;border-radius:13px;background:rgba(6,8,20,.55);font:500 15px ui-monospace,Menlo">npm run build</div>
<div class="row" style="gap:8px;margin-top:14px"><div class="btn" style="flex:1;background:rgba(255,255,255,.10);color:#FF9C9C">Rechazar</div><div class="btn" style="flex:1.5;background:#F4F6FF;color:#10142A">Aprobar…</div><div class="btn" style="width:64px;background:rgba(255,255,255,.10)">Abrir</div></div>
<div class="row" style="gap:8px;margin-top:14px"><span class="chip" style="color:#FFC3A3">CLAUDE</span><b style="font-size:13px">diarqpanama</b><span class="k" style="margin-left:auto;color:#8FD8FF">Trabajando</span></div></div>
<div class="g" style="left:570px;top:12px;width:218px;height:186px;padding:12px"><div class="row" style="gap:10px"><span style="width:62px;height:62px;border-radius:16px;flex:none;background:radial-gradient(circle at 30% 25%,#FFD2A8,transparent 55%),linear-gradient(135deg,#E35C9C,#4B3FC4)"></span><div style="min-width:0"><div style="font-size:14px;font-weight:800;line-height:17px">Canción de ejemplo</div><div class="k">Artista · Música</div></div></div>
<div style="height:4px;border-radius:4px;background:rgba(255,255,255,.16);margin-top:14px"><div style="width:42%;height:4px;border-radius:4px;background:#F4F6FF"></div></div><div class="row k" style="justify-content:space-between;margin-top:4px;font-size:9px"><span>1:32</span><span>3:40</span></div>
<div class="row" style="justify-content:space-around;margin-top:6px"><span class="btn" style="width:48px">{PREV}</span><span class="btn" style="width:52px;border-radius:26px;height:52px;background:#F4F6FF;color:#10142A">{PAUSE}</span><span class="btn" style="width:48px">{NEXT}</span></div></div>
<div class="g row" style="left:570px;top:206px;width:218px;height:96px;gap:12px"><svg width="66" height="66">{ring(33,33,28,74,"#8FD8FF",6,start=-90,span=359.9)}</svg><div><div style="font-size:26px;font-weight:300">18:19</div><div class="k">Enfoque · Siri</div></div></div>
<div class="a row" style="left:50%;transform:translateX(-50%);bottom:9px;height:42px;padding:0 4px;gap:2px;border-radius:21px;background:rgba(14,17,34,.82);border:1px solid rgba(255,255,255,.14);white-space:nowrap">{dock}</div>''')

# ───────── C · TELEMETRÍA ─────────
rail="".join(f'<div class="r {"on" if i==0 else ""}">{ico(d)}<span>{ {"Agentes":"AGENTES","Sistema":"SISTEMA","Enfoque":"ENFOQUE"}.get(n,n.upper()) }</span></div>' for i,(n,d) in enumerate(NAV))
bars="".join(f'<s style="flex:1;height:10px;background:{"#3DFFA8" if i<13 else "#1F3A33"}"></s>' for i in range(32))
cores="".join(f'<s style="width:9px;height:26px;background:linear-gradient(to top,#3DFFA8 {v}%,#12241F {v}%)"></s>' for v in [62,18,44,12,30,9,22,7,51,15,26,8])
page("C-telemetria","family=Chakra+Petch:wght@300;500;600;700&family=JetBrains+Mono:wght@300;400;600",
'''body{background:#030706;background-image:linear-gradient(rgba(61,255,168,.045) 1px,transparent 1px),linear-gradient(90deg,rgba(61,255,168,.045) 1px,transparent 1px);background-size:20px 20px;color:#DDF7EC;font-family:"Chakra Petch"}
.m{font-family:"JetBrains Mono"}.p{position:absolute;background:#07100D;border:1px solid #17332A;clip-path:polygon(0 0,calc(100% - 12px) 0,100% 12px,100% 100%,12px 100%,0 calc(100% - 12px));padding:9px 11px}
.h{font-size:10px;letter-spacing:.2em;color:#5E9C85;display:flex;justify-content:space-between}.rail{position:absolute;left:0;top:0;width:58px;height:360px;border-right:1px solid #17332A;background:#050B09}.r{height:60px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:3px;color:#4F7D6D;font-size:8px;letter-spacing:.1em}.r.on{color:#3DFFA8;background:#0C1D17;box-shadow:inset 3px 0 #3DFFA8}
.tr{display:grid;grid-template-columns:58px 1fr 74px;align-items:center;height:30px;border-top:1px solid #12261F;font-size:13px}.btn{height:44px;display:grid;place-items:center;font-weight:700;font-size:13px;letter-spacing:.12em;border:1px solid #28513F;clip-path:polygon(8px 0,100% 0,100% calc(100% - 8px),calc(100% - 8px) 100%,0 100%,0 8px)}''',
f'''<div class="rail">{rail}</div>
<div class="p" style="left:66px;top:8px;width:462px;height:158px;border-color:#9A6A12;background:#120E04"><div class="h" style="color:#FFB627"><span>▲ DECISIÓN 01/01 · CODEX</span><span class="m">T+00:40</span></div>
<div class="row" style="justify-content:space-between;margin-top:3px"><b style="font-size:24px;font-weight:700;letter-spacing:.02em">nci-site</b><span class="h">EJECUTAR COMANDO</span></div>
<div class="m" style="font-size:14px;margin-top:4px;padding:7px 9px;background:#000;border-left:3px solid #FFB627">$ npm run build</div>
<div class="row" style="gap:7px;margin-top:9px"><div class="btn" style="flex:1;color:#FF6B6B;border-color:#6A2A2A">RECHAZAR</div><div class="btn" style="flex:1.6;background:#FFB627;color:#150E00;border:0">APROBAR…</div><div class="btn" style="flex:.8">ABRIR</div></div></div>
<div class="p" style="left:66px;top:172px;width:462px;height:62px;padding-top:2px;padding-bottom:0"><div class="tr" style="border:0"><span class="h">CLAUDE</span><b>diarqpanama</b><span class="m" style="color:#3DFFA8;font-size:11px">● ACTIVO</span></div><div class="tr"><span class="h">CLAUDE</span><b>vizion-tattoo</b><span class="m" style="color:#5E9C85;font-size:11px">✓ LISTO</span></div></div>
<div class="p" style="left:66px;top:240px;width:228px;height:112px"><div class="h"><span>CPU</span><span>12 NÚCLEOS</span></div><div class="row" style="gap:10px;margin-top:2px"><b class="m" style="font-size:30px;font-weight:300">23<small style="font-size:13px">%</small></b>{spark(CPU,112,34,"#3DFFA8",mx=70)}</div><div class="row" style="gap:5px;margin-top:7px">{cores}</div></div>
<div class="p" style="left:300px;top:240px;width:228px;height:112px"><div class="h"><span>RED</span><span class="m">↓12.4 ↑1.1</span></div><div style="margin-top:6px">{spark(NET,204,30,"#46C8FF",mx=48)}</div><div class="row m" style="justify-content:space-between;margin-top:8px;font-size:15px"><span><small class="h">RAM</small>61%</span><span><small class="h">BAT</small>76⚡</span><span><small class="h">SSD</small>212G</span></div></div>
<div class="p" style="left:534px;top:8px;width:258px;height:92px"><div class="h"><span>LUN 30 NOV</span><span>PTY 26° LLOVIZNA</span></div><div class="m" style="font-size:52px;font-weight:300;line-height:60px;letter-spacing:-1px">21:29<small style="font-size:16px;color:#5E9C85">:07</small></div></div>
<div class="p" style="left:534px;top:106px;width:258px;height:160px"><div class="h"><span>MÚSICA</span><span style="color:#3DFFA8">▶ REPRODUCIENDO</span></div><div style="font-size:16px;font-weight:700;margin-top:5px">Canción de ejemplo</div><div class="h" style="justify-content:flex-start">ARTISTA DE EJEMPLO</div><div class="row" style="gap:2.5px;height:14px;margin-top:10px">{bars}</div><div class="row h m" style="justify-content:space-between;margin-top:3px"><span>1:32</span><span>3:40</span></div>
<div class="row" style="gap:7px;margin-top:8px"><div class="btn" style="flex:1">{PREV}</div><div class="btn" style="flex:1.3;background:#3DFFA8;color:#02130B;border:0">{PAUSE}</div><div class="btn" style="flex:1">{NEXT}</div></div></div>
<div class="p row" style="left:534px;top:272px;width:258px;height:80px;justify-content:space-between"><div><div class="h">ENFOQUE · SIRI</div><div class="m" style="font-size:32px;font-weight:300">18:19</div></div><div class="btn" style="width:68px">PAUSA</div></div>''')
print("ok")
