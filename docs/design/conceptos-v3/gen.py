#!/usr/bin/env python3
"""Bocetos de las tres direcciones de la versión 3 del sistema visual (800x360 dp, datos de DEMOSTRACIÓN).
Sin recursos externos: tipografía del sistema como sustituto de Manrope."""
import pathlib
OUT = pathlib.Path(__file__).parent
CPU=[18,22,19,31,28,44,39,26,23,21,35,52,41,30,24,27,23]

def spark(vals,w,h,color,mx=60):
    pts=[(i*w/(len(vals)-1), h-v/mx*h) for i,v in enumerate(vals)]
    line="M"+" L".join(f"{x:.1f} {y:.1f}" for x,y in pts)
    gid="g"+color[1:]
    return (f'<svg width="{w}" height="{h}" style="overflow:visible"><defs><linearGradient id="{gid}" x1="0" y1="0" x2="0" y2="1">'
            f'<stop offset="0" stop-color="{color}" stop-opacity=".32"/><stop offset="1" stop-color="{color}" stop-opacity="0"/></linearGradient></defs>'
            f'<path d="{line} L{w} {h} L0 {h}Z" fill="url(#{gid})"/><path d="{line}" fill="none" stroke="{color}" stroke-width="1.8" stroke-linejoin="round"/></svg>')

ICONS = ["M3 11 L12 4 L21 11 V20 H15 V14 H9 V20 H3 Z","M12 3 L14.5 9.5 L21 12 L14.5 14.5 L12 21 L9.5 14.5 L3 12 L9.5 9.5 Z",
         "M5 5 H19 V19 H5 Z M5 9 H19","M6 3 L19 14 H12.500 L9.500 20.500 Z","M6 17 V11 A6 6 0 0 1 18 11 V17 L20 18.500 H4 Z M10 21 H14",
         "M3 12 H7 L10 19 L14 5 L17 12 H21","M4 4 H10 V10 H4 Z M14 4 H20 V10 H14 Z M4 14 H10 V20 H4 Z M14 14 H20 V20 H14 Z"]
def ico(d,c,s=18): return f'<svg viewBox="0 0 24 24" width="{s}" height="{s}" fill="none" stroke="{c}" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="{d}"/></svg>'

BASE = """*{margin:0;padding:0;box-sizing:border-box}html,body{width:800px;height:360px;overflow:hidden;-webkit-font-smoothing:antialiased;
font-family:-apple-system,'SF Pro Display','Helvetica Neue',sans-serif;color:#F4F6FF}.a{position:absolute}.row{display:flex;align-items:center}
.demo{position:absolute;right:10px;top:4px;font-size:7px;letter-spacing:.14em;opacity:.4}.m{font-family:ui-monospace,Menlo,monospace}"""

def page(name, css, body):
    (OUT/f"{name}.html").write_text(f'<!doctype html><meta charset="utf-8"><style>{BASE}{css}</style><body>{body}<div class="demo">DEMOSTRACIÓN</div>')

