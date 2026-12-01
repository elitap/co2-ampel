"""Nowcast: Fortschreibung und Prognose-Korrektur."""

from __future__ import annotations

import json
import math
from datetime import timedelta

import pytest

from co2ampel.backtest import parse_forecast, truncate
from co2ampel.gapfill import SourceData
from co2ampel.nowcast import TAU, nowcast_data

from .conftest import ts

STEP = timedelta(minutes=15)


def data() -> SourceData:
    return SourceData(
        ec_gen={"X": {"gas": {ts(0): 100.0, ts(1): 120.0}, "solar": {ts(0): 50.0, ts(1): 60.0}}},
        en_forecast_ws={"X": {"solar": {ts(i): 40.0 + 10 * i for i in range(10)}}},
    )


def test_persistence_extends_last_value() -> None:
    nc = nowcast_data(data(), ["X"], ts(1), ts(4), "persistenz")
    assert nc.ec_gen["X"]["gas"][ts(4)] == 120.0
    assert nc.ec_gen["X"]["solar"][ts(4)] == 60.0
    assert max(nc.ec_gen["X"]["gas"]) == ts(4)


def test_forecast_raw_and_corrected() -> None:
    raw = nowcast_data(data(), ["X"], ts(1), ts(4), "prognose_roh")
    assert raw.ec_gen["X"]["solar"][ts(4)] == 80.0
    assert raw.ec_gen["X"]["gas"][ts(4)] == 120.0  # Nicht-Wind/Solar: fortgeschrieben
    corr = nowcast_data(data(), ["X"], ts(1), ts(4), "prognose_korr")
    # Abweichung bei ts(1): 60 - 50 = +10, klingt mit TAU ab
    assert corr.ec_gen["X"]["solar"][ts(4)] == pytest.approx(80 + 10 * math.exp(-3 * STEP / TAU))


def test_old_series_are_not_extended() -> None:
    d = SourceData(ec_gen={"X": {"coal": {ts(0): 5.0}, "gas": {ts(20): 1.0}}})
    nc = nowcast_data(d, ["X"], ts(20), ts(22), "persistenz")  # coal endet 5 h vor "jetzt"
    assert max(nc.ec_gen["X"]["coal"]) == ts(0)
    assert nc.ec_gen["X"]["gas"][ts(22)] == 1.0


def test_values_after_now_are_ignored() -> None:
    d = SourceData(ec_gen={"X": {"gas": {ts(0): 1.0, ts(1): 2.0, ts(2): 99.0}}})
    nc = nowcast_data(d, ["X"], ts(1), ts(3), "persistenz")
    assert nc.ec_gen["X"]["gas"][ts(2)] == 2.0


def test_unknown_variant() -> None:
    with pytest.raises(ValueError):
        nowcast_data(data(), ["X"], ts(1), ts(2), "zauberei")


def test_truncate_keeps_forecasts() -> None:
    d = truncate(data(), ts(0))
    assert list(d.ec_gen["X"]["gas"]) == [ts(0)]
    assert len(d.en_forecast_ws["X"]["solar"]) == 10


def test_parse_forecast() -> None:
    t0 = int(ts(0).timestamp())
    payload = json.dumps({"unix_seconds": [t0, t0 + 900, t0 + 1800], "forecast_values": [1.5, None, -3]}).encode()
    assert parse_forecast(payload, STEP) == {ts(0): 1.5, ts(2): 0.0}
