"""Gebotszonen statt Länder für NO, SE, DK, IT (nur mit ENTSO-E-Token).

Ablauf je Lauf:
1. fetch_split: A75 je Gebotszone. Ein Land wird nur aufgeteilt, wenn alle seine Gebotszonen
   aktuelle Ist-Werte (<= max_stale_hours) und alle inneren Grenzen A11-Daten haben. Danach A11 für die
   äußeren Grenzen der aufgeteilten Länder. Läuft parallel zum Energy-Charts-Abruf.
2. apply_split: Land durch Gebotszonen ersetzen. Energy-Charts-Länderflüsse werden einer Gebotszonen-
   Grenze zugeordnet, wenn die Länder-Grenze aus genau einer Gebotszonen-Grenze besteht (z. B. NO-DE nur
   über NO2); sonst stammen die Flüsse aus A11.
3. aggregate_countries: Land als verbrauchsgewichtetes Mittel seiner Gebotszonen ausgeben.
"""

from __future__ import annotations

import logging
from collections.abc import Mapping
from datetime import UTC, datetime, timedelta

from .config import Config, SplitCountry, Zone
from .gapfill import SourceData
from .http import Budget, HttpClient
from .models import Quality, Series, ZoneResult
from .sources import entsoe as en

log = logging.getLogger(__name__)

Edge = tuple[str, str]


def _resolve(code: str, cfg: Config, split: Mapping[str, SplitCountry]) -> str:
    """Gebotszone eines nicht aufgeteilten Landes -> Land."""
    for s in cfg.bidding:
        if code in s.codes and s.country not in split:
            return s.country
    return code


def split_edges(cfg: Config, split: Mapping[str, SplitCountry]) -> set[Edge]:
    edges: set[Edge] = set()
    for s in split.values():
        for a, b in (*s.internal, *s.external):
            ra, rb = _resolve(a, cfg, split), _resolve(b, cfg, split)
            if ra != rb:
                edges.add((ra, rb) if ra < rb else (rb, ra))
    return edges


def _eic(code: str, cfg: Config) -> str | None:
    try:
        z = cfg.zone(code)
    except KeyError:
        return None  # externe Region (z. B. GB): keine A11-Daten
    return z.entsoe if z.parent else z.border_eic


def fetch_split(cfg: Config, data: SourceData, now: datetime, token: str,
                http: HttpClient | None = None) -> dict[str, SplitCountry]:
    """Alle Anfragen laufen parallel (ENTSO-E antwortet oft erst nach 20–40 s)."""
    client = en.EntsoeClient(token, http or HttpClient(), cfg.entsoe_base_url)
    budget = Budget(cfg.entsoe_split_budget_seconds)
    step = timedelta(minutes=cfg.step_minutes)
    start = now - timedelta(hours=cfg.fetch_window_hours)
    fresh = now - timedelta(hours=cfg.max_stale_hours)

    def a75(z: Zone) -> dict[str, Series]:
        body = client.actual_generation(z.entsoe, start, now, budget)
        try:
            return en.canonical_generation(en.parse_generation(body, step), cfg.mapping_entsoe) if body else {}
        except en.EntsoeParseError as exc:
            log.error("ENTSO-E A75 %s: %s", z.code, exc)
            return {}

    def a11(edge: Edge) -> Series:
        ea, eb = _eic(edge[0], cfg), _eic(edge[1], cfg)
        if ea is None or eb is None:
            return {}
        try:
            return client.net_flow(ea, eb, start, now, step, budget)
        except en.EntsoeParseError as exc:
            log.error("ENTSO-E A11 %s-%s: %s", *edge, exc)
            return {}

    # 1. A75 je Gebotszone; ein Land nur aufteilen, wenn alle Gebotszonen aktuelle Werte haben
    zones = cfg.sub_zones
    gens = dict(zip((z.code for z in zones), en.parallel(a75, zones), strict=True))
    split: dict[str, SplitCountry] = {}
    for s in cfg.bidding:
        stale = [z for z in s.codes
                 if max((max(v) for v in gens[z].values() if v), default=datetime.min.replace(tzinfo=UTC)) < fresh]
        if stale:
            log.info("Gebotszonen %s: %s ohne aktuelle A75-Daten -> Land bleibt ein Knoten", s.country,
                     ", ".join(stale))
        else:
            split[s.country] = s

    # 2. Innere Grenzen (A11) sind Pflicht: ohne sie wären die Gebotszonen im Tracing voneinander getrennt
    internal = sorted({(a, b) if a < b else (b, a) for s in split.values() for a, b in s.internal})
    flows = dict(zip(internal, en.parallel(a11, internal), strict=True))
    for c, s in list(split.items()):
        missing = [f"{a}-{b}" for a, b in s.internal if not flows.get((a, b) if a < b else (b, a))]
        if missing:
            log.warning("Gebotszonen %s: keine A11-Daten für %s -> Land bleibt ein Knoten", c, ", ".join(missing))
            del split[c]

    # 3. Äußere Grenzen der endgültig aufgeteilten Länder (fehlende ersetzt ggf. Energy-Charts)
    edges = sorted(split_edges(cfg, split) - set(flows))
    flows.update(zip(edges, en.parallel(a11, edges), strict=True))
    for s in split.values():
        data.en_gen.update({z: gens[z] for z in s.codes})
    wanted = split_edges(cfg, split)
    data.en_flows.update({e: f for e, f in flows.items() if f and e in wanted})
    log.info("Gebotszonen: aufgeteilt %s, %d ENTSO-E-Anfragen, %d/%d Grenzen mit A11-Daten",
             sorted(split) or "keine", client.http.request_count,
             sum(1 for e in wanted if flows.get(e)), len(wanted))
    return split


