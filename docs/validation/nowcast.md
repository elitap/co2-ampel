# Backtest Nowcast

Zeitraum 2026-11-24 08:00 – 2026-11-30 21:00 UTC, 158 Stichzeitpunkte (stündlich).
Fehler = |Schätzung − Tracing mit allen Ist-Daten| in gCO2eq/kWh (Verbrauchsintensität).
Erzeugt mit `python -m co2ampel backtest`.

## Mittlerer absoluter Fehler je Horizont (alle Zonen)

| Methode | MAE 1 h | P90 1 h | MAE 2 h | P90 2 h | MAE 3 h | P90 3 h |
|---|---:|---:|---:|---:|---:|---:|
| fortschreibung | 13.3 | 31.5 | 22.4 | 52.1 | 29.9 | 70.1 |
| persistenz | 13.4 | 31.5 | 22.4 | 51.8 | 29.8 | 70.3 |
| prognose_roh | 16.1 | 38.8 | 21.6 | 51.5 | 26.0 | 63.1 |
| prognose_korr | 12.4 | 29.7 | 19.5 | 46.8 | 24.7 | 59.1 |

## MAE je Zone (alle Horizonte)

| Zone | fortschreibung | persistenz | prognose_roh | prognose_korr | beste |
|---|---:|---:|---:|---:|---|
| AT | 20.2 | 20.2 | 22.5 | 20.5 | fortschreibung |
| BA | 40.8 | 40.8 | 56.0 | 44.5 | fortschreibung |
| BE | 14.0 | 14.0 | 15.7 | 12.8 | prognose_korr |
| BG | 23.7 | 23.6 | 26.0 | 22.1 | prognose_korr |
| CH | 18.8 | 18.8 | 20.5 | 19.7 | persistenz |
| CY | 68.6 | 67.6 | 38.7 | 25.7 | prognose_korr |
| CZ | 9.8 | 9.8 | 7.5 | 7.1 | prognose_korr |
| DE | 15.6 | 15.6 | 12.1 | 9.6 | prognose_korr |
| EE | 34.4 | 34.4 | 35.1 | 33.5 | prognose_korr |
| ES | 25.1 | 25.1 | 18.3 | 18.1 | prognose_korr |
| FI | 5.8 | 5.8 | 6.8 | 5.2 | prognose_korr |
| FR | 4.2 | 4.2 | 4.2 | 4.2 | prognose_korr |
| GE | 11.0 | 10.5 | 10.5 | 10.1 | prognose_korr |
| GR | 30.9 | 30.8 | 23.9 | 20.0 | prognose_korr |
| HR | 22.9 | 22.9 | 23.0 | 22.3 | prognose_korr |
| HU | 10.4 | 10.5 | 7.1 | 6.3 | prognose_korr |
| IE | 28.3 | 28.3 | 32.9 | 26.0 | prognose_korr |
| IT | 20.6 | 20.6 | 13.7 | 12.4 | prognose_korr |
| LT | 24.9 | 24.9 | 24.6 | 23.6 | prognose_korr |
| LU | 22.9 | 22.9 | 19.3 | 17.2 | prognose_korr |
| LV | 20.6 | 20.6 | 22.0 | 21.1 | fortschreibung |
| MD | 12.3 | 12.3 | 11.0 | 10.1 | prognose_korr |
| ME | 42.9 | 42.9 | 41.3 | 41.7 | prognose_roh |
| MK | 40.8 | 40.7 | 38.3 | 37.6 | prognose_korr |
| NL | 13.2 | 13.2 | 33.2 | 19.2 | persistenz |
| NO | 4.9 | 4.9 | 5.0 | 4.9 | persistenz |
| PL | 19.8 | 19.8 | 14.6 | 11.6 | prognose_korr |
| PT | 13.3 | 13.3 | 12.1 | 11.1 | prognose_korr |
| RO | 11.0 | 11.0 | 11.1 | 9.0 | prognose_korr |
| RS | 25.6 | 26.1 | 26.1 | 25.3 | prognose_korr |
| SE | 2.8 | 2.8 | 2.8 | 2.8 | prognose_korr |
| SI | 22.7 | 22.7 | 24.1 | 24.3 | fortschreibung |
| SK | 27.2 | 27.2 | 27.2 | 27.0 | prognose_korr |
| XK | 41.5 | 42.9 | 42.9 | 42.7 | fortschreibung |
