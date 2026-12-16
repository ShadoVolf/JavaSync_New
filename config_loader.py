"""Чтение/создание файла настроек веб-интерфейса JavaSync (settings.cfg).

По образцу TCH2200 (config_loader.py). Веб-интерфейс живёт рядом с
Java-клиентом синхронизации (JavaSync2.jar) и использует:

* settings.cfg        — собственные настройки веб-интерфейса (этот файл);
* Sync.config         — конфигурация клиента JavaSync (Equipment, Serial#,
  серверы приложений), читается только для показа;
* RegSettings.json    — локальные настройки регистрации клиента
  (ID, Serial, IP, Type, Date, Options) — читается для показа.

Все ключи settings.cfg добавляются автоматически при первом запуске.
"""
from __future__ import annotations

import json
import os
import socket
import logging
from collections import OrderedDict
from typing import Dict, List, Optional, Any

logger = logging.getLogger(__name__)

# Значения по умолчанию для настроек
DEFAULT_CONFIG: Dict[str, str] = {
    # --- Веб-интерфейс (FastAPI) ---
    'web_enabled': '1',
    'web_host': '0.0.0.0',      # 0.0.0.0 = доступ из общей сети (LAN)
    'web_port': '8000',
    # --- Клиент синхронизации JavaSync2 ---
    # managed:  веб-интерфейс сам запускает/останавливает java-клиент
    # external: клиент запущен отдельно, веб-интерфейс только наблюдает
    'sync_mode': 'managed',
    'java_path': 'java',
    'sync_jar': 'JavaSync2.jar',
    'sync_config_file': 'Sync.config',
    'reg_settings_file': 'RegSettings.json',
    'client_console_encoding': 'auto',  # auto | utf-8 | cp1251 | cp866
    'client_stop_wait': '10',           # сек ожидания перед принудительным снятием
    'client_restart_delay': '15',       # сек до автоперезапуска после падения
    'client_auto_restart': '1',         # перезапускать клиент при неожиданном выходе
    'console_log_file': 'javasync_console.log',
    # --- Авторизация (локальная таблица пользователей SQLite) ---
    'auth_db_file': 'webapp.db',
    'auth_admin_role': 'Администратор',
    'auth_operator_role': 'Оператор ПСИ',
    'auth_session_hours': '12',
    'auth_default_admin_password': 'admin',  # пароль admin при первом старте (сменить!)
    # --- Журнал событий ---
    'events_keep_days': '90',           # чистить журнал старше N дней при старте
    # --- Почтовый лог (P_Mail_Server_console) ---
    'mail_enabled': '0',
    'mail_host': '127.0.0.1',
    'mail_port': '8025',
    'mail_user': '',
    'mail_password': '',
    'mail_domain': 'example.local',
    'mail_from': 'javasync',            # отправитель: javasync@<mail_domain>
    'mail_timeout': '10',
}


def get_bool(config: Dict[str, str], key: str, default: bool = False) -> bool:
    """Читает логический параметр из конфига ('1', 'yes', 'true', 'да')."""
    raw = str(config.get(key, '')).strip().lower()
    if not raw:
        return default
    return raw in ('1', 'yes', 'true', 'да', 'on', 'вкл')


def get_int(config: Dict[str, str], key: str, default: int = 0) -> int:
    """Читает целочисленный параметр из конфига."""
    try:
        return int(str(config.get(key, '')).strip())
    except (ValueError, TypeError):
        return default


def read_or_create_settings(settings_file: str = 'settings.cfg') -> Dict[str, str]:
    """Читает/создаёт файл настроек settings.cfg."""
    config: Dict[str, str] = {}
    if os.path.exists(settings_file):
        with open(settings_file, 'r', encoding='utf-8') as f:
            for line in f:
                line = line.strip()
                if '=' in line and not line.startswith('#'):
                    key, value = line.split('=', 1)
                    config[key.strip()] = value.strip()

    updated = False
    for key, default_value in DEFAULT_CONFIG.items():
        if key not in config:
            config[key] = default_value
            updated = True

    if updated or not os.path.exists(settings_file):
        with open(settings_file, 'w', encoding='utf-8') as f:
            for key, value in config.items():
                f.write(f"{key}={value}\n")
        logger.info(f"Файл настроек {settings_file} обновлён/создан.")

    return config


def get_local_ip() -> str:
    """Возвращает локальный IP-адрес (не 127.0.0.1)."""
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return socket.gethostbyname(socket.gethostname())


def check_server(ip: str, port: int, timeout: float = 2.0) -> Optional[bool]:
    """TCP-проверка доступности сервера приложений (None = неверные параметры)."""
    if not ip or not port or port <= 0:
        return None
    try:
        with socket.create_connection((ip, port), timeout=timeout):
            return True
    except OSError:
        return False


def read_sync_config(path: str) -> OrderedDict:
    """Разбирает Sync.config клиента: строки вида `Ключ:Значение`.

    Возвращает OrderedDict; пустой словарь если файла нет.
    """
    result: OrderedDict = OrderedDict()
    if not os.path.isfile(path):
        return result
    try:
        with open(path, 'r', encoding='utf-8', errors='replace') as f:
            for line in f:
                line = line.strip()
                if not line or ':' not in line:
                    continue
                key, value = line.split(':', 1)
                result[key.strip()] = value.strip()
    except OSError as e:
        logger.warning(f"Не удалось прочитать {path}: {e}")
    return result


def read_reg_settings(path: str) -> Dict[str, Any]:
    """Читает RegSettings.json клиента (ID, Serial, IP, Type, Date, Options)."""
    if not os.path.isfile(path):
        return {}
    try:
        with open(path, 'r', encoding='utf-8') as f:
            data = json.load(f)
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError) as e:
        logger.warning(f"Не удалось прочитать {path}: {e}")
        return {}


def get_client_options(config: Dict[str, str]) -> Dict[str, str]:
    """Опции клиента из RegSettings.json (плоский словарь ключ=значение)."""
    data = read_reg_settings(str(config.get('reg_settings_file', 'RegSettings.json')))
    options = data.get('Options')
    if isinstance(options, dict):
        return {str(k): '' if v is None else str(v) for k, v in options.items()}
    return {}


def get_client_meta(config: Dict[str, str]) -> Dict[str, str]:
    """Служебные поля регистрации клиента (ID, Serial, IP, Type, Date)."""
    data = read_reg_settings(str(config.get('reg_settings_file', 'RegSettings.json')))
    meta = {}
    for key in ('ID', 'Serial', 'IP', 'Type', 'Date'):
        value = data.get(key)
        meta[key] = '' if value is None else str(value)
    return meta