# ── A · OBSIDIANA: negro profundo, superficies sólidas, filo de luz y un solo acento ──
nav = "".join(f'<div class="n {"on" if i==0 else ""}">{ico(d, "#0A0B0F" if i==0 else "#7D8296")}{"<b>Inicio</b>" if i==0 else ""}</div>' for i,d in enumerate(ICONS))
page("A-obsidiana", """body{background:radial-gradient(120% 90% at 50% -20%,#14161E 0,#050507 60%)}
.p{position:absolute;border-radius:20px;background:linear-gradient(180deg,#121319,#0C0D11);box-shadow:inset 0 1px 0 rgba(255,255,255,.09),0 0 0 1px rgba(255,255,255,.05)}
.l{font-size:10px;letter-spacing:.16em;color:#7D8296;font-weight:600}.nav{left:250px;top:314px;height:38px;border-radius:19px;background:#0E0F14;box-shadow:0 0 0 1px rgba(255,255,255,.06);padding:3px;gap:2px}
.n{height:32px;min-width:38px;border-radius:16px;display:flex;align-items:center;justify-content:center;gap:6px;padding:0 10px}.n.on{background:#9BE3FF;color:#0A0B0F;font-size:12px}""",
f"""<div class="p" style="left:10px;top:10px;width:200px;height:120px;padding:14px"><div class="l">LUN 30 NOV</div><div style="font-size:54px;font-weight:200;letter-spacing:-2px;line-height:62px">23:13</div><div style="font-size:12px;color:#B9BED3">25° · Llovizna · Panamá</div></div>
<div class="p" style="left:10px;top:138px;width:200px;height:166px;padding:14px"><div class="l">MACBOOK</div><div class="row" style="gap:8px;margin-top:8px"><b style="font-size:34px;font-weight:300">23<small style="font-size:14px;color:#7D8296">%</small></b>{spark(CPU,96,30,"#9BE3FF")}</div>
<div class="row" style="justify-content:space-between;margin-top:22px;font-size:15px;font-weight:600"><span>61%<br><small class="l">RAM</small></span><span>76%<br><small class="l">BAT</small></span><span>12.4<br><small class="l">MB/S</small></span></div></div>
<div class="p" style="left:218px;top:10px;width:364px;height:294px;padding:16px;box-shadow:inset 0 1px 0 rgba(255,198,110,.35),0 0 0 1px rgba(255,198,110,.35),0 18px 40px -20px rgba(255,170,60,.45)">
<div class="row" style="gap:8px"><span class="l" style="color:#FFC66E">● PERMISO · CODEX</span><span class="l" style="margin-left:auto">40 S</span></div>
<div style="font-size:30px;font-weight:700;margin-top:10px">nci-site</div><div style="font-size:14px;color:#B9BED3;margin-top:4px">Ejecutar comando</div>
<div class="m" style="margin-top:14px;padding:12px 14px;border-radius:12px;background:#000;font-size:16px;box-shadow:inset 0 0 0 1px rgba(255,255,255,.06)">npm run build</div>
<div class="row" style="gap:8px;position:absolute;left:16px;right:16px;bottom:16px"><div style="flex:1;height:48px;border-radius:14px;display:grid;place-items:center;color:#FF9494;font-weight:700;box-shadow:inset 0 0 0 1px #3B1C22">Rechazar</div><div style="flex:1.4;height:48px;border-radius:14px;display:grid;place-items:center;background:#FFC66E;color:#1A1205;font-weight:800">Permitir</div></div></div>
<div class="p" style="left:590px;top:10px;width:200px;height:142px;padding:14px"><div class="l">MÚSICA</div><div style="font-size:15px;font-weight:700;margin-top:8px">Canción de ejemplo</div><div style="font-size:12px;color:#7D8296">Artista de ejemplo</div>
<div class="row" style="justify-content:space-around;margin-top:16px"><span style="color:#B9BED3">⏮</span><span style="width:44px;height:44px;border-radius:22px;background:#F4F6FF;color:#000;display:grid;place-items:center">❚❚</span><span style="color:#B9BED3">⏭</span></div></div>
<div class="p" style="left:590px;top:160px;width:200px;height:144px;padding:14px"><div class="l">LÍMITES</div>
{"".join(f'<div class="row" style="justify-content:space-between;font-size:12px;margin-top:9px"><span>{n}</span><b>{v}%</b></div><div style="height:3px;border-radius:2px;background:#1C1E26;margin-top:4px"><div style="width:{v}%;height:3px;border-radius:2px;background:{c}"></div></div>' for n,v,c in [("Claude · 5 h",42,"#9BE3FF"),("Claude · semana",73,"#FFC66E"),("Codex · 5 h",17,"#9BE3FF")])}</div>
<div class="a row" style="left:14px;top:322px;gap:6px;font-size:11px;font-weight:700;color:#8EF0C8"><span style="width:7px;height:7px;border-radius:4px;background:#8EF0C8"></span>Wi‑Fi</div>
<div class="a row nav">{nav}</div>""")

