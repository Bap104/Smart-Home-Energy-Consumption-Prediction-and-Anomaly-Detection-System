import os
from dataclasses import dataclass


@dataclass(frozen=True)
class Settings:
    project_name: str = os.getenv("PROJECT_NAME", "smart-home-energy-system")
    db_host: str = os.getenv("DB_HOST", "mysql")
    db_port: int = int(os.getenv("DB_PORT", "3306"))
    db_name: str = os.getenv("DB_NAME", "smarthome_viethoang")
    db_user: str = os.getenv("DB_USER", "")
    db_password: str = os.getenv("DB_PASSWORD", "")

    redis_host: str = os.getenv("REDIS_HOST", "redis")
    redis_port: int = int(os.getenv("REDIS_PORT", "6379"))

    rabbitmq_host: str = os.getenv("RABBITMQ_HOST", "rabbitmq")
    rabbitmq_port: int = int(os.getenv("RABBITMQ_PORT", "5672"))
    rabbitmq_mgmt_port: int = int(os.getenv("RABBITMQ_MANAGEMENT_PORT", "15672"))
    rabbitmq_user: str = os.getenv("RABBITMQ_USER", "")
    rabbitmq_password: str = os.getenv("RABBITMQ_PASSWORD", "")

    grafana_url: str = os.getenv("GRAFANA_URL", "http://grafana:3000")
    grafana_external_port: int = int(os.getenv("GRAFANA_EXTERNAL_PORT", "3002"))

    debs_data_file: str = os.getenv("DEBS_DATA_FILE", "/app/data/house-0.csv")
    debs_speedup: float = float(os.getenv("DEBS_SPEEDUP", "10.0"))

    admin_user: str = os.getenv("MANAGEMENT_ADMIN_USER", "admin")
    admin_password: str = os.getenv("MANAGEMENT_ADMIN_PASSWORD", "")
    session_secret: str = os.getenv("MANAGEMENT_SESSION_SECRET", "")

    log_dir: str = os.getenv("LOG_DIR", "/app/logs")
    env_file_path: str = os.getenv("ENV_FILE_PATH", "/app/.env")
    docker_socket: str = os.getenv("DOCKER_SOCKET", "/var/run/docker.sock")


settings = Settings()
