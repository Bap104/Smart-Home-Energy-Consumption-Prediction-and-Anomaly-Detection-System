import logging
import os
import time
from contextlib import contextmanager
from urllib.parse import quote_plus

from sqlalchemy import MetaData, create_engine, text
from sqlalchemy.orm import DeclarativeBase, Session, sessionmaker

logger = logging.getLogger(__name__)


class Base(DeclarativeBase):
    __abstract__ = True
    metadata = MetaData()


def build_db_url() -> str:
    explicit = os.getenv("DB_URL")
    if explicit:
        return explicit
    host = os.getenv("DB_HOST", "mysql")
    port = os.getenv("DB_PORT", "3306")
    name = os.getenv("DB_NAME", "smarthome_viethoang")
    user = quote_plus(os.getenv("DB_USER", ""))
    password = quote_plus(os.getenv("DB_PASSWORD", ""))
    if not user or not password:
        raise RuntimeError("DB_USER and DB_PASSWORD environment variables are required when DB_URL is unset.")
    return f"mysql+pymysql://{user}:{password}@{host}:{port}/{name}?charset=utf8mb4"


engine = create_engine(
    build_db_url(),
    pool_size=30,
    max_overflow=10,
    pool_pre_ping=True,
)

SessionLocal = sessionmaker(
    autocommit=False, autoflush=False, bind=engine, expire_on_commit=False
)


def wait_for_db(max_attempts: int = 30, delay_seconds: float = 2.0) -> None:
    for attempt in range(1, max_attempts + 1):
        try:
            with engine.connect() as conn:
                conn.execute(text("SELECT 1"))
            logger.info("Connected to MySQL database.")
            return
        except Exception as exc:
            logger.warning("Waiting for MySQL (%d/%d): %s", attempt, max_attempts, exc)
            time.sleep(delay_seconds)
    raise RuntimeError("Could not connect to MySQL after multiple attempts.")


@contextmanager
def get_db() -> Session:
    session = SessionLocal()
    try:
        yield session
    finally:
        session.close()
