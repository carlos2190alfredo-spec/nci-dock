#!/usr/bin/env python3
"""Genera los atajos de Siri de NCI Dock y los firma con `shortcuts sign` (macOS).

Cada atajo ejecuta una sola acción oficial de Atajos («Abrir URL») sobre el esquema
ncidock://timer/... que atiende la app auxiliar. Uso: python3 scripts/make-shortcuts.py
"""
import os
import plistlib
import subprocess

OUT = os.path.join(os.path.dirname(__file__), "..", "mac", "Shortcuts")
SHORTCUTS = {
    "Iniciar enfoque de 25 minutos": "ncidock://timer/start?minutes=25&label=Enfoque&alert=dock&source=siri",
    "Pausar temporizador del dock": "ncidock://timer/pause?source=siri",
    "Cancelar temporizador del dock": "ncidock://timer/cancel?source=siri",
}

os.makedirs(OUT, exist_ok=True)
for name, url in SHORTCUTS.items():
    token = {"Value": {"string": url, "attachmentsByRange": {}}, "WFSerializationType": "WFTextTokenString"}
    wf = {
        "WFWorkflowActions": [{"WFWorkflowActionIdentifier": "is.workflow.actions.openurl",
                               "WFWorkflowActionParameters": {"WFInput": token, "Show-WFInput": True}}],
        "WFWorkflowClientVersion": "2607", "WFWorkflowMinimumClientVersion": 900,
        "WFWorkflowMinimumClientVersionString": "900",
        "WFWorkflowIcon": {"WFWorkflowIconStartColor": 463140863, "WFWorkflowIconGlyphNumber": 59511},
        "WFWorkflowImportQuestions": [], "WFWorkflowInputContentItemClasses": [], "WFWorkflowTypes": [],
        "WFWorkflowOutputContentItemClasses": [], "WFWorkflowHasShortcutInputVariables": False,
    }
    raw = os.path.join(OUT, name + ".unsigned.shortcut")
    with open(raw, "wb") as f:
        plistlib.dump(wf, f, fmt=plistlib.FMT_BINARY)
    subprocess.run(["shortcuts", "sign", "--mode", "anyone", "--input", raw,
                    "--output", os.path.join(OUT, name + ".shortcut")], check=True)
    os.remove(raw)
    print("OK", name)
