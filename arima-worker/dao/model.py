import datetime
from typing import Optional

from sqlalchemy import DateTime, Float, Integer, String, Text
from sqlalchemy.orm import Mapped, mapped_column

from .db import Base


class House(Base):
    __tablename__ = "house"

    window_size: Mapped[int] = mapped_column(Integer, primary_key=True)
    house_id: Mapped[int] = mapped_column(Integer, primary_key=True)
    start_time: Mapped[datetime.datetime] = mapped_column(DateTime, primary_key=True)
    slice: Mapped[int] = mapped_column(Integer)
    updated_at: Mapped[datetime.datetime] = mapped_column(DateTime)
    avg_load: Mapped[Optional[float]] = mapped_column(Float)


class HousePredArima(Base):
    __tablename__ = "house_pred_arima"

    window_size: Mapped[int] = mapped_column(Integer, primary_key=True)
    house_id: Mapped[int] = mapped_column(Integer, primary_key=True)
    start_time: Mapped[datetime.datetime] = mapped_column(DateTime, primary_key=True)
    slice: Mapped[int] = mapped_column(Integer)
    updated_at: Mapped[datetime.datetime] = mapped_column(DateTime)
    avg_load: Mapped[Optional[float]] = mapped_column(Float)


class HousePredDebs2014(Base):
    __tablename__ = "house_pred_debs2014"

    window_size: Mapped[int] = mapped_column(Integer, primary_key=True)
    house_id: Mapped[int] = mapped_column(Integer, primary_key=True)
    start_time: Mapped[datetime.datetime] = mapped_column(DateTime, primary_key=True)
    slice: Mapped[int] = mapped_column(Integer)
    updated_at: Mapped[datetime.datetime] = mapped_column(DateTime)
    avg_load: Mapped[Optional[float]] = mapped_column(Float)


class Plug(Base):
    __tablename__ = "plug"

    window_size: Mapped[int] = mapped_column(Integer, primary_key=True)
    house_id: Mapped[int] = mapped_column(Integer, primary_key=True)
    household_id: Mapped[int] = mapped_column(Integer, primary_key=True)
    plug_id: Mapped[int] = mapped_column(Integer, primary_key=True)
    start_time: Mapped[datetime.datetime] = mapped_column(DateTime, primary_key=True)
    slice: Mapped[int] = mapped_column(Integer)
    updated_at: Mapped[datetime.datetime] = mapped_column(DateTime)
    avg_load: Mapped[Optional[float]] = mapped_column(Float)


class PlugPredDebs2014(Base):
    __tablename__ = "plug_pred_debs2014"

    window_size: Mapped[int] = mapped_column(Integer, primary_key=True)
    house_id: Mapped[int] = mapped_column(Integer, primary_key=True)
    household_id: Mapped[int] = mapped_column(Integer, primary_key=True)
    plug_id: Mapped[int] = mapped_column(Integer, primary_key=True)
    start_time: Mapped[datetime.datetime] = mapped_column(DateTime, primary_key=True)
    slice: Mapped[int] = mapped_column(Integer)
    updated_at: Mapped[datetime.datetime] = mapped_column(DateTime)
    avg_load: Mapped[Optional[float]] = mapped_column(Float)


class Config(Base):
    __tablename__ = "config"

    id: Mapped[str] = mapped_column(String(100), primary_key=True)
    value: Mapped[Optional[str]] = mapped_column(Text)
