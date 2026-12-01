"""Backtest des Nowcasts (docs/validation/nowcast.md).

Ablauf:
1. ``fetch``: Energy-Charts-Rohdaten eines Zeitraums speichern (public_power, cbpf und die Day-ahead-Prognosen
   für Wind/Solar aus ``public_power_forecast``). Bereits vorhandene Dateien werden übersprungen.
2. ``evaluate``: Für viele Stichzeitpunkte T so tun, als ende die Datenlage bei T, und T+h (h = 1–3 h) schätzen:
   - Fortschreibung: Intensität bei T unverändert (einfachster Vergleichswert)
   - Nowcast-Varianten (nowcast.py)
   Referenz ist das Tracing mit allen Ist-Daten bei T+h.
"""

from __future__ import annotations

import json
import logging
import statistics
import threading
from collections.abc import Mapping
from dataclasses import dataclass, field
from datetime import UTC, datetime, timedelta
from pathlib import Path

from .config import Config
from .gapfill import WIND_SOLAR, SourceData
from .http import HttpClient
from .models import Series, ZoneResult
from .nowcast import VARIANTS, nowcast_data
from .pipeline import compute

log = logging.getLogger(__name__)

FORECAST_TYPES = ("solar", "wind_onshore", "wind_offshore")


# --------------------------------------------------------------------------- Abruf


def fetch(cfg: Config, out: Path, start: datetime, end: datetime, http_factory: type[HttpClient] = HttpClient
          ) -> None:
    """Je Endpunkt ein Thread (Energy-Charts begrenzt ca. 2 Anfragen/min pro Endpunkt)."""
    out.mkdir(parents=True, exist_ok=True)
    base = cfg.ec_base_url.rstrip("/")
    fmt = "%Y-%m-%dT%H:%MZ"
    countries = [z.energy_charts for z in cfg.zones]

    def get(url: str, params: dict[str, str], target: Path) -> None:
        if target.exists():
            return
        res = http_factory(max_attempts=8, max_wait=90).get(url, params=params)
        if res is None or res.status != 200:
            log.info("%s: %s", target.name, None if res is None else res.status)
            return
        target.write_bytes(res.body)

    def power(endpoint: str) -> None:
        for c in countries:
            get(f"{base}/v2/{endpoint}", {"country": c, "start": start.strftime(fmt), "end": end.strftime(fmt)},
                out / f"{endpoint}_{c}.json")

    def forecasts() -> None:
        for c in countries:
            for k in FORECAST_TYPES:
                get(f"{base}/public_power_forecast",
                    {"country": c, "production_type": k, "forecast_type": "day-ahead",
                     "start": start.strftime(fmt), "end": end.strftime(fmt)},
                    out / f"forecast_{k}_{c}.json")

    threads = [threading.Thread(target=power, args=(e,)) for e in ("public_power", "cbpf")]
    threads.append(threading.Thread(target=forecasts))
    for t in threads:
        t.start()
    for t in threads:
        t.join()


def parse_forecast(payload: bytes, step: timedelta) -> Series:
    """public_power_forecast (v1): unix_seconds + forecast_values (MW)."""
    data = json.loads(payload)
    out: Series = {}
    if not isinstance(data, Mapping):
        return out
    ts, vals = data.get("unix_seconds"), data.get("forecast_values")
    if not isinstance(ts, list) or not isinstance(vals, list):
        return out
    for u, v in zip(ts, vals, strict=False):
        if isinstance(u, (int, float)) and isinstance(v, (int, float)) and not isinstance(v, bool):
            t = datetime.fromtimestamp(u, UTC)
            if (t - datetime(1970, 1, 1, tzinfo=UTC)) % step == timedelta(0):
                out[t] = max(0.0, float(v))
    return out


def load_forecasts(cfg: Config, data_dir: Path) -> dict[str, dict[str, Series]]:
    step = timedelta(minutes=cfg.step_minutes)
    out: dict[str, dict[str, Series]] = {}
    for z in cfg.zones:
        for k in FORECAST_TYPES:
            f = data_dir / f"forecast_{k}_{z.energy_charts}.json"
            if f.is_file():
                s = parse_forecast(f.read_bytes(), step)
                if s:
                    out.setdefault(z.code, {})[k] = s
    return out


# --------------------------------------------------------------------------- Auswertung


def truncate(data: SourceData, cutoff: datetime) -> SourceData:
    """Datenlage bei T: Ist-Werte bis einschließlich T, Prognosen vollständig (Day-ahead liegt vor)."""
    def cut(s: Series) -> Series:
        return {t: v for t, v in s.items() if t <= cutoff}

    return SourceData(
        ec_gen={z: {k: cut(s) for k, s in g.items()} for z, g in data.ec_gen.items()},
        ec_flows={z: {o: cut(s) for o, s in n.items()} for z, n in data.ec_flows.items()},
        en_forecast_ws=data.en_forecast_ws,
    )