# ── B · PRISMA: el cristal madura — aurora más profunda, filo especular, halo de estado, barra con indicador de luz ──
navb = "".join(f'<div class="n {"on" if i==0 else ""}">{ico(d, "#06121A" if i==0 else "#B9BED3")}{"<b>Inicio</b>" if i==0 else ""}</div>' for i,d in enumerate(ICONS))
page("B-prisma", """body{background:#07080F}
.au{position:absolute;inset:0;background:radial-gradient(42% 70% at 6% -6%,rgba(48,196,214,.50),transparent 70%),radial-gradient(48% 80% at 96% 4%,rgba(108,86,232,.55),transparent 70%),radial-gradient(44% 70% at 60% 120%,rgba(208,82,160,.32),transparent 70%)}
.p{position:absolute;border-radius:22px;background:linear-gradient(160deg,rgba(255,255,255,.12),rgba(255,255,255,.035) 55%,rgba(255,255,255,.06));box-shadow:inset 0 0 0 1px rgba(255,255,255,.10),0 10px 30px -12px rgba(0,0,0,.6)}
.p:before{content:"";position:absolute;left:18%;right:18%;top:0;height:1px;background:linear-gradient(90deg,transparent,rgba(255,255,255,.75),transparent)}
.l{font-size:11px;color:#B9BED3;font-weight:700}.nav{left:236px;top:312px;height:42px;border-radius:21px;background:rgba(23,26,42,.78);box-shadow:inset 0 0 0 1px rgba(255,255,255,.10);padding:3px;gap:2px}
.n{height:36px;min-width:40px;border-radius:18px;display:flex;align-items:center;justify-content:center;gap:6px;padding:0 10px}.n.on{background:linear-gradient(135deg,#BDEBFF,#8FD8FF);color:#06121A;font-size:12px;box-shadow:0 0 18px rgba(143,216,255,.55)}""",
f"""<div class="au"></div>
<div class="p" style="left:10px;top:10px;width:200px;height:120px;padding:14px"><div style="font-size:50px;font-weight:200;letter-spacing:-1.5px;line-height:56px">23:13</div><div class="l">Lun. 30 de noviembre</div><div class="row" style="gap:6px;margin-top:8px;font-size:13px"><span style="width:14px;height:14px;border-radius:7px;background:linear-gradient(135deg,#DCE4FF,#6F7BC4)"></span><b>25°</b><span style="color:#B9BED3">Llovizna</span></div></div>
<div class="p" style="left:10px;top:138px;width:200px;height:166px;padding:14px"><div class="row"><span class="l">MacBook</span><span style="margin-left:auto;font-size:11px;color:#8EF0C8;font-weight:700">● ahora</span></div>
<div class="row" style="gap:8px;margin-top:6px"><svg width="58" height="58"><circle cx="29" cy="29" r="24" stroke="rgba(255,255,255,.08)" stroke-width="6" fill="none"/><circle cx="29" cy="29" r="24" stroke="#8FD8FF" stroke-width="6" fill="none" stroke-linecap="round" stroke-dasharray="34.7 150.8" transform="rotate(-90 29 29)"/><text x="29" y="34" text-anchor="middle" fill="#F4F6FF" font-size="15" font-weight="800">23%</text></svg>{spark(CPU,104,34,"#8FD8FF")}</div>
<div class="row" style="justify-content:space-between;margin-top:14px;font-size:15px;font-weight:800"><span>61%<br><small class="l" style="font-weight:600">Memoria</small></span><span>76%<br><small class="l" style="font-weight:600">Batería</small></span><span>↓12.4<br><small class="l" style="font-weight:600">MB/s</small></span></div></div>
<div class="p" style="left:218px;top:10px;width:364px;height:294px;padding:16px;background:linear-gradient(160deg,rgba(255,198,110,.20),rgba(255,255,255,.04) 60%);box-shadow:inset 0 0 0 1px rgba(255,198,110,.55),0 0 34px -6px rgba(255,170,60,.40)">
<div class="row" style="gap:8px"><span style="font-size:10px;font-weight:800;letter-spacing:.08em;padding:3px 8px;border-radius:8px;background:rgba(255,255,255,.10);color:#C9D2FF">CODEX</span><span style="color:#FFC66E;font-weight:800;font-size:14px">! Permiso solicitado</span><span class="l" style="margin-left:auto;font-weight:500">hace 40 s</span></div>
<div style="font-size:30px;font-weight:800;margin-top:10px">nci-site</div><div style="font-size:14px;color:#B9BED3;margin-top:2px">Ejecutar comando</div>
<div class="m" style="margin-top:12px;padding:12px 14px;border-radius:14px;background:rgba(6,8,15,.7);font-size:16px;box-shadow:inset 0 0 0 1px rgba(255,255,255,.07)">npm run build</div>
<div class="row" style="gap:8px;position:absolute;left:16px;right:16px;bottom:16px"><div style="flex:1;height:48px;border-radius:15px;display:grid;place-items:center;color:#FF9494;font-weight:800;background:rgba(255,148,148,.10);box-shadow:inset 0 0 0 1px rgba(255,148,148,.35)">Rechazar</div><div style="flex:1.4;height:48px;border-radius:15px;display:grid;place-items:center;background:linear-gradient(180deg,#FFD58F,#FFB84D);color:#1A1205;font-weight:800;box-shadow:0 8px 22px -8px rgba(255,180,77,.8)">Permitir</div></div></div>
<div class="p" style="left:590px;top:10px;width:200px;height:142px;padding:14px"><div class="row" style="gap:9px"><span style="width:40px;height:40px;border-radius:12px;background:linear-gradient(135deg,#8FD8FF,#6B4BD8);box-shadow:0 6px 16px -6px #6B4BD8"></span><div><div style="font-size:14px;font-weight:800">Canción de ejemplo</div><div style="font-size:12px;color:#8A90A8">Artista de ejemplo</div></div></div>
<div class="row" style="justify-content:space-around;margin-top:20px"><span style="width:40px;height:40px;border-radius:20px;background:rgba(255,255,255,.08);display:grid;place-items:center">⏮</span><span style="width:48px;height:48px;border-radius:24px;background:#F4F6FF;color:#000;display:grid;place-items:center;box-shadow:0 0 22px rgba(255,255,255,.35)">❚❚</span><span style="width:40px;height:40px;border-radius:20px;background:rgba(255,255,255,.08);display:grid;place-items:center">⏭</span></div></div>
<div class="p" style="left:590px;top:160px;width:200px;height:144px;padding:14px"><span class="l">Límites</span>
{"".join(f'<div class="row" style="justify-content:space-between;font-size:12px;margin-top:8px;font-weight:700"><span>{n}</span><span style="color:{c}">{v}%</span></div><div style="height:5px;border-radius:3px;background:rgba(255,255,255,.08);margin-top:4px"><div style="width:{v}%;height:5px;border-radius:3px;background:linear-gradient(90deg,{c}88,{c});box-shadow:0 0 8px {c}88"></div></div>' for n,v,c in [("Claude · 5 h",42,"#8FD8FF"),("Claude · semana",73,"#FFC66E"),("Codex · 5 h",17,"#8FD8FF")])}</div>
<div class="a row" style="left:14px;top:322px;gap:7px;font-size:12px;font-weight:800"><b style="color:#8FD8FF;font-size:16px;letter-spacing:.04em">NCI</b><span style="width:7px;height:7px;border-radius:4px;background:#8EF0C8;box-shadow:0 0 8px #8EF0C8"></span><span style="color:#8EF0C8">Wi‑Fi</span></div>
<div class="a row nav">{navb}</div>""")

