#!/usr/bin/env python3
"""Comprueba las traducciones: cada texto marcado con tr(...) o trMark(...) debe estar en todos los
idiomas de i18n/lang, con los mismos datos {0}, {1}…  Uso: python3 scripts/i18n-check.py [--keys]
Sale con 1 si hay problemas."""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SOURCES = [("android/app/src/main/java", "*.kt"), ("mac/Sources", "*.swift"), ("windows", "*.go")]
CALL = re.compile(r'(?<![A-Za-z0-9_.])(?:tr|trd|trMark)\(\s*"((?:[^"\\]|\\.)*)"')
# Go: say("…"), tr("…"), T(lang, "…") y i18n.Mark("…") (texto que se traducirá más tarde).
GO_CALL = re.compile(r'\b(?:say|tr|T|Mark)\(\s*(?:[A-Za-z_.]+\s*,\s*)?"((?:[^"\\]|\\.)*)"')
HOLE = re.compile(r"\{\d\}")


def source_keys():
    keys, errors = {}, []
    for base, pattern in SOURCES:
        for path in sorted((ROOT / base).rglob(pattern)):
            if path.name.startswith("I18n") or "selftest" in str(path) or path.name.endswith("_test.go"):
                continue
            text = path.read_text(encoding="utf-8")
            for m in (GO_CALL if path.suffix == ".go" else CALL).finditer(text):
                raw, where = m.group(1), f"{path.relative_to(ROOT)}:{text.count(chr(10), 0, m.start()) + 1}"
                # Un dato intercalado en la clave nunca coincidiría con el catálogo: va como {0}.
                if re.search(r"(?<!\\)\$[{A-Za-z_]|\\\(", raw):
                    errors.append(f"{where}: la clave intercala datos, usa {{0}}: {raw}")
                    continue
                keys.setdefault(json.loads(f'"{raw}"'.replace("\\$", "$")), where)
    return keys, errors


def main():
    keys, errors = source_keys()
    if "--keys" in sys.argv:
        print(json.dumps(list(keys), ensure_ascii=False, indent=1))
        return 0
    files = sorted((ROOT / "i18n" / "lang").glob("*.json"))
    if not files:
        errors.append("no hay idiomas en i18n/lang")
    for path in files:
        try:
            pairs = json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=list)
        except ValueError as e:
            errors.append(f"{path.name}: JSON no válido: {e}")
            continue
        table = dict(pairs)
        if len(table) != len(pairs):
            errors.append(f"{path.name}: claves repetidas")
        if not table.get("_name"):
            errors.append(f'{path.name}: falta "_name" (nombre del idioma)')
        for k, where in keys.items():
            v = table.get(k)
            if not isinstance(v, str) or not v.strip():
                errors.append(f"{path.name}: falta «{k}» ({where})")
            elif sorted(HOLE.findall(k)) != sorted(HOLE.findall(v)):
                errors.append(f"{path.name}: los datos no coinciden en «{k}»")
        for k in table:
            if k != "_name" and k not in keys:
                errors.append(f"{path.name}: sobra «{k}»")
    for e in errors:
        print(e)
    print(f"{len(keys)} textos, {len(files)} idiomas, {len(errors)} problemas")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