@dataclass
class Errors:
    by_method: dict[str, dict[int, list[float]]] = field(default_factory=dict)  # Methode -> h -> |Fehler|
    by_zone: dict[str, dict[str, list[float]]] = field(default_factory=dict)  # Methode -> Zone -> |Fehler|

    def add(self, method: str, h: int, zone: str, err: float) -> None:
        self.by_method.setdefault(method, {}).setdefault(h, []).append(abs(err))
        self.by_zone.setdefault(method, {}).setdefault(zone, []).append(abs(err))


def evaluate(cfg: Config, data: SourceData, cutoffs: list[datetime], horizons: list[int]) -> Errors:
    step = timedelta(minutes=cfg.step_minutes)
    t0 = min(cutoffs) - timedelta(hours=cfg.fetch_window_hours)
    t1 = max(cutoffs) + timedelta(hours=max(horizons))
    steps = [t0 + i * step for i in range(int((t1 - t0) / step) + 1)]
    truth = compute(cfg, data, steps, {})
    errs = Errors()
    zones = cfg.zone_codes
    for i, T in enumerate(cutoffs):
        if T not in truth:
            continue
        base = truth[T]
        past = truncate(data, T)
        targets = [T + timedelta(hours=h) for h in horizons]
        known = {z: r.consumption for z, r in base.items() if r.consumption is not None}
        preds: dict[str, dict[datetime, dict[str, ZoneResult]]] = {}
        for name in VARIANTS:
            nc = nowcast_data(past, zones, T, max(targets), name)
            preds[name] = compute(cfg, nc, targets, known)
        for h, t in zip(horizons, targets, strict=True):
            ref = truth.get(t)
            if ref is None:
                continue
            for z in zones:
                r, b = ref.get(z), base.get(z)
                if r is None or r.consumption is None or b is None or b.consumption is None:
                    continue
                cand = {"fortschreibung": b.consumption}
                for name, p in preds.items():
                    pr = p.get(t, {}).get(z)
                    if pr is None or pr.consumption is None:
                        break
                    cand[name] = pr.consumption
                else:
                    for m, v in cand.items():
                        errs.add(m, h, z, v - r.consumption)
        if i % 24 == 0:
            log.info("Backtest: %d/%d Stichzeitpunkte", i + 1, len(cutoffs))
    return errs


def _mae(v: list[float]) -> str:
    return f"{statistics.fmean(v):.1f}" if v else "–"


def _p90(v: list[float]) -> str:
    return f"{statistics.quantiles(v, n=10)[-1]:.1f}" if len(v) >= 10 else "–"


def report(errs: Errors, start: datetime, end: datetime, n_cutoffs: int, horizons: list[int]) -> str:
    methods = list(errs.by_method)
    lines = [
        "# Backtest Nowcast",
        "",
        f"Zeitraum {start:%Y-%m-%d %H:%M} – {end:%Y-%m-%d %H:%M} UTC, {n_cutoffs} Stichzeitpunkte (stündlich).",
        "Fehler = |Schätzung − Tracing mit allen Ist-Daten| in gCO2eq/kWh (Verbrauchsintensität).",
        "Erzeugt mit `python -m co2ampel backtest`.",
        "",
        "## Mittlerer absoluter Fehler je Horizont (alle Zonen)",
        "",
        "| Methode | " + " | ".join(f"MAE {h} h | P90 {h} h" for h in horizons) + " |",
        "|---|" + "---:|---:|" * len(horizons),
    ]
    for m in methods:
        cells = [f"{_mae(errs.by_method[m].get(h, []))} | {_p90(errs.by_method[m].get(h, []))}" for h in horizons]
        lines.append(f"| {m} | " + " | ".join(cells) + " |")
    lines += ["", "## MAE je Zone (alle Horizonte)", "",
              "| Zone | " + " | ".join(methods) + " | beste |", "|---|" + "---:|" * len(methods) + "---|"]
    zones = sorted(errs.by_zone.get("fortschreibung", {}))
    for z in zones:
        vals = {m: statistics.fmean(errs.by_zone[m][z]) for m in methods if errs.by_zone[m].get(z)}
        best = min(vals, key=lambda m: vals[m]) if vals else "–"
        lines.append(f"| {z} | " + " | ".join(f"{vals.get(m, float('nan')):.1f}" for m in methods) + f" | {best} |")
    return "\n".join(lines) + "\n"


def run_backtest(cfg: Config, data_dir: Path, out: Path, horizons: list[int]) -> str:
    from .validation import load_raw_dir

    data, start, end = load_raw_dir(cfg, data_dir)
    fc = load_forecasts(cfg, data_dir)
    data.en_forecast_ws = {z: {k: s for k, s in g.items() if k in WIND_SOLAR} for z, g in fc.items()}
    log.info("Backtest: %d Zonen mit Erzeugung, %d mit Wind/Solar-Prognose", len(data.ec_gen), len(fc))
    first = (start + timedelta(hours=cfg.fetch_window_hours)).replace(minute=0)
    last = end - timedelta(hours=max(horizons))
    cutoffs = []
    t = first
    while t <= last:
        cutoffs.append(t)
        t += timedelta(hours=1)
    errs = evaluate(cfg, data, cutoffs, horizons)
    text = report(errs, cutoffs[0], cutoffs[-1], len(cutoffs), horizons)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(text, encoding="utf-8")
    return text
