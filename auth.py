"""Авторизация веб-интерфейса JavaSync по локальной таблице пользователей SQLite.

По образцу TCH2200 (auth.py), где вход идёт по таблице пользователей MySQL.
У станции JavaSync нет своего MySQL (клиент общается с сервером приложений
через сервлеты), поэтому таблица пользователей ведётся в локальной базе
SQLite (webapp.db, ключ auth_db_file в settings.cfg):

  * users_roles_id — справочник ролей (ID, Name);
  * users          — пользователи (ID, Login, Password, Role, FullName).

Доступ даётся только двум ролям:

  * «Администратор»   — полный доступ (запуск/остановка клиента, все страницы);
  * «Оператор ПСИ»    — просмотр данных (обзор, файлы, конфигурация, журнал).

Пароли в таблице: сравниваются открытым текстом, а если в БД хранится
hex-хеш длиной 32/40/64 символа — по MD5/SHA-1/SHA-256. Пустой пароль в БД
не даёт войти.

Роли имена настраиваются в settings.cfg (auth_admin_role, auth_operator_role).

Сессии: случайный токен в HttpOnly-cookie `javasync_session` + серверный
словарь с TTL (auth_session_hours, по умолчанию 12 часов). Перезапуск
приложения сбрасывает все сессии. Попытки входа ограничены: не более 8 за
минуту с одного IP (защита от перебора).

При первом старте ensure_auth_tables() создаёт справочник ролей и таблицу
пользователей, добавляет обе роли и, если пользователей нет, —
администратора admin с паролем auth_default_admin_password (сменить!).
"""
from __future__ import annotations

import hashlib
import logging
import os
import secrets
import sqlite3
import threading
import time
from typing import Optional

logger = logging.getLogger(__name__)

ROLE_ADMIN = "Администратор"
ROLE_OPERATOR = "Оператор ПСИ"

SESSION_COOKIE = "javasync_session"
_LOGIN_MAX_PER_MINUTE = 8
_sessions: dict[str, dict] = {}
_sessions_lock = threading.Lock()
_login_attempts: dict[str, list[float]] = {}
_login_lock = threading.Lock()

_DB_PATH = "webapp.db"
_db_lock = threading.Lock()


class AuthUnavailable(Exception):
    """Схема авторизации не готова (нет таблиц)."""


# --------------------------------------------------------------- настройки
def _cfg(config: dict, key: str, default: str) -> str:
    raw = str(config.get(key, "") or "").strip()
    return raw or default


def set_db_path(path: str) -> None:
    """Задаёт путь к базе пользователей (вызывается при старте webapp)."""
    global _DB_PATH
    _DB_PATH = path or "webapp.db"


def _connect() -> sqlite3.Connection:
    conn = sqlite3.connect(_DB_PATH, timeout=5)
    conn.row_factory = sqlite3.Row
    return conn


# ------------------------------------------------------------- сессии
def session_ttl_seconds(config: dict | None = None) -> int:
    hours = 12.0
    if config:
        try:
            hours = float(_cfg(config, "auth_session_hours", "12") or "12")
        except ValueError:
            hours = 12.0
    return max(1, int(hours * 3600))


def _prune_sessions() -> None:
    now = time.time()
    with _sessions_lock:
        for token, session in list(_sessions.items()):
            if session["expires"] < now:
                _sessions.pop(token, None)


def create_session(config: dict, username: str, role: str, is_admin: bool) -> str:
    _prune_sessions()
    token = secrets.token_urlsafe(32)
    with _sessions_lock:
        _sessions[token] = {
            "username": username,
            "role": role,
            "is_admin": is_admin,
            "expires": time.time() + session_ttl_seconds(config),
        }
    return token


def get_session(token: Optional[str]) -> Optional[dict]:
    if not token:
        return None
    with _sessions_lock:
        session = _sessions.get(token)
        if session is None:
            return None
        if session["expires"] < time.time():
            _sessions.pop(token, None)
            return None
        return dict(session)


def drop_session(token: Optional[str]) -> None:
    if token:
        with _sessions_lock:
            _sessions.pop(token, None)


def active_sessions() -> int:
    _prune_sessions()
    with _sessions_lock:
        return len(_sessions)


# ------------------------------------------------- ограничение попыток
def login_allowed(ip: str) -> bool:
    """Не более 8 попыток входа в минуту с одного IP."""
    now = time.time()
    with _login_lock:
        recent = [t for t in _login_attempts.get(ip, []) if now - t < 60.0]
        if len(recent) >= _LOGIN_MAX_PER_MINUTE:
            _login_attempts[ip] = recent
            return False
        recent.append(now)
        _login_attempts[ip] = recent
        return True


# ------------------------------------------------- проверка пароля/ролей
def _verify_password(stored: str, given: str) -> bool:
    stored = str(stored or "")
    if not stored.strip():
        return False  # пустой пароль в БД не даёт войти
    if secrets.compare_digest(stored.encode("utf-8"), given.encode("utf-8")):
        return True
    h = stored.strip().lower()
    algo = {32: "md5", 40: "sha1", 64: "sha256"}.get(len(h))
    if algo and all(c in "0123456789abcdef" for c in h):
        digest = hashlib.new(algo, given.encode("utf-8")).hexdigest()
        return secrets.compare_digest(h, digest)
    return False


