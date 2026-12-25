# CLAUDE.md – CO2-Ampel

Verbrauchsbasierte CO2-Intensität (gCO2eq/kWh, Lebenszyklus) für europäische Zonen per Flow-Tracing.
Backend rechnet alle 15 min und veröffentlicht JSON auf GitHub Pages. Dazu gibt es eine Android-App mit Widget.
Details und Begründungen stehen in `docs/DECISIONS.md`. Bitte dort nachlesen, bevor die Methodik geändert wird.

## Struktur
- `backend/` – Python ≥ 3.11, Paket `co2ampel`
  - `pipeline.py` – Lauf: Vorstand laden → Abruf → Lückenfüllen → Tracing → Ausgabe
  - `tracing.py` – lineares System (numpy)
  - `gapfill.py` – Lückenregeln
  - `bidding.py` – Gebotszonen, nur mit ENTSO-E-Token
  - `sources/energy_charts.py`, `sources/entsoe.py`, `sources/apg.py` – Datenquellen (ENTSO-E per defusedxml;
    APG aus, bis APG die Weiterverwendung erlaubt)
  - `cache.py` – Rohdaten-Cache für die Rotation
  - `output.py` – Schema-Validierung, Zusammenführen, Plausibilität
  - `validation.py` – erzeugt `docs/VALIDATION.md`
  - `emcompare.py` – Vergleich mit Electricity Maps, nur intern
  - `config/` – YAML-Konfiguration:
    - `zones.yaml` – Zonen, externe Regionen und Ländergrenzen (`borders`)
    - `bidding_zones.yaml` – Gebotszonen
  - Unter Windows braucht `zoneinfo` das Paket `tzdata` (ist Abhängigkeit).
    - `emission_factors.yaml` – Emissionsfaktoren und Technologie-Zuordnung
    - `traffic_light.yaml` – Ampelgrenzen
    - `settings.yaml`
- `android/` – Kotlin, AGP 9.5 (eingebautes Kotlin), Compose, Glance-Widget (klein/mittel), WorkManager, DataStore, OkHttp
- `site/index.html` – Webseite auf Pages: Dropdown, interaktives 48-h-Diagramm, Tabelle. Reines JS ohne Bibliotheken.
- `docs/` – `DECISIONS.md`, `VALIDATION.md`, `schema.json` (validiert alle Ausgabedateien), `validation/`
- `.github/workflows/`:
  - `compute.yml` – Rechnen und Pages-Deploy
  - `ci.yml`
  - `release.yml` – Tag `v*` → signierte APK
  - `keepalive.yml`
  - `em-validation.yml` – nur für die Nacht 21./22.11.2026, deaktiviert sich danach selbst

## Befehle
```
cd backend
python -m pip install --require-hashes --no-deps -r requirements-dev.txt
python -m pytest -q            # ohne Netz; ENTSO-E-Live-Test nur mit ENTSOE_API_TOKEN
python -m ruff check .         # line-length 120
python -m mypy                 # --strict, muss fehlerfrei sein
python -m co2ampel run --out ../public --previous-url https://elitap.github.io/co2-ampel
```
- Android wird nur in CI gebaut, lokal gibt es kein SDK: `./gradlew lintDebug testDebugUnitTest assembleDebug`.
- Lockfiles nach Änderung an `pyproject.toml` neu erzeugen:
  `uv pip compile pyproject.toml [--extra dev] --generate-hashes --python-version 3.12 --python-platform x86_64-unknown-linux-gnu -o requirements[-dev].txt`

## Regeln und Konventionen
- **Keine Daten-Commits.** Historie und Cache werden aus der letzten Pages-Version gelesen und fortgeschrieben.
- **Actions per Commit-SHA pinnen** (mit Versionskommentar):
  - minimale `permissions` pro Job
  - Secrets nur im nötigen Schritt
  - kein `pull_request_target`
- **Signierdaten nie ins Repo.** Der Keystore liegt nur als GitHub Secret (`ANDROID_KEYSTORE_*`) und als lokale Kopie beim Inhaber.
- **Tokens nie loggen oder ausgeben.** Das gilt für `ENTSOE_API_TOKEN` und `ELECTRICITYMAPS_TOKEN`. Electricity-Maps-Daten nicht auf Pages veröffentlichen (Lizenz).
- **Nichts speichern, was nicht angezeigt oder zum Rechnen gebraucht wird:**
  - Historie: rollendes 48-h-Fenster, nur `t`, `consumption` (ganzzahlig) und `quality`
  - Cache: 11 h
