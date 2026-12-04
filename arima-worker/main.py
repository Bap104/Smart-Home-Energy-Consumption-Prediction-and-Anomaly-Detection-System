import json
import logging
from logging.handlers import RotatingFileHandler
import multiprocessing
import os
import time
from concurrent.futures import ProcessPoolExecutor, wait
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
from apscheduler.schedulers.background import BackgroundScheduler
from dotenv import load_dotenv
from pmdarima import ARIMA
from sqlalchemy import and_
from sqlalchemy.orm import Session

load_dotenv()

from dao.db import engine, get_db, wait_for_db
from dao.model import Config, House, HousePredArima

WINDOW_SIZE = 5
HOUSE_COUNT = 40
MIN_DATA_POINTS = 4
FORECAST_STEPS = 3


def setup_logging() -> logging.Logger:
    log_dir = Path(os.getenv("LOG_DIR", "logs"))
    log_dir.mkdir(parents=True, exist_ok=True)
    formatter = logging.Formatter("%(asctime)s - %(levelname)s - %(message)s", "%Y-%m-%d %H:%M:%S")

    root = logging.getLogger()
    root.setLevel(logging.INFO)
    if not root.handlers:
        stream_handler = logging.StreamHandler()
        stream_handler.setFormatter(formatter)
        root.addHandler(stream_handler)

        file_handler = RotatingFileHandler(log_dir / "arima-worker.log", maxBytes=20 * 1024 * 1024, backupCount=5)
        file_handler.setFormatter(formatter)
        root.addHandler(file_handler)

    return logging.getLogger(__name__)


logger = setup_logging()
trained_models: dict = {}


def build_series_from_rows(house_rows):
    """Build contiguous slice series up to max_slice - 1, filling gaps with 0 (exact original logic)."""
    if not house_rows:
        return None, None
    max_slice = max(row.slice for row in house_rows) - 1
    min_slice = min(row.slice for row in house_rows)
    if max_slice < min_slice:
        return [], max_slice
    slice_to_avg_load = {row.slice: row.avg_load for row in house_rows}
    data = [slice_to_avg_load.get(s, 0) for s in range(min_slice, max_slice + 1)]
    return data, max_slice


def fetch_arima_parameters(db: Session, house_id: int):
    arima_config = db.query(Config).filter(Config.id == "arima_params").first()
    if not arima_config or not arima_config.value:
        return None
    config_value = json.loads(arima_config.value)
    return config_value.get(str(house_id))


def build_initial_model(house_id: int):
    with get_db() as db:
        house_data = (
            db.query(House.start_time, House.slice, House.avg_load)
            .filter(and_(House.house_id == house_id, House.window_size == WINDOW_SIZE))
            .all()
        )
        if not house_data:
            return None, None, None, -1

        data, max_slice = build_series_from_rows(house_data)
        logger.info(
            "house_id: %s, max_slice: %s, count: %s, series_len: %s",
            house_id, max_slice, len(house_data), len(data) if data is not None else 0,
        )

        if not data or len(data) < MIN_DATA_POINTS:
            logger.info(
                "Insufficient historical data points for ARIMA on house_id %s: %s (need >= %s)",
                house_id, len(data) if data else 0, MIN_DATA_POINTS,
            )
            return None, None, None, -1

        start_time = time.time()
        arima_params = fetch_arima_parameters(db, house_id)
        if arima_params is None:
            logger.warning("Missing ARIMA parameters for house_id: %s", house_id)
            return None, None, None, -1

        model = ARIMA(order=tuple(arima_params))
        model_fit = model.fit(np.array(data))
        logger.info(
            "[x] Trained house: %s. Time taken: %.3fs. ARIMA params: %s",
            house_id, time.time() - start_time, arima_params,
        )
        return model_fit, model, max_slice, 0


def update_existing_model(house_id: int):
    with get_db() as db:
        model_fit, model, last_trained_slice = trained_models[house_id]

        new_house_data = (
            db.query(House.start_time, House.slice, House.avg_load)
            .filter(
                and_(
                    House.house_id == house_id,
                    House.window_size == WINDOW_SIZE,
                    House.slice > last_trained_slice,
                )
            )
            .all()
        )

        if not new_house_data:
            return model_fit, model, last_trained_slice, -1

        new_max_slice = max(house.slice for house in new_house_data) - 1
        slice_to_avg_load = {house.slice: house.avg_load for house in new_house_data}

        err = -1
        for slice_id in range(last_trained_slice + 1, new_max_slice + 1):
            model_fit = model.update(np.array([slice_to_avg_load.get(slice_id, 0)]))
            logger.info("Updated model - house_id: %s - slice: %s", house_id, slice_id)
            err = 0

        return model_fit, model, new_max_slice, err


def forecast_house_load(house_id: int):
    try:
        with get_db() as db:
            if house_id not in trained_models:
                model_fit, model, max_slice, err = build_initial_model(house_id)
            else:
                model_fit, model, max_slice, err = update_existing_model(house_id)

            if err < 0:
                return

            trained_models[house_id] = (model_fit, model, max_slice)

            start_time = time.time()
            predicted_loads = model_fit.predict(FORECAST_STEPS).tolist()
            now_utc = datetime.now(timezone.utc).replace(tzinfo=None)
            for i, predicted_load in enumerate(predicted_loads):
                pred_slice = max_slice + i + 1
                house_prediction = HousePredArima()
                house_prediction.window_size = WINDOW_SIZE
                house_prediction.slice = pred_slice
                house_prediction.house_id = house_id
                house_prediction.start_time = datetime.fromtimestamp(
                    pred_slice * WINDOW_SIZE * 60, tz=timezone.utc
                ).replace(tzinfo=None)
                house_prediction.avg_load = max(float(predicted_load), 0.0)
                house_prediction.updated_at = now_utc
                db.merge(house_prediction)

            db.commit()
            logger.info("[x] Predicted for house_id: %s. Time taken: %.3fs", house_id, time.time() - start_time)
    except Exception as exc:
        logger.error("Error forecasting for house %s: %s", house_id, exc)


def initialize_engine():
    engine.dispose(close=False)


def run_forecast():
    logger.info("[x] Forecasting process started")
    with ProcessPoolExecutor(max_workers=4, initializer=initialize_engine) as executor:
        futures = [executor.submit(forecast_house_load, house_id) for house_id in range(HOUSE_COUNT)]
        wait(futures)
    logger.info("Forecasting completed")


def retrain_house_model(house_id: int):
    try:
        model_fit, model, max_slice, err = build_initial_model(house_id)
        if err >= 0:
            trained_models[house_id] = (model_fit, model, max_slice)
    except Exception as exc:
        logger.error("Error retraining house %s: %s", house_id, exc)


def retrain_all_models():
    logger.info("[x] Retraining models started")
    with ProcessPoolExecutor(max_workers=4, initializer=initialize_engine) as executor:
        futures = [executor.submit(retrain_house_model, house_id) for house_id in range(HOUSE_COUNT)]
        wait(futures)
    logger.info("Retraining completed")


if __name__ == "__main__":
    wait_for_db()
    manager = multiprocessing.Manager()
    trained_models = manager.dict()

    run_forecast()
    scheduler = BackgroundScheduler()
    scheduler.add_job(run_forecast, "interval", minutes=1, coalesce=True, max_instances=1)
    scheduler.add_job(retrain_all_models, "interval", minutes=15, coalesce=True, max_instances=1)
    scheduler.start()
    logger.info("<=========== ARIMA Scheduler Started ===========>")

    try:
        while True:
            time.sleep(2)
    except (KeyboardInterrupt, SystemExit):
        scheduler.shutdown()