# ── C · HALO: carril lateral, más alto útil para el contenido, fichas de color por función ──
rail = "".join(f'<div class="r {"on" if i==0 else ""}">{ico(d, "#0B0E14" if i==0 else "#8A90A8", 20)}</div>' for i,d in enumerate(ICONS))
page("C-halo", """body{background:linear-gradient(120deg,#0B0D14,#10131C)}
.rail{left:0;top:0;width:58px;height:360px;background:#090B11;box-shadow:inset -1px 0 0 rgba(255,255,255,.06);display:flex;flex-direction:column;align-items:center;gap:4px;padding-top:12px}
.r{width:42px;height:38px;border-radius:13px;display:grid;place-items:center}.r.on{background:#A8F0D4;box-shadow:0 0 16px rgba(142,240,200,.5)}
.p{position:absolute;border-radius:28px;background:#151926;box-shadow:inset 0 0 0 1px rgba(255,255,255,.06)}.chip{width:30px;height:30px;border-radius:10px;display:grid;place-items:center}
.l{font-size:11px;color:#8A90A8;font-weight:700}""",
f"""<div class="a rail">{rail}</div>
<div class="p" style="left:68px;top:10px;width:240px;height:150px;padding:16px"><div style="font-size:60px;font-weight:200;letter-spacing:-2px;line-height:64px">23:13</div><div class="l" style="font-size:12px">Lunes 30 de noviembre · 25° Llovizna</div></div>
<div class="p" style="left:68px;top:168px;width:240px;height:182px;padding:16px"><div class="row" style="gap:10px"><div class="chip" style="background:rgba(143,216,255,.16)">{ico(ICONS[5],"#8FD8FF")}</div><b style="font-size:14px">MacBook</b></div>
<div class="row" style="gap:10px;margin-top:10px"><b style="font-size:36px;font-weight:300">23%</b>{spark(CPU,110,34,"#8FD8FF")}</div><div class="row" style="justify-content:space-between;margin-top:14px;font-size:14px;font-weight:700"><span>61% RAM</span><span>76% ⚡</span><span>↓12 MB/s</span></div></div>
<div class="p" style="left:316px;top:10px;width:270px;height:340px;padding:18px;background:radial-gradient(120% 70% at 50% 0,rgba(255,198,110,.22),#151926 70%);box-shadow:inset 0 0 0 1.5px rgba(255,198,110,.5)">
<div class="row" style="gap:10px"><div class="chip" style="background:rgba(255,198,110,.2);color:#FFC66E;font-weight:900">!</div><div><div style="font-size:12px;color:#FFC66E;font-weight:800">Permiso · Codex</div><div class="l">hace 40 s</div></div></div>
<div style="font-size:28px;font-weight:800;margin-top:16px">nci-site</div><div style="font-size:14px;color:#B9BED3">Ejecutar comando</div><div class="m" style="margin-top:14px;padding:12px;border-radius:16px;background:#0B0E14;font-size:15px">npm run build</div>
<div style="position:absolute;left:18px;right:18px;bottom:18px"><div style="height:50px;border-radius:25px;display:grid;place-items:center;background:#FFC66E;color:#1A1205;font-weight:800">Permitir</div><div style="height:44px;display:grid;place-items:center;color:#FF9494;font-weight:800;margin-top:6px">Rechazar</div></div></div>
<div class="p" style="left:594px;top:10px;width:196px;height:166px;padding:16px"><div class="row" style="gap:10px"><div class="chip" style="background:rgba(195,178,255,.18)">♫</div><div><b style="font-size:13px">Canción de ejemplo</b><div class="l">Artista</div></div></div><div class="row" style="justify-content:space-around;margin-top:30px"><span>⏮</span><span style="width:52px;height:52px;border-radius:26px;background:#C3B2FF;color:#0B0E14;display:grid;place-items:center">❚❚</span><span>⏭</span></div></div>
<div class="p" style="left:594px;top:184px;width:196px;height:166px;padding:16px"><div class="row" style="gap:10px"><div class="chip" style="background:rgba(142,240,200,.16);color:#8EF0C8">◔</div><b style="font-size:13px">Límites</b></div>
{"".join(f'<div class="row" style="justify-content:space-between;font-size:12px;margin-top:9px;font-weight:700"><span>{n}</span><span>{v}%</span></div><div style="height:6px;border-radius:3px;background:#0B0E14;margin-top:4px"><div style="width:{v}%;height:6px;border-radius:3px;background:{c}"></div></div>' for n,v,c in [("Claude 5 h",42,"#8EF0C8"),("Claude semana",73,"#FFC66E"),("Codex 5 h",17,"#8EF0C8")])}</div>""")
print("ok")
