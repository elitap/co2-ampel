"""Nowcast: Erzeugung vom letzten Ist-Wert bis "jetzt" schätzen (höchstens max_stale_hours).

Varianten (Backtest in docs/validation/nowcast.md):
  persistenz     alle Technologien und Flüsse: letzter Ist-Wert fortgeschrieben
  prognose_roh   Wind/Solar: Day-ahead-Prognose unverändert; übrige Technologien fortgeschrieben
  prognose_korr  Wind/Solar: Prognose + Abweichung beim letzten Ist-Wert, die mit TAU abklingt;
                 übrige Technologien fortgeschrieben
Flüsse werden in allen Varianten fortgeschrieben (gapfill: letzter Wert <= max_stale_hours).
"""

from __future__ import annotations

import math
from collections.abc import Iterable
from datetime import datetime, timedelta

from .gapfill import WIND_SOLAR, SourceData
from .models import Series

VARIANTS = ("persistenz", "prognose_roh", "prognose_korr")
TAU = timedelta(hours=3)
STEP = timedelta(minutes=15)


def _extend(actual: Series, forecast: Series | None, until: datetime, variant: str) -> Series:
    """Ist-Reihe ab ihrem letzten Wert bis ``until`` fortsetzen."""
    if not actual:
        return actual
    last = max(actual)
    a_last = actual[last]
    out = dict(actual)
    bias = a_last - forecast[last] if forecast and last in forecast else None
    t = last + STEP
    while t <= until:
        fc = forecast.get(t) if forecast else None
        if variant == "persistenz" or fc is None:
            out[t] = a_last
        elif variant == "prognose_roh" or bias is None:
            out[t] = fc
        else:
            out[t] = max(0.0, fc + bias * math.exp(-(t - last) / TAU))
        t += STEP
    return out


def nowcast_data(data: SourceData, zones: Iterable[str], now: datetime, until: datetime, variant: str,
                 max_age: timedelta = timedelta(hours=3)) -> SourceData:
    """Kopie von ``data``, in der die Erzeugung jeder Zone bis ``until`` geschätzt ist.

    Die Schätzung steht in ``ec_gen`` (Ist-Werte haben dort ohnehin Vorrang); ENTSO-E-Ist-Werte werden vorher
    eingemischt, damit der jüngste Rand beider Quellen zählt.
    """
    if variant not in VARIANTS:
        raise ValueError(f"Unbekannte Nowcast-Variante {variant!r}")
    gen: dict[str, dict[str, Series]] = {}
    for z in zones:
        merged: dict[str, Series] = {}
        for src in (data.en_gen.get(z, {}), data.ec_gen.get(z, {})):  # EC zuletzt = Vorrang
            for k, s in src.items():
                merged.setdefault(k, {}).update({t: v for t, v in s.items() if t <= now})
        if not merged:
            continue
        fc = data.en_forecast_ws.get(z, {})
        gen[z] = {k: _extend(s, fc.get(k) if k in WIND_SOLAR else None, until, variant)
                  if s and now - max(s) <= max_age else s for k, s in merged.items()}
    return SourceData(
        ec_gen=gen,
        ec_flows=data.ec_flows,
        en_flows=data.en_flows,
    )