- **Robustheit:**
  - Neue Werte ersetzen alte nur bei gleicher oder besserer Qualität.
  - Unplausible Läufe (Werte < 0 oder > 1500, > 30 % Zonen fehlen) enden mit Exit-Code 2. Es wird nichts geschrieben.
- **Texte:** Doku und Logs auf Deutsch, App-Texte auf Deutsch und Englisch (`values`/`values-de`).

## Fallstricke (beobachtet)
- **Energy-Charts:**
  - ca. 2 Anfragen/min pro Endpunkt, deshalb Rotation mit Zeitbudget und `state/cache.json`
  - nur Länder, keine Gebotszonen
  - Daten mit 1–4 h Verzug
  - `public_power` für DK und UA liefert 404, UK-Daten sind unvollständig (GB ist deshalb extern)
  - fällt gelegentlich länger aus (HTTP 503, ab 23.12.2026 über einen Tag); dann liefert ENTSO-E Erzeugung und Flüsse
  - `cbpf` liefert am aktuellen Rand Platzhalter `0.0` statt `null`; sie werden abgeschnitten
- **ENTSO-E:**
  - Token ist gesetzt (Secret `ENTSOE_API_TOKEN`). Gebotszonen sind aktiv (NO, SE, IT; DK siehe offene Punkte).
  - Antworten brauchen oft 20–40 s. Deshalb 16 Anfragen parallel, gleichzeitig mit dem Energy-Charts-Abruf.
  - Gelegentlich kommt HTTP 599 (wird wiederholt).
  - A11 gibt es nur je Gebotszone, nicht für Länder mit mehreren Zonen (DK, IT, NO, SE).
  - Für IT-CNOR/IT-SARD gibt es keine A11-Daten; diese Grenze gilt als 0 MW.
- **GitHub-Concurrency:** In der Gruppe `compute` wartet höchstens ein Lauf. Ein neu eingeplanter Lauf
  (z. B. vom `next`-Job) bricht einen wartenden manuellen Lauf ab („cancelled“ ist dann kein Fehler).
- **AGP 9:**
  - compileSdk 37.2 nötig (`compileSdk { version = release(37) { minorApiLevel = 2 } }`)
  - Unit-Tests gibt es nur für debug (`testDebugUnitTest`)
- **Glance:** `actionStartActivity<T>()` kommt aus `androidx.glance.action`, nicht aus `glance.appwidget.action`.
- **GitHub-Cron** löst für dieses Repo nur sporadisch aus (alle paar Stunden). compute und em-validation haben
  deshalb einen `next`-Job, der den nächsten Lauf per `workflow_dispatch` einplant. Bei compute endet die Kette
  nur, wenn es mindestens 3 `schedule`-Läufe in 60 min gab. Ein einzelner cron-Lauf hat die Kette am 01.12. beendet.
- **Windows-Entwicklung:** `.gitattributes` erzwingt LF. `gradlew` braucht das Ausführungsbit (`git update-index --chmod=+x`).

## Offene Punkte
- **DK ist `unknown`:** ENTSO-E liefert seit 01.12.2026 keine A75-Daten für DK, DK1 und DK2
  („No matching data“), und Energy-Charts `public_power/dk` gibt 404. Sobald ENTSO-E wieder liefert,
  wird DK automatisch aufgeteilt.
- **Aktualität:** Mit Energy-Charts allein sind Messwerte 2–4 h alt. ENTSO-E füllt ab 1 h Alter die Lücke, damit sind es ~1 h.
  - APG (AT, ~1 h) ist fertig, aber per `apg.enabled: false` aus. Erst einschalten, wenn APG schriftlich zustimmt
    (Anfrage an marktinformation@apg.at).
  - Noch offen: Hochrechnung der aktuellen Stunde mit Prognosen (`forecast`).
- **Bericht Electricity Maps:** liegt nach 07:00 UTC am 22.11.2026 im letzten `em-validation`-Lauf
  (Job-Zusammenfassung und Artefakt `em-report`).