def _authenticate_db(config: dict, username: str, password: str) -> dict:
    admin_role = _cfg(config, "auth_admin_role", ROLE_ADMIN)
    operator_role = _cfg(config, "auth_operator_role", ROLE_OPERATOR)
    deny = {"ok": False, "mode": "db"}
    if not os.path.exists(_DB_PATH):
        raise AuthUnavailable(f"База пользователей {_DB_PATH!r} не найдена")
    conn = _connect()
    try:
        cursor = conn.cursor()
        cursor.execute(
            "SELECT ID, Login, Password, Role, FullName FROM users WHERE Login = ? LIMIT 1",
            (username,))
        row = cursor.fetchone()
        if row is None:
            return {**deny, "error": "Неверный логин или пароль"}
        if not _verify_password(str(row["Password"] or ""), password):
            return {**deny, "error": "Неверный логин или пароль"}
        role_id = row["Role"]
        if role_id in (None, ""):
            return {**deny,
                    "error": f"У пользователя не указана роль (нужна «{admin_role}» "
                             f"или «{operator_role}»)"}
        cursor.execute("SELECT Name FROM users_roles_id WHERE ID = ? LIMIT 1", (role_id,))
        role_row = cursor.fetchone()
        role_name = str(role_row["Name"]).strip() if role_row else str(role_id)
        cursor.close()
        if role_name.lower() == admin_role.strip().lower():
            return {"ok": True, "mode": "db", "username": username,
                    "role": role_name, "is_admin": True}
        if role_name.lower() == operator_role.strip().lower():
            return {"ok": True, "mode": "db", "username": username,
                    "role": role_name, "is_admin": False}
        return {**deny,
                "error": f"Роль «{role_name}» не разрешена: доступны только "
                         f"«{admin_role}» и «{operator_role}»"}
    finally:
        conn.close()


def authenticate(config: dict, username: str, password: str) -> dict:
    """Проверить учётные данные по таблице пользователей SQLite.

    Возвращает {'ok': True, 'username', 'role', 'is_admin'} или
    {'ok': False, 'error': ...}. Пароль никуда не пишется.
    """
    username = (username or "").strip()[:128]
    password = password or ""
    if not username or not password:
        return {"ok": False, "error": "Укажите логин и пароль"}
    try:
        return _authenticate_db(config, username, password)
    except AuthUnavailable as e:
        logger.error("Авторизация через БД недоступна: %s", e)
        return {"ok": False, "error": str(e)}
    except sqlite3.Error as e:
        logger.error("Ошибка БД при авторизации: %s", e)
        return {"ok": False, "error": f"Ошибка подключения к базе данных: {e}"}


# --------------------------------------------- создание таблиц/ролей
def ensure_auth_tables(config: dict) -> dict:
    """Создаёт справочник ролей и таблицу пользователей (если их нет).

    Добавляет роли «Администратор» и «Оператор ПСИ»; если таблица
    пользователей пуста — создаёт admin с паролем из settings.cfg
    (auth_default_admin_password, по умолчанию 'admin' — сменить!).
    Возвращает отчёт для лога.
    """
    admin_role = _cfg(config, "auth_admin_role", ROLE_ADMIN)
    operator_role = _cfg(config, "auth_operator_role", ROLE_OPERATOR)
    default_password = _cfg(config, "auth_default_admin_password", "admin")
    report = {"roles_created": [], "admin_created": False, "table_created": []}
    with _db_lock:
        conn = _connect()
        cursor = conn.cursor()
        try:
            cursor.execute("""
                CREATE TABLE IF NOT EXISTS users_roles_id (
                    ID INTEGER PRIMARY KEY AUTOINCREMENT,
                    Name TEXT NOT NULL UNIQUE
                )
            """)
            cursor.execute("""
                CREATE TABLE IF NOT EXISTS users (
                    ID INTEGER PRIMARY KEY AUTOINCREMENT,
                    Login TEXT NOT NULL UNIQUE,
                    Password TEXT DEFAULT '',
                    Role INTEGER DEFAULT NULL,
                    FullName TEXT DEFAULT ''
                )
            """)
            # роли
            for role_name in (admin_role, operator_role):
                cursor.execute("SELECT ID FROM users_roles_id WHERE Name = ?", (role_name,))
                if cursor.fetchone() is None:
                    cursor.execute("INSERT INTO users_roles_id (Name) VALUES (?)", (role_name,))
                    report["roles_created"].append(role_name)
            # пользователь admin при пустой таблице
            cursor.execute("SELECT COUNT(*) FROM users")
            if (cursor.fetchone()[0] or 0) == 0:
                cursor.execute("SELECT ID FROM users_roles_id WHERE Name = ?", (admin_role,))
                row = cursor.fetchone()
                admin_role_id = row[0] if row else None
                cursor.execute(
                    "INSERT INTO users (Login, Password, Role, FullName) VALUES (?, ?, ?, ?)",
                    ("admin", default_password, admin_role_id, "Администратор"))
                report["admin_created"] = True
            conn.commit()
        finally:
            cursor.close()
            conn.close()
    if report["roles_created"]:
        logger.info(f"Созданы роли: {', '.join(report['roles_created'])}")
    if report["admin_created"]:
        logger.warning("Создан пользователь по умолчанию: admin. "
                       "СМЕНИТЕ ПАРОЛЬ после первого входа!")
    return report
