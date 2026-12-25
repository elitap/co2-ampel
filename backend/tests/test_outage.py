"""Regression zum Ausfall vom 23.12.2026: Energy-Charts fällt länger aus, als der Cache reicht."""

from __future__ import annotations

from collections.abc import Mapping
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any

import pytest

from co2ampel.bidding import all_edges, sum_parts
from co2ampel.config import Config, ConfigError, _load_borders
from co2ampel.gapfill import SourceData
from co2ampel.http import Budget, HttpResult
from co2ampel.pipeline import PreviousState, fill_from_entsoe, run

from .conftest import ts
from .test_bidding import ACK, gl_doc, pub_doc

NOW = datetime(2026, 12, 25, 8, 0, tzinfo=UTC)
START, N = NOW - timedelta(hours=8), 30


class OutageHttp:
    """Energy-Charts liefert 503; ENTSO-E liefert AT = Wasser, alle anderen Zonen = Kohle."""

    def __init__(self, flows: bool) -> None:
        self.flows = flows
        self.request_count = 0
        self.calls: list[tuple[str, dict[str, str]]] = []

    def get(self, url: str, params: Mapping[str, str] | None = None, budget: Budget | None = None,
            log_url: str | None = None) -> HttpResult | None:
        self.request_count += 1
        p = dict(params or {})
        self.calls.append((url, p))
        if "energy-charts" in url:
            return HttpResult(503, b"")
        if p.get("documentType") == "A75":
            psr = "B11" if p["in_Domain"] == "10YAT-APG------L" else "B05"
            return HttpResult(200, gl_doc({psr: 1000}, START, N))
        if p.get("documentType") == "A11" and self.flows:
            # nur Importe nach AT, alle anderen Grenzen melden 0 MW
            v = 200.0 if p["in_Domain"] == "10YAT-APG------L" else 0.0
            return HttpResult(200, pub_doc(p["out_Domain"], p["in_Domain"], v, START, N))
        return HttpResult(200, ACK)


def _at(cfg: Config, tmp_path: Path, http: OutageHttp, prev: PreviousState | None = None) -> dict[str, Any]:
    res = run(cfg, tmp_path / "public", prev or PreviousState(), now=NOW, entsoe_token="tok",
              http_factory=lambda: http)
    entry: dict[str, Any] = next(e for e in res.latest["zones"] if e["zone"] == "AT")
    return entry


def test_flows_come_from_entsoe_without_any_energy_charts_data(cfg: Config, tmp_path: Path) -> None:
    at = _at(cfg, tmp_path, OutageHttp(flows=True))
    assert at["production"] == pytest.approx(24.0)
    # 6 Nachbarn (CH CZ DE HU SI, IT-NORD) zu je 200 MW Kohle (820) + 1000 MW Wasser (24)
    assert at["consumption"] == pytest.approx((1000 * 24 + 1200 * 820) / 2200, abs=0.1)
    assert at["quality"] == "measured"


def test_missing_flows_are_not_measured_and_keep_better_values(cfg: Config, tmp_path: Path) -> None:
    at = _at(cfg, tmp_path / "a", OutageHttp(flows=False))
    assert at["quality"] == "estimated"
    t = "2026-12-25T07:15:00Z"
    prev = PreviousState(history={"AT": {"points": [{"t": t, "consumption": 215, "quality": "measured"}]}})
    at = _at(cfg, tmp_path / "b", OutageHttp(flows=False), prev)
    assert (at["timestamp"], at["consumption"], at["quality"]) == (t, 215, "measured")


def test_energy_charts_outage_is_detected_early(cfg: Config, tmp_path: Path) -> None:
    http = OutageHttp(flows=True)
    _at(cfg, tmp_path, http)
    assert sum("energy-charts" in u for u, _ in http.calls) == 2 * cfg.ec_max_consecutive_failures


def test_all_edges_cover_countries_and_bidding_zones(cfg: Config) -> None:
    edges = all_edges(cfg, {})
    assert edges[("AT", "CZ")] == [("AT", "CZ")]
    assert edges[("AT", "IT")] == [("AT", "IT-NORD")]
    assert edges[("DE", "DK")] == [("DE", "DK-DK1"), ("DE", "DK-DK2")]
    linked = {z for e in edges for z in e}
    assert set(cfg.zone_codes) - linked == {"CY"}  # Insel ohne Leitung
    split = all_edges(cfg, {s.country: s for s in cfg.bidding if s.country == "IT"})
    assert ("AT", "IT-NORD") in split and ("AT", "IT") not in split


def test_country_flows_use_country_eic_and_bidding_zones_for_dk(cfg: Config) -> None:
    http = OutageHttp(flows=True)
    data = SourceData()
    fill_from_entsoe(cfg, data, NOW, "tok", http)  # type: ignore[arg-type]
    a11 = [(p["out_Domain"], p["in_Domain"]) for _, p in http.calls if p.get("documentType") == "A11"]
    assert len(a11) == len(set(a11))  # jede Grenze und Richtung höchstens einmal
    assert (cfg.zone("LU").entsoe, cfg.zone("DE").entsoe) in a11
    assert (cfg.zone("DK-DK1").entsoe, cfg.zone("DE").border_eic) in a11
    assert all(cfg.zone("DK").entsoe not in pair for pair in a11)
    assert ("DE", "DK") in data.en_flows


def test_sum_parts_needs_all_parts() -> None:
    parts = [("DE", "DK-DK1"), ("SE", "DK-DK2")]
    raw = {("DE", "DK-DK1"): {ts(0): 100.0, ts(1): 50.0}, ("DK-DK2", "SE"): {ts(0): 30.0}}
    assert sum_parts(parts, raw) == {ts(0): 70.0}  # ts(1) fehlt bei der zweiten Teilgrenze
    assert sum_parts(parts, {("DE", "DK-DK1"): {ts(0): 100.0}}) == {}


@pytest.mark.parametrize("borders", [[["AT", "XX"]], [["AT", "AT"]], [["AT", "DE"], ["DE", "AT"]], [["AT", "IT"]],
                                     [["GB", "UA"]]])
def test_invalid_borders_are_rejected(borders: list[list[str]]) -> None:
    with pytest.raises(ConfigError):
        _load_borders({"borders": borders}, {"AT", "DE", "IT"}, {"GB", "UA"}, {"IT"})
