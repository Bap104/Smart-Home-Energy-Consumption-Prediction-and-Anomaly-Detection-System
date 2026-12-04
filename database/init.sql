-- Initialize Smart Home Energy Database (Exact 7-table schema from original debs2014)
-- Database selection is handled by MYSQL_DATABASE or target database argument

-- 1. Actual house power consumption
CREATE TABLE IF NOT EXISTS `house` (
  `window_size` int NOT NULL,
  `house_id` int NOT NULL,
  `start_time` datetime NOT NULL,
  `slice` int DEFAULT NULL,
  `avg_load` float DEFAULT NULL,
  `updated_at` datetime DEFAULT NULL,
  PRIMARY KEY (`window_size`,`house_id`,`start_time`),
  KEY `idx_house_slice` (`house_id`,`window_size`,`slice`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 2. Actual plug power consumption
CREATE TABLE IF NOT EXISTS `plug` (
  `window_size` int NOT NULL,
  `house_id` int NOT NULL,
  `household_id` int NOT NULL,
  `plug_id` int NOT NULL,
  `start_time` datetime NOT NULL,
  `slice` int DEFAULT NULL,
  `avg_load` float DEFAULT NULL,
  `updated_at` datetime DEFAULT NULL,
  PRIMARY KEY (`window_size`,`house_id`,`household_id`,`plug_id`,`start_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 3. Predictions: ARIMA
CREATE TABLE IF NOT EXISTS `house_pred_arima` (
  `window_size` int NOT NULL,
  `house_id` int NOT NULL,
  `start_time` datetime NOT NULL,
  `slice` int DEFAULT NULL,
  `avg_load` float DEFAULT NULL,
  `updated_at` datetime DEFAULT NULL,
  PRIMARY KEY (`window_size`,`house_id`,`start_time`),
  KEY `idx_pred_arima_slice` (`house_id`,`window_size`,`slice`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 4. Predictions: DEBS 2014 Weighted Average (WA)
CREATE TABLE IF NOT EXISTS `house_pred_debs2014` (
  `window_size` int NOT NULL,
  `house_id` int NOT NULL,
  `start_time` datetime NOT NULL,
  `slice` int DEFAULT NULL,
  `avg_load` float DEFAULT NULL,
  `updated_at` datetime DEFAULT NULL,
  PRIMARY KEY (`window_size`,`house_id`,`start_time`),
  KEY `idx_pred_debs_slice` (`house_id`,`window_size`,`slice`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `plug_pred_debs2014` (
  `window_size` int NOT NULL,
  `house_id` int NOT NULL,
  `household_id` int NOT NULL,
  `plug_id` int NOT NULL,
  `start_time` datetime NOT NULL,
  `slice` int DEFAULT NULL,
  `avg_load` float DEFAULT NULL,
  `updated_at` datetime DEFAULT NULL,
  PRIMARY KEY (`window_size`,`house_id`,`household_id`,`plug_id`,`start_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 5. Predictions: Mangal Adaptive Weighted Average (WA+)
CREATE TABLE IF NOT EXISTS `house_pred_mangal` (
  `window_size` int NOT NULL,
  `house_id` int NOT NULL,
  `start_time` datetime NOT NULL,
  `slice` int DEFAULT NULL,
  `avg_load` float DEFAULT NULL,
  `updated_at` datetime DEFAULT NULL,
  `weight` float DEFAULT NULL,
  PRIMARY KEY (`window_size`,`house_id`,`start_time`),
  KEY `idx_pred_mangal_slice` (`house_id`,`window_size`,`slice`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 6. Config table
CREATE TABLE IF NOT EXISTS `config` (
  `id` varchar(100) NOT NULL,
  `value` longtext,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Seed configs
INSERT INTO `config` (`id`, `value`) VALUES
  ('checkpoint', '0'),
  ('arima_params', '{"0": [1, 0, 1], "1": [1, 0, 1], "2": [1, 0, 1], "3": [1, 0, 1], "4": [1, 0, 1], "5": [1, 0, 1], "6": [1, 0, 1], "7": [1, 0, 1], "8": [1, 0, 1], "9": [1, 0, 1], "10": [1, 0, 1], "11": [1, 0, 1], "12": [1, 0, 1], "13": [1, 0, 1], "14": [1, 0, 1], "15": [1, 0, 1], "16": [1, 0, 1], "17": [1, 0, 1], "18": [1, 0, 1], "19": [1, 0, 1], "20": [1, 0, 1], "21": [1, 0, 1], "22": [1, 0, 1], "23": [1, 0, 1], "24": [1, 0, 1], "25": [1, 0, 1], "26": [1, 0, 1], "27": [1, 0, 1], "28": [1, 0, 1], "29": [1, 0, 1], "30": [1, 0, 1], "31": [1, 0, 1], "32": [1, 0, 1], "33": [1, 0, 1], "34": [1, 0, 1], "35": [1, 0, 1], "36": [1, 0, 1], "37": [1, 0, 1], "38": [1, 0, 1], "39": [1, 0, 1]}')
ON DUPLICATE KEY UPDATE `id`=`id`;
