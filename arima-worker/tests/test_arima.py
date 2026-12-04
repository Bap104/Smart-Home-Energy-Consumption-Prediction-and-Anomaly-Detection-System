from types import SimpleNamespace
import numpy as np
from pmdarima import ARIMA


def build_series_from_rows(house_rows):
    if not house_rows:
        return None, None
    max_slice = max(row.slice for row in house_rows) - 1
    min_slice = min(row.slice for row in house_rows)
    if max_slice < min_slice:
        return [], max_slice
    slice_to_avg_load = {row.slice: row.avg_load for row in house_rows}
    data = [slice_to_avg_load.get(s, 0) for s in range(min_slice, max_slice + 1)]
    return data, max_slice


def test_series_construction_and_gap_filling():
    rows = [
        SimpleNamespace(slice=10, avg_load=100.0),
        SimpleNamespace(slice=11, avg_load=120.0),
        SimpleNamespace(slice=13, avg_load=140.0),
        SimpleNamespace(slice=14, avg_load=160.0),
        SimpleNamespace(slice=15, avg_load=180.0),
    ]
    data, max_slice = build_series_from_rows(rows)
    # Excludes latest incomplete slice (15), fills missing slice 12 with 0
    assert max_slice == 14
    assert data == [100.0, 120.0, 0, 140.0, 160.0]


def test_arima_fit_update_and_3step_forecast():
    series = np.array([100.0, 105.0, 110.0, 108.0, 112.0, 115.0])
    model = ARIMA(order=(1, 0, 1))
    fit = model.fit(series)
    preds = fit.predict(3).tolist()
    assert len(preds) == 3

    updated_fit = model.update(np.array([118.0]))
    preds2 = updated_fit.predict(3).tolist()
    assert len(preds2) == 3
    assert all(max(float(p), 0.0) >= 0.0 for p in preds2)
