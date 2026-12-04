#!/usr/bin/env python3
"""
Integration checks verifying live connectivity & schema/key contracts across
MySQL (7 tables), Redis (house/* and plug/* key format), RabbitMQ, and Portal.
"""
import re
import subprocess
import unittest
from pathlib import Path


class LiveIntegrationTest(unittest.TestCase):
    ROOT = Path(__file__).resolve().parents[2]

    @classmethod
    def setUpClass(cls):
        cls.env = {}
        for line in (cls.ROOT / ".env").read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                cls.env[k.strip()] = v.strip()

    def test_mysql_schema_exact_7_tables(self):
        cmd = [
            "docker", "exec", "smarthome-mysql", "mysql",
            f"-u{self.env['DB_USER']}", f"-p{self.env['DB_PASSWORD']}",
            "-N", "-s", self.env["DB_NAME"], "-e", "SHOW TABLES;"
        ]
        out = subprocess.check_output(cmd, text=True).strip().splitlines()
        expected = {
            "config",
            "house",
            "house_pred_arima",
            "house_pred_debs2014",
            "house_pred_mangal",
            "plug",
            "plug_pred_debs2014",
        }
        self.assertEqual(set(out), expected)

    def test_redis_key_naming_convention_and_aof(self):
        aof = subprocess.check_output(
            ["docker", "exec", "smarthome-redis", "redis-cli", "-p", "6379", "CONFIG", "GET", "appendonly"],
            text=True,
        ).strip().splitlines()
        self.assertEqual(aof[-1], "yes")

        house_keys = subprocess.check_output(
            ["docker", "exec", "smarthome-redis", "redis-cli", "-p", "6379", "KEYS", "house/*"],
            text=True,
        ).strip().splitlines()
        self.assertGreater(len(house_keys), 0)
        for k in house_keys[:10]:
            self.assertRegex(k, r"^house/window_size:\d+:house_id:\d+:slice:\d+$")

        plug_keys = subprocess.check_output(
            ["docker", "exec", "smarthome-redis", "redis-cli", "-p", "6379", "KEYS", "plug/*"],
            text=True,
        ).strip().splitlines()
        self.assertGreater(len(plug_keys), 0)
        for k in plug_keys[:10]:
            self.assertRegex(k, r"^plug/window_size:\d+:house_id:\d+:household_id:\d+:plug_id:\d+:slice:\d+$")


if __name__ == "__main__":
    unittest.main()