def apply_split(cfg: Config, data: SourceData, split: Mapping[str, SplitCountry]) -> list[str]:
    """Ersetzt aufgeteilte Länder durch ihre Gebotszonen; liefert die Zonenliste für das Tracing."""
    zones: list[str] = []
    for code in cfg.zone_codes:
        zones.extend(split[code].codes if code in split else [code])
    if not split:
        return zones
    for c in split:
        data.ec_gen.pop(c, None)
        data.en_gen.pop(c, None)
    edges = split_edges(cfg, split)

    def side(code: str) -> set[str]:
        return set(split[code].codes) if code in split else {code}

    remapped: dict[str, dict[str, Series]] = {}
    for reporter, neigh in data.ec_flows.items():
        for other, series in neigh.items():
            if reporter not in split and other not in split:
                remapped.setdefault(reporter, {})[other] = series
                continue
            rs, os_ = side(reporter), side(other)
            links = [(a, b) if a in rs else (b, a) for a, b in edges
                     if (a in rs and b in os_) or (b in rs and a in os_)]
            if len(links) == 1:
                r, o = links[0]
                remapped.setdefault(r, {})[o] = series  # Import in r aus o
            elif not links:
                log.warning("Keine Gebotszonen-Grenze für %s-%s konfiguriert", reporter, other)
    data.ec_flows = remapped
    return zones


def aggregate_countries(results: dict[datetime, dict[str, ZoneResult]], split: Mapping[str, SplitCountry],
                        significant_share: float = 0.05) -> None:
    """Fügt je Zeitschritt das Land als verbrauchsgewichtetes Mittel seiner Gebotszonen hinzu."""
    for t, rs in results.items():
        for country, s in split.items():
            subs = [rs[c] for c in s.codes if c in rs]
            known = [r for r in subs if r.quality is not Quality.UNKNOWN and r.consumption is not None]
            if not known:
                rs[country] = ZoneResult(country, t, None, None, Quality.UNKNOWN)
                continue
            uses = [max(0.0, r.net_use_mw) for r in known]
            total_use = sum(uses)
            if total_use > 0:
                cons = sum((r.consumption or 0.0) * u for r, u in zip(known, uses, strict=True)) / total_use
            else:
                cons = sum(r.consumption or 0.0 for r in known) / len(known)
            own = sum(r.own_generation_mw for r in known)
            prod = sum(r.emissions for r in known) / own if own > 0 else None
            q = Quality.MEASURED
            for r, u in zip(known, uses, strict=True):
                if total_use <= 0 or u / total_use >= significant_share:
                    q = Quality.worst(q, r.quality)
            if len(known) < len(s.codes):
                q = Quality.worst(q, Quality.ESTIMATED)
            rs[country] = ZoneResult(
                country, t, cons, prod, q,
                generation_mw=sum(r.generation_mw for r in known),
                own_generation_mw=own,
                emissions=sum(r.emissions for r in known),
            )
